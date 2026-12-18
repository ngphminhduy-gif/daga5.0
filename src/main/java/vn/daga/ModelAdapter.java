package vn.daga;

import org.bukkit.entity.Entity;

/** Lớp trung gian để gắn model. Animation dùng: idle, walk (lặp), attack, crow (chạy một lần). */
public interface ModelAdapter {
    /** Trả về true nếu gắn model thành công. */
    boolean attach(Entity entity, String model);

    boolean has(Entity entity);

    void play(Entity entity, String animation);

    void detach(Entity entity);
}
