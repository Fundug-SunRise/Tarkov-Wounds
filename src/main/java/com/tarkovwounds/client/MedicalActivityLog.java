package com.tarkovwounds.client;

import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.LimbState;
import com.tarkovwounds.core.Organ;
import com.tarkovwounds.core.PlayerWounds;
import net.minecraft.network.chat.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/**
 * Client-side medical activity log shown in the bottom-left "ACTIVITY LOG" strip of the ACE3-style
 * {@link HealthMenuScreen}. Once per client tick it compares the synced {@link PlayerWounds} snapshot
 * with the one captured on the previous tick and records short, timestamped events:
 * <ul>
 *     <li>{@code log_hit} - a limb lost health, with the body part and the health amount lost
 *     ({@code "%.1f"}, {@link Locale#ROOT}); an organ that lost health without its body zone losing
 *     limb health in the same tick is logged as a hit on the organ's body zone, never twice for one hit;</li>
 *     <li>{@code log_bleed_stopped} - a limb stopped bleeding;</li>
 *     <li>{@code log_fracture_fixed} - a fracture disappeared from a limb;</li>
 *     <li>{@code log_limb_restored} - a disabled limb (health 0) became usable again;</li>
 *     <li>{@code log_organ_healed} - an organ's health went up;</li>
 *     <li>{@code log_blood} - blood volume rose noticeably in one tick (more than
 *     {@link #BLOOD_RISE_THRESHOLD}, i.e. a saline / blood bag / adrenaline, not slow natural regen);</li>
 *     <li>{@code log_down} / {@code log_revived} - the player lost / regained consciousness.</li>
 * </ul>
 * Timestamps are local wall-clock time ({@link LocalTime#now()}, {@code HH:mm}). The newest entries are
 * returned first. The log is reset on death, respawn, disconnect or a player change (the next tick only
 * captures a fresh baseline, so logging in with pre-existing injuries does not flood the log).
 *
 * <p>Owned and ticked by {@link ClientVisualState}; the menu only reads from it.</p>
 */
