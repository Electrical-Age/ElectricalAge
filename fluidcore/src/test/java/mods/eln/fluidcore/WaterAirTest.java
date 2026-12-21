package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The fluid core's water/air thermodynamics (M1): its boiling curve, solves, derivatives and smoothness. */
class WaterAirTest {
    @Test
    void boilsOnTheSteamTablesCurveWithARealLatentHeat() {
        // steam tables: saturation pressure (kPa) and latent heat (kJ/kg)
        double[][] table = {{293.15, 2.339, 2453.5}, {323.15, 12.35, 2382.0}, {373.15, 101.42, 2256.4}, {423.15, 476.16, 2113.7},
            {473.15, 1554.9, 1939.7}, {523.15, 3976.2, 1715.5}, {573.15, 8587.9, 1404.9}};
        for (double[] r : table) {
            double p = WaterAir.pSat(r[0], r[1] * 1e3);
            assertTrue(Math.abs(p / (r[1] * 1e3) - 1) < 1e-3 + r[1] * 1e3 / WaterAir.K, r[0] + " K: " + p + " Pa vs " + r[1] + " kPa");
            double latent = WaterAir.hVapour(r[0], p) - (WaterAir.uLiquidThermal(r[0]) + WaterAir.P0 * WaterAir.V0);
            // (the ideal-gas vapour overstated it by +1.6 % at 100 C, +11 % at 200 and +24 % at 250; with the virial
            // term: +0.07 % at 100 C, +0.4 % at 150, +1.7 % at 200, +5.3 % at 250; nearer the critical point the second
            // virial alone falls short of real steam)
            double err = latent / (r[2] * 1e3) - 1;
            System.out.printf("latent %.2f K: %+.2f %%%n", r[0], 100 * err);
            double bound = r[0] <= 423.15 ? 0.01 : r[0] <= 473.15 ? 0.025 : r[0] <= 523.15 ? 0.07 : 0.25;
            assertTrue(Math.abs(err) < bound, r[0] + " K: latent " + latent + " vs " + r[2] + " kJ/kg");
        }
    }

    /** Random states: water and air from none to a lot, liquid share from dry to full, cold to hot. */
    static double[] state(Random r) {
        double V = Math.pow(10, -4 + 3 * r.nextDouble());
        double fill = r.nextDouble() < 0.2 ? 0.97 + 0.03 * r.nextDouble() : r.nextDouble();
        double mw = r.nextDouble() < 0.1 ? 0 : fill * V / WaterAir.V0;
        double ma = r.nextDouble() < 0.3 ? 0 : (0.2 + 20 * r.nextDouble()) * V;
        double T = 280 + 220 * r.nextDouble();
        return new double[]{mw, ma, V, T};
    }

    @Test
    void solveRecoversTheTemperatureAnEnergyCameFrom() {
        Random r = new Random(1);
        for (int k = 0; k < 2000; k++) {
            double[] s = state(r);
            double U = WaterAir.energyAt(s[0], s[1], s[2], s[3]);
            var sp = WaterAir.solve(s[0], s[1], U, s[2], 300);
            assertEquals(s[3], sp.T(), 1e-6, "case " + k + " " + java.util.Arrays.toString(s));
            assertEquals(s[2], sp.vg() + sp.vl(), 1e-9 * s[2], "volume, case " + k);
            assertTrue(sp.ml() >= 0 && sp.mv() >= 0 && sp.p() > 0, "case " + k + " " + sp);
        }
    }

