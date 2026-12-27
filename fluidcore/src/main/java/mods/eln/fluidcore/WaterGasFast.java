package mods.eln.fluidcore;

import static mods.eln.fluidcore.Network.BAND;
import static mods.eln.fluidcore.Network.G;
import static mods.eln.fluidcore.Network.smoothStep;
import static mods.eln.fluidcore.Network.stepSlope;

/**
 * Zero-D-allocation scalar fast path for MixFluid when the species list has at most one liquid-capable species and it
 * is WATER (e.g. [water, air, flue_gas] on boiler/flue-exchanger plants, or pure ideal gases). Delegates all wet
 * 3-pass splits, gasVolume, Newton polish, bracketed fallback and 4-variable differentiation to WaterAir's unified
 * parameterised kernel, adding only the O(1) closed-form dry-gas solve and multi-gas port/draw chaining.
 */
final class WaterGasFast {
    private static final double T0 = WaterAir.T0, K = WaterAir.K;
    private static final double R_V = WaterAir.R_V, R_A = WaterAir.R_A, CV_A = WaterAir.CV_A;
    private static final double CP_L = WaterAir.CP_L, V0 = WaterAir.V0;
    private static final double NO_MOLES = 1e-30;

    /**
     * Thermodynamic snapshot for O(1) saveState/restoreState. Its state never changes once solved; its slopes (hasDerivs on)
     * are filled in on first use, always with the same numbers. A game node may share it with a network stepping on another
     * thread (Node.copyState): there only the state is read, and the slopes only as the next solve's first guess.
     */
    static final class State {
        final double T, vg, p, ml, mv, pv, v, gasMass, hL, hG, level, rGas, cvGas, lx;
        final WaterAir.Vap vp;
        final boolean dry, noWater, pinned;
        final double[] yG;
        boolean hasDerivs;
        double[][] dTheta;       // [2][S + 1]: d(T, Vg) / d(m[0..S-1], U)
        double[] dP;             // [S + 1]: dP / d(m, U)
        double[] dLevel;         // [S + 1]: d(level) / d(m, U)
        double[] dHL;            // [S + 1]: d(hL) / d(m, U)
        double[][] dYG;          // [S][S + 1]: d(yG[i]) / d(m, U)
        double[] dHG;            // [S + 1]: d(hG) / d(m, U)

        State(double T, double vg, double p, double ml, double mv, double pv, double v,
              double gasMass, double hL, double hG, double level, double rGas, double cvGas,
              double lx, WaterAir.Vap vp, boolean dry, boolean noWater, boolean pinned, double[] yG) {
            this.T = T;
            this.vg = vg;
            this.p = p;
            this.ml = ml;
            this.mv = mv;
            this.pv = pv;
            this.v = v;
            this.gasMass = gasMass;
            this.hL = hL;
            this.hG = hG;
            this.level = level;
            this.rGas = rGas;
            this.cvGas = cvGas;
            this.lx = lx;
            this.vp = vp;
            this.dry = dry;
            this.noWater = noWater;
            this.pinned = pinned;
            this.yG = yG;
        }
    }

    private WaterGasFast() {
    }

    static boolean eligible(Species[] sp, int[][] groups) {
        if (groups.length == 0) return true;
        return groups.length == 1 && groups[0].length == 1 && sp[groups[0][0]].kind == Species.Kind.WATER;
    }

    private static double rGas(Species[] sp, int waterIdx, double[] m, double cush) {
        double r = cush * R_A;
        for (int i = 0; i < sp.length; i++) if (i != waterIdx) r += m[i] * sp[i].r;
        return r;
    }

    private static double cvGas(Species[] sp, int waterIdx, double[] m, double cush) {
        double cv = cush * CV_A;
        for (int i = 0; i < sp.length; i++) if (i != waterIdx) cv += m[i] * sp[i].cpV;
        return cv;
    }

    private static double waterEmptyKg(Species[] sp, int waterIdx) {
        return waterIdx < 0 ? 0 : NO_MOLES * sp[waterIdx].molarMass;
    }

