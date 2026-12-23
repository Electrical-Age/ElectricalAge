package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.Laying;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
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
        cases.add(new ClaimCase());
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
}
