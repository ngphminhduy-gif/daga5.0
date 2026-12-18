package vn.daga;

import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Gắn model BetterModel bằng reflection để không phụ thuộc phiên bản API cụ thể của BetterModel.
 * Gà vanilla được làm tàng hình, model BetterModel hiển thị thay thế.
 */
public final class BetterModelAdapter implements ModelAdapter {
    private final DaGa p;
    private final Method modelM;
    private final Map<UUID, Object> trackers = new HashMap<>();
    private final Map<UUID, String> loops = new HashMap<>();
    private final Set<String> warned = new HashSet<>();

    public BetterModelAdapter(DaGa p) throws Exception {
        this.p = p;
        Class<?> bm = Class.forName("kr.toxicity.model.api.BetterModel");
        this.modelM = bm.getMethod("model", String.class);
    }

    private void warnOnce(String key, String msg) {
        if (warned.add(key)) p.getLogger().warning(msg);
    }

    private Object adapt(Entity e) throws Exception {
        String[][] candidates = {
                {"kr.toxicity.model.api.bukkit.platform.BukkitAdapter", "adapt"},
                {"kr.toxicity.model.api.entity.BaseEntity", "of"}};
        for (String[] c : candidates) {
            try {
                Class<?> k = Class.forName(c[0]);
                for (Method m : k.getMethods()) {
                    if (m.getName().equals(c[1]) && Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 1
                            && m.getParameterTypes()[0].isAssignableFrom(e.getClass())) {
                        m.setAccessible(true);
                        return m.invoke(null, e);
                    }
                }
            } catch (ClassNotFoundException ignored) {
            }
        }
        throw new IllegalStateException("Không tìm thấy cầu nối Entity của BetterModel");
    }

    private static Method find(Object target, String name, int argc, Object firstArg) {
        for (Method m : target.getClass().getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != argc) continue;
            if (firstArg != null && !m.getParameterTypes()[0].isInstance(firstArg)) continue;
            try {
                m.setAccessible(true);
            } catch (Exception ignored) {
            }
            return m;
        }
        return null;
    }

    @Override
    public boolean attach(Entity entity, String model) {
        if (entity == null) return false;
        if (trackers.containsKey(entity.getUniqueId())) return true;
        try {
            Optional<?> opt = (Optional<?>) modelM.invoke(null, model);
            if (opt.isEmpty()) {
                warnOnce("model:" + model, "BetterModel không có model '" + model
                        + "'. Chép " + model + ".bbmodel vào plugins/BetterModel/models/ rồi gõ /bettermodel reload.");
                return false;
            }
            Object renderer = opt.get();
            Object base = adapt(entity);
            Method m = find(renderer, "getOrCreate", 1, base);
            if (m == null) m = find(renderer, "create", 1, base);
            if (m == null) throw new IllegalStateException("không tìm thấy hàm tạo tracker");
            Object tracker = m.invoke(renderer, base);
            if (tracker == null) return false;
            trackers.put(entity.getUniqueId(), tracker);
            if (entity instanceof LivingEntity le) le.setInvisible(true);
            animate(entity.getUniqueId(), tracker, "idle", false);
            loops.put(entity.getUniqueId(), "idle");
            return true;
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            warnOnce("attach", "Không gắn được model BetterModel (dùng gà vanilla): " + c);
            return false;
        }
    }

    @Override
    public boolean has(Entity entity) {
        return entity != null && trackers.containsKey(entity.getUniqueId());
    }

    @Override
    public void play(Entity entity, String animation) {
        if (entity == null || !entity.isValid()) return;
        Object tracker = trackers.get(entity.getUniqueId());
        if (tracker == null) {
            if ("crow".equals(animation))
                entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_CHICKEN_AMBIENT, 1.5f, 0.6f);
            return;
        }
        boolean once = animation.equals("attack") || animation.equals("crow");
        if (!once) {
            // chỉ đổi khi khác animation lặp hiện tại, tránh khởi động lại liên tục
            if (animation.equals(loops.get(entity.getUniqueId()))) return;
            loops.put(entity.getUniqueId(), animation);
        }
        animate(entity.getUniqueId(), tracker, animation, once);
        if (animation.equals("crow"))
            entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_CHICKEN_AMBIENT, 1.5f, 0.6f);
    }

    private void animate(UUID id, Object tracker, String name, boolean once) {
        try {
            if (once) {
                for (Method m : tracker.getClass().getMethods()) {
                    if (!m.getName().equals("animate") || m.getParameterCount() != 2 || m.getParameterTypes()[0] != String.class) continue;
                    try {
                        Object mod = m.getParameterTypes()[1].getField("DEFAULT_WITH_PLAY_ONCE").get(null);
                        m.setAccessible(true);
                        m.invoke(tracker, name, mod);
                        return;
                    } catch (NoSuchFieldException ignored) {
                    }
                }
            }
            Method m = null;
            for (Method x : tracker.getClass().getMethods()) {
                if (x.getName().equals("animate") && x.getParameterCount() == 1 && x.getParameterTypes()[0] == String.class) m = x;
            }
            if (m != null) {
                m.setAccessible(true);
                m.invoke(tracker, name);
            }
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            warnOnce("anim:" + name, "Không chạy được animation '" + name + "': " + c);
        }
    }

    @Override
    public void detach(Entity entity) {
        if (entity == null) return;
        Object tracker = trackers.remove(entity.getUniqueId());
        loops.remove(entity.getUniqueId());
        if (tracker == null) return;
        try {
            Method m = find(tracker, "close", 0, null);
            if (m != null) m.invoke(tracker);
        } catch (Throwable ignored) {
        }
    }

    /** Kiểm tra từng giống gà đã có model trong BetterModel chưa (dùng cho /dg model). */
    public List<String> status() {
        List<String> out = new ArrayList<>();
        out.add("&6Trạng thái BetterModel: &a" + trackers.size() + " gà đang hiển thị bằng model.");
        for (Breed b : p.breeds.values()) {
            try {
                Optional<?> opt = (Optional<?>) modelM.invoke(null, b.model);
                if (opt.isPresent()) out.add("&a[OK] &f" + b.name + " &7- model '" + b.model + "'");
                else out.add("&c[THIẾU] &f" + b.name + " &7- chép " + b.model + ".bbmodel vào plugins/BetterModel/models/ rồi /bettermodel reload");
            } catch (Throwable t) {
                Throwable c = t.getCause() != null ? t.getCause() : t;
                out.add("&c[LỖI] &f" + b.name + " &7- " + c);
            }
        }
        return out;
    }
}
