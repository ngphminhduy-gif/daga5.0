package vn.daga;

import org.bukkit.configuration.ConfigurationSection;

import java.util.UUID;

public final class ChickenData {
    public enum State { WORLD, HELD, QUEUED, FIGHTING, PENDING }

    public UUID id, owner, entityId;
    public String ownerName = "", breed = "", name = "", token = "", arena = "";
    public double weight = 3.0, health = 100, hunger = 100, mood = 60;
    public int luc, toc, gan, ben, wins, losses;
    public boolean sick;
    public long restTicks, trainReadyAt, petReadyAt, queuedAt;
    public State state = State.HELD;

    public int power() {
        return luc + toc + gan + ben;
    }

    public int stat(int i) {
        return switch (i) { case 0 -> luc; case 1 -> toc; case 2 -> gan; default -> ben; };
    }

    public void setStat(int i, int v) {
        switch (i) { case 0 -> luc = v; case 1 -> toc = v; case 2 -> gan = v; default -> ben = v; }
    }

    public void save(ConfigurationSection s) {
        s.set("owner", owner.toString());
        s.set("owner-name", ownerName);
        s.set("breed", breed);
        s.set("name", name);
        s.set("weight", weight);
        s.set("health", health);
        s.set("hunger", hunger);
        s.set("mood", mood);
        s.set("luc", luc);
        s.set("toc", toc);
        s.set("gan", gan);
        s.set("ben", ben);
        s.set("wins", wins);
        s.set("losses", losses);
        s.set("sick", sick);
        s.set("rest", restTicks);
        s.set("state", state.name());
        s.set("entity", entityId == null ? "" : entityId.toString());
        s.set("token", token);
        s.set("arena", arena);
    }

    public static ChickenData load(String key, ConfigurationSection s) {
        ChickenData d = new ChickenData();
        d.id = UUID.fromString(key);
        d.owner = UUID.fromString(s.getString("owner"));
        d.ownerName = s.getString("owner-name", "");
        d.breed = s.getString("breed", "");
        d.name = s.getString("name", "Gà");
        d.weight = s.getDouble("weight", 3.0);
        d.health = s.getDouble("health", 100);
        d.hunger = s.getDouble("hunger", 100);
        d.mood = s.getDouble("mood", 60);
        d.luc = s.getInt("luc");
        d.toc = s.getInt("toc");
        d.gan = s.getInt("gan");
        d.ben = s.getInt("ben");
        d.wins = s.getInt("wins");
        d.losses = s.getInt("losses");
        d.sick = s.getBoolean("sick");
        d.restTicks = s.getLong("rest");
        try {
            d.state = State.valueOf(s.getString("state", "HELD"));
        } catch (IllegalArgumentException ex) {
            d.state = State.PENDING;
        }
        String e = s.getString("entity", "");
        d.entityId = e.isEmpty() ? null : UUID.fromString(e);
        d.token = s.getString("token", "");
        d.arena = s.getString("arena", "");
        return d;
    }
}
