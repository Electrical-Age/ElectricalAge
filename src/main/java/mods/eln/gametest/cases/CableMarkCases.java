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
        for (String row : WrongKind.ROWS) cases.add(new WrongKind(row));
        cases.add(new Publishes());
    }

    static String marksOf(VoxelNode v) {
        StringBuilder sb = new StringBuilder();
        for (VoxelPart part : CableMarks.published(v))
            if (part instanceof CablePart cp)
                for (CableMarks.Mark m : CableMarks.read(cp.marks))
                    sb.append(new String[]{"sleeve", "bridge", "ferrule", "lug"}[m.kind()]).append('@').append(m.x()).append(',').append(m.y()).append(',').append(m.z()).append(' ');
        return sb.toString().trim();
    }

    static String endsOf(VoxelNode v) {
        StringBuilder sb = new StringBuilder();
        for (VoxelPart part : CableMarks.published(v)) if (part instanceof CablePart cp) sb.append(cp.endsJoined);
        return sb.toString();
    }

    /**
     * A terminal joint of the wrong kind links nothing, so it shows nothing (joints are stored whatever the kinds; the
     * kinds decide the link): a signal cable laid from a Low Voltage Relay's power pin, and an LV cable ending at a 50V
     * steam turbine's right flank, which takes no cable. No mark, and the end there drawn short (not joined).
     */
    static final class WrongKind implements TestCase {
        static final String[] ROWS = {"signal_on_power_pin", "machine_side_takes_nothing"};
        final String row;
        String err = "", marks = "", ends = "", joints = "";

        WrongKind(String row) {
            this.row = row;
        }

        public String id() {
            return "cable_marks_" + row;
        }

        public void build(TestContext c) {
            BlockPos p = c.at(2, 1, 2);
            try {
                VoxelNode v;
                if (row.equals("signal_on_power_pin")) {
                    v = VoxelDeviceCases.block(c, p);
                    var e = VoxelDeviceCases.put(c, v, "Low Voltage Relay", Direction.YN, 0, 0, 2, Direction.ZN);
                    VoxelDeviceCases.cableOut(c, v, p, e, Direction.XP, VoxelDeviceCases.SIGNAL, 0);
                } else {
                    var tb = c.placeTransparent(12 + (82 << 6), p);
                    Direction right = tb.front.right();
                    BlockPos q = p.offset(right.toEnumFacing().getStepX(), 0, right.toEnumFacing().getStepZ());
                    // (an LV cable on the floor of the block beside, ending at the middle of the turbine's face)
                    int[] at = right == Direction.XP ? new int[]{0, 0, 8, 12, 0, 8} : right == Direction.XN ? new int[]{16, 0, 8, 4, 0, 8}
                        : right == Direction.ZP ? new int[]{8, 0, 0, 8, 0, 12} : new int[]{8, 0, 16, 8, 0, 4};
                    CableCases.voxel(c, q, List.of(new CablePart(CableCases.LV, CableCases.DOWN, at)));
                    v = c.voxelByEntity(q);
                }
                for (VoxelPart part : v.parts)
                    if (part instanceof CablePart cp) for (int[] j : cp.joints) joints += mods.eln.node.voxel.CableLinks.describe(j) + "; ";
                marks = marksOf(v);
                ends = endsOf(v);
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": a terminal joint is stored there (" + joints + ")", joints.contains(row.startsWith("signal") ? "device" : "neighbour"), joints);
            c.check(id() + ": no mark", marks.isEmpty(), marks);
            c.check(id() + ": its ends published unjoined (drawn short)", ends.equals("0"), ends);
        }
    }

    /**
     * The publish fires when a neighbour's edit changes what a block draws: A's cable lies along its east face; B laying
     * a cable against it in the next block (a touch) gives A its half of the bridge and asks A to publish, and B's piece
     * broken takes it away and asks again. Also the cost: blocks reconnected (as at a world load) derive their marks
     * about once each.
     */
    static final class Publishes implements TestCase {
        String err = "", before = "", afterLay = "", afterBreak = "";
        boolean askedLay, askedBreak;
        long derives;
        int blocks;

        public String id() {
            return "cable_marks_publish_fires";
        }

        public void build(TestContext c) {
            BlockPos p = c.at(1, 1, 1), q = p.east();
            try {
                CableCases.voxel(c, p, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{15, 0, 0, 15, 0, 16})));
                VoxelNode a = c.voxelByEntity(p);
                CableCases.voxel(c, q, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{8, 0, 0, 8, 0, 6})));
                before = served(a);
                a.setNeedPublish(false);
                CableCases.voxel(c, q, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{1, 0, 8, 1, 0, 16})));
                askedLay = a.getNeedPublish();
                afterLay = served(a);
                VoxelNode b = c.voxelByEntity(q);
                int idx = -1;
                for (int i = 0; i < b.parts.size(); i++) if (b.parts.get(i) instanceof CablePart cp && cp.points[0] == 1) idx = i;
                a.setNeedPublish(false);
                b.removePart(idx, false);
                b.reconnect();
                askedBreak = a.getNeedPublish();
                afterBreak = served(a);
                // the cost of a load: every block here reconnected once
                List<VoxelNode> all = List.of(a, b);
                blocks = all.size();
                long d0 = CableMarks.DERIVES.get();
                for (VoxelNode v : all) v.reconnect();
                derives = CableMarks.DERIVES.get() - d0;
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            }
        }

        /** A's marks as the server holds them now (not derived again here). */
        static String served(VoxelNode v) {
            StringBuilder sb = new StringBuilder();
            for (VoxelPart part : v.parts)
                if (part instanceof CablePart cp) for (CableMarks.Mark m : CableMarks.read(cp.marks)) sb.append(m.kind()).append(' ');
            return sb.toString().trim();
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": A draws nothing before", before.isEmpty(), before);
            c.check(id() + ": B's touching cable gives A its bridge half (" + afterLay + ")", afterLay.equals(String.valueOf(CableMarks.BRIDGE)), afterLay);
            c.check(id() + ": and asks A to publish", askedLay, "");
            c.check(id() + ": B's piece broken takes it away (" + afterBreak + ")", afterBreak.isEmpty(), afterBreak);
            c.check(id() + ": and asks A to publish again", askedBreak, "");
            c.check(id() + ": a reconnect derives about once a block (" + derives + " for " + blocks + ")", derives <= 2L * blocks, derives + " derives");
        }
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
                case "touch" -> "bridge@15.0,0.0,8.0 bridge@1.0,0.0,8.0";
                default -> "ferrule@";
            };
            c.check(id() + ": joined, the publish carries its mark (" + want + ")", joined.startsWith(want) || joined.equals(want), joined);
            c.check(id() + ": the same parts without joints publish no mark", unjoined.isEmpty(), unjoined);
            c.check(id() + ": and no piece's end published joined", !ends.contains("1") && !ends.contains("2") && !ends.contains("3"), ends);
        }
    }
}
