package mods.eln.sim.mna;

import mods.eln.fluidcore.Sparse;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.mna.component.ResistorSwitch;
import mods.eln.sim.mna.component.VoltageSource;
import mods.eln.sim.mna.misc.ISubSystemProcessI;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.mna.state.VoltageState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.DoubleSupplier;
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
 * than CLOSE of the largest of its kind (volts of node voltages, amps of currents), or a Thevenin voltage by more than
 * CLOSE of itself, the answer in 60 digits decides: the sparse one must be within CAP of that, whatever the dense one
 * was, and over all such cases the nearer more often than not.
 * <p>
 * Over CAP, a node's voltage may be off by what rounding each entry of the matrix and the right-hand side once can do to
 * the exact answer (roundingOf), no more: the entries are rounded as they are summed, so nothing finer is known of the
 * circuit. Only circuit 550 (condition number 2e15) needs it: three nodes joined by 10 milliohm hang behind an open 1e12
 * ohm switch, held at the line's voltage by nothing else. The sparse one has them 1.8e-4 to 3.2e-4 of the largest voltage
 * off (0.94 V of 183.97), and that is systematic: the same 1.8e-4 at step 0 however the states are numbered. The dense one
 * is at 1e-10 as numbered here, which is luck: in 2 of 3 random numberings it is over CAP too. Against the real circuit,
 * its stamps summed exactly, step 0 has the sparse one 1.7e-4 off and the dense one 3.6e-4.
 */
public class SolverEquivalenceTest {
    static final double K = 100, CLOSE = 1e-6, CAP = 1e-4, U = Math.ulp(1.0) / 2;
    /** Node voltages allowed over CAP for the matrix's rounding: the seeded circuits have 18 (all circuit 550's), and 6 to spare. */
    static final int ROUNDED = 24;
    /** The same for voltages across parts of circuits with no path to ground: they have 10 (all circuit 556's), and 4 to spare. */
    static final int UNGROUNDED_ROUNDED = 14;
    static final Function<Sparse, Factors> DENSE = DenseInverse::of, SPARSE = SparseFactors::of;
    static final double[][] RANGES = RandomCircuit.RANGES;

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
    private double worstK, worstReadK;
    private int compared, reads, ports, rank, diodes, decisions, open;
    /** Volts on nodes: the most two differ by, over the largest in the circuit; and over itself, of nodes over 1 V. */
    private double worstNode, worstNodeOfItself;
    private static final int NODE = 0, CURRENT = 1, UTH = 2;
    /** By the 60-digit answer, of node voltages, currents and Uth: how often each was the nearer, and the worst error of each. */
    private final int[] denseNearer = new int[3], sparseNearer = new int[3];
    private final double[] denseError = new double[3], sparseError = new double[3];

    /** Node voltages from the real circuit's exact answer (its stamps summed exactly), where the two solvers differ. */
    private int denseNearerCircuit, sparseNearerCircuit;
    private double denseFromCircuit, sparseFromCircuit;
    /** Answers off by more than CAP and than what the matrix's rounding can do; and those within that, over CAP. */
    private final List<String> sparseMissed = new ArrayList<>();
    private int denseOverCap, rounded;
    private double worstRounded, worstOfBound;

