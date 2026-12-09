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
            for (String kind : new String[]{"control", "pressure", "sensor", "new_sensor"})
                for (int up = 0; up <= 1; up++) cases.add(new KitToPin(tier, kind, up));
        cases.add(new OutOfReach());
        for (String row : new String[]{"pillar_west", "open", "pillars_both_sides", "wall_west", "far_from_pillar", "low_pillars", "low_pillars_far"})
            cases.add(new ByAPillar(row));
        for (String row : new String[]{"from_the_floor", "from_the_cable_under_it", "to_the_cable_under_it", "rewired_block_set_to_air", "rewired_block_broken"})
            cases.add(new OverAnOldCable(row));
        for (String kind : new String[]{"control", "pressure", "sensor"})
            for (String from : new String[]{"floor", "cable"}) cases.add(new KitWithEye(kind, from));
        for (String how : new String[]{"kept", "kept_rules", "start_cancelled", "wrenched", "in_place", "wired"}) cases.add(new OldValve(how));
        cases.add(new OldFormatTags());
        for (String row : new String[]{"sensor_beside_a_new_sensor", "valve_beside_a_device_pin", "no_pins_nearer_cable", "route_to_a_valve_beside_it",
            "branch_trimmed", "device_cut_in"}) cases.add(new OldWiringKept(row));
        for (String row : new String[]{"floor_end", "floor_cable_extended", "not_aimed", "two_in_one_block"}) cases.add(new OldEnds(row));
        cases.add(new BrokenWhole());
        for (String kind : new String[]{"control", "sensor"})
            for (boolean broken : new boolean[]{false, true}) cases.add(new AcrossNeighbour(kind, broken));
        for (String row : new String[]{"control", "blocked", "wired", "handwheel", "old_sensor", "sensor_open", "sensor_blocked", "sensor_wired",
            "sensor_saved", "sensor_temperature"}) cases.add(new WrenchTurn(row));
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
            case "new_sensor" -> n.addSensorAimed(null, Vec3.atLowerCornerOf(p).add(0.5, 0.5, 0.5), PipeSensorPart.PRESSURE);   // (as the item fits one, step 2)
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
        // (saved before the pins, so before stored links too: no joints, no "lk")
        return savedWithout(c, p, true, ValvePart.KIND, "pin", "head");
    }

    /** The voxel block at p saved and loaded again (Reload) from its tag with keys taken out of every part of kind, as a
     *  version before those keys wrote it; noLinks: its stored links too (no "lk", no joints "j"). The loaded node. */
    static VoxelNode savedWithout(TestContext c, BlockPos p, boolean noLinks, String kind, String... keys) {
        try {
            Reload.node(c.level(), p, t -> {
                if (noLinks) t.remove("lk");
                for (String k : t.keySet())
                    if (t.get(k) instanceof net.minecraft.nbt.CompoundTag part) {
                        if (noLinks) part.remove("j");
                        if (kind.equals(part.getStringOr("kind", ""))) for (String key : keys) part.remove(key);
                    }
                return t;
            });
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("reload: " + e);
        }
        return c.voxelByEntity(p);
    }

    /** As a save from before 2026-12-02 holds it: old pinless fitting f wired to the floor cable along z in block n (the
     *  old rule's stored joint). No rule wires an old fitting any more; a link it has stays. */
    static void wireOld(VoxelNode n, mods.eln.node.voxel.SignalFitting f, int z) {
        for (VoxelPart q : n.parts)
            if (q instanceof CablePart cp && !cp.isKnuckle() && cp.points[2] == z && cp.points[cp.points.length - 1] == z) {
                n.wireOldFittingForTests(f, cp);
                return;
            }
        throw new IllegalStateException("no cable along z " + z);
    }

    /** The voxel block at p saved and loaded again as a world load does (Reload); the loaded node. */
    static VoxelNode reload(TestContext c, BlockPos p) {
        try {
            Reload.node(c.level(), p);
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
    static final String REWIRED = CablePlacer.REWIRED;

    /** A right-click on a fitting's head holding the wrench key, empty-handed, as the server runs it (TestContext.rightClick:
     *  the block's use); what the action bar then says ("" for nothing), and whether the click was used, as "used|said". */
    static String wrenchClick(TestContext c, BlockPos p, SignalFitting f) {
        double[] h = headMiddle(f);
        return wrenchClick(c, p, Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16));
    }

    /** ... at hit (world). */
    static String wrenchClick(TestContext c, BlockPos p, Vec3 hit) {
        var lp = c.listener();
        mods.eln.server.PlayerKeys.set(lp, mods.eln.server.PlayerKeys.WRENCH, true);
        try {
            var r = c.rightClick(lp, p, net.minecraft.core.Direction.UP, hit);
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
        String err = "", preview, laid = "", refusal, refusal2, afterLay;
        int headWired;
        boolean flipAfterSecond;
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
                // (and the preview at once, still aimed there with no route now, as KitPreview.tick does next tick)
                player.snapTo(hit.x, hit.y + 0.5, hit.z, 0, 90);
                try {
                    afterLay = mods.eln.node.voxel.KitPreview.previewForTests(player, supply, p, upFace, hit);
                } finally {
                    player.snapTo(x, y, z, 0, 0);
                }
            } finally {
                mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            }
            if (f.pin() == null) {
                err = "no pin after the kit's click";
                return;
            }
            cable = atPin(n, f);
            headWired = f.head();
            refusal = n.wrenchTurn(n.parts.indexOf((VoxelPart) f));
            if (f instanceof PipeSensorPart ps) {   // (reversed by the first click: the second would turn it, and the cable holds it)
                refusal2 = n.wrenchTurn(n.parts.indexOf((VoxelPart) f));
                flipAfterSecond = ps.flip;
            }
            for (VoxelPart q : n.parts)
                if (q instanceof CablePart cp) laid += java.util.Arrays.toString(cp.points) + " ";
            if (cable != null && f instanceof ValvePart) sources.add(hold(cable, U));
        }

        public void measure(TestContext c) {
            double fu = err.isEmpty() ? load(f).getU() : 0, cu = cable == null ? 0 : cable.getU();
            unhold();
            c.line(id() + ": aimed there right after the lay, the preview says \"" + afterLay + "\"");
            // (todo #665: it said "Not a place for a cable" after the lay's "Laid")
            c.check(id() + ": aimed there right after the lay, the preview says no refusal", afterLay == null, String.valueOf(afterLay));
            c.line(String.format("%s: preview \"%s\"; head %d, pin %s; pieces in its block: %s; fitting %.2f V, cable %.2f V", id(), preview, f.head(),
                f.pin() == null ? "none" : java.util.Arrays.toString(f.pin()[0]), laid, fu, cu));
            c.check(id() + ": the preview aimed at it says the click connects", preview != null && preview.endsWith(" — connects"), preview);
            c.check(id() + ": started and finished", started && finished && err.isEmpty(), started + " " + finished + " " + err);
            if (kind.equals("sensor")) c.check(id() + ": the preview leaves the old sensor pinless (the laid route gives it its pin)", !pinnedAfterPreview, "");
            c.check(id() + ": a cable takes its pin", cable != null, laid);
            if (f instanceof PipeSensorPart ps)   // (a sensor is reversed instead, its pin where it was: PipeSensorPart.flip)
                c.check(id() + ": the wrench won't turn it now (a cable at its pin): reversed, then back unturned, saying why",
                    refusal == null && mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins").equals(refusal2) && !flipAfterSecond && !ps.flip && f.head() == headWired,
                    refusal + " / " + refusal2 + " " + flipAfterSecond + " " + f.head() + " (was " + headWired + ")");
            else c.check(id() + ": the wrench won't turn it now (a cable at its pin)", mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins").equals(refusal), refusal);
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
     * nothing); kept_rules (the same with the links found by the rules, [cables] linksFrozen off); start_cancelled (a kit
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
                        boolean was = VoxelNode.linksFrozen;
                        VoxelNode.linksFrozen = false;
                        try {
                            n.reconnect();
                        } finally {
                            VoxelNode.linksFrozen = was;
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
            c.check(id() + ": Jade says it is an old fitting to replace or give a pin", jade.contains("old fitting"), jade);
            BlockPos p = c.at(4, 1, 3);
            String listed = String.join("; ", mods.eln.gametest.LabCommands.oldFittingLines(c.level(), p, 1));
            String here = p.getX() + " " + p.getY() + " " + p.getZ() + ":";
            c.check(id() + ": /elnlab oldfittings lists it while pinless, not once it has its pin", listed.contains(here) == !v.pin, listed);
            switch (how) {
                case "kept", "kept_rules" -> c.check(id() + ": a floor cable laid under it doesn't drive it (no rule wires an old fitting: Baughn 2026-12-02), still pinless",
                    !v.pin && v.head == 1 && v.opening() < 0.05, v.pin + " " + v.head + " " + v.opening());
                case "start_cancelled" -> c.check(id() + ": a route started at it and cancelled or lapsed leaves it pinless and unwired",
                    !pinMidway && !v.pin && v.opening() < 0.05, pinMidway + " " + v.pin + " " + v.opening());
                case "wrenched" -> c.check(id() + ": turned, it has its pin (its note cleared), says so, and the floor cable drives it no more",
                    v.pin && v.wire == -1 && v.head != 1 && v.opening() < 0.05 && said.equals("true|" + REWIRED), v.head + " " + v.pin + " " + v.wire + " " + v.opening() + " " + said);
                case "in_place" -> c.check(id() + ": no other way free, the wrench gives it its pin where it is, and says so",
                    v.pin && v.head == 1 && v.opening() < 0.05 && said.equals("true|" + REWIRED), v.head + " " + v.pin + " " + v.opening() + " " + said);
                default -> c.check(id() + ": pinless until the route laid; then wired from its pin (its note cleared) to the floor cable, which drives it again; told",
                    !pinMidway && v.pin && v.wire == -1 && v.opening() > 0.95 && REWIRED.equals(said), pinMidway + " " + v.head + " " + v.pin + " " + v.wire + " " + v.opening() + " " + said);
            }
        }
    }

    /**
     * The wrench on a fitting (Baughn 2026-11-29, Q9): a control valve's head turns a quarter turn about the pipe, its pin
     * with it; one way blocked (a second pipe beside the first) is skipped; refused while a cable is joined at its pin, in
     * the devices' words; a handwheel valve turns too (no pin); an old pinless sensor turns and gets its pin. A pressure
     * sensor with its pin (Baughn 2026-12-09: "there's actually six"): each way it fits, then reversed (PipeSensorPart.flip),
     * so 8 on an open pipe and 6 with one way blocked, round to where it began; wired, the wrench reverses it and back,
     * unturned, and it still drives its pin's cable; reversed, it is saved and loaded so, and a tag without "flip" loads
     * unreversed; a temperature sensor (round: reversing shows nothing) only turns. Clicked as the server runs a
     * right-click (TestContext.rightClick), the wrench key held, empty-handed.
     */
    static final class WrenchTurn extends Scene {
        final String row;
        SignalFitting f;
        int before, after;
        boolean used, pinBefore;
        String said = "", err = "";
        /** The sensor rows: its way after each click ("1" up, "1r" up reversed), from where it began. */
        final List<String> ways = new ArrayList<>();
        boolean allUsed = true, flipLoaded, flipOldTag;
        ElectricalLoad pinCable;

        WrenchTurn(String row) {
            this.row = row;
        }

        public String id() {
            return "wrench_turn_fitting_" + row;
        }

        static String way(SignalFitting f) {
            return f.head() + (f instanceof PipeSensorPart s && s.flip ? "r" : "");
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 1, 3);
            String kind = switch (row) {
                case "handwheel" -> "handwheel";
                case "old_sensor" -> "sensor";
                default -> row.startsWith("sensor_") ? "new_sensor" : "control";
            };
            if (row.equals("blocked") || row.equals("sensor_blocked")) PipeCases.lay(c, p, 0, 0, 8, 4, 16, 8, 4);   // (where its head would go next: north)
            f = fit(c, p, 0, kind, false);
            VoxelNode n = c.voxelByEntity(p);
            if (row.startsWith("sensor_")) {
                buildSensor(c, p, n);
                return;
            }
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

        /** The sensor rows: a pressure sensor (temperature for sensor_temperature) fitted with its pin, head down. */
        void buildSensor(TestContext c, BlockPos p, VoxelNode n) {
            PipeSensorPart s = (PipeSensorPart) f;
            if (row.equals("sensor_temperature")) {
                n.removePart(n.parts.indexOf(s), false);
                String e = n.addSensorAimed(null, Vec3.atLowerCornerOf(p).add(0.5, 0.5, 0.5), PipeSensorPart.TEMPERATURE);
                if (e != null) {
                    err = "temperature sensor: " + e;
                    return;
                }
                f = s = (PipeSensorPart) fitting(n);
            }
            before = s.head();
            ways.add(way(s));
            int clicks = switch (row) {
                case "sensor_wired" -> 3;
                case "sensor_saved" -> 1;
                default -> 8;
            };
            if (row.equals("sensor_wired")) {
                s.scale = 2;   // (the pipe's air at about 1 bar: half scale, 2.5 V)
                String e = layToPin(c, p, f, p.getY() * 16L);
                if (e != null) {
                    err = "route to the pin: " + e;
                    return;
                }
            }
            for (int k = 0; k < clicks; k++) {
                String r = wrenchClick(c, p, f);
                allUsed &= r.startsWith("true|");
                said += r.substring(r.indexOf('|') + 1);
                ways.add(way(f));
            }
            if (row.equals("sensor_wired")) pinCable = atPin(n, f);
            if (row.equals("sensor_saved")) {
                f = fitting(reload(c, p));
                flipLoaded = ((PipeSensorPart) f).flip;
                f = fitting(savedWithout(c, p, false, PipeSensorPart.KIND, "flip"));
                flipOldTag = ((PipeSensorPart) f).flip;
            }
            after = f.head();
        }

        void measureSensor(TestContext c) {
            c.line(id() + ": ways " + ways + (said.isEmpty() ? "" : ", says " + said));
            String held = mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins");
            c.check(id() + ": every wrench click is used, nothing said" + (row.equals("sensor_wired") ? " but why it didn't turn, once" : ""),
                allUsed && said.equals(row.equals("sensor_wired") ? held : ""), allUsed + " " + said);
            c.check(id() + ": fitted head down, as it was", ways.get(0).equals("0"), ways.get(0));
            switch (row) {
                case "sensor_open", "sensor_blocked" -> {
                    int n = row.equals("sensor_open") ? 8 : 6;
                    List<String> want = row.equals("sensor_open") ? List.of("0", "0r", "2", "2r", "1", "1r", "3", "3r")
                        : List.of("0", "0r", "1", "1r", "3", "3r");
                    c.check(id() + ": each way it fits, then reversed (" + n + "), round to where it began", ways.subList(0, n).equals(want)
                        && ways.get(n).equals("0"), ways.toString());
                }
                case "sensor_wired" -> {
                    c.check(id() + ": wired, the wrench reverses it and back (saying it can't turn), unturned", ways.equals(List.of("0", "0r", "0", "0r")), ways.toString());
                    double fu = load(f).getU(), pu = pinCable == null ? 0 : pinCable.getU();
                    c.check(id() + ": reversed, it still drives its pin's cable", fu > 0.5 && Math.abs(pu - fu) < 0.02, String.format("%.2f / %.2f V", fu, pu));
                }
                case "sensor_saved" -> {
                    c.check(id() + ": reversed, saved and loaded reversed, head as it was", flipLoaded && after == before && ways.get(1).equals("0r"), flipLoaded + " " + after);
                    c.check(id() + ": a tag without \"flip\" loads unreversed", !flipOldTag, "" + flipOldTag);
                }
                default -> c.check(id() + ": a temperature sensor only turns (reversing a round head shows nothing)",
                    ways.subList(0, 5).equals(List.of("0", "2", "1", "3", "0")), ways.toString());
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            if (row.startsWith("sensor_")) {
                measureSensor(c);
                return;
            }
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
     * won't turn it (a sensor it reverses, and it goes on driving the cable). Broken: the cable below is free again, no joint or link to the block above, and a broken sensor no
     * longer drives it.
     */
    static final class AcrossNeighbour extends Scene {
        final String kind;
        final boolean broken;
        SignalFitting f;
        VoxelNode below;
        ElectricalLoad cable;
        String err = "", refusal = "", refusal2 = "";
        boolean flipAfterFirst;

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
            if (f instanceof PipeSensorPart ps) {   // (reversed by the first click: the second would turn it, and the cable below holds it)
                flipAfterFirst = ps.flip;
                refusal2 = wrenchClick(c, p, f);
            }
            if (broken) n.removePart(n.parts.indexOf((VoxelPart) f), false);
            else if (f instanceof ValvePart && cable != null) sources.add(hold(cable, U));
        }

        public void measure(TestContext c) {
            double fu = f == null || broken ? 0 : load(f).getU(), cu = cable == null ? 0 : cable.getU();
            unhold();
            c.check(id() + ": built", err.isEmpty() && cable != null, err + " cable " + cable);
            if (!err.isEmpty() || cable == null) return;
            c.line(String.format("%s: fitting %.2f V, cable below %.2f V, wrench said %s", id(), fu, cu, refusal));
            if (f instanceof PipeSensorPart ps)   // (a sensor is reversed instead, its pin where it was: PipeSensorPart.flip)
                c.check(id() + ": the wrench won't turn it (a cable at its pin, in the next block): reversed, then back unturned, saying why",
                    refusal.equals("true|") && flipAfterFirst && refusal2.equals("true|" + mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins")) && !ps.flip && f.head() == 0,
                    refusal + " / " + refusal2 + " " + flipAfterFirst + " " + ps.flip + " " + f.head());
            else c.check(id() + ": the wrench won't turn it (a cable at its pin, in the next block)", refusal.equals("true|" + mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins")), refusal);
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
    /**
     * Which old fitting a laid route gives its pin (CableRouter.End.fit: the one a kit's end was aimed at, nothing else).
     * Rows: floor_end (an old large-pipe valve with no room for a pin in any way, pipes and cables round it: the kit ends
     * on the floor under it,
     * which is its downward pin's tip, and that route lays, the valve still pinless); floor_cable_extended (an old-rule
     * floor cable ending under an old large-pipe valve, at its downward tip: a route from that end lays, the valve
     * pinless); not_aimed (a route laid to an old valve's would-be pin by an end that names no fitting: the valve left
     * alone); two_in_one_block (an old valve and an old sensor on one pipe, a kit route from the valve's head to the
     * sensor's: both get their pins, checked together before laying, and the sensor drives the valve).
     */
    static final class OldEnds extends Scene {
        final String row;
        String err = "", laid = "", said = "";
        ValvePart v;
        PipeSensorPart sensor;

        OldEnds(String row) {
            this.row = row;
        }

        public String id() {
            return "fitting_pin_old_" + row;
        }

        static double[] mid(int[] b) {
            return new double[]{(b[0] + b[3]) / 2.0, (b[1] + b[4]) / 2.0, (b[2] + b[5]) / 2.0};
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 1, 3), west = c.at(2, 0, 3), east = c.at(6, 0, 3);
            var player = c.player();
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.clearNoteForTests(player.getUUID());
            var supply = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(SIGNAL, 16 * 16));
            var up = net.minecraft.core.Direction.UP;
            try {
                switch (row) {
                    case "floor_end" -> {
                        // (a large valve, its head up; then pipes where its head would go north or south)
                        fit(c, p, 2, "control", false);
                        VoxelNode n = oldSave(c, p);
                        v = (ValvePart) fitting(n);
                        for (int[] q : new int[][]{{0, 8, 2, 16, 8, 2}, {0, 8, 14, 16, 8, 14}}) PipeCases.lay(c, p, 0, q);
                        // (a cable along the ceiling over it, where its pin would stand up, and a (tall) copper thermal cable on the
                        // floor beside the spot under it, where its head would go down; the floor under it stays free)
                        String e = PipeKitItem.place(c.level(), p, new CablePart(SIGNAL, 1, new int[]{0, 16, 8, 16, 16, 8}), null);
                        if (e == null) e = PipeKitItem.place(c.level(), p, new CablePart(CablePart.tierOf("Copper Thermal Cable"), 0, new int[]{0, 0, 10, 16, 0, 10}), null);
                        if (e != null) err = "cables: " + e;
                        double[] h = headMiddle(v);
                        Vec3 head = Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16);
                        boolean a = c.kitClick(player, supply, west, up, Vec3.atLowerCornerOf(west).add(0.5, 1, 0.5), false);
                        boolean b = c.kitClick(player, supply, p, up, head, false);   // (a waypoint on the floor under it)
                        boolean d = c.kitClick(player, supply, p, up, head, false);   // (again: the route ends there)
                        laid = "clicks " + a + " " + b + " " + d + "; note " + mods.eln.node.voxel.KitPreview.lastNoteForTests(player.getUUID());
                    }
                    case "floor_cable_extended" -> {
                        fit(c, p, 2, "control", false);
                        VoxelNode n = oldSave(c, p);
                        v = (ValvePart) fitting(n);
                        String e = PipeKitItem.place(c.level(), p, new CablePart(SIGNAL, 0, new int[]{0, 0, 8, 8, 0, 8}), null);
                        if (e != null) err = "floor cable: " + e;
                        boolean a = c.kitClick(player, supply, p, up, Vec3.atLowerCornerOf(p).add(7.5 / 16, 1 / 16.0, 0.5), false);
                        boolean b = c.kitClick(player, supply, east, up, Vec3.atLowerCornerOf(east).add(0.5, 1, 0.5), false);
                        boolean d = c.kitClick(player, supply, east, up, Vec3.atLowerCornerOf(east).add(0.5, 1, 0.5), false);
                        laid = "clicks " + a + " " + b + " " + d + "; note " + mods.eln.node.voxel.KitPreview.lastNoteForTests(player.getUUID());
                    }
                    case "not_aimed" -> {
                        fit(c, p, 0, "control", false);
                        VoxelNode n = oldSave(c, p);
                        v = (ValvePart) fitting(n);
                        int[] tip = v.pinToward(0)[0];   // (its way down: where its pin would be)
                        String e = CablePlacer.routeAndLayForTests(c.level(), SIGNAL, new CableRouter.End(p.getX() * 16L, p.getY() * 16L, p.getZ() * 16L + 8, 0, -1),
                            new CableRouter.End(p.getX() * 16L + tip[0], p.getY() * 16L + tip[1], p.getZ() * 16L + tip[2], -1, 1, true));
                        laid = e == null ? "laid" : e;
                    }
                    default -> {
                        fit(c, p, 0, "control", false);
                        VoxelNode n = oldSave(c, p);
                        v = (ValvePart) fitting(n);
                        String e = n.addSensorNearForTests(4 / 16.0, 0.5, 0.5, PipeSensorPart.PRESSURE);
                        if (e != null) {
                            err = "sensor: " + e;
                            return;
                        }
                        sensor = (PipeSensorPart) n.parts.stream().filter(q -> q instanceof PipeSensorPart).findFirst().orElseThrow();
                        double[] h = headMiddle(v), s = mid(sensor.boxes().get(0));
                        boolean a = c.kitClick(player, supply, p, up, Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16), false);
                        boolean b = c.kitClick(player, supply, p, up, Vec3.atLowerCornerOf(p).add(s[0] / 16, s[1] / 16, s[2] / 16), false);
                        laid = "clicks " + a + " " + b;
                        said = String.valueOf(mods.eln.node.voxel.KitPreview.lastNoteForTests(player.getUUID()));
                    }
                }
            } finally {
                mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            }
        }

        /** The signal cable pieces on the floor of the fitting's block. */
        int cablePieces(TestContext c) {
            int n = 0;
            for (VoxelPart q : c.voxelByEntity(c.at(4, 1, 3)).parts) if (q instanceof CablePart cp && cp.tier == SIGNAL && cp.face == 0) n++;
            return n;
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            int pieces = cablePieces(c);
            c.line(id() + ": " + laid + "; valve head " + v.head + " pin " + v.pin + (sensor == null ? "" : "; sensor head " + sensor.outlet + " pin " + sensor.pin
                + String.format(", sensor %.2f V, valve %.2f V", sensor.out.getU(), v.signal.getU())) + "; " + pieces + " cable piece(s) in its block; note " + said);
            switch (row) {
                case "floor_end" -> c.check(id() + ": the route to the floor under it lays; it stays pinless", pieces > 0 && !v.pin && v.head == 1, laid);
                case "floor_cable_extended" -> c.check(id() + ": the old floor cable is extended; the valve stays pinless", pieces > 1 && !v.pin && v.head == 1, laid);
                case "not_aimed" -> c.check(id() + ": laid, the valve left alone (no end named it)", "laid".equals(laid) && !v.pin && v.head == 1, laid);
                default -> c.check(id() + ": both get their pins, the player told, and the sensor drives the valve through the route",
                    v.pin && sensor.pin && REWIRED.equals(said) && sensor.out.getU() > 0.05 && Math.abs(v.signal.getU() - sensor.out.getU()) < 0.02,
                    laid + " " + v.pin + " " + sensor.pin + " " + said);
            }
        }
    }

    /**
     * A voxel block with a control valve wired at its pin and a pipe sensor, broken whole (the block destroyed): the
     * valve's signal input, the sensor's output and its process leave the simulation (they stayed there: the parts were
     * cleared before the disconnect, which takes only the parts still in the block).
     */
    static final class BrokenWhole extends Scene {
        final List<Object> objects = new ArrayList<>();
        boolean before, after;
        String err = "";

        public String id() {
            return "fitting_pin_block_broken_whole";
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 1, 3);
            SignalFitting f = fit(c, p, 0, "control", false);
            VoxelNode n = c.voxelByEntity(p);
            String e = layToPin(c, p, f, p.getY() * 16L);
            if (e == null) e = n.addSensorNearForTests(12 / 16.0, 0.5, 0.5, PipeSensorPart.TEMPERATURE);
            if (e != null) {
                err = e;
                return;
            }
            PipeSensorPart s = (PipeSensorPart) n.parts.stream().filter(q -> q instanceof PipeSensorPart).findFirst().orElseThrow();
            n.reconnect();
            objects.addAll(List.of(((ValvePart) f).signal, s.out, s.outProcess));
            var live = RouteLeakCases.LayBreakRelay.reachable();
            before = objects.stream().allMatch(live::contains);
            c.level().destroyBlock(p, false);
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            var live = RouteLeakCases.LayBreakRelay.reachable();
            after = objects.stream().noneMatch(live::contains);
            c.check(id() + ": in the simulation before (the census sees them)", before, "");
            c.check(id() + ": gone from it after the block is broken", after, "");
        }
    }
    /**
     * A cable kit to a fitting's pin as a real player clicks: each click with the eye it was traced from (RoutePlacer.use
     * with an eye, the pick by the line of sight), the fitting on an iron pipe in the block above the floor-level block,
     * its pin under its head. Rows: a control valve, a pressure valve (the pin under its dome) and an old pipe sensor;
     * the route started on the bare floor north of it, or on a signal cable there. The finishing click, seen from the
     * north and a little above at the head, lays the route to the pin and the fitting is joined to it.
     */
    static final class KitWithEye extends Scene {
        final String kind, from;
        SignalFitting f;
        String err = "", what = "", note = "";
        ElectricalLoad cable;

        KitWithEye(String kind, String from) {
            this.kind = kind;
            this.from = from;
        }

        public String id() {
            return "fitting_pin_kit_with_eye_" + kind + "_from_" + from;
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 2, 3), north = c.at(4, 0, 1);
            f = fit(c, p, 0, kind, false);
            VoxelNode n = c.voxelByEntity(p);
            var player = c.player();
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.clearNoteForTests(player.getUUID());
            var supply = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(SIGNAL, 16 * 16));
            var up = net.minecraft.core.Direction.UP;
            var level = c.level();
            BlockPos startBlock = north.above();
            Vec3 startHit = Vec3.atLowerCornerOf(north).add(0.5, 1, 0.5);
            if (from.equals("cable")) {
                String e = PipeKitItem.place(level, startBlock, new CablePart(SIGNAL, 0, new int[]{0, 0, 8, 16, 0, 8}), null);
                if (e != null) {
                    err = "start cable: " + e;
                    return;
                }
                startHit = Vec3.atLowerCornerOf(startBlock).add(0.5, 0.5 / 16, 0.5);
            }
            double[] h = headMiddle(f);
            Vec3 at = Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16);
            Vec3 eye = at.add(0.2, 0.6, -2.5);
            var shape = level.getBlockState(p).getShape(level, p);
            var clip = shape.clip(eye, eye.add(at.subtract(eye).normalize().scale(8)), p);
            if (clip == null) {
                err = "the line misses the block";
                return;
            }
            Vec3 startEye = startHit.add(0, 1.6, -1);
            double px = player.getX(), py = player.getY(), pz = player.getZ();
            try {
                // (the player stands where each eye is: a click must be within reach)
                player.snapTo(startEye.x, startEye.y - player.getEyeHeight(), startEye.z, 0, 60);
                boolean a = mods.eln.node.voxel.RoutePlacer.use(player, level, from.equals("cable") ? startBlock : north, up, supply, startHit, startEye, false);
                what = n.nameOf(n.aimed(eye, clip.getLocation()));
                player.snapTo(eye.x, eye.y - player.getEyeHeight(), eye.z, 0, 20);
                boolean b = mods.eln.node.voxel.RoutePlacer.use(player, level, p, clip.getDirection(), supply, clip.getLocation(), eye, false);
                note = "clicks " + a + " " + b + ", note " + mods.eln.node.voxel.KitPreview.lastNoteForTests(player.getUUID());
            } finally {
                mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
                player.snapTo(px, py, pz, 0, 0);
            }
            cable = f.pin() == null ? null : atPin(n, f);
            if (cable != null && f instanceof ValvePart) sources.add(hold(cable, U));
        }

        public void measure(TestContext c) {
            double fu = err.isEmpty() ? load(f).getU() : 0, cu = cable == null ? 0 : cable.getU();
            unhold();
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            c.line(String.format("%s: the line names %s; %s; fitting %.2f V, cable %.2f V", id(), what, note, fu, cu));
            c.check(id() + ": a cable takes its pin", cable != null, note);
            if (cable == null) return;
            if (f instanceof ValvePart) c.check(id() + ": it reads that cable", Math.abs(fu - U) < 0.05, String.format("%.2f V", fu));
            else c.check(id() + ": it drives that cable", fu > 0.05 && Math.abs(cu - fu) < 0.02, String.format("%.2f / %.2f V", fu, cu));
        }
    }
    /**
     * A client test's scene (lab, 2026-11-30): stone pillars two blocks high, an iron pipe a block up starting at the
     * west pillar's east face, a pressure valve in the next block east (its pin's tip 18 voxels over the floor, 8 voxels
     * east of the pillar), and routes to its pin from the floor north and south of it. Rows: the pillar to the west (as
     * reported: "too far or tangled" at 400 001 expansions), none, one each side, a wall, and the valve 3 blocks on (it
     * connected).
     */
    static final class ByAPillar extends Scene {
        final String row;
        final List<String> got = new ArrayList<>();
        String err = "";

        ByAPillar(String row) {
            this.row = row;
        }

        public String id() {
            return "fitting_pin_by_a_pillar_" + row;
        }

        public void build(TestContext c) {
            int x0 = 1, z0 = 3;   // (the west pillar's column; the valve's block is at x0 + 1, or x0 + 4 far from it)
            boolean low = row.startsWith("low_pillars");   // (one block high, the pipe over them: x0 to x0 + 6)
            if (low) {
                c.floor(c.at(x0, 1, z0));
                c.floor(c.at(x0 + 6, 1, z0));
            } else if (!row.equals("open")) for (int y = 1; y <= 2; y++) c.floor(c.at(x0, y, z0));
            if (row.equals("pillars_both_sides")) for (int y = 1; y <= 2; y++) c.floor(c.at(x0 + 2, y, z0));
            if (row.equals("wall_west")) for (int z = 0; z < 7; z++) for (int y = 1; y <= 3; y++) c.floor(c.at(x0, y, z));
            int vx = row.endsWith("far_from_pillar") || row.equals("low_pillars_far") ? x0 + 4 : x0 + 1;
            if (low) PipeCases.lay(c, c.at(x0, 2, z0), 0, 8, 8, 8, 16, 8, 8);
            for (int x = x0 + 1; x <= x0 + 5; x++)
                if (!(row.equals("pillars_both_sides") && x == x0 + 2)) PipeCases.lay(c, c.at(x, 2, z0), 0, 0, 8, 8, 16, 8, 8);
            BlockPos p = c.at(vx, 2, z0);
            String e = c.voxelByEntity(p).addValve(8, 8, 8, ValvePart.PRESSURE);
            if (e != null) {
                err = "valve: " + e;
                return;
            }
            SignalFitting f = fitting(c.voxelByEntity(p));
            int[] tip = f.pin()[0];
            var pin = new CableRouter.End(p.getX() * 16L + tip[0], p.getY() * 16L + tip[1], p.getZ() * 16L + tip[2], -1, f.head() ^ 1, true);
            long floorY = c.at(0, 1, 0).getY() * 16L;
            long[][] starts = {{p.getX() * 16L + 20, floorY, p.getZ() * 16L - 14}, {p.getX() * 16L + 8, floorY, p.getZ() * 16L + 24}};
            String[] names = {"north", "south"};
            for (int k = 0; k < 2; k++) {
                long t0 = System.nanoTime();
                var r = CablePlacer.routeForTests(c.level(), SIGNAL, new CableRouter.End(starts[k][0], starts[k][1], starts[k][2], 0, -1), pin);
                got.add(names[k] + ": " + (r.error == null ? r.length() + " voxels" : r.error) + ", " + mods.eln.node.voxel.Router.lastExpansionsForTests()
                    + " expansions, " + (System.nanoTime() - t0) / 1_000_000 + " ms");
            }
            got.add("head " + f.head() + " tip " + java.util.Arrays.toString(tip));
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            c.line(id() + ": " + got);
            for (int k = 0; k < 2; k++) c.check(id() + ": routes to the pin, " + got.get(k), got.get(k).contains(" voxels,"), got.get(k));
        }
    }
    /**
     * The client test's failing scene as it stood in the lab world (read from its save, 2026-11-30): the pressure valve a
     * block up beside the 2-high pillar, and an older signal cable on the floor right under it, from the north edge to
     * the middle and on east ({8,0,0, 8,0,8, 16,0,8}): the foot of the pin's line. A cable reaches the pin only up that
     * line, from the floor, so routes from the floor north or south couldn't (they searched to 400 001 expansions and said
     * "too far or tangled", then were refused at once). Since pin leads bend (SurfaceRouter.PIN_LEAD; Baughn 2026-12-09,
     * #754), they reach it in a short search. A route started on that
     * cable right under the pin rises from it into the pin, and one from the pin finishes on it. Rewired that way, then
     * the block under the valve removed (set to air, or broken part by part as a player does), a stub of the riser is
     * left on the pin in the valve's block: a click on the valve then ends at the stub's free end, and a route from the
     * floor lays (it searched to its limit, the stub in the pin's line).
     */
    static final class OverAnOldCable extends Scene {
        final String row;
        String result = "", err = "";
        int expansions;
        SignalFitting f;
        ElectricalLoad cable;

        OverAnOldCable(String row) {
            this.row = row;
        }

        public String id() {
            return "fitting_pin_over_an_old_cable_" + row;
        }

        public void build(TestContext c) {
            int x0 = 1, z0 = 3;
            for (int y = 1; y <= 2; y++) c.floor(c.at(x0, y, z0));
            for (int x = x0 + 1; x <= x0 + 5; x++) PipeCases.lay(c, c.at(x, 2, z0), 0, 0, 8, 8, 16, 8, 8);
            BlockPos p = c.at(x0 + 1, 2, z0), under = p.below();
            String e = c.voxelByEntity(p).addValve(8, 8, 8, ValvePart.PRESSURE);
            if (e == null) e = PipeKitItem.place(c.level(), under, new CablePart(SIGNAL, 0, new int[]{8, 0, 0, 8, 0, 8, 16, 0, 8}), null);
            if (e != null) {
                err = e;
                return;
            }
            f = fitting(c.voxelByEntity(p));
            int[] tip = f.pin()[0];
            long floorY = under.getY() * 16L;
            var pinEnd = new CableRouter.End(p.getX() * 16L + tip[0], p.getY() * 16L + tip[1], p.getZ() * 16L + tip[2], -1, f.head() ^ 1, true);
            var pinStart = new CableRouter.End(pinEnd.x(), pinEnd.y(), pinEnd.z(), 2, f.head(), true);
            Vec3 onCable = Vec3.atLowerCornerOf(under).add(0.5, 0.5 / 16, 0.5);   // (the old cable right under the pin)
            switch (row) {
                case "from_the_floor" -> {
                    StringBuilder sb = new StringBuilder();
                    long[][] starts = {{p.getX() * 16L + 20, floorY, p.getZ() * 16L - 14}, {p.getX() * 16L + 8, floorY, p.getZ() * 16L + 24}};
                    for (long[] st : starts) {
                        var r = CablePlacer.routeForTests(c.level(), SIGNAL, new CableRouter.End(st[0], st[1], st[2], 0, -1), pinEnd);
                        sb.append(r.error).append(" (").append(mods.eln.node.voxel.Router.lastExpansionsForTests()).append(" expansions); ");
                        expansions = Math.max(expansions, mods.eln.node.voxel.Router.lastExpansionsForTests());
                    }
                    result = sb.toString();
                }
                case "from_the_cable_under_it" -> {
                    long[][] join = new long[1][];
                    var a = CablePlacer.endAtForTests(c.level(), under, net.minecraft.core.Direction.UP, onCable, true, join, SIGNAL);
                    result = a == null || join[0] == null ? "no join on the cable: " + a
                        : String.valueOf(CablePlacer.routeAndLayJoinedForTests(c.level(), SIGNAL, a, join[0], pinEnd, null));
                }
                case "rewired_block_set_to_air", "rewired_block_broken" -> {
                    // (wired from the old cable under it, as the lab did; then the block under the valve goes, the old
                    // floor piece and the riser's lower part with it, the rest of the old run left live beside the foot)
                    long[][] join = new long[1][];
                    var a = CablePlacer.endAtForTests(c.level(), under, net.minecraft.core.Direction.UP, onCable, true, join, SIGNAL);
                    String w = a == null || join[0] == null ? "no join" : CablePlacer.routeAndLayJoinedForTests(c.level(), SIGNAL, a, join[0], pinEnd, null);
                    if (row.endsWith("air")) c.level().setBlockAndUpdate(under, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    else {
                        // (a voxel block breaks a part at a time, as a player's break does: until it is gone)
                        VoxelNode un = c.voxelByEntity(under);
                        for (int k = 0; k < 10 && un != null && !un.parts.isEmpty(); k++) un.playerAskToBreakPart(null, 0);
                    }
                    StringBuilder left = new StringBuilder();
                    for (VoxelPart q : c.voxelByEntity(p).parts) if (q instanceof CablePart cp) left.append(java.util.Arrays.toString(cp.points));
                    var end = clickEnd(c, p);
                    String r = end == null ? "no end at the valve" : CablePlacer.routeAndLayJoinedForTests(c.level(), SIGNAL,
                        new CableRouter.End(p.getX() * 16L + 20, floorY, p.getZ() * 16L - 14, 0, -1), null, end, endJoin);
                    var direct = CablePlacer.routeForTests(c.level(), SIGNAL, new CableRouter.End(p.getX() * 16L + 20, floorY, p.getZ() * 16L - 14, 0, -1), pinEnd);
                    directTip = direct.error + " (" + mods.eln.node.voxel.Router.lastExpansionsForTests() + " expansions)";
                    result = "wired " + w + ", block under " + c.level().getBlockState(under).getBlock() + ", cable left in the valve's block "
                        + left + "; then from the floor: " + r + " (" + mods.eln.node.voxel.Router.lastExpansionsForTests() + " expansions)";
                }
                default -> {
                    long[][] join = new long[1][];
                    var b = CablePlacer.endAtForTests(c.level(), under, net.minecraft.core.Direction.UP, onCable, false, join, SIGNAL);
                    result = b == null || join[0] == null ? "no join on the cable: " + b
                        : String.valueOf(CablePlacer.routeAndLayJoinedForTests(c.level(), SIGNAL, pinStart, null, b, join[0]));
                }
            }
            cable = atPin(c.voxelByEntity(p), f);
            if (cable != null) sources.add(hold(cable, U));
        }

        /** Where a kit's click on the valve's head would end (CablePlacer.endAt by the point). */
        CableRouter.End clickEnd(TestContext c, BlockPos p) {
            double[] h = headMiddle(f);
            long[][] j = new long[1][];
            var e = CablePlacer.endAtForTests(c.level(), p, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16), false,
                j, SIGNAL);
            endJoin = j[0];
            return e;
        }

        long[] endJoin;
        /** A route given the pin's tip itself (as an older click or a replay token) while the stub is on it. */
        String directTip = "";

        public void measure(TestContext c) {
            double fu = f == null ? 0 : load(f).getU();
            unhold();
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            c.line(String.format("%s: %s; valve %.2f V", id(), result, fu));
            if (row.startsWith("rewired")) {
                c.check(id() + ": after the block under it went, a route from the floor lays to the pin again, and drives the valve", result.endsWith("expansions)")
                    && result.contains("from the floor: null") && cable != null && Math.abs(fu - U) < 0.05, result + String.format(" %.2f V", fu));
                c.check(id() + ": a route to the tip itself, the stub on it, is refused at once", directTip.equals(mods.eln.node.voxel.Router.PIN_BLOCKED + " (0 expansions)"),
                    directTip);
            }
            else if (row.equals("from_the_floor"))
                c.check(id() + ": both routes from the floor reach the pin, in a short search",
                    result.matches("null \\(\\d+ expansions\\); null \\(\\d+ expansions\\); ") && expansions < 20_000, result);
            else {
                c.check(id() + ": laid", result.equals("null"), result);
                c.check(id() + ": the cable takes the pin, and the old cable's signal drives the valve", cable != null && Math.abs(fu - U) < 0.05, String.format("%.2f V", fu));
            }
        }
    }
    /**
     * An old pinless fitting keeps the cable it has (VoxelNode.oldRuleCable; Baughn: the old rule lasts until the
     * player rewires): its first choice by the old rule, noted (wire), never given up for a cable laid nearer its line.
     * Rows: an old pressure sensor on its floor cable (z 4), a new temperature sensor beside it and a cable laid to its pin
     * along the floor right under the old one: each drives its own cable. An old control valve on its floor cable (held at
     * 5 V), a device off centre (a Wireless Signal Receiver, 0 V) whose cable lies nearer the valve's line: the valve stays
     * open. A block with no pins, saved and loaded, then a nearer cable laid under the old valve: it stays on its first
     * cable (until 2026-11-30 it went to the nearer one). An old valve and an old sensor in one block, a kit route laid
     * from the valve's pin to the floor nearer the sensor's line than its own cable: the sensor stays on its own. The
     * sensor's noted piece, a short branch off its cable, trimmed away: it stays on the cable. An in-line device cut into
     * its noted piece: it stays on the nearer half.
     */
    static final class OldWiringKept extends Scene {
        final String row;
        String err = "";
        PipeSensorPart old, fresh;
        ValvePart valve;
        ElectricalLoad own, other;
        int wireAfter = -2;

        OldWiringKept(String row) {
            this.row = row;
        }

        public String id() {
            return "fitting_pin_old_wiring_kept_" + row;
        }

        public void build(TestContext c) {
            BlockPos p = c.at(3, 1, 3);
            long floorY = p.getY() * 16L;
            try {
                switch (row) {
                    case "sensor_beside_a_new_sensor" -> {
                        fit(c, p, 0, "sensor", false);
                        VoxelNode n = c.voxelByEntity(p);
                        old = (PipeSensorPart) fitting(n);
                        place(c, p, new CablePart(SIGNAL, 0, new int[]{0, 0, 4, 16, 0, 4}));
                        wireOld(n, old, 4);
                        String e = n.addSensorAimed(null, Vec3.atLowerCornerOf(p).add(0.25, 0.5, 0.5), PipeSensorPart.TEMPERATURE);
                        if (e != null) throw new IllegalStateException("new sensor: " + e);
                        for (VoxelPart q : n.parts) if (q instanceof PipeSensorPart ps && ps != old) fresh = ps;
                        int[] tip = fresh.pin()[0];
                        e = CablePlacer.routeAndLayForTests(c.level(), SIGNAL, new CableRouter.End(p.getX() * 16L + 12, floorY, p.getZ() * 16L + 8, 0, -1),
                            new CableRouter.End(p.getX() * 16L + tip[0], p.getY() * 16L + tip[1], p.getZ() * 16L + tip[2], -1, fresh.outlet ^ 1, true));
                        if (e != null) throw new IllegalStateException("route to the new pin: " + e);
                        own = (ElectricalLoad) n.cableAt(8, 0, 4)[0];
                        other = atPin(n, fresh);
                    }
                    case "route_to_a_valve_beside_it" -> {
                        // (an old valve at the middle, an old sensor a quarter block west on its own cable at z 14; the
                        // valve wired from its pin down to the floor and east: the route passes 4 voxels from the sensor's
                        // line, nearer than its own cable, 6)
                        fit(c, p, 0, "control", false);
                        VoxelNode n = oldSave(c, p);
                        valve = (ValvePart) fitting(n);
                        String e = n.addSensorNearForTests(4 / 16.0, 0.5, 0.5, PipeSensorPart.PRESSURE);
                        if (e != null) throw new IllegalStateException("old sensor: " + e);
                        for (VoxelPart q : n.parts) if (q instanceof PipeSensorPart ps) old = ps;
                        place(c, p, new CablePart(SIGNAL, 0, new int[]{0, 0, 14, 16, 0, 14}));
                        wireOld(n, old, 14);
                        var player = c.player();
                        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                        mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
                        var supply = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(SIGNAL, 16 * 16));
                        double[] h = headMiddle(valve);
                        BlockPos east = c.at(5, 0, 3);
                        try {
                            c.kitClick(player, supply, p, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16), false);
                            c.kitClick(player, supply, east, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(east).add(0.5, 1, 0.5), false);
                            c.kitClick(player, supply, east, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(east).add(0.5, 1, 0.5), false);
                        } finally {
                            mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
                        }
                        if (!valve.pin) throw new IllegalStateException("the valve's route didn't lay");
                        own = (ElectricalLoad) n.cableAt(2, 0, 14)[0];
                        other = atPin(n, valve);
                    }
                    case "branch_trimmed", "device_cut_in" -> {
                        // (an old sensor; its cable along z 12, and a branch from it toward the sensor's line, to z 10)
                        fit(c, p, 0, "sensor", false);
                        VoxelNode n = c.voxelByEntity(p);
                        old = (PipeSensorPart) fitting(n);
                        if (row.equals("branch_trimmed")) {
                            // (the branch first: the sensor notes it; then the cable it branches off, one conductor)
                            place(c, p, new CablePart(SIGNAL, 0, new int[]{8, 0, 12, 8, 0, 10}));
                            place(c, p, new CablePart(SIGNAL, 0, new int[]{0, 0, 12, 16, 0, 12}));
                            for (VoxelPart q : n.parts)
                                if (q instanceof CablePart cp && cp.points[5] == 10) n.wireOldFittingForTests(old, cp);   // (as saved: on the branch)
                            int noted = old.wire;
                            int idx = -1;
                            for (int k = 0; k < n.parts.size(); k++) if (n.parts.get(k).id == noted) idx = k;
                            if (idx < 0 || ((CablePart) n.parts.get(idx)).points[5] != 10) throw new IllegalStateException("noted " + noted + ", not the branch");
                            n.removePart(idx, false);
                        } else {
                            place(c, p, new CablePart(SIGNAL, 0, new int[]{0, 0, 12, 16, 0, 12}));
                            wireOld(n, old, 12);
                            String e = n.placeAnywhere(VoxelDeviceCases.desc("Signal Diode").newItemStack(), mods.eln.misc.Direction.YN, 0.5, 0, 12 / 16.0, c.player());
                            if (e != null) throw new IllegalStateException("diode: " + e);
                        }
                        wireAfter = old.wire;
                        Object[] at = n.partById(old.wire) instanceof CablePart cp ? n.cableAt((cp.points[0] + cp.points[3]) / 2, 0, 12) : null;
                        own = at == null ? null : (ElectricalLoad) at[0];
                        other = own;
                    }
                    default -> {
                        fit(c, p, 0, "control", false);
                        VoxelNode n = oldSave(c, p);
                        valve = (ValvePart) fitting(n);
                        place(c, p, new CablePart(SIGNAL, 0, new int[]{0, 0, 4, 16, 0, 4}));
                        wireOld(n, valve, 4);
                        // (the device's cable 2 voxels from the valve's line, the old one 3)
                        if (row.startsWith("valve")) {
                            var rx = VoxelDeviceCases.put(c, n, "Wireless Signal Receiver", mods.eln.misc.Direction.YN, 4, 0, 2, mods.eln.misc.Direction.XN);
                            VoxelDeviceCases.cableOut(c, n, p, rx, mods.eln.misc.Direction.XN, SIGNAL, 0);
                        } else {
                            n = FittingPinCases.reload(c, p);   // (its note kept through a save and load)
                            valve = (ValvePart) fitting(n);
                            place(c, p, new CablePart(SIGNAL, 0, new int[]{0, 0, 10, 16, 0, 10}));
                        }
                        own = (ElectricalLoad) n.cableAt(8, 0, 4)[0];
                        other = (ElectricalLoad) n.cableAt(2, 0, 10)[0];
                        sources.add(hold(own, mods.eln.Eln.SVU));
                    }
                }
            } catch (IllegalStateException ex) {
                err = ex.getMessage();
            }
        }

        static void place(TestContext c, BlockPos p, CablePart part) {
            String e = PipeKitItem.place(c.level(), p, part, null);
            if (e != null) throw new IllegalStateException("cable: " + e);
        }

        public void measure(TestContext c) {
            double ou = own == null ? 0 : own.getU(), xu = other == null ? 0 : other.getU();
            unhold();
            boolean one = row.equals("branch_trimmed") || row.equals("device_cut_in");
            c.check(id() + ": built", err.isEmpty() && own != null && other != null && (one || own != other), err + " " + own + " " + other);
            if (!err.isEmpty() || own == null || other == null) return;
            switch (row) {
                case "sensor_beside_a_new_sensor" -> {
                    c.line(String.format("%s: old sensor %.2f V, its cable %.2f V; new sensor %.2f V, its cable %.2f V", id(), old.out.getU(), ou, fresh.out.getU(), xu));
                    c.check(id() + ": the old sensor still drives its own cable, the new one its own", Math.abs(ou - old.out.getU()) < 0.02
                        && Math.abs(xu - fresh.out.getU()) < 0.02 && Math.abs(old.out.getU() - fresh.out.getU()) > 0.1,
                        String.format("%.2f %.2f %.2f %.2f", old.out.getU(), ou, fresh.out.getU(), xu));
                }
                case "route_to_a_valve_beside_it" -> {
                    c.line(String.format("%s: old sensor %.2f V, its cable %.2f V; the valve's route %.2f V; valve wire %d", id(), old.out.getU(), ou, xu, valve.wire));
                    c.check(id() + ": the sensor stays on its own cable, not the valve's new route", Math.abs(ou - old.out.getU()) < 0.02 && Math.abs(xu) < 0.02,
                        String.format("%.2f %.2f %.2f", old.out.getU(), ou, xu));
                    c.check(id() + ": the valve given its pin, its note cleared", valve.pin && valve.wire == -1, valve.pin + " " + valve.wire);
                }
                case "branch_trimmed", "device_cut_in" -> {
                    c.line(String.format("%s: noted piece %d, old sensor %.2f V, its cable %.2f V", id(), wireAfter, old.out.getU(), ou));
                    c.check(id() + ": it stays on its cable", wireAfter >= 0 && Math.abs(ou - old.out.getU()) < 0.02 && old.out.getU() > 0.05,
                        wireAfter + String.format(" %.2f %.2f", old.out.getU(), ou));
                }
                case "valve_beside_a_device_pin" -> {
                    c.line(String.format("%s: valve %.0f%% open, its cable %.2f V, the device's cable %.2f V", id(), valve.opening() * 100, ou, xu));
                    c.check(id() + ": the old valve stays on its own cable (5 V, open), not the device's (0 V)", valve.opening() > 0.95 && Math.abs(xu) < 0.05,
                        valve.opening() + " " + xu);
                }
                default -> {
                    c.line(String.format("%s: valve %.0f%% open, its first cable %.2f V, the nearer cable %.2f V; wire %d", id(), valve.opening() * 100, ou, xu, valve.wire));
                    c.check(id() + ": saved and loaded, it stays on its first cable when a nearer one is laid (open: that cable is at 5 V)",
                        valve.opening() > 0.95 && valve.wire >= 0, valve.opening() + " " + valve.wire);
                }
            }
        }
    }
}
