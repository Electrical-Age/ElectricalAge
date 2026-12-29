package mods.eln.fluid;

import mods.eln.misc.Utils;
import mods.eln.sim.IProcess;
import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidEdge;
import mods.eln.sim.fluid.FluidNetwork;
import mods.eln.sim.fluid.FluidNode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The fluid devices in the simulation (notes/pipes/DESIGN.md phase 2), stepped once per tick as one of the simulator's
 * slow processes. Two ports couple when they sit on neighbouring blocks, open on the faces that touch, at the same
 * spot on that face, in the same level: a boiler set on a turbine feeds it. Devices join and leave with their EA node (connectJob / disconnectJob; the Tank Loading Station with its docked cart), so
 * a node Stasis keeps frozen is out of its network; the networks are rebuilt when that set changes.
 */
public final class FluidWorld implements IProcess {
    /**
     * A coupling's counter-current exchange across a horizontal face per unit of its conductance (Network.Edge.exchange /
     * k; k is the world's, the core's stream conductance being rho k / mu). Baughn's Large Boiler and its 9-block alloy
     * riser (k 1.2e-11: half the run and the boiler's port in series) drain ~1.1 g/s of water through it, three times
     * what the riser's bare walls condense (0.37 g/s); a sealed iron pipe on a tank's top (k 2.2e-11) ~2 g/s.
     */
    static final double EXCHANGE_PER_K = 10;   // (fluidcore's ReplayTest.EXCHANGE_PER_K repeats it)

    public static final FluidWorld INSTANCE = new FluidWorld();

    private final Set<FluidDevice> devices = new LinkedHashSet<>();
    private final List<FluidNetwork> networks = new ArrayList<>();
    private final List<FluidDevice.Vent> vents = new ArrayList<>();
    private final List<FluidDevice.Link> links = new ArrayList<>();
    private final List<FluidDevice.Flow> flows = new ArrayList<>();
    /** Pipe runs lumped into one node each (DESIGN.md section 5): lump -> its members, and member -> lump. */
    private final Map<FluidNode, List<FluidNode>> lumps = new IdentityHashMap<>();
    private final Map<FluidNode, FluidNode> lumpOf = new IdentityHashMap<>();
    /** Lumps handed back to their pieces for editing since the last step (handBack): the pieces are the authority until then. */
    private final Set<FluidNode> handedBack = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean dirty;

    private FluidWorld() {
    }

    public static void add(FluidDevice d) {
        if (INSTANCE.devices.add(d)) INSTANCE.dirty = true;
    }

    public static void remove(FluidDevice d) {
        if (INSTANCE.devices.remove(d)) INSTANCE.dirty = true;
    }

    /** A device's ports changed (a pipe laid or taken out): rebuild the networks. */
    public static void changed(FluidDevice d) {
        INSTANCE.dirty = true;
    }

    /** Server start and stop: forget everything (the simulator's process list is cleared too). */
    public static FluidWorld reset() {
        INSTANCE.devices.clear();
        for (FluidNetwork n : INSTANCE.networks) n.abandon();
        INSTANCE.networks.clear();
        INSTANCE.vents.clear();
        INSTANCE.links.clear();
        INSTANCE.flows.clear();
        INSTANCE.airs.clear();
        INSTANCE.lumps.clear();
        INSTANCE.lumpOf.clear();
        INSTANCE.handedBack.clear();
        INSTANCE.dirty = false;
        INSTANCE.slowAt.clear();
        INSTANCE.heavyAt.clear();
        INSTANCE.heavyNote.clear();
        INSTANCE.overBudgetLogged.clear();
        INSTANCE.wallNanos = INSTANCE.wallTicks = INSTANCE.pooledTicks = INSTANCE.beginNanos = INSTANCE.solveNanos = INSTANCE.piecesNanos = INSTANCE.devicesNanos = 0;
        java.util.Arrays.fill(INSTANCE.recent, 0);
        return INSTANCE;
    }

    /** For tests and meters: the network a node is in (null if none). */
    public static FluidNetwork networkOf(FluidNode n) {
        INSTANCE.rebuildIfDirty();
        n = INSTANCE.lumpOf.getOrDefault(n, n);
        for (FluidNetwork net : INSTANCE.networks) if (net.nodes.contains(n)) return net;
        return null;
    }

    private final java.util.Set<FluidNode> burstThisStep = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    /** Is n (a node of a network, as edgesOf gives them) a run of pipe: a lump of pieces, or a lone piece? */
    public static boolean isPipeRun(FluidNode n) {
        return n.lumpable || INSTANCE.lumps.containsKey(n);
    }

    /** A run that burst less than this long ago (ticks) is venting through its crack: its other pieces hold. */
    public static final long BURST_QUIET = 20 * 30;

    /**
     * May this piece of pipe burst now? One per run per step, and not while the run is venting from a burst in the last
     * BURST_QUIET ticks (AdventurAgent: a whole run burst piece by piece while the first crack let the pressure down).
     */
    public static boolean claimBurst(FluidNode piece, long now) {
        FluidNode lump = INSTANCE.lumpOf.getOrDefault(piece, piece);
        var members = INSTANCE.lumps.get(lump);
        for (FluidNode m : members == null ? List.of(piece) : members) if (now - m.burstTick < BURST_QUIET) return false;
        if (!INSTANCE.burstThisStep.add(lump)) return false;
        piece.burstTick = now;
        return true;
    }

    /** The node standing for a piece of pipe this step (its run's lump), or the node itself. */
    public static FluidNode nodeFor(FluidNode n) {
        INSTANCE.rebuildIfDirty();
        return INSTANCE.lumpOf.getOrDefault(n, n);
    }

    /**
     * Write a run's lump back into its pieces now (before saving a piece whose run changed since the step); not a run
     * handed back for editing since the step (handBack), whose pieces hold it now (its lump is stale).
     */
    public static void writeBackOf(FluidNode piece) {
        FluidNode lump = INSTANCE.lumpOf.get(piece);
        if (lump == null || INSTANCE.handedBack.contains(lump)) return;
        for (FluidNode m : INSTANCE.lumps.get(lump)) {
            m.takeShareOf(lump, m.volume / lump.volume);
        }
    }

    /**
     * Write a run's lump back into its pieces before editing them between steps (a pipe cut for a junction): a rebuild
     * before the next step then keeps the pieces as edited, where it would otherwise write the run's lump over them (a
     * later write into that lump before the step is lost at a rebuild).
     */
    public static void handBack(FluidNode piece) {
        writeBackOf(piece);
        FluidNode lump = INSTANCE.lumpOf.get(piece);
        if (lump != null) INSTANCE.handedBack.add(lump);
    }

    /**
     * The edges at a node this step (its ports' couplings, links and vents), without prescribed flows (flowsOf): callers
     * ask whether a node is piped, or sum what its pipes carried, and a device's own source is neither.
     */
    public static List<FluidEdge> edgesOf(FluidNode n) {
        return edgesOf(n, false);
    }

    /** The prescribed flows (FluidDevice.Flow's edges, FluidEdge.Kind.FLOW) at a node this step. */
    public static List<FluidEdge> flowsOf(FluidNode n) {
        return edgesOf(n, true);
    }

    private static List<FluidEdge> edgesOf(FluidNode n, boolean flows) {
        List<FluidEdge> out = new ArrayList<>();
        FluidNetwork net = networkOf(n);
        n = INSTANCE.lumpOf.getOrDefault(n, n);
        if (net != null)
            for (FluidEdge e : net.edges) if ((e.a == n || e.b == n) && (e.kind == FluidEdge.Kind.FLOW) == flows) out.add(e);
        return out;
    }

    /** /elnlab fluidstats: every network by its stepping cost, with where one of its devices is. */
    public static List<String> stats() {
        return stats(null);
    }

