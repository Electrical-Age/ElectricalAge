package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The PUMP component: its curve, its shut-off head, the work it puts into the fluid, and its slopes. */
class PumpTest {
    static final double DT = 0.05;

    static Network.Edge pump(Network net, Network.Node a, Network.Node b, double qMax, double h0) {
        Network.Edge e = net.connect(a, 0, b, 0, 0);
        e.kind = Network.Kind.PUMP;
        e.qMax = qMax;
        e.h0 = h0;
        return e;
    }

    /** Between two big fixed vessels, the flow follows speed qMax sqrt(1 - dp / h0). */
    @Test
    void itFollowsItsCurve() {
        for (double share : new double[]{0, 0.25, 0.5, 0.8}) {
            Network net = new Network();
            double h0 = 10e5;
            // (air for a gas pressure p over 0.5 m^3 of water in 1 m^3: p 0.5 / (R T))
            var in = net.add(new Network.Node(1, 0, 1, true).fill(500, 1e5 * 0.5 / (287.05 * 300), 300));
            double pOut = Network.portP(in, 0) + share * h0 - 500 * 9.81 * 0.5 / 0.5;
            var out = net.add(new Network.Node(1, 0, 1, true).fill(500, Math.max(1e3, pOut) * 0.5 / (287.05 * 300), 300));
            var e = pump(net, in, out, 0.2, h0);
            e.speed = 0.8;
            net.step(DT);
            double dp = Network.portP(out, 0) - Network.portP(in, 0);
            double want = 0.8 * 0.2 * Math.sqrt(Math.max(0, 1 - dp / h0));
            System.out.printf("pump curve: back %.3f of h0: %.5f kg/s, curve %.5f%n", dp / h0, e.flow, want);
            // (to the smoothing's few percent of the free flow near the shut-off)
            assertEquals(want, e.flow, 0.04 * 0.16, "flow at " + dp / h0 + " of the shut-off head");
        }
    }

    /** Into a closed, liquid-full vessel it stops at about its shut-off head over its inlet. */
    @Test
    void itStopsAtItsShutOffHead() {
        Network net = new Network();
        double h0 = 8e5;
        var sump = net.add(new Network.Node(1, 0, 1, true).fill(800, 0.3, 300));
        var vessel = net.add(new Network.Node(1e-3, 0, 1, false).fill(0.8, 2e-4, 300));
        System.out.printf("pump shut-off: start %.3f bar over the sump%n", (Network.portP(vessel, 0) - Network.portP(sump, 0)) / 1e5);
        var e = pump(net, sump, vessel, 0.05, h0);
        for (int s = 0; s < 400; s++) net.step(DT);
        double lift = Network.portP(vessel, 0) - Network.portP(sump, 0);
        System.out.printf("pump shut-off: lift %.4f of h0, flow %.3g kg/s, failures %d%n", lift / h0, e.flow, net.stats.failures);
        assertTrue(lift > 0.97 * h0 && lift < 1.08 * h0, "lift " + lift / h0 + " of h0");
        assertTrue(Math.abs(e.flow) < 1e-3 * 0.05, "it has stopped: " + e.flow);
        assertEquals(0, net.stats.failures, "failed sub-steps");
    }

    /** Between two closed vessels, everything it does to the fluid shows up as energy: dU = sum of work dt. */
    @Test
    void itsWorkIsTheFluidsEnergy() {
        Network net = new Network();
        var a = net.add(new Network.Node(2e-3, 0, 1, false).fill(1.5, 1e-3, 300));
        var b = net.add(new Network.Node(2e-3, 0, 1, false).fill(0.5, 1e-3, 300));
        var e = pump(net, a, b, 0.02, 3e5);
        double u0 = a.U + b.U, m0 = a.mass() + b.mass(), work = 0;
        for (int s = 0; s < 2000; s++) {
            net.step(DT);
            work += e.work * DT;
        }
        double u1 = a.U + b.U;
        System.out.printf("pump work: %.2f J done, energy rose %.2f J; b at %.3f bar over a%n", work, u1 - u0, (b.P() - a.P()) / 1e5);
        assertEquals(m0, a.mass() + b.mass(), 1e-12 * m0, "mass");
        assertTrue(work > 0, "it did work");
        assertEquals(work, u1 - u0, 1e-6 * Math.abs(u0) + 1e-3 * work, "the fluid's energy rose by the work");
    }

