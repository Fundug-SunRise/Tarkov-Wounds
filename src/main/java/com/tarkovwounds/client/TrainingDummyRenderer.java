package com.tarkovwounds.client;

import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.entity.TrainingDummy;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Renders the training dummy with the player-like humanoid model and the black-and-orange
 * "test mannequin" skin at {@code textures/entity/training_dummy.png} (64x64 skin layout).
 */
public class TrainingDummyRenderer extends HumanoidMobRenderer<TrainingDummy, HumanoidModel<TrainingDummy>> {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            TarkovWounds.MOD_ID, "textures/entity/training_dummy.png");

    public TrainingDummyRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<TrainingDummy>(context.bakeLayer(ModelLayers.PLAYER)), 0.4f);
    }

    @Override
    public ResourceLocation getTextureLocation(TrainingDummy entity) {
        return TEXTURE;
    }
}
