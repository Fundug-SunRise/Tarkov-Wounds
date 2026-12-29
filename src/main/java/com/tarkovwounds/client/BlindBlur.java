package com.tarkovwounds.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.tarkovwounds.TarkovWounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * Real post-processing blur for blind eyes, driven by {@code tarkovwounds:shaders/post/blind_blur.json}
 * (a copy of vanilla's blur post chain using the vanilla {@code box_blur} pass and a {@code Radius} uniform).
 *
 * <p>Used by {@link ScreenEffectsLayer} before any of its overlays are drawn: it processes the main render
 * target (the world and every vanilla HUD layer rendered below the effects layer), then rebinds the main
 * target so this layer's overlays and the wound HUD layer (registered above it) are drawn crisp on top.</p>
 *
 * <p>The chain is created lazily on the first blind frame. It is recreated lazily after resource reloads
 * (this class is registered as a client reload listener via {@code RegisterClientReloadListenersEvent}),
 * resized when the framebuffer size changes and disabled until the next reload if anything throws — a
 * broken/missing shader or GL error must never crash the game.</p>
 */
public final class BlindBlur extends SimplePreparableReloadListener<Void> {
    /** Singleton; the same instance is registered as a client reload listener. */
    public static final BlindBlur INSTANCE = new BlindBlur();

    /** Post chain JSON: {@code assets/tarkovwounds/shaders/post/blind_blur.json}. */
    public static final ResourceLocation CHAIN_ID =
            ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "shaders/post/blind_blur.json");

    private PostChain chain;
    /** Set when loading/processing failed; cleared on the next resource reload so the blur can recover. */
    private boolean disabled;
    private int chainWidth = -1;
    private int chainHeight = -1;

    private BlindBlur() {
    }

    /**
     * Blurs the main render target (everything rendered so far) with the given radius and rebinds it for further
     * drawing. Never throws: on any failure the blur disables itself until the next resource reload and logs once.
     *
     * @return true if the blur chain was processed
     */
    public static boolean apply(Minecraft mc, float partialTicks, float radius) {
        return INSTANCE.applyInternal(mc, partialTicks, radius);
    }

    /** Drops the current chain and re-enables loading after a failure (called on resource reloads). */
    public static void reset() {
        Vision.reset();
        INSTANCE.disabled = false;
        INSTANCE.chainWidth = -1;
        INSTANCE.chainHeight = -1;
        INSTANCE.closeChain();
    }

    private boolean applyInternal(Minecraft mc, float partialTicks, float radius) {
        if (this.disabled) {
            return false;
        }
        RenderTarget main = mc.getMainRenderTarget();
        if (main == null || main.width <= 0 || main.height <= 0) {
            return false;
        }
        try {
            if (this.chain == null) {
                // Lazy creation: the JSON and shaders are only loaded when an eye goes blind for the first time.
                PostChain created = new PostChain(mc.getTextureManager(), mc.getResourceManager(), main, CHAIN_ID);
                this.chain = created;
                this.chainWidth = main.width;
                this.chainHeight = main.height;
                created.resize(this.chainWidth, this.chainHeight);
            } else if (main.width != this.chainWidth || main.height != this.chainHeight) {
                // Window/framebuffer resized: resize the full-sized temporary targets of the chain.
                this.chainWidth = main.width;
                this.chainHeight = main.height;
                this.chain.resize(this.chainWidth, this.chainHeight);
            }
            RenderSystem.disableDepthTest();
            this.chain.setUniform("Radius", radius);
            this.chain.process(partialTicks);
            // PostChain leaves the default framebuffer bound (or the last pass wrote to minecraft:main and then
            // unbound it); rebind the main target exactly like Screen#renderBlurredBackground does. The effect
            // program also set its own additive blend function, so restore the default (disabled) blend state
            // before the GUI continues drawing translucent overlays.
            main.bindWrite(false);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            return true;
        } catch (Throwable t) {
            this.disabled = true;
            closeChain();
            TarkovWounds.LOGGER.warn("Tarkov Wounds: blindness blur failed and is disabled until the next resource reload", t);
            try {
                main.bindWrite(false);
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableBlend();
            } catch (Throwable ignored) {
                // Nothing else we can do; keep the game running.
            }
            return false;
        }
    }

    private void closeChain() {
        PostChain current = this.chain;
        this.chain = null;
        if (current != null) {
            try {
                current.close();
            } catch (Throwable t) {
                TarkovWounds.LOGGER.warn("Tarkov Wounds: failed to close the blindness blur chain", t);
            }
        }
    }

    // ------------------------------------------------------------------ reload listener (runs apply on the game thread)

    @Override
    protected Void prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
        return null;
    }

    @Override
    protected void apply(Void unused, ResourceManager resourceManager, ProfilerFiller profiler) {
        // Resource packs (re)loaded: close the old GL objects and forget a previous failure. The chain is rebuilt
        // lazily on the next blind frame, so the new shader files are picked up.
        reset();
    }
}
