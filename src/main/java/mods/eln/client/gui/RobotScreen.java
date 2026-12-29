package mods.eln.client.gui;

import mods.eln.gui.layout.Layout;
import mods.eln.misc.Utils;
import mods.eln.robotics.bogie.Protocol;
import mods.eln.robotics.bogie.RobotMenu;
import mods.eln.robotics.bogie.RobotMenu.Order;
import mods.eln.robotics.bogie.RobotStatusPayload;
import mods.eln.robotics.bogie.RobotText;
import mods.eln.robotics.module.RobotModules;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.List;
import java.util.Map;

import static mods.eln.i18n.I18N.tr;

/**
 * A robot's controls (layout gui/robot.json), at the robot or on its pendant: jog and turn it as it faces, stop it, send it
 * to a station, and set its bus address. Every press is a menu button (RobotMenu).
 */
public class RobotScreen extends AbstractContainerScreen<RobotMenu> {
    private static final Map<Order, String> ARROWS = Map.ofEntries(Map.entry(Order.FORWARD, "forward"), Map.entry(Order.BACK, "back"), Map.entry(Order.LEFT, "left"), Map.entry(Order.RIGHT, "right"),
        Map.entry(Order.UP, "up"), Map.entry(Order.DOWN, "down"), Map.entry(Order.TURN_LEFT, "turn_left"), Map.entry(Order.TURN_RIGHT, "turn_right"),
        Map.entry(Order.MAST_IN, "mast_in"), Map.entry(Order.MAST_OUT, "mast_out"), Map.entry(Order.SAW, "saw"));

    private final Layout.Result layout;
    private int step;
    private Button steps, free, saw;
    /** Only for a robot with a mast. */
    private final List<Button> mast = new java.util.ArrayList<>();
    private EaField address;
    /** What was typed there last is no address. */
    private boolean badAddress;

    public RobotScreen(RobotMenu menu, Inventory inventory, Component title) {
        this(menu, inventory, title, ElnLayouts.named("robot"));
    }

    private RobotScreen(RobotMenu menu, Inventory inventory, Component title, Layout.Result layout) {
        super(menu, inventory, title, layout.width(), layout.height());
        this.layout = layout;
    }

    private void press(int button) {
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
    }

    private Button button(String id, String label, String tooltip, Runnable press) {
        Layout.Rect r = layout.get("button", id);
        Button b = Button.builder(Component.literal(label), q -> press.run()).bounds(leftPos + r.x(), topPos + r.y(), r.w(), r.h()).build();
        if (tooltip != null) b.setTooltip(Tooltip.create(Component.literal(tooltip)));
        return addRenderableWidget(b);
    }

    private static String label(Order o) {
        return switch (o) {
            case FORWARD -> tr("Forward");
            case BACK -> tr("Back");
            case LEFT -> tr("Left");
            case RIGHT -> tr("Right");
            case UP -> tr("Up");
            case DOWN -> tr("Down");
            case TURN_LEFT -> tr("Turn left");
            case TURN_RIGHT -> tr("Turn right");
            case STOP -> tr("Stop");
            case SAW -> tr("Fell tree");
            case MAST_IN -> tr("Retract");
            case MAST_OUT -> tr("Extend");
        };
    }

    private String steps() {
        int n = RobotMenu.STEPS[step];
        return n == 1 ? tr("Go 1 block") : tr("Go %1$ blocks", n);
    }

    private final GuiScaleFit scale = new GuiScaleFit();

