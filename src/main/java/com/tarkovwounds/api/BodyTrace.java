package com.tarkovwounds.api;

import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.EyeSide;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.WeakHashMap;
import java.util.HashMap;
import static com.tarkovwounds.core.BodyPart.*;

/** Intersect a segment in model pixels. X points to the wearer's left, Z forward, Y up. */
public final class BodyTrace {
    private static final float RAD = (float)(Math.PI/180);
    public record Hit(BodyPart part, EyeSide eye, Vec3 point, Vec3 rest, Vec3 direction, boolean face, BodyPart exit) {}
    private record Sample(long tick, HashMap<Integer,Hit> hits) {}
    private static final WeakHashMap<Entity,Sample> SAMPLES = new WeakHashMap<>();
    private final Vec3 start, end, a, b;
    private Hit hit;
    private BodyPart second;
    private double firstT=2, secondT=2;

    public static void remember(Entity projectile, Player player, Hit hit) {
        if (projectile==null || player.level().isClientSide() || hit==null) return;
        long tick=player.level().getGameTime();
        Sample sample=SAMPLES.get(projectile);
        if (sample==null || sample.tick!=tick) {
            sample=new Sample(tick,new HashMap<>());
            SAMPLES.put(projectile,sample);
        }
        sample.hits.put(player.getId(),hit);
    }

    public static Hit impact(Player player, Entity projectile) {
        if (projectile==null) return null;
        Sample sample=player.level().isClientSide()?null:SAMPLES.get(projectile);
        if (sample!=null && sample.tick==player.level().getGameTime()) {
            Hit saved=sample.hits.get(player.getId());
            if (saved!=null) return saved;
        }
        Vec3 v=projectile.getDeltaMovement();
        if (v.lengthSqr()<1e-10) return null;
        return cast(player,projectile.position().subtract(v.normalize().scale(.1)),projectile.position().add(v));
    }

    public static Hit cast(Player p, Vec3 start, Vec3 end) {
        return cast(p,start,end,p.position());
    }

    public static Hit cast(Player p, Vec3 start, Vec3 end, Vec3 base) {
        if (start.distanceToSqr(end)<1e-12) return null;
        boolean prone=HitGeometry.isLying(p);
        boolean sitting=p.isPassenger();
        boolean crouch=!prone && !sitting && p.isCrouching();
        float yaw=p.yBodyRot*RAD;
        double size=Math.max(.01,p.getScale())*.9375/16;
        boolean down=ProneState.get(p)==ProneState.DOWN;
        float fall=prone?ProneState.fall(p,0):0;
        var rest=down?ProneState.rest(p):null;
        BodyTrace trace=new BodyTrace(start,end,local(start,base,yaw,size,fall),local(end,base,yaw,size,fall));
        float phase=p.walkAnimation.position();
        float speed=Math.min(1,p.walkAnimation.speed());
        float tilt=crouch?.50f:0;
        double neck=crouch?19:24;
        double front=crouch?3:0;
        float headYaw=net.minecraft.util.Mth.wrapDegrees(p.getYHeadRot()-p.yBodyRot)*RAD;
        if (prone) headYaw=down?rest.cheek()*fall:net.minecraft.util.Mth.clamp(headYaw,-.45f,.45f);
        trace.box(HEAD,new Vec3(0,neck,prone?(down?-2.7*fall:-3.1):front),
                new AABB(-4,0,-4,4,8,4),new Vec3(0,24,0),
                headYaw,prone?(down?-.08f*fall+.26f*Math.sin(fall*Math.PI):-.86f):p.getXRot()*RAD,0);
        for (BodyPart part:new BodyPart[]{THORAX,STOMACH}) {
            trace.box(part,new Vec3(0,neck,front),part==THORAX ? new AABB(-4,-7,-2,4,0,2)
                    : new AABB(-4,-12,-2,4,-7,2),new Vec3(0,24,0),0,tilt,0);
        }
        double stride=Math.cos(phase*.6662)*speed;
        double drag=down?0:Math.sin(phase*.6)*Math.min(3*speed,1);
        for (int sign:new int[]{-1,1}) {
            boolean left=sign>0;
            boolean main=(p.getMainArm()==net.minecraft.world.entity.HumanoidArm.LEFT)==left;
            double arm=-sign*stride + (crouch?.4:0);
            if (main && p.swinging) arm+=Math.sin(Math.sqrt(p.getAttackAnim(1))*Math.PI)*1.5;
            if (p.isUsingItem() && (main==(p.getUsedItemHand()==net.minecraft.world.InteractionHand.MAIN_HAND)))
                arm=1.2-p.getXRot()*RAD;
            boolean gun=!(p.getMainHandItem().isEmpty()) && net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getKey(p.getMainHandItem().getItem()).getNamespace().equals("tacz");
            if (gun && !prone) arm=1.4-p.getXRot()*RAD;
            double spread=prone?(down?(left?rest.leftArm():rest.rightArm())*fall:-sign*2.15-drag*.42):-sign*.06;
            trace.box(left?LEFT_ARM:RIGHT_ARM,new Vec3(sign*5,neck-2,front),
                    new AABB(left?-1:-3,-10,-2,left?3:1,2,2),new Vec3(sign*5,22,0),
                    gun&&!prone?sign*.28:0,down?-(left?.61:.69)*Math.sin(fall*Math.PI):prone?0:-arm,spread);
            trace.box(left?LEFT_LEG:RIGHT_LEG,new Vec3(sign*1.9,crouch?10:12,crouch?-4:0),
                    new AABB(-2,-12,-2,2,0,2),new Vec3(sign*1.9,12,0),
                    sitting?-sign*.31:0,prone?0:sitting?-1.41:-sign*stride*1.4,
                    down?(left?rest.leftLeg():rest.rightLeg())*fall:prone?(left?-.23:.13)+drag*.1:0);
        }
        Hit h=trace.hit;
        return h==null?null:new Hit(h.part,h.eye,h.point,h.rest,h.direction,h.face,trace.second);
    }

