package vn.daga;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Gui implements Listener {
    enum Kind { CARE, BET, ARENA, CONFIRM }

    static final class H implements InventoryHolder {
        final Kind kind;
        UUID chicken;
        String arena;
        Inventory inv;

        H(Kind k) {
            kind = k;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final Material[] CHIP_MAT = {Material.GOLD_NUGGET, Material.GOLD_NUGGET, Material.GOLD_INGOT, Material.GOLD_INGOT,
            Material.EMERALD, Material.DIAMOND, Material.NETHERITE_INGOT, Material.NETHER_STAR, Material.NETHER_STAR};
    private static final Material[] TRAIN_MAT = {Material.IRON_SWORD, Material.FEATHER, Material.BLAZE_POWDER, Material.SHIELD};

    private final DaGa p;
    private final Map<UUID, Long> chip = new HashMap<>();

    public Gui(DaGa p) {
        this.p = p;
    }

    private void fill(Inventory inv) {
        ItemStack g = Util.item(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, g);
    }

    private Inventory make(H h, String title) {
        Inventory inv = Bukkit.createInventory(h, 27, Util.c(title));
        h.inv = inv;
        fill(inv);
        return inv;
    }

    // ================================================================ CHĂM SÓC

    public void openCare(Player pl, ChickenData d) {
        H h = new H(Kind.CARE);
        h.chicken = d.id;
        Inventory inv = make(h, "&8Gà chiến: &6" + d.name);
        drawCare(inv, pl, d);
        pl.openInventory(inv);
    }

    private void drawCare(Inventory inv, Player pl, ChickenData d) {
        fill(inv);
        Breed b = p.breeds.get(d.breed);
        long restMin = d.restTicks <= 0 ? 0 : d.restTicks / 1200 + 1;
        inv.setItem(4, Util.item(Material.FEATHER, "&6" + d.name + " &7(" + (b == null ? d.breed : b.name) + ")",
                "&7Chủ: &f" + d.ownerName,
                "&7Cân nặng: &f" + Util.r2(d.weight) + "kg &7(Hạng " + p.className(d.weight) + ")",
                "&7Lực &f" + d.luc + " &7Tốc &f" + d.toc + " &7Gan &f" + d.gan + " &7Bền &f" + d.ben,
                "&7No: " + Util.bar(d.hunger / 100, 10, "&a", "&8") + " &f" + Math.round(d.hunger) + "%",
                "&7Sức khoẻ: " + Util.bar(d.health / 100, 10, "&c", "&8") + " &f" + Math.round(d.health) + "%",
                "&7Tâm trạng: " + Util.bar(d.mood / 100, 10, "&d", "&8") + " &f" + Math.round(d.mood) + "%",
                "&7Bệnh: " + (d.sick ? "&cĐang bệnh" : "&aKhông"),
                "&7Hồi sức: " + (restMin == 0 ? "&aSẵn sàng" : "&ecòn ~" + restMin + " phút"),
                "&7Thắng/Thua: &f" + d.wins + "/" + d.losses));
        if (!d.owner.equals(pl.getUniqueId())) return;
        inv.setItem(10, Util.item(Material.WHEAT, "&aCho ăn", "&7Dùng hạt giống hoặc lúa mì trong túi.", "&7Ăn nhiều thì tăng cân."));
        inv.setItem(12, Util.item(Material.HONEY_BOTTLE, "&dVuốt ve", "&7Tăng tâm trạng của gà."));
        inv.setItem(14, Util.item(Material.GOLDEN_APPLE, "&cChữa bệnh", "&7Chữa bệnh và hồi sức khoẻ.",
                "&7Phí: &e" + Util.money(p.getConfig().getLong("care.heal-cost", 50000))));
        long cost = p.getConfig().getLong("care.train-cost", 20000);
        for (int i = 0; i < 4; i++) {
            inv.setItem(19 + i, Util.item(TRAIN_MAT[i], "&6Tập " + Breed.STAT_NAMES[i].toLowerCase() + " &7(" + d.stat(i) + "/"
                            + p.getConfig().getInt("care.stat-cap", 60) + ")",
                    "&7Phí: &e" + Util.money(cost), "&7Tập làm gà sụt cân và đói thêm."));
        }
        inv.setItem(26, Util.item(Material.BARRIER, "&7Đóng"));
    }

    private void careClick(Player pl, H h, int slot) {
        ChickenData d = p.store.chickens.get(h.chicken);
        if (d == null || !d.owner.equals(pl.getUniqueId())) return;
        String res = null;
        switch (slot) {
            case 10 -> res = feed(pl, d);
            case 12 -> res = pet(d);
            case 14 -> res = heal(pl, d);
            case 19, 20, 21, 22 -> res = train(pl, d, slot - 19);
            case 26 -> {
                pl.closeInventory();
                return;
            }
            default -> {
            }
        }
        if (res != null) p.msg(pl, res);
        p.refreshPetName(d);
        p.store.dirty = true;
        drawCare(h.inv, pl, d);
    }

    private String feed(Player pl, ChickenData d) {
        if (d.hunger >= 95) return "&eGà đã no rồi.";
        for (String s : p.getConfig().getStringList("care.foods")) {
            String[] a = s.split(":");
            Material m = Material.matchMaterial(a[0]);
            if (m == null || a.length < 3) continue;
            int idx = pl.getInventory().first(m);
            if (idx < 0) continue;
            ItemStack it = pl.getInventory().getItem(idx);
            if (it == null) continue;
            if (it.getAmount() <= 1) pl.getInventory().setItem(idx, null);
            else it.setAmount(it.getAmount() - 1);
            d.hunger = Math.min(100, d.hunger + Double.parseDouble(a[1]));
            d.weight = Util.r2(Util.clamp(d.weight + Double.parseDouble(a[2]),
                    p.getConfig().getDouble("weight.min", 1.5), p.getConfig().getDouble("weight.max", 5.5)));
            return "&aGà ăn ngon lành! No " + Math.round(d.hunger) + "%, nặng " + Util.r2(d.weight) + "kg.";
        }
        return "&cBạn không có thức ăn (hạt giống hoặc lúa mì) trong túi.";
    }

    private String pet(ChickenData d) {
        long now = System.currentTimeMillis();
        if (now < d.petReadyAt) return "&eGà chưa cần vuốt ve lúc này, chờ " + ((d.petReadyAt - now) / 1000 + 1) + " giây.";
        d.petReadyAt = now + p.getConfig().getLong("care.pet-cooldown-seconds", 60) * 1000L;
        d.mood = Math.min(100, d.mood + 8);
        if (d.entityId != null) {
            Entity e = Bukkit.getEntity(d.entityId);
            if (e != null) e.getWorld().spawnParticle(Particle.HEART, e.getLocation().add(0, 0.8, 0), 4, 0.3, 0.3, 0.3, 0);
        }
        return "&dGà thích được vuốt ve. Tâm trạng " + Math.round(d.mood) + "%.";
    }

    private String heal(Player pl, ChickenData d) {
        if (!d.sick && d.health >= 100) return "&eGà đang khoẻ mạnh.";
        long cost = p.getConfig().getLong("care.heal-cost", 50000);
        if (!p.charge(pl, cost)) return "&cBạn cần " + Util.money(cost) + " để chữa bệnh.";
        d.sick = false;
        d.health = Math.min(100, d.health + 25);
        return "&aĐã chữa bệnh cho gà (−" + Util.money(cost) + "). Sức khoẻ " + Math.round(d.health) + "%.";
    }

    private String train(Player pl, ChickenData d, int st) {
        var c = p.getConfig();
        long now = System.currentTimeMillis();
        if (d.restTicks > 0) return "&cGà đang nghỉ hồi sức, chưa tập được.";
        if (d.sick) return "&cGà đang bệnh.";
        if (d.hunger < 30) return "&cGà đói quá, hãy cho ăn trước.";
        if (d.health < 40) return "&cGà quá yếu để tập.";
        if (now < d.trainReadyAt) return "&eGà còn mệt, chờ " + ((d.trainReadyAt - now) / 1000 + 1) + " giây.";
        int cap = c.getInt("care.stat-cap", 60);
        if (d.stat(st) >= cap) return "&eChỉ số " + Breed.STAT_NAMES[st] + " đã đạt trần.";
        long cost = c.getLong("care.train-cost", 20000);
        if (!p.charge(pl, cost)) return "&cBạn cần " + Util.money(cost) + " để tập luyện.";
        d.setStat(st, d.stat(st) + 1);
        d.weight = Util.r2(Math.max(c.getDouble("weight.min", 1.5), d.weight - c.getDouble("care.train-weight-loss", 0.03)));
        d.hunger = Math.max(0, d.hunger - 15);
        d.health = Math.max(1, d.health - 5);
        d.trainReadyAt = now + c.getLong("care.train-cooldown-seconds", 300) * 1000L;
        return "&a" + Breed.STAT_NAMES[st] + " tăng lên " + d.stat(st) + " (−" + Util.money(cost) + "), cân nặng " + Util.r2(d.weight) + "kg.";
    }

    // ================================================================ CƯỢC

    public void openBet(Player pl, Arena a) {
        if (a.match == null) {
            p.msg(pl, "&eSới này chưa có trận nào.");
            return;
        }
        H h = new H(Kind.BET);
        h.arena = a.name;
        Inventory inv = make(h, "&8Đặt cược - &r" + a.title());
        drawBet(inv, pl, a);
        pl.openInventory(inv);
    }

    private long chipOf(Player pl) {
        List<Long> chips = p.getConfig().getLongList("bet.chips");
        long def = chips.isEmpty() ? 1000 : chips.get(0);
        return chip.getOrDefault(pl.getUniqueId(), def);
    }

    private void drawBet(Inventory inv, Player pl, Arena a) {
        fill(inv);
        Match m = a.match;
        if (m == null) {
            pl.closeInventory();
            return;
        }
        long sel = chipOf(pl);
        String phase = switch (m.phase) {
            case BETTING -> "&aĐang nhận cược";
            case LOCK -> "&cĐã khoá cược";
            case FIGHT -> "&eĐang đá";
            case RESULT -> "&7Đã có kết quả";
        };
        inv.setItem(4, Util.item(Material.PAPER, "&6Sới &r" + a.title() + " &7· Trận #" + m.id, "&7Trạng thái: " + phase,
                "&7Mức cược đang chọn: &e" + Util.money(sel), "&7Cược của bạn: &e" + Util.money(m.myBet(pl))));
        for (int i = 0; i < 2; i++) {
            Fighter x = m.f[i];
            inv.setItem(i == 0 ? 11 : 15, Util.item(i == 0 ? Material.RED_CONCRETE : Material.BLUE_CONCRETE,
                    (i == 0 ? "&c[ĐỎ] " : "&9[XANH] ") + "&f" + x.name,
                    "&7Chủ: &f" + x.ownerName,
                    "&7Cân nặng: &f" + Util.r2(x.weight) + "kg &7(Hạng " + p.className(x.weight) + ")",
                    "&7Lực &f" + Math.round(x.luc) + " &7Tốc &f" + Math.round(x.toc) + " &7Gan &f" + Math.round(x.gan) + " &7Bền &f" + Math.round(x.ben),
                    "&7Kèo: ăn &e" + m.odds[i] + " &7(khả năng thắng ~" + Math.round(m.pwin[i] * 100) + "%)",
                    "&7Tổng cược: &f" + Util.money(m.pool[i]),
                    m.phase == Match.Phase.BETTING ? "&aBấm để cược " + Util.money(sel) : "&8Hết giờ cược"));
        }
        List<Long> chips = p.getConfig().getLongList("bet.chips");
        for (int i = 0; i < Math.min(9, chips.size()); i++) {
            long v = chips.get(i);
            ItemStack it = Util.item(CHIP_MAT[i], (v == sel ? "&a▶ " : "&e") + Util.money(v), "&7Bấm để chọn mức cược này");
            inv.setItem(18 + i, it);
        }
    }

    private void betClick(Player pl, H h, int slot) {
        Arena a = p.arenas.get(h.arena);
        if (a == null || a.match == null) {
            pl.closeInventory();
            return;
        }
        List<Long> chips = p.getConfig().getLongList("bet.chips");
        if (slot >= 18 && slot < 18 + Math.min(9, chips.size())) {
            chip.put(pl.getUniqueId(), chips.get(slot - 18));
        } else if (slot == 11 || slot == 15) {
            int side = slot == 11 ? 0 : 1;
            long amount = chipOf(pl);
            String err = a.match.bet(pl, side, amount);
            if (err != null) p.msg(pl, "&c" + err);
            else p.msg(pl, "&aĐã cược " + Util.money(amount) + " cho " + (side == 0 ? "&cĐỎ" : "&9XANH") + " &a(" + a.match.f[side].name
                    + "). Tổng cược của bạn: " + Util.money(a.match.myBet(pl)));
        } else return;
        drawBet(h.inv, pl, a);
    }

    // ================================================================ MENU SỚI

    public void openArena(Player pl, Arena a) {
        H h = new H(Kind.ARENA);
        h.arena = a.name;
        Inventory inv = make(h, "&8Chủ Sới &r" + a.title());
        inv.setItem(4, Util.item(Material.PAPER, "&6Sới &r" + a.title(), "&7" + a.type.label,
                a.type == Arena.Type.VIRTUAL ? "&7Gà ảo tự đá, người xem đặt cược." : "&7Hàng chờ: &f" + a.queue.size() + " gà",
                a.enabled ? "&aĐang mở" : "&cĐang đóng"));
        boolean betting = a.match != null && a.match.phase == Match.Phase.BETTING;
        inv.setItem(11, Util.item(Material.GOLD_INGOT, "&eĐặt cược xem đá",
                betting ? "&aĐang nhận cược, bấm để mở bảng cược." : (a.match != null ? "&7Trận đang diễn ra, bấm để xem kèo." : "&7Chưa có trận nào.")));
        if (a.type != Arena.Type.VIRTUAL) {
            inv.setItem(13, Util.item(Material.CHICKEN_SPAWN_EGG, "&6Đăng ký gà đá",
                    "&7Cầm gà trên tay (ngồi + chuột phải gà để cầm),", "&7rồi bấm vào đây.",
                    a.type == Arena.Type.PVE ? "&7Gà thua sẽ bị trọng thương, nghỉ lâu hơn." : "&cGà thua sẽ biến thành thịt gà!"));
            inv.setItem(15, Util.item(Material.RED_DYE, "&cRút gà khỏi hàng chờ"));
        }
        pl.openInventory(inv);
    }

    private void arenaClick(Player pl, H h, int slot) {
        Arena a = p.arenas.get(h.arena);
        if (a == null) return;
        if (slot == 11) {
            openBet(pl, a);
        } else if (slot == 13 && a.type != Arena.Type.VIRTUAL) {
            ChickenData d = p.heldChicken(pl.getInventory().getItemInMainHand());
            if (d == null) {
                pl.closeInventory();
                p.msg(pl, "&eHãy cầm gà chiến trên tay (ngồi + chuột phải vào gà) rồi bấm lại.");
                return;
            }
            openConfirm(pl, a, d);
        } else if (slot == 15 && a.type != Arena.Type.VIRTUAL) {
            a.leaveQueue(pl);
            pl.closeInventory();
        }
    }

    private void openConfirm(Player pl, Arena a, ChickenData d) {
        H h = new H(Kind.CONFIRM);
        h.arena = a.name;
        h.chicken = d.id;
        Inventory inv = make(h, "&8Xác nhận đăng ký đá");
        boolean pve = a.type == Arena.Type.PVE;
        inv.setItem(13, Util.item(Material.CHICKEN_SPAWN_EGG, "&6" + d.name + " &7(" + Util.r2(d.weight) + "kg)",
                "&7Sới: &f" + a.name + " &7(" + a.type.label + ")",
                pve ? "&eNếu thua: gà bị trọng thương, nghỉ lâu hơn." : "&cNếu thua: GÀ SẼ BIẾN THÀNH THỊT GÀ, mất hẳn!",
                "&7Nếu thắng: nhận tiền thưởng, gà nghỉ hồi sức."));
        inv.setItem(11, Util.item(Material.LIME_CONCRETE, "&aĐồng ý, đăng ký đá"));
        inv.setItem(15, Util.item(Material.RED_CONCRETE, "&cHuỷ"));
        pl.openInventory(inv);
    }

    private void confirmClick(Player pl, H h, int slot) {
        if (slot == 15) {
            pl.closeInventory();
            return;
        }
        if (slot != 11) return;
        Arena a = p.arenas.get(h.arena);
        ChickenData d = p.heldChicken(pl.getInventory().getItemInMainHand());
        pl.closeInventory();
        if (a == null || d == null || !d.id.equals(h.chicken)) {
            p.msg(pl, "&cGà không còn ở trên tay bạn, đăng ký bị huỷ.");
            return;
        }
        String err = a.enqueue(pl, d);
        if (err != null) p.msg(pl, "&c" + err);
        else p.msg(pl, "&aĐã đăng ký gà &f" + d.name + " &avào sới &6" + a.name + "&a. Chờ ghép trận...");
    }

    // ================================================================ SỰ KIỆN

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof H h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player pl)) return;
        int raw = e.getRawSlot();
        if (raw < 0 || raw >= e.getView().getTopInventory().getSize()) return;
        switch (h.kind) {
            case CARE -> careClick(pl, h, raw);
            case BET -> betClick(pl, h, raw);
            case ARENA -> arenaClick(pl, h, raw);
            case CONFIRM -> confirmClick(pl, h, raw);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof H) e.setCancelled(true);
    }
}
