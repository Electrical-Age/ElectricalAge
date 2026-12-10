package mods.eln.sim.mna;

import mods.eln.sim.ElectricalConnection;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.MpptTracker;
import mods.eln.sim.PvCurve;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.mna.component.VoltageSource;
import mods.eln.sim.mna.process.BuckConverterProcess;
import mods.eln.sim.mna.process.PvSourceBipole;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The electrical cost of a solar array (board #79) in the bare simulator: small panels in strings of 5, the strings on
 * advanced MPPT controllers, all charging one 48 V bank, wired as the game wires them (pin loads, cable loads joined by
 * ElectricalConnections, so the split at maxSubSystemSize is the game's). Prints ms per simulated second (20 ticks),
 * the matrix rebuilds, the SubSystems' sizes and a result fingerprint (to check a change keeps the numbers).
 * Skipped unless {@code ./gradlew test --tests '*SolarArrayBench' -PmnaBench}.
 */
public class SolarArrayBench {
    static final double DT = 0.05;

    static final class Array {
        final RootSystem root = new RootSystem(DT, 50);
        final List<PvSourceBipole> panels = new ArrayList<>();
        final List<PvCurve> curves = new ArrayList<>();
        final List<BuckConverterProcess> convs = new ArrayList<>();
        final List<MpptTracker> trackers = new ArrayList<>();
        final Resistor discharge;
        final ElectricalLoad busP, busN;
        int tick;

        /** stringsPerMppt: one entry per controller, its number of 5-panel strings. */
        Array(int[] stringsPerMppt) {
            busP = load(0.005, false);
            busN = load(0.005, false);
            for (int strings : stringsPerMppt) {
                ElectricalLoad pvP = load(0.005, false), pvN = load(0.005, false), bP = load(0.005, false), bN = load(0.005, false);
                BuckConverterProcess c = new BuckConverterProcess(pvP, pvN, src(pvP), src(pvN), bP, bN, src(bP), src(bN));
                c.setEfficiency(0.97);
                c.setOutputLimit(48 * 1.2);
                c.setPowerLimit(8000);
                for (int s = 0; s < strings; s++) {
                    ElectricalLoad prev = null, first = null;
                    for (int k = 0; k < 5; k++) {
                        ElectricalLoad pos = load(0.01, false), neg = load(0.01, false);
                        PvCurve curve = new PvCurve(57 / 4.0, 65).at(1, PvCurve.REF_C);
                        PvSourceBipole pv = new PvSourceBipole(pos, neg, src(pos), src(neg), curve);
                        root.addProcess(pv);
                        panels.add(pv);
                        curves.add(curve);
                        if (prev == null) first = pos;
                        else cable(prev, pos, 2);
                        prev = neg;
                    }
                    cable(first, pvP, 4);
                    cable(prev, pvN, 4);
                }
                root.addProcess(c);
                convs.add(c);
                trackers.add(MpptTracker.incrementalConductance());
                cable(bP, busP, 3);
                cable(bN, busN, 3);
            }
            // the bank: an EMF behind its internal resistance, its self-discharge resistor across the terminals
            ElectricalLoad emf = load(0.005, false);
            VoltageSource e = new VoltageSource("emf", emf, busN);
            e.setU(52);
            root.addComponent(e);
            root.addComponent(new Resistor(emf, busP).setR(0.1));
            discharge = new Resistor(busP, busN).setR(1000);
            root.addComponent(discharge);
            root.addComponent(new Resistor(busN, null).setR(1e9));
        }

        ElectricalLoad load(double rs, boolean line) {
            ElectricalLoad l = new ElectricalLoad();
            l.setRs(rs);
            l.setCanBeSimplifiedByLine(line);
            root.addState(l);
            return l;
        }

        VoltageSource src(ElectricalLoad l) {
            VoltageSource s = new VoltageSource("", l, null);
            root.addComponent(s);
            return s;
        }

        /** a to b through n cable blocks. */
        void cable(ElectricalLoad a, ElectricalLoad b, int n) {
            ElectricalLoad at = a;
            for (int k = 0; k < n; k++) {
                ElectricalLoad c = load(0.005, true);
                root.addComponent(new ElectricalConnection(at, c));
                at = c;
            }
            root.addComponent(new ElectricalConnection(at, b));
        }

        /** One tick: the electrical step, each controller's tracker, each panel's light every 3rd tick (staggered),
         *  and with rebuild a battery resistor changing (as the self-discharge at the current-drop voltage). */
        void tick(boolean rebuild) {
            root.step();
            for (int k = 0; k < convs.size(); k++) {
                BuckConverterProcess c = convs.get(k);
                c.setRatio(trackers.get(k).next(c.getInputU(), c.getInputI(), c.getOutputU(), c.getRatio(), c.getRatioUsed(),
                    c.isLimited() || c.isPowerLimited(), c.isFlowing(), DT));
            }
            for (int k = tick % 3; k < curves.size(); k += 3) curves.get(k).at(0.9 + 0.1 * Math.sin(tick * 0.01 + k), PvCurve.REF_C);
            if (rebuild) discharge.setR(1000 - (tick & 1));
            tick++;
        }

        int rebuilds() {
            int n = 0;
            for (SubSystem s : root.systems) n += s.rebuildCount;
            return n;
        }

        String sizes() {
            int[] z = root.systems.stream().mapToInt(s -> s.states.size()).sorted().toArray();
            return root.systems.size() + " SubSystems, states " + Arrays.toString(z);
        }

        double panelW() {
            double p = 0;
            for (PvSourceBipole pv : panels) p += pv.getP();
            return p;
        }
    }

    @Test
    void bench() {
        Assumptions.assumeTrue(System.getProperty("eln.mnaBench") != null, "-PmnaBench");
        run("50 panels, 4+3+3 strings", new int[]{4, 3, 3}, false);
        run("50 panels, a battery resistor changing every tick (low-rank)", new int[]{4, 3, 3}, true);
        SubSystem.lowRank = false;
        try {
            run("50 panels, a battery resistor changing every tick (rebuilt)", new int[]{4, 3, 3}, true);
        } finally {
            SubSystem.lowRank = true;
        }
        run("150 panels, 10 x 3 strings", new int[]{3, 3, 3, 3, 3, 3, 3, 3, 3, 3}, false);
    }

    static void run(String label, int[] strings, boolean rebuild) {
        Array a = new Array(strings);
        for (int t = 0; t < 400; t++) a.tick(rebuild);   // 20 s: warm up and settle
        String fingerprint = String.format("panels %.9g W, controllers in %.9g W out %.9g W", a.panelW(),
            a.convs.stream().mapToDouble(BuckConverterProcess::getInputP).sum(),
            a.convs.stream().mapToDouble(BuckConverterProcess::getOutputP).sum());
        a.root.costReport();
        int reps = 40, r0 = a.rebuilds();
        long[] ns = new long[reps];
        long[] st0 = a.root.stageNs.clone();
        for (int r = 0; r < reps; r++) {
            long t0 = System.nanoTime();
            for (int t = 0; t < 20; t++) a.tick(rebuild);
            ns[r] = System.nanoTime() - t0;
        }
        Arrays.sort(ns);
        long[] st = a.root.stageNs;
        double perSec = 1e-6 / reps;
        System.out.printf("MNABENCH %s: %.3f ms per simulated second (median of %d; min %.3f), %.2f rebuilds per tick; stages ms/s: pre-step %.3f, stepCalc %.3f, flush %.3f%n",
            label, ns[reps / 2] / 1e6, reps, ns[0] / 1e6, (a.rebuilds() - r0) / (20.0 * reps),
            (st[1] - st0[1]) * perSec, (st[2] - st0[2]) * perSec, (st[3] - st0[3]) * perSec);
        System.out.println("MNABENCH   " + a.sizes());
        for (String l : a.root.costReport()) System.out.println("MNABENCH   mnastats: " + l);
        System.out.println("MNABENCH   after 20 s: " + fingerprint);
    }
}
