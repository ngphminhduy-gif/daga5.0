package vn.daga;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Hiển thị ranh giới sới kiểu claim đất: đá phát sáng ở 4 góc, khối vàng dọc cạnh (chỉ người đặt thấy). */
public final class Zones {
    private final DaGa p;
    private final Map<UUID, List<Location>> shown = new HashMap<>();
    private final Map<UUID, BukkitTask> tasks = new HashMap<>();

    public Zones(DaGa p) {
        this.p = p;
    }

    public void show(Player pl, Arena a) {
        showBounds(pl, a.center.getWorld(), a.minX(), a.minZ(), a.maxX(), a.maxZ(), a.center.getBlockY() - 1, "sới " + a.name);
    }

    /** Hiện khung chữ nhật x0..x1, z0..z1 (đá phát sáng ở góc, khối vàng dọc cạnh). label null = không báo tin. */
    public void showBounds(Player pl, World w, int x0, int z0, int x1, int z1, int by, String label) {
        hide(pl);
        if (w == null || w != pl.getWorld()) return;
        Map<Location, Material> marks = new LinkedHashMap<>();
        for (int x = x0; x <= x1; x++) {
            boolean corner = x == x0 || x == x1;
            if (corner || (x - x0) % 3 == 0) {
                put(marks, w, x, z0, by, corner);
                put(marks, w, x, z1, by, corner);
            }
        }
        for (int z = z0; z <= z1; z++) {
            boolean corner = z == z0 || z == z1;
            if (corner || (z - z0) % 3 == 0) {
                put(marks, w, x0, z, by, corner);
                put(marks, w, x1, z, by, corner);
            }
        }
        List<Location> locs = new ArrayList<>(marks.keySet());
        for (var e : marks.entrySet()) pl.sendBlockChange(e.getKey(), e.getValue().createBlockData());
        shown.put(pl.getUniqueId(), locs);
        int secs = Math.max(5, p.getConfig().getInt("display.zone-seconds", 30));
        tasks.put(pl.getUniqueId(), Bukkit.getScheduler().runTaskLater(p, () -> hide(pl), secs * 20L));
        if (label != null) {
            p.msg(pl, "&aRanh giới " + label + " (" + (x1 - x0 + 1) + "x" + (z1 - z0 + 1) + "): đá phát sáng = góc, khối vàng = cạnh. Tự ẩn sau "
                    + secs + " giây, hoặc &e/dg arena hide&a.");
        }
    }

    private void put(Map<Location, Material> marks, World w, int x, int z, int baseY, boolean corner) {
        Location l = new Location(w, x, surfaceY(w, x, z, baseY), z);
        Material m = corner ? Material.GLOWSTONE : Material.GOLD_BLOCK;
        if (!marks.containsKey(l) || corner) marks.put(l, m);
    }

    private int surfaceY(World w, int x, int z, int baseY) {
        for (int y = baseY + 3; y >= baseY - 6; y--) {
            if (w.getBlockAt(x, y, z).getType().isSolid() && !w.getBlockAt(x, y + 1, z).getType().isSolid()) return y;
        }
        return baseY;
    }

    public void hide(Player pl) {
        BukkitTask t = tasks.remove(pl.getUniqueId());
        if (t != null) t.cancel();
        List<Location> locs = shown.remove(pl.getUniqueId());
        if (locs == null || !pl.isOnline()) return;
        for (Location l : locs) pl.sendBlockChange(l, l.getBlock().getBlockData());
    }
}