    /** The same with only these networks listed (null: all); the first line is about all of them either way. */
    public static List<String> stats(java.util.Collection<FluidNetwork> only) {
        INSTANCE.rebuildIfDirty();
        List<FluidNetwork> ns = new ArrayList<>(INSTANCE.networks);
        ns.sort((x, y) -> Long.compare(y.nanos, x.nanos));
        long total = 0, steps = 0;
        double workers = 0;
        int bg = 0;
        for (FluidNetwork n : ns) {
            total += n.nanos;
            steps = Math.max(steps, n.steps);
            workers += n.backgroundNanosPerTick();
            if (n.background()) bg++;
        }
        List<String> out = new ArrayList<>();
        // (what the server thread waits for, the networks' own time on whichever thread, and the background workers'
        // share: off the server thread still costs, Baughn 1575818571764858992)
        long sum = 0, max = 0;
        int counted = 0;
        for (long r : INSTANCE.recent) {
            if (r == 0) continue;
            sum += r;
            max = Math.max(max, r);
            counted++;
        }
        double wt = Math.max(1, INSTANCE.wallTicks) * 1e6;
        // (preparing: also applying and loading the background networks' steps; applying: also the stall and budget marks)
        String spike = mods.eln.sim.fluid.SpikeCapture.SHARED.enabled()
            ? String.format("; spike capture: %d written, %d dropped", mods.eln.sim.fluid.SpikeCapture.SHARED.written(), mods.eln.sim.fluid.SpikeCapture.SHARED.dropped())
            : "";
        out.add(String.format("%d networks; the server thread spends %.3f ms/tick on them since the server started (preparing %.3f, solving %.3f, applying %.3f; last %d ticks: %.3f, "
                + "worst %.3f), and besides %.3f sharing the runs out to their pieces and %.3f in the devices' own steps; solving on %d threads "
                + "(%.0f%% of ticks; else alone); their own time since they were built %.3f ms/tick in all; %.3f ms/tick on the background workers (%d networks there now)%s",
            ns.size(), INSTANCE.wallNanos / wt, INSTANCE.beginNanos / wt, INSTANCE.solveNanos / wt,
            (INSTANCE.wallNanos - INSTANCE.beginNanos - INSTANCE.solveNanos) / wt, counted, counted == 0 ? 0 : sum / 1e6 / counted, max / 1e6,
            INSTANCE.piecesNanos / wt, INSTANCE.devicesNanos / wt, mods.eln.sim.fluid.CoreStep.threads(), INSTANCE.wallTicks == 0 ? 0 : 100.0 * INSTANCE.pooledTicks / INSTANCE.wallTicks,
            steps == 0 ? 0 : total / 1e6 / steps, workers / 1e6, bg, spike));
        for (FluidNetwork n : ns) {
            if (only != null && !only.contains(n)) continue;
            String where = "?";
            outer:
            for (FluidDevice d : INSTANCE.devices)
                for (FluidDevice.FluidPort p : d.fluidPorts())
                    if (n.nodes.contains(nodeFor(p.node()))) {
                        where = d.getClass().getSimpleName() + " " + net.minecraft.core.BlockPos.of(p.pos()).toShortString();
                        break outer;
                    }
            out.add(n.stats() + "; " + where);
        }
        return out;
    }

    /**
     * What the networks' ticks cost the server thread (ns of wall time, prepare to apply, since the server started), over
     * how many ticks, how many of those were solved on several threads, and the last ticks' wall times (stats: the
     * threads hide the networks' own time from the server thread's profile; Baughn 1575818571764858992).
     */
    private long wallNanos, wallTicks, pooledTicks;
    /** Of wallNanos: preparing the networks (one by one) and waiting for their solves (together); the rest applies them. */
    private long beginNanos, solveNanos;
    /** Beside wallNanos: writing the runs back into their pieces, and the devices' beforeFluidStep and afterFluidStep. */
    private long piecesNanos, devicesNanos;
    private final long[] recent = new long[200];

    /** A network stalled this long (s: its steps covering under half the tick) is called out in Jade. */
    static final double STUCK_SECONDS = 2;

    /** Blocks (BlockPos.asLong) of stuck networks whose step last ran out of its time, and when (ms): Jade calls it out. */
    private final Map<Long, Long> slowAt = new java.util.concurrent.ConcurrentHashMap<>();
    /** Blocks of networks stepped in the background, and when they were last marked (ms) and how (heavyNote). */
    private final Map<Long, Long> heavyAt = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<Long, String> heavyNote = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<FluidNetwork, Long> heavyMarked = new java.util.WeakHashMap<>();

    /**
     * Is the fluid network at this block stepped in the background (Baughn 1574029078598778991: called out in Jade too)?
     * Its note, e.g. "it updates every 4 ticks", or null.
     */
    public static String heavyAt(long pos) {
        Long t = INSTANCE.heavyAt.get(pos);
        if (t == null) return null;
        if (System.currentTimeMillis() - t < 5_000) return INSTANCE.heavyNote.get(pos);
        INSTANCE.heavyAt.remove(pos);
        INSTANCE.heavyNote.remove(pos);
        return null;
    }

    /**
     * Did the fluid network at this block run out of its step time in the last few seconds (Baughn 1573807986227544245:
     * "Solver failed: Call Baughn" at the top of the Jade readout)?
     */
    public static boolean solverFailedAt(long pos) {
        Long t = INSTANCE.slowAt.get(pos);
        if (t == null) return false;
        if (System.currentTimeMillis() - t < 5_000) return true;
        INSTANCE.slowAt.remove(pos);
        return false;
    }

    /** The device whose port uses network node n, and where (for a warning about n), or null. */
    public static String whereIs(FluidNode n) {
        for (FluidDevice d : INSTANCE.devices)
            for (FluidDevice.FluidPort p : d.fluidPorts())
                if (nodeFor(p.node()) == n || p.node() == n) return d.getClass().getSimpleName() + " " + BlockPos.of(p.pos()).toShortString();
        return null;
    }

    /** Where the devices on these nodes (a network's) are. */
    public static mods.eln.sim.fluid.SpikeRing.Place placeOf(List<FluidNode> nodes) {
        java.util.Set<FluidNode> in = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        in.addAll(nodes);
        Object level = null;
        java.util.stream.LongStream.Builder at = java.util.stream.LongStream.builder();
        for (FluidDevice d : INSTANCE.devices)
            for (FluidDevice.FluidPort p : d.fluidPorts())
                if (in.contains(nodeFor(p.node()))) {
                    level = d.fluidLevel();
                    at.add(p.pos());
                }
        return new mods.eln.sim.fluid.SpikeRing.Place(level, at.build().distinct().toArray());
    }

    /** The networks with a device's port on one of these blocks of a level, each whole. */
    public static List<FluidNetwork> networksAt(Object level, java.util.function.LongPredicate in) {
        INSTANCE.rebuildIfDirty();
        java.util.Set<FluidNode> touched = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (FluidDevice d : INSTANCE.devices)
            if (level.equals(d.fluidLevel()))
                for (FluidDevice.FluidPort p : d.fluidPorts()) if (in.test(p.pos())) touched.add(nodeFor(p.node()));
        List<FluidNetwork> out = new ArrayList<>();
        for (FluidNetwork n : INSTANCE.networks)
            for (FluidNode x : n.nodes)
                if (touched.contains(x)) {
                    out.add(n);
                    break;
                }
        return out;
    }

    /** A network's nodes by name (the devices or pipe pieces each stands for), in the order of its dump. */
    public static List<String> nodeNames(FluidNetwork net) {
        FluidNames names = new FluidNames(INSTANCE.devices);
        List<String> out = new ArrayList<>();
        for (FluidNode n : net.nodes) {
            List<String> ms = new ArrayList<>();
            for (FluidNode m : INSTANCE.lumps.getOrDefault(n, names.named(n) ? List.of(n) : List.of())) ms.add(names.of(m));
            out.add(ms.isEmpty() ? "air" : sortedJoin(ms));
        }
        return out;
    }

    /** When running out of step time was last logged near each place (ms), so a stiff network says so once a minute
     *  (by place: a stiff network is often rebuilt every few seconds). */
    private final Map<String, Long> overBudgetLogged = new HashMap<>();
    private final Map<FluidNetwork, Long> overBudgetAsked = new java.util.WeakHashMap<>();

    /** A network's step ran out of its time (Network.MAX_STEP_NANOS): log where, once a minute. */
    private void overBudget(FluidNetwork n) {
        if (n.background() && n.span() <= 1) return;   // (keeping up a tick at a time: nothing to warn of)
        // (once a second a network: finding where walks the devices, and a background network comes here every tick)
        long now = System.currentTimeMillis();
        Long asked = overBudgetAsked.get(n);
        if (asked != null && now - asked < 1_000) return;
        overBudgetAsked.put(n, now);
        String where = where(n, now, false);
        Long last = overBudgetLogged.get(where);
        if (last != null && now - last < 60_000) return;
        if (overBudgetLogged.size() > 256) overBudgetLogged.clear();
        overBudgetLogged.put(where, now);
        if (n.background())
            mods.eln.Eln.LOG.warn("[fluidcore] a network of {} nodes is too heavy for the server thread ({} ms a step): it runs in the background, near {}",
                n.nodes.size(), Math.round(n.lastStepMs()), where);
        else
            mods.eln.Eln.LOG.warn("[fluidcore] a network of {} nodes ran out of its step time ({} ms) and runs slow, near {}",
                n.nodes.size(), mods.eln.fluidcore.Network.MAX_STEP_NANOS / 1_000_000, where);
    }

