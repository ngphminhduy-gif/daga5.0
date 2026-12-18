package vn.daga;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

public final class Match {
    public enum Kind { PVP, PVE, VIRTUAL }

    public enum Phase { BETTING, LOCK, FIGHT, RESULT }

    private final DaGa p;
    public final Arena a;
    public final Kind kind;
    public final Fighter[] f;
    public final int id;
    public Phase phase = Phase.BETTING;
    public final double[] odds = new double[2];
    public final double[] pwin = new double[2];
    public final long[] pool = new long[2];
    public final List<Bet> bets = new ArrayList<>();

    private CombatEngine eng;
    private int ticks, fightTick;
    private boolean settled, finished;
    private boolean wasResting;
    private int lastRound = 1;
    private String resultText = "";
    private final Vector[] cur = new Vector[2];
    private final int[] lunge = new int[2];
    private final TextDisplay[] tags = new TextDisplay[2];
    private Vector mid, midTgt;
    private double ang = 0, sep = 2.6, sepTarget = 2.6, angVel = 0;
    private int animTick;
    private boolean moving;

    public Match(DaGa p, Arena a, Kind kind, Fighter red, Fighter blue) {
        this.p = p;
        this.a = a;
        this.kind = kind;
        this.f = new Fighter[]{red, blue};
        this.id = ++a.matchCounter;
        for (Fighter x : f) {
            if (x.data != null) {
                x.data.state = ChickenData.State.FIGHTING;
                x.data.arena = a.name;
            }
        }
        double[] r = CombatEngine.estimate(p, red, blue, Math.max(50, p.getConfig().getInt("match.simulations", 400)));
        double decisive = Math.max(1, r[0] + r[1]);
        double p0 = Util.clamp(r[0] / decisive, 0.08, 0.92);
        pwin[0] = p0;
        pwin[1] = 1 - p0;
        odds[0] = Util.clamp(Util.r2((1 - p0) / p0), 0.10, 9.0);
        odds[1] = Util.clamp(Util.r2(p0 / (1 - p0)), 0.10, 9.0);
    }

    public String key() {
        return a.name + "-" + id;
    }

    // ---------------------------------------------------------------- vòng đời

    public void start() {
        Location c = a.center;
        mid = new Vector(c.getX(), c.getY(), c.getZ());
        midTgt = mid.clone();
        for (int i = 0; i < 2; i++) {
            double dx = (i == 0 ? -1 : 1) * sep / 2;
            cur[i] = new Vector(c.getX() + dx, c.getY(), c.getZ());
            Location loc = new Location(c.getWorld(), cur[i].getX(), cur[i].getY(), cur[i].getZ());
            Chicken e = p.spawnChicken(loc, f[i].breed, nameOf(i), null, a.name);
            f[i].entity = e;
            e.setGlowing(!p.models.has(e));
            e.setCustomNameVisible(false);
            try {
                var at = e.getAttribute(Attribute.SCALE);
                if (at != null) at.setBaseValue(chickenScale());
            } catch (Throwable ignored) {
            }
            tags[i] = spawnTag(loc, i);
            (i == 0 ? p.teamRed : p.teamBlue).addEntry(e.getUniqueId().toString());
            p.fightEntities.add(e.getUniqueId());
        }
        phase = Phase.BETTING;
        ticks = Math.max(5, p.getConfig().getInt("match.betting-seconds", 75)) * 20;
        if (p.getConfig().getBoolean("match.broadcast-open", true)) {
            Bukkit.broadcast(Util.c(p.prefix() + "&eSới " + a.title() + " &emở cược! &c" + f[0].name + " &7(ăn " + odds[0]
                    + ") &fvs &9" + f[1].name + " &7(ăn " + odds[1] + "). Bấm vào gà hoặc Chủ sới để đặt cược!"));
        }
    }

