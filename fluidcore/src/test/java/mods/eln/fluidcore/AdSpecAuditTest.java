package mods.eln.fluidcore;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Spec-first (red -> green) Stage 3 AD audit tests corresponding to `FluidSpec/AD.lean` (board #102, todo #853):
 * - A4 (red on develop): `D.softplus` uses a ±30 cut (`~9.4e-14` jump at `t = ±30.5`) instead of ±37 (`< 0.5 ulp(1)`).
 * - A2 (width projection `nGrad ∈ {0, 2, 9}`): verifies `D` already obeys prefix projection (`evalR_prefix_proj` / `evalR_value_only`).
 * - A3 (`D.lift` 1-arg and 2-arg functoriality): verifies `D.lift` matches direct evaluation and Lean's `FluidSpec.AD.Impl`.
 */
@Tag("spec-vectors")
public class AdSpecAuditTest {

    private static String hex(double v) {
        return String.format("%016x", Double.doubleToRawLongBits(v));
    }

    static D thermoVLiq(D p) {
        return p.add(-101325.0).mul(-1.0 / 2.2e9).exp().mul(1.043e-3);
    }

    static D thermoUVap(D t, D pv) {
        return t.add(-293.15).mul(1860.0).sub(t.mul(461.5)).sub(t.mul(pv).mul(1e-6));
    }

    /** Emit all `A` suite vectors into the given appendable (used by `SpecVectorTapTest`). */
    static void emitAllVectors(Appendable out) throws IOException {
        // 1. D.softplus at t = ±30.5 (red on develop's ±30 cut!), t = 0.7, t = 40.0
        double[][] spCases = {
            {30.5, 1.0, 0.3, 1.0, 0.2, -0.5},
            {-30.5, 1.0, 0.3, 1.0, 0.2, -0.5},
            {0.7, 1.2, -0.4, 0.5, 0.1, 0.8},
            {40.0, 1.0, 0.5, 1.0, 0.2, -0.1}
        };
        String[] spNames = {"t_pos30p5", "t_neg30p5", "t_mid", "t_pos40"};
        for (int i = 0; i < spCases.length; i++) {
            double[] c = spCases[i];
            D x = new D(c[0], new double[]{c[1], c[2]});
            D w = new D(c[3], new double[]{c[4], c[5]});
            D r = D.softplus(x, w);
            out.append("A softplus ").append(spNames[i])
                .append(' ').append(hex(c[0])).append(' ').append(hex(c[1])).append(' ').append(hex(c[2]))
                .append(' ').append(hex(c[3])).append(' ').append(hex(c[4])).append(' ').append(hex(c[5]))
                .append(' ').append(hex(r.v)).append(' ').append(hex(r.g[0])).append(' ').append(hex(r.g[1]))
                .append('\n');
        }

        // 2. D.lift 1-arg (thermoVLiq) at n = 9 (7-species oil refinery width S + 2)
        int n = 9;
        double[] pg = {1.2e3, -4.5e5, 3.1e4, 0.0, -2.0e3, 8.7e3, 1.1e2, -5.0e1, 4.2e2};
        D p = new D(3.5e5, pg);
        D dir1 = thermoVLiq(p);
        D lift1 = D.lift(p, AdSpecAuditTest::thermoVLiq);
        StringBuilder sb1 = new StringBuilder("A lift1 vliq_n9 ").append(n).append(' ').append(hex(p.v));
        for (double v : pg) sb1.append(' ').append(hex(v));
        sb1.append(' ').append(hex(dir1.v));
        for (double v : dir1.g) sb1.append(' ').append(hex(v));
        sb1.append(' ').append(hex(lift1.v));
        for (double v : lift1.g) sb1.append(' ').append(hex(v));
        out.append(sb1.append('\n'));

        // 3. D.lift 2-arg (thermoUVap) at n = 9
        double[] tg = {1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0};
        double[] pvg = {8.2e2, -2.1e5, 1.5e4, 2.0e3, -3.0e2, 9.0e2, 4.0e1, 0.0, 1.2e2};
        D t9 = new D(420.0, tg);
        D pv9 = new D(1.8e5, pvg);
        D dir2 = thermoUVap(t9, pv9);
        D lift2 = D.lift(t9, pv9, AdSpecAuditTest::thermoUVap);
        StringBuilder sb2 = new StringBuilder("A lift2 uvap_n9 ").append(n).append(' ').append(hex(t9.v));
        for (double v : tg) sb2.append(' ').append(hex(v));
        sb2.append(' ').append(hex(pv9.v));
        for (double v : pvg) sb2.append(' ').append(hex(v));
        sb2.append(' ').append(hex(dir2.v));
        for (double v : dir2.g) sb2.append(' ').append(hex(v));
        sb2.append(' ').append(hex(lift2.v));
        for (double v : lift2.g) sb2.append(' ').append(hex(v));
        out.append(sb2.append('\n'));

        // 4. Width projection: nGrad = 9 -> k = 0 (scalar value-only) and k = 2 ((T, Vg) inner Newton)
        D fullExpr = thermoUVap(t9, pv9).add(thermoVLiq(p).mul(1e6));
        for (int k : new int[]{0, 2}) {
            double[] tgK = new double[k], pvgK = new double[k], pgK = new double[k];
            System.arraycopy(tg, 0, tgK, 0, k);
            System.arraycopy(pvg, 0, pvgK, 0, k);
            System.arraycopy(pg, 0, pgK, 0, k);
            D projExpr = thermoUVap(new D(t9.v, tgK), new D(pv9.v, pvgK))
                .add(thermoVLiq(new D(p.v, pgK)).mul(1e6));
            StringBuilder sbp = new StringBuilder("A proj n9_to_k").append(k)
                .append(' ').append(n).append(' ').append(k).append(' ').append(hex(fullExpr.v));
            for (double v : fullExpr.g) sbp.append(' ').append(hex(v));
            sbp.append(' ').append(hex(projExpr.v));
            for (double v : projExpr.g) sbp.append(' ').append(hex(v));
            out.append(sbp.append('\n'));
        }
    }

    /** A4 (RED on develop): D.softplus must cut at ±37 (not ±30) so value and sig slope have < 1e-15 jump at t = ±30.5. */
    @Test
    void a4_dSoftplusCutAt37Avoids30Jump() {
        double t = 30.5;
        D rPos = D.softplus(new D(t, new double[]{1.0, 0.0}), new D(1.0, new double[]{0.0, 1.0}));
        double exactSig = 1.0 / (1.0 + Math.exp(-t));
        // At t = 30.5: 1 - exactSig ≈ 5.67e-14; with ±30 cut Java returns sig = 1.0 exactly (error 5.67e-14 > 1e-15).
        assertEquals(exactSig, rPos.g[0], 1e-15,
            "A4: D.softplus cut at ±30 jumps sig(30.5) to 1.0 (off by ~5.7e-14); move cut to ±37");
    }

    /** A2 & A3: Width projection (nGrad = 0, 2, 9) and D.lift 1-arg / 2-arg match direct evaluation. */
    @Test
    void a2_a3_widthProjectionAndLiftFunctorialityHoldOnD() {
        int n = 9;
        double[] tg = {1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0};
        double[] pg = {1.2e3, -4.5e5, 3.1e4, 0.0, -2.0e3, 8.7e3, 1.1e2, -5.0e1, 4.2e2};
        D t9 = new D(420.0, tg), p9 = new D(3.5e5, pg);

        D dir1 = thermoVLiq(p9), lift1 = D.lift(p9, AdSpecAuditTest::thermoVLiq);
        assertEquals(dir1.v, lift1.v, 1e-15);
        for (int i = 0; i < n; i++) assertEquals(dir1.g[i], lift1.g[i], 1e-15 * Math.max(1, Math.abs(dir1.g[i])));

        D dir2 = thermoUVap(t9, p9), lift2 = D.lift(t9, p9, AdSpecAuditTest::thermoUVap);
        assertEquals(dir2.v, lift2.v, 1e-12);
        for (int i = 0; i < n; i++) assertEquals(dir2.g[i], lift2.g[i], 1e-12 * Math.max(1, Math.abs(dir2.g[i])));

        // nGrad = 0 scalar projection
        D val0 = thermoUVap(new D(t9.v, new double[0]), new D(p9.v, new double[0]));
        assertEquals(dir2.v, val0.v, 1e-12);

        // nGrad = 2 (T, Vg) prefix projection
        D val2 = thermoUVap(new D(t9.v, new double[]{tg[0], tg[1]}), new D(p9.v, new double[]{pg[0], pg[1]}));
        assertEquals(dir2.v, val2.v, 1e-12);
        assertEquals(dir2.g[0], val2.g[0], 1e-12 * Math.max(1, Math.abs(dir2.g[0])));
        assertEquals(dir2.g[1], val2.g[1], 1e-12 * Math.max(1, Math.abs(dir2.g[1])));
    }
}
