package com.tarkovwounds.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tarkovwounds.api.ProneState;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

/** Own body and armor models. Never changes a vanilla model shared with standing or TaCZ players. */
public final class ProneRenderer extends LivingEntityRenderer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static ProneRenderer wide, slim;

    public static void bake(EntityRenderersEvent.AddLayers event) {
        wide = new ProneRenderer(event.getContext(), false);
        slim = new ProneRenderer(event.getContext(), true);
    }

    public static void renderProne(RenderPlayerEvent.Pre event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer p) || !p.isAlive() || p.isSpectator()
                || ProneState.get(p) == ProneState.NORMAL || p.isPassenger() || p.isSleeping()) return;
        ProneRenderer renderer = p.getSkin().model() == PlayerSkin.Model.SLIM ? slim : wide;
        if (renderer == null) return;
        event.setCanceled(true);
        PoseStack stack = event.getPoseStack();
        stack.pushPose();
        if (p.isCrouching()) stack.translate(0, p.getScale() * 0.125, 0);
        renderer.render(p, p.getYRot(), event.getPartialTick(), stack, event.getMultiBufferSource(), event.getPackedLight());
        stack.popPose();
    }

    private ProneRenderer(EntityRendererProvider.Context context, boolean thin) {
        super(context, new Body(context.bakeLayer(thin ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), thin), 0.35f);
        addLayer(new net.minecraft.client.renderer.entity.layers.ItemInHandLayer<>(this,context.getItemInHandRenderer()) {
            @Override public void render(PoseStack stack,net.minecraft.client.renderer.MultiBufferSource buffer,int light,
                       AbstractClientPlayer p,float swing,float amount,float pt,float age,float yaw,float pitch) {
                if(com.tarkovwounds.api.FieldAction.of(p).tool()!=0 && ProneState.get(p)!=ProneState.DOWN)
                    FieldItems.third(p,getModel(),stack,buffer,light);
            }
        });
        addLayer(new HumanoidArmorLayer<>(this,
            new HumanoidArmorModel<>(context.bakeLayer(thin ? ModelLayers.PLAYER_SLIM_INNER_ARMOR : ModelLayers.PLAYER_INNER_ARMOR)),
            new HumanoidArmorModel<>(context.bakeLayer(thin ? ModelLayers.PLAYER_SLIM_OUTER_ARMOR : ModelLayers.PLAYER_OUTER_ARMOR)),
            context.getModelManager()));
    }

    @Override public ResourceLocation getTextureLocation(AbstractClientPlayer p) {
        return p.getSkin().texture();
    }

    @Override protected void setupRotations(AbstractClientPlayer p, PoseStack stack, float age,
                                            float yaw, float partial, float scale) {
        float f=ProneState.fall(p,partial);
        stack.mulPose(Axis.YP.rotationDegrees(180f-yaw));
        float angle=f*Mth.HALF_PI;
        stack.translate(0,.158*Mth.sin(angle),.94*f);
        stack.mulPose(Axis.XP.rotation(-angle));
    }

    static void orient(PoseStack stack, float yaw) {
        stack.mulPose(Axis.YP.rotationDegrees(180f - yaw));
        stack.mulPose(Axis.XP.rotationDegrees(-90));
        stack.translate(0, -0.94, 0.158);
    }

    @Override protected void scale(AbstractClientPlayer p, PoseStack stack, float partial) {
        stack.scale(0.9375f, 0.9375f, 0.9375f);
    }

    static final class Body extends PlayerModel<AbstractClientPlayer> {
        Body(net.minecraft.client.model.geom.ModelPart root, boolean thin) {
            super(root, thin);
        }

        @Override public void setupAnim(AbstractClientPlayer p, float swing, float intensity, float age,
                                        float headYaw, float pitch) {
            pose(ProneState.get(p) == ProneState.DOWN, swing, intensity, age, headYaw);
            if(ProneState.get(p)==ProneState.DOWN){
                var r=ProneState.rest(p);
                float f=ProneState.fall(p,age-p.tickCount);
                rest(r,f);
            } else FieldItems.pose(p,this);
            hat.visible = p.isModelPartShown(PlayerModelPart.HAT);
            jacket.visible = p.isModelPartShown(PlayerModelPart.JACKET);
            leftSleeve.visible = p.isModelPartShown(PlayerModelPart.LEFT_SLEEVE);
            rightSleeve.visible = p.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE);
            leftPants.visible = p.isModelPartShown(PlayerModelPart.LEFT_PANTS_LEG);
            rightPants.visible = p.isModelPartShown(PlayerModelPart.RIGHT_PANTS_LEG);
        }

        void rest(ProneState.Rest r,float f){
            float brace=Mth.sin(f*Mth.PI);
            head.yRot=r.cheek()*f;
            head.xRot=-.08f*f+.26f*brace;
            head.z=2.7f*f;
            leftArm.zRot=r.leftArm()*f;
            rightArm.zRot=r.rightArm()*f;
            leftArm.xRot=-.61f*brace;
            rightArm.xRot=-.69f*brace;
            leftLeg.zRot=r.leftLeg()*f;
            rightLeg.zRot=r.rightLeg()*f;
            hat.copyFrom(head);
            leftSleeve.copyFrom(leftArm);
            rightSleeve.copyFrom(rightArm);
            leftPants.copyFrom(leftLeg);
            rightPants.copyFrom(rightLeg);
        }
        void pose(boolean down, float swing, float intensity, float age, float headYaw) {
            float drag = down ? 0 : Mth.sin(swing * 0.6f) * Math.min(intensity * 3, 1);
            body.resetPose();
            head.resetPose();
            rightArm.resetPose();
            leftArm.resetPose();
            rightLeg.resetPose();
            leftLeg.resetPose();
            // The face is turned onto one cheek, with the arms resting asymmetrically on the ground.
            head.yRot = down ? 1.37f : Mth.clamp(headYaw * Mth.DEG_TO_RAD, -0.45f, 0.45f);
            head.xRot = down ? -0.08f : -0.86f;
            head.z = down ? 2.7f : 3.1f;
            leftArm.zRot = down ? -0.42f : -2.15f - drag * 0.42f;
            rightArm.zRot = down ? 2.12f : 2.15f - drag * 0.42f;
            rightLeg.zRot = 0.13f + drag * 0.1f;
            leftLeg.zRot = -0.23f + drag * 0.1f;
            body.z = 0.13f * Mth.sin(age * 0.13f);
            hat.copyFrom(head);
            jacket.copyFrom(body);
            leftSleeve.copyFrom(leftArm);
            rightSleeve.copyFrom(rightArm);
            leftPants.copyFrom(leftLeg);
            rightPants.copyFrom(rightLeg);
        }
    }
}
