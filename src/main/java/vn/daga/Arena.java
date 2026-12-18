package vn.daga;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Villager;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

public final class Arena {
    public enum Type {
        PVP("Đá gà người chơi (1v1)"), VIRTUAL("Gà ảo cho người xem cược"), PVE("Đá với gà ảo của sới");
        public final String label;

        Type(String l) {
            label = l;
        }
    }

    public record QEntry(UUID chicken, long at) {}

    private final DaGa p;
    public final String name;
    public Type type;
    public Location center, holo, dealer;
    public double radius = 5;       // bán kính vòng tròn nhỏ nhất nằm trong sới (dùng cho di chuyển)
    public double hx = 5, hz = 5;   // nửa cạnh theo trục x và z

    public void setHalf(double hx, double hz) {
        this.hx = hx;
        this.hz = hz;
        this.radius = Math.min(hx, hz);
    }

    public int minX() {
        return (int) Math.floor(center.getX() - hx);
    }

    public int maxX() {
        return (int) Math.ceil(center.getX() + hx) - 1;
    }

    public int minZ() {
        return (int) Math.floor(center.getZ() - hz);
    }

    public int maxZ() {
        return (int) Math.ceil(center.getZ() + hz) - 1;
    }
    public boolean enabled;
    public String display = "";   // tên hiển thị có màu (rỗng = dùng tên sới)

    /** Tên có màu để hiện cho người chơi. */
    public String title() {
        return display == null || display.isEmpty() ? "&6" + name : display;
    }
    public Match match;
    public final List<QEntry> queue = new ArrayList<>();
    public long nextVirtualAt;
    public int matchCounter;
    private int tickN;
    private UUID holoId, dealerId;

    public Arena(DaGa p, String name, Type type, Location center) {
        this.p = p;
        this.name = name;
        this.type = type;
        this.center = center.clone();
        this.holo = center.clone().add(0, 2.5, 0);
        this.dealer = center.clone().add(radius + 1.5, 0, 0);
    }

    public static Arena load(DaGa p, String name, ConfigurationSection s) {
        Location c = Store.locFromString(s.getString("center"));
        if (c == null) return null;
        Arena a = new Arena(p, name, Type.valueOf(s.getString("type", "PVP")), c);
        double r0 = s.getDouble("radius", 5);
        a.setHalf(s.getDouble("hx", r0), s.getDouble("hz", r0));
        Location h = Store.locFromString(s.getString("holo"));
        if (h != null) a.holo = h;
        Location d = Store.locFromString(s.getString("dealer"));
        if (d != null) a.dealer = d;
        a.enabled = s.getBoolean("enabled", false);
        a.display = s.getString("display", "");
        return a;
    }

    public void save(ConfigurationSection s) {
        s.set("type", type.name());
        s.set("radius", radius);
        s.set("hx", hx);
        s.set("hz", hz);
        s.set("enabled", enabled);
        s.set("display", display);
        s.set("center", Store.locToString(center));
        s.set("holo", Store.locToString(holo));
        s.set("dealer", Store.locToString(dealer));
    }

    // ---------------------------------------------------------------- điều khiển

    public void start() {
        enabled = true;
        nextVirtualAt = System.currentTimeMillis() + p.getConfig().getLong("virtual.first-delay-seconds", 30) * 1000L;
        p.store.dirty = true;
    }

    public void stop() {
        enabled = false;
        if (match != null) match.abort("sới đóng");
        returnQueue("sới đóng");
        removeDisplay();
        p.store.dirty = true;
    }

    public void removeEntities() {
        removeDisplay();
        Entity d = dealerId == null ? null : Bukkit.getEntity(dealerId);
        if (d != null) d.remove();
        dealerId = null;
    }

    private void removeDisplay() {
        Entity h = holoId == null ? null : Bukkit.getEntity(holoId);
        if (h != null) h.remove();
        holoId = null;
    }

    private void returnQueue(String why) {
        for (QEntry q : new ArrayList<>(queue)) {
            ChickenData d = p.store.chickens.get(q.chicken());
            if (d != null) {
                p.deliver(d);
                p.msg(Bukkit.getPlayer(d.owner), "&eGà &f" + d.name + " &eđược trả về (" + why + ").");
            }
        }
        queue.clear();
    }

    public boolean inQueue(UUID chicken) {
        for (QEntry q : queue) if (q.chicken().equals(chicken)) return true;
        return false;
    }

