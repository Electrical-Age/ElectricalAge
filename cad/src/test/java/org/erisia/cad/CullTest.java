package org.erisia.cad;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CullTest {
    static long of(List<Face> faces, Solid s) {
        return faces.stream().filter(f -> f.solid == s).count();
    }

    @Test
    void aFaceInsideAClosedConvexSolidIsDropped() {
        Model m = new Model();
        Box body = m.add(new Box(0, 0, 0, 8, 8, 8));
        body.material("steel");
        // a shaft through a wall: its end cap inside the body, the other one out in the air
        Frustum shaft = m.add(new Frustum(0, 4, 4, 1, 1, 6, 12, 8, 0.5));
        shaft.material("steel");
        List<Face> v = Cull.visible(m.solids);
        assertEquals(6, of(v, body));
        assertEquals(8 + 8, of(v, shaft), "its sides (each partly out) and the outer cap: the inner cap's 8 triangles go");
        assertTrue(v.stream().noneMatch(f -> f.solid == shaft && f.kind == Frustum.CAP0));
    }

    @Test
    void aFaceOnTheSolidsSurfaceIsKeptFacingOutAndDroppedFacingIn() {
        Model m = new Model();
        Box body = m.add(new Box(0, 0, 0, 8, 4, 8));
        body.material("steel");
        Box plate = m.add(new Box(2, 3, 2, 6, 4, 6));
        plate.material("steel");   // its top in the body's top: on the surface, seen
        Box boss = m.add(new Box(6.5, 4, 6.5, 7.5, 5, 7.5));
        boss.material("brass");    // standing on the top: its bottom faces into the body
        List<Face> v = Cull.visible(m.solids);
        assertEquals(1, of(v, plate), "only the plate's top, which is the body's surface there");
        assertEquals(5, of(v, boss), "its bottom faces into the body");
        assertEquals(6, of(v, body), "the body's top lies under the boss, but not inside a convex solid");
    }

    @Test
    void backToBackFacesWithTheSameCornersAreDropped() {
        Model m = new Model();
        // (rings aren't convex: only the back-to-back rule sees them)
        Ring a = m.add(new Ring(1, 0, 0, 1, 2, 0, 1, 8));
        Ring b = m.add(new Ring(1, 0, 0, 1, 2, 1, 2, 8));
        a.material("steel");
        b.material("steel");
        List<Face> v = Cull.visible(m.solids);
        assertEquals(24, of(v, a));
        assertEquals(24, of(v, b));
        // a smaller face on a bigger one isn't the same corners: kept
        Model n = new Model();
        Ring c = n.add(new Ring(1, 0, 0, 1, 2, 0, 1, 8));
        Ring d = n.add(new Ring(1, 0, 0, 1.2, 2, 1, 2, 8));
        assertEquals(32 + 32, Cull.visible(n.solids).size());
        assertEquals(32, of(Cull.visible(n.solids), c));
        assertEquals(32, of(Cull.visible(n.solids), d));
    }

    @Test
    void anOpenOrConcaveSolidHidesNothing() {
        Model m = new Model();
        Box cup = m.add(new Box(0, 0, 0, 8, 8, 8));
        cup.skip = 1 << 3;   // (open on top)
        Box in = m.add(new Box(2, 2, 2, 4, 4, 4));
        assertEquals(6, of(Cull.visible(m.solids), in));
        Model h = new Model();
        h.add(Hollow.hollow(new Box(0, 0, 0, 8, 8, 8), new int[]{3}, 1));
        Box in2 = h.add(new Box(0.5, 2, 2, 4, 4, 4));   // in the hollow's wall and cavity
        assertEquals(6, of(Cull.visible(h.solids), in2));
    }

    @Test
    void ghostsHideNothingAndAreNotDrawn() {
        Model m = new Model();
        Box g = m.add(new Box(0, 0, 0, 8, 8, 8));
        g.ghost();
        Box in = m.add(new Box(2, 2, 2, 4, 4, 4));
        List<Face> v = Cull.visible(m.solids);
        assertEquals(0, of(v, g));
        assertEquals(6, of(v, in));
    }
}