    @Test
    void derivativesMatchFiniteDifferencesOfTheSolve() {
        Random r = new Random(2);
        int checked = 0;
        for (int k = 0; k < 400; k++) {
            double[] s = state(r);
            double mw = s[0], ma = s[1], V = s[2];
            double U = WaterAir.energyAt(mw, ma, V, s[3]);
            var sp = WaterAir.solve(mw, ma, U, V, s[3]);
            double[][] d = WaterAir.derivatives(sp, mw, ma, U, V);
            double[] base = {mw, ma, U};
            for (int j = 0; j < 3; j++) {
                if (j < 2 && base[j] == 0) continue;   // (a one-sided edge: no central difference)
                double h = j == 2 ? 1e-6 * Math.max(1, Math.abs(U)) : 1e-6 * base[j];
                double[] p = base.clone(), m = base.clone();
                p[j] += h;
                m[j] -= h;
                var sp1 = WaterAir.solve(p[0], p[1], p[2], V, sp.T());
                var sm1 = WaterAir.solve(m[0], m[1], m[2], V, sp.T());
                double fdT = (sp1.T() - sm1.T()) / (2 * h);
                double scale = Math.max(Math.abs(fdT), Math.abs(d[0][j])) + 1e-9 * sp.T() / Math.max(1e-30, Math.abs(base[j]) + 1);
                assertEquals(fdT, d[0][j], 2e-3 * scale + 1e-12, "dT/d" + j + ", case " + k + " " + java.util.Arrays.toString(s));
                checked++;
            }
        }
        assertTrue(checked > 600, "checked " + checked);
    }

    /**
     * The pressure's slope along a sweep of energy through the last drop evaporating has no jump: halving the sample
     * spacing four times shrinks the largest change of slope between neighbouring samples (at a kink it would not).
     */
    @Test
    void smoothWhereTheLastDropEvaporates() {
        // (the last drop goes over about 10 J here: dP/dU climbs from ~140 to ~310 Pa/J across it)
        double coarse = slopeJump(1), fine = slopeJump(0.25);
        assertTrue(fine < 0.5 * coarse, "largest slope change per sample: " + coarse + " at 1 J, " + fine + " at 0.25 J");
    }

    /** The largest change of dP/dU between neighbouring samples h apart, across the last drop (U 5.10-5.17 kJ). */
    static double slopeJump(double h) {
        double V = 1e-3, mw = 0.002, ma = 0;
        double prevT = 400, prevSlope = Double.NaN, maxJump = 0;
        for (double U = 5.10e3; U <= 5.17e3; U += h) {
            var a = WaterAir.solve(mw, ma, U, V, prevT);
            var b = WaterAir.solve(mw, ma, U + 1e-3 * h, V, a.T());
            double slope = (b.p() - a.p()) / (1e-3 * h);
            if (!Double.isNaN(prevSlope)) maxJump = Math.max(maxJump, Math.abs(slope - prevSlope));
            prevSlope = slope;
            prevT = a.T();
        }
        return maxJump;
    }

    /** Filling a volume with water: the pressure rises smoothly through the last of the gas space into compressed liquid. */
    @Test
    void smoothIntoACompressedFullVolume() {
        double V = 1e-3, ma = 1.2e-3, T = 300;
        double prevP = 0, prevSlope = Double.NaN, maxJump = 0;
        for (int i = 0; i <= 400; i++) {
            double mw = (0.95 + 0.06 * i / 400.0) * V / WaterAir.V0;   // (95 % to 101 % of the uncompressed volume)
            double U = WaterAir.energyAt(mw, ma, V, T);
            var s = WaterAir.solve(mw, ma, U, V, T);
            assertTrue(s.p() > prevP, "pressure rises: " + s.p() + " after " + prevP + " at " + i);
            double slope = s.p() - prevP;
            if (i > 1) maxJump = Math.max(maxJump, Math.abs(slope / prevSlope - 1));
            prevSlope = slope;
            prevP = s.p();
        }
        assertTrue(maxJump < 0.5, "dP/dm jumped by a factor " + maxJump);
    }

    /** Two-phase: the vapour's partial pressure is the saturation pressure (Gibbs equality) to within the smoothing. */
    @Test
    void twoPhaseVapourSitsOnTheSaturationCurve() {
        Random r = new Random(3);
        for (int k = 0; k < 500; k++) {
            double V = 1e-3, T = 300 + 200 * r.nextDouble(), mw = (0.05 + 0.8 * r.nextDouble()) * V / WaterAir.V0, ma = r.nextDouble() * 1e-3;
            var s = WaterAir.solve(mw, ma, WaterAir.energyAt(mw, ma, V, T), V, T);
            double pv = s.pv();
            assertEquals(WaterAir.pSat(s.T(), s.p()), pv, 1e-4 * pv, "case " + k);
        }
    }