    /**
     * On gas: a liquid pump loses its prime (head and flow scale with the density drawn), an anyPhase pump (the inline
     * pump; Baughn 2026-11-15: it should work as well on gas as on liquid) keeps its head. From an atmosphere of steam-free
     * air into a closed 1 L vessel of air, 2 bar shut-off head: the anyPhase pump lifts it most of the way; the liquid
     * pump hardly at all. Mass is kept and nothing fails.
     */
    @Test
    void anyPhasePumpKeepsItsHeadOnGas() {
        double[] lift = new double[2];
        for (int k = 0; k < 2; k++) {
            Network net = new Network();
            double h0 = 2e5;
            var air = net.add(new Network.Node(1e3, 0, 1, true).fill(0, 1e5 * 1e3 / (287.05 * 300), 300));
            var vessel = net.add(new Network.Node(1e-3, 0, 1, false).fill(0, 1e5 * 1e-3 / (287.05 * 300), 300));
            var e = pump(net, air, vessel, 0.1, h0);
            e.anyPhase = k == 1;
            double m0 = vessel.mass();
            for (int s = 0; s < 400; s++) net.step(DT);
            lift[k] = vessel.P() - air.P();
            System.out.printf("pump on air (anyPhase %s): lift %.3f bar, vessel %.3g -> %.3g kg, %.1f C, failures %d%n", e.anyPhase, lift[k] / 1e5,
                m0, vessel.mass(), vessel.T() - 273.15, net.stats.failures);
            assertEquals(0, net.stats.failures, "failed sub-steps");
        }
        assertTrue(lift[0] < 0.05 * 2e5, "a liquid pump on gas makes next to no head: " + lift[0]);
        assertTrue(lift[1] > 0.7 * 2e5, "an anyPhase pump makes most of its head on gas: " + lift[1]);
    }

    /**
     * An inline pump running dry (Incognito, 2026-12-28): its inlet at 0.1 Pa, 2.6 bar behind it. It moves nothing to speak
     * of, and must put next to nothing into the fluid; with gas's work taken as volume times lift it gave 87 W for
     * ever, and had the oil shut in behind it at 470 C. From an atmosphere with a small lift the work is still volume
     * times lift. The slope in the drive follows.
     */
    @Test
    void anyPhasePumpAtAVacuumDoesNoWork() {
        double[] p = {0.1, 1e5, 1e5}, up = {2.6e5, 2.6e5, 1e3}, share = new double[3];
        for (int k = 0; k < 3; k++) {
            Network net = new Network();
            var a = net.add(new Network.Node(1e-3, 0, 1, false).fill(0, p[k] * 1e-3 / (287.05 * 300), 300));
            var b = net.add(new Network.Node(1e-3, 0, 1, false).fill(0, (p[k] + up[k]) * 1e-3 / (287.05 * 300), 300));
            var e = pump(net, a, b, 0.1, 2.5e6);
            e.anyPhase = true;
            double[] w = Network.pumpWork(e);
            e.anyPhase = false;
            e.h0 = 2.5e6 / Network.prime(e);   // (the same head and flow as the anyPhase pump's, its work volume times lift)
            share[k] = w[0] / Network.pumpWork(e)[0];
            e.anyPhase = true;
            e.h0 = 2.5e6;
            // (the slope in the drive, by the outlet's pressure)
            double d = 1, dp = Network.portP(a, 0) - Network.portP(b, 0);
            e.boost = d;
            double hi = Network.pumpWork(e)[0];
            e.boost = -d;
            double lo = Network.pumpWork(e)[0];
            e.boost = 0;
            System.out.printf("pump from %.1f Pa up %.0f Pa (dp %.0f): %.4g W, %.4g of volume x lift; slope %.4g, by differences %.4g%n", p[k], up[k], dp, w[0],
                share[k], w[1], (hi - lo) / (2 * d));
            assertEquals((hi - lo) / (2 * d), w[1], 1e-3 * Math.abs(w[1]) + 1e-12, "slope");
        }
        assertTrue(share[0] < 1e-3, "from a vacuum: " + share[0]);
        assertTrue(share[1] > 0.5 && share[1] < 0.8, "compressed 3.6 times, the adiabatic work: " + share[1]);
        assertTrue(share[2] > 0.98 && share[2] <= 1, "a small lift: " + share[2]);
    }

