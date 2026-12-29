package mods.eln.sim.mna;

import mods.eln.misc.Profiler;
import mods.eln.misc.Utils;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.mna.component.*;
import mods.eln.sim.mna.misc.IRootSystemPreStepProcess;
import mods.eln.sim.mna.misc.ISubSystemProcessFlush;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.mna.state.VoltageState;

import java.util.*;

public class RootSystem {

    double dt;
    int interSystemOverSampling;

    ArrayList<SubSystem> systems = new ArrayList<SubSystem>();

    //public HashMap<Component, IDestructor> componentDestructor = new HashMap<Component, IDestructor>();

    public Set<Component> addComponents = new java.util.LinkedHashSet<Component>();
    public HashSet<State> addStates = new java.util.LinkedHashSet<State>();

    static final int maxSubSystemSize = 100;

    ArrayList<ISubSystemProcessFlush> processF = new ArrayList<ISubSystemProcessFlush>();

    ArrayList<IRootSystemPreStepProcess> processPre = new ArrayList<IRootSystemPreStepProcess>();

    public RootSystem(double dt, int interSystemOverSampling) {
        this.dt = dt;
        this.interSystemOverSampling = interSystemOverSampling;
    }

    public void addComponent(Component c) {
        addComponents.add(c);
        c.onAddToRootSystem();

        for (State s : c.getConnectedStates()) {
            if (s == null) continue;
            if (s.getSubSystem() != null) {
                breakSystems(s.getSubSystem());
            }
        }
    }

    public void removeComponent(Component c) {
        SubSystem system = c.getSubSystem();
        /*if (c.isAbstracted()) {
			int i = 0;
			i++;
		}*/
        if (system != null) {
            breakSystems(system);
        }

        addComponents.remove(c);
        c.onRemovefromRootSystem();
    }

    public void addState(State s) {
        for (Component c : (ArrayList<Component>) s.getConnectedComponentsNotAbstracted().clone()) {
            if (c.getSubSystem() != null)
                breakSystems(c.getSubSystem());
        }
        addStates.add(s);
    }

    public void removeState(State s) {
        SubSystem system = s.getSubSystem();
        if (system != null) {
            breakSystems(system);
        }
        addStates.remove(s);
    }

    public void generate() {
        if (!addComponents.isEmpty() || !addStates.isEmpty()) {
            //generateBreak();
            //generateBreakLine();
            Profiler p = new Profiler();
            p.add("*** Generate ***");
            generateLine();
            generateSystems();
            generateInterSystems();

            int stateCnt = 0, componentCnt = 0;

            for (SubSystem s : systems) {
                stateCnt += s.states.size();
                componentCnt += s.component.size();
            }
            p.stop();
            Utils.println(p + " **** " + stateCnt + "   " + componentCnt);
        }
    }

    private boolean isValidForLine(State s) {
        if (!s.canBeSimplifiedByLine()) return false;
        List<Component> sc = s.getConnectedComponentsNotAbstracted();
        if (sc.size() != 2) return false;
        for (Component c : sc) {
            if (!(c instanceof Resistor)) return false;
            // (inside a Line the SubSystem wouldn't see a diode, and couldn't switch it within the step)
            if (c instanceof ResistorSwitch sw && sw.isDiode()) return false;
        }

        return true;
    }

    private void generateBreakLine() {
    }

