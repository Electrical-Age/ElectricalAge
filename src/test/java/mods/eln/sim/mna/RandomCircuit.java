package mods.eln.sim.mna;

import mods.eln.fluidcore.Sparse;
import mods.eln.sim.mna.component.Bipole;
import mods.eln.sim.mna.component.Capacitor;
import mods.eln.sim.mna.component.Component;
import mods.eln.sim.mna.component.Inductor;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.mna.component.ResistorSwitch;
import mods.eln.sim.mna.component.TestCurrentSource;
import mods.eln.sim.mna.component.Transformer;
import mods.eln.sim.mna.component.VoltageSource;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.mna.state.VoltageState;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A random circuit of every kind of component, and random changes to it between steps (change): the same for the same
 * seeds, so two of them can be stepped side by side on two solvers. RandomNet's are resistors and sources only, with a
 * reference answer; these have none.
 */
final class RandomCircuit {
    /** The resistances the mod uses, lowest and highest, ohm. */
    static final double[][] RANGES = {{0.1, 1e4}, {0.01, 1e5}, {1e-3, 1e9}};

    /** A regular matrix without symmetry (no circuit's), up to most rows, its large entries shift columns off the diagonal. */
    static Sparse asymmetric(Random rnd, int most, int shift) {
        int n = 1 + rnd.nextInt(most);
        Sparse m = new Sparse(n);
        for (int i = 0; i < n; i++) {
            m.add(i, (i + shift) % n, rnd.nextGaussian() * 10);
            for (int k = rnd.nextInt(4); k > 0; k--) m.add(i, rnd.nextInt(n), rnd.nextGaussian());
        }
        return m;
    }

    final RootSystem root = new RootSystem(0.05, 2);
    final State[] nodes;
    final List<Resistor> resistors = new ArrayList<>();
    final List<ResistorSwitch> switches = new ArrayList<>();
    final List<Capacitor> capacitors = new ArrayList<>();
    final List<Inductor> inductors = new ArrayList<>();
    final List<Transformer> transformers = new ArrayList<>();
    /** grounded: from a node to ground (getTh's kind); floating: between two nodes. */
    final List<VoltageSource> grounded = new ArrayList<>(), floating = new ArrayList<>();
    final List<TestCurrentSource> currents = new ArrayList<>();
    private final double lo, hi;
    private final Random changes;
    /** Sources and transformers fix voltages: a loop of them has no answer. Union-find over the nodes and ground (last). */
    private final int[] fixed;

    /** n nodes, connected; resistances log-uniform in [lo, hi]; toGround: with paths to ground, else with none at all. */
    RandomCircuit(long seed, int n, double lo, double hi, boolean toGround) {
        Random rnd = new Random(seed);
        this.lo = lo;
        this.hi = hi;
        changes = new Random(seed + 1);
        nodes = new State[n];
        fixed = new int[n + 1];
        for (int i = 0; i <= n; i++) fixed[i] = i;
        for (int i = 0; i < n; i++) root.addState(nodes[i] = new VoltageState());
        for (int i = 1; i < n; i++) part(rnd, i, rnd.nextInt(i), toGround);
        for (int k = rnd.nextInt(n + 1); k > 0; k--) {
            int a = rnd.nextInt(n), b = rnd.nextInt(n);
            if (a != b) part(rnd, a, b, toGround);
        }
        if (toGround) {
            for (int i = 0; i < n; i++) {
                if (rnd.nextDouble() < 0.25) resistor(rnd, i, -1);
                if (rnd.nextDouble() < 0.1) capacitor(rnd, i, -1);
                if (rnd.nextDouble() < 0.2) source(rnd, i, -1);
            }
            resistor(rnd, rnd.nextInt(n), -1);
        }
        for (int k = rnd.nextInt(3); k > 0; k--) {
            int a = rnd.nextInt(n), b = rnd.nextInt(n + (toGround ? 1 : 0));
            if (a == b) continue;
            TestCurrentSource c = new TestCurrentSource(nodes[a], node(b == n ? -1 : b), rnd.nextGaussian() * 5);
            currents.add(c);
            root.addComponent(c);
        }
    }

    private State node(int i) {
        return i < 0 ? null : nodes[i];
    }

