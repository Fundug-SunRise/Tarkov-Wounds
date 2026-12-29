package com.tarkovwounds.network;

import com.tarkovwounds.TarkovWounds;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * Client-to-server request (v0.1.3+): the player wants to examine another player's medical menu
 * (Shift + right-click on another player) or refresh an already open one. The server validates that
 * the target is an online, alive player within 8 blocks and answers with {@link OtherHealthPayload}.
 */
public record RequestOtherHealthPayload(UUID target) implements CustomPacketPayload {
    public static final Type<RequestOtherHealthPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "request_other_health"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RequestOtherHealthPayload> STREAM_CODEC =
            StreamCodec.composite(UUIDUtil.STREAM_CODEC, RequestOtherHealthPayload::target, RequestOtherHealthPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
