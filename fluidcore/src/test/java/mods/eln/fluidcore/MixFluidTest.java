package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** MixFluid with the game's species (numbers from data/eln/eln/fluid_species/*.json): 10-species-plan.md tests 1-5. */
class MixFluidTest {
    static final Species GASOLINE = Species.curve("eln:gasoline", "hydrocarbon", 740, 2200, 1700, 0.1, 370, 350000);
    static final Species DIESEL = Species.curve("eln:diesel", "hydrocarbon", 840, 2000, 1700, 0.2, 530, 250000);
    static final Species BUTADIENE = Species.curve("eln:butadiene", "hydrocarbon", 615, 2270, 1470, 0.054, 268.7, 416000);
    static final Species RESIDUE = Species.none("eln:residue", "hydrocarbon", 1050, 1800, 0.6);
    static final Species NATURAL_GAS = Species.gas("eln:natural_gas", 1700, 0.016);
    static final Species HEAVY_OIL = Species.curve("eln:heavy_oil", "hydrocarbon", 950, 1900, 1700, 0.35, 700, 220000);

    static Network.Node node(Species[] sp, double V, double[] m, double T) {
        MixFluid.DEBUG_NAN = true;
        return new Network.Node(V, 0, 1, false, sp).fillMasses(m, T);
    }

    static MixFluid mf(Network.Node n) {
        return (MixFluid) n.fluid;
    }

    /** 1. A CURVE species boils at tb under 1 atm, with its latent heat there, and follows Clausius-Clapeyron. */
    @Test
    void curveSpeciesBoilsWhereItsDataSays() {
        for (Species s : new Species[]{GASOLINE, DIESEL, BUTADIENE}) {
            assertEquals(0, s.lnPsCurve(s.tb, WaterAir.P0), 1e-12, s + " boils at tb");
            for (double T = s.tb - 60; T <= s.tb + 150; T += 30) {
                double h = 1e-3, dl = (s.lnPsCurve(T + h, WaterAir.P0) - s.lnPsCurve(T - h, WaterAir.P0)) / (2 * h);
                double L = s.lb + (s.cpV - s.cpL) * (T - s.tb);   // (Kirchhoff, ideal vapour)
                assertEquals(L / (s.r * T * T), dl, 2e-3 * dl, s + " Clausius-Clapeyron at " + T);
            }
        }
    }

    /** 1. A sealed node of gasoline and air: its energy rises with temperature (the solve is unique), and T comes back. */
    @Test
    void energyRisesWithTemperatureAndSolvesBack() {
        Species[] sp = {GASOLINE, Species.AIR};
        double V = 1e-3;
        double[] m = {0.4, 0.002};
        Network.Node n = node(sp, V, m, 300);
        double last = -Double.MAX_VALUE;
        for (double T = 250; T <= 1400; T += 25) {
            double E = mf(n).energyAt(m, T);
            assertTrue(E > last, "energy rises at " + T + ": " + E + " after " + last);
            last = E;
            Network.Node b = node(sp, V, m, T);
            assertEquals(T, b.T(), 1e-6, "solves back at " + T);
        }
    }

    /** 2. Two condensables in one group: each vapour's partial pressure is its liquid mole fraction times its own curve. */
    @Test
    void raoultInOneGroup() {
        Species[] sp = {GASOLINE, DIESEL, Species.AIR};
        double V = 1e-3;
        for (double T : new double[]{330, 380, 430}) {
            Network.Node n = node(sp, V, new double[]{0.2, 0.3, 0.001}, T);
            MixFluid f = mf(n);
            MixFluid.Eval e = f.st;
            for (int a = 0; a < 2; a++) {
                double x = e.x[0][a].v, ps = WaterAir.P0 * Math.exp(sp[a].lnPsCurve(T, e.p.v));
                assertEquals(x * ps, e.pv[a].v, 1e-3 * x * ps, sp[a] + " at " + T + " K");
            }
            assertEquals(1, e.x[0][0].v + e.x[0][1].v, 1e-12, "mole fractions sum to 1");
        }
    }

