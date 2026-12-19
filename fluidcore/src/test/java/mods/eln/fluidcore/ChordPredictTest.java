package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cached-LU chord predictor (Network.CHORD_PREDICT): on warm full steps whose dt and edge/wall regime match the
 * previous step's factorised Jacobian, one triangular back-solve replaces the explicit Euler guess (which is rejected
 * on stiff plants). Verifies end-state parity, iteration and flash-evaluation savings, invalidation on regime jumps,
 * dt changes, wake(), sub-steps (with CUT_SHORT false), waking held rows, dense-network skip, and the blowup guard.
 */
class ChordPredictTest {

    static Network replay(String name, double[] dt) throws Exception {
        return NetworkDump.read(ReplayTest.resource(name), dt);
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

    static void assertSameState(Network expected, Network actual, String label) {
        for (int i = 0; i < expected.nodes.size(); i++) {
            Network.Node a = expected.nodes.get(i), b = actual.nodes.get(i);
            double mScale = Math.max(1e-6 * a.V, a.mass());
            assertEquals(a.U, b.U, 1e-6 * Math.max(mScale * 1e5, Math.abs(a.U)), label + " node " + i + " energy");
            for (int k = 0; k < a.m.length; k++)
                assertEquals(a.m[k], b.m[k], 1e-6 * mScale, label + " node " + i + " mass " + k);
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
            assertSameState(off, on, name);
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

    /** Valve slams, dt changes, and wake() drop the cached LU for that tick; smooth conductance drift keeps it. */
    @Test
    void invalidationAndSmoothDrift() throws Exception {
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
            long c = net.stats.chordSteps;
            for (int i = 0; i < 5; i++) {
                for (Network.Edge e : net.edges) {
                    if (e.g > 0) e.g *= 1.01;
                    if (!Double.isNaN(e.gBack) && e.gBack > 0) e.gBack *= 1.01;
                }
                net.step(dt[0]);
            }
            assertEquals(c + 5, net.stats.chordSteps, "smooth conductance drift should keep chord active");

            // Slam a live pipe edge shut (g -> 0): must invalidate LU on the slam tick
            Network.Edge valve = null;
            for (Network.Edge e : net.edges) if (e.kind == Network.Kind.PIPE && e.g > 0) { valve = e; break; }
            assertTrue(valve != null);
            double savedG = valve.g;
            c = net.stats.chordSteps;
            valve.g = 0;
            net.step(dt[0]);
            assertEquals(c, net.stats.chordSteps, "valve shut must skip stale cached LU");
            assertEquals(0, net.stats.failures, "no failure on valve shut");

            // Next steady tick uses the freshly factored LU again
            net.step(dt[0]);
            assertEquals(c + 1, net.stats.chordSteps, "chord resumes after re-factoring");

            // Re-open the valve: invalidates again
            c = net.stats.chordSteps;
            valve.g = savedG;
            net.step(dt[0]);
            assertEquals(c, net.stats.chordSteps, "valve open must skip stale cached LU");
            net.step(dt[0]);
            assertEquals(c + 1, net.stats.chordSteps, "chord resumes after re-open");

            // dt change (e.g. background span change): invalidates on the changed-dt tick, then resumes at new dt
            c = net.stats.chordSteps;
            net.step(dt[0] * 2);
            assertEquals(c, net.stats.chordSteps, "dt change must skip cached LU");
            net.step(dt[0] * 2);
            assertEquals(c + 1, net.stats.chordSteps, "chord resumes at steady new dt");

            // wake() drops the cached LU
            c = net.stats.chordSteps;
            net.wake();
            net.step(dt[0] * 2);
            assertEquals(c, net.stats.chordSteps, "wake() must invalidate cached LU");
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keep;
        }
    }

    /** Sub-steps never run chord, and a sub-stepped step with CUT_SHORT false clears lastLUDt for the next step. */
    @Test
    void substepsNeverUseChordAndClearLastLU() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT, keep = Network.CHORD_PREDICT;
        try {
            Network.MAX_DEPTH = 3;
            Network.CUT_SHORT = false;
            Network.CHORD_PREDICT = true;
            double[] dt = new double[1];
            // feed-bubble sub-steps on step 0; with CUT_SHORT false, stepSubsteps isn't incremented, so stats.substeps must catch it
            Network net = replay("feed-bubble-beside-boiling-exchanger", dt);
            net.step(dt[0]);
            assertTrue(net.stats.substeps > 0, "expected sub-steps on step 0");
            assertEquals(0, net.stats.chordSteps, "sub-steps must never invoke chord");
            assertEquals(0, net.stats.chordRejects, "sub-steps must never invoke chord");
            // Next step at half dt (matching a sub-step's h) must also NOT reuse the sub-step's LU
            net.step(dt[0] / 2);
            assertEquals(0, net.stats.chordSteps, "sub-stepped step must clear lastLUDt even with CUT_SHORT false");
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keep;
        }
    }

    /** Small dense networks (rows <= Sparse.DENSE_BELOW) stay on Euler and never touch chord. */
    @Test
    void denseNetworkSkipsChord() throws Exception {
        boolean keep = Network.CHORD_PREDICT;
        try {
            Network.CHORD_PREDICT = true;
            double[] dt = new double[1];
            Network net = replay("air-pipe-first-steam", dt);
            for (int i = 0; i < 5; i++) net.step(dt[0]);
            assertEquals(0, net.stats.chordSteps, "dense network skips chord");
            assertEquals(0, net.stats.chordRejects, "dense network skips chord");
            assertEquals(0, net.stats.failures);
        } finally {
            Network.CHORD_PREDICT = keep;
        }
    }

    /** A component held at zero in heldLast that wakes up (external mass injection) stays finite and matches baseline. */
    @Test
    void heldRowWakingUpMatchesBaseline() {
        boolean keep = Network.CHORD_PREDICT;
        try {
            double[] airEnd = new double[2];
            for (int mode = 0; mode < 2; mode++) {
                Network.CHORD_PREDICT = mode == 1;
                Network net = new Network();
                // 10 free nodes (30 rows > DENSE_BELOW = 24), all steam/water with zero air
                Network.Node[] ns = new Network.Node[10];
                for (int i = 0; i < ns.length; i++) {
                    ns[i] = net.add(new Network.Node(0.05, 0, 0.5, false).fill(15, 0, 390 + i));
                    if (i > 0) net.connect(ns[i - 1], 0.8, ns[i], 0.8, 1e-6);
                }
                ns[0].heat = 5000;
                for (int s = 0; s < 10; s++) net.step(0.05);
                if (mode == 1) assertTrue(net.stats.chordSteps >= 5, "chord active on 10-node chain");
                // Inject air into node 0 without calling wake() (mirrors CoreStep.load copying external edits)
                ns[0].m[1] += 0.05;
                ns[0].update();
                net.step(0.05);
                assertEquals(0, net.stats.failures, "no failure when held air wakes");
                airEnd[mode] = ns[1].m[1];
            }
            assertTrue(airEnd[0] > 1e-6, "air reaches neighbour: " + airEnd[0]);
            assertEquals(airEnd[0], airEnd[1], 1e-6 * airEnd[0], "chord matches baseline on waking held row");
        } finally {
            Network.CHORD_PREDICT = keep;
        }
    }

    /** An extreme sudden heat shock trips the default blowup guard (EOS bounds or CHORD_GUARD) and recovers cleanly. */
    @Test
    void extremeShockTripsGuardAndStaysSafe() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT, keep = Network.CHORD_PREDICT;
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
            // 500 kW into one small free node pushes it past default EOS/CHORD_GUARD without breaking the full step
            for (int i = 0; i < off.nodes.size(); i++) {
                Network.Node a = off.nodes.get(i), b = on.nodes.get(i);
                if (!a.fixed && a.mass() < 0.05) {
                    a.heat += 5e5;
                    b.heat += 5e5;
                    break;
                }
            }
            Network.CHORD_PREDICT = false;
            off.step(dt[0]);
            Network.CHORD_PREDICT = true;
            on.step(dt[0]);
            assertTrue(on.stats.chordRejects > 0, "default guard rejects extreme shock");
            assertEquals(0, on.stats.failures, "no failure on extreme shock");
            assertEquals(dt[0], on.done, 1e-12, "full step covered");
            for (int i = 0; i < off.nodes.size(); i++) {
                Network.Node b = on.nodes.get(i);
                assertTrue(Double.isFinite(b.P()) && Double.isFinite(b.T()), "finite state on node " + i);
            }
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keep;
        }
    }

    private static Network buildShutValveShock(boolean chord) {
        Network net = new Network();
        Network.Node[] ns = new Network.Node[10];
        for (int i = 0; i < ns.length; i++) {
            ns[i] = net.add(new Network.Node(0.05, 0, 1.0, false).fill(15.0, i == 0 ? 0.5 : 0.05, i == 0 ? 450 : 320));
            if (i == 1) net.connect(ns[0], 0.5, ns[1], 0.5, 1e-4).kind = Network.Kind.CHECK;
            else if (i > 1) net.connect(ns[i - 1], 0.5, ns[i], 0.5, 1e-4);
        }
        Network.CHORD_PREDICT = chord;
        for (int s = 0; s < 5; s++) net.step(0.05);
        // Shut the check valve (node 0 below node 1) while nodes 1..9 sit at equilibrium and heat node 0:
        // newton(Y0) converges in 1 step, while the stale open-valve LU spills residual across the shut valve so
        // newton(Y_chord) takes 2+ steps. Forcing MAX_ITERS = 1 deterministically exercises the failed-chord retry path.
        ns[0].fill(0.5, 0.01, 295);
        ns[0].heat = 8e5;
        for (int i = 1; i < ns.length; i++) ns[i].fill(25.0, 0.4, 420);
        return net;
    }

    /** If an accepted chord guess fails Newton, solve() retries once from Y0, skips sub-stepping, and cools chord down for 1 tick. */
    @Test
    void failedChordRetriesFromY0WithoutSubstepping() {
        int depth = Network.MAX_DEPTH, maxIt = Network.MAX_ITERS;
        boolean cut = Network.CUT_SHORT, keep = Network.CHORD_PREDICT;
        double guard = Network.CHORD_GUARD;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            Network off = buildShutValveShock(false);
            Network on = buildShutValveShock(true);

            Network.CHORD_PREDICT = false;
            off.step(0.05);
            assertEquals(0, off.stats.substeps, "baseline Y0 solves in one full step");
            assertEquals(0, off.stats.failures);

            // Force MAX_ITERS = 1 so stale-LU chord (2+ iters) fails Newton while Y0 (1 iter) succeeds on retry
            Network.MAX_ITERS = 1;
            Network.CHORD_PREDICT = true;
            Network.CHORD_GUARD = 1e12;
            long ch0 = on.stats.chordSteps, rej0 = on.stats.chordRejects, ret0 = on.stats.chordRetries;
            on.step(0.05);
            assertEquals(0, on.stats.failures, "no failure after Y0 fallback");
            assertEquals(0, on.stats.substeps, "failed chord must retry from Y0 instead of sub-stepping");
            assertEquals(ch0 + 1, on.stats.chordSteps, "chord must run on shock tick");
            assertEquals(rej0, on.stats.chordRejects, "guard rejections stay separate from retries");
            assertEquals(ret0 + 1, on.stats.chordRetries, "failed chord Newton must trigger Y0 retry");
            assertTrue(on.stats.lastFail.isEmpty(), "successful retry clears stale lastFail");
            assertSameState(off, on, "chord Y0 retry");

            // One-tick cooldown: next step skips chord to refresh LU, and the step after resumes chord
            Network.MAX_ITERS = maxIt;
            Network.CHORD_GUARD = guard;
            on.nodes.get(1).heat = 5e4; // ensure the cooldown step runs Newton to factor a fresh LU
            long chAfter = on.stats.chordSteps;
            on.step(0.05);
            assertEquals(chAfter, on.stats.chordSteps, "one-tick cooldown skips chord immediately after retry");
            on.step(0.05);
            assertEquals(chAfter + 1, on.stats.chordSteps, "chord resumes after fresh LU step");
        } finally {
            Network.MAX_DEPTH = depth;
            Network.MAX_ITERS = maxIt;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keep;
            Network.CHORD_GUARD = guard;
        }
    }

    /** When remaining soft budget is below firstNs (even while still > 0), solve() skips the retry instead of starting one. */
    @Test
    void failedChordSkipsRetryWhenBudgetLow() {
        int depth = Network.MAX_DEPTH, maxIt = Network.MAX_ITERS;
        boolean cut = Network.CUT_SHORT, keep = Network.CHORD_PREDICT;
        double guard = Network.CHORD_GUARD;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            Network on = buildShutValveShock(true);

            // Large budget keeps the 1.5x hard stop far out of reach; hook moves soft deadline to 0 < remaining < firstNs
            on.budget = 10_000_000_000L;
            boolean[] gateReached = {false};
            on.testBeforeRetryGate = firstNs -> {
                gateReached[0] = firstNs > 10;
                on.deadline = System.nanoTime() + Math.max(1L, firstNs / 2);
            };
            Network.MAX_ITERS = 1;
            Network.CHORD_PREDICT = true;
            Network.CHORD_GUARD = 1e12;
            long ch0 = on.stats.chordSteps, ret0 = on.stats.chordRetries;
            on.step(0.05);
            assertTrue(gateReached[0], "must reach the retry gate with measurable firstNs (no pre-gate hard abort)");
            assertEquals(ch0 + 1, on.stats.chordSteps, "chord ran before hitting the gate");
            assertEquals(ret0, on.stats.chordRetries, "remaining budget below firstNs must skip Y0 retry");
        } finally {
            Network.MAX_DEPTH = depth;
            Network.MAX_ITERS = maxIt;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keep;
            Network.CHORD_GUARD = guard;
        }
    }

    /** During a chord retry, outOfTime() enforces the soft deadline even though stepSubsteps == 0. */
    @Test
    void retryingEnforcesSoftDeadline() {
        int depth = Network.MAX_DEPTH, maxIt = Network.MAX_ITERS;
        boolean cut = Network.CUT_SHORT, keep = Network.CHORD_PREDICT;
        double guard = Network.CHORD_GUARD;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            Network on = buildShutValveShock(true);

            // Large budget passes the gate; hook expires soft deadline right as retrying Newton begins
            on.budget = 10_000_000_000L;
            boolean[] retryEntered = {false};
            on.testBeforeRetryNewton = () -> {
                retryEntered[0] = true;
                on.deadline = System.nanoTime() - 1L;
            };
            Network.MAX_ITERS = 1;
            Network.CHORD_PREDICT = true;
            Network.CHORD_GUARD = 1e12;
            long it0 = on.stats.iterations, ret0 = on.stats.chordRetries;
            on.step(0.05);
            assertTrue(retryEntered[0], "retry hook ran");
            assertEquals(ret0 + 1, on.stats.chordRetries, "retry was entered");
            assertTrue(on.overBudget, "retrying flag must make outOfTime() honour expired soft deadline");
            assertEquals(it0 + 1, on.stats.iterations, "expired soft deadline must stop retry before iterating");
        } finally {
            Network.MAX_DEPTH = depth;
            Network.MAX_ITERS = maxIt;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keep;
            Network.CHORD_GUARD = guard;
        }
    }
}
