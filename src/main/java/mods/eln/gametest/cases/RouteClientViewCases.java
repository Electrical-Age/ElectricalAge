package mods.eln.gametest.cases;

import mods.eln.gametest.Reload;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.voxel.Laying;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.PipeSpec;
import mods.eln.node.voxel.RouteView;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelNodeEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/**
 * The client's route view (router study G2: VoxelNodeEntity.clientVoxels from what a voxel block publishes, never the
 * server's node) against the server's: per voxel block the used voxels, host boxes and wire boxes, and the cable
 * router's Space over the whole area voxel by voxel (solid, blocked, hard, wires: SpaceCheck). Blocks: cables, a device
 * on a face slot with its pins, chips off centre pin to pin, a stair imitated with a cable on its step, a pinned valve
 * on a pipe, a face slot kept for a device this version cannot load. And for pipes (PipeViewCase): pipes of every size and
 * wall, a junction, a burst pipe, fittings, a carved block, a machine's ghosts; the pipe search over both views.
 */
public final class RouteClientViewCases {
    private RouteClientViewCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), SIGNAL = CablePart.tierOf("Signal Cable");

    public static void addTo(List<TestCase> cases) {
        cases.add(new ViewCase());
        cases.add(new PipeViewCase());
    }

    static final class ViewCase implements TestCase {
        final List<BlockPos> blocks = new ArrayList<>();
        String kept = "";

        public String id() {
            return "route_client_view";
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
            var level = c.level();
            var player = c.player();
            // cables, and a NOT chip on the north wall's face slot
            BlockPos a = c.at(1, 1, 1);
            CableCases.host(c, Wp9cCases.NOT, a, Direction.ZN);
            RouteClientClickCases.req(Laying.place(level, a, new CablePart(LV, 0, new int[]{0, 0, 8, 16, 0, 8}), null));
            RouteClientClickCases.req(Laying.place(level, a, new CablePart(SIGNAL, 0, new int[]{0, 0, 13, 16, 0, 13}), null));
            blocks.add(a);
            // two NOT chips off centre, pin to pin, and a signal cable on a pin's contact
            BlockPos b = c.at(4, 1, 1);
            VoxelNode vb = CableCases.ChipsPackedCase.block(c, b);
            vb.createSubBlockAt(mods.eln.Eln.sixNodeItem.getDescriptor(Wp9cCases.NOT).newItemStack(), 6, Direction.YN, -4, 0, 0, player);
            vb.createSubBlockAt(mods.eln.Eln.sixNodeItem.getDescriptor(Wp9cCases.NOT).newItemStack(), 7, Direction.YN, 4, 0, 0, player);
            vb.reconnect();
            blocks.add(b);
            // a stair imitated, a cable on its step
            BlockPos s = c.at(7, 1, 1);
            level.setBlockAndUpdate(s, Blocks.STONE_STAIRS.defaultBlockState());
            RouteClientClickCases.req(Laying.place(level, s, new CablePart(LV, 0, new int[]{0, 8, 4, 16, 8, 4}), null));
            blocks.add(s);
            // a control valve with its pin on a pipe
            BlockPos f = c.at(1, 1, 5);
            FittingPinCases.fit(c, f, 0, "control", true);
            blocks.add(f);
            // a face slot kept: a NOT chip on the floor's face slot, saved and loaded as an id this version doesn't know
            BlockPos k = c.at(4, 1, 5);
            CableCases.host(c, Wp9cCases.NOT, k, Direction.YN);
            RouteClientClickCases.req(Laying.place(level, k, new CablePart(LV, 0, new int[]{0, 0, 12, 16, 0, 12}), null));
            try {
                Reload.node(level, k, t -> {
                    t.putShort("EID" + Direction.YN.getInt(), (short) 32000);
                    return t;
                });
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("reload: " + e);
            }
            VoxelNode vk = c.voxelByEntity(k);
            kept = "kept " + vk.isSideKept(Direction.YN.getInt());
            blocks.add(k);
        }

        public void measure(TestContext c) {
            c.check(id() + ": the face slot is kept", kept.equals("kept true"), kept);
            for (BlockPos p : blocks) {
                String r;
                try {
                    r = VoxelNodeEntity.clientViewCheckForTests(c.level(), p);
                } catch (java.io.IOException e) {
                    r = e.toString();
                }
                c.check(id() + ": client voxels equal the server's at " + p.subtract(c.at(0, 0, 0)).toShortString(), r == null, String.valueOf(r));
            }
            // what is left of the imitated stair is hard (an air run keeps its clearance from it, as from the stair)
            BlockPos st = c.at(7, 1, 1);
            var hb = c.level().getBlockEntity(st) instanceof VoxelNodeEntity ve ? ve.hostBoxes() : java.util.List.<int[]>of();
            boolean hard = !hb.isEmpty() && mods.eln.node.voxel.CablePlacer.space(c.level()).hard(st.getX() * 16L + hb.get(0)[0], st.getY() * 16L + hb.get(0)[1],
                st.getZ() * 16L + hb.get(0)[2], st.getX() * 16L + hb.get(0)[0] + 1, st.getY() * 16L + hb.get(0)[1] + 1, st.getZ() * 16L + hb.get(0)[2] + 1);
            c.check(id() + ": the imitated stair's remains are hard", hard, hb.size() + " host boxes");
            BlockPos lo = c.at(0, 0, 0), hi = c.at(9, 2, 9);
            String r;
            try {
                r = VoxelNodeEntity.clientSpaceCheckForTests(c.level(), lo.getX(), lo.getY(), lo.getZ(), hi.getX(), hi.getY(), hi.getZ());
            } catch (java.io.IOException e) {
                r = e.toString();
            }
            c.check(id() + ": the client's Space equals the server snapshot's, voxel by voxel", r == null, String.valueOf(r));
        }
    }

    /**
     * The same for pipe routes: what the client reads of pipes of every size and wall, a branched one, a burst one, valves
     * and a sensor, a stair with a pipe through its step, a carved block, a machine and its ghosts; and the pipe search
     * between places all over the area, some on the old pipes, finds the same routes over the client's view as the server's.
     */
    static final class PipeViewCase implements TestCase {
        final List<BlockPos> blocks = new ArrayList<>();

        public String id() {
            return "route_client_view_pipes";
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

        void pipe(TestContext c, BlockPos at, PipeSpec spec, int... points) {
            String e = Laying.place(c.level(), at, new PipePart(spec, points), null);
            if (e != null) throw new IllegalStateException(spec + " at " + at.subtract(c.at(0, 0, 0)).toShortString() + ": " + e);
            blocks.add(at);
        }

        public void build(TestContext c) {
            var level = c.level();
            // every size, iron and light alloy, two blocks long
            double[] sizes = java.util.Arrays.copyOf(PipeSpec.SIZES, PipeSpec.SIZES.length + 1);
            sizes[sizes.length - 1] = PipeSpec.XL;
            for (int i = 0; i < sizes.length; i++)
                for (int light = 0; light < 2; light++)
                    for (int x = 0; x < 2; x++) {
                        int h = Math.max(4, (new PipeSpec(sizes[i], light == 1, light == 1).grid() + 1) / 2);
                        pipe(c, c.at(1 + 4 * light + x, 1, 1 + 2 * i - (i == 6 ? 1 : 0)), new PipeSpec(sizes[i], light == 1, light == 1), 0, h, 8, 16, h, 8);
                    }
            // a branch off one: clicked with a kit, from the old pipe to the floor and there again
            BlockPos tee = c.at(2, 1, 3), to = c.at(3, 0, 4);
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.CREATIVE, () -> {
                var kit = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 1024));
                mods.eln.node.voxel.RoutePlacer.forget(c.player().getUUID());
                c.kitClick(c.player(), kit, tee, net.minecraft.core.Direction.UP, net.minecraft.world.phys.Vec3.atLowerCornerOf(tee).add(0.5, 6 / 16.0, 0.5), false);
                for (int i = 0; i < 2; i++) c.kitClick(c.player(), kit, to, false);
                mods.eln.node.voxel.RoutePlacer.forget(c.player().getUUID());
            });
            // a burst pipe
            BlockPos b = c.at(8, 1, 1);
            pipe(c, b, new PipeSpec(1, false, false), 0, 4, 8, 16, 4, 8);
            VoxelNode n = c.voxelByEntity(b);
            JunctionCases.BurstPipe.burst(n, (PipePart) n.parts.get(0));
            // valves with and without their pin, a sensor
            String[] fittings = {"control", "handwheel", "pressure", "new_sensor"};
            for (int i = 0; i < fittings.length; i++) {
                BlockPos f = c.at(10, 1, 1 + 2 * i);
                FittingPinCases.fit(c, f, 0, fittings[i], i == 0);
                blocks.add(f);
            }
            // a stair with a pipe over its step, a block carved open
            BlockPos s = c.at(8, 1, 4), w = c.at(8, 1, 6);
            level.setBlockAndUpdate(s, Blocks.STONE_STAIRS.defaultBlockState());
            pipe(c, s, new PipeSpec(1, false, false), 0, 12, 12, 16, 12, 12);
            level.setBlockAndUpdate(w, Blocks.STONE.defaultBlockState());
            c.player().setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(mods.eln.registry.ElnRegistry.CHISEL.get()));
            for (int k = 0; k < 3; k++)
                mods.eln.node.voxel.ChiselItem.carve(c.player(), level, w, net.minecraft.world.phys.Vec3.atLowerCornerOf(w).add(k * 4 / 16.0, 6 / 16.0, 0.5),
                    net.minecraft.core.Direction.WEST, 4, true);
            c.player().setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            blocks.add(w);
            if (StillPotCases.pot(c, c.at(9, 1, 10)) == null) throw new IllegalStateException("the Still Pot could not be placed");
        }

        public void measure(TestContext c) {
            List<String> kinds = new ArrayList<>();
            for (BlockPos p : blocks) {
                String r;
                try {
                    r = VoxelNodeEntity.clientViewCheckForTests(c.level(), p);
                } catch (java.io.IOException e) {
                    r = e.toString();
                }
                if (c.voxelByEntity(p) instanceof VoxelNode v) for (var q : v.parts) if (!kinds.contains(q.kind())) kinds.add(q.kind());
                c.check(id() + ": what the client reads equals the server's at " + p.subtract(c.at(0, 0, 0)).toShortString(), r == null, String.valueOf(r));
            }
            boolean carved = c.voxelByEntity(c.at(8, 1, 6)) instanceof VoxelNode v && v.carved != null && !v.carved.isEmpty();
            boolean ghost = c.level().getBlockState(c.at(10, 2, 10)).getBlock() instanceof mods.eln.ghost.GhostBlock;
            c.check(id() + ": (pipes, a junction, valves and a sensor, a carved block and a ghost among them)", kinds.size() >= 4 && carved && ghost, kinds + ", carved " + carved + ", ghost " + ghost);
            BlockPos lo = c.at(0, 0, 0), hi = c.at(13, 4, 13);
            String r;
            int same = 0, ok = 0, joined = 0;
            List<String> diff = new ArrayList<>();
            try {
                r = VoxelNodeEntity.clientSpaceCheckForTests(c.level(), lo.getX(), lo.getY(), lo.getZ(), hi.getX(), hi.getY(), hi.getZ());
                RouteView client = VoxelNodeEntity.clientRouteViewForTests(c.level(), lo.getX() - 6, lo.getY() - 3, lo.getZ() - 6, hi.getX() + 6, hi.getY() + 6, hi.getZ() + 6);
                RouteView server = RouteView.snapshot(c.level(), lo.getX() - 6, lo.getY() - 3, lo.getZ() - 6, hi.getX() + 6, hi.getY() + 6, hi.getZ() + 6);
                var rnd = new java.util.Random(5);
                for (int i = 0; i < 60; i++) {
                    long[][] at = new long[2][], join = new long[2][];
                    for (int e = 0; e < 2; e++) {
                        BlockPos o = c.at(rnd.nextInt(14), 1, rnd.nextInt(14));
                        if (rnd.nextInt(3) == 0) o = blocks.get(rnd.nextInt(blocks.size()));
                        at[e] = new long[]{o.getX() * 16L + 8, o.getY() * 16L + 4 + 4 * rnd.nextInt(3), o.getZ() * 16L + 8};
                        // (on an old pipe: joined where it runs)
                        if (c.voxelByEntity(o) instanceof VoxelNode v) for (var q : v.parts) if (q instanceof PipePart pp && join[e] == null)
                            join[e] = at[e] = new long[]{o.getX() * 16L + 8, o.getY() * 16L + pp.points[1], o.getZ() * 16L + pp.points[2]};
                    }
                    int tier = rnd.nextInt(2);
                    var a = new mods.eln.node.voxel.PipeRouter.End(at[0][0], at[0][1], at[0][2], -1);
                    var z = new mods.eln.node.voxel.PipeRouter.End(at[1][0], at[1][1], at[1][2], -1);
                    List<long[]> cr = new ArrayList<>(), sr = new ArrayList<>();
                    String x = mods.eln.node.voxel.PipePlacer.routedForTests(client, tier, a, join[0], List.of(), z, join[1], cr);
                    String y = mods.eln.node.voxel.PipePlacer.routedForTests(server, tier, a, join[0], List.of(), z, join[1], sr);
                    if (x.equals(y) && java.util.Arrays.deepEquals(cr.toArray(), sr.toArray())) same++;
                    else if (diff.size() < 3) diff.add(x + " vs " + y);
                    if (y.startsWith("ok")) ok++;
                    if (y.startsWith("ok") && (join[0] != null || join[1] != null)) joined++;
                }
            } catch (java.io.IOException e) {
                r = e.toString();
            }
            c.check(id() + ": the client's Space equals the server snapshot's, voxel by voxel", r == null, String.valueOf(r));
            c.check(id() + ": the pipe search over the client's view finds the server's routes", same == 60, same + " of 60 the same " + diff);
            c.check(id() + ": (routes found, some joining old pipes)", ok >= 20 && joined >= 8, ok + " found, " + joined + " with a join");
        }
    }
}
