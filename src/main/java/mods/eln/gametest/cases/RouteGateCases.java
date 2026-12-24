package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.Laying;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.PipePlacer;
import mods.eln.node.voxel.PipeRouter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/**
 * The server's gate for a cable route it may not have searched itself (router study G1: CablePlacer.validated, then
 * Laying.check's strict piece check, VoxelNode.canAddRouted). A route replayed by the router's rule from the plan's
 * start to its end is accepted with its length recomputed; refused: through a block, ending elsewhere, longer than a
 * full kit, reaching an unloaded block, a player who may not build there. Laying: a piece through what is left of an
 * imitated stair, or over an old cable of another tier it only touches, is refused unless it joins that cable there
 * (the old check let both through). And the same gate for a pipe route (PipePlacer.validated).
 */
public final class RouteGateCases {
    private RouteGateCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), MV = CablePart.tierOf("Medium Voltage Cable");

    public static void addTo(List<TestCase> cases) {
        cases.add(new GateCase());
        cases.add(new ClaimCase());
        cases.add(new PipeGateCase());
    }

    /** The block a test's claim refuses placements in (null: none). */
    static volatile BlockPos refuseAt;
    private static boolean listening;

    /**
     * A claim (a listener cancelling the placement event in one block, as claim and protection mods do) over a block a
     * route lays into: the lay is refused, saying where, and nothing is left laid; without the claim it lays.
     */
    static final class ClaimCase implements TestCase {
        String refused = "", laid = "";
        boolean nothingLeft;

        public String id() {
            return "route_gate_claims";
        }

        public int width() {
            return 10;
        }

        public void build(TestContext c) {
            c.inGameMode(c.player(), GameType.CREATIVE, () -> clicks(c));
        }

        void clicks(TestContext c) {
            if (!listening) {
                listening = true;
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent.class, e -> {
                    if (e.getPos().equals(refuseAt)) e.setCanceled(true);
                });
            }
            var p = c.player();
            var up = net.minecraft.core.Direction.UP;
            mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
            mods.eln.node.voxel.KitPreview.forget(p.getUUID());
            var kit = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(LV, 16 * 30));
            BlockPos a = c.at(1, 0, 1), b = c.at(6, 0, 1);
            net.minecraft.world.phys.Vec3 ha = net.minecraft.world.phys.Vec3.atLowerCornerOf(a).add(0.5, 1, 0.5), hb = net.minecraft.world.phys.Vec3.atLowerCornerOf(b).add(0.5, 1, 0.5);
            try {
                refuseAt = c.at(3, 1, 1);
                mods.eln.node.voxel.KitPreview.clearNoteForTests(p.getUUID());
                c.kitClick(p, kit, a, up, ha, false);
                c.kitClick(p, kit, b, up, hb, false);
                c.kitClick(p, kit, b, up, hb, false);
                refused = String.valueOf(mods.eln.node.voxel.KitPreview.lastNoteForTests(p.getUUID()));
                nothingLeft = !(c.level().getBlockEntity(c.at(2, 1, 1)) instanceof mods.eln.node.voxel.VoxelNodeEntity);
                refuseAt = null;
                c.kitClick(p, kit, b, up, hb, false);
                laid = "active " + mods.eln.node.voxel.RoutePlacer.active(p.getUUID()) + ", "
                    + (c.level().getBlockEntity(c.at(3, 1, 1)) instanceof mods.eln.node.voxel.VoxelNodeEntity ? "laid" : "nothing laid");
            } finally {
                refuseAt = null;
                mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
                mods.eln.node.voxel.KitPreview.forget(p.getUUID());
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": a claim over a block of the route refuses the lay, saying where", refused.startsWith("Can't lay: you may not build at"), refused);
            c.check(id() + ": nothing of the refused route is left", nothingLeft, "");
            c.check(id() + ": without the claim the route lays", laid.equals("active false, laid"), laid);
        }
    }

    static final class GateCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();   // {what, got, expected prefix}

        public String id() {
            return "route_gate_refusals";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public void build(TestContext c) {
            c.inGameMode(c.player(), GameType.CREATIVE, () -> check(c));
        }

        void check(TestContext c) {
            BlockPos a = c.at(1, 1, 1), b = c.at(6, 1, 1);
            long y = a.getY() * 16L, z = a.getZ() * 16L + 8;
            CableRouter.End ea = new CableRouter.End(a.getX() * 16L + 8, y, z, 0, -1), eb = new CableRouter.End(b.getX() * 16L + 8, y, z, 0, -1);
            List<CableRouter.Step> straight = List.of(new CableRouter.Step(ea.x(), y, z, 0, false), new CableRouter.Step(eb.x(), y, z, 0, false));
            var p = c.player();
            rows.add(new String[]{"a straight route on the floor", CablePlacer.validatedForTests(c.level(), p, LV, ea, List.of(), eb, straight), "ok 80"});
            rows.add(new String[]{"ending elsewhere than the plan's end", CablePlacer.validatedForTests(c.level(), p, LV, ea, List.of(),
                new CableRouter.End(eb.x() + 16, y, z, 0, -1), straight), "the route doesn't fit"});
            List<CableRouter.Step> longer = new ArrayList<>();
            for (int i = 0; i < 600; i++) longer.add(new CableRouter.Step(ea.x() + (i % 2) * 2, y, z, 0, false));
            rows.add(new String[]{"longer than a full kit", CablePlacer.validatedForTests(c.level(), p, LV, ea, List.of(), eb, longer), "the route is longer"});
            CableRouter.End far = new CableRouter.End(ea.x() + 16 * 100_000, y, z, 0, -1), farB = new CableRouter.End(far.x() + 32, y, z, 0, -1);
            rows.add(new String[]{"in an unloaded chunk", CablePlacer.validatedForTests(c.level(), p, LV, far, List.of(), farB,
                List.of(new CableRouter.Step(far.x(), y, z, 0, false), new CableRouter.Step(farB.x(), y, z, 0, false))), "part of the route isn't loaded"});
            c.inGameMode(p, GameType.ADVENTURE, () -> rows.add(new String[]{"by a player who may not build",
                CablePlacer.validatedForTests(c.level(), p, LV, ea, List.of(), eb, straight), "you may not build"}));
            // (a cable in the world's top block layer, on a floor; in its bottom one, along a wall: past them nothing is ever loaded)
            for (boolean top : new boolean[]{true, false}) {
                BlockPos in = new BlockPos(a.getX(), top ? c.level().getMaxY() : c.level().getMinY(), a.getZ());
                java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> was = new java.util.LinkedHashMap<>();
                for (int x = 0; x <= 2; x++)
                    for (BlockPos q : new BlockPos[]{in.offset(x, 0, 0), top ? in.offset(x, -1, 0) : in.offset(x, 0, -1)}) {
                        was.put(q, c.level().getBlockState(q));
                        c.level().setBlockAndUpdate(q, (q.getY() == in.getY() && q.getZ() == in.getZ() ? Blocks.AIR : Blocks.STONE).defaultBlockState());
                    }
                int f = top ? 0 : 2;
                long ty = in.getY() * 16L + (top ? 0 : 8), tz = in.getZ() * 16L + (top ? 8 : 0);
                CableRouter.End ta = new CableRouter.End(ea.x(), ty, tz, f, -1), tb = new CableRouter.End(ea.x() + 32, ty, tz, f, -1);
                rows.add(new String[]{"in the world's " + (top ? "top" : "bottom") + " block layer", CablePlacer.validatedForTests(c.level(), p, LV, ta, List.of(), tb,
                    List.of(new CableRouter.Step(ta.x(), ty, tz, f, false), new CableRouter.Step(tb.x(), ty, tz, f, false))), "ok 32"});
                was.forEach((q, st) -> c.level().setBlockAndUpdate(q, st));
            }
            c.level().setBlockAndUpdate(c.at(4, 1, 1), Blocks.STONE.defaultBlockState());
            rows.add(new String[]{"through a block", CablePlacer.validatedForTests(c.level(), p, LV, ea, List.of(), eb, straight), "the route doesn't fit"});
            // laying: a stair imitated by a voxel block (a cable laid on its step), then a piece through its step
            BlockPos st = c.at(2, 1, 4);
            c.level().setBlockAndUpdate(st, Blocks.STONE_STAIRS.defaultBlockState());
            String first = Laying.place(c.level(), st, new CablePart(LV, 0, new int[]{0, 8, 4, 16, 8, 4}), null);
            CablePart through = new CablePart(LV, 0, new int[]{0, 0, 12, 16, 0, 12});
            rows.add(new String[]{"stair: the first cable on its step lays", String.valueOf(first), "null"});
            rows.add(new String[]{"stair: a piece through its step, old check", String.valueOf(CablePlacer.layCheckForTests(c.level(), st, through, null)), "null"});
            rows.add(new String[]{"stair: a piece through its step, routed", String.valueOf(CablePlacer.layCheckForTests(c.level(), st, through, List.of())), "something is in the way"});
            // an LV cable in a voxel block, an MV piece lying over its end, touching it
            BlockPos vb = c.at(6, 1, 4);
            Laying.place(c.level(), vb, new CablePart(LV, 0, new int[]{0, 0, 8, 8, 0, 8}), null);
            CablePart over = new CablePart(MV, 0, new int[]{6, 0, 8, 16, 0, 8});
            long[] join = {vb.getX() * 16L + 8, vb.getY() * 16L, vb.getZ() * 16L + 8};
            rows.add(new String[]{"over an old cable it touches, old check", String.valueOf(CablePlacer.layCheckForTests(c.level(), vb, over, null)), "null"});
            rows.add(new String[]{"over an old cable it touches, routed", String.valueOf(CablePlacer.layCheckForTests(c.level(), vb, over, List.of())), "something is in the way"});
            rows.add(new String[]{"over an old cable it joins there, routed", String.valueOf(CablePlacer.layCheckForTests(c.level(), vb, over, List.of(join))), "null"});
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].startsWith(r[2]), r[1]);
        }
    }

    /**
     * The gate for a pipe route: what the search found is accepted as it is, its length recomputed, whether it stands
     * free, starts on an old pipe, ends on one, or both; refused: ended elsewhere, too long, over an unloaded block, by a
     * player who may not build there (a click of that player's too), with a block on it since, or the pipe it joined gone.
     */
    static final class PipeGateCase implements TestCase {
        /** What, what the gate said, and what it must say (exactly, or its beginning if it ends in "..."). */
        final List<String[]> rows = new ArrayList<>();

        public String id() {
            return "route_gate_pipes";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public int floorDepth() {
            return 10;
        }

        public void build(TestContext c) {
            c.inGameMode(c.player(), GameType.CREATIVE, () -> check(c));
        }

        /** A free end in the middle of block (x, 1, z), along the floor, dx voxels on. */
        static PipeRouter.End floor(TestContext c, int x, int z, int dx) {
            BlockPos p = c.at(x, 1, z);
            return new PipeRouter.End(p.getX() * 16L + 8 + dx, p.getY() * 16L + 4, p.getZ() * 16L + 8, -1);
        }

        static long[] at(PipeRouter.End e) {
            return new long[]{e.x(), e.y(), e.z()};
        }

        /** The search's route is found, taken by the gate as found, and is what (its beginning); its raw points. */
        List<long[]> found(TestContext c, String what, String is, PipeRouter.End a, long[] ja, List<PipeRouter.End> wps, PipeRouter.End b, long[] jb) {
            List<long[]> raw = new ArrayList<>();
            String routed = PipePlacer.routedForTests(c.level(), 0, a, ja, wps, b, jb, raw);
            rows.add(new String[]{what + ", found", routed, is + "..."});
            rows.add(new String[]{what + ", as found", gate(c, a, ja, wps, b, jb, raw), routed});
            return raw;
        }

        static String gate(TestContext c, PipeRouter.End a, long[] ja, List<PipeRouter.End> wps, PipeRouter.End b, long[] jb, List<long[]> raw) {
            return PipePlacer.validatedForTests(c.level(), c.player(), 0, a, ja, wps, b, jb, raw);
        }

        void check(TestContext c) {
            var p = c.player();
            PipeRouter.End a = floor(c, 1, 1, 0), b = floor(c, 6, 1, 0), w = floor(c, 3, 3, 0);
            List<long[]> raw = found(c, "along the floor", "ok 80 ", a, null, List.of(), b, null);
            List<long[]> by = found(c, "by a waypoint", "ok 144 ", a, null, List.of(w), b, null);
            found(c, "over its own first leg", "ok 248 ", a, null, List.of(b, floor(c, 6, 4, 0), floor(c, 3, 4, 0)), floor(c, 3, 0, 0), null);
            rows.add(new String[]{"past its waypoint", gate(c, a, null, List.of(w), b, null, raw), "the route doesn't fit there now (misses waypoint 1)"});
            rows.add(new String[]{"with a waypoint taken back since", gate(c, a, null, List.of(), b, null, by), by.isEmpty() ? "" : "ok 144 ..."});
            rows.add(new String[]{"ending elsewhere than the plan's end", gate(c, a, null, List.of(), floor(c, 7, 1, 0), null, raw), "the route doesn't fit there now (doesn't reach the end)"});
            rows.add(new String[]{"none", gate(c, a, null, List.of(), b, null, List.of()), "no route"});
            List<long[]> longer = new ArrayList<>(), points = new ArrayList<>();
            for (int i = 0; i < 1100; i++) longer.add(new long[]{a.x() + i % 2 * 16, a.y(), a.z()});
            for (int i = 0; i < 4200; i++) points.add(new long[]{a.x() + i % 2, a.y(), a.z()});
            rows.add(new String[]{"1100 blocks long", gate(c, a, null, List.of(), b, null, longer), "the route is too long"});
            rows.add(new String[]{"of 4200 points", gate(c, a, null, List.of(), b, null, points), "the route is too long"});
            long far = 16 * 100_000;
            PipeRouter.End fa = new PipeRouter.End(a.x() + far, a.y(), a.z(), -1), fb = new PipeRouter.End(b.x() + far, b.y(), b.z(), -1);
            rows.add(new String[]{"in an unloaded chunk", gate(c, fa, null, List.of(), fb, null, List.of(at(fa), at(fb))), "part of the route isn't loaded"});
            // (what a client may send: each refused before its blocks are looked at one by one, which for the diagonal, were they loaded, are 39 million)
            long f = 1L << 62;
            rows.add(new String[]{"to the far end of the world", gate(c, a, null, List.of(), b, null, List.of(at(a), new long[]{Long.MAX_VALUE, a.y(), a.z()},
                new long[]{Long.MIN_VALUE, a.y(), a.z()})), "part of the route isn't loaded"});
            rows.add(new String[]{"far out, where a double can't tell its points apart", gate(c, a, null, List.of(), b, null, List.of(new long[]{f, f, f},
                new long[]{f + 200, f + 200, f + 200})), "part of the route isn't loaded"});
            rows.add(new String[]{"diagonally through 340 blocks each way", gate(c, a, null, List.of(), b, null, List.of(at(a), new long[]{a.x() + 5440, a.y() + 5440, a.z() + 5440})),
                "the route doesn't fit there now (a gap between steps)"});
            c.inGameMode(p, GameType.ADVENTURE, () -> {
                rows.add(new String[]{"by a player who may not build", gate(c, a, null, List.of(), b, null, raw), "you may not build at " + c.at(1, 1, 1).toShortString()});
                rows.add(new String[]{"a click of a player who may not build", clicked(c), "Can't lay: you may not build at " + c.at(1, 1, 1).toShortString() + "..."});
            });
            rows.add(new String[]{"a click of one who may", clicked(c), "null"});
            rows.add(new String[]{"with a pipe laid there since", gate(c, a, null, List.of(), b, null, raw), "the route doesn't fit there now (something is in the way)"});
            for (int x = 1; x <= 6; x++) c.level().removeBlock(c.at(x, 1, 1), false);
            rows.add(new String[]{"with that pipe gone again", gate(c, a, null, List.of(), b, null, raw), "ok 80 ..."});
            c.level().setBlockAndUpdate(c.at(4, 1, 1), Blocks.STONE.defaultBlockState());
            rows.add(new String[]{"with a block on it since", gate(c, a, null, List.of(), b, null, raw), "the route doesn't fit there now (something is in the way)"});

            // (what lies past the world's top and bottom is never loaded, and nothing a route needs)
            for (boolean top : new boolean[]{true, false}) {
                long y = (top ? c.level().getMaxY() : c.level().getMinY()) * 16L + 8;
                PipeRouter.End ea = new PipeRouter.End(a.x(), y, a.z(), -1), eb = new PipeRouter.End(b.x(), y, b.z(), -1);
                BlockPos in = BlockPos.containing(ea.x() / 16.0, y / 16.0, ea.z() / 16.0);
                java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> was = new java.util.HashMap<>();
                for (int x = 0; x <= 5; x++) {
                    was.put(in.offset(x, 0, 0), c.level().getBlockState(in.offset(x, 0, 0)));
                    c.level().setBlockAndUpdate(in.offset(x, 0, 0), Blocks.AIR.defaultBlockState());
                }
                rows.add(new String[]{"along the world's " + (top ? "top" : "bottom"), gate(c, ea, null, List.of(), eb, null, List.of(at(ea), at(eb))), "ok 80 ..."});
                was.forEach((q, st) -> c.level().setBlockAndUpdate(q, st));
            }

            // an old pipe along the floor at z 7, from block 1 to the middle of block 5
            PipeRouter.End o1 = floor(c, 1, 7, 0), o2 = floor(c, 5, 7, 0);
            rows.add(new String[]{"the old pipe", String.valueOf(PipePlacer.lay(c.level(), 0, List.of(at(o1), at(o2)), null)), "null"});
            PipeRouter.End mid = floor(c, 3, 7, 0), near = floor(c, 5, 7, -4), beyond = floor(c, 8, 7, 0), side = floor(c, 3, 4, 0), other = floor(c, 1, 4, 0);
            List<long[]> from = found(c, "from an old pipe", "ok 48 ", mid, at(mid), List.of(), side, null);
            List<long[]> on = found(c, "on from just short of an old pipe's end, cut there", "ok 48 [" + java.util.Arrays.toString(at(o2)), near, at(near), List.of(), beyond, null);
            rows.add(new String[]{"which the search began where it was clicked", on.isEmpty() ? "" : java.util.Arrays.toString(on.get(0)), java.util.Arrays.toString(at(near))});
            List<long[]> to = found(c, "onto an old pipe", "ok 48 ", side, null, List.of(), mid, at(mid));
            PipeRouter.End j1 = floor(c, 2, 7, 0);
            List<long[]> both = found(c, "from an old pipe back onto it", "ok 112 ", j1, at(j1), List.of(floor(c, 2, 4, 0)), floor(c, 3, 7, 0), at(mid));
            rows.add(new String[]{"along inside an old pipe", gate(c, near, at(near), List.of(), o2, at(o2), List.of(at(near), at(o2))), "That path is already laid"});
            // (back across it four voxels from the join, where its voxels are free for the route that leaves it)
            long[] o = at(mid);
            PipeRouter.End over = new PipeRouter.End(o[0] + 4, o[1], o[2] + 4, -1);
            rows.add(new String[]{"from an old pipe and back across it beside the join", gate(c, mid, o, List.of(), over, null, List.of(o, new long[]{o[0], o[1], o[2] - 4},
                new long[]{o[0] + 4, o[1], o[2] - 4}, at(over))), "the route doesn't fit there now (it crosses the pipe it joins)"});
            rows.add(new String[]{"from an old pipe across it again", gate(c, mid, at(mid), List.of(), floor(c, 3, 9, 0), null,
                List.of(at(mid), at(floor(c, 3, 6, 0)), at(floor(c, 4, 6, 0)), at(floor(c, 4, 9, 0)), at(floor(c, 3, 9, 0)))), "the route doesn't fit there now (something is in the way)"});
            rows.add(new String[]{"on an old pipe, with no join there", gate(c, mid, null, List.of(), side, null, from), "the route doesn't fit there now (something is in the way)"});
            for (int x = 1; x <= 5; x++) c.level().removeBlock(c.at(x, 1, 7), false);
            rows.add(new String[]{"from an old pipe gone since", gate(c, mid, at(mid), List.of(), side, null, from), "Can't join at the start: ..."});
            rows.add(new String[]{"onto an old pipe gone since", gate(c, side, null, List.of(), mid, at(mid), to), "Can't join there: ..."});
            rows.add(new String[]{"between old pipes gone since", gate(c, j1, at(j1), List.of(floor(c, 2, 4, 0)), mid, at(mid), both), "Can't join at the start: ..."});
        }

        /** The player's kit clicks for the route along the floor: the last one's note ("null": laid). */
        static String clicked(TestContext c) {
            var p = c.player();
            var up = net.minecraft.core.Direction.UP;
            var kit = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 16 * 16));
            PipePlacer.forget(p.getUUID());
            mods.eln.node.voxel.KitPreview.clearNoteForTests(p.getUUID());
            try {
                for (int x : new int[]{1, 6, 6}) c.kitClick(p, kit, c.at(x, 0, 1), up, net.minecraft.world.phys.Vec3.atLowerCornerOf(c.at(x, 0, 1)).add(0.5, 1, 0.5), false);
                return String.valueOf(mods.eln.node.voxel.KitPreview.lastNoteForTests(p.getUUID()));
            } finally {
                PipePlacer.forget(p.getUUID());
            }
        }

        public void measure(TestContext c) {
            for (String[] r : rows)
                c.check(id() + ": " + r[0], r[2].endsWith("...") ? r[1].startsWith(r[2].substring(0, r[2].length() - 3)) : r[1].equals(r[2]), r[1] + " / " + r[2]);
        }
    }
}