    /**
     * A device of n and its port's block ("?" for none); with mark, every port block of n's devices goes into slowAt
     * (now), for Jade. Without, it stops at the first.
     */
    private String where(FluidNetwork n, long now, boolean mark) {
        String where = "?";
        java.util.Set<FluidNode> in = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        in.addAll(n.nodes);
        for (FluidDevice d : devices)
            for (FluidDevice.FluidPort p : d.fluidPorts())
                if (in.contains(nodeFor(p.node()))) {
                    if (where.equals("?")) where = d.getClass().getSimpleName() + " " + BlockPos.of(p.pos()).toShortString();
                    if (!mark) return where;
                    slowAt.put(p.pos(), now);
                }
        return where;
    }

    /**
     * A network stalled STUCK_SECONDS (its steps covering under half the tick: over its time, or its solves failing)
     * marks its blocks for Jade's "SOLVER FAILED" (Baughn 1573807986227544245); a healthy one over its time for a
     * moment isn't (AdventurAgent saw Dysnomia's plant flagged after a restart).
     */
    private void markIfStuck(FluidNetwork n) {
        if (n.background()) {
            // (once a second: marking walks every device)
            long now = System.currentTimeMillis();
            Long last = heavyMarked.get(n);
            if (last == null || now - last >= 1_000) {
                heavyMarked.put(n, now);
                if (heavyAt.size() > 4096) {
                    heavyAt.values().removeIf(t -> now - t > 5_000);
                    heavyNote.keySet().retainAll(heavyAt.keySet());
                }
                String note = n.span() > 1 ? mods.eln.i18n.I18N.tr("Heavy pipe network (updates every %1$ ticks)", n.span())
                    : mods.eln.i18n.I18N.tr("Heavy pipe network (background)");
                java.util.Set<FluidNode> in = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
                in.addAll(n.nodes);
                for (FluidDevice d : devices)
                    for (FluidDevice.FluidPort p : d.fluidPorts())
                        if (in.contains(nodeFor(p.node()))) {
                            heavyAt.put(p.pos(), now);
                            heavyNote.put(p.pos(), note);
                        }
            }
        }
        double stall = 0;
        for (FluidNode x : n.nodes) stall = Math.max(stall, x.stallNow);
        if (stall < STUCK_SECONDS) return;
        long now = System.currentTimeMillis();
        if (slowAt.size() > 4096) slowAt.values().removeIf(t -> now - t > 5_000);
        where(n, now, true);
    }

    /** A network's progress after a step (CoreStep), onto its nodes and their runs' pieces (FluidNode.stallNow). */
    public static void recordProgress(List<FluidNode> nodes, double stall, double dropped) {
        for (FluidNode n : nodes) {
            List<FluidNode> pieces = INSTANCE.lumps.get(n);
            if (pieces != null) for (FluidNode p : pieces) progress(p, stall, dropped);
            progress(n, stall, dropped);
        }
    }

    /** Wall heat a replaced core still owed a node's devices (CoreStep): kept on the node, a run's on its pieces. */
    public static void carryWall(FluidNode n, double joules) {
        List<FluidNode> pieces = INSTANCE.lumps.get(n);
        if (pieces == null || pieces.isEmpty()) n.wallCarry += joules;
        else for (FluidNode p : pieces) p.wallCarry += joules / pieces.size();
    }

    /** The wall heat carried for a node and its run's pieces, taken (J). */
    public static double takeWallCarry(FluidNode n) {
        double j = n.wallCarry;
        n.wallCarry = 0;
        List<FluidNode> pieces = INSTANCE.lumps.get(n);
        if (pieces != null) for (FluidNode p : pieces) {
            j += p.wallCarry;
            p.wallCarry = 0;
        }
        return j;
    }

    /** A network's count of heavy steps (CoreStep), onto its nodes and their runs' pieces. */
    public static void recordSlow(List<FluidNode> nodes, int count) {
        for (FluidNode n : nodes) {
            List<FluidNode> pieces = INSTANCE.lumps.get(n);
            if (pieces != null) for (FluidNode p : pieces) p.slowSteps = count;
            n.slowSteps = count;
        }
    }

    private static void progress(FluidNode n, double stall, double dropped) {
        n.stallNow = stall;
        n.longestStall = Math.max(n.longestStall, stall);
        n.droppedTime += dropped;
    }

    /** How many pieces n's run is made of (1 for a node in no run with others). */
    public static int runSize(FluidNode n) {
        INSTANCE.rebuildIfDirty();
        FluidNode lump = INSTANCE.lumpOf.get(n);
        List<FluidNode> ms = lump == null ? null : INSTANCE.lumps.get(lump);
        return ms == null ? 1 : ms.size();
    }

    @Override
    public void process(double time) {
        rebuildIfDirty();
        // (over a copy: a device may fail in its step, and its explosion take others out of the set: a lab server
        // crashed on a ConcurrentModificationException when a steam turbine's casing burst; the ones gone are skipped)
        List<FluidDevice> stepping = new ArrayList<>(devices);
        long before = System.nanoTime();
        for (FluidDevice d : stepping) if (devices.contains(d)) d.beforeFluidStep(time);
        devicesNanos += System.nanoTime() - before;
        rebuildIfDirty();   // (what a device changed in its own step joins now, before the networks step)
        // a run's wall: its pieces' heat links summed, at their mean wall temperature
        for (var e : lumps.entrySet()) {
            double ua = 0, uat = 0;
            for (FluidNode m : e.getValue()) {
                ua += m.wallUA;
                uat += m.wallUA * m.wallT;
            }
            e.getKey().wallUA = ua;
            e.getKey().wallT = ua > 0 ? uat / ua : 0;
        }
        refreshAir();
        for (FluidDevice.Vent v : vents) {
            v.edge.open = v.open;
            v.edge.boost = v.boost;
            if (v.edge.kind == FluidEdge.Kind.REGULATOR) v.edge.setPa = v.setPa;   // (a safety valve's slider)
        }
        for (FluidDevice.Link l : links) {
            l.edge.open = l.open;
            if (l.exchangeEdge != null) l.exchangeEdge.open = l.open;
            l.edge.boost = l.boost;
            l.edge.speed = l.speed;
            l.edge.qMax = l.qMax;
            l.edge.h0 = l.h0;
            l.edge.gas = l.gas;
            l.edge.anyPhase = l.anyPhase;
            l.edge.drop = l.drop;
            l.edge.conductance = l.conductance;
            l.edge.setPa = l.setPa;
            l.edge.relief = l.relief;
        }
        for (FluidDevice.Flow f : flows) settings(f);
        // every network's tick: prepared here, solved all at once (CoreStep.solveAll: on the fluid threads, this one among
        // them), applied here in the list's order. Networks share no node or edge, so the result is as one by one.
        long wall0 = System.nanoTime();
        List<FluidNetwork> solving = new ArrayList<>();
        boolean pooled;
        long wall1, wall2;
        inStep = true;
        try {
            for (FluidNetwork n : networks) if (n.begin(time)) solving.add(n);
            wall1 = System.nanoTime();
            pooled = mods.eln.sim.fluid.CoreStep.solveAll(solving);
            wall2 = System.nanoTime();
            for (FluidNetwork n : networks) {
                n.finish();
                if (n.overBudget()) overBudget(n);
                markIfStuck(n);
            }
        } finally {
            inStep = false;
        }
        beginNanos += wall1 - wall0;
        solveNanos += wall2 - wall1;
        long wall = System.nanoTime() - wall0;
        wallNanos += wall;
        wallTicks++;
        if (pooled) pooledTicks++;
        recent[(int) (wallTicks % recent.length)] = wall;
        // (what each flow moved, onto its device's Flow at once)
        for (FluidDevice.Flow f : flows) {
            f.delivered = f.edge.flow;
            f.deliveredW = f.edge.fEnthalpy;
            if (f.edge.fSpecies != null) {
                if (f.deliveredSpecies == null || f.deliveredSpecies.length != f.edge.fSpecies.length) f.deliveredSpecies = new double[f.edge.fSpecies.length];
                System.arraycopy(f.edge.fSpecies, 0, f.deliveredSpecies, 0, f.edge.fSpecies.length);
            }
        }
        // (what reads this step's edges from here on, the traces and the devices' afterFluidStep, reads them: a rebuild one
        // of them asks for (a steam turbine's carry-over looks its edges up, which rebuilt a network a test beside it had
        // marked dirty) would hand the rest new edges with no flow yet, and a breather booked no air; it waits for the next
        // tick, as during the step)
        inStep = true;
        try {
            if (traceSteps > 0 && traceNode != null) trace();
            if (scanSteps > 0) scan();
            if (watchAll) watch();
            long pieces = System.nanoTime();
            writeBack(false);
            long after = System.nanoTime();
            piecesNanos += after - pieces;
            handedBack.clear();
            burstThisStep.clear();
            for (FluidDevice d : stepping) if (devices.contains(d)) d.afterFluidStep(time);
            devicesNanos += System.nanoTime() - after;
        } finally {
            inStep = false;
        }
    }