    /** 3. Water and gasoline layer: gasoline floats; a floor port draws water, one high in the liquid gasoline, and the interface a mix. */
    @Test
    void immiscibleLiquidsLayer() {
        Species[] sp = {Species.WATER, GASOLINE, Species.AIR};
        double V = 1e-3;
        Network.Node n = node(sp, V, new double[]{0.3, 0.2, 0.001}, 300);
        MixFluid f = mf(n);
        double lw = 0.3 * WaterAir.V0 / V, lg = 0.2 / 740 / V;
        assertEquals(lw, f.st.top[0].v, 0.01, "water is the bottom layer");
        assertEquals(lw + lg, f.level(), 0.01, "gasoline on top");
        double[] floor = f.draw(0), high = f.draw(lw + 0.8 * lg), mid = f.draw(lw - Network.BAND / 2), top = f.draw(1);
        assertEquals(1, floor[0], 1e-6, "the floor port draws water");
        assertEquals(1, high[1], 1e-3, "a port in the gasoline draws gasoline: " + java.util.Arrays.toString(high));
        assertTrue(mid[0] > 0.05 && mid[1] > 0.05, "at the interface, a mix: " + java.util.Arrays.toString(mid));
        assertTrue(top[2] > 0.3, "the top port draws gas: " + java.util.Arrays.toString(top));
        // port pressure: the floor sees both layers' heads
        double head = f.portP(0) - f.P(), want = Network.G * (0.3 + 0.2) / V;   // (rho g h over the whole column = g m / A, A = V / H, H = 1)
        assertEquals(want, head, 0.02 * want, "head over the floor port");
    }

    /** 3. A trace of a bottom layer at a floor port: every draw share stays in [0, 1]. */
    @Test
    void thinBottomLayerDrawsNoNegatives() {
        Species[] sp = {Species.WATER, GASOLINE, Species.AIR};
        for (double mw : new double[]{0, 1e-9, 1e-6, 1e-4}) {
            Network.Node n = node(sp, 1e-3, new double[]{mw, 0.2, 0.001}, 300);
            for (double f : new double[]{0, 0.001, 0.01, 0.5, 1}) {
                double[] d = mf(n).draw(f);
                for (int i = 0; i < 3; i++) assertTrue(d[i] >= -1e-12 && d[i] <= 1 + 1e-12, "mw " + mw + " f " + f + ": " + java.util.Arrays.toString(d));
            }
        }
    }

    /** 4. Residue never boils, and it lowers gasoline's vapour pressure (Raoult). */
    @Test
    void residueStaysLiquidAndDilutes() {
        Species[] sp = {GASOLINE, RESIDUE, Species.AIR};
        Network.Node hot = node(sp, 1e-3, new double[]{0.01, 0.3, 0.001}, 700);
        assertEquals(0.3, mf(hot).st.ml[1].v, 1e-9, "residue liquid at 700 K");
        Network.Node alone = node(sp, 1e-3, new double[]{0.2, 0, 0.001}, 360);
        Network.Node mixed = node(sp, 1e-3, new double[]{0.2, 0.6, 0.001}, 360);
        assertTrue(mf(mixed).st.pv[0].v < 0.8 * mf(alone).st.pv[0].v, "diluted: " + mf(mixed).st.pv[0].v + " vs " + mf(alone).st.pv[0].v);
    }

