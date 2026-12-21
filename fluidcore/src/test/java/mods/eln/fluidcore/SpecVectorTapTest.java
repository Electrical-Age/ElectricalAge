package mods.eln.fluidcore;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Writer;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Single-JVM vector recorder for `fluidcore/spec/check.sh` (`speccheck`).
 * Writes tagged hex-encoded vectors to `FLUIDCORE_VECTORS` (no-op when unset):
 *   V ...  Limiter (both DOWN_PASSES = 16 and DOWN_PASSES = 2 in one JVM)
 *   S ...  Step (`steplimit` fraction-to-boundary + Appleyard pressure chop)
 *   F ...  Flux (`streams`, `checksp`, `pumpwork`, `turbinework`, `window`, `flowsig`)
 *   P ...  Split (`group` MixFluid.split, `waterair` splitValue + vapourMass)
 *   W ...  WaterGasFast vs MixFluid parity (state + slopes)
 */
@Tag("spec-vectors")
class SpecVectorTapTest {

    private static String hex(double v) {
        return LimiterTap.hex(v);
    }

    private static Writer openOut() throws IOException {
        String file = System.getenv("FLUIDCORE_VECTORS");
        if (file == null || file.isBlank()) return null;
        return Files.newBufferedWriter(Path.of(file), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    @Test
    void recordLimiterVectorsBothPassCounts() throws Exception {
        String file = System.getenv("FLUIDCORE_VECTORS");
        if (file == null || file.isBlank()) return;
        int prev = Limiter.DOWN_PASSES;
        try {
            Limiter.DOWN_PASSES = 16;
            LimiterTest lt = new LimiterTest();
            lt.aRingOfEmptyNodesSendsNothing();
            lt.aLeakingRingKeepsWhatItHas();
            lt.aLongChainOfOverSendersSettles();
            lt.aChainTooLongToRaiseStopsShort();
            lt.transitIsNotCut();
            lt.energyFollowsTheMass();
            lt.randomListsConserveAndStayPositive();
            new MixNetworkTest().randomMixedNetworksConserveAndStayPositive();
            new NetworkTest().randomLevelNetworksConserveStayPositiveAndSettle();
            try (LimiterTap tap = LimiterTap.open("FlowTest16")) {
                new FlowTest().randomNetworksWithFlowsConserve();
            }
            Limiter.DOWN_PASSES = 2;
            new MixNetworkTest().randomMixedNetworksConserveAndStayPositive();
            new NetworkTest().randomLevelNetworksConserveStayPositiveAndSettle();
            try (LimiterTap tap = LimiterTap.open("FlowTest2")) {
                new FlowTest().randomNetworksWithFlowsConserve();
            }
        } finally {
            Limiter.DOWN_PASSES = prev;
        }
    }

    @Test
    void recordStepLimitVectors() throws Exception {
        try (Writer out = openOut()) {
            if (out == null) return;
            Method stepLimit = Network.class.getDeclaredMethod("stepLimit", List.class, double[].class, double[].class);
            stepLimit.setAccessible(true);
            Random r = new Random(101);
            for (int c = 0; c < 40; c++) {
                Network net = new Network();
                Network.Node a = net.add(new Network.Node(1e-2, 0, 1, false).fill(0.5 + 2 * r.nextDouble(), 0.01 + 0.05 * r.nextDouble(), 300 + 80 * r.nextDouble()));
                Network.Node b = net.add(new Network.Node(1e-2, 0, 1, false).fill(0.01 + 0.5 * r.nextDouble(), 0.005 + 0.02 * r.nextDouble(), 300 + 80 * r.nextDouble()));
                List<Network.Node> free = List.of(a, b);
                int C = 3, S = 2;
                double[] y = new double[]{a.m[0], a.m[1], a.U, b.m[0], b.m[1], b.U};
                double[] d = new double[6];
                for (int i = 0; i < 6; i++) d[i] = (r.nextDouble() - 0.7) * (i % C == S ? 1e4 : 2.0 * Math.max(1e-4, y[i]));
                double[] dBefore = d.clone();
                double alpha = (double) stepLimit.invoke(net, free, y, d);
                // Reconstruct the exact inputs to chopAlpha (alphaOf 0.99 masses) chops:
                // Note Java mutates d[k] in place for m <= floor BEFORE computing chop `change = sum dP[j]*d[j]`.
                StringBuilder sb = new StringBuilder("S steplimit case").append(c)
                    .append(' ').append(hex(0.99)).append(' ').append(free.size() * S);
                for (int i = 0; i < free.size(); i++) {
                    double tot = y[C * i] + y[C * i + 1];
                    double fl = Network.FLOOR * Math.max(1e-9, tot);
                    for (int k = 0; k < S; k++) {
                        sb.append(' ').append(hex(fl)).append(' ').append(hex(y[C * i + k])).append(' ').append(hex(dBefore[C * i + k]));
                    }
                }
                if (Network.CHOP > 0) {
                    sb.append(' ').append(free.size());
                    for (int i = 0; i < free.size(); i++) {
                        Network.Node n = free.get(i);
                        double[] dP = n.fluid.portPSlope(1);
                        double change = 0;
                        for (int j = 0; j < C; j++) change += dP[j] * d[C * i + j];
                        double room = Network.CHOP * Math.max(n.P(), 1e5);
                        sb.append(' ').append(hex(room)).append(' ').append(hex(change));
                    }
                } else {
                    sb.append(" 0");
                }
                sb.append(' ').append(hex(alpha)).append('\n');
                out.append(sb);
            }
        }
    }

    @Test
    void recordFluxVectors() throws Exception {
        try (Writer out = openOut()) {
            if (out == null) return;
            // 1. streams across [-42, 42] including the 30..37 cut transition (red-lights 30 -> 37 drift!)
            Network net = new Network();
            Network.Node a = net.add(new Network.Node(1e-2, 0, 1, false).fill(3, 0.01, 300));
            Network.Node b = net.add(new Network.Node(1e-2, 0, 1, false).fill(3, 0.01, 300));
            Network.Edge e = net.connect(a, 0, b, 0, 1e-5);
            double[] xs = {-42, -37.5, -37, -34, -30.5, -30, -29.5, -10, -1, 0, 1, 10, 29.5, 30, 30.5, 34, 36.5, 37, 37.5, 42};
            for (double x : xs) {
                e.boost = x * Network.SPLIT_DP;
                double[] q = Network.streams(e);
                out.append("F streams x=").append(String.valueOf(x))
                    .append(' ').append(hex(e.g)).append(' ').append(hex(Network.SPLIT_DP))
                    .append(' ').append(hex(e.boost)).append(' ').append(hex(q[0])).append(' ').append(hex(q[1])).append('\n');
            }
            // 2. checkSp across [-2, 40] including 30.5..38
            double[] cxs = {-5, -1, 0, 0.5, 1, 5, 20, 30.5, 31, 31.5, 35, 37.5, 38.5, 42};
            for (double x : cxs) {
                double v = Network.checkSp(x);
                out.append("F checksp x=").append(String.valueOf(x))
                    .append(' ').append(hex(x)).append(' ').append(hex(v)).append('\n');
            }
            // 3. pumpWork for dry AND nearly-submerged gas pump pumping UPHILL (V0=1.043e-3 -> 4.94 kg gives level ~ 0.515, red-lights F3!)
            for (double fillFrac : new double[]{0.0, 0.494}) {
                Network pnet = new Network();
                Network.Node pa = pnet.add(new Network.Node(1e-2, 0, 1, false).fill(fillFrac * 10.0, 0.02, 300));
                Network.Node pb = pnet.add(new Network.Node(1e-2, 0, 1, false).fill(0.0, 0.08, 300));
                Network.Edge pe = pnet.connect(pa, 0.5, pb, 0.5, 0);
                pe.kind = Network.Kind.PUMP;
                pe.gas = true;
                pe.speed = 1.0;
                pe.qMax = 0.01;
                pe.h0 = 1e6;
                pe.eta = 0.8;
                pe.rhoA = Network.gasDraw(pe);
                double dp = Network.portP(pa, pe.fa) - Network.portP(pb, pe.fb) + pe.boost;
                double drive = Network.pumpDrive(pe, dp);
                double[] qs = Network.pumpStreams(pe, dp);
                double[] pw = Network.pumpWork(pe);
                out.append("F pumpwork gas_fill=").append(String.valueOf(fillFrac))
                    .append(' ').append(hex(qs[0])).append(' ').append(hex(pa.fluid.rhoGas()))
                    .append(' ').append(hex(pe.eta)).append(' ').append(hex(Network.SPLIT_DP))
                    .append(' ').append(hex(drive)).append(' ').append(hex(pw[0])).append('\n');
            }
            // 4. turbineWork with gasOnly=true on a wet node (red-lights F8!)
            {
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
                double xw = Network.drawOf(te)[0];
                out.append("F turbinework gasOnly_wet")
                    .append(' ').append(hex(te.eta)).append(' ').append(hex(te.drop))
                    .append(' ').append(hex(tf[0])).append(' ').append(hex(xw))
                    .append(' ').append(hex(tw[0])).append('\n');
            }
            // 5. window on WaterAirFluid & MixFluid (including full node f=1)
            for (double f : new double[]{0.0, 0.25, 0.5, 0.9, 1.0}) {
                Network.Node wn = new Network.Node(1e-2, 0, 1, false).fill(10.0, 0.001, 300);
                double top = wn.fluid.level();
                out.append("F window full_f=").append(String.valueOf(f))
                    .append(' ').append(hex(Network.BAND)).append(' ').append(hex(f))
                    .append(' ').append(hex(top)).append(' ').append(hex(wn.fluid.liquidWindow(f))).append('\n');
            }
            // 6. flowSigma
            for (double x : new double[]{-1.0, 0.0, 0.1, 0.5, 1.0, 2.0, 10.0, 1e6}) {
                out.append("F flowsig x=").append(String.valueOf(x))
                    .append(' ').append(hex(x)).append(' ').append(hex(Network.flowSigma(x)[0])).append('\n');
            }
        }
    }

    @Test
    void recordSplitAndParityVectors() throws Exception {
        try (Writer out = openOut()) {
            if (out == null) return;
            // 1. MixFluid.split groups (normal + cold HEAVY_OIL + BUTADIENE at 120 K that red-lights F4!)
            Species[] oilSp = {MixFluidTest.HEAVY_OIL, MixFluidTest.BUTADIENE, Species.AIR};
            double[][] oilCases = {
                {1e-3, 0.2,  0.2,  0.001, 350.0},
                {1e-3, 1e-7, 1e-7, 1e-5,  120.0}
            };
            for (int c = 0; c < oilCases.length; c++) {
                double V = oilCases[c][0];
                double[] m = {oilCases[c][1], oilCases[c][2], oilCases[c][3]};
                double T = oilCases[c][4];
                Network.Node n = new Network.Node(V, 0, 1, false, oilSp).fillMasses(m, T);
                MixFluid mf = (MixFluid) n.fluid;
                MixFluid.Eval e = mf.st;
                int[] grp = mf.groups[0];
                int k = grp.length;
                // Extract N and lam from e.ml, e.mv, e.x, and species molar masses
                double N = 0;
                double[] nMol = new double[k], cMol = new double[k], xArr = new double[k], mlMol = new double[k], mvMol = new double[k];
                for (int a = 0; a < k; a++) {
                    int idx = grp[a];
                    double M = oilSp[idx].molarMass;
                    nMol[a] = m[idx] / M;
                    mlMol[a] = e.ml[idx].v / M;
                    mvMol[a] = e.mv[idx].v / M;
                    xArr[a] = e.x[0][a].v;
                    N += mlMol[a];
                    double ps = WaterAir.P0 * Math.exp(oilSp[idx].lnPsCurve(mf.T, e.p.v));
                    cMol[a] = ps * mf.vg / (Species.R_UNIVERSAL * mf.T);
                }
                // Recover effective lam from the volatile species with positive x and c: mvMol = lam * x * c
                double lam = 1.0;
                for (int a = 0; a < k; a++) {
                    if (xArr[a] > 1e-9 && cMol[a] > 1e-30 && mvMol[a] > 0) {
                        lam = mvMol[a] / (xArr[a] * cMol[a]);
                        break;
                    }
                }
                StringBuilder sb = new StringBuilder("P group oil_case").append(c).append("_T").append((int) T)
                    .append(' ').append(k);
                for (double v : nMol) sb.append(' ').append(hex(v));
                for (double v : cMol) sb.append(' ').append(hex(v));
                for (double v : xArr) sb.append(' ').append(hex(v));
                for (double v : mlMol) sb.append(' ').append(hex(v));
                for (double v : mvMol) sb.append(' ').append(hex(v));
                sb.append(' ').append(hex(N)).append(' ').append(hex(lam)).append('\n');
                out.append(sb);
            }

            // 2. WaterAir.splitValue + WaterAirFluid.vapourMass(1) (red-lights F5!)
            double[][] waCases = {
                {0.5, 0.01, 1e-2, 320.0},
                {0.0, 0.01, 1e-2, 150.0},
                {0.0, 0.0, 1e-2, 300.0}
            };
            for (int c = 0; c < waCases.length; c++) {
                double mw = waCases[c][0], ma = waCases[c][1], V = waCases[c][2], T = waCases[c][3];
                Network.Node n = new Network.Node(V, 0, 1, false).fill(mw, ma, T);
                WaterAirFluid wf = (WaterAirFluid) n.fluid;
                out.append("P waterair case").append(String.valueOf(c))
                    .append(' ').append(hex(mw)).append(' ').append(hex(ma)).append(' ').append(hex(V))
                    .append(' ').append(hex(wf.liquidMass(0))).append(' ').append(hex(wf.vapourMass(0)))
                    .append(' ').append(hex(wf.partialP(0))).append(' ').append(hex(wf.vapourMass(1))).append('\n');
            }

            // 3. WaterGasFast vs MixFluid parity (wet, dry, noWater, both sides of T_JOIN, high-density supercritical -> red-lights F11!)
            Species[] wgSp = {Species.WATER, Species.AIR};
            double[][] wgCases = {
                {0.5, 0.01, 1e-2, 350.0},
                {0.01, 0.01, 1e-2, 500.0},
                {0.0, 0.01, 1e-2, 400.0},
                // (either side of WaterAir.T_JOIN, not on it: the vapour's cp and B'' jump there, so at 600 K the slopes
                // are those of whichever side the solve's last bits land on)
                {0.005, 0.005, 1e-2, 590.0},
                {0.005, 0.005, 1e-2, 610.0},
                {1.0e-33, 0.01, 1e-2, 400.0},
                {5.0, 0.01, 1e-2, 750.0}
            };
            boolean prevFast = MixFluid.WATER_GAS_FAST;
            try {
                for (int c = 0; c < wgCases.length; c++) {
                    double[] m = {wgCases[c][0], wgCases[c][1]};
                    double V = wgCases[c][2], T = wgCases[c][3];
                    MixFluid.WATER_GAS_FAST = true;
                    Network.Node nf = new Network.Node(V, 0, 1, false, wgSp).fillMasses(m, T);
                    double U = nf.U;
                    double[] fast = packFluid(nf.fluid);

                    MixFluid.WATER_GAS_FAST = false;
                    MixFluid slowF = new MixFluid(wgSp, V, 1.0, false);
                    slowF.update(m, U);
                    double[] mix = packFluid(slowF);

                    StringBuilder sb = new StringBuilder("W wg_case").append(c).append("_T").append((int) T)
                        .append(' ').append(fast.length);
                    for (double v : fast) sb.append(' ').append(hex(v));
                    for (double v : mix) sb.append(' ').append(hex(v));
                    sb.append('\n');
                    out.append(sb);
                }
            } finally {
                MixFluid.WATER_GAS_FAST = prevFast;
            }

            // 4. AD (A suite): D.softplus ±37 cut (red-lights D.java:119-120!), D.lift 1-arg/2-arg, width projection nGrad ∈ {0, 2, 9}
            AdSpecAuditTest.emitAllVectors(out);
        }
    }

    private static double[] packFluid(NodeFluid f) {
        double[] dP = f.portPSlope(0.5);
        double[] dT = f.tSlope();
        double[] dr = f.draw(0.5);
        double[] res = new double[4 + dP.length + dT.length + dr.length];
        int k = 0;
        res[k++] = f.T();
        res[k++] = f.P();
        res[k++] = f.liquidMass(0);
        res[k++] = f.vapourMass(0);
        for (double v : dP) res[k++] = v;
        for (double v : dT) res[k++] = v;
        for (double v : dr) res[k++] = v;
        return res;
    }
}