    /** Keep a rolling record of every node's step-to-step flips (the GameTest harness's limit-cycle check). */
    public static boolean watchAll;
    /** Per node: {P(t-1), P(t-2), flip history bits (1: it turned back by over 0.05 bar that step), the step last seen}. */
    private static final Map<FluidNode, double[]> watched = new IdentityHashMap<>();
    private static long watchStep;

    private void watch() {
        watchStep++;
        // (nodes of removed devices: dropped once they have been gone 100 steps)
        if (watchStep % 100 == 0) watched.values().removeIf(r -> r[3] < watchStep - 100);
        for (FluidNetwork net : networks)
            for (FluidNode n : net.nodes) {
                if (n.fixed) continue;
                double p = n.P();
                double[] r = watched.computeIfAbsent(n, k -> new double[]{Double.NaN, Double.NaN, 0, 0});
                long bits = (long) r[2] << 1;
                if (!Double.isNaN(r[1])) {
                    double d1 = p - r[0], d0 = r[0] - r[1];
                    if (d1 * d0 < 0 && Math.abs(d1) > 5e3 && Math.abs(d0) > 5e3) bits |= 1;
                }
                r[2] = bits & 0xFFFFF;
                r[1] = r[0];
                r[0] = p;
                r[3] = watchStep;
            }
    }

    /** How many of a node's (its run's) last 20 steps it flipped, while watchAll. */
    public static int recentFlips(FluidNode n) {
        double[] r = watched.get(nodeFor(n));
        return r == null ? 0 : Long.bitCount((long) r[2]);
    }

    /** Is a rebuild pending (a device joined, left or changed since the networks were built)? */
    public static boolean dirty() {
        return INSTANCE.dirty;
    }

    /**
     * The networks as built (without rebuilding), canonical: per run of lumped pieces its pieces; per network its nodes
     * (a run as its pieces; its air nodes, of no device, left out) and its edges (ends, kind, conductance to 9 digits),
     * by FluidNames; sorted. Only lines with a node on a block keep accepts (the harness: a test's own). For comparing
     * builds, not for gameplay.
     */
    public static List<String> liveTopology(java.util.function.LongPredicate keep) {
        FluidNames names = new FluidNames(INSTANCE.devices);
        List<String> out = new ArrayList<>();
        for (List<FluidNode> run : INSTANCE.lumps.values()) {
            List<String> ms = new ArrayList<>();
            boolean in = false;
            for (FluidNode m : run) {
                ms.add(names.of(m));
                in |= names.in(m, keep);
            }
            if (in) out.add("run " + sortedJoin(ms));
        }
        for (FluidNetwork net : INSTANCE.networks) {
            List<String> ns = new ArrayList<>();
            boolean in = false;
            for (FluidNode n : net.nodes)
                for (FluidNode m : INSTANCE.lumps.getOrDefault(n, names.named(n) ? List.of(n) : List.of())) {
                    ns.add(names.of(m));
                    in |= names.in(m, keep);
                }
            if (!in) continue;
            out.add("net " + sortedJoin(ns));
            for (FluidEdge e : net.edges)
                // (9 digits: a run's resistance is summed in no fixed order)
                out.add("edge " + liveName(e.a, names) + " > " + liveName(e.b, names) + " " + e.kind + " k=" + String.format(java.util.Locale.ROOT, "%.9g", e.k));
        }
        java.util.Collections.sort(out);
        return out;
    }

    /** A node in liveTopology: a run by its least piece, a network's air nodes "air". */
    private static String liveName(FluidNode n, FluidNames names) {
        List<FluidNode> run = INSTANCE.lumps.get(n);
        if (run != null) return "run{" + names.least(run) + "}";
        return names.named(n) ? names.of(n) : "air";
    }

    static String sortedJoin(List<String> xs) {
        List<String> s = new ArrayList<>(xs);
        java.util.Collections.sort(s);
        return String.join(", ", s);
    }

    /** The devices in the world now (a copy). */
    public static List<FluidDevice> devices() {
        return new ArrayList<>(INSTANCE.devices);
    }

    /** /elnlab fluidscan: steps left to watch, and per node its last two pressures and flip / swing tallies. */
    public static int scanSteps;
    private static final Map<FluidNode, double[]> scanned = new IdentityHashMap<>();

    /** Start a scan of every network for n steps (a fresh tally). */
    public static void startScan(int n) {
        scanned.clear();
        scanSteps = n;
    }

    /**
     * Per node: {P(t-1), P(t-2), steps seen, flips (the pressure turned back each step by over 0.05 bar), biggest swing}.
     * A period-2 limit cycle (the boiler feed valve's of 2026-11-04, before check valves entered the solve open) flips every step.
     */
    private void scan() {
        scanSteps--;
        for (FluidNetwork net : networks)
            for (FluidNode n : net.nodes) {
                if (n.fixed) continue;
                double p = n.P();
                // (5 min, 6 max, 7 the last turning point's pressure, 8 its direction (+1 rising, -1 falling), 9 slow reversals
                // of over 0.1 bar: a hunting loop swings back and forth over many steps)
                double[] r = scanned.computeIfAbsent(n, k -> new double[]{Double.NaN, Double.NaN, 0, 0, 0, p, p, p, 0, 0});
                r[5] = Math.min(r[5], p);
                r[6] = Math.max(r[6], p);
                if (r[8] >= 0 && p < r[7] - 1e4) {
                    if (r[8] > 0) r[9]++;
                    r[8] = -1;
                    r[7] = p;
                } else if (r[8] <= 0 && p > r[7] + 1e4) {
                    if (r[8] < 0) r[9]++;
                    r[8] = 1;
                    r[7] = p;
                } else if (r[8] > 0 ? p > r[7] : p < r[7]) r[7] = p;
                if (!Double.isNaN(r[1])) {
                    double d1 = p - r[0], d0 = r[0] - r[1];
                    if (d1 * d0 < 0 && Math.abs(d1) > 5e3 && Math.abs(d0) > 5e3) r[3]++;
                    r[4] = Math.max(r[4], Math.abs(d1));
                }
                r[1] = r[0];
                r[0] = p;
                r[2]++;
            }
        if (scanSteps == 0) scanReport();
    }

    /** Log the nodes that flipped most steps, with where their devices are. */
    private void scanReport() {
        Map<FluidNode, String> where = new IdentityHashMap<>();
        for (FluidDevice d : devices)
            for (FluidDevice.FluidPort p : d.fluidPorts()) {
                var b = BlockPos.of(p.pos());
                where.putIfAbsent(nodeFor(p.node()), d.getClass().getSimpleName() + " " + b.getX() + "," + b.getY() + "," + b.getZ());
            }
        List<Map.Entry<FluidNode, double[]>> hits = new ArrayList<>();
        for (var e : scanned.entrySet()) {
            double[] r = e.getValue();
            if (r[2] > 4 && (r[3] / (r[2] - 2) > 0.5 || r[9] >= 4)) hits.add(e);
        }
        hits.sort((a, b) -> Double.compare(b.getValue()[4], a.getValue()[4]));
        StringBuilder b = new StringBuilder(String.format("fluidscan: %d nodes watched, %d flip most steps or hunt", scanned.size(), hits.size()));
        for (var e : hits)
            b.append(String.format("%n  %s: flips %.0f of %.0f steps (step swing up to %.3f bar), %.0f slow reversals over %.3f..%.3f bar, P now %.3f bar, V %.5f m3",
                where.getOrDefault(e.getKey(), "?"), e.getValue()[3], e.getValue()[2] - 2, e.getValue()[4] / 1e5, e.getValue()[9],
                e.getValue()[5] / 1e5, e.getValue()[6] / 1e5, e.getKey().P() / 1e5, e.getKey().volume));
        mods.eln.Eln.LOG.info(b.toString());
        scanned.clear();
    }

