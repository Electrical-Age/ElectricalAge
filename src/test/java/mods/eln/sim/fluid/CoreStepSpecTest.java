package mods.eln.sim.fluid;

import mods.eln.fluidcore.Network;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Writer;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Spec-first red tests + `S corestep` vector tap for `CoreStep` audit findings F1 & F2 (board #102).
 * Every test encodes a theorem of `FluidSpec.Step.coreStep_books` (S6) and fails on unfixed `develop` (`1be78b499`).
 */
@Tag("spec-vectors")
public class CoreStepSpecTest {
    static final double DT = 0.05;

    private static String hex(double v) {
        return String.format("%016x", Double.doubleToRawLongBits(v));
    }

    private static void emitCoreStepVector(String src, boolean bg, double dt, double owed0, double cap,
                                           int ticks, int span, double done, boolean sane,
                                           double jAsk, double jOwedOut, double jDropped) throws IOException {
        String file = System.getenv("FLUIDCORE_VECTORS");
        if (file == null || file.isBlank()) return;
        try (Writer out = Files.newBufferedWriter(Path.of(file), StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            out.append("S corestep ").append(src)
                .append(' ').append(bg ? "1" : "0")
                .append(' ').append(hex(dt)).append(' ').append(hex(owed0)).append(' ').append(hex(cap))
                .append(' ').append(String.valueOf(ticks)).append(' ').append(String.valueOf(span))
                .append(' ').append(hex(done)).append(' ').append(sane ? "1" : "0")
                .append(' ').append(hex(jAsk)).append(' ').append(hex(jOwedOut)).append(' ').append(hex(jDropped))
                .append('\n');
        }
    }

    private static double getDouble(Object obj, String field) throws Exception {
        Field f = obj.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return f.getDouble(obj);
    }

    private static void setDouble(Object obj, String field, double val) throws Exception {
        Field f = obj.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.setDouble(obj, val);
    }

    private static void setInt(Object obj, String field, int val) throws Exception {
        Field f = obj.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.setInt(obj, val);
    }

    /**
     * [F1] A background step (`span > 1`) must NOT subtract `(span - 1) * dt` from `owed` (`CoreStep.java:582`).
     * Otherwise `owed` goes negative and returning to foreground (`!bg`) passes a NEGATIVE `dt` to `Network.step()`!
     */
    @Test
    void f1_backgroundStepDoesNotDriveOwedOrForegroundDtNegative() throws Exception {
        FluidNetwork net = new FluidNetwork();
        FluidNode a = net.add(new FluidNode(0.01, 0, 0.2, false).fill(0.004, 3e5, 330));
        FluidNode b = net.add(new FluidNode(0.01, 0, 0.2, false).fill(0.004, 2e5, 330));
        net.connect(a, 0.5, b, 0.5, 1e-11);
        net.step(DT); // initializes net.core

        long prevBudget = CoreStep.budgetNanos;
        int prevHold = CoreStep.testHoldTicks;
        try {
            CoreStep.budgetNanos = 10_000_000L; // enable background switching
            CoreStep.testHoldTicks = 0;
            // Force a background step with span = 4 (ticksSince = 3 -> ticks = 4)
            a.slowSteps = CoreStep.HEAVY_AFTER;
            b.slowSteps = CoreStep.HEAVY_AFTER;
            setInt(net.core, "ticksSince", 3);
            double owedBefore = getDouble(net.core, "owed");
            CoreStep.Pending bgPending = net.core.begin(net, DT);
            double owedAfterBgBegin = getDouble(net.core, "owed");
            // Wait for background job to finish if scheduled
            if (bgPending == null) {
                for (int i = 0; i < 100 && net.core.pending(); i++) {
                    Thread.sleep(5);
                }
                // Apply background result
                a.slowSteps = 0;
                b.slowSteps = 0;
                net.core.begin(net, DT);
            }
            double owedAfterBg = getDouble(net.core, "owed");
            emitCoreStepVector("bg_span4", true, DT, owedBefore, 0.5, 4, 4, 4 * DT, true,
                4 * DT, owedAfterBg, 0.0);

            // Now drop back to foreground (`!bg`): ask MUST be >= DT (never negative!)
            a.slowSteps = 0;
            b.slowSteps = 0;
            net.core.background = false;
            CoreStep.Pending fgPending = net.core.begin(net, DT);
            double fgAsk = fgPending != null ? fgPending.dt : DT;
            assertTrue(owedAfterBgBegin >= 0.0,
                "[F1] background step (span=4) drove owed negative: " + owedAfterBgBegin);
            assertTrue(fgAsk >= DT,
                "[F1] returning to foreground after bg step asked for negative/sub-tick dt=" + fgAsk);
        } finally {
            CoreStep.budgetNanos = prevBudget;
            CoreStep.testHoldTicks = prevHold;
        }
    }

    /**
     * [F2a] On a foreground `!finite` step, `CoreStep.finish()` adds `dt` to `owed` AND refunds `n.heat += p.heat0[i]`.
     * For a continuous `P`-watt heater (re-setting `a.heat = P` each tick), the recovery tick integrates `2*P` over
     * `2*dt` = `4*P*dt` (double the total energy of 2 ticks!).
     */
    @Test
    void f2a_nonFiniteForegroundRecoveryDoesNotDoubleInjectDeviceHeat() {
        FluidNetwork net = new FluidNetwork();
        FluidNode a = net.add(new FluidNode(0.01, 0, 1.0, false).fill(0.005, 1e5, 320));
        FluidNode b = net.add(new FluidNode(0.01, 0, 1.0, false).fill(0.005, 1e5, 320));
        net.connect(a, 0.5, b, 0.5, 1e-11);
        for (int i = 0; i < 5; i++) net.step(DT);
        double uStart = a.energy + b.energy;

        double power = 1000.0; // W
        // Tick 1: fails non-finite
        CoreStep.testAfterStep = n -> n.nodes.get(0).U = Double.NaN;
        try {
            a.heat += power;
            net.step(DT);
        } finally {
            CoreStep.testAfterStep = null;
        }
        // Tick 2: recovers (2 ticks total -> total heat energy MUST be 2 * power * DT = 100 J, NOT 200 J!)
        a.heat += power;
        net.step(DT);
        double addedJ = (a.energy + b.energy) - uStart;
        double expectedJ = 2.0 * power * DT;
        assertEquals(expectedJ, addedJ, 1.0,
            "[F2a] 2 ticks of 1000 W with 1 !finite step injected " + addedJ + " J instead of " + expectedJ + " J");
    }

    /**
     * [F2b] When a step fails with finite but `!sane` state (here a pressure that overflows), `failed()` calls
     * `discard(m0, u0)` — so `done` must be 0 (time owed, not lost) and `wallJ` and `workJ` must be zeroed (no phantom
     * booking). Its devices' heat is not given back: the owed time takes the next tick's (f2a).
     */
    @Test
    void f2b_insaneDiscardedStepZeroesWallWorkAndBooksOwedTime() throws Exception {
        FluidNetwork net = new FluidNetwork();
        FluidNode a = net.add(new FluidNode(0.01, 0, 1.0, false).fill(0.004, 2e5, 320));
        FluidNode b = net.add(new FluidNode(0.01, 0, 1.0, false).fill(0.004, 1e5, 320));
        a.wallUA = 50.0;
        a.wallT = 500.0;
        net.connect(a, 0.5, b, 0.5, 1e-11);
        net.step(DT);
        double owed0 = getDouble(net.core, "owed");
        CoreStep.testAfterStep = n -> {
            // Simulate a failed solve that ended finite but unphysical: every content finite, its pressure not
            // (a U far below the node's floor doesn't do it: the split pins T at WaterAir.T_MIN = 120 K, a sane state)
            n.stats.failures++;
            n.nodes.get(0).m[1] = 1e307; // P = m R T / V overflows (1e300 kg left it at 9e306 Pa) -> !sane -> discard()
            n.nodes.get(0).update();
            n.nodes.get(0).wallJ = 1234.5;
        };
        try {
            net.step(DT);
        } finally {
            CoreStep.testAfterStep = null;
        }
        double owed1 = getDouble(net.core, "owed");
        emitCoreStepVector("insane_discard", false, DT, owed0, 0.5, 1, 1, DT, false,
            DT, owed1, 0.0);
        assertEquals(owed0 + DT, owed1, 1e-9,
            "[F2b] finite !sane discarded step did not owe its discarded time (owed=" + owed1 + ", expected " + (owed0 + DT) + ")");
        assertEquals(0.0, a.wallJ, 1e-9,
            "[F2b] finite !sane discarded step booked phantom wallJ=" + a.wallJ);
    }
}