    /** 5. The slopes against one-sided or central differences of the solve, on random states of several species (zeros included). */
    @Test
    void slopesMatchDifferencesOfTheSolve() {
        Species[] sp = {Species.WATER, GASOLINE, DIESEL, RESIDUE, Species.AIR, NATURAL_GAS};
        Random r = new Random(11);
        double worst = 0;
        String at = "";
        for (int k = 0; k < 120; k++) {
            double V = Math.pow(10, -3.5 + 2 * r.nextDouble());
            double[] m = new double[sp.length];
            for (int i = 0; i < sp.length; i++) {
                if (r.nextDouble() < 0.35) continue;
                m[i] = sp[i].liquidCapable() ? r.nextDouble() * 0.25 * V * sp[i].rho : r.nextDouble() * 5 * V;
            }
            double T = 290 + 250 * r.nextDouble();
            Network.Node n = node(sp, V, m, T);
            MixFluid f = mf(n);
            double U = n.U;
            for (double port : new double[]{0, 0.3, 1}) {
                double[] ps = f.portPSlope(port);
                double[][] ds = f.drawSlope(port);
                for (int j = 0; j <= sp.length; j++) {
                    double base = j < sp.length ? m[j] : U;
                    double h = j < sp.length ? Math.max(1e-9, 1e-6 * base) : 1e-6 * Math.max(1, Math.abs(U));
                    boolean forward = j < sp.length && base - h < 0;
                    double[] mp = m.clone(), mm = m.clone();
                    double Up = U, Um = U;
                    if (j < sp.length) {
                        mp[j] += h;
                        if (!forward) mm[j] -= h;
                    } else {
                        Up += h;
                        Um -= h;
                    }
                    MixFluid a = new MixFluid(sp, V, 1, false), b = new MixFluid(sp, V, 1, false);
                    a.T = b.T = f.T;
                    a.vg = b.vg = f.vg;
                    a.update(mp, Up);
                    b.update(mm, Um);
                    double den = forward ? h : 2 * h;
                    double fdP = (a.portP(port) - b.portP(port)) / den;
                    double scaleP = Math.max(Math.abs(fdP), Math.abs(ps[j])) + 1e-3 * Math.abs(f.portP(port)) / Math.max(1e-6, Math.abs(base));
                    double e = Math.abs(fdP - ps[j]) / scaleP;
                    if (e > worst) {
                        worst = e;
                        at = "dP(" + port + ")/d" + j + " case " + k + ": " + ps[j] + " vs " + fdP + " V " + V + " m " + java.util.Arrays.toString(m) + " T " + f.T + " level " + f.level() + " P " + f.P();
                    }
                    double[] da = a.draw(port), db = b.draw(port), d0 = f.draw(port);
                    for (int c = 0; c <= sp.length; c++) {
                        double fd = (da[c] - db[c]) / den;
                        double sc = Math.max(Math.abs(fd), Math.abs(ds[c][j])) + 1e-3 * (Math.abs(d0[c]) + (c == sp.length ? 1e3 : 1e-3)) / Math.max(1e-6, Math.abs(base));
                        double ec = Math.abs(fd - ds[c][j]) / sc;
                        if (ec > worst) {
                            worst = ec;
                            at = "d draw" + c + "(" + port + ")/d" + j + " case " + k + ": " + ds[c][j] + " vs " + fd;
                        }
                    }
                }
            }
        }
        System.out.println("MixFluid slopes: worst " + worst + " at " + at);
        assertTrue(worst < 2e-2, "worst " + worst + " at " + at);
    }

    /** 6. Water and air through MixFluid give WaterAirFluid's state and slopes. */
    @Test
    void waterAirThroughMixMatchesTheFastPath() {
        Species[] sp = {Species.WATER, Species.AIR};
        Random r = new Random(3);
        for (int k = 0; k < 300; k++) {
            double[] s = WaterAirTest.state(r);
            Network.Node mx = node(sp, s[2], new double[]{s[0], s[1]}, s[3]);
            Network.Node wa = new Network.Node(s[2], 0, 1, false).fill(s[0], s[1], s[3]);
            assertEquals(wa.T(), mx.T(), 1e-7, "T, case " + k);
            assertEquals(wa.P(), mx.P(), 1e-7 * wa.P(), "P, case " + k);
            for (double f : new double[]{0, 0.3, 1}) {
                double[] p1 = mx.fluid.portPSlope(f), p2 = wa.fluid.portPSlope(f);
                double[][] d1 = mx.fluid.drawSlope(f), d2 = wa.fluid.drawSlope(f);
                for (int j = 0; j < 3; j++) {
                    assertEquals(p2[j], p1[j], 1e-4 * Math.abs(p2[j]) + 1e-6, "dP/d" + j + ", case " + k);
                    for (int c = 0; c < 3; c++) assertEquals(d2[c][j], d1[c][j], 1e-3 * Math.abs(d2[c][j]) + 1e-6, "d draw" + c + "/d" + j + ", case " + k);
                }
            }
        }
    }

