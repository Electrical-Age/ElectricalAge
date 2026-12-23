package mods.eln.sim.mna;

import mods.eln.fluidcore.Sparse;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.mna.component.ResistorSwitch;
import mods.eln.sim.mna.component.VoltageSource;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.mna.state.VoltageState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sparse solver (SparseFactors) gives what the dense one before it gave (DenseInverse, kept here as the reference):
 * twins of a random circuit of every kind of component, changed alike and stepped on either, over the resistances the
 * mod uses (1 milliohm to 1 Gohm, open switches at 1e9 and 1e12 ohm).
 * <p>
 * The tolerance is what double precision allows, not a number that happens to pass. A backward stable solve of A x = b
 * is exact for a matrix within a small multiple of u |A| of A (u = 2^-53), so two of them differ in x_i by at most
 * K u |row i of A^-1| |A| |x|, K a small number that grows with the elimination. 15 was the most seen (1500 circuits x 25
 * steps); K is 100. That alone would allow much on the worst conditioned circuits, so where a state differs by more
 * than CLOSE of the largest, or a Thevenin voltage by more than CLOSE of itself, the answer in 60 digits decides: the
 * sparse one must be within CAP of that, whatever the dense one was, and over all such cases the nearer more often than
 * not. CAP is what the worst conditioned circuits cost either solver. In circuit 550 (condition number 2e15) a 10 milliohm
 * stub hangs behind an open 1e12 ohm switch, held at the line's voltage by nothing else: 183.97 V exactly and on the dense
 * solver, 183.03 V on the sparse one, 1.2e-5 of the largest state; the dense one is as far off with the states numbered
 * backwards, and by up to 0.3 % on other such nodes.
 */
public class SolverEquivalenceTest {
    static final double K = 100, CLOSE = 1e-6, CAP = 1e-4, U = Math.ulp(1.0) / 2;
    static final Function<Sparse, Factors> DENSE = DenseInverse::of, SPARSE = SparseFactors::of;
    static final double[][] RANGES = {{0.1, 1e4}, {0.01, 1e5}, {1e-3, 1e9}};

    @AfterEach
    void sparse() {
        SubSystem.factoring = SPARSE;
    }

    static <T> T on(Function<Sparse, Factors> solver, Supplier<T> what) {
        SubSystem.factoring = solver;
        try {
            return what.get();
        } finally {
            SubSystem.factoring = SPARSE;
        }
    }

    static void step(RandomCircuit dense, RandomCircuit sparse) {
        on(DENSE, () -> {
            dense.root.step();
            return null;
        });
        sparse.root.step();
    }

    /** The matrix as it is now: as built, with the low-rank changes. */
    static double[][] present(SubSystem s) {
        double[][] a = s.A.dense();
        for (int j = 0; j < s.rank; j++) {
            int p = s.cols[j].a, q = s.cols[j].b;
            double g = s.dg[j];
            if (p >= 0) a[p][p] += g;
            if (q >= 0) a[q][q] += g;
            if (p >= 0 && q >= 0) {
                a[p][q] -= g;
                a[q][p] -= g;
            }
        }
        return a;
    }

    static double norm(double[][] a) {
        double most = 0;
        for (double[] row : a) most = Math.max(most, Arrays.stream(row).map(Math::abs).sum());
        return most;
    }

    /** What the comparisons came to, for the assertions at the end and the log. */
    private double worstK, worstReadK, worstOfLargest;
    private int compared, reads, ports, rank, diodes, diodesApart;
    /** Volts on nodes: the most two differ by, over the largest in the circuit; and over itself, of nodes over 1 V. */
    private double worstNode, worstNodeOfItself, worstPastDiode;
    /** By the 60-digit answer: how often each was the nearer, and the worst error of each, of the states and of Uth. */
    private int denseNearer, sparseNearer;
    private final double[] denseError = new double[2], sparseError = new double[2];

