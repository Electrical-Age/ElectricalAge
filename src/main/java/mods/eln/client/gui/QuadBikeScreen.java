package mods.eln.client.gui;

import mods.eln.misc.Utils;
import mods.eln.quadbike.QuadBike;
import mods.eln.quadbike.QuadBikeMenu;
import mods.eln.quadbike.QuadBikePhysics;
import mods.eln.quadbike.VehicleModule;
import mods.eln.quadbike.VehicleModule.Place;
import mods.eln.registry.ElnRegistry;
import mods.eln.sim.fluid.EaUnits;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The quad bike's screen (QuadBikeMenu): its engine, charger and modules left, the cargo and the inventory in the middle,
 * and right, with a row of tabs over it, the crafting table or a bag from the cargo. The right panel is there only when
 * it has a tab.
 */
public class QuadBikeScreen extends AbstractContainerScreen<QuadBikeMenu> {
    static final int H = 167, RIGHT_W = 9 * 18 + 16, RIGHT_H = QuadBikeMenu.TAB_Y + 3 * 18 + 8, TAB = 18, TABS_X = QuadBikeMenu.RIGHT_X + 8, TABS_Y = 5;
    /** The fuel bar, right of the fuel slot. */
    static final int BAR_X = QuadBikeMenu.FUEL_X + 21, BAR_W = 72;
    static final int TEXT_X = QuadBikeMenu.LEFT_X + 8;

    private final GuiScaleFit scale = new GuiScaleFit();
    private boolean laidOutWithRight;
    private final List<Runnable> refresh = new ArrayList<>();

    public QuadBikeScreen(QuadBikeMenu menu, Inventory inv, Component title) {
        super(menu, inv, title, 176, H);
        inventoryLabelY = QuadBikeMenu.INV_Y - 11;
    }

    @Override
    public void removed() {
        scale.restore();
        super.removed();
    }

    /** The tabs' icons: the crafting table (as cargo slot -1), then the bags. */
    private List<Integer> tabs() {
        List<Integer> out = new ArrayList<>();
        if (menu.craftingInstalled()) out.add(-1);
        out.addAll(menu.bags());
        return out;
    }

    private boolean right() {
        return !tabs().isEmpty();
    }

    @Override
    protected void init() {
        laidOutWithRight = right();
        int left = QuadBikeMenu.LEFT_W + QuadBikeMenu.GAP, all = left + imageWidth + (laidOutWithRight ? QuadBikeMenu.GAP + RIGHT_W : 0);
        scale.fit(this, all, imageHeight);
        super.init();
        leftPos = Math.max(0, (width - all) / 2) + left;
        refresh.clear();
        QuadBike bike = menu.bike;
        if (bike == null) return;
        int x = leftPos + TEXT_X;
        button(x, topPos + 53, 30, () -> Component.translatable("gui.eln.quad_bike.flush"), "gui.eln.quad_bike.flush.tooltip", QuadBike.ACTION_FLUSH,
            () -> bike.fuelFill() > 0);
        button(x + 32, topPos + 53, 56, () -> Component.translatable("gui.eln.quad_bike.lights." + (bike.lampOn() ? "on" : "off")), "gui.eln.quad_bike.lights.tooltip",
            QuadBike.ACTION_LAMP, bike::hasUsableFuel);
        for (Place place : Place.values()) {
            int i = place.ordinal();
            Button b = button(leftPos + QuadBikeMenu.UNITS_X + i * 18 - 1, topPos + QuadBikeMenu.MODULES_Y + 19, 18,
                () -> Component.translatable(bike.switchedOn(place) ? "gui.eln.quad_bike.on" : "gui.eln.quad_bike.off"), "gui.eln.quad_bike.switch.tooltip",
                QuadBike.ACTION_SWITCH + i, () -> true);
            b.setHeight(12);
            refresh.add(() -> b.visible = VehicleModule.of(bike.module(place)) instanceof VehicleModule m && m.switchable());
            Component[] said = {null};
            refresh.add(() -> {   // (its tooltip also says what the module is doing, as the module's own does)
                Component now = bike.status(place).orElse(null);
                if (java.util.Objects.equals(now, said[0])) return;
                said[0] = now;
                var tip = Component.translatable("gui.eln.quad_bike.switch.tooltip");
                b.setTooltip(Tooltip.create(now == null ? tip : tip.append("\n").append(now)));
            });
        }
        refresh.forEach(Runnable::run);
    }

