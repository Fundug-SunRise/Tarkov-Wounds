package com.tarkovwounds.client;

import com.tarkovwounds.api.*;
import com.tarkovwounds.core.*;
import com.tarkovwounds.item.ModItems;
import com.tarkovwounds.network.WoundsNetwork;
import com.tarkovwounds.server.ServerWoundHandler;
import com.tarkovwounds.TarkovWounds;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.function.Consumer;

/** Only in the opt-in development client. Create a fresh world in a dedicated work directory. */
@EventBusSubscriber(modid="tarkovwounds", value=Dist.CLIENT)
public final class WorldCheck {
    static boolean started,done;
    static int time,age;
    static String shot;
    static final Minecraft mc=Minecraft.getInstance();
    static void server(Consumer<ServerPlayer> f) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        server.execute(()-> f.accept(server.getPlayerList().getPlayer(id)));
    }
    static void check(boolean ok,String msg) {
        if (ok) TarkovWounds.LOGGER.info("WORLD-CHECK OK "+msg);
        else TarkovWounds.LOGGER.error("WORLD-CHECK FAIL "+msg);
    }
    @SubscribeEvent public static void frame(net.neoforged.neoforge.client.event.RenderFrameEvent.Post e) throws Exception {
        if(shot!=null) {
            try(var img=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                img.writeToFile(new java.io.File(mc.gameDirectory,"world-"+shot+".png"));
            }
            shot=null;
        }
    }

    static void probe(ServerPlayer user) {
        user.yBodyRot=0;
        user.setYRot(0);
        user.setYHeadRot(0);
        var arrow=new net.minecraft.world.entity.projectile.Arrow(net.minecraft.world.entity.EntityType.ARROW,user.level());
        var start=user.position().add(.36,1.12,2);
        var end=start.add(0,0,-4);
        arrow.setPos(start);
        arrow.setDeltaMovement(0,0,-4);
        var hit=net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(user.level(),arrow,start,end,
                new net.minecraft.world.phys.AABB(start,end).inflate(1),target->target==user,.3f);
        var trace=BodyTrace.impact(user,arrow);
        check(hit!=null && trace!=null && trace.part()==BodyPart.LEFT_ARM,"arrow on outer left arm");
        user.invulnerableTime=0;
        user.hurt(user.damageSources().arrow(arrow,null),4);
        try {
            var body=Class.forName("com.pixelg.gore.body.GoreEntity").getMethod("pixelgore$body").invoke(user);
            var geom=body.getClass().getMethod("geometry").invoke(body);
            var bits=body.getClass().getField("bits").get(body);
            var present=bits.getClass().getMethod("get",int.class);
            var segment=geom.getClass().getMethod("segmentOf",int.class);
            var plan=body.getClass().getField("plan").get(body);
            Object[] segments=(Object[])plan.getClass().getField("segments").get(plan);
            var name=segments[0].getClass().getMethod("name");
            var centers=(float[])geom.getClass().getField("centers").get(geom);
            int size=(int)bits.getClass().getMethod("size").invoke(bits);
            var removed=new java.util.HashMap<String,Integer>();
            for (int i=0;i<size;i++) if (!(boolean)present.invoke(bits,i))
                removed.merge(String.valueOf(name.invoke(segments[(int)segment.invoke(geom,i)])),1,Integer::sum);
            check(removed.size()==1 && removed.keySet().iterator().next().toLowerCase().contains("left"),"PixelGore left arm "+removed);
            var chest=BodyTrace.cast(user,start.add(-.36,0,0),end.add(-.36,0,0));
            check(chest!=null && chest.part()==BodyPart.THORAX,"chest trace");
            var result=ServerWoundHandler.applyShot(user,BodyPart.THORAX,6,null,WoundType.THROUGH_WOUND,true,chest,"tacz:556x45");
            arrow.setPos(start.add(-.36,0,0));
            com.tarkovwounds.compat.GoreBridge.record(user,user.damageSources().arrow(arrow,null),chest,result);
            var roles=(Object[])geom.getClass().getField("roles").get(geom);
            float min=99,max=-99;
            for(int i=0;i<size;i++) if (!(boolean)present.invoke(bits,i) && roles[(int)segment.invoke(geom,i)].toString().equals("TORSO")) {
                min=Math.min(min,centers[3*i+2]);
                max=Math.max(max,centers[3*i+2]);
            }
            check(min<0 && max>0,"PixelGore chest front and back "+min+" "+max);
            ServerWoundHandler.knockOut(user,100);
            user.invulnerableTime=0;
            WoundAccess.get(user).setBlood(0);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(user));
            int lost=0;
            for(int i=0;i<size;i++) if (!(boolean)present.invoke(bits,i) && roles[(int)segment.invoke(geom,i)].toString().equals("LEG")) lost++;
            check(!user.isAlive() && lost==0,"prone blood loss death, leg loss "+lost);
        } catch (Exception ex) {check(false,"PixelGore "+ex);}
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post e) {
        if (!Boolean.getBoolean("tw.smoke") || done) return;
        if (++age>2800) {done=true;check(false,"timeout "+mc.screen);mc.stop();return;}
        if (!started && mc.screen instanceof TitleScreen title && mc.getOverlay()==null) {
            started=true;
            mc.options.pauseOnLostFocus=false;
            String name="Check-"+java.util.UUID.randomUUID();
            var settings=new LevelSettings(name,GameType.SURVIVAL,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(name,settings,new WorldOptions(17,false,false),
                    reg->reg.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),title);
            return;
        }
        if (!started || mc.player==null || mc.level==null || mc.getSingleplayerServer()==null) return;
        if (time==0 && (mc.screen!=null || !mc.player.onGround())) return;
        var p=mc.player;
        var s=WoundAccess.get(p);
        switch (++time) {
            case 1 -> {
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                mc.options.keyShift.setDown(true);
                server(user->{
                    user.getInventory().setItem(2,new ItemStack(ModItems.BANDAGE.get(),2));
                    var data=WoundAccess.get(user);
                    data.setBlood(48);
                    data.setEye(EyeSide.LEFT,EyeCondition.SCARRED);
                    data.getLimb(BodyPart.LEFT_ARM).addWound(new Wound(WoundType.LACERATION,2,500));
                    data.touch();
                    ServerWoundHandler.sync(user);
                });
            }
            case 15 -> {
                check(p.isCrouching(),"crouch before H");
                check(s.getLeftEye()==EyeCondition.SCARRED && s.getBlood()<55,"eyes and blood synced");
                mc.setScreen(new HealthMenuScreen());
                mc.options.keyShift.setDown(false);
            }
            case 28 -> {
                check(p.isCrouching() && mc.screen instanceof HealthMenuScreen,"crouched in chart");
                shot="chart";
            }
            case 33 -> {
                mc.gui.getChat().clearMessages(false);
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.setScreen(null);
                WoundsNetwork.sendMenuTreatment(Treatment.BANDAGE,BodyPart.LEFT_ARM,p.getUUID());
            }
            case 46 -> {
                check(p.isCrouching() && s.action()==Treatment.BANDAGE,"treatment from client to server and back");
                mc.options.keyShift.setDown(true);
            }
            case 48 -> mc.options.keyShift.setDown(false);
            case 49,56,63 -> {
                var a=FieldAction.of(p);
                check(a.treatment()==Treatment.BANDAGE && a.progress()>0 && a.patient()==p.getId(),"synchronized bandage "+time);
                shot="bandage"+time;
            }
            case 65 -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            case 70 -> shot="observer";
            case 88 -> {
                check(FieldAction.of(p).tool()==0,"action restored");
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
            case 95 -> {
                check(!s.getLimb(BodyPart.LEFT_ARM).isBleeding() && p.getInventory().getItem(2).getCount()==1,"bandage and inventory synced");
                check(!p.isCrouching(),"crouch released");
                com.tacz.guns.client.input.CrawlKey.CRAWL_KEY.setDown(true);
            }
            case 110 -> {
                check(p.getForcedPose()==Pose.SWIMMING,"TaCZ crawl before H");
                mc.setScreen(new HealthMenuScreen());
                com.tacz.guns.client.input.CrawlKey.CRAWL_KEY.setDown(false);
            }
            case 124 -> {
                check(p.getForcedPose()==Pose.SWIMMING,"TaCZ crawl in chart");
                mc.setScreen(null);
            }
            case 135 -> {
                check(p.getForcedPose()==Pose.SWIMMING,"TaCZ crawl after H");
                server(user->check(user.getForcedPose()==Pose.SWIMMING,"server posture after H"));
                com.tacz.guns.client.input.CrawlKey.CRAWL_KEY.setDown(true);
            }
            case 140 -> com.tacz.guns.client.input.CrawlKey.CRAWL_KEY.setDown(false);
            case 155 -> {
                check(p.getForcedPose()==null,"TaCZ crawl released");
                server(user->ServerWoundHandler.knockOut(user,100));
            }
            case 165 -> {
                check(s.isUnconscious() && ProneState.get(p)==ProneState.DOWN && p.getBbHeight()<.6,"unconscious shape synced");
                check(ProneState.fall(p,0)>0 && ProneState.fall(p,0)<1,"interpolated collapse");
                shot="fall";
            }
            case 175 -> {
                check(ProneState.fall(p,0)==1,"collapse finished");
                shot="down";
            }
            case 178 -> server(user->{
                ServerWoundHandler.clearKnockout(user);
                ServerWoundHandler.sync(user);
            });
            case 195 -> {
                check(!s.isUnconscious() && ProneState.get(p)==ProneState.NORMAL && p.getBbHeight()>1.6,"normal shape restored");
                shot="awake";
            }
            case 200 -> {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                server(user->user.getInventory().setItem(3,new ItemStack(ModItems.ADRENALINE.get())));
            }
            case 210 -> WoundsNetwork.sendMenuTreatment(Treatment.ADRENALINE,BodyPart.THORAX,p.getUUID());
            case 219,223 -> {
                check(FieldAction.of(p).treatment()==Treatment.ADRENALINE,"injection "+time);
                shot="inject"+time;
            }
            case 242 -> {
                check(p.getInventory().getItem(3).isEmpty() && FieldAction.of(p).tool()==0,"injection completed");
                net.minecraft.world.item.CreativeModeTabs.tryRebuildTabContents(p.level().enabledFeatures(),true,p.registryAccess());
                check(ModItems.MEDICINE.get().getDisplayItems().size()==12,"creative tab has twelve items");
            }
            case 252 -> server(WorldCheck::probe);
            case 279 -> {
                done=true;
                TarkovWounds.LOGGER.info("WORLD-CHECK FINISHED");
                mc.level.disconnect();
                mc.disconnect();
                mc.stop();
            }
        }
    }
}
