package vn.daga;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

public final class Events implements Listener {
    private final DaGa p;

    public Events(DaGa p) {
        this.p = p;
    }

    private void consumeOne(Player pl) {
        ItemStack hand = pl.getInventory().getItemInMainHand();
        if (hand.getAmount() <= 1) pl.getInventory().setItemInMainHand(null);
        else hand.setAmount(hand.getAmount() - 1);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action ac = e.getAction();
        if (ac != Action.RIGHT_CLICK_AIR && ac != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getItem();
        if (it == null || !it.hasItemMeta()) return;
        PersistentDataContainer pdc = it.getItemMeta().getPersistentDataContainer();
        Player pl = e.getPlayer();

        String egg = pdc.get(p.K_EGG, PersistentDataType.STRING);
        if (egg != null) {
            e.setCancelled(true);
            if (ac != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null || !p.breeds.containsKey(egg)) return;
            Location loc = e.getClickedBlock().getRelative(e.getBlockFace()).getLocation().add(0.5, 0, 0.5);
            consumeOne(pl);
            ChickenData d = p.newChicken(pl, egg);
            p.spawnPet(loc, d);
            loc.getWorld().spawnParticle(Particle.CLOUD, loc.clone().add(0, 0.4, 0), 15, 0.25, 0.25, 0.25, 0.02);
            loc.getWorld().playSound(loc, Sound.ENTITY_CHICKEN_EGG, 1f, 1f);
            p.msg(pl, "&aTrứng nở! Gà &6" + d.name + " &7(" + Util.r2(d.weight) + "kg · Hạng " + p.className(d.weight) + ", Lực " + d.luc
                    + " Tốc " + d.toc + " Gan " + d.gan + " Bền " + d.ben + "). &aBấm chuột phải vào gà để chăm sóc.");
            return;
        }
        if (pdc.has(p.K_CHICKEN, PersistentDataType.STRING)) {
            e.setCancelled(true);
            if (!pl.isSneaking()) {
                p.msg(pl, "&eNgồi xuống + chuột phải để thả gà.");
                return;
            }
            Location loc = (ac == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null)
                    ? e.getClickedBlock().getRelative(e.getBlockFace()).getLocation().add(0.5, 0, 0.5)
                    : pl.getLocation();
            release(pl, loc);
        }
    }

    /** Thả gà đang cầm trên tay xuống đất; người thả trở thành chủ gà. */
    private void release(Player pl, Location loc) {
        ChickenData d = p.heldChicken(pl.getInventory().getItemInMainHand());
        if (d == null) {
            p.msg(pl, "&cVật phẩm gà này không còn hợp lệ.");
            pl.getInventory().setItemInMainHand(null);
            return;
        }
        pl.getInventory().setItemInMainHand(null);
        d.owner = pl.getUniqueId();
        d.ownerName = pl.getName();
        p.spawnPet(loc, d);
        p.models.play(Bukkit.getEntity(d.entityId), "crow");
        p.msg(pl, "&aĐã thả gà &6" + d.name + "&a xuống.");
    }

    @EventHandler
    public void onEntity(PlayerInteractEntityEvent e) {
        Entity en = e.getRightClicked();
        Player pl = e.getPlayer();
        PersistentDataContainer pdc = en.getPersistentDataContainer();
        ItemStack main = pl.getInventory().getItemInMainHand();
        if (p.isChickenItem(main) || p.isEggItem(main)) e.setCancelled(true);

        boolean pet = pdc.has(p.K_CHICKEN, PersistentDataType.STRING);
        boolean fighter = pdc.has(p.K_FIGHT, PersistentDataType.STRING);
        boolean dealer = pdc.has(p.K_DEALER, PersistentDataType.STRING);
        if (!pet && !fighter && !dealer) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;

        if (dealer) {
            Arena a = p.arenas.get(pdc.get(p.K_DEALER, PersistentDataType.STRING));
            if (a != null) p.gui.openArena(pl, a);
            return;
        }
        if (fighter) {
            Arena a = p.arenas.get(pdc.get(p.K_FIGHT, PersistentDataType.STRING));
            if (a != null) p.gui.openBet(pl, a);
            return;
        }
        // gà nuôi
        if (p.isChickenItem(main) && pl.isSneaking()) {
            release(pl, en.getLocation());
            return;
        }
        ChickenData d;
        try {
            d = p.store.chickens.get(UUID.fromString(pdc.get(p.K_CHICKEN, PersistentDataType.STRING)));
        } catch (IllegalArgumentException ex) {
            d = null;
        }
        if (d == null || d.state != ChickenData.State.WORLD || !en.getUniqueId().equals(d.entityId)) {
            p.models.detach(en);
            en.remove(); // bản sao thừa hoặc gà đã bị xoá
            return;
        }
        if (pl.isSneaking()) {
            if (!d.owner.equals(pl.getUniqueId())) {
                p.msg(pl, "&cĐây không phải gà của bạn.");
                return;
            }
            if (!main.getType().isAir()) {
                p.msg(pl, "&eHãy để tay chính trống để cầm gà lên.");
                return;
            }
            p.models.detach(en);
            en.remove();
            p.holdChicken(pl, d);
            p.msg(pl, "&aĐã cầm gà &6" + d.name + "&a lên tay. Đem tới sới để đăng ký, hoặc ngồi + chuột phải để thả xuống.");
            return;
        }
        p.gui.openCare(pl, d);
    }

    @EventHandler
    public void onDrop(EntityDropItemEvent e) {
        if (!(e.getEntity() instanceof Chicken c)) return;
        PersistentDataContainer pdc = c.getPersistentDataContainer();
        if (pdc.has(p.K_CHICKEN, PersistentDataType.STRING) || pdc.has(p.K_FIGHT, PersistentDataType.STRING)) e.setCancelled(true);
    }

    @EventHandler
    public void onDispense(BlockDispenseEvent e) {
        if (p.isChickenItem(e.getItem()) || p.isEggItem(e.getItem())) e.setCancelled(true);
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) {
            PersistentDataContainer pdc = en.getPersistentDataContainer();
            if (pdc.has(p.K_FIGHT, PersistentDataType.STRING) && !p.fightEntities.contains(en.getUniqueId())) {
                en.remove();
                continue;
            }
            String id = pdc.get(p.K_CHICKEN, PersistentDataType.STRING);
            if (id != null && en instanceof Chicken) {
                ChickenData d = null;
                try {
                    d = p.store.chickens.get(UUID.fromString(id));
                } catch (IllegalArgumentException ignored) {
                }
                if (d == null || d.state != ChickenData.State.WORLD || !en.getUniqueId().equals(d.entityId)) en.remove();
                else Bukkit.getScheduler().runTaskLater(p, () -> p.attachPet(en), 5L);
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player pl = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(p, () -> {
            if (pl.isOnline()) p.deliverPending(pl);
        }, 40L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        p.onQuit(e.getPlayer());
    }
}
