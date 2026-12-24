package mods.eln.node.voxel;

import mods.eln.Eln;
import mods.eln.misc.Coordonate;
import mods.eln.node.NodeBase;
import mods.eln.sim.ElectricalConnection;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.IProcess;
import mods.eln.sim.ThermalConnection;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.destruct.FailureCause;
import mods.eln.sim.process.destruct.IBurnable;
import mods.eln.sim.process.destruct.ThermalLoadWatchDog;
import mods.eln.sim.process.destruct.VoltageStateWatchDog;
import mods.eln.sim.process.heater.ElectricalLoadHeatThermalLoad;
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The electrical side of a voxel node's cables (notes/cables/PLAN.md, "Revisions"): its cable pieces grouped into
 * conductors, each one ElectricalLoad (line-simplifiable) and one ThermalLoad with a heater and watchdogs, as one
 * six-node cable element. EA's ElectricalConnection adds both ends' Rs, so a conductor joined on two sides is passed
 * through with twice its Rs: a straight block of cable is 2 Rs, as before. Rebuilt on every connect (cheap: a block
 * holds a few pieces).
 */
final class CableNet {
    /** The simulator's slow thermal step, s (Simulator.tick: electrical cables' thermal loads). */
    static final double SLOW_STEP = mods.eln.sim.Simulator.THERMAL_SLOW_PERIOD;

    /** A knuckle's resistance, as a share of its tier's per-element Rs (a corner adds almost nothing). */
    static final double KNUCKLE_SHARE = 1e-3;

    final VoxelNode node;
    final List<Conductor> conductors = new ArrayList<>();
    final Map<CablePart, Conductor> of = new IdentityHashMap<>();
    final List<ElectricalConnection> internalE = new ArrayList<>();
    final List<ThermalConnection> internalT = new ArrayList<>();
    /** Bus conductors touching inside the block (linked in addToSimulation, never in the circuit). */
    final List<mods.eln.bus.BusPort[]> internalB = new ArrayList<>();

    CableNet(VoxelNode node) {
        this.node = node;
    }

    /** One conductor: pieces of one tier on one face, joined. */
    final class Conductor implements IBurnable {
        final List<CablePart> parts = new ArrayList<>();
        final ElectricalCableDescriptor d;
        /** The thermal cable's (d null then: no electrical load, only heat). */
        final mods.eln.sixnode.thermalcable.ThermalCableDescriptor td;
        final int tier, face;
        /** A power cable's spec (null otherwise). */
        final CableSpec spec;
        /** Null for a thermal cable. */
        final ElectricalLoad load;
        ThermalLoad thermal;
        final List<IProcess> slow = new ArrayList<>(), thermalSlow = new ArrayList<>();
        /** A thermal cable's glow (Incandescence): its look in 25 K steps (published) and its block light. */
        int glowStep;
        final mods.eln.misc.Incandescence.Light glow = new mods.eln.misc.Incandescence.Light();

        Conductor(int tier, CableSpec spec, int face) {
            this.tier = tier;
            this.spec = spec;
            this.face = face;
            this.d = spec != null ? spec.descriptor(tier) : CablePart.TIERS[tier].descriptor();
            this.td = CablePart.TIERS[tier].thermalDescriptor();
            this.bus = CablePart.TIERS[tier].bus();
            this.port = bus ? mods.eln.bus.BusPort.ofCable() : null;
            this.load = td != null || bus ? null : new ElectricalLoad();
        }

        /** A field bus conductor: no load of any kind; its bus is found by mods.eln.bus.BusNet through its port. */
        final boolean bus;
        final mods.eln.bus.BusPort port;

        boolean valid() {
            return d != null || td != null || bus;
        }

        String name() {
            String shown = CablePart.TIERS[tier].shown();   // (the thermal cable's: its name, td.name)
            return spec != null ? shown + " (" + spec.label(tier) + ")" : shown;
        }

        double share() {
            if (face < 0) return KNUCKLE_SHARE;
            int len = 0;
            for (CablePart p : parts) len += p.length();
            return Math.max(0.25, Math.min(1, len / 16.0));
        }

