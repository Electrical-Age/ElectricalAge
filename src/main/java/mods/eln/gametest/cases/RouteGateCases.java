package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.PipeKitItem;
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
 * (the old check let both through).
 */
public final class RouteGateCases {
    private RouteGateCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), MV = CablePart.tierOf("Medium Voltage Cable");

    public static void addTo(List<TestCase> cases) {
        cases.add(new GateCase());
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
            p.setGameMode(GameType.ADVENTURE);
            rows.add(new String[]{"by a player who may not build", CablePlacer.validatedForTests(c.level(), p, LV, ea, List.of(), eb, straight), "you may not build"});
            p.setGameMode(GameType.CREATIVE);
            c.level().setBlockAndUpdate(c.at(4, 1, 1), Blocks.STONE.defaultBlockState());
            rows.add(new String[]{"through a block", CablePlacer.validatedForTests(c.level(), p, LV, ea, List.of(), eb, straight), "the route doesn't fit"});
            // laying: a stair imitated by a voxel block (a cable laid on its step), then a piece through its step
            BlockPos st = c.at(2, 1, 4);
            c.level().setBlockAndUpdate(st, Blocks.STONE_STAIRS.defaultBlockState());
            String first = PipeKitItem.place(c.level(), st, new CablePart(LV, 0, new int[]{0, 8, 4, 16, 8, 4}), null);
            CablePart through = new CablePart(LV, 0, new int[]{0, 0, 12, 16, 0, 12});
            rows.add(new String[]{"stair: the first cable on its step lays", String.valueOf(first), "null"});
            rows.add(new String[]{"stair: a piece through its step, old check", String.valueOf(CablePlacer.layCheckForTests(c.level(), st, through, null)), "null"});
            rows.add(new String[]{"stair: a piece through its step, routed", String.valueOf(CablePlacer.layCheckForTests(c.level(), st, through, List.of())), "something is in the way"});
            // an LV cable in a voxel block, an MV piece lying over its end, touching it
            BlockPos vb = c.at(6, 1, 4);
            PipeKitItem.place(c.level(), vb, new CablePart(LV, 0, new int[]{0, 0, 8, 8, 0, 8}), null);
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
}
