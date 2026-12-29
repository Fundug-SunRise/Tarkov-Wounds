package com.tarkovwounds.network;

import com.tarkovwounds.TarkovWounds;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-to-server request: a downed player held the jump key (Space) to give up and die.
 * The server validates that the sender is still alive and unconscious before applying the
 * lethal {@code tarkovwounds:give_up} damage, so a stale packet from a revived player is ignored.
 */
public record GiveUpPayload() implements CustomPacketPayload {
    public static final GiveUpPayload INSTANCE = new GiveUpPayload();

    public static final Type<GiveUpPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "give_up"));

    public static final StreamCodec<RegistryFriendlyByteBuf, GiveUpPayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