public final class MedicalActivityLog {
    /** Maximum number of events kept in memory (oldest are dropped). */
    public static final int MAX_ENTRIES = 16;
    /** Number of events shown in the menu's bottom strip. */
    public static final int VISIBLE_ENTRIES = 4;
    /** Minimum health change that counts as a hit / healing event; ignores float noise and sync rounding. */
    private static final float HEALTH_EPSILON = 0.01f;
    /** Single-tick blood increase above this is logged as "blood restored" (saline/blood bag give +20..45). */
    public static final float BLOOD_RISE_THRESHOLD = 1.5f;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);

    /** Event categories; the menu picks the text colour from this. */
    public enum Kind {
        HIT,
        BLEED_STOPPED,
        FRACTURE_FIXED,
        LIMB_RESTORED,
        ORGAN_HEALED,
        BLOOD_RESTORED,
        DOWN,
        REVIVED
    }

    /** One logged event: its category, the fully formatted localised text and the local time "HH:mm". */
    public record Entry(Kind kind, Component text, String time) {
    }

    /** Previous-tick state of one limb needed for the comparisons. */
    private static final class LimbSnap {
        float health;
        boolean bleeding;
        boolean fractured;
    }

    private final EnumMap<BodyPart, LimbSnap> limbs = new EnumMap<>(BodyPart.class);
    private final EnumMap<Organ, Float> organs = new EnumMap<>(Organ.class);
    /** Oldest first; the menu renders newest first. */
    private final List<Entry> entries = new ArrayList<>();
    private float previousBlood = PlayerWounds.MAX_BLOOD;
    private boolean previousUnconscious;
    /** False until the first snapshot has been captured after a reset; that tick never produces events. */
    private boolean initialized;

    public MedicalActivityLog() {
        for (BodyPart part : BodyPart.values()) {
            this.limbs.put(part, new LimbSnap());
        }
        reset();
    }

    /** Forgets all entries and the previous-tick snapshot. */
    public void reset() {
        this.initialized = false;
        this.entries.clear();
        this.previousBlood = PlayerWounds.MAX_BLOOD;
        this.previousUnconscious = false;
        for (LimbSnap snap : this.limbs.values()) {
            snap.health = 0.0f;
            snap.bleeding = false;
            snap.fractured = false;
        }
        for (Organ organ : Organ.values()) {
            this.organs.put(organ, Organ.MAX_HEALTH);
        }
    }

    /**
     * Compares {@code state} with the previous tick's snapshot and appends every detected event.
     * Must be called exactly once per client tick for the living local player.
     */
    public void tick(PlayerWounds state) {
        if (!this.initialized) {
            // First tick after login / respawn / player change: only remember the baseline.
            capture(state);
            this.initialized = true;
            return;
        }

        // 1. Limbs: hits, recovery from a disabled state, stopped bleeding, fixed fractures.
        EnumSet<BodyPart> hitThisTick = EnumSet.noneOf(BodyPart.class);
        for (BodyPart part : BodyPart.values()) {
            LimbSnap previous = this.limbs.get(part);
            LimbState limb = state.getLimb(part);
            float drop = previous.health - limb.getHealth();
            if (drop > HEALTH_EPSILON) {
                add(Kind.HIT, Component.translatable("menu.tarkovwounds.log_hit",
                        Component.translatable(part.translationKey())));
                hitThisTick.add(part);
            } else if (previous.health <= 0.0001f && limb.getHealth() > 0.0001f) {
                // Health 0 -> above 0: the disabled limb works again.
                add(Kind.LIMB_RESTORED, Component.translatable("menu.tarkovwounds.log_limb_restored",
                        Component.translatable(part.translationKey())));
            }
            if (previous.bleeding && !limb.isBleeding()) {
                add(Kind.BLEED_STOPPED, Component.translatable("menu.tarkovwounds.log_bleed_stopped",
                        Component.translatable(part.translationKey())));
            }
            boolean fractured = state.hasFracture(part);
            if (previous.fractured && !fractured) {
                add(Kind.FRACTURE_FIXED, Component.translatable("menu.tarkovwounds.log_fracture_fixed",
                        Component.translatable(part.translationKey())));
            }
        }

        // 2. Organs: healing is logged as an organ event; damage without a limb hit in the same tick is
        //    logged as a hit on the body zone that houses the organ (no duplicate when the limb was hit).
        for (Organ organ : Organ.values()) {
            float before = this.organs.get(organ);
            float now = state.getOrganHealth(organ);
            float delta = now - before;
            if (delta > HEALTH_EPSILON) {
                add(Kind.ORGAN_HEALED, Component.translatable("menu.tarkovwounds.log_organ_healed",
                        Component.translatable(organ.translationKey())));
            } else if (-delta > HEALTH_EPSILON) {
                BodyPart part = organ.part();
                if (!hitThisTick.contains(part)) {
                    hitThisTick.add(part);
                    add(Kind.HIT, Component.translatable("menu.tarkovwounds.log_hit",
                            Component.translatable(part.translationKey())));
                }
            }
        }

        // 3. Blood restored noticeably (saline, blood bag, adrenaline).
        float blood = state.getBlood();
        if (blood - this.previousBlood > BLOOD_RISE_THRESHOLD) {
            add(Kind.BLOOD_RESTORED, Component.translatable("menu.tarkovwounds.log_blood"));
        }

        // 4. Consciousness transitions (ordinary faint or critical condition).
        boolean unconscious = state.isUnconscious();
        if (unconscious && !this.previousUnconscious) {
            add(Kind.DOWN, Component.translatable("menu.tarkovwounds.log_down"));
        } else if (!unconscious && this.previousUnconscious) {
            add(Kind.REVIVED, Component.translatable("menu.tarkovwounds.log_revived"));
        }

        capture(state);
    }

    private void capture(PlayerWounds state) {
        for (BodyPart part : BodyPart.values()) {
            LimbState limb = state.getLimb(part);
            LimbSnap snap = this.limbs.get(part);
            snap.health = limb.getHealth();
            snap.bleeding = limb.isBleeding();
            snap.fractured = state.hasFracture(part);
        }
        for (Organ organ : Organ.values()) {
            this.organs.put(organ, state.getOrganHealth(organ));
        }
        this.previousBlood = state.getBlood();
        this.previousUnconscious = state.isUnconscious();
    }

    private void add(Kind kind, Component text) {
        this.entries.add(new Entry(kind, text, LocalTime.now().format(TIME_FORMAT)));
        while (this.entries.size() > MAX_ENTRIES) {
            this.entries.remove(0);
        }
    }

    /** Most recent entries first, at most {@code max} of them (a fresh list the caller may keep). */
    public List<Entry> recent(int max) {
        int count = Math.max(0, Math.min(max, this.entries.size()));
        List<Entry> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            out.add(this.entries.get(this.entries.size() - 1 - i));
        }
        return out;
    }

    /** Number of stored events. */
    public int size() {
        return this.entries.size();
    }

    public static String oneDecimal(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