        void make() {
            if (bus) return;
            double s = share();
            if (td != null) {
                makeThermal(s);
                return;
            }
            load.setCanBeSimplifiedByLine(true);
            d.applyTo(load, s);
            // (save() gives every piece its conductor's state; a piece added since starts from the first's)
            double u = parts.get(0).u, t = parts.get(0).t;
            load.state = u;
            if (face < 0) return;   // (a knuckle: no watchdogs, its neighbours' see the same voltage)
            Failure failure = new Failure(this, node, node.coordonate, "cable " + d.name).cable();
            ThermalLoadWatchDog tw = null;
            if (!d.signalWire) {
                thermal = new ThermalLoad();
                d.applyTo(thermal);
                // a shorter piece: less to heat and less surface to lose it from (Gemini: else short pieces never burn)
                thermal.C = Math.max(d.thermalC * s, Eln.simulator.getMinimalThermalC(d.thermalRs * s, d.thermalRp / s));
                thermal.Rp = d.thermalRp / s;
                thermal.Rs = d.thermalRs * s;
                // the slow thermal step is explicit: a piece whose C Rs is under one step swings and grows once it is
                // joined to a stiff thermal load (a relay's 2-voxel pin cable to a resistor beside it overheated in half
                // a second); a short piece keeps C Rs at one step, both raised alike (a quarter block: 0.45 of a block's)
                double cr = thermal.C * thermal.Rs;
                if (cr < SLOW_STEP) {
                    double k = Math.sqrt(SLOW_STEP / cr);
                    thermal.C *= k;
                    thermal.Rs *= k;
                }
                thermal.setAsSlow();
                thermal.Tc = t;
                thermalSlow.add(new ElectricalLoadHeatThermalLoad(load, thermal));
                tw = new ThermalLoadWatchDog();
                tw.set(thermal).setLimit(d.thermalWarmLimit, d.thermalCoolLimit).set(failure);
                watchdogs.add(tw);
            }
            VoltageStateWatchDog vw = new VoltageStateWatchDog();
            vw.set(load).setUMaxMin(d.electricalNominalVoltage).set(failure);
            watchdogs.add(vw);
            // both in one slow process (Baughn: keep per-block processes cheap)
            ThermalLoadWatchDog t0 = tw;
            slow.add(time -> {
                if (t0 != null) t0.process(time);
                vw.process(time);
            });
        }

        /** A thermal cable: a heat conductor only (like the six-node thermal cable, its load in the fast thermal step). */
        void makeThermal(double s) {
            thermal = new ThermalLoad();
            if (face < 0) {   // (a knuckle: a short link round the corner; not shorter than a quarter block: the
                // explicit thermal step needs a heat capacity of 3 dt / Rs, which a tiny Rs makes a heat sink)
                thermal.Rs = td.rs() * 0.25;
                thermal.Rp = td.rp() / 0.25;
            } else {
                thermal.Rs = td.rs() * s;
                thermal.Rp = td.rp() / s;
            }
            thermal.C = Math.max(td.c() * s, Eln.simulator.getMinimalThermalC(thermal.Rs, thermal.Rp));
            thermal.Tc = parts.get(0).t;
            // hot, it glows and lights its block (Baughn 2026-10-28: "for charm"); the client gets the look in 25 K
            // steps, outside the parts' bytes, so a glow change doesn't re-mesh the chunk
            slow.add(time -> {
                double c = mods.eln.misc.Incandescence.celsius(thermal.Tc);
                int st = mods.eln.misc.Incandescence.step(c);
                if (st != glowStep) {
                    glowStep = st;
                    node.setNeedPublish(true);
                }
                if (glow.update(node.coordonate.world(), c)) node.recalculateLightValue();
            });
            if (face < 0) return;
            ThermalLoadWatchDog tw = new ThermalLoadWatchDog();
            tw.set(thermal).setLimit(td.warmLimit(), td.coolLimit()).set(new Failure(this, node, node.coordonate, "cable " + td.name).cable());
            watchdogs.add(tw);
            slow.add(tw);
        }

        /** Its watchdogs (FaultNetwork relieves them). */
        final List<IProcess> watchdogs = new ArrayList<>();

        int mask() {
            return CablePart.TIERS[tier].mask();
        }

        boolean isBurntNow() {
            for (CablePart p : parts) if (p.burnt != null) return true;
            return false;
        }