    /** /elnlab fluidtrace: the node whose network is logged after each step, for traceSteps more steps. */
    public static FluidNode traceNode;
    public static int traceSteps;

    /** One line per node (pressure, z, volume, water, air, T) and per edge (ends, kind, open, boost, flow) of traceNode's network. */
    private void trace() {
        FluidNetwork net = networkOf(nodeFor(traceNode));
        traceSteps--;
        if (net == null) {
            mods.eln.Eln.LOG.info("fluidtrace: the node is in no network");
            return;
        }
        StringBuilder b = new StringBuilder("fluidtrace step (" + traceSteps + " left)");
        for (int i = 0; i < net.nodes.size(); i++) {
            FluidNode n = net.nodes.get(i);
            b.append(String.format("%n  n%d%s P=%.4f bar z=%.2f h=%.2f V=%.5f w=%.6f a=%.3g E=%.6g T=%.2f", i, n.fixed ? " fixed" : "", n.P() / 1e5,
                n.z, n.height, n.volume, n.mWater, n.mAir, n.energy, n.T() - 273.15));
        }
        for (FluidEdge e : net.edges)
            b.append(String.format("%n  e n%d->n%d %s open=%.4f boost=%.3f bar flow=%.5f liq=%.5f k=%.4g pA=%.3f pB=%.3f spanA=%.3f spanB=%.3f %s",
                net.nodes.indexOf(e.a), net.nodes.indexOf(e.b), e.kind, e.open, e.boost / 1e5, e.flow, e.fLiquid, e.k, e.portA, e.portB,
                e.spanA, e.spanB, e.debug()));
        mods.eln.Eln.LOG.info(b.toString());
    }

    /**
     * Each lumped run's contents back into its members, by volume (they are what is saved and what is rebuilt from); at a
     * rebuild (skipHanded), not the runs handed back to their pieces for editing since the step (handBack).
     */
    private void writeBack(boolean skipHanded) {
        for (var e : lumps.entrySet()) {
            FluidNode lump = e.getKey();
            if (skipHanded && handedBack.contains(lump)) continue;
            for (FluidNode m : e.getValue()) {
                m.takeShareOf(lump, m.volume / lump.volume);
                // (the heat through the run's walls, back to each piece's wall by its share of the link)
                m.wallJ = lump.wallUA > 0 ? lump.wallJ * m.wallUA / lump.wallUA : 0;
            }
        }
    }

    /**
     * The networks are stepping (begin to finish), or the devices read the step (afterFluidStep): a rebuild asked for now
     * waits for the next tick. Lookups made then
     * (nodeFor, whereIs, the heavy-network marks) rebuilt the networks inside the loop over them (Incognito crashed on
     * a ConcurrentModificationException 2026-11-28: a steam generator re-aimed its nozzle at a new condenser in its
     * beforeFluidStep, beside a heavy plant).
     */
    private boolean inStep;

    private void rebuildIfDirty() {
        if (!dirty || inStep) return;
        dirty = false;
        apply(plan(devices));
    }

    /** The topology of the devices in the world now (Plan; pure). */
    public static Plan plan() {
        return plan(INSTANCE.devices);
    }

    /** The block in front of a port's face (BlockPos.asLong): where a port it couples to is. */
    public static long facing(FluidDevice.FluidPort p) {
        return BlockPos.of(p.pos()).relative(Direction.from3DDataValue(p.face())).asLong();
    }

    /**
     * Do two ports (of one level) couple? q is on the block in front of p's face, opens on the face that touches p's, at
     * the same spot on it, on another node. The one rule: the rebuild's plan couples by it, and placement asks it through
     * FluidPlacement.partners (a port already piped, a tank's flanges, the wrench's count).
     */
    public static boolean couples(FluidDevice.FluidPort p, FluidDevice.FluidPort q) {
        return q.pos() == facing(p) && q.face() == Direction.from3DDataValue(p.face()).getOpposite().get3DDataValue() && q.at() == p.at()
            && q.node() != p.node();
    }

    /** A pair of coupled ports, in the level both are in: p's block is the lower (each pair once). */
    public record Coupling(Object level, FluidDevice.FluidPort p, FluidDevice.FluidPort q) {
    }

    /**
     * The fluid topology of a set of devices (plan): which ports couple, which nodes lump into pipe runs, the links,
     * vents and flows, and which nodes make one network. Pure: built from the devices' fluidPorts, fluidJoins,
     * fluidLinks, fluidVents and fluidFlows alone, it touches no contents and makes no lumps or networks. Its lists are
     * in the order apply() builds in, as the rebuild built in before the plan was split out: the devices' order for the
     * nodes, couplings, links, vents and flows; the runs, and each run's pieces, in an identity-hash map's order, so the
     * order of the runs and of the sums over their pieces (volume, resistance, contents) depends on identity hashes, as
     * it did before. dump() is its canonical form, the same whatever order the devices joined in.
     */
    public static final class Plan {
        /** The devices it was made from, in their order. */
        public final List<FluidDevice> devices;
        /** Every node of the devices once (their ports', vents', flows', links'), in the devices' order. */
        public final List<FluidNode> nodes = new ArrayList<>();
        public final List<Coupling> couplings = new ArrayList<>();
        /** The pipe runs: lumpable nodes coupled or joined to each other (one lump each), every lumpable node in one. */
        public final List<List<FluidNode>> runs = new ArrayList<>();
        public final List<FluidDevice.Link> links = new ArrayList<>();
        public final List<FluidDevice.Vent> vents = new ArrayList<>();
        public final List<FluidDevice.Flow> flows = new ArrayList<>();
        /**
         * Where each network with vents or flows meets the air, by its index: its first vent (else its first flow) by block,
         * ordered by x, then y, then z (FluidNames), not by the order the devices joined in, which a restart changes.
         */
        final Map<Integer, Outside> outside = new HashMap<>();
        /** Each node's network (0.. in the order of the nodes' first appearance), and how many there are. */
        final Map<FluidNode, Integer> network = new IdentityHashMap<>();
        public int networkCount;

        Plan(java.util.Collection<FluidDevice> devices) {
            this.devices = new ArrayList<>(devices);
        }

        /** A place a network meets the air: the device, and the node its vent or flow is on. */
        record Outside(FluidDevice device, FluidNode node) {
        }

        /** The block network k draws its air at (Plan.outside), Long.MIN_VALUE if it has no vent or flow, or that no block. */
        public long airBlock(int k) {
            Outside o = outside.get(k);
            return o == null ? Long.MIN_VALUE : FluidNames.blockOf(o.device());
        }

        private void first(List<Outside> all) {
            Map<Integer, Outside> least = new HashMap<>();
            for (Outside o : all)
                least.merge(networkOf(o.node()), o, (a, b) -> FluidNames.compare(b.device(), a.device()) < 0 ? b : a);
            least.forEach(outside::putIfAbsent);
        }

        /** The network index of a node of the plan. */
        public int networkOf(FluidNode n) {
            return network.get(n);
        }

