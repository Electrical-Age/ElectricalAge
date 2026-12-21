package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Spec-first red tests for Fluidcore audit findings F3–F11 and the ±30 -> ±37 softplus cut (board #102).
 * Every test here encodes a mathematical invariant from `fluidcore/spec/` and fails on unfixed `develop` (`1be78b499`).
 */
class FluidSpecAuditTest {

    /**
     * [Cut 30->37] `Network.spc` and `checkSp` must be monotone across x = 30..38 (raising the cut to ±37 eliminates
     * the 26-ULP downward jump at x = 30), AND `Network.streams` must keep q- >= 0 across x = 30..38 without
     * resurrecting `qp - g * dp < 0` cancellation in (33.5, 37].
     */
    @Test
    void softplusCut37IsMonotoneAndStreamsStayNonNegative() {
        double prevSpc = Network.spc(29.999999999999);
        for (int i = 0; i <= 20; i++) {
            double x = 30.0 + (i - 10) * Math.ulp(30.0);
            double cur = Network.spc(x);
            assertTrue(cur >= prevSpc, "spc dropped at x=" + x + ": " + prevSpc + " -> " + cur);
            prevSpc = cur;
        }
        double prevCheck = Network.checkSp(30.999999999999);
        for (int i = 0; i <= 20; i++) {
            double x = 31.0 + (i - 10) * Math.ulp(31.0);
            double cur = Network.checkSp(x);
            assertTrue(cur >= prevCheck, "checkSp dropped at x=" + x + ": " + prevCheck + " -> " + cur);
            prevCheck = cur;
        }
        // Ensure streams0 does not re-introduce q- < 0 anywhere in [30, 38]
        Network net = new Network();
        Network.Node a = net.add(new Network.Node(1e-2, 0, 1, false).fill(3, 0.01, 300));
        Network.Node b = net.add(new Network.Node(1e-2, 0, 1, false).fill(3, 0.01, 300));
        Network.Edge e = net.connect(a, 0, b, 0, 1.37e-5);
        for (double x = 30.0; x <= 38.0; x += 0.031) {
            e.boost = x * Network.SPLIT_DP;
            double[] q = Network.streams(e);
            assertTrue(q[0] >= 0 && q[1] >= 0, "negative stream at x=" + x + ": q+=" + q[0] + ", q-=" + q[1]);
        }
    }

    /**
     * [F3] A gas pump's shaft power must vanish smoothly as its port submerges (`liquidWindow -> 1`), not stay at
     * 100 % dry-port power because `e.rhoA = gasDraw = rhoGas * (1 - liquidWindow)` cancels between `qs[0]` and `/ rho`.
     */
    @Test
    void f3_submergedGasPumpWorkScalesWithUnsubmergedShare() {
        Network net = new Network();
        // WaterAir.V0 = 1.043e-3 m^3/kg -> 4.94 kg in 1e-2 m^3 gives level ~ 0.515 (port at f=0.5, BAND=0.02 -> openShare ~ 0.06)
        Network.Node dry = net.add(new Network.Node(1e-2, 0, 1, false).fill(0.0, 0.02, 300));
        Network.Node wet = net.add(new Network.Node(1e-2, 0, 1, false).fill(4.94, 0.02, 300));
        Network.Node dst = net.add(new Network.Node(1e-2, 0, 1, false).fill(0.0, 0.08, 300));

        Network.Edge eDry = net.connect(dry, 0.5, dst, 0.5, 0);
        Network.Edge eWet = net.connect(wet, 0.5, dst, 0.5, 0);
        for (Network.Edge e : new Network.Edge[]{eDry, eWet}) {
            e.kind = Network.Kind.PUMP;
            e.gas = true;
            e.speed = 1.0;
            e.qMax = 0.01;
            e.h0 = 1e6;
            e.eta = 0.8;
            e.rhoA = Network.gasDraw(e);
        }
        double wDry = Network.pumpWork(eDry)[0];
        double wWet = Network.pumpWork(eWet)[0];
        double openShare = 1.0 - wet.fluid.liquidWindow(eWet.fa);
        assertTrue(openShare > 0 && openShare < 0.2, "expected nearly-submerged port, openShare=" + openShare);
        assertTrue(wDry > 1.0, "expected positive dry work, got " + wDry);
        assertTrue(wWet < 0.25 * wDry,
            "[F3] nearly-submerged gas pump (openShare=" + openShare + ") blew up to wWet=" + wWet + " W vs wDry=" + wDry + " W");
    }

    /**
     * [F4] `MixFluid.split()` must clamp initial `lam` to <= 1 so cold heavy oil + volatile never overflows `lam` to
     * `+Inf` / `NaN` or exits 100 halvings with `lam >> 1` and broken mole-fraction sum (`!= 1`).
     */
    @Test
    void f4_mixFluidSplitColdHeavyOilKeepsLamInUnitInterval() {
        Species[] sp = {MixFluidTest.HEAVY_OIL, MixFluidTest.BUTADIENE, Species.AIR};
        double[] m = {1e-7, 1e-7, 1e-5};
        Network.Node n = new Network.Node(1e-3, 0, 1, false, sp).fillMasses(m, 120.0);
        MixFluid mf = (MixFluid) n.fluid;
        MixFluid.Eval e = mf.st;
        assertTrue(Double.isFinite(e.p.v) && Double.isFinite(e.ml[0].v) && Double.isFinite(e.mv[1].v),
            "[F4] non-finite split at 120 K: p=" + e.p.v + " ml0=" + e.ml[0].v + " mv1=" + e.mv[1].v);
        double xSum = e.x[0][0].v + e.x[0][1].v;
        assertEquals(1.0, xSum, 1e-6,
            "[F4] mole fraction sum diverged (unclamped lam): sum(x)=" + xSum + ", x0=" + e.x[0][0].v + ", x1=" + e.x[0][1].v);
    }

    /**
     * [F5] (a) `WaterAir` (`mixMode = false`) at `mw = 0, T = 150 K` must not create negative vapour (`mv < 0`, `pv < 0`);
     * (b) `WaterAirFluid.vapourMass(1)` must return real air mass (`ma`), never leaking `AIR_CUSHION * V`.
     */
    @Test
    void f5_waterAirDryColdNonNegativeVapourAndNoCushionLeak() {
        Network.Node coldDry = new Network.Node(1e-2, 0, 1, false).fill(0.0, 0.01, 150.0);
        WaterAirFluid wf = (WaterAirFluid) coldDry.fluid;
        assertTrue(wf.vapourMass(0) >= 0.0 && wf.partialP(0) >= 0.0,
            "[F5a] negative water vapour at mw=0, T=150 K: mv=" + wf.vapourMass(0) + ", pv=" + wf.partialP(0));

        Network.Node vacuum = new Network.Node(1.0, 0, 1, false).fill(0.0, 0.0, 300.0);
        WaterAirFluid vf = (WaterAirFluid) vacuum.fluid;
        assertEquals(0.0, vf.vapourMass(1), 1e-18,
            "[F5b] WaterAirFluid.vapourMass(1) leaked air cushion: " + vf.vapourMass(1));
    }

    /**
     * [F6] `Network.finish()` must not call `Limiter.scales()` twice when a free-node `FLOW` sink is present
     * (double-counting `Limiter.PASSES`).
     */
    @Test
    void f6_flowSinkFinishDoesNotDoubleInvokeLimiterScales() {
        Network net = new Network();
        Network.Node src = net.add(new Network.Node(1e-2, 0, 1, false).fill(0.0, 1e-6, 300));
        Network.Node dst = net.add(new Network.Node(1e-2, 0, 1, true).fill(0.0, 0.01, 300));
        Network.Edge sink = net.connect(src, 0.5, dst, 0.5, 0);
        sink.kind = Network.Kind.FLOW;
        sink.phase = Network.Phase.GAS;
        sink.rate = 10.0; // forces limiter scaling on src
        long[] tapCalls = {0};
        Limiter.Tap prevTap = Limiter.TAP;
        long scalesBefore = sumPasses();
        Limiter.TAP = (C, y0, moves, passes, scale, y) -> tapCalls[0]++;
        try {
            net.step(0.05);
        } finally {
            Limiter.TAP = prevTap;
        }
        long deltaScales = sumPasses() - scalesBefore;
        assertTrue(tapCalls[0] > 0, "expected Limiter.apply to run");
        assertEquals(tapCalls[0], deltaScales,
            "[F6] Limiter.scales() ran " + deltaScales + " times vs Limiter.apply " + tapCalls[0] + " times (double scales() call on FLOW sink)");
    }

    private static long sumPasses() {
        long s = 0;
        for (int i = 0; i < Limiter.PASSES.length(); i++) s += Limiter.PASSES.get(i);
        return s;
    }

    /**
     * [F7] `HOLD_AHEAD` `tiny` threshold must not exceed `TOL / s[row]` on small vacuum nodes (10 mL):
     * `1e-12 * max(1e-3, mass) = 1e-15` is `1e4 * TOL` when `scales()` floors mass at `1e-6 * V = 1e-11`.
     */
    @Test
    void f7_smallVacuumNodeTinyDoesNotExceedSolverTolerance() {
        double V = 1e-5; // 10 mL stub: scales() mass floor is 1e-6 * V = 1e-11 kg, while old tiny = 1e-12 * 1e-3 = 1e-15 kg
        // Step 1: drain tiny air out of stub via pipe to a vacuum fixed sink so HOLD_AHEAD sets heldLast[stub.air] = true.
        // Step 2: close drain and feed mid so stub sees a coupled +6e-16 kg inflow (< 1e-15 old tiny, yet 6e-5 >> STALL_OK!).
        Network net = new Network();
        Network.Node stub = net.add(new Network.Node(V, 0, 0.1, false).fill(0.0, 1e-16, 300));
        Network.Node vac = net.add(new Network.Node(1e-2, 0, 1, true).fill(0.0, 0.0, 300));
        Network.Node mid = net.add(new Network.Node(1e-2, 0, 1, false).fill(0.0, 0.0, 300));
        Network.Node feed = net.add(new Network.Node(1e-2, 0, 1, true).fill(0.0, 0.01, 300));
        Network.Edge drain = net.connect(stub, 0.5, vac, 0.5, 1e-6);
        Network.Edge pipe = net.connect(mid, 0.5, stub, 0.5, 0.0);
        Network.Edge inflow = net.connect(feed, 0.5, mid, 0.5, 0.0);
        inflow.kind = Network.Kind.FLOW;
        inflow.phase = Network.Phase.GAS;
        inflow.rate = 0.0;
        net.step(0.05); // drains stub to 0 and sets heldLast[stub.air] = true

        drain.g = 0.0;
        inflow.rate = 0.2; // raises mid pressure by ~8.5e4 Pa during step
        pipe.g = 1.4e-19;  // dt * g * dP ~ 6e-16 kg < 1e-15 (old tiny), scaled residual ~ 6e-5 >> TOL!
        double before = stub.m[1];
        net.step(0.05);
        // (the outcome, not the mechanism: with tiny on scales()' floor the stub's 3e-21 kg is not "none", so it is
        // never held ahead; with the old floor it was, the hold stood, and the inflow never arrived)
        assertTrue(stub.m[1] - before > 1e-16,
            "[F7] 10 mL vacuum stub held at " + before + " kg against a ~6e-16 kg inflow (6e-5 >> TOL): tiny=1e-15 >> TOL*1e-6*V=1e-21; now "
                + stub.m[1]);
    }

    /**
     * [F8] (a) `Network.turbineWork` must use `drawOf(e)[0]` (matching `turbineJacobian`), not `draw(e.fa)[0]` when
     * `gasOnly = true` on a wet node; (b) multi-layer `Phase.LIQUID` `FLOW` sink above the liquid layers must not
     * draw an absent bottom layer (`order[0] = WATER` at `0 kg`) when only gasoline is present.
     */
    @Test
    void f8_turbineWorkUsesDrawOfAndMultiLayerLiquidFlowSinkDoesNotDemandAbsentLayer() {
        // (a) turbineWork vs drawOf
        Network tnet = new Network();
        Network.Node ta = tnet.add(new Network.Node(1e-2, 0, 1, false).fill(6.0, 0.02, 420));
        Network.Node tb = tnet.add(new Network.Node(1e-2, 0, 1, false).fill(0.0, 0.01, 350));
        Network.Edge te = tnet.connect(ta, 0.0, tb, 0.5, 0);
        te.kind = Network.Kind.TURBINE;
        te.gasOnly = true;
        te.nozzle = 1e-4;
        te.open = 1.0;
        te.eta = 0.8;
        te.drop = 2e5;
        te.rhoA = ta.fluid.rhoGas();
        double[] tf = Network.turbineFlow(te);
        double[] tw = Network.turbineWork(te);
        double expected = te.eta * te.drop * tf[0] * Network.drawOf(te)[0];
        assertEquals(expected, tw[0], 1e-9 * Math.max(1.0, expected),
            "[F8a] turbineWork=" + tw[0] + " used draw(fa)[0]=" + ta.fluid.draw(te.fa)[0]
                + " instead of drawOf(e)[0]=" + Network.drawOf(te)[0]);

        // (b) multi-layer Phase.LIQUID FLOW sink with 0 water, gasoline only, port above gasoline
        Species[] sp = {Species.WATER, MixFluidTest.GASOLINE, Species.AIR};
        Network fnet = new Network();
        Network.Node tank = fnet.add(new Network.Node(1e-2, 0, 1, false, sp).fillMasses(new double[]{0.0, 0.5, 0.01}, 300));
        Network.Node out = fnet.add(new Network.Node(1e-2, 0, 1, true, sp).fillMasses(new double[]{0.0, 0.0, 0.01}, 300));
        Network.Edge sink = fnet.connect(tank, 0.8, out, 0.5, 0);
        sink.kind = Network.Kind.FLOW;
        sink.phase = Network.Phase.LIQUID;
        sink.rate = 0.01;
        double q = Network.flowRate(sink)[0];
        double[] carries = Network.flowCarries(sink);
        double waterDemand = q * carries[0];
        assertEquals(0.0, waterDemand, 0.0,
            "[F8b] Phase.LIQUID FLOW sink demanded absent water (" + waterDemand + " kg/s) when tank holds 0 kg water");
    }

    /**
     * [F9] `THROUGHPUT` scaling (`Network.stopScales`) must activate on a high-throughput 100 %-gas superheated steam
     * node (softplus tail leaves tiny `level ~ 1e-65 > 0`, making exact `level() == 0` false).
     */
    @Test
    void f9_throughputActivatesOnSuperheatedSteamGasNode() throws Exception {
        Network net = new Network();
        Network.Node hi = net.add(new Network.Node(1e-2, 0, 1, true).fill(0.05, 0.1, 450));
        // 450 K steam at ~45 % RH: physically 100 % gas, yet softplus tail leaves tiny level ~ 2e-65 > 0
        Network.Node mid = net.add(new Network.Node(1e-3, 0, 1, false).fill(2e-3, 1e-3, 450));
        Network.Node lo = net.add(new Network.Node(1e-2, 0, 1, true).fill(0.0, 0.01, 450));
        net.connect(hi, 0.5, mid, 0.5, 1e-6);
        net.connect(mid, 0.5, lo, 0.5, 1e-6);
        assertTrue(mid.fluid.level() > 0 && mid.fluid.level() < 1e-9, "expected tiny softplus tail, level=" + mid.fluid.level());

        java.util.List<Network.Node> free = java.util.List.of(mid);
        Map<Network.Node, Integer> idx = Map.of(mid, 0);
        double[] y0 = new double[]{mid.m[0], mid.m[1], mid.U};
        double m = mid.m[0] + mid.m[1];
        double[] s = new double[]{1.0 / m, 1.0 / m, 1.0 / (m * 1e5)};
        java.lang.reflect.Method stopScales = Network.class.getDeclaredMethod(
            "stopScales", java.util.List.class, Map.class, double[].class, double.class, double[].class);
        stopScales.setAccessible(true);
        double[] t = (double[]) stopScales.invoke(net, free, idx, y0, 0.05, s);
        assertTrue(t[0] < s[0],
            "[F9] THROUGHPUT did not loosen stopScales on high-throughput superheated steam node (level="
                + mid.fluid.level() + ", t[0]=" + t[0] + ", s[0]=" + s[0] + ")");
    }

    /**
     * [F10] (a) `SparseLU` must reject a near-singular last pivot (`k = n - 1`, where `upper[k]` is empty so
     * `rowMax == |d|` currently lets `d = 1e-14` pass); (b) `Sparse` cache rebuilds must not inflate pattern by
     * unioning filled `lu.lower`/`lu.upper` instead of raw input pattern.
     */
    @Test
    void f10_sparseLuRejectsSingularLastPivot() {
        // 3x3 matrix whose first two pivots are 1 and last pivot after elimination cancels to ~1e-14 (< 1e-12 * 2.0)
        int n = 3;
        Sparse a = new Sparse(n);
        a.add(0, 0, 1.0); a.add(0, 2, 1.0);
        a.add(1, 1, 1.0); a.add(1, 2, 1.0);
        a.add(2, 0, 1.0); a.add(2, 1, 1.0); a.add(2, 2, 2.0 + 1e-14);
        int[][] pat = {{0, 2}, {1, 2}, {0, 1, 2}};
        SparseLU lu = new SparseLU(pat);
        double[] x = lu.solve(a, new double[]{1.0, 1.0, 2.0});
        assertNull(x, "[F10] SparseLU accepted near-singular last pivot d=1e-14 instead of returning null for dense fallback");
    }

    /**
     * [F11] (a) `WaterGasFast` supercritical `v -> 0` must not produce `NaN` via `0 * Math.log(v / V0)` in `hL`/`dHL`;
     * (b) `WaterGasFast` `noWater` derivatives must match `MixFluid` (not drop virial `db`/`pv*b` partials);
     * (c) direct `Network.step(newDt)` on a sleeping network must not report stale `oldDt` `e.moved` / `n.wallJ`.
     */
    @Test
    void f11_waterGasFastSupercriticalAndSleepingDt() {
        // (a) Supercritical water + air at high density (v -> 0 / supercrit branch in WaterGasFast)
        Species[] sp = {Species.WATER, Species.AIR};
        boolean prev = MixFluid.WATER_GAS_FAST;
        try {
            MixFluid.WATER_GAS_FAST = true;
            // High density at T > T_CRIT (750 K): triggers supercrit path in WaterGasFast
            Network.Node hi = new Network.Node(1e-3, 0, 1, false, sp).fillMasses(new double[]{0.8, 0.001}, 750.0);
            double[] dP = hi.fluid.portPSlope(0.5);
            double[] dT = hi.fluid.tSlope();
            for (double v : dP) assertTrue(Double.isFinite(v), "[F11a] WaterGasFast supercritical non-finite dP");
            for (double v : dT) assertTrue(Double.isFinite(v), "[F11a] WaterGasFast supercritical non-finite dT");
            assertTrue(Double.isFinite(hi.fluid.draw(0.5)[2]), "[F11a] WaterGasFast supercritical non-finite enthalpy");
        } finally {
            MixFluid.WATER_GAS_FAST = prev;
        }

        // (c) Direct Network.step(newDt) on a sleeping network
        Network net = new Network();
        Network.Node a = net.add(new Network.Node(1e-2, 0, 1, true).fill(0, 0.02, 300));
        Network.Node b = net.add(new Network.Node(1e-2, 0, 1, false).fill(0, 0.015, 300));
        Network.Node c = net.add(new Network.Node(1e-2, 0, 1, true).fill(0, 0.01, 300));
        Network.Edge e1 = net.connect(a, 0.5, b, 0.5, 1e-6);
        Network.Edge e2 = net.connect(b, 0.5, c, 0.5, 1e-6);
        for (int i = 0; i < Network.SLEEP_STEPS + 100; i++) net.step(0.05);
        assertTrue(net.asleep(), "expected steady-flow network to fall asleep");
        double moved05 = e1.moved[1];
        assertTrue(moved05 > 0, "expected positive steady air flow");
        net.step(0.10); // double dt while asleep!
        assertEquals(2.0 * moved05, e1.moved[1], 1e-6 * moved05,
            "[F11c] sleeping Network.step(0.10) kept stale dt=0.05 moved=" + e1.moved[1] + " instead of 2x " + moved05);
    }
}
