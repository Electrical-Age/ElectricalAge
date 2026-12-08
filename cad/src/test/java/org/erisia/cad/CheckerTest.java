package org.erisia.cad;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CheckerTest {
    static List<String> rules(Model m) {
        return Checker.check(m).stream().map(Checker.Issue::rule).toList();
    }

    @Test
    void sameFacingCoplanarFacesOfDifferentLookZFight() {
        Model m = new Model();
        m.add(new Box(0, 0, 0, 4, 2, 4)).material("brass");
        m.add(new Box(1, 1, 1, 3, 2, 3)).material("red");   // tops in one plane, overlapping
        assertEquals(List.of("z-fight"), rules(m));
    }

    @Test
    void opposingFacesInOnePlaneDoNot() {
        Model m = new Model();
        m.add(new Box(0, 0, 0, 4, 2, 4)).material("brass");
        m.add(new Box(1, 2, 1, 3, 3, 3)).material("red");   // stacked: the body's top meets the cap's bottom
        assertEquals(List.of(), rules(m));
    }

    @Test
    void facesDrawnAlikeAreExempt() {
        UvMap planar = f -> {
            float[] uv = new float[2 * f.n];
            for (int i = 0; i < f.n; i++) {
                uv[2 * i] = (float) f.xyz[3 * i] / 16;
                uv[2 * i + 1] = (float) f.xyz[3 * i + 2] / 16;
            }
            return uv;
        };
        Model m = new Model();
        m.add(new Box(0, 0, 0, 4, 2, 4)).material("iron").uv(planar);
        m.add(new Box(1, 1, 1, 3, 2, 3)).material("iron").uv(planar);
        assertEquals(List.of(), rules(m));
        m.solids.get(1).argb(0xFF808080);   // another colour: visible
        assertEquals(List.of("z-fight"), rules(m));
    }

    @Test
    void aLayeredDecalSitsClear() {
        Model m = new Model();
        m.add(new Box(0, 0, 0, 4, 2, 4)).material("case");
        m.add(new Box(1, 1, 1, 3, 2, 3)).material("stripe").layer(1);
        assertEquals(List.of(), rules(m));
    }

    @Test
    void thinSolidsAreDegenerate() {
        Model m = new Model();
        m.add(new Box(0, 0, 0, 4, 0.03, 4));
        m.add(Frustum.cylinder(1, 0, 0, 0.01, 0, 4)).named("wire");
        assertEquals(2, rules(m).stream().filter("degenerate"::equals).count());
    }

    @Test
    void relations() {
        Model m = new Model();
        Solid pipe = m.add(Frustum.cylinder(0, 8, 8, 0.5, 0, 16)).named("pipe");
        Solid onTop = m.add(new Box(7, 8.5, 7, 9, 10, 9)).named("on top");
        Solid floating = m.add(new Box(10, 9.5, 7, 12, 10, 9)).named("floating");
        Solid sunk = m.add(new Box(7.5, 8, 7.5, 8.5, 10, 8.5)).named("sunk");
        Solid hit = m.add(new Box(6, 8, 6, 10, 12, 10)).ghost();
        m.attach(onTop, pipe, 0, 0, 0);   // (touching only: a box on a round pipe is held along a line)
        assertEquals(List.of(), Checker.relations(m));
        m.abut(floating, pipe);
        m.attach(sunk, pipe, 0.6);
        m.attach(sunk, pipe, 0.2);
        m.disjoint(onTop, floating);
        m.disjoint(onTop, sunk);
        m.within(onTop, hit);
        m.within(pipe, hit);
        m.ratio("cap over pipe radius", 3, 0.5, 2);
        List<String> got = Checker.relations(m).stream().map(Checker.Issue::rule).toList();
        assertEquals(List.of("attach", "attach", "disjoint", "within", "proportion"), got, Checker.relations(m).toString());
    }

    @Test
    void frustumFacesPointOutward() {
        Frustum f = Frustum.cylinder(2, 1, 2, 3, -1, 5);
        for (Face face : f.faces()) {
            double cx = 0, cy = 0, cz = 0;
            for (int i = 0; i < face.n; i++) {
                cx += face.xyz[3 * i] / face.n;
                cy += face.xyz[3 * i + 1] / face.n;
                cz += face.xyz[3 * i + 2] / face.n;
            }
            double ox = cx - 1, oy = cy - 2, oz = cz - 2;
            assertTrue(ox * face.nx + oy * face.ny + oz * face.nz > 0, "outward: " + face);
        }
        assertEquals(36, f.faces().size());
    }

    @Test
    void sweepPiecesRunIntoBends() {
        List<Frustum> p = Sweep.along(new double[]{0, 8, 8, 8, 8, 8, 8, 16, 8}, 1, 0.7);
        assertEquals(2, p.size());
        assertEquals(8.7, p.get(0).a1, 1e-9);
        assertEquals(7.3, p.get(1).a0, 1e-9);
        // slanted: placed on its line
        List<Frustum> s = Sweep.along(new double[]{0, 0, 0, 3, 4, 0}, 0.5, 0.7);
        Model one = new Model();
        one.add(s.get(0));
        double[] b = one.bounds(x -> true);
        assertEquals(3.5, b[3], 0.2);
        assertEquals(4.3, b[4], 0.2);
    }

    static List<String> attach(Solid a, Solid b, double maxSink) {
        Model m = new Model();
        m.add(a);
        m.add(b);
        m.attach(a, b, maxSink);
        return Checker.relations(m).stream().map(Checker.Issue::toString).toList();
    }

    @Test
    void attachWantsACrossSectionNotATouch() {
        Box base = new Box(0, 0, 0, 10, 2, 10);
        // a box on a box's face: held all over
        assertEquals(List.of(), attach(new Box(2, 2, 2, 6, 5, 6).named("on"), base, 0));
        // a box hanging half over the edge: 50 %, just enough
        assertEquals(List.of(), attach(new Box(8, 2, 2, 12, 5, 6).named("half"), base, 0));
        // three quarters over the edge: 25 %
        List<String> quarter = attach(new Box(9, 2, 2, 13, 5, 6).named("quarter"), base, 0);
        assertEquals(1, quarter.size());
        assertTrue(quarter.get(0).contains("barely attached") && quarter.get(0).contains("26 %"), quarter.toString());   // (b grown by EPS)
        // touching at a corner only
        List<String> corner = attach(new Box(10, 2, 10, 13, 5, 13).named("corner"), base, 0);
        assertTrue(corner.size() == 1 && corner.get(0).contains("barely attached"), corner.toString());
        // a cylinder lying on the box: a line of contact, a few percent
        Frustum log = Frustum.cylinder(0, 3, 5, 1, 1, 9);   // along x, centre y 3 (radius 1 down to the top at 2), z 5
        List<String> lying = attach(log, base, 0);
        assertTrue(lying.size() == 1 && lying.get(0).contains("barely attached"), lying.toString());
        // ... sunk to its axis it is held over its whole width
        assertEquals(List.of(), attach(Frustum.cylinder(0, 2, 5, 1, 1, 9), base, 1));
        // an absolute minimum area
        Model m = new Model();
        Solid small = m.add(new Box(2, 2, 2, 3, 3, 3));
        m.add(base);
        m.attach(small, base, 0, 0.5, 2);
        assertEquals(1, Checker.relations(m).size(), Checker.relations(m).toString());
    }

    @Test
    void everySolidHangsTogetherWithItsBody() {
        Model m = new Model();
        m.add(new Box(0, 0, 0, 10, 2, 10)).named("base");
        m.add(new Box(2, 2, 2, 4, 6, 4)).named("post");                  // on the base: joined
        m.add(new Box(1, 6, 1, 5, 7, 5)).named("top");                   // on the post's end: the post is held whole
        m.add(new Box(9, 2, 9, 12, 4, 12)).named("corner");              // a corner over the base's: weak
        m.add(new Box(20, 0, 0, 21, 1, 1)).named("away");                // touches nothing
        m.add(new Box(20, 5, 0, 21, 6, 1)).named("glow").free("a glow plane in front of the lamp");
        Part wheel = m.part("wheel", null, 30, 0, 0, 0, 0, 0).moving();
        m.add(new Box(0, 0, 0, 2, 2, 2)).named("hub").in(wheel);        // a moving part: on its own
        m.add(new Box(0, 2, 0, 2, 3, 2)).named("rim").in(wheel);
        List<String> got = Checker.connectivity(m).stream().map(Checker.Issue::toString).toList();
        assertEquals(2, got.size(), got.toString());
        assertTrue(got.get(0).contains("corner") && got.get(0).contains("%"), got.toString());
        assertTrue(got.get(1).contains("away") && got.get(1).contains("touches nothing"), got.toString());
    }

    static List<String> closure(Solid s) {
        Model m = new Model();
        m.add(s);
        return Checker.closure(m).stream().map(Checker.Issue::toString).toList();
    }

    @Test
    void everySolidIsClosed() {
        // (Baughn 2026-12-08: no zero-volume parts; the library's own solids are always closed)
        assertEquals(List.of(), closure(new Box(0, 0, 0, 2, 1, 3)));
        assertEquals(List.of(), closure(new Frustum(1, 0, 0, 1, 0, 0, 2, 8, 0.5)));          // a cone: no cap at its tip
        assertEquals(List.of(), closure(new Ring(2, 0, 0, 1, 1.5, 0, 1, 12)));
        assertEquals(List.of(), closure(boxMesh(0, 0, 0, 1, 1, 1)));
    }

    @Test
    void openInsideOutAndFlatSolidsAreNot() {
        Mesh masked = boxMesh(0, 0, 0, 1, 1, 1);
        masked.polys.remove(1);                                                                  // a box without one face
        List<String> got = closure(masked);
        assertTrue(got.size() == 1 && got.get(0).contains("is open: 4 edges"), got.toString());
        Mesh inverted = boxMesh(0, 0, 0, 1, 1, 1).mapped(p -> {
        }, true);
        got = closure(inverted);
        assertTrue(got.size() == 1 && got.get(0).contains("inside out"), got.toString());
        Mesh sheet = new Mesh("steel");                                                          // a face and its back: no volume
        sheet.poly(new double[]{0, 0, 0}, new double[]{1, 0, 0}, new double[]{1, 1, 0}, new double[]{0, 1, 0});
        sheet.poly(new double[]{0, 1, 0}, new double[]{1, 1, 0}, new double[]{1, 0, 0}, new double[]{0, 0, 0});
        got = closure(sheet);
        assertTrue(got.size() == 1 && got.get(0).contains("no volume"), got.toString());
        Mesh twice = boxMesh(0, 0, 0, 1, 1, 1);
        twice.polys.add(twice.polys.get(0));                                                     // a face drawn twice
        got = closure(twice);
        assertTrue(got.size() == 1 && got.get(0).contains("more than two faces"), got.toString());
    }

    @Test
    void oneSolidIsOneSurface() {
        // two boxes' faces in one mesh: each closed, but two shells
        Mesh two = boxMesh(0, 0, 0, 1, 1, 1);
        two.polys.addAll(boxMesh(2, 0, 0, 3, 1, 1).polys);
        List<String> got = closure(two);
        assertTrue(got.size() == 1 && got.get(0).contains("2 separate shells"), got.toString());
        // a closed box with a two-sided sheet inside it: every edge met once each way, no volume added
        Mesh sheet = boxMesh(0, 0, 0, 2, 2, 2);
        sheet.poly(new double[]{0.5, 0.5, 1}, new double[]{1.5, 0.5, 1}, new double[]{1.5, 1.5, 1}, new double[]{0.5, 1.5, 1});
        sheet.poly(new double[]{0.5, 1.5, 1}, new double[]{1.5, 1.5, 1}, new double[]{1.5, 0.5, 1}, new double[]{0.5, 0.5, 1});
        got = closure(sheet);
        assertTrue(got.size() == 1 && got.get(0).contains("two-sided sheet"), got.toString());
    }

    @Test
    void anEdgeSplitByAnotherFacesCornerStillCloses() {
        // a box whose top is two faces: the side under them meets them along one long edge (a T-junction)
        Mesh m = new Mesh("steel");
        double[][] c = {{0, 0, 0}, {2, 0, 0}, {2, 1, 0}, {0, 1, 0}, {0, 0, 1}, {2, 0, 1}, {2, 1, 1}, {0, 1, 1}};
        int[][] f = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 1, 5, 4}, {1, 2, 6, 5}, {0, 4, 7, 3}};
        for (int[] q : f) m.poly(c[q[0]], c[q[1]], c[q[2]], c[q[3]]);
        m.poly(c[3], c[7], new double[]{1, 1, 1}, new double[]{1, 1, 0});
        m.poly(new double[]{1, 1, 0}, new double[]{1, 1, 1}, c[6], c[2]);
        assertEquals(List.of(), closure(m));
        m.polys.remove(m.polys.size() - 1);
        assertTrue(closure(m).get(0).contains("is open"), closure(m).toString());
    }

    @Test
    void aLayeredMeshStaysClosed() {
        // (each polygon moved out on its own parted the seams; its corners move instead)
        Mesh box = boxMesh(0, 0, 0, 2, 1, 3).layer(1);
        assertEquals(null, Checker.open(box.faces()));
        double[] b = Checker.bounds(box.faces());
        assertEquals(-0.1, b[0], 1e-9);
        assertEquals(3.1, b[5], 1e-9);
        Mesh pyramid = new Mesh("steel");   // four faces meet at its tip
        double[][] c = {{0, 0, 0}, {2, 0, 0}, {2, 0, 2}, {0, 0, 2}, {1, 2, 1}};
        pyramid.poly(c[0], c[1], c[2], c[3]);
        for (int i = 0; i < 4; i++) pyramid.poly(c[(i + 1) % 4], c[i], c[4]);
        if (Checker.open(pyramid.faces()) != null) pyramid = pyramid.mapped(p -> {
        }, true);
        assertEquals(null, Checker.open(pyramid.faces()));
        pyramid.layer(2);
        assertEquals(null, Checker.open(pyramid.faces()));
        assertEquals(-0.2, Checker.bounds(pyramid.faces())[1], 1e-9);
    }

    /** A closed box as a Mesh (for pieces that carry Mesh.coax). */
    static Mesh boxMesh(double x0, double y0, double z0, double x1, double y1, double z1) {
        Mesh m = new Mesh("steel");
        double[][] c = {{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
        int[][] f = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 1, 5, 4}, {2, 3, 7, 6}, {1, 2, 6, 5}, {0, 4, 7, 3}};
        for (int[] q : f) m.poly(c[q[0]], c[q[1]], c[q[2]], c[q[3]]);
        m.convex = true;
        return m;
    }

    @Test
    void coaxialPiecesJoinOnTheSkinAndEndToEnd() {
        // (the hull test can't see these: here the meshes stand apart; only their coax descriptions meet)
        Model m = new Model();
        Mesh former = m.add(boxMesh(0, 0, 0, 4, 4, 8)).named("former");
        former.coax = new double[]{2, 2, 2, 2.0, 2.8, 0, 8};
        Mesh band = m.add(boxMesh(20, 0, 0, 21, 1, 1)).named("band");
        band.coax = new double[]{2, 2, 2, 2.8, 3.1, 3, 3.9};                 // on the former's skin
        Mesh flange = m.add(boxMesh(30, 0, 0, 31, 1, 1)).named("flange");
        flange.coax = new double[]{2, 2, 2, 2.0, 3.5, 8, 8.6};              // butted to its end
        Mesh loose = m.add(boxMesh(40, 0, 0, 41, 1, 1)).named("loose");
        loose.coax = new double[]{2, 2, 2, 3.0, 3.3, 5, 5.9};               // a band 0.2 px off the skin
        List<String> got = Checker.connectivity(m).stream().map(Checker.Issue::toString).toList();
        assertEquals(1, got.size(), got.toString());
        assertTrue(got.get(0).contains("loose"), got.toString());
    }

    @Test
    void sweepFindsWhatATurningPartHits() {
        List<Solid> arm = List.of(new Box(0, -0.5, -0.5, 10, 0.5, 0.5));                  // an arm along x, turning about z
        Solid inWay = new Box(0.5, 5, -0.4, 1.5, 6, 0.4).named("inway");                    // clear at rest, inside its circle
        Solid beyond = new Box(11, 0, -0.4, 12, 1, 0.4).named("beyond");                     // outside its reach
        Solid behind = new Box(0.5, 5, 2, 1.5, 6, 3).named("behind");                        // beside its plane
        Solid bearing = new Box(-1, -1, -1, 1, 1, -0.4).named("bearing");                    // round its root at rest
        List<String> got = Motion.sweep("the arm", arm, new double[]{0, 0, 0}, 2, List.of(inWay, beyond, behind, bearing)).stream()
            .map(Checker.Issue::toString).toList();
        assertEquals(1, got.size(), got.toString());
        assertTrue(got.get(0).contains("inway"), got.toString());
    }

    @Test
    void clearanceFindsWhatABeltRunsThrough() {
        List<Solid> run = List.of(new Box(0, 0, 0, 10, 0.6, 1));
        Solid box = new Box(4, 0.5, 0, 6, 2, 1).named("box"), clear = new Box(4, 1, 0, 6, 2, 1).named("clear");
        List<String> got = Motion.clearance("the belt", run, List.of(box, clear)).stream().map(Checker.Issue::toString).toList();
        assertEquals(1, got.size(), got.toString());
        assertTrue(got.get(0).contains("box"), got.toString());
    }
}
