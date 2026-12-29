package com.tarkovwounds.network;

import com.tarkovwounds.core.Treatment;
import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.core.BodyPart;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Server validates the selected treatment, body zone, target and carried supplies. */
public record MenuTreatmentPayload(int itemOrdinal, int partOrdinal, UUID target) implements CustomPacketPayload {
    public static final Type<MenuTreatmentPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "menu_treatment"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuTreatmentPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, MenuTreatmentPayload::itemOrdinal,
                    ByteBufCodecs.VAR_INT, MenuTreatmentPayload::partOrdinal,
                    UUIDUtil.STREAM_CODEC, MenuTreatmentPayload::target,
                    MenuTreatmentPayload::new);

    public BodyPart partOrNull() {
        BodyPart[] parts = BodyPart.values();
        return partOrdinal >= 0 && partOrdinal < parts.length ? parts[partOrdinal] : null;
    }

    public Treatment kindOrNull() {
        Treatment[] values = Treatment.values();
        return this.itemOrdinal >= 0 && this.itemOrdinal < values.length ? values[this.itemOrdinal] : null;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
