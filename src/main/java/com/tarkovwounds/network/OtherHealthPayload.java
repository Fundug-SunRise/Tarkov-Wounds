package com.tarkovwounds.network;

import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.data.WoundCodec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * Server-to-client answer (v0.1.3+): a snapshot of another player's wounds plus their nickname, so
 * the client can open or refresh the ACE3 medical menu of that player. Sent only in response to
 * {@link RequestOtherHealthPayload} after the server checked distance and liveness.
 */
public record OtherHealthPayload(UUID target, String name, PlayerWounds state) implements CustomPacketPayload {
    public static final Type<OtherHealthPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "other_health"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OtherHealthPayload> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, OtherHealthPayload::target,
                    ByteBufCodecs.STRING_UTF8, OtherHealthPayload::name,
                    WoundCodec.STREAM_CODEC, OtherHealthPayload::state,
                    OtherHealthPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
