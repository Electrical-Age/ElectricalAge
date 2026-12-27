package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A node that fills up in the middle of a step under a wide gas-only edge (a chimney's stack): the liquid
 * stays. The edge took its float's opening at the step's start, and boiled liquid off to carry once the gas had gone.
 */
class GasOnlyFillTest {
    /** Fill 50 L from share by a 4 m^3 tank at bar: {water out by the edge (kg), redone steps, the node's level at the end}. */
    static double[] fill(double share, double bar, double gIn, double dt, double seconds) {
        Network net = new Network();
        double V = 0.05, R = 287.05, T = 293.15, atm = 1.01325e5;
        net.add(new Network.Node(V, 0, 1, false).fill(share * V * 958, atm * (1 - share) * V / (R * T), T));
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
        return new double[]{out, net.stats.bleedRedos, net.nodes.get(0).fluid.liquidWindow(1.0)};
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

    /** A purge valve on a line fed with water bleeds the last of its air, and then no step is run twice. */
    @Test
    void aPurgeValveBleedsItsLineFull() {
        for (double bar : new double[]{2, 3, 5})
            for (double gIn : new double[]{1e-6, 1e-5})
                for (double dt : new double[]{0.05, 1}) {
                    Network net = new Network();
                    double V = 0.003, R = 287.05, T = 293.15, atm = 1.01325e5;
                    net.add(new Network.Node(V, 0, 1, false).fill(0.5 * V * 958, atm * 0.5 * V / (R * T), T));
                    net.add(new Network.Node(1000, 1, 1, true).fill(0, atm * 1000 / (R * T), T));
                    net.add(new Network.Node(4, 0, 1, false).fill(3600, bar * 1e5 * 0.4 / (R * T), T));
                    Network.Edge up = net.connect(net.nodes.get(0), 1.0, net.nodes.get(1), 0.0, 1e-6);
                    up.kind = Network.Kind.CHECK;
                    up.gasOnly = true;
                    net.connect(net.nodes.get(2), 0.5, net.nodes.get(0), 0.5, gIn);
                    for (int i = 0; i < 300 / dt; i++) net.step(dt);
                    String at = String.format("%.0f bar, g %.0e, %.2f s: ", bar, gIn, dt);
                    double air = net.nodes.get(0).m[1];
                    assertTrue(air < 0.02 * atm * 0.5 * V / (R * T), at + "air left " + air);
                    long redos = net.stats.bleedRedos;
                    for (int i = 0; i < 20; i++) net.step(dt);
                    assertEquals(redos, net.stats.bleedRedos, at + "steps still run twice");
                }
    }

    /** Two vessels in a row, both under a wide gas-only edge: held at one, the liquid doesn't go out at the other. */
    @Test
    void twoInARowKeepTheirLiquid() {
        for (double dt : new double[]{0.05, 1})
            for (double gIn : new double[]{6e-5, 4e-4})
                for (int c = 0; c < 5; c++) {
                    Network net = new Network();
                    double V = 0.05, R = 287.05, T = 293.15, atm = 1.01325e5, share = 0.8 + 0.03 * c;
                    net.add(new Network.Node(V, 0, 1, false).fill(share * V * 958, atm * (1 - share) * V / (R * T), T));
                    net.add(new Network.Node(V, 0, 1, false).fill((share - 0.05) * V * 958, atm * (1.05 - share) * V / (R * T), T));
                    net.add(new Network.Node(1000, 1, 1, true).fill(0, atm * 1000 / (R * T), T));
                    net.add(new Network.Node(4, 0, 1, false).fill(3600, 1e6 * 0.4 / (R * T), T));
                    Network.Edge[] up = new Network.Edge[2];
                    for (int i = 0; i < 2; i++) {
                        up[i] = net.connect(net.nodes.get(i), 1.0, net.nodes.get(2), 0.0, 0.2);
                        up[i].kind = Network.Kind.CHECK;
                        up[i].gasOnly = true;
                    }
                    net.connect(net.nodes.get(3), 0.5, net.nodes.get(0), 0.5, gIn);
                    net.connect(net.nodes.get(0), 0.5, net.nodes.get(1), 0.5, gIn);
                    double out = 0;
                    for (int i = 0; i < 20 / dt; i++) {
                        net.step(dt);
                        for (Network.Edge e : up) if (e.moved != null) out += e.moved[0];
                    }
                    assertTrue(out < 0.02, String.format("%.2f s, g %.0e, from %.2f: %.3f kg of water went out", dt, gIn, share, out));
                }
    }

    /** Air pumped through a nearly full line goes out at its purge valve: no step run twice, no pressure built up. */
    @Test
    void airThroughANearlyFullLineGoesOut() {
        for (double kgS : new double[]{0.001, 0.005})
            for (double dt : new double[]{0.05, 1}) {
                Network net = new Network();
                double V = 0.003, R = 287.05, T = 293.15, atm = 1.01325e5;
                net.add(new Network.Node(V, 0, 1, false).fill(0.995 * V * 958, atm * 0.005 * V / (R * T), T));
                net.add(new Network.Node(1000, 1, 1, true).fill(0, atm * 1000 / (R * T), T));
                net.add(new Network.Node(1000, 1, 1, true).fill(0, 10 * atm * 1000 / (R * T), T));
                Network.Edge up = net.connect(net.nodes.get(0), 1.0, net.nodes.get(1), 0.0, 1e-6);
                up.kind = Network.Kind.CHECK;
                up.gasOnly = true;
                net.connect(net.nodes.get(2), 1.0, net.nodes.get(0), 1.0, kgS / 9e5);
                double worst = 0;
                for (int i = 0; i < 60 / dt; i++) {
                    net.step(dt);
                    worst = Math.max(worst, net.nodes.get(0).P());
                }
                String at = String.format("%.0f g/s, %.2f s", 1000 * kgS, dt);
                assertEquals(0, net.stats.bleedRedos, at);
                // (the narrow valve, most of its port under water, needs a third of a bar for 5 g/s; the pump has 10)
                assertTrue(worst < 2 * atm, at + ": " + worst + " Pa");
            }
    }

    /** A chimney whose float has all but shut as the fill starts (its g far under WIDE_G) is as wide as ever: still held. */
    @Test
    void aFloatAlmostShutIsStillWide() {
        for (double openG : new double[]{0.2, Double.NaN}) {
            double worst = 0;
            for (double g : new double[]{5e-4, 9e-4})
                for (int c = 0; c < 20; c++) {
                    Network net = new Network();
                    double V = 0.05, R = 287.05, T = 350, atm = 1.01325e5, share = 0.9 + 0.005 * c;
                    net.add(new Network.Node(V, 0, 1, false).fill(share * V * 958, atm * (1 - share) * V / (R * T), T));
                    net.add(new Network.Node(1000, 1, 1, true).fill(0, atm * 1000 / (R * 293.15), 293.15));
                    net.add(new Network.Node(4, 0, 1, false).fill(3600, 1e6 * 0.4 / (R * T), T));
                    Network.Edge up = net.connect(net.nodes.get(0), 1.0, net.nodes.get(1), 0.0, g);
                    up.kind = Network.Kind.CHECK;
                    up.gasOnly = true;
                    up.openG = openG;
                    net.connect(net.nodes.get(2), 0.5, net.nodes.get(0), 0.5, 6e-5);
                    double out = 0;
                    for (int i = 0; i < 100; i++) {
                        net.step(0.05);
                        out += up.moved == null ? 0 : up.moved[0];
                    }
                    worst = Math.max(worst, out);
                }
            if (Double.isNaN(openG)) assertTrue(worst > 0.05, "judged by its g it lost only " + worst + " kg: the test doesn't bite");
            else assertTrue(worst < 0.03, worst + " kg of water went out");
        }
    }

    /** A full line that boils under a purge valve blows its own steam: a narrow valve is never held. */
    @Test
    void aBoilingLineBlowsItsSteam() {
        for (double dt : new double[]{0.05, 1}) {
            Network net = new Network();
            double V = 0.05, R = 287.05, T = 368, atm = 1.01325e5;
            net.add(new Network.Node(V, 0, 1, false).fill(0.95 * V * 958, atm * 0.05 * V / (R * T), T));
            net.add(new Network.Node(1000, 1, 1, true).fill(0, atm * 1000 / (R * 293.15), 293.15));
            net.add(new Network.Node(4, 0, 1, false).fill(3600, 1.5e5 * 0.4 / (R * T), T));
            Network.Edge up = net.connect(net.nodes.get(0), 1.0, net.nodes.get(1), 0.0, 1e-6);
            up.kind = Network.Kind.CHECK;
            up.gasOnly = true;
            net.connect(net.nodes.get(2), 0.5, net.nodes.get(0), 0.5, 1e-4).kind = Network.Kind.CHECK;
            net.nodes.get(0).heat = 1e5;
            double worst = 0, out = 0;
            for (int i = 0; i < 180 / dt; i++) {
                net.step(dt);
                worst = Math.max(worst, net.nodes.get(0).P());
                out += up.moved == null ? 0 : up.moved[0];
            }
            // (held to the gas it had, it let out 0.06 kg at 1 s)
            assertTrue(out > 1, dt + " s: " + out + " kg of steam out, worst " + worst + " Pa");
            assertEquals(0, net.stats.bleedRedos, dt + " s, worst " + worst + " Pa");
        }
    }
}
