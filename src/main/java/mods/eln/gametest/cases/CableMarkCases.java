package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.voxel.CableMarks;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelPart;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * What a voxel block publishes of its cables' joints (CableMarks; Baughn 2026-12-02: touching but unjoined must look
 * unjoined). Each row lays a layout, so its joints are recorded, and reads the publish as a client does: a joined
 * layout's marks are there; then the same parts without joints (contact nobody laid, frozen links) publish none, and
 * their free ends are published unjoined.
 */
public final class CableMarkCases {
    private CableMarkCases() {
    }

    static final String[] ROWS = {"tee", "touch", "pin"};

    public static void addTo(List<TestCase> cases) {
        for (String row : ROWS) cases.add(new Row(row));
    }

    static final class Row implements TestCase {
        final String row;
        String err = "", joined = "", unjoined = "", ends = "";

        Row(String row) {
            this.row = row;
        }

        public String id() {
            return "cable_marks_" + row;
        }

        public void build(TestContext c) {
            BlockPos p = c.at(1, 1, 1), q = p.east();
            boolean was = VoxelNode.linksFrozen;
            try {
                VoxelNode.linksFrozen = true;
                List<BlockPos> blocks = new ArrayList<>(List.of(p));
                switch (row) {
                    case "tee" -> {
                        CableCases.voxel(c, p, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{0, 0, 8, 16, 0, 8})));
                        CableCases.voxel(c, p, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{8, 0, 8, 8, 0, 16})));
                    }
                    case "touch" -> {
                        CableCases.voxel(c, p, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{15, 0, 0, 15, 0, 16})));
                        CableCases.voxel(c, q, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{1, 0, 0, 1, 0, 16})));
                        blocks.add(q);
                    }
                    default -> {
                        var v = VoxelDeviceCases.block(c, p);
                        var e = VoxelDeviceCases.put(c, v, "Low Voltage Relay", Direction.YN, 0, 0, 2, Direction.ZN);
                        VoxelDeviceCases.cableOut(c, v, p, e, Direction.XP, CableCases.LV, 0);
                    }
                }
                joined = marks(c, blocks);
                for (BlockPos b : blocks) c.voxelByEntity(b).clearJointsForTests();
                for (BlockPos b : blocks) c.voxelByEntity(b).reconnect();
                unjoined = marks(c, blocks);
                for (BlockPos b : blocks)
                    for (VoxelPart part : CableMarks.published(c.voxelByEntity(b)))
                        if (part instanceof CablePart cp) ends += cp.endsJoined;
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            } finally {
                VoxelNode.linksFrozen = was;
            }
        }

        /** The marks the blocks publish, as text: per piece, kind and point. */
        static String marks(TestContext c, List<BlockPos> blocks) {
            StringBuilder sb = new StringBuilder();
            for (BlockPos b : blocks)
                for (VoxelPart part : CableMarks.published(c.voxelByEntity(b)))
                    if (part instanceof CablePart cp)
                        for (CableMarks.Mark m : CableMarks.read(cp.marks))
                            sb.append(new String[]{"sleeve", "bridge", "ferrule", "lug"}[m.kind()]).append('@').append(m.x()).append(',').append(m.y())
                                .append(',').append(m.z()).append(' ');
            return sb.toString().trim();
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            String want = switch (row) {
                case "tee" -> "sleeve@8.0,0.0,8.0";
                case "touch" -> "bridge@16.0,0.0,8.0 bridge@0.0,0.0,8.0";
                default -> "ferrule@";
            };
            c.check(id() + ": joined, the publish carries its mark (" + want + ")", joined.startsWith(want) || joined.equals(want), joined);
            c.check(id() + ": the same parts without joints publish no mark", unjoined.isEmpty(), unjoined);
            c.check(id() + ": and no piece's end published joined", !ends.contains("1") && !ends.contains("2") && !ends.contains("3"), ends);
        }
    }
}