    /** Internal energy at T (O(1) if dry, else delegates to WaterAir's unified kernel). */
    static double energyAt(Species[] sp, int waterIdx, double V, double[] m, double T) {
        double cush = WaterAir.AIR_CUSHION * V;
        double rg = rGas(sp, waterIdx, m, cush), cvg = cvGas(sp, waterIdx, m, cush);
        double mw = waterIdx >= 0 ? m[waterIdx] : 0;
        if (mw <= waterEmptyKg(sp, waterIdx)) {
            double E = cvg * (T - T0);
            if (mw != 0) {
                WaterAir.Vap vp = WaterAir.vap(T);
                double pv = mw * R_V * T / (V - mw * vp.b());
                E += mw * (vp.h0() - R_V * T - T * vp.db() * pv);
            }
            return E;
        }
        double vg = WaterAir.gasVolumeCore(mw, rg, V, T, 0, true, false);
        WaterAir.SplitWork sw = new WaterAir.SplitWork();
        WaterAir.splitValue(sw, mw, rg, T, vg, true, WaterAir.vap(T), WaterAir.glThermal(T), Double.NaN);
        return WaterAir.energyOfWork(sw, cvg, T);
    }

    /** Solve for State given (m, U) and warm-start (tStart, vgStart). */
    static State solve(Species[] sp, int waterIdx, double V, double[] m, double U,
                       double tStart, double vgStart, double tolE) {
        double cush = WaterAir.AIR_CUSHION * V;
        double rg = rGas(sp, waterIdx, m, cush), cvg = cvGas(sp, waterIdx, m, cush);
        double mw = waterIdx >= 0 ? m[waterIdx] : 0;
        if (mw <= waterEmptyKg(sp, waterIdx)) {
            return solveDry(sp, waterIdx, V, m, U, cush, rg, cvg, mw, tolE);
        }
        double rvTol = MixFluid.OLD_TOL ? 1e-13 : MixFluid.FLASH_RV;
        WaterAir.SplitWork sw = new WaterAir.SplitWork();
        if (!WaterAir.solveNewtonCore(mw, rg, cvg, U, V, tStart, vgStart, true, tolE, rvTol, true, sw)) {
            if (MixFluid.COUNT) MixFluid.BRACKETS++;
            long e0 = MixFluid.EVALS;
            double bTol = 1e-13 * Math.max(1, Math.abs(U));
            WaterAir.solveBracketCore(mw, rg, cvg, U, V, tStart, vgStart, true, tolE, bTol, rvTol, true, sw);
            if (MixFluid.COUNT) MixFluid.BRACKET_EVALS += MixFluid.EVALS - e0;
        }
        return buildWetState(sp, waterIdx, V, m, cush, rg, cvg, sw);
    }

    /** Closed-form O(1) solve for a dry-gas node (mw <= NO_MOLES * M_w; e.g. flue gas ducts). */
    private static State solveDry(Species[] sp, int waterIdx, double V, double[] m, double U,
                                  double cush, double rg, double cvg, double mw, double tolE) {
        double T = T0 + U / cvg;
        boolean pinned = false;
        if (T <= WaterAir.T_MIN) {
            T = WaterAir.T_MIN;
            pinned = true;
        } else if (T >= WaterAir.T_MAX) {
            T = WaterAir.T_MAX;
            pinned = true;
        }
        if (mw != 0 && !pinned) {
            WaterAir.Vap vp = WaterAir.vap(T);
            double pv = mw * R_V * T / (V - mw * vp.b());
            double r0 = cvg * (T - T0) + mw * (vp.h0() - R_V * T - T * vp.db() * pv) - U;
            if (Math.abs(r0) >= tolE) {
                double t1 = T - r0 / cvg;
                T = Math.max(WaterAir.T_MIN, Math.min(WaterAir.T_MAX, t1));
                pinned = T != t1;   // (clamped as the first guess is: its slopes in U are then none)
            }
        }
        double pGas = rg * T / V;
        double pv = 0, hVw = 0;
        if (mw != 0) {
            WaterAir.Vap vp = WaterAir.vap(T);
            pv = mw * R_V * T / (V - mw * vp.b());
            hVw = vp.h0() + (vp.b() - T * vp.db()) * pv;
        }
        double p = pGas + pv;
        double gm = cush;
        for (double x : m) gm += x;
        double[] yG = new double[sp.length];
        double hG = 0;
        if (gm > 0) {
            double invGm = 1 / gm;
            for (int i = 0; i < sp.length; i++) {
                double yi = m[i] * invGm;
                yG[i] = yi;
                if (i == waterIdx) {
                    if (yi != 0) hG += yi * hVw;
                } else {
                    hG += yi * (sp[i].cpV * (T - T0) + sp[i].r * T);
                }
            }
        }
        double v = WaterAir.vLiquid(p);
        return new State(T, V, p, 0, mw, pv, v, gm, 0, hG, 0, rg, cvg, Double.NaN, null, true, true, pinned, yG);
    }

