package mods.eln.gametest.cases;

import mods.eln.gametest.Reload;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.PipeKitItem;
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
 * on a pipe, a face slot kept for a device this version cannot load.
 */
public final class RouteClientViewCases {
    private RouteClientViewCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), SIGNAL = CablePart.tierOf("Signal Cable");

    public static void addTo(List<TestCase> cases) {
        cases.add(new ViewCase());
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
            var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            // cables, and a NOT chip on the north wall's face slot
            BlockPos a = c.at(1, 1, 1);
            CableCases.host(c, Wp9cCases.NOT, a, Direction.ZN);
            req(PipeKitItem.place(level, a, new CablePart(LV, 0, new int[]{0, 0, 8, 16, 0, 8}), null));
            req(PipeKitItem.place(level, a, new CablePart(SIGNAL, 0, new int[]{0, 0, 13, 16, 0, 13}), null));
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
            req(PipeKitItem.place(level, s, new CablePart(LV, 0, new int[]{0, 8, 4, 16, 8, 4}), null));
            blocks.add(s);
            // a control valve with its pin on a pipe
            BlockPos f = c.at(1, 1, 5);
            FittingPinCases.fit(c, f, 0, "control", true);
            blocks.add(f);
            // a face slot kept: a NOT chip on the floor's face slot, saved and loaded as an id this version doesn't know
            BlockPos k = c.at(4, 1, 5);
            CableCases.host(c, Wp9cCases.NOT, k, Direction.YN);
            req(PipeKitItem.place(level, k, new CablePart(LV, 0, new int[]{0, 0, 12, 16, 0, 12}), null));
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

        static void req(String err) {
            if (err != null) throw new IllegalStateException(err);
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
}