    private Button button(int x, int y, int w, Supplier<Component> label, String tooltip, int action, java.util.function.BooleanSupplier active) {
        Button b = Button.builder(label.get(), btn -> click(action)).bounds(x, y, w, 14).build();
        b.setTooltip(Tooltip.create(Component.translatable(tooltip)));
        addRenderableWidget(b);
        refresh.add(() -> {
            b.active = active.getAsBoolean();
            b.setMessage(label.get());
        });
        return b;
    }

    private void click(int button) {
        if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (right() != laidOutWithRight) rebuildWidgets();
        refresh.forEach(Runnable::run);
    }

    /** For JEI (ElnJeiPlugin): the panels beside the middle one. */
    public List<Rect2i> extraAreas() {
        List<Rect2i> out = new ArrayList<>();
        out.add(new Rect2i(leftPos + QuadBikeMenu.LEFT_X, topPos, QuadBikeMenu.LEFT_W, H));
        if (right()) out.add(new Rect2i(leftPos + QuadBikeMenu.RIGHT_X, topPos, RIGHT_W, RIGHT_H));
        return out;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractBackground(g, mouseX, mouseY, a);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.PANEL, leftPos, topPos, imageWidth, imageHeight);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.PANEL, leftPos + QuadBikeMenu.LEFT_X, topPos, QuadBikeMenu.LEFT_W, H);
        if (laidOutWithRight) g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.PANEL, leftPos + QuadBikeMenu.RIGHT_X, topPos, RIGHT_W, RIGHT_H);
        for (var s : menu.slots)
            if (s.isActive()) g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.SLOT, leftPos + s.x - 1, topPos + s.y - 1, 18, 18);
        QuadBike bike = menu.bike;
        if (bike != null) EaGauge.chargeBar(g, leftPos + BAR_X, topPos + QuadBikeMenu.FUEL_Y, BAR_W, 6, bike.fuelFill(), false);
        // an empty module slot shows, faintly, what goes there
        for (Place place : Place.values()) {
            var slot = menu.slots.get(QuadBikeMenu.MODULES + place.ordinal());
            ItemStack ghost = ghost(place);
            if (slot.hasItem() || ghost.isEmpty()) continue;
            g.item(ghost, leftPos + slot.x, topPos + slot.y);
            g.fill(leftPos + slot.x, topPos + slot.y, leftPos + slot.x + 16, topPos + slot.y + 16, 0xB08B8B8B);
        }
        if (!laidOutWithRight) return;
        if (menu.craftingOpen())
            g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.ARROW, leftPos + QuadBikeMenu.GRID_X + 60, topPos + QuadBikeMenu.TAB_Y + 18, 24, 16);
        List<Integer> tabs = tabs();
        for (int i = 0; i < tabs.size(); i++) {
            int x = leftPos + TABS_X + i * TAB, y = topPos + TABS_Y;
            boolean open = open(tabs.get(i));
            g.fill(x, y, x + TAB - 1, y + TAB - 1, open ? 0xFFE0A040 : inside(mouseX, mouseY, x, y) ? 0xFFB0B8C0 : 0xFF808890);
            g.item(icon(tabs.get(i)), x, y);
        }
    }

    private static boolean inside(double mx, double my, int x, int y) {
        return mx >= x && mx < x + TAB - 1 && my >= y && my < y + TAB - 1;
    }

    private boolean open(int tab) {
        return tab < 0 ? menu.craftingOpen() : menu.openBag() == tab;
    }

    private ItemStack icon(int tab) {
        return tab < 0 ? new ItemStack(net.minecraft.world.item.Items.CRAFTING_TABLE) : menu.slots.get(QuadBikeMenu.CARGO + tab).getItem();
    }

    /** What goes in a module's slot, of EA's own (the frame's module is Stasis Delvers'). */
    private static ItemStack ghost(Place place) {
        return switch (place) {
            case LIGHT -> new ItemStack(ElnRegistry.QUAD_BIKE_FLOODLIGHT.get());
            case CRAFTING -> new ItemStack(ElnRegistry.QUAD_BIKE_TABLE.get());
            case SEAT -> new ItemStack(ElnRegistry.QUAD_BIKE_SEAT.get());
            case FRAME -> ItemStack.EMPTY;
        };
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor g, int xm, int ym) {
        g.text(font, title, titleLabelX, titleLabelY, ElnScreen.LABEL, false);
        g.text(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, ElnScreen.LABEL, false);
        g.text(font, Component.translatable("gui.eln.quad_bike.charger"), TEXT_X, QuadBikeMenu.CHARGER_Y - 11, ElnScreen.LABEL, false);
        g.text(font, Component.translatable("gui.eln.quad_bike.modules"), TEXT_X, QuadBikeMenu.MODULES_Y - 11, ElnScreen.LABEL, false);
        QuadBike bike = menu.bike;
        if (bike == null) return;
        Component stopped = bike.cantRun(), state = stopped != null ? stopped
            : Component.translatable(bike.engineRunning() ? "gui.eln.quad_bike.engine.running" : "gui.eln.quad_bike.engine.ready");
        g.text(font, state, TEXT_X, 6, stopped != null ? ElnScreen.ERROR_TEXT : bike.engineRunning() ? ElnScreen.OK_TEXT : ElnScreen.LABEL, false);
        if (bike.fouling() > 0.01)
            g.text(font, Component.translatable("gui.eln.quadcopter.fouling", Utils.plotPercent(bike.fouling())), TEXT_X, 18, ElnScreen.LABEL, false);
        g.text(font, EaUnits.tank(bike.fuelFill() * QuadBikePhysics.TANK_MB, QuadBikePhysics.TANK_MB), BAR_X, QuadBikeMenu.FUEL_Y + 9, ElnScreen.LABEL, false);
    }

    @Override
    protected void extractTooltip(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        super.extractTooltip(g, mouseX, mouseY);
        if (!menu.getCarried().isEmpty()) return;
        List<Integer> tabs = laidOutWithRight ? tabs() : List.of();
        for (int i = 0; i < tabs.size(); i++)
            if (inside(mouseX, mouseY, leftPos + TABS_X + i * TAB, topPos + TABS_Y)) g.setTooltipForNextFrame(font, icon(tabs.get(i)).getHoverName(), mouseX, mouseY);
        if (hoveredSlot == null || hoveredSlot.hasItem()) return;
        int k = hoveredSlot.index;
        String key = k == QuadBikeMenu.FUEL ? "fuel" : k >= QuadBikeMenu.CHARGER && k < QuadBikeMenu.MODULES ? "charger"
            : k >= QuadBikeMenu.MODULES && k < QuadBikeMenu.BAG ? "module." + Place.values()[k - QuadBikeMenu.MODULES].name().toLowerCase(java.util.Locale.ROOT) : null;
        if (key != null) g.setTooltipForNextFrame(font, Component.translatable("gui.eln.quad_bike." + key + ".tooltip"), mouseX, mouseY);
    }

    /** An installed module's tooltip also says what it is doing. */
    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack s) {
        List<Component> out = new ArrayList<>(super.getTooltipFromContainerItem(s));
        if (hoveredSlot != null && menu.bike != null && hoveredSlot.index >= QuadBikeMenu.MODULES && hoveredSlot.index < QuadBikeMenu.BAG)
            menu.bike.status(Place.values()[hoveredSlot.index - QuadBikeMenu.MODULES]).ifPresent(out::add);
        return out;
    }

    // ---------------------------------------------------------------- the mouse

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (laidOutWithRight && e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
            List<Integer> tabs = tabs();
            for (int i = 0; i < tabs.size(); i++)
                if (inside(e.x(), e.y(), leftPos + TABS_X + i * TAB, topPos + TABS_Y)) {
                    click(tabs.get(i) < 0 ? QuadBikeMenu.BUTTON_CRAFTING : QuadBikeMenu.BUTTON_BAG + tabs.get(i));
                    return true;
                }
        }
        return super.mouseClicked(e, doubleClick);
    }

    /** A click on a side panel isn't a click outside (which would drop what you hold). */
    @Override
    protected boolean hasClickedOutside(double mx, double my, int xo, int yo) {
        for (Rect2i r : extraAreas()) if (r.contains((int) mx, (int) my)) return false;
        return super.hasClickedOutside(mx, my, xo, yo);
    }
}