    /** The vapour's dh0/dT and B'' (analytic, for the slopes) against differences of h0 and B'. */
    @Test
    void vapourHeatCapacityMatchesTheCurve() {
        for (double T = 250; T < 900; T += 7.3) {
            double h = 1e-3;
            double fd = (WaterAir.vap(T + h).h0() - WaterAir.vap(T - h).h0()) / (2 * h);
            assertEquals(fd, WaterAir.vap(T).cp0(), 1e-5 * Math.abs(fd), "cp0 at " + T);
            double fb = (WaterAir.vap(T + h).db() - WaterAir.vap(T - h).db()) / (2 * h);
            assertEquals(fb, WaterAir.vap(T).d2b(), 1e-5 * Math.abs(fb) + 1e-15, "B'' at " + T);
        }
    }

    /** The analytic slopes against the finite-difference ones they replaced (same states as the solve checks). */
    @Test
    void analyticSlopesMatchTheFiniteDifferenceOnes() {
        Random r = new Random(5);
        String[] names = {"P", "ml", "mv", "ma", "hL", "hG", "level", "yv", "ya"};
        double worst = 0;
        String at = "";
        for (int k = 0; k < 500; k++) {
            double[] st = state(r);
            double mw = st[0], ma = st[1], V = st[2];
            double U = WaterAir.energyAt(mw, ma, V, st[3]);
            var sp = WaterAir.solve(mw, ma, U, V, st[3]);
            double[][] a = WaterAir.outputSlopes(sp, mw, ma, U, V), f = WaterAir.outputSlopesFD(sp, mw, ma, U, V);
            double[] o0 = WaterAir.outputs(sp, V), base = {mw, ma, U};
            for (int o = 0; o < WaterAir.OUTPUTS; o++)
                for (int j = 0; j < 3; j++) {
                    double scale = Math.max(Math.abs(a[o][j]), Math.abs(f[o][j])) + 1e-6 * Math.abs(o0[o]) / Math.max(1e-9, Math.abs(base[j]));
                    double err = Math.abs(a[o][j] - f[o][j]) / Math.max(1e-300, scale);
                    if (err > 1e-2) {
                        // (the old slopes were wrong in places, e.g. dP/dmw in a liquid-full node by 10 %: then judge the
                        // analytic one against a difference of the solve itself)
                        if (base[j] == 0) continue;
                        double h = 1e-6 * (j == 2 ? Math.max(1, Math.abs(U)) : base[j]);
                        double[] pp = base.clone(), mm = base.clone();
                        pp[j] += h;
                        mm[j] -= h;
                        double fd = (WaterAir.outputs(WaterAir.solve(pp[0], pp[1], pp[2], V, sp), V)[o] - WaterAir.outputs(WaterAir.solve(mm[0], mm[1], mm[2], V, sp), V)[o]) / (2 * h);
                        err = Math.abs(a[o][j] - fd) / Math.max(1e-300, Math.max(Math.abs(fd), Math.abs(a[o][j])) + 1e-6 * Math.abs(o0[o]) / Math.max(1e-9, Math.abs(base[j])));
                    }
                    if (err > worst) {
                        worst = err;
                        at = "d" + names[o] + "/d" + j + " case " + k + " " + java.util.Arrays.toString(st) + ": " + a[o][j] + " vs FD " + f[o][j];
                    }
                }
        }
        System.out.println("analytic vs FD slopes: worst " + worst + " at " + at);
        assertTrue(worst < 1e-2, "worst " + worst + " at " + at);
    }