    public void tick() {
        if (finished) return;
        moveAll();
        switch (phase) {
            case BETTING -> {
                ticks--;
                if (ticks % 60 == 0) {
                    orbit();
                    Fighter x = f[p.rnd.nextInt(2)];
                    if (x.entity != null && x.entity.isValid())
                        x.entity.getWorld().playSound(x.entity.getLocation(), Sound.ENTITY_CHICKEN_AMBIENT, 1f, 0.8f);
                }
                if (ticks <= 0) {
                    phase = Phase.LOCK;
                    ticks = Math.max(1, p.getConfig().getInt("match.lock-seconds", 5)) * 20;
                    near("&cĐã khoá cược! Gà sắp được thả...");
                }
            }
            case LOCK -> {
                ticks--;
                if (ticks <= 0) startFight();
            }
            case FIGHT -> {
                fightTick++;
                if (fightTick % 10 == 0) beat();
            }
            case RESULT -> {
                ticks--;
                if (ticks <= 0) finish();
            }
        }
        updateNames();
    }

    private void startFight() {
        phase = Phase.FIGHT;
        eng = CombatEngine.of(p, f[0], f[1], p.rnd);
        fightTick = 0;
        for (Fighter x : f) p.models.play(x.entity, "crow");
        near("&6Gà vào trận! Chúc may mắn.");
    }

    private void beat() {
        List<CombatEngine.Hit> hits = eng.step();
        for (CombatEngine.Hit h : hits) {
            int at = h.attacker(), df = 1 - at;
            lunge[at] = 6;
            p.models.play(f[at].entity, "attack");
            Chicken target = f[df].entity;
            if (target == null || !target.isValid()) continue;
            Location tl = target.getLocation().add(0, 0.5, 0);
            World w = tl.getWorld();
            if (h.hit()) {
                w.playSound(tl, h.crit() ? Sound.ENTITY_PLAYER_ATTACK_CRIT : Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, 1.3f);
                w.playSound(tl, Sound.ENTITY_CHICKEN_HURT, 1f, 1f);
                w.spawnParticle(Particle.CRIT, tl, h.crit() ? 18 : 6, 0.25, 0.25, 0.25, 0.15);
                w.spawnParticle(Particle.POOF, tl, 3, 0.2, 0.2, 0.2, 0.02);
                if (h.crit()) w.spawnParticle(Particle.DAMAGE_INDICATOR, tl, 6, 0.25, 0.25, 0.25, 0.1);
                try {
                    target.playHurtAnimation(0f);
                } catch (Throwable ignored) {
                }
            } else {
                w.playSound(tl, Sound.ENTITY_CHICKEN_AMBIENT, 0.8f, 1.6f);
            }
        }
        for (int i = 0; i < 2; i++) f[i].hp = eng.hp[i];
        if (eng.round != lastRound) {
            lastRound = eng.round;
        }
        if (eng.resting && !wasResting) {
            near("&eHết hiệp " + eng.round + "! Nghỉ giữa hiệp.");
            wasResting = true;
            orbit();
        } else if (!eng.resting && wasResting) {
            near("&eHiệp " + eng.round + " bắt đầu!");
            wasResting = false;
            orbit();
        }
        if (!eng.resting && fightTick % 20 == 0 && p.rnd.nextDouble() < 0.5) orbit();
        if (eng.finished) endFight();
    }