    private void generateLine() {
        Set<State> stateScope = new java.util.LinkedHashSet<State>();
        //HashSet<Resistor> resistorScope = new HashSet<Resistor>();
        for (State s : addStates) {
            if (isValidForLine(s)) {
                stateScope.add(s);
            }
        }

        while (!stateScope.isEmpty()) {
            State sRoot = stateScope.iterator().next();

            State sPtr = sRoot;
            Resistor rPtr = (Resistor) sPtr.getConnectedComponentsNotAbstracted().get(0);
            while (true) {
                for (Component c : sPtr.getConnectedComponentsNotAbstracted()) {
                    if (c != rPtr) {
                        rPtr = (Resistor) c;
                        break;
                    }
                }
                State sNext = null;

                if (sPtr != rPtr.aPin)
                    sNext = rPtr.aPin;
                else if (sPtr != rPtr.bPin) sNext = rPtr.bPin;

                if (sNext == null || sNext == sRoot || stateScope.contains(sNext) == false) break;

                sPtr = sNext;
            }

            LinkedList<State> lineStates = new LinkedList<State>();
            LinkedList<Resistor> lineResistors = new LinkedList<Resistor>();

            lineResistors.add(rPtr);
            //rPtr.lineReversDir = rPtr.aPin == sPtr;
            while (true) {
                lineStates.add(sPtr);
                stateScope.remove(sPtr);
                for (Component c : sPtr.getConnectedComponentsNotAbstracted()) {
                    if (c != rPtr) {
                        rPtr = (Resistor) c;
                        break;
                    }
                }
                lineResistors.add(rPtr);
                //rPtr.lineReversDir = sPtr == rPtr.bPin;

                State sNext = null;

                if (sPtr != rPtr.aPin)
                    sNext = rPtr.aPin;
                else if (sPtr != rPtr.bPin) sNext = rPtr.bPin;

                if (sNext == null || stateScope.contains(sNext) == false) break;

                sPtr = sNext;
            }

            if (lineResistors.getFirst() == lineResistors.getLast()) {
                lineResistors.pop();
                lineStates.pop();
            }

            //stateScope.removeAll(lineStates);
            Line.newLine(this, lineResistors, lineStates);
        }
    }

/*	private void generateBreak() {
		for (Component c : (HashSet<Component>) addComponents.clone()) {
			for (State s : c.getConnectedStates()) {
				if (s == null) continue;
				if (s.getSubSystem() != null) {
					breakSystem(s.getSubSystem());
				}
				if (s.isAbstracted()) {
					s.abstractedBy.breakAbstraction(this);
				}
			}
		}
	}*/

    private void generateSystems() {
        LinkedList<State> firstState = new LinkedList<State>();
        for (State s : addStates) {
            if (s.mustBeFarFromInterSystem()) {
                firstState.add(s);
            }
        }

        for (State s : firstState) {
            if (s.getSubSystem() == null) {
                buildSubSystem(s);
            }
        }

        while (!addStates.isEmpty()) {
            State root = addStates.iterator().next();
            buildSubSystem(root);
        }
    }

    public void generateInterSystems() {
        Iterator<Component> ic = addComponents.iterator();
        while (ic.hasNext()) {
            Component c = ic.next();
            // Left over = straddles two SubSystems (size limit, or a private/non-private boundary). Any resistor can
            // be split into two half-resistors + delay sources (exact for DC). 1.7.10 cast everything to Resistor
            // (ClassCastException on e.g. a capacitor across a private boundary); such a component is now left
            // out of the simulation (open circuit) until its device is re-added, with a log line, instead of
            // crashing the tick.
            if (c instanceof Resistor) {
                new InterSystemAbstraction(this, (Resistor) c);
            } else {
                mods.eln.Eln.LOG.warn("generateInterSystems: " + c.getClass().getSimpleName()
                    + " straddles two SubSystems and is not a resistor; left unsimulated until re-added");
            }

            ic.remove();
        }
    }

    /** Time spent in each stage of step(), ns, accumulated: generate, inter-system, stepCalc, stepFlush, line flush (the cable benchmark reads it). */
    public final long[] stageNs = new long[5];

    /** Electrical steps run (/elnlab mnastats). */
    long steps;
    /** Matrix rebuilds of every SubSystem and their time (ns), running totals: SubSystems broken since still count. */
    long rebuilds, rebuildNanos;
    /** Low-rank updates applied instead of rebuilds (SubSystem.lowRank), and the changes that rebuilt instead, by why. */
    long lowRankUpdates;
    final Map<String, Integer> lowRankFallbacks = new TreeMap<>();

