package com.tarkovwounds.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Compact core-physiology suite: 7 tests (damage, organs, eyes, armor, fainting, blood, timers, dressing rules). */
class DamageEngineTest {
    private static final float EPS = 0.005f;
    private static final DamageSettings S = DamageSettings.defaults();

    private static HitOutcome hit(PlayerWounds state, BodyPart part, float damage, WoundType type, float faintRoll) {
        return DamageEngine.applyHit(state, part, damage, type, null, 0.99f, 0.5f, faintRoll, 0.5f, S);
    }

    private static HitOutcome hit(PlayerWounds state, BodyPart part, float damage, WoundType type) {
        return hit(state, part, damage, type, 0.99f);
    }

    private static HitOutcome thoraxHit(PlayerWounds state, float damage, float organRoll) {
        return DamageEngine.applyHit(state, BodyPart.THORAX, damage, WoundType.GUNSHOT, null,
                0.99f, 0.5f, 0.99f, organRoll, 0.5f, S);
    }

    @Test
    void healthyStateArmHitsAndRareFaint() {
        PlayerWounds fresh = new PlayerWounds();
        assertEquals(100f, fresh.getBlood(), EPS);
        assertEquals(0f, fresh.getPain(), EPS);
        for (Organ organ : Organ.values()) {
            assertEquals(100f, fresh.getOrganHealth(organ), EPS);
        }
        assertEquals(12f, fresh.getLimb(BodyPart.HEAD).getMaxHealth(), EPS);
        assertEquals(32f, fresh.getLimb(BodyPart.THORAX).getMaxHealth(), EPS);
        assertEquals(24f, fresh.getLimb(BodyPart.STOMACH).getMaxHealth(), EPS);
        assertEquals(18f, fresh.getLimb(BodyPart.RIGHT_ARM).getMaxHealth(), EPS);
        assertEquals(22f, fresh.getLimb(BodyPart.LEFT_LEG).getMaxHealth(), EPS);
        assertFalse(fresh.isCritical());
        assertEquals(0, fresh.getCriticalTicks());
        assertTrue(hit(fresh, BodyPart.THORAX, 0f, WoundType.GUNSHOT, 0f).ignored(), "zero damage is ignored");
        assertEquals(32f, fresh.getLimb(BodyPart.THORAX).getHealth(), EPS);

        // Arm: pain builds slowly (gunshot pain factor 2.0), the limb disables only on the second 9-damage hit.
        PlayerWounds state = new PlayerWounds();
        HitOutcome first = hit(state, BodyPart.RIGHT_ARM, 9f, WoundType.GUNSHOT, 0f);
        assertEquals(9f, state.getLimb(BodyPart.RIGHT_ARM).getHealth(), EPS);
        assertFalse(first.newlyDisabled());
        assertEquals(3, first.woundStage());
        assertEquals(880, first.bleedTicksAdded(), "stage-3 gunshot: 220 * 4 ticks");
        assertEquals(18f, state.getPain(), EPS);
        assertEquals(19.8f, state.getShock(), EPS);
        assertFalse(first.fainted(), "a single rifle hit never knocks out");

        HitOutcome second = hit(state, BodyPart.RIGHT_ARM, 9f, WoundType.GUNSHOT, 0f);
        assertTrue(second.newlyDisabled());
        assertEquals(46f, state.getPain(), EPS, "18 + 18 + 10 (disabled limb)");
        assertEquals(45.6f, state.getShock(), EPS, "19.8 + 19.8 + 6 (disabled limb)");
        assertFalse(second.fainted(), "pain 46 is still below faintThreshold 55");
        assertEquals(1, state.getLimb(BodyPart.RIGHT_ARM).getWounds().size(), "same-family wounds merge");

        HitOutcome third = hit(state, BodyPart.RIGHT_ARM, 9f, WoundType.GUNSHOT, 0f);
        assertTrue(third.fainted(), "pain 64 exceeds the threshold and the roll is 0");
        assertTrue(state.isUnconscious());
        assertFalse(state.isCritical(), "an ordinary faint has no death countdown");
        assertEquals(1200, state.getUnconsciousTicks(), "recovery roll 0.5 -> 60 s");
        assertEquals(0, state.getCriticalTicks());

        PlayerWounds lucky = new PlayerWounds();
        for (int i = 0; i < 3; i++) {
            hit(lucky, BodyPart.RIGHT_ARM, 9f, WoundType.GUNSHOT);
        }
        assertFalse(lucky.isUnconscious(), "roll 0.99 stays on the feet");
    }

