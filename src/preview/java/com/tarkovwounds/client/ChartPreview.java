package com.tarkovwounds.client;

import com.tarkovwounds.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import java.util.UUID;
import com.tarkovwounds.item.ModItems;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.item.ItemStack;

@EventBusSubscriber(modid="tarkovwounds", value=Dist.CLIENT)
public final class ChartPreview extends Screen {
    private int frames;
    private final HealthMenuScreen chart = new HealthMenuScreen(UUID.randomUUID(),"FieldTest");
    private final PlayerWounds state = new PlayerWounds();
    private final PlayerWounds medic = new PlayerWounds();

    private ChartPreview() {
        super(Component.literal("Wounds"));
        DamageEngine.applyHit(state,BodyPart.LEFT_ARM,12,WoundType.GUNSHOT,null,1,1,1,DamageSettings.defaults());
        DamageEngine.applyHit(state,BodyPart.RIGHT_LEG,5,WoundType.LACERATION,null,1,1,1,DamageSettings.defaults());
        state.setBlood(61);
        state.getLimb(BodyPart.LEFT_ARM).setContamination(42);
    }
    @Override protected void init() { chart.init(minecraft,width,height); }
    @Override public void render(GuiGraphics g, int mx, int my, float pt) {
        if (frames==0) Vision.apply(minecraft,true,0,-1.001f,-.1f,pt);
        g.fillGradient(0,0,width,height,0xff162331,0xff344842);
        if (frames < 26) chart.renderChart(g,-1,-1,state,medic);
        else if (frames < 40) {
            float scale=Math.min((width-20)/370f,(height-20)/161f);
            g.pose().pushPose();
            g.pose().translate((width-370*scale)/2,(height-161*scale)/2,0);
            g.pose().scale(scale,scale,1);
            tray(g,2);
            g.pose().translate(194,0,0);
            tray(g,6);
            g.pose().popPose();
        } else if(frames>=55) {
            int i=0;
            for(var entry:ModItems.ITEMS.getEntries()){
                g.pose().pushPose();
                float k=Math.min(width/4f,height/3f)/18;
                g.pose().translate(width/2f+(i%4-1.5f)*k*18,height/2f+(i/4-1)*k*18,0);
                g.pose().scale(k,k,k);
                g.renderItem(new ItemStack(entry.get()),-8,-8);
                g.pose().popPose();
                i++;
            }
        } else {
            for(int i=0;i<4;i++) {
            g.pose().pushPose();
            g.pose().translate(width*(.25f+.5f*(i%2)),height*(.29f+.5f*(i/2)),100);
            float size=Math.min(width*0.19f,height*0.32f);
            g.pose().scale(size,-size,size);
            g.pose().mulPose(Axis.XP.rotationDegrees(49));
            ProneRenderer.orient(g.pose(),-102);
            g.pose().scale(-0.9375f,-0.9375f,0.9375f);
            g.pose().translate(0,-1.501,0);
            ProneRenderer.Body body=new ProneRenderer.Body(minecraft.getEntityModels().bakeLayer(ModelLayers.PLAYER),false);
            body.young=false;
            body.pose(true,0,0,1,0);
            body.rest(com.tarkovwounds.api.ProneState.variant(i),1f);
            body.renderToBuffer(g.pose(),g.bufferSource().getBuffer(RenderType.entityCutoutNoCull(DefaultPlayerSkin.getDefaultTexture())),
                    LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY,-1);
            g.flush();
            g.pose().popPose();
            }
        }
        frames++;
    }
    private void tray(GuiGraphics g,int columns) {
        MedicalCaseScreen.drawTray(g,columns);
        ItemStack bag = new ItemStack(columns==2 ? ModItems.SMALL_CASE.get() : ModItems.LARGE_CASE.get());
        MedicalCaseScreen.drawLabels(g,font,bag.getHoverName(),Component.translatable("container.inventory"),columns);
        var items=java.util.List.of(ModItems.BANDAGE,ModItems.TOURNIQUET,ModItems.DRESSING,ModItems.SPLINT,
                ModItems.SURGICAL_KIT,ModItems.BLOOD_BAG,ModItems.SALINE,ModItems.ADRENALINE,ModItems.PAINKILLER);
        for (int i=0;i<(columns==2?3:items.size());i++)
            g.renderItem(new ItemStack(items.get(i).get()),89-columns*9+18*(i%columns),20+18*(i/columns));
        g.renderItem(bag,8,137);
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Post e) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getOverlay()!=null) return;
        if (mc.screen instanceof TitleScreen) mc.setScreen(new ChartPreview());
        else if (mc.screen instanceof ChartPreview test) {
            if(test.frames==12 || test.frames==26 || test.frames==40 || test.frames==54 || test.frames==62) {
                try(var img=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    img.writeToFile(new java.io.File(mc.gameDirectory,"chart-"+test.frames+".png"));
                }
                float scale=HealthMenuScreen.computeScale(test.width,test.height);
                test.chart.mouseClicked(test.width/2.+35*scale,test.height/2.+16*scale,0);
                test.medic.setAction(Treatment.STERILE_DRESSING,BodyPart.LEFT_ARM,25);
            }
            if (test.frames>=65) mc.stop();
        }
    }
}
