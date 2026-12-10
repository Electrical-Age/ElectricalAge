package mods.eln.sim.mna;

import mods.eln.sim.mna.component.Capacitor;
import mods.eln.sim.mna.component.Inductor;
import mods.eln.sim.mna.component.InterSystemAbstraction;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.mna.component.ResistorSwitch;
import mods.eln.sim.mna.component.VoltageSource;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.mna.state.VoltageState;
import mods.eln.sim.nbt.NbtResistor;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SubSystem.lowRank: a resistor's moderate change applied as a low-rank update gives what a rebuild gives: the
 * step's states, the inverse's reads (drivingPointOhms, getTh) and the reference DC answer; one resistor following its
 * line every step rebuilds nothing; large changes and on/off switching still rebuild.
 */
public class LowRankTest {
    @AfterEach
    void on() {
        SubSystem.lowRank = true;
    }

    static MnaPropertyTest.Built built(RandomNet net, boolean lowRank) {
        SubSystem.lowRank = lowRank;
        try {
            return new MnaPropertyTest.Built(net, 1, false, new Random(1));
        } finally {
            SubSystem.lowRank = true;
        }
    }

    static void step(MnaPropertyTest.Built b, boolean lowRank) {
        SubSystem.lowRank = lowRank;
        try {
            b.root.step();
        } finally {
            SubSystem.lowRank = true;
        }
    }

    static void setR(MnaPropertyTest.Built b, int k, double v, boolean lowRank) {
        SubSystem.lowRank = lowRank;
        try {
            b.res.get(k).setR(v);
        } finally {
            SubSystem.lowRank = true;
        }
    }

    /** Moderate changes (repeats of one resistor, many at once, back to the built value) and the odd large one, between
     *  steps: the same states and driving-point resistances as the twin that rebuilds. (MnaPropertyTest checks the
     *  solver, low-rank updates on, against the reference answer.) */
    @Property(tries = 300)
    void updatesMatchRebuilds(@ForAll @IntRange(min = 2, max = 30) int n, @ForAll long seed, @ForAll @IntRange(min = 1, max = 40) int ops) {
        Random rnd = new Random(seed);
        RandomNet net = RandomNet.random(rnd, n, 0.1, 1e4, rnd.nextInt(3));
        MnaPropertyTest.Built a = built(net, true), b = built(net, false);
        step(a, true);
        step(b, false);
        int hunter = rnd.nextInt(a.res.size());
        for (int op = 0; op < ops; op++) {
            int changes = 1 + (rnd.nextInt(4) == 0 ? rnd.nextInt(12) : 0);
            StringBuilder what = new StringBuilder();
            for (int c = 0; c < changes; c++) {
                int k = rnd.nextBoolean() ? hunter : rnd.nextInt(a.res.size());
                double r = a.res.get(k).getR(), v = switch (rnd.nextInt(10)) {
                    case 0 -> r * 1e4;                                         // large: rebuilds
                    case 1 -> net.edges.get(k).r();                             // back to the built value (or near)
                    default -> r * Math.exp((rnd.nextDouble() * 2 - 1) * Math.log(20));
                };
                v = Math.max(0.05, Math.min(v, 1e8));
                setR(a, k, v, true);
                setR(b, k, v, false);
                a.active.set(k, new RandomNet.Edge(net.edges.get(k).a(), net.edges.get(k).b(), v));
                b.active.set(k, a.active.get(k));
                what.append(" ").append(k).append("=").append(v);
            }
            step(a, true);
            step(b, false);
            String ctx = "op " + op + ":" + what;
            double tol = a.conditionTolerance(1e-9);
            double scale = 1;
            for (State s : b.nodes) scale = Math.max(scale, Math.abs(s.state));
            for (int i = 0; i < n; i++) {
                assertEquals(b.nodes[i].state, a.nodes[i].state, tol * scale, ctx + ": node " + i + " in " + net);
                SubSystem sa = a.nodes[i].getSubSystem(), sb = b.nodes[i].getSubSystem();
                if (sa == null || sb == null) continue;
                double za = sa.drivingPointOhms(a.nodes[i]), zb = sb.drivingPointOhms(b.nodes[i]);
                if (Double.isFinite(zb) && Math.abs(zb) < 1e6) assertEquals(zb, za, Math.max(1e-7, 1e3 * tol) * Math.max(1, Math.abs(zb)), ctx + ": driving point at " + i);
            }
        }
    }

