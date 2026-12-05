package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A gas-only relief regulator (a Flare Stack's tip): it lets its node's gas out over its set point and never its liquid,
 * whatever the level, and its Jacobian is exact.
 */
class GasReliefTest {
    static final double DT = 0.05, SET = 1.01325e5 + 300;

    static Network rig(double liquidShare, double airBar, boolean gasOnly) {
        Network net = new Network();
        double V = 0.004;
        double mw = liquidShare * V * 958;
        net.add(new Network.Node(V, 0, 1, false).fill(mw, airBar * 1e5 * (1 - liquidShare) * V / (287.05 * 300), 300));
        net.add(new Network.Node(1000, 2, 1, true).fill(0, 1.01325e5 * 1000 / (287.05 * 293), 293));
        Network.Edge e = net.connect(net.nodes.get(0), 1.0, net.nodes.get(1), 0.5, 5e-5);
        e.kind = Network.Kind.REGULATOR;
        e.relief = true;
        e.setPa = SET;
        e.gasOnly = gasOnly;
        return net;
    }

    /** The water share of what a relief vent passed over 200 steps from a node at this liquid share, air at 3 bar. */
    static double waterShare(double share, boolean gasOnly, double[] pEnd) {
        Network net = rig(share, 3, gasOnly);
        double water = 0, all = 0;
        for (int s = 0; s < 200; s++) {
            net.step(DT);
            double[] m = net.edges.get(0).moved;
            water += m[0];
            all += m[0] + m[1];
        }
        pEnd[0] = net.nodes.get(0).P();
        return water / all;
    }

    @Test
    void itLetsTheGasOutAndNeverTheLiquid() {
        for (double share : new double[]{0.5, 0.95, 0.97, 0.985, 0.995}) {
            double[] p = new double[1];
            double w = waterShare(share, true, p);
            // (the gas at 3 bar and 300 K is some 1 % water vapour by mass; liquid would be all water)
            assertTrue(w < 0.05, String.format("share %.3f: %.4f of what it let out was water", share, w));
            assertTrue(p[0] < SET + 3000, String.format("share %.3f: relieved to %.0f Pa", share, p[0]));
        }
    }

    /** The same regulator drawing at its port (not gas only) takes the liquid of a node full to its port: the test bites. */
    @Test
    void notGasOnlyItTakesTheLiquid() {
        double w = waterShare(0.995, false, new double[1]);
        assertTrue(w > 0.5, String.format("%.4f of what it let out was water", w));
    }

    @Test
    void itsJacobianIsExact() {
        for (double share : new double[]{0.5, 0.97, 0.995}) {
            Network net = rig(share, 1.02, true);
            String r = net.checkJacobian(DT);
            double worst = Double.parseDouble(r.substring(0, r.indexOf(' ')));
            assertTrue(worst < 1e-4, "share " + share + ": the Jacobian against finite differences, worst " + r);
        }
    }
}