    private static void assertFastMatchesGeneral(MixFluid ref, MixFluid fast, double[] m, String tag) {
        int S = ref.S;
        assertEquals(ref.T(), fast.T(), 1e-6 * Math.max(1, ref.T()), "T " + tag);
        assertEquals(ref.P(), fast.P(), 1e-6 * Math.max(1, Math.abs(ref.P())), "P " + tag);
        assertEquals(ref.level(), fast.level(), 1e-7, "level " + tag);
        assertEquals(ref.rhoGas(), fast.rhoGas(), 1e-6 * Math.max(1e-12, ref.rhoGas()), "rhoGas " + tag);
        for (int i = 0; i < S; i++) {
            assertEquals(ref.liquidMass(i), fast.liquidMass(i), 1e-6 * Math.abs(ref.liquidMass(i)) + 1e-14 * Math.abs(m[i]) + 1e-15, "ml " + i + " " + tag);
            assertEquals(ref.vapourMass(i), fast.vapourMass(i), 1e-6 * Math.abs(ref.vapourMass(i)) + 1e-14 * Math.abs(m[i]) + 1e-15, "mv " + i + " " + tag);
            assertEquals(ref.partialP(i), fast.partialP(i), 1e-6 * Math.max(1, Math.abs(ref.partialP(i))), "pv " + i + " " + tag);
        }
        double[] tsR = ref.tSlope(), tsF = fast.tSlope();
        for (int j = 0; j <= S; j++) assertEquals(tsR[j], tsF[j], 1e-4 * Math.abs(tsR[j]) + 1e-8, "tSlope[" + j + "] " + tag);
        double[] gdR = ref.gasDraw(), gdF = fast.gasDraw();
        double[][] gdsR = ref.gasDrawSlope(), gdsF = fast.gasDrawSlope();
        for (int c = 0; c <= S; c++) {
            assertEquals(gdR[c], gdF[c], 1e-6 * Math.max(1, Math.abs(gdR[c])), "gasDraw " + c + " " + tag);
            for (int j = 0; j <= S; j++) assertEquals(gdsR[c][j], gdsF[c][j], 1e-4 * Math.abs(gdsR[c][j]) + 1e-6, "gasDrawSlope " + c + "," + j + " " + tag);
        }
        for (double f : new double[]{0, 0.3, 1}) {
            assertEquals(ref.portP(f), fast.portP(f), 1e-6 * Math.max(1, Math.abs(ref.portP(f))), "portP " + tag);
            assertEquals(ref.liquidWindow(f), fast.liquidWindow(f), 1e-6, "liqWin " + tag);
            assertEquals(ref.rhoLiquid(f), fast.rhoLiquid(f), 1e-6 * Math.max(1, ref.rhoLiquid(f)), "rhoLiq " + tag);
            double[] psR = ref.portPSlope(f), psF = fast.portPSlope(f);
            double[] drR = ref.draw(f), drF = fast.draw(f);
            double[][] drsR = ref.drawSlope(f), drsF = fast.drawSlope(f);
            double[] ldR = ref.liquidDraw(f), ldF = fast.liquidDraw(f);
            for (int c = 0; c <= S; c++) {
                assertEquals(psR[c], psF[c], 1e-4 * Math.abs(psR[c]) + 1e-5, "portPSlope " + c + " " + tag);
                assertEquals(drR[c], drF[c], 1e-6 * Math.max(1, Math.abs(drR[c])), "draw " + c + " " + tag);
                assertEquals(ldR[c], ldF[c], 1e-6 * Math.max(1, Math.abs(ldR[c])), "liqDraw " + c + " " + tag);
                for (int j = 0; j <= S; j++) assertEquals(drsR[c][j], drsF[c][j], 1e-4 * Math.abs(drsR[c][j]) + 1e-6, "drawSlope " + c + "," + j + " " + tag);
            }
        }
    }