    public void step() {
        steps++;
        long t = System.nanoTime(), t1;
        generate();
        // (a right-hand side kept by solve lives only within this pre-step: states and gate outputs moved since)
        for (SubSystem s : systems) s.dropKeptI();
        stageNs[0] += (t1 = System.nanoTime()) - t;
        t = t1;
        for (int idx = 0; idx < interSystemOverSampling; idx++) {
            for (IRootSystemPreStepProcess p : processPre) {
                p.rootSystemPreStepProcess();
            }
        }
        stageNs[1] += (t1 = System.nanoTime()) - t;
        t = t1;
        for (SubSystem s : systems) {
            s.stepCalc();
        }
        stageNs[2] += (t1 = System.nanoTime()) - t;
        t = t1;
        for (SubSystem s : systems) {
            s.stepFlush();
        }
        stageNs[3] += (t1 = System.nanoTime()) - t;
        t = t1;
        for (ISubSystemProcessFlush p : processF) {
            p.simProcessFlush();
        }
        stageNs[4] += System.nanoTime() - t;
    }

    /** What /elnlab mnastats saw at its last call: the steps, the stage times, each SubSystem's rebuilds and their time. */
    private long statsSteps, statsRebuilds, statsRebuildNanos, statsLowRank;
    private final long[] statsStageNs = new long[5];
    private final Map<SubSystem, long[]> statsSeen = new WeakHashMap<>();
    /** Set by the first mnastats call: SubSystems note what invalidates their matrix (a stack walk per rebuild). */
    static volatile boolean traceDirty;

    /**
     * /elnlab mnastats: the SubSystems by size, the pre-step processes by kind, and since the last call the stage times
     * and matrix rebuilds per step, with the SubSystems that rebuilt most (a component changed every step: a
     * resistor's setR, a switch). Call it twice some seconds apart.
     */
    public List<String> costReport() {
        List<String> out = new ArrayList<>();
        int[] bySize = new int[4];
        int states = 0;
        for (SubSystem s : systems) {
            int n = s.states.size();
            states += n;
            bySize[n <= 4 ? 0 : n <= 10 ? 1 : n <= 30 ? 2 : 3]++;
        }
        out.add(String.format("%d SubSystems, %d states (1-4: %d, 5-10: %d, 11-30: %d, 31+: %d)", systems.size(), states,
            bySize[0], bySize[1], bySize[2], bySize[3]));
        Map<String, Integer> kinds = new TreeMap<>();
        for (IRootSystemPreStepProcess p : processPre) kinds.merge(kindName(p), 1, Integer::sum);
        out.add(processPre.size() + " pre-step processes, each run " + interSystemOverSampling + " times a step: " + kinds);
        long n = steps - statsSteps;
        if (statsSteps > 0 && n > 0) {
            String[] names = {"generate", "pre-step", "stepCalc", "flush", "line flush"};
            StringBuilder b = new StringBuilder("over the last " + n + " steps, ms a step:");
            for (int k = 0; k < 5; k++) b.append(String.format(" %s %.3f", names[k], (stageNs[k] - statsStageNs[k]) / 1e6 / n));
            out.add(b.toString());
            List<long[]> rebuilt = new ArrayList<>();   // {index, rebuilds, ns}
            for (int i = 0; i < systems.size(); i++) {
                SubSystem s = systems.get(i);
                long[] seen = statsSeen.getOrDefault(s, new long[2]);
                long r = s.rebuildCount - seen[0], ns = s.rebuildNanos - seen[1];
                if (r > 0) rebuilt.add(new long[]{i, r, ns});
            }
            out.add(String.format("matrix rebuilds: %.2f a step, %.3f ms a step (SubSystems broken since included); %d of the SubSystems now rebuilt",
                (double) (rebuilds - statsRebuilds) / n, (rebuildNanos - statsRebuildNanos) / 1e6 / n, rebuilt.size()));
            out.add(String.format("low-rank updates instead: %.2f a step; changes that rebuilt instead, since the last call: %s",
                (double) (lowRankUpdates - statsLowRank) / n, lowRankFallbacks));
            rebuilt.sort((x, y) -> Long.compare(y[2], x[2]));
            for (long[] r : rebuilt.subList(0, Math.min(10, rebuilt.size()))) {
                SubSystem s = systems.get((int) r[0]);
                Map<String, Integer> comps = new TreeMap<>();
                for (Component c : s.component) comps.merge(kindName(c), 1, Integer::sum);
                out.add(String.format("  %d states: %.2f rebuilds a step, %.3f ms a step; %s", s.states.size(), (double) r[1] / n, r[2] / 1e6 / n, comps));
                if (s.dirtyCauses != null) {
                    s.dirtyCauses.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(4)
                        .forEach(e -> out.add(String.format("      %.2f a step from %s", (double) e.getValue() / n, e.getKey())));
                }
            }
        } else {
            out.add("call again in some seconds for the times and rebuilds since now");
        }
        statsSteps = steps;
        statsRebuilds = rebuilds;
        statsRebuildNanos = rebuildNanos;
        statsLowRank = lowRankUpdates;
        lowRankFallbacks.clear();
        System.arraycopy(stageNs, 0, statsStageNs, 0, 5);
        statsSeen.clear();
        for (SubSystem s : systems) {
            statsSeen.put(s, new long[]{s.rebuildCount, s.rebuildNanos});
            s.dirtyCauses = null;
        }
        traceDirty = true;
        return out;
    }

