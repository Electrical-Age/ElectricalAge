package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.Laying;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.KitPreview;
import mods.eln.node.voxel.KitSupply;
import mods.eln.node.voxel.RoutePlacer;
import mods.eln.node.voxel.RoutePreviewDriver;
import mods.eln.node.voxel.RouteSync;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The client's preview scheduling, without a client (RoutePreviewDriver on a queue run by hand, the test's own tick
 * count; AdventurAgent pass 7: the tree stalled at 5 states in 8 runs of 10). A route started on an old cable (a
 * branch: its start on the join), then the player looks at nothing for a while (aims that change with no job), then a
 * far aim: the tree grows every idle slice in between, and the far aim is answered from it.
 */
public final class RouteClientGrowthCases {
    private RouteClientGrowthCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable");

    public static void addTo(List<TestCase> cases) {
        cases.add(new GrowthCase(true));
        cases.add(new GrowthCase(false));
    }

    /** A queue the test runs by hand. */
    static final class Queue implements RoutePreviewDriver.Worker {
        final ArrayDeque<Runnable> jobs = new ArrayDeque<>();

        public void execute(Runnable job) {
            jobs.add(job);
        }

        public boolean idle() {
            return jobs.isEmpty();
        }

        boolean runOne() {
            Runnable r = jobs.poll();
            if (r == null) return false;
            r.run();
            return true;
        }
    }

    static final class GrowthCase implements TestCase {
        final boolean branch;
        final List<String[]> rows = new ArrayList<>();

        GrowthCase(boolean branch) {
            this.branch = branch;
        }

        public String id() {
            return "route_client_growth_" + (branch ? "from_cable" : "from_floor");
        }

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        public int floorDepth() {
            return 24;
        }

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.CREATIVE, () -> clicks(c));
        }

        void clicks(TestContext c) {
            var level = c.level();
            var p = c.player();
            var up = Direction.UP;
            RoutePlacer.forget(p.getUUID());
            KitPreview.forget(p.getUUID());
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, mods.eln.node.voxel.CableKitItem.kit(LV, 16 * 60));
            var kit = KitSupply.of(p.getMainHandItem());
            Queue q = new Queue();
            RoutePreviewDriver d = RoutePreviewDriver.forTests(UUID.randomUUID(), q);
            d.debug = true;   // (the answers carry the search's figures)
            d.sliceMs = 60_000;   // (a slice is its 20000 states, however slow the machine)
            try {
                // a wall across the floor with a gap at its far end, so the far aim isn't straight on
                for (int z = 0; z < 20; z++) for (int y = 1; y <= 2; y++) level.setBlockAndUpdate(c.at(10, y, z), Blocks.STONE.defaultBlockState());
                BlockPos s = c.at(3, 0, 3);
                Vec3 hs = Vec3.atLowerCornerOf(s).add(0.5, 1, 0.5);
                if (branch) {   // (an old cable along x through the start's block: the start is a branch, on its join)
                    Laying.place(level, s.above(), new CablePart(LV, 0, new int[]{0, 0, 8, 16, 0, 8}), null);
                    hs = Vec3.atLowerCornerOf(s.above()).add(0.5, 1.01 / 16, 0.5);
                    c.kitClick(p, kit, s.above(), up, hs, false);
                } else c.kitClick(p, kit, s, up, hs, false);
                RouteSync.PlanState ps = RouteSync.stateForTests(p.getUUID());
                rows.add(new String[]{"the route started" + (branch ? " on the cable (a join)" : ""), ps.active() + " " + (ps.startJoin() != null), "true " + branch});
                long tick = 100;
                // the start's own aim ("That's the start"), then looking at nothing: aims that change with no job
                BlockHitResult atStart = new BlockHitResult(hs, up, branch ? s.above() : s, false);
                d.tick(level, p, atStart, ps, new RoutePlacer.Click(ps.start(), ps.startJoin(), false, false, null), tick++);
                List<Integer> seen = new ArrayList<>();
                for (int i = 0; i < 16; i++) {
                    if (i % 3 == 1) d.tick(level, p, null, ps, null, tick++);   // (a miss: no job)
                    if (!q.runOne()) break;
                    seen.add(d.treeStates());
                }
                // (each slice after the first jobs adds its 20000 states, to the cap: the count, not the time)
                int full = 0;
                for (int i = 1; i < seen.size(); i++)
                    if (seen.get(i) - seen.get(i - 1) == 20_000) full++;
                rows.add(new String[]{"the tree grows a full slice every idle slice between aims, to its growth cap", (full >= 7 && seen.contains(150_000)) + " " + seen,
                    "true"});
                // a far aim, past the wall
                BlockPos far = c.at(16, 0, 6);
                Vec3 hf = Vec3.atLowerCornerOf(far).add(0.5, 1, 0.5);
                long[][] join = new long[1][];
                CableRouter.End at = CablePlacer.endAtForTests(level, far, up, hf, false, join, LV);
                d.tick(level, p, new BlockHitResult(hf, up, far, false), ps, new RoutePlacer.Click(at, null, false, false, null), tick++);
                RoutePreviewDriver.Shown shown = null;
                for (int i = 0; i < 40 && shown == null; i++) {
                    if (!q.runOne()) break;
                    RoutePreviewDriver.Shown sh = d.latest();
                    if (sh != null && at.equals(sh.aim())) shown = sh;
                }
                String note = shown == null ? "none" : shown.ok() + " " + shown.message() + " | " + shown.note();
                rows.add(new String[]{"the far aim previews a route", note, "true Cable:"});
                rows.add(new String[]{"... answered from the tree (not by its own search)", String.valueOf(shown != null && shown.note() != null
                    && shown.note().contains("after:") && !shown.note().substring(shown.note().indexOf("after:")).contains("last not answered")) + " " + note, "true"});
            } finally {
                d.close();
                RoutePlacer.forget(p.getUUID());
                KitPreview.forget(p.getUUID());
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].startsWith(r[2]), r[1]);
        }
    }
}
