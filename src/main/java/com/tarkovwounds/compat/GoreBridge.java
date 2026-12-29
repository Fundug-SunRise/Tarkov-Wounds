package com.tarkovwounds.compat;

import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.api.BodyTrace;
import com.tarkovwounds.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.fml.ModList;
import java.lang.reflect.*;

/** PixelGore normally runs at setHealth, which the wound damage router intentionally bypasses. */
public final class GoreBridge {
    private GoreBridge() {}
    private static final ThreadLocal<Object> RAY=new ThreadLocal<>();
    private static Method hurt;
    private static Constructor<?> ray;
    private static boolean disabled;
    public static Object currentRay() { return RAY.get(); }

    public static void record(ServerPlayer p, DamageSource source, BodyTrace.Hit hit, HitOutcome result) {
        if (hit==null || source==null || result.ignored() || result.type()==WoundType.BLUNT || !p.isAlive()
                || disabled || !ModList.get().isLoaded("pixelgore") || currentRay()!=null) return;
        try {
            if (hurt==null) {
                ray=Class.forName("com.pixelg.gore.damage.HitLocator$Ray").getConstructor(double.class,double.class,
                        double.class,double.class,double.class,double.class,double.class);
                hurt=Class.forName("com.pixelg.gore.server.GoreServer")
                        .getMethod("onHurt",LivingEntity.class,DamageSource.class,float.class);
            }
            // PixelGore's body space is the unposed mesh, in pixels, facing -Z.
            var dir=hit.direction();
            var o=hit.rest().subtract(dir.scale(.2));
            RAY.set(ray.newInstance(-o.x,o.y,-o.z,-dir.x,dir.y,-dir.z,
                    result.type()==WoundType.THROUGH_WOUND?48.:9.));
            hurt.invoke(null,p,source,result.incomingDamage());
        } catch (ReflectiveOperationException | LinkageError ex) {
            disabled=true;
            TarkovWounds.LOGGER.warn("PixelGore integration disabled after API error",ex);
        } finally { RAY.remove(); }
    }
}
