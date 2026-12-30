package com.tarkovwounds.client;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import com.tarkovwounds.api.FieldAction;
import com.tarkovwounds.core.*;
import com.tarkovwounds.config.TarkovConfig;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.neoforged.neoforge.client.event.*;
import org.joml.Vector3f;
import org.joml.Quaternionf;

/** The skin and sleeve follow the elbow-to-wrist axis. The applicator and grasp share a contact point. */
final class MedicHands {
    private static final int O=OverlayTexture.NO_OVERLAY;
    private static final ModelPart.Cube[] arms=new ModelPart.Cube[8];
    private static final ModelPart.Cube[] wraps=new ModelPart.Cube[2];
    static {
        for(int i=0;i<8;i++){
            boolean slim=(i&1)!=0,left=(i&2)!=0,sleeve=(i&4)!=0;
            int w=slim?3:4;
            float grow=sleeve?.23f:0;
            arms[i]=new ModelPart.Cube(left?(sleeve?48:32):40,left?48:(sleeve?32:16),-w/2f,0,-2,
                    w,12,4,grow,grow,grow,false,64,64,EnumSet.allOf(Direction.class));
        }
        for(int i=0;i<2;i++)wraps[i]=new ModelPart.Cube(i==0?81:1,1,-2.45f,0,-2.45f,4.9f,2.6f,4.9f,
                0,0,0,false,128,128,EnumSet.allOf(Direction.class));
    }
    static float ease(float t){t=Mth.clamp(t,0,1);return t*t*(3-2*t);}
    private static float ramp(float t,float a,float b){return ease((t-a)/(b-a));}
    private static float pulse(float t,float a,float b,float c,float d){return ramp(t,a,b)*(1-ramp(t,c,d));}
    private static final float TAU=6.2831853f;
    static void camera(ViewportEvent.ComputeCameraAngles event,AbstractClientPlayer pl){
        FieldAction a=FieldAction.of(pl);
        if(a.treatment()==null || !Minecraft.getInstance().options.getCameraType().isFirstPerson())return;
        float t=FieldItems.phase(pl), weight=TarkovConfig.CAMERA_MOTION.get().floatValue()*pulse(t,0,.18f,.76f,.95f);
        float beat=switch(a.treatment()){
            case ADRENALINE -> 2.5f*pulse(t,.29f,.38f,.39f,.54f);
            case BANDAGE, STERILE_DRESSING -> .95f*Mth.sin(t*TAU*2);
            case PAINKILLER -> -6*pulse(t,.39f,.68f,.7f,.91f);
            default -> .58f*Mth.sin(t*TAU*2);
        };
        float sign=a.part()==BodyPart.RIGHT_ARM?-1:1;
        event.setPitch(Mth.clamp(event.getPitch()+weight*((a.part().isLeg()?8:3)+beat),-89.8f,89.8f));
        event.setRoll(event.getRoll()+weight*sign*(1.9f*Mth.sin(TAU*t)+beat*.48f));
        event.setYaw(event.getYaw()+weight*sign*.92f*Mth.sin(TAU*t));
    }
    private static void limb(PoseStack p,MultiBufferSource buf,int light,AbstractClientPlayer actor,
                             boolean left,Vector3f start,Vector3f end,float roll,float band,boolean dark) {
        Vector3f delta=new Vector3f(end).sub(start);
        float len=delta.length();
        if(len<.01f)return;
        p.pushPose();
        p.translate(start.x,start.y,start.z);
        p.mulPose(new Quaternionf().rotationTo(new Vector3f(0,1,0),delta.normalize()));
        p.mulPose(Axis.YP.rotation(roll));
        p.scale(.61f,len/.75f,.61f);
        var skin=actor.getSkin();
        int i=(skin.model()==PlayerSkin.Model.SLIM?1:0)+(left?2:0);
        var out=buf.getBuffer(RenderType.entityCutoutNoCull(skin.texture()));
        arms[i].compile(p.last(),out,light,O,-1);
        if(actor.isModelPartShown(left?PlayerModelPart.LEFT_SLEEVE:PlayerModelPart.RIGHT_SLEEVE))
            arms[i+4].compile(p.last(),out,light,O,-1);
        if(band>0){
            p.translate(0,.42,0);
            p.scale(1,band,1);
            wraps[dark?1:0].compile(p.last(),buf.getBuffer(FieldItems.SURFACE),light,O,-1);
        }
        p.popPose();
    }
    static void render(RenderHandEvent event){
        var pl=Minecraft.getInstance().player;
        if(pl==null || pl.isSpectator() || pl.isInvisible())return;
        FieldAction a=FieldAction.of(pl);
        if(a.tool()==0)return;
        event.setCanceled(true);
        if(event.getHand()!=InteractionHand.MAIN_HAND)return;
        renderScene(event.getPoseStack(),event.getMultiBufferSource(),event.getPackedLight(),pl,a,FieldItems.phase(pl));
    }
    static void renderScene(PoseStack p,MultiBufferSource buf,int light,AbstractClientPlayer pl,FieldAction a,float t){
        boolean aid=a.patient()!=pl.getId();
        Treatment kind=a.treatment();
        boolean flip=!aid && a.part()==BodyPart.RIGHT_ARM && kind!=null;
        boolean wrap=kind==Treatment.BANDAGE||kind==Treatment.STERILE_DRESSING||kind==Treatment.TOURNIQUET;
        boolean bag=a.tool()==FieldAction.SMALL||a.tool()==FieldAction.LARGE;
        float s=flip?-1:1;
        float weight=ramp(t,0,.18f)*(bag?1:1-ramp(t,.76f,.95f));
        float cycle=TAU*ramp(t,.14f,.84f);
        float angle=cycle*(kind==Treatment.BANDAGE?2:1);
        float push=pulse(t,.18f,.35f,.72f,.9f);
        float depth=aid?.15f*push:0;
        p.pushPose();
        p.translate(0,-.51f*(1-weight)+.008f*Mth.sin(TAU*t*2),-depth);
        Vector3f elbow=new Vector3f(-.55f*s,-.42f,-.28f);
        Vector3f wrist=new Vector3f(.095f*s,-.126f,-.75f);
        Vector3f contact=new Vector3f(elbow).lerp(wrist,.665f);
        Vector3f center=new Vector3f(.08f*s,-.148f,-.64f);
        Vector3f axis=new Vector3f(.45f*s,1,.08f).normalize();
        float scale=.34f,roll=.1f;
        if(kind==Treatment.ADRENALINE){
            axis.set(.69f*s,.84f,.28f).normalize();
            center.set(contact).fma(.4f-.165f*push,axis);
            if(aid)center.set(.06f,-.16f,-.68f-.13f*push);
            if(t<.24f)wrist.lerp(new Vector3f(center).fma(-.185f,axis),1-ramp(t,.14f,.24f));
            scale=.37f;
        }else if(wrap){
            float radius=kind==Treatment.BANDAGE?.182f:.143f;
            center.set(contact).add(s*(.1f*Mth.cos(angle)+.05f*Mth.sin(angle)),radius*Mth.sin(angle),radius*.82f*Mth.cos(angle));
            axis.set(.68f*s,.35f,-.59f).normalize();
            roll=angle;
            scale=.235f;
            if(aid || a.part().isLeg()){
                center.set(.02f*s+.083f*Mth.cos(angle),-.235f+.046f*Mth.sin(angle),-.68f+.05f*Mth.cos(angle));
                wrist.set(-.12f*s,-.24f,-.72f);
            }
        }else if(kind==Treatment.PAINKILLER){
            float swallow=pulse(t,.4f,.67f,.71f,.9f);
            center.set(.11f*s,-.18f+.2f*swallow,-.63f+.21f*swallow);
            axis.set(-.18f*s-.65f*s*swallow,1-1.35f*swallow,.95f*swallow).normalize();
            wrist.set(-.05f,-.05f+.1f*swallow,-.59f+.16f*swallow);
            scale=.28f;
        }else if(kind==Treatment.BLOOD_BAG || kind==Treatment.SALINE){
            center.set(.154f*s,-.2f+.29f*push,-.73f);
            axis.set(-.1f,1,.05f).normalize();
            if(kind==Treatment.SALINE)roll=3.14f*push;
            wrist.set(-.05f,-.22f,-.69f);
            scale=.37f;
        }else if(kind==Treatment.SPLINT){
            center.set(contact).add(0,.082f,.04f);
            axis.set(wrist).sub(elbow).normalize();
            scale=.4f;
        }else{
            center.set(0,-.19f,-.75f);
            axis.set(0,1,-.27f).normalize();
            wrist.set(-.16f,-.21f,-.75f);
            scale=bag?.43f:.38f;
        }
        boolean binding=wrap&&!aid&&a.part().isArm();
        limb(p,buf,light,pl,!flip,elbow,wrist,.34f*s,binding?ramp(t,.19f,.76f):0,kind==Treatment.TOURNIQUET);
        Vector3f grip=new Vector3f(center);
        if(kind==Treatment.ADRENALINE)grip.fma(.033f,axis).add(.055f*s,0,-.035f);
        else if(wrap)grip.add(.086f*s,-.023f,0);
        else if(kind==Treatment.SURGICAL_KIT || bag)grip.add(.15f*s,-.036f,.014f);
        else if(kind==Treatment.SPLINT)grip.add(.09f*s,.014f,.063f);
        else grip.add(.073f*s,-.066f,-.025f);
        limb(p,buf,light,pl,flip,new Vector3f(.52f*s,-.43f,-.25f),grip,-.39f*s,0,false);
        p.translate(center.x,center.y,center.z);
        p.mulPose(new Quaternionf().rotationTo(new Vector3f(0,1,0),axis));
        p.mulPose(Axis.ZP.rotation(roll));
        p.scale(scale,scale,scale);
        p.translate(-.5,-.5,-.5);
        FieldItems.draw(FieldItems.id(a),p,buf,light,O,1,t);
        p.popPose();
    }
}