    /** A class's simple name; for a lambda or an anonymous class, the class it is written in, "(lambda)" or "(anonymous)". */
    static String kindName(Object o) {
        String name = o.getClass().getName();
        int lambda = name.indexOf("$$Lambda");
        if (lambda >= 0) return name.substring(name.lastIndexOf('.', lambda) + 1, lambda) + " (lambda)";
        if (o.getClass().isAnonymousClass()) {
            Class<?> outer = o.getClass().getEnclosingClass();
            return (outer == null ? "?" : outer.getSimpleName()) + " (anonymous)";
        }
        return o.getClass().getSimpleName();
    }

    private void buildSubSystem(State root) {
        Set<Component> componentSet = new java.util.LinkedHashSet<Component>();
        Set<State> stateSet = new java.util.LinkedHashSet<State>();

        LinkedList<State> roots = new LinkedList<State>();
        roots.push(root);
        buildSubSystem(roots, componentSet, stateSet);

        addComponents.removeAll(componentSet);
        addStates.removeAll(stateSet);

        SubSystem subSystem = new SubSystem(this, dt);
        subSystem.addState(stateSet);
        subSystem.addComponent(componentSet);

        systems.add(subSystem);
    }

    private void buildSubSystem(LinkedList<State> roots, Set<Component> componentSet, Set<State> stateSet) {
        boolean privateSystem = roots.getFirst().isPrivateSubSystem();

        Set<State> found = new HashSet<>(roots);   // explored or waiting in roots

        while (!roots.isEmpty()) {
            State sExplored = roots.pollFirst();
            stateSet.add(sExplored);

            for (Component c : sExplored.getConnectedComponentsNotAbstracted()) {
                if (componentSet.contains(c)) continue;
                // full: cut here, unless both ends are in already (it would couple the SubSystem to itself)
                if (!privateSystem && found.size() > maxSubSystemSize && c.canBeReplacedByInterSystem()
                    && !found.containsAll(Arrays.asList(c.getConnectedStates()))) continue;
                boolean noGo = false;
                for (State sNext : c.getConnectedStates()) {
                    if (sNext == null) continue;
                    if (sNext.getSubSystem() != null) {
                        noGo = true;
                        break;
                    }
                    if (sNext.isPrivateSubSystem() != privateSystem) {
                        noGo = true;
                        break;
                    }
                }

                if (noGo) continue;
                componentSet.add(c);
                for (State sNext : c.getConnectedStates()) {
                    if (sNext == null) continue;
                    if (found.add(sNext)) roots.addLast(sNext);
                }
            }
            //roots = rootsNext;
        }
    }/*
		
		private void buildSubSystem(State root,boolean withInterSystem, Set<Component> componentSet, Set<State> stateSet) {
		if (stateSet.size() > maxSubSystemSize) {
			return;
		}
		if (stateSet.contains(root) || findSubSystemWith(root) != null) return;
		stateSet.add(root);
		for (Component c : root.getConnectedComponents()) {
			if (withInterSystem == false && c.canBeReplacedByInterSystem()) continue;
			if (componentSet.contains(c)) continue;
			boolean noGo = false;
			for (State s : c.getConnectedStates()) {
				if (s == null) continue;
				if (s.getSubSystem() != null) {
					noGo = true;
					break;
				}
			}
			if (noGo) continue;
			componentSet.add(c);
			for (State s : c.getConnectedStates()) {
				if (s == null) continue;
				buildSubSystem(s, withInterSystem, componentSet, stateSet);
			}
		}
		}
		*/