    private void part(Random rnd, int a, int b, boolean toGround) {
        switch (rnd.nextInt(12)) {
            case 0 -> capacitor(rnd, a, b);
            case 1 -> {
                Inductor l = new Inductor("l", nodes[a], nodes[b]);
                l.setL(RandomNet.logUniform(rnd, 1e-3, 10));
                inductors.add(l);
                root.addComponent(l);
            }
            case 2, 3 -> {
                ResistorSwitch s = new ResistorSwitch("s", nodes[a], nodes[b]);
                if (rnd.nextInt(4) == 0) s.mustUseUltraImpedance();
                s.setR(RandomNet.logUniform(rnd, lo, hi));
                s.setState(rnd.nextInt(3) > 0);
                if (rnd.nextBoolean()) s.setDiode(true);
                switches.add(s);
                root.addComponent(s);
            }
            case 4 -> source(rnd, a, b);
            case 5 -> {
                // (a transformer's windings go to ground)
                if (!toGround || !tie(a, b)) resistor(rnd, a, b);
                else {
                    Transformer t = new Transformer(nodes[a], nodes[b]);
                    t.setRatio(ratio(rnd));
                    transformers.add(t);
                    root.addComponent(t);
                }
            }
            default -> resistor(rnd, a, b);
        }
    }

    private static double ratio(Random rnd) {
        return rnd.nextInt(8) == 0 ? -1 : RandomNet.logUniform(rnd, 0.05, 20);
    }

    private void resistor(Random rnd, int a, int b) {
        Resistor r = new Resistor(nodes[a], node(b)).setR(RandomNet.logUniform(rnd, lo, hi));
        resistors.add(r);
        root.addComponent(r);
    }

    private void capacitor(Random rnd, int a, int b) {
        Capacitor c = new Capacitor(nodes[a], node(b));
        c.setC(RandomNet.logUniform(rnd, 1e-5, 10));
        capacitors.add(c);
        root.addComponent(c);
    }

    private void source(Random rnd, int a, int b) {
        if (!tie(a, b)) {
            resistor(rnd, a, b);
            return;
        }
        VoltageSource v = new VoltageSource("v", nodes[a], node(b)).setU(rnd.nextGaussian() * 300);
        (b < 0 ? grounded : floating).add(v);
        root.addComponent(v);
    }

    private boolean tie(int a, int b) {
        int x = top(a), y = top(b < 0 ? nodes.length : b);
        fixed[x] = y;
        return x != y;
    }

    private int top(int i) {
        while (fixed[i] != i) i = fixed[i];
        return i;
    }

    /** One random change, as devices make them; what it was. */
    String change() {
        Random rnd = changes;
        switch (rnd.nextInt(12)) {
            case 0, 1 -> {
                if (switches.isEmpty()) return "nothing";
                int k = rnd.nextInt(switches.size());
                ResistorSwitch s = switches.get(k);
                s.setState(!s.getState());
                return "switch " + k + " " + s.getState();
            }
            case 2 -> {
                return resistance(rnd, RandomNet.logUniform(rnd, lo, hi));
            }
            case 3 -> {
                if (transformers.isEmpty()) return "nothing";
                int k = rnd.nextInt(transformers.size());
                double r = ratio(rnd);
                transformers.get(k).setRatio(r);
                return "transformer " + k + " ratio " + r;
            }
            case 4, 5 -> {
                List<VoltageSource> of = rnd.nextBoolean() ? grounded : floating;
                if (of.isEmpty()) return "nothing";
                int k = rnd.nextInt(of.size());
                double u = rnd.nextGaussian() * 300;
                of.get(k).setU(u);
                return "source " + k + " " + u;
            }
            case 6 -> {
                return "nothing";
            }
            default -> {
                return resistance(rnd, 0);
            }
        }
    }

    /** to: 0 for a few per cent to 20 times either way of what it is (a low-rank update). */
    private String resistance(Random rnd, double to) {
        if (resistors.isEmpty()) return "nothing";
        int k = rnd.nextInt(Math.min(resistors.size(), 1 + rnd.nextInt(resistors.size())));
        Resistor r = resistors.get(k);
        double v = to > 0 ? to : Math.max(lo, Math.min(hi, r.getR() * Math.exp((rnd.nextDouble() * 2 - 1) * Math.log(20))));
        r.setR(v);
        return "resistor " + k + " " + v;
    }

    /** Every source goes, as a device's do: broken off its nodes too, or the next build would find it there again. */
    void removeSources() {
        for (List<? extends Bipole> l : List.of(grounded, floating, currents)) {
            for (Bipole s : l) {
                root.removeComponent(s);
                s.breakConnection();
            }
            l.clear();
        }
    }

    /** The sources, of volts or amps, in the circuits as built. */
    List<Component> sources() {
        List<Component> out = new ArrayList<>();
        for (SubSystem s : root.systems) for (Component c : s.component) if (c instanceof VoltageSource || c instanceof TestCurrentSource) out.add(c);
        return out;
    }

    List<Bipole> parts() {
        List<Bipole> out = new ArrayList<>();
        for (List<? extends Bipole> l : List.of(resistors, switches, capacitors, inductors, transformers, grounded, floating, currents)) out.addAll(l);
        return out;
    }
}
