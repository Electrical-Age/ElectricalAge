package org.erisia.cad;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HollowTest {
    /** The volume (px^3) a closed surface encloses (the divergence theorem over its fanned faces). */
    static double volume(List<Face> faces) {
        double v = 0;
        for (Face f : faces)
            for (int i = 1; i + 1 < f.n; i++) {
                double[] o = {f.xyz[0], f.xyz[1], f.xyz[2]}, u = {f.xyz[3 * i], f.xyz[3 * i + 1], f.xyz[3 * i + 2]},
                    w = {f.xyz[3 * i + 3], f.xyz[3 * i + 4], f.xyz[3 * i + 5]};
                v += (o[0] * (u[1] * w[2] - u[2] * w[1]) + o[1] * (u[2] * w[0] - u[0] * w[2]) + o[2] * (u[0] * w[1] - u[1] * w[0])) / 6;
            }
        return v;
    }

    @Test
    void everyBoxWithFacesTakenAwayIsOneClosedSolid() {
        Box b = new Box(1, 2, 3, 5, 8, 6);
        for (int mask = 1; mask < 63; mask++) {
            List<Integer> fs = new ArrayList<>();
            for (int i = 0; i < 6; i++) if ((mask & 1 << i) != 0) fs.add(i);
            int[] taken = fs.stream().mapToInt(Integer::intValue).toArray();
            if (mask == 0b001111 || mask == 0b110011 || mask == 0b111100) {   // (only two opposite faces kept: two walls apart)
                assertThrows(IllegalArgumentException.class, () -> Hollow.hollow(b, taken, 0.5), "faces " + fs);
                continue;
            }
            Mesh m = Hollow.hollow(b, taken, 0.5);
            List<Face> faces = m.faces();
            assertNull(Checker.open(faces), "faces " + fs);
            double[] in = new double[3];
            for (int k = 0; k < 3; k++) in[k] = (b.hi[k] - b.lo[k]) - ((mask & 1 << 2 * k) == 0 ? 0.5 : 0) - ((mask & 1 << 2 * k + 1) == 0 ? 0.5 : 0);
            assertEquals(4 * 6 * 3 - in[0] * in[1] * in[2], volume(faces), 1e-9, "faces " + fs);
            assertFalse(m.convex);
        }
    }

    @Test
    void itTakesTheSolidsLookAndFlags() {
        Box b = new Box(0, 0, 0, 4, 3, 4);
        b.named("tray").material("steel").argb(0xFF102030).body("main").culled().ghost();
        Mesh m = Hollow.hollow(b, new int[]{3}, 0.5);
        assertEquals("tray", m.name);
        assertEquals("steel", m.material);
        assertEquals(0xFF102030, m.argb);
        assertEquals("main", m.body);
        assertTrue(m.cull && m.ghost);
    }

    @Test
    void aCupIsCheckedLikeAnySolid() {
        Model m = new Model();
        m.add(Hollow.hollow(new Box(0, 0, 0, 4, 3, 4).material("steel"), new int[]{3}, 0.5)).named("cup");
        assertEquals(List.of(), Checker.check(m));
        assertEquals(List.of(), Checker.closure(m));
    }

    @Test
    void aPrismOrFrustumOpenAtEitherOrBothEnds() {
        Frustum f = new Frustum(1, 8, 8, 3, 2, 0, 6, 12, 0.5);
        f.material("steel");
        for (int[] caps : new int[][]{{Frustum.CAP1}, {Frustum.CAP0}, {Frustum.CAP0, Frustum.CAP1}}) {
            Mesh m = Hollow.hollow(f, caps, 0.4);
            assertNull(Checker.open(m.faces()), java.util.Arrays.toString(caps));
            assertEquals("steel", m.material);
        }
        // a cylinder's cup: the outer one less the inner one, 0.4 px in and 0.4 px up from its floor
        Frustum c = new Frustum(1, 0, 0, 2, 2, 0, 5, 16, 0.5);
        double ring = 16 * 0.5 * Math.sin(2 * Math.PI / 16);   // (a 16-gon's area over r^2)
        assertEquals(ring * (4 * 5 - 1.6 * 1.6 * 4.6), volume(Hollow.hollow(c, new int[]{Frustum.CAP1}, 0.4).faces()), 1e-9);
    }

    @Test
    void refused() {
        Box b = new Box(0, 0, 0, 2, 2, 2);
        assertThrows(IllegalArgumentException.class, () -> Hollow.hollow(b, new int[0], 0.5), "nothing taken away");
        assertThrows(IllegalArgumentException.class, () -> Hollow.hollow(b, new int[]{0, 1, 2, 3, 4, 5}, 0.5), "all taken away");
        assertThrows(IllegalArgumentException.class, () -> Hollow.hollow(b, new int[]{3}, 1), "walls meet");
        assertThrows(IllegalArgumentException.class, () -> Hollow.hollow(b, new int[]{6}, 0.5), "no such face");
        assertThrows(IllegalArgumentException.class, () -> Hollow.hollow(new Frustum(1, 0, 0, 1, 1, 0, 2, 8, 0.5), new int[]{Frustum.SIDE}, 0.2),
            "a frustum's side");
        assertThrows(IllegalArgumentException.class, () -> Hollow.hollow(new Ring(1, 0, 0, 1, 2, 0, 2, 8), new int[]{Ring.END1}, 0.2), "a ring");
    }
}
