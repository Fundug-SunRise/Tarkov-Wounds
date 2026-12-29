package com.tarkovwounds.registry;

import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.data.WoundCodec;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/**
 * Player wound data attachment. It is persisted to the player's NBT, is not copied on death
 * (a fresh body starts healthy), and is automatically synced by NeoForge to its owner.
 */
public final class ModAttachments {
    private ModAttachments() {
    }

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPES =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, TarkovWounds.MOD_ID);

    /** Only the public pose flag is visible to observers. Wound details stay owner-only. */
    public static final Supplier<AttachmentType<Byte>> POSTURE = ATTACHMENT_TYPES.register(
            "posture", () -> AttachmentType.builder(() -> (byte) 0)
                    .sync(net.minecraft.network.codec.ByteBufCodecs.BYTE).build());

    public static final Supplier<AttachmentType<PlayerWounds>> WOUNDS = ATTACHMENT_TYPES.register(
            "wounds",
            () -> AttachmentType.builder(PlayerWounds::new)
                    .serialize(WoundCodec.CODEC)
                    .sync((holder, targetPlayer) -> holder == targetPlayer, WoundCodec.STREAM_CODEC)
                    .build()
    );
}