    /** The two answers differ: the sparse one is right, to CAP of size (the largest of its kind in the circuit) or to bound (absolute). */
    private void judge(int what, double exact, double dense, double sparse, double size, DoubleSupplier bound, String ctx) {
        double d = Math.abs(dense - exact) / size, s = Math.abs(sparse - exact) / size;
        if (d < s) denseNearer[what]++;
        else sparseNearer[what]++;
        denseError[what] = Math.max(denseError[what], d);
        sparseError[what] = Math.max(sparseError[what], s);
        if (d > CAP) denseOverCap++;
        if (s <= CAP) return;
        double allowed = bound.getAsDouble() / size;
        if (s <= allowed) {
            rounded++;
            worstRounded = Math.max(worstRounded, s);
            worstOfBound = Math.max(worstOfBound, s / allowed);
        } else sparseMissed.add(ctx + ": " + exact + " exactly, " + dense + " dense, " + sparse + " sparse, off by " + s + " (dense " + d + "), allowed " + Math.max(CAP, allowed));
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
            start = null;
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
                alikeDiodes(a, b, ctx);
                compareStates(a, b, ctx);
            }
        }
        System.out.printf("%d steps, %d states, %d reads (%d on a low-rank update), %d ports: worst K %.1f, of a read %.1f; steps with a diode at zero current on in one, off in the other: %d%n",
            steps, compared, reads, rank, ports, worstK, worstReadK, diodes);
        String[] kinds = {"node voltages", "currents", "Uth"};
        for (int k = 0; k < 3; k++)
            System.out.printf("%s apart by more than %.0e: the dense one nearer the exact answer in %d, the sparse one in %d; worst error %.1e dense, %.1e sparse%n",
                kinds[k], CLOSE, denseNearer[k], sparseNearer[k], denseError[k], sparseError[k]);
        System.out.printf("node voltages: worst difference %.1e of the circuit's largest, %.1e of itself (nodes over 1 V)%n", worstNode, worstNodeOfItself);
        System.out.printf("getTh's cutoffs: %d decisions, %d of them nothing connected, all alike%n", decisions, open);
        System.out.printf("off by more than %.0e of the exact answer: dense %d, sparse %d, of them within what the matrix's rounding can do %d: worst %.1e, at most %.2f of that%n",
            CAP, denseOverCap, rounded + sparseMissed.size(), rounded, worstRounded, worstOfBound);
        System.out.printf("those node voltages against the real circuit's exact answer: the dense one nearer in %d, the sparse one in %d; worst error %.1e dense, %.1e sparse%n",
            denseNearerCircuit, sparseNearerCircuit, denseFromCircuit, sparseFromCircuit);
        int nearer = Arrays.stream(sparseNearer).sum(), not = Arrays.stream(denseNearer).sum();
        assertTrue(nearer >= not, "nearer the exact answer: the sparse one in " + nearer + ", the dense one in " + not);
        assertTrue(ports > 1000, "ports compared: " + ports);
        assertTrue(rank > 1000, "low-rank updates were read: " + rank);
        assertTrue(diodes < steps / 10, "few steps with a diode at zero current: " + diodes);
        assertEquals(List.of(), sparseMissed, "off by more than " + CAP + " of the exact answer and by more than its rounding (the dense one is over the first " + denseOverCap + " times)");
        assertTrue(rounded <= ROUNDED, "node voltages over " + CAP + " off, passed for the matrix's rounding: " + rounded);
    }

    /** The states b's step started from, by SubSystem (null: all 0, the first step). */
    private double[][] start;

    /**
     * A diode carrying nothing ends on or off by the sign of a rounding error. Where the two differ, the sparse step is
     * taken again with those diodes held as the dense one left them, and so on for any that differ then. Every one that
     * differs must be at zero itself: one on or off at more than that is an error, whatever the others do.
     */
    private void alikeDiodes(RandomCircuit a, RandomCircuit b, String ctx) {
        double largest = 0;
        for (State s : a.nodes) largest = Math.max(largest, Math.abs(s.state));
        double zero = Math.max(1e-12, 1e-10 * largest);
        List<ResistorSwitch> held = new ArrayList<>();
        for (int round = 0; ; round++) {
            boolean differ = false;
            for (int k = 0; k < a.switches.size(); k++) {
                ResistorSwitch x = a.switches.get(k), y = b.switches.get(k);
                if (x.getState() == y.getState()) continue;
                differ = true;
                double u = Math.abs((x.getState() ? x : y).getU());
                assertTrue(u <= zero, ctx + ": diode " + k + " is on in one and off in the other at " + u + " V, of " + largest + " (round " + round + ")");
                y.setDiode(false);
                y.setState(x.getState());
                held.add(y);
            }
            if (!differ) break;
            if (round == 0) diodes++;
            for (int q = 0; q < b.root.systems.size(); q++) {
                SubSystem y = b.root.systems.get(q);
                for (int i = 0; i < y.states.size(); i++) y.states.get(i).state = start == null ? 0 : start[q][i];
            }
            b.root.step();
        }
        this.held = held;
    }

    private List<ResistorSwitch> held;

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
                    judge(UTH, va.getU() - exactSolve(m, x.Idata)[i] / exactInverse(m)[i][i], ta.U, tb.U, size, () -> 0, ctx + ": Uth of source " + k);
                }
            }
            reads++;
            if (y.rank > 0) rank++;
            if (k + 1 < a.grounded.size()) comparePort(va, a.grounded.get(k + 1), vb, b.grounded.get(k + 1), m, scale, ctx + ": port " + k);
        }
    }

    /** A conductance as the two read it, connected if over cutoff: they decide alike. Whether it is.
     * (A true 1e12 ohm, an open switch, beside 1 milliohm is at the cutoff itself and could go either way; none here does.) */
    private boolean connected(double dense, double sparse, double cutoff, String ctx) {
        decisions++;
        if (!(dense > cutoff)) open++;
        assertEquals(dense > cutoff, sparse > cutoff, ctx + ": " + dense + " S dense, " + sparse + " S sparse, cutoff " + cutoff);
        return dense > cutoff;
    }

    /**
     * getTh(a, b) of two sources: its decisions whether anything is connected, and its answer where what it
     * reads is well above its cutoffs and the rounding (scale as in compareReads).
     */
    private void comparePort(VoltageSource va, VoltageSource wa, VoltageSource vb, VoltageSource wb, double[][] m, double scale, String ctx) {
        SubSystem x = va.getSubSystem();
        if (wa.getSubSystem() != x) return;
        SubSystem.Th[] ta = on(DENSE, () -> SubSystem.getTh(va, wa)), tb = SubSystem.getTh(vb, wb);
        int i = va.getCurrentState().getId(), j = wa.getCurrentState().getId();
        double g = x.inverseAt(i, j), ga = -x.inverseAt(i, i) - g, gb = -x.inverseAt(j, j) - g, ground = ga + gb, through = g + ga * gb / ground;
        SubSystem y = vb.getSubSystem();
        double h = y.inverseAt(i, j), ha = -y.inverseAt(i, i) - h, hb = -y.inverseAt(j, j) - h;
        if (g != 0 && h != 0) {
            boolean grounded = connected(ground, ha + hb, SubSystem.PORT_ROUNDING * x.stiffest, ctx + ": a path to ground");
            connected(grounded ? through : g, grounded ? h + ha * hb / (ha + hb) : h, SubSystem.ROUNDING * x.stiffest, ctx + ": something between the two");
        }
        double floor = Math.max(1e-6 * x.stiffest, 1e6 * scale * Math.max(Math.abs(g), Math.max(Math.abs(ga), Math.abs(gb))));
        if (!(ground > floor && through > floor)) return;
        ports++;
        for (int k = 0; k < 2; k++) {
            double r = Math.abs(ta[0].R) + Math.abs(ta[1].R);
            assertEquals(ta[k].R, tb[k].R, CLOSE * r, ctx + ": R" + k);
            double size = 1 + Math.abs(ta[0].U) + Math.abs(ta[1].U) + Math.abs(va.getU()) + Math.abs(wa.getU());
            if (Math.abs(ta[k].U - tb[k].U) > CLOSE * size) judge(UTH, exactPort(m, x.Idata, i, j, va.getU(), wa.getU())[k], ta[k].U, tb[k].U, size, () -> 0, ctx + ": U" + k);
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

    /**
     * How far rounding each entry of the matrix and of the right-hand side once can move state i of the exact answer x:
     * u (|A^-1| (|A| |x| + |b|))_i, to first order. No solver can be held to less.
     */
    private static double roundingOf(double[][] a, double[] x, double[] b, int i) {
        double[][] inverse = exactInverse(a);
        double sum = 0;
        for (int j = 0; j < a.length; j++) {
            double row = Math.abs(b[j]);
            for (int k = 0; k < a.length; k++) row += Math.abs(a[j][k] * x[k]);
            sum += Math.abs(inverse[i][j]) * row;
        }
        return U * sum;
    }

    /** The exact answer of the circuit itself: every component's stamp as it is now, summed without rounding; null if singular. */
    private static double[] exactCircuit(SubSystem s) {
        int n = s.stateCount;
        BigDecimal[][] a = new BigDecimal[n][n], b = new BigDecimal[n][1];
        for (BigDecimal[] row : a) Arrays.fill(row, BigDecimal.ZERO);
        for (int i = 0; i < n; i++) b[i][0] = new BigDecimal(s.Idata[i]);
        SubSystem stamps = new SubSystem(null, s.getDt()) {
            @Override
            public void addToA(State p, State q, double v) {
                if (p != null && q != null) a[p.getId()][q.getId()] = a[p.getId()][q.getId()].add(new BigDecimal(v));
            }
        };
        s.component.forEach(c -> c.applyTo(stamps));
        double[][] x = exactSolve(a, b);
        return x == null ? null : Arrays.stream(x).mapToDouble(row -> row[0]).toArray();
    }

    private void compareStates(RandomCircuit a, RandomCircuit b, String ctx) {
        assertEquals(a.root.systems.size(), b.root.systems.size());
        for (int q = 0; q < a.root.systems.size(); q++) {
            SubSystem x = a.root.systems.get(q), y = b.root.systems.get(q);
            assertEquals(x.singularMatrix, y.singularMatrix, ctx + ": singular");
            int n = x.stateCount;
            if (!x.singularMatrix) {
                double[][] m = present(x);
                double size = 0, scale = U * norm(m);
                double[][] other = present(y);
                for (int i = 0; i < n; i++)
                    for (int j = 0; j < n; j++) {
                        // (one may carry as a low-rank change what the other built in, since a diode was set alike)
                        assertEquals(m[i][j], other[i][j], 8 * (scale + U * (x.stiffest + y.stiffest)), ctx + ": the same matrix");
                        assertEquals(m[i][j], m[j][i], 0.0, ctx + ": symmetric");
                    }
                // K's bound is on all the states together; how near is near enough, volts by the largest voltage and amps by the
                // largest current. (Under a microvolt or a microamp anywhere, nothing flows.)
                double[] of = {1e-6, 1e-6};
                for (State s : x.states) {
                    size = Math.max(size, Math.abs(s.state));
                    int kind = s instanceof VoltageState ? NODE : CURRENT;
                    of[kind] = Math.max(of[kind], Math.abs(s.state));
                }
                double[] exact = null, circuit = null;
                for (int i = 0; i < n && size > 0; i++) {
                    double row = 0;
                    for (int j = 0; j < n; j++) row += Math.abs(x.inverseAt(i, j));
                    double u = x.states.get(i).state, v = y.states.get(i).state, d = Math.abs(u - v), k = d / (scale * row * size);
                    int kind = x.states.get(i) instanceof VoltageState ? NODE : CURRENT;
                    worstK = Math.max(worstK, k);
                    compared++;
                    if (kind == NODE) {
                        worstNode = Math.max(worstNode, d / of[NODE]);
                        if (Math.abs(u) > 1) worstNodeOfItself = Math.max(worstNodeOfItself, d / Math.abs(u));
                    }
                    String at = ctx + ": " + (kind == NODE ? "voltage" : "current") + ", state " + i + " of " + n;
                    assertTrue(k <= K, at + ": " + u + " dense, " + v + " sparse, K " + k);
                    if (d <= CLOSE * of[kind]) continue;
                    if (exact == null) {
                        exact = exactSolve(m, x.Idata);
                        circuit = exactCircuit(x);
                    }
                    if (kind == NODE && circuit != null) {
                        double dc = Math.abs(u - circuit[i]) / of[NODE], sc = Math.abs(v - circuit[i]) / of[NODE];
                        if (dc < sc) denseNearerCircuit++;
                        else sparseNearerCircuit++;
                        denseFromCircuit = Math.max(denseFromCircuit, dc);
                        sparseFromCircuit = Math.max(sparseFromCircuit, sc);
                    }
                    double[] answer = exact;
                    int state = i;
                    judge(kind, exact[i], u, v, of[kind], kind == NODE ? () -> roundingOf(m, answer, x.Idata, state) : () -> 0, at);
                }
            }
            for (int i = 0; i < n; i++) y.states.get(i).state = x.states.get(i).state;
        }
        held.forEach(d -> d.setDiode(true));
        start = b.root.systems.stream().map(s -> s.states.stream().mapToDouble(v -> v.state).toArray()).toArray(double[][]::new);
    }

    /**
     * Where getTh's cutoffs stand (SubSystem.ROUNDING, PORT_ROUNDING): what is read where the true conductance is 0, over the
     * stiffest; and that a load of 10 times the cutoff is still read as one. A circuit with no path to ground, of any
     * component but sources, is seen by one source to ground (side) or two (port), the only ones, after low-rank changes too.
     */
    @Test
    void nothingConnectedReadsAsNothing() {
        double[] worstSide = new double[2], worstPort = new double[2];
        int[] sides = new int[2], sideOver = new int[2], portReads = new int[2], portOver = new int[2];
        for (int solver = 0; solver < 2; solver++)
            for (int run = 0; run < 19200; run++) {
                int seed = run / 6;
                double[] range = RANGES[run / 2 % 3];
                RandomCircuit c = new RandomCircuit(seed * 17L + 3, 3 + seed * 7 % 30, range[0], range[1], false);
                c.removeSources();
                boolean port = run % 2 == 0;
                VoltageSource a = new VoltageSource("a", c.nodes[0], null).setU(50);
                // (made only where it is used: a component is connected as it is made)
                VoltageSource b = port ? new VoltageSource("b", c.nodes[c.nodes.length - 1], null).setU(20) : null;
                c.root.addComponent(a);
                if (port) c.root.addComponent(b);
                Random rnd = new Random(seed);
                for (int t = 0; t < 6; t++) {
                    if (t > 0 && !c.resistors.isEmpty()) {
                        Resistor r = c.resistors.get(rnd.nextInt(c.resistors.size()));
                        double v = r.getR() * Math.exp(rnd.nextDouble() * 4 - 2);
                        on(solver == 0 ? DENSE : SPARSE, () -> r.setR(v));
                    }
                    on(solver == 0 ? DENSE : SPARSE, () -> {
                        c.root.step();
                        return null;
                    });
                    assertEquals(port ? Set.of(a, b) : Set.of(a), Set.copyOf(c.sources()), "circuit " + seed + ": no source but those added");
                    SubSystem s = a.getSubSystem();
                    int i = a.getCurrentState().getId();
                    if (s.singularMatrix) continue;
                    if (!port) {
                        double v = Math.abs(s.inverseAt(i, i)) / s.stiffest;
                        sides[solver]++;
                        worstSide[solver] = Math.max(worstSide[solver], v);
                        if (v > SubSystem.ROUNDING) sideOver[solver]++;
                    } else if (b.getSubSystem() == s) {
                        int j = b.getCurrentState().getId();
                        double g = s.inverseAt(i, j);
                        if (g == 0) continue;
                        double v = Math.abs(-s.inverseAt(i, i) - g - s.inverseAt(j, j) - g) / s.stiffest;
                        portReads[solver]++;
                        worstPort[solver] = Math.max(worstPort[solver], v);
                        if (v > SubSystem.PORT_ROUNDING) portOver[solver]++;
                    }
                }
            }
        System.out.printf("nothing connected: of %d and %d reads over the cutoff %d dense, %d sparse, worst %.1e and %.1e; ports with no path to ground: of %d and %d, %d dense, %d sparse, worst %.1e and %.1e%n",
            sides[0], sides[1], sideOver[0], sideOver[1], worstSide[0], worstSide[1], portReads[0], portReads[1], portOver[0], portOver[1], worstPort[0], worstPort[1]);
        assertTrue(sides[1] > 50000 && portReads[1] > 50000, "enough read: " + sides[1] + ", " + portReads[1]);
        assertTrue(sideOver[1] <= sideOver[0] && sideOver[1] <= sides[1] / 1000, "read as connected: " + sideOver[1] + " of " + sides[1] + ", by the dense solver " + sideOver[0]);
        assertTrue(worstSide[1] <= 2 * SubSystem.ROUNDING, "nothing connected read as " + worstSide[1]);
        assertEquals(0, portOver[1], "ports read as having a path to ground, worst " + worstPort[1]);
        // a load of 10 times the cutoff beside the stiffest: seen, by both
        for (var solver : List.of(DENSE, SPARSE))
            for (double stiff : new double[]{1e-3, 0.1, 1}) {
                double load = 0.1 * stiff / SubSystem.ROUNDING;
                on(solver, () -> {
                    RootSystem root = new RootSystem(0.05, 1);
                    State p = new VoltageState(), q = new VoltageState(), r = new VoltageState();
                    List.of(p, q, r).forEach(root::addState);
                    VoltageSource a = new VoltageSource("a", p, null).setU(50), b = new VoltageSource("b", r, null).setU(20);
                    root.addComponent(a);
                    root.addComponent(b);
                    root.addComponent(new Resistor(p, q).setR(stiff));
                    root.addComponent(new Resistor(q, null).setR(load));
                    root.addComponent(new Resistor(r, null).setR(5));
                    root.step();
                    assertEquals(load, SubSystem.getTh(a, b)[0].R + 0.0, 0.2 * load, "a load of " + load + " ohm behind " + stiff);
                    return null;
                });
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
        // with no diodes: exactly as many, circuit by circuit
        long plain = 0;
        for (int seed = 0; seed < 150; seed++) {
            RandomCircuit a = new RandomCircuit(seed * 77L, 2 + seed % 30, 0.1, 1e4, true), b = new RandomCircuit(seed * 77L, 2 + seed % 30, 0.1, 1e4, true);
            for (RandomCircuit c : List.of(a, b)) c.switches.forEach(s -> s.setDiode(false));
            for (int t = 0; t < 200; t++) {
                if (t % 10 == 9) assertEquals(on(DENSE, a::change), b.change());
                step(a, b);
            }
            for (int q = 0; q < a.root.systems.size(); q++) {
                assertEquals(a.root.systems.get(q).rebuildCount, b.root.systems.get(q).rebuildCount, "rebuilds of circuit " + seed + ", no diodes");
                plain += b.root.systems.get(q).rebuildCount;
            }
        }
        System.out.printf("rebuilds in 150 x 200 steps, diodes and all: dense %d, sparse %d; without diodes %d on either%n", rebuilds[0], rebuilds[1], plain);
        // (diodes: one at zero current goes on and off by rounding, a rebuild each time, and the dense solver's do so more; how
        // few rebuilds are right there is known of neither)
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
            if (seed % 3 == 0) m = RandomCircuit.asymmetric(rnd, 20, seed);
            else {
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
        return exactSolve(exactly(a), exactly(b));
    }

    private static BigDecimal[][] exactly(double[][] a) {
        return Arrays.stream(a).map(row -> Arrays.stream(row).mapToObj(BigDecimal::new).toArray(BigDecimal[]::new)).toArray(BigDecimal[][]::new);
    }

    private static double[][] exactSolve(BigDecimal[][] a, BigDecimal[][] b) {
        BigDecimal[][] x = solve60(a, b);
        return x == null ? null : Arrays.stream(x).map(row -> Arrays.stream(row).mapToDouble(BigDecimal::doubleValue).toArray()).toArray(double[][]::new);
    }

    private static BigDecimal[][] solve60(BigDecimal[][] a, BigDecimal[][] b) {
        int n = a.length, w = n + (n == 0 ? 0 : b[0].length);
        MathContext mc = new MathContext(60);
        BigDecimal[][] m = new BigDecimal[n][w];
        for (int i = 0; i < n; i++) for (int j = 0; j < w; j++) m[i][j] = j < n ? a[i][j] : b[i][j - n];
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
        BigDecimal[][] out = new BigDecimal[n][];
        for (int i = 0; i < n; i++) out[i] = Arrays.copyOfRange(m[i], n, w);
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
     * A circuit with no path to ground, exactly: its stamps summed without rounding. That leaves the voltages open by one
     * common one (v: 1 at every node, 0 for a current; A v = 0, and A is symmetric), and the voltages across parts not. With
     * one node held at 0 V it is regular, and c is that inverse.
     */
    private static final class Ungrounded {
        static final MathContext MC = new MathContext(60);
        final SubSystem s;
        final int n;
        final boolean[] node;
        final BigDecimal[][] c;

        Ungrounded(SubSystem s) {
            this.s = s;
            n = s.stateCount;
            node = new boolean[n];
            for (int i = 0; i < n; i++) node[i] = s.states.get(i) instanceof VoltageState;
            BigDecimal[][] a = new BigDecimal[n][n], one = new BigDecimal[n][n];
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
                a[i][j] = BigDecimal.ZERO;
                one[i][j] = i == j ? BigDecimal.ONE : BigDecimal.ZERO;
            }
            SubSystem stamps = new SubSystem(null, s.getDt()) {
                @Override
                public void addToA(State p, State q, double v) {
                    a[p.getId()][q.getId()] = a[p.getId()][q.getId()].add(new BigDecimal(v));
                }
            };
            s.component.forEach(part -> part.applyTo(stamps));
            for (int i = 0; i < n; i++) {
                BigDecimal row = BigDecimal.ZERO;
                for (int j = 0; j < n; j++) {
                    if (node[j]) row = row.add(a[i][j]);
                    assertEquals(0, a[i][j].compareTo(a[j][i]), "symmetric");
                }
                assertEquals(0, row.signum(), "no path to ground: A v = 0");
            }
            int held = 0;
            while (!node[held]) held++;
            a[held][held] = a[held][held].add(BigDecimal.ONE);
            c = solve60(a, one);
            assertNotNull(c, "one node held, regular");
        }

        /** The exact answer from the states before the step (the held node at 0 V). */
        BigDecimal[] answer(Map<State, Double> before) {
            BigDecimal[] b = new BigDecimal[n], x = new BigDecimal[n];
            Arrays.fill(b, BigDecimal.ZERO);
            SubSystem side = new SubSystem(null, s.getDt()) {
                @Override
                public void addToI(State p, double v) {
                    b[p.getId()] = b[p.getId()].add(new BigDecimal(v));
                }
            };
            double[] now = s.states.stream().mapToDouble(v -> v.state).toArray();
            for (State v : s.states) v.state = before.get(v);
            for (var part : s.component) if (part instanceof ISubSystemProcessI p) p.simProcessI(side);
            for (int i = 0; i < n; i++) s.states.get(i).state = now[i];
            BigDecimal sum = BigDecimal.ZERO;
            for (int i = 0; i < n; i++) if (node[i]) sum = sum.add(b[i]);
            assertEquals(0, sum.signum(), "what flows into the nodes sums to 0");
            for (int i = 0; i < n; i++) {
                x[i] = BigDecimal.ZERO;
                for (int j = 0; j < n; j++) if (b[j].signum() != 0) x[i] = x[i].add(c[i][j].multiply(b[j], MC), MC);
            }
            return x;
        }

        /**
         * How far rounding each entry of the matrix and the right-hand side once can move the voltage between p and q, at the
         * height by's states float at (a height times a rounded entry is a real current). They solve A x = b but for a
         * residual of at most w = u (|A| |x| + |b|) in each row, which over the nodes sums to 0 (as A's columns and b do). So
         * the voltage is off by sum k_i residual_i, k = c's row p less its row q, and just as much with any one amount taken
         * off every node's k: the choice of the node held, or of the equation left out. Each choice is a bound, sum |k| w;
         * the least of them is taken.
         */
        double rounding(SubSystem by, int p, int q) {
            double[][] a = present(by);
            double[] w = new double[n], k = new double[n];
            for (int i = 0; i < n; i++) {
                w[i] = Math.abs(by.Idata[i]);
                for (int j = 0; j < n; j++) w[i] += Math.abs(a[i][j] * by.states.get(j).state);
                k[i] = c[p][i].subtract(c[q][i]).doubleValue();
            }
            double least = Double.POSITIVE_INFINITY;
            for (int r = 0; r < n; r++) {
                if (!node[r]) continue;
                double sum = 0;
                for (int i = 0; i < n; i++) sum += Math.abs(k[i] - (node[i] ? k[r] : 0)) * w[i];
                least = Math.min(least, sum);
            }
            return U * least;
        }
    }

    /** Every state of the circuit as it is now. */
    private static Map<State, Double> states(RandomCircuit c) {
        Map<State, Double> out = new IdentityHashMap<>();
        for (State s : c.nodes) out.put(s, s.state);
        c.inductors.forEach(l -> out.put(l.getCurrentState(), l.getCurrentState().state));
        return out;
    }

    /**
     * No path to ground: the matrix is singular, and rounding decides whether either solver notices, as it did before
     * (numbering the states backwards changes the dense solver's verdict on 63 of these circuits' 438 matrices, the sparse
     * solver differs from it on 19). Noticed, every state is 0 and what the capacitors held is gone; not noticed, the voltages across
     * the parts are right and the whole circuit floats at some voltage. As in the game no source is in it (a battery has
     * 1 Gohm to ground), but charged capacitors. Everything stays finite. Where the sparse one
     * solves, whatever the dense one did, each voltage across a part is within CAP of the real circuit's exact answer (of the
     * largest across any part) or within what rounding the matrix once can do to it (Ungrounded.rounding). The dense one is
     * judged alike, but only printed. Only circuit 556 needs the second.
     */
    @Test
    void circuitsWithNoPathToGround() {
        int same = 0, onlyDense = 0, onlySparse = 0, denseHigh = 0, sparseHigh = 0, circuits = 0;
        double worst = 0;
        double[] most = {0, 0};
        // by solver: the parts judged, over CAP of the largest voltage across any part, and of them over the rounding's bound too
        int[] judged = new int[2], over = new int[2], beyond = new int[2];
        double[] off = new double[2], offOfBound = new double[2], bounds = new double[2];
        List<String> missed = new ArrayList<>();
        for (int seed = 0; seed < 600; seed++) {
            double[] range = RANGES[seed % 2];
            RandomCircuit a = new RandomCircuit(seed * 31L + 5, 2 + seed * 7 % 20, range[0], range[1], false);
            RandomCircuit b = new RandomCircuit(seed * 31L + 5, 2 + seed * 7 % 20, range[0], range[1], false);
            for (RandomCircuit c : List.of(a, b)) {
                Random charge = new Random(seed);
                c.removeSources();
                c.switches.forEach(s -> s.setDiode(false));
                for (State s : c.nodes) s.state = charge.nextGaussian() * 100;
            }
            if (a.capacitors.isEmpty()) continue;
            circuits++;
            Map<SubSystem, Ungrounded> exact = new IdentityHashMap<>();
            for (int t = 0; t < 10; t++) {
                List<Map<State, Double>> before = List.of(states(a), states(b));
                step(a, b);
                for (RandomCircuit c : List.of(a, b)) assertEquals(List.of(), c.sources(), "circuit " + seed + ": no source");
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
                    for (int k = 0; k < 2; k++) most[k] = Math.max(most[k], high[k] / Math.max(1e-3, across[k]));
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
                        }
                    for (int k = 0; k < 2; k++) {
                        SubSystem s = k == 0 ? x : y;
                        if (s.singularMatrix || s.component.isEmpty()) continue;
                        Ungrounded e = exact.computeIfAbsent(s, Ungrounded::new);
                        BigDecimal[] answer = e.answer(before.get(k));
                        double size = 0;
                        for (var part : s.component) {
                            State[] pins = part.getConnectedStates();
                            size = Math.max(size, answer[pins[0].getId()].subtract(answer[pins[1].getId()]).abs().doubleValue());
                        }
                        for (var part : s.component) {
                            State[] pins = part.getConnectedStates();
                            int i = pins[0].getId(), j = pins[1].getId();
                            double d = new BigDecimal(pins[0].state).subtract(new BigDecimal(pins[1].state)).subtract(answer[i].subtract(answer[j])).abs().doubleValue();
                            judged[k]++;
                            if (d <= CAP * size) {
                                if (size > 0) off[k] = Math.max(off[k], d / size);
                                continue;
                            }
                            double bound = e.rounding(s, i, j);
                            over[k]++;
                            off[k] = Math.max(off[k], d / size);
                            offOfBound[k] = Math.max(offOfBound[k], d / bound);
                            if (d <= bound) bounds[k] = Math.max(bounds[k], bound / size);
                            else {
                                beyond[k]++;
                                if (k == 1) missed.add("circuit " + seed + " step " + t + ", part " + s.component.indexOf(part) + " (states " + i + ", " + j + " of " + s.stateCount + "): off by " + d + " V of " + size + ", rounding " + bound + ", floating at " + high[1] + " V");
                            }
                        }
                    }
                    // (the next step from the same charge, whoever kept it)
                    // (the lower one's, and brought back to around 0 V, so that how high each floats is its own doing)
                    boolean dense = y.singularMatrix || !x.singularMatrix && high[0] <= high[1];
                    List<State> from = (dense ? x : y).states, to = (dense ? y : x).states;
                    double mean = from.stream().filter(v -> v instanceof VoltageState).mapToDouble(v -> v.state).average().orElse(0);
                    for (int i = 0; i < from.size(); i++) {
                        if (from.get(i) instanceof VoltageState) from.get(i).state -= mean;
                        to.get(i).state = from.get(i).state;
                    }
                }
            }
        }
        System.out.printf("no path to ground, charged: %d circuits x 10 steps, the same in %d, voltages from the dense one only %d, from the sparse one only %d; "
            + "worst difference across a part %.1e of the largest; floating at over 10 times what is across any part: dense %d, sparse %d; the most %.1e and %.1e times%n", circuits, same, onlyDense, onlySparse, worst, denseHigh, sparseHigh, most[0], most[1]);
        assertTrue(sparseHigh <= denseHigh, "floating high in " + sparseHigh + " steps, on the dense solver in " + denseHigh);
        // never so high that rounding the nodes' voltages alone moves those across the parts by CLOSE of the largest (9e9): far
        // above the 48 times seen, so it would not notice the sparse solver going from there to 1e9. The dense one's most, 1.7e3
        // times, is the limit that would
        assertTrue(most[1] <= CLOSE / U && most[1] <= most[0], "floating at " + most[1] + " times what is across any part, on the dense solver at " + most[0]);
        assertTrue(onlyDense + onlySparse < same / 10, "differ in " + (onlyDense + onlySparse) + ", alike in " + same);
        for (int k = 0; k < 2; k++)
            System.out.printf("  %s, voltages across parts against the exact ones: %d, worst %.1e of the largest; over %.0e %d, %d of them within what rounding the matrix can do (%.2f of it at most, the largest such bound used %.1e of the largest voltage), %d beyond%n",
                k == 0 ? "dense" : "sparse", judged[k], off[k], CAP, over[k], over[k] - beyond[k], offOfBound[k], bounds[k], beyond[k]);
        assertTrue(over[1] - beyond[1] <= UNGROUNDED_ROUNDED, "voltages across parts over " + CAP + " off, passed for the matrix's rounding: " + (over[1] - beyond[1]));
        assertEquals(List.of(), missed, "voltages across parts off by more than " + CAP + " of the largest and by more than the matrix's rounding");
    }
}
