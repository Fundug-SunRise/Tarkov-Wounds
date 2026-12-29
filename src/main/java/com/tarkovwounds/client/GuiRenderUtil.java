package com.tarkovwounds.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Small collection of {@link GuiGraphics} helpers shared by the HUD and the screen-effects layer.
 * Everything here sticks to the vanilla {@code position_tex} / {@code gui} render paths (no custom
 * shaders, no mixins).
 */
final class GuiRenderUtil {
    /** Width and height of every full-screen overlay texture (vignette, haze, blind). */
    static final int FULLSCREEN_TEX_SIZE = 512;

    private GuiRenderUtil() {
    }

    /**
     * Draws a textured quad with a tint. The raw {@code blit} path used by {@link GuiGraphics} does not
     * manage GL blend state, and GUI layers may start with blending disabled, so blending is enabled
     * explicitly here and the shader colour is always reset afterwards.
     */
    static void blit(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height,
                     int uWidth, int vHeight, int texWidth, int texHeight,
                     float red, float green, float blue, float alpha) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.setColor(red, green, blue, alpha);
        graphics.blit(texture, x, y, width, height, 0.0f, 0.0f, uWidth, vHeight, texWidth, texHeight);
        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.disableBlend();
    }

    /**
     * Stretches a 512x512 RGBA overlay texture over the whole GUI with the given alpha, using the same
     * state setup as vanilla's texture overlays (blend on, depth test/mask off for the draw only).
     */
    static void blitFullscreen(GuiGraphics graphics, ResourceLocation texture, int screenWidth, int screenHeight, float alpha) {
        blitFullscreenTinted(graphics, texture, screenWidth, screenHeight, 1.0f, 1.0f, 1.0f, alpha);
    }

    /** Same as {@link #blitFullscreen} but multiplies the texture by an RGB tint (alpha stays {@code alpha}). */
    static void blitFullscreenTinted(GuiGraphics graphics, ResourceLocation texture, int screenWidth, int screenHeight,
                                     float red, float green, float blue, float alpha) {
        float clamped = Mth.clamp(alpha, 0.0f, 1.0f);
        if (clamped <= 0.002f || screenWidth <= 0 || screenHeight <= 0) {
            return;
        }
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.setColor(red, green, blue, clamped);
        graphics.blit(texture, 0, 0, screenWidth, screenHeight, 0.0f, 0.0f,
                FULLSCREEN_TEX_SIZE, FULLSCREEN_TEX_SIZE, FULLSCREEN_TEX_SIZE, FULLSCREEN_TEX_SIZE);
        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    /** Packs a float alpha (0..1) and an {@code 0xRRGGBB} colour into an ARGB int. */
    static int argb(float alpha, int rgb) {
        int a = Mth.clamp((int) (alpha * 255.0f + 0.5f), 0, 255);
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    /** Returns {@code argb} with its alpha channel replaced by {@code alpha} (0..1). */
    static int withAlpha(int argb, float alpha) {
        int a = Mth.clamp((int) (alpha * 255.0f + 0.5f), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    /** Draws text scaled around its top-left anchor. */
    static void drawScaled(GuiGraphics graphics, Font font, Component text, float x, float y, float scale, int color) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0.0f);
        pose.scale(scale, scale, 1.0f);
        graphics.drawString(font, text, 0, 0, color, true);
        pose.popPose();
    }

    /** Draws a string scaled around its top-left anchor. */
    static void drawScaled(GuiGraphics graphics, Font font, String text, float x, float y, float scale, int color) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0.0f);
        pose.scale(scale, scale, 1.0f);
        graphics.drawString(font, text, 0, 0, color, true);
        pose.popPose();
    }

    /** Draws text horizontally centred on {@code centerX}, scaled around its top anchor. */
    static void drawCenteredScaled(GuiGraphics graphics, Font font, Component text, float centerX, float topY, float scale, int color) {
        float width = font.width(text) * scale;
        drawScaled(graphics, font, text, centerX - width * 0.5f, topY, scale, color);
    }
}