    /** The two answers differ: the sparse one is right. what: 0 a state, 1 a Uth. */
    private void judge(int what, double exact, double dense, double sparse, double size, String ctx) {
        double d = Math.abs(dense - exact) / size, s = Math.abs(sparse - exact) / size;
        if (d < s) denseNearer++;
        else sparseNearer++;
        denseError[what] = Math.max(denseError[what], d);
        sparseError[what] = Math.max(sparseError[what], s);
        assertTrue(s <= CAP, ctx + ": " + exact + " exactly, " + dense + " dense, " + sparse + " sparse");
    }

    /**
     * Each step from the same states (the sparse twin takes the dense one's after each), so every comparison is of one
     * solve and nothing adds up: the states, and the inverse's reads getTh and drivingPointOhms are made of (an entry of
     * the diagonal, a source's current) before the step, with the changes pending. Same singular verdict, and every
     * matrix exactly symmetric.
     */
    @Test
    void everyStepMatchesTheDenseSolver() {
        int steps = 0;
        for (int seed = 0; seed < 900; seed++) {
            int n = seed % 50 == 0 ? 100 : 2 + seed * 7 % 40;
            double[] range = RANGES[seed % 3];
            RandomCircuit a = new RandomCircuit(seed * 31L, n, range[0], range[1], true);
            RandomCircuit b = new RandomCircuit(seed * 31L, n, range[0], range[1], true);
            for (int t = 0; t < 20; t++, steps++) {
                String ctx = "circuit " + seed + " step " + t;
                if (t > 0) {
                    for (int k = 0; k <= t % 3; k++) {
                        String what = on(DENSE, a::change);
                        assertEquals(what, b.change());
                        ctx += ", " + what;
                    }
                    compareReads(a, b, ctx);
                }
                step(a, b);
                compareStates(a, b, ctx);
            }
        }
        System.out.printf("%d steps, %d states, %d reads (%d on a low-rank update): worst K %.1f, of a read %.1f; worst share of the largest state %.1e; "
            + "steps with a diode at zero current on in one, off in the other: %d%n", steps, compared, reads, rank, worstK, worstReadK, worstOfLargest, diodes);
        System.out.printf("apart by more than %.0e: the dense one nearer the exact answer in %d, the sparse one in %d; worst error of a state %.1e dense, %.1e sparse, of a Uth %.1e dense, %.1e sparse%n",
            CLOSE, denseNearer, sparseNearer, denseError[0], sparseError[0], denseError[1], sparseError[1]);
        System.out.printf("node voltages: worst difference %.1e of the circuit's largest, %.1e of itself (nodes over 1 V); %d ports read by getTh(a, b); "
            + "past a diode at zero current: worst %.1e of the largest, over %.0e in %d steps%n", worstNode, worstNodeOfItself, ports, worstPastDiode, CAP, diodesApart);
        assertTrue(ports > 1000, "ports compared: " + ports);
        assertTrue(diodesApart < diodes / 50, "past a diode at zero current, " + diodesApart + " of " + diodes + " steps apart");
        assertTrue(sparseNearer > denseNearer, "nearer the exact answer: the sparse one in " + sparseNearer + ", the dense one in " + denseNearer);
        assertTrue(rank > 1000, "low-rank updates were read: " + rank);
        assertTrue(diodes < steps / 10, "few steps left out: " + diodes);
    }

    private void compareReads(RandomCircuit a, RandomCircuit b, String ctx) {
        for (int k = 0; k < a.grounded.size(); k++) {
            VoltageSource va = a.grounded.get(k), vb = b.grounded.get(k);
            SubSystem x = va.getSubSystem(), y = vb.getSubSystem();
            SubSystem.Th ta = on(DENSE, () -> x.getTh(va.aPin, va)), tb = y.getTh(vb.aPin, vb);
            assertEquals(x.singularMatrix, y.singularMatrix, ctx + ": singular");
            double[][] m = present(x);
            int i = va.getCurrentState().getId(), n = x.stateCount;
            double row = 0, largest = 0;
            for (int j = 0; j < n; j++) {
                row += Math.abs(x.inverseAt(i, j));
                largest = Math.max(largest, Math.abs(x.inverseAt(j, i)));
            }
            double scale = U * row * norm(m);
            double g = x.inverseAt(i, i), k1 = Math.abs(g - y.inverseAt(i, i)) / (scale * largest);
            worstReadK = Math.max(worstReadK, k1);
            assertTrue(k1 <= K, ctx + ": the inverse's diagonal at source " + k + ": " + g + " and " + y.inverseAt(i, i) + ", K " + k1);
            // where something is connected (well above the cutoffs and the rounding): getTh's answer itself
            if (-g > 1e-9 * x.stiffest && scale * largest * K < 1e-8 * -g) {
                assertEquals(ta.R, tb.R, 1e-7 * ta.R, ctx + ": Rth of source " + k);
                double size = Math.max(1, Math.abs(ta.U));
                if (Math.abs(ta.U - tb.U) > CLOSE * size) {
                    judge(1, va.getU() - exactSolve(m, x.Idata)[i] / exactInverse(m)[i][i], ta.U, tb.U, size, ctx + ": Uth of source " + k);
                }
            }
            reads++;
            if (y.rank > 0) rank++;
            if (k + 1 < a.grounded.size()) comparePort(va, a.grounded.get(k + 1), vb, b.grounded.get(k + 1), m, scale, ctx + ": port " + k);
        }
    }

