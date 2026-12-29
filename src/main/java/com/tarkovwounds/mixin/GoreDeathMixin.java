package com.tarkovwounds.mixin;

import com.tarkovwounds.api.WoundDamageTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.pixelg.gore.server.GoreServer",remap=false)
public abstract class GoreDeathMixin {
    @Inject(method="onHurt",at=@At("HEAD"),cancellable=true,require=0)
    private static void tw$internal(LivingEntity entity, DamageSource source,float amount,CallbackInfoReturnable<Boolean> cir) {
        if(entity instanceof Player && WoundDamageTypes.isFatalWoundDamage(source)) cir.setReturnValue(false);
    }
}
