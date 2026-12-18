package vn.daga;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;

public final class Store {
    private final DaGa p;
    private final File fChickens, fArenas, fData, fBets;

    public final Map<UUID, ChickenData> chickens = new LinkedHashMap<>();
    public final Map<String, List<Bet>> bets = new HashMap<>();
    public final Map<UUID, Integer> dailyPvp = new HashMap<>();
    public final Map<UUID, Integer> dailyPve = new HashMap<>();
    public final Map<UUID, UUID> lastOpp = new HashMap<>();
    public final Map<UUID, Integer> streak = new HashMap<>();
    public final List<String> pendingMeat = new ArrayList<>();
    public String day = "";
    public Location bxh;
    public boolean dirty;

    public Store(DaGa p) {
        this.p = p;
        p.getDataFolder().mkdirs();
        fChickens = new File(p.getDataFolder(), "chickens.yml");
        fArenas = new File(p.getDataFolder(), "arenas.yml");
        fData = new File(p.getDataFolder(), "data.yml");
        fBets = new File(p.getDataFolder(), "bets.yml");
    }

    public static String locToString(Location l) {
        return l.getWorld().getName() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ() + ";" + l.getYaw() + ";" + l.getPitch();
    }

    public static Location locFromString(String s) {
        if (s == null || s.isEmpty()) return null;
        String[] a = s.split(";");
        World w = Bukkit.getWorld(a[0]);
        if (w == null) return null;
        Location l = new Location(w, Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]));
        if (a.length > 5) {
            l.setYaw(Float.parseFloat(a[4]));
            l.setPitch(Float.parseFloat(a[5]));
        }
        return l;
    }

    public void rollover() {
        String t = LocalDate.now().toString();
        if (!t.equals(day)) {
            day = t;
            dailyPvp.clear();
            dailyPve.clear();
            dirty = true;
        }
    }

    public int count(Map<UUID, Integer> m, UUID u) {
        rollover();
        return m.getOrDefault(u, 0);
    }

    public void inc(Map<UUID, Integer> m, UUID u) {
        rollover();
        m.merge(u, 1, Integer::sum);
        dirty = true;
    }

    public void recordPair(UUID a, UUID b) {
        for (UUID[] pr : new UUID[][]{{a, b}, {b, a}}) {
            if (pr[1].equals(lastOpp.get(pr[0]))) streak.merge(pr[0], 1, Integer::sum);
            else {
                lastOpp.put(pr[0], pr[1]);
                streak.put(pr[0], 1);
            }
        }
        dirty = true;
    }

    // ---------- load ----------
    public void load() {
        YamlConfiguration c = YamlConfiguration.loadConfiguration(fChickens);
        ConfigurationSection s = c.getConfigurationSection("chickens");
        if (s != null) {
            for (String k : s.getKeys(false)) {
                try {
                    chickens.put(UUID.fromString(k), ChickenData.load(k, s.getConfigurationSection(k)));
                } catch (Exception ex) {
                    p.getLogger().warning("Bỏ qua gà lỗi " + k + ": " + ex.getMessage());
                }
            }
        }
        YamlConfiguration d = YamlConfiguration.loadConfiguration(fData);
        day = d.getString("day", "");
        readMap(d, "daily-pvp", dailyPvp);
        readMap(d, "daily-pve", dailyPve);
        readMap(d, "streak", streak);
        ConfigurationSection lo = d.getConfigurationSection("last-opp");
        if (lo != null) for (String k : lo.getKeys(false)) lastOpp.put(UUID.fromString(k), UUID.fromString(lo.getString(k)));
        pendingMeat.addAll(d.getStringList("pending-meat"));
        bxh = locFromString(d.getString("bxh", ""));
        rollover();

        YamlConfiguration b = YamlConfiguration.loadConfiguration(fBets);
        ConfigurationSection bs = b.getConfigurationSection("bets");
        if (bs != null) {
            for (String k : bs.getKeys(false)) {
                List<Bet> list = new ArrayList<>();
                for (String line : bs.getStringList(k)) {
                    String[] a = line.split(";");
                    list.add(new Bet(UUID.fromString(a[0]), Integer.parseInt(a[1]), Long.parseLong(a[2])));
                }
                bets.put(k, list);
            }
        }
    }

    private void readMap(YamlConfiguration c, String path, Map<UUID, Integer> m) {
        ConfigurationSection s = c.getConfigurationSection(path);
        if (s != null) for (String k : s.getKeys(false)) m.put(UUID.fromString(k), s.getInt(k));
    }

    public Map<String, ConfigurationSection> loadArenaSections() {
        YamlConfiguration c = YamlConfiguration.loadConfiguration(fArenas);
        Map<String, ConfigurationSection> out = new LinkedHashMap<>();
        ConfigurationSection s = c.getConfigurationSection("arenas");
        if (s != null) for (String k : s.getKeys(false)) out.put(k, s.getConfigurationSection(k));
        return out;
    }

    // ---------- save ----------
    public void saveIfDirty() {
        if (dirty) saveNow();
    }

    public void saveNow() {
        dirty = false;
        try {
            YamlConfiguration c = new YamlConfiguration();
            for (ChickenData d : chickens.values()) d.save(c.createSection("chickens." + d.id));
            c.save(fChickens);

            YamlConfiguration a = new YamlConfiguration();
            for (Arena ar : p.arenas.values()) ar.save(a.createSection("arenas." + ar.name));
            a.save(fArenas);

            YamlConfiguration d = new YamlConfiguration();
            d.set("day", day);
            for (var e : dailyPvp.entrySet()) d.set("daily-pvp." + e.getKey(), e.getValue());
            for (var e : dailyPve.entrySet()) d.set("daily-pve." + e.getKey(), e.getValue());
            for (var e : streak.entrySet()) d.set("streak." + e.getKey(), e.getValue());
            for (var e : lastOpp.entrySet()) d.set("last-opp." + e.getKey(), e.getValue().toString());
            d.set("pending-meat", pendingMeat);
            d.set("bxh", bxh == null ? "" : locToString(bxh));
            d.save(fData);

            saveBets();
        } catch (IOException ex) {
            p.getLogger().severe("Không lưu được dữ liệu: " + ex.getMessage());
        }
    }

    /** Cược được ghi ngay vào đĩa để hoàn tiền nếu server sập giữa trận. */
    public void saveBets() {
        try {
            YamlConfiguration b = new YamlConfiguration();
            for (var e : bets.entrySet()) {
                List<String> lines = new ArrayList<>();
                for (Bet x : e.getValue()) lines.add(x.player + ";" + x.side + ";" + x.amount);
                b.set("bets." + e.getKey(), lines);
            }
            b.save(fBets);
        } catch (IOException ex) {
            p.getLogger().severe("Không lưu được cược: " + ex.getMessage());
        }
    }
}
