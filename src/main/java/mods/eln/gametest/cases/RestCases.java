package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.Laying;
import mods.eln.node.voxel.CableKitItem;
import mods.eln.node.voxel.CableLinks;
import mods.eln.node.voxel.CableKnees;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.KitItem;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.Rests;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelNodeEntity;
import mods.eln.node.voxel.VoxelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * Cables resting on cables and pipes ([cables] cableRests; Baughn 2026-12-02): laid on a pipe (on pads), across a floor
 * cable, flush on an even-sided cable, with no joint toward what they rest on; and broken into kits when the support goes,
 * on each way it can go (a player, nobody, the whole block), a chain falling with it, and kept where the support stays.
 */
public final class RestCases {
    private RestCases() {
    }

    static final String[] ROWS = {"lay_pipe", "lay_cross_cable", "lay_flush", "lay_flush_edge_high", "lay_flush_edge_low", "break_support_across", "break_whole_across", "lay_flush_past_edge", "off_no_rest", "break_player_pipe", "break_nobody_pipe", "break_creative_pipe",
        "break_support_cable", "break_chain", "break_whole_block", "break_air_neighbour", "keep_other_part", "refuse_into_pad", "refuse_tee_through_rest", "cut_by_device",
        "cut_across_on_solid", "cut_across_under_a_rest", "cut_across_in_the_air", "cut_across_holding_another", "cut_across_frozen", "cut_across_frozen_below", "cut_floor_holding_another", "cut_near_a_lost_rest", "cut_own_rest", "cut_flush_inside",
        "edge_turn_lv", "edge_turn_lv_north", "edge_turn_signal", "edge_turn_signal_north", "edge_turn_hv", "bend_past_cables"};

    public static void addTo(List<TestCase> cases) {
        for (String row : ROWS) cases.add(new Rest(row));
        cases.add(new Timing());
    }

    /**
     * The live router's cost on a room of pipes and floor cables (CablePlacer.space over the level, as a click's
     * replay and a lay read it), rests off and on: logged, not checked (a measure for the route lab's notes).
     */
    static final class Timing implements TestCase {
        String report = "";

        public String id() {
            return "rest_route_timing";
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
            for (int x = 1; x <= 7; x++) {
                place(c, c.at(x, 1, 2), new PipePart(x % 3, new int[]{0, 4 + 4 * (x % 3 == 2 ? 0 : 1), 8, 16, 4 + 4 * (x % 3 == 2 ? 0 : 1), 8}));
                place(c, c.at(x, 1, 4), new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
            }
            for (int z = 1; z <= 5; z++) if (z != 2 && z != 4) place(c, c.at(4, 1, z), new CablePart(VHV, null, 0, new int[]{8, 0, 0, 8, 0, 16}));
            BlockPos a = c.at(1, 1, 1), b = c.at(7, 1, 5);
            var ea = new CableRouter.End(a.getX() * 16L + 4, a.getY() * 16L, a.getZ() * 16L + 4, 0, -1);
            var eb = new CableRouter.End(b.getX() * 16L + 12, b.getY() * 16L, b.getZ() * 16L + 12, 0, -1);
            boolean was = Rests.enabled;
            try {
                for (boolean on : new boolean[]{false, true}) {
                    Rests.enabled = on;
                    var space = CablePlacer.space(c.level());
                    CableRouter.route(space, 2, 1, ea, List.of(), eb, 2000);   // (warm-up)
                    long t0 = System.nanoTime();
                    String err = null;
                    int reps = 10;
                    for (int i = 0; i < reps; i++) err = CableRouter.route(space, 2, 1, ea, List.of(), eb, 2000).error;
                    report += String.format(java.util.Locale.ROOT, "rests %s: %.1f ms a route (%s); ", on ? "on" : "off", (System.nanoTime() - t0) / 1e6 / reps,
                        err == null ? "found" : err);
                }
            } finally {
                Rests.enabled = was;
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": live route cost " + report, true, report);
        }
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), VHV = CablePart.tierOf("Very High Voltage Cable"), SIG = CablePart.tierOf("Signal Cable");

    /**
     * Lay a cable of tier as a player does, with its kit (TestContext.kitClick: start at a, a waypoint at b, b again to
     * finish), with cables resting on supports on or off. a, b: block-local voxels of the block at p; a point on a
     * support (above the floor) is clicked on that block, one on the floor (y 0) on the block below. Null if laid.
     */
    static String lay(TestContext c, BlockPos p, int tier, int[] a, int[] b, boolean rests) {
        return lay(c, p, tier, rests, a, b, b);
    }

    /** lay with these clicks: the start, waypoints, the last twice to finish. */
    static String lay(TestContext c, BlockPos p, int tier, boolean rests, int[]... clicks) {
        boolean was = Rests.enabled;
        Rests.enabled = rests;
        var player = c.player();
        var kit = mods.eln.node.voxel.KitSupply.of(CableKitItem.kit(tier, 1024));
        try {
            for (int[] at : clicks) {
                // (voxels from the block at p, past it too; a point on the floor is clicked on the block under it)
                BlockPos in = p.offset(Math.floorDiv(at[0], 16), 0, Math.floorDiv(at[2], 16));
                BlockPos on = at[1] == 0 ? in.below() : in;
                var hit = net.minecraft.world.phys.Vec3.atLowerCornerOf(p).add(at[0] / 16.0, at[1] / 16.0, at[2] / 16.0);
                if (!c.kitClick(player, kit, on, net.minecraft.core.Direction.UP, hit, false)) return "the click at " + java.util.Arrays.toString(at) + " did nothing";
            }
            return mods.eln.node.voxel.RoutePlacer.active(player.getUUID()) ? "the route is still open" : null;
        } finally {
            CablePlacer.forget(player.getUUID());
            Rests.enabled = was;
        }
    }

