package mods.eln.gametest.cases;

import mods.eln.gametest.Reload;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipeSensorPart;
import mods.eln.node.voxel.SignalFitting;
import mods.eln.node.voxel.ValvePart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelPart;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.mna.component.VoltageSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Real signal pins on pipe fittings (plan #653; Baughn 2026-11-28/29): a control or pressure valve's input and a pipe
 * sensor's output are a pin on the fitting's head, which turns about the pipe (Q1: P2). A cable taking the pin's contact
 * is joined to it and a floor cable that doesn't touch it is not; a cable kit routes through the air to the pin and its
 * preview says it connects; a valve from an older save keeps its nearest-cable rule until the wrench turns it or a kit
 * wires it; the wrench turns a fitting's head to the next way that fits, not while a cable is joined at its pin.
 */
public final class FittingPinCases {
    private FittingPinCases() {
    }

    static final int SIGNAL = CablePart.tierOf("Signal Cable");
    static final double U = 0.6 * mods.eln.Eln.SVU;

    public static void addTo(List<TestCase> cases) {
        for (String kind : new String[]{"control", "pressure", "sensor"}) cases.add(new Links(kind));
        for (int tier : new int[]{0, 2})
            for (String kind : new String[]{"control", "sensor"})
                for (int up = 0; up <= 1; up++) cases.add(new KitToPin(tier, kind, up));
        cases.add(new OutOfReach());
        for (String how : new String[]{"kept", "kept_rules", "start_cancelled", "wrenched", "in_place", "wired"}) cases.add(new OldValve(how));
        cases.add(new OldFormatTags());
        for (String kind : new String[]{"control", "sensor"})
            for (boolean broken : new boolean[]{false, true}) cases.add(new AcrossNeighbour(kind, broken));
        for (String row : new String[]{"control", "blocked", "wired", "handwheel", "old_sensor"}) cases.add(new WrenchTurn(row));
    }

    /** A straight pipe of tier along x through the block at p, at y 8, and a fitting of kind on it at its middle: a control
     *  or pressure valve (fitted as the item fits one, with its pin), or a pipe sensor as fitted before 2026-11-02 (old,
     *  pinless) given its pin if pinned. */
    static SignalFitting fit(TestContext c, BlockPos p, int tier, String kind, boolean pinned) {
        PipeCases.lay(c, p, tier, 0, 8, 8, 16, 8, 8);
        VoxelNode n = c.voxelByEntity(p);
        String err = switch (kind) {
            case "control" -> n.addValve(8, 8, 8, ValvePart.CONTROL);
            case "pressure" -> n.addValve(8, 8, 8, ValvePart.PRESSURE);
            case "handwheel" -> n.addValve(8, 8, 8, ValvePart.ON_OFF);
            default -> n.addSensorNearForTests(0.5, 0.5, 0.5, PipeSensorPart.PRESSURE);
        };
        if (err != null) throw new IllegalStateException(kind + " at " + p.toShortString() + ": " + err);
        SignalFitting f = fitting(n);
        if (pinned && !f.pinned() && !n.givePinForTests(n.parts.indexOf((VoxelPart) f))) throw new IllegalStateException(kind + ": no room for a pin");
        return f;
    }

    /**
     * The voxel block at p saved and loaded again as a world load does (Reload) from its tag as a version before the pins
     * wrote it: its valves without "pin" and "head" (pinless, the head up or east as it was). Returns the loaded node.
     */
    static VoxelNode oldSave(TestContext c, BlockPos p) {
        try {
            Reload.node(c.level(), p, t -> {
                for (String k : t.keySet())
                    if (t.get(k) instanceof net.minecraft.nbt.CompoundTag part && ValvePart.KIND.equals(part.getStringOr("kind", ""))) {
                        part.remove("pin");
                        part.remove("head");
                    }
                return t;
            });
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("reload: " + e);
        }
        return c.voxelByEntity(p);
    }

    static SignalFitting fitting(VoxelNode n) {
        for (VoxelPart q : n.parts) if (q instanceof SignalFitting f) return f;
        return null;
    }

    /** The fitting's signal load: a valve's input, a sensor's output. */
    static ElectricalLoad load(SignalFitting f) {
        return f instanceof ValvePart v ? v.signal : ((PipeSensorPart) f).out;
    }

    /** The middle of a fitting's head (block-local voxels): a valve's actuator or handwheel, a sensor's dial. */
    static double[] headMiddle(SignalFitting f) {
        int[] b = ((VoxelPart) f).boxes().get(f instanceof ValvePart ? 2 : 0);
        return new double[]{(b[0] + b[3]) / 2.0, (b[1] + b[4]) / 2.0, (b[2] + b[5]) / 2.0};
    }

    /** The working cable's load whose box takes the voxel just past a fitting's pin tip (its contact), or null. */
    static ElectricalLoad atPin(VoxelNode n, SignalFitting f) {
        int[] k = f.pin()[2].clone();
        if (SignalFitting.across(f.pin())) {   // (its tip on the face: the cable is in the next block)
            var d = net.minecraft.core.Direction.from3DDataValue(f.head());
            if (!(n.getNeighbor(mods.eln.misc.Direction.fromEnumFacing(d)) instanceof VoxelNode nb)) return null;
            int a = d.getAxis().ordinal(), shift = d.getAxisDirection() == net.minecraft.core.Direction.AxisDirection.POSITIVE ? -16 : 16;
            k[a] += shift;
            k[a + 3] += shift;
            n = nb;
        }
        for (int x = k[0]; x < k[3]; x++)
            for (int y = k[1]; y < k[4]; y++)
                for (int z = k[2]; z < k[5]; z++) {
                    Object[] at = n.cableAt(x, y, z);
                    if (at != null) return (ElectricalLoad) at[0];
                }
        return null;
    }

    /** What the player rewired to its pin is told (CablePlacer.REWIRED). */
    static final String REWIRED = mods.eln.i18n.I18N.tr("Rewired to its pin: the old cable no longer drives it");

    /** A right-click on a fitting's head holding the wrench key, empty-handed, as the server runs it (TestContext.rightClick:
     *  the block's use); what the action bar then says ("" for nothing), and whether the click was used, as "used|said". */
    static String wrenchClick(TestContext c, BlockPos p, SignalFitting f) {
        var lp = c.listener();
        double[] h = headMiddle(f);
        mods.eln.server.PlayerKeys.set(lp, mods.eln.server.PlayerKeys.WRENCH, true);
        try {
            var r = c.rightClick(lp, p, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16));
            return r.consumesAction() + "|" + lp.lastActionBar();
        } finally {
            mods.eln.server.PlayerKeys.set(lp, mods.eln.server.PlayerKeys.WRENCH, false);
        }
    }

    static VoltageSource hold(ElectricalLoad l, double u) {
        var s = new VoltageSource("test", l, null).setU(u);
        mods.eln.Eln.simulator.addElectricalComponent(s);
        return s;
    }

    /** A route laid from the floor beside a fitting (west of its block's centre, at the floor under the block below if
     *  the pipe is higher) to its pin's tip. */
    static String layToPin(TestContext c, BlockPos p, SignalFitting f, long floorY) {
        int[] tip = f.pin()[0];
        var a = new CableRouter.End(p.getX() * 16L, floorY, p.getZ() * 16L + 8, 0, -1);
        var b = new CableRouter.End(p.getX() * 16L + tip[0], p.getY() * 16L + tip[1], p.getZ() * 16L + tip[2], -1, f.head() ^ 1);
        return CablePlacer.routeAndLayForTests(c.level(), SIGNAL, a, b);
    }

    abstract static class Scene implements TestCase {
        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public int floorDepth() {
            return 7;
        }

        public int ticks() {
            return 20;
        }

        final List<VoltageSource> sources = new ArrayList<>();

        void unhold() {
            for (var s : sources) mods.eln.Eln.simulator.removeElectricalComponent(s);
        }
    }

    /**
     * A fitting with its pin on a pipe in the floor-level block (head down, the pin's tip 2 voxels over the floor), a
     * signal cable on the floor of its block that doesn't touch the pin (z 4) at 5 V, and a cable laid to the pin. A valve
     * reads the pin's cable (held at 3 V), not the floor cable; a sensor drives the pin's cable, not the floor cable.
     */
    static final class Links extends Scene {
        final String kind;
        SignalFitting f;
        ElectricalLoad pinCable, floorCable;
        String err = "";
        int head;

        Links(String kind) {
            this.kind = kind;
        }

        public String id() {
            return "fitting_pin_links_one_cable_" + kind;
        }

        public void build(TestContext c) {
            BlockPos p = c.at(3, 1, 3);
            f = fit(c, p, 0, kind, true);
            head = f.head();
            VoxelNode n = c.voxelByEntity(p);
            String e = PipeKitItem.place(c.level(), p, new CablePart(SIGNAL, 0, new int[]{0, 0, 4, 16, 0, 4}), null);
            if (e != null) err += "floor cable: " + e + "; ";
            e = layToPin(c, p, f, p.getY() * 16L);
            if (e != null) err += "route to the pin: " + e + "; ";
            if (!err.isEmpty()) return;
            pinCable = atPin(n, f);
            floorCable = (ElectricalLoad) n.cableAt(8, 0, 4)[0];
            if (pinCable == null || pinCable == floorCable) {
                err += "no cable at the pin of its own; ";
                return;
            }
            sources.add(hold(floorCable, mods.eln.Eln.SVU));
            if (f instanceof ValvePart) sources.add(hold(pinCable, U));
        }

        public void measure(TestContext c) {
            ElectricalLoad l = err.isEmpty() ? load(f) : null;
            double fu = l == null ? 0 : l.getU(), pu = pinCable == null ? 0 : pinCable.getU();
            unhold();
            c.check(id() + ": laid", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            c.line(String.format("%s: head %d, pin %s, fitting %.2f V, pin cable %.2f V, floor cable at 5 V", id(), head, java.util.Arrays.deepToString(f.pin()), fu, pu));
            c.check(id() + ": its head points down, at the floor (Q2)", head == 0, "" + head);
            if (f instanceof ValvePart v) {
                c.check(id() + ": it reads its pin's cable, not the floor cable", Math.abs(fu - U) < 0.05, String.format("%.2f V", fu));
                if (v.mode == ValvePart.CONTROL) c.check(id() + ": 60% open", Math.abs(v.opening() - 0.6) < 0.02, "" + v.opening());
                else c.check(id() + ": its set point from the signal", v.signalled() && Math.abs(v.setPoint() - 0.6 * ValvePart.MAX_BAR * 1e5) < 1e5, v.setPoint() + " Pa");
            } else {
                c.check(id() + ": it drives its pin's cable", fu > 0.05 && Math.abs(pu - fu) < 0.02, String.format("%.2f / %.2f V", fu, pu));
            }
        }
    }

    /**
     * A cable kit from the floor to a fitting's pin, through the air (rows: iron or large pipe, control valve or an old
     * pipe sensor (the kit's click gives it its pin), the pipe in the floor-level block or the block above; a large pipe's
     * pin is on the block's face, its cable in the next block; one at the floor-level points at a wall): the
     * preview aimed at the fitting says the click connects, the click on its head lays the route to the pin's tip, and
     * the cable there is the fitting's.
     */
    static final class KitToPin extends Scene {
        final int tier, up;
        final String kind;
        SignalFitting f;
        String err = "", preview, laid = "", refusal;
        boolean started, finished, pinnedAfterPreview;
        ElectricalLoad cable;

        KitToPin(int tier, String kind, int up) {
            this.tier = tier;
            this.kind = kind;
            this.up = up;
        }

        public String id() {
            return "fitting_pin_kit_" + (tier == 0 ? "iron" : "large") + "_" + kind + (up == 0 ? "_floor_level" : "_block_above");
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 1 + up, 3), start = c.at(2, 0, 3);
            // (a large pipe at the middle of the floor-level block: its pin's tip down would be on the floor, so it points
            // at a wall two blocks north, Q2)
            if (tier == 2 && up == 0) for (int y = 1; y <= 3; y++) c.floor(c.at(4, y, 1));
            f = fit(c, p, tier, kind, false);
            VoxelNode n = c.voxelByEntity(p);
            var player = c.player();
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.forget(player.getUUID());
            ItemStack kit = mods.eln.node.voxel.CableKitItem.kit(SIGNAL, 16 * 16);
            var supply = mods.eln.node.voxel.KitSupply.of(kit);
            var upFace = net.minecraft.core.Direction.UP;
            try {
                started = c.kitClick(player, supply, start, upFace, Vec3.atLowerCornerOf(start).add(0.5, 1, 0.5), false);
                double[] h = headMiddle(f);
                Vec3 hit = Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16);
                double x = player.getX(), y = player.getY(), z = player.getZ();
                player.snapTo(hit.x, hit.y + 0.5, hit.z, 0, 90);
                try {
                    preview = mods.eln.node.voxel.KitPreview.previewForTests(player, supply, p, upFace, hit);
                } finally {
                    player.snapTo(x, y, z, 0, 0);
                }
                pinnedAfterPreview = f.pinned();
                finished = c.kitClick(player, supply, p, upFace, hit, false);
            } finally {
                mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            }
            if (f.pin() == null) {
                err = "no pin after the kit's click";
                return;
            }
            cable = atPin(n, f);
            refusal = n.wrenchTurn(n.parts.indexOf((VoxelPart) f));
            for (VoxelPart q : n.parts)
                if (q instanceof CablePart cp) laid += java.util.Arrays.toString(cp.points) + " ";
            if (cable != null && f instanceof ValvePart) sources.add(hold(cable, U));
        }

        public void measure(TestContext c) {
            double fu = err.isEmpty() ? load(f).getU() : 0, cu = cable == null ? 0 : cable.getU();
            unhold();
            c.line(String.format("%s: preview \"%s\"; head %d, pin %s; pieces in its block: %s; fitting %.2f V, cable %.2f V", id(), preview, f.head(),
                f.pin() == null ? "none" : java.util.Arrays.toString(f.pin()[0]), laid, fu, cu));
            c.check(id() + ": the preview aimed at it says the click connects", preview != null && preview.endsWith(" — connects"), preview);
            c.check(id() + ": started and finished", started && finished && err.isEmpty(), started + " " + finished + " " + err);
            if (kind.equals("sensor")) c.check(id() + ": the preview leaves the old sensor pinless (only the click gives it its pin)", !pinnedAfterPreview, "");
            c.check(id() + ": a cable takes its pin", cable != null, laid);
            c.check(id() + ": the wrench won't turn it now (a cable at its pin)", mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins").equals(refusal), refusal);
            if (cable == null) return;
            if (f instanceof ValvePart) c.check(id() + ": it reads that cable", Math.abs(fu - U) < 0.05, String.format("%.2f V", fu));
            else c.check(id() + ": it drives that cable", fu > 0.05 && Math.abs(cu - fu) < 0.02, String.format("%.2f / %.2f V", fu, cu));
        }
    }

    /**
     * A control valve on a pipe three blocks over the floor-level block, far from the test box's walls and ceiling: its
     * pin's tip is 50 voxels over the floor, past twice the air limit, with nothing nearer on its line whichever way it
     * points, so a route from the floor can't reach it, and the preview says so with the way out (the wrench points the
     * pin elsewhere).
     */
    static final class OutOfReach extends Scene {
        String preview;
        int head;

        public String id() {
            return "fitting_pin_kit_out_of_reach";
        }

        /** (Tall and wide: the test box's walls and ceiling are solid, and must be out of the pin's reach too.) */
        public int width() {
            return 11;
        }

        public int height() {
            return 12;
        }

        public int depth() {
            return 9;
        }

        public int floorDepth() {
            return 9;
        }

        public void build(TestContext c) {
            BlockPos p = c.at(5, 4, 4), start = c.at(3, 0, 4);
            SignalFitting f = fit(c, p, 0, "control", false);
            head = f.head();
            var player = c.player();
            mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.forget(player.getUUID());
            var supply = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(SIGNAL, 16 * 16));
            var upFace = net.minecraft.core.Direction.UP;
            try {
                c.kitClick(player, supply, start, upFace, Vec3.atLowerCornerOf(start).add(0.5, 1, 0.5), false);
                double[] h = headMiddle(f);
                Vec3 hit = Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16);
                preview = mods.eln.node.voxel.KitPreview.previewForTests(player, supply, p, upFace, hit);
            } finally {
                mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            }
        }

        public void measure(TestContext c) {
            c.line(id() + ": head " + head + ", preview \"" + preview + "\"");
            c.check(id() + ": the preview says it can't reach, and that the wrench turns the pin", preview != null && preview.startsWith("Can't reach")
                && preview.endsWith(mods.eln.i18n.I18N.tr("pin out of reach; the wrench turns it")), preview);
        }
    }

    /**
     * A control valve saved before the pins (its tag without "pin" and "head", loaded as a world load does: Reload),
     * with a signal cable on the floor under it at 5 V. Rows: kept (it loads pinless, its head up as before, and the floor
     * cable drives it, the old rule; Jade says it is on old wiring; a signal kit's preview and a sneak-click change
     * nothing); kept_rules (the same with the links made by the rules, [cables] linksBuild off); start_cancelled (a kit
     * route started at it, then cancelled, and another started and let lapse: still on the floor cable); wrenched (the
     * wrench turns it and gives it its pin, and says so; the floor cable drives it no more); in_place (the other three
     * ways blocked: the wrench gives it its pin where it is); wired (a kit route from it to the floor cable, laid: its pin
     * then, and that cable drives it again through the pin; the player is told).
     */
    static final class OldValve extends Scene {
        final String how;
        ValvePart v;
        String err = "", jade = "", turned = "", said = "";
        int boxesAtLoad;
        boolean pinAtLoad, pinMidway;
        int headAtLoad;

        OldValve(String how) {
            this.how = how;
        }

        public String id() {
            return "fitting_pin_old_valve_" + how;
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 1, 3);
            if (how.equals("in_place"))   // (pipes where its head would go: south, down and north)
                for (int[] q : new int[][]{{0, 8, 12, 16, 8, 12}, {0, 4, 8, 16, 4, 8}, {0, 8, 4, 16, 8, 4}}) PipeCases.lay(c, p, 0, q);
            fit(c, p, 0, "control", false);
            VoxelNode n = oldSave(c, p);
            v = (ValvePart) fitting(n);
            boxesAtLoad = v.boxes().size();
            pinAtLoad = v.pin;
            headAtLoad = v.head;
            String e = PipeKitItem.place(c.level(), p, new CablePart(SIGNAL, 0, new int[]{0, 0, 8, 16, 0, 8}), null);
            if (e != null) {
                err = "floor cable: " + e;
                return;
            }
            jade = n.getWaila(true, n.parts.indexOf(v)).toString();
            var player = c.player();
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.clearNoteForTests(player.getUUID());
            var supply = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(SIGNAL, 16 * 16));
            var upFace = net.minecraft.core.Direction.UP;
            double[] h = headMiddle(v);
            Vec3 head = Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16);
            try {
                switch (how) {
                    case "kept" -> {
                        turned = "preview \"" + mods.eln.node.voxel.KitPreview.previewForTests(player, supply, p, upFace, head) + "\"";
                        c.kitClick(player, supply, p, upFace, head, true);
                    }
                    case "kept_rules" -> {
                        VoxelNode.linksBuild = false;
                        try {
                            n.reconnect();
                        } finally {
                            VoxelNode.linksBuild = true;
                        }
                    }
                    case "start_cancelled" -> {
                        boolean a = c.kitClick(player, supply, p, upFace, head, false);
                        pinMidway = v.pin;
                        boolean b = c.kitClick(player, supply, p, upFace, head, true);   // (sneak: cancels the route)
                        boolean d = c.kitClick(player, supply, p, upFace, head, false);
                        pinMidway |= v.pin;
                        mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());   // (as a route lapses)
                        turned = "clicks " + a + " " + b + " " + d;
                    }
                    case "wrenched", "in_place" -> said = wrenchClick(c, p, v);
                    default -> {
                        boolean a = c.kitClick(player, supply, p, upFace, head, false);
                        pinMidway = v.pin;
                        boolean b = c.kitClick(player, supply, p, upFace, Vec3.atLowerCornerOf(p).add(4 / 16.0, 1 / 16.0, 0.5), false);
                        turned = "clicks " + a + " " + b;
                        said = String.valueOf(mods.eln.node.voxel.KitPreview.lastNoteForTests(player.getUUID()));
                    }
                }
            } finally {
                mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            }
            sources.add(hold((ElectricalLoad) n.cableAt(2, 0, 8)[0], mods.eln.Eln.SVU));
        }

        public void measure(TestContext c) {
            unhold();
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            c.line(String.format("%s: at load %d boxes, pin %s, head %d; now head %d, pin %s, %.0f%% open; %s; said \"%s\"; Jade %s", id(), boxesAtLoad, pinAtLoad,
                headAtLoad, v.head, v.pin, v.opening() * 100, turned, said, jade));
            c.check(id() + ": it loads pinless with its head up, no pin box grown", !pinAtLoad && headAtLoad == 1 && boxesAtLoad == 3, boxesAtLoad + " " + pinAtLoad + " " + headAtLoad);
            c.check(id() + ": Jade says it is on old wiring", jade.contains("old wiring"), jade);
            switch (how) {
                case "kept", "kept_rules" -> c.check(id() + ": the floor cable under it drives it (the old rule), still pinless",
                    !v.pin && v.head == 1 && v.opening() > 0.95, v.pin + " " + v.head + " " + v.opening());
                case "start_cancelled" -> c.check(id() + ": a route started at it and cancelled or lapsed leaves it pinless, driven by the floor cable",
                    !pinMidway && !v.pin && v.opening() > 0.95, pinMidway + " " + v.pin + " " + v.opening());
                case "wrenched" -> c.check(id() + ": turned, it has its pin, says so, and the floor cable drives it no more",
                    v.pin && v.head != 1 && v.opening() < 0.05 && said.equals("true|" + REWIRED), v.head + " " + v.pin + " " + v.opening() + " " + said);
                case "in_place" -> c.check(id() + ": no other way free, the wrench gives it its pin where it is, and says so",
                    v.pin && v.head == 1 && v.opening() < 0.05 && said.equals("true|" + REWIRED), v.head + " " + v.pin + " " + v.opening() + " " + said);
                default -> c.check(id() + ": pinless until the route laid; then wired from its pin to the floor cable, which drives it again; the player told",
                    !pinMidway && v.pin && v.opening() > 0.95 && REWIRED.equals(said), pinMidway + " " + v.head + " " + v.pin + " " + v.opening() + " " + said);
            }
        }
    }

    /**
     * The wrench on a fitting (Baughn 2026-11-29, Q9): a control valve's head turns a quarter turn about the pipe, its pin
     * with it; one way blocked (a second pipe beside the first) is skipped; refused while a cable is joined at its pin, in
     * the devices' words; a handwheel valve turns too (no pin); an old pinless sensor turns and gets its pin. Clicked as
     * the server runs a right-click (TestContext.rightClick), the wrench key held, empty-handed.
     */
    static final class WrenchTurn extends Scene {
        final String row;
        SignalFitting f;
        int before, after;
        boolean used, pinBefore;
        String said = "", err = "";

        WrenchTurn(String row) {
            this.row = row;
        }

        public String id() {
            return "wrench_turn_fitting_" + row;
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 1, 3);
            String kind = switch (row) {
                case "handwheel" -> "handwheel";
                case "old_sensor" -> "sensor";
                default -> "control";
            };
            if (row.equals("blocked")) PipeCases.lay(c, p, 0, 0, 8, 4, 16, 8, 4);   // (where its head would go next: north)
            f = fit(c, p, 0, kind, false);
            VoxelNode n = c.voxelByEntity(p);
            if (row.equals("wired")) {
                String e = layToPin(c, p, f, p.getY() * 16L);
                if (e != null) err = "route to the pin: " + e;
            }
            before = f.head();
            pinBefore = f.pinned();
            String r = wrenchClick(c, p, f);
            used = r.startsWith("true|");
            said = r.substring(r.indexOf('|') + 1);
            after = f.head();
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.line(id() + ": head " + before + " -> " + after + ", pin " + pinBefore + " -> " + f.pinned() + (said.isEmpty() ? "" : ", says " + said));
            c.check(id() + ": the wrench click is used", used, "");
            int[] ring = SignalFitting.round(0);
            int at = 0;
            for (int k = 0; k < 4; k++) if (ring[k] == before) at = k;
            switch (row) {
                case "control" -> c.check(id() + ": a quarter turn about the pipe, the pin with it", after == ring[(at + 1) % 4] && f.pinned() && f.pin()[0][2] != 8,
                    after + " " + java.util.Arrays.deepToString(f.pin()));
                case "blocked" -> c.check(id() + ": the blocked way (north) skipped", before == 0 && after == ring[(at + 2) % 4], before + " -> " + after);
                case "wired" -> c.check(id() + ": refused while a cable is joined at its pin", after == before
                    && said.equals(mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins")), after + " " + said);
                case "handwheel" -> c.check(id() + ": a handwheel turns, no pin", after == ring[(at + 1) % 4] && f.pin() == null && ((VoxelPart) f).boxes().size() == 3,
                    after + " " + ((VoxelPart) f).boxes().size());
                default -> c.check(id() + ": an old sensor turns and gets its pin, and says so", !pinBefore && after != before && f.pinned() && said.equals(REWIRED),
                    before + " -> " + after + " " + f.pinned() + " " + said);
            }
        }
    }
    /**
     * Tags as the code before the pins wrote them, built key by key (not a new tag stripped): an iron control valve at the
     * block's middle on a pipe along x, and a pressure sensor on it with its dial up. Each loads pinless with the boxes it
     * had then (literal), and writes back byte for byte the same tag.
     */
    static final class OldFormatTags extends Scene {
        public String id() {
            return "fitting_pin_old_format_tags";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext c) {
        }

        static String boxes(VoxelPart p) {
            StringBuilder b = new StringBuilder();
            for (int[] x : p.boxes()) b.append(java.util.Arrays.toString(x));
            return b.toString();
        }

        public void measure(TestContext c) {
            var valve = new net.minecraft.nbt.CompoundTag();
            valve.putString("kind", ValvePart.KIND);
            valve.putIntArray("at", new int[]{8, 8, 8, 0, 2});
            valve.putBoolean("g", true);
            valve.putBoolean("open", true);
            valve.putInt("mode", ValvePart.CONTROL);
            valve.putFloat("valveSignalUc", 0f);
            var sensor = new net.minecraft.nbt.CompoundTag();
            sensor.putString("kind", PipeSensorPart.KIND);
            sensor.putIntArray("at", new int[]{8, 8, 8, 1, 2, PipeSensorPart.PRESSURE});
            sensor.putBoolean("g", true);
            sensor.putDouble("scale", 25);
            sensor.putBoolean("sensorOutProcesshighImpedance", false);
            sensor.putDouble("sensorOutProcessU", 0);
            String[][] want = {{"[6, 6, 6, 10, 10, 10][7, 10, 7, 9, 12, 9][6, 12, 6, 10, 13, 10]"}, {"[6, 9, 6, 10, 12, 10]"}};
            int k = 0;
            for (var tag : List.of(valve, sensor)) {
                VoxelPart p = VoxelPart.load(tag.copy());
                var back = new net.minecraft.nbt.CompoundTag();
                back.putString("kind", p.kind());
                p.write(back);
                boolean pinless = p instanceof SignalFitting f && !f.pinned() && f.pin() == null;
                c.check(id() + ": an old " + p.kind() + " loads pinless with its old boxes", pinless && boxes(p).equals(want[k][0]), pinless + " " + boxes(p));
                c.check(id() + ": an old " + p.kind() + " writes back the same tag", back.equals(tag), tag + " -> " + back);
                k++;
            }
        }
    }

    /**
     * A large pipe's fitting with its pin's tip on the block's face, in a block with no cables, over a voxel block that
     * already holds the cable reaching the pin's contact (laid first). Fitted (a control valve, or a pipe sensor given its
     * pin), it is joined to that cable at once: the cable at 3 V drives the valve, the sensor drives the cable; the wrench
     * won't turn it. Broken: the cable below is free again, no joint or link to the block above, and a broken sensor no
     * longer drives it.
     */
    static final class AcrossNeighbour extends Scene {
        final String kind;
        final boolean broken;
        SignalFitting f;
        VoxelNode below;
        ElectricalLoad cable;
        String err = "", refusal = "";

        AcrossNeighbour(String kind, boolean broken) {
            this.kind = kind;
            this.broken = broken;
        }

        public String id() {
            return "fitting_pin_across_a_face_" + kind + (broken ? "_broken" : "");
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 2, 3), b = p.below();
            long tip = p.getY() * 16L;   // (a large fitting at the middle, head down: its tip on the block's floor)
            String e = CablePlacer.routeAndLayForTests(c.level(), SIGNAL, new CableRouter.End(b.getX() * 16L, b.getY() * 16L, b.getZ() * 16L + 8, 0, -1),
                new CableRouter.End(p.getX() * 16L + 8, tip, p.getZ() * 16L + 8, -1, 1, true));
            if (e != null) {
                err = "cable below: " + e;
                return;
            }
            below = c.voxelByEntity(b);
            f = fit(c, p, 2, kind, true);
            VoxelNode n = c.voxelByEntity(p);
            if (f.head() != 0 || !SignalFitting.across(f.pin())) {
                err = "head " + f.head() + ", not on the face";
                return;
            }
            cable = atPin(n, f);
            refusal = wrenchClick(c, p, f);
            if (broken) n.removePart(n.parts.indexOf((VoxelPart) f), false);
            else if (f instanceof ValvePart && cable != null) sources.add(hold(cable, U));
        }

        public void measure(TestContext c) {
            double fu = f == null || broken ? 0 : load(f).getU(), cu = cable == null ? 0 : cable.getU();
            unhold();
            c.check(id() + ": built", err.isEmpty() && cable != null, err + " cable " + cable);
            if (!err.isEmpty() || cable == null) return;
            c.line(String.format("%s: fitting %.2f V, cable below %.2f V, wrench said %s", id(), fu, cu, refusal));
            c.check(id() + ": the wrench won't turn it (a cable at its pin, in the next block)", refusal.equals("true|" + mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins")), refusal);
            if (!broken) {
                if (f instanceof ValvePart) c.check(id() + ": the cable below drives it", Math.abs(fu - U) < 0.05, String.format("%.2f V", fu));
                else c.check(id() + ": it drives the cable below", fu > 0.05 && Math.abs(cu - fu) < 0.02, String.format("%.2f / %.2f V", fu, cu));
                return;
            }
            boolean joint = false;
            for (VoxelPart q : below.parts)
                if (q instanceof CablePart cp) for (int[] j : cp.joints) joint |= j[0] % 256 == mods.eln.node.voxel.CableLinks.TERM_FITTING;
            c.check(id() + ": broken, no fitting joint is left on the cable below", !joint, "");
            c.check(id() + ": broken, nothing drives the cable below", Math.abs(cu) < 0.01, String.format("%.3f V", cu));
        }
    }
}
