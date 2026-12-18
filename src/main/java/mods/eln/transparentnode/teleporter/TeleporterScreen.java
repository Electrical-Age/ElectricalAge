package mods.eln.transparentnode.teleporter;

import mods.eln.api.Meters;
import mods.eln.client.gui.EaField;
import mods.eln.client.gui.EaList;
import mods.eln.client.gui.EaSlider;
import mods.eln.client.gui.ElnScreen;
import mods.eln.gui.ElnNodeMenu;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.i18n.I18N.tr;

/**
 * Experimental transporter (layout gui/teleporter.json): its name, a list of the other teleporters in this dimension
 * with a last row for coordinates (Baughn 2026-12-06: a list like Waystones; coordinates land within a 10 % error),
 * charge power, the energy gauge, what went wrong last, and Start.
 */
public class TeleporterScreen extends ElnScreen {
    /** How long a trip event stays on the screen (ms). */
    static final long EVENT_MS = 8000;

    final TeleporterRender render;
    EaSlider charge;
    Button start;
    EaList list;
    /** The coordinates in the boxes (a point target's, else this booth's floor until edited). */
    int cx, cy, cz;

    public TeleporterScreen(ElnNodeMenu menu, Inventory inventory, Component title, Object render) {
        super(menu, inventory, title);
        this.render = (TeleporterRender) render;
    }

