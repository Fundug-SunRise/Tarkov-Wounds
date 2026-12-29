package com.tarkovwounds.client;

import com.tarkovwounds.item.MedicalCaseMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class MedicalCaseScreen extends AbstractContainerScreen<MedicalCaseMenu> {
    public MedicalCaseScreen(MedicalCaseMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 161;
        inventoryLabelY = 66;
    }

    @Override protected void init() {
        super.init();
        TarkovWoundsClient.capturePose(minecraft.player);
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(leftPos,topPos,0);
        drawTray(g,menu.columns);
        g.pose().popPose();
    }

    static void drawTray(GuiGraphics g, int columns) {
        g.fill(0,0,176,161,0xff101215);
        g.renderOutline(0,0,176,161,0xff484b50);
        g.fill(1,1,175,15,0xff24282c);
        g.fill(8,6,15,9,0xffebc05d);
        g.fill(10,4,13,11,0xffebc05d);
        for (int i=0;i<columns*2;i++) cell(g,89-columns*9+18*(i%columns),20+18*(i/columns),true);
        g.fill(7,60,169,61,0xff35383b);
        for (int i=0;i<27;i++) cell(g,8+18*(i%9),79+18*(i/9),false);
        for (int i=0;i<9;i++) cell(g,8+18*i,137,false);
    }

    private static void cell(GuiGraphics g, int x, int y, boolean medical) {
        g.fill(x-1,y-1,x+17,y+17,medical ? 0xff273631 : 0xff21252a);
        g.renderOutline(x-1,y-1,18,18,medical ? 0xff557469 : 0xff3a4046);
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        drawLabels(g,font,title,playerInventoryTitle,menu.columns);
    }

    static void drawLabels(GuiGraphics g, net.minecraft.client.gui.Font font, Component title,
                           Component inventoryTitle, int columns) {
        g.drawString(font,title,20,4,0xfff3d491,false);
        g.drawString(font,inventoryTitle,8,66,0xffc8ced4,false);
        String grid = "2 × " + columns;
        g.drawString(font,grid,168-font.width(grid),4,0xffcfdbd4,false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g,mx,my,partial);
        renderTooltip(g,mx,my);
    }
}
