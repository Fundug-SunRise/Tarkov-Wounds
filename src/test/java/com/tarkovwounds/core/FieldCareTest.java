package com.tarkovwounds.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.tarkovwounds.core.BodyPart.*;
import static com.tarkovwounds.core.Treatment.*;

class FieldCareTest {
    private static final DamageSettings SETTINGS = DamageSettings.defaults();
    private final PlayerWounds state = new PlayerWounds();
    private final LimbState arm = state.getLimb(LEFT_ARM);
    private final LimbState leg = state.getLimb(RIGHT_LEG);

    private void hit(BodyPart part, float damage, WoundType type) {
        DamageEngine.applyHit(state, part, damage, type, null, 1, 1, 1, SETTINGS);
    }

    @Test void bandageIsLocalAndCannotTreatArterialBleeding() {
        hit(LEFT_ARM, 2, WoundType.LACERATION);
        hit(RIGHT_LEG, 4, WoundType.THROUGH_WOUND);
        assertFalse(BANDAGE.apply(state, RIGHT_LEG));
        assertFalse(TOURNIQUET.apply(state, LEFT_ARM));
        assertTrue(BANDAGE.apply(state, LEFT_ARM));
        assertFalse(arm.isBleeding());
        assertTrue(arm.hasDressing());
        assertTrue(leg.isBleeding());
        assertFalse(BANDAGE.apply(state, LEFT_ARM));
        assertFalse(TOURNIQUET.apply(state, HEAD));
    }

    @Test void tourniquetIsTemporary() {
        hit(RIGHT_LEG, 6, WoundType.THROUGH_WOUND);
        assertTrue(TOURNIQUET.apply(state, RIGHT_LEG));
        assertEquals(0, WoundTicker.externalBloodLossPerSecond(state, SETTINGS));
        float hp = leg.getHealth();
        for (int i=0; i<900; i++) WoundTicker.advanceTimersAndBleeding(state);
        WoundTicker.exposure(state, false, false, true);
        assertTrue(leg.getHealth() < hp);
        assertTrue(BANDAGE.apply(state, RIGHT_LEG));
        assertFalse(leg.hasTourniquet());
        assertTrue(leg.hasDressing());
        assertFalse(leg.isBleeding());
    }

    @Test void dirtyWoundAndMedicalRecoveryAreLocal() {
        hit(LEFT_ARM, 5, WoundType.LACERATION);
        hit(RIGHT_LEG, 4, WoundType.BURN);
        for (int i=0; i<34; i++) WoundTicker.exposure(state, true, false, true);
        assertTrue(arm.infected());
        assertTrue(leg.infected());
        assertTrue(STERILE_DRESSING.apply(state, LEFT_ARM));
        float hp = leg.getHealth();
        for (int i=0; i<600; i++) WoundTicker.recoverFromTreatment(state);
        assertFalse(arm.infected());
        assertEquals(arm.getMaxHealth(), arm.getHealth(), 0.01f);
        assertTrue(arm.getWounds().isEmpty());
        assertEquals(hp, leg.getHealth());
        assertTrue(leg.infected());
        WoundTicker.exposure(state, false, false, false);
        assertFalse(leg.infected());
    }

    @Test void fragmentsAndFracturesNeedSeparateCare() {
        hit(LEFT_ARM, 22, WoundType.FRAGMENTATION);
        assertTrue(arm.isDisabled() && arm.hasFragment() && state.hasFracture(LEFT_ARM));
        assertTrue(SPLINT.apply(state, LEFT_ARM));
        assertTrue(arm.isDisabled());
        assertTrue(SURGICAL_KIT.apply(state, LEFT_ARM));
        assertFalse(arm.isDisabled() || arm.hasFragment());
        assertFalse(SURGICAL_KIT.apply(state, LEFT_ARM));
    }

    @Test void onlyOverflowPropagates() {
        hit(LEFT_ARM, 18, WoundType.BLUNT);
        assertEquals(leg.getMaxHealth(),leg.getHealth());
        float total = 0;
        hit(LEFT_ARM, 10, WoundType.BLUNT);
        for (BodyPart part : BodyPart.values()) if (part != LEFT_ARM) {
            LimbState other = state.getLimb(part);
            total += other.getMaxHealth() - other.getHealth();
            assertFalse(other.isBleeding());
        }
        assertEquals(7, total, 0.001f);
    }

    @Test void analgesiaExpiresWithoutHealing() {
        hit(RIGHT_LEG, 9, WoundType.LACERATION);
        state.setPain(60);
        assertTrue(LegRules.bansSprint(state));
        float hp = leg.getHealth();
        assertTrue(PAINKILLER.apply(state, HEAD));
        assertFalse(PAINKILLER.apply(state, HEAD));
        assertFalse(LegRules.bansSprint(state));
        for (int i=0;i<1200;i++) WoundTicker.advanceTimersAndBleeding(state);
        assertFalse(state.analgesic());
        assertTrue(LegRules.bansSprint(state));
        assertEquals(hp, leg.getHealth());
    }

    @Test void chestRevivePreservesOtherBleeds() {
        hit(LEFT_ARM, 3, WoundType.LACERATION);
        state.setBlood(12);
        state.setOrganHealth(Organ.BRAIN,0);
        WoundTicker.enterCriticalIfNeeded(state, SETTINGS);
        assertTrue(state.isCritical());
        assertFalse(ADRENALINE.apply(state, LEFT_ARM));
        assertTrue(state.isUnconscious());
        assertTrue(ADRENALINE.apply(state, THORAX));
        assertFalse(state.isUnconscious());
        assertFalse(state.isPhysiologicallyCritical(SETTINGS));
        assertTrue(arm.isBleeding());
        assertTrue(SURGICAL_KIT.needed(state, HEAD));
    }


    @Test void onlyFracturesBlockJump() {
        leg.setHealth(0);
        leg.addWound(new Wound(WoundType.LACERATION,2,200));
        assertEquals(1,LegRules.jumpMultiplier(state));
        leg.addWound(Wound.of(WoundType.FRACTURE,2));
        assertEquals(0,LegRules.jumpMultiplier(state));
        assertTrue(SPLINT.apply(state,RIGHT_LEG));
        assertEquals(1,LegRules.jumpMultiplier(state));
    }

    @Test void surgeryAndPermanentScar() {
        assertTrue(ADRENALINE.apply(state,THORAX));
        state.setEye(EyeSide.LEFT,EyeCondition.IRRITATED);
        state.setEye(EyeSide.RIGHT,EyeCondition.BLIND);
        assertTrue(SURGICAL_KIT.apply(state,HEAD));
        assertEquals(EyeCondition.HEALTHY,state.getLeftEye());
        assertEquals(EyeCondition.SCARRED,state.getRightEye());
        assertFalse(SURGICAL_KIT.needed(state,HEAD));
        state.setEye(EyeSide.LEFT,EyeCondition.BLIND);
        assertTrue(state.hasLostBothEyes());
    }

    @Test void bloodCurve() {
        float previous=0;
        for(int blood=100;blood>=0;blood--) {
            float next=BloodVision.darkness(blood,75,50,30,15);
            if(blood>=75) assertEquals(0,next);
            assertTrue(next>=previous && next<=1 && next-previous<.04);
            previous=next;
        }
        assertEquals(1,previous);
    }
}
