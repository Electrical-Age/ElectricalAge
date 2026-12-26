package mods.eln.fluid;

import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Openings at several heights of one network each meet the air at their own height (FluidWorld.Air, #878). */
class VentHeightTest {
    static final Object LEVEL = new Object();
    static final int DOWN = 0, UP = 1, WEST = 4, EAST = 5;

    static final class Piece implements FluidDevice {
        final FluidNode node;
        final List<FluidPort> ports;
        final List<Vent> vents;

        Piece(int x, int y, boolean lump, double fill, boolean hole, int... faces) {
            node = new FluidNode(1e-2, y, 1, false).fill(fill * 1e-2 * Water.RHO_L, Water.P_ATM, 293.15);
            node.lumpable = lump;
            long pos = new BlockPos(x, y, 0).asLong();
            FluidPort[] ps = new FluidPort[faces.length];
            for (int i = 0; i < faces.length; i++) ps[i] = new FluidPort(node, pos, faces[i], faces[i] == DOWN ? 0 : faces[i] == UP ? 1 : 0.5, 1e-9);
            ports = List.of(ps);
            Vent v = new Vent(node, 0.5, 1e-11);
            v.open = 1;
            vents = hole ? List.of(v) : List.of();
        }

        public Object fluidLevel() {
            return LEVEL;
        }

        public List<FluidPort> fluidPorts() {
            return ports;
        }

        public List<Vent> fluidVents() {
            return vents;
        }

    }

    @BeforeEach
    @AfterEach
    void reset() {
        FluidWorld.reset();
    }

    static final int N = 20;

    /**
     * A 20 m riser of 1 m pieces (one run, or each its own node), a hole at its foot and one on a side piece at its top, west
     * of it (the network's first vent) or east (the foot's is). Returns its water (kg) at the start and after s seconds.
     */
    static double[] riser(boolean lump, double fill, boolean foot, boolean topFirst, double s) {
        FluidWorld.reset();
        int side = topFirst ? WEST : EAST;
        for (int i = 0; i < N; i++) {
            int[] f = i == 0 ? new int[]{UP} : i == N - 1 ? new int[]{DOWN, side} : new int[]{DOWN, UP};
            FluidWorld.add(new Piece(0, 64 + i, lump, fill, i == 0 && foot, f));
        }
        FluidWorld.add(new Piece(topFirst ? -1 : 1, 64 + N - 1, lump, fill, true, topFirst ? EAST : WEST));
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
                double[] w = riser(lump, 0.95, true, topFirst, 200);
                assertTrue(w[1] < 0.1 * w[0], (lump ? "run" : "pieces") + ", top first " + topFirst + ": " + w[0] + " -> " + w[1] + " kg");
            }
    }

    /** A hole at the top alone lets no more out than stood over it. */
    @Test
    void aHoleAtTheTopKeepsTheWaterUnderIt() {
        for (boolean lump : new boolean[]{true, false}) {
            double[] w = riser(lump, 0.95, false, true, 200);
            assertTrue(w[1] > 0.95 * w[0], (lump ? "run" : "pieces") + ": " + w[0] + " -> " + w[1] + " kg");
        }
    }

    /** Still air: an upright pipe of air as warm as outside, open at both ends, has no draught (it had 230 Pa of it). */
    @Test
    void anOpenRiserOfAirHasNoDraught() {
        riser(false, 0, true, true, 60);
        for (FluidDevice d : FluidWorld.devices())
            for (var v : d.fluidVents()) {
                double hole = Math.abs(v.edge.flow), breeze = v.k * 10 * 1.2 / Water.MU_AIR;   // (what 10 Pa would drive)
                assertTrue(hole < breeze, "through a hole: " + hole + " kg/s, 10 Pa would drive " + breeze);
            }
    }
}
