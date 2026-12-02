package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CableKitItem;
import mods.eln.node.voxel.CableLinks;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.KitItem;
import mods.eln.node.voxel.PipeKitItem;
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

    static final String[] ROWS = {"lay_pipe", "lay_cross_cable", "lay_flush", "off_no_rest", "break_player_pipe", "break_nobody_pipe",
        "break_support_cable", "break_chain", "break_whole_block", "break_air_neighbour", "keep_other_part", "refuse_into_pad"};

    public static void addTo(List<TestCase> cases) {
        for (String row : ROWS) cases.add(new Rest(row));
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), VHV = CablePart.tierOf("Very High Voltage Cable");

    /** Route and lay a cable from a to b (block-local voxels of the block at p, on face 0: lying on -y) with rests on. */
    static String lay(TestContext c, BlockPos p, int tier, int[] a, int[] b, boolean rests) {
        boolean was = Rests.enabled;
        Rests.enabled = rests;
        try {
            return CablePlacer.routeAndLayForTests(c.level(), tier, end(p, a), end(p, b));
        } finally {
            Rests.enabled = was;
        }
    }

    static CableRouter.End end(BlockPos p, int[] v) {
        return new CableRouter.End(p.getX() * 16L + v[0], p.getY() * 16L + v[1], p.getZ() * 16L + v[2], 0, -1);
    }

    static void place(TestContext c, BlockPos p, VoxelPart part) {
        String err = PipeKitItem.place(c.level(), p, part, null);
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

    /** The cable kits lying in the structure, and their voxels. */
    static int[] kits(TestContext c) {
        BlockPos o = c.at(0, 0, 0);
        AABB box = new AABB(o.getX() - 2, o.getY() - 2, o.getZ() - 2, o.getX() + 12, o.getY() + 8, o.getZ() + 8);
        int n = 0, voxels = 0;
        for (ItemEntity e : c.level().getEntitiesOfClass(ItemEntity.class, box))
            if (e.getItem().getItem() instanceof CableKitItem) {
                n++;
                voxels += KitItem.lengthForTests(e.getItem());
            }
        return new int[]{n, voxels};
    }

    static final class Rest implements TestCase {
        final String row;
        String err = "", note = "";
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
                    case "lay_pipe", "break_player_pipe", "break_nobody_pipe", "break_whole_block", "keep_other_part", "refuse_into_pad", "break_chain", "off_no_rest" -> {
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
                            case "break_whole_block" -> {
                                c.level().destroyBlock(p, false);
                                int[] k = kits(c);
                                check(k[1] == length, "the block's resting cable dropped as kits: " + k[1] + " of " + length);
                            }
                            case "break_chain" -> {
                                // a second LV cable along the first (its top at 11: on pads at 12)
                                String e2 = lay(c, p, LV, new int[]{4, 12, 8}, new int[]{12, 12, 8}, true);
                                if (e2 != null) throw new IllegalStateException("second lay: " + e2);
                                List<CablePart> top = new ArrayList<>(pieces(c, LV, p));
                                top.removeAll(laid);
                                check(!top.isEmpty() && top.stream().allMatch(CablePart::resting), "the second rests on the first");
                                int i = -1;
                                for (int k = 0; k < v.parts.size(); k++) if (v.parts.get(k) instanceof PipePart) i = k;
                                boolean empty = v.removePart(i, false);
                                if (empty) v.removeEmptyBlock();
                                check(pieces(c, LV, p).isEmpty(), "both fell with the pipe");
                                int total = length + top.stream().mapToInt(CablePart::length).sum();
                                check(kits(c)[1] == total, "as kits of both lengths: " + kits(c)[1] + " of " + total);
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
                        // a cable along the pipe's top, on into the next block through the air to a free end there
                        place(c, p, new PipePart(0, new int[]{0, 8, 8, 16, 8, 8}));
                        String e = lay(c, p, LV, new int[]{6, 10, 8}, new int[]{16 + 12, 10, 8}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        check(!pieces(c, LV, p).isEmpty() && pieces(c, LV, p).stream().allMatch(CablePart::resting), "resting on the pipe");
                        check(!pieces(c, LV, q).isEmpty() && pieces(c, LV, q).stream().noneMatch(CablePart::resting), "in the air beyond");
                        int length = pieces(c, LV, p, q).stream().mapToInt(CablePart::length).sum();
                        VoxelNode v = c.voxelByEntity(p);
                        int i = -1;
                        for (int k = 0; k < v.parts.size(); k++) if (v.parts.get(k) instanceof PipePart) i = k;
                        if (v.removePart(i, false)) v.removeEmptyBlock();
                        check(pieces(c, LV, p, q).isEmpty(), "the air stretch that leaned on the rest fell with it");
                        check(kits(c)[1] == length, "as kits of the whole length: " + kits(c)[1] + " of " + length);
                    }
                    case "lay_flush" -> {
                        // a VHV cable (2 high) on the floor, another along its top: flush, no pad
                        place(c, p, new CablePart(VHV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
                        String e = lay(c, p, VHV, new int[]{2, 2, 8}, new int[]{14, 2, 8}, true);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        List<CablePart> laid = new ArrayList<>(pieces(c, VHV, p));
                        laid.removeIf(CablePart::onBlockFace);
                        check(!laid.isEmpty() && laid.stream().allMatch(x -> x.resting() && x.pads().isEmpty()), "flush: resting, no pad");
                    }
                    default -> throw new IllegalStateException("no row " + row);
                }
            } catch (RuntimeException | java.io.IOException e) {
                err = String.valueOf(e);
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": " + (fails.isEmpty() ? "all as expected" : fails.get(0)), fails.isEmpty(), String.join("; ", fails) + " " + note);
        }
    }
}
