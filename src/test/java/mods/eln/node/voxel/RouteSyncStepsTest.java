package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A client's route on the wire (RouteSync.readSteps, a pipe's: readPoints): a route comes back as it went; steps on no face, an outer corner
 * on a run, a repeated step, a move along two axes or longer than a full kit, a first point out of the world are
 * refused (the server then routes the click itself).
 */
public class RouteSyncStepsTest {
    static CableRouter.Step st(long x, long y, long z, int attach, boolean outer) {
        return new CableRouter.Step(x, y, z, attach, outer);
    }

    static List<CableRouter.Step> back(List<CableRouter.Step> steps) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        RouteSync.writeSteps(steps, new DataOutputStream(b));
        return RouteSync.readSteps(new DataInputStream(new ByteArrayInputStream(b.toByteArray())));
    }

    @Test
    void aRouteComesBack() throws IOException {
        List<CableRouter.Step> r = List.of(st(8, 16, 8, 0, false), st(72, 16, 8, 0, false), st(72, 16, 8, 4, true), st(72, 0, 8, 4, false));
        assertEquals(r, back(r));
    }

    @Test
    void badStepsAreRefused() {
        long far = KitItem.MAX + 2;
        List<List<CableRouter.Step>> bad = List.of(
            List.of(st(8, 16, 8, 0, false), st(72, 16, 8, -1, false)),   // (no face)
            List.of(st(8, 16, 8, 0, false), st(72, 16, 8, 0, true)),   // (an outer corner on a run)
            List.of(st(8, 16, 8, 0, false), st(8, 16, 8, 0, false)),   // (a repeated step)
            List.of(st(8, 16, 8, 0, false), st(72, 32, 8, 0, false)),   // (two axes)
            List.of(st(8, 16, 8, 0, false), st(8 + far, 16, 8, 0, false)),   // (longer than a kit)
            List.of(st(1L << 50, 16, 8, 0, false), st((1L << 50) + 16, 16, 8, 0, false)));   // (out of the world)
        for (List<CableRouter.Step> b : bad) assertThrows(IOException.class, () -> back(b), b.toString());
    }

    /** The wire's kinds are 0 cable and 1 pipe; 2 (the removed servo track) and any other are none, not a pipe. */
    @Test
    void aPlanOfNoKnownKindIsRefused() throws IOException {
        assertSame(CablePlacer.ROUTE, RouteSync.kindOf(0));
        assertSame(PipePlacer.ROUTE, RouteSync.kindOf(1));
        CableRouter.End end = new CableRouter.End(8, 16, 8, 0, -1);
        for (int kind : new int[]{0, 1})
            assertEquals(kind, RouteSync.wireForTests(new RouteSync.PlanState(7, 5, kind, 0, null, end, null, List.of(), true)).kind());
        for (int kind : new int[]{2, 3, -1}) {
            assertNull(RouteSync.kindOf(kind), "kind " + kind);
            assertThrows(IOException.class,
                () -> RouteSync.wireForTests(new RouteSync.PlanState(7, 5, kind, 0, null, end, null, List.of(), true)), "kind " + kind);
        }
    }

    static List<long[]> pipe(long[]... pts) {
        return List.of(pts);
    }

    static byte[] bytes(List<long[]> pts) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        PipePlacer.ROUTE.writePath(pts, new DataOutputStream(b));
        return b.toByteArray();
    }

    /** A pipe's route written and read as a click's is (within the most bytes a click's path may have). */
    static List<long[]> pipeBack(List<long[]> pts) throws IOException {
        byte[] b = bytes(pts);
        if (b.length > PipePlacer.ROUTE.maxPathBytes()) throw new IOException(b.length + " bytes");
        return PipePlacer.ROUTE.readPath(new DataInputStream(new ByteArrayInputStream(b)));
    }

    static String text(List<long[]> pts) {
        return pts.stream().map(java.util.Arrays::toString).toList().toString();
    }

    @Test
    void aPipeRouteComesBack() throws IOException {
        // (off the lattice at a port, below 0, and a straight run longer than a full kit: legs in line are one move)
        List<long[]> r = pipe(new long[]{-13, 16, 8}, new long[]{-13, 20, 8}, new long[]{-3000, 20, 8}, new long[]{-3000, 20, -40});
        assertEquals(text(r), text(pipeBack(r)));
        // (as many points as the gate takes, each a move along another axis, far out in the world)
        List<long[]> most = new java.util.ArrayList<>();
        for (int i = 0; i < PipePlacer.MAX_POINTS; i++) most.add(new long[]{480_000_000L + (i + 1) / 2 * 4000L, 64, i / 2 * 4000L});
        assertEquals(text(most), text(pipeBack(most)));
    }

    @Test
    void badPipePointsAreRefused() throws IOException {
        long far = PipePlacer.MAX_LENGTH + 4, out = 1L << 50;
        List<long[]> many = new java.util.ArrayList<>();
        for (int i = 0; i <= PipePlacer.MAX_POINTS; i++) many.add(new long[]{i * 4L, 8, 8});
        List<List<long[]>> bad = List.of(
            pipe(new long[]{8, 16, 8}, new long[]{8, 16, 8}),   // (a repeated point)
            pipe(new long[]{8, 16, 8}, new long[]{72, 32, 8}),   // (two axes)
            pipe(new long[]{8, 16, 8}, new long[]{8 + far, 16, 8}),   // (longer than any route)
            pipe(new long[]{8, 16, 8}, new long[]{Long.MIN_VALUE + 8, 16, 8}),
            pipe(new long[]{out, 16, 8}, new long[]{out + 16, 16, 8}),   // (out of the world)
            pipe(new long[]{Long.MIN_VALUE, 16, 8}),
            many);
        for (List<long[]> b : bad) assertThrows(IOException.class, () -> pipeBack(b), text(b.size() > 9 ? b.subList(0, 9) : b));
        byte[] cut = bytes(pipe(new long[]{8, 16, 8}, new long[]{72, 16, 8}));
        for (int n = 0; n < cut.length; n++) {
            byte[] b = java.util.Arrays.copyOf(cut, n);
            assertThrows(IOException.class, () -> PipePlacer.ROUTE.readPath(new DataInputStream(new ByteArrayInputStream(b))), n + " bytes of it");
        }
    }

    /**
     * Every hit in one of a kind's cells (Spec.cell) is one surface end, for both kinds and any face: the server resolves an
     * aim once a cell, and the client's click there must be the end it was told.
     */
    @Test
    void oneCellIsOneEnd() {
        java.util.Random r = new java.util.Random(7);
        for (RoutePlacer.Spec<?> k : List.of(CablePlacer.ROUTE, PipePlacer.ROUTE))
            for (net.minecraft.core.Direction f : net.minecraft.core.Direction.values()) {
                java.util.Map<Object, String> ends = new java.util.HashMap<>();
                net.minecraft.core.BlockPos pos = new net.minecraft.core.BlockPos(-3, 5, 2);
                int n = f.getAxis().ordinal();
                for (int i = 0; i < 100_000; i++) {
                    double[] h = {pos.getX() + r.nextDouble(), pos.getY() + r.nextDouble(), pos.getZ() + r.nextDouble()};
                    // (the face, give or take what a ray's rounding does)
                    double[] face = {pos.getX(), pos.getY(), pos.getZ()};
                    // (a slab's face, a carpet's: on any voxel plane)
                    h[n] = face[n] + r.nextInt(17) / 16.0 + (r.nextInt(3) - 1) * 1e-12;
                    var hit = new net.minecraft.world.phys.Vec3(h[0], h[1], h[2]);
                    String end = k == PipePlacer.ROUTE ? List.of(2, 6).stream().map(b -> PipePlacer.surfacePoint((x0, y0, z0, x1, y1, z1) -> false, pos, f, hit, b)).toList().toString()
                        : CablePlacer.surface(pos, f, h[0] - pos.getX(), h[1] - pos.getY(), h[2] - pos.getZ()).toString();
                    String was = ends.putIfAbsent(k.cell(hit, f), end);
                    if (was != null) assertEquals(was, end, k.noun + " " + f + " at " + hit);
                }
                assertTrue(ends.size() <= 17 * 81, k.noun + " " + f + ": " + ends.size() + " cells of 17 faces, the ray's rounding none more");
            }
    }
}