        @Override
        public FailureCause getBurnt() {
            for (CablePart p : parts) if (p.burnt != null) return p.burnt;
            return null;
        }

        @Override
        public Failure.Kind getBurntKind() {
            return getBurnt() == null ? null : Failure.Kind.CABLE;
        }

        @Override
        public void burn(FailureCause cause, Failure.Kind kind) {
            if (getBurnt() != null) return;
            node.disconnect();
            for (CablePart p : parts) p.burnt = cause;
            node.connect();
            node.setNeedPublish(true);
            // (a puff of smoke where it burnt; the client keeps it smouldering: VoxelNodeBlock.animateTick)
            if (node.coordonate.world() instanceof net.minecraft.server.level.ServerLevel level)
                for (CablePart p : parts)
                    for (int[] b : p.boxes())
                        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, node.coordonate.x + (b[0] + b[3]) / 32.0,
                            node.coordonate.y + (b[1] + b[4]) / 32.0, node.coordonate.z + (b[2] + b[5]) / 32.0, 4, 0.1, 0.05, 0.1, 0.01);
        }

        @Override
        public void repair() {
            if (getBurnt() == null) return;
            node.disconnect();
            for (CablePart p : parts) {
                p.burnt = null;
                p.t = mods.eln.sim.Ambient.relative(node.coordonate);
            }
            node.connect();
            node.setNeedPublish(true);
        }

        @Override
        public Coordonate getBurnableCoordonate() {
            return node.coordonate;
        }