    private void endFight() {
        phase = Phase.RESULT;
        ticks = Math.max(1, p.getConfig().getInt("match.result-seconds", 8)) * 20;
        int w = eng.winner;
        if (w < 0) {
            resultText = "&eHoà! Hoàn tiền cược.";
        } else {
            String how = eng.reason.equals("flee") ? "đối thủ bỏ chạy" : "hạ gục đối thủ";
            resultText = (w == 0 ? "&c" : "&9") + f[w].name + " &fthắng (" + how + ")";
            p.models.play(f[w].entity, "crow");
            Chicken loser = f[1 - w].entity;
            if (loser != null && loser.isValid()) {
                loser.getWorld().spawnParticle(Particle.CLOUD, loser.getLocation().add(0, 0.4, 0), 25, 0.3, 0.3, 0.3, 0.03);
                loser.getWorld().playSound(loser.getLocation(), Sound.ENTITY_CHICKEN_DEATH, 1f, 0.8f);
            }
            Chicken winner = f[w].entity;
            if (winner != null && winner.isValid())
                winner.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, winner.getLocation().add(0, 0.8, 0), 20, 0.4, 0.4, 0.4, 0);
        }
        settle();
        if (p.getConfig().getBoolean("match.broadcast-result", true)) {
            Bukkit.broadcast(Util.c(p.prefix() + "&6Sới " + a.title() + "&6: " + resultText));
        }
    }

    public void finish() {
        if (finished) return;
        finished = true;
        cleanupEntities();
        if (a.match == this) a.match = null;
    }

    /** Huỷ trận: hoàn cược, trả gà (không phạt). */
    public void abort(String reason) {
        if (finished) return;
        if (!settled) {
            settled = true;
            for (Bet b : bets) {
                p.deposit(b.player, b.amount);
                Player on = Bukkit.getPlayer(b.player);
                if (on != null) p.msg(on, "&eTrận bị huỷ (" + reason + "), đã hoàn cược " + Util.money(b.amount));
            }
            p.store.bets.remove(key());
            p.store.saveBets();
            for (Fighter x : f) if (x.data != null) p.deliver(x.data);
            p.store.dirty = true;
        }
        finished = true;
        cleanupEntities();
        if (a.match == this) a.match = null;
    }

    private void cleanupEntities() {
        for (Fighter x : f) {
            if (x.entity != null) {
                p.teamRed.removeEntry(x.entity.getUniqueId().toString());
                p.teamBlue.removeEntry(x.entity.getUniqueId().toString());
                p.fightEntities.remove(x.entity.getUniqueId());
                p.models.detach(x.entity);
                x.entity.remove();
            }
        }
        for (TextDisplay t : tags) if (t != null) t.remove();
    }

    // ---------------------------------------------------------------- cược

    public String bet(Player pl, int side, long amount) {
        if (phase != Phase.BETTING) return "Đã hết giờ nhận cược.";
        for (Fighter x : f) if (x.owner != null && x.owner.equals(pl.getUniqueId())) return "Chủ gà không được cược trận của mình.";
        var c = p.getConfig();
        long min = c.getLong("bet.min", 1000), max = c.getLong("bet.max", 5000000);
        if (amount < min) return "Cược tối thiểu " + Util.money(min) + ".";
        Bet existing = null;
        for (Bet b : bets) if (b.player.equals(pl.getUniqueId())) existing = b;
        if (existing != null && existing.side != side) return "Bạn đã cược bên kia, mỗi trận chỉ cược một bên.";
        long already = existing == null ? 0 : existing.amount;
        if (already + amount > max) return "Tối đa " + Util.money(max) + " mỗi trận (bạn đã cược " + Util.money(already) + ").";
        if (!p.charge(pl, amount)) return "Bạn không đủ tiền.";
        if (existing == null) bets.add(new Bet(pl.getUniqueId(), side, amount));
        else existing.amount += amount;
        pool[side] += amount;
        p.store.bets.put(key(), bets);
        p.store.saveBets();
        return null;
    }

    public long myBet(Player pl) {
        for (Bet b : bets) if (b.player.equals(pl.getUniqueId())) return b.amount;
        return 0;
    }

    public int mySide(Player pl) {
        for (Bet b : bets) if (b.player.equals(pl.getUniqueId())) return b.side;
        return -1;
    }

    // ---------------------------------------------------------------- trả thưởng

    private void settle() {
        if (settled) return;
        settled = true;
        int w = eng == null ? -1 : eng.winner;
        boolean draw = w < 0;
        long total = pool[0] + pool[1];
        double rake = p.getConfig().getDouble("bet.rake", 0.07);

        for (Bet b : bets) {
            Player on = Bukkit.getPlayer(b.player);
            if (draw) {
                p.deposit(b.player, b.amount);
                p.msg(on, "&eTrận hoà, hoàn cược " + Util.money(b.amount));
            } else if (b.side == w) {
                long profit = (long) Math.floor(b.amount * odds[w]);
                long fee = Math.round(profit * rake);
                long pay = b.amount + profit - fee;
                p.deposit(b.player, pay);
                p.msg(on, "&aThắng cược! Nhận " + Util.money(pay) + " (lời " + Util.money(profit - fee) + ").");
            } else {
                p.msg(on, "&cThua cược " + Util.money(b.amount) + ".");
            }
        }
        p.store.bets.remove(key());
        p.store.saveBets();

        // gà
        for (int i = 0; i < 2; i++) {
            Fighter fi = f[i];
            ChickenData d = fi.data;
            if (d == null) continue;
            d.hunger = Math.max(0, d.hunger - 15);
            double remain = eng == null ? 1 : eng.hp[i] / fi.maxHp;
            if (draw) {
                d.restTicks = p.getConfig().getLong("rest.draw-ticks", 6000);
                d.health = Util.clamp(remain * 80, 20, 100);
                p.deliver(d);
            } else if (i == w) {
                d.wins++;
                d.restTicks = p.rollRest(1.0);
                d.health = Util.clamp(remain * 80, 20, 100);
                if (d.health < 30 && p.rnd.nextDouble() < 0.4) d.sick = true;
                p.deliver(d);
            } else {
                d.losses++;
                boolean meat = p.getConfig().getBoolean(kind == Kind.PVP ? "pvp-loser-becomes-meat" : "pve-loser-becomes-meat", kind == Kind.PVP);
                if (meat) {
                    p.store.chickens.remove(d.id);
                    p.deliverMeat(d.owner, d.name);
                    Player o = Bukkit.getPlayer(d.owner);
                    p.msg(o, "&cGà &f" + d.name + " &cđã thua và biến thành thịt gà.");
                } else {
                    d.restTicks = p.rollRest(p.getConfig().getDouble("rest.pve-lose-multiplier", 2));
                    d.health = Util.clamp(remain * 50, 10, 100);
                    if (p.rnd.nextDouble() < 0.4) d.sick = true;
                    p.deliver(d);
                    p.msg(Bukkit.getPlayer(d.owner), "&eGà &f" + d.name + " &ethua nhưng bị trọng thương, cần nghỉ lâu hơn.");
                }
            }
        }
        p.store.dirty = true;
        if (draw) return;

        Fighter win = f[w];
        ChickenData wd = win.data;
        if (kind == Kind.PVP) {
            ChickenData ld = f[1 - w].data;
            if (wd != null && ld != null) {
                p.store.recordPair(wd.owner, ld.owner);
                long price = Math.min(p.price(win.breed), p.price(f[1 - w].breed));
                reward(wd, price, "rewards.pvp-win-share", p.store.dailyPvp, "rewards.pvp-daily-cap", true);
            }
        } else if (kind == Kind.PVE && wd != null) {
            reward(wd, p.price(win.breed), "rewards.pve-win-share", p.store.dailyPve, "rewards.pve-daily-cap", false);
        }
        if (wd != null && total > 0) {
            long bonus = Math.round(total * p.getConfig().getDouble("rewards.owner-bet-share", 0.02));
            if (bonus > 0) {
                p.deposit(wd.owner, bonus);
                p.msg(Bukkit.getPlayer(wd.owner), "&aThưởng thêm từ tiền cược của người xem: &e" + Util.money(bonus));
            }
        }
    }

    private void reward(ChickenData wd, long price, String sharePath, java.util.Map<java.util.UUID, Integer> daily,
                        String capPath, boolean checkStreak) {
        Player o = Bukkit.getPlayer(wd.owner);
        int cap = p.getConfig().getInt(capPath, 10);
        if (p.store.count(daily, wd.owner) >= cap) {
            p.msg(o, "&eBạn đã nhận đủ " + cap + " lần thưởng hôm nay, trận này không có tiền thưởng.");
            return;
        }
        if (checkStreak && p.store.streak.getOrDefault(wd.owner, 0) > p.getConfig().getInt("rewards.handshake-max-streak", 2)) {
            p.msg(o, "&eBạn đã ghép với cùng một đối thủ quá nhiều lần liên tiếp, trận này không có tiền thưởng.");
            return;
        }
        long amount = Math.round(price * p.getConfig().getDouble(sharePath, 0.5) * (1 + p.levelBonus(wd)));
        p.deposit(wd.owner, amount);
        p.store.inc(daily, wd.owner);
        p.msg(o, "&aGà &f" + wd.name + " &athắng! Tiền thưởng: &e" + Util.money(amount));
    }

    // ---------------------------------------------------------------- hiển thị

    public List<String> holoLines() {
        List<String> l = new ArrayList<>();
        l.add((a.display.isEmpty() ? "&6&l== SỚI " + a.name.toUpperCase() + " ==" : "&8&l« &r" + a.display + " &8&l»") + "  &7Trận #" + id);
        switch (phase) {
            case BETTING -> l.add("&aĐang nhận cược &7· còn &f" + Util.mmss(ticks));
            case LOCK -> l.add("&cĐã khoá cược &7· thả gà sau &f" + Util.mmss(ticks));
            case FIGHT -> l.add(eng != null && eng.resting
                    ? "&eNghỉ giữa hiệp " + eng.round
                    : "&eHiệp " + (eng == null ? 1 : eng.round) + "/" + p.getConfig().getInt("match.max-rounds", 4));
            case RESULT -> l.add(resultText);
        }
        for (int i = 0; i < 2; i++) {
            l.add((i == 0 ? "&c[ĐỎ] " : "&9[XANH] ") + "&f" + f[i].name + " &7" + Util.r2(f[i].weight) + "kg · ăn &e" + odds[i]
                    + " &7· cược &f" + Util.money(pool[i]));
        }
        if (phase == Phase.BETTING) l.add("&7Bấm vào gà hoặc Chủ sới để đặt cược");
        return l;
    }

    private double chickenScale() {
        return p.getConfig().getDouble("display.chicken-scale", 1.3);
    }

    private Component nameOf(int i) {
        Fighter x = f[i];
        double frac = x.hp / x.maxHp;
        String col = frac > 0.5 ? "&a" : frac > 0.25 ? "&e" : "&c";
        return Util.c((i == 0 ? "&c&l[ĐỎ] " : "&9&l[XANH] ") + "&f" + x.name + "\n"
                + Util.bar(frac, 10, col, "&8") + " &f" + Math.round(frac * 100) + "%");
    }

    private TextDisplay spawnTag(Location loc, int i) {
        return loc.getWorld().spawn(loc, TextDisplay.class, d -> {
            d.setBillboard(Display.Billboard.CENTER);
            d.setPersistent(false);
            d.setBackgroundColor(Color.fromARGB(60, 0, 0, 0));
            d.setTeleportDuration(1);
            Util.scale(d, (float) p.getConfig().getDouble("display.tag-scale", 1.0));
            d.setLineWidth(300);
            d.text(nameOf(i));
        });
    }

    private void updateNames() {
        for (int i = 0; i < 2; i++) {
            if (tags[i] != null && tags[i].isValid() && (phase == Phase.FIGHT ? fightTick % 10 == 0 : ticks % 20 == 0))
                tags[i].text(nameOf(i));
        }
    }

    private void near(String msg) {
        World w = a.center.getWorld();
        if (w == null) return;
        for (Player pl : w.getPlayers()) {
            if (pl.getLocation().distanceSquared(a.center) <= 60 * 60) pl.sendMessage(Util.c(p.prefix() + msg));
        }
    }

    // ---------------------------------------------------------------- chuyển động

    private double ringRadius() {
        return Math.max(2.0, a.radius - 1.0);
    }

    /** Chọn điểm đến mới cho cặp gà: lượn khắp sới; nghỉ giữa hiệp thì về hai góc đối diện. */
    private void orbit() {
        Location c = a.center;
        double r = ringRadius();
        if (eng != null && phase == Phase.FIGHT && eng.resting) {
            midTgt = new Vector(c.getX(), c.getY(), c.getZ());
            sepTarget = 2 * (r - 0.3);
            angVel = 0;
            return;
        }
        sepTarget = 2.3 + p.rnd.nextDouble() * 1.5;
        double rad = Math.sqrt(p.rnd.nextDouble()) * Math.max(0.5, r - sepTarget / 2);
        double th = p.rnd.nextDouble() * Math.PI * 2;
        midTgt = new Vector(c.getX() + Math.cos(th) * rad, c.getY(), c.getZ() + Math.sin(th) * rad);
        angVel = (p.rnd.nextDouble() - 0.5) * 0.04;
    }

    private Vector clampToRing(Vector v) {
        Location c = a.center;
        double dx = v.getX() - c.getX(), dz = v.getZ() - c.getZ();
        double d = Math.sqrt(dx * dx + dz * dz), r = ringRadius();
        if (d > r) {
            v.setX(c.getX() + dx / d * r);
            v.setZ(c.getZ() + dz / d * r);
        }
        return v;
    }

    private void moveAll() {
        Location c = a.center;
        World w = c.getWorld();
        if (w == null || mid == null) return;
        boolean fighting = phase == Phase.FIGHT && eng != null && !eng.resting;
        sep += (sepTarget - sep) * 0.06;
        ang += angVel;
        Vector toMid = midTgt.clone().subtract(mid).setY(0);
        double dist = toMid.length();
        double speed = fighting ? 0.16 : (phase == Phase.FIGHT ? 0.18 : 0.07);
        moving = dist > 0.05;
        if (dist > speed) mid.add(toMid.multiply(speed / dist));
        else {
            mid.setX(midTgt.getX());
            mid.setZ(midTgt.getZ());
            if (phase == Phase.BETTING && p.rnd.nextInt(80) == 0) orbit();
        }
        Vector dir = new Vector(Math.cos(ang), 0, Math.sin(ang));
        Vector[] tgt = {
                clampToRing(mid.clone().subtract(dir.clone().multiply(sep / 2))),
                clampToRing(mid.clone().add(dir.clone().multiply(sep / 2)))};
        for (int i = 0; i < 2; i++) {
            if (cur[i] != null) cur[i].add(tgt[i].clone().subtract(cur[i]).multiply(0.25));
        }
        double sc = chickenScale();
        for (int i = 0; i < 2; i++) {
            Chicken e = f[i].entity;
            if (e == null || !e.isValid()) continue;
            Vector pos = cur[i].clone();
            Vector face = cur[1 - i].clone().subtract(cur[i]).setY(0);
            double jump = 0;
            if (lunge[i] > 0) {
                double pr = 1 - lunge[i] / 6.0;
                double s = Math.sin(Math.PI * pr);
                if (face.lengthSquared() > 0.01) pos.add(face.clone().normalize().multiply(s * 1.4));
                jump = s * 0.8;
                lunge[i]--;
            }
            Location l = new Location(w, pos.getX(), c.getY() + jump, pos.getZ());
            if (face.lengthSquared() > 0.01) l.setDirection(face);
            e.teleport(l);
            if (tags[i] != null && tags[i].isValid())
                tags[i].teleport(new Location(w, pos.getX(), c.getY() + jump + 0.7 * sc + 0.45 + (i == 1 ? 0.4 : 0), pos.getZ()));
        }
        if (++animTick % 10 == 0) {
            for (Fighter x : f) p.models.play(x.entity, moving || fighting ? "walk" : "idle");
        }
    }
}
