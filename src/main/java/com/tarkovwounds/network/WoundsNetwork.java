package com.tarkovwounds.network;

import com.tarkovwounds.core.Treatment;
import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.server.ServerWoundHandler;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.UUID;

/**
 * Network registration for Tarkov Wounds. Playtime state uses NeoForge attachment sync; the custom
 * payloads are:
 * <ul>
 *     <li>{@link GiveUpPayload} &ndash; "hold Space to give up" request from a downed client;</li>
 *     <li>{@link MenuTreatmentPayload} &ndash; an action button clicked in the ACE3 health menu
 *     (the server starts using the carried medical item);</li>
 *     <li>{@link RequestOtherHealthPayload} / {@link OtherHealthPayload} &ndash; examining another
 *     player's medical menu (Shift + right-click on that player, or refreshing an open one).</li>
 * </ul>
 */
public final class WoundsNetwork {
    public static final String PROTOCOL_VERSION = "5";

    private WoundsNetwork() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(WoundsNetwork::onRegisterPayloads);
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar(PROTOCOL_VERSION).playToServer(
                GiveUpPayload.TYPE,
                GiveUpPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        ServerWoundHandler.giveUp(serverPlayer);
                    }
                })
        );
        event.registrar(PROTOCOL_VERSION).playToServer(
                MenuTreatmentPayload.TYPE,
                MenuTreatmentPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        com.tarkovwounds.server.TreatmentService.begin(serverPlayer, payload.kindOrNull(), payload.partOrNull(), payload.target());
                    }
                })
        );
        event.registrar(PROTOCOL_VERSION).playToServer(
                RequestOtherHealthPayload.TYPE,
                RequestOtherHealthPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        ServerWoundHandler.sendOtherHealth(serverPlayer, payload.target());
                    }
                })
        );
        event.registrar(PROTOCOL_VERSION).playToClient(
                OtherHealthPayload.TYPE,
                OtherHealthPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (FMLEnvironment.dist == Dist.CLIENT) {
                        ClientHolder.receive(payload);
                    }
                })
        );
    }

    /** Client-side call; tells the server that the local downed player held Space long enough. */
    public static void sendGiveUp() {
        PacketDistributor.sendToServer(GiveUpPayload.INSTANCE);
    }

    /**
     * Client-side call; asks the server to start using the given medical item (ACE3 menu action button).
     *
     * @param target the player to treat: the local player's own UUID, or another player's UUID when
     *               treating someone from their medical menu
     */
    public static void sendMenuTreatment(Treatment kind, BodyPart part, UUID target) {
        if (kind != null && part != null && target != null) {
            PacketDistributor.sendToServer(new MenuTreatmentPayload(kind.ordinal(), part.ordinal(), target));
        }
    }

    /** Client-side call; asks the server for a snapshot of another player's wounds. */
    public static void sendRequestOtherHealth(UUID target) {
        if (target != null) {
            PacketDistributor.sendToServer(new RequestOtherHealthPayload(target));
        }
    }

    /** Keeps client-only classes off the dedicated server class path. */
    private static final class ClientHolder {
        static void receive(OtherHealthPayload payload) {
            com.tarkovwounds.client.ClientOtherHealth.receive(payload);
        }
    }
}
