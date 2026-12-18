package vn.daga;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.*;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.*;

public final class DaGa extends JavaPlugin {
    public Economy eco;
    public Store store;
    public Gui gui;
    public Zones zones;
    public Wand wand;
    public ModelAdapter models = new NoModel();
    public final Map<String, Arena> arenas = new LinkedHashMap<>();
    public final Map<String, Breed> breeds = new LinkedHashMap<>();
    public final Set<UUID> fightEntities = new HashSet<>();
    public final Random rnd = new Random();
    public NamespacedKey K_EGG, K_CHICKEN, K_TOKEN, K_FIGHT, K_DEALER, K_HOLO, K_MEAT, K_WAND, K_GACHA;
    public Team teamRed, teamBlue;
    private UUID bxhId;

    // ------------------------------------------------------------------ vòng đời

    @Override
    public void onEnable() {
        saveDefaultConfig();
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            getLogger().severe("Không tìm thấy plugin kinh tế qua Vault (cần EssentialsX hoặc tương tự). Tắt DaGa.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        eco = rsp.getProvider();

        K_EGG = new NamespacedKey(this, "egg");
        K_CHICKEN = new NamespacedKey(this, "chicken");
        K_TOKEN = new NamespacedKey(this, "token");
        K_FIGHT = new NamespacedKey(this, "fight");
        K_DEALER = new NamespacedKey(this, "dealer");
        K_HOLO = new NamespacedKey(this, "holo");
        K_MEAT = new NamespacedKey(this, "meat");
        K_WAND = new NamespacedKey(this, "wand");
        K_GACHA = new NamespacedKey(this, "gacha");

        loadBreeds();
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        teamRed = sb.getTeam("dgRed") != null ? sb.getTeam("dgRed") : sb.registerNewTeam("dgRed");
        teamRed.color(NamedTextColor.RED);
        teamBlue = sb.getTeam("dgBlue") != null ? sb.getTeam("dgBlue") : sb.registerNewTeam("dgBlue");
        teamBlue.color(NamedTextColor.BLUE);

        store = new Store(this);
        store.load();
        recover();

        for (var e : store.loadArenaSections().entrySet()) {
            try {
                Arena a = Arena.load(this, e.getKey(), e.getValue());
                if (a != null) {
                    arenas.put(a.name, a);
                    if (a.enabled) a.start();
                }
            } catch (Exception ex) {
                getLogger().warning("Không nạp được sới " + e.getKey() + ": " + ex.getMessage());
            }
        }

        if (getConfig().getBoolean("model.enabled", true) && Bukkit.getPluginManager().isPluginEnabled("BetterModel")) {
            try {
                models = new BetterModelAdapter(this);
                getLogger().info("Đã nối BetterModel: gà sẽ hiển thị bằng model.");
            } catch (Throwable t) {
                getLogger().warning("Không nối được BetterModel, dùng gà vanilla: " + t);
            }
        }
        gui = new Gui(this);
        zones = new Zones(this);
        wand = new Wand(this);
        getServer().getPluginManager().registerEvents(new Events(this), this);
        getServer().getPluginManager().registerEvents(gui, this);
        getServer().getPluginManager().registerEvents(wand, this);
        getServer().getPluginManager().registerEvents(new Gacha(this), this);
        Commands cmd = new Commands(this);
        PluginCommand pc = getCommand("dg");
        if (pc != null) {
            pc.setExecutor(cmd);
            pc.setTabCompleter(cmd);
        }

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Arena a : arenas.values()) {
                try {
                    a.tick();
                } catch (Exception ex) {
                    getLogger().log(java.util.logging.Level.WARNING, "Lỗi sới " + a.name, ex);
                    if (a.match != null) a.match.abort("lỗi hệ thống");
                }
            }
        }, 20L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, this::tickChickens, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, () -> store.saveIfDirty(), 600L, 600L);
        Bukkit.getScheduler().runTaskTimer(this, this::updateBxh, 100L, 1200L);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            for (World w : Bukkit.getWorlds()) for (Chicken c : w.getEntitiesByClass(Chicken.class)) attachPet(c);
        }, 100L);
        Bukkit.getScheduler().runTask(this, () -> {
            for (World w : Bukkit.getWorlds())
                for (Chicken c : w.getEntitiesByClass(Chicken.class)) attachPet(c);
        });
        getLogger().info("DaGa đã bật: " + breeds.size() + " giống gà, " + arenas.size() + " sới.");
    }

    @Override
    public void onDisable() {
        if (store == null) return;
        for (Arena a : arenas.values()) {
            if (a.match != null) a.match.abort("server tắt");
            a.removeEntities();
        }
        store.saveNow();
    }

    /** Sau sập server: hoàn cược dang dở, trả gà đang đá hoặc đang chờ. */
    private void recover() {
        int refunded = 0;
        for (List<Bet> list : store.bets.values()) {
            for (Bet b : list) {
                deposit(b.player, b.amount);
                refunded++;
            }
        }
        if (refunded > 0) getLogger().warning("Đã hoàn " + refunded + " cược dang dở từ lần chạy trước.");
        store.bets.clear();
        store.saveBets();
        for (ChickenData d : store.chickens.values()) {
            if (d.state == ChickenData.State.FIGHTING || d.state == ChickenData.State.QUEUED) {
                d.state = ChickenData.State.PENDING;
                d.arena = "";
            }
        }
        store.dirty = true;
    }

    public void loadBreeds() {
        breeds.clear();
        ConfigurationSection s = getConfig().getConfigurationSection("breeds");
        if (s == null) return;
        for (String k : s.getKeys(false)) breeds.put(k, new Breed(k, s.getConfigurationSection(k)));
    }

    // ------------------------------------------------------------------ tiện ích

    public String prefix() {
        return getConfig().getString("prefix", "&6[ĐáGà] &f");
    }

    public void msg(Player p, String s) {
        if (p != null) p.sendMessage(Util.c(prefix() + s));
    }

    public boolean charge(Player p, long amount) {
        if (amount <= 0) return true;
        if (!eco.has(p, amount)) return false;
        return eco.withdrawPlayer(p, amount).transactionSuccess();
    }

    public void deposit(UUID u, long amount) {
        if (amount > 0) eco.depositPlayer(Bukkit.getOfflinePlayer(u), amount);
    }

    public long price(String breed) {
        Breed b = breeds.get(breed);
        return b == null ? 0 : b.price;
    }

    public int weightClass(double w) {
        List<Double> l = getConfig().getDoubleList("weight.class-limits");
        double a = l.size() > 0 ? l.get(0) : 2.5, b = l.size() > 1 ? l.get(1) : 3.3;
        return w < a ? 0 : w <= b ? 1 : 2;
    }

    public String className(double w) {
        return new String[]{"Nhẹ", "Trung", "Nặng"}[weightClass(w)];
    }

    public double levelBonus(ChickenData d) {
        int cap = getConfig().getInt("care.stat-cap", 60);
        double frac = Util.clamp((d.power() - 60.0) / Math.max(1, cap * 4 - 60.0), 0, 1);
        return frac * getConfig().getDouble("rewards.level-bonus-max", 0.2);
    }

    public long rollRest(double mult) {
        double lo = getConfig().getDouble("rest.min-days", 1), hi = getConfig().getDouble("rest.max-days", 2);
        return (long) ((lo + rnd.nextDouble() * Math.max(0, hi - lo)) * 24000 * mult);
    }

    public String randomName() {
        List<String> n = getConfig().getStringList("virtual.names");
        return n.isEmpty() ? "Chiến Kê" : n.get(rnd.nextInt(n.size()));
    }

    public Breed randomBreed() {
        List<Breed> l = new ArrayList<>(breeds.values());
        return l.get(rnd.nextInt(l.size()));
    }

    // ------------------------------------------------------------------ gà

    public ChickenData newChicken(Player owner, String breedId) {
        Breed b = breeds.get(breedId);
        ChickenData d = new ChickenData();
        d.id = UUID.randomUUID();
        d.owner = owner.getUniqueId();
        d.ownerName = owner.getName();
        d.breed = breedId;
        d.name = randomName();
        d.weight = b.rollWeight(rnd);
        d.luc = b.rollStat(0, rnd);
        d.toc = b.rollStat(1, rnd);
        d.gan = b.rollStat(2, rnd);
        d.ben = b.rollStat(3, rnd);
        store.chickens.put(d.id, d);
        store.dirty = true;
        return d;
    }

    public ItemStack eggItem(String breedId, int amount) {
        Breed b = breeds.get(breedId);
        ItemStack it = Util.item(b.egg, "&6Trứng " + b.name, "&7Đặt xuống đất để gà nở.", "&7Mỗi gà có chỉ số và cân nặng riêng.");
        it.editMeta(m -> m.getPersistentDataContainer().set(K_EGG, PersistentDataType.STRING, breedId));
        it.setAmount(amount);
        return it;
    }

    public ItemStack chickenItem(ChickenData d) {
        Breed b = breeds.get(d.breed);
        String bn = b == null ? d.breed : b.name;
        ItemStack it = Util.item(Material.CHICKEN_SPAWN_EGG, "&6" + d.name + " &7(" + bn + ")",
                "&7Cân nặng: &f" + Util.r2(d.weight) + "kg &7(Hạng " + className(d.weight) + ")",
                "&7Lực &f" + d.luc + " &7Tốc &f" + d.toc + " &7Gan &f" + d.gan + " &7Bền &f" + d.ben,
                "&7Thắng/Thua: &f" + d.wins + "/" + d.losses,
                "&8Ngồi + chuột phải để thả gà xuống");
        it.editMeta(m -> {
            m.getPersistentDataContainer().set(K_CHICKEN, PersistentDataType.STRING, d.id.toString());
            m.getPersistentDataContainer().set(K_TOKEN, PersistentDataType.STRING, d.token);
        });
        return it;
    }

    /** Trả về dữ liệu gà nếu vật phẩm hợp lệ (đúng mã, gà đang ở trạng thái cầm). */
    public ChickenData heldChicken(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        var pdc = it.getItemMeta().getPersistentDataContainer();
        String id = pdc.get(K_CHICKEN, PersistentDataType.STRING);
        String tk = pdc.get(K_TOKEN, PersistentDataType.STRING);
        if (id == null || tk == null) return null;
        ChickenData d;
        try {
            d = store.chickens.get(UUID.fromString(id));
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (d == null || d.state != ChickenData.State.HELD || tk.isEmpty() || !tk.equals(d.token)) return null;
        return d;
    }

    public boolean isChickenItem(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(K_CHICKEN, PersistentDataType.STRING);
    }

    public boolean isEggItem(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(K_EGG, PersistentDataType.STRING);
    }

    public void newToken(ChickenData d) {
        d.token = UUID.randomUUID().toString().substring(0, 8);
    }

    public void giveChicken(Player p, ChickenData d) {
        d.state = ChickenData.State.HELD;
        d.entityId = null;
        d.arena = "";
        newToken(d);
        for (ItemStack left : p.getInventory().addItem(chickenItem(d)).values())
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        store.dirty = true;
    }

    public void holdChicken(Player p, ChickenData d) {
        d.state = ChickenData.State.HELD;
        d.entityId = null;
        d.arena = "";
        newToken(d);
        p.getInventory().setItemInMainHand(chickenItem(d));
        store.dirty = true;
    }

    /** Giao gà về cho chủ: trong túi nếu online, nếu không thì chờ khi đăng nhập. */
    public void deliver(ChickenData d) {
        Player o = Bukkit.getPlayer(d.owner);
        if (o != null) giveChicken(o, d);
        else {
            d.state = ChickenData.State.PENDING;
            d.entityId = null;
            d.arena = "";
        }
        store.dirty = true;
    }

    public ItemStack meatItem(String name) {
        ItemStack it = Util.item(Material.COOKED_CHICKEN, "&6Thịt Gà Chiến &f" + name, "&7Gà đã thua trong sới.");
        it.editMeta(m -> m.getPersistentDataContainer().set(K_MEAT, PersistentDataType.STRING, "1"));
        return it;
    }

    public void deliverMeat(UUID owner, String name) {
        Player o = Bukkit.getPlayer(owner);
        if (o == null) {
            store.pendingMeat.add(owner + "|" + name);
            return;
        }
        for (ItemStack left : o.getInventory().addItem(meatItem(name)).values())
            o.getWorld().dropItemNaturally(o.getLocation(), left);
    }

    public void deliverPending(Player p) {
        for (ChickenData d : new ArrayList<>(store.chickens.values())) {
            if (d.owner.equals(p.getUniqueId()) && d.state == ChickenData.State.PENDING) {
                giveChicken(p, d);
                msg(p, "&aGà &f" + d.name + " &ađã được trả về túi của bạn.");
            }
        }
        for (Iterator<String> it = store.pendingMeat.iterator(); it.hasNext(); ) {
            String s = it.next();
            String[] a = s.split("\\|", 2);
            if (a[0].equals(p.getUniqueId().toString())) {
                it.remove();
                for (ItemStack left : p.getInventory().addItem(meatItem(a.length > 1 ? a[1] : "")).values())
                    p.getWorld().dropItemNaturally(p.getLocation(), left);
                msg(p, "&eBạn nhận được thịt gà từ trận đấu trước.");
            }
        }
        store.dirty = true;
    }

    public void onQuit(Player p) {
        for (ChickenData d : store.chickens.values()) {
            if (d.owner.equals(p.getUniqueId()) && d.state == ChickenData.State.QUEUED) {
                for (Arena a : arenas.values()) a.removeFromQueueSilently(d.id);
                d.state = ChickenData.State.PENDING;
                d.arena = "";
            }
        }
        store.dirty = true;
    }

    public Component petName(ChickenData d) {
        return Util.c("&e" + d.name + " &7(" + Util.r2(d.weight) + "kg · " + className(d.weight) + ")");
    }

    public void refreshPetName(ChickenData d) {
        if (d.entityId == null) return;
        Entity e = Bukkit.getEntity(d.entityId);
        if (e instanceof Chicken c) c.customName(petName(d));
    }

    public Chicken spawnChicken(Location loc, String breedId, Component name, UUID chickenId, String fightArena) {
        Breed b = breeds.get(breedId);
        Chicken c = loc.getWorld().spawn(loc, Chicken.class, e -> {
            e.setAI(false);
            e.setInvulnerable(true);
            e.setPersistent(fightArena == null);
            e.setRemoveWhenFarAway(false);
            e.setAdult();
            e.setAgeLock(true);
            e.setCollidable(false);
            e.customName(name);
            e.setCustomNameVisible(true);
            var pdc = e.getPersistentDataContainer();
            if (chickenId != null) pdc.set(K_CHICKEN, PersistentDataType.STRING, chickenId.toString());
            if (fightArena != null) pdc.set(K_FIGHT, PersistentDataType.STRING, fightArena);
        });
        models.attach(c, b == null ? "ga_trang" : b.model);
        return c;
    }

    /** Gắn lại model cho gà nuôi đã có sẵn trong thế giới (sau restart hoặc khi chunk nạp). */
    public void attachPet(Entity en) {
        if (!(en instanceof Chicken)) return;
        String id = en.getPersistentDataContainer().get(K_CHICKEN, PersistentDataType.STRING);
        if (id == null) return;
        try {
            ChickenData d = store.chickens.get(UUID.fromString(id));
            Breed b = d == null ? null : breeds.get(d.breed);
            if (b != null && d.state == ChickenData.State.WORLD && en.getUniqueId().equals(d.entityId)) models.attach(en, b.model);
        } catch (IllegalArgumentException ignored) {
        }
    }

    public Chicken spawnPet(Location loc, ChickenData d) {
        Chicken c = spawnChicken(loc, d.breed, petName(d), d.id, null);
        d.state = ChickenData.State.WORLD;
        d.entityId = c.getUniqueId();
        d.token = "";
        store.dirty = true;
        return c;
    }

    // ------------------------------------------------------------------ gà ảo

    private double[] classRange(int cls) {
        return switch (cls) {
            case 0 -> new double[]{1.8, 2.49};
            case 1 -> new double[]{2.5, 3.3};
            default -> new double[]{3.31, 4.2};
        };
    }

    public Fighter[] virtualPair() {
        Breed b1 = randomBreed(), b2 = randomBreed();
        double[] r = classRange(rnd.nextInt(3));
        double w1 = Util.r2(r[0] + rnd.nextDouble() * (r[1] - r[0]));
        double w2 = Util.r2(Util.clamp(w1 + (rnd.nextDouble() - 0.5) * 0.3, r[0], r[1]));
        int bonus = rnd.nextInt(16);
        double[] s1 = new double[4], s2 = new double[4];
        for (int i = 0; i < 4; i++) {
            s1[i] = b1.rollStat(i, rnd) + bonus;
            s2[i] = s1[i] * (0.92 + rnd.nextDouble() * 0.16);
        }
        String n1 = randomName(), n2 = randomName();
        while (n2.equals(n1) && getConfig().getStringList("virtual.names").size() > 1) n2 = randomName();
        return new Fighter[]{
                Fighter.virt(n1, b1.id, w1, s1[0], s1[1], s1[2], s1[3]),
                Fighter.virt(n2, b2.id, w2, s2[0], s2[1], s2[2], s2[3])};
    }

    /** Gà ảo của sới đá với gà của người chơi: cùng hạng cân, chỉ số theo gà người chơi. */
    public Fighter virtualFor(ChickenData d) {
        Breed b = randomBreed();
        double w = d.weight + (rnd.nextDouble() - 0.5) * 0.2;
        if (weightClass(w) != weightClass(d.weight)) w = d.weight;
        w = Util.r2(w);
        double k = getConfig().getDouble("pve.strength-factor", 1.0);
        return Fighter.virt(randomName(), b.id, w,
                d.luc * k * (0.92 + rnd.nextDouble() * 0.16), d.toc * k * (0.92 + rnd.nextDouble() * 0.16),
                d.gan * k * (0.92 + rnd.nextDouble() * 0.16), d.ben * k * (0.92 + rnd.nextDouble() * 0.16));
    }

    // ------------------------------------------------------------------ định kỳ

    private void tickChickens() {
        double dt = 1.0 / 60.0; // phút mỗi lần chạy (20 giây tick = 1 giây thật)
        var c = getConfig();
        double hungerPerMin = c.getDouble("care.hunger-per-minute", 0.8);
        double regen = c.getDouble("care.health-regen-per-minute", 2.0);
        double sickChance = c.getDouble("care.sick-chance-per-minute", 0.2);
        for (ChickenData d : store.chickens.values()) {
            if (d.restTicks > 0) { // hồi sức vẫn chạy khi chủ offline
                d.restTicks = Math.max(0, d.restTicks - 20);
                store.dirty = true;
            }
            Player o = Bukkit.getPlayer(d.owner);
            if (o == null) continue; // no/sức khoẻ/bệnh đứng yên khi chủ offline
            d.hunger = Math.max(0, d.hunger - hungerPerMin * dt);
            d.mood = Math.max(0, d.mood - 0.3 * dt);
            if (!d.sick && d.hunger < 20 && rnd.nextDouble() < sickChance * dt) {
                d.sick = true;
                msg(o, "&cGà &f" + d.name + " &cđã đói lả và bị bệnh!");
            }
            if (d.sick) d.health = Math.max(1, d.health - 0.5 * dt);
            else if (d.hunger >= 50) d.health = Math.min(100, d.health + regen * dt);
            store.dirty = true;
        }
    }

    public void updateBxh() {
        if (store.bxh == null || store.bxh.getWorld() == null) return;
        World w = store.bxh.getWorld();
        if (!w.isChunkLoaded(store.bxh.getBlockX() >> 4, store.bxh.getBlockZ() >> 4)) return;
        List<ChickenData> top = new ArrayList<>(store.chickens.values());
        top.sort((a, b) -> Integer.compare(b.wins, a.wins));
        List<Component> lines = new ArrayList<>();
        lines.add(Util.c("&6&l== BẢNG XẾP HẠNG CHIẾN KÊ =="));
        int n = 0;
        for (ChickenData d : top) {
            if (d.wins <= 0 || n >= 10) break;
            n++;
            lines.add(Util.c("&e" + n + ". &f" + d.name + " &7(" + d.ownerName + ") &a" + d.wins + " thắng"));
        }
        if (n == 0) lines.add(Util.c("&7Chưa có gà nào thắng trận"));
        Component text = Component.join(JoinConfiguration.newlines(), lines);

        TextDisplay td = bxhId == null ? null : (Bukkit.getEntity(bxhId) instanceof TextDisplay t ? t : null);
        if (td == null || !td.isValid()) {
            for (Entity e : w.getNearbyEntities(store.bxh, 2, 2, 2)) {
                if (e instanceof TextDisplay t && "bxh".equals(t.getPersistentDataContainer().get(K_HOLO, PersistentDataType.STRING))) {
                    if (td == null) td = t;
                    else t.remove();
                }
            }
            if (td == null) {
                td = w.spawn(store.bxh, TextDisplay.class, t -> {
                    t.setBillboard(Display.Billboard.CENTER);
                    t.setPersistent(false);
                    t.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
                    t.getPersistentDataContainer().set(K_HOLO, PersistentDataType.STRING, "bxh");
                });
            }
            bxhId = td.getUniqueId();
        }
        td.text(text);
    }

    public void removeBxh() {
        Entity e = bxhId == null ? null : Bukkit.getEntity(bxhId);
        if (e != null) e.remove();
        bxhId = null;
        store.bxh = null;
        store.dirty = true;
    }
}