        /**
         * Canonical: every coupling (its two ports by (level, block, face, spot) and their nodes), run, network, link,
         * vent and flow as one line, nodes named by FluidNames, sorted (a doubled coupling shows twice). Only lines with
         * a node on a block keep accepts.
         */
        public List<String> dump(java.util.function.LongPredicate keep) {
            FluidNames names = new FluidNames(devices);
            List<String> out = new ArrayList<>();
            for (Coupling c : couplings) {
                if (!names.in(c.p().node(), keep) && !names.in(c.q().node(), keep)) continue;
                String a = portKey(c.level(), c.p()) + " " + names.of(c.p().node()), b = portKey(c.level(), c.q()) + " " + names.of(c.q().node());
                out.add("couple " + (a.compareTo(b) <= 0 ? a + " | " + b : b + " | " + a));
            }
            for (List<FluidNode> run : runs) group("run ", run, names, keep, out);
            List<List<FluidNode>> nets = new ArrayList<>();
            for (int i = 0; i < networkCount; i++) nets.add(new ArrayList<>());
            for (FluidNode n : nodes) nets.get(network.get(n)).add(n);
            for (List<FluidNode> net : nets) group("net ", net, names, keep, out);
            for (FluidDevice.Link l : links)
                if (names.in(l.a, keep) || names.in(l.b, keep)) out.add("link " + names.of(l.a) + " > " + names.of(l.b) + " " + l.kind);
            for (FluidDevice.Vent v : vents)
                if (names.in(v.node, keep)) out.add("vent " + names.of(v.node) + (v.inward ? " inward" : "") + (v.gasOnly ? " gas" : ""));
            for (FluidDevice.Flow f : flows)
                if (names.in(f.node, keep)) out.add("flow " + names.of(f.node) + (f.in ? " in" : " out"));
            java.util.Collections.sort(out);
            return out;
        }

        private static void group(String kind, List<FluidNode> ns, FluidNames names, java.util.function.LongPredicate keep, List<String> out) {
            List<String> s = new ArrayList<>();
            boolean in = false;
            for (FluidNode n : ns) {
                s.add(names.of(n));
                in |= names.in(n, keep);
            }
            if (in) out.add(kind + sortedJoin(s));
        }

        private static String portKey(Object level, FluidDevice.FluidPort p) {
            return level + " " + FluidNames.xyz(p.pos()) + " f" + p.face() + " @" + p.at();
        }
    }

    /** The topology of these devices, in their order (Plan): pure, so tests may plan any set of devices in any order. */
    public static Plan plan(java.util.Collection<FluidDevice> devices) {
        Plan plan = new Plan(devices);
        // (each device asked once for each list)
        List<List<FluidDevice.FluidPort>> portsOf = new ArrayList<>();
        for (FluidDevice d : plan.devices) portsOf.add(d.fluidPorts());
        // ports by (level, block)
        Map<Object, Map<Long, List<FluidDevice.FluidPort>>> at = new HashMap<>();
        for (int i = 0; i < plan.devices.size(); i++)
            for (FluidDevice.FluidPort p : portsOf.get(i))
                at.computeIfAbsent(plan.devices.get(i).fluidLevel(), k -> new HashMap<>()).computeIfAbsent(p.pos(), k -> new ArrayList<>()).add(p);
        // union-find over nodes, for the networks: every node once
        Map<FluidNode, FluidNode> parent = new IdentityHashMap<>();
        List<FluidNode> all = plan.nodes;
        List<Plan.Outside> outlets = new ArrayList<>(), feeds = new ArrayList<>();
        for (int i = 0; i < plan.devices.size(); i++) {
            FluidDevice d = plan.devices.get(i);
            for (FluidDevice.FluidPort p : portsOf.get(i)) addNode(p.node(), parent, all);
            for (FluidDevice.Vent v : d.fluidVents()) {
                addNode(v.node, parent, all);
                plan.vents.add(v);
                outlets.add(new Plan.Outside(d, v.node));
            }
            for (FluidDevice.Flow f : d.fluidFlows()) {
                addNode(f.node, parent, all);
                plan.flows.add(f);
                feeds.add(new Plan.Outside(d, f.node));
            }
            for (FluidDevice.Link l : d.fluidLinks()) {
                addNode(l.a, parent, all);
                addNode(l.b, parent, all);
                plan.links.add(l);
            }
        }
        for (int i = 0; i < plan.devices.size(); i++) {
            Object level = plan.devices.get(i).fluidLevel();
            for (FluidDevice.FluidPort p : portsOf.get(i)) {
                var there = at.getOrDefault(level, Map.of()).getOrDefault(facing(p), List.of());
                for (FluidDevice.FluidPort q : there) {
                    if (!couples(p, q)) continue;
                    if (p.pos() > q.pos()) continue;   // (each pair once)
                    plan.couplings.add(new Coupling(level, p, q));
                    union(p.node(), q.node(), parent);
                }
            }
        }
        // pipe runs: pipe nodes coupled to each other become one node (their volumes, contents and height span)
        Map<FluidNode, FluidNode> runParent = new IdentityHashMap<>();
        for (FluidNode n : all) if (n.lumpable) runParent.put(n, n);
        for (Coupling c : plan.couplings)
            if (c.p().node().lumpable && c.q().node().lumpable) union(c.p().node(), c.q().node(), runParent);
        for (FluidDevice d : plan.devices)
            for (List<FluidNode> g : d.fluidJoins())
                for (int i = 1; i < g.size(); i++)
                    if (runParent.containsKey(g.get(0)) && runParent.containsKey(g.get(i))) union(g.get(0), g.get(i), runParent);
        Map<FluidNode, List<FluidNode>> runs = new IdentityHashMap<>();
        for (FluidNode n : runParent.keySet()) runs.computeIfAbsent(find(n, runParent), r -> new ArrayList<>()).add(n);
        plan.runs.addAll(runs.values());
        // the networks: nodes joined by couplings, links and runs, numbered in the order of their first node
        for (List<FluidNode> run : plan.runs) for (int i = 1; i < run.size(); i++) union(run.get(0), run.get(i), parent);
        for (FluidDevice.Link l : plan.links) union(l.a, l.b, parent);
        Map<FluidNode, Integer> index = new IdentityHashMap<>();
        for (FluidNode n : all) {
            Integer k = index.get(find(n, parent));
            if (k == null) index.put(find(n, parent), k = plan.networkCount++);
            plan.network.put(n, k);
        }
        plan.first(outlets);
        plan.first(feeds);   // (a network with vents keeps its vent)
        return plan;
    }