    /** A load following its line every step (a Machine API consumer, a pump): no rebuild after the first. */
    @Test
    void aHuntingLoadRebuildsNothing() {
        RootSystem root = new RootSystem(0.05, 1);
        State a = new VoltageState(), b = new VoltageState();
        root.addState(a);
        root.addState(b);
        VoltageSource v = new VoltageSource("v", a, null).setU(230);
        root.addComponent(v);
        root.addComponent(new Resistor(a, b).setR(0.5));
        Resistor load = new Resistor(b, null).setR(30);
        root.addComponent(load);
        root.step();
        SubSystem s = b.getSubSystem();
        int built = s.rebuildCount;
        for (int t = 0; t < 200; t++) {
            double r = 30 * (1 + 0.03 * Math.sin(t * 2 * Math.PI / 5));
            load.setR(r);
            // (the inverse's reads, the change still pending: the driving point at b is 0.5 || r; the source sees 0.5 + r)
            assertEquals(0.5 * r / (0.5 + r), s.drivingPointOhms(b), 1e-9, "tick " + t + ": driving point");
            assertEquals(0.5 + r, s.getTh(a, v).R, 1e-9, "tick " + t + ": Rth");
            root.step();
            assertEquals(230 * r / (r + 0.5), b.state, 1e-9, "tick " + t);
        }
        assertEquals(built, s.rebuildCount, "no rebuild while the load hunts");
        // a switch-like change (to 1e9) rebuilds
        load.setR(1e9);
        root.step();
        assertEquals(built + 1, s.rebuildCount);
        assertEquals(230, b.state, 1e-3);
    }

    /** History (a capacitor, an inductor), a diode flipping, and getTh at a source next to a hunting load, over
     *  many steps: as the twin that rebuilds. */
    @Test
    void historyDiodesAndTheveninMatchTheRebuild() {
        Circuit x = new Circuit(true), y = new Circuit(false);
        for (int t = 0; t < 300; t++) {
            double r = 20 * (1 + 0.2 * Math.sin(t * 0.7));
            double u = 50 * Math.sin(t * 0.13);
            x.tick(r, u);
            y.tick(r, u);
            for (int i = 0; i < x.nodes.length; i++)
                assertEquals(y.nodes[i].state, x.nodes[i].state, 1e-8 * Math.max(1, Math.abs(y.nodes[i].state)), "tick " + t + " node " + i);
            assertEquals(y.thR, x.thR, 1e-8 * Math.max(1, Math.abs(y.thR)), "tick " + t + ": Rth");
            assertEquals(y.thU, x.thU, 1e-8 * Math.max(1, Math.abs(y.thU)), "tick " + t + ": Uth");
        }
        assertTrue(x.src.getSubSystem().rebuildCount < y.src.getSubSystem().rebuildCount, "fewer rebuilds: " + x.src.getSubSystem().rebuildCount + " vs " + y.src.getSubSystem().rebuildCount);
    }

