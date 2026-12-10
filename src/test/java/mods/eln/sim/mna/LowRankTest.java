package mods.eln.sim.mna;

import mods.eln.sim.mna.component.Capacitor;
import mods.eln.sim.mna.component.Inductor;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.mna.component.ResistorSwitch;
import mods.eln.sim.mna.component.VoltageSource;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.mna.state.VoltageState;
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
