package com.tarkovwounds.compat;

import net.minecraft.world.damagesource.DamageSource;
import java.util.HashMap;
import java.util.Map;

/** Server thread only. One TaCZ shot may post two damage events (normal and AP). */
public final class TaczDamageGuard {
    private TaczDamageGuard() {}
    private record Shot(long tick, DamageSource normal, DamageSource piercing, Runnable apply) {}
    private static final Map<Integer, Shot> active = new HashMap<>();

    public static void begin(int id, long tick, DamageSource normal, DamageSource piercing, Runnable apply) {
        active.put(id, new Shot(tick, normal, piercing, apply));
    }

    public static boolean intercept(int id, long tick, DamageSource source, float amount) {
        Shot shot = active.get(id);
        if (shot == null) return false;
        if (shot.tick() != tick) {
            end(id);
            return false;
        }
        if (source != shot.normal() && source != shot.piercing()) return false;
        if (shot.apply() != null && amount > 0 && Float.isFinite(amount)) {
            active.put(id, new Shot(tick, shot.normal(), shot.piercing(), null));
            shot.apply().run();
        }
        return true;
    }

    public static void end(int id) { active.remove(id); }
    public static void clear() { active.clear(); }
}
