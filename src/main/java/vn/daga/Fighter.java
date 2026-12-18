package vn.daga;

import org.bukkit.entity.Chicken;

import java.util.UUID;

/** Một chiến kê trong trận: chỉ số đã tính điều kiện (đói, bệnh, cân nặng). */
public final class Fighter {
    public final String name, breed;
    public final double weight, luc, toc, gan, ben, maxHp;
    public final ChickenData data;      // null nếu là gà ảo
    public final UUID owner;            // null nếu là gà ảo
    public final String ownerName;
    public Chicken entity;
    public double hp;

    private Fighter(String name, String breed, double weight, double luc, double toc, double gan, double ben,
                    ChickenData data) {
        this.name = name;
        this.breed = breed;
        this.weight = weight;
        double wf = weight - 3.0;
        this.luc = Math.max(1, luc * (1 + wf * 0.05));
        this.toc = Math.max(1, toc * (1 - wf * 0.05));
        this.gan = Math.max(1, gan);
        this.ben = Math.max(1, ben * (1 + wf * 0.04));
        this.maxHp = 120 + this.ben * 1.5 + weight * 5;
        this.hp = this.maxHp;
        this.data = data;
        this.owner = data == null ? null : data.owner;
        this.ownerName = data == null ? "Gà ảo" : data.ownerName;
    }

    public static Fighter of(DaGa p, ChickenData d) {
        double cond = 1.0;
        if (d.hunger < p.getConfig().getDouble("care.hungry-below", 30)) cond *= 0.88;
        if (d.sick) cond *= 0.8;
        if (d.health < 50) cond *= 0.75 + 0.25 * d.health / 50.0;
        cond *= 0.97 + 0.06 * d.mood / 100.0;
        return new Fighter(d.name, d.breed, d.weight, d.luc * cond, d.toc * cond, d.gan * cond, d.ben * cond, d);
    }

    public static Fighter virt(String name, String breed, double weight, double luc, double toc, double gan, double ben) {
        return new Fighter(name, breed, weight, luc, toc, gan, ben, null);
    }

    public boolean isVirtual() {
        return data == null;
    }

    public double power() {
        return luc + toc + gan + ben;
    }
}