    /** Over 100 states (InterSystemAbstraction): ground resistors and an abstracted connection hunting every step, the
     *  connection's change reaching both SubSystems through the abstraction's half-resistors (and DelayInterSystem2's
     *  Rth cache, keyed on matrixVersion) without a rebuild: as the twin that rebuilds. */
    @Test
    void aSplitNetworkHuntingMatchesTheRebuild() {
        Random rnd = new Random(7);
        int n = 150;
        RandomNet net = new RandomNet(n);
        for (int i = 1; i < n; i++) net.edges.add(new RandomNet.Edge(i, rnd.nextInt(i), 0));
        for (int i = 0; i < n; i++) if (rnd.nextDouble() < 0.08) net.edges.add(new RandomNet.Edge(i, -1, RandomNet.logUniform(rnd, 1, 1e3)));
        net.vs[0] = 230;
        net.vs[n / 2] = 200;
        SubSystem.lowRank = false;
        MnaPropertyTest.Built b = new MnaPropertyTest.Built(net, 50, true, new Random(11), 0.1);
        SubSystem.lowRank = true;
        MnaPropertyTest.Built a = new MnaPropertyTest.Built(net, 50, true, new Random(11), 0.1);
        for (int t = 0; t < 300; t++) {
            step(a, true);
            step(b, false);
        }
        assertTrue(a.root.getSubSystemCount() > 1, "a split network");
        int ik = -1;
        for (int k = 0; k < a.res.size() && ik < 0; k++)
            if (a.res.get(k).abstractedBy instanceof InterSystemAbstraction) ik = k;
        assertTrue(ik >= 0, "an abstracted connection");
        Resistor ia = a.res.get(ik);
        SubSystem sa = ia.aPin.getSubSystem(), sb = ia.bPin.getSubSystem();
        assertTrue(sa != sb, "it joins two SubSystems");
        int rebuiltA = sa.rebuildCount, rebuiltB = sb.rebuildCount, versionA = sa.matrixVersion, versionB = sb.matrixVersion;
        double r0 = ia.getR();
        for (int t = 0; t < 200; t++) {
            double f = 1 + 0.05 * Math.sin(t * 1.3);
            for (int k = 0; k < net.edges.size(); k++) {
                if (net.edges.get(k).b() >= 0 || k % 3 != 0) continue;
                double r = net.edges.get(k).r() * f;
                setR(a, k, r, true);
                setR(b, k, r, false);
            }
            setR(a, ik, r0 * f, true);
            setR(b, ik, r0 * f, false);
            step(a, true);
            step(b, false);
            for (int i = 0; i < n; i++)
                assertEquals(b.nodes[i].state, a.nodes[i].state, 1e-7 * 230, "tick " + t + " node " + i);
        }
        assertEquals(rebuiltA, sa.rebuildCount, "no rebuild of one side");
        assertEquals(rebuiltB, sb.rebuildCount, "no rebuild of the other");
        assertTrue(sa.matrixVersion > versionA + 150 && sb.matrixVersion > versionB + 150, "both sides updated");
    }

    /** Pending changes meeting a structural change, a switch and an NBT resistor hunting while on, ground on the a side,
     *  two changes at once read through getTh, and the refusals counted by reason. */
    @Test
    void edgeCasesOfTheUpdate() {
        RootSystem root = new RootSystem(0.05, 1);
        State a = new VoltageState(), b = new VoltageState(), c = new VoltageState();
        root.addState(a);
        root.addState(b);
        root.addState(c);
        VoltageSource v = new VoltageSource("v", a, null).setU(100);
        root.addComponent(v);
        ResistorSwitch sw = new ResistorSwitch("s", a, b);
        sw.setR(1);
        sw.setState(true);
        root.addComponent(sw);
        NbtResistor nr = new NbtResistor("n", null, b);   // (ground on the a side)
        nr.setR(10);
        root.addComponent(nr);
        Resistor bc = new Resistor(b, c).setR(5);
        root.addComponent(bc);
        Resistor cg = new Resistor(c, null).setR(20);
        root.addComponent(cg);
        root.step();
        SubSystem s = b.getSubSystem();
        int built = s.rebuildCount;
        for (int t = 0; t < 50; t++) {
            double rs = 1 + 0.2 * Math.sin(t), rn = 10 * (1 + 0.3 * Math.cos(t));
            sw.setR(rs);
            nr.setR(rn);
            // b: rs from a at 100 V, to ground through rn || (5 + 20)
            double rest = rn * 25 / (rn + 25), ub = 100 * rest / (rs + rest);
            assertEquals(rs + rest, s.getTh(a, v).R, 1e-9, "tick " + t + ": Rth with two changes pending");
            root.step();
            assertEquals(ub, b.state, 1e-9, "tick " + t);
            assertEquals(ub * 20 / 25, c.state, 1e-9, "tick " + t);
        }
        assertEquals(built, s.rebuildCount, "switch and NBT resistor carried");
        // a change pending, then a component added: the rebuild takes both
        sw.setR(2);
        Resistor extra = new Resistor(c, null).setR(20);
        root.addComponent(extra);
        root.step();
        double rest = 10 * (1 + 0.3 * Math.cos(49));
        rest = rest * 15 / (rest + 15);
        assertEquals(100 * rest / (2 + rest), b.state, 1e-9, "after the add");
        // refusals by reason: the ninth resistor changed since the build, then a switch opening (to 1e9)
        Resistor[] many = new Resistor[9];
        for (int i = 0; i < 9; i++) root.addComponent(many[i] = new Resistor(c, null).setR(1000 + i));
        root.step();
        SubSystem s2 = b.getSubSystem();
        int r2 = s2.rebuildCount;
        for (int i = 0; i < 8; i++) many[i].setR(1100 + i);
        assertEquals(r2, s2.rebuildCount);
        many[8].setR(1200);
        root.step();
        assertEquals(1, (int) root.lowRankFallbacks.getOrDefault("too many changed", 0), root.lowRankFallbacks.toString());
        assertEquals(r2 + 1, s2.rebuildCount, "the ninth rebuilds");
        sw.setState(false);
        root.step();
        assertTrue(root.lowRankFallbacks.getOrDefault("large change", 0) >= 1, root.lowRankFallbacks.toString());
        assertEquals(r2 + 2, b.getSubSystem().rebuildCount, "the switch opening rebuilds");
        assertEquals(0, b.state, 1e-3);
    }