    private SubSystem findSubSystemWith(State state) {
        for (SubSystem s : systems) {
            if (s.containe(state)) return s;
        }

        return null;
    }

    public void breakSystems(SubSystem sub) {
        if (sub.breakSystem()) {
            for (SubSystem s : sub.interSystemConnectivity) {
                breakSystems(s);
            }
        }
    }

    public static void main(String[] args) {
        RootSystem s = new RootSystem(0.1, 1);

        VoltageState n1, n2;
        VoltageSource u1;
        Resistor r1, r2;

        s.addState(n1 = new VoltageState());
        s.addState(n2 = new VoltageState());

        s.addComponent((u1 = new VoltageSource("")).setU(1).connectTo(n1, null));

        s.addComponent((r1 = new Resistor()).setR(10).connectTo(n1, n2));
        s.addComponent((r2 = new Resistor()).setR(20).connectTo(n2, null));

        VoltageState n11, n12;
        VoltageSource u11;
        Resistor r11, r12, r13;

        s.addState(n11 = new VoltageState());
        s.addState(n12 = new VoltageState());

        s.addComponent((u11 = new VoltageSource("")).setU(1).connectTo(n11, null));

        s.addComponent((r11 = new Resistor()).setR(10).connectTo(n11, n12));
        s.addComponent((r12 = new Resistor()).setR(30).connectTo(n12, null));

        InterSystem i01;

        s.addComponent((i01 = new InterSystem()).setR(10).connectTo(n2, n12));

        for (int i = 0; i < 50; i++) {
            s.step();
        }

        s.addComponent((r13 = new Resistor()).setR(30).connectTo(n12, null));

        for (int i = 0; i < 50; i++) {
            s.step();
        }

        s.step();
    }

    /** The sub-systems (read-only use: /elnlab netdump). */
    public List<SubSystem> systems() {
        return java.util.Collections.unmodifiableList(systems);
    }

    public int getSubSystemCount() {
        return systems.size();
    }

    /** {sub-systems, states solved (after line simplification), lines, states inside lines}: for the cable benchmark. */
    public int[] stats() {
        int states = 0, lines = 0, inLines = 0;
        for (SubSystem s : systems) states += s.states.size();
        for (ISubSystemProcessFlush p : processF)
            if (p instanceof mods.eln.sim.mna.component.Line l) {
                lines++;
                inLines += l.states.size();
            }
        return new int[]{systems.size(), states, lines, inLines, processPre.size()};
    }

    public void addProcess(ISubSystemProcessFlush p) {
        processF.add(p);
    }

    public void removeProcess(ISubSystemProcessFlush p) {
        processF.remove(p);
    }

    public void addProcess(IRootSystemPreStepProcess p) {
        processPre.add(p);
    }

    public void removeProcess(IRootSystemPreStepProcess p) {
        processPre.remove(p);
    }

    public boolean isRegistred(ElectricalLoad load) {
        return load.getSubSystem() != null || addStates.contains(load);
    }
}

//TODO: garbadge collector
//TODO: ghost suprresion
