package com.tarkovwounds.mixin;

import com.tarkovwounds.api.BodyTrace;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.BodyPart;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.util.HitboxHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.tacz.guns.util.EntityUtil",remap=false)
public abstract class BulletMixin {
    @Inject(method="getHitResult",at=@At(value="INVOKE",
            target="Lcom/tacz/guns/util/HitboxHelper;getFixedBoundingBox(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/phys/AABB;"),cancellable=true,require=0)
    private static void tw$trace(Projectile bullet, Entity target, Vec3 start, Vec3 end,
                                 CallbackInfoReturnable<EntityKineticBullet.EntityResult> cir) {
        if (!(target instanceof Player player) || player.isSpectator() || player.isSleeping()
                || player.isFallFlying() || player.isSwimming() || !TarkovConfig.ENABLED.get()
                || !TarkovConfig.TACZ_INTEGRATION_ENABLED.get()) return;
        var box=HitboxHelper.getFixedBoundingBox(player,bullet.getOwner());
        Vec3 base=box==null?player.position():new Vec3(box.getCenter().x,box.minY,box.getCenter().z);
        if (base.distanceToSqr(player.position())>16) base=player.position();
        var hit=BodyTrace.cast(player,start,end,base);
        BodyTrace.remember(bullet,player,hit);
        cir.setReturnValue(hit==null?null:new EntityKineticBullet.EntityResult(player,hit.point(),hit.part()==BodyPart.HEAD));
    }
}