    @Test
    void outputSlopesMatchFiniteDifferences() {
        Random r = new Random(4);
        String[] names = {"P", "ml", "mv", "ma", "hL", "hG", "level", "yv", "ya"};
        int checked = 0;
        for (int k = 0; k < 300; k++) {
            double[] s = state(r);
            double mw = s[0], ma = s[1], V = s[2];
            if (mw == 0 || ma == 0) continue;
            double U = WaterAir.energyAt(mw, ma, V, s[3]);
            var sp = WaterAir.solve(mw, ma, U, V, s[3]);
            double[][] d = WaterAir.outputSlopes(sp, mw, ma, U, V);
            double[] base = {mw, ma, U};
            for (int j = 0; j < 3; j++) {
                double h = j == 2 ? 1e-5 * Math.max(1, Math.abs(U)) : 1e-5 * base[j];   // (1e-5: larger steps keep the solve's noise down)
                double[] p = base.clone(), m = base.clone();
                p[j] += h;
                m[j] -= h;
                double[] op = WaterAir.outputs(WaterAir.solve(p[0], p[1], p[2], V, sp.T()), V);
                double[] om = WaterAir.outputs(WaterAir.solve(m[0], m[1], m[2], V, sp.T()), V);
                double[] o0 = WaterAir.outputs(sp, V);
                for (int o = 0; o < WaterAir.OUTPUTS; o++) {
                    double fd = (op[o] - om[o]) / (2 * h);
                    // (scale: the output's own size over the input's, so tiny outputs aren't held to noise)
                    double scale = Math.max(Math.abs(fd), Math.abs(d[o][j])) + 2e-5 * Math.abs(o0[o]) / Math.max(1e-30, Math.abs(base[j]));   // (the solve resolves T to 1e-11 K: a finite difference of a tiny output carries that noise)
                    assertEquals(fd, d[o][j], 2e-2 * scale + 1e-14, "d" + names[o] + "/d" + j + ", case " + k + " " + java.util.Arrays.toString(s));
                    checked++;
                }
            }
        }
        assertTrue(checked > 2000, "checked " + checked);
    }

    /**
     * split computes T's vapour curve and liquid Gibbs energy once, and starts each pass's pSat from the last root (#789):
     * the split that asks pSat(T, p) cold each time, to rounding.
     */
    @Test
    void splitMatchesTheOnePsatAtATimeSplit() {
        Random rnd = new Random(789);
        for (int k = 0; k < 20000; k++) {
            double V = Math.exp(rnd.nextDouble() * 12 - 9), mw = rnd.nextDouble() < 0.1 ? 0 : V * Math.exp(rnd.nextDouble() * 14 - 11);
            double ma = rnd.nextDouble() < 0.2 ? 0 : V * Math.exp(rnd.nextDouble() * 10 - 8);
            double T = WaterAir.T_MIN + rnd.nextDouble() * (WaterAir.T_MAX - WaterAir.T_MIN), vg = V * Math.exp(-rnd.nextDouble() * 20);
            WaterAir.Split s = WaterAir.split(mw, ma, V, T, vg);
            // (split as it was: pSat(T, p) on each pass)
            double mac = ma + WaterAir.AIR_CUSHION * V, pa = mac * WaterAir.R_A * T / vg, b = WaterAir.vap(T).b();
            double p = pa, pv = 0, ml = 0, mv = mw;
            for (int i = 0; i < 3; i++) {
                double ps = WaterAir.pSat(T, p), den = WaterAir.R_V * T / ps + b;
                double mvs = den > 0 ? vg / den : Double.POSITIVE_INFINITY;
                double w = WaterAir.EPS_L * Math.max(mw, 1e-12), z = mw - mvs, xw = z / w;
                if (mw <= 0) {   // (no water, none either side: spec Split.Impl checkWaterAirSplit)
                    ml = 0;
                    mv = mw;
                } else if (xw > D.SOFT_CUT) {
                    mv = mvs;
                    ml = mw - mv;
                } else if (xw > 0) {
                    mv = mvs - w * Math.log1p(Math.exp(-xw));
                    ml = mw - mv;
                } else {
                    ml = WaterAir.softplus(z, w);
                    mv = mw - ml;
                }
                pv = mv * WaterAir.R_V * T / (vg - mv * b);
                p = pv + pa;
            }
            String at = "mw " + mw + " ma " + ma + " V " + V + " T " + T + " vg " + vg;
            assertEquals(ml, s.ml(), 1e-12 * mw, at);
            assertEquals(p, s.p(), 1e-11 * Math.abs(p), at);
            assertEquals(pv, s.pv(), 1e-11 * Math.abs(pv), at);
        }
    }

