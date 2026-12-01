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
 * A client's route on the wire (RouteSync.readSteps): a route comes back as it went; steps on no face, an outer corner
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
}