    /** getTh(a, b) of two sources, where what it reads is well above its cutoffs and the rounding (scale as in compareReads). */
    private void comparePort(VoltageSource va, VoltageSource wa, VoltageSource vb, VoltageSource wb, double[][] m, double scale, String ctx) {
        SubSystem x = va.getSubSystem();
        if (wa.getSubSystem() != x) return;
        SubSystem.Th[] ta = on(DENSE, () -> SubSystem.getTh(va, wa)), tb = SubSystem.getTh(vb, wb);
        int i = va.getCurrentState().getId(), j = wa.getCurrentState().getId();
        double g = x.inverseAt(i, j), ga = -x.inverseAt(i, i) - g, gb = -x.inverseAt(j, j) - g, ground = ga + gb, through = g + ga * gb / ground;
        double floor = Math.max(1e-6 * x.stiffest, 1e6 * scale * Math.max(Math.abs(g), Math.max(Math.abs(ga), Math.abs(gb))));
        if (!(ground > floor && through > floor)) return;
        ports++;
        for (int k = 0; k < 2; k++) {
            double r = Math.abs(ta[0].R) + Math.abs(ta[1].R);
            assertEquals(ta[k].R, tb[k].R, CLOSE * r, ctx + ": R" + k);
            double size = 1 + Math.abs(ta[0].U) + Math.abs(ta[1].U) + Math.abs(va.getU()) + Math.abs(wa.getU());
            if (Math.abs(ta[k].U - tb[k].U) > CLOSE * size) judge(1, exactPort(m, x.Idata, i, j, va.getU(), wa.getU())[k], ta[k].U, tb[k].U, size, ctx + ": U" + k);
        }
    }

    /** The two U of getTh(a, b), from the exact inverse and currents (a path to ground, a conductance through). */
    private static double[] exactPort(double[][] m, double[] side, int i, int j, double ua, double ub) {
        double[][] inverse = exactInverse(m);
        double[] x = exactSolve(m, side);
        double g = inverse[i][j], ga = -inverse[i][i] - g, gb = -inverse[j][j] - g, ground = ga + gb, share = gb / ground;
        double common = (x[i] + x[j]) / ground, open = (share * x[i] - (1 - share) * x[j]) / (g + ga * share);
        return new double[]{ua + common + share * open, ub + common - (1 - share) * open};
    }