    private static State buildWetState(Species[] sp, int waterIdx, double V, double[] m, double cush,
                                       double rg, double cvg, WaterAir.SplitWork sw) {
        double T = sw.T, p = sw.p, pv = sw.pv, ml = sw.ml, mv = sw.mv, v = sw.v;
        WaterAir.Vap vp = sw.vp;
        double gm = cush + mv;
        for (int i = 0; i < sp.length; i++) if (i != waterIdx) gm += m[i];
        double[] yG = new double[sp.length];
        double hG = 0;
        if (gm > 0) {
            double invGm = 1 / gm;
            for (int i = 0; i < sp.length; i++) {
                double yi = (i == waterIdx ? mv : m[i]) * invGm;
                yG[i] = yi;
                if (i == waterIdx) hG += yi * (vp.h0() + (vp.b() - T * vp.db()) * pv);
                else hG += yi * (sp[i].cpV * (T - T0) + sp[i].r * T);
            }
        }
        double hL = WaterAir.uLiquidThermal(T) + WaterAir.eElastic(v) + p * v;
        double level = sw.supercrit ? 0 : ml * v / V;
        return new State(T, sw.vg, p, ml, mv, pv, v, gm, hL, hG, level, rg, cvg, sw.lx, vp, sw.supercrit, false, sw.pinned, yG);
    }

