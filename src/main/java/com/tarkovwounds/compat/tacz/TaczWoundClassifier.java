package com.tarkovwounds.compat.tacz;

import com.tarkovwounds.core.WoundType;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Picks the wound family for a TACZ bullet hit from the gun / ammo ids and from the bullet damage
 * TACZ is about to apply. Pure server-side logic; never touches client classes and never throws
 * (any unexpected bullet or malformed id falls back to {@link WoundType#GUNSHOT}).
 *
 * <p>Default TACZ 1.2.0 gun pack facts this classifier is built around:</p>
 * <ul>
 *     <li>Gun ids are {@code tacz:<gun>} (e.g. {@code aa12}, {@code m870}, {@code m1014},
 *     {@code db_long}, {@code db_short}, {@code spas_12}, {@code m1897}); the pack has no
 *     {@code ksg}/{@code origin12}/{@code saiga12}, but custom packs might, so those names are
 *     recognised too.</li>
 *     <li>Ammo ids are per calibre only ({@code tacz:12g}, {@code tacz:308}, {@code tacz:338},
 *     {@code tacz:50bmg}, ...). There are no named AP / incendiary / buckshot ammo variants in the
 *     default pack; its "ammo mods" ({@code ammo_mod_fmj/he/hp/i/slug}) are attachments baked into
 *     the bullet's stats and are not visible in the bullet's ammo id. Custom packs that do name
 *     ammo variants (e.g. {@code 556x45_ap}, {@code 12g_dragon_breath}) are handled by the
 *     substring markers below.</li>
 * </ul>
 */
public final class TaczWoundClassifier {
    /**
     * Gun id path fragments that identify a shotgun. {@code 12g} lives in the ammo markers but a
     * gun path containing it is accepted as well.
     */
    private static final String[] SHOTGUN_GUN_MARKERS = {
            "aa12", "m870", "m1014", "db_long", "db_short", "spas_12", "m1897",
            "ksg", "origin12", "saiga12", "shotgun"
    };

    /** Ammo (or gun) id path fragments that identify buckshot / shotgun shells. */
    private static final String[] SHOTGUN_BUCK_MARKERS = {
            "12g", "buckshot", "birdshot", "shotgun", "pellet"
    };

    /** Explicit incendiary markers; kept narrow on purpose so ordinary guns never match. */
    private static final String[] INCENDIARY_MARKERS = {
            "incendiary", "dragon_breath", "dragonbreath", "dragon", "fire_ammo", "fireammo", "burning"
    };

    /**
     * Armour-piercing / sniper markers. Deliberately does not include bare {@code m24} because it
     * is a substring of {@code m249} (a 5.56 light machine gun in the default pack); only
     * underscore-delimited {@code m24} forms are accepted. {@code 338} covers .338 Lapua,
     * {@code 50bmg} covers .50 BMG (m107 / hm50b / m95).
     */
    private static final String[] AP_MARKERS = {
            "_ap", "ap_", "armor_piercing", "armorpiercing", "penetrat",
            "sniper", "awp", "lapua", "338", "50bmg", "50_bmg", "m82", "m700", "svd", "m24_", "_m24"
    };

    /** Through-wound chance = clamp((damage - 7) / 18 + (apLike ? 0.35 : 0), 0, 0.75). */
    private static final float THROUGH_DAMAGE_OFFSET = 7.0f;
    private static final float THROUGH_DAMAGE_SPAN = 18.0f;
    private static final float THROUGH_AP_BONUS = 0.35f;
    private static final float THROUGH_MIN_CHANCE = 0.0f;
    private static final float THROUGH_MAX_CHANCE = 0.75f;

    /** {@code DefaultAssets.EMPTY_AMMO_ID} path; treated as "no ammo id" and replaced by the gun id. */
    private static final String EMPTY_AMMO_PATH = "empty";

    private TaczWoundClassifier() {
    }

    /**
     * Classifies a TACZ bullet hit.
     *
     * @param player              victim (supplies the deterministic-per-call random roll and the
     *                            shot classification)
     * @param event               the TACZ {@code Pre} event (gun id, headshot data)
     * @param appliedBulletDamage bullet damage TACZ is about to apply, before TarkovWounds'
     *                            {@code taczDamageMultiplier} and before any exit-wound fraction
     * @param bullet              the bullet entity from the event, may be {@code null}
     * @return the wound family to apply; never {@code null}, defaults to {@link WoundType#GUNSHOT}
     */
    public static WoundType classify(ServerPlayer player, EntityHurtByGunEvent.Pre event,
                                     float appliedBulletDamage, @Nullable Entity bullet) {
        try {
            if (player == null || event == null) {
                return WoundType.GUNSHOT;
            }
            String gunPath = pathOf(event.getGunId());
            String ammoPath = gunPath;
            if (bullet instanceof EntityKineticBullet kinetic) {
                String ammo = pathOf(kinetic.getAmmoId());
                if (!ammo.isEmpty() && !EMPTY_AMMO_PATH.equals(ammo)) {
                    ammoPath = ammo;
                }
            }
            return classifyResolved(player, gunPath, ammoPath, appliedBulletDamage);
        } catch (RuntimeException | LinkageError ignored) {
            // Unknown bullet implementation, malformed id or any other surprise:
            // never break the hit, just fall back to an ordinary gunshot.
            return WoundType.GUNSHOT;
        }
    }

    private static WoundType classifyResolved(ServerPlayer player, String gunPath, String ammoPath, float damage) {
        WoundType result;
        if (isIncendiary(gunPath, ammoPath)) {
            // Explicit incendiary wins even for a shotgun shell (e.g. dragon's breath).
            result = WoundType.BURN;
        } else if (isShotgunOrBuckshot(gunPath, ammoPath)) {
            result = WoundType.BUCKSHOT;
        } else {
            result = rollThroughWound(player, gunPath, ammoPath, damage);
        }

        return result;
    }

    private static boolean isIncendiary(String gunPath, String ammoPath) {
        return containsAny(gunPath, INCENDIARY_MARKERS) || containsAny(ammoPath, INCENDIARY_MARKERS);
    }

    private static boolean isShotgunOrBuckshot(String gunPath, String ammoPath) {
        return containsAny(gunPath, SHOTGUN_GUN_MARKERS)
                || containsAny(gunPath, SHOTGUN_BUCK_MARKERS)
                || containsAny(ammoPath, SHOTGUN_BUCK_MARKERS);
    }

    private static WoundType rollThroughWound(ServerPlayer player, String gunPath, String ammoPath, float damage) {
        boolean apLike = containsAny(gunPath, AP_MARKERS) || containsAny(ammoPath, AP_MARKERS);
        float chance = (damage - THROUGH_DAMAGE_OFFSET) / THROUGH_DAMAGE_SPAN
                + (apLike ? THROUGH_AP_BONUS : 0.0f);
        if (Float.isNaN(chance)) {
            chance = THROUGH_MIN_CHANCE;
        }
        chance = Math.max(THROUGH_MIN_CHANCE, Math.min(THROUGH_MAX_CHANCE, chance));
        if (chance <= 0.0f) {
            return WoundType.GUNSHOT;
        }
        return player.getRandom().nextFloat() < chance ? WoundType.THROUGH_WOUND : WoundType.GUNSHOT;
    }

    private static String pathOf(@Nullable ResourceLocation id) {
        if (id == null) {
            return "";
        }
        String path = id.getPath();
        return path == null ? "" : path.toLowerCase(Locale.ROOT);
    }

    private static boolean containsAny(String value, String[] markers) {
        if (value.isEmpty()) {
            return false;
        }
        for (String marker : markers) {
            if (value.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