    private void compareStates(RandomCircuit a, RandomCircuit b, String ctx) {
        // a diode carrying nothing is on or off by the sign of a rounding error: left out, and set alike
        double largest = 0, nearest = Double.POSITIVE_INFINITY;
        for (State s : a.nodes) largest = Math.max(largest, Math.abs(s.state));
        for (int k = 0; k < a.switches.size(); k++) {
            ResistorSwitch x = a.switches.get(k), y = b.switches.get(k);
            if (x.getState() == y.getState()) continue;
            nearest = Math.min(nearest, Math.abs((x.getState() ? x : y).getU()));
            y.setState(x.getState());
        }
        boolean alike = nearest == Double.POSITIVE_INFINITY;
        if (!alike) {
            diodes++;
            assertTrue(nearest <= Math.max(1e-12, 1e-10 * largest), ctx + ": a diode is on in one and off in the other at " + nearest + " V");
            // (only a node held by nothing but the leakage of open switches can tell the two apart)
            double apart = 0;
            for (int i = 0; i < a.nodes.length; i++) apart = Math.max(apart, Math.abs(a.nodes[i].state - b.nodes[i].state));
            if (largest > 1e-6) {
                worstPastDiode = Math.max(worstPastDiode, apart / largest);
                if (apart > CAP * largest) diodesApart++;
                assertTrue(apart <= 0.05 * largest, ctx + ": past a diode at zero current, " + apart + " V of " + largest);
            }
        }
        assertEquals(a.root.systems.size(), b.root.systems.size());
        for (int q = 0; q < a.root.systems.size(); q++) {
            SubSystem x = a.root.systems.get(q), y = b.root.systems.get(q);
            assertEquals(x.singularMatrix, y.singularMatrix, ctx + ": singular");
            int n = x.stateCount;
            if (alike && !x.singularMatrix) {
                double[][] m = present(x);
                double size = 0, scale = U * norm(m);
                double[][] other = present(y);
                for (int i = 0; i < n; i++)
                    for (int j = 0; j < n; j++) {
                        // (one may carry as a low-rank change what the other built in, since a diode was set alike)
                        assertEquals(m[i][j], other[i][j], 8 * (scale + U * (x.stiffest + y.stiffest)), ctx + ": the same matrix");
                        assertEquals(m[i][j], m[j][i], 0.0, ctx + ": symmetric");
                    }
                for (State s : x.states) size = Math.max(size, Math.abs(s.state));
                double[] exact = null;
                for (int i = 0; i < n && size > 0; i++) {
                    double row = 0;
                    for (int j = 0; j < n; j++) row += Math.abs(x.inverseAt(i, j));
                    double u = x.states.get(i).state, v = y.states.get(i).state, d = Math.abs(u - v), k = d / (scale * row * size);
                    worstK = Math.max(worstK, k);
                    worstOfLargest = Math.max(worstOfLargest, d / size);
                    compared++;
                    if (x.states.get(i) instanceof VoltageState) {
                        worstNode = Math.max(worstNode, d / Math.max(largest, 1e-6));
                        if (Math.abs(u) > 1) worstNodeOfItself = Math.max(worstNodeOfItself, d / Math.abs(u));
                    }
                    String at = ctx + ": state " + i + " of " + n;
                    assertTrue(k <= K, at + ": " + u + " dense, " + v + " sparse, K " + k);
                    if (d <= CLOSE * size) continue;
                    if (exact == null) exact = exactSolve(m, x.Idata);
                    judge(0, exact[i], u, v, size, at);
                }
            }
            for (int i = 0; i < n; i++) y.states.get(i).state = x.states.get(i).state;
        }
    }

