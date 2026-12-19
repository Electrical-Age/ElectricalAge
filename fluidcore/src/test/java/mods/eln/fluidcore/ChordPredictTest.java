package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cached-LU chord predictor (Network.CHORD_PREDICT): on warm steps whose dt and edge/wall regime match the previous
 * step's factorised Jacobian, one triangular back-solve replaces the explicit Euler guess (which is rejected on stiff
 * plants). Verifies end-state parity, iteration and flash-evaluation savings, regime-jump invalidation, smooth drift
 * tolerance (as CoreStep.load's per-tick conductances), and the blowup guard.
 */
class ChordPredictTest {

    static Network replay(String name, double[] dt) throws Exception {
        try (var in = ChordPredictTest.class.getResourceAsStream("/replay/" + name + ".txt")) {
            return NetworkDump.read(new String(in.readAllBytes(), StandardCharsets.UTF_8), dt);
        }
    }

    static Network run(String name, int n, boolean chord, long[] evalsOut) throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT, keep = Network.CHORD_PREDICT, count = MixFluid.COUNT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            Network.CHORD_PREDICT = chord;
            MixFluid.COUNT = true;
            long e0 = MixFluid.EVALS;
            double[] dt = new double[1];
            Network net = replay(name, dt);
            for (int i = 0; i < n; i++) net.step(dt[0]);
            if (evalsOut != null) evalsOut[0] = MixFluid.EVALS - e0;
            return net;
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keep;
            MixFluid.COUNT = count;
        }
    }

    @Test
    void sameEndStateForFewerIterationsAndEvals() throws Exception {
        String[] dumps = {
            "plant193", "plant69", "baughn-workshop-hx", "baughn-workshop-stuck",
            "still-sensible-1200", "turbine-plant-vacuum-pocket-behind-a-wall"
        };
        int[] steps = {50, 50, 40, 40, 20, 40};
        for (int d = 0; d < dumps.length; d++) {
            String name = dumps[d];
            long[] evalsOff = new long[1], evalsOn = new long[1];
            Network off = run(name, steps[d], false, evalsOff);
            Network on = run(name, steps[d], true, evalsOn);
            for (int i = 0; i < off.nodes.size(); i++) {
                Network.Node a = off.nodes.get(i), b = on.nodes.get(i);
                double mScale = Math.max(1e-6 * a.V, a.mass());
                assertEquals(a.U, b.U, 1e-6 * Math.max(mScale * 1e5, Math.abs(a.U)), name + " node " + i + " energy");
                for (int k = 0; k < a.m.length; k++)
                    assertEquals(a.m[k], b.m[k], 1e-6 * mScale, name + " node " + i + " mass " + k);
            }
            assertEquals(0, on.stats.failures, name + ": failures");
            assertTrue(on.stats.substeps <= off.stats.substeps, name + ": sub-steps " + on.stats.substeps + " vs " + off.stats.substeps);
            assertTrue(on.stats.chordSteps >= steps[d] / 2, name + ": chordSteps " + on.stats.chordSteps);
            assertTrue(on.stats.iterations <= 0.85 * off.stats.iterations,
                name + ": iterations " + on.stats.iterations + " vs " + off.stats.iterations);
            if (evalsOff[0] > 0) {
                assertTrue(evalsOn[0] <= 0.80 * evalsOff[0],
                    name + ": flash evals " + evalsOn[0] + " vs " + evalsOff[0]);
            }
            System.out.printf("%-42s iters %4d -> %4d, evals %6d -> %6d, chord %d (rej %d)%n",
                name, off.stats.iterations, on.stats.iterations, evalsOff[0], evalsOn[0],
                on.stats.chordSteps, on.stats.chordRejects);
        }
    }

    /** A valve slam (g -> 0 or 0 -> g) drops the cached LU for that tick, then chord resumes once re-factored. */
    @Test
    void regimeJumpInvalidatesCachedLUAndSmoothDriftKeepsIt() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT, keep = Network.CHORD_PREDICT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            Network.CHORD_PREDICT = true;
            double[] dt = new double[1];
            Network net = replay("baughn-workshop-hx", dt);
            for (int i = 0; i < 5; i++) net.step(dt[0]);
            assertTrue(net.stats.chordSteps >= 3, "warm steps use chord: " + net.stats.chordSteps);

            // Smooth 1 % conductance drift (as CoreStep.load's per-tick viscosity updates) keeps the cached LU
            long cBeforeDrift = net.stats.chordSteps;
            for (int i = 0; i < 5; i++) {
                for (Network.Edge e : net.edges) {
                    if (e.g > 0) e.g *= 1.01;
                    if (!Double.isNaN(e.gBack) && e.gBack > 0) e.gBack *= 1.01;
                }
                net.step(dt[0]);
            }
            assertEquals(cBeforeDrift + 5, net.stats.chordSteps, "smooth conductance drift should keep chord active");

            // Slam a live pipe edge shut (g -> 0): must invalidate LU on the slam tick
            Network.Edge valve = null;
            for (Network.Edge e : net.edges) if (e.kind == Network.Kind.PIPE && e.g > 0) { valve = e; break; }
            assertTrue(valve != null);
            double savedG = valve.g;
            long cBeforeSlam = net.stats.chordSteps;
            valve.g = 0;
            net.step(dt[0]);
            assertEquals(cBeforeSlam, net.stats.chordSteps, "valve shut must skip stale cached LU");
            assertEquals(0, net.stats.failures, "no failure on valve shut");

            // Next steady tick uses the freshly factored LU again
            net.step(dt[0]);
            assertEquals(cBeforeSlam + 1, net.stats.chordSteps, "chord resumes after re-factoring");

            // Re-open the valve: invalidates again
            long cBeforeOpen = net.stats.chordSteps;
            valve.g = savedG;
            net.step(dt[0]);
            assertEquals(cBeforeOpen, net.stats.chordSteps, "valve open must skip stale cached LU");
            assertEquals(0, net.stats.failures, "no failure on valve open");
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keep;
        }
    }

    /** A sudden heat shock trips the blowup guard or stays finite and matches baseline's step coverage without failures. */
    @Test
    void suddenHeatShockStaysSafeWithGuard() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT, keep = Network.CHORD_PREDICT;
        double keepGuard = Network.CHORD_GUARD;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            double[] dt = new double[1];
            Network off = replay("plant69", dt);
            Network on = replay("plant69", dt);
            for (int i = 0; i < 5; i++) {
                Network.CHORD_PREDICT = false;
                off.step(dt[0]);
                Network.CHORD_PREDICT = true;
                on.step(dt[0]);
            }
            // Inject a huge shock (500 kW per node) with a strict guard: guard fires and falls back cleanly
            Network.CHORD_GUARD = 1e-3;
            for (Network.Node n : off.nodes) if (!n.fixed) n.heat += 5e5;
            for (Network.Node n : on.nodes) if (!n.fixed) n.heat += 5e5;
            Network.CHORD_PREDICT = false;
            off.step(dt[0]);
            Network.CHORD_PREDICT = true;
            on.step(dt[0]);
            assertTrue(on.stats.chordRejects > 0, "blowup guard rejects wild chord guess");
            assertEquals(0, on.stats.failures, "no failure on heat shock");
            assertEquals(off.done, on.done, 1e-6, "same step coverage as baseline");
            for (int i = 0; i < off.nodes.size(); i++) {
                Network.Node b = on.nodes.get(i);
                assertTrue(Double.isFinite(b.P()) && Double.isFinite(b.T()), "finite state on node " + i);
            }
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keep;
            Network.CHORD_GUARD = keepGuard;
        }
    }
}