    @Test
    void thoraxHitsStrikeOnePrimaryOrganByRoll() {
        // organRoll < 0.35: the heart is struck for 10 * 4.0 = 40, lungs take 35% collateral (11.2).
        PlayerWounds heartSide = new PlayerWounds();
        HitOutcome h1 = thoraxHit(heartSide, 10f, 0.1f);
        assertEquals(60f, heartSide.getOrganHealth(Organ.HEART), EPS, "heart: 10 * 4.0");
        assertEquals(88.8f, heartSide.getOrganHealth(Organ.LUNGS), EPS, "lungs: 10 * 3.2 * 0.35 collateral");
        assertEquals(40f, h1.organDamage().get(Organ.HEART), EPS);
        assertEquals(11.2f, h1.organDamage().get(Organ.LUNGS), EPS);
        assertEquals(20f, heartSide.getPain(), EPS);
        assertEquals(22f, heartSide.getShock(), EPS);

        HitOutcome h2 = thoraxHit(heartSide, 10f, 0.1f);
        assertEquals(20f, heartSide.getOrganHealth(Organ.HEART), EPS);
        assertEquals(List.of(Organ.HEART), h2.newlyCriticalOrgans());
        assertEquals(45f, heartSide.getPain(), EPS, "20 + 20 + 5 (critical organ)");
        assertEquals(50f, heartSide.getShock(), EPS, "22 + 22 + 6");
        assertFalse(h2.enteredCritical());

        HitOutcome h3 = thoraxHit(heartSide, 10f, 0.1f);
        assertEquals(0f, heartSide.getOrganHealth(Organ.HEART), EPS);
        assertEquals(66.4f, heartSide.getOrganHealth(Organ.LUNGS), EPS);
        assertEquals(List.of(Organ.HEART), h3.newlyFailedOrgans());
        assertEquals(20f, h3.organDamage().get(Organ.HEART), EPS);
        assertEquals(79f, heartSide.getPain(), EPS, "45 + 20 + 14 (failed organ)");
        assertEquals(94f, heartSide.getShock(), EPS, "50 + 22 + 22");
        assertTrue(h3.enteredCritical());
        assertEquals(600, heartSide.getCriticalTicks(), "plain organ-failure collapse: 30 s before timer rules");

        // organRoll >= 0.35: the lungs are struck for 10 * 3.2 = 32, heart takes 20% collateral (8).
        PlayerWounds lungSide = new PlayerWounds();
        HitOutcome l1 = thoraxHit(lungSide, 10f, 0.9f);
        assertEquals(68f, lungSide.getOrganHealth(Organ.LUNGS), EPS);
        assertEquals(92f, lungSide.getOrganHealth(Organ.HEART), EPS, "heart: 10 * 4.0 * 0.20 collateral");
        assertEquals(32f, l1.organDamage().get(Organ.LUNGS), EPS);
        assertEquals(8f, l1.organDamage().get(Organ.HEART), EPS);
        thoraxHit(lungSide, 10f, 0.9f);
        HitOutcome l3 = thoraxHit(lungSide, 10f, 0.9f);
        assertEquals(4f, lungSide.getOrganHealth(Organ.LUNGS), EPS);
        assertEquals(List.of(Organ.LUNGS), l3.newlyCriticalOrgans());
        assertFalse(l3.enteredCritical());
        HitOutcome l4 = thoraxHit(lungSide, 10f, 0.9f);
        assertEquals(List.of(Organ.LUNGS), l4.newlyFailedOrgans());
        assertEquals(68f, lungSide.getOrganHealth(Organ.HEART), EPS);
        assertTrue(l4.enteredCritical());
        assertEquals(100f, lungSide.getShock(), EPS);
    }

