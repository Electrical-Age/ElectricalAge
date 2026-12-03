package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.sixnode.resistor.ResistorElement;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static mods.eln.gametest.cases.Wp9aCases.GROUND;
import static mods.eln.gametest.cases.Wp9aCases.SOURCE;
import static mods.eln.gametest.cases.Wp9aCases.current;

/** Cable air runs (Baughn 2026-11-11, D5): a cable crosses up to 1.2 blocks of air between supports. */
public final class CableAirCases {
    private CableAirCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable");

    public static void addTo(List<TestCase> cases) {
        cases.add(new BridgeCase());
        cases.add(new DeviceInAirCase());
        cases.add(new AfterLayingCase());
        for (boolean device : new boolean[]{false, true}) cases.add(new QuietAfterLayCase(device));
        cases.add(new ToPinOnPillarCase());
        cases.add(new LoggerSpotCase());
        for (String row : BackEdgeCase.ROWS) cases.add(new BackEdgeCase(row));
        cases.add(new ReachToPinCase());
        for (int g = 1; g <= 3; g++) cases.add(new BridgeToPinCase(g));
    }

    static VoxelNode voxel(TestContext c, BlockPos p) {
        return mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(p, c.level())) instanceof VoxelNode v ? v : null;
    }

    /**
     * Two islands of one block strip, two blocks over the floor, a block apart: the kit lays a cable from a source on
     * one to a resistor on the other straight across the gap (down into it and up again is dearer than the air), and the
     * circuit conducts. The piece over the gap can't take a device (it would hang on nothing) and a branch can't start on
     * it (it would get a fresh air allowance).
     */
    static final class BridgeCase implements TestCase {
        ResistorElement r;
        String err, branch = "none", place = "none";
        int gapPieces, lowPieces;

        public String name() {
            return "cable bridges a one block gap";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 3;
        }

        public int ticks() {
            return 60;
        }

        public void build(TestContext c) {
            for (int x = 0; x < 10; x++) if (x != 4) c.floor(c.at(x, 2, 1));
            var src = (mods.eln.sixnode.electricalsource.ElectricalSourceElement) c.placeSix(SOURCE, c.at(0, 3, 1));
            c.setVolts(src, 50);
            r = VoxelDeviceCases.resistor(c, c.at(7, 3, 1), Direction.XP, CableCases.CORE);
            c.placeSix(GROUND, c.at(8, 3, 1));
            var hitS = Vec3.atLowerCornerOf(c.at(0, 3, 1)).add(1.0, 0.05, 0.5);
            var hitR = Vec3.atLowerCornerOf(c.at(7, 3, 1)).add(0.0, 0.05, 0.5);
            long[][] j = new long[1][];
            var a = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), c.at(0, 3, 1), net.minecraft.core.Direction.EAST, hitS, true, j);
            var b = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), c.at(7, 3, 1), net.minecraft.core.Direction.WEST, hitR, false, j);
            err = mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), LV, a, b);
            VoxelNode gap = voxel(c, c.at(4, 3, 1));
            if (gap != null) {
                gapPieces = gap.parts.size();
                long[][] jb = new long[1][];
                var e = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), c.at(4, 3, 1), net.minecraft.core.Direction.UP,
                    Vec3.atLowerCornerOf(c.at(4, 3, 1)).add(0.5, 0.05, 0.5), true, jb);
                branch = e == null ? "refused" : jb[0] == null ? "not a join" : "join";
                place = String.valueOf(gap.placeFaceForTests(net.minecraft.core.Direction.NORTH, 0.5, 0.05, 0.5));
            }
            for (int y = 0; y < 2; y++)
                for (int z = 0; z < 3; z++) if (voxel(c, c.at(4, y, z)) instanceof VoxelNode v) lowPieces += v.parts.size();
        }

        public void measure(TestContext c) {
            c.check(name() + ": laid", err == null, String.valueOf(err));
            c.check(name() + ": straight across (pieces over the gap, none below)", gapPieces > 0 && lowPieces == 0,
                gapPieces + " over, " + lowPieces + " below");
            double i = current(r);
            c.check(name() + ": the circuit conducts", Math.abs(i) > 1, String.format("%.4f A", i));
            c.check(name() + ": no branch from the piece over the gap", !"join".equals(branch), branch);
            c.check(name() + ": a device clicked onto it doesn't go on the cable's (air) face", !"YN".equals(place), place);
        }
    }

    /**
     * A machine on a pillar a block from a wall (a capacitor bank), its side face over the air: the kit routes from a source on the wall's
     * top down the wall and straight across the air to the edge of the bank's side face, arriving as a cable on a floor
     * there would (EA's edge rule), and the bank charges through it.
     */
    static final class DeviceInAirCase implements TestCase {
        mods.eln.transparentnode.capacitorbank.CapacitorBankElement bank;
        String err, ends = "";

        public String name() {
            return "cable reaches a machine in the air";
        }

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
            return 100;
        }

        public void build(TestContext c) {
            BlockPos at = c.at(4, 3, 3);
            c.floor(at.below());   // (it needs a block to stand on; the cable's block beside it has none)
            bank = (mods.eln.transparentnode.capacitorbank.CapacitorBankElement) c.placeTransparent(CapacitorBankCases.BANK, at);
            Direction l = bank.front.left(), r = bank.front.right();
            c.floor(Wp10aCases.off(at, r).below());
            c.placeSix(GROUND, Wp10aCases.off(at, r));
            BlockPos wall = Wp10aCases.off(Wp10aCases.off(at, l), l);
            for (int y = 1; y <= 3; y++) c.floor(wall.atY(c.at(0, y, 0).getY()));
            BlockPos top = wall.atY(c.at(0, 4, 0).getY());
            var src = (mods.eln.sixnode.electricalsource.ElectricalSourceElement) c.placeSix(SOURCE, top);
            c.setVolts(src, 20);
            net.minecraft.core.Direction toBank = r.toEnumFacing(), bankFace = l.toEnumFacing();
            Vec3 hitS = Vec3.atCenterOf(top).add(toBank.getStepX() * 0.5, -0.45, toBank.getStepZ() * 0.5);
            Vec3 hitB = Vec3.atCenterOf(at).add(bankFace.getStepX() * 0.5, -0.45, bankFace.getStepZ() * 0.5);
            long[][] j = new long[1][];
            int hv = CablePart.tierOf("High Voltage Cable");
            var a = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), top, toBank, hitS, true, j, hv);
            var b = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), at, bankFace, hitB, false, j, hv);
            ends = a + " -> " + b;
            err = a == null || b == null ? "no end" : mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), hv, a, b);
            if (voxel(c, Wp10aCases.off(at, l)) instanceof VoxelNode v)
                for (var part : v.parts)
                    if (part instanceof CablePart cp && !mods.eln.node.voxel.CablePlacer.supported(c.level(), v.coordonate.pos(), cp)) inAir++;
        }

        int inAir;

        public void measure(TestContext c) {
            c.check(name() + ": laid", err == null, err + " (" + ends + ")");
            c.check(name() + ": across the air in front of the bank", inAir > 0, inAir + " unsupported pieces there");
            double u = bank.voltage();
            c.check(name() + ": the bank charges through it", u > 1, String.format("%.2f V", u));
        }
    }

    /**
     * Right after a route is laid, aiming at its end (on the cable, or just beside it in the block's outline) is a place
     * to start the next route, not "Not a place for a cable" (AdventurAgent saw that message after a finishing click).
     */
    static final class AfterLayingCase implements TestCase {
        String err, onCable = "none", beside = "none", besideMsg = "";

        public String name() {
            return "cable end is a start right after laying";
        }

        public int ticks() {
            return 10;
        }

        public void build(TestContext c) {
            BlockPos a = c.at(1, 1, 1), b = c.at(5, 1, 1);
            var ea = new mods.eln.node.voxel.CableRouter.End(a.getX() * 16L + 8, a.getY() * 16L, a.getZ() * 16L + 8, 0, -1);
            var eb = new mods.eln.node.voxel.CableRouter.End(b.getX() * 16L + 8, b.getY() * 16L, b.getZ() * 16L + 8, 0, -1);
            err = mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), LV, ea, eb);
            var e1 = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), b, net.minecraft.core.Direction.UP,
                Vec3.atLowerCornerOf(b).add(0.5, 1.0 / 16, 0.5), true, new long[1][]);
            onCable = String.valueOf(e1);
            var e2 = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), b, net.minecraft.core.Direction.UP,
                Vec3.atLowerCornerOf(b).add(0.5, 1.0 / 16, 0.62), true, new long[1][]);
            beside = String.valueOf(e2);
            if (e2 == null) besideMsg = mods.eln.node.voxel.CablePlacer.noEndForTests(c.level(), b);
        }

        public void measure(TestContext c) {
            c.check(name() + ": laid", err == null, String.valueOf(err));
            c.check(name() + ": aiming at its end starts a route there", !"null".equals(onCable), onCable);
            c.check(name() + ": aiming just beside it in the block too", !"null".equals(beside), beside + " " + besideMsg);
        }
    }

    /**
     * A route laid with a kit (the click itself, RoutePlacer.use) and the preview still aimed where it finished says no
     * refusal over the lay's "Laid" line (todo #665: after a lay at a fitting's pin it said "Not a place for a cable";
     * FittingPinCases.KitToPin checks the pins): finished on the floor, or on a 48 V heater's flank (a device's
     * connector). Aimed at another block, a refusal is still said: a second heater's thermal back, no LV connector.
     */
    static final class QuietAfterLayCase implements TestCase {
        final boolean device;
        boolean started, laid;
        String before, after, elsewhere;

        QuietAfterLayCase(boolean device) {
            this.device = device;
        }

        public String name() {
            return "kit_lay_quiet_after_" + (device ? "device" : "floor");
        }

        public int width() {
            return 9;
        }

        public void build(TestContext c) {
            var player = c.player();
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.forget(player.getUUID());
            var kit = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(LV, 16 * 20));
            var up = net.minecraft.core.Direction.UP;
            BlockPos a = c.at(1, 0, 4);
            BlockPos end;
            net.minecraft.core.Direction face;
            Vec3 hit;
            if (device) {
                // (a heater facing west, laid to its left flank, its LV connector, from the floor two blocks out)
                var heater = (mods.eln.node.transparent.TransparentNodeElement) Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), c.at(4, 1, 2), Direction.XN);
                var other = (mods.eln.node.transparent.TransparentNodeElement) Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), c.at(7, 1, 2), Direction.XN);
                end = heater.node.coordonate.pos();
                face = heater.front.left().toEnumFacing();
                a = end.below().relative(face, 2);   // (the floor two blocks out from that flank)
                hit = Vec3.atCenterOf(end).add(face.getStepX() * 0.5, -0.4, face.getStepZ() * 0.5);
                BlockPos op = other.node.coordonate.pos();
                var back = other.front.back().toEnumFacing();
                started = c.kitClick(player, kit, a, up, Vec3.atLowerCornerOf(a).add(0.5, 1, 0.5), false);
                before = previewAt(player, kit, end, face, hit);
                laid = c.kitClick(player, kit, end, face, hit, false) && !mods.eln.node.voxel.RoutePlacer.active(player.getUUID());
                after = previewAt(player, kit, end, face, hit);
                elsewhere = previewAt(player, kit, op, back, Vec3.atCenterOf(op).add(back.getStepX() * 0.5, -0.4, back.getStepZ() * 0.5));
            } else {
                end = c.at(5, 0, 4);
                face = up;
                hit = Vec3.atLowerCornerOf(end).add(0.5, 1, 0.5);
                started = c.kitClick(player, kit, a, up, Vec3.atLowerCornerOf(a).add(0.5, 1, 0.5), false);
                c.kitClick(player, kit, end, face, hit, false);   // (a waypoint, then again there: the route ends)
                laid = c.kitClick(player, kit, end, face, hit, false) && !mods.eln.node.voxel.RoutePlacer.active(player.getUUID());
                after = previewAt(player, kit, end, face, hit);
                elsewhere = "";
            }
            mods.eln.node.voxel.RoutePlacer.forget(player.getUUID());
            mods.eln.node.voxel.KitPreview.forget(player.getUUID());
        }

        /** The preview's line aimed at hit, the player standing over it (as kitClick stands it). */
        static String previewAt(net.minecraft.server.level.ServerPlayer p, mods.eln.node.voxel.KitSupply kit, BlockPos on, net.minecraft.core.Direction face, Vec3 hit) {
            double x = p.getX(), y = p.getY(), z = p.getZ();
            p.snapTo(hit.x, hit.y + 0.5, hit.z, 0, 90);
            try {
                return mods.eln.node.voxel.KitPreview.previewForTests(p, kit, on, face, hit);
            } finally {
                p.snapTo(x, y, z, 0, 0);
            }
        }

        public void measure(TestContext c) {
            c.line(name() + ": preview before the last click \"" + before + "\", after the lay \"" + after + "\", at another block \"" + elsewhere + "\"");
            c.check(name() + ": started and laid", started && laid, started + " " + laid);
            c.check(name() + ": aimed where it finished, the preview says no refusal", after == null, String.valueOf(after));
            if (device) c.check(name() + ": aimed at another block, a refusal is still said", elsewhere != null && !elsewhere.isEmpty(), String.valueOf(elsewhere));
        }
    }

    /**
     * A route to a device's pin at the edge of a block that stands alone (Baughn 2026-11-18, #514): a three-channel data
     * logger on top of a one-block pillar, its inputs on its west edge, and a Signal Source on the floor west of it. A route
     * from the source to the logger's middle input climbs the pillar's side and comes over its edge onto the pin (routes
     * started at the pin went that way; routes ending there found "no way"); the same route the other way round, on a
     * second rig, still lays. Each input then sees its source's signal. A route from the floor to the edge of a Signal
     * Source centred on a pillar's top (one connector per edge) lays too.
     */
    static final class ToPinOnPillarCase implements TestCase {
        final mods.eln.sixnode.electricaldatalogger.ElectricalDataLoggerElement[] logger = new mods.eln.sixnode.electricaldatalogger.ElectricalDataLoggerElement[2];
        final String[] err = new String[2];
        final int[] channel = new int[2];
        static final double U = 0.5 * mods.eln.Eln.SVU;
        static final int SIGNAL = CablePart.tierOf("Signal Cable");

        public String name() {
            return "cable to a pin on a pillar";
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public int ticks() {
            return 40;
        }

        public void build(TestContext c) {
            for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) c.floor(c.at(x, 0, z));
            for (int k = 0; k < 2; k++) {
                int z = 1 + 2 * k;
                BlockPos sp = c.at(0, 1, z), pillar = c.at(3, 1, z), lp = c.at(3, 2, z);
                c.floor(pillar);
                var src = (mods.eln.sixnode.electricalsource.ElectricalSourceElement) CableCases.host(c, Wp9aCases.SIGNAL_SOURCE, sp, Direction.YN);
                Wp9aCases.orient(src, l -> l, Direction.XP);
                c.setVolts(src, U);
                var lg = (mods.eln.sixnode.electricaldatalogger.ElectricalDataLoggerElement) CableCases.host(c, Wp9cCases.THREE_CHANNEL_LOGGER, lp, Direction.YN);
                Wp9aCases.orient(lg, mods.eln.misc.LRDU::inverse, Direction.XN);
                logger[k] = lg;
                for (int ch = 0; ch < lg.edgePins().size(); ch++) if (lg.edgePins().get(ch).offset() == 0) channel[k] = ch;
                var vs = voxel(c, sp);
                var vl = voxel(c, lp);
                var a = mods.eln.node.voxel.CablePlacer.deviceEnd(vs, sp, Direction.YN.getInt(), new double[]{0.98, 0.02, 0.5}, k == 0, SIGNAL);
                var b = mods.eln.node.voxel.CablePlacer.deviceEnd(vl, lp, Direction.YN.getInt(), new double[]{0.02, 0.02, 0.5}, k == 1, SIGNAL);
                if (a == null || b == null) {
                    err[k] = "no end: source " + a + ", logger " + b;
                    continue;
                }
                err[k] = k == 0 ? mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), SIGNAL, a, b)
                    : mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), SIGNAL, b, a);
            }
            // a device centred on its face (one connector per edge) on a pillar: a route from the floor to its west edge
            BlockPos pillar = c.at(3, 1, 5), sp = c.at(3, 2, 5), start = c.at(0, 1, 5);
            c.floor(pillar);
            var src = CableCases.host(c, Wp9aCases.SIGNAL_SOURCE, sp, Direction.YN);
            Wp9aCases.orient(src, l -> l, Direction.XN);
            var b = mods.eln.node.voxel.CablePlacer.deviceEnd(voxel(c, sp), sp, Direction.YN.getInt(), new double[]{0.02, 0.02, 0.5}, false, SIGNAL);
            var a = new mods.eln.node.voxel.CableRouter.End(start.getX() * 16L + 8, start.getY() * 16L, start.getZ() * 16L + 8, 0, -1);
            centred = b == null ? "no end at the source" : mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), SIGNAL, a, b);
        }

        String centred;

        public void measure(TestContext c) {
            String[] what = {"to the pin", "from the pin"};
            for (int k = 0; k < 2; k++) {
                c.check("pin on a pillar: a route " + what[k] + " lays", err[k] == null, String.valueOf(err[k]));
                var in = (mods.eln.sim.nbt.NbtElectricalGateInput[]) mods.eln.gametest.LabCommands.field(logger[k], "inputs");
                double u = in[channel[k]].getU();
                c.check("pin on a pillar: the input " + what[k] + " sees the source", Math.abs(u - U) < 0.05 * U,
                    String.format("%.3f V, wanted %.3f V (channel %d)", u, U, channel[k]));
            }
            c.check("pin on a pillar: a route to the edge of a device centred on its face lays", centred == null, String.valueOf(centred));
        }
    }
    /**
     * A device on top of a block, its input edge at the back (toward the block behind it): a route from a source on the
     * floor up the back face of the block under it, over the top edge (a knuckle in the block behind the device) to that
     * edge (Baughn 2026-12-03, Discord: connecting to displays up the back of a block stopped working). The device in a
     * six-node block of its own (six) or hosted in a voxel block (voxel). The route lays, the device's input sees the
     * source, and the joint toward it is written.
     */
    static final class BackEdgeCase implements TestCase {
        static final String[] ROWS = {"six", "voxel", "six_logger", "voxel_logger", "six_from", "voxel_from", "voxel_over_top", "machine"};
        static final int SIGNAL = CablePart.tierOf("Signal Cable");
        static final double U = 0.5 * mods.eln.Eln.SVU;
        final String row;
        String err = "", joints = "", gate, machineEnd = "";
        boolean machineLinked;
        mods.eln.node.six.SixNodeElement meter;

        BackEdgeCase(String row) {
            this.row = row;
        }

        public String id() {
            return "cable_up_the_back_to_a_device_" + row;
        }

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

        public void build(TestContext c) {
            try {
                boolean over = row.endsWith("over_top");
                BlockPos sp = over ? c.at(7, 1, 3) : c.at(0, 1, 3), under = c.at(4, 1, 3), dp = c.at(4, 2, 3);
                c.floor(under);
                if (over) {   // (the device's input toward a wall north of it: reached over the top, along its block's floor)
                    c.floor(c.at(4, 1, 2));
                    c.floor(c.at(4, 2, 2));
                }
                boolean six = row.startsWith("six"), logger = row.endsWith("logger") || row.endsWith("over_top"), from = row.endsWith("from");
                var src = six ? c.placeSix(Wp9aCases.SIGNAL_SOURCE, sp) : CableCases.host(c, Wp9aCases.SIGNAL_SOURCE, sp, Direction.YN);
                Wp9aCases.orient(src, l -> l, over ? Direction.XN : Direction.XP);
                c.setVolts((mods.eln.sixnode.electricalsource.ElectricalSourceElement) src, U);
                // (an LED vuMeter, its input its front edge; an Industrial Data Logger, its input at its back, the screen's other
                // side: toward the block behind it, west)
                int id = Ids.six(logger ? "Industrial Data Logger" : "LED vuMeter");
                if (row.equals("machine")) {   // (a 48 V heater on the block: an LV cable to its back, EA's edge rule)
                    // (turned until its connector faces west, where the cable comes up)
                    for (Direction f : new Direction[]{Direction.XP, Direction.XN, Direction.ZP, Direction.ZN}) {
                        c.level().removeBlock(dp, false);
                        Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), dp, f);
                        if (mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), dp, net.minecraft.core.Direction.WEST,
                            net.minecraft.world.phys.Vec3.atLowerCornerOf(dp).add(0, 0.05, 0.5), false, new long[1][], CableCases.LV) != null) break;
                    }
                    var b = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), dp, net.minecraft.core.Direction.WEST,
                        net.minecraft.world.phys.Vec3.atLowerCornerOf(dp).add(0, 0.05, 0.5), false, new long[1][], CableCases.LV);
                    machineEnd = String.valueOf(b);
                    if (b == null) throw new IllegalStateException("no end at the heater's back");
                    var floorEnd = new mods.eln.node.voxel.CableRouter.End(sp.getX() * 16L + 24, sp.getY() * 16L, sp.getZ() * 16L + 8, 0, -1);   // (the floor east of the source)
                    var raw = mods.eln.node.voxel.CablePlacer.rawRouteForTests(c.level(), CableCases.LV, floorEnd, b);
                    gate = raw == null ? "no route" : mods.eln.node.voxel.CablePlacer.validatedForTests(c.level(), c.player(), CableCases.LV, floorEnd, List.of(), b, raw);
                    String e = mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), CableCases.LV, floorEnd, b);
                    if (e != null) throw new IllegalStateException("lay: " + e + " -> " + b);
                    VoxelNode q = c.voxelByEntity(c.at(3, 2, 3));
                    if (q != null)
                        for (var part : q.parts)
                            if (part instanceof CablePart cp) {
                                joints += cp.joints.stream().map(mods.eln.node.voxel.CableLinks::describe).toList() + "; ";
                                for (int[] j : cp.joints) machineLinked |= mods.eln.node.voxel.CableLinks.kind(j) == mods.eln.node.voxel.CableLinks.TERM_NEIGHBOUR;
                            }
                    return;
                }
                meter = six ? c.placeSix(id, dp) : CableCases.host(c, id, dp, Direction.YN);
                Wp9aCases.orient(meter, logger || over ? mods.eln.misc.LRDU::inverse : l -> l, over ? Direction.ZN : Direction.XN);
                var a0 = six ? mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), sp, net.minecraft.core.Direction.EAST,
                    net.minecraft.world.phys.Vec3.atLowerCornerOf(sp).add(1, 0.05, 0.5), !from, new long[1][], SIGNAL)
                    : mods.eln.node.voxel.CablePlacer.deviceEnd(voxel(c, sp), sp, Direction.YN.getInt(), new double[]{over ? 0.02 : 0.98, 0.02, 0.5}, !from, SIGNAL);
                var b0 = six ? mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), dp, net.minecraft.core.Direction.WEST,
                    net.minecraft.world.phys.Vec3.atLowerCornerOf(dp).add(0, 0.05, 0.5), from, new long[1][], SIGNAL)
                    : mods.eln.node.voxel.CablePlacer.deviceEnd(voxel(c, dp), dp, Direction.YN.getInt(), over ? new double[]{0.5, 0.02, 0.02} : new double[]{0.02, 0.02, 0.5}, from, SIGNAL);
                if (a0 == null || b0 == null) throw new IllegalStateException("no end: source " + a0 + ", meter " + b0);
                var a = from ? b0 : a0;   // (from: from the device down to the source)
                var b = from ? a0 : b0;
                // (as the server's gate takes a route the client found: replayed by the move rule from the ends)
                var raw = mods.eln.node.voxel.CablePlacer.rawRouteForTests(c.level(), SIGNAL, a, b);
                gate = raw == null ? "no route" : mods.eln.node.voxel.CablePlacer.validatedForTests(c.level(), c.player(), SIGNAL, a, List.of(), b, raw);
                String e = mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), SIGNAL, a, b);
                if (e != null) throw new IllegalStateException("lay: " + e + " (" + a + " -> " + b + ")");
                for (BlockPos q : new BlockPos[]{c.at(3, 2, 3), c.at(3, 1, 3), dp, c.at(5, 2, 3), c.at(5, 1, 3)}) {
                    VoxelNode v = c.voxelByEntity(q);
                    if (v == null) continue;
                    for (var part : v.parts)
                        if (part instanceof CablePart cp)
                            joints += q.toShortString() + (cp.isKnuckle() ? " knuckle " : " piece ") + java.util.Arrays.toString(cp.points) + " "
                                + cp.joints.stream().map(mods.eln.node.voxel.CableLinks::describe).toList() + "; ";
                }
            } catch (RuntimeException e) {
                err = String.valueOf(e.getMessage());
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": laid", err.isEmpty(), err);
            c.check(id() + ": the server's gate takes the route as the client would send it", gate != null && gate.startsWith("ok"), String.valueOf(gate));
            if (row.equals("machine")) {
                c.check(id() + ": the cable takes the machine's edge (TERM_NEIGHBOUR)", machineLinked, machineEnd + " " + joints);
                return;
            }
            double u = meter == null ? Double.NaN : Wp9aCases.load(meter, row.endsWith("over_top") ? Direction.ZN : Direction.XN).getU();
            c.check(id() + ": the device's input sees the source", Math.abs(u - U) < 0.05 * U, String.format("%.3f V, wanted %.3f V; %s", u, U, joints));
        }
    }

    /**
     * Baughn's logger at 211 72 212 (2026-12-02): an Industrial Data Logger hosted on a voxel block's floor (front Down)
     * on stone bricks, iron pipes in the voxel blocks east (down at x 4) and north (down at x 8) of it; a signal cable
     * routed from its input port, started there, out over the stone's top edge and down to a source on the floor. It laid
     * but didn't connect.
     */
    static final class LoggerSpotCase implements TestCase {
        static final int SIGNAL = CablePart.tierOf("Signal Cable");
        String err = "", steps = "", parts = "", gate = "";
        boolean knuckle, joint;

        public String id() {
            return "cable_from_a_logger_port_on_a_block";
        }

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

        public void build(TestContext c) {
            try {
                BlockPos p = c.at(4, 2, 3), under = c.at(4, 1, 3);
                c.floor(under);
                var logger = CableCases.host(c, Ids.six("Industrial Data Logger"), p, Direction.YN);
                logger.front = mods.eln.misc.LRDU.fromInt(2);   // (its input east, as at 211 72 212)
                logger.sixNode.reconnect();
                for (Object[] pp : new Object[][]{{p.east(), new int[]{4, 4, 0, 4, 4, 4, 4, 0, 4}}, {p.north(), new int[]{8, 4, 0, 8, 4, 8, 8, 0, 8}},
                    {p.east().below(), new int[]{4, 16, 4, 4, 4, 4}}}) {
                    String pe = mods.eln.node.voxel.PipeKitItem.place(c.level(), (BlockPos) pp[0], new mods.eln.node.voxel.PipePart(0, (int[]) pp[1]), null);
                    if (pe != null) throw new IllegalStateException("pipe: " + pe);
                }
                // from the port (started there), down the stone's east face, north along it
                var a = mods.eln.node.voxel.CablePlacer.deviceEnd(voxel(c, p), p, Direction.YN.getInt(), new double[]{0.98, 0.02, 0.5}, true, SIGNAL);
                BlockPos e = p.east().below();
                var b = new mods.eln.node.voxel.CableRouter.End(e.getX() * 16L, e.getY() * 16L + 14, e.getZ() * 16L + 2, 4, -1);
                var raw = mods.eln.node.voxel.CablePlacer.rawRouteForTests(c.level(), SIGNAL, a, b);
                steps = String.valueOf(raw);
                gate = raw == null ? "no route" : mods.eln.node.voxel.CablePlacer.validatedForTests(c.level(), c.player(), SIGNAL, a, List.of(), b, raw);
                String le = mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), SIGNAL, a, b);
                if (le != null) throw new IllegalStateException("lay: " + le);
                for (BlockPos q : new BlockPos[]{p.east(), e}) {
                    VoxelNode n = c.voxelByEntity(q);
                    if (n == null) continue;
                    for (var part : n.parts)
                        if (part instanceof CablePart cp) {
                            parts += q.toShortString() + (cp.isKnuckle() ? " knuckle " : " piece ") + java.util.Arrays.toString(cp.points) + " "
                                + cp.joints.stream().map(mods.eln.node.voxel.CableLinks::describe).toList() + "; ";
                            knuckle |= cp.isKnuckle() && q.equals(p.east());
                            for (int[] j : cp.joints) joint |= mods.eln.node.voxel.CableLinks.kind(j) == mods.eln.node.voxel.CableLinks.TERM_ELEMENT;
                        }
                }
            } catch (RuntimeException e) {
                err = String.valueOf(e.getMessage());
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": laid", err.isEmpty(), err);
            c.check(id() + ": the server's gate takes the route", gate.startsWith("ok"), gate + " " + steps);
            c.check(id() + ": round the stone's edge by a knuckle beside the logger", knuckle, parts);
            c.check(id() + ": the cable is joined to the logger's input (TERM_ELEMENT)", joint, parts);
        }
    }

    /**
     * How far a cable reaches a pin in mid-air (plan #653; since 2026-11-30 a pin is an ordinary end, the air limit 2
     * blocks for every stretch: Baughn; before, a pin counted as a support and doubled a 20-voxel limit). Routes are swept
     * over the pin's distance from its support, 2 voxels at a time: from the floor straight up to a pin pointing down (the
     * floor end beside the pin's column, and right under it), from that pin down to the floor, and sideways from a wall
     * to a pin pointing at it and back. The vertical ones reach the air limit (32 voxels) exactly; the sideways ones at
     * least that (the floor below lets a route come round). Then a route from the floor to where a control valve's pin
     * is, head down, on an iron pipe in the block above the floor-level block (18 voxels up) is laid, and one to the
     * block above that (34, past the limit) is not; how the air spans hang (CableHang) is logged.
     */
    static final class ReachToPinCase implements TestCase {
        static final int SIGNAL = CablePart.tierOf("Signal Cable");
        final java.util.Map<String, Integer> reach = new java.util.LinkedHashMap<>();
        static final List<String> why = new java.util.ArrayList<>();
        final List<String> laid = new java.util.ArrayList<>();

        public String id() {
            return "cable_air_reach_to_pin";
        }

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
            return 5;
        }

        /** The farthest n (2..48, even) for which ends(n) routes, every nearer one routing too; 0 if n = 2 fails. */
        static int sweep(TestContext c, java.util.function.IntFunction<mods.eln.node.voxel.CableRouter.End[]> ends) {
            int best = 0;
            for (int n = 2; n <= 48; n += 2) {
                var e = ends.apply(n);
                var r = mods.eln.node.voxel.CablePlacer.routeForTests(c.level(), SIGNAL, e[0], e[1]);
                if (r.error != null) {
                    why.add(n + ": " + r.error);
                    break;
                }
                best = n;
            }
            return best;
        }

        public void build(TestContext c) {
            long floorY = c.at(0, 1, 0).getY() * 16L;
            // under a pin pointing down: the column at block (6, *, 2)
            long tx = c.at(6, 0, 0).getX() * 16L + 8, tz = c.at(0, 0, 2).getZ() * 16L + 8;
            reach.put("floor beside, up to the pin", sweep(c, n -> new mods.eln.node.voxel.CableRouter.End[]{
                new mods.eln.node.voxel.CableRouter.End(tx - 8, floorY, tz, 0, -1), new mods.eln.node.voxel.CableRouter.End(tx, floorY + n, tz, -1, 1, true)}));
            reach.put("floor right under, up to the pin", sweep(c, n -> new mods.eln.node.voxel.CableRouter.End[]{
                new mods.eln.node.voxel.CableRouter.End(tx, floorY, tz, 0, -1), new mods.eln.node.voxel.CableRouter.End(tx, floorY + n, tz, -1, 1, true)}));
            reach.put("pin down to the floor beside", sweep(c, n -> new mods.eln.node.voxel.CableRouter.End[]{
                new mods.eln.node.voxel.CableRouter.End(tx, floorY + n, tz, 2, 0, true), new mods.eln.node.voxel.CableRouter.End(tx - 8, floorY, tz, 0, -1)}));
            // a wall (a stone column at block (1, 1..5, 5)), a pin pointing west at it
            for (int y = 1; y <= 5; y++) c.floor(c.at(1, y, 5));
            long wx = c.at(2, 0, 0).getX() * 16L, wy = c.at(0, 2, 0).getY() * 16L + 8, wz = c.at(0, 0, 5).getZ() * 16L + 8;
            reach.put("wall, sideways to the pin", sweep(c, n -> new mods.eln.node.voxel.CableRouter.End[]{
                new mods.eln.node.voxel.CableRouter.End(wx, wy - 8, wz, 4, -1), new mods.eln.node.voxel.CableRouter.End(wx + n, wy, wz, -1, 5, true)}));
            reach.put("pin sideways to the wall", sweep(c, n -> new mods.eln.node.voxel.CableRouter.End[]{
                new mods.eln.node.voxel.CableRouter.End(wx + n, wy, wz, 2, 4, true), new mods.eln.node.voxel.CableRouter.End(wx, wy - 8, wz, 4, -1)}));
            // laid: an iron pipe in the block above the floor-level block (and in the one above that), a control valve on
            // it, a route from the floor to 2 voxels into that block under the valve (where its pin's tip is, head down)
            for (int up = 1; up <= 2; up++) {
                BlockPos pipe = c.at(3, 1 + up, 2 * up - 1);
                PipeCases.lay(c, pipe, 0, 0, 8, 8, 16, 8, 8);
                c.voxelByEntity(pipe).addValve(8, 8, 8, mods.eln.node.voxel.ValvePart.CONTROL);
                long px = pipe.getX() * 16L + 8, pz = pipe.getZ() * 16L + 8, tip = pipe.getY() * 16L + 2;
                String r = mods.eln.node.voxel.CablePlacer.routeAndLayForTests(c.level(), SIGNAL, new mods.eln.node.voxel.CableRouter.End(px - 8, floorY, pz, 0, -1),
                    new mods.eln.node.voxel.CableRouter.End(px, tip, pz, -1, 1, true));
                StringBuilder h = new StringBuilder();
                for (int y = 1; y <= 1 + up; y++)
                    if (voxel(c, pipe.atY(c.at(0, y, 0).getY())) instanceof VoxelNode v)
                        for (var part : v.parts)
                            if (part instanceof CablePart cp && !mods.eln.node.voxel.CablePlacer.supported(c.level(), v.coordonate.pos(), cp)) {
                                double off = 0, top = -1;
                                for (var d : cp.drawn())
                                    for (double[] q : d.pts()) {
                                        off = Math.max(off, Math.max(Math.abs(q[0] - 8), Math.abs(q[2] - 8)));
                                        top = Math.max(top, q[1]);
                                    }
                                h.append(String.format("y%d %s %s, %.1f voxels off the line, drawn to y %.1f; ", y, java.util.Arrays.toString(cp.points),
                                    cp.hang2 == null ? "straight" : "hangs", off, top));
                            }
                laid.add((16 * up + 2) + " voxels up: " + (r == null ? "laid" : r) + "; " + h);
            }
        }

        public void measure(TestContext c) {
            for (var e : reach.entrySet()) c.line("reach to a pin: " + e.getKey() + ": " + e.getValue() + " voxels");
            c.line("reach to a pin: first refusals: " + why);
            for (String l : laid) c.line("reach to a pin: laid to a valve's pin " + l);
            int limit = mods.eln.node.voxel.RouteKind.cable("cable", 2, 1).airLimit();
            for (var e : reach.entrySet()) {
                boolean vertical = !e.getKey().contains("sideways");
                c.check("reach to a pin: " + e.getKey() + " reaches " + (vertical ? "" : "at least ") + limit + " voxels",
                    vertical ? e.getValue() == limit : e.getValue() >= limit, e.getValue() + " voxels");
            }
            c.check("reach to a pin: a route to a pin 18 voxels up lays", laid.get(0).contains(": laid;"), laid.get(0));
            c.check("reach to a pin: a route to a pin 34 voxels up (past the limit) doesn't", !laid.get(1).contains(": laid;"), laid.get(1));
        }
    }

    /**
     * A pin doubles no allowance (since 2026-11-30, Baughn: 2 blocks for every air stretch): a strip of stone in mid-air
     * (nothing under it) with a gap in it. Three routes: from the near part's top to an off-centre device's pin 2 voxels
     * onto the far part; from a pin at the near part's edge pointing out over the gap to the far part's top; and that the
     * other way round. Over a one-block and a two-block gap (16, 32 voxels) all three route; over three (48) none does.
     */
    static final class BridgeToPinCase implements TestCase {
        final int gap;
        final String[] err = new String[3];

        BridgeToPinCase(int gap) {
            this.gap = gap;
        }

        public String id() {
            return "cable_air_double_reach_only_to_a_pin_gap_" + gap;
        }

        /** (A big box: its walls and ceiling are solid, a support a cable could climb round the gap by.) */
        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        /** (No floor under the strip: the floor's one row is twelve blocks off.) */
        public int floorDepth() {
            return 1;
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext c) {
            for (int x = 8; x < 16; x++) if (x < 11 || x >= 11 + gap) c.floor(c.at(x, 4, 12));
            long top = c.at(0, 5, 0).getY() * 16L, wz = c.at(0, 0, 12).getZ() * 16L + 8;
            long near = c.at(9, 0, 0).getX() * 16L + 8, edge = c.at(11, 0, 0).getX() * 16L, far = c.at(11 + gap, 0, 0).getX() * 16L;
            var cr = new mods.eln.node.voxel.CableRouter.End[][]{
                {new mods.eln.node.voxel.CableRouter.End(near, top, wz, 0, -1), new mods.eln.node.voxel.CableRouter.End(far + 2, top, wz, 0, 5, true)},
                {new mods.eln.node.voxel.CableRouter.End(edge, top, wz, 0, 5, true), new mods.eln.node.voxel.CableRouter.End(far + 8, top, wz, 0, -1)},
                {new mods.eln.node.voxel.CableRouter.End(far + 8, top, wz, 0, -1), new mods.eln.node.voxel.CableRouter.End(edge, top, wz, 0, 4, true)}};
            for (int k = 0; k < 3; k++) err[k] = mods.eln.node.voxel.CablePlacer.routeForTests(c.level(), ReachToPinCase.SIGNAL, cr[k][0], cr[k][1]).error;
        }

        public void measure(TestContext c) {
            String[] what = {"to a pin past the gap", "from a pin at the edge", "to a pin at the edge"};
            for (int k = 0; k < 3; k++)
                if (gap <= 2) c.check(id() + ": over a " + gap + "-block gap, " + what[k] + ", it routes", err[k] == null, String.valueOf(err[k]));
                else c.check(id() + ": over a three-block gap, " + what[k] + ", it doesn't", err[k] != null, String.valueOf(err[k]));
        }
    }
}