    /** The same through whole steps (20 s, water shut in behind a pump at a vacuum): the water stays cool. It warmed by 8 K. */
    @Test
    void waterBehindADryPumpStaysCool() {
        Network net = new Network();
        var a = net.add(new Network.Node(1e3, 0, 1, true).fill(0, 0.1 * 1e3 / (287.05 * 300), 300));
        var b = net.add(new Network.Node(1e-4, 0, 1, false).fill(0.05, 2.6e5 * 5e-5 / (287.05 * 300), 300));
        var e = pump(net, a, b, 0.1, 2.5e6);
        e.anyPhase = true;
        double T0 = b.T();
        for (int s = 0; s < 400; s++) net.step(DT);
        System.out.printf("water behind a dry pump: %.2f -> %.2f K, %.3g W%n", T0, b.T(), e.work);
        assertEquals(0, net.stats.failures, "failed sub-steps");
        assertEquals(T0, b.T(), 0.1, "it stays cool");
    }

    /** An anyPhase pump under water works as a liquid pump does; at the water's surface, half gas, its slopes hold. */
    @Test
    void anyPhasePumpOnWaterAndAtItsSurface() {
        double[] work = new double[2];
        for (int k = 0; k < 2; k++) {
            Network net = new Network();
            var a = net.add(new Network.Node(2e-3, 0, 1, false).fill(1.5, 1e-3, 300));
            var b = net.add(new Network.Node(2e-3, 0, 1, false).fill(0.5, 5e-3, 300));
            var e = pump(net, a, b, 0.02, 3e5);
            e.anyPhase = k == 1;
            for (int s = 0; s < 40; s++) {
                net.step(DT);
                work[k] += e.work * DT;
            }
        }
        System.out.printf("40 steps on water: %.4g J, anyPhase %.4g J%n", work[0], work[1]);
        assertTrue(work[0] > 0);
        assertEquals(work[0], work[1], 1e-6 * work[0], "on water");
        Network net = new Network();
        var a = net.add(new Network.Node(1e-1, 0, 1, true).fill(1.0, 1e-1, 300));
        var b = net.add(new Network.Node(2e-3, 0, 1, false).fill(0.5, 3e-3, 320));
        var e = pump(net, a, b, 0.02, 3e5);
        e.anyPhase = true;
        // (before it nears its shut-off head: there the flow's own slope, in the mass rows, outruns the differences)
        for (int s = 0; s < 15; s++) {
            net.step(DT);
            assertTrue(e.work > 0 && e.wetA > 0.05 && e.wetA < 0.95, "at the surface: " + e.wetA);
            String r = net.checkJacobian(DT);
            double worst = Double.parseDouble(r.substring(0, r.indexOf(' ')));
            assertTrue(worst < 1e-3, "step " + s + ": " + r);
        }
    }

    @Test
    void slopesMatchFiniteDifferences() {
        Network net = new Network();
        var a = net.add(new Network.Node(2e-3, 0, 1, false).fill(1.5, 1e-3, 300));
        var b = net.add(new Network.Node(2e-3, 0.2, 1, false).fill(0.5, 1e-3, 320));
        pump(net, a, b, 0.02, 3e5);
        for (int s = 0; s < 60; s++) {
            String r = net.checkJacobian(DT);
            double worst = Double.parseDouble(r.substring(0, r.indexOf(' ')));
            assertTrue(worst < 1e-3, "step " + s + ": " + r);
            net.step(DT);
        }
    }
}
