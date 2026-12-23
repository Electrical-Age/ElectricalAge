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
