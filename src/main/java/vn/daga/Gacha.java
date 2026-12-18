package vn.daga;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * NPC gacha: chuột phải vào thực thể đã đánh dấu thì trừ tiền (Vault) rồi đưa 1 chìa ảo VaultCrates.
 * Listener chạy ở mức LOWEST và DaGa nạp trước VaultCrates (loadbefore), nên khi VaultCrates xử lý cú bấm
 * thì người chơi đã có chìa và crate mở luôn. Hết tiền thì huỷ cú bấm, VaultCrates không mở.
 */
public final class Gacha implements Listener {
    private final DaGa p;
    private final Map<UUID, Long> last = new HashMap<>();

    public Gacha(DaGa p) {
        this.p = p;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEntityEvent e) {
        if (!e.getRightClicked().getPersistentDataContainer().has(p.K_GACHA, PersistentDataType.STRING)) return;
        if (e.getHand() != EquipmentSlot.HAND) {
            e.setCancelled(true);
            return;
        }
        Player pl = e.getPlayer();
        var c = p.getConfig();
        String crate = c.getString("gacha.crate", "GachaTrung");
        long price = c.getLong("gacha.price", 1500000);
        long now = System.currentTimeMillis();
        long cd = c.getLong("gacha.cooldown-seconds", 12) * 1000L;
        Long l = last.get(pl.getUniqueId());
        if (l != null && now - l < cd) {
            e.setCancelled(true);
            p.msg(pl, "&eVòng quay đang chạy, chờ " + ((cd - (now - l)) / 1000 + 1) + " giây rồi quay tiếp.");
            return;
        }
        if (!p.charge(pl, price)) {
            e.setCancelled(true);
            p.msg(pl, "&cBạn cần " + Util.money(price) + " để quay.");
            return;
        }
        last.put(pl.getUniqueId(), now);
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "vc key sgive " + pl.getName() + " " + crate + " 1");
        p.msg(pl, "&aĐã trừ " + Util.money(price) + ". Đang quay...");
    }
}