    @Test
    void headBrainEyesAndStomachLiver() {
        PlayerWounds state = new PlayerWounds();
        HitOutcome minor = DamageEngine.applyHit(state, BodyPart.HEAD, 3f, WoundType.GUNSHOT,
                EyeSide.RIGHT, 0f, 0.5f, 0.99f, S);
        assertEquals(83.5f, state.getOrganHealth(Organ.BRAIN), EPS, "brain: 3 * 5.5");
        assertEquals(16.5f, minor.organDamage().get(Organ.BRAIN), EPS);
        assertTrue(minor.eyeInjured());
        assertEquals(EyeCondition.IRRITATED, state.getRightEye());
        assertEquals(9.6f, state.getPain(), EPS, "3 * 2.0 * 1.1 + 3 (irritated eye)");
        assertEquals(9.93f, state.getShock(), EPS, "3 * 2.2 * 1.05 + 3");
        assertFalse(minor.enteredCritical());

        PlayerWounds blinded = new PlayerWounds();
        HitOutcome severe = DamageEngine.applyHit(blinded, BodyPart.HEAD, 8f, WoundType.GUNSHOT,
                EyeSide.RIGHT, 0f, 0.5f, 0.99f, S);
        assertEquals(56f, blinded.getOrganHealth(Organ.BRAIN), EPS, "brain: 8 * 5.5 = 44 damage");
        assertTrue(severe.eyeBecameBlind());
        assertEquals(EyeCondition.BLIND, blinded.getRightEye());
        assertTrue(blinded.isOneEyeBlind());
        assertEquals(25.6f, blinded.getPain(), EPS, "8 * 2.0 * 1.1 + 8 (blind eye)");
        assertEquals(26.48f, blinded.getShock(), EPS, "8 * 2.2 * 1.05 + 8");

        PlayerWounds failed = new PlayerWounds();
        HitOutcome catastrophic = DamageEngine.applyHit(failed, BodyPart.HEAD, 20f, WoundType.GUNSHOT,
                null, 0f, 0.4f, 0.99f, S);
        assertTrue(failed.isOrganFailed(Organ.BRAIN));
        assertEquals(List.of(Organ.BRAIN), catastrophic.newlyFailedOrgans());
        assertTrue(catastrophic.enteredCritical());
        assertTrue(failed.isUnconscious());
        assertEquals(EyeCondition.HEALTHY, failed.getLeftEye(), "No face intersection");
        assertEquals(69f, failed.getPain(), EPS, "(20 * 2.0 + 10 disabled head) * 1.1 + 14");

        PlayerWounds stomach = new PlayerWounds();
        HitOutcome first = hit(stomach, BodyPart.STOMACH, 10f, WoundType.GUNSHOT);
        assertEquals(34f, first.organDamage().get(Organ.LIVER), EPS, "liver: 10 * 3.4");
        assertEquals(66f, stomach.getOrganHealth(Organ.LIVER), EPS);
        assertEquals(14f, stomach.getLimb(BodyPart.STOMACH).getHealth(), EPS);
        stomach.setOrganHealth(Organ.LIVER, 5f);
        stomach.setPain(0f);
        HitOutcome lethal = hit(stomach, BodyPart.STOMACH, 5f, WoundType.GUNSHOT);
        assertTrue(stomach.isOrganFailed(Organ.LIVER));
        assertEquals(List.of(Organ.LIVER), lethal.newlyFailedOrgans());
        assertTrue(lethal.enteredCritical());
        assertTrue(stomach.isCritical());
    }