    /**
     * Build the networks a plan says (the side effects of a rebuild): the runs' lumps written back into their pieces, the
     * old networks abandoned (a background step's owed wall heat onto the nodes, CoreStep.flush), new lumps summed from
     * the pieces, then the networks with their couplings, links, vents and flows.
     */
    private void apply(Plan plan) {
        // (between steps a run's lump holds its contents: what a device, a command or a test put into it since the step's
        // write-back was lost when the new lumps were summed from the pieces, as a test's feed fill was when another
        // test's device joined (batch-flake, 2026-11-16); written back first, a rebuild keeps it. A run handed back for
        // editing keeps its pieces' edits instead)
        // (this is also what deletes a broken piece's contents, Baughn 2026-11-25: the old run's lump goes into every
        // piece it had, the one taken out too, and the new lumps are summed from the pieces still in the world, so the
        // rest keep their shares at the same state; squeezed into what is left, a run of water reached thousands of bar)
        writeBack(true);
        handedBack.clear();
        // (a background step under way: nobody will take its result. Its owed wall heat goes onto the nodes after plan()
        // asked the devices, where the old rebuild asked them after; none of their getters reads it. Abandoning before
        // the plan would leave no plan here to keep an unchanged network by, below)
        for (FluidNetwork n : networks) n.abandon();
        // Every network is built anew below. Here is where a network whose part of the plan is unchanged (the same nodes,
        // couplings, links, vents and flows) could be kept instead, with its core and a background step under way, so
        // laying a pipe elsewhere doesn't restart a heavy network's step; it would then be neither abandoned above nor
        // rebuilt, and its lumps kept.
        networks.clear();
        vents.clear();
        links.clear();
        flows.clear();
        airs.clear();
        lumps.clear();
        lumpOf.clear();
        // (Baughn 2026-11-12, after the junction volume near-miss: a node too small to compute reliably is an error. By
        // device, not plan.nodes: the message names the device, and the plan keeps no node's device)
        for (FluidDevice d : plan.devices)
            for (FluidNode n : nodesOf(d))
                if (!n.fixed && n.volume < MIN_RELIABLE_VOLUME && TOO_SMALL.add(n))
                    mods.eln.Eln.LOG.error("FluidWorld: a fluid node of {} m^3 in {} is too small to compute reliably (under {} m^3)",
                        String.format("%.2g", n.volume), d, MIN_RELIABLE_VOLUME);
        Map<FluidNode, Double> runR = new IdentityHashMap<>();
        for (List<FluidNode> ms : plan.runs) {
            double V = 0, zLo = Double.MAX_VALUE, zHi = -Double.MAX_VALUE, R = 0;
            for (FluidNode m : ms) {
                V += m.volume;
                zLo = Math.min(zLo, m.z);
                zHi = Math.max(zHi, m.z + m.height);
                R += m.resistance;
            }
            FluidNode lump = new FluidNode(V, zLo, Math.max(0.01, zHi - zLo), false);
            for (FluidNode m : ms) lump.addShareOf(m, 1);   // (every species: the run's contents summed)
            lump.update();
            // (its pieces' record goes on: a rebuild makes a new lump, and a heavy network of pipe runs alone would count
            // its heavy steps afresh, on the server thread, after every rebuild)
            for (FluidNode m : ms) {
                lump.slowSteps = Math.max(lump.slowSteps, m.slowSteps);
                lump.stallNow = Math.max(lump.stallNow, m.stallNow);
                lump.wallCarry += m.wallCarry;
                m.wallCarry = 0;
            }
            lumps.put(lump, ms);
            for (FluidNode m : ms) lumpOf.put(m, lump);
            runR.put(lump, R);
        }
        java.util.function.Function<FluidNode, FluidNode> repr = n -> lumpOf.getOrDefault(n, n);
        // the networks: over the representatives (a run's lump stands for its pipes), in the order of the plan's nodes
        Map<FluidNode, FluidNetwork> netOf = new IdentityHashMap<>();
        FluidNetwork[] byIndex = new FluidNetwork[plan.networkCount];
        for (FluidNode n : plan.nodes) {
            FluidNode r = repr.apply(n);
            if (netOf.containsKey(r)) continue;
            int k = plan.networkOf(n);
            if (byIndex[k] == null) networks.add(byIndex[k] = new FluidNetwork());
            byIndex[k].add(r);
            netOf.put(r, byIndex[k]);
        }
        for (Coupling c : plan.couplings) {
            var p = c.p();
            var q = c.q();
            FluidNode a = repr.apply(p.node()), b = repr.apply(q.node());
            if (a == b) continue;   // (inside one run)
            // a run's end: its draw on the lump, and half the run's resistance instead of the piece's own
            double rA = a != p.node() ? runR.get(a) / 2 : 1 / p.k(), rB = b != q.node() ? runR.get(b) / 2 : 1 / q.k();
            double sA = spanOn(a, p.node(), p.span()), sB = spanOn(b, q.node(), q.span());
            double dA = drawOn(a, p.node(), p.draw()), dB = drawOn(b, q.node(), q.draw()), k = 1 / (rA + rB);   // (in series)
            var net = netOf.get(a);
            if ((sA > 0) != (sB > 0)) {
                // an opening (a pipe's open end) on a point port: two one-way edges, so liquid can run out under it while
                // gas comes back over it (Baughn 2026-11-03: counter-flow; one stream per edge stopped a sealed part-full
                // pipe draining). Out of the opening: its wetted mix at the mean pressure over it. Into it: what the
                // other side's port gives: liquid meeting the opening as the outgoing liquid does, gas at the opening's
                // height as a point (FluidEdge.entrySpan). Usually one of the two carries a one-way flow; both run only
                // as liquid goes out and gas comes back. Vents and links stay single edges.
                FluidNode o = sA > 0 ? a : b, d = sA > 0 ? b : a;
                double dO = sA > 0 ? dA : dB, dD = sA > 0 ? dB : dA, span = Math.max(sA, sB);
                double shareO = (sA > 0 ? rA : rB) / (rA + rB);   // (its ends' shares of the resistance: option A')
                var out = net.connect(o, dO, d, dD, k).kind(FluidEdge.Kind.CHECK);
                out.spanA = span;
                out.shareA = shareO;
                out.shareB = 1 - shareO;
                var in = net.connect(d, dD, o, dO, k).kind(FluidEdge.Kind.CHECK);
                in.entrySpan = span;
                in.shareA = 1 - shareO;
                in.shareB = shareO;
            } else {
                // two points across a horizontal face (a pipe riser on a boiler's or a tank's top, a run down onto a
                // device's top port): the upper side first, its port facing down, and the core's counter-current
                // exchange on the edge, so the upper's liquid runs down through the hole while the lower's gas comes up,
                // whatever the pressure flow does. Baughn's boiler (2026-12-08): the steam rising through its top port
                // took ~0.2 bar, which held the riser's condensate up until its head beat that (62 % of the riser full,
                // still filling); a counter-flow pair wouldn't drain it (its liquid stream sees the same drop)
                // (couples() has q facing back at p: p up means q down, and the other way)
                boolean across = sA == 0 && sB == 0 && p.face() <= 1;
                boolean swap = across && p.face() == 1;   // (p is the lower side's top port)
                var edge = swap ? net.connect(b, dB, a, dA, k) : net.connect(a, dA, b, dB, k);
                edge.spanA = swap ? sB : sA;
                edge.spanB = swap ? sA : sB;
                edge.shareA = (swap ? rB : rA) / (rA + rB);   // (each end's share of its viscosity: option A')
                edge.shareB = (swap ? rA : rB) / (rA + rB);
                if (across) edge.exchange = EXCHANGE_PER_K * k;
            }
        }
        for (FluidDevice.Link l : plan.links) {
            FluidNode a = repr.apply(l.a), b = repr.apply(l.b);
            l.exchangeEdge = null;
            if (a == b) continue;   // (both sides in one run: the valve can't hold anything back)
            double rA = a != l.a ? runR.get(a) / 2 : 0, rB = b != l.b ? runR.get(b) / 2 : 0, r = 1 / l.k + rA + rB;
            double lsA = spanOn(a, l.a, l.spanA), lsB = spanOn(b, l.b, l.spanB);
            if ((lsA > 0) != (lsB > 0)) {
                // an opening on a point (a pipe arm's end into a junction): the couplings' counter-flow pair, above
                FluidNode o = lsA > 0 ? a : b, d = lsA > 0 ? b : a;
                double dO = drawOn(o, lsA > 0 ? l.a : l.b, lsA > 0 ? l.drawA : l.drawB), dD = drawOn(d, lsA > 0 ? l.b : l.a, lsA > 0 ? l.drawB : l.drawA);
                double span = Math.max(lsA, lsB);
                var net = netOf.get(a);
                // (its runs' halves each at their own end's viscosity, its own at the upstream's: option A')
                double rO = lsA > 0 ? rA : rB, rD = lsA > 0 ? rB : rA;
                l.edge = net.connect(o, dO, d, dD, 1 / r).kind(FluidEdge.Kind.CHECK);
                l.edge.spanA = span;
                l.edge.shareA = rO / r;
                l.edge.shareB = rD / r;
                var back = net.connect(d, dD, o, dO, 1 / r).kind(FluidEdge.Kind.CHECK);
                back.entrySpan = span;
                back.shareA = rD / r;
                back.shareB = rO / r;
                exchangeEdge(l, a, b, net, r);
                links.add(l);
                continue;
            }
            l.edge = netOf.get(a).connect(a, drawOn(a, l.a, l.drawA), b, drawOn(b, l.b, l.drawB), 1 / r).kind(l.kind);
            l.edge.spanA = lsA;   // (two openings, as two pipes' side ends: the mix over their spans; valves 0)
            l.edge.spanB = lsB;
            l.edge.shareA = rA / r;   // (its runs' halves at their own ends' viscosity, its own at the upstream's: option A')
            l.edge.shareB = rB / r;
            l.edge.area = l.area;
            l.edge.open = l.open;
            l.edge.boost = l.boost;
            l.edge.qMax = l.qMax;
            l.edge.h0 = l.h0;
            l.edge.gas = l.gas;
            l.edge.anyPhase = l.anyPhase;
            l.edge.setPa = l.setPa;
            l.edge.relief = l.relief;
            l.edge.speed = l.speed;
            l.edge.eta = l.eta;
            l.edge.nozzle = l.nozzle;
            l.edge.drop = l.drop;
            l.edge.conductance = l.conductance;
            l.edge.band = l.band;
            exchangeEdge(l, a, b, netOf.get(a), r);
            links.add(l);
        }
        Map<FluidNetwork, Air> air = new IdentityHashMap<>();
        for (FluidDevice.Vent v : plan.vents) {
            FluidNode vn = repr.apply(v.node);   // (a burst pipe vents its whole run)
            FluidNetwork net = netOf.get(vn);
            double draw = drawOn(vn, v.node, v.draw);
            FluidNode atm = air.computeIfAbsent(net, k -> outside(plan, v.node)).at(net, vn.z + draw * vn.height);
            FluidEdge was = v.edge;
            v.edge = v.inward ? net.connect(atm, 0, vn, draw, v.k).kind(FluidEdge.Kind.CHECK) : net.connect(vn, draw, atm, 0, v.k);
            if (was != null) {   // (what it let out lately carries over a rebuild of the network, while the vent itself stays; a new vent starts at 0)
                v.edge.burnKgS = was.burnKgS;
                v.edge.burnTick = was.burnTick;
            }
            v.edge.open = v.open;
            v.edge.boost = v.boost;
            if (v.setPa > 0 && !v.inward) {
                // (a relief vent: the core's relief regulator; gas only, it carries its node's gas alone, a flare's tip)
                v.edge.kind(FluidEdge.Kind.REGULATOR);
                v.edge.relief = true;
                v.edge.setPa = v.setPa;
                v.edge.gasOnly = v.gasOnly;
            } else if (v.gasOnly && !v.inward) {
                v.edge.gasOnly = true;
                v.edge.kind(FluidEdge.Kind.CHECK);
            }
            vents.add(v);
        }
        // prescribed flows: as vents, to the network's air (a source's far end is the outside it brings mass from, a
        // sink's the outside it sends it to; the core carries a source's own mix, so the air node's contents don't matter)
        for (FluidDevice.Flow f : plan.flows) {
            FluidNode fn = repr.apply(f.node);   // (into a pipe: its run's lump)
            FluidNetwork net = netOf.get(fn);
            double dr = drawOn(fn, f.node, f.draw);
            FluidNode atm = air.computeIfAbsent(net, k -> outside(plan, f.node)).at(net, fn.z + dr * fn.height);
            f.edge = (f.in ? net.connect(atm, 0, fn, dr, 0) : net.connect(fn, dr, atm, 0, 0)).kind(FluidEdge.Kind.FLOW);
            settings(f);
            flows.add(f);
        }
    }

