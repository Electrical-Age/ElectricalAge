package org.erisia.cad;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class OutlineTest {
    static final Outline.Settings S = Outline.Settings.DEFAULT;

    @Test
    void oneBoxIsItsOwnOutline() {
        List<double[]> o = Outline.boxes(List.of(new Box(1.1, 0, 2.3, 9.7, 5.5, 14)), 0, 0, 0, S);
        assertEquals(1, o.size());
        assertArrayEquals(new double[]{1.1, 0, 2.3, 9.7, 5.5, 14}, o.get(0), 1e-9);
    }

    @Test
    void theSampledVolumeAndFillMatchTheSolid() {
        var b = new Outline.Block(List.of(new Box(2, 2, 2, 10, 6, 6)), 0, 0, 0);
        assertEquals(8 * 4 * 4, b.volume(), 1e-9);
        assertEquals(0.5, b.fill(new double[]{2, 2, 2, 10, 10, 6}), 1e-9);
        // a cylinder r 4: pi r^2 h, to the sampling
        var c = new Outline.Block(List.of(new Frustum(1, 8, 8, 4, 4, 0, 8, 48, 0)), 0, 0, 0);
        assertEquals(Math.PI * 16 * 8, c.volume(), Math.PI * 16 * 8 * 0.02);
    }

    @Test
    void aBodyAndABoltSittingOnItMerge() {
        List<Solid> s = List.of(new Box(0, 0, 0, 16, 8, 16), new Box(7, 8, 7, 9, 9, 9));
        List<double[]> o = Outline.boxes(s, 0, 0, 0, S);
        // (the union box 16 x 9 x 16 is 89 % solid: merged)
        assertEquals(1, o.size());
        assertArrayEquals(new double[]{0, 0, 0, 16, 9, 16}, o.get(0), 1e-9);
    }

    @Test
    void anLShapeStaysTwoBoxes() {
        // (the union 16 x 16 x 4 is 25 % + 75 % x 1/4 ... under fill 0.6)
        List<Solid> s = List.of(new Box(0, 0, 0, 16, 4, 4), new Box(0, 4, 0, 4, 16, 4));
        List<double[]> o = Outline.boxes(s, 0, 0, 0, S);
        assertEquals(2, o.size());
    }

    @Test
    void aBoxInsideAnotherIsAbsorbed() {
        List<Solid> s = List.of(new Box(0, 0, 0, 8, 8, 8), new Box(2, 2, 2, 4, 4, 4));
        assertEquals(1, Outline.boxes(s, 0, 0, 0, S).size());
    }

    @Test
    void onlyTheLargestNStayAndNearSmallOnesJoinThem() {
        // a body, and five posts in a row 1 px off its side (each too thin to merge with the body at fill 0.9)
        List<Solid> s = new ArrayList<>();
        s.add(new Box(0, 0, 0, 8, 8, 8));
        for (int i = 0; i < 5; i++) s.add(new Box(9, 0, i * 1.6, 9.5, 8, i * 1.6 + 0.5));
        List<double[]> o = Outline.boxes(s, 0, 0, 0, new Outline.Settings(0.9, 1, 2, 0.03));
        assertEquals(1, o.size());
        assertArrayEquals(new double[]{0, 0, 0, 9.5, 8, 8}, o.get(0), 1e-9);
    }

    @Test
    void aFarSmallIslandIsDroppedAndAFarBigOneStays() {
        List<Solid> small = List.of(new Box(0, 0, 0, 8, 8, 8), new Box(14, 0, 14, 15, 1, 15));
        List<double[]> o = Outline.boxes(small, 0, 0, 0, S);
        assertEquals(1, o.size());
        List<Solid> big = List.of(new Box(0, 0, 0, 8, 8, 8), new Box(12, 0, 12, 16, 4, 16));
        assertEquals(2, Outline.boxes(big, 0, 0, 0, S).size());
    }

    @Test
    void aSolidAcrossTwoBlocksIsCutAtTheirBoundary() {
        List<Solid> s = List.of(new Box(4, 0, 4, 28, 8, 12));
        List<int[]> blocks = Outline.blocks(s);
        assertEquals(2, blocks.size());
        assertArrayEquals(new double[]{4, 0, 4, 16, 8, 12}, Outline.boxes(s, 0, 0, 0, S).get(0), 1e-9);
        assertArrayEquals(new double[]{16, 0, 4, 28, 8, 12}, Outline.boxes(s, 1, 0, 0, S).get(0), 1e-9);
    }

    @Test
    void aFlangeSunkAHairIntoTheNextBlockMakesNoBlockThere() {
        List<Solid> s = List.of(new Box(0, 0, 0, 16.1, 8, 16));
        assertEquals(1, Outline.blocks(s).size());
    }

    @Test
    void aRoundSolidCutByTheBlockIsTightenedToItsSamples() {
        // a cylinder along x from 8 to 24, r 4, about y = 8 z = 8; in block 0 its cut box is x 8..16, y 4..12
        List<Solid> s = List.of(new Frustum(0, 8, 8, 4, 4, 8, 24, 48, 0));
        double[] b = Outline.boxes(s, 0, 0, 0, S).get(0);
        assertEquals(8, b[0], 1e-9);
        assertEquals(16, b[3], 1e-9);
        assertTrue(b[1] >= 4 - 1e-9 && b[1] < 4.3, "y0 " + b[1]);
    }

    @Test
    void overshootIsTheEmptyReachOfABox() {
        var b = new Outline.Block(List.of(new Box(0, 0, 0, 4, 4, 4)), 0, 0, 0);
        assertEquals(0, b.overshoot(new double[]{0, 0, 0, 4, 4, 4}), 1e-9);
        assertEquals(4, b.overshoot(new double[]{0, 0, 0, 8, 4, 4}), 0.3);
        double[] c = b.cover(List.of(new double[]{0, 0, 0, 8, 4, 4}));
        assertEquals(1, c[0], 1e-9);
        assertEquals(0.5, c[1], 1e-9);
    }

    @Test
    void aNearPieceTooBigToJoinStaysOnItsOwnIfBigAndIsDroppedIfSmall() {
        // a body, and a long bar 1 px off its side reaching 6 px past it (it doesn't fit the body grown by the gap)
        List<Solid> big = List.of(new Box(0, 0, 0, 8, 8, 8), new Box(9, 0, 0, 10, 8, 14));
        Outline.Settings one = new Outline.Settings(0.9, 1, 2, 0.03);
        List<double[]> o = Outline.boxes(big, 0, 0, 0, one);
        assertEquals(2, o.size());
        assertArrayEquals(new double[]{0, 0, 0, 8, 8, 8}, o.get(0), 1e-9);
        // the same bar thin: under 3 % of the body, dropped
        List<Solid> small = List.of(new Box(0, 0, 0, 8, 8, 8), new Box(9, 0, 0, 9.2, 1, 14));
        assertEquals(1, Outline.boxes(small, 0, 0, 0, one).size());
    }

    @Test
    void joinsDoNotChain() {
        // posts in a row off the body's side, each 1.5 px farther out: only those within the body grown by 2 px join
        List<Solid> s = new ArrayList<>();
        s.add(new Box(0, 0, 0, 8, 8, 8));
        for (int i = 0; i < 4; i++) s.add(new Box(8.5 + i * 1.5, 0, 0, 9 + i * 1.5, 1, 1));
        List<double[]> o = Outline.boxes(s, 0, 0, 0, new Outline.Settings(0.9, 1, 2, 0.5));
        assertEquals(1, o.size());
        assertEquals(9, o.get(0)[3], 1e-9);   // (the second post would fit the box grown from the joined first one)
    }

    @Test
    void aPlateThinnerThanASampleStillCounts() {
        var b = new Outline.Block(List.of(new Box(0, 0, 0, 8, 8, 0.1)), 0, 0, 0);
        assertTrue(b.volume() > 0);
        assertEquals(0, b.overshoot(new double[]{0, 0, 0, 8, 8, 0.1}), 1e-9);
    }

    @Test
    void aSolidWhoseBoxAloneReachesIntoTheBlockMakesNoBox() {
        // a cylinder r 6 about x = z = 20.5: its box reaches (14.5, 14.5), its round side doesn't reach the corner (16, 16)
        List<Solid> s = List.of(new Frustum(1, 20.5, 20.5, 6, 6, 0, 8, 48, 0));
        assertEquals(0, Outline.boxes(s, 0, 0, 0, S).size());
    }

    @Test
    void aSlantedWireMakesNoBox() {
        Frustum wire = Frustum.cylinder(2, 0, 0, 0.2, 0, 12);
        wire.frame = Frame.translation(8, 0.5, 8).then(Frame.rotY(Math.PI / 4)).then(Frame.rotX(-Math.PI / 4));
        List<double[]> o = Outline.boxes(List.of(new Box(0, 0, 0, 16, 1, 16), wire), 0, 0, 0, S);
        assertEquals(1, o.size());
        assertEquals(1, o.get(0)[4], 1e-9);
    }
}