    /** factor: a singular or near-singular matrix is refused at its tolerance; a regular one solves. */
    @Test
    void theSmallFactorRefusesNearSingular() {
        double[][] m = {{1, 2}, {2, 4 + 1e-12}};
        assertEquals(null, SubSystem.factor(m, new int[2], 1e-9));
        assertEquals(null, SubSystem.factor(new double[][]{{1, 2}, {2, 4}}, new int[2], 0), "an exact zero pivot at tol 0");
        assertEquals(null, SubSystem.factor(new double[][]{{Double.NaN, 0}, {0, 1}}, new int[2], 0), "NaN: singular");
        double[][] g = {{4, 1}, {2, 3}};
        int[] p = new int[2];
        double[] inv = SubSystem.factor(g, p, 1e-9);
        double[] x = new double[2];
        SubSystem.luSolve(g, p, inv, new double[]{9, 13}, x);
        assertEquals(1.4, x[0], 1e-12);
        assertEquals(3.4, x[1], 1e-12);
    }

    static final class Circuit {
        final boolean lowRank;
        final RootSystem root = new RootSystem(0.05, 1);
        final State[] nodes = {new VoltageState(), new VoltageState(), new VoltageState(), new VoltageState()};
        final VoltageSource src = new VoltageSource("v", nodes[0], null);
        final Resistor load = new Resistor(nodes[2], null);
        double thR, thU;

        Circuit(boolean lowRank) {
            this.lowRank = lowRank;
            SubSystem.lowRank = lowRank;
            for (State s : nodes) root.addState(s);
            root.addComponent(src.setU(0));
            root.addComponent(new Resistor(nodes[0], nodes[1]).setR(2));
            ResistorSwitch diode = new ResistorSwitch("d", nodes[1], nodes[2]);
            diode.setR(0.1);
            diode.setDiode(true);
            root.addComponent(diode);
            root.addComponent(load.setR(20));
            Capacitor c = new Capacitor(nodes[2], null);
            c.setC(0.01);
            root.addComponent(c);
            Inductor l = new Inductor("l", nodes[2], nodes[3]);
            l.setL(0.5);
            root.addComponent(l);
            root.addComponent(new Resistor(nodes[3], null).setR(15));
            SubSystem.lowRank = true;
        }

        void tick(double r, double u) {
            SubSystem.lowRank = lowRank;
            try {
                src.setU(u);
                load.setR(r);
                // (Thevenin at the source, as a pre-step process reads it: before the step, the load's change pending)
                if (src.getSubSystem() != null) {
                    SubSystem.Th th = src.getSubSystem().getTh(nodes[0], src);
                    thR = th.R;
                    thU = th.U;
                }
                src.setU(u);
                root.step();
            } finally {
                SubSystem.lowRank = true;
            }
        }
    }
}