    /** Left alone for 200 steps, each on its own states: what a player's circuit does. */
    @Test
    void twinsLeftAloneStayTogether() {
        double worst = 0;
        int apart = 0;
        long[] rebuilds = new long[2];
        for (int seed = 0; seed < 150; seed++) {
            double[] range = RANGES[seed % 2];
            RandomCircuit a = new RandomCircuit(seed * 77L, 2 + seed % 30, range[0], range[1], true);
            RandomCircuit b = new RandomCircuit(seed * 77L, 2 + seed % 30, range[0], range[1], true);
            twin:
            for (int t = 0; t < 200; t++) {
                if (t % 10 == 9) assertEquals(on(DENSE, a::change), b.change());
                step(a, b);
                // (a diode at zero current: they may part from there)
                for (int k = 0; k < a.switches.size(); k++)
                    if (a.switches.get(k).getState() != b.switches.get(k).getState()) {
                        apart++;
                        break twin;
                    }
                double size = 1;
                for (State s : a.nodes) size = Math.max(size, Math.abs(s.state));
                for (int i = 0; i < a.nodes.length; i++) {
                    double d = Math.abs(a.nodes[i].state - b.nodes[i].state) / size;
                    worst = Math.max(worst, d);
                    assertTrue(d <= CAP, "circuit " + seed + " step " + t + " node " + i + ": " + a.nodes[i].state + " dense, " + b.nodes[i].state + " sparse");
                }
            }
        }
        System.out.printf("left alone: worst share of the largest voltage %.1e; stopped at a diode at zero current: %d of 150%n", worst, apart);
        // run on past that, the diodes switching as they will: as many rebuilds
        for (int seed = 0; seed < 150; seed++) {
            RandomCircuit a = new RandomCircuit(seed * 77L, 2 + seed % 30, 0.1, 1e4, true), b = new RandomCircuit(seed * 77L, 2 + seed % 30, 0.1, 1e4, true);
            for (int t = 0; t < 200; t++) {
                if (t % 10 == 9) {
                    on(DENSE, a::change);
                    b.change();
                }
                step(a, b);
            }
            for (SubSystem s : a.root.systems) rebuilds[0] += s.rebuildCount;
            for (SubSystem s : b.root.systems) rebuilds[1] += s.rebuildCount;
        }
        System.out.printf("rebuilds in 150 x 200 steps, diodes and all: dense %d, sparse %d%n", rebuilds[0], rebuilds[1]);
        assertTrue(rebuilds[1] < 1.1 * rebuilds[0], "rebuilds: " + rebuilds[1] + ", with the dense solver " + rebuilds[0]);
        assertTrue(apart < 75, "most ran to the end: " + apart + " stopped");
    }

    /** Against 60 digits: the solve and the transposed solve, the matrices of random circuits and matrices without symmetry. */
    @Test
    void theFactorsSolveAsTheExactAnswer() {
        double worst = 0;
        for (int seed = 0; seed < 300; seed++) {
            Sparse m;
            Random rnd = new Random(seed);
            if (seed % 3 == 0) {
                int n = 1 + rnd.nextInt(20);
                m = new Sparse(n);
                for (int i = 0; i < n; i++) {
                    m.add(i, (i + seed) % n, rnd.nextGaussian() * 10);
                    for (int k = rnd.nextInt(4); k > 0; k--) m.add(i, rnd.nextInt(n), rnd.nextGaussian());
                }
            } else {
                double[] range = RANGES[seed % 2];
                RandomCircuit c = new RandomCircuit(seed, 2 + seed % 15, range[0], range[1], true);
                c.root.step();
                m = c.root.systems.get(0).A;
            }
            double[][] exact = exactInverse(m.dense());
            SparseFactors f = SparseFactors.of(m);
            assertEquals(exact == null, f == null, "seed " + seed + ": singular");
            if (f == null) continue;
            int n = m.size();
            double a = norm(m.dense()), inv = Math.max(norm(exact), norm(transposed(exact)));
            a = Math.max(a, norm(transposed(m.dense())));
            double[] x = new double[n];
            for (int p = 0; p < n; p++) {
                double[] e = new double[n];
                e[p] = 1;
                for (boolean row : new boolean[]{false, true}) {
                    if (row) f.solveTransposed(e, x);
                    else f.solve(e, x);
                    double size = 0;
                    for (int i = 0; i < n; i++) size = Math.max(size, Math.abs(row ? exact[p][i] : exact[i][p]));
                    for (int i = 0; i < n; i++) {
                        double k = Math.abs(x[i] - (row ? exact[p][i] : exact[i][p])) / (U * a * inv * size);
                        worst = Math.max(worst, k);
                        assertTrue(k <= K, "seed " + seed + (row ? " row " : " column ") + p + " at " + i + ": K " + k);
                    }
                }
            }
        }
        System.out.printf("against the exact inverse: worst K %.2f%n", worst);
    }

    static double[][] transposed(double[][] a) {
        double[][] t = new double[a.length][a.length];
        for (int i = 0; i < a.length; i++) for (int j = 0; j < a.length; j++) t[j][i] = a[i][j];
        return t;
    }

    /** The inverse, by exactSolve; null if singular. */
    static double[][] exactInverse(double[][] a) {
        int n = a.length;
        double[][] one = new double[n][n];
        for (int i = 0; i < n; i++) one[i][i] = 1;
        return exactSolve(a, one);
    }

