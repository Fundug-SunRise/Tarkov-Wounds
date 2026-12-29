package com.tarkovwounds.api;

import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.EyeSide;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Fallback for damage events supplying a contact point without a tracked projectile. */
public final class HitGeometry {
    public static final double HEAD_MIN_REL_Y = 0.80;
    public static final double LEG_MAX_REL_Y = 0.40;
    public static final double THORAX_MIN_REL_Y = 0.60;
    /** Vanilla 0.6 wide box (half-width 0.30): arms are the outer half of the box. */
    public static final double ARM_EDGE_LOCAL_X = 0.15;

    /** Vanilla SWIMMING pose (0.6 x 0.6): local Z runs -0.30 (feet) .. +0.30 (head). */
    public static final double LYING_ARM_EDGE_LOCAL_X = 0.15;
    public static final double LYING_HEAD_MIN_LOCAL_Z = 0.12;
    public static final double LYING_LEG_MAX_LOCAL_Z = -0.12;

    private HitGeometry() {
    }

    /** Signed distance of the point along the victim's right axis (+ = victim's right). */
    public static double localX(Player victim, double worldX, double worldZ) {
        double yaw = Math.toRadians(victim.getYRot());
        double dx = worldX - victim.getX();
        double dz = worldZ - victim.getZ();
        return dx * (-Math.cos(yaw)) + dz * (-Math.sin(yaw));
    }

    /** Signed distance of the point along the victim's look axis (+ = in front). */
    public static double localZ(Player victim, double worldX, double worldZ) {
        double yaw = Math.toRadians(victim.getYRot());
        double dx = worldX - victim.getX();
        double dz = worldZ - victim.getZ();
        return dx * (-Math.sin(yaw)) + dz * Math.cos(yaw);
    }

    /** Medical unconsciousness, both legs disabled, or another mod's ground crawl. */
    public static boolean isLying(Player victim) {
        if (victim == null) return false;
        return ProneState.get(victim) != ProneState.NORMAL ||
                (!victim.isPassenger() && !victim.isSwimming() &&
                 (victim.getForcedPose() == Pose.SWIMMING || victim.getPose() == Pose.SWIMMING));
    }

    public static BodyPart resolve(Player victim, double hitX, double hitY, double hitZ, boolean headshot) {
        double x = localX(victim, hitX, hitZ);
        if (isLying(victim)) {
            return resolveLying(x, localZ(victim, hitX, hitZ));
        }
        double height = Math.max(0.1, victim.getBbHeight());
        double relY = (hitY - victim.getY()) / height;

        if (headshot || relY >= HEAD_MIN_REL_Y) {
            return BodyPart.HEAD;
        }
        if (relY < LEG_MAX_REL_Y) {
            return x >= 0.0 ? BodyPart.RIGHT_LEG : BodyPart.LEFT_LEG;
        }
        if (Math.abs(x) > ARM_EDGE_LOCAL_X) {
            return x > 0.0 ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM;
        }
        return relY >= THORAX_MIN_REL_Y ? BodyPart.THORAX : BodyPart.STOMACH;
    }

    /** Lying (knocked-out / crawling) hit resolution along the body: +localZ is the head end, -localZ the feet. */
    static BodyPart resolveLying(double localX, double localZ) {
        if (localZ >= LYING_HEAD_MIN_LOCAL_Z) {
            return BodyPart.HEAD;
        }
        if (localZ <= LYING_LEG_MAX_LOCAL_Z) {
            return localX >= 0.0 ? BodyPart.RIGHT_LEG : BodyPart.LEFT_LEG;
        }
        if (Math.abs(localX) > LYING_ARM_EDGE_LOCAL_X) {
            return localX > 0.0 ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM;
        }
        return localZ >= 0.0 ? BodyPart.THORAX : BodyPart.STOMACH;
    }

    public static BodyPart resolve(Player victim, Vec3 hitPos, boolean headshot) {
        return resolve(victim, hitPos.x, hitPos.y, hitPos.z, headshot);
    }

    /** Eye on the same side as a head impact. */
    public static EyeSide eyeSide(Player victim, double hitX, double hitZ) {
        return localX(victim, hitX, hitZ) >= 0.0 ? EyeSide.RIGHT : EyeSide.LEFT;
    }

    public static EyeSide eyeSide(Player victim, Vec3 hitPos) {
        return eyeSide(victim, hitPos.x, hitPos.z);
    }
}
