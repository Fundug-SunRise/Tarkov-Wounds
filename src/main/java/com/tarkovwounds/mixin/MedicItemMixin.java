package com.tarkovwounds.mixin;

import com.tarkovwounds.client.FieldItems;
import com.tarkovwounds.api.FieldAction;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
public abstract class MedicItemMixin {
    @Inject(method="render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",at=@At("HEAD"),cancellable=true)
    private void tw$item(PoseStack matrices, MultiBufferSource buffer,int light,LivingEntity entity,float a,float b,float pt,float d,float e,float f,CallbackInfo ci){
        if(entity instanceof AbstractClientPlayer p && FieldAction.of(p).tool()!=0
                && ((ItemInHandLayer<?,?>)(Object)this).getParentModel() instanceof PlayerModel<?> model){
            FieldItems.third(p,model,matrices,buffer,light);
            ci.cancel();
        }
    }
}
