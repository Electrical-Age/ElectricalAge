package mods.eln.client.gui;

import mods.eln.gui.ElnNodeMenu;
import mods.eln.gui.SlotSpec;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * The base of every EA screen (P4b), in the vanilla 26.x style: a container panel, the device's slots as vanilla slot
 * frames (big ones for 1.12's big skin), labels in the vanilla grey, the player inventory when the menu has one.
 * Subclasses add widgets in {@link #init()} and refresh them from the device's render in {@link #update()} (every
 * client tick). Without a subclass this is the generic screen: slots only.
 */
public class ElnScreen extends net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<ElnNodeMenu> {
    public static final Identifier PANEL = Identifier.fromNamespaceAndPath("eln", "panel");
    public static final Identifier INSET = Identifier.fromNamespaceAndPath("eln", "inset");
    public static final Identifier SLOT = Identifier.withDefaultNamespace("container/slot");
    public static final int LABEL = 0xFF404040;
    /** Text colours: a fault or a missing input (ERROR_TEXT; ERROR_TEXT_BRIGHT, a lighter red, on the Auto Miner and
     *  the Electrical Math screens), a machine at work (OK_TEXT). */
    public static final int ERROR_TEXT = 0xFFA02020, ERROR_TEXT_BRIGHT = 0xFFC02020, OK_TEXT = 0xFF206020;

    /** The device's laid-out screen (assets/eln/gui), or null: then the screen places things itself. */
    protected final mods.eln.gui.layout.Layout.Result layout;

    public ElnScreen(ElnNodeMenu menu, Inventory inventory, Component title) {
        this(menu, inventory, title, widthFor(menu), sizeFor(menu));
    }

    static int widthFor(ElnNodeMenu menu) {
        return menu.spec.width();
    }

    static int sizeFor(ElnNodeMenu menu) {
        var l = ElnLayouts.layout(ElnScreens.descriptor(menu));
        if (l != null) return menu.spec.height();
        return menu.spec.playerInventory() ? Math.max(menu.spec.height(), menu.spec.inventoryY() + 82) : 40;
    }

    public ElnScreen(ElnNodeMenu menu, Inventory inventory, Component title, int width, int height) {
        super(menu, inventory, title, width, height);
        this.layout = ElnLayouts.layout(ElnScreens.descriptor(menu));
        this.inventoryLabelY = menu.spec.inventoryY() - 11;
        this.inventoryLabelX = menu.spec.inventoryX();
    }

    // ---- builders by layout id (the layout file says where; the screen says what)

    private final java.util.List<Runnable> drawers = new java.util.ArrayList<>();
    private GuiGraphicsExtractor drawing;

    protected mods.eln.gui.layout.Layout.Rect rect(String kind, String id) {
        var r = layout == null ? null : layout.get(kind, id);
        if (r == null) throw new IllegalStateException("screen layout has no " + kind + " '" + id + "'");
        return r;
    }

    protected net.minecraft.client.gui.components.Button button(String id, java.util.function.Supplier<String> label, Runnable press,
                                                                String... tooltip) {
        var r = rect("button", id);
        return button(r.x(), r.y(), r.w(), label, press, tooltip);
    }

    protected EaField field(String id, java.util.function.Supplier<String> value, java.util.function.Consumer<String> commit, String... tooltip) {
        var r = rect("field", id);
        return field(r.x(), r.y(), r.w(), value, commit, tooltip);
    }

    protected EaSlider slider(String id, double min, double max, double step, double initial,
                              java.util.function.DoubleFunction<Component> label, java.util.function.DoubleConsumer commit) {
        var r = rect("slider", id);
        // a text line of the same id above the slider takes the label (the knob would cover it)
        var t = layout.get("text", id);
        EaSlider s = addRenderableWidget(new EaSlider(leftPos + r.x(), topPos + r.y(), r.w(), min, max, step, initial,
            t == null ? label : v -> Component.empty(), commit));
        if (t != null) drawers.add(() -> drawing.text(font, label.apply(s.get()), leftPos + t.x(), topPos + t.y(), LABEL, false));
        return s;
    }

    protected EaGauge gauge(String id, java.util.function.DoubleSupplier fraction, java.util.function.Supplier<Component> text,
                            double amberFrom, double redFrom) {
        var r = rect("gauge", id);
        return addRenderableWidget(new EaGauge(leftPos + r.x(), topPos + r.y(), r.w(), r.h(), fraction, text, amberFrom, redFrom));
    }

    /** A pick list (EaList) filling a canvas's layout place. */
    protected EaList list(String id, java.util.function.Supplier<java.util.List<EaList.Row>> rows, java.util.function.IntSupplier chosen,
                          java.util.function.IntConsumer choose) {
        var r = rect("canvas", id);
        return addRenderableWidget(new EaList(leftPos + r.x(), topPos + r.y(), r.w(), r.h(), rows, chosen, choose));
    }

    /** An area drawn by the screen (screen coordinates passed to the painter). */
    protected void canvas(String id, java.util.function.BiConsumer<GuiGraphicsExtractor, mods.eln.gui.layout.Layout.Rect> painter) {
        var r = rect("canvas", id);
        var abs = new mods.eln.gui.layout.Layout.Rect(leftPos + r.x(), topPos + r.y(), r.w(), r.h());
        drawers.add(() -> painter.accept(drawing, abs));
    }

    /**
     * A field bus channel picker: a swatch (canvas swatchId) and a button (buttonId) labelled with the channel's number
     * and name, or Unused, that steps through unused, 0 white .. 15 black; shift-click steps back. Baughn: the colours
     * aren't colourblind-safe, so the label always says which.
     */
    protected net.minecraft.client.gui.components.Button busChannel(String swatchId, String buttonId, java.util.function.IntSupplier get,
                                                                    java.util.function.IntConsumer set, String... tooltip) {
        canvas(swatchId, (g, q) -> {
            int c = get.getAsInt();
            g.fill(q.x(), q.y(), q.x() + q.w(), q.y() + q.h(), 0xFF373737);
            if (mods.eln.bus.BusChannel.valid(c))
                g.fill(q.x() + 1, q.y() + 1, q.x() + q.w() - 1, q.y() + q.h() - 1, 0xFF000000 | mods.eln.bus.BusChannel.rgb(c));
            else g.fill(q.x() + 1, q.y() + 1, q.x() + q.w() - 1, q.y() + q.h() - 1, 0xFFC6C6C6);
        });
        String[] tips = java.util.Arrays.copyOf(tooltip, tooltip.length + 1);
        tips[tooltip.length] = mods.eln.i18n.I18N.tr("Click: next, Shift-click: previous");
        return button(buttonId, () -> {
            int c = get.getAsInt();
            return mods.eln.bus.BusChannel.valid(c) ? mods.eln.bus.BusChannel.label(c) : mods.eln.i18n.I18N.tr("Unused");
        }, () -> set.accept(mods.eln.bus.BusChannel.cycle(get.getAsInt(), net.minecraft.client.Minecraft.getInstance().hasShiftDown())), tips);
    }

    /**
     * A drop-down at a button's layout place (Baughn 2026-11-08: the wire machine's what-to-make): the button shows the
     * chosen option; a click opens the list under it, drawn over everything, and a click on an option chooses it (a click
     * anywhere else closes it). Returns the button, so a screen may grey it.
     */
    protected net.minecraft.client.gui.components.Button dropdown(String id, String[] options, java.util.function.IntSupplier current,
                                                                  java.util.function.IntConsumer choose, String... tooltip) {
        var r = rect("button", id);
        int w = r.w();
        for (String o : options) w = Math.max(w, font.width(o) + 8);   // (the list is as wide as its longest option)
        Dropdown d = new Dropdown(leftPos + r.x(), topPos + r.y() + 20, w, options, choose);
        var b = button(r.x(), r.y(), r.w(), () -> {
            int c = current.getAsInt();
            return (c >= 0 && c < options.length ? options[c] : "?") + " \u25BE";
        }, () -> openDropdown = openDropdown == d ? null : d, tooltip);
        // the tooltip would cover the open list (AdventurAgent): only while it's shut
        var tip = tooltip.length > 0 ? net.minecraft.client.gui.components.Tooltip.create(Component.literal(String.join("\n", tooltip))) : null;
        refreshers.add(() -> b.setTooltip(openDropdown == d ? null : tip));
        return b;
    }

    /** An open drop-down's list (screen coordinates). */
    record Dropdown(int x, int y, int w, String[] options, java.util.function.IntConsumer choose) {
        static final int ROW = 12;

        int at(double mx, double my) {
            if (mx < x || mx >= x + w || my < y || my >= y + ROW * options.length) return -1;
            return (int) ((my - y) / ROW);
        }
    }

    private Dropdown openDropdown;

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        // a text box being edited commits before a click elsewhere acts: the clicked button ran first and the box lost
        // focus after it, so the wire drawing machine started on its old turns and then refused the new ones
        if (getFocused() instanceof EaField f && !f.isMouseOver(e.x(), e.y())) f.fire();
        if (openDropdown != null) {
            Dropdown d = openDropdown;
            openDropdown = null;
            int k = d.at(e.x(), e.y());
            if (k >= 0) {
                d.choose().accept(k);
                return true;
            }
            // a click elsewhere only closes it (unless it is on the drop-down's own button, which would reopen it)
            return true;
        }
        return super.mouseClicked(e, doubleClick);
    }

    private void extractDropdown(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        Dropdown d = openDropdown;
        if (d == null) return;
        int h = Dropdown.ROW * d.options().length;
        g.fill(d.x() - 1, d.y() - 1, d.x() + d.w() + 1, d.y() + h + 1, 0xFF000000);
        g.fill(d.x(), d.y(), d.x() + d.w(), d.y() + h, 0xFFC6C6C6);
        int hover = d.at(mouseX, mouseY);
        for (int k = 0; k < d.options().length; k++) {
            int y = d.y() + k * Dropdown.ROW;
            if (k == hover) g.fill(d.x(), y, d.x() + d.w(), y + Dropdown.ROW, 0xFF8B8BFF);
            g.text(font, d.options()[k], d.x() + 4, y + 2, k == hover ? 0xFFFFFFFF : LABEL, false);
        }
    }

    /** A live text line at its layout place. */
    protected void text(String id, java.util.function.Supplier<String> s) {
        text(id, s, () -> LABEL);
    }

    /**
     * A column heading: a fixed label on text line lineId, at the left edge of the control kind/id below it. Drawn
     * outside the layout tree, so the layout's overlap check never sees it: each heading must fit over its column.
     */
    protected void heading(String lineId, String kind, String id, String label) {
        var line = rect("text", lineId);
        var r = rect(kind, id);
        drawers.add(() -> drawing.text(font, label, leftPos + r.x(), topPos + line.y(), LABEL, false));
    }

    protected void text(String id, java.util.function.Supplier<String> s, java.util.function.IntSupplier color) {
        var r = rect("text", id);
        drawers.add(() -> drawing.text(font, s.get(), leftPos + r.x(), topPos + r.y(), color.getAsInt(), false));
    }

    static final net.minecraft.resources.Identifier ARROW = net.minecraft.resources.Identifier.withDefaultNamespace("container/furnace/burn_progress");

    /** The furnace arrow, filled to the fraction. */
    protected void progress(String id, java.util.function.DoubleSupplier f) {
        var r = rect("progress", id);
        drawers.add(() -> {
            int ax = leftPos + r.x(), ay = topPos + r.y();
            drawing.blitSprite(RenderPipelines.GUI_TEXTURED, ARROW, ax, ay, 24, 16, 0.25f);
            int w = (int) Math.ceil(24 * Math.max(0, Math.min(1, f.getAsDouble())));
            if (w > 0) drawing.blitSprite(RenderPipelines.GUI_TEXTURED, ARROW, 24, 16, 0, 0, ax, ay, w, 16);
        });
    }

    /** The item in a device slot (its index in the device inventory), or EMPTY. */
    protected net.minecraft.world.item.ItemStack deviceItem(int index) {
        for (Slot s : menu.slots)
            if (s instanceof mods.eln.gui.ElnSlot && s.getContainerSlot() == index) return s.getItem();
        return net.minecraft.world.item.ItemStack.EMPTY;
    }

    /** Refresh labels and values from the device (client tick). */
    protected void update() {
    }

    protected final java.util.List<Runnable> refreshers = new java.util.ArrayList<>();

    /** A widget greyed while busy (a setting whose change would scrap the work in progress: the wire drawer, the pipe
     *  bender; Baughn 2026-11-08). */
    protected <W extends net.minecraft.client.gui.components.AbstractWidget> W lockedWhile(java.util.function.BooleanSupplier busy, W w) {
        refreshers.add(() -> w.active = !busy.getAsBoolean());
        return w;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        for (Runnable r : refreshers) r.run();
        update();
    }

    @Override
    protected void init() {
        refreshers.clear();
        drawers.clear();
        if (fitsGuiScale()) fitGuiScale();
        super.init();
    }

    /**
     * Does this screen take a smaller GUI scale when its panel doesn't fit the window at the player's own? Big screens
     * (the computer's 80 x 25 terminal) say yes (Baughn 2026-11-18: "the largest GUI scale (&lt;= the set one) which
     * makes it fit").
     */
    protected boolean fitsGuiScale() {
        return false;
    }

    /** The window's GUI scale was lowered for this screen, and is put back when it closes. */
    private boolean scaled;

    /**
     * Sets the window's GUI scale to the largest one at most the player's setting at which the panel fits (at least 1),
     * and takes the screen's size from it. Called from init(), so it runs again on a window resize (Minecraft.resizeGui
     * puts the player's scale back, then resizes the screen).
     */
    private void fitGuiScale() {
        var mc = net.minecraft.client.Minecraft.getInstance();
        var window = mc.getWindow();
        int set = window.calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode()), k = set;
        while (k > 1 && (window.getWidth() / k < imageWidth || window.getHeight() / k < imageHeight)) k--;
        if (k == window.getGuiScale()) return;
        window.setGuiScale(k);
        scaled = k != set;
        width = window.getGuiScaledWidth();
        height = window.getGuiScaledHeight();
        mc.mouseHandler.resyncMousePosition();
    }

    @Override
    public void removed() {
        if (scaled) {
            // the player's own scale again, before the next screen (or the HUD alone) is laid out
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.getWindow().setGuiScale(mc.getWindow().calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode()));
            mc.mouseHandler.resyncMousePosition();
            scaled = false;
        }
        super.removed();
    }

    // ---- small builders for the common screens (positions relative to the panel)

    /** A button whose label follows the device (refreshed every tick). */
    protected net.minecraft.client.gui.components.Button button(int x, int y, int w, java.util.function.Supplier<String> label,
                                                                Runnable press, String... tooltip) {
        var b = net.minecraft.client.gui.components.Button.builder(Component.literal(label.get()), btn -> press.run())
            .bounds(leftPos + x, topPos + y, w, 20).build();
        if (tooltip.length > 0) b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(String.join("\n", tooltip))));
        addRenderableWidget(b);
        refreshers.add(() -> b.setMessage(Component.literal(label.get())));
        return b;
    }

    /** A text box committing on Enter / focus loss, following the device while not edited. */
    protected EaField field(int x, int y, int w, java.util.function.Supplier<String> value, java.util.function.Consumer<String> commit,
                            String... tooltip) {
        EaField f = new EaField(leftPos + x, topPos + y, w, value.get(), commit);
        if (tooltip.length > 0) f.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(String.join("\n", tooltip))));
        addRenderableWidget(f);
        refreshers.add(() -> f.setFromDevice(value.get()));
        return f;
    }

    /** A text line (panel coordinates) re-read every frame. */
    protected void label(GuiGraphicsExtractor g, int x, int y, String text) {
        g.text(font, text, leftPos + x, topPos + y, LABEL, false);
    }

    /** Number formatting for fields: no trailing zeros. */
    protected static String num(double v) {
        String s = String.format(java.util.Locale.ROOT, "%.3f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractBackground(g, mouseX, mouseY, a);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, PANEL, leftPos, topPos, imageWidth, imageHeight);
        for (Slot s : menu.slots) {
            if (s.x < -100 || s.y < -100) continue; // 1.12 hid some slots off-screen (thermal isolator)
            boolean big = s instanceof mods.eln.gui.ElnSlot es && SlotSpec.BIG.equals(es.spec.skin());
            int frame = s instanceof mods.eln.gui.ElnSlot es2 ? slotFrame(es2.getContainerSlot()) : 0;
            if (frame != 0) g.fill(leftPos + s.x - 3, topPos + s.y - 3, leftPos + s.x + 19, topPos + s.y + 19, frame);
            if (big) g.blitSprite(RenderPipelines.GUI_TEXTURED, INSET, leftPos + s.x - 5, topPos + s.y - 5, 26, 26);
            else g.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT, leftPos + s.x - 1, topPos + s.y - 1, 18, 18);
        }
        drawing = g;
        for (Runnable d : drawers) d.run();
        extractDevice(g, mouseX, mouseY, a);
    }

    /** A coloured frame round a device slot (its index in the device inventory), ARGB; 0 for none. */
    protected int slotFrame(int index) {
        return 0;
    }

    /** Device graphics under the widgets (progress arrows, gauges' backgrounds). Screen coordinates. */
    protected void extractDevice(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor g, int xm, int ym) {
        if (layout != null) {
            var t = layout.get("text", "title");
            if (t != null) g.text(font, title, t.x(), t.y(), LABEL, false);
            var i = layout.get("text", "inventory");
            if (i != null) g.text(font, playerInventoryTitle, i.x(), i.y(), LABEL, false);
            return;
        }
        // 1.12's small panels (inventory near the top) had no labels: there is no room for them
        if (menu.spec.playerInventory() && menu.spec.inventoryY() < 60) return;
        g.text(font, title, titleLabelX, titleLabelY, LABEL, false);
        if (menu.spec.playerInventory()) g.text(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, LABEL, false);
    }

    /** An empty device slot says what goes in it (1.12's slot comments). */
    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractRenderState(g, mouseX, mouseY, a);
        if (openDropdown != null) {
            g.nextStratum();
            extractDropdown(g, mouseX, mouseY);
            return;
        }
        if (hoveredSlot instanceof mods.eln.gui.ElnSlot es && !es.hasItem() && menu.getCarried().isEmpty()
            && es.spec.comment() != null && es.spec.comment().length > 0) {
            java.util.List<Component> lines = new java.util.ArrayList<>();
            for (String c : es.spec.comment()) lines.add(Component.literal(c));
            g.setTooltipForNextFrame(font, lines, java.util.Optional.empty(), mouseX, mouseY);
        }
    }

    /** Typing in a text box must not close the screen (the inventory key) or move hotbar items. */
    @Override
    public boolean keyPressed(KeyEvent event) {
        return typed(getFocused(), event) || super.keyPressed(event);
    }

    /** Did a text box being edited take this key (any but Escape)? */
    static boolean typed(net.minecraft.client.gui.components.events.GuiEventListener focused, KeyEvent event) {
        return focused instanceof EditBox box && box.isFocused() && event.key() != com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE
            && (box.keyPressed(event) || box.canConsumeInput());
    }

    /**
     * The wheel: a slot's own use first (bundles), else the widget under the pointer (Baughn 2026-10-31: the processor's
     * guide didn't scroll; AbstractContainerScreen hands the wheel only to slots, never to its widgets).
     */
    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return super.mouseScrolled(x, y, scrollX, scrollY) || scrolled(this, x, y, scrollX, scrollY);
    }

    /** Did a widget under the pointer take the wheel? */
    static boolean scrolled(net.minecraft.client.gui.screens.Screen screen, double x, double y, double scrollX, double scrollY) {
        for (var child : screen.children())
            if (child.isMouseOver(x, y) && child.mouseScrolled(x, y, scrollX, scrollY)) return true;
        return false;
    }
}