    @Test
    void armorTiersReduceHitsAndD308HeadshotSurvivesNetherite() {
        // Tier multipliers: none 1.0, iron 0.70, diamond 0.55, netherite 0.40 (reduction capped at 90%).
        assertEquals(1.0f, ArmorRules.damageMultiplier(0, 0.30f, 0.45f, 0.60f), EPS);
        assertEquals(0.70f, ArmorRules.damageMultiplier(1, 0.30f, 0.45f, 0.60f), EPS);
        assertEquals(0.55f, ArmorRules.damageMultiplier(2, 0.30f, 0.45f, 0.60f), EPS);
        assertEquals(0.40f, ArmorRules.damageMultiplier(3, 0.30f, 0.45f, 0.60f), EPS);
        assertEquals(0.10f, ArmorRules.damageMultiplier(3, 0.5f, 0.5f, 0.99f), EPS, "never below 10% damage");
        assertEquals(1.0f, ArmorRules.damageMultiplier(1, -1f, 0f, 0f), EPS, "negative reduction is ignored");

        // TACZ .308 rifle headshot: fn_fal 13 damage * 1.8 headshot multiplier = 23.4.
        float d308 = 13f * 1.8f;
        PlayerWounds bare = new PlayerWounds();
        HitOutcome bareHit = hit(bare, BodyPart.HEAD, d308, WoundType.GUNSHOT);
        assertTrue(bare.isOrganFailed(Organ.BRAIN), "no helmet: brain 100 - 23.4 * 5.5 -> failed");
        assertTrue(bareHit.enteredCritical());
        assertEquals(100f, bareHit.organDamage().get(Organ.BRAIN), EPS, "all 100 brain HP destroyed (128.7 raw)");

        float[] multipliers = {0.70f, 0.55f, 0.40f};
        float[] brainLeft = {9.91f, 29.215f, 48.52f};
        for (int i = 0; i < multipliers.length; i++) {
            PlayerWounds armored = new PlayerWounds();
            HitOutcome armoredHit = hit(armored, BodyPart.HEAD, d308 * multipliers[i], WoundType.GUNSHOT);
            assertEquals(brainLeft[i], armored.getOrganHealth(Organ.BRAIN), 0.01f, "iron/diamond/netherite brain left");
            assertFalse(armored.isOrganFailed(Organ.BRAIN), "tier " + (i + 1) + " keeps the brain alive");
            // A surviving brain does not rule out critical shock from a destroyed head zone.
            boolean destroyed = i < 2;
            assertEquals(destroyed, armored.isLimbDisabled(BodyPart.HEAD));
            assertEquals(destroyed, armored.isCritical(), "only netherite keeps the head above 0 HP");
            assertEquals(destroyed, armoredHit.enteredCritical());
        }
        PlayerWounds netherite = new PlayerWounds();
        hit(netherite, BodyPart.HEAD, d308 * 0.40f, WoundType.GUNSHOT);
        assertFalse(netherite.isOrganCritical(Organ.BRAIN), "netherite keeps the brain above the critical zone");

        PlayerWounds chest = new PlayerWounds();
        hit(chest, BodyPart.THORAX, d308 * 0.40f, WoundType.GUNSHOT); // default roll 0.5 -> lungs primary
        assertEquals(70.05f, chest.getOrganHealth(Organ.LUNGS), 0.01f, "netherite chestplate: 9.36 * 3.2 = 29.95 lung damage");
        assertEquals(92.51f, chest.getOrganHealth(Organ.HEART), 0.01f, "collateral: 9.36 * 4.0 * 0.20 = 7.49");
    }