    /** Compute all exact analytic derivatives on State via WaterAir.split4D (wet) or closed form (dry). */
    static void ensureDerivs(State s, Species[] sp, int waterIdx, double V, double[] m, boolean fixed) {
        if (s.hasDerivs) return;
        int S = sp.length;
        s.dTheta = new double[2][S + 1];
        s.dP = new double[S + 1];
        s.dLevel = new double[S + 1];
        s.dHL = new double[S + 1];
        s.dYG = new double[S][S + 1];
        s.dHG = new double[S + 1];
        if (fixed) {
            s.hasDerivs = true;
            return;
        }
        double T = s.T, vg = s.vg;
        if (s.noWater) {
            double b = 0, db = 0, hVw = 0, uVw = 0, cp0 = 0, d2b = 0;
            if (waterIdx >= 0) {
                WaterAir.Vap vp = WaterAir.vap(T);
                b = vp.b();
                db = vp.db();
                cp0 = vp.cp0();
                d2b = vp.d2b();
                hVw = vp.h0() + (b - T * db) * s.pv;
                uVw = vp.h0() - R_V * T - T * db * s.pv;
            }
            double j11 = s.cvGas;
            if (waterIdx >= 0 && s.mv != 0) {
                double q = vg - s.mv * b;
                double dpvT = (R_V * s.mv - s.pv * (-s.mv * db)) / q;
                j11 += s.mv * (cp0 - R_V - (db + T * d2b) * s.pv - T * db * dpvT);
            }
            if (!s.pinned) {
                for (int k = 0; k < S; k++) {
                    double d1 = k == waterIdx ? uVw : sp[k].cpV * (T - T0);
                    s.dTheta[0][k] = -d1 / j11;
                }
                s.dTheta[0][S] = 1 / j11;
            }
            // (the vapour's virial terms in full, as MixFluid has them: pv = mv R T / (vg - mv b), b and so pv's slopes
            // depending on T and on mv through the covolume)
            double qv = vg - s.mv * b, dpDT = s.rGas / vg;
            if (waterIdx >= 0 && s.mv != 0) dpDT += (R_V * s.mv + s.pv * s.mv * db) / qv;
            for (int k = 0; k <= S; k++) {
                double directP = k < S ? (k == waterIdx ? R_V * T * vg / (qv * qv) : sp[k].r * T / vg) : 0;
                s.dP[k] = directP + dpDT * s.dTheta[0][k];
            }
            double invGm = s.gasMass > 0 ? 1 / s.gasMass : 0;
            double dhGdT = 0;
            for (int i = 0; i < S; i++) {
                if (i == waterIdx) {
                    if (s.yG[i] != 0) dhGdT += s.yG[i] * (cp0 - T * d2b * s.pv);
                } else {
                    dhGdT += s.yG[i] * (sp[i].cpV + sp[i].r);
                }
            }
            for (int i = 0; i < S; i++) {
                double yi = s.yG[i];
                for (int k = 0; k < S; k++) s.dYG[i][k] = ((k == i ? 1 : 0) - yi) * invGm;
            }
            for (int k = 0; k <= S; k++) {
                double directHG = 0;
                if (k < S) {
                    double hk = k == waterIdx ? hVw : sp[k].cpV * (T - T0) + sp[k].r * T;
                    directHG = (hk - s.hG) * invGm;
                }
                s.dHG[k] = directHG + dhGdT * s.dTheta[0][k];
            }
            s.hasDerivs = true;
            return;
        }

        // Wet node: call WaterAir.split4D once and chain pGas = rGas * T / vg to (T, Vg, m[0..S-1], U)
        double mw = m[waterIdx];
        WaterAir.Vap vp = s.vp != null ? s.vp : WaterAir.vap(T);
        WaterAir.Split4D d4 = WaterAir.split4D(mw, s.rGas, T, vg, true, vp, s.lx);
        double b = vp.b(), db = vp.db(), pGas = s.rGas * T / vg;
        double lnXL = d4.v > 0 ? Math.log(d4.v / V0) : 0;   // (no liquid volume, as supercritical: its terms are 0, not 0 ln 0)
        double uL = WaterAir.uLiquidThermal(T) + WaterAir.eElastic(d4.v);
        double uV = vp.h0() - R_V * T - T * db * d4.pv;
        double duVdT = vp.cp0() - R_V - (db + T * vp.d2b()) * d4.pv, duVdpv = -T * db;

        double[] dE = new double[4], dR = new double[4];
        for (int q = 0; q < 4; q++) {
            double dtFlag = q == WaterAir.GT ? 1 : 0;
            dE[q] = d4.dmv[q] * uV + d4.mv * (duVdT * dtFlag + duVdpv * d4.dpv[q])
                + (d4.supercrit ? 0 : d4.dml[q] * uL + d4.ml * (CP_L * dtFlag + K * lnXL * d4.dv[q]));
            dR[q] = ((q == WaterAir.GV ? 1 : 0) + (d4.supercrit ? 0 : d4.dml[q] * d4.v + d4.ml * d4.dv[q])) / V;
        }
        double dpGasT = pGas / T, dpGasV = -pGas / vg;
        double j11 = dE[WaterAir.GT] + dE[WaterAir.GP] * dpGasT + s.cvGas;
        double j12 = dE[WaterAir.GV] + dE[WaterAir.GP] * dpGasV;
        double j21 = dR[WaterAir.GT] + dR[WaterAir.GP] * dpGasT;
        double j22 = dR[WaterAir.GV] + dR[WaterAir.GP] * dpGasV;
        double det = j11 * j22 - j12 * j21;

        for (int k = 0; k <= S; k++) {
            double d1, d2;
            if (k == waterIdx) {
                d1 = dE[WaterAir.GW];
                d2 = dR[WaterAir.GW];
            } else if (k < S) {
                double fac = sp[k].r * T / vg;
                d1 = sp[k].cpV * (T - T0) + dE[WaterAir.GP] * fac;
                d2 = dR[WaterAir.GP] * fac;
            } else {
                d1 = -1;
                d2 = 0;
            }
            s.dTheta[0][k] = s.pinned ? 0 : -(j22 * d1 - j12 * d2) / det;
            s.dTheta[1][k] = s.pinned ? -d2 / j22 : -(-j21 * d1 + j11 * d2) / det;
        }

        double hVw = vp.h0() + (b - T * db) * d4.pv;
        double dhVwT = vp.cp0() - T * vp.d2b() * d4.pv, dhVwPv = b - T * db;
        double invGm = s.gasMass > 0 ? 1 / s.gasMass : 0;
        double dpTotT = d4.dp[WaterAir.GT] + d4.dp[WaterAir.GP] * dpGasT, dpTotV = d4.dp[WaterAir.GV] + d4.dp[WaterAir.GP] * dpGasV;
        double dmlTotT = d4.dml[WaterAir.GT] + d4.dml[WaterAir.GP] * dpGasT, dmlTotV = d4.dml[WaterAir.GV] + d4.dml[WaterAir.GP] * dpGasV;
        double dmvTotT = d4.dmv[WaterAir.GT] + d4.dmv[WaterAir.GP] * dpGasT, dmvTotV = d4.dmv[WaterAir.GV] + d4.dmv[WaterAir.GP] * dpGasV;
        double dpvTotT = d4.dpv[WaterAir.GT] + d4.dpv[WaterAir.GP] * dpGasT, dpvTotV = d4.dpv[WaterAir.GV] + d4.dpv[WaterAir.GP] * dpGasV;
        double dvTotT = d4.dv[WaterAir.GT] + d4.dv[WaterAir.GP] * dpGasT, dvTotV = d4.dv[WaterAir.GV] + d4.dv[WaterAir.GP] * dpGasV;

        for (int k = 0; k <= S; k++) {
            double dTk = s.dTheta[0][k], dVk = s.dTheta[1][k];
            double wFlag = k == waterIdx ? 1 : 0;
            double pFac = (k < S && k != waterIdx) ? sp[k].r * T / vg : 0;

            double dPk = dpTotT * dTk + dpTotV * dVk + wFlag * d4.dp[WaterAir.GW] + pFac * d4.dp[WaterAir.GP];
            double dvk = dvTotT * dTk + dvTotV * dVk + wFlag * d4.dv[WaterAir.GW] + pFac * d4.dv[WaterAir.GP];
            double dmlk = dmlTotT * dTk + dmlTotV * dVk + wFlag * d4.dml[WaterAir.GW] + pFac * d4.dml[WaterAir.GP];
            double dmvk = dmvTotT * dTk + dmvTotV * dVk + wFlag * d4.dmv[WaterAir.GW] + pFac * d4.dmv[WaterAir.GP];
            double dpvk = dpvTotT * dTk + dpvTotV * dVk + wFlag * d4.dpv[WaterAir.GW] + pFac * d4.dpv[WaterAir.GP];

            s.dP[k] = dPk;
            s.dLevel[k] = d4.supercrit ? 0 : (dmlk * d4.v + d4.ml * dvk) / V;
            s.dHL[k] = CP_L * dTk + K * lnXL * dvk + d4.v * dPk + d4.p * dvk;

            double dGmk = dmvk + (k < S && k != waterIdx ? 1 : 0);
            double dHGk = 0;
            for (int i = 0; i < S; i++) {
                double dnum = i == waterIdx ? dmvk : (k == i ? 1 : 0);
                double dyi = (dnum - s.yG[i] * dGmk) * invGm;
                s.dYG[i][k] = dyi;
                if (i == waterIdx) {
                    dHGk += dyi * hVw + s.yG[i] * (dhVwT * dTk + dhVwPv * dpvk);
                } else {
                    double hi = sp[i].cpV * (T - T0) + sp[i].r * T;
                    dHGk += dyi * hi + s.yG[i] * (sp[i].cpV + sp[i].r) * dTk;
                }
            }
            s.dHG[k] = dHGk;
        }
        s.hasDerivs = true;
    }