    private BodyTrace(Vec3 start, Vec3 end, Vec3 a, Vec3 b) {
        this.start=start; this.end=end; this.a=a; this.b=b;
    }

    private static Vec3 local(Vec3 point,Vec3 base,float yaw,double size,float fall) {
        Vec3 q=point.subtract(base).yRot(yaw);
        if(fall>0) {
            double a=fall*Math.PI/2,s=Math.sin(a),c=Math.cos(a);
            double dy=q.y-.158*s*size*16/.9375,dz=q.z+.94*fall*size*16/.9375;
            q=new Vec3(q.x,dy*c+dz*s,dz*c-dy*s);
        }
        return q.scale(1/size);
    }

    private static Vec3 inverse(Vec3 p,Vec3 pivot,double yaw,double pitch,double roll) {
        return p.subtract(pivot).zRot((float)-roll).yRot((float)yaw).xRot((float)pitch);
    }

    private void box(BodyPart part,Vec3 pivot,AABB bounds,Vec3 rest,double yaw,double pitch,double roll) {
        Vec3 from=inverse(a,pivot,yaw,pitch,roll), to=inverse(b,pivot,yaw,pitch,roll);
        Vec3 pos=bounds.contains(from)?from:bounds.clip(from,to).orElse(null);
        if (pos==null) return;
        double t=from.distanceTo(pos)/from.distanceTo(to);
        if (t>=firstT) {
            if (t<secondT && t>firstT+1e-6) { second=part; secondT=t; }
            return;
        }
        if (hit!=null) { second=hit.part; secondT=firstT; }
        firstT=t;
        Vec3 dir=to.subtract(from).normalize();
        boolean face=part==HEAD && pos.z>3.999 && dir.z<0 && pos.y<6;
        EyeSide eye=face && pos.y>=3 && pos.y<=4.25 && Math.abs(pos.x)>=1 && Math.abs(pos.x)<=3
                ? (pos.x>0?EyeSide.LEFT:EyeSide.RIGHT) : null;
        hit=new Hit(part,eye,start.lerp(end,t),rest.add(pos),dir,face,null);
    }
}
