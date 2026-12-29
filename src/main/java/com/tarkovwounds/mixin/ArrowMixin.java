package com.tarkovwounds.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.tarkovwounds.api.BodyTrace;
import com.tarkovwounds.config.TarkovConfig;
import java.util.Optional;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.phys.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ProjectileUtil.class)
public abstract class ArrowMixin {
    @WrapOperation(method="getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;",
        at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/AABB;clip(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Ljava/util/Optional;"))
    private static Optional<Vec3> tw$clip(AABB bounds,Vec3 from,Vec3 to,Operation<Optional<Vec3>> original,
            @Local(argsOnly=true) Entity projectile,@Local(ordinal=2) Entity target) {
        if (!(projectile instanceof AbstractArrow) || !(target instanceof Player p) || p.isSleeping() || p.isSwimming()
                || p.isFallFlying() || !TarkovConfig.ENABLED.get() || !TarkovConfig.VANILLA_INTEGRATION_ENABLED.get())
            return original.call(bounds,from,to);
        var hit=BodyTrace.cast(p,from,to);
        BodyTrace.remember(projectile,p,hit);
        return Optional.ofNullable(hit==null?null:hit.point());
    }
}
