package com.tarkovwounds.client;

import com.tarkovwounds.registry.ModEntities;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * Client-only mod-bus listeners kept separate from {@link TarkovWoundsClient} so the entity
 * renderer registration is self-contained (the training dummy renderer). Registered from
 * {@code TarkovWounds.ClientHolder.init}.
 */
public final class ClientModEvents {
    private ClientModEvents() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(ClientModEvents::onRegisterRenderers);
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent.class, event ->
                event.register(com.tarkovwounds.item.ModItems.CASE_MENU.get(), MedicalCaseScreen::new));
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.TRAINING_DUMMY.get(), TrainingDummyRenderer::new);
    }
}