    /**
     * A network's outside: air at 1 atm, at the ambient of its first vent (Plan.outside). Each opening meets it at its own
     * height (at), so none lifts what leaves by it to another's height, or drops it there: with one node for all, a burst pipe
     * at a tower's foot didn't drain (#878), not even with a breather on top. The same pressure at every height, as the core gives no weight to the gas inside
     * a node: with an air column's fall outside alone (12 Pa/m), still air would rise through any open riser.
     */
    private static final class Air {
        /** By opening height (m). */
        final Map<Double, FluidNode> nodes = new HashMap<>();
        /** The first vent's block; null: none, or in no level (tests), where the air is at 20 C. */
        final mods.eln.misc.Coordonate at;
        double kelvin;

        Air(FluidDevice d) {
            long pos = FluidNames.blockOf(d);
            BlockPos b = pos == Long.MIN_VALUE ? null : BlockPos.of(pos);
            at = b != null && d.fluidLevel() instanceof Integer dim ? new mods.eln.misc.Coordonate(b.getX(), b.getY(), b.getZ(), dim) : null;
            kelvin = now();
        }

        /** The air at an opening z (m) high. */
        FluidNode at(FluidNetwork net, double z) {
            return nodes.computeIfAbsent(z, k -> net.add(FluidNode.atmosphere(z, kelvin)));
        }

        /** To the ambient where it is now. */
        void refresh() {
            double k = now();
            if (k == kelvin) return;
            kelvin = k;
            for (FluidNode n : nodes.values()) n.fill(0, mods.eln.sim.fluid.Water.P_ATM, k);
        }

        double now() {
            return at == null ? mods.eln.sim.fluid.Water.T_AMBIENT : mods.eln.sim.Ambient.kelvin(at);
        }
    }

    /** Every network's outside air, of those with vents or flows. */
    private final List<Air> airs = new ArrayList<>();

    /** The outside of the network n is in (one for all its vents and flows: Plan.outside), kept for refreshAir. */
    private Air outside(Plan plan, FluidNode n) {
        Air a = new Air(plan.outside.get(plan.networkOf(n)).device());
        airs.add(a);
        return a;
    }

    /**
     * Every network's outside air to the ambient where it is now (Ambient, on the server thread), before each step, as the
     * walls': one built while its chunk was unloaded had the world generator's until the next rebuild.
     */
    public static void refreshAir() {
        for (Air a : INSTANCE.airs) a.refresh();
    }

    /** A flow's settings onto its edge (before each step). */
    private static void settings(FluidDevice.Flow f) {
        f.edge.rate = Math.max(0, f.rate);
        f.edge.shares = f.in ? f.shares : null;
        f.edge.kelvin = f.kelvin;
        f.edge.phase = f.phase;
        f.edge.minPa = f.minPa;
        f.edge.maxPa = f.maxPa;
    }

    /** The smallest node volume (m^3) the core is trusted with: a voxel of iron pipe is ~2e-6 (LabAgent: the trouble in
     *  #374 and #370 came from nodes near PipePart's 1e-7 floor). */
    public static final double MIN_RELIABLE_VOLUME = 1e-6;
    /** Nodes already reported (once each). */
    private static final java.util.Set<FluidNode> TOO_SMALL = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /** A device's nodes: its ports', vents', flows' and links', in that order, repeats kept (plan() takes each node once). */
    static List<FluidNode> nodesOf(FluidDevice d) {
        List<FluidNode> out = new ArrayList<>();
        for (FluidDevice.FluidPort p : d.fluidPorts()) out.add(p.node());
        for (FluidDevice.Vent v : d.fluidVents()) out.add(v.node);
        for (FluidDevice.Flow f : d.fluidFlows()) out.add(f.node);
        for (FluidDevice.Link l : d.fluidLinks()) {
            out.add(l.a);
            out.add(l.b);
        }
        return out;
    }

    /**
     * An upright link's counter-current exchange (FluidDevice.Link.upper): an edge of its own, no stream through it, from
     * the upper side's point to the lower's (a valve: each pipe at the valve's height; a junction: an arm's end and the
     * junction's top, or the junction's floor and an arm's end), EXCHANGE_PER_K over the link's resistance r (its runs'
     * halves in); opened with the link each step. The link's own edge keeps its sides, which its device reads. Its ends
     * are at two heights; CoreStep doesn't call that unlevel (the exchange takes no head).
     */
    private static void exchangeEdge(FluidDevice.Link l, FluidNode a, FluidNode b, FluidNetwork net, double r) {
        l.exchangeEdge = null;
        if (l.upper == 0) return;
        boolean aUp = l.upper == 1;
        FluidNode up = aUp ? a : b, lo = aUp ? b : a, upN = aUp ? l.a : l.b, loN = aUp ? l.b : l.a;
        double dU = Double.isNaN(l.upperDraw) ? (aUp ? l.drawA : l.drawB) : l.upperDraw;
        double dL = Double.isNaN(l.lowerDraw) ? (aUp ? l.drawB : l.drawA) : l.lowerDraw;
        var x = net.connect(up, drawOn(up, upN, dU), lo, drawOn(lo, loN, dL), 0);
        x.exchange = EXCHANGE_PER_K / r;
        x.open = l.open;
        l.exchangeEdge = x;
    }

    /** A port's draw on its node, as a draw on the node standing for it (the same height in the world). */
    private static double drawOn(FluidNode rep, FluidNode n, double draw) {
        if (rep == n) return draw;
        double z = n.z + draw * n.height;
        return Utils.limit((z - rep.z) / rep.height, 0, 1);
    }

    /** An opening's height as a share of its run's lump, from its share of its own piece. */
    private static double spanOn(FluidNode rep, FluidNode n, double span) {
        if (rep == n || span <= 0) return span;
        return Math.min(1, span * n.height / rep.height);
    }

    private static void addNode(FluidNode n, Map<FluidNode, FluidNode> parent, List<FluidNode> all) {
        if (parent.containsKey(n)) return;
        parent.put(n, n);
        all.add(n);
    }

    private static FluidNode find(FluidNode n, Map<FluidNode, FluidNode> parent) {
        FluidNode p = parent.get(n);
        if (p == n) return n;
        FluidNode r = find(p, parent);
        parent.put(n, r);
        return r;
    }

    private static void union(FluidNode a, FluidNode b, Map<FluidNode, FluidNode> parent) {
        FluidNode ra = find(a, parent), rb = find(b, parent);
        if (ra != rb) parent.put(ra, rb);
    }
}