    private static void checkFinite(double[] a, String what, State s, double[] m) {
        if (!MixFluid.DEBUG_NAN) return;
        for (double x : a) {
            if (!Double.isFinite(x)) {
                throw new IllegalStateException("NaN slope " + what + " " + java.util.Arrays.toString(a)
                    + " m " + java.util.Arrays.toString(m) + " T " + s.T + " vg " + s.vg);
            }
        }
    }

    static double portP(State s, double H, double f) {
        if (s.dry) return s.p;
        double w = 0.25 * BAND;
        return s.p + G * H / V0 * (WaterAir.softplus(s.level - f, w) - WaterAir.softplus(-f, w));
    }

    static double[] portPSlope(State s, Species[] sp, int waterIdx, double V, double H, double[] m, boolean fixed, double f) {
        ensureDerivs(s, sp, waterIdx, V, m, fixed);
        int C = sp.length + 1;
        if (fixed) return new double[C];
        if (s.dry) {
            double[] out = s.dP.clone();
            checkFinite(out, "portP(dry)", s, m);
            return out;
        }
        double w = 0.25 * BAND, x = (s.level - f) / w;
        double sig = x > D.SOFT_CUT ? 1 : x < -D.SOFT_CUT ? Math.exp(x) : 1 / (1 + Math.exp(-x));
        double hs = G * H / V0 * sig;
        double[] out = new double[C];
        for (int k = 0; k < C; k++) out[k] = s.dP[k] + hs * s.dLevel[k];
        checkFinite(out, "portP", s, m);
        return out;
    }

