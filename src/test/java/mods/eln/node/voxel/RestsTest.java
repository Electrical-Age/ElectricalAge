package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Rests (cables resting on cables and pipes): ground, the rests a laid piece records, pads, and a lost support. */
public class RestsTest {
    static final int LV = CablePart.tierOf("Low Voltage Cable"), HV = CablePart.tierOf("Very High Voltage Cable");

    static BitSet used(List<VoxelPart> parts) {
        BitSet u = new BitSet(4096);
        for (VoxelPart p : parts) for (int[] b : p.taken()) VoxelNode.fill(u, b);
        return u;
    }

    static int[] restsOf(CablePart c, List<VoxelPart> parts) {
        return Rests.of(c, Rests.ground(parts, used(parts), List.of()), parts, List.of());
    }

    /** An LV cable along the top of an iron pipe (odd top: 9) lies on plane 10 on pads, one at each end and between. */
    @Test
    void onAPipeOnPads() {
        List<VoxelPart> parts = new ArrayList<>(List.of(new PipePart(0, new int[]{0, 8, 8, 16, 8, 8})));
        CablePart c = new CablePart(LV, null, 0, new int[]{2, 10, 8, 14, 10, 8});
        c.rests = restsOf(c, parts);
        List<int[]> pads = c.pads();
        assertEquals(3, pads.size(), java.util.Arrays.toString(c.rests));
        for (int[] p : pads) {
            assertEquals(9, p[1]);
            assertEquals(10, p[4]);
            assertEquals(7, p[2]);
            assertEquals(9, p[5]);
        }
        parts.add(c);
        assertFalse(Rests.lost(c, parts));
        parts.remove(0);
        assertTrue(Rests.lost(c, parts), "the pipe gone");
    }

    /**
     * A signal cable (a voxel wide) crossing another, that turns over it: the turn's two legs both want a pad there, and
     * the half the first leaves the second is beside the crossed cable, over nothing. Its step is held all the same (it
     * broke as soon as it was laid), until the crossed cable goes.
     */
    @Test
    void aTurnOverACableKeepsItsSupport() {
        int signal = CablePart.tierOf("Signal Cable");
        CablePart old = new CablePart(signal, null, 0, new int[]{0, 0, 6, 16, 0, 6});
        CablePart c = new CablePart(signal, null, 0, new int[]{16, 2, 6, 14, 2, 6, 14, 2, 16});
        net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.ZERO;
        List<VoxelPart> parts = List.of(old);
        Laying.restsFor(List.of(at), List.of(c), p -> p.equals(at) ? new Laying.Existing(Rests.ground(parts, used(parts), List.of()), parts, List.of()) : null);
        assertTrue(c.resting());
        assertFalse(Rests.lost(c, parts), "laid as if its support were gone: " + java.util.Arrays.toString(c.rests));
        assertTrue(Rests.lost(c, List.of()), "the crossed cable gone");
    }

    /** Removing the crossed cable breaks what crossed it, whatever stays beside the crossing cable: for every cable, straight
     *  or turning over the crossed one (half pads), a neighbour that has no voxel under it holds none of it. */
    @Test
    void aNeighbourDoesNotHoldWhatItIsNotUnder() {
        net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.ZERO;
        int signal = CablePart.tierOf("Signal Cable"), judged = 0;
        List<String> bad = new ArrayList<>();
        java.util.Set<Integer> widths = new java.util.TreeSet<>();
        for (int tier = 0; tier < CablePart.TIERS.length; tier++)
            for (int under : new int[]{signal, LV, HV}) {
                int h = CablePart.TIERS[under].height(), y = h + (h & 1);
                for (int z = 4; z <= 12; z += 2)
                    for (int[] pts : new int[][]{{0, y, z, 16, y, z}, {16, y, z, 8, y, z, 8, y, 16}, {16, y, z, 8, y, z, 8, y, 0},
                        {0, y, z, 8, y, z, 8, y, 16}, {8, y, 16, 8, y, z, 0, y, z}}) {
                        // (crossed along z at x 8 by the straight one; along x under the corner by the turning ones)
                        CablePart old = new CablePart(under, null, 0, pts.length == 6 ? new int[]{8, 0, 0, 8, 0, 16} : new int[]{0, 0, z, 16, 0, z});
                        CablePart c = new CablePart(tier, null, 0, pts.clone());
                        List<VoxelPart> parts = List.of(old);
                        Laying.restsFor(List.of(at), List.of(c), p -> p.equals(at) ? new Laying.Existing(Rests.ground(parts, used(parts), List.of()), parts, List.of()) : null);
                        if (!c.resting()) continue;
                        String what = CablePart.TIERS[tier].name() + java.util.Arrays.toString(pts) + " over " + CablePart.TIERS[under].name() + " rests " + java.util.Arrays.toString(c.rests);
                        if (Rests.lost(c, parts)) bad.add(what + ": lost as laid");
                        BitSet below = new BitSet(4096);
                        for (int[] b : c.boxes()) VoxelNode.fill(below, new int[]{b[0], 0, b[2], b[3], b[1], b[5]});
                        for (int q = 1; q <= 15; q++)
                            for (int[] beside : new int[][]{{0, 0, q, 16, 0, q}, {q, 0, 0, q, 0, 16}}) {
                                CablePart n = new CablePart(under, null, 0, beside);
                                if (used(List.of(n)).intersects(below)) continue;
                                judged++;
                                widths.add(c.tierInfo().width());
                                if (!Rests.lost(c, List.of(n))) bad.add(what + ": held by " + java.util.Arrays.toString(beside));
                            }
                    }
            }
        assertTrue(bad.isEmpty(), bad.size() + " of " + judged + ": " + String.join("\n", bad.subList(0, Math.min(8, bad.size()))));
        assertTrue(widths.contains(1) && widths.contains(2) && widths.contains(4), "widths judged: " + widths);
    }