    /** 7. Water + ideal gases fast path matches general MixFluid on every value and slope (dry, wet, compressed, supercritical, pinned). */
    @Test
    void waterGasFastPathMatchesGeneralMixFluid() {
        Species flue = Species.gas("eln:flue_gas", 1048, 0.0295);
        Species[][] speciesSets = {
            {Species.WATER, Species.AIR, flue},
            {Species.WATER, Species.AIR, NATURAL_GAS, flue},
            {Species.AIR, flue}
        };
        boolean keep = MixFluid.WATER_GAS_FAST, keepNan = MixFluid.DEBUG_NAN;
        MixFluid.DEBUG_NAN = true;
        Random r = new Random(77);
        try {
            for (Species[] sp : speciesSets) {
                int S = sp.length;
                for (int k = 0; k < 200; k++) {
                    double V = Math.pow(10, -4 + 3 * r.nextDouble());
                    double[] m = new double[S];
                    for (int i = 0; i < S; i++) {
                        if (sp[i].kind == Species.Kind.WATER) {
                            double u = r.nextDouble();
                            if (u < 0.30) m[i] = 0;
                            else if (u < 0.35) m[i] = 1e-35;
                            else if (u < 0.55) m[i] = (0.98 + 0.04 * r.nextDouble()) * V / WaterAir.V0;
                            else m[i] = r.nextDouble() * V / WaterAir.V0;
                        } else {
                            m[i] = r.nextDouble() < 0.2 ? 0 : (0.1 + 15 * r.nextDouble()) * V;
                        }
                    }
                    double T = k % 25 == 0 ? 700 + 300 * r.nextDouble() : 280 + 280 * r.nextDouble();
                    MixFluid.WATER_GAS_FAST = false;
                    MixFluid ref = new MixFluid(sp, V, 1, false);
                    double U = ref.energyAt(m, T);
                    if (k % 40 == 1) U = -1e9;       // pinned T_MIN
                    else if (k % 40 == 2) U = 1e12;  // pinned T_MAX
                    ref.update(m, U);

                    MixFluid.WATER_GAS_FAST = true;
                    MixFluid fast = new MixFluid(sp, V, 1, false);
                    double Ufast = fast.energyAt(m, T);
                    assertEquals(U, k % 40 == 1 || k % 40 == 2 ? U : Ufast, 1e-7 * Math.max(1, Math.abs(U)), "energyAt " + k);
                    fast.update(m, U);

                    assertFastMatchesGeneral(ref, fast, m, "cold S=" + S + " k=" + k + " T=" + ref.T() + " m=" + java.util.Arrays.toString(m));
                }
            }
        } finally {
            MixFluid.WATER_GAS_FAST = keep;
            MixFluid.DEBUG_NAN = keepNan;
        }
    }

