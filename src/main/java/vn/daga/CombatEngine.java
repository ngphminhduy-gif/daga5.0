package vn.daga;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Mô hình trận đấu theo "nhịp" (mỗi nhịp = nửa giây). Dùng chung cho trận thật và cho việc giả lập đặt kèo.
 */
public final class CombatEngine {
    public record Hit(int attacker, boolean hit, double dmg, boolean crit) {}

    private final Fighter[] f;
    public final double[] hp = new double[2];
    private final Random rnd;
    private final int roundBeats, restBeats, maxRounds;
    private final double lastBonus;

    public int round = 1;
    public int beat = 0;
    public boolean resting, finished;
    public int winner = -1;       // -1 = hoà
    public String reason = "";    // ko | flee | draw
    public int fled = -1;

    public CombatEngine(Fighter a, Fighter b, Random rnd, int roundBeats, int restBeats, int maxRounds, double lastBonus) {
        this.f = new Fighter[]{a, b};
        this.rnd = rnd;
        this.roundBeats = roundBeats;
        this.restBeats = restBeats;
        this.maxRounds = maxRounds;
        this.lastBonus = lastBonus;
        hp[0] = a.maxHp;
        hp[1] = b.maxHp;
    }

    public static CombatEngine of(DaGa p, Fighter a, Fighter b, Random rnd) {
        var c = p.getConfig();
        return new CombatEngine(a, b, rnd,
                Math.max(2, c.getInt("match.round-seconds", 45) * 2),
                Math.max(1, c.getInt("match.rest-seconds", 10) * 2),
                Math.max(1, c.getInt("match.max-rounds", 4)),
                c.getDouble("match.last-round-damage-bonus", 0.15));
    }

    /** Trả về {thắng đỏ, thắng xanh, hoà}. */
    public static double[] estimate(DaGa p, Fighter a, Fighter b, int n) {
        Random r = new Random();
        int w0 = 0, w1 = 0, d = 0;
        for (int i = 0; i < n; i++) {
            CombatEngine e = of(p, a, b, r);
            while (!e.finished) e.step();
            if (e.winner == 0) w0++;
            else if (e.winner == 1) w1++;
            else d++;
        }
        return new double[]{w0, w1, d};
    }

    public List<Hit> step() {
        List<Hit> out = new ArrayList<>();
        if (finished) return out;
        if (resting) {
            beat++;
            if (beat >= restBeats) {
                resting = false;
                beat = 0;
                round++;
            }
            return out;
        }
        int first = rnd.nextBoolean() ? 0 : 1;
        for (int k = 0; k < 2 && !finished; k++) {
            int i = k == 0 ? first : 1 - first;
            int j = 1 - i;
            double attackChance = 0.25 + 0.004 * f[i].toc;
            if (rnd.nextDouble() >= attackChance) continue;
            double hitChance = Util.clamp(0.55 + (f[i].toc - f[j].toc) * 0.006, 0.25, 0.85);
            boolean hit = rnd.nextDouble() < hitChance;
            double dmg = 0;
            boolean crit = false;
            if (hit) {
                dmg = (3 + f[i].luc * 0.12) * (0.85 + 0.3 * rnd.nextDouble());
                double critChance = 0.10;
                if (hp[i] / f[i].maxHp < hp[j] / f[j].maxHp) critChance += 0.05; // gà bị dồn dễ ra đòn hiểm
                crit = rnd.nextDouble() < critChance;
                if (crit) dmg *= 2;
                if (round == maxRounds) dmg *= (1 + lastBonus);
                hp[j] -= dmg;
                if (hp[j] <= 0) {
                    hp[j] = 0;
                    finished = true;
                    winner = i;
                    reason = "ko";
                }
            }
            out.add(new Hit(i, hit, dmg, crit));
        }
        if (!finished) {
            for (int i = 0; i < 2; i++) {
                if (hp[i] < f[i].maxHp * 0.25) {
                    double fleeChance = Math.max(0.008, 0.08 - f[i].gan * 0.0012);
                    if (rnd.nextDouble() < fleeChance) {
                        finished = true;
                        winner = 1 - i;
                        reason = "flee";
                        fled = i;
                        break;
                    }
                }
            }
        }
        if (!finished) {
            beat++;
            if (beat >= roundBeats) {
                if (round >= maxRounds) {
                    finished = true;
                    winner = -1;
                    reason = "draw";
                } else {
                    resting = true;
                    beat = 0;
                    for (int i = 0; i < 2; i++) hp[i] = Math.min(f[i].maxHp, hp[i] + f[i].ben * 0.3);
                }
            }
        }
        return out;
    }
}