    public void leaveQueue(Player pl) {
        for (Iterator<QEntry> it = queue.iterator(); it.hasNext(); ) {
            QEntry q = it.next();
            ChickenData d = p.store.chickens.get(q.chicken());
            if (d != null && d.owner.equals(pl.getUniqueId())) {
                it.remove();
                p.deliver(d);
                p.msg(pl, "&eĐã rút gà &f" + d.name + " &ekhỏi hàng chờ.");
            }
        }
    }

    public void removeFromQueueSilently(UUID chicken) {
        queue.removeIf(q -> q.chicken().equals(chicken));
    }

    /** Trả về thông báo lỗi hoặc null nếu thành công. Gọi sau khi đã kiểm tra gà đang cầm trên tay. */
    public String enqueue(Player pl, ChickenData d) {
        if (!enabled) return "Sới này đang đóng.";
        if (type == Type.VIRTUAL) return "Sới này chỉ để xem và cược.";
        var c = p.getConfig();
        if (d.restTicks > 0) return "Gà đang nghỉ hồi sức, còn khoảng " + (d.restTicks / 1200 + 1) + " phút.";
        if (d.sick) return "Gà đang bệnh, hãy chữa bệnh trước.";
        if (d.hunger < c.getDouble("care.min-hunger-to-fight", 30)) return "Gà đang đói, hãy cho ăn trước.";
        if (d.health < c.getDouble("care.min-health-to-fight", 50)) return "Gà quá yếu, hãy để gà hồi sức khoẻ.";
        if (queue.size() >= c.getInt("match.queue-max", 8)) return "Hàng chờ đã đầy.";
        for (QEntry q : queue) {
            ChickenData o = p.store.chickens.get(q.chicken());
            if (o != null && o.owner.equals(pl.getUniqueId())) return "Bạn đã có một gà trong hàng chờ.";
        }
        pl.getInventory().setItemInMainHand(null);
        d.state = ChickenData.State.QUEUED;
        d.token = "";
        d.arena = name;
        d.queuedAt = System.currentTimeMillis();
        queue.add(new QEntry(d.id, d.queuedAt));
        p.store.dirty = true;
        return null;
    }

    // ---------------------------------------------------------------- vòng lặp

    public void tick() {
        if (!enabled || center.getWorld() == null) return;
        if (match != null) {
            match.tick();
            if (tickN++ % 20 == 0) {
                ensureEntities();
                refreshDisplay();
            }
            return;
        }
        if (tickN++ % 20 != 0) return;
        ensureEntities();
        expireQueue();
        trySchedule();
        refreshDisplay();
    }

    private void expireQueue() {
        long timeout = p.getConfig().getLong("match.queue-timeout-minutes", 10) * 60_000L;
        long now = System.currentTimeMillis();
        for (QEntry q : new ArrayList<>(queue)) {
            if (now - q.at() > timeout) {
                queue.remove(q);
                ChickenData d = p.store.chickens.get(q.chicken());
                if (d != null) {
                    p.deliver(d);
                    p.msg(Bukkit.getPlayer(d.owner), "&eKhông có đối thủ, gà &f" + d.name + " &eđược trả về.");
                }
            }
        }
    }

    private void trySchedule() {
        long now = System.currentTimeMillis();
        long interval = p.getConfig().getLong("virtual.interval-minutes", 30) * 60_000L;
        if (type == Type.PVE) {
            if (!queue.isEmpty()) {
                QEntry q = queue.remove(0);
                ChickenData d = p.store.chickens.get(q.chicken());
                if (d == null) return;
                Fighter red = Fighter.of(p, d);
                Fighter blue = p.virtualFor(d);
                begin(Match.Kind.PVE, red, blue);
            }
            return;
        }
        if (type == Type.PVP && pairQueue()) return;
        boolean virtualOk = type == Type.VIRTUAL
                || (type == Type.PVP && queue.isEmpty() && p.getConfig().getBoolean("virtual.pvp-arena-idle-virtual", true));
        if (virtualOk && now >= nextVirtualAt) {
            Fighter[] v = p.virtualPair();
            nextVirtualAt = now + interval;
            begin(Match.Kind.VIRTUAL, v[0], v[1]);
        }
    }

    private boolean pairQueue() {
        var c = p.getConfig();
        double maxW = c.getDouble("match.max-weight-diff", 0.2), maxP = c.getDouble("match.max-power-diff", 0.15);
        for (int i = 0; i < queue.size(); i++) {
            for (int j = i + 1; j < queue.size(); j++) {
                ChickenData x = p.store.chickens.get(queue.get(i).chicken());
                ChickenData y = p.store.chickens.get(queue.get(j).chicken());
                if (x == null || y == null || x.owner.equals(y.owner)) continue;
                if (p.weightClass(x.weight) != p.weightClass(y.weight)) continue;
                if (Math.abs(x.weight - y.weight) > maxW) continue;
                double px = x.power(), py = y.power();
                if (Math.abs(px - py) / Math.max(px, py) > maxP) continue;
                queue.remove(j);
                queue.remove(i);
                begin(Match.Kind.PVP, Fighter.of(p, x), Fighter.of(p, y));
                return true;
            }
        }
        return false;
    }