    /**
     * The thermo lifted from its own inputs (MixFluid.LIFT) gives the same state and slopes as worked out on the node's
     * inputs throughout: an oil refinery's seven species, cold and warm, dry, wet and near full.
     */
    @Test
    void liftedThermoMatchesTheNodesInputsThroughout() {
        Species[] sp = {Species.WATER, Species.AIR, DIESEL, GASOLINE, HEAVY_OIL, NATURAL_GAS, RESIDUE};
        int S = sp.length;
        boolean keep = MixFluid.LIFT, keepNan = MixFluid.DEBUG_NAN;
        MixFluid.DEBUG_NAN = true;
        Random r = new Random(238);
        try {
            MixFluid warmRef = new MixFluid(sp, 5.6e-4, 1, false), warm = new MixFluid(sp, 5.6e-4, 1, false);
            for (int k = 0; k < 300; k++) {
                double V = Math.pow(10, -5 + 3 * r.nextDouble());
                double fill = r.nextDouble() < 0.2 ? 0.9 + 0.1 * r.nextDouble() : r.nextDouble();
                double[] m = new double[S];
                for (int i = 0; i < S; i++) {
                    if (r.nextDouble() < 0.25) continue;
                    m[i] = sp[i].kind == Species.Kind.GAS ? (0.01 + 2 * r.nextDouble()) * V : fill / S * V * 800 * r.nextDouble();
                }
                double T = 230 + 450 * r.nextDouble();
                MixFluid ref = new MixFluid(sp, V, 1, false), lifted = new MixFluid(sp, V, 1, false);
                // (at one state, each path's energy, volume residual, pressure and gas enthalpy, every slope to rounding
                // against the largest: a slope off by 1e-5 shows here in all but the stiffest, near-full states, where the
                // solved states below hide it in their tolerances)
                double Vg = ref.gasVolume(m, T);
                MixFluid.LIFT = false;
                MixFluid.Eval a = ref.eval(T, Vg, m);
                MixFluid.LIFT = true;
                MixFluid.Eval b = lifted.eval(T, Vg, m);
                String at = "k=" + k + " T=" + T + " m=" + java.util.Arrays.toString(m);
                assertSameD(a.E, b.E, "E " + at);
                assertSameD(a.rv, b.rv, "rv " + at);
                assertSameD(a.p, b.p, "p " + at);
                assertSameD(a.hG, b.hG, "hG " + at);
                MixFluid.LIFT = false;
                double U = ref.energyAt(m, T);
                ref.update(m, U);
                MixFluid.LIFT = true;
                assertEquals(U, lifted.energyAt(m, T), 1e-9 * Math.max(1, Math.abs(U)), "energyAt " + k);
                lifted.update(m, U);
                String tag = "cold k=" + k + " T=" + ref.T() + " m=" + java.util.Arrays.toString(m);
                assertEquals(ref.T(), lifted.T(), 1e-9 * ref.T(), "T " + tag);
                // (the unlifted node's layers, worked out on first read, with its own thermo)
                MixFluid.LIFT = false;
                ref.liquidDraw(0);
                MixFluid.LIFT = true;
                lifted.liquidDraw(0);
                assertFastMatchesGeneral(ref, lifted, m, tag);
                // (and a node stepped on from its last state: the polish's predicted start and its Newton)
                double[] mw = new double[S];
                for (int i = 0; i < S; i++) mw[i] = m[i] * 5.6e-4 / V;
                MixFluid.LIFT = false;
                double Uw = warmRef.energyAt(mw, T);
                warmRef.update(mw, Uw);
                warmRef.liquidDraw(0);
                MixFluid.LIFT = true;
                warm.update(mw, Uw);
                warm.liquidDraw(0);
                assertFastMatchesGeneral(warmRef, warm, mw, "warm k=" + k);
            }
        } finally {
            MixFluid.LIFT = keep;
            MixFluid.DEBUG_NAN = keepNan;
        }
    }

    /** a and b alike to rounding: the value and every slope, against the largest of them. */
    private static void assertSameD(D a, D b, String tag) {
        double scale = Math.abs(a.v);
        for (double x : a.g) scale = Math.max(scale, Math.abs(x));
        assertEquals(a.v, b.v, 1e-12 * scale + 1e-300, "value " + tag);
        for (int i = 0; i < a.g.length; i++) assertEquals(a.g[i], b.g[i], 1e-12 * scale + 1e-300, "slope " + i + " " + tag);
    }