    @Override
    protected void init() {
        super.init();
        Target t = render.target;
        boolean point = t.kind() == Target.KIND_COORDS;
        cx = point ? t.x() : render.floorX;
        cy = point ? t.y() : render.floorY;
        cz = point ? t.z() : render.floorZ;
        text("namel", () -> tr("Name"));
        field("name", () -> render.name == null ? "" : render.name, v -> render.clientSendString(TeleporterElement.setNameId, v),
            tr("Transporter name"));
        text("targetl", () -> tr("Destination"));
        list = list("targets", this::rows, this::chosen, this::choose);
        list.reveal(chosen());
        list.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
            tr("Distance, direction, and the energy for what stands in the booth now"))));
        list.setTooltipDelay(java.time.Duration.ofMillis(1500));   // (only for a pointer that rests: it covers rows)
        text("xl", () -> "X");
        text("yl", () -> "Y");
        text("zl", () -> "Z");
        String tip = tr("Jump to a point: lands within about 10 % of the distance, on the nearest safe ground");
        field("x", () -> Integer.toString(cx), v -> coord(0, v), tip);
        field("y", () -> Integer.toString(cy), v -> coord(1, v), tip);
        field("z", () -> Integer.toString(cz), v -> coord(2, v), tip);
        charge = slider("charge", 2000, 20000, 200, render.chargePower, v -> Component.literal(tr("Power consumption: %1$", Meters.watts(v))),
            v -> render.clientSendFloat(TeleporterElement.setChargePowerId, (float) v));
        render.chargePowerNew = false;
        gauge("energy", () -> render.energyTarget <= 0 ? 0 : render.energyHit / render.energyTarget,
            () -> Component.literal(tr("Required energy: %1$", Meters.joules(render.energyTarget)) + "  " + mods.eln.misc.Utils.plotPercent(render.processRatio)),
            2, 2);
        text("event", this::eventText, () -> ERROR_TEXT);
        // while it waits for someone to step into the booth, Start becomes Cancel
        start = button("start", () -> render.state == TeleporterElement.StateStart ? tr("Cancel") : tr("Start"),
            () -> render.clientSendId(render.state == TeleporterElement.StateStart ? TeleporterElement.cancelId : TeleporterElement.startId));
        update();
    }

    /** The list's rows: each teleporter (name; distance and energy for what stands in the booth now), then Coordinates. */
    List<EaList.Row> rows() {
        List<EaList.Row> out = new ArrayList<>();
        for (TeleporterRender.Listed l : render.listed) {
            String n = l.name() == null || l.name().isBlank() ? tr("(unnamed)") : l.name();
            out.add(new EaList.Row(n, compass(l.x() - render.floorX, l.z() - render.floorZ) + " " + note(l.distanceFrom(render.floorX, render.floorY, render.floorZ))));
        }
        double d = TeleporterElement.distance(render.floorX, render.floorY, render.floorZ, cx, cy, cz);
        out.add(new EaList.Row(tr("Coordinates"), compass(cx - render.floorX, cz - render.floorZ) + " " + note(d)));
        return out;
    }

    /** The way to a place, N NE E .. NW (north is -Z), so two of one name tell apart (AdventurAgent). */
    static String compass(int dx, int dz) {
        if (dx == 0 && dz == 0) return "";
        String[] p = {"E", "SE", "S", "SW", "W", "NW", "N", "NE"};
        int k = (int) Math.round(Math.atan2(dz, dx) / (Math.PI / 4));
        return p[Math.floorMod(k, 8)];
    }

    String note(double distance) {
        return mods.eln.misc.Utils.plotValue(distance, "m") + "  " + Meters.joules(TeleporterElement.tripEnergy(render.loadEnergy, distance));
    }

    /** The row of the current target: its teleporter's, or the last for coordinates; -1 for none. */
    int chosen() {
        Target t = render.target;
        if (t.kind() == Target.KIND_COORDS) return render.listed.size();
        if (t.kind() != Target.KIND_BOOTH) return -1;
        for (int k = 0; k < render.listed.size(); k++) {
            var l = render.listed.get(k);
            if (l.x() == t.x() && l.y() == t.y() && l.z() == t.z()) return k;
        }
        return -1;
    }

    void choose(int k) {
        if (render.state != TeleporterElement.StateIdle) return;
        if (k < render.listed.size()) {
            var l = render.listed.get(k);
            render.clientSendInts(TeleporterElement.setTargetBoothId, l.x(), l.y(), l.z());
        } else sendCoords();
    }

    /** A box committed: keep a whole number, and aim at the point. */
    void coord(int axis, String v) {
        int n;
        try {
            n = Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return;
        }
        switch (axis) {
            case 0 -> cx = n;
            case 1 -> cy = n;
            default -> cz = n;
        }
        if (render.state == TeleporterElement.StateIdle) sendCoords();
    }

    void sendCoords() {
        render.clientSendInts(TeleporterElement.setTargetCoordsId, cx, cy, cz);
    }

    String eventText() {
        if (render.state == TeleporterElement.StateStart) return tr("Waiting for someone to step into the booth");
        if (render.lastEvent == 0 || System.currentTimeMillis() - render.lastEventAt > EVENT_MS) return "";
        return switch (render.lastEvent) {
            case TeleporterElement.eventNoTargetFind -> tr("No destination: choose one in the list");
            case TeleporterElement.eventSameTarget -> render.target.kind() == Target.KIND_COORDS ? tr("That is here: change X, Y or Z")
                : tr("That is this transporter");
            case TeleporterElement.eventTargetBusy -> tr("The destination is busy");
            case TeleporterElement.eventTargetNoPower -> tr("The destination has no power");
            case TeleporterElement.eventInstablePowerSupply -> tr("Power failed: the trip went astray");
            case TeleporterElement.eventLowVoltage -> tr("Not enough voltage to start");
            case TeleporterElement.eventNoLanding -> tr("No safe ground there: trip called off");
            default -> "";
        };
    }

    /** The point target last copied into the boxes, and the last list packet scrolled to. */
    Target shown;
    int listSeen = -1;

    @Override
    protected void update() {
        // the boxes follow the server's point (clamped, or set by another player); a box being typed in keeps its text
        Target t = render.target;
        if (t.kind() == Target.KIND_COORDS && !t.equals(shown)) {
            cx = t.x();
            cy = t.y();
            cz = t.z();
        }
        shown = t;
        if (render.listVersion != listSeen) {
            listSeen = render.listVersion;
            list.reveal(chosen());
        }
        start.active = render.state == TeleporterElement.StateIdle || render.state == TeleporterElement.StateStart;
        if (render.chargePowerNew) {
            charge.setFromDevice(render.chargePower);
            render.chargePowerNew = false;
        }
    }
}
