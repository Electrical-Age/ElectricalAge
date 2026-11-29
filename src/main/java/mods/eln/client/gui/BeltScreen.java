package mods.eln.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import mods.eln.item.belt.BeltMenu;

/** The battery belt's pockets (BeltMenu): EA's panel, four slots, the inventory. */
public class BeltScreen extends AbstractContainerScreen<BeltMenu> {
    public BeltScreen(BeltMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 176;
        imageHeight = 133;
        inventoryLabelY = BeltMenu.INV_Y - 11;
    }

    @Override
    protected void renderBg(GuiGraphics g, float a, int mouseX, int mouseY) {
        g.blitSprite(ElnScreen.PANEL, leftPos, topPos, imageWidth, imageHeight);
        for (var s : menu.slots) g.blitSprite(ElnScreen.SLOT, leftPos + s.x - 1, topPos + s.y - 1, 18, 18);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int xm, int ym) {
        g.drawString(font, title, titleLabelX, titleLabelY, ElnScreen.LABEL, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, ElnScreen.LABEL, false);
    }
}
