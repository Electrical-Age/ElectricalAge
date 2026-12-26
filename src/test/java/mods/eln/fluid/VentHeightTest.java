package mods.eln.fluid;

import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;
import mods.eln.fluid.FluidWorldRebuildTest.Piece;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static mods.eln.fluid.FluidWorldRebuildTest.DOWN;
import static mods.eln.fluid.FluidWorldRebuildTest.EAST;
import static mods.eln.fluid.FluidWorldRebuildTest.UP;
import static mods.eln.fluid.FluidWorldRebuildTest.WEST;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Openings at several heights of one network each meet the air at their own height (FluidWorld.Air, #878). */
class VentHeightTest {
    static final int N = 20;
    static final double HOLE_K = 1e-11;

    @BeforeEach
    @AfterEach
    void reset() {
        FluidWorld.reset();
    }

    /** A 10 L piece, lumped into its run or its own node. */
    static Piece piece(int x, int y, boolean lump, double fill, int... faces) {
        Piece p = new Piece(x, y, 1e-2, fill, 1e-9, faces);
        p.node.lumpable = lump;
        return p;
    }

    /** A riser of n pieces at x = 0, not yet in the world; the top one with a port on side as well (-1: closed). */
    static Piece[] riser(int n, boolean lump, double fill, int side) {
        Piece[] ps = new Piece[n];
        for (int i = 0; i < n; i++)
            ps[i] = piece(0, 64 + i, lump, fill, i == 0 ? new int[]{UP} : i < n - 1 ? new int[]{DOWN, UP} : side < 0 ? new int[]{DOWN} : new int[]{DOWN, side});
        return ps;
    }

    /**
     * The 20 m riser, a hole at its foot or none and one on a side piece at its top, west of it (the network's first vent) or
     * east (the foot's is). Returns its water (kg) at the start and after s seconds.
     */
    static double[] openTop(boolean lump, double fill, boolean foot, boolean topFirst, double s) {
        FluidWorld.reset();
        Piece[] ps = riser(N, lump, fill, topFirst ? WEST : EAST);
        if (foot) ps[0].vented(HOLE_K);
        FluidWorld.add(piece(topFirst ? -1 : 1, 64 + N - 1, lump, fill, topFirst ? EAST : WEST).vented(HOLE_K));
        return run(ps, s);
    }

    /** These into the world, then s seconds: the water before and after (kg). */
    static double[] run(Piece[] ps, double s) {
        for (Piece p : ps) FluidWorld.add(p);
        double before = water();
        for (int t = 0; t < s * 20; t++) FluidWorld.INSTANCE.process(0.05);
        return new double[]{before, water()};
    }

    static double water() {
        double w = 0;
        Set<FluidNode> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (FluidDevice d : FluidWorld.devices())
            for (var port : d.fluidPorts()) {
                FluidNode r = FluidWorld.nodeFor(port.node());
                if (seen.add(r)) w += r.mWater;
            }
        return w;
    }

    /** With the first vent at the top, the foot's hole let nothing out at all (it lifted the water 20 m); a run did so either way. */
    @Test
    void aHoleAtTheFootDrainsTheRiserWhicheverVentIsFirst() {
        for (boolean lump : new boolean[]{true, false})
            for (boolean topFirst : new boolean[]{true, false}) {
                double[] w = openTop(lump, 0.95, true, topFirst, 200);
                assertTrue(w[1] < 0.1 * w[0], (lump ? "run" : "pieces") + ", top first " + topFirst + ": " + w[0] + " -> " + w[1] + " kg");
            }
    }

    /** A hole at the top alone lets no more out than stood over it. */
    @Test
    void aHoleAtTheTopKeepsTheWaterUnderIt() {
        for (boolean lump : new boolean[]{true, false}) {
            double[] w = openTop(lump, 0.95, false, true, 200);
            assertTrue(w[1] > 0.95 * w[0], (lump ? "run" : "pieces") + ": " + w[0] + " -> " + w[1] + " kg");
        }
    }

    /** A hole half way up, a shut vent at the foot (the network's first): what stands under the hole stays (the foot's air sucked it out). */
    @Test
    void aHoleHalfWayUpDoesNotSuck() {
        Piece[] ps = riser(10, false, 0.95, -1);
        ps[0].vented(HOLE_K).vents.get(0).open = 0;
        ps[5].vented(HOLE_K);
        double[] w = run(ps, 200);
        assertTrue(w[1] > 0.9 * w[0], w[0] + " -> " + w[1] + " kg");
    }

    /** With no way in for air above, the water hangs on the outside's pressure (10 m of it): a hole is one stream, no bubbles come back in. */
    @Test
    void aClosedRiserHoldsItsWaterUnderTenMetres() {
        Piece[] ps = riser(8, true, 0.95, -1);
        ps[0].vented(HOLE_K);
        double[] w = run(ps, 200);
        assertTrue(w[1] > 0.85 * w[0] && w[1] < w[0] - 1, "8 m: " + w[0] + " -> " + w[1] + " kg");
    }

    /** Still air: an upright pipe of air as warm as outside, open at both ends, has no draught (it had 230 Pa of it). */
    @Test
    void anOpenRiserOfAirHasNoDraught() {
        openTop(false, 0, true, true, 60);
        for (FluidDevice d : FluidWorld.devices())
            for (var v : d.fluidVents()) {
                double hole = Math.abs(v.edge.flow), breeze = v.k * 10 * 1.2 / Water.MU_AIR;   // (what 10 Pa would drive)
                assertTrue(hole < breeze, "through a hole: " + hole + " kg/s, 10 Pa would drive " + breeze);
            }
    }
}