    static double liquidWindow(State s, double f) {
        if (s.dry && f >= 0) return 0;
        return smoothStep(2 * (s.level - Math.min(f, 1 - BAND)) / BAND - 1);
    }

    static double[] draw(State s, int waterIdx, double f) {
        int S = s.yG.length;
        double[] o = new double[S + 1];
        if (s.dry && f >= 0) {
            System.arraycopy(s.yG, 0, o, 0, S);
            o[S] = s.hG;
            return o;
        }
        double xl = smoothStep(2 * (s.level - Math.min(f, 1 - BAND)) / BAND - 1);
        double g = 1 - xl;
        for (int i = 0; i < S; i++) o[i] = (i == waterIdx ? xl : 0) + g * s.yG[i];
        o[S] = xl * s.hL + g * s.hG;
        return o;
    }

    static double[][] drawSlope(State s, Species[] sp, int waterIdx, double V, double[] m, boolean fixed, double f) {
        ensureDerivs(s, sp, waterIdx, V, m, fixed);
        int S = sp.length, C = S + 1;
        double[][] o = new double[C][C];
        if (fixed) return o;
        if (s.dry && f >= 0) {
            for (int i = 0; i < S; i++) System.arraycopy(s.dYG[i], 0, o[i], 0, C);
            System.arraycopy(s.dHG, 0, o[S], 0, C);
            if (MixFluid.DEBUG_NAN) for (int c = 0; c < C; c++) checkFinite(o[c], "draw(dry)[" + c + "]", s, m);
            return o;
        }
        double arg = 2 * (s.level - Math.min(f, 1 - BAND)) / BAND - 1;
        double xl = smoothStep(arg), dxl = 2 * stepSlope(arg) / BAND, g = 1 - xl;
        for (int k = 0; k < C; k++) {
            double dLk = dxl * s.dLevel[k];
            for (int i = 0; i < S; i++) {
                double li = i == waterIdx ? 1 : 0;
                o[i][k] = dLk * (li - s.yG[i]) + g * s.dYG[i][k];
            }
            o[S][k] = dLk * (s.hL - s.hG) + xl * s.dHL[k] + g * s.dHG[k];
        }
        if (MixFluid.DEBUG_NAN) for (int c = 0; c < C; c++) checkFinite(o[c], "draw[" + c + "]", s, m);
        return o;
    }

    static double[] gasDraw(State s) {
        int S = s.yG.length;
        double[] o = new double[S + 1];
        System.arraycopy(s.yG, 0, o, 0, S);
        o[S] = s.hG;
        return o;
    }

    static double[][] gasDrawSlope(State s, Species[] sp, int waterIdx, double V, double[] m, boolean fixed) {
        ensureDerivs(s, sp, waterIdx, V, m, fixed);
        int S = sp.length, C = S + 1;
        double[][] o = new double[C][C];
        if (fixed) return o;
        for (int i = 0; i < S; i++) System.arraycopy(s.dYG[i], 0, o[i], 0, C);
        System.arraycopy(s.dHG, 0, o[S], 0, C);
        if (MixFluid.DEBUG_NAN) for (int c = 0; c < C; c++) checkFinite(o[c], "gasDraw[" + c + "]", s, m);
        return o;
    }

    static double[] liquidDraw(State s, int waterIdx) {
        int S = s.yG.length;
        double[] o = new double[S + 1];
        if (waterIdx >= 0) {
            o[waterIdx] = 1;
            o[S] = s.dry ? (WaterAir.uLiquidThermal(s.T) + WaterAir.eElastic(s.v) + s.p * s.v) : s.hL;
        }
        return o;
    }
}