    static void place(TestContext c, BlockPos p, VoxelPart part) {
        String err = Laying.place(c.level(), p, part, null);
        if (err != null) throw new IllegalStateException("at " + p.toShortString() + ": " + err);
    }

    /** The cable pieces of tier in these blocks (with their block). */
    static List<CablePart> pieces(TestContext c, int tier, BlockPos... at) {
        List<CablePart> out = new ArrayList<>();
        for (BlockPos p : at) {
            VoxelNode v = c.voxelByEntity(p);
            if (v != null) for (VoxelPart q : v.parts) if (q instanceof CablePart cp && cp.tier == tier) out.add(cp);
        }
        return out;
    }

    /** The cable kits lying round the scene (TestContext.drops, taken away), and their voxels. */
    static int[] kits(TestContext c) {
        int n = 0, voxels = 0;
        for (var s : c.drops(c.at(2, 1, 1), 6))
            if (s.getItem() instanceof CableKitItem) {
                n++;
                voxels += KitItem.lengthForTests(s);
            }
        return new int[]{n, voxels};
    }

    /** Every different cut a device of this name makes, clicked along x (z 8, at height y) in v: the pieces each keeps. */
    static String cutsAlong(TestContext c, VoxelNode v, net.minecraft.world.item.ItemStack stack, int y) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (int x = 0; x <= 16; x++) {
            var cut = mods.eln.node.voxel.DevicePlacer.plan(v, stack, v.freeSlot(), mods.eln.misc.Direction.YN, new double[]{x / 16.0, y / 16.0, 0.5}, c.player()).cut();
            if (cut == null) continue;
            String s = "";
            for (CablePart k : new CablePart[]{cut.a(), cut.b()}) if (k != null) s += java.util.Arrays.toString(k.points) + (k.resting() ? " resting " : " ");
            out.add(s);
        }
        return String.join("; ", out);
    }

    static final class Rest implements TestCase {
        final String row;
        String err = "", note = "";
        /** The edge_turn rows: the block the cable leaves the pipe's top in. */
        BlockPos turn;
        final List<String> fails = new ArrayList<>();

        Rest(String row) {
            this.row = row;
        }

        public String id() {
            return "rest_" + row;
        }

        public int width() {
            return 8;
        }

        void check(boolean ok, String what) {
            if (!ok) fails.add(what);
        }