    @Test
    void rareFaintCriticalCountdownFinisherAndSeverityRules() {
        assertEquals(600, FaintRules.recoveryTicks(0f));
        assertEquals(1200, FaintRules.recoveryTicks(0.5f));
        assertEquals(1800, FaintRules.recoveryTicks(1f));

        PlayerWounds calm = new PlayerWounds();
        assertFalse(hit(calm, BodyPart.THORAX, 9f, WoundType.GUNSHOT, 0f).fainted(),
                "one 9-damage hit (pain 18, shock 19.8) never knocks out, even on a roll of 0");
        PlayerWounds pained = new PlayerWounds();
        pained.setPain(54.5f);
        HitOutcome fainted = hit(pained, BodyPart.THORAX, 9f, WoundType.GUNSHOT, 0f);
        assertTrue(fainted.fainted(), "pain 72.5 and a roll of 0 faint");
        assertEquals(1200, pained.getUnconsciousTicks());
        assertFalse(pained.isCritical());
        PlayerWounds lucky = new PlayerWounds();
        lucky.setPain(54.5f);
        assertFalse(hit(lucky, BodyPart.THORAX, 9f, WoundType.GUNSHOT, 0.99f).fainted());
        PlayerWounds heavy = new PlayerWounds();
        assertTrue(hit(heavy, BodyPart.RIGHT_ARM, 30f, WoundType.GUNSHOT, 0f).fainted(), "heavy disabling hit");
        assertEquals(1200, heavy.getUnconsciousTicks());
        assertFalse(heavy.isCritical());

        // Critical condition by shock or low blood + countdown expiry.
        PlayerWounds shock = new PlayerWounds();
        shock.setShock(99f);
        HitOutcome shockHit = hit(shock, BodyPart.RIGHT_ARM, 1f, WoundType.GUNSHOT, 0f);
        assertEquals(100f, shock.getShock(), EPS);
        assertTrue(shockHit.enteredCritical());
        assertEquals(600, shock.getCriticalTicks());
        PlayerWounds lowBlood = new PlayerWounds();
        lowBlood.setBlood(15f);
        assertTrue(hit(lowBlood, BodyPart.RIGHT_ARM, 1f, WoundType.GUNSHOT, 0f).enteredCritical());
        assertTrue(lowBlood.isCritical());
        shock.setCriticalTicks(2);
        WoundTicker.TimerResult first = WoundTicker.advanceTimersAndBleeding(shock);
        assertFalse(first.criticalExpired());
        assertEquals(1, shock.getCriticalTicks());
        WoundTicker.TimerResult second = WoundTicker.advanceTimersAndBleeding(shock);
        assertTrue(second.criticalExpired());
        assertEquals(0, shock.getCriticalTicks());
        assertFalse(shock.isCritical(), "critical flag is derived from the countdown");
        assertTrue(shock.isUnconscious(), "the player stays down after the countdown expires");
        assertTrue(WoundTicker.enterCriticalIfNeeded(shock, S), "still physiologically critical -> countdown restarts");
        assertEquals(600, shock.getCriticalTicks());

        // Finisher rules: x2 damage, 2% blood per base damage, 6 s cap then -4 s per further hit.
        assertEquals(20f, FinisherRules.finisherDamage(10f, 2f), EPS);
        assertEquals(20f, FinisherRules.finisherBloodLoss(10f, 2f), EPS);
        PlayerWounds downed = new PlayerWounds();
        downed.setCriticalTicks(600);
        downed.setUnconscious(true);
        FinisherRules.applyCriticalTimerAfterFinisher(downed, false, 120, 80);
        assertEquals(120, downed.getCriticalTicks());
        FinisherRules.applyCriticalTimerAfterFinisher(downed, true, 120, 80);
        assertEquals(40, downed.getCriticalTicks());
        FinisherRules.applyCriticalTimerAfterFinisher(downed, true, 120, 80);
        assertEquals(1, downed.getCriticalTicks(), "countdown never drops below 1 tick inside the pipeline");

        // Severity-aware critical timers.
        assertEquals(600, CriticalTimerRules.forNewCritical(600, false, 9f, 300, 120, 30f), "plain collapse keeps 30 s");
        assertEquals(300, CriticalTimerRules.forNewCritical(600, true, 9f, 300, 120, 30f), "new organ failure: 15 s");
        assertEquals(120, CriticalTimerRules.forNewCritical(600, true, 48f, 300, 120, 30f), "organ + high caliber: 6 s");
        assertEquals(120, CriticalTimerRules.forNewCritical(600, false, 30f, 300, 120, 30f), "high caliber at threshold: 6 s");
        assertEquals(80, CriticalTimerRules.forNewCritical(80, true, 50f, 300, 120, 30f), "never raises a shorter timer");
        assertEquals(1, CriticalTimerRules.forNewCritical(600, true, 50f, 0, 0, 30f), "caps below one tick clamp to 1");
    }

