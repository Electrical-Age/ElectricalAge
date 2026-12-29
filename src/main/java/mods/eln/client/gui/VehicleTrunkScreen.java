package mods.eln.client.gui;

import mods.eln.quad.Quadcopter;
import mods.eln.vehicle.VehicleTrunkMenu;
import mods.eln.vehicle.RiddenVehicle;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * A vehicle's trunk (VehicleTrunkMenu): EA's panel, the power slot with its gauge beside it, three slots, the inventory.
 * Under each of the three that holds a container item (a shulker box, a bundle) a tab; clicked, that item's insides
 * open in a panel right of the trunk (clicked again, it closes). A vehicle with controls of its own (the quadcopter's
 * engine: Baughn, the swing collapses when the engine is off, so it needs a UI that lets it take off) gets them in a
 * panel left of the trunk.
 */
public class VehicleTrunkScreen extends AbstractContainerScreen<VehicleTrunkMenu> {
    static final int TAB_W = 16, TAB_H = 6, TAB_Y = VehicleTrunkMenu.SLOT_Y + 18, PANEL_LEFT = VehicleTrunkMenu.PANEL_X - 8,
        PANEL_TOP = VehicleTrunkMenu.PANEL_Y - 14, PANEL_W = 9 * 18 + 16;
    /** The controls panel, left of the trunk: its width, the gap, its height. */
    static final int CTRL_W = 112, CTRL_GAP = 4, CTRL_H = 98;

    public VehicleTrunkScreen(VehicleTrunkMenu menu, Inventory inv, Component title) {
        super(menu, inv, title, 176, 133);
        inventoryLabelY = VehicleTrunkMenu.INV_Y - 11;
    }

    private final GuiScaleFit scale = new GuiScaleFit();

    @Override
    public void removed() {
        scale.restore();
        super.removed();
    }

    /** Room for the panel: the trunk sits left of centre so trunk and panel together are centred. */
    @Override
    protected void init() {
        laidOutWithControls = controls();
        laidOutWithBag = bagOpen();
        scale.fit(this, (laidOutWithControls ? CTRL_W + CTRL_GAP : 0) + (laidOutWithBag ? PANEL_LEFT + PANEL_W : imageWidth), imageHeight);
        super.init();
        leftPos = Math.max(0, (width - (PANEL_LEFT + PANEL_W)) / 2);
        refresh.clear();
        if (laidOutWithControls) {
            leftPos = Math.max(leftPos, CTRL_W + CTRL_GAP);
            int x = -CTRL_W - CTRL_GAP + 6, w = CTRL_W - 12, y = 40;
            engineButton(x, y, w, "start", Quadcopter.ACTION_START, st -> st == Quadcopter.State.OFF);
            engineButton(x, y + 22, w, "stop", Quadcopter.ACTION_STOP, st -> st == Quadcopter.State.STARTING || st == Quadcopter.State.WAITING);
        }
    }

    /**
     * Whether the vehicle has controls of its own: today only the quadcopter's engine. (The menu's data comes after the
     * screen opens: containerTick lays the screen out again when this changes.)
     */
    boolean controls() {
        return menu.vehiclePanel(0) > 0;
    }

    boolean laidOutWithControls, laidOutWithBag;

    /** Whether a bag's panel shows, right of the trunk. */
    boolean bagOpen() {
        return menu.openTab() != 0 && menu.panelSize() > 0;
    }

    Quadcopter.State engine() {
        return Quadcopter.State.values()[Math.floorMod(menu.vehiclePanel(0) - 1, Quadcopter.State.values().length)];
    }

    float foul() {
        return menu.vehiclePanel(1) / 1000f;
    }

    final java.util.List<Runnable> refresh = new java.util.ArrayList<>();

