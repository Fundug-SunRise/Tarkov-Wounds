package com.tarkovwounds.client;

import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.core.Wound;
import com.tarkovwounds.core.WoundType;
import net.minecraft.resources.ResourceLocation;

/**
 * Cached {@link ResourceLocation} constants for every texture the client package draws.
 * Paths are a contract with the resource pack:
 * <ul>
 *     <li>{@code textures/gui/doll/head.png} (8x8), {@code torso.png} (8x12), {@code arm.png} (4x12),
 *     {@code leg.png} (4x12) &ndash; light neutral paper-doll parts tinted by the HUD;</li>
 *     <li>{@code textures/gui/doll/wound_TYPE_STAGE.png} (8x8) &ndash; wound decals for every
 *     {@link WoundType} (currently 8 types x 3 stages), resolved through
 *     {@link WoundType#overlayTexture(int)} and cached in a table built from {@code WoundType.values()};</li>
 *     <li>{@code textures/gui/overlay/vignette.png}, {@code vignette_red.png}, {@code pain_red.png}
 *     (512x512 RGBA);</li>
 *     <li>{@code textures/gui/overlay/haze_left.png}, {@code haze_right.png} (512x512 RGBA, half-screen
 *     overlays for irritated eyes);</li>
 *     <li>{@code textures/gui/overlay/blind_tunnel.png} (512x512 RGBA, transparent centre, nearly opaque
 *     black periphery) &ndash; blind eyes only lose peripheral vision now (tunnel vision), no half/full
 *     black screen. The old {@code blind_left.png}/{@code blind_right.png} files are legacy and no longer
 *     referenced by the client;</li>
 *     <li>{@code textures/gui/moodles/blood_TIER.png}, {@code shock_TIER.png}, {@code pain_TIER.png}
 *     (24x24 RGBA, TIER = 0..3) &ndash; round Project-Zomboid-style moodle icons that replace the old
 *     blood/shock/pain bars.</li>
 * </ul>
 */
final class ClientAssets {
    private ClientAssets() {
    }

    static final ResourceLocation DOLL_HEAD = doll("head");
    static final ResourceLocation DOLL_TORSO = doll("torso");
    static final ResourceLocation DOLL_ARM = doll("arm");
    static final ResourceLocation DOLL_LEG = doll("leg");

    static final ResourceLocation VIGNETTE = overlay("vignette");
    static final ResourceLocation VIGNETTE_RED = overlay("vignette_red");
    /** Dense red/crimson screen shown at severe pain or shock (512x512 RGBA, mostly opaque). */
    static final ResourceLocation PAIN_RED = overlay("pain_red");
    static final ResourceLocation HAZE_LEFT = overlay("haze_left");
    static final ResourceLocation HAZE_RIGHT = overlay("haze_right");
    /** Tunnel-vision vignette for blind eyes: clear window in the centre, dark periphery. */
    static final ResourceLocation BLIND_TUNNEL = overlay("blind_tunnel");

    /** Moodle icon kinds in table order: 0 = blood, 1 = shock, 2 = pain. */
    private static final String[] MOODLE_KINDS = {"blood", "shock", "pain"};
    /** Number of severity tiers per moodle (0 = calm .. 3 = critical/active). */
    static final int MOODLE_TIERS = 4;
    /** {@code MOODLES[kind][tier]} with kind 0..2 as in {@link #MOODLE_KINDS} and tier 0..3. */
    private static final ResourceLocation[][] MOODLES = buildMoodles();

    /** {@code WOUND_DECALS[type.ordinal()][stage]}, stages 1..{@link WoundType#MAX_STAGE}. */
    private static final ResourceLocation[][] WOUND_DECALS = buildWoundDecals();

    private static ResourceLocation doll(String name) {
        return ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "textures/gui/doll/" + name + ".png");
    }

    private static ResourceLocation overlay(String name) {
        return ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "textures/gui/overlay/" + name + ".png");
    }

    private static ResourceLocation[][] buildWoundDecals() {
        WoundType[] types = WoundType.values();
        ResourceLocation[][] table = new ResourceLocation[types.length][WoundType.MAX_STAGE + 1];
        for (WoundType type : types) {
            for (int stage = 1; stage <= WoundType.MAX_STAGE; stage++) {
                table[type.ordinal()][stage] = ResourceLocation.fromNamespaceAndPath(
                        TarkovWounds.MOD_ID, type.overlayTexture(stage));
            }
        }
        return table;
    }

    /** Decal texture for the given wound (stage clamped to 1..3). */
    static ResourceLocation woundDecal(Wound wound) {
        int stage = Math.max(1, Math.min(WoundType.MAX_STAGE, wound.stage()));
        return WOUND_DECALS[wound.type().ordinal()][stage];
    }

    private static ResourceLocation[][] buildMoodles() {
        ResourceLocation[][] table = new ResourceLocation[MOODLE_KINDS.length][MOODLE_TIERS];
        for (int kind = 0; kind < MOODLE_KINDS.length; kind++) {
            for (int tier = 0; tier < MOODLE_TIERS; tier++) {
                table[kind][tier] = ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID,
                        "textures/gui/moodles/" + MOODLE_KINDS[kind] + "_" + tier + ".png");
            }
        }
        return table;
    }

    /** Moodle icon texture: kind 0 = blood, 1 = shock, 2 = pain; tier clamped to 0..3. */
    static ResourceLocation moodle(int kind, int tier) {
        int k = Math.max(0, Math.min(MOODLE_KINDS.length - 1, kind));
        int t = Math.max(0, Math.min(MOODLE_TIERS - 1, tier));
        return MOODLES[k][t];
    }
}