    @Test
    void cancellationFreeVapourKeepsPsatAtLowTemperature() {
        // At 120.9 K with a tiny bubble, mw - softplus(mw - mvs) cancelled to 0; the cancellation-free form keeps pSat.
        double mw = 3.1584015e-6, ma = 0, V = 0.09968, T = 120.90025, vg = 7.20035e-10;
        WaterAir.Split s = WaterAir.split(mw, ma, V, T, vg);
        double ps = WaterAir.pSat(T, s.p());
        assertEquals(ps, s.pv(), 1e-9 * ps, "pv matches pSat at 120.9 K");
    }

    @Test
    void warmAnalyticSolveAndGasVolumeHintMatchBracketedSolve() {
        Random r = new Random(99);
        for (int k = 0; k < 1000; k++) {
            double[] s = state(r);
            double mw = s[0], ma = s[1], V = s[2], T = s[3];
            double U = WaterAir.energyAt(mw, ma, V, T);
            var cold = WaterAir.solve(mw, ma, U, V, 300);
            // Warm-start from a perturbed nearby split (including shrinking-bubble compression)
            double tPert = Math.max(WaterAir.T_MIN + 5, Math.min(WaterAir.T_MAX - 5, cold.T() + (r.nextDouble() - 0.5) * 80));
            double vgPert = Math.max(1e-12 * V, Math.min(0.999999 * V, cold.vg() * Math.exp((r.nextDouble() - 0.5) * 4)));
            var near = WaterAir.split(mw, ma, V, tPert, vgPert);
            var warm = WaterAir.solve(mw, ma, U, V, near);
            // Check residuals directly against the exact explicit equations (not only against new cold)
            double[] res = WaterAir.residuals(mw, ma, U, V, warm.T(), warm.vg());
            double tolE = WaterAir.energyTol(Math.abs(mw) + Math.abs(ma), U);
            assertTrue(Math.abs(res[0]) <= 10 * tolE, "warm energy residual case " + k + ": " + res[0]);
            assertTrue(Math.abs(res[1]) <= 1e-12, "warm volume residual case " + k + ": " + res[1]);
            assertEquals(cold.T(), warm.T(), 1e-6, "warm T case " + k);
            assertEquals(cold.vg(), warm.vg(), 1e-7 * V + 1e-7 * cold.vg(), "warm vg case " + k);
            assertEquals(cold.p(), warm.p(), 1e-6 * Math.abs(cold.p()) + 1, "warm p case " + k);
            // gasVolume with a good or stale hint matches unhinted
            double gv0 = WaterAir.gasVolume(mw, ma, V, T, 0);
            double gvHint = WaterAir.gasVolume(mw, ma, V, T, vgPert);
            assertEquals(gv0, gvHint, 1e-9 * V + 1e-9 * gv0, "gasVolume hint case " + k);
        }
    }

    @Test
    void waterAirFluidWarmSequenceMatchesFreshSolves() {
        double V = 1e-3;
        WaterAirFluid warm = new WaterAirFluid(V, 1.0, false);
        double[][] states = {
            {0.0, 1.2e-3, 320},        // dry air
            {1e-6, 1.2e-3, 350},       // trace water
            {0.2, 1.2e-3, 380},        // two-phase wet
            {0.2, 1.2e-3, 380},        // identical -> SKIP_SAME
            {0.99 * V / WaterAir.V0, 1.2e-3, 330},   // near-full shrinking bubble
            {1.005 * V / WaterAir.V0, 1.2e-3, 330},  // compressed liquid
            {0.0, 1.2e-3, 450},        // back to dry
        };
        for (int i = 0; i < states.length; i++) {
            double mw = states[i][0], ma = states[i][1], T = states[i][2];
            double U = WaterAir.energyAt(mw, ma, V, T);
            warm.update(new double[]{mw, ma}, U);
            warm.slopes();   // populate dTheta so PREDICT exercises on next step
            WaterAirFluid fresh = new WaterAirFluid(V, 1.0, false);
            fresh.update(new double[]{mw, ma}, U);
            assertEquals(fresh.T(), warm.T(), 1e-6, "step " + i + " T");
            assertEquals(fresh.P(), warm.P(), 1e-6 * Math.abs(fresh.P()) + 1, "step " + i + " P");
            assertEquals(fresh.level(), warm.level(), 1e-8, "step " + i + " level");
        }
    }