    void engineButton(int x, int y, int w, String key, int action, java.util.function.Predicate<Quadcopter.State> active) {
        var b = net.minecraft.client.gui.components.Button.builder(Component.translatable("gui.eln.quadcopter." + key), btn -> {
            if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action);
        }).bounds(leftPos + x, topPos + y, w, 20).build();
        b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.eln.quadcopter." + key + ".tooltip")));
        addRenderableWidget(b);
        refresh.add(() -> b.active = active.test(engine()));
        b.active = active.test(engine());
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (controls() != laidOutWithControls || bagOpen() != laidOutWithBag) rebuildWidgets();
        refresh.forEach(Runnable::run);
    }

    int tabX(int k) {
        return leftPos + VehicleTrunkMenu.ITEMS_X + (k - 1) * 18;
    }

    boolean hasTab(int k) {
        return menu.hasTab(k);   // (the server's say: a bag's contents may live only there)
    }

    /** For JEI (ElnJeiPlugin): the open panel and the tab strip, which lie outside the trunk's own rectangle. */
    public java.util.List<net.minecraft.client.renderer.Rect2i> extraAreas() {
        java.util.List<net.minecraft.client.renderer.Rect2i> out = new java.util.ArrayList<>();
        if (bagOpen())
            out.add(new net.minecraft.client.renderer.Rect2i(leftPos + PANEL_LEFT, topPos + PANEL_TOP, PANEL_W, 14 + panelRows() * 18 + 8));
        return out;
    }

    int panelRows() {
        return Math.max(1, (menu.panelSize() + 8) / 9);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractBackground(g, mouseX, mouseY, a);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.PANEL, leftPos, topPos, imageWidth, imageHeight);
        if (bagOpen())
            g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.PANEL, leftPos + PANEL_LEFT, topPos + PANEL_TOP, PANEL_W, 14 + panelRows() * 18 + 8);
        if (laidOutWithControls) g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.PANEL, leftPos - CTRL_W - CTRL_GAP, topPos, CTRL_W, CTRL_H);
        for (var s : menu.slots)
            if (s.isActive()) g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.SLOT, leftPos + s.x - 1, topPos + s.y - 1, 18, 18);
        // the gauge: a bar under the power slot
        int x = leftPos + VehicleTrunkMenu.BATTERY_X - 1, y = topPos + VehicleTrunkMenu.SLOT_Y + 18;
        EaGauge.chargeBar(g, x, y, 18, 3, menu.gauge(), false);
        // the tabs
        for (int k = 1; k < RiddenVehicle.TRUNK_SLOTS; k++) {
            if (!hasTab(k)) continue;
            boolean sel = menu.openTab() == k;
            int tx = tabX(k), ty = topPos + TAB_Y;
            boolean hover = mouseX >= tx && mouseX < tx + TAB_W && mouseY >= ty && mouseY < ty + TAB_H;
            g.fill(tx, ty, tx + TAB_W, ty + TAB_H, sel ? 0xFFE0A040 : hover ? 0xFFB0B8C0 : 0xFF808890);
            // a small arrow pointing to the panel
            int ax = tx + TAB_W / 2 - 2, ay = ty + 1;
            g.fill(ax, ay, ax + 1, ay + 4, 0xFF202428);
            g.fill(ax + 1, ay + 1, ax + 2, ay + 3, 0xFF202428);
        }
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor g, int xm, int ym) {
        g.text(font, title, titleLabelX, titleLabelY, ElnScreen.LABEL, false);
        g.text(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, ElnScreen.LABEL, false);
        g.text(font, Component.literal(mods.eln.misc.Utils.plotPercent(menu.gauge())), VehicleTrunkMenu.BATTERY_X + 20, VehicleTrunkMenu.SLOT_Y + 5, ElnScreen.LABEL, false);
        if (laidOutWithControls) {
            int x = -CTRL_W - CTRL_GAP + 6;
            g.text(font, Component.translatable("gui.eln.quadcopter.engine"), x, 6, ElnScreen.LABEL, false);
            g.text(font, Component.translatable("gui.eln.quadcopter.state." + engine().name().toLowerCase(java.util.Locale.ROOT)), x, 18, ElnScreen.LABEL, false);
            g.text(font, Component.translatable("gui.eln.quadcopter.fouling", mods.eln.misc.Utils.plotPercent(foul())), x, 28, ElnScreen.LABEL, false);
            // (cleaning is wool on the stopped copter, as on the Fuel Generator)
            if (foul() > 0.01 && !engine().running()) g.text(font, Component.translatable("gui.eln.quadcopter.clean_hint"), x, 86, ElnScreen.LABEL, false);
        }
        int k = menu.openTab();
        if (bagOpen())
            g.text(font, menu.slots.get(k).getItem().getHoverName(), PANEL_LEFT + 8, PANEL_TOP + 4, ElnScreen.LABEL, false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT)
            for (int k = 1; k < RiddenVehicle.TRUNK_SLOTS; k++) {
                int tx = tabX(k), ty = topPos + TAB_Y;
                if (hasTab(k) && e.x() >= tx && e.x() < tx + TAB_W && e.y() >= ty && e.y() < ty + TAB_H) {
                    if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, k);
                    return true;
                }
            }
        return super.mouseClicked(e, doubleClick);
    }

    /** A click on the open panel isn't a click outside (which would drop what you hold). */
    @Override
    protected boolean hasClickedOutside(double mx, double my, int xo, int yo) {
        if (bagOpen() && mx >= xo + PANEL_LEFT && mx < xo + PANEL_LEFT + PANEL_W
            && my >= yo + PANEL_TOP && my < yo + PANEL_TOP + 14 + panelRows() * 18 + 8) return false;
        return super.hasClickedOutside(mx, my, xo, yo);
    }
}
