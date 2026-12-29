package com.tarkovwounds.mixin;

import com.tarkovwounds.client.HealthMenuScreen;
import com.tarkovwounds.client.MedicalCaseScreen;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="com.tacz.guns.client.input.CrawlKey",remap=false)
public abstract class CrawlKeyMixin {
    @Unique private static boolean tw$holding;

    @Inject(method="onCrawlHoldingInput",at=@At("HEAD"),cancellable=true,require=0)
    private static void tw$hold(CallbackInfo ci) {
        var mc=Minecraft.getInstance();
        if (mc.player==null || mc.player.getForcedPose()!=net.minecraft.world.entity.Pose.SWIMMING
                || !com.tacz.guns.config.client.KeyConfig.HOLD_TO_CRAWL.get()) { tw$holding=false; return; }
        if (mc.screen instanceof HealthMenuScreen || mc.screen instanceof MedicalCaseScreen) tw$holding=true;
        else if (mc.screen==null && (com.tacz.guns.client.input.CrawlKey.CRAWL_KEY.isDown() || mc.options.keyJump.isDown()))
            tw$holding=false;
        if (tw$holding) ci.cancel();
    }
}
