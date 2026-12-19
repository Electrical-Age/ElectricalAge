package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Network.bubbleBand: which pipes take a wider band at a step's start, and how wide. */
class BubbleBandTest {
    static final double V = 1.9e-4, DT = 0.8, G = 7e-5;

    /** A pipe piece 93 % full of 39 C water with an air bubble of ma kg (0: a steam pocket). */
    static Network.Node bubble(Network net, double ma, boolean fixed) {
        return net.add(new Network.Node(V, 0, 0.0625, fixed).fill(0.93 * V * 992, ma, 312));
    }

    static Network.Node full(Network net) {
        return net.add(new Network.Node(V, 0, 0.0625, false).fill(V * 992, 0, 312));
    }

    @Test
    void aBubblesGasPortBesideLiquidTakesTheBand() {
        Network net = new Network();
        Network.Edge e = net.connect(bubble(net, 7e-6, false), 1.0, full(net), 0.5, G);
        double band = Network.bubbleBand(e, DT);
        assertTrue(band > Network.SPLIT_DP && band <= Network.BUBBLE_MAX, "band " + band);
    }

    @Test
    void theBandGrowsWithTheGassPressureUpToItsCap() {
        Network net = new Network();
        Network.Edge low = net.connect(bubble(net, 2.5e-6, false), 1.0, full(net), 0.5, G);
        Network.Edge high = net.connect(bubble(net, 7e-5, false), 1.0, full(net), 0.5, G);
        double a = Network.bubbleBand(low, DT), b = Network.bubbleBand(high, DT);
        assertTrue(a > Network.SPLIT_DP + 1 && a < Network.BUBBLE_MAX - 5, "a small bubble's band: " + a);
        assertEquals(Network.BUBBLE_MAX, b, 1e-9, "ten times the air: capped");
    }

    @Test
    void noBandWhereThereIsNoFlipOrNoStiffBubble() {
        Network net = new Network();
        // (both ports under the water line: alike draws)
        assertTrue(Double.isNaN(Network.bubbleBand(net.connect(bubble(net, 7e-6, false), 0.0, full(net), 0.5, G), DT)), "alike draws");
        assertTrue(Double.isNaN(Network.bubbleBand(net.connect(bubble(net, 0, false), 1.0, full(net), 0.5, G), DT)), "a steam pocket");
        assertTrue(Double.isNaN(Network.bubbleBand(net.connect(bubble(net, 7e-6, true), 1.0, full(net), 0.5, G), DT)), "a fixed node");
        assertTrue(Double.isNaN(Network.bubbleBand(net.connect(full(net), 1.0, full(net), 0.5, G), DT)), "full of liquid");
        Network.Edge own = net.connect(bubble(net, 7e-6, false), 1.0, full(net), 0.5, G);
        own.band = 0.5;
        assertTrue(Double.isNaN(Network.bubbleBand(own, DT)), "an edge with its own band");
        Network.Edge vent = net.connect(bubble(net, 7e-6, false), 1.0, full(net), 0.5, G);
        vent.gasOnly = true;
        assertTrue(Double.isNaN(Network.bubbleBand(vent, DT)), "a gas-only edge");
        Network.Node big = net.add(new Network.Node(V, 0, 0.0625, false).fill(0.5 * V * 992, 7e-5, 312));
        assertTrue(Double.isNaN(Network.bubbleBand(net.connect(big, 1.0, full(net), 0.5, G), DT)), "half full: no bubble");
    }
}