    private void begin(Match.Kind kind, Fighter red, Fighter blue) {
        match = new Match(p, this, kind, red, blue);
        match.start();
    }

    // ---------------------------------------------------------------- hiển thị

    public void ensureEntities() {
        World w = center.getWorld();
        if (w == null) return;
        if (dealer != null && w.isChunkLoaded(dealer.getBlockX() >> 4, dealer.getBlockZ() >> 4)) {
            Entity e = dealerId == null ? null : Bukkit.getEntity(dealerId);
            if (e == null || !e.isValid()) {
                Villager found = null;
                for (Entity n : w.getNearbyEntities(dealer, 3, 3, 3)) {
                    if (n instanceof Villager v && name.equals(v.getPersistentDataContainer().get(p.K_DEALER, PersistentDataType.STRING))) {
                        if (found == null) found = v;
                        else v.remove();
                    }
                }
                if (found == null) {
                    found = w.spawn(dealer, Villager.class, v -> {
                        v.setAI(false);
                        v.setInvulnerable(true);
                        v.setSilent(true);
                        v.setPersistent(true);
                        v.setRemoveWhenFarAway(false);
                        v.setProfession(Villager.Profession.FARMER);
                        v.customName(Util.c("&6&lChủ Sới &r" + title()));
                        v.setCustomNameVisible(true);
                        v.getPersistentDataContainer().set(p.K_DEALER, PersistentDataType.STRING, name);
                    });
                }
                dealerId = found.getUniqueId();
            }
        }
    }

    public void refreshDisplay() {
        World w = holo == null ? null : holo.getWorld();
        if (w == null || !w.isChunkLoaded(holo.getBlockX() >> 4, holo.getBlockZ() >> 4)) return;
        Location at = holo.clone().add(0, p.getConfig().getDouble("display.holo-height", 1.2), 0);
        List<String> lines;
        if (match != null) lines = match.holoLines();
        else {
            lines = new ArrayList<>();
            lines.add(display.isEmpty() ? "&6&l== SỚI " + name.toUpperCase() + " ==" : "&8&l« &r" + display + " &8&l»");
            lines.add("&7" + type.label);
            if (type == Type.PVP) lines.add("&fHàng chờ: &e" + queue.size() + " gà");
            if (type == Type.PVE) lines.add("&fHàng chờ: &e" + queue.size() + " gà &7· gà ảo luôn sẵn sàng");
            if (type != Type.PVE && (type == Type.VIRTUAL || queue.isEmpty()))
                lines.add("&7Trận gà ảo kế tiếp: &f" + Util.mmss((int) Math.max(0, (nextVirtualAt - System.currentTimeMillis()) / 50)));
            if (type != Type.VIRTUAL) lines.add("&7Bấm Chủ sới để đăng ký gà đá");
        }
        List<Component> comps = new ArrayList<>();
        for (String s : lines) comps.add(Util.c(s));
        Component text = Component.join(JoinConfiguration.newlines(), comps);

        TextDisplay td = holoId == null ? null : (Bukkit.getEntity(holoId) instanceof TextDisplay t ? t : null);
        if (td == null || !td.isValid()) {
            for (Entity n : w.getNearbyEntities(at, 3, 3, 3)) {
                if (n instanceof TextDisplay t && name.equals(t.getPersistentDataContainer().get(p.K_HOLO, PersistentDataType.STRING))) {
                    if (td == null) td = t;
                    else t.remove();
                }
            }
            if (td == null) {
                td = w.spawn(at, TextDisplay.class, t -> {
                    t.setBillboard(Display.Billboard.CENTER);
                    t.setPersistent(false);
                    t.setLineWidth(600);
                    t.setBackgroundColor(Color.fromARGB(80, 0, 0, 0));
                    t.getPersistentDataContainer().set(p.K_HOLO, PersistentDataType.STRING, name);
                });
            }
            holoId = td.getUniqueId();
        } else if (td.getLocation().distanceSquared(at) > 0.01) {
            td.teleport(at);
        }
        Util.scale(td, (float) p.getConfig().getDouble("display.holo-scale", 1.0));
        td.text(text);
    }
}
