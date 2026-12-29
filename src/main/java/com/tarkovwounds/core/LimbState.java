package com.tarkovwounds.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Health and wounds of a single body part. A limb is disabled ("blacked out") exactly when
 * its health reaches zero. Wounds are stored as an immutable list of at most
 * {@link #MAX_WOUNDS} entries; repeated hits of the same family merge into the worst wound.
 */
public final class LimbState {
    public static final int MAX_WOUNDS = 6;
    private static final float DISABLED_EPSILON = 0.0001f;

    /** Maximum number of repeated-hit escalation steps stored per limb (+6% per step). */
    public static final int MAX_HIT_ESCALATION = 6;

    private float health;
    private float maxHealth;
    private final List<Wound> wounds = new ArrayList<>();
    /** Bandage/dressing freshness: 0 = none, 1 = fresh, decays to 0 (bandage wears out and must be changed). */
    private float dressing;
    /** Number of hits this body part has taken since it was last fully healed (repeated-hit damage escalation). */
    private int hitCount;
    private int contamination;
    private boolean fragment;
    private int tourniquetTicks;
    private int recoveryTicks;

    public int contamination() { return contamination; }
    public void setContamination(int value) { contamination = Math.clamp(value, 0, 100); }
    public boolean infected() { return contamination >= 100; }
    public boolean hasFragment() { return fragment; }
    public void setFragment(boolean value) { fragment = value; }
    public int tourniquetTicks() { return tourniquetTicks; }
    public void setTourniquetTicks(int ticks) { tourniquetTicks = Math.clamp(ticks, 0, 72000); }
    public boolean hasTourniquet() { return tourniquetTicks > 0; }
    public int recoveryTicks() { return recoveryTicks; }
    public void setRecoveryTicks(int ticks) { recoveryTicks = Math.clamp(ticks, 0, 1200); }

    public void copyCare(LimbState other) {
        contamination = other.contamination;
        fragment = other.fragment;
        tourniquetTicks = other.tourniquetTicks;
        recoveryTicks = other.recoveryTicks;
    }

    public boolean hasOpenWound() {
        if (fragment) return true;
        for (Wound w : wounds) if (w.type().canBleed() || w.type() == WoundType.BURN) return true;
        return false;
    }

    public boolean hasSoftWound() {
        for (Wound w : wounds) if (w.type() != WoundType.FRACTURE) return true;
        return false;
    }


    public LimbState(float maxHealth) {
        this.maxHealth = Math.max(1.0f, maxHealth);
        this.health = this.maxHealth;
    }

    private LimbState(float health, float maxHealth, List<Wound> wounds, float dressing, int hitCount) {
        this.maxHealth = Math.max(1.0f, maxHealth);
        this.health = Math.max(0.0f, Math.min(this.maxHealth, health));
        this.wounds.addAll(wounds);
        this.dressing = Math.max(0.0f, Math.min(1.0f, dressing));
        this.hitCount = Math.max(0, Math.min(MAX_HIT_ESCALATION, hitCount));
    }

    public LimbState copy() {
        LimbState copy = new LimbState(health, maxHealth, wounds, dressing, hitCount);
        copy.copyCare(this);
        return copy;
    }

    // ------------------------------------------------------------------ dressing & repeated hits

    /** Dressing freshness in 0..1 (0 = no dressing). */
    public float getDressing() {
        return dressing;
    }

    public void setDressing(float value) {
        dressing = Float.isNaN(value) ? 0f : Math.max(0.0f, Math.min(1.0f, value));
    }

    public boolean hasDressing() {
        return dressing > 0.0001f;
    }

    /** Number of hits taken since the part was last fully healed (0..{@link #MAX_HIT_ESCALATION}). */
    public int getHitCount() {
        return hitCount;
    }

    public void setHitCount(int value) {
        hitCount = Math.max(0, Math.min(MAX_HIT_ESCALATION, value));
    }

    /** Registers one more hit on this part. */
    public void bumpHitCount() {
        setHitCount(hitCount + 1);
    }

    public float getHealth() {
        return health;
    }

    public float getMaxHealth() {
        return maxHealth;
    }

    public float getHealthFraction() {
        return maxHealth <= 0f ? 0f : Math.max(0f, Math.min(1f, health / maxHealth));
    }

    public boolean isDisabled() {
        return health <= DISABLED_EPSILON;
    }

    /**
     * Re-applies the configured maximum health while preserving the current health ratio.
     * Used when a config multiplier changes between sessions.
     */
    public void rescaleMaxHealth(float newMaxHealth) {
        float clampedMax = Math.max(1.0f, newMaxHealth);
        if (Math.abs(clampedMax - maxHealth) < 0.0001f) {
            return;
        }
        float ratio = getHealthFraction();
        maxHealth = clampedMax;
        health = isDisabled() ? 0f : Math.max(0.01f, Math.min(maxHealth, ratio * maxHealth));
    }

    /** @return actual health removed (never exceeds current health). */
    public float damage(float amount) {
        if (amount <= 0f) {
            return 0f;
        }
        float before = health;
        health = Math.max(0f, health - amount);
        if (health <= DISABLED_EPSILON) {
            health = 0f;
        }
        return before - health;
    }

    /** @return actual health restored. A disabled limb becomes usable again as soon as health &gt; 0. */
    public float heal(float amount) {
        if (amount <= 0f) {
            return 0f;
        }
        float before = health;
        health = Math.min(maxHealth, health + amount);
        return health - before;
    }

    public void setHealth(float value) {
        health = Math.max(0f, Math.min(maxHealth, value));
        if (health <= DISABLED_EPSILON) {
            health = 0f;
        }
    }

    public List<Wound> getWounds() {
        return Collections.unmodifiableList(wounds);
    }

    /**
     * Adds a wound. Wounds of the same family merge (max stage, max bleeding time). If the
     * list is full, the least important non-bleeding wound is evicted first.
     */
    public void addWound(Wound wound) {
        if (wound == null) {
            return;
        }
        for (int i = 0; i < wounds.size(); i++) {
            Wound existing = wounds.get(i);
            if (existing.type() == wound.type()) {
                wounds.set(i, existing.merge(wound));
                return;
            }
        }
        if (wounds.size() >= MAX_WOUNDS) {
            Wound weakest = Collections.min(wounds, Comparator
                    .comparing(Wound::isBleeding)
                    .thenComparingInt(Wound::displayPriority));
            if (weakest.isBleeding() || (!wound.isBleeding() && weakest.displayPriority() >= wound.displayPriority())) {
                return;
            }
            wounds.remove(weakest);
        }
        wounds.add(wound);
    }

    public void removeWound(WoundType type) {
        wounds.removeIf(w -> w.type() == type);
    }

    public void clearWounds() {
        tourniquetTicks = recoveryTicks = contamination = hitCount = 0;
        fragment = false;
        dressing = 0;
        wounds.clear();
    }

    /** Reduces every wound stage by one and removes stage-1 wounds. Bleeding time is kept. */
    public void softenWounds() {
        softenWoundsExcept(null);
    }

    /**
     * Like {@link #softenWounds()} but wounds of the {@code excluded} family are left untouched
     * (used by the sterile dressing, which heals tissue damage but never removes a fracture).
     */
    public void softenWoundsExcept(WoundType excluded) {
        List<Wound> kept = new ArrayList<>();
        for (Wound wound : wounds) {
            if (wound.type() == excluded) {
                kept.add(wound);
                continue;
            }
            if (wound.stage() > 1) {
                Wound softened = wound.withStage(wound.stage() - 1);
                if (wound.isBleeding() && wound.stage() == 3) {
                    softened = softened.withBleedTicks(Math.min(softened.bleedTicks(), wound.bleedTicks() / 2));
                }
                kept.add(softened);
            }
        }
        wounds.clear();
        for (Wound wound : kept) {
            addWound(wound);
        }
    }

    /** The wound whose decal is displayed on the HUD, or null for a clean limb. */
    public Wound getDominantWound() {
        Wound best = null;
        for (Wound wound : wounds) {
            if (best == null || wound.displayPriority() > best.displayPriority()
                    || (wound.displayPriority() == best.displayPriority() && wound.stage() > best.stage())) {
                best = wound;
            }
        }
        return best;
    }

    /** Decrements bleeding timers by one tick. */
    public void tickBleeding() {
        for (int i = 0; i < wounds.size(); i++) {
            Wound wound = wounds.get(i);
            if (wound.bleedTicks() > 0) {
                wounds.set(i, wound.withBleedTicks(wound.bleedTicks() - 1));
            }
        }
    }

    public void stopBleeding() {
        for (int i = 0; i < wounds.size(); i++) {
            Wound wound = wounds.get(i);
            if (wound.bleedTicks() > 0) {
                wounds.set(i, wound.stoppedBleeding());
            }
        }
    }

    /** Number of currently bleeding wounds on this limb (never more than one per family). */
    public int bleedingWoundCount() {
        int count = 0;
        for (Wound wound : wounds) {
            if (wound.isBleeding()) {
                count++;
            }
        }
        return count;
    }

    public boolean isBleeding() {
        return bleedingWoundCount() > 0;
    }

    public float woundPain() {
        float pain = 0f;
        for (Wound wound : wounds) {
            pain += wound.continuousPain();
            if (wound.isBleeding()) {
                pain += 0.5f;
            }
        }
        return pain;
    }

    public float getHealthRatioOf(float otherMax) {
        return otherMax <= 0f ? 0f : health / otherMax;
    }
}
