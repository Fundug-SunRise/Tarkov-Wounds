package com.tarkovwounds.registry;

import com.tarkovwounds.TarkovWounds;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Sound events of the mod. v0.1.3 adds three pain groans (synthesised OGG files in
 * {@code assets/tarkovwounds/sounds/pain_groan_1..3.ogg}, declared in {@code sounds.json}).
 * They are played server-side as 3D sounds so every nearby player hears the wounded player.
 */
public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(Registries.SOUND_EVENT, TarkovWounds.MOD_ID);

    /** Short sharp "ugh" for a fresh painful hit. */
    public static final DeferredHolder<SoundEvent, SoundEvent> PAIN_GROAN_1 = register("pain_groan_1");
    /** Medium "ooh" for periodic pain groans. */
    public static final DeferredHolder<SoundEvent, SoundEvent> PAIN_GROAN_2 = register("pain_groan_2");
    /** Long heavy "aaah" for severe pain and moans while unconscious. */
    public static final DeferredHolder<SoundEvent, SoundEvent> PAIN_GROAN_3 = register("pain_groan_3");

    private ModSounds() {
    }

    private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
        return SOUND_EVENTS.register(name, () -> SoundEvent.createVariableRangeEvent(
                ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, name)));
    }

    /** All three groans in order (1 = short, 2 = medium, 3 = long heavy). */
    public static SoundEvent[] groans() {
        return new SoundEvent[]{PAIN_GROAN_1.get(), PAIN_GROAN_2.get(), PAIN_GROAN_3.get()};
    }
}
