package com.tarkovwounds.registry;

import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.entity.TrainingDummy;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Entity types of the mod. v0.1.3 adds the shootable training dummy ({@code tarkovwounds:training_dummy}):
 * a stationary black-and-orange test mannequin that can be shot with TACZ or vanilla weapons,
 * shows its health in the name tag and repairs itself when its HP reach zero.
 */
public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, TarkovWounds.MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<TrainingDummy>> TRAINING_DUMMY =
            ENTITY_TYPES.register("training_dummy", () -> EntityType.Builder
                    .of(TrainingDummy::new, MobCategory.MISC)
                    .sized(0.6f, 1.8f)
                    .eyeHeight(1.62f)
                    .clientTrackingRange(10)
                    .build(TarkovWounds.MOD_ID + ":training_dummy"));

    private ModEntities() {
    }

    /** Registers the deferred entity registry and the attribute listener on the mod event bus. */
    public static void register(IEventBus modBus) {
        ENTITY_TYPES.register(modBus);
        modBus.addListener(ModEntities::onEntityAttributeCreation);
    }

    private static void onEntityAttributeCreation(EntityAttributeCreationEvent event) {
        event.put(TRAINING_DUMMY.get(), TrainingDummy.createAttributes().build());
    }
}
