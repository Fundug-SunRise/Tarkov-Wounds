package com.tarkovwounds.mixin;

import com.tarkovwounds.compat.GoreBridge;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.pixelg.gore.damage.HitLocator",remap=false)
public abstract class GoreRayMixin {
    @Inject(method="locate",at=@At("HEAD"),cancellable=true,require=0)
    private static void tw$ray(CallbackInfoReturnable<Object> cir) {
        if(GoreBridge.currentRay()!=null) cir.setReturnValue(GoreBridge.currentRay());
    }
}