    /** x of a x = b, a column of x per column of b: Gauss-Jordan in 60 digits, rounded to doubles at the end; null if singular. */
    static double[][] exactSolve(double[][] a, double[][] b) {
        int n = a.length, w = n + (n == 0 ? 0 : b[0].length);
        MathContext mc = new MathContext(60);
        BigDecimal[][] m = new BigDecimal[n][w];
        for (int i = 0; i < n; i++) for (int j = 0; j < w; j++) m[i][j] = new BigDecimal(j < n ? a[i][j] : b[i][j - n]);
        for (int c = 0; c < n; c++) {
            int p = c;
            for (int r = c; r < n; r++) if (m[r][c].abs().compareTo(m[p][c].abs()) > 0) p = r;
            BigDecimal[] t = m[c];
            m[c] = m[p];
            m[p] = t;
            BigDecimal pivot = m[c][c];
            if (pivot.abs().doubleValue() < 1e-40) return null;
            for (int j = c; j < w; j++) m[c][j] = m[c][j].divide(pivot, mc);
            for (int r = 0; r < n; r++) {
                if (r == c || m[r][c].signum() == 0) continue;
                BigDecimal f = m[r][c];
                for (int j = c; j < w; j++) if (m[c][j].signum() != 0) m[r][j] = m[r][j].subtract(f.multiply(m[c][j], mc), mc);
            }
        }
        double[][] out = new double[n][w - n];
        for (int i = 0; i < n; i++) for (int j = n; j < w; j++) out[i][j - n] = m[i][j].doubleValue();
        return out;
    }

    private static double[] exactSolve(double[][] a, double[] b) {
        double[][] column = new double[b.length][1];
        for (int i = 0; i < b.length; i++) column[i][0] = b[i];
        double[][] x = exactSolve(a, column);
        double[] out = new double[b.length];
        for (int i = 0; i < b.length; i++) out[i] = x[i][0];
        return out;
    }

    /** What has no answer is singular to both: nothing at a node, sources in a loop, a resistor of 0 ohm (infinite), a NaN. */
    @Test
    void singularAndNonFiniteMatricesAreRefused() {
        double[][][] singular = {
            {{0}}, {{1, 0}, {0, 0}},
            {{1, -1}, {-1, 1}},
            {{1, 1, 1}, {1, 0, 0}, {1, 0, 0}},
            {{Double.POSITIVE_INFINITY, 0}, {0, 1}}, {{1, Double.NEGATIVE_INFINITY}, {Double.NEGATIVE_INFINITY, 1}},
            {{Double.NaN, 0}, {0, 1}}, {{1, 0}, {0, Double.NaN}},
        };
        for (double[][] a : singular) {
            Sparse m = new Sparse(a.length);
            for (int i = 0; i < a.length; i++) for (int j = 0; j < a.length; j++) if (a[i][j] != 0) m.add(i, j, a[i][j]);
            assertNull(SparseFactors.of(m), Arrays.deepToString(a));
            assertNull(DenseInverse.of(m), Arrays.deepToString(a) + " to the dense solver");
        }
        assertNotNull(SparseFactors.of(new Sparse(0)));
        // in a circuit: a resistor set to 0 zeroes it, and it comes back
        for (var solver : List.of(DENSE, SPARSE)) {
            on(solver, () -> {
                RootSystem root = new RootSystem(0.05, 1);
                State a = new VoltageState(), b = new VoltageState();
                root.addState(a);
                root.addState(b);
                root.addComponent(new VoltageSource("v", a, null).setU(10));
                Resistor r = new Resistor(a, b).setR(5);
                root.addComponent(r);
                root.addComponent(new Resistor(b, null).setR(5));
                root.step();
                assertEquals(5, b.state, 1e-12);
                r.setR(0);
                root.step();
                assertEquals(0, a.state);
                assertEquals(0, b.state);
                r.setR(5);
                root.step();
                assertEquals(5, b.state, 1e-12);
                return null;
            });
        }
    }

