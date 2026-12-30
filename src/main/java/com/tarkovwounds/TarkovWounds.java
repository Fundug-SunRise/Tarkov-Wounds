package com.tarkovwounds;

import com.mojang.logging.LogUtils;
import com.tarkovwounds.client.TarkovWoundsClient;
import com.tarkovwounds.compat.tacz.TaczClientCompat;
import com.tarkovwounds.compat.tacz.TaczCompat;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.network.WoundsNetwork;
import com.tarkovwounds.registry.ModAttachments;
import com.tarkovwounds.registry.ModEntities;
import com.tarkovwounds.registry.ModSounds;
import com.tarkovwounds.server.ServerWoundHandler;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Tarkov Wounds entry point.
 *
 * <p>Client-only and TACZ-only code is reached through small nested holders so that a dedicated
 * server never resolves client classes and a game without TACZ never resolves TACZ API classes.</p>
 */
@Mod(TarkovWounds.MOD_ID)
public class TarkovWounds {
    public static final String MOD_ID = "tarkovwounds";
    public static final Logger LOGGER = LogUtils.getLogger();

    public TarkovWounds(IEventBus modBus, ModContainer container) {
        ModAttachments.ATTACHMENT_TYPES.register(modBus);
        ModSounds.SOUND_EVENTS.register(modBus);
        ModEntities.register(modBus);
        container.registerConfig(ModConfig.Type.COMMON, TarkovConfig.COMMON_SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, TarkovConfig.CLIENT_SPEC);

        IEventBus gameBus = NeoForge.EVENT_BUS;
        gameBus.addListener(com.tarkovwounds.api.ProneState::onSize);
        gameBus.addListener(com.tarkovwounds.api.ProneState::clientTick);
        WoundsNetwork.register(modBus);
        ServerWoundHandler.init(modBus, gameBus);
        gameBus.addListener(com.tarkovwounds.api.FieldAction::tick);

        boolean taczLoaded = ModList.get().isLoaded("tacz");
        if (taczLoaded) {
            TaczCommonHolder.register(gameBus);
            if (ModList.get().isLoaded("zerocontact")) com.tarkovwounds.compat.ZeroContact.register(gameBus);
            LOGGER.info("TACZ detected: Tarkov Wounds optional firearm integration enabled.");
        }

        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientHolder.init(modBus, gameBus, taczLoaded);
        }
    }

    /** Only loaded when TACZ is present; keeps TACZ API classes off the classpath of vanilla-only launches. */
    private static final class TaczCommonHolder {
        static void register(IEventBus gameBus) {
            TaczCompat.register(gameBus);
        }
    }

    /** Only loaded on the physical client; never resolved by a dedicated server. */
    private static final class ClientHolder {
        static void init(IEventBus modBus, IEventBus gameBus, boolean taczLoaded) {
            TarkovWoundsClient.init(modBus, gameBus);
            com.tarkovwounds.client.FieldItems.init(modBus,gameBus);
            modBus.addListener(com.tarkovwounds.client.ProneRenderer::bake);
            gameBus.addListener(com.tarkovwounds.client.ProneRenderer::renderProne);
            com.tarkovwounds.client.ClientModEvents.register(modBus);
            if (taczLoaded) {
                TaczClientHolder.register(gameBus);
            }
        }
    }

    /** Only loaded on a client that also has TACZ installed. */
    private static final class TaczClientHolder {
        static void register(IEventBus gameBus) {
            TaczClientCompat.register(gameBus);
        }
    }
}