        public void build(TestContext c) {
            try {
                BlockPos p = c.at(2, 1, 1), q = c.at(3, 1, 1), r = c.at(1, 1, 1);
                switch (row) {
                    case "cut_by_device" -> {
                        // a short LV cable (one pad, in its middle) along an iron pipe's top, then a relay clicked over its
                        // middle: a device never cuts or trims a cable on pads (DevicePlacer: a cut could take its pads and
                        // leave its pieces in mid-air), so no plan cuts it, and placed, the cable is whole and resting
                        place(c, p, new PipePart(0, new int[]{0, 8, 8, 16, 8, 8}));
                        String e = lay(c, p, LV, new int[]{4, 10, 8}, new int[]{12, 10, 8}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        VoxelNode v = c.voxelByEntity(p);
                        check(pieces(c, LV, p).stream().allMatch(CablePart::resting), "laid resting");
                        boolean was = Rests.enabled;
                        Rests.enabled = true;
                        String err;
                        try {
                            var stack = VoxelDeviceCases.desc("Low Voltage Relay").newItemStack();
                            var plan = mods.eln.node.voxel.DevicePlacer.plan(v, stack, v.freeSlot(), mods.eln.misc.Direction.YN, new double[]{0.5, 0.625, 0.5}, c.player());
                            check(plan.cut() == null, "no plan cuts or trims the resting cable: " + plan);
                            err = v.placeAnywhere(stack, mods.eln.misc.Direction.YN, 0.5, 0.625, 0.5, c.player());
                        } finally {
                            Rests.enabled = was;
                        }
                        List<CablePart> left = pieces(c, LV, p);
                        check(left.stream().allMatch(CablePart::resting), "a relay clicked on a resting cable: no piece left in mid-air (" + err + "): " + left.stream().map(x -> x.length() + (x.resting() ? " resting" : " in mid-air")).toList());
                    }
                    case "cut_across_on_solid", "cut_across_under_a_rest", "cut_across_in_the_air", "cut_across_holding_another", "cut_across_frozen", "cut_across_frozen_below" -> {
                        // an LV cable along the floor over a VHV cable in the block below, flush with that block's top: it
                        // rests on it across the face (no pad). Below, the VHV lies in a channel chiselled into stone, or
                        // alone, the LV crossing the air beside it. A signal cable may rest on the LV too, on its top or
                        // hanging on it from below. A relay clicked along the LV cuts it only where all that stays keeps its hold.
                        // "frozen": cut, saved and loaded while the block (or the one below) is out of the simulation, then thawed
                        BlockPos under = p.below();
                        boolean air = row.endsWith("air"), topped = row.endsWith("rest"), holding = row.endsWith("another");
                        if (air) c.level().removeBlock(under, false);
                        else for (int x : holding ? new int[]{7, 9, 13, 15} : new int[]{13, 15}) {
                            String e = mods.eln.node.voxel.ChiselItem.carve(c.player(), c.level(), under, net.minecraft.world.phys.Vec3.atLowerCornerOf(under).add(x / 16.0, 15 / 16.0, 0),
                                net.minecraft.core.Direction.NORTH, 2, mods.eln.node.voxel.ChiselBrush.Shape.TUNNEL, true);
                            if (e != null) throw new IllegalStateException("carve: " + e);
                        }
                        CablePart support = new CablePart(VHV, null, 0, new int[]{14, 14, 0, 14, 14, 16});
                        if (air) {   // (held itself: on a pad over a pipe)
                            place(c, under, new PipePart(0, new int[]{14, 12, 0, 14, 12, 16}));
                            support.rests = new int[]{12, 13, 8, 16, 14, 10, 1};
                        }
                        place(c, under, support);
                        String e = lay(c, p, LV, new int[]{-8, 0, 8}, new int[]{24, 0, 8}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        if (topped) {
                            // a signal cable across it, on a pad on its top, just clear of the relay's body; the pad set by hand
                            // beside the cable, over the stretch the cut takes (one under the cable itself is over a piece
                            // the cut keeps: any cable whose own pads the cut would undermine is in the device's way)
                            CablePart sig = new CablePart(SIG, null, 0, new int[]{14, 2, 2, 14, 2, 14});
                            sig.rests = new int[]{13, 1, 8, 14, 2, 9, 1};
                            place(c, p, sig);
                        }
                        if (holding) {   // a signal cable below it, hanging on it in a channel of its own, where the relay goes
                            CablePart hung = new CablePart(SIG, null, 1, new int[]{8, 16, 0, 8, 16, 16});
                            hung.rests = new int[]{7, 16, 7, 8, 17, 9, 0};
                            place(c, under, hung);
                        }
                        List<CablePart> hanging = pieces(c, SIG, under);
                        check(!holding || hanging.stream().anyMatch(CablePart::resting), "the hung cable is there");
                        List<CablePart> laid = pieces(c, LV, p), over = pieces(c, SIG, p);
                        check(laid.size() == 1 && laid.get(0).resting() && laid.get(0).pads().isEmpty() && laid.get(0).onBlockFace() && laid.get(0).length() == 16,
                            "one piece through the block, resting across the face: " + laid.stream().map(x -> java.util.Arrays.toString(x.points) + java.util.Arrays.toString(x.rests)).toList());
                        check(!topped || over.stream().anyMatch(CablePart::resting), "the signal cable rests on it");
                        VoxelNode v = c.voxelByEntity(p);
                        String cuts = cutsAlong(c, v, VoxelDeviceCases.desc("Low Voltage Relay").newItemStack(), 0);
                        note += cuts;
                        boolean frozen = row.contains("frozen");
                        BlockPos out = row.endsWith("below") ? under : p;
                        var veto = mods.eln.node.NodeBase.simulationVeto;
                        String err;
                        try {
                            if (frozen) {
                                mods.eln.node.NodeBase.simulationVeto = n -> n.coordonate.pos().equals(out);
                                c.voxelByEntity(out).reconnect();
                                check(!c.voxelByEntity(out).isAdded() && c.voxelByEntity(out == p ? under : p).isAdded(), "that block alone is out of the simulation");
                            }
                            err = v.placeAnywhere(VoxelDeviceCases.desc("Low Voltage Relay").newItemStack(), mods.eln.misc.Direction.YN, 0.5, 0.03, 0.5, c.player());
                            if (frozen) c.reload(p);
                        } finally {
                            mods.eln.node.NodeBase.simulationVeto = veto;
                        }
                        if (frozen) c.voxelByEntity(out).reconnect();   // (the thaw)
                        List<CablePart> left = pieces(c, LV, p);
                        note += " placed: " + err + ", " + left.stream().map(x -> java.util.Arrays.toString(x.points) + java.util.Arrays.toString(x.rests)).toList();
                        if (row.endsWith("solid") || frozen) {
                            check(cuts.equals("[0, 0, 8, 2, 0, 8] [14, 0, 8, 16, 0, 8] resting "), "a relay cuts the cable resting across the face, the piece over the VHV cable keeping its rest");
                            check(err == null && left.size() == 2 && left.stream().filter(CablePart::resting).count() == 1, "placed in line");
                            check(left.stream().noneMatch(x -> x.joints.stream().anyMatch(j -> CableLinks.kind(j) == CableLinks.TOUCH)) &&
                                pieces(c, VHV, under).stream().allMatch(x -> x.joints.isEmpty()), "the LV isn't joined to the VHV cable it rests on");
                            check(left.stream().allMatch(x -> x.joints.stream().filter(j -> CableLinks.kind(j) == CableLinks.TERM_ELEMENT).count() == 1)
                                && left.stream().allMatch(x -> x.joints.stream().filter(j -> CableLinks.kind(j) == CableLinks.CONT).count() == 1), "each piece is joined to the relay and to its run: "
                                + left.stream().map(x -> x.joints.stream().map(CableLinks::describe).toList()).toList());
                        } else {
                            check(cuts.isEmpty(), "no cut that leaves a cable without its hold");
                            check(err != null && err.contains(row.endsWith("air") ? "hang in the air" : "Another cable rests on this one"), "refused with the reason");
                            check(left.equals(laid), "the cable is whole");
                        }
                        check(pieces(c, SIG, p).equals(over) && pieces(c, SIG, under).equals(hanging) && pieces(c, VHV, under).size() == 1, "the cables over and under it stay");
                        check(pieces(c, LV, r, q).size() == 2, "so do its pieces in the blocks beside");
                        check(kits(c)[1] == 0, "no cable dropped");
                    }
                    case "cut_floor_holding_another" -> {
                        // an ordinary LV cable on the floor, over a channel in the block below; in it a VHV cable hanging on
                        // the LV: a relay that would cut the LV there is refused, saying why, and the VHV stays (todo #873)
                        BlockPos under = p.below();
                        for (int x : new int[]{7, 9}) {
                            String e = mods.eln.node.voxel.ChiselItem.carve(c.player(), c.level(), under, net.minecraft.world.phys.Vec3.atLowerCornerOf(under).add(x / 16.0, 15 / 16.0, 0),
                                net.minecraft.core.Direction.NORTH, 2, mods.eln.node.voxel.ChiselBrush.Shape.TUNNEL, true);
                            if (e != null) throw new IllegalStateException("carve: " + e);
                        }
                        place(c, p, new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
                        CablePart hung = new CablePart(VHV, null, 1, new int[]{8, 16, 0, 8, 16, 16});
                        hung.rests = new int[]{6, 16, 7, 10, 17, 9, 0};
                        place(c, under, hung);
                        check(!pieces(c, LV, p).get(0).resting() && pieces(c, VHV, under).get(0).resting(), "an ordinary cable, the VHV resting on it");
                        List<CablePart> laid = pieces(c, LV, p);
                        String err = c.voxelByEntity(p).placeAnywhere(VoxelDeviceCases.desc("Low Voltage Relay").newItemStack(), mods.eln.misc.Direction.YN, 0.5, 0.03, 0.5, c.player());
                        note += err;
                        check(err != null && err.contains("Another cable rests on this one"), "refused with the reason");
                        check(pieces(c, LV, p).equals(laid) && pieces(c, VHV, under).equals(List.of(hung)), "both cables stay as they were");
                        check(kits(c)[1] == 0, "no cable dropped");
                    }
                    case "cut_own_rest" -> {
                        // an LV cable resting across the face on a VHV cable that is there only under the stretch a relay takes, not
                        // under the piece the cut leaves of that rest: refused, for that piece's sake (nothing rests on the LV)
                        BlockPos under = p.below();
                        for (int x : new int[]{9, 11}) {
                            String e = mods.eln.node.voxel.ChiselItem.carve(c.player(), c.level(), under, net.minecraft.world.phys.Vec3.atLowerCornerOf(under).add(x / 16.0, 15 / 16.0, 0),
                                net.minecraft.core.Direction.NORTH, 2, mods.eln.node.voxel.ChiselBrush.Shape.TUNNEL, true);
                            if (e != null) throw new IllegalStateException("carve: " + e);
                        }
                        place(c, under, new CablePart(VHV, null, 0, new int[]{10, 14, 0, 10, 14, 16}));
                        CablePart over = new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8});
                        over.rests = new int[]{8, -1, 7, 16, 0, 9, 0};
                        place(c, p, over);
                        check(pieces(c, LV, p).equals(List.of(over)) && over.resting(), "the LV rests on the VHV cable");
                        String err = c.voxelByEntity(p).placeAnywhere(VoxelDeviceCases.desc("Low Voltage Relay").newItemStack(), mods.eln.misc.Direction.YN, 0.5, 0.03, 0.5, c.player());
                        note += err;
                        check(err != null && err.contains("hang in the air"), "refused because the cable's own piece would hang");
                        check(pieces(c, LV, p).equals(List.of(over)), "the cable is whole");
                    }
                    case "cut_near_a_lost_rest" -> {
                        // a signal cable beside whose rest had lost its support already (not settled yet) doesn't refuse a cut
                        // that takes nothing from it
                        place(c, p, new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
                        CablePart sig = new CablePart(SIG, null, 0, new int[]{2, 0, 2, 14, 0, 2});
                        place(c, q, sig);
                        sig.rests = new int[]{4, -1, 1, 6, 0, 3, 0};
                        try {
                            check(c.voxelByEntity(p).lostRestsForTests() == 1, "the signal cable has lost its rest");
                            note += cutsAlong(c, c.voxelByEntity(p), VoxelDeviceCases.desc("Low Voltage Relay").newItemStack(), 0);
                            check(note.contains("[0, 0, 8, "), "the LV can be cut");
                        } finally {
                            sig.rests = new int[0];
                        }
                    }
                    case "cut_flush_inside" -> {
                        // a VHV cable flush on another inside the block (2 voxels up), any device clicked along it: its
                        // pins lie on the floor, so it can't join the cable, and nothing is cut; then an LV and a signal cable
                        place(c, p, new CablePart(VHV, null, 0, new int[]{8, 0, 0, 8, 0, 16}));
                        CablePart top = new CablePart(VHV, null, 0, new int[]{0, 2, 8, 16, 2, 8});
                        top.rests = new int[]{6, 1, 6, 10, 2, 10, 0};
                        place(c, p, top);
                        check(top.resting() && top.pads().isEmpty() && pieces(c, VHV, p).size() == 2, "it lies flush on the other");
                        for (int tier : new int[]{VHV, LV, SIG}) {
                            if (tier != VHV) {
                                VoxelNode v = c.voxelByEntity(p);
                                v.removePart(v.parts.indexOf(top), false);
                                top = new CablePart(tier, null, 0, new int[]{0, 2, 8, 16, 2, 8});
                                top.rests = new int[]{6, 1, tier == LV ? 7 : 8, 10, 2, 9, 0};
                                place(c, p, top);
                            }
                            check(top.resting() && top.pads().isEmpty() && c.voxelByEntity(p).parts.contains(top), "it lies flush on the other");
                            int tried = 0;
                            for (int id : Eln.sixNodeItem.all().keySet()) {
                                var d = Eln.sixNodeItem.getDescriptor(id);
                                if (d == null || !d.placeAnywhere() || d.hasGhostGroup()) continue;
                                tried++;
                                String cuts = cutsAlong(c, c.voxelByEntity(p), d.newItemStack(), 2);
                                check(cuts.isEmpty(), "no device under it cuts it: " + d.name + ": " + cuts);
                            }
                            check(tried > 20, "devices tried: " + tried);
                        }
                    }
                    case "lay_pipe", "break_player_pipe", "break_nobody_pipe", "break_creative_pipe", "break_whole_block", "keep_other_part", "refuse_into_pad", "refuse_tee_through_rest", "break_chain", "off_no_rest" -> {
                        // an iron pipe along x through the middle of the block, an LV cable laid along its top
                        place(c, p, new PipePart(0, new int[]{0, 8, 8, 16, 8, 8}));
                        String e = lay(c, p, LV, new int[]{2, 10, 8}, new int[]{14, 10, 8}, !row.equals("off_no_rest"));
                        if (row.equals("off_no_rest")) {
                            check(e != null || pieces(c, LV, p).stream().noneMatch(CablePart::resting), "with cableRests off nothing is laid resting: " + e);
                            break;
                        }
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        List<CablePart> laid = pieces(c, LV, p);
                        int length = laid.stream().mapToInt(CablePart::length).sum();
                        VoxelNode v = c.voxelByEntity(p);
                        check(!laid.isEmpty() && laid.stream().allMatch(CablePart::resting), "every laid piece rests: " + laid.size());
                        int pads = laid.stream().mapToInt(x -> x.pads().size()).sum();
                        check(pads == 3, "three pads along 12 voxels: " + pads);
                        for (CablePart x : laid)
                            for (int[] pad : x.pads()) check(v.usedIn(pad[0], pad[1], pad[2], pad[3], pad[4], pad[5]), "its pad takes its voxels");
                        String view = VoxelNodeEntity.clientViewCheckForTests(c.level(), p);
                        check(view == null, "the client's view (pads, ground) is the server's: " + view);
                        switch (row) {
                            case "break_player_pipe", "break_nobody_pipe" -> {
                                int i = -1;
                                for (int k = 0; k < v.parts.size(); k++) if (v.parts.get(k) instanceof PipePart) i = k;
                                if (row.equals("break_player_pipe")) v.playerAskToBreakPart(c.player(), i);
                                else v.removePart(i, false);
                                note = "laid " + length;
                                check(pieces(c, LV, p).isEmpty(), "the resting cable broke when the pipe went");
                                int[] k = kits(c);
                                check(k[1] == length, "it dropped as kits of its length: " + k[0] + " kits, " + k[1] + " of " + length + " voxels");
                            }
                            case "break_creative_pipe" -> {
                                // a creative player mines the pipe: it drops nothing, nor does what rested on it
                                int i = -1;
                                for (int k = 0; k < v.parts.size(); k++) if (v.parts.get(k) instanceof PipePart) i = k;
                                int pipe = i;
                                var pl = c.player();
                                c.inGameMode(pl, net.minecraft.world.level.GameType.CREATIVE, () -> v.playerAskToBreakPart(pl, pipe));
                                check(pieces(c, LV, p).isEmpty(), "the resting cable broke when the pipe went");
                                int[] k = kits(c);
                                check(k[0] == 0, "no kits in creative: " + k[0]);
                            }
                            case "break_whole_block" -> {
                                c.level().destroyBlock(p, false);
                                int[] k = kits(c);
                                check(k[1] == length, "the block's resting cable dropped as kits: " + k[1] + " of " + length);
                            }
                            case "break_chain" -> {
                                // a signal cable along the LV (its top at 11: on pads at 12)
                                String e2 = lay(c, p, SIG, new int[]{4, 12, 8}, new int[]{12, 12, 8}, true);
                                if (e2 != null) throw new IllegalStateException("second lay: " + e2);
                                List<CablePart> top = new ArrayList<>(pieces(c, SIG, p));
                                check(!top.isEmpty() && top.stream().allMatch(CablePart::resting), "the second rests on the first");
                                int i = -1;
                                for (int k = 0; k < v.parts.size(); k++) if (v.parts.get(k) instanceof PipePart) i = k;
                                boolean empty = v.removePart(i, false);
                                if (empty) v.removeEmptyBlock();
                                check(pieces(c, LV, p).isEmpty() && pieces(c, SIG, p).isEmpty(), "both fell with the pipe");
                                int total = length + top.stream().mapToInt(CablePart::length).sum(), got = kits(c)[1];
                                check(got == total, "as kits of both lengths: " + got + " of " + total);
                            }
                            case "keep_other_part" -> {
                                // a cable on the floor of the same block taken away: nothing rests on it
                                place(c, p, new CablePart(LV, null, 0, new int[]{0, 0, 2, 16, 0, 2}));
                                int i = -1;
                                for (int k = 0; k < v.parts.size(); k++) if (v.parts.get(k) instanceof CablePart cp && cp.onBlockFace()) i = k;
                                v.removePart(i, false);
                                check(pieces(c, LV, p).size() == laid.size(), "the resting cable stays");
                            }
                            case "refuse_into_pad" -> {
                                // a part where a pad is: one part per voxel
                                int[] pad = laid.get(0).pads().get(0);
                                CablePart into = new CablePart(LV, null, 2, new int[]{pad[0], pad[1], 0, pad[0], pad[1], 16});
                                check(v.canAdd(into) != null, "nothing goes into a pad");
                            }
                            case "refuse_tee_through_rest" -> {
                                // a pipe joined into the pipe up through the cable resting on it: refused; down into the free
                                // space under it: allowed (its join cube no longer frees the resting cable)
                                String up = v.joinError(new PipePart(0, new int[]{12, 8, 8, 12, 16, 8}), 12, 8, 8);
                                String down = v.joinError(new PipePart(0, new int[]{8, 8, 8, 8, 0, 8}), 8, 8, 8);
                                check(up != null, "a tee up through the resting cable is refused");
                                check(down == null, "a tee down into free space is not: " + down);
                            }
                            default -> {
                            }
                        }
                    }
                    case "lay_cross_cable", "break_support_cable" -> {
                        // a floor cable along x through three blocks; an LV cable laid across it, over it
                        for (BlockPos b : new BlockPos[]{r, p, q}) place(c, b, new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
                        List<CablePart> support = pieces(c, LV, r, p, q);
                        String e = lay(c, p, LV, new int[]{8, 0, 2}, new int[]{8, 0, 14}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        List<CablePart> laid = pieces(c, LV, p);
                        laid.removeAll(support);
                        check(laid.stream().anyMatch(CablePart::resting), "it crosses resting on the floor cable: " + laid.size() + " pieces");
                        // no joint either way between the two cables
                        for (CablePart x : laid)
                            for (int[] j : x.joints)
                                for (CablePart s : support) check(!(j.length >= 6 && j[5] == s.id && j[2] == 0 && j[3] == 0 && j[4] == 0
                                    && (CableLinks.kind(j) == CableLinks.CONT || CableLinks.kind(j) == CableLinks.SPLICE || CableLinks.kind(j) == CableLinks.TOUCH)),
                                    "no joint toward the cable it rests on: " + CableLinks.describe(j));
                        VoxelNode v = c.voxelByEntity(p);
                        var a = v.cableAt(8, 0, 4);
                        var b = v.cableAt(1, 0, 8);
                        check(a != null && b != null && a[0] != b[0], "two conductors");
                        if (row.equals("break_support_cable")) {
                            int i = v.parts.indexOf(support.stream().filter(s -> v.parts.contains(s)).findFirst().orElse(null));
                            v.playerAskToBreakPart(c.player(), i);
                            List<CablePart> left = pieces(c, LV, p);
                            check(left.stream().noneMatch(CablePart::resting), "no piece is left resting on the cable taken away");
                            check(kits(c)[0] > 0, "the crossing dropped as kits");
                        }
                    }
                    case "break_air_neighbour" -> {
                        // two pipes a block apart; a cable along the first's top, across the air, onto the second's
                        BlockPos far = q.east();
                        place(c, p, new PipePart(0, new int[]{0, 8, 8, 16, 8, 8}));
                        place(c, far, new PipePart(0, new int[]{0, 8, 8, 16, 8, 8}));
                        String e = lay(c, p, LV, new int[]{6, 10, 8}, new int[]{32 + 10, 10, 8}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        check(pieces(c, LV, p).stream().anyMatch(CablePart::resting), "resting on the first pipe");
                        check(!pieces(c, LV, q).isEmpty() && pieces(c, LV, q).stream().noneMatch(CablePart::resting), "in the air between");
                        int length = pieces(c, LV, p, q).stream().mapToInt(CablePart::length).sum();
                        VoxelNode v = c.voxelByEntity(p);
                        int i = -1;
                        for (int k = 0; k < v.parts.size(); k++) if (v.parts.get(k) instanceof PipePart) i = k;
                        if (v.removePart(i, false)) v.removeEmptyBlock();
                        check(pieces(c, LV, p, q).isEmpty() && !pieces(c, LV, far).isEmpty(), "the air stretch that leaned on the rest fell with it; on the second pipe it stays");
                        int got = kits(c)[1];
                        check(got == length, "as kits of the whole length: " + got + " of " + length);
                    }
                    case "edge_turn_lv", "edge_turn_lv_north", "edge_turn_signal", "edge_turn_signal_north", "edge_turn_hv" -> {
                        // a large alloy pipe low along x; a cable along the edge of its top, then off its side to the floor
                        // beside it (AdventurAgent 2026-12-04: refused as crossing itself, todo #708)
                        for (int x = 2; x <= 6; x++) place(c, c.at(x, 1, 1), new PipePart(2, new int[]{0, 4, 8, 16, 4, 8}));
                        boolean north = row.endsWith("north");
                        int tier = row.contains("signal") ? SIG : row.contains("hv") ? CablePart.tierOf("High Voltage Cable") : LV;
                        String e = lay(c, p, tier, true, new int[]{0, 7, north ? 10 : 6}, new int[]{21, 7, north ? 6 : 10}, new int[]{34, 0, north ? 4 : 12}, new int[]{34, 0, north ? 4 : 12});
                        if (e != null) throw new IllegalStateException("lay: " + e + ", " + mods.eln.node.voxel.KitPreview.lastNoteForTests(c.player().getUUID()));
                        for (int x = 2; x <= 6; x++) {
                            List<CablePart> laid = pieces(c, tier, c.at(x, 1, 1));
                            if (laid.stream().anyMatch(k -> k.face == CableCases.DOWN && k.points[1] == 8) && laid.stream().anyMatch(k -> k.face != CableCases.DOWN)) turn = c.at(x, 1, 1);
                            note += x + ": " + laid.stream().map(k -> k.face + java.util.Arrays.toString(k.points)).toList() + "; ";
                        }
                        check(turn != null, "the cable turns off the pipe's top inside a block: " + note);
                    }
                    case "bend_past_cables" -> {
                        // an HV cable (4 wide) over a block and across one, an old signal cable's end just outside either
                        // corner it may turn at: the bend's outer square would lie on it, so it turns elsewhere (the
                        // router didn't look there, and the lay refused its route: todo #757)
                        place(c, p.east(), new CablePart(SIG, null, 0, new int[]{8, 0, 6, 16, 0, 6}));
                        place(c, p.south(), new CablePart(SIG, null, 0, new int[]{0, 0, 8, 8, 0, 8}));
                        String e = lay(c, p, CablePart.tierOf("High Voltage Cable"), new int[]{8, 0, 8}, new int[]{24, 0, 24}, false);
                        check(e == null, "the route the router finds is laid: " + e + ", " + mods.eln.node.voxel.KitPreview.lastNoteForTests(c.player().getUUID()));
                    }
                    case "lay_flush" -> {
                        // a VHV cable (2 high) on the floor through three blocks, another laid across it: flush on it, no pad
                        for (BlockPos b : new BlockPos[]{r, p, q}) place(c, b, new CablePart(VHV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
                        String e = lay(c, p, VHV, new int[]{8, 0, 2}, new int[]{8, 0, 14}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        List<CablePart> laid = new ArrayList<>(pieces(c, VHV, p));
                        laid.removeIf(CablePart::onBlockFace);
                        check(laid.stream().anyMatch(x -> x.resting() && x.pads().isEmpty() && x.face == CableCases.DOWN), "flush on top: resting, no pad: "
                            + laid.stream().map(x -> x.face + java.util.Arrays.toString(x.rests)).toList());
                    }
                    case "lay_flush_edge_high" -> {
                        // the VHV run against the block's high face (z 12-16), another laid across it into the next block:
                        // the climb comes down on the face (AdventurAgent 2026-12-03: a sag and a band there). (Against the
                        // low face the router climbs elsewhere and spans the air instead: todo.)
                        for (int x = 0; x <= 5; x++) place(c, c.at(x, 1, 1), new CablePart(VHV, null, 0, new int[]{0, 0, 14, 16, 0, 14}));
                        String e = lay(c, p, VHV, new int[]{8, 0, 2}, new int[]{8, 0, 26}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                    }
                    case "lay_flush_edge_low", "break_support_across", "break_whole_across" -> {
                        // rests across a block face (Baughn 2026-12-04): the run against the low face of the block south of
                        // p (z 0-4), crossed from p: the climb's riser stands on the face in p, resting on the run across it
                        // (#702: the router used to climb elsewhere and span the air)
                        for (int x = 0; x <= 5; x++) place(c, c.at(x, 1, 2), new CablePart(VHV, null, 0, new int[]{0, 0, 2, 16, 0, 2}));
                        String e = lay(c, p, VHV, new int[]{8, 0, 4}, new int[]{8, 0, 28}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        List<CablePart> riser = new ArrayList<>();
                        for (CablePart x : pieces(c, VHV, p))
                            for (int i = 0; i + CablePart.REST <= x.rests.length; i += CablePart.REST)
                                if (x.rests[i + 2] >= 16 || x.rests[i + 5] > 16) riser.add(x);
                        check(!riser.isEmpty(), "a piece in the near block rests on the run across the face: "
                            + pieces(c, VHV, p).stream().map(x -> x.face + java.util.Arrays.toString(x.points) + java.util.Arrays.toString(x.rests)).toList());
                        if (row.equals("break_whole_across")) {
                            // (the run's whole block broken: no removePart there, the riser across the face falls all the same)
                            c.level().destroyBlock(c.at(2, 1, 2), false);
                            check(pieces(c, VHV, p).stream().noneMatch(x -> riser.contains(x)), "the riser resting across the face fell with the run's block");
                        }
                        if (row.equals("break_support_across")) {
                            VoxelNode run = c.voxelByEntity(c.at(2, 1, 2));
                            int i = -1;
                            for (int k = 0; k < run.parts.size(); k++)
                                if (run.parts.get(k) instanceof CablePart cp && cp.points[0] == 0 && cp.points[3] == 16) i = k;
                            run.playerAskToBreakPart(c.player(), i);
                            check(pieces(c, VHV, p).stream().noneMatch(x -> riser.contains(x)), "the riser resting across the face fell with the run");
                            check(kits(c)[0] > 0, "as kits");
                        }
                    }
                    case "lay_flush_past_edge" -> {
                        // the run 4 voxels past the face (z 2-6 of the next block): the climb's riser stands just past the
                        // face, against the floor piece before it across the face (AdventurAgent 2026-12-03: bands there)
                        for (int x = 0; x <= 5; x++) place(c, c.at(x, 1, 2), new CablePart(VHV, null, 0, new int[]{0, 0, 4, 16, 0, 4}));
                        String e = lay(c, p, VHV, new int[]{8, 0, 2}, new int[]{8, 0, 26}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                    }
                    default -> throw new IllegalStateException("no row " + row);
                }
            } catch (RuntimeException | java.io.IOException e) {
                err = String.valueOf(e);
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (row.equals("lay_cross_cable") || row.equals("lay_flush")) {
                // a climb over a cable is one lay's own corners: no joint is drawn on it, nor on the cable it crosses
                String marks = "";
                for (BlockPos b : new BlockPos[]{c.at(1, 1, 1), c.at(2, 1, 1), c.at(3, 1, 1), c.at(2, 1, 0), c.at(2, 1, 2)}) {
                    VoxelNode v = c.voxelByEntity(b);
                    if (v != null) for (VoxelPart q : v.parts) if (q instanceof CablePart cp && cp.marks.length > 0) marks += java.util.Arrays.toString(cp.points) + "; ";
                }
                check(marks.isEmpty(), "no joint drawn on the climb: " + marks);
                // and it is drawn as one bend: its 5 pieces (CableKnees picks them out: the old drawing's chain) carry their
                // slices of the route's shape
                VoxelNode mid = c.voxelByEntity(c.at(2, 1, 1));
                java.util.Map<CablePart, CableKnees.Chain> chains = mid == null ? java.util.Map.of() : CableKnees.chains(mid.parts);
                int shaped = 0;
                for (CablePart cp : chains.keySet()) if (cp.shape != null) shaped++;
                check(chains.size() == 5 && shaped == 5, "the climb's 5 pieces carry their shape: " + shaped + " of " + chains.size());
                // (and draw it whole: the lay's own corners are joined, so no end inside the climb is drawn short)
                for (CablePart cp : chains.keySet())
                    check(drawnAsStored(cp, mid.parts), "the climb's piece draws its whole slice: " + java.util.Arrays.toString(cp.points) + " ends " + cp.endsJoined);
            }
            if (turn != null) {
                // the run along the edge and the riser below it are joined: every cable piece here reached by joints from one
                List<CablePart> all = new ArrayList<>();
                for (VoxelPart q : c.voxelByEntity(turn).parts) if (q instanceof CablePart cp) all.add(cp);
                List<CablePart> reached = new ArrayList<>(all.subList(0, 1));
                for (int i = 0; i < reached.size(); i++)
                    for (CablePart o : all) if (!reached.contains(o) && (jointTo(reached.get(i), o) || jointTo(o, reached.get(i)))) reached.add(o);
                check(all.size() > 1 && reached.size() == all.size(), "the pieces round the turn are joined: " + reached.size() + " of " + all.size() + ": " + note);
            }
            if (row.equals("lay_flush_edge_high") || row.equals("lay_flush_past_edge")) {
                // no sag, no band at the face: the climb is drawn as bends in both blocks, the face's riser told where it turns
                String seen = "";
                int chained = 0, shaped = 0;
                for (BlockPos b : new BlockPos[]{c.at(2, 1, 1), c.at(2, 1, 2)}) {
                    VoxelNode v = c.voxelByEntity(b);
                    if (v == null) {
                        check(false, "a block of the climb is there: " + b.toShortString());
                        continue;
                    }
                    for (VoxelPart q : v.parts)
                        if (q instanceof CablePart cp && cp.tier == VHV && !(cp.points[1] == 0 && cp.points[4] == 0 && cp.points[0] == 0 && cp.points[3] == 16)) {
                            seen += b.toShortString() + " " + cp.face + java.util.Arrays.toString(cp.points) + (cp.hang2 != null ? " hung" : "") + " marks " + mods.eln.node.voxel.CableMarks.read(cp.marks) + "; ";
                            check(cp.hang2 == null, "no sag on the climb: " + java.util.Arrays.toString(cp.points));
                            check(drawnAsStored(cp, v.parts), "the climb's piece draws its whole slice (no lay's own end drawn short): "
                                + java.util.Arrays.toString(cp.points) + " ends " + cp.endsJoined);
                            for (var mk : mods.eln.node.voxel.CableMarks.read(cp.marks))
                                if (mk.kind() != mods.eln.node.voxel.CableMarks.KNEE) check(false, "no joint drawn on the climb: " + mk);
                        }
                    java.util.Map<CablePart, CableKnees.Chain> ch = CableKnees.chains(v.parts);
                    chained += ch.size();
                    for (CablePart cp : ch.keySet()) if (cp.shape != null) shaped++;
                }
                // (drawn as bends in both blocks: all 5 pieces, which CableKnees picks out, carry their slices of the shape)
                check(chained == 5 && shaped == 5, "the climb's 5 pieces carry their shape: " + shaped + " of " + chained);
                note += seen;
            }
            c.check(id() + ": " + (fails.isEmpty() ? "all as expected" : fails.get(0)), fails.isEmpty(), String.join("; ", fails) + " " + note);
        }
    }

    /** Has piece a a joint to piece b of its own block? */
    static boolean jointTo(CablePart a, CablePart b) {
        for (int[] j : a.joints)
            if (j.length >= 6 && j[5] == b.id && j[2] == 0 && j[3] == 0 && j[4] == 0
                && (CableLinks.kind(j) == CableLinks.CONT || CableLinks.kind(j) == CableLinks.SPLICE || CableLinks.kind(j) == CableLinks.TOUCH)) return true;
        return false;
    }

    /** Does cp draw its stored slice as it is (VoxelGeometry.drawnSlice: no end drawn short)? */
    static boolean drawnAsStored(CablePart cp, List<VoxelPart> parts) {
        var stored = mods.eln.node.voxel.CableShape.decode(cp.shape);
        var drawn = mods.eln.node.voxel.VoxelGeometry.drawnSlice(cp, parts);
        if (stored == null || drawn == null) return stored == drawn;
        if (stored.chains().size() != drawn.chains().size()) return false;
        for (int k = 0; k < stored.chains().size(); k++) {
            var a = stored.chains().get(k);
            var b = drawn.chains().get(k);
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) if (!java.util.Arrays.equals(a.get(i).c(), b.get(i).c())) return false;
        }
        return true;
    }
}