    /**
     * No path to ground: the matrix is singular, and rounding decides whether either solver notices, as it did before
     * (numbering the states backwards changed the dense solver's verdict on three times as many steps as the sparse solver
     * differs from it on). Noticed, every state is 0 and what the capacitors held is gone; not noticed, the voltages across
     * the parts are right and the whole circuit floats at some voltage. As in the game no source is in it (a battery has
     * 1 Gohm to ground), but charged capacitors. Everything stays finite, and where both solve, the voltages across
     * parts agree.
     */
    @Test
    void circuitsWithNoPathToGround() {
        int same = 0, onlyDense = 0, onlySparse = 0, denseHigh = 0, sparseHigh = 0, circuits = 0;
        double worst = 0;
        for (int seed = 0; seed < 600; seed++) {
            double[] range = RANGES[seed % 2];
            RandomCircuit a = new RandomCircuit(seed * 31L + 5, 2 + seed * 7 % 20, range[0], range[1], false);
            RandomCircuit b = new RandomCircuit(seed * 31L + 5, 2 + seed * 7 % 20, range[0], range[1], false);
            for (RandomCircuit c : List.of(a, b)) {
                Random charge = new Random(seed);
                c.floating.forEach(c.root::removeComponent);
                c.currents.forEach(c.root::removeComponent);
                c.switches.forEach(s -> s.setDiode(false));
                for (State s : c.nodes) s.state = charge.nextGaussian() * 100;
            }
            if (a.capacitors.isEmpty()) continue;
            circuits++;
            for (int t = 0; t < 10; t++) {
                step(a, b);
                for (State s : b.nodes) assertTrue(Double.isFinite(s.state), "circuit " + seed);
                assertEquals(a.root.systems.size(), b.root.systems.size());
                for (int q = 0; q < a.root.systems.size(); q++) {
                    SubSystem x = a.root.systems.get(q), y = b.root.systems.get(q);
                    if (y.singularMatrix) for (State s : y.states) assertEquals(0, s.state);
                    double[] across = {0, 0}, high = {0, 0};
                    for (int k = 0; k < 2; k++) {
                        SubSystem s = k == 0 ? x : y;
                        for (var p : s.component) {
                            State[] pins = p.getConnectedStates();
                            across[k] = Math.max(across[k], Math.abs(pins[0].state - pins[1].state));
                        }
                        for (State v : s.states) if (v instanceof VoltageState) high[k] = Math.max(high[k], Math.abs(v.state));
                    }
                    if (across[0] > 1e-3 && high[0] > 10 * across[0]) denseHigh++;
                    if (across[1] > 1e-3 && high[1] > 10 * across[1]) sparseHigh++;
                    if (x.singularMatrix == y.singularMatrix) same++;
                    else if (across[0] + across[1] > 1e-3) {
                        if (y.singularMatrix) onlyDense++;
                        else onlySparse++;
                    } else same++;   // (nothing charged: 0 V either way)
                    if (!x.singularMatrix && !y.singularMatrix && high[0] < 1e3 * across[0] && high[1] < 1e3 * across[0])
                        for (int k = 0; k < x.component.size(); k++) {
                            State[] p = x.component.get(k).getConnectedStates(), r = y.component.get(k).getConnectedStates();
                            double d = Math.abs((p[0].state - p[1].state) - (r[0].state - r[1].state));
                            worst = Math.max(worst, d / across[0]);
                            assertTrue(d <= CAP * across[0] + 1e-9, "circuit " + seed + " step " + t + ": part " + k + ": " + d + " of " + across[0] + " V");
                        }
                    // (the next step from the same charge, whoever kept it)
                    State[] from = (x.singularMatrix ? y : x).states.toArray(new State[0]), to = (x.singularMatrix ? x : y).states.toArray(new State[0]);
                    for (int i = 0; i < from.length; i++) to[i].state = from[i].state;
                }
            }
        }
        System.out.printf("no path to ground, charged: %d circuits x 10 steps, the same in %d, voltages from the dense one only %d, from the sparse one only %d; "
            + "worst difference across a part %.1e of the largest; floating at over 10 times what is across any part: dense %d, sparse %d%n", circuits, same, onlyDense, onlySparse, worst, denseHigh, sparseHigh);
        assertTrue(onlyDense + onlySparse < same / 10, "differ in " + (onlyDense + onlySparse) + ", alike in " + same);
    }
}
