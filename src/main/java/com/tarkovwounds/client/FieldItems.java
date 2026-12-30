package com.tarkovwounds.client;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.api.FieldAction;
import com.tarkovwounds.core.*;
import com.tarkovwounds.item.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.*;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.extensions.common.*;
import java.util.*;

public final class FieldItems extends BlockEntityWithoutLevelRenderer {
    private static final String MOD="tarkovwounds";
    static final RenderType SURFACE=RenderType.entityCutoutNoCull(ResourceLocation.fromNamespaceAndPath(MOD,"textures/item/field_atlas.png"));
    private static final Map<String,FieldRig> models=new HashMap<>();
    private static final Map<AbstractClientPlayer,Playback> animations=new WeakHashMap<>();
    private static FieldItems renderer;
    private FieldItems(Minecraft mc){super(mc.getBlockEntityRenderDispatcher(),mc.getEntityModels());}
    public static void init(IEventBus bus,IEventBus game){
        bus.addListener(RegisterClientExtensionsEvent.class,event->event.registerItem(new IClientItemExtensions(){
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer(){
                if(renderer==null)renderer=new FieldItems(Minecraft.getInstance());
                return renderer;
            }
        },ModItems.ITEMS.getEntries().stream().map(h->h.get()).toArray(Item[]::new)));
        bus.addListener(RegisterClientReloadListenersEvent.class,e->
            e.registerReloadListener((ResourceManagerReloadListener) manager->{models.clear();animations.clear();}));
        game.addListener(EventPriority.HIGHEST,MedicHands::render);
        bus.addListener(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent.class,
                e->e.enqueueWork(FieldItems::firstPersonCompatibility));
    }
    private static void firstPersonCompatibility(){
        // Suspend First Person Model's body replacement just for the duration of a medical animation.
        try {
            Class<?> hook=Class.forName("dev.tr7zw.firstperson.api.ActivationHandler");
            var api=Class.forName("dev.tr7zw.firstperson.api.FirstPersonAPI");
            Object h=java.lang.reflect.Proxy.newProxyInstance(hook.getClassLoader(),new Class<?>[]{hook},(proxy,m,args)->{
                var player=Minecraft.getInstance().player;
                return switch(m.getName()){
                    case "preventFirstperson" -> player!=null && FieldAction.of(player).tool()!=0;
                    case "equals" -> proxy==args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "Tarkov Wounds hand animation";
                };
            });
            api.getMethod("registerPlayerHandler",Object.class).invoke(null,h);
        } catch(ClassNotFoundException absent){
            // Optional mod.
        } catch(ReflectiveOperationException | LinkageError e){
            TarkovWounds.LOGGER.warn("FirstPerson API unavailable",e);
        }
    }
    private static FieldRig load(String id) {
        var path=ResourceLocation.fromNamespaceAndPath(MOD,"field/"+id+".bbmodel");
        try(var in=Minecraft.getInstance().getResourceManager().openAsReader(path)){
            return new FieldRig(in);
        } catch(Exception e) {throw new IllegalStateException("Cannot read "+path,e);}
    }
    static void draw(String id,PoseStack p,MultiBufferSource b,int light,int overlay,int clip,float t){
        models.computeIfAbsent(id,FieldItems::load).draw(p,b.getBuffer(SURFACE),light,overlay,clip,t);
    }
    static String id(FieldAction act){
        if(act.treatment()!=null)return act.treatment().id();
        return switch(act.tool()){
            case FieldAction.SMALL -> "medkit";
            case FieldAction.LARGE -> "large_medkit";
            case FieldAction.DUMMY -> "training_dummy_spawn_egg";
            default -> "";
        };
    }
    private static final class Playback {
        FieldAction action=FieldAction.NONE;
        float start,time;
        float sample(float now){
            boolean fast=action.treatment()==null || (1-action.progress())*action.treatment().useDurationTicks()<=8.01f;
            float f=Mth.clamp((now-time)/(fast?1:2),0,1);
            return Mth.lerp(f,start,action.progress());
        }
    }
    public static float phase(AbstractClientPlayer player) {
        var a=FieldAction.of(player);
        var track=animations.computeIfAbsent(player,k->new Playback());
        float now=player.tickCount+Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        if(!a.equals(track.action)){
            boolean fresh=track.action.tool()!=a.tool() || a.progress()<track.action.progress() || now-track.time>5;
            track.start=fresh?a.progress():track.sample(now);
            track.time=now;
            track.action=a;
        }
        return track.sample(now);
    }
    @Override public void renderByItem(ItemStack stack,ItemDisplayContext context,PoseStack p,MultiBufferSource buf,int light,int overlay) {
        var player=Minecraft.getInstance().player;
        String name=BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        var act=player==null?FieldAction.NONE:FieldAction.of(player);
        boolean gui=context==ItemDisplayContext.GUI;
        boolean active=(context.firstPerson() || gui && Minecraft.getInstance().screen instanceof MedicalCaseScreen) && name.equals(id(act));
        float t=active?phase(player):gui||player==null?0:
            ((player.tickCount+Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true))%72)/72f;
        draw(name,p,buf,light,overlay,active?1:0,t);
    }
    public static void pose(AbstractClientPlayer player,PlayerModel<?> model){
        FieldAction a=FieldAction.of(player);
        if(a.tool()==0 || player.isSleeping())return;
        float t=phase(player);
        boolean aid=a.patient()!=player.getId();
        boolean opposite=!aid && a.treatment()!=null && a.part()==BodyPart.RIGHT_ARM;
        var work=opposite?model.leftArm:model.rightArm;
        var still=opposite?model.rightArm:model.leftArm;
        int s=opposite?-1:1;
        float cycle=t*6.283185f, wave=Mth.sin(cycle*2);
        float reach=aid?1.34f:a.part().isLeg() && a.treatment()!=null?.78f:1.17f;
        float lift=a.treatment()==Treatment.PAINKILLER?.87f*Mth.sin(t*3.14159f):0;
        float angle=MedicHands.ease(t/.15f)*(a.treatment()==null?1:MedicHands.ease((.95f-t)/.19f));
        float motion=switch(a.treatment()==null?Treatment.SPLINT:a.treatment()){
            case BANDAGE,STERILE_DRESSING -> .26f*wave;
            case ADRENALINE -> .21f*MedicHands.ease((t-.2f)/.2f);
            case SALINE,BLOOD_BAG -> .75f*Mth.sin(t*3.14f);
            default -> .1f*wave;
        };
        work.xRot=Mth.lerp(angle,work.xRot,-reach-lift-motion);
        work.yRot=Mth.lerp(angle,work.yRot,s*(-.46f+.16f*Mth.cos(cycle*2)));
        work.zRot=Mth.lerp(angle,work.zRot,s*.1f*wave);
        still.xRot=Mth.lerp(angle,still.xRot,-reach-.09f*wave);
        still.yRot=Mth.lerp(angle,still.yRot,s*.52f);
        still.zRot=Mth.lerp(angle,still.zRot,-s*.11f);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
    }

    public static void third(AbstractClientPlayer player,PlayerModel<?> model,PoseStack p,MultiBufferSource b,int light){
        FieldAction a=FieldAction.of(player);
        boolean left=a.treatment()!=null && a.patient()==player.getId() && a.part()==BodyPart.RIGHT_ARM;
        p.pushPose();
        model.translateToHand(left?HumanoidArm.LEFT:HumanoidArm.RIGHT,p);
        p.translate(0,.56,-.09);
        p.mulPose(Axis.XP.rotationDegrees(180));
        p.mulPose(Axis.YP.rotationDegrees(left?-55:55));
        p.scale(.4f,.4f,.4f);
        p.translate(-.5,-.5,-.5);
        draw(id(a),p,b,light,OverlayTexture.NO_OVERLAY,1,phase(player));
        p.popPose();
    }
}