    /** 8. Warm live-node sequence: PREDICT, SKIP_SAME, dry<->wet transitions, trace water and tiny negative masses. */
    @Test
    void waterGasFastPathWarmSequenceMatchesGeneralMixFluid() {
        Species flue = Species.gas("eln:flue_gas", 1048, 0.0295);
        Species[] sp = {Species.WATER, Species.AIR, flue};
        double V = 1e-3;
        boolean keep = MixFluid.WATER_GAS_FAST, keepNan = MixFluid.DEBUG_NAN;
        MixFluid.DEBUG_NAN = true;
        try {
            MixFluid.WATER_GAS_FAST = false;
            MixFluid ref = new MixFluid(sp, V, 1, false);
            MixFluid.WATER_GAS_FAST = true;
            MixFluid fast = new MixFluid(sp, V, 1, false);

            double[][] seq = {
                {0.0, 1e-3, 2e-3, 450},                   // dry flue gas
                {0.0, 1e-3, 2e-3, 450},                   // identical -> SKIP_SAME
                {-1e-105, 1e-3, 2e-3, 460},               // sub-denormal negative water -> clamped to 0
                {-1e-15, 1e-3, 2e-3, 460},                // tiny negative water -> dry emptyGroup
                {1e-35, 1e-3, 2e-3, 460},                 // below NO_MOLES trace water
                {1e-32, 1e-3, 2e-3, 460},                 // right below NO_MOLES * M_w
                {1e-25, 1e-3, 2e-3, 460},                 // tiny above NO_MOLES vapour trace
                {1e-15, 1e-3, 2e-3, 420},                 // small vapour trace
                {1e-9, 1e-3, 2e-3, 380},                  // larger vapour trace
                {1e-5, 1e-3, 2e-3, 360},                  // wet transition
                {0.2, 1e-3, 1e-3, 380},                   // two-phase
                {0.2002, 1.001e-3, 0.999e-3, 380.05},     // small drifting step -> PREDICT
                {0.2005, 1.002e-3, 0.998e-3, 380.12},     // second small drift -> PREDICT
                {0.2003, 1.001e-3, 0.999e-3, 380.08},     // tiny reverse drift -> PREDICT
                {0.25, 1e-3, 1e-3, 385},                  // larger ramp -> PREDICT
                {0.25, 1e-3, 1e-3, 385},                  // identical -> SKIP_SAME on wet
                {0.99 * V / WaterAir.V0, 1e-3, 0, 340},   // near-full shrinking bubble
                {1.005 * V / WaterAir.V0, 1e-3, 0, 340},  // compressed liquid
                {1.0052 * V / WaterAir.V0, 1e-3, 0, 340.1}, // small drift in compressed liquid -> PREDICT
                {0.1, 1e-3, 1e-3, 750},                   // supercritical steam
                {0.0, 1e-3, 2e-3, 520},                   // back to dry
                {0.15, 1e-3, 0, 350},                     // dry -> wet again
            };
            for (int step = 0; step < seq.length; step++) {
                double[] m = {seq[step][0], seq[step][1], seq[step][2]};
                double T = seq[step][3];
                MixFluid.WATER_GAS_FAST = false;
                double U = ref.energyAt(m, T);
                ref.update(m, U);
                MixFluid.WATER_GAS_FAST = true;
                fast.update(m, U);
                assertFastMatchesGeneral(ref, fast, m, "warm step " + step + " T=" + T + " m=" + java.util.Arrays.toString(m));
            }
        } finally {
            MixFluid.WATER_GAS_FAST = keep;
            MixFluid.DEBUG_NAN = keepNan;
        }
    }

    @Test
    void waterGasFastPathSaveRestorePreservesStateAndSkipSame() {
        Species[] sp = {Species.WATER, Species.AIR, Species.gas("eln:flue_gas", 1048, 0.0295)};
        MixFluid f = new MixFluid(sp, 1e-3, 1, false);
        double[] m0 = {0.3, 1e-3, 0};
        double U0 = f.energyAt(m0, 350);
        f.update(m0, U0);
        double t0 = f.T(), p0 = f.P();
        Object saved = f.saveState();
        double[] m1 = {0, 1e-3, 2e-3};
        double U1 = f.energyAt(m1, 500);
        f.update(m1, U1);
        assertEquals(500, f.T(), 1e-6);
        assertEquals(0, f.level(), 1e-12);
        f.restoreState(saved);
        assertEquals(t0, f.T(), 1e-12);
        assertEquals(p0, f.P(), 1e-9);
        assertTrue(f.level() > 0.2);
        f.update(m1, U1);
        assertEquals(500, f.T(), 1e-6);
    }
}