    @Override
    protected void init() {
        scale.fit(this, imageWidth, imageHeight);
        super.init();
        mast.clear();
        ARROWS.forEach((o, id) -> {
            Button b = button(id, label(o), null, () -> press(RobotMenu.order(o, step)));
            if (o == Order.SAW) saw = b;
            if (o == Order.MAST_IN || o == Order.MAST_OUT) mast.add(b);
        });
        steps = button("step", steps(), tr("Blocks moved per click"), () -> {
            step = (step + 1) % RobotMenu.STEPS.length;
            steps.setMessage(Component.literal(steps()));
        });
        button("stop", label(Order.STOP), null, () -> press(RobotMenu.order(Order.STOP, 0)));
        Layout.Rect l = layout.get("canvas", "stations"), f = layout.get("field", "address"), s = layout.get("gauge", "supply");
        addRenderableWidget(new EaList(leftPos + l.x(), topPos + l.y(), l.w(), l.h(), this::stations, () -> -1, k -> press(RobotMenu.station(k))));
        address = addRenderableWidget(new EaField(leftPos + f.x(), topPos + f.y(), f.w(), address(), v -> {
            float a = EaField.parse(v);
            int n = v.isBlank() || a == 0 ? 0 : Math.round(a);   // (none; no number is 0 here, and so refused)
            badAddress = !v.isBlank() && a != 0 && (n != a || !mods.eln.bus.Packet.deviceAddress(n));
            if (!badAddress) press(n);
        }));
        address.setTooltip(Tooltip.create(Component.literal(tr("RS485 address (17–255)"))));
        free = button("free", "", tr("Use a free address on this bus"), () -> {
            badAddress = false;
            press(menu.status.free());
        });
        addRenderableWidget(new EaGauge(leftPos + s.x(), topPos + s.y(), s.w(), s.h(), () -> menu.status == null ? 0 : menu.status.supply(),
            () -> Component.literal(menu.status == null ? "" : tr("Rail supply %1$", Utils.plotPercent(menu.status.supply()))), 2, 2));
        containerTick();
    }

    private String address() {
        return menu.status == null || menu.status.address() == 0 ? "" : String.valueOf(menu.status.address());
    }

    private List<EaList.Row> stations() {
        RobotStatusPayload s = menu.status;
        return s == null ? List.of() : s.stations().stream().map(n -> new EaList.Row(n, n.equals(s.here()) ? tr("here") : "")).toList();
    }

    @Override
    public void removed() {
        scale.restore();
        super.removed();
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        RobotStatusPayload s = menu.status;
        address.setFromDevice(address());
        for (Button b : mast) b.visible = s != null && s.mast() >= 0;
        saw.visible = s != null && s.saw();
        free.visible = s != null && s.free() != 0 && (s.address() == 0 || s.others() > 0);
        if (free.visible) free.setMessage(Component.literal(tr("Use %1$", s.free())));
    }

    private void line(GuiGraphicsExtractor g, String id, String text, int color) {
        Layout.Rect r = layout.get("text", id);
        g.text(font, text, r.x(), r.y(), color, false);
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor g, int xm, int ym) {
        line(g, "title", title.getString(), ElnScreen.LABEL);
        line(g, "addressl", tr("Address"), ElnScreen.LABEL);
        RobotStatusPayload s = menu.status;
        if (s == null) return;
        boolean fault = s.fault() != Protocol.Result.OK, refused = s.refused() != Protocol.Result.OK;
        line(g, "state", RobotText.of(s.state()), s.state() == Protocol.State.FAULT ? ElnScreen.ERROR_TEXT : s.state() == Protocol.State.IDLE ? ElnScreen.LABEL : ElnScreen.OK_TEXT);
        line(g, "where", tr("%1$, facing %2$", s.at().toShortString(), s.facing().getSerializedName()), ElnScreen.LABEL);
        if (refused || fault) line(g, "fault", refused ? RobotText.of(s.refused()) : RobotText.fault(s.fault(), s.supply()), ElnScreen.ERROR_TEXT);
        if (s.mast() >= 0) line(g, "mast", tr("Mast %1$ of %2$ blocks", s.mast(), RobotModules.MAST_REACH), ElnScreen.LABEL);
        line(g, "stationsl", s.stations().isEmpty() ? tr("No stations: name one with a pendant") : tr("Send to station:"), ElnScreen.LABEL);
        if (badAddress) line(g, "bus", tr("Only 17 to 255"), ElnScreen.ERROR_TEXT);
        else if (s.others() > 0) line(g, "bus", tr("Address taken"), ElnScreen.ERROR_TEXT);
        else if (!s.onBus()) line(g, "bus", tr("Not on a bus"), ElnScreen.LABEL);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractBackground(g, mouseX, mouseY, a);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.PANEL, leftPos, topPos, imageWidth, imageHeight);
    }

    // ---- as on every EA screen (ElnScreen): a text box commits before a click elsewhere acts, and takes the keys typed in it

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (getFocused() instanceof EaField f && !f.isMouseOver(e.x(), e.y())) f.fire();
        return super.mouseClicked(e, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return ElnScreen.typed(getFocused(), event) || super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return super.mouseScrolled(x, y, scrollX, scrollY) || ElnScreen.scrolled(this, x, y, scrollX, scrollY);
    }
}