    @Test
    void waterAirFluidSaveRestorePreservesSkipSameState() {
        WaterAirFluid f = new WaterAirFluid(1e-3, 1.0, false);
        double[] m0 = {0.4, 1e-3};
        double U0 = WaterAir.energyAt(m0[0], m0[1], 1e-3, 350);
        f.update(m0, U0);
        double p0 = f.P(), t0 = f.T();
        Object saved = f.saveState();
        // Trial move to a different state, then restore
        double[] m1 = {0.6, 1e-3};
        double U1 = WaterAir.energyAt(m1[0], m1[1], 1e-3, 400);
        f.update(m1, U1);
        assertTrue(Math.abs(f.T() - t0) > 40);
        f.restoreState(saved);
        assertEquals(t0, f.T(), 1e-12);
        assertEquals(p0, f.P(), 1e-9);
        // Updating with m1/U1 again must NOT be skipped by stale fields
        f.update(m1, U1);
        assertEquals(400, f.T(), 1e-6);
    }

    @Test
    void bracketFallbackPreservesBracketSplitOnOverCompressedLiquid() {
        // Over-compressed liquid (line-search trials at 1.5-50x V/V0): when post-bracket Newton fails to converge,
        // solveBracketCore must return the bracket's split rather than Newton's rejected iterate.
        double V = 1e-3;
        double[][] cases = {
            {1.5 * V / WaterAir.V0, 1e-4, 400},
            {2.0 * V / WaterAir.V0, 1e-4, 1300},
            {10.0 * V / WaterAir.V0, 1e-5, 1311.45},
            {50.0 * V / WaterAir.V0, 0.0, 900},
        };
        int polishFailed = 0;
        for (double[] c : cases) {
            double mw = c[0], ma = c[1], T = c[2];
            double U = WaterAir.energyAt(mw, ma, V, T);
            WaterAir.Split s = WaterAir.solve(mw, ma, U, V, 300);
            double rE = WaterAir.energy(s) - U;
            assertEquals(T, s.T(), 2.0, "bracket T for mw=" + mw + " T=" + T);
            assertTrue(Math.abs(rE) < 1e-2 * Math.abs(U) + 1e-3, "energy residual for mw=" + mw + " T=" + T + ": " + rE);
            // Verify at least one case genuinely fails post-bracket Newton polish without clobbering the returned state
            double mac = ma + WaterAir.AIR_CUSHION * V;
            WaterAir.SplitWork clobber = new WaterAir.SplitWork();
            boolean ok = WaterAir.solveNewtonCore(mw, mac * WaterAir.R_A, mac * WaterAir.CV_A, U, V,
                s.T(), s.vg(), false, WaterAir.energyTol(mw + ma, U), MixFluid.FLASH_RV, false, clobber);
            if (!ok) {
                polishFailed++;
                double clobberRE = WaterAir.energyOfWork(clobber, mac * WaterAir.CV_A, clobber.T) - U;
                assertTrue(Math.abs(rE) <= Math.abs(clobberRE) + 1e-9,
                    "returned split should not be worse than failed polish iterate: rE=" + rE + " clobberRE=" + clobberRE);
            }
        }
        assertTrue(polishFailed > 0, "expected at least one over-compressed case to exercise failed post-bracket polish");
    }
}
