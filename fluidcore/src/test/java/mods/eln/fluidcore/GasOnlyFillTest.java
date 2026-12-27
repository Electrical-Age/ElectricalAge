package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A node that fills up in the middle of a step under a wide gas-only edge (a chimney's stack; a purge valve): the liquid
 * stays. The edge took its float's opening at the step's start, and boiled liquid off to carry once the gas had gone.
 */
class GasOnlyFillTest {
    /** Fill 50 L from share by a 4 m^3 tank at bar: {water out by the edge (kg), redone steps, the node's level at the end}. */
    static double[] fill(double share, double bar, double gIn, double dt, double seconds) {
        Network net = new Network();
        double V = 0.05, R = 287.05, T = 293.15, atm = 1.01325e5;
        net.add(new Network.Node(V, 0, 1, false).fill(share * V * 998, atm * (1 - share) * V / (R * T), T));
        net.add(new Network.Node(1000, 1, 1, true).fill(0, atm * 1000 / (R * T), T));
        net.add(new Network.Node(4, 0, 1, false).fill(3600, bar * 1e5 * 0.4 / (R * T), T));
        Network.Edge up = net.connect(net.nodes.get(0), 1.0, net.nodes.get(1), 0.0, 0.2);
        up.kind = Network.Kind.CHECK;
        up.gasOnly = true;
        net.connect(net.nodes.get(2), 0.5, net.nodes.get(0), 0.5, gIn);
        double out = 0;
        for (int i = 0; i < seconds / dt; i++) {
            net.step(dt);
            out += up.moved == null ? 0 : up.moved[0];
        }
        return new double[]{out, net.stats.floatRedos, net.nodes.get(0).fluid.liquidWindow(1.0)};
    }

    @Test
    void aFillingNodeKeepsItsLiquid() {
        long redos = 0;
        for (double bar : new double[]{3, 10})
            for (double dt : new double[]{0.05, 1})
                for (double gIn : new double[]{1e-5, 6e-5})
                    for (int c = 0; c < 10; c++) {
                        double[] r = fill(0.8 + 0.01 * c, bar, gIn, dt, 20);
                        redos += r[1];
                        assertTrue(r[0] < 0.01, String.format("%.0f bar, %.2f s, g %.0e, from %.2f: %.3f kg of water went out", bar, dt, gIn, 0.8 + 0.01 * c, r[0]));
                    }
        assertTrue(redos > 0, "no fill ended in the middle of a step: the test doesn't bite");
    }

    /** A node that stays part empty never has a step done twice. */
    @Test
    void gasBlownThroughIsLeftAlone() {
        assertEquals(0, fill(0.3, 1.2, 1e-7, 0.05, 20)[1]);
    }
}