    /** The reviewed case: a signal cable over an LV branch, beside the trunk the branch joins; the branch goes. */
    @Test
    void aTrunkDoesNotHoldWhatCrossedItsBranch() {
        CablePart trunk = new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8}), branch = new CablePart(LV, null, 0, new int[]{8, 0, 0, 8, 0, 8});
        CablePart c = new CablePart(CablePart.tierOf("Signal Cable"), null, 0, new int[]{0, 2, 6, 16, 2, 6});
        List<VoxelPart> parts = List.of(trunk, branch);
        c.rests = restsOf(c, parts);
        assertEquals("[8, 1, 6, 10, 2, 7]", java.util.Arrays.toString(c.pads().get(0)));
        assertFalse(Rests.lost(c, parts));
        assertTrue(Rests.lost(c, List.of(trunk)), "the branch gone, the trunk beside it stays");
    }

    /** A VHV cable (2 high: even top) on another lies flush: a rest with no pad. */
    @Test
    void flushOnAnEvenCable() {
        List<VoxelPart> parts = new ArrayList<>(List.of(new CablePart(HV, null, 0, new int[]{0, 0, 8, 16, 0, 8})));
        CablePart c = new CablePart(HV, null, 0, new int[]{2, 2, 8, 14, 2, 8});
        c.rests = restsOf(c, parts);
        assertTrue(c.resting());
        assertTrue(c.pads().isEmpty());
        parts.add(c);
        assertFalse(Rests.lost(c, parts));
    }

    /** A cable in the air (not held) is no support; nor is a cable on a block face of another block's layer. */
    @Test
    void airCablesHoldNothing() {
        List<VoxelPart> parts = new ArrayList<>(List.of(new CablePart(LV, null, 0, new int[]{0, 6, 8, 16, 6, 8})));
        CablePart c = new CablePart(LV, null, 0, new int[]{2, 8, 8, 14, 8, 8});
        assertFalse(restsOf(c, parts).length > 0);
        // (on a block face: held by solid only)
        CablePart floor = new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8});
        assertEquals(0, restsOf(floor, List.of(new PipePart(0, new int[]{0, 8, 8, 16, 8, 8}))).length);
    }

    /** A rest is held by what may hold one when laid (Rests.support): a cable that has lost its own rest holds nothing. */
    @Test
    void aCableThatLostItsRestHoldsNone() {
        List<VoxelPart> parts = new ArrayList<>(List.of(new PipePart(0, new int[]{0, 8, 8, 16, 8, 8})));
        CablePart sup = new CablePart(LV, null, 0, new int[]{2, 10, 8, 14, 10, 8});
        sup.rests = restsOf(sup, parts);
        assertTrue(sup.resting());
        parts.add(sup);
        CablePart c = new CablePart(LV, null, 0, new int[]{4, 12, 8, 12, 12, 8});
        c.rests = restsOf(c, parts);
        assertTrue(c.resting(), "it rests on the resting cable");
        parts.add(c);
        assertFalse(Rests.lost(c, parts));
        sup.rests = new int[0];   // (the cable under it no longer rests: it is in mid-air)
        assertTrue(Rests.lost(c, parts), "what rests on a cable in mid-air has lost its rest");
    }

    /** A cut keeps the rests under each piece. */
    @Test
    void restsUnderACut() {
        List<VoxelPart> parts = new ArrayList<>(List.of(new PipePart(0, new int[]{0, 8, 8, 16, 8, 8})));
        CablePart c = new CablePart(LV, null, 0, new int[]{2, 10, 8, 14, 10, 8});
        c.rests = restsOf(c, parts);
        CablePart left = new CablePart(LV, null, 0, new int[]{2, 10, 8, 6, 10, 8});
        assertEquals(1, c.restsUnder(left).length / CablePart.REST);
    }

    /** The pads draw without fighting the cable or the pipe (the CAD checker). */
    @Test
    void padsPassTheChecker() {
        List<VoxelPart> parts = new ArrayList<>(List.of(new PipePart(0, new int[]{0, 8, 8, 16, 8, 8})));
        CablePart c = new CablePart(LV, null, 0, new int[]{2, 10, 8, 14, 10, 8});
        c.rests = restsOf(c, parts);
        parts.add(c);
        List<String> bad = new ArrayList<>();
        for (org.erisia.cad.Checker.Issue is : org.erisia.cad.Checker.check(VoxelGeometry.model(parts, null))) bad.add(is.toString());
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }
}