        @Override
        public ItemStack getDropItemStack() {
            return ItemStack.EMPTY;
        }
    }

    /** Group the node's cable pieces into conductors and make their loads (not yet in the simulation). */
    void build() {
        conductors.clear();
        of.clear();
        internalE.clear();
        internalT.clear();
        internalB.clear();
        List<CablePart> cables = new ArrayList<>();
        for (VoxelPart p : node.parts) if (p instanceof CablePart c) cables.add(c);
        // union by tier, face and touching (knuckles alone)
        int n = cables.size();
        int[] root = new int[n];
        for (int i = 0; i < n; i++) root[i] = i;
        for (int i = 0; i < n; i++)
            for (int j = i + 1; j < n; j++) {
                CablePart a = cables.get(i), b = cables.get(j);
                if (a.isKnuckle() || b.isKnuckle() || !a.sameCable(b) || a.face != b.face || !a.touches(b)) continue;
                CableLinks.recordTouching(a, b);
                int ra = find(root, i), rb = find(root, j);
                if (ra != rb) root[ra] = rb;
            }
        Map<Integer, Conductor> byRoot = new java.util.LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            CablePart c = cables.get(i);
            Conductor k = byRoot.computeIfAbsent(find(root, i), r -> new Conductor(c.tier, c.spec, c.face));
            k.parts.add(c);
            of.put(c, k);
        }
        conductors.addAll(byRoot.values());
        for (Conductor k : conductors) if (k.valid()) k.make();
        // inner corners and tier changes: conductors touching inside the block are joined, as six-node elements were
        for (int i = 0; i < conductors.size(); i++)
            for (int j = i + 1; j < conductors.size(); j++) {
                Conductor a = conductors.get(i), b = conductors.get(j);
                if (!a.valid() || !b.valid() || !NodeBase.compareConnectionMask(a.mask(), b.mask())) continue;
                boolean any = false;
                for (CablePart p : a.parts)   // (every touching pair: where pieces touch is geometry, not the conductors' order)
                    for (CablePart q : b.parts)
                        if (p.touches(q)) {
                            CableLinks.recordTouching(p, q);   // (a burnt piece keeps its joints: it is repaired in place)
                            any = true;
                        }
                if (!any) continue;
                if (a.isBurntNow() || b.isBurntNow()) continue;
                if (a.load != null && b.load != null) internalE.add(new ElectricalConnection(a.load, b.load));
                if (a.thermal != null && b.thermal != null) internalT.add(new ThermalConnection(a.thermal, b.thermal));
                if (a.port != null && b.port != null) internalB.add(new mods.eln.bus.BusPort[]{a.port, b.port});
            }
    }

    /**
     * Group the node's pieces into conductors from their joints (routing phase 3b) and make their loads: pieces of one
     * cable on one face joined by a same-block CONT or SPLICE the predicate accepts are one conductor (knuckles alone);
     * a joint between pieces of different conductors pairs them, one link per pair (as build: inner corners, tier
     * changes, knuckles).
     */
    void buildFromJoints(java.util.function.Predicate<int[]> ok) {
        conductors.clear();
        of.clear();
        internalE.clear();
        internalT.clear();
        internalB.clear();
        List<CablePart> cables = new ArrayList<>();
        for (VoxelPart p : node.parts) if (p instanceof CablePart c) cables.add(c);
        int n = cables.size();
        List<CablePart[]> pairs = new ArrayList<>();
        int[] root = groups(node, cables, ok, pairs);
        Map<Integer, Conductor> byRoot = new java.util.LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            CablePart c = cables.get(i);
            Conductor k = byRoot.computeIfAbsent(find(root, i), r -> new Conductor(c.tier, c.spec, c.face));
            k.parts.add(c);
            of.put(c, k);
        }
        conductors.addAll(byRoot.values());
        for (Conductor k : conductors) if (k.valid()) k.make();
        // (a pair can also come from same-cable pieces on one face that the union didn't group: none, by the rule)
        java.util.Set<Long> done = new java.util.HashSet<>();
        for (CablePart[] pq : pairs) {
            Conductor a = of.get(pq[0]), b = of.get(pq[1]);
            if (a == b || !a.valid() || !b.valid() || a.isBurntNow() || b.isBurntNow()) continue;
            if (!NodeBase.compareConnectionMask(a.mask(), b.mask())) continue;
            int ia = conductors.indexOf(a), ib = conductors.indexOf(b);
            if (!done.add((long) Math.min(ia, ib) << 32 | Math.max(ia, ib))) continue;
            if (a.load != null && b.load != null) internalE.add(new ElectricalConnection(a.load, b.load));
            if (a.thermal != null && b.thermal != null) internalT.add(new ThermalConnection(a.thermal, b.thermal));
            if (a.port != null && b.port != null) internalB.add(new mods.eln.bus.BusPort[]{a.port, b.port});
        }
    }

    /**
     * cables (pieces of node) grouped as stored joints make conductors: pieces of one cable on one face joined by a
     * same-block CONT or SPLICE that ok accepts (knuckles alone). Returns each piece's group (a root index, find
     * applied); joints between pieces that don't group (other cable or face, a knuckle) go to pairs if it isn't null.
     * The one grouping for building the network and for adopting a save (VoxelNode.Adoption).
     */
    static int[] groups(VoxelNode node, List<CablePart> cables, java.util.function.Predicate<int[]> ok, List<CablePart[]> pairs) {
        int n = cables.size();
        Map<CablePart, Integer> idx = new java.util.IdentityHashMap<>();
        for (int i = 0; i < n; i++) idx.put(cables.get(i), i);
        int[] root = new int[n];
        for (int i = 0; i < n; i++) root[i] = i;
        for (CablePart a : cables)
            for (int[] j : a.joints) {
                int kind = CableLinks.kind(j);
                if ((kind != CableLinks.CONT && kind != CableLinks.SPLICE) || j[2] != 0 || j[3] != 0 || j[4] != 0 || !ok.test(j)) continue;
                if (!(node.partById(j[5]) instanceof CablePart b) || !idx.containsKey(b) || b == a) continue;
                if (joinsInto(a, b)) {
                    int ra = find(root, idx.get(a)), rb = find(root, idx.get(b));
                    if (ra != rb) root[ra] = rb;
                } else if (pairs != null) pairs.add(new CablePart[]{a, b});
            }
        for (int i = 0; i < n; i++) root[i] = find(root, i);
        return root;
    }

    /** Do a joint's two pieces make one conductor (one cable, one face, no knuckle), rather than a pair of them? */
    static boolean joinsInto(CablePart a, CablePart b) {
        return !a.isKnuckle() && !b.isKnuckle() && a.sameCable(b) && a.face == b.face;
    }

    private static int find(int[] root, int i) {
        while (root[i] != i) i = root[i] = root[root[i]];
        return i;
    }

    /** The conductors that hold together, burnt ones too. */
    List<Conductor> valid() {
        List<Conductor> out = new ArrayList<>();
        for (Conductor k : conductors) if (k.valid()) out.add(k);
        return out;
    }

    /** The working conductors (in the simulation). */
    List<Conductor> live() {
        List<Conductor> out = new ArrayList<>();
        for (Conductor k : conductors) if (k.valid() && !k.isBurntNow()) out.add(k);
        return out;
    }

    void addToSimulation() {
        double ambient = mods.eln.sim.Ambient.relative(node.coordonate);
        for (Conductor k : live()) {
            if (k.thermal != null) k.thermal.ambient = ambient;
            if (k.load != null) Eln.simulator.addElectricalLoad(k.load);
            if (k.thermal != null) Eln.simulator.addThermalLoad(k.thermal);
            for (IProcess p : k.slow) Eln.simulator.addSlowProcess(p);
            for (IProcess p : k.thermalSlow) Eln.simulator.addThermalSlowProcess(p);
        }
        for (ElectricalConnection c : internalE) Eln.simulator.addElectricalComponent(c);
        for (ThermalConnection c : internalT) Eln.simulator.addThermalConnection(c);
        for (mods.eln.bus.BusPort[] l : internalB) mods.eln.bus.BusNet.link(l[0], l[1]);
    }

    /** The bus ports of its conductors (detached when the node disconnects). */
    List<mods.eln.bus.BusPort> busPorts() {
        List<mods.eln.bus.BusPort> out = new ArrayList<>();
        for (Conductor k : conductors) if (k.port != null) out.add(k.port);
        return out;
    }

    void removeFromSimulation() {
        save();
        for (ElectricalConnection c : internalE) Eln.simulator.removeElectricalComponent(c);
        for (ThermalConnection c : internalT) Eln.simulator.removeThermalConnection(c);
        for (Conductor k : live()) {
            for (IProcess p : k.slow) Eln.simulator.removeSlowProcess(p);
            for (IProcess p : k.thermalSlow) Eln.simulator.removeThermalSlowProcess(p);
            if (k.thermal != null) Eln.simulator.removeThermalLoad(k.thermal);
            if (k.load != null) Eln.simulator.removeElectricalLoad(k.load);
        }
    }

    /** Copy each conductor's state into its pieces (for saving, or before a rebuild). */
    void save() {
        for (Conductor k : conductors) {
            if (!k.valid() || k.isBurntNow()) continue;
            for (CablePart p : k.parts) {
                p.u = k.load == null ? 0 : k.load.state;
                if (k.thermal != null) p.t = k.thermal.Tc;
            }
        }
    }

    /** The working conductor with a port at p, or null. */
    Conductor at(CablePart.Port p) {
        for (Conductor k : live())
            for (CablePart c : k.parts) for (CablePart.Port q : c.cablePorts()) if (q.equals(p)) return k;
        return null;
    }

    /** Every port of a working conductor. */
    List<CablePart.Port> ports() {
        List<CablePart.Port> out = new ArrayList<>();
        for (Conductor k : live()) for (CablePart c : k.parts) out.addAll(c.cablePorts());
        return out;
    }

    /** The brightest glow light of its thermal cables (0..15). */
    int glowLight() {
        int l = 0;
        for (Conductor k : live()) if (k.td != null) l = Math.max(l, k.glow.level);
        return l;
    }

    /** Each part's glow step (0: dark or not a thermal cable), in the node's part order (published to the client). */
    byte[] glowSteps(List<VoxelPart> parts) {
        java.util.Map<VoxelPart, Integer> step = new java.util.IdentityHashMap<>();
        for (Conductor k : live()) if (k.td != null && k.glowStep > 0) for (CablePart c : k.parts) step.put(c, k.glowStep);
        byte[] out = new byte[parts.size()];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Math.min(255, step.getOrDefault(parts.get(i), 0));
        return out;
    }

    /** Processes of the conductors (FaultNetwork relieves their watchdogs). */
    List<IProcess> slowProcesses() {
        List<IProcess> out = new ArrayList<>();
        for (Conductor k : live()) out.addAll(k.watchdogs);
        return out;
    }
}