    @Test
    void heavyBleedingTriplesLossAndDressingKeepsFractures() {
        PlayerWounds light = new PlayerWounds();
        hit(light, BodyPart.RIGHT_ARM, 9f, WoundType.GUNSHOT); // stage-3 gunshot: 0.84%/s
        assertFalse(WoundTicker.isHeavyBleeding(light.getLimb(BodyPart.RIGHT_ARM)));
        assertEquals(0.84f, WoundTicker.externalBloodLossPerSecond(light, S), EPS);

        // Second hit disables the arm: bleeding from a disabled limb becomes heavy (x3) and adds +8 shock floor.
        hit(light, BodyPart.RIGHT_ARM, 9f, WoundType.GUNSHOT);
        assertTrue(light.getLimb(BodyPart.RIGHT_ARM).isDisabled());
        assertTrue(WoundTicker.isHeavyBleeding(light.getLimb(BodyPart.RIGHT_ARM)));
        assertTrue(WoundTicker.isHeavyBleeding(light));
        assertEquals(2.52f, WoundTicker.externalBloodLossPerSecond(light, S), EPS, "0.84 * 3");
        assertEquals(11f, WoundTicker.shockFloor(light, S), EPS, "3 (bleeding) + 8 (heavy bleeding)");
        float before = light.getBlood();
        WoundTicker.updateBlood(light, S);
        assertEquals(before - 2.52f / 20f, light.getBlood(), EPS, "heavy bleeding drains 3x per tick");

        // A bleeding through-wound is heavy even on a healthy limb; softening with a sterile dressing keeps fractures.
        PlayerWounds through = new PlayerWounds();
        through.getLimb(BodyPart.LEFT_LEG).addWound(new Wound(WoundType.THROUGH_WOUND, 1, 100));
        assertTrue(WoundTicker.isHeavyBleeding(through.getLimb(BodyPart.LEFT_LEG)));
        assertEquals(1.26f, WoundTicker.externalBloodLossPerSecond(through, S), EPS, "0.42 * 3");

        PlayerWounds fractured = new PlayerWounds();
        LimbState leg = fractured.getLimb(BodyPart.RIGHT_LEG);
        leg.addWound(new Wound(WoundType.FRACTURE, 1, 0));
        leg.addWound(new Wound(WoundType.GUNSHOT, 3, 100));
        leg.stopBleeding();
        leg.softenWoundsExcept(WoundType.FRACTURE);
        assertTrue(fractured.hasFracture(BodyPart.RIGHT_LEG), "dressing must never remove a fracture");
        assertEquals(WoundType.GUNSHOT, leg.getWounds().get(1).type());
        assertEquals(2, leg.getWounds().get(1).stage(), "soft-tissue wounds are still softened");
        assertFalse(leg.getWounds().get(1).isBleeding());
    }

    @Test
    void woundBleedingAndBloodRules() {
        for (WoundType dry : new WoundType[]{WoundType.BLUNT, WoundType.FRACTURE, WoundType.BURN}) {
            assertFalse(dry.canBleed());
            assertEquals(0, dry.bleedTicksForStage(3));
            assertEquals(0f, dry.bloodLossForStage(3), EPS);
        }
        assertEquals(220, WoundType.GUNSHOT.bleedTicksForStage(1));
        assertEquals(484, WoundType.GUNSHOT.bleedTicksForStage(2));
        assertEquals(880, WoundType.GUNSHOT.bleedTicksForStage(3));
        assertEquals(0.30f, WoundType.GUNSHOT.bloodLossForStage(1), EPS);
        assertEquals(0.84f, WoundType.GUNSHOT.bloodLossForStage(3), EPS);

        PlayerWounds state = new PlayerWounds();
        hit(state, BodyPart.THORAX, 10f, WoundType.GUNSHOT); // 10/32 = 0.31 -> stage 2 gunshot: bleeding 0.54%/s
        float before = state.getBlood();
        assertTrue(WoundTicker.updateBlood(state, S));
        assertEquals(before - 0.54f / 20f, state.getBlood(), EPS);

        PlayerWounds dry = new PlayerWounds();
        dry.setBlood(70f);
        dry.setTicksSinceDamage(1000);
        assertTrue(WoundTicker.updateBlood(dry, S), "natural regeneration below the 75% cap");
        assertEquals(70.01f, dry.getBlood(), EPS);
        dry.setBlood(74.995f);
        WoundTicker.updateBlood(dry, S);
        assertEquals(75f, dry.getBlood(), EPS, "natural regeneration never passes 75%");
    }
}
