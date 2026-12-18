package vn.daga;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.List;
import java.util.Random;

public final class Breed {
    public static final String[] STAT_KEYS = {"luc", "toc", "gan", "ben"};
    public static final String[] STAT_NAMES = {"Lực", "Tốc", "Gan", "Bền"};

    public final String id, name, model;
    public final long price;
    public final Material egg;
    public final double wMin, wMax;
    public final int[][] stats = new int[4][2];

    public Breed(String id, ConfigurationSection s) {
        this.id = id;
        this.name = s.getString("name", id);
        this.model = s.getString("model", "ga_" + id);
        this.price = s.getLong("price", 500000);
        Material m = Material.matchMaterial(s.getString("egg-material", "EGG"));
        this.egg = m == null ? Material.EGG : m;
        List<Double> w = s.getDoubleList("weight");
        this.wMin = w.size() > 0 ? w.get(0) : 2.2;
        this.wMax = w.size() > 1 ? w.get(1) : 3.0;
        for (int i = 0; i < 4; i++) {
            List<Integer> r = s.getIntegerList("stats." + STAT_KEYS[i]);
            stats[i][0] = r.size() > 0 ? r.get(0) : 10;
            stats[i][1] = r.size() > 1 ? r.get(1) : 16;
        }
    }

    public int rollStat(int i, Random rnd) {
        int lo = stats[i][0], hi = Math.max(lo, stats[i][1]);
        return lo + rnd.nextInt(hi - lo + 1);
    }

    public double rollWeight(Random rnd) {
        return Util.r2(wMin + rnd.nextDouble() * (wMax - wMin));
    }
}
