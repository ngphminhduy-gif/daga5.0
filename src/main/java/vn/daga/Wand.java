package vn.daga;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Que đánh dấu trại gà: chuột phải 2 góc đối diện (như claim đất), rồi /dg arena create dùng vùng đó. */
public final class Wand implements Listener {
    public record Sel(World w, int minX, int minZ, int maxX, int maxZ, int y) {
        public int width() {
            return maxX - minX + 1;
        }

        public int depth() {
            return maxZ - minZ + 1;
        }
    }

    private final DaGa p;
    private final Map<UUID, Block[]> sel = new HashMap<>();

    public Wand(DaGa p) {
        this.p = p;
    }

    public ItemStack item() {
        ItemStack it = Util.item(Material.STICK, "&6&lQue đánh dấu trại gà",
                "&7Chuột phải vào block: đặt góc 1, rồi góc đối diện (góc 2).",
                "&7Chuột trái: xoá vùng đã chọn.",
                "&7Sau đó gõ &e/dg arena create <tên> <pvp|ao|pve>");
        it.editMeta(m -> m.getPersistentDataContainer().set(p.K_WAND, PersistentDataType.STRING, "1"));
        return it;
    }

    public boolean isWand(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(p.K_WAND, PersistentDataType.STRING);
    }

    /** Vùng đã chọn đủ 2 góc, hoặc null. */
    public Sel get(Player pl) {
        Block[] s = sel.get(pl.getUniqueId());
        if (s == null || s[0] == null || s[1] == null) return null;
        return new Sel(s[0].getWorld(), Math.min(s[0].getX(), s[1].getX()), Math.min(s[0].getZ(), s[1].getZ()),
                Math.max(s[0].getX(), s[1].getX()), Math.max(s[0].getZ(), s[1].getZ()), s[0].getY());
    }

    public void clear(Player pl) {
        sel.remove(pl.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !isWand(e.getItem())) return;
        e.setCancelled(true);
        Player pl = e.getPlayer();
        if (!pl.hasPermission("dagaga.admin")) {
            p.msg(pl, "&cBạn không có quyền dùng que này.");
            return;
        }
        Action ac = e.getAction();
        if (ac == Action.LEFT_CLICK_AIR || ac == Action.LEFT_CLICK_BLOCK) {
            clear(pl);
            p.zones.hide(pl);
            p.msg(pl, "&eĐã xoá vùng đã chọn.");
            return;
        }
        if (ac != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        Block b = e.getClickedBlock();
        Block[] s = sel.computeIfAbsent(pl.getUniqueId(), k -> new Block[2]);
        if (s[0] == null || s[1] != null || s[0].getWorld() != b.getWorld()) {
            s[0] = b;
            s[1] = null;
            p.zones.showBounds(pl, b.getWorld(), b.getX(), b.getZ(), b.getX(), b.getZ(), b.getY(), null);
            p.msg(pl, "&aGóc 1: &f" + b.getX() + ", " + b.getY() + ", " + b.getZ() + "&a. Chuột phải vào block ở góc đối diện.");
            return;
        }
        s[1] = b;
        Sel v = get(pl);
        int min = p.getConfig().getInt("wand.min-size", 5), max = p.getConfig().getInt("wand.max-size", 40);
        if (v.width() < min || v.depth() < min) {
            s[1] = null;
            p.msg(pl, "&cVùng quá nhỏ (" + v.width() + "x" + v.depth() + "), tối thiểu " + min + "x" + min + ". Chọn lại góc 2.");
            return;
        }
        if (v.width() > max || v.depth() > max) {
            s[1] = null;
            p.msg(pl, "&cVùng quá lớn (" + v.width() + "x" + v.depth() + "), tối đa " + max + "x" + max + ". Chọn lại góc 2.");
            return;
        }
        p.zones.showBounds(pl, v.w(), v.minX(), v.minZ(), v.maxX(), v.maxZ(), v.y(), "vùng chọn");
        p.msg(pl, "&aĐã chọn vùng &f" + v.width() + "x" + v.depth() + "&a. Gõ &e/dg arena create <tên> <pvp|ao|pve>&a để tạo sới, hoặc &e/dg arena resize <tên>&a để đổi cỡ sới có sẵn.");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        sel.remove(e.getPlayer().getUniqueId());
    }
}
