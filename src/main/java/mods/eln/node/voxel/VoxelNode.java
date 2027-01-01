package mods.eln.node.voxel;

import mods.eln.Eln;
import mods.eln.fluid.FluidWorld;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidDevice;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * A block that tracks which of its 16x16x16 voxels are used (notes/pipes/DESIGN.md section 2): a list of parts (pipes
 * now), none overlapping. One per block (NodeManager), uuid "v". Its pipes are fluid devices: their ends on the block's
 * faces couple with whatever is on the other side at the same spot (FluidWorld). No electrical or thermal side yet.
 */
public class VoxelNode extends mods.eln.node.six.SixNode implements FluidDevice {
    public static final String UUID = "v";
    /** Why a part doesn't fit, as a reason inside a sentence ("Can't fit valve: %1$"); a refusal on its own says
     *  SixNodeDescriptor.IN_THE_WAY. */
    static final String IN_THE_WAY = "something is in the way";
    /** Why a burst pipe takes no join or fitting (Baughn: players should fix burst pipes before reusing them): how one is mended. */
    static final String BURST_THERE = "the pipe is burst; break it and lay a new one";

    public final List<VoxelPart> parts = new ArrayList<>();
    private final BitSet used = new BitSet(4096);
    /** The six-node block this was converted from (its NBT), kept for a revert; null if built as a voxel node. */
    public CompoundTag legacy;
    /** The decorative block this one imitates (a stair a cable runs over...: Mimic), or null. */
    public net.minecraft.world.level.block.state.BlockState host;
    /** The imitated block's voxels carved away (the chisel), or null. */
    public BitSet carved;

    /** The voxels of the parts and hosted elements (not the imitated block). */
    public BitSet partsVoxels() {
        BitSet s = new BitSet(4096);
        for (VoxelPart p : parts) for (int[] b : p.taken()) fill(s, b);
        for (int f = 0; f < 6; f++) if (sideElementList[f] != null) fill(s, plate(f));
        for (int i = 6; i < SLOTS; i++) if (sideElementList[i] != null) for (int[] b : elementBoxes(i)) fill(s, b);
        return s;
    }

    /** What's left of the imitated block, as boxes (none without one). */
    public List<int[]> hostBoxes() {
        if (host == null || coordonate.world() == null) return List.of();
        if (carved == null || carved.isEmpty()) return Mimic.boxes(host, coordonate.world(), coordonate.pos());
        return Mimic.boxes(hostVoxels());
    }

    /** What's left of the imitated block, as voxels (none without one). */
    public BitSet hostVoxels() {
        if (host == null || coordonate.world() == null) return new BitSet();
        BitSet s = Mimic.voxels(Mimic.boxes(host, coordonate.world(), coordonate.pos()));
        if (carved != null) s.andNot(carved);
        return s;
    }

    /** The cables' conductors and their loads (server). */
    final CableNet cables = new CableNet(this);

    @Override
    public String getNodeUuid() {
        return UUID;
    }

    static int voxel(int x, int y, int z) {
        return (x * 16 + y) * 16 + z;
    }

    /** Bumped whenever the parts, sides, host or carving may have changed: VoxelNodeEntity's shape cache. */
    volatile int stamp;

    private void markUsed() {
        stamp++;
        used.clear();
        fillUsed(used, java.util.Set.of());
    }

    /** Mark in s the voxels taken by everything in the block (parts, devices, the imitated block) but the parts in skip. */
    private void fillUsed(BitSet s, java.util.Set<VoxelPart> skip) {
        for (VoxelPart p : parts) if (!skip.contains(p)) for (int[] b : p.taken()) fill(s, b);
        for (int f = 0; f < 6; f++) if (sideElementList[f] != null || isSideKept(f)) fill(s, plate(f));
        for (int i = 6; i < SLOTS; i++) if (sideElementList[i] != null) for (int[] b : elementBoxes(i)) fill(s, b);
        for (int[] b : hostBoxes()) fill(s, b);
    }

    /** Are the boxes' voxels all clear of taken? */
    public static boolean free(List<int[]> boxes, BitSet taken) {
        BitSet want = new BitSet(4096);
        for (int[] b : boxes) fill(want, b);
        return !want.intersects(taken);
    }

    /** The imitated block was mined: it drops, the parts stay (or the block goes if nothing is left). */
    public void clearHost(net.minecraft.world.entity.player.Player player) {
        if (host == null) return;
        var level = coordonate.world();
        var pos = coordonate.pos();
        if (level instanceof net.minecraft.server.level.ServerLevel sl && (player == null || !player.isCreative()))
            net.minecraft.world.level.block.Block.dropResources(host, sl, pos, null, player, player == null ? ItemStack.EMPTY : player.getMainHandItem());
        host = null;
        carved = null;
        markUsed();
        setNeedPublish(true);
        if (isEmptyNode()) removeEmptyBlock();
        else notifyNeighbor();   // (the block state stays, what leant on the imitated block drops: Support.keeps)
    }

    /** Nothing of ours is left: the block becomes what it imitated again, as wet as this one is now, or air. */
    public void removeEmptyBlock() {
        var level = coordonate.world();
        var pos = coordonate.pos();
        var h = host;
        var wet = net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
        if (h != null) h = h.trySetValue(wet, level.getBlockState(pos).getValueOrElse(wet, h.getValueOrElse(wet, false)));
        onBreakBlock();
        if (h != null) level.setBlock(pos, h, 3);
        else level.removeBlock(pos, false);
    }

    /**
     * The voxels a six-node element on face f (EA Direction int) takes: a plate 3 voxels thick on that face, inset 2
     * from its edges, so the edge midpoints (its ports) and cables round the inner corners stay free.
     */
    public static int[] plate(int f) {
        int face = Direction.fromInt(f).toEnumFacing().get3DDataValue();
        int n = CablePart.normalAxis(face);
        int[] b = {2, 2, 2, 14, 14, 14};
        b[n] = CablePart.plane(face) == 0 ? 0 : 13;
        b[n + 3] = CablePart.plane(face) == 0 ? 3 : 16;
        return b;
    }

    /** The voxels the model of the element on face f (EA Direction int) takes: where it is clicked and outlined. Its
     *  room (what else may go in the block) is still its plate. */
    public int[] elementBox(int slot) {
        var e = sideElementList[slot];
        if (e == null || e.sixNodeElementDescriptor == null) return slot < 6 ? plate(slot) : new int[6];
        return slotBox(e.sixNodeElementDescriptor, e.side.getInt(), e.ox, e.oy, e.oz);
    }

    /** The boxes of the element in a slot: on a face, its model box; off centre, its body and its pins' boxes. */
    public List<int[]> elementBoxes(int slot) {
        var e = sideElementList[slot];
        if (slot < 6 || e == null || e.sixNodeElementDescriptor == null) return List.of(elementBox(slot));
        int pinMask = 0;   // (the edges it connects on, as pins(e) and SixNode's publish have them)
        for (LRDU l : LRDU.values()) if (e.getConnectionMask(l) != 0) pinMask |= 1 << l.toInt();
        return deviceBoxes(e.sixNodeElementDescriptor, e.side, e.front, e.ox, e.oy, e.oz, pinMask);
    }

    /** The body of a device off centre (its model without the pins: SixNodeDescriptor.bodyExtents), clipped to the block. */
    public static int[] bodyBox(mods.eln.node.six.SixNodeDescriptor d, Direction side, LRDU front, int ox, int oy, int oz) {
        int[] r = rawBodyBox(d, side, front, ox, oy, oz);
        for (int k = 0; k < 6; k++) r[k] = Math.max(0, Math.min(16, r[k]));
        return r;
    }

    static int[] rawBodyBox(mods.eln.node.six.SixNodeDescriptor d, Direction side, LRDU front, int ox, int oy, int oz) {
        int face = side.toEnumFacing().get3DDataValue(), n = CablePart.normalAxis(face);
        int[] ext = d.bodyExtents(side, front);
        int[] c = {8 + ox, 8 + oy, 8 + oz};
        int[] r = {c[0], c[1], c[2], c[0], c[1], c[2]};
        for (LRDU l : LRDU.values()) {
            int dv = side.applyLRDU(l).toEnumFacing().get3DDataValue(), a = CablePart.normalAxis(dv);
            if (dv % 2 == 1) r[a + 3] = c[a] + ext[l.toInt()];
            else r[a] = c[a] - ext[l.toInt()];
        }
        int h = d.footprint()[1];
        r[n] = CablePart.plane(face) == 0 ? 0 : 16 - h;
        r[n + 3] = CablePart.plane(face) == 0 ? h : 16;
        return r;
    }

    /**
     * The boxes of a device off centre as the client works them out from what is published (its place, front and pin
     * mask: SixNode's publish, a bit per edge it connects on): its body, then its pins. elementBoxes is this with the
     * element's own mask.
     */
    public static List<int[]> deviceBoxes(mods.eln.node.six.SixNodeDescriptor d, Direction side, LRDU front, int ox, int oy, int oz, int pinMask) {
        List<int[]> out = new ArrayList<>();
        out.add(bodyBox(d, side, front, ox, oy, oz));
        out.addAll(pinBoxes(d, side, front, ox, oy, oz, l -> (pinMask & (1 << l.toInt())) != 0));
        return out;
    }

    /** The pin boxes of a device off centre on face f: one per edge `has` (client: the published pin mask). */
    public static List<int[]> pinBoxes(mods.eln.node.six.SixNodeDescriptor d, Direction side, LRDU front, int ox, int oy, int oz, java.util.function.Predicate<LRDU> has) {
        List<int[]> out = new ArrayList<>();
        for (LRDU l : LRDU.values()) if (has.test(l)) out.add(pinGeometry(d, side, front, ox, oy, oz, l)[1]);
        return out;
    }

    /** {tip (x, y, z), box, contact} of a pin toward edge l of a device off centre (block voxels): one voxel past its body. */
    static int[][] pinGeometry(mods.eln.node.six.SixNodeDescriptor d, Direction side, LRDU front, int ox, int oy, int oz, LRDU l) {
        int af = side.toEnumFacing().get3DDataValue(), n = CablePart.normalAxis(af), bh = d.bodyExtents(side, front)[l.toInt()];
        int[] c = {8 + ox, 8 + oy, 8 + oz};
        c[n] = CablePart.plane(af);
        int dv = side.applyLRDU(l).toEnumFacing().get3DDataValue(), a = CablePart.normalAxis(dv), b = 3 - n - a;
        boolean pos = dv % 2 == 1;
        int[] tip = c.clone();
        tip[a] += pos ? bh + 1 : -bh - 1;
        int[] box = new int[6], contact = new int[6];
        box[a] = pos ? c[a] + bh : c[a] - bh - 1;
        box[a + 3] = box[a] + 1;
        contact[a] = pos ? tip[a] : tip[a] - 1;
        contact[a + 3] = contact[a] + 1;
        for (int[] x : new int[][]{box, contact}) {
            x[b] = c[b] - 1;
            x[b + 3] = c[b] + 1;
            x[n] = CablePart.plane(af) == 0 ? 0 : 15;
            x[n + 3] = x[n] + 1;
        }
        return new int[][]{tip, box, contact};
    }

    /** A device's model box on face f (EA Direction int), its centre (ox, oy, oz) world voxels off the face's centre;
     *  clipped to the block. */
    public static int[] slotBox(mods.eln.node.six.SixNodeDescriptor d, int f, int ox, int oy, int oz) {
        int[] b = d.footprintBox(f);
        int[] o = {ox, oy, oz};
        int[] r = new int[6];
        for (int k = 0; k < 6; k++) r[k] = Math.max(0, Math.min(16, b[k] + o[k % 3]));   // (not past the block)
        return r;
    }

    /** Elements changed (placed, broken): the plates in the grid. */
    public void elementsChanged() {
        markUsed();
        setNeedPublish(true);
    }

    static void fill(BitSet s, int[] b) {
        for (int x = b[0]; x < b[3]; x++)
            for (int y = b[1]; y < b[4]; y++)
                for (int z = b[2]; z < b[5]; z++) s.set(voxel(x, y, z));
    }

    /** Is any voxel of the box (local voxels, [x0, x1) etc.) used? */
    /** A copy of the used voxels (for a route snapshot, RouteView). */
    /**
     * The voxels (block-local boxes; a pin's contact may lie one voxel past the block) a cable touching would be wired
     * to by today's contact rules: every cable piece (connectTouching across faces), every pin's contact of a device in a
     * slot (connectPins) and every fitting's (connectFittings). The router keeps an air run's clearance from these
     * (Router.surfaceStepBlocked; until joints alone decide links, #409).
     */
    List<int[]> wireBoxes() {
        List<int[]> out = new ArrayList<>();
        for (VoxelPart p : parts) {
            if (p instanceof CablePart c) out.addAll(c.boxes());
            if (p instanceof SignalFitting f) {
                int[][] pin = f.pin();
                if (pin != null) out.add(pin[2]);
            }
        }
        for (int i = 0; i < SLOTS; i++) if (sideElementList[i] != null) for (Pin pin : pins(sideElementList[i])) out.add(pin.contact());
        return out;
    }

    /** The ground of its supports a cable may rest on (Rests.ground; CableRouter.Space.ground). */
    public BitSet groundCopy() {
        return Rests.ground(parts, used, hostBoxes());
    }

    /** The router's data of this block (RouteView.voxelsOf), kept while nothing changes (stamp): its ground and
     *  supports are worked out once, not per query of the live view. */
    private RouteView.Voxels routeVoxels;
    private int routeStamp;

    RouteView.Voxels routeVoxels(List<int[]> hostBoxes) {
        RouteView.Voxels v = routeVoxels;
        if (v == null || routeStamp != stamp || !RouteView.Snapshot.sameBoxes(v.hostBoxes(), hostBoxes)) {
            routeVoxels = v = new RouteView.Voxels(usedCopy(), List.of(), List.copyOf(hostBoxes), wireBoxes(), List.copyOf(parts));
            routeStamp = stamp;
        }
        return v;
    }

    public BitSet usedCopy() {
        return (BitSet) used.clone();   // (routes keep a voxel of air from it themselves: CableRouter.CLEARANCE)
    }

    public boolean usedIn(int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = Math.max(0, x0); x < Math.min(16, x1); x++)
            for (int y = Math.max(0, y0); y < Math.min(16, y1); y++)
                for (int z = Math.max(0, z0); z < Math.min(16, z1); z++) if (used.get(voxel(x, y, z))) return true;
        return false;
    }

    /** Would this part fit (no voxel already used)? */
    public boolean fits(VoxelPart p) {
        return free(p.taken(), used);
    }

    /** Could the part go in (null), else why not. */
    public String canAdd(VoxelPart p) {
        if (p instanceof PipePart pipe && !pipe.valid()) return "a pipe piece doesn't fit its block";
        if (p instanceof CablePart c && !c.valid()) return "a cable piece doesn't fit its block";
        if (p instanceof AdapterPart a) {   // (its flange sits on its own stub's end)
            BitSet others = new BitSet(4096), want = new BitSet(4096);
            PipePart stub = stubOf(a);
            for (VoxelPart q : parts) if (q != stub) for (int[] b : q.taken()) fill(others, b);
            for (int[] b : a.boxes()) fill(want, b);
            if (stub == null) return "no pipe ends there";
            if (stub.burst) return mods.eln.i18n.I18N.tr(BURST_THERE);
            if (want.intersects(others)) return IN_THE_WAY;
        } else if (p instanceof CablePart c) {   // (cables joined to it may overlap it where they meet)
            BitSet others = new BitSet(4096), want = new BitSet(4096);
            for (VoxelPart q : parts)
                if (!(q instanceof CablePart o && o.touches(c))) for (int[] b : q.taken()) fill(others, b);
                else for (int[] b : ((CablePart) q).pads()) fill(others, b);   // (a joined cable's pads stay its own)
            for (int[] b : c.taken()) fill(want, b);
            if (want.intersects(others)) return IN_THE_WAY;
        } else if (!fits(p)) return IN_THE_WAY;
        return null;
    }

    /**
     * May a routed cable piece go in (G1, the server's gate for a route it may not have searched itself)? It must be
     * clear of everything the block uses: parts, device plates and bodies, kept sides, what is left of its imitated
     * block (VoxelNode.fillUsed); only an old cable it joins may meet it: one it touches with a join point of the route
     * (block-local voxels) on its line (joinedBy). canAdd let any touching cable of any tier overlap anywhere.
     */
    public String canAddRouted(CablePart c, List<int[]> joins) {
        if (!c.valid()) return "a cable piece doesn't fit its block";
        java.util.Set<VoxelPart> skip = new java.util.HashSet<>();
        for (VoxelPart q : parts)
            if (q instanceof CablePart o && mayMeet(o, c, joins)) skip.add(q);
        BitSet used = new BitSet(4096), want = new BitSet(4096);
        fillUsed(used, skip);
        for (VoxelPart q : skip) if (q instanceof CablePart o) for (int[] b : o.pads()) fill(used, b);
        for (int[] b : c.taken()) fill(want, b);
        return want.intersects(used) ? IN_THE_WAY : null;
    }

    /** May routed piece c take voxels of old cable piece o of its block: does it touch o, and a join point (block-local
     *  voxels) lie on o's line? The one rule, asked by the lay (canAddRouted) and of a route before it is shown
     *  (CablePlacer.overOld). */
    static boolean mayMeet(CablePart o, CablePart c, List<int[]> joins) {
        if (!CablePlacer.touchesIn(o, c)) return false;
        for (int[] j : joins) if (joinedBy(o, j)) return true;
        return false;
    }

    /**
     * Does a route with join point j (block-local voxels) join old cable piece o: is j on o's line? (A join point always
     * is on the line of the cable clicked: CablePlacer.branchEnd.) Not a cable beside it: cables lie 2 voxels apart, side by
     * side. What a join names, for the router's free voxels near it (CablePlacer.joinSpace), the overlap allowed
     * (mayMeet, which also wants the new piece to touch o) and the joints recorded (midRouteOk).
     */
    static boolean joinedBy(CablePart o, int[] j) {
        return o.passes(j[0], j[1], j[2]);
    }

    /** Add a part (a pipe laid here): null if done, else why not. */
    public String addPart(VoxelPart p) {
        String why = canAdd(p);
        if (why != null) return why;
        if (p instanceof PipePart pipe && pipe.fluid == null) pipe.makeNode(coordonate.y, mods.eln.sim.Ambient.kelvin(coordonate), null);
        parts.add(p);
        markUsed();
        changed();
        if (p instanceof AdapterPart) showAdapters();
        return null;
    }

    /** Take a part out (it drops if a player broke it). Returns true if the block is now empty. */
    public boolean removePart(int index, boolean drop) {
        if (index < 0 || index >= parts.size()) return parts.isEmpty();
        if (parts.get(index) instanceof SignalFitting f) CableLinks.forgetPoint(this, f.x(), f.y(), f.z());   // (a fitting fitted there later records its own)
        // a pipe goes with what is fitted on it (a client test: sensors left floating, reading nothing, when the pipe was
        // mined): sensors, safety, purge and breather valves (on its side or its end), and a valve it is a half of (a
        // valve between two halves can't work on one)
        if (parts.get(index) instanceof PipePart pipe) {
            List<VoxelPart> on = new ArrayList<>();
            for (VoxelPart q : parts)
                if (q instanceof SignalFitting f && !(q instanceof ValvePart) && pipe.passes(f.x(), f.y(), f.z())
                    || q instanceof SafetyValvePart sv && pipe.passes(sv.x, sv.y, sv.z)
                    || q instanceof ValvePart v && pipe.passes(v.x, v.y, v.z)) on.add(q);
            if (!on.isEmpty()) {
                VoxelPart self = parts.get(index);
                keepCut = true;   // (the valve's halves aren't mended: one of them is going)
                try {
                    for (VoxelPart q : on) removePart(parts.indexOf(q), drop);
                } finally {
                    keepCut = false;
                }
                index = parts.indexOf(self);
                if (index < 0) return isEmptyNode();
            }
        }
        if (parts.get(index) instanceof CablePart gone) {   // (an old fitting on it moves to the nearest piece left of its cable)
            CableNet.Conductor k = conductorOf(index);
            handOnWire(gone, k == null ? List.of() : k.parts);
        }
        VoxelPart p = parts.remove(index);
        if (p instanceof CablePart) CableLinks.forgetPiece(this, p.id);
        if (p instanceof PipePart) pruneJunctions();
        if (p instanceof ValvePart v && !keepCut) mergePipesAt(v.x, v.y, v.z);
        markUsed();
        if (drop && !partItem(p).isEmpty()) dropItem(partItem(p));
        changed();
        // a fitting's signal load (and a sensor's output process) leaves the simulation with it: the reconnect above let
        // go of its links, and disconnectJob only takes the loads of the parts still here
        var goneBus = fittingBus(p);
        if (goneBus != null) mods.eln.bus.BusNet.detach(List.of(goneBus));
        ElectricalLoad gone = fittingLoad(p);
        if (gone != null && isAdded()) {
            if (p instanceof PipeSensorPart sp) Eln.simulator.removeElectricalComponent(sp.outProcess);
            Eln.simulator.removeElectricalLoad(gone);
        }
        return isEmptyNode();
    }

    /** A valve going with one of its halves (removePart): its cut stays. */
    private boolean keepCut;

    /**
     * The two pipes a valve stood between become one pipe again, holding what both held (Lashtear 2026-11-28: the cut
     * stayed after the valve was taken out, and no valve fitted there again: neither half passed the point). Not where
     * a junction or a third pipe is, nor pipes of two sizes or one burst. True if it joined them (the caller then calls changed()).
     */
    private boolean mergePipesAt(int x, int y, int z) {
        List<PipePart> arms = armsAt(x, y, z);
        if (arms.size() != 2 || junctionAt(x, y, z) != null) return false;
        PipePart a = arms.get(0), b = arms.get(1);
        if (!a.spec.equals(b.spec) || a.burst != b.burst) return false;
        int[] pa = endingAt(a.points, x, y, z, true), pb = endingAt(b.points, x, y, z, false);
        int[] all = new int[pa.length + pb.length - 3];
        System.arraycopy(pa, 0, all, 0, pa.length);
        System.arraycopy(pb, 3, all, pa.length, pb.length - 3);
        // (the seam is no corner on a straight pipe: drop the point)
        int i = pa.length - 3;
        int same = 0;
        for (int k = 0; k < 3; k++) if (all[i - 3 + k] == all[i + k] && all[i + k] == all[i + 3 + k]) same++;
        if (same == 2) {
            int[] cut = new int[all.length - 3];
            System.arraycopy(all, 0, cut, 0, i);
            System.arraycopy(all, i + 3, cut, i, all.length - i - 3);
            all = cut;
        }
        PipePart whole = new PipePart(a.spec, all);
        if (!whole.valid()) return false;
        if (a.fluid != null) mods.eln.fluid.FluidWorld.writeBackOf(a.fluid);
        if (b.fluid != null) mods.eln.fluid.FluidWorld.writeBackOf(b.fluid);
        whole.burst = a.burst;
        whole.burstDir = a.burstDir >= 0 ? a.burstDir : b.burstDir;
        whole.makeNode(coordonate.y, mods.eln.sim.Ambient.kelvin(coordonate), null);
        if (a.fluid != null && b.fluid != null) {
            whole.fluid.setShareOf(a.fluid, 1);
            whole.fluid.addShareOf(b.fluid, 1);
            whole.fluid.update();
        }
        if (!Double.isNaN(a.wallTemp) && !Double.isNaN(b.wallTemp))
            whole.wallTemp = (a.wallTemp * a.length() + b.wallTemp * b.length()) / Math.max(1, a.length() + b.length());
        parts.set(parts.indexOf(a), whole);
        parts.remove(b);
        return true;
    }

    /** A pipe's points turned so that (x, y, z) is its last point (or its first). */
    private static int[] endingAt(int[] points, int x, int y, int z, boolean last) {
        int n = points.length;
        boolean atEnd = points[n - 3] == x && points[n - 2] == y && points[n - 1] == z;
        if (atEnd == last) return points;
        int[] out = new int[n];
        for (int i = 0; i < n; i += 3) System.arraycopy(points, n - 3 - i, out, i, 3);
        return out;
    }

    /** GameTests: the item a part drops. */
    public static ItemStack partItemForTests(VoxelPart p) {
        return partItem(p);
    }

    /** The item a part was made from (what it drops), or empty: a burst pipe, a burnt cable. */
    static ItemStack partItem(VoxelPart p) {
        if (p instanceof PipePart pipe) return pipe.burst ? ItemStack.EMPTY : PipeKitItem.forPipe(pipe.spec, pipe.length());
        if (p instanceof CablePart c) return c.burnt != null ? ItemStack.EMPTY : CableKitItem.kit(c.tier, c.spec, c.dropLength());
        if (p instanceof ValvePart v) return valveItem(v);
        if (p instanceof AdapterPart) return new ItemStack(mods.eln.registry.ElnRegistry.PIPE_ADAPTER.get());
        if (p instanceof SafetyValvePart sv) return new ItemStack(switch (sv.mode) {
            case SafetyValvePart.PURGE -> mods.eln.registry.ElnRegistry.PIPE_PURGE_VALVE.get();
            case SafetyValvePart.BREATHER -> mods.eln.registry.ElnRegistry.PIPE_BREATHER_VALVE.get();
            default -> mods.eln.registry.ElnRegistry.PIPE_SAFETY_VALVE.get();
        });
        if (p instanceof PipeSensorPart s) return sensorItem(s);
        return ItemStack.EMPTY;
    }

    /** Middle-click: the device, cable, pipe or fitting under the crosshair, else the imitated block. */
    @Override
    public ItemStack pickItem(net.minecraft.world.phys.BlockHitResult hit, net.minecraft.world.level.LevelReader level) {
        return pickItem(hit == null ? VoxelPick.NONE : aimed((net.minecraft.world.phys.Vec3) null, hit.getLocation()), level);
    }

    /** pickItem for what is aimed at (VoxelNodeBlock: by the player's line of sight). */
    ItemStack pickItem(Aimed a, net.minecraft.world.level.LevelReader level) {
        if (a.element() >= 0 && getElement(a.element()) != null) return getElement(a.element()).getDropItemStack();
        if (a.part() >= 0 && !pickPart(parts.get(a.part())).isEmpty()) return pickPart(parts.get(a.part()));
        if (host != null) return host.getCloneItemStack(level, coordonate.pos(), false);
        for (VoxelPart p : parts) if (!pickPart(p).isEmpty()) return pickPart(p);
        return super.pickItem(null, level);
    }

    /** A part's item for a middle-click: a cable or pipe as a one-block kit of its tier (burnt or burst too). */
    static ItemStack pickPart(VoxelPart p) {
        if (p instanceof PipePart pipe) return PipeKitItem.forPipe(pipe.spec, 16);
        if (p instanceof CablePart c) return CableKitItem.kit(c.tier, c.spec, 16);
        return partItem(p);
    }

    /** The item a pipe sensor was fitted from. */
    static ItemStack sensorItem(PipeSensorPart s) {
        return new ItemStack(s.sensing == PipeSensorPart.PRESSURE ? mods.eln.registry.ElnRegistry.PIPE_PRESSURE_SENSOR.get()
            : s.sensing == PipeSensorPart.TEMPERATURE ? mods.eln.registry.ElnRegistry.PIPE_TEMPERATURE_SENSOR.get()
            : s.sensing == PipeSensorPart.BUS ? mods.eln.registry.ElnRegistry.PIPE_BUS_SENSOR.get()
            : mods.eln.registry.ElnRegistry.PIPE_QUALITY_SENSOR.get());
    }

    /** The item a valve was fitted from. */
    static ItemStack valveItem(ValvePart v) {
        return new ItemStack(switch (v.mode) {
            case ValvePart.CONTROL -> mods.eln.registry.ElnRegistry.PIPE_CONTROL_VALVE.get();
            case ValvePart.THROTTLE -> mods.eln.registry.ElnRegistry.PIPE_THROTTLE_VALVE.get();
            case ValvePart.PRESSURE -> mods.eln.registry.ElnRegistry.PIPE_PRESSURE_VALVE.get();
            default -> mods.eln.registry.ElnRegistry.PIPE_VALVE.get();
        });
    }

    /**
     * A carved block stays a voxel block when its last part or device goes: turning back into what it imitated would
     * fill the carving in (Baughn 2026-11-08: removing a cable took the chisel's cut-out with it).
     */
    public boolean keepsCarving() {
        return host != null && carved != null && !carved.isEmpty();
    }

    /**
     * The last part or device went from an imitating block: it becomes the stair (or whatever it imitated) again, unless
     * it's carved, when it stays as it is. True if it imitates something (the caller mustn't remove the block then).
     */
    public boolean lastPartGone() {
        if (host == null) return false;
        if (!keepsCarving()) removeEmptyBlock();
        return true;
    }

    /** /elnlab thermalscan: names its conductors' thermal loads ("cable NAME xPIECES at POS"). */
    public void nameThermalLoads(java.util.Map<mods.eln.sim.ThermalLoad, String> out) {
        for (CableNet.Conductor k : cables.conductors)
            if (k.thermal != null) out.put(k.thermal, "cable " + k.name() + " x" + k.parts.size() + " at " + coordonate);
    }

    /** The electrical loads of this block's cables and pipe fittings, by name (NetDump). */
    public void nameElectricalLoads(java.util.function.BiConsumer<mods.eln.sim.ElectricalLoad, String> out) {
        for (CableNet.Conductor k : cables.conductors) if (k.load != null) out.accept(k.load, "cable " + k.name());
        for (VoxelPart p : parts) {
            if (p instanceof ValvePart v && v.signal != null) out.accept(v.signal, "signal");
            if (p instanceof PipeSensorPart s && s.out != null) out.accept(s.out, "out");
        }
    }

    /** The electrical links between this block's cables (NetDump). */
    public java.util.List<? extends mods.eln.sim.mna.component.Component> cableLinks() {
        return cables.internalE;
    }

    /** What this node put into the simulation and the fluid world (GameTests: none of it may stay after the node goes):
     *  its conductors' loads and processes, its pipes' fluid nodes, its node connections. */
    public List<Object> simObjectsForTests() {
        List<Object> out = new ArrayList<>();
        for (CableNet.Conductor k : cables.conductors) {
            if (k.load != null) out.add(k.load);
            if (k.thermal != null) out.add(k.thermal);
            out.addAll(k.slow);
            out.addAll(k.thermalSlow);
            out.addAll(k.watchdogs);
        }
        for (VoxelPart p : parts) if (p instanceof PipePart pp && pp.fluid != null) out.add(pp.fluid);
        for (VoxelPart p : parts) if (p instanceof JunctionPart j && j.fluid != null) out.add(j.fluid);
        out.addAll(nodeConnectionList);
        return out;
    }

    /** Is part in a burnt conductor here? */
    boolean burntCable(CablePart part) {
        for (CableNet.Conductor k : cables.conductors) if (k.parts.contains(part)) return k.getBurnt() != null;
        return false;
    }

    /** The conductor holding part, as a burnable (Jade's burnt-out lines), or null. */
    public mods.eln.sim.process.destruct.IBurnable burnableOf(CablePart part) {
        for (CableNet.Conductor k : cables.conductors) if (k.parts.contains(part)) return k;
        return null;
    }

    /**
     * Mend the burnt conductor holding part (a burnt cable repaired with a kit: Baughn 2026-11-11). Found first, then
     * mended: the mend reconnects the node, which rebuilds the conductor list (a block with a second conductor threw).
     */
    void repairCable(CablePart part) {
        CableNet.Conductor found = null;
        for (CableNet.Conductor k : cables.conductors) if (k.parts.contains(part)) found = k;
        if (found != null) found.repair();
    }

    /** Nothing left: no parts, no elements (the block goes). */
    public boolean isEmptyNode() {
        return parts.isEmpty() && !getIfSideRemain();
    }

    /**
     * The part at the block-local point (0..1), or -1: VoxelPick among the parts alone, for a point with no viewer (a
     * fitting put on by code or a fake player, GameTests). The part holding it, else the nearest of those whose outline
     * (2 voxels fatter) holds it; a junction's nearest arm.
     */
    public int partAt(double x, double y, double z) {
        return VoxelPick.at(VoxelPick.Scene.of(parts), x, y, z).part();
    }

    /** Does a pipe have an inner end at (x, y, z)? */
    static boolean endsAt(PipePart pipe, int x, int y, int z) {
        for (int[] e : pipe.innerEnds()) if (e[0] == x && e[1] == y && e[2] == z) return true;
        return false;
    }

    /** The junction at (x, y, z), or null. */
    JunctionPart junctionAt(int x, int y, int z) {
        for (VoxelPart p : parts) if (p instanceof JunctionPart j && j.x == x && j.y == y && j.z == z) return j;
        return null;
    }

    /** The pipes with an inner end at (x, y, z). */
    List<PipePart> armsAt(int x, int y, int z) {
        List<PipePart> out = new ArrayList<>();
        for (VoxelPart p : parts) if (p instanceof PipePart pipe && endsAt(pipe, x, y, z)) out.add(pipe);
        return out;
    }

    /**
     * Junctions left with fewer than two arms go, and their contents with them, as a broken pipe's do (Baughn
     * 2026-11-25): given to the arm left, a junction full of water pressed into a short arm took its run to thousands of
     * bar, and it burst.
     */
    private void pruneJunctions() {
        for (int i = parts.size() - 1; i >= 0; i--)
            if (parts.get(i) instanceof JunctionPart j && armsAt(j.x, j.y, j.z).size() < 2) parts.remove(i);
    }

    /**
     * A brush on a power cable paints its insulation (Baughn 2026-11-06: colour is only its look). EA's brushes count
     * colours as the old dye damage (0 black .. 15 white), a spec as DyeColor ids (0 white .. 15 black).
     */
    boolean recolour(Player player, int index, CablePart c) {
        ItemStack held = player.getMainHandItem();
        if (!(mods.eln.item.BrushDescriptor.getDescriptor(held) instanceof mods.eln.item.BrushDescriptor brush)) return false;
        int colour = 15 - brush.getColor(held);
        if (CableSpec.twisted(c.tier)) {   // (its red and black twist takes no paint)
            player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(mods.eln.i18n.I18N.tr("A 1 kV cable's twist takes no paint")));
            return true;
        }
        if (colour == c.spec.colour() || !brush.use(held, player)) return true;
        CablePart n = new CablePart(c.tier, new CableSpec(c.spec.mm2(), colour), c.face, c.points);
        n.copyStateFrom(c);   // (only the colour changes: its id, links, hang, state stay)
        parts.set(index, n);
        changed();
        return true;
    }

    /** The next part id to give (VoxelPart.id): ids are never reused, so a stored link never finds a newer part. */
    int nextPartId = 1;
    /** Has this block connected under stored links (its implied joints recorded at least once)? Saved ("lk"): a block
     *  that never has (frozen since before, or never loaded) has no joints from the rules yet. */
    boolean linksRecorded;
    /**
     * Have this block's joints been authoritative (links freeze: connected with `[cables] linksFrozen` on)? Saved ("lf",
     * 1). Its joints are then the links: under the rules (the switch off, or an older version) a joint a rule finds that no
     * edit wrote is linked but not saved (CablePart.ruleOnly), so going back and forth never turns a contact into a link.
     * A block saved with stored links (`lk`) is adopted as it is; one without connects once under the rules (pending.all).
     */
    boolean linksFrozenBlock;


    /**
     * Give every part without an id (or with one another part already has) a new one. Called on load and whenever the
     * parts change: parts reach the list by addPart, addJoined, valve fitting and device cuts alike (routing phase 3).
     */
    void ensureIds() {
        ensureIds(false);
    }

    /** As ensureIds(); a part given its id now is new, so the next connect records what it touches (pending), unless
     *  the block is loading (its links are what the save says). */
    private void ensureIds(boolean loading) {
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (VoxelPart p : parts) if (p.id >= nextPartId) nextPartId = p.id + 1;
        for (VoxelPart p : parts) {
            if (p.id < 0 || !seen.add(p.id)) {
                p.id = nextPartId++;
                seen.add(p.id);
                if (!loading) {
                    pending.pieces.add(p.id);
                    if (p instanceof SignalFitting f) pending.points.add(Pending.point(f.x(), f.y(), f.z()));
                }
            }
        }
    }

    /**
     * What the next connect records joints for (links freeze, todo #681: links come from stored joints; the rules that
     * find contacts run only for what an edit just made, and write what they find as the editor's joints): new parts
     * (by id), devices placed or turned (by slot), fittings fitted, given their pin or turned (by point), machines placed
     * beside (by direction, EA's Direction int), or everything (a block never connected under stored links). A piece left by
     * a cut (cuts, by id) isn't new: it records only what the whole cable was joined to (CableLinks.held).
     */
    static final class Pending {
        final java.util.Set<Integer> pieces = new java.util.HashSet<>(), slots = new java.util.HashSet<>();
        final java.util.Map<Integer, List<int[]>> cuts = new java.util.TreeMap<>();
        final java.util.Set<Long> points = new java.util.HashSet<>();
        /** Per piece of a route (by id), the pieces of the same route it touches but isn't joined to: {dx, dy, dz of its
         *  block, id} (keepApart). Says what isn't recorded, so nothing by itself waits for it. */
        final java.util.Map<Integer, List<int[]>> apart = new java.util.TreeMap<>();
        int dirs;
        boolean all;

        boolean any() {
            return all || dirs != 0 || !pieces.isEmpty() || !cuts.isEmpty() || !slots.isEmpty() || !points.isEmpty();
        }

        void clear() {
            pieces.clear();
            cuts.clear();
            slots.clear();
            points.clear();
            apart.clear();
            dirs = 0;
            all = false;
        }

        static long point(int x, int y, int z) {
            return (long) (x + 64) << 16 | (long) (y + 64) << 8 | (z + 64);
        }

        /** Take o's items; of its machine faces only face (-1: all of them). */
        void add(Pending o, int face) {
            pieces.addAll(o.pieces);
            for (var e : o.cuts.entrySet()) addCut(e.getKey(), e.getValue());
            cuts.keySet().removeAll(pieces);   // (new altogether: all it touches is recorded)
            slots.addAll(o.slots);
            points.addAll(o.points);
            for (var e : o.apart.entrySet()) apart.computeIfAbsent(e.getKey(), i -> new ArrayList<>()).addAll(e.getValue());
            dirs |= face < 0 ? o.dirs : o.dirs & 1 << face;
            all |= o.all;
        }

        void addCut(int id, List<int[]> held) {
            if (!pieces.contains(id)) cuts.computeIfAbsent(id, i -> new ArrayList<>()).addAll(held);
        }

        /** Piece n was cut from piece old: it waits for what old waited for, and stays apart from what old did. */
        void inherit(int old, int n) {
            if (apart.containsKey(old)) apart.computeIfAbsent(n, i -> new ArrayList<>()).addAll(apart.get(old));
            if (pieces.contains(old)) {
                pieces.add(n);
                cuts.remove(n);
            } else if (cuts.containsKey(old)) addCut(n, cuts.get(old));
        }

        /** What is noted here of piece id (-1: of any piece) in the block at (dx, dy, dz), which went, goes: another piece may
         *  have its id later (a new block there counts from 1 again). */
        void forgetNamed(int id, int dx, int dy, int dz) {
            for (List<int[]> l : apart.values()) l.removeIf(a -> a[0] == dx && a[1] == dy && a[2] == dz && (id < 0 || a[3] == id));
            apart.values().removeIf(List::isEmpty);
            for (List<int[]> l : cuts.values())
                l.removeIf(j -> CableLinks.target(j) >= 0 && (id < 0 || j[5] == id) && j[2] == dx && j[3] == dy && j[4] == dz);
        }

        /** What is noted here of piece old in the block at (dx, dy, dz) holds for piece n, cut from it, too. */
        void alsoNames(int old, int n, int dx, int dy, int dz) {
            for (List<int[]> l : apart.values())
                for (int[] a : List.copyOf(l)) if (a[0] == dx && a[1] == dy && a[2] == dz && a[3] == old) l.add(new int[]{dx, dy, dz, n});
            for (List<int[]> l : cuts.values())
                for (int[] j : List.copyOf(l))
                    if (CableLinks.target(j) == old && j[2] == dx && j[3] == dy && j[4] == dz) {
                        int[] m = j.clone();
                        m[5] = n;
                        l.add(m);
                    }
        }

        /** Was the whole cable that piece id was cut from joined to what j names (j as that piece would hold it)? */
        boolean held(int id, int[] j) {
            for (int[] h : cuts.getOrDefault(id, List.of())) if (CableLinks.sameTarget(h, j)) return true;
            return false;
        }

        /** Must piece id stay unjoined to the piece other in the block at (dx, dy, dz)? */
        boolean apart(int id, int dx, int dy, int dz, int other) {
            for (int[] a : apart.getOrDefault(id, List.of())) if (a[0] == dx && a[1] == dy && a[2] == dz && a[3] == other) return true;
            return false;
        }

        net.minecraft.nbt.CompoundTag write(int face) {
            net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
            t.putInt("f", face);
            t.putIntArray("p", pieces.stream().mapToInt(Integer::intValue).sorted().toArray());
            t.putIntArray("s", slots.stream().mapToInt(Integer::intValue).sorted().toArray());
            t.putLongArray("q", points.stream().mapToLong(Long::longValue).sorted().toArray());
            if (dirs != 0) t.putInt("d", dirs);
            if (all) t.putBoolean("a", true);
            if (!cuts.isEmpty()) {
                net.minecraft.nbt.ListTag l = new net.minecraft.nbt.ListTag();
                for (var e : cuts.entrySet()) {
                    net.minecraft.nbt.CompoundTag c = new net.minecraft.nbt.CompoundTag();
                    c.putInt("i", e.getKey());
                    net.minecraft.nbt.ListTag js = new net.minecraft.nbt.ListTag();
                    for (int[] j : e.getValue()) js.add(new net.minecraft.nbt.IntArrayTag(j));
                    c.put("j", js);
                    l.add(c);
                }
                t.put("c", l);
            }
            if (!apart.isEmpty()) {
                net.minecraft.nbt.ListTag l = new net.minecraft.nbt.ListTag();
                for (var e : apart.entrySet()) {
                    net.minecraft.nbt.CompoundTag n = new net.minecraft.nbt.CompoundTag();
                    n.putInt("i", e.getKey());
                    n.putIntArray("j", e.getValue().stream().flatMapToInt(java.util.Arrays::stream).toArray());
                    l.add(n);
                }
                t.put("n", l);
            }
            return t;
        }

        static Pending read(net.minecraft.nbt.CompoundTag t) {
            Pending p = new Pending();
            for (int i : t.getIntArray("p").orElse(new int[0])) p.pieces.add(i);
            for (int i : t.getIntArray("s").orElse(new int[0])) p.slots.add(i);
            for (long l : t.getLongArray("q").orElse(new long[0])) p.points.add(l);
            p.dirs = t.getIntOr("d", 0) & 0x3f;
            p.all = t.getBooleanOr("a", false);
            var l = t.getListOrEmpty("c");
            for (int i = 0; i < l.size(); i++) {
                var c = l.getCompoundOrEmpty(i);
                List<int[]> held = new ArrayList<>();
                var js = c.getListOrEmpty("j");
                for (int k = 0; k < js.size(); k++) js.getIntArray(k).filter(a -> a.length >= 2).ifPresent(held::add);
                p.cuts.put(c.getIntOr("i", -1), held);
            }
            l = t.getListOrEmpty("n");
            for (int i = 0; i < l.size(); i++) {
                int[] j = l.getCompoundOrEmpty(i).getIntArray("j").orElse(new int[0]);
                List<int[]> from = p.apart.computeIfAbsent(l.getCompoundOrEmpty(i).getIntOr("i", -1), k -> new ArrayList<>());
                for (int k = 0; k + 4 <= j.length; k += 4) from.add(java.util.Arrays.copyOfRange(j, k, k + 4));
            }
            return p;
        }
    }

    final Pending pending = new Pending();

    /** A device in slot was turned: what its pins touch now is recorded at the next connect. */
    public void scopeSlot(int slot) {
        CableLinks.forgetSlot(this, slot);   // (its unjoined pins may move: what they touch now is recorded afresh)
        pending.slots.add(slot);
    }

    /** Loaded without stored links: recorded again once the whole world is loaded (globalBoot), its neighbours there. */
    private boolean migrateAtBoot;
    /** An edit saved while this block was out of the simulation (an edit in a frozen block): replayed at globalBoot. */
    private Pending pendingAtBoot;

    @Override
    public void globalBoot() {
        super.globalBoot();
        dropAbsentDeferred();
        if (!migrateAtBoot && pendingAtBoot == null) return;
        if (migrateAtBoot) pending.all = true;
        if (pendingAtBoot != null) pending.add(pendingAtBoot, -1);
        migrateAtBoot = false;
        pendingAtBoot = null;
        if (isAdded()) reconnect();   // (out of the simulation still: pending waits, and is saved again)
    }

    /** p without the pieces and fitting points no longer in this block (to save: what went needs no record). */
    private Pending livePart(Pending p) {
        p.pieces.removeIf(id -> partById(id) == null);
        p.cuts.keySet().removeIf(id -> partById(id) == null);
        p.apart.keySet().removeIf(id -> partById(id) == null);
        p.points.removeIf(pt -> {
            for (VoxelPart q : parts) if (q instanceof SignalFitting f && Pending.point(f.x(), f.y(), f.z()) == pt) return false;
            return true;
        });
        return p;
    }

    /** Edits waiting for a neighbour that is surely not coming (mayHostLater false). */
    private void dropAbsentDeferred() {
        deferred.keySet().removeIf(f -> getNeighbor(Direction.fromInt(f)) == null && !mayHostLater(Direction.fromInt(f)));
    }

    /**
     * With no node toward d, may one come there without anything being placed: its chunk unloaded, or a block entity
     * (a Machine API machine or circuit is hosted from its block entity, a tick later) or an EA block there?
     */
    private boolean mayHostLater(Direction d) {
        var w = coordonate.world();
        if (w == null) return true;
        var pos = coordonate.pos().relative(d.toEnumFacing());
        if (!w.isLoaded(pos)) return true;
        return w.getChunkAt(pos).getBlockEntity(pos, net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.CHECK) != null
            || w.getBlockState(pos).getBlock() instanceof mods.eln.node.NodeBlock;
    }

    /** A device in slot changed what it holds (a Hub's cables): what its pins or edges touch is recorded at the next
     *  connect (saved with the block if it is out of the simulation). */
    public void scopeHeld(int slot) {
        pending.slots.add(slot);
    }

    @Override
    protected void elementPlaced(int slot) {
        pending.slots.add(slot);
    }

    @Override
    protected void elementRemoved(int slot) {
        CableLinks.forgetSlot(this, slot);   // (a device put there later records its own)
    }

    /**
     * A non-voxel node went for good (broken, replaced, blown up, burnt out; not its chunk unloading, nor a Machine API
     * machine's block entity unloading): the voxel blocks beside it forget their cables' joints to its faces (a machine
     * placed there later records its own).
     */
    public static void neighbourGone(mods.eln.node.NodeBase n) {
        if (n.coordonate == null || mods.eln.node.NodeManager.instance == null) return;
        for (Direction d : Direction.values())   // (and the edits waiting for it to join: it won't)
            if (n.getNeighbor(d) instanceof VoxelNode v) v.deferred.remove(d.getInverse().getInt());
        if (n instanceof VoxelNode v) {   // (a voxel block: its neighbours' joints into it, whatever the kind)
            CableLinks.forget(v);
            return;
        }
        for (Direction d : Direction.values())
            if (n.getNeighbor(d) instanceof VoxelNode v) CableLinks.forgetNeighbourTerms(v, d.getInverse().getInt());
    }

    /**
     * A non-voxel node was just placed (by a player, a command or a mod placing it; not a chunk loading): each voxel
     * block beside it records the links its cables make to it, and reconnects.
     */
    public static void neighbourPlaced(mods.eln.node.NodeBase n) {
        for (VoxelNode v : scopeNeighbours(n)) if (v.isAdded()) v.reconnect();
    }

    /** As neighbourPlaced, without the reconnect (the caller reconnects them): the voxel blocks beside n. */
    public static List<VoxelNode> scopeNeighbours(mods.eln.node.NodeBase n) {
        List<VoxelNode> out = new ArrayList<>();
        if (n.coordonate == null || mods.eln.node.NodeManager.instance == null) return out;
        for (Direction d : Direction.values())
            if (n.getNeighbor(d) instanceof VoxelNode v) {
                v.pending.dirs |= 1 << d.getInverse().getInt();
                out.add(v);
            }
        return out;
    }

    /** A fitting was turned or given its pin: what its pin touches is recorded at the next connect. */
    private void refit(SignalFitting f) {
        CableLinks.forgetPoint(this, f.x(), f.y(), f.z());   // (an old fitting's nearest-cable joint, or its pin's old way)
        pending.points.add(Pending.point(f.x(), f.y(), f.z()));
    }

    /** The part with this id, or null. */
    public VoxelPart partById(int id) {
        for (VoxelPart p : parts) if (p.id == id) return p;
        return null;
    }

    private void changed() {
        ensureIds();
        vents = null;
        valveLinks = null;
        junctionLinks = null;
        // (a sensor's flange looked up again on the next step: a pipe joined to its stub ends the stub)
        for (VoxelPart p : parts) if (p instanceof PipeSensorPart sp) sp.flangeAge = 0;
        tankEndsAge = 0;
        if (isAdded()) {
            if (hasFluid()) {
                FluidWorld.add(this);
                refreshTankEnds();
            }
            FluidWorld.changed(this);
            // cables: rebuild the conductors and their links (reconnect keeps their state through the pieces)
            // (and fittings with a signal: a pin on the face takes a cable in the next block, which must be joined or let
            // go when the fitting comes, turns or goes, cables here or not)
            boolean cable = false;
            for (VoxelPart p : parts) if (p instanceof CablePart || fittingLoad(p) != null || fittingBus(p) != null) cable = true;
            if (cable || cablesBuilt || fittingsBuilt) reconnect();
        }
        setNeedPublish(true);
        invalidateCapabilities();   // (an adapter added, removed or its pipe changed: pipes holding a cache look again)
        if (isAdded()) settleRests();
    }

    /** Has piece c here lost a rest (Rests.lost, with the blocks across its faces)? */
    private boolean restLost(CablePart c) {
        return Rests.lost(c, parts, hostBoxes(), f -> {
            int[] d = CableRouter.DV[f];
            VoxelNode v = at(d[0], d[1], d[2]);
            return v == null ? null : new Laying.Existing(null, v.parts, v.hostBoxes());
        });
    }

    /** A piece of a block, and that block. */
    record Placed(VoxelNode node, CablePart piece) {
        /** Has it lost a rest, with the parts as they are now? */
        boolean lost(CablePart c) {
            return node.restLost(c);
        }
    }

    /** The resting cables here and in the blocks beside that have lost a rest, as the parts are now (DevicePlacer's check:
     *  a cut that adds to them would drop a cable). */
    List<Placed> lostRests() {
        List<Placed> out = new ArrayList<>();
        for (int f = -1; f < 6; f++) {
            VoxelNode v = f < 0 ? this : at(CableRouter.DV[f][0], CableRouter.DV[f][1], CableRouter.DV[f][2]);
            if (v == null) continue;
            for (VoxelPart p : v.parts) if (p instanceof CablePart c && c.resting() && v.restLost(c)) out.add(new Placed(v, c));
        }
        return out;
    }

    /** How many lostRests() are there? */
    public int lostRestsForTests() {
        return lostRests().size();
    }

    /** Would a piece left by a cut or trim of a resting cable hang on air alone (no rest of its own, not on solid all along)? */
    boolean leavesHanging(DevicePlacer.Cut cut) {
        for (CablePart x : new CablePart[]{cut.a(), cut.b()})
            if (x != null && !x.resting() && !CablePlacer.supported(coordonate.world(), coordonate.pos(), x)) return true;
        return false;
    }

    /** Settling rests now (settleRests: its own removals call changed again). */
    private boolean settling;

    /**
     * Cables resting on a support that is gone break into kits (Baughn 2026-12-01, Q2): every piece here with a rest whose
     * support left this block (Rests.lost), and the air stretch that leaned on it, through CONT and SPLICE joints here
     * and in the voxel blocks beside, up to a piece held where it lies (on a face, resting, on an imitated block's
     * shape) or ending at a terminal. Each is removed (its joints forgotten) and its kit dropped where it lay, the kits
     * of a block poured together. Chains (a cable on a cable on a pipe) fall the same way. Every path a part leaves by
     * ends in changed(), and so here; DevicePlacer's trial cuts don't.
     */
    void settleRests() {
        if (settling) return;
        settling = true;
        try {
            for (int round = 0; round < 64; round++) {
                java.util.LinkedHashSet<CablePart> lost = new java.util.LinkedHashSet<>();
                for (VoxelPart p : parts) if (p instanceof CablePart c && c.resting() && restLost(c)) lost.add(c);
                if (lost.isEmpty()) break;
                breakAway(lost);
            }
            // (while this one is settling, so two blocks resting on each other don't wake each other for ever)
            wakeRestsAcross();
        } finally {
            settling = false;
        }
    }

    /**
     * A piece in a block beside may rest across the face on what was here (Baughn 2026-12-04): those blocks settle too,
     * as a removal here would have them (creative or not), and one left empty goes. Not into a chunk that isn't loaded
     * (as joinedPieces).
     */
    private void wakeRestsAcross() {
        for (int f = 0; f < 6; f++) {
            int[] d = CableRouter.DV[f];
            VoxelNode v = at(d[0], d[1], d[2]);
            if (v == null || v == this || !v.restsAcross(f ^ 1) || !v.loadedHere()) continue;
            boolean was = v.creativeRemoval;
            v.creativeRemoval = creativeRemoval;
            try {
                v.settleRests();
            } finally {
                v.creativeRemoval = was;
            }
            if (v.isEmptyNode() && !v.lastPartGone()) v.removeEmptyBlock();
        }
    }

    /** Has a piece here a rest across face f (3D value) of this block? */
    boolean restsAcross(int f) {
        for (VoxelPart p : parts)
            if (p instanceof CablePart c)
                for (int i = 0; i + CablePart.REST <= c.rests.length; i += CablePart.REST)
                    if (CablePart.across(c.rests, i) && Rests.acrossFace(java.util.Arrays.copyOfRange(c.rests, i, i + 6)) == f) return true;
        return false;
    }

    /** The pieces here, and the air stretches leaning on them (here and beside), removed and dropped as kits. */
    private void breakAway(java.util.Set<CablePart> start) {
        boolean noDrops = creativeRemoval;
        java.util.Map<VoxelNode, java.util.LinkedHashSet<CablePart>> drop = new java.util.LinkedHashMap<>();
        java.util.ArrayDeque<Object[]> todo = new java.util.ArrayDeque<>();
        for (CablePart c : start) {
            drop.computeIfAbsent(this, k -> new java.util.LinkedHashSet<>()).add(c);
            todo.add(new Object[]{this, c});
        }
        int cap = 4096;
        while (!todo.isEmpty() && cap-- > 0) {
            Object[] t = todo.poll();
            VoxelNode n = (VoxelNode) t[0];
            CablePart c = (CablePart) t[1];
            for (Object[] o : n.joinedPieces(c)) {
                VoxelNode m = (VoxelNode) o[0];
                CablePart q = (CablePart) o[1];
                if (drop.getOrDefault(m, new java.util.LinkedHashSet<>()).contains(q) || !m.leansOn(q)) continue;
                drop.computeIfAbsent(m, k -> new java.util.LinkedHashSet<>()).add(q);
                todo.add(new Object[]{m, q});
            }
        }
        // (this block's emptying is left to whoever took the support away: removePart answers whether it is empty)
        for (var e : drop.entrySet()) e.getKey().dropPieces(e.getValue(), e.getKey() != this, noDrops);
    }

    /** Does piece q here lean on what it is joined to: in the air (not held where it lies), not a knuckle, and with no
     *  terminal joint (an air end at a pin is held there)? */
    private boolean leansOn(CablePart q) {
        if (q.isKnuckle() || Rests.held(q, hostBoxes())) return false;
        for (int[] j : q.joints) {
            int k = CableLinks.kind(j);
            if (k == CableLinks.TERM_ELEMENT || k == CableLinks.TERM_NEIGHBOUR || k == CableLinks.TERM_FITTING) return false;
        }
        return true;
    }

    /** The cable pieces joined to piece c here by CONT or SPLICE, either way, here or in the voxel blocks beside: {node, piece}. */
    private List<Object[]> joinedPieces(CablePart c) {
        List<Object[]> out = new ArrayList<>();
        for (int[] j : c.joints) {
            int k = CableLinks.kind(j);
            if ((k != CableLinks.CONT && k != CableLinks.SPLICE) || j.length < 6) continue;
            VoxelNode m = at(j[2], j[3], j[4]);
            if (m != null && m.loadedHere() && m.partById(j[5]) instanceof CablePart q) out.add(new Object[]{m, q});
        }
        for (int dx = -1; dx <= 1; dx++)
            for (int dy = -1; dy <= 1; dy++)
                for (int dz = -1; dz <= 1; dz++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 1) continue;
                    VoxelNode m = at(dx, dy, dz);
                    if (m == null || !m.loadedHere()) continue;
                    for (VoxelPart p : m.parts)
                        if (p instanceof CablePart q && q != c)
                            for (int[] j : q.joints) {
                                int k = CableLinks.kind(j);
                                if ((k == CableLinks.CONT || k == CableLinks.SPLICE) && j.length >= 6 && j[2] == -dx && j[3] == -dy && j[4] == -dz && j[5] == c.id) {
                                    out.add(new Object[]{m, q});
                                    break;
                                }
                            }
                }
        return out;
    }

    /** Is its chunk loaded (kits can be dropped there)? A block whose chunk isn't is left as it is. */
    private boolean loadedHere() {
        var w = coordonate.world();
        return w != null && w.isLoaded(coordonate.pos());
    }

    /** Remove these pieces and drop their kits here, poured together (KitItem.pour); the block goes if left empty and
     *  emptyGoes. */
    private void dropPieces(java.util.Set<CablePart> gone, boolean emptyGoes, boolean noDrops) {
        List<ItemStack> kits = new ArrayList<>();
        boolean was = settling;
        settling = true;   // (its own removals settle once, after)
        try {
            for (CablePart c : gone) {
                int i = parts.indexOf(c);
                if (i < 0) continue;
                ItemStack kit = partItem(c);
                removePart(i, false);
                if (kit.isEmpty()) continue;
                for (ItemStack k : kits) if (!kit.isEmpty()) KitItem.pour(kit, k);
                if (!kit.isEmpty()) kits.add(kit);
            }
        } finally {
            settling = was;
        }
        if (!noDrops) for (ItemStack k : kits) if (!k.isEmpty()) dropItem(k);
        boolean c0 = creativeRemoval;
        creativeRemoval = noDrops;   // (a chain falling here drops as the first did)
        try {
            if (!was) settleRests();
        } finally {
            creativeRemoval = c0;
        }
        if (emptyGoes && isEmptyNode()) removeEmptyBlock();
    }

    /** Were there conductors at the last connect (a removed last cable must reconnect too)? */
    private boolean cablesBuilt;
    /** Were there fittings with a signal at the last connect (a removed one's links across a face must go too)? */
    private boolean fittingsBuilt;

    // ---- fluid

    @Override
    public Object fluidLevel() {
        return coordonate.dimention;
    }

    @Override
    public long fluidPos() {
        return coordonate.pos().asLong();
    }

    /** A pipe's or junction's node: its part's id. */
    @Override
    public int fluidNodeId(mods.eln.sim.fluid.FluidNode n) {
        for (VoxelPart p : parts)
            if (p instanceof PipePart pipe && pipe.fluid == n || p instanceof JunctionPart j && j.fluid == n) return p.id;
        return -1;
    }

    @Override
    public List<FluidPort> fluidPorts() {
        List<FluidPort> out = new ArrayList<>();
        long pos = coordonate.pos().asLong();
        for (VoxelPart p : parts) out.addAll(p.ports(pos));
        return out;
    }

    /** Pipes whose inner ends meet at the same point are joined (a junction). */
    @Override
    public List<List<mods.eln.sim.fluid.FluidNode>> fluidJoins() {
        java.util.Map<Integer, List<mods.eln.sim.fluid.FluidNode>> at = new java.util.HashMap<>();
        java.util.Set<Integer> valves = new java.util.HashSet<>();
        for (VoxelPart p : parts) if (p instanceof ValvePart v) valves.add(voxel(v.x, v.y, v.z));
        // (nor at a junction: its arms link to its own node, fluidLinks; one rule, whatever else meets there)
        for (VoxelPart p : parts) if (p instanceof JunctionPart j) valves.add(voxel(j.x, j.y, j.z));
        for (VoxelPart p : parts)
            if (p instanceof PipePart pipe && pipe.fluid != null)
                for (int[] e : pipe.innerEnds())
                    if (!valves.contains(voxel(e[0], e[1], e[2])))   // (a valve's two pipes meet through it, not joined)
                        at.computeIfAbsent(voxel(e[0], e[1], e[2]), k -> new ArrayList<>()).add(pipe.fluid);
        List<List<mods.eln.sim.fluid.FluidNode>> out = new ArrayList<>();
        for (var g : at.values()) if (g.size() > 1) out.add(g);
        return out;
    }

    /** Each valve links the two pipes that end at it, as far open as it is (kept while the parts don't change: the
     *  control and throttle valves set their link's opening every step, beforeFluidStep). */
    @Override
    public List<Link> fluidLinks() {
        List<Link> out = valveLinks();
        if (junctionLinks == null) {
            junctionLinks = new ArrayList<>();
            for (VoxelPart p : parts)
                if (p instanceof JunctionPart j && j.fluid != null)
                    for (PipePart arm : armsAt(j.x, j.y, j.z)) if (arm.fluid != null) junctionLinks.add(armLink(arm, j));
        }
        out.addAll(junctionLinks);
        return out;
    }

    private List<Link> junctionLinks;

    /**
     * An arm's link to its junction: from the arm's end, at that end's height on its piece, with the end's own
     * conductance (as at a port: half the piece's length to it); a horizontal end is an opening as tall as the bore
     * (as a pipe's end on a side face), a vertical end a point at its end; the junction's side is an opening as tall as
     * its body. So, as between two pipes' ends, a vertical arm gets the counter-flow pair (liquid down out of a sealed
     * riser while the junction's gas goes up into it: LabAgent's review) and a level arm one edge across the two
     * openings.
     */
    static Link armLink(PipePart arm, JunctionPart j) {
        int[] pts = arm.points;
        boolean first = pts[0] == j.x && pts[1] == j.y && pts[2] == j.z;
        int k = first ? 3 : pts.length - 6;
        boolean vertical = pts[k] == j.x && pts[k + 2] == j.z;
        double draw = arm.heightVoxels() == arm.bore() ? 0.5 : (j.y - arm.minY()) / (double) arm.heightVoxels();
        double span = vertical ? 0 : Math.min(1, arm.bore() / (double) arm.heightVoxels());
        double k0 = 2 * arm.spec.kPerBlock() * 16.0 / Math.max(1, arm.length());
        Link l = new Link(arm.fluid, draw, j.fluid, 0.5, k0).spans(span, 1);
        // (a vertical arm also gets the exchange, the upper side first: an arm over the junction from its foot to the
        // junction's top, the junction over an arm from its floor; the counter-flow pair alone held a riser's condensate
        // up against steam rising through it)
        if (vertical) l.upright(pts[k + 1] > j.y ? 1 : 2, pts[k + 1] > j.y ? draw : 0, pts[k + 1] > j.y ? 1 : draw);
        return l;
    }

    private List<Link> valveLinks() {
        if (valveLinks != null) return new ArrayList<>(valveLinks.keySet());
        valveLinks = new java.util.LinkedHashMap<>();
        for (VoxelPart p : parts) {
            if (!(p instanceof ValvePart v)) continue;
            List<PipePart> ends = new ArrayList<>();
            for (VoxelPart q : parts)
                if (q instanceof PipePart pipe && pipe.fluid != null)
                    for (int[] e : pipe.innerEnds()) if (e[0] == v.x && e[1] == v.y && e[2] == v.z) ends.add(pipe);
            if (ends.size() != 2) continue;
            PipePart a = ends.get(0), b = ends.get(1);
            // (a pressure valve passes one way, in its arrow's direction: a is the pipe before it)
            if (v.mode == ValvePart.PRESSURE && side(a, v) == v.flow) {
                PipePart t = a;
                a = b;
                b = t;
            }
            double k = Math.min(a.spec.kPerBlock(), b.spec.kPerBlock()) * (v.mode == ValvePart.PRESSURE ? 1 : 4);   // (a quarter block of pipe; a
            // pressure valve's seat is narrower, a block's worth, so it can hold its set point without overshooting)
            // (a valve meters by the orifice law, its seat the smaller pipe's bore area: PipeSpec.volumePerBlock is m^3 a metre)
            // (it passes what stands at its own place in the run: on a level run the bottom of the bore, so liquid along
            // the bottom goes through; on an upright one its own height. It drew half way up each piece before it, so a run
            // with a riser before it had to fill half full before a drop passed: Baughn 2026-11-24, "unrealistic")
            Link l = new Link(a.fluid, valveDraw(a, v), b.fluid, valveDraw(b, v), k).area(Math.min(a.spec.volumePerBlock(), b.spec.volumePerBlock()));
            if (v.mode == ValvePart.PRESSURE) l.kind(mods.eln.sim.fluid.FluidEdge.Kind.REGULATOR);
            // (an upright valve also passes the exchange, as far open as it is: condensate down through it against steam
            // rising; a pressure valve holds its set point one way and gets none)
            else if (v.axis == 1) l.upright(side(a, v) > 0 ? 1 : 2, Double.NaN, Double.NaN);
            l.open = v.opening();
            valveLinks.put(l, v);
        }
        return new ArrayList<>(valveLinks.keySet());
    }

    private java.util.Map<Link, ValvePart> valveLinks;

    /** Where on pipe's node a valve at v draws (0..1): the bottom of the bore at the valve on a level run, the valve's
     *  own height on an upright one. */
    double valveDraw(PipePart pipe, ValvePart v) {
        mods.eln.sim.fluid.FluidNode n = pipe.fluid;
        double at = coordonate.y + (v.y - (v.axis == 1 ? 0 : pipe.bore() / 2.0)) / 16.0;
        return n.height > 0 ? Math.max(0, Math.min(1, (at - n.z) / n.height)) : 0.5;
    }

    /** Which side of a valve, along its axis, a pipe ending at it lies on (+1 or -1). */
    static int side(PipePart pipe, ValvePart v) {
        int[] at = {v.x, v.y, v.z};
        for (int i = 0; i + 2 < pipe.points.length; i += 3) {
            int d = pipe.points[i + v.axis] - at[v.axis];
            if (d != 0) return d > 0 ? 1 : -1;
        }
        return 1;
    }

    /** The adapter on that face (for the fluid capability), or null. */
    public AdapterPart adapterOn(int face) {
        for (VoxelPart p : parts) if (p instanceof AdapterPart a && a.face == face) return a;
        return null;
    }

    /** Fit a valve in the pipe running straight through the block's centre (it is cut there into two). */
    public String addValve() {
        return addValve(8, 8, 8);
    }

    /**
     * The free lattice point (4, 8, 12 each way) on pipe nearest the block-local point (hx, hy, hz; 0..1) for a fitting or
     * a route's join (PipePlacer.joinPoint): {x, y, z, axis}, the pipe's axis there (PipePart.straightAt), or null.
     * straight: only where it runs straight. Points a valve, safety valve or sensor already holds are skipped (a click
     * beside a sensor fitted the valve on the sensor's point, and said there was no room for its pin).
     */
    int[] fittingPoint(PipePart pipe, double hx, double hy, double hz, boolean straight) {
        int[] best = null;
        double bd = Double.MAX_VALUE;
        for (int x = 4; x <= 12; x += 4)
            for (int y = 4; y <= 12; y += 4)
                for (int z = 4; z <= 12; z += 4) {
                    if (!pipe.passes(x, y, z) || fittingAt(x, y, z)) continue;
                    int axis = pipe.straightAt(x, y, z);
                    if (straight && axis < 0) continue;
                    double d = (x - hx * 16) * (x - hx * 16) + (y - hy * 16) * (y - hy * 16) + (z - hz * 16) * (z - hz * 16);
                    if (d < bd) {
                        bd = d;
                        best = new int[]{x, y, z, axis};
                    }
                }
        return best;
    }

    /** Why no fitting goes on the part clicked (its index, -1: none), or null if it is a pipe: a fitting is there already,
     *  the block takes no more of its kind (taken; null: it does), or it is no pipe. */
    private String notOnPipe(int idx, String taken) {
        String there = idx < 0 ? null : fittingThere(parts.get(idx));
        if (there != null) return there;
        if (taken != null) return taken;
        return idx >= 0 && parts.get(idx) instanceof PipePart ? null : mods.eln.i18n.I18N.tr("must fit on a pipe");
    }

    /** A fitting whose place is found and checked goes in: null, as fitted. */
    private String addFitted(VoxelPart fitting) {
        parts.add(fitting);
        markUsed();
        changed();
        return null;
    }

    /** Why no fitting goes on pipe at the point picked for it (fittingPoint; null: none in the block), or null: burst, or
     *  no free straight stretch. */
    private String noFitting(PipePart pipe, int[] at) {
        if (at == null ? pipe.burst : burstAt(parts, at[0], at[1], at[2])) return mods.eln.i18n.I18N.tr(BURST_THERE);
        return at == null ? mods.eln.i18n.I18N.tr("no free straight stretch of pipe here") : null;
    }

    /** The pipe a safety valve sits on (the pipe passing through its point). */
    PipePart pipeUnder(SafetyValvePart v) {
        for (VoxelPart p : parts) if (p instanceof PipePart pipe && pipe.fluid != null && pipe.passes(v.x, v.y, v.z)) return pipe;
        return null;
    }

    /** Fit a safety valve on the pipe under the click, at the lattice point nearest the click, its outlet up if
     *  there is room, else the first side, else down (no player: Facing); set to the pipe's working pressure. */
    public String addSafetyValveNear(double hx, double hy, double hz) {
        return addSafetyValveNear(hx, hy, hz, false);
    }

    /** ... or a purge valve (gas only), set just over the air's pressure. */
    public String addSafetyValveNear(double hx, double hy, double hz, boolean purge) {
        return addSafetyValveNear(hx, hy, hz, purge ? SafetyValvePart.PURGE : SafetyValvePart.SAFETY);
    }

    /** Why nothing fits where a fitting is clicked, naming it (AdventurAgent 2026-11-28: a control valve clicked on a
     *  purge valve said "must fit on a pipe"); null for a part that is no fitting. */
    static String fittingThere(VoxelPart p) {
        if (p instanceof SafetyValvePart sv)
            return sv.breather ? mods.eln.i18n.I18N.tr("a breather valve is already there")
                : sv.purge ? mods.eln.i18n.I18N.tr("a purge valve is already there") : mods.eln.i18n.I18N.tr("a safety valve is already there");
        if (p instanceof ValvePart) return mods.eln.i18n.I18N.tr("a valve is already there");
        if (p instanceof PipeSensorPart) return mods.eln.i18n.I18N.tr("a sensor is already there");
        return null;
    }

    /** ... of any mode (SafetyValvePart.SAFETY, PURGE, BREATHER; a breather has no set pressure: the air's). */
    public String addSafetyValveNear(double hx, double hy, double hz, int mode) {
        return addSafetyValveNear(partAt(hx, hy, hz), hx, hy, hz, mode, Double.NaN, null);
    }

    /** A safety valve fitted by a click: as addValveAimed; its outlet toward the player if it can (Facing). */
    public String addSafetyValveAimed(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit, int mode) {
        VoxelPick.Met m = met(eye, hit);
        return addSafetyValveNear(m.what().part(), m.x(), m.y(), m.z(), mode, Double.NaN, eye);
    }

    /**
     * A safety, purge or breather valve on the side of a stub off a device's side or lower flange (FlangeStub; Baughn
     * 2026-12-20: valves fit on any flange, as sensors do), at its lattice point (x, y, z), its outlet toward the eye if
     * it can (Facing), as one clicked on a pipe there. setPa: its first setting (NaN: firstSetPa). Null if fitted, else
     * why not.
     */
    String addSafetyValveOnSide(PipePart stub, int x, int y, int z, int mode, double setPa, net.minecraft.world.phys.Vec3 eye) {
        return addSafetyValveNear(parts.indexOf(stub), x / 16.0, y / 16.0, z / 16.0, mode, setPa, eye);
    }

    /** Has a safety valve's body room, clear of taken: not cut by the block's edge to under 4 voxels across. */
    static boolean outletRoom(SafetyValvePart v, BitSet taken) {
        int[] b = v.boxes().get(0);
        if (b[3] - b[0] < 4 || b[4] - b[1] < 4 || b[5] - b[2] < 4) return false;   // (cut off by the block's edge)
        return free(v.boxes(), taken);
    }

    /** Why the block takes no (other) safety, purge or breather valve, or null: one to a block. */
    String safetyValveTaken() {
        for (VoxelPart q : parts)
            if (q instanceof SafetyValvePart sv)
                return sv.breather ? mods.eln.i18n.I18N.tr("block already has a breather valve")
                    : sv.purge ? mods.eln.i18n.I18N.tr("block already has a purge valve") : mods.eln.i18n.I18N.tr("block already has a safety valve");
        return null;
    }

    /** A new valve's set pressure by its mode: a purge valve's just over the air's, a breather's the air's, a safety
     *  valve's its pipe's. */
    private static double firstSetPa(PipePart pipe, int mode) {
        return switch (mode) {
            case SafetyValvePart.PURGE -> SafetyValvePart.PURGE_PA;
            case SafetyValvePart.BREATHER -> mods.eln.sim.fluid.Water.P_ATM;
            default -> pipe.reliefPa();
        };
    }

    /**
     * A safety, purge or breather valve on the end of a pipe (Baughn 2026-11-28, after Lashtear's report that a
     * breather for a tank needed an elbow laid from scaffolding): the pipe ends inside the block at (x, y, z) pointing
     * up with nothing on its end, and the valve stands on the end, its outlet up, in place of the cap
     * (SafetyValvePart.end). It draws at the top of the run. setPa: its first setting (NaN: as one fitted on the
     * pipe's side, firstSetPa). Null if fitted, else why not.
     */
    String addSafetyValveOnEnd(PipePart pipe, int x, int y, int z, int mode, double setPa) {
        String taken = safetyValveTaken();
        if (taken != null) return taken;
        if (!endsAt(pipe, x, y, z)) return mods.eln.i18n.I18N.tr("must fit on a pipe");
        if (fittingAt(x, y, z)) return mods.eln.i18n.I18N.tr("a valve or sensor sits there");
        if (junctionAt(x, y, z) != null || armsAt(x, y, z).size() != 1) return mods.eln.i18n.I18N.tr("the pipe turns there");
        if (!SafetyValvePart.endsUp(pipe, x, y, z)) return mods.eln.i18n.I18N.tr("the pipe ends there (only an end pointing up takes one)");
        for (var e : sideElementList)
            if (e instanceof mods.eln.sixnode.pipetransmitter.PipeTransmitterElement t && java.util.Arrays.equals(t.port(), new int[]{x, y, z}))
                return mods.eln.i18n.I18N.tr("a sensor is on the pipe's end");
        var v = new SafetyValvePart(x, y, z, 1, pipe.bore(), Double.isNaN(setPa) ? firstSetPa(pipe, mode) : setPa, mode, true);
        int[] b = v.boxes().get(0);
        // (cut off by the block's top, or something there)
        if (b[4] - b[1] < SafetyValvePart.endHeight(pipe.bore()) || !fits(v)) return mods.eln.i18n.I18N.tr("no room over the pipe's end");
        return addFitted(v);
    }

    private String addSafetyValveNear(int idx, double hx, double hy, double hz, int mode, double setPa, net.minecraft.world.phys.Vec3 eye) {
        String why = notOnPipe(idx, safetyValveTaken());
        if (why != null) return why;
        PipePart pipe = (PipePart) parts.get(idx);
        // (only the pipe clicked yet: the point nearest may be a tee's middle, where a burst arm ends too)
        if (pipe.burst) return mods.eln.i18n.I18N.tr(BURST_THERE);
        int[] best = fittingPoint(pipe, hx, hy, hz, false);
        if (best == null) return noFitting(pipe, null);
        // (the click is nearest the pipe's own end inside the block, the run's only arm there: the valve goes on the end;
        // where two pipes meet it is no end, a purge valve clicked there said "the pipe ends there")
        if (endsAt(pipe, best[0], best[1], best[2]) && armsAt(best[0], best[1], best[2]).size() == 1)
            return addSafetyValveOnEnd(pipe, best[0], best[1], best[2], mode, setPa);
        if (best[3] < 0) best = fittingPoint(pipe, hx, hy, hz, true);
        String no = noFitting(pipe, best);
        if (no != null) return no;
        int axis = best[3];
        // outlet: the first way with room, toward the player first (Facing; Baughn 2026-12-02); with no player, up
        // if the pipe isn't vertical, then the sides, then down
        int outlet = -1;
        for (int d : Facing.byPlayer(axis == 1 ? new int[]{2, 3, 4, 5} : new int[]{1, 2, 3, 4, 5, 0}, Facing.toEye(eye, coordonate, best[0], best[1], best[2])))
            if (outletRoom(new SafetyValvePart(best[0], best[1], best[2], d, pipe.bore(), pipe.reliefPa()), used)) {
                outlet = d;
                break;
            }
        if (outlet < 0) return mods.eln.i18n.I18N.tr("no room around the pipe there");
        var v = new SafetyValvePart(best[0], best[1], best[2], outlet, pipe.bore(), Double.isNaN(setPa) ? firstSetPa(pipe, mode) : setPa, mode);
        return addFitted(v);
    }

    /** A valve of a kind (ValvePart.ON_OFF, CONTROL, THROTTLE) at the lattice point on the pipe nearest the click. */
    public String addValveNear(double hx, double hy, double hz, int mode) {
        return addValveNear(partAt(hx, hy, hz), hx, hy, hz, mode, null);
    }

    /** A valve fitted by a click: on the pipe the line of sight from eye through hit (in the world) is on, at the
     *  lattice point nearest where it met the pipe (VoxelPick.Met; eye null: by the point hit); its head toward the eye
     *  if it can (Facing). */
    public String addValveAimed(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit, int mode) {
        VoxelPick.Met m = met(eye, hit);
        return addValveNear(m.what().part(), m.x(), m.y(), m.z(), mode, eye);
    }

    private String addValveNear(int idx, double hx, double hy, double hz, int mode, net.minecraft.world.phys.Vec3 eye) {
        String why = notOnPipe(idx, null);
        if (why != null) return why;
        PipePart pipe = (PipePart) parts.get(idx);
        int[] best = fittingPoint(pipe, hx, hy, hz, true);
        String no = noFitting(pipe, best);
        return no != null ? no : addValve(best[0], best[1], best[2], mode, eye);
    }

    public String addValve(int x, int y, int z) {
        return addValve(x, y, z, ValvePart.ON_OFF);
    }

    public String addValve(int x, int y, int z, int mode) {
        return addValve(x, y, z, mode, null);
    }

    /** ... its head toward the player at eye where it has room (Facing; eye null: ValvePart.defaultHead, or headFor's
     *  own order for one with a signal). */
    String addValve(int x, int y, int z, int mode, net.minecraft.world.phys.Vec3 eye) {
        for (VoxelPart p : parts) if (p instanceof ValvePart) return mods.eln.i18n.I18N.tr("this block already has a valve");
        for (VoxelPart p : parts)
            if (p instanceof SafetyValvePart sv && sv.x == x && sv.y == y && sv.z == z || p instanceof PipeSensorPart ps && ps.x == x && ps.y == y && ps.z == z)
                return fittingThere(p);
        if (burstAt(parts, x, y, z)) return mods.eln.i18n.I18N.tr(BURST_THERE);   // (cut in two, its one crack would be two, or none)
        if (mergePipesAt(x, y, z)) {   // (a cut an earlier valve left, from before removal mended it)
            markUsed();
            changed();
        }
        for (int i = 0; i < parts.size(); i++) {
            if (!(parts.get(i) instanceof PipePart pipe) || !pipe.passes(x, y, z)) continue;
            int axis = pipe.straightAt(x, y, z);
            if (axis < 0) return mods.eln.i18n.I18N.tr("must fit on a straight pipe");
            BitSet others = new BitSet(4096), want = new BitSet(4096);
            for (int j = 0; j < parts.size(); j++) if (j != i) for (int[] b : parts.get(j).taken()) fill(others, b);
            ValvePart fitted = new ValvePart(x, y, z, axis, pipe.bore(), mode);
            double[] toward = Facing.toEye(eye, coordonate, x, y, z);
            if (fitted.hasSignal()) {   // (a pin on its head: headFor, by the player and a surface a cable can come from)
                int way = headFor(fitted, axis, usedExcept(java.util.Set.of(pipe)), toward);
                if (way < 0) return mods.eln.i18n.I18N.tr("no room for its pin");
                fitted.head = way;
                fitted.pin = true;
            } else if (toward != null) {   // (a handwheel: the first way toward the player with room; else defaultHead)
                BitSet room = usedExcept(java.util.Set.of(pipe));
                for (int d : Facing.byPlayer(SignalFitting.round(axis), toward))
                    if (headFits(fitted, d, false, room)) {
                        fitted.head = d;
                        break;
                    }
            }
            for (int[] b : fitted.boxes()) fill(want, b);
            if (want.intersects(others)) return mods.eln.i18n.I18N.tr(IN_THE_WAY);
            PipePart[] halves = pipe.splitAt(x, y, z);
            if (halves == null) return mods.eln.i18n.I18N.tr("the pipe ends here");
            mods.eln.sim.fluid.FluidNode saved = pipe.fluid;
            if (saved != null) mods.eln.fluid.FluidWorld.writeBackOf(saved);   // (the halves take their shares of the run's contents)
            parts.remove(i);
            for (PipePart hp : halves) {
                double share = hp.length() / (double) Math.max(1, pipe.length());
                hp.makeNode(coordonate.y, mods.eln.sim.Ambient.kelvin(coordonate), saved, share);
                parts.add(hp);
            }
            return addFitted(fitted);
        }
        return mods.eln.i18n.I18N.tr("no pipe runs there");
    }

    /** The voxels taken by everything in the block (parts, devices, the imitated block) but the parts in skip. */
    BitSet usedExcept(java.util.Set<VoxelPart> skip) {
        BitSet out = new BitSet(4096);
        fillUsed(out, skip);
        return out;
    }

    /** What a fitting's head must keep clear of: everything but the fitting itself and the pipes through its point. */
    BitSet aroundFitting(SignalFitting f) {
        java.util.Set<VoxelPart> skip = new java.util.HashSet<>();
        skip.add((VoxelPart) f);
        for (VoxelPart p : parts) if (p instanceof PipePart pipe && pipe.passes(f.x(), f.y(), f.z())) skip.add(p);
        return usedExcept(skip);
    }

    /** The axis of the pipe a fitting sits on. */
    int pipeAxisOf(SignalFitting f) {
        if (f instanceof ValvePart v) return v.axis;
        return VoxelGeometry.pipeAxis(parts, f.x(), f.y(), f.z(), CableRouter.axis(f.head()));
    }

    /** Do a fitting's boxes with its head toward dir (and its pin, if pin) lie inside the block, clear of others? The pin's
     *  contact too, but for a tip on the face toward dir (the cable it takes is in the next block: connectFittingsAcross). */
    static boolean headFits(SignalFitting f, int dir, boolean pin, BitSet others) {
        List<int[]> boxes = f.boxesToward(dir, pin);
        for (int[] b : boxes) for (int a = 0; a < 3; a++) if (b[a] < 0 || b[a + 3] > 16) return false;
        if (!free(boxes, others)) return false;
        if (pin) {
            int[][] g = f.pinToward(dir);
            int ha = CableRouter.axis(dir);
            for (int a = 0; a < 3; a++)
                if ((g[2][a] < 0 || g[2][a + 3] > 16) && !(a == ha && (g[0][a] == 0 || g[0][a] == 16))) return false;
        }
        return true;
    }

    /** headFor with no player (an old fitting rewired; GameTests). */
    int headFor(SignalFitting f, int pipeAxis, BitSet others) {
        return headFor(f, pipeAxis, others, null);
    }

    /**
     * The way a signal fitting's head points when it gets its pin, among those where its head and pin fit (headFits):
     * first by the player (Baughn 2026-12-02: toward the player if it can, else across, away last; Facing.tier, toward
     * the eye from the fitting's point), then, among ways that stand alike to the player, by the cable (Baughn
     * 2026-11-29, Q2): one where the straight line on from the pin's tip meets a solid block a cable can come from
     * (solidAhead: past a lattice step of air, within a cable's reach of a pin), else one not pointing straight into a
     * block (a large pipe's at the middle of the floor-level block: its tip on the floor), else any; ties in
     * SignalFitting.preference's order (down, the two sides, up). toward null (no player): by the cable alone, as
     * before. -1 if none fits.
     */
    int headFor(SignalFitting f, int pipeAxis, BitSet others, double[] toward) {
        int best = -1, bestScore = Integer.MAX_VALUE;
        for (int d : SignalFitting.preference(pipeAxis)) {
            if (!headFits(f, d, true, others)) continue;
            int ahead = solidAhead(f.pinToward(d)[0], d);
            int cable = ahead >= CableRouter.LATTICE && ahead <= RouteKind.cable("cable", 2, 1).airLimit() ? 0
                : ahead != 0 && ahead != 1 ? 1 : 2;   // (not straight into a block: a cable can come in somehow)
            int score = Facing.tier(d, toward) * 3 + cable;
            if (score < bestScore) {
                best = d;
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * How far the line on from a pin's tip (block voxels) along dir runs through air before it meets a solid block (the
     * cable's cross-section, 2 voxels, along it, in the world), up to the air limit (2 blocks, a pin an ordinary end:
     * Baughn 2026-11-30); -1 if it meets none that near.
     */
    int solidAhead(int[] tip, int dir) {
        var level = coordonate.world();
        if (level == null) return -1;
        CableRouter.Space space = CablePlacer.space(level);
        int reach = RouteKind.cable("cable", 2, 1).airLimit(), a = CableRouter.axis(dir), sg = dir % 2 == 1 ? 1 : -1;
        long[] base = {coordonate.x * 16L + tip[0], coordonate.y * 16L + tip[1], coordonate.z * 16L + tip[2]};
        for (int m = 1; m <= reach + 1; m++) {
            long[] lo = new long[3], hi = new long[3];
            for (int i = 0; i < 3; i++) {
                lo[i] = base[i] - 1;
                hi[i] = base[i] + 1;
            }
            lo[a] = sg > 0 ? base[a] + m - 1 : base[a] - m;
            hi[a] = lo[a] + 1;
            if (space.solid(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2])) return m - 1;
        }
        return -1;
    }

    /**
     * The wrench on a fitting (plan #653; Baughn 2026-11-29, Q9: the handwheel valves too): its head turns about the pipe
     * to the next way, a quarter turn at a time, where it (and its pin, for a fitting with a signal) fits. An old pinless
     * fitting with a signal gets its pin with the turn (in place if no other way has room), and its nearest-cable rule
     * is gone for good. Refused while a cable is joined at its pin, in the devices' words (wrenchTurn(element)). A pinned
     * pipe sensor that shows it is reversed between the turns (PipeSensorPart.flip), wired or not (wired, back the right
     * way round where it would have turned, with the refusal's words). What to
     * tell the player: null (turned), CablePlacer.REWIRED (an old fitting rewired to its pin), or why it didn't turn.
     */
    public String wrenchTurn(int part) {
        if (part >= 0 && part < parts.size() && parts.get(part) instanceof SafetyValvePart sv) return wrenchTurn(sv);
        if (part < 0 || part >= parts.size() || !(parts.get(part) instanceof SignalFitting f)) return null;
        // a pinned sensor that shows it reversed (Baughn 2026-12-09: six ways where three heads fit, not three): each
        // head way unreversed, then reversed, then the next way; reversing moves neither its boxes nor its pin, so it
        // keeps its joints (no refit) and goes on while a cable is joined at its pin, where turning is refused
        boolean reversing = f instanceof PipeSensorPart ps && ps.reversible() && ps.pin;
        if (reversing && !((PipeSensorPart) f).flip) return reverse((PipeSensorPart) f);
        if (pinWired(f)) {
            // (a reversed sensor held by its pin's cable goes back the right way round, and says why it didn't turn)
            if (reversing) reverse((PipeSensorPart) f);
            return mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins");
        }
        int[] ring = SignalFitting.round(pipeAxisOf(f));
        int at = 0;
        for (int k = 0; k < 4; k++) if (ring[k] == f.head()) at = k;
        BitSet others = aroundFitting(f);
        boolean old = f.hasSignal() && !f.pinned();
        for (int k = 1; k < 4; k++) {
            int d = ring[(at + k) % 4];
            if (!headFits(f, d, f.hasSignal(), others)) continue;
            f.head(d);
            if (reversing) ((PipeSensorPart) f).flip = false;
            if (f.hasSignal()) {
                f.pinned(true);
                f.wire(-1);
            }
            refit(f);
            markUsed();
            changed();
            return old ? CablePlacer.REWIRED : null;
        }
        // a reversed sensor whose own way is the only one with room: back the right way round
        if (reversing) return reverse((PipeSensorPart) f);
        // an old fitting whose own way is the only one with room: its pin there, unturned
        if (old && headFits(f, f.head(), true, others)) {
            f.pinned(true);
            f.wire(-1);
            refit(f);
            markUsed();
            changed();
            return CablePlacer.REWIRED;
        }
        return mods.eln.i18n.I18N.tr("No other orientation fits: %1$", mods.eln.i18n.I18N.tr(IN_THE_WAY));
    }

    /** A sensor reversed or put back (PipeSensorPart.flip): only published (as a full-scale step), its boxes, pin and
     *  links as they were. What to tell the player: null. */
    String reverse(PipeSensorPart s) {
        s.flip = !s.flip;
        setNeedPublish(true);
        return null;
    }

    /**
     * The wrench on a safety, purge or breather valve on a pipe's side (Baughn 2026-12-02: C+click turns it between the
     * ways it fits): its outlet turns about the pipe, a quarter turn at a time (SignalFitting.round), to the next way
     * where its body has room (outletRoom). One on a pipe's end stands up and has no other way. What to tell the
     * player: null (turned), or why not.
     */
    String wrenchTurn(SafetyValvePart sv) {
        String none = mods.eln.i18n.I18N.tr("No other orientation fits: %1$", mods.eln.i18n.I18N.tr(IN_THE_WAY));
        if (sv.end) return none;
        int[] ring = SignalFitting.round(VoxelGeometry.pipeAxis(parts, sv.x, sv.y, sv.z, CableRouter.axis(sv.outlet)));
        int at = -1;
        for (int k = 0; k < 4; k++) if (ring[k] == sv.outlet) at = k;
        if (at < 0) return none;   // (an outlet along its pipe: an old world's oddity, left as it is)
        BitSet others = usedExcept(java.util.Set.of(sv));   // (as fitted: its body starts at its pipe's surface)
        for (int k = 1; k < 4; k++) {
            int d = ring[(at + k) % 4];
            if (!outletRoom(new SafetyValvePart(sv.x, sv.y, sv.z, d, sv.bore, sv.setPa, sv.mode), others)) continue;
            sv.outlet = d;
            markUsed();
            changed();
            return null;
        }
        return none;
    }

    /** The signal (or, a bus pin, bus) cable piece joined at a fitting's pin (taking its contact, here or, for a tip on the face, in the next
     *  block): {its block, the piece}, or null. */
    Object[] pinCable(SignalFitting f) {
        int[][] pin = f.pin();
        if (pin == null) return null;
        VoxelNode b = this;
        int[] contact = pin[2];
        if (SignalFitting.across(pin)) {
            Direction dir = Direction.fromEnumFacing(net.minecraft.core.Direction.from3DDataValue(f.head()));
            if (!(getNeighbor(dir) instanceof VoxelNode v) || !v.isAdded()) return null;
            b = v;
            contact = shifted(contact, dir, 1);
        }
        for (Taking t : cableTaking(b, contact, f.pinMask())) if (fittingTakes(f, t.k())) return new Object[]{b, t.at()};
        return null;
    }

    /** The end index of piece c (in block cn) away from fitting f's pin tip, if nothing continues it there (no
     *  continuation or splice joint, no other piece of its run touching): a stub on the pin; else -1. */
    int farEnd(SignalFitting f, VoxelNode cn, CablePart c) {
        int[] tip = f.pin()[0];
        long tx = coordonate.x * 16L + tip[0], ty = coordonate.y * 16L + tip[1], tz = coordonate.z * 16L + tip[2];
        int[][] e = c.ends();
        double[] d = new double[2];
        for (int i = 0; i < 2; i++) {
            double dx = cn.coordonate.x * 16L + e[i][0] - tx, dy = cn.coordonate.y * 16L + e[i][1] - ty, dz = cn.coordonate.z * 16L + e[i][2] - tz;
            d[i] = dx * dx + dy * dy + dz * dz;
        }
        int far = d[0] > d[1] ? 0 : 1;
        for (int[] j : c.joints)
            if ((CableLinks.kind(j) == CableLinks.CONT || CableLinks.kind(j) == CableLinks.SPLICE) && j[1] == far) return -1;
        for (VoxelPart q : cn.parts)
            if (q != c && q instanceof CablePart o && o.sameCable(c) && o.passes(e[far][0], e[far][1], e[far][2])) return -1;
        return far;
    }

    /** Is a cable of its pin's kind joined at a fitting's pin (taking its contact, here or, for a tip on the face, in the next block)? */
    public boolean pinWired(SignalFitting f) {
        int[][] pin = f.pin();
        if (pin == null) return false;
        VoxelNode b = this;
        int[] contact = pin[2];
        if (SignalFitting.across(pin)) {
            Direction dir = Direction.fromEnumFacing(net.minecraft.core.Direction.from3DDataValue(f.head()));
            if (!(getNeighbor(dir) instanceof VoxelNode v) || !v.isAdded()) return false;
            b = v;
            contact = shifted(contact, dir, 1);
        }
        for (Taking t : cableTaking(b, contact, f.pinMask())) if (fittingTakes(f, t.k())) return true;
        return false;
    }

    /**
     * Where an old pinless fitting with a signal would get its pin (a cable kit's ends and the route laid there, plan #653): the way headFor
     * gives with everything else in the block as it is; -1 if it has no room, or it isn't such a fitting.
     */
    int pinWay(int part) {
        if (part < 0 || part >= parts.size() || !(parts.get(part) instanceof SignalFitting f) || !f.hasSignal() || f.pinned()) return -1;
        return headFor(f, pipeAxisOf(f), aroundFitting(f));
    }

    /** An old fitting in block v to get its pin with its head toward way (a laid route's end: CablePlacer.lay). */
    record PinChange(VoxelNode v, SignalFitting f, int way) {
    }

    /**
     * Would the changes all fit, applied in order, with the planned parts (planned.get(k) in the block at at.get(k)) in
     * too? Each fitting's head and pin against its block as it will be: everything but itself, the other changing
     * fittings' old heads and the pipes through its point, plus the planned parts there and the earlier changes' new
     * heads. Null if they fit, else the first fitting that doesn't.
     */
    static SignalFitting pinsFit(List<PinChange> changes, List<net.minecraft.core.BlockPos> at, List<VoxelPart> planned) {
        for (int i = 0; i < changes.size(); i++) {
            PinChange c = changes.get(i);
            java.util.Set<VoxelPart> skip = new java.util.HashSet<>();
            for (PinChange o : changes) if (o.v() == c.v()) skip.add((VoxelPart) o.f());
            for (VoxelPart p : c.v().parts) if (p instanceof PipePart pipe && pipe.passes(c.f().x(), c.f().y(), c.f().z())) skip.add(p);
            BitSet base = c.v().usedExcept(skip);
            for (int k = 0; k < planned.size(); k++) if (at.get(k).equals(c.v().coordonate.pos())) for (int[] b : planned.get(k).taken()) fill(base, b);
            for (int j = 0; j < i; j++)
                if (changes.get(j).v() == c.v()) for (int[] b : changes.get(j).f().boxesToward(changes.get(j).way(), true)) fill(base, b);
            if (!headFits(c.f(), c.way(), true, base)) return c.f();
        }
        return null;
    }

    /** Give the fittings their pins (pinsFit said they fit): all heads turned first, then each block reconnects once. */
    static void applyPins(List<PinChange> changes) {
        for (PinChange c : changes) {
            c.f().head(c.way());
            c.f().pinned(true);
            c.f().wire(-1);
            c.v().refit(c.f());
        }
        java.util.Set<VoxelNode> done = new java.util.LinkedHashSet<>();
        for (PinChange c : changes) done.add(c.v());
        for (VoxelNode v : done) {
            v.markUsed();
            v.changed();
        }
    }

    /** givePin, for GameTests. */
    public boolean givePinForTests(int part) {
        return givePin(part);
    }

    /** Give an old pinless fitting with a signal its pin (pinWay), dropping its nearest-cable rule; false if it has no
     *  room for one. */
    boolean givePin(int part) {
        return givePin(part, pinWay(part));
    }

    /** ... with its head toward way, if it and its pin fit there (a route laid to the pin worked out earlier: lay). */
    boolean givePin(int part, int way) {
        if (way < 0 || part < 0 || part >= parts.size() || !(parts.get(part) instanceof SignalFitting f) || !f.hasSignal() || f.pinned()
            || !headFits(f, way, true, aroundFitting(f))) return false;
        f.head(way);
        f.pinned(true);
        f.wire(-1);
        refit(f);
        markUsed();
        changed();
        return true;
    }

    /** A pipe ending at or passing through a point of this block (a valve sits between two that end there), or null. */
    PipePart pipeNear(int x, int y, int z) {
        PipePart at = pipeAt(x, y, z);
        if (at != null) return at;
        for (VoxelPart p : parts)
            if (p instanceof PipePart pipe && pipe.fluid != null)
                for (int i = 0; i + 2 < pipe.points.length; i += 3)
                    if (pipe.points[i] == x && pipe.points[i + 1] == y && pipe.points[i + 2] == z) return pipe;
        return null;
    }

    /** The pipe passing through a point of this block, or null. */
    public PipePart pipeAt(int x, int y, int z) {
        for (VoxelPart p : parts) if (p instanceof PipePart pipe && pipe.fluid != null && pipe.passes(x, y, z)) return pipe;
        return null;
    }

    /**
     * A pipe sensor as fitted before 2026-11-02 (GameTests of old sensors): pinless, its output on the signal cable
     * nearest it in the block (fittingCable) until it gets its pin (givePin; SignalFitting). As addSensor.
     */
    public String addSensorNearForTests(double hx, double hy, double hz, int sensing) {
        return addSensor(partAt(hx, hy, hz), hx, hy, hz, sensing, false, null);
    }

    /** A pipe sensor fitted on that pipe part (a stub just laid on a flange, PipeSensorItem.onFlange), nearest (x, y, z). */
    String addSensorOn(PipePart pipe, int x, int y, int z, int sensing, net.minecraft.world.phys.Vec3 eye) {
        return addSensor(parts.indexOf(pipe), x, y, z, sensing, true, eye);
    }

    /**
     * The device flange a pipe sensor on this pipe part reads instead of the run (Baughn 2026-12-17: a sensor on a flange
     * reads it, as the stub a flange's sensor stands on holds no flow, so the run there would go stale): when the part
     * is a stub off a device's flange, that flange's port, else null. A stub: one end on a face of the block, coupled
     * there to a port of a device (not another voxel block), the other a dead end inside it (no junction, no other pipe
     * ending there), so no flow passes.
     */
    public mods.eln.sim.fluid.FluidDevice.FluidPort flangeUnder(PipePart pipe) {
        var level = coordonate.world();
        if (level == null || pipe.fluid == null) return null;
        var ends = pipe.ports(coordonate.pos().asLong());
        if (ends.size() != 1) return null;
        for (int[] e : pipe.innerEnds())
            if (junctionAt(e[0], e[1], e[2]) != null || armsAt(e[0], e[1], e[2]).size() != 1) return null;
        var end = ends.get(0);
        var there = coordonate.pos().relative(net.minecraft.core.Direction.from3DDataValue(end.face()));
        if (mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(there, level)) instanceof VoxelNode) return null;
        var partners = mods.eln.fluid.FluidPlacement.partners(level, end);
        return partners.size() == 1 ? partners.get(0) : null;
    }

    /** A pipe sensor fitted by a click (PipeSensorItem): on the pipe the line of sight from eye through hit (in the world)
     *  is on, at the lattice point nearest where it met the pipe (VoxelPick.Met; eye null: by the point hit). */
    public String addSensorAimed(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit, int sensing) {
        VoxelPick.Met m = met(eye, hit);
        return addSensor(m.what().part(), m.x(), m.y(), m.z(), sensing, true, eye);
    }

    /**
     * Fit a pipe sensor (Baughn 2026-10-27) on the pipe part idx, as a safety valve: at the free lattice point nearest
     * (hx, hy, hz) on a straight stretch. pinned (fitted since plan #653 step 2): with its pin, its head turned as a new
     * valve's (headFor: by the player, then toward a surface a cable can come from); else as before 2026-11-02, its dial out of
     * the pipe's most open side (up first), pinless. Several to a block (Baughn 2026-11-29, Q6: one to a block was only
     * because the output joined the block's cable), each at its own point; fits and fittingThere keep them apart. Null
     * if fitted, else why not.
     */
    private String addSensor(int idx, double hx, double hy, double hz, int sensing, boolean pinned, net.minecraft.world.phys.Vec3 eye) {
        String why = notOnPipe(idx, null);
        if (why != null) return why;
        PipePart pipe = (PipePart) parts.get(idx);
        // (the nearest free point where the pipe runs straight: at a pipe's end it said "the pipe turns there")
        int[] best = fittingPoint(pipe, hx, hy, hz, true);
        String no = noFitting(pipe, best);
        if (no != null) return no;
        int axis = best[3];
        double scale = PipeSensorPart.defaultScale(sensing);
        if (pinned) {
            var s = new PipeSensorPart(best[0], best[1], best[2], axis == 1 ? 5 : 1, pipe.bore(), sensing, scale);
            s.pin = true;
            int way = headFor(s, axis, aroundFitting(s), Facing.toEye(eye, coordonate, best[0], best[1], best[2]));
            if (way < 0) return mods.eln.i18n.I18N.tr("no room for its pin");
            s.outlet = way;
            return addFitted(s);
        }
        for (int d : axis == 1 ? new int[]{2, 3, 4, 5} : new int[]{1, 2, 3, 4, 5, 0}) {
            var s = new PipeSensorPart(best[0], best[1], best[2], d, pipe.bore(), sensing, scale);
            int[] b = s.boxes().get(0);
            if (b[3] - b[0] < 3 || b[4] - b[1] < 3 || b[5] - b[2] < 3) continue;   // (cut off by the block's edge)
            if (free(s.taken(), aroundFitting(s))) return addFitted(s);   // (the pipe under it aside: the fluid bus sensor's sleeve is round it)
        }
        return mods.eln.i18n.I18N.tr("no room around the pipe there");
    }

    /**
     * What the crosshair (or a click) is on: a hosted device's slot, else a part's index; -1 for none. One rule for
     * clicks, meters, breaking, the outline and Jade (VoxelPick; Baughn 2026-10-28 and 2026-11-28: each worked it out
     * alone).
     */
    public record Aimed(int element, int part) {
    }

    /** What the pick sees here (VoxelPick.Scene): the client's is VoxelNodeEntity.scene. What's left of the imitated
     *  block from the block entity's kept shapes (working it out anew for every pick lagged: VoxelNodeEntity.Shapes). */
    public VoxelPick.Scene scene() {
        List<int[]> hb = host == null ? List.of()
            : coordonate.world() != null && coordonate.world().getBlockEntity(coordonate.pos()) instanceof VoxelNodeEntity e && e.getNode() == this
            ? e.hostBoxes() : hostBoxes();
        List<List<int[]>> devices = new ArrayList<>(SLOTS), sensors = new ArrayList<>(SLOTS);
        for (int i = 0; i < SLOTS; i++) {
            var e = sideElementList[i];
            devices.add(e == null ? List.of() : elementBoxes(i));
            sensors.add(e instanceof mods.eln.sixnode.pipetransmitter.PipeTransmitterElement t
                ? mods.eln.sixnode.pipetransmitter.PipeTransmitterDescriptor.aimBoxes(t.side, t.ox, t.oy, t.oz, elementBoxes(i).get(0)) : List.of());
        }
        return new VoxelPick.Scene(parts, devices, sensors, hb);
    }

    /** What is at the block-local point (0..1), with no line of sight: a point worked out by code, a click by no real
     *  player. */
    public Aimed aimed(double x, double y, double z) {
        return VoxelPick.at(scene(), x, y, z);
    }

    /** What a crosshair is on: its ray traced from eye and stopped at hit (in the world); eye null: the point alone. */
    public Aimed aimed(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit) {
        return met(eye, hit).what();
    }

    /** aimed, with where the line of sight met it (block-local; the point hit with no eye): what a click that fits or
     *  joins something there takes its place on the part from (VoxelPick.Met). */
    public VoxelPick.Met met(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit) {
        return VoxelPick.meet(scene(), coordonate.pos(), eye, hit);
    }

    /**
     * The eye to pick by for a click of player's (aimed): a real player's own; null, so the point clicked alone, for
     * anything else (a fake player, a deployer: where its eye is says nothing of what it clicks). An eye that could
     * not have traced the hit is dropped by the pick itself (VoxelPick.believable).
     */
    public static net.minecraft.world.phys.Vec3 eyeOf(Player player) {
        return player instanceof net.minecraft.server.level.ServerPlayer sp && !(sp instanceof net.neoforged.neoforge.common.util.FakePlayer)
            ? mods.eln.bed.BedView.eye(sp) : null;
    }

    /** ... for a hit there that isn't a click being made (a preview's aim): on a trailer's deck, the eye as the deck has it. */
    public static net.minecraft.world.phys.Vec3 eyeOf(Player player, net.minecraft.world.phys.Vec3 hit) {
        return eyeOf(player) == null ? null : mods.eln.bed.BedView.near(player.level(), hit, player.getEyePosition());
    }

    /** The device whose own box holds the block-local point, or the part whose does (a part first); nothing nearby
     *  counts (GameTests: how far a model box reaches). */
    public Aimed holdingForTests(double x, double y, double z) {
        return VoxelPick.holding(scene(), x, y, z);
    }

    /**
     * The name of what is aimed at, for Jade's header: the device's, a cable's tier and spec
     * (Baughn 2026-11-06), a pipe's tier, a fitting's item name (a client check: a purge valve read "Pipes and Cables");
     * null for nothing there.
     */
    public String nameOf(Aimed a) {
        int el = a.element(), pi = a.part();
        if (el >= 0 && sideElementList[el] != null) return sideElementList[el].sixNodeElementDescriptor.newItemStack().getHoverName().getString();
        if (pi < 0) return null;
        VoxelPart part = parts.get(pi);
        if (part instanceof CablePart c) return CablePart.TIERS[c.tier].shown() + (c.spec != null ? " (" + c.spec.label(c.tier) + ")" : "");
        if (part instanceof PipePart pp) return pp.spec.title() + " Pipe";
        ItemStack item = partItem(part);
        return item.isEmpty() ? null : item.getHoverName().getString();
    }

    /** The pipe a part stands for: itself, or the pipe a valve, safety valve or sensor sits on; null if none. */
    public PipePart pipeOf(int part) {
        VoxelPart p = part >= 0 && part < parts.size() ? parts.get(part) : null;
        if (p instanceof PipePart pp && pp.fluid != null) return pp;
        if (p instanceof ValvePart v) return pipeNear(v.x, v.y, v.z);
        if (p instanceof SafetyValvePart sv) return pipeAt(sv.x, sv.y, sv.z);
        if (p instanceof PipeSensorPart ps) return pipeAt(ps.x, ps.y, ps.z);
        return null;
    }

    /** The cable conductor a part belongs to, or null. */
    public CableNet.Conductor conductorOf(int part) {
        VoxelPart p = part >= 0 && part < parts.size() ? parts.get(part) : null;
        if (!(p instanceof CablePart)) return null;
        for (CableNet.Conductor k : cables.conductors) if (k.valid() && k.parts.contains(p)) return k;
        return null;
    }

    /**
     * May player's right-click on what is aimed at (a, in these parts) be this block's own: with the wrench, on a device,
     * a valve or a sensor, a brush or a meter on a part. The client asks too (VoxelNodeBlock.useItemOn), and what this
     * says no to, onBlockActivated never uses.
     */
    public static boolean mayUse(Aimed a, List<VoxelPart> parts, Player player) {
        if (a.element() >= 0 || mods.eln.misc.Utils.isPlayerUsingWrench(player)) return true;
        if (a.part() < 0 || a.part() >= parts.size()) return false;
        VoxelPart p = parts.get(a.part());
        if (!(p instanceof CablePart || p instanceof PipePart || p instanceof JunctionPart)) return true;
        ItemStack held = player.getMainHandItem();
        return !held.isEmpty() && (mods.eln.node.MeterItems.isMultiMeter(held) || mods.eln.node.MeterItems.isThermometer(held)
            || mods.eln.node.MeterItems.isAllMeter(held) || mods.eln.item.BrushDescriptor.getDescriptor(held) instanceof mods.eln.item.BrushDescriptor);
    }

    /** A right-click on a valve (empty hand) turns it. */
    @Override
    public boolean onBlockActivated(Player player, Direction side, float vx, float vy, float vz) {
        // a six-node element hosted here: as in a six-node block (its own use, GUI, repair, meters)
        var hit = new net.minecraft.world.phys.Vec3(coordonate.x + (double) vx, coordonate.y + (double) vy, coordonate.z + (double) vz);
        Aimed a = aimed(eyeOf(player, hit), hit);
        int el = a.element(), pi = a.part();
        if (!mayUse(a, parts, player)) return false;
        if (el >= 0) return onSlotActivated(player, el, vx, vy, vz);
        if (pi >= 0 && parts.get(pi) instanceof CablePart c && c.spec != null && recolour(player, pi, c)) return true;
        // the wrench on a fitting turns its head (as TransparentNode's wrench, before the empty hand's use; a pipe tool
        // in hand, a valve or kit, is used on the block by the item itself, not here)
        if (pi >= 0 && (parts.get(pi) instanceof SignalFitting || parts.get(pi) instanceof SafetyValvePart)
            && mods.eln.misc.Utils.isPlayerUsingWrench(player)) {
            String say = wrenchTurn(pi);
            if (say != null) player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(say));
            return true;
        }
        if (player.getMainHandItem().isEmpty()) {
            int i = pi;
            if (i >= 0 && parts.get(i) instanceof SafetyValvePart sv && sv.breather) {
                player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(mods.eln.i18n.I18N.tr("Fixed at atmospheric pressure")));
                return true;
            }
            if (i >= 0 && parts.get(i) instanceof SafetyValvePart sv) {
                // (Baughn 2026-10-27: a screen with a slider, not stepping through presets)
                if (player instanceof net.minecraft.server.level.ServerPlayer sp) openPartScreen(sp, i, sv.purge ? SCREEN_PURGE : SCREEN_SAFETY, sv.setPa / 1e5);
                return true;
            }
            if (i >= 0 && parts.get(i) instanceof PipeSensorPart s && s.sensing == PipeSensorPart.BUS) {
                if (player instanceof net.minecraft.server.level.ServerPlayer sp) mods.eln.node.NodeMenus.openPart(this, sp, s);
                return true;
            }
            if (i >= 0 && parts.get(i) instanceof PipeSensorPart s) {
                s.scale = s.nextScale();
                player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                    mods.eln.i18n.I18N.tr("%1$: full scale %.0f %2$ (5 V)", s.name(), s.unit()).replace("%.0f", String.format("%.0f", s.scale))));
                setNeedPublish(true);
                return true;
            }
            if (i >= 0 && parts.get(i) instanceof ValvePart v && v.mode == ValvePart.ON_OFF) {
                v.open = !v.open;
                player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(mods.eln.i18n.I18N.tr(v.open ? "Valve open" : "Valve shut")));
                changed();
                return true;
            }
            if (i >= 0 && parts.get(i) instanceof ValvePart v && v.mode == ValvePart.CONTROL) {
                player.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                    mods.eln.i18n.I18N.tr("Control valve: %1$ open", mods.eln.misc.Utils.plotPercent(v.opening()))));
                return true;
            }
            if (i >= 0 && parts.get(i) instanceof ValvePart v && v.mode == ValvePart.PRESSURE && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                // its set point, mode and arrow (ThrottleValveScreen: the value carries mode and arrow, see pressureScreenValue)
                openPartScreen(sp, i, SCREEN_PRESSURE, pressureScreenValue(v));
                return true;
            }
            if (i >= 0 && parts.get(i) instanceof ValvePart v && v.mode == ValvePart.THROTTLE && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                openPartScreen(sp, i, SCREEN_THROTTLE, v.setting);
                return true;
            }
        }
        // meters: the part clicked (its cable or pipe), not the block's first
        return pi >= 0 && meterUse(player, () -> multiMeterString(pi), () -> thermoMeterString(pi));
    }

    /** A GUI packet's slot byte for a part of this block (ValvePart.THROTTLE's slider), not an element. */
    public static final byte PART_PACKET = -2;

    /**
     * A fluid bus sensor's screen's change to one of its rows (ElnNodeMenu.PART): the part's id (int), the row (byte),
     * the field (ROW_WHAT, ROW_CHANNEL: a byte; ROW_SCALE: a float; ROW_SPECIES: a key, UTF).
     */
    public static final byte PART_ROW_PACKET = -3;
    public static final byte ROW_WHAT = 0, ROW_CHANNEL = 1, ROW_SCALE = 2, ROW_SPECIES = 3;

    /** A row change from player's screen (PART_ROW_PACKET), if that player has this part's screen open; checked. */
    void rowPacket(java.io.DataInputStream in, net.minecraft.server.level.ServerPlayer player) throws java.io.IOException {
        int id = in.readInt(), row = in.readByte(), field = in.readByte();
        if (!(player.containerMenu instanceof mods.eln.gui.ElnNodeMenu m) || m.kind != mods.eln.gui.ElnNodeMenu.PART
            || m.getNode() != this || m.descriptorId != id) return;
        if (!(partById(id) instanceof PipeSensorPart s) || s.sensing != PipeSensorPart.BUS || row < 0 || row >= s.rows.length) return;
        var r = s.rows[row];
        switch (field) {
            case ROW_WHAT -> {
                int w = in.readByte();
                if (w < 0 || w >= PipeSensorPart.Row.KINDS || w == r.what) return;
                r.what = w;
                r.scale = PipeSensorPart.Row.defaultScale(w);
                r.value = 0;
            }
            case ROW_CHANNEL -> r.channel = mods.eln.bus.BusChannel.orUnused(in.readByte());
            case ROW_SCALE -> {
                float v = in.readFloat();
                if (!(v > 0) || !Float.isFinite(v) || v >= 1e6) return;   // (refused: the screen shows the old one again)
                r.scale = v;
            }
            case ROW_SPECIES -> {
                String key = in.readUTF();
                if (key.length() > 128 || !PipeSensorPart.readable(key)) return;
                r.species = key;
            }
            default -> {
                return;
            }
        }
        if (s.bus != null) s.bus.claim(s.claims());
        markUsed();
        setNeedPublish(true);
    }

    /** The part screens (client ThrottleValveScreen): a throttle valve's opening, a safety valve's set pressure (a purge valve's:
     *  SCREEN_PURGE, the same slider under its own words). */
    public static final byte SCREEN_THROTTLE = 0, SCREEN_SAFETY = 1, SCREEN_PRESSURE = 2, SCREEN_PURGE = 3;
    /** The pressure valve's screen packets (PART_PACKET floats): a set point (bar, >= 0), or these to toggle its mode or
     *  turn its arrow round. */
    public static final float TOGGLE_PRESSURE_MODE = -1, FLIP_PRESSURE_ARROW = -2;

    /** A pressure valve's state for its screen in one float: set point (bar) + 1000 if reducing + 2000 if its arrow
     *  points to -axis. */
    static double pressureScreenValue(ValvePart v) {
        return v.setPa / 1e5 + (v.pmode == ValvePart.REDUCING ? 1000 : 0) + (v.flow < 0 ? 2000 : 0);
    }

    /** Open a part's slider screen on the player's client (ClientPacketHandler, Eln.packetValveScreen): the part's
     *  index, the kind of screen and its value (0..1 open, or bar). */
    void openPartScreen(net.minecraft.server.level.ServerPlayer player, int index, byte screen, double value) {
        try {
            var bos = new java.io.ByteArrayOutputStream();
            var out = new java.io.DataOutputStream(bos);
            out.writeByte(Eln.packetValveScreen);
            out.writeInt(coordonate.x);
            out.writeInt(coordonate.y);
            out.writeInt(coordonate.z);
            out.writeByte(index);
            out.writeFloat((float) value);
            out.writeByte(screen);
            mods.eln.network.ElnNet.sendToPlayer(player, bos);
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
    }

    /** From a client: a throttle valve's new setting (PART_PACKET, part index, float 0..1) or a safety valve's set
     *  pressure (bar); else an element's packet. */
    @Override
    public void networkUnserialize(java.io.DataInputStream stream, net.minecraft.server.level.ServerPlayer player) {
        try {
            stream.mark(256);
            byte head = stream.readByte();
            if (head == PART_ROW_PACKET) {
                rowPacket(stream, player);
                return;
            }
            if (head == PART_PACKET) {
                int i = stream.readByte();
                float f = stream.readFloat();
                if (i >= 0 && i < parts.size() && parts.get(i) instanceof ValvePart v && v.mode == ValvePart.THROTTLE && Float.isFinite(f)) {
                    v.setting = Math.max(0, Math.min(1, f));
                    setNeedPublish(true);
                }
                if (i >= 0 && i < parts.size() && parts.get(i) instanceof ValvePart v && v.mode == ValvePart.PRESSURE && Float.isFinite(f)) {
                    if (f == TOGGLE_PRESSURE_MODE) v.pmode = v.pmode == ValvePart.RELIEF ? ValvePart.REDUCING : ValvePart.RELIEF;
                    else if (f == FLIP_PRESSURE_ARROW) {
                        v.flow = -v.flow;
                        changed();   // (its link turns round)
                    } else if (f >= 0) v.setPa = Math.max(ValvePart.MIN_BAR, Math.min(ValvePart.MAX_BAR, f)) * 1e5;
                    setNeedPublish(true);
                }
                if (i >= 0 && i < parts.size() && parts.get(i) instanceof SafetyValvePart sv && !sv.breather && Float.isFinite(f)) {
                    sv.setPa = Math.max(SafetyValvePart.MIN_BAR, Math.min(SafetyValvePart.MAX_BAR, f)) * 1e5;
                    setNeedPublish(true);
                }
                return;
            }
            stream.reset();
        } catch (java.io.IOException e) {
            return;
        }
        super.networkUnserialize(stream, player);
    }

    /** placeError for a device of this stack at that place and front (a probe element, not added). */
    public String placeErrorAt(ItemStack stack, int slot, Direction face, int ox, int oy, int oz, LRDU front) {
        var d = Eln.sixNodeItem.getDescriptor(stack);
        if (!d.allowedOnSide(face)) return "It can't go on that side";   // (the power sockets: walls only)
        var probe = standIn(stack, slot, face, ox, oy, oz, front);
        if (probe == null) return "Can't place that";
        try {
            return placeError(probe);
        } finally {
            probe.unload();   // (devices join their registries in initialize, which a probe never gets; unload is the backstop)
        }
    }

    /**
     * The front a wrench click turns the device off centre in e's slot to: the next one clockwise at which it fits (Baughn
     * 2026-11-18, #512: a lopsided device with a cable beside it refused the quarter turn; it skips to the next that fits);
     * if pins of it are joined to cables (in line, or on a cable's end), only fronts at which pins of the same kinds are
     * at all those places (an energy meter in line: straight round, reversing it; AdventurAgent: a quarter turn cut the
     * run). Null, and why in err[0], if no other front fits.
     */
    public LRDU wrenchTurn(mods.eln.node.six.SixNodeElement e, String[] err) {
        return wrenchTurn(e, 1, err);
    }

    /** As wrenchTurn(e, err), stepping step quarter turns at a time (SixNodeElement.wrenchStep: 2 skips the quarter turns). */
    public LRDU wrenchTurn(mods.eln.node.six.SixNodeElement e, int step, String[] err) {
        List<int[]> held = new ArrayList<>();   // (tip x, y, z, mask of each joined pin)
        for (Pin p : pins(e)) if (e.slotMask.get(p.lrdu())) held.add(new int[]{p.tip()[0], p.tip()[1], p.tip()[2], p.mask()});
        LRDU was = e.front, f = was;
        String why = null;
        for (int k = step; k < 4; k += step) {
            for (int i = 0; i < step; i++) f = f.getNextClockwise();
            boolean keeps = true;
            if (!held.isEmpty()) {
                e.front = f;
                try {
                    List<Pin> now = pins(e);
                    for (int[] h : held) {
                        boolean found = false;
                        for (Pin p : now)
                            if (p.tip()[0] == h[0] && p.tip()[1] == h[1] && p.tip()[2] == h[2] && compareConnectionMask(p.mask(), h[3])) found = true;
                        keeps &= found;
                    }
                } finally {
                    e.front = was;
                }
            }
            if (!keeps) continue;
            String no = turnError(e, f);
            if (no == null) return f;
            if (why == null) why = no;   // (the first refusal, the quarter turn's when that one is a candidate)
        }
        err[0] = why != null ? mods.eln.i18n.I18N.tr("No other orientation fits: %1$", why)
            : mods.eln.i18n.I18N.tr("Can't turn without disconnecting pins");
        return null;
    }

    /** Why the device off centre in e's slot can't be turned to front (its body and pins move: a lopsided model), or null. */
    public String turnError(mods.eln.node.six.SixNodeElement e, LRDU front) {
        if (e.slot < 6 || sideElementList[e.slot] != e) return null;
        LRDU was = e.front;
        sideElementList[e.slot] = null;
        markUsed();
        try {
            e.front = front;
            return placeError(e);
        } finally {
            e.front = was;
            sideElementList[e.slot] = e;
            markUsed();
        }
    }

    /** An element of this stack's kind at that place and front, not added (to read its pins); never initialised, so it
     *  joins no registry (VoxelDeviceCases.ProbesLeaveNoTraceCase); the caller still unloads it. Null if it can't be made. */
    mods.eln.node.six.SixNodeElement standIn(ItemStack stack, int slot, Direction face, int ox, int oy, int oz, LRDU front) {
        var d = Eln.sixNodeItem.getDescriptor(stack);
        mods.eln.node.six.SixNodeElement probe;
        try {
            probe = (mods.eln.node.six.SixNodeElement) d.ElementClass.getConstructor(mods.eln.node.six.SixNode.class, Direction.class,
                mods.eln.node.six.SixNodeDescriptor.class).newInstance(this, face, d);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
        probe.slot = slot;
        probe.ox = ox;
        probe.oy = oy;
        probe.oz = oz;
        probe.front = front;
        return probe;
    }

    /** The used voxels again after DevicePlacer changed the parts for a check. */
    void markUsedForPlacer() {
        markUsed();
    }

    /** A free slot past the faces, or -1. */
    public int freeSlot() {
        for (int i = 6; i < SLOTS; i++) if (sideElementList[i] == null && !isSideKept(i)) return i;
        return -1;
    }

    /**
     * Why a device can't go off centre at e's place (its slot, face, offset and front set; not yet in the node), or null.
     * Its box must be inside the block and clear of everything; and a voxel of air all round it (Baughn), except where one
     * of its pins touches a cable or meets another device's pin (connected, so legible).
     */
    public String placeError(mods.eln.node.six.SixNodeElement e) {
        var d = e.sixNodeElementDescriptor;
        int f = e.side.getInt();
        List<Pin> mine = pins(e);
        int[] body = rawBodyBox(d, e.side, e.front, e.ox, e.oy, e.oz);
        List<int[]> boxes = new ArrayList<>();
        boxes.add(body);
        for (Pin p : mine) boxes.add(p.box);
        BitSet want = new BitSet(4096);
        for (int[] b : boxes) {
            for (int k = 0; k < 6; k++) if (b[k] < 0 || b[k] > 16) return "Too near the block's edge to fit there";
            fill(want, b);
        }
        if (want.intersects(used)) return "No room for it there";
        // a voxel of air round its body and pins; a pin may touch a pin (tip to tip) or a cable of its kind
        for (int i = 0; i < SLOTS; i++) {
            var o = sideElementList[i];
            if (o == null) continue;
            List<Pin> theirs = i >= 6 ? pins(o) : List.of();
            if (near(body, elementBoxes(i))) return tooClose(o);
            for (Pin p : mine) {
                if (near(p.box, List.of(elementBoxes(i).get(0)))) return tooClose(o);   // (their body)
                for (Pin q : theirs) if (near(p.box, List.of(q.box)) && !meet(p, q)) return tooClose(o);
            }
            for (Pin q : theirs) if (near(body, List.of(q.box))) return tooClose(o);
        }
        for (VoxelPart part : parts) {
            if (near(body, part.boxes())) return part instanceof CablePart ? "Too close to the cable: leave a 1-pixel gap, or touch it with a pin"
                : "Too close to another part: leave a 1-pixel gap";
            for (Pin p : mine) {
                if (!near(p.box, part.boxes())) continue;
                boolean touched = false;
                if (part instanceof CablePart c) for (int[] b : c.boxes()) touched |= overlaps(b, p.contact);
                if (!touched) return part instanceof CablePart ? "Too close to the cable: leave a 1-pixel gap, or touch it with a pin"
                    : "Too close to another part: leave a 1-pixel gap";
                if (!compareConnectionMask(p.mask, ((CablePart) part).tierInfo().mask()))
                    return "That cable doesn't fit its pin";   // (it would look connected and not be)
            }
        }
        return null;
    }

    /** Is any of the boxes within a voxel of b (b grown by one overlaps it)? */
    static boolean near(int[] b, List<int[]> boxes) {
        int[] g = {b[0] - 1, b[1] - 1, b[2] - 1, b[3] + 1, b[4] + 1, b[5] + 1};
        for (int[] x : boxes) if (overlaps(g, x)) return true;
        return false;
    }

    private static String tooClose(mods.eln.node.six.SixNodeElement o) {
        return mods.eln.i18n.I18N.tr("Too close to %1$", o.sixNodeElementDescriptor.newItemStack().getHoverName().getString());
    }

    /** Could an element go on face f (EA Direction int): free face, and its plate clear of the parts? */
    public boolean canPlaceElement(int f) {
        if (sideElementList[f] != null || isSideKept(f)) return false;
        BitSet want = new BitSet(4096);
        fill(want, plate(f));
        return !want.intersects(used);
    }

    @Override
    public boolean createSubBlockAt(ItemStack itemStack, int slot, Direction direction, int ox, int oy, int oz, Player player) {
        boolean ok = super.createSubBlockAt(itemStack, slot, direction, ox, oy, oz, player);
        markUsed();
        return ok;
    }

    /**
     * A device that may go anywhere on a face (SixNodeDescriptor.placeAnywhere: chips) placed on face `face` where the
     * block-local point (hx, hy, hz) is, snapped to voxels and kept on the face. Null if placed, else why not.
     */
    public String placeAnywhere(ItemStack stack, Direction face, double hx, double hy, double hz, Player player) {
        var d = Eln.sixNodeItem.getDescriptor(stack);
        if (d == null || !d.placeAnywhere() || d.hasGhostGroup()) return "That can't go off centre";
        int slot = freeSlot();
        if (slot < 0) return "No more devices fit in this block";
        if (!d.allowedOnSide(face)) return "It can't go on that side";
        LRDU front = DevicePreview.placeFront(d, face, player);
        int[] o = snap(d, face, front, hx, hy, hz);
        // (in the middle of a free face too: off centre, its pins its only ports, no face slot with stubs to the face's
        // edges; Baughn 2026-11-18, #515: "I'd like all cables to be explicit")
        // where it goes, in line on a cable, on a cable's end or beside one (DevicePlacer)
        var plan = DevicePlacer.plan(this, stack, slot, face, new double[]{hx, hy, hz}, player);
        if (plan.err() != null) return plan.err();
        if (mods.eln.node.Support.carvedBehind(coordonate.world(), coordonate.pos(), face, bodyBox(d, face, plan.front(), plan.ox(), plan.oy(), plan.oz())))
            return mods.eln.i18n.I18N.tr(mods.eln.node.six.SixNodeDescriptor.NO_SUPPORT);
        var cut = plan.cut();
        CablePart old = cut == null ? null : (CablePart) parts.get(cut.index());
        if (cut != null) DevicePlacer.apply(this, cut);
        placingFront = plan.front();
        if (cut != null) noteCut(old, cut);
        boolean ok;
        try {
            ok = createSubBlockAt(stack, slot, face, plan.ox(), plan.oy(), plan.oz(), player);
        } finally {
            placingFront = null;
        }
        if (!ok) {
            if (cut != null) {
                DevicePlacer.unapply(this, cut, old);
                for (CablePart n : new CablePart[]{cut.a(), cut.b()}) if (n != null) pending.cuts.remove(n.id);
            }
            return "Can't place that";
        }
        if (cut != null && cut.inline()) d.placedInLine(getElement(slot));   // (an energy meter starts closed)
        if (cut != null) {
            ensureIds();   // (the cut's pieces: their ids, before the joints that point at them)
            CableLinks.cut(this, old, cut.a(), cut.b());
            java.util.List<CablePart> now = new ArrayList<>();
            if (cut.a() != null) now.add(cut.a());
            if (cut.b() != null) now.add(cut.b());
            handOnWire(old, now);
            changed();   // (the cable's conductors and links rebuilt round the device)
            // the cut-out cable back to the player: cable is neither made nor lost
            ItemStack back = CableKitItem.kit(old.tier, old.spec, cut.returned());
            if (!back.isEmpty() && player != null && !player.isCreative() && !player.getInventory().add(back)) dropItem(back);
        }
        return null;
    }

    /**
     * A device of this stack off centre exactly at (ox, oy, oz) on face, turned to front, in a slot past the faces even
     * at the face's centre (PipeSensorItem: its port must stay where it was put). Null if placed, else why not.
     */
    String placeOffCentre(ItemStack stack, Direction face, int ox, int oy, int oz, LRDU front, Player player) {
        int slot = freeSlot();
        if (slot < 0) return "No more devices fit in this block";
        String err = placeErrorAt(stack, slot, face, ox, oy, oz, front);
        if (err != null) return err;
        placingFront = front;
        try {
            return createSubBlockAt(stack, slot, face, ox, oy, oz, player) ? null : "Can't place that";
        } finally {
            placingFront = null;
        }
    }

    /**
     * The pieces of a cable just cut for a device (applied): their ids, and what the next connects record for them, here
     * and toward neighbours out of the simulation (saved while they wait): what the whole cable was joined to, nothing else
     * they touch. What the whole cable still waited to have recorded (laid while time stood still), they wait for; where
     * a list waiting here or beside names the whole cable, it names them too.
     */
    private void noteCut(CablePart old, DevicePlacer.Cut cut) {
        List<int[]> held = CableLinks.held(this, old);
        nextPartId = Math.max(nextPartId, old.id + 1);
        for (VoxelPart p : parts) nextPartId = Math.max(nextPartId, p.id + 1);
        for (CablePart n : new CablePart[]{cut.a(), cut.b()}) {
            if (n == null) continue;
            n.id = nextPartId++;
            pending.addCut(n.id, held);
            for (Pending p : waiting()) p.inherit(old.id, n.id);
            for (int f = -1; f < 6; f++) {
                int[] d = f < 0 ? new int[3] : CableRouter.DV[f];
                VoxelNode v = f < 0 ? this : at(d[0], d[1], d[2]);
                if (v != null) for (Pending p : v.waiting()) p.alsoNames(old.id, n.id, -d[0], -d[1], -d[2]);
            }
        }
    }

    /** Piece id of this block (-1: the whole block) went: what waits to be recorded here and beside names it no more. */
    void forgetWaiting(int id) {
        for (int f = -1; f < 6; f++) {
            int[] d = f < 0 ? new int[3] : CableRouter.DV[f];
            VoxelNode v = f < 0 ? this : at(d[0], d[1], d[2]);
            if (v != null) for (Pending p : v.waiting()) p.forgetNamed(id, -d[0], -d[1], -d[2]);
        }
    }

    /** Every list of what waits to be recorded here. */
    private List<Pending> waiting() {
        List<Pending> l = new ArrayList<>(deferred.values());
        l.add(pending);
        if (pendingAtBoot != null) l.add(pendingAtBoot);
        return l;
    }

    /** The front of the device being placed by placeAnywhere (its plan), else null: the player's facing. */
    private LRDU placingFront;

    @Override
    protected LRDU frontFor(mods.eln.node.six.SixNodeDescriptor d, Direction side, Player player) {
        return placingFront != null ? placingFront : super.frontFor(d, side, player);
    }

    /**
     * The face a device placed by a click into this block goes on: the face behind the clicked face, or, if the click is
     * aimed at a device here (a: VoxelPick), that device's face (AdventurAgent: clicking a chip's side aimed at the wall
     * beside it).
     */
    public Direction placeFace(net.minecraft.core.Direction clicked, Aimed a) {
        if (a.element() >= 0 && sideElementList[a.element()] != null) return sideElementList[a.element()].side;
        // on a cable: the face it lies on (AdventurAgent: a click on the end of a floor cable aimed at the open side
        // and did nothing); not a cable crossing the air, whose face is no surface (a device there would hang on nothing)
        int part = a.part();
        if (part >= 0 && parts.get(part) instanceof CablePart c && !c.isKnuckle()
            && (coordonate.world() == null || CablePlacer.supported(coordonate.world(), coordonate.pos(), c)))
            return Direction.fromIntMinecraftSide(c.face);
        return Direction.fromIntMinecraftSide(clicked.get3DDataValue()).getInverse();
    }

    /** placeFace for a block-local point alone, no player's line of sight (GameTests). */
    public Direction placeFaceForTests(net.minecraft.core.Direction clicked, double hx, double hy, double hz) {
        return placeFace(clicked, aimed(hx, hy, hz));
    }

    /** Where a device placed anywhere goes for a click at the block-local point: its centre's offset (world voxels), snapped
     *  to even voxels (pins on the routers' 2-voxel lattice: a cable can be laid to them) and kept with its body and pins
     *  (turned to front) on the face. */
    public static int[] snap(mods.eln.node.six.SixNodeDescriptor d, Direction face, LRDU front, double hx, double hy, double hz) {
        int n = CablePart.normalAxis(face.toEnumFacing().get3DDataValue());
        int[] ext = d.bodyExtents(face, front);
        int[] lo = new int[3], hi = new int[3];
        for (LRDU l : LRDU.values()) {
            int dv = face.applyLRDU(l).toEnumFacing().get3DDataValue(), a = CablePart.normalAxis(dv);
            if (dv % 2 == 1) hi[a] = ext[l.toInt()] + 1;
            else lo[a] = ext[l.toInt()] + 1;
        }
        double[] h = {hx, hy, hz};
        int[] o = new int[3];
        for (int a = 0; a < 3; a++)
            if (a != n) o[a] = Math.max(lo[a], Math.min(16 - hi[a], 2 * (int) Math.round(h[a] * 8))) - 8;
        return o;
    }

    /** Breaking by a player: the block's own break handles the last thing going. */
    boolean breakingByPlayer;

    @Override
    protected void afterSubBlockDeleted() {
        markUsed();
        setNeedPublish(true);
        // an element that went on its own (self-destruction) with nothing else left: the block goes too
        if (!breakingByPlayer && isEmptyNode() && !keepsCarving() && !isDestructing() && coordonate.world() != null) removeEmptyBlock();
    }

    /**
     * Join a new pipe to an existing one at a point on its centre line (a junction: Baughn, routes may join a run mid-way):
     * the existing pipe is cut there into two, and the new one may overlap them only around the junction.
     */
    public String addJoined(PipePart part, int x, int y, int z) {
        String err = joinError(part, x, y, z);
        if (err != null) return err;
        int target = -1;
        for (int i = 0; i < parts.size(); i++) if (parts.get(i) instanceof PipePart p && p.passes(x, y, z)) target = i;
        PipePart old = (PipePart) parts.get(target);
        PipePart[] halves = old.splitAt(x, y, z);
        mods.eln.sim.fluid.FluidNode saved = old.fluid;
        double T0 = mods.eln.sim.Ambient.kelvin(coordonate);
        // a junction at the point (Baughn 2026-11-11: a tee fitting with its own node), filled with its share of the pipe
        // it is cut into (by volume; the pieces only hold their run's contents after writeBackOf)
        JunctionPart j = junctionAt(x, y, z);
        boolean fresh = j == null;
        if (fresh) {
            j = newJunction(parts, part, x, y, z);
            j.makeNode(coordonate.y, T0, null);
        }
        if (saved != null) mods.eln.fluid.FluidWorld.handBack(saved);   // (and edited below if joined at its end)
        double sj = fresh && saved != null ? j.fluid.volume / (j.fluid.volume + saved.volume) : 0;
        if (fresh && saved != null) {
            j.fluid.setShareOf(saved, sj);
            j.fluid.update();
        }
        if (halves != null) {
            parts.remove(target);
            for (PipePart hp : halves) {
                double share = (1 - sj) * hp.length() / (double) Math.max(1, old.length());
                hp.makeNode(coordonate.y, T0, saved, share);
                parts.add(hp);
            }
        } else if (sj > 0) {
            saved.setShareOf(saved, 1 - sj);   // (joined at an existing end: that pipe gives the junction its share)
            saved.update();
        }
        if (part.fluid == null) part.makeNode(coordonate.y, T0, null);
        parts.add(part);
        if (fresh) parts.add(j);
        markUsed();
        changed();
        return null;
    }

    /** The junction part gets joined to the pipes at (x, y, z), where there is none yet: of the widest of them all, and the
     *  weakest's metal and wall (PipeSpec.junctionOf). What addJoined lays and joinError finds room for. */
    static JunctionPart newJunction(List<VoxelPart> parts, PipePart part, int x, int y, int z) {
        PipeSpec spec = part.spec;
        for (VoxelPart p : parts) if (p instanceof PipePart pp && pp.passes(x, y, z)) spec = PipeSpec.junctionOf(pp.spec, spec);
        return new JunctionPart(x, y, z, spec);
    }

    /** Is what the player looks at a burst pipe, or does one end at the middle of face f (an adapter there would open onto
     *  it: AdapterItem)? */
    boolean burstOn(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit, int f) {
        int idx = met(eye, hit).what().part();
        int[] end = AdapterPart.stub(f);
        return idx >= 0 && parts.get(idx) instanceof PipePart p && p.burst || burstAt(parts, end[3], end[4], end[5]);
    }

    /** Is a pipe at (x, y, z), its ends included, burst? */
    static boolean burstAt(List<VoxelPart> parts, int x, int y, int z) {
        for (VoxelPart p : parts) if (p instanceof PipePart pp && pp.burst && pp.passes(x, y, z)) return true;
        return false;
    }

    /** Why part can't join the pipe at (x, y, z), or null: addJoined's checks, also run before any of a joining route
     *  is laid (so a refused join lays nothing). */
    public String joinError(PipePart part, int x, int y, int z) {
        return joinError(parts, used, part, x, y, z);
    }

    /**
     * The same for a block's parts and used voxels as a route view has them (PipePlacer.ROUTE: the junction a route
     * moves to where it leaves the old pipe, checked when routed, so the preview and the click agree).
     */
    static String joinError(List<VoxelPart> parts, BitSet used, PipePart part, int x, int y, int z) {
        if (!part.valid()) return "a pipe piece doesn't fit its block";
        boolean any = false;
        for (VoxelPart p : parts) any |= p instanceof PipePart pp && pp.passes(x, y, z);
        if (!any) return "no pipe there to join";
        if (burstAt(parts, x, y, z)) return BURST_THERE;
        if (fittingAt(parts, x, y, z)) return "a valve or sensor sits there";
        // (a tee takes a third arm, a cross a fourth; no more)
        boolean junction = false;
        int arms = 0;
        for (VoxelPart p : parts) {
            junction |= p instanceof JunctionPart j && j.x == x && j.y == y && j.z == z;
            if (p instanceof PipePart pipe && endsAt(pipe, x, y, z)) arms++;
        }
        if (junction && arms >= 4) return "a cross takes no more pipes";
        // (in the cube round the point the new pipe may overlap the pipe it joins and the junction there, nothing else: not
        // a cable resting on the pipe, nor its pads; a new junction's own body must be clear too)
        int h = PipePart.JOIN_CLEAR;
        if (used == null) return null;
        BitSet cube = new BitSet(4096), joined = new BitSet(4096);
        fill(cube, new int[]{Math.max(0, x - h), Math.max(0, y - h), Math.max(0, z - h), Math.min(16, x + h), Math.min(16, y + h), Math.min(16, z + h)});
        for (VoxelPart p : parts)
            if (p instanceof PipePart pp && pp.passes(x, y, z) || p instanceof JunctionPart j && j.x == x && j.y == y && j.z == z)
                for (int[] b : p.boxes()) fill(joined, b);
        joined.and(cube);
        BitSet others = (BitSet) used.clone();
        others.andNot(joined);
        BitSet want = new BitSet(4096);
        for (int[] b : part.boxes()) fill(want, b);
        if (!junction) for (int[] b : newJunction(parts, part, x, y, z).boxes()) fill(want, b);
        BitSet wantNear = (BitSet) want.clone();
        wantNear.and(cube);
        want.andNot(cube);
        if (want.intersects(used) || wantNear.intersects(others)) return IN_THE_WAY;
        return null;
    }

    /** Is a valve, safety valve or pipe sensor at that point of a pipe? (A third pipe there would end at the valve and
     *  uncouple all three: its link needs exactly two pipe ends.) */
    boolean fittingAt(int x, int y, int z) {
        return fittingAt(parts, x, y, z);
    }

    /** The same among a block's parts (as a route view has them). */
    static boolean fittingAt(List<VoxelPart> parts, int x, int y, int z) {
        for (VoxelPart p : parts)
            if (p instanceof ValvePart v && v.x == x && v.y == y && v.z == z || p instanceof SafetyValvePart s && s.x == x && s.y == y && s.z == z
                || p instanceof PipeSensorPart s2 && s2.x == x && s2.y == y && s2.z == z) return true;
        return false;
    }

    /** A burst pipe vents its run. */
    @Override
    public List<Vent> fluidVents() {
        if (vents == null) {
            vents = new java.util.LinkedHashMap<>();
            for (VoxelPart p : parts)
                if (p instanceof PipePart pipe && pipe.burst && pipe.fluid != null) {
                    Vent v = new Vent(pipe.fluid, 0.5, PipePart.BURST_VENT_K);
                    v.open = 1;
                    vents.put(v, p);
                } else if (p instanceof SafetyValvePart sv && pipeUnder(sv) != null) {
                    PipePart under = pipeUnder(sv);
                    double draw = sv.draw();
                    if (sv.breather) {
                        // (a purge valve's float out and a vacuum breaker in, FlareStackElement's pair; opened by the pressure
                        // under it, before each step)
                        Vent out = new Vent(under.fluid, draw, SafetyValvePart.VENT_K);
                        out.gasOnly = true;
                        Vent in = new Vent(under.fluid, draw, SafetyValvePart.VENT_K);
                        in.inward = true;
                        vents.put(out, p);
                        vents.put(in, p);
                        continue;
                    }
                    Vent vent = new Vent(under.fluid, draw, sv.purge ? SafetyValvePart.VENT_K : SafetyValvePart.RELIEF_K);
                    vent.gasOnly = sv.purge;
                    if (!sv.purge) {
                        // (a safety valve is the core's relief regulator: it holds the run at its set pressure inside the solve)
                        vent.setPa = sv.setPa;
                        vent.open = 1;
                    }
                    vents.put(vent, p);
                }
        }
        return new ArrayList<>(vents.keySet());
    }

    /** The vents (burst pipes, safety valves) and their parts, kept while the parts don't change (the world sets each
     *  vent's edge, which the jets read). */
    private java.util.Map<Vent, VoxelPart> vents;

    /** The pipe stub behind an adapter (the pipe ending at the adapter's face, at the face's centre). */
    PipePart stubOf(AdapterPart a) {
        int[] s = AdapterPart.stub(a.face);
        for (VoxelPart p : parts)
            if (p instanceof PipePart pipe && pipe.fluid != null && pipe.passes(s[3], s[4], s[5])) return pipe;
        return null;
    }

    /** Adapters: what other mods' pipes put in or took out since the last step goes into or out of the run. */
    public void syncAdapters() {
        for (VoxelPart p : parts) {
            if (!(p instanceof AdapterPart a)) continue;
            PipePart stub = stubOf(a);
            if (stub != null) a.tanks.sync(mods.eln.fluid.FluidWorld.nodeFor(stub.fluid), mods.eln.sim.Ambient.kelvin(coordonate));   // (other mods' fluids: at the ambient)
        }
    }

    private void showAdapters() {
        for (VoxelPart p : parts) {
            if (!(p instanceof AdapterPart a)) continue;
            PipePart stub = stubOf(a);
            a.tanks.show(stub == null ? null : mods.eln.fluid.FluidWorld.nodeFor(stub.fluid));
        }
    }

    @Override
    public void beforeFluidStep(double dt) {
        syncAdapters();
        // pipe walls
        double ambient = mods.eln.sim.Ambient.kelvin(coordonate);
        for (VoxelPart p : parts) if (p instanceof PipePart pipe) pipe.wallBefore(ambient);
        for (VoxelPart p : parts) if (p instanceof JunctionPart j) j.wallBefore(ambient);
        // valves: as far open as they are (a control valve by its signal, a throttle valve by its setting)
        if (valveLinks != null)
            for (var e : valveLinks.entrySet()) {
                ValvePart v = e.getValue();
                double o = v.opening();
                e.getKey().open = o;
                if (v.mode == ValvePart.PRESSURE) {
                    // (a regulator in the fluid core's solve, Network.Kind.REGULATOR: it answers within the step; an
                    // offset set from the step's starting pressures let a pipe just filled from a tank through by bars)
                    e.getKey().open = 1;
                    e.getKey().boost = 0;
                    e.getKey().setPa = v.setPoint();
                    e.getKey().relief = v.pmode == ValvePart.RELIEF;
                    // (its lift, for Jade and the drawing, from the pressures now)
                    v.boost(mods.eln.fluid.FluidWorld.nodeFor(e.getKey().a).P(), mods.eln.fluid.FluidWorld.nodeFor(e.getKey().b).P());
                    o = v.opening();
                }
                if (v.mode != ValvePart.ON_OFF && Math.abs(o - v.shown) > 0.02) {
                    v.shown = o;
                    setNeedPublish(true);   // (the drawing turns with it)
                }
            }
        // pipe ends entering a tank directly skip their block-boundary flange (rechecked once a second)
        if (--tankEndsAge <= 0) {
            tankEndsAge = PipeSensorPart.FLANGE_RECHECK;
            refreshTankEnds();
        }
        // pipe sensors read the run under them (Baughn 2026-10-27)
        for (VoxelPart p : parts)
            if (p instanceof PipeSensorPart s && (s.outProcess != null || s.bus != null)) {
                PipePart under = pipeAt(s.x, s.y, s.z);
                if (under == null) continue;
                // (the flange it may stand on, looked up once a second: a world lookup per sensor per step would cost)
                if (--s.flangeAge <= 0) {
                    s.flange = s.sensing == PipeSensorPart.QUALITY ? null : flangeUnder(under);
                    s.flangeAge = PipeSensorPart.FLANGE_RECHECK;
                }
                var flange = s.flange;
                if (flange != null && flange.node() != null) s.read(mods.eln.fluid.FluidWorld.nodeFor(flange.node()), flange.draw());
                else s.read(mods.eln.fluid.FluidWorld.nodeFor(under.fluid), Double.NaN);
                if (Math.abs(s.share() - s.shown) > PipeSensorPart.LAMP_STEP) {
                    s.shown = s.share();
                    setNeedPublish(true);   // (the dial's colour)
                }
                for (var r : s.rows)   // (the fluid bus sensor's lamps, one a row)
                    if (Math.abs(r.level() - r.shown) > PipeSensorPart.LAMP_STEP) {
                        r.shown = r.level();
                        setNeedPublish(true);
                    }
            }
        // safety valves open by the pressure under them
        if (vents != null)
            for (var e : vents.entrySet())
                if (e.getValue() instanceof SafetyValvePart sv) {
                    double P = mods.eln.fluid.FluidWorld.nodeFor(e.getKey().node).P();
                    if (sv.breather) {
                        double[] o = SafetyValvePart.breathe(P);
                        e.getKey().open = e.getKey().inward ? o[1] : o[0];
                        sv.pAvg = P;
                        sv.lift = Math.max(o[0], o[1]);
                    } else if (sv.purge) e.getKey().open = sv.follow(P, dt);
                    else e.getKey().setPa = sv.relieve(P);
                }
    }

    /** Over its rating a pipe bursts (the weakest of a run goes first: each piece checks its own rating against the
     *  run's pressure); over its working pressure it strains and hisses. */
    @Override
    public void afterFluidStep(double dt) {
        boolean changed = false;
        var level = coordonate.world();
        double ambient = mods.eln.sim.Ambient.kelvin(coordonate);
        for (VoxelPart p : parts) if (p instanceof PipePart pipe) pipe.wallAfter(ambient, dt);
        for (VoxelPart p : parts) if (p instanceof JunctionPart j) j.wallAfter(ambient, dt);
        for (VoxelPart p : parts) {
            if (!(p instanceof PipePart pipe) || pipe.burst || pipe.fluid == null) continue;
            var at = pipe.fluid;
            double P = at.P(), T = at.T();
            // (a junction is no stronger than its arms: over their rating, an arm at it bursts; LabAgent's review)
            for (int[] e : pipe.innerEnds()) {
                JunctionPart j = junctionAt(e[0], e[1], e[2]);
                if (j != null && j.fluid != null && j.fluid.P() > P) {
                    at = j.fluid;
                    P = at.P();
                    T = at.T();
                }
            }
            if (P > pipe.burstPa(T) && mods.eln.fluid.FluidWorld.claimBurst(pipe.fluid, level.getGameTime())) {
                pipe.burst = true;
                changed = true;
                if (level instanceof net.minecraft.server.level.ServerLevel sl0) {
                    int[] c = pipe.crackPoint();
                    pipe.burstDir = SteamJet.chooseDir(sl0, coordonate.pos(), c[3]);
                }
                if (level instanceof net.minecraft.server.level.ServerLevel sl) {
                    var c = net.minecraft.world.phys.Vec3.atCenterOf(coordonate.pos());
                    sl.playSound(null, coordonate.pos(), mods.eln.sound.ElnSounds.event("eln:pipe_burst"),
                        net.minecraft.sounds.SoundSource.BLOCKS, 0.6f, 1.6f);
                    sl.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, c.x, c.y, c.z, 30, 0.3, 0.3, 0.3, 0.1);
                }
                // (INFO, as a device's failure: debug.log is gone after six runs, and with it what a report could be traced by)
                Eln.LOG.info(String.format("Pipe burst at %s%s: %.1f bar of %s (it bursts at %.1f), %.0f C, %.0f %% liquid, a run of %d pieces", coordonate,
                    at == pipe.fluid ? "" : " (at its junction)", P / 1e5, EaUnits.contents(at), pipe.burstPa(T) / 1e5, T - 273.15, 100 * at.level(),
                    FluidWorld.runSize(pipe.fluid)));
            } else if (P > pipe.workingPa(T) && level instanceof net.minecraft.server.level.ServerLevel sl && sl.getGameTime() % 10 == 0) {
                var c = net.minecraft.world.phys.Vec3.atCenterOf(coordonate.pos());
                sl.sendParticles(net.minecraft.core.particles.ParticleTypes.WHITE_SMOKE, c.x, c.y, c.z, 2, 0.2, 0.2, 0.2, 0.02);
            }
        }
        if (changed) changed();
        showAdapters();
        // what its safety, purge and breather valves let out (and a breather took in), for whoever reads the room's air
        if (vents != null)
            for (var e : vents.entrySet())
                if (e.getValue() instanceof SafetyValvePart sv && e.getKey().edge != null) sv.book(e.getKey().edge, e.getKey().inward, dt);
        // jets out of burst pipes
        if (vents != null && level instanceof net.minecraft.server.level.ServerLevel sl)
            for (var e : vents.entrySet())
                if (e.getValue() instanceof PipePart pipe && pipe.burstDir >= 0 && e.getKey().edge != null) {
                    int[] c = pipe.crackPoint();
                    var dir = net.minecraft.core.Direction.from3DDataValue(pipe.burstDir);
                    var origin = new net.minecraft.world.phys.Vec3(coordonate.x + c[0] / 16.0, coordonate.y + c[1] / 16.0, coordonate.z + c[2] / 16.0)
                        .add(dir.getStepX() * pipe.drawn() / 32.0, dir.getStepY() * pipe.drawn() / 32.0, dir.getStepZ() * pipe.drawn() / 32.0);
                    SteamJet.tick(sl, origin, dir, e.getKey().edge, SteamJet.MAX_LENGTH);
                } else if (e.getValue() instanceof SafetyValvePart sv && !sv.breather && e.getKey().edge != null && sv.lift > 0) {
                    var dir = net.minecraft.core.Direction.from3DDataValue(sv.outlet);
                    int[] b = sv.boxes().get(0);
                    var origin = new net.minecraft.world.phys.Vec3(coordonate.x + (b[0] + b[3]) / 32.0, coordonate.y + (b[1] + b[4]) / 32.0,
                        coordonate.z + (b[2] + b[5]) / 32.0).add(dir.getStepX() * 0.125, dir.getStepY() * 0.125, dir.getStepZ() * 0.125);
                    double q = SteamJet.tick(sl, origin, dir, e.getKey().edge, 1.0);
                    // the whistle: steam only, pitch and loudness with the flow
                    if (q > 200 && SteamJet.gasShare(e.getKey().edge) > 0.5 && sl.getGameTime() % 4 == 0)
                        sl.playSound(null, coordonate.pos(), mods.eln.sound.ElnSounds.event("eln:valve_whistle"), net.minecraft.sounds.SoundSource.BLOCKS,
                            (float) Math.min(2, 0.4 + q / 10000), (float) Math.min(2, 1.4 + q / 40000));
                }
    }

    /**
     * Cables: the conductors go into the simulation, then each port is linked to what's across its face: another voxel
     * node's cable ending at the same point, or a six-node or transparent device by EA's edge rule (a cable lying on
     * face A, ending on face F, takes the (F, edge F-A) connection a six-node cable on A would). No outer-corner
     * wrapping: a cable round an outer corner is a knuckle in the corner block.
     */
    @Override
    public void connectJob() {
        markUsed();   // (an off-centre device's pins follow its front, which a wrench turns)
        connectElements();   // (six-node elements hosted here: their loads and links inside the block)
        ensureIds();
        var outer = CableLinks.beginPass();
        rulesRecorded = false;
        try {
            connectFromJoints();
            CableMarks.noteLinked(this);   // (under the rules: what linked, while the pass knows)
        } finally {
            CableLinks.endPass(outer);
        }
        // only blocks with pipes in the fluid world (it steps every device every tick)
        if (hasFluid()) {
            FluidWorld.add(this);
            tankEndsAge = 0;
            refreshTankEnds();
        } else FluidWorld.remove(this);
        linksRecorded = true;
        if (linksFrozen) linksFrozenBlock = true;
        // what its joints draw (CableMarks); the rules' record may have edited the voxel neighbours' joints too
        CableLinks.changed(this);
        if (rulesRecorded)
            for (Direction d : Direction.values()) if (getNeighbor(d) instanceof VoxelNode v && v.isAdded()) CableLinks.changed(v);
    }

    private int tankEndsAge;

    /** Update each pipe's tankEnds mask via FluidPlacement.partners and republish if any end changed. */
    public void refreshTankEnds() {
        var level = coordonate.world();
        if (level == null) return;
        long pos = coordonate.pos().asLong();
        boolean diff = false;
        for (VoxelPart p : parts)
            if (p instanceof PipePart pipe) {
                int mask = tankEndsOf(level, pos, pipe);
                if (mask != pipe.tankEnds) {
                    pipe.tankEnds = mask;
                    diff = true;
                }
            }
        if (diff) setNeedPublish(true);
    }

    /** Ends of pipe (bit 0 start, bit 1 finish) that couple to a drawn tank port (FluidPlacement.partners). */
    static int tankEndsOf(net.minecraft.world.level.Level level, long pos, PipePart pipe) {
        if (level == null || pipe.fluid == null || pipe.points.length < 6) return 0;
        int mask = 0;
        for (var port : pipe.ports(pos)) {
            var there = net.minecraft.core.BlockPos.of(mods.eln.fluid.FluidWorld.facing(port));
            if (!(mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(there, level))
                    instanceof mods.eln.node.transparent.TransparentNode tn
                && tn.element instanceof mods.eln.oil.TankElement)) continue;
            var partners = mods.eln.fluid.FluidPlacement.partners(level, port);
            if (!partners.isEmpty() && mods.eln.oil.TankElement.drawsPort(partners.get(0))) {
                int end = pipe.endFor(port);
                if (end >= 0) mask |= 1 << end;
            }
        }
        return mask;
    }

    /** The connect under way ran the rules' record (which may edit the voxel neighbours' joints). */
    private boolean rulesRecorded;


    /** Links freeze (config [cables] linksFrozen): stored joints are the links; the rules run only for what an edit made. */
    public static volatile boolean linksFrozen = true;

    /** Test hook: an old pinless fitting wired to piece as a save from before 2026-12-02 holds it (the old rule's stored
     *  joint and note); reconnects. */
    public void wireOldFittingForTests(SignalFitting f, CablePart piece) {
        f.wire(piece.id);
        CableLinks.add(piece, CableLinks.implied(CableLinks.TERM_FITTING, -1, f.x(), f.y(), f.z()));
        reconnect();
    }

    /** Test hook: forget every joint of this block's cable pieces (as a save without joints had none). */
    public void clearJointsForTests() {
        for (VoxelPart p : parts)
            if (p instanceof CablePart c) {
                c.joints.clear();
                c.ruleOnly.clear();
            }
    }

    /** The last slot with a device off the faces, or -1. */
    public int lastSlotForTests() {
        for (int i = SLOTS - 1; i >= 6; i--) if (sideElementList[i] != null) return i;
        return -1;
    }

    /** The connection rules only record joints (no simulator objects, no flags): the record pass of connectFromJoints. */
    private boolean recordOnly;
    /** The connection rules make only what isn't a cable's (pin to pin, element to element): connectFromJoints' rest. */
    private boolean nonCableOnly;

    /**
     * The links from the joints. Under the rules ([cables] linksFrozen off) the rules first record what they would join
     * (each joint they give is confirmed in this pass; a joint no rule gives now is left unlinked and reported); frozen,
     * they run only for what an edit made (pending) and every stored joint is a link. Then every cable link is made from
     * the joints: conductors and their pairings (CableNet.buildFromJoints), devices, pins, fittings, links across faces,
     * and links to non-voxel neighbours. Links that aren't a cable's (pin to pin, element to element across a face) are
     * made by the rules.
     */
    private void connectFromJoints() {
        boolean frozen = linksFrozen;
        if (!linksRecorded) pending.all = true;   // (never connected under stored links: all it touches is recorded, once)
        for (var it = deferred.entrySet().iterator(); it.hasNext(); ) {   // (an edit's record waiting for a neighbour now in)
            var e = it.next();
            mods.eln.node.NodeBase other = getNeighbor(Direction.fromInt(e.getKey()));
            if (other == null || !other.isAdded()) continue;
            pending.add(e.getValue(), -1);
            it.remove();
        }
        scopePins();
        if (frozen) purgeUntrusted();
        // (frozen: the rules run only for what an edit made; their other finds are dropped, not linked. A block adopted
        // now, saved by the rules (lk, no lf), also keeps what completes its joints without changing a link: adopting)
        adopting = frozen && linksRecorded && !linksFrozenBlock;
        if (!frozen || pending.any() || adopting) {
            recordRules(frozen);
            rulesRecorded = true;
        }
        else if (CableLinks.fresh != null) CableLinks.fresh.clear();
        if (!frozen) reportUnconfirmed();
        CableLinks.trustAll = frozen;   // (frozen: every stored joint is a link)
        cables.buildFromJoints(CableLinks::confirmed);
        cables.addToSimulation();
        elementsFromJoints();
        nonCableOnly = true;
        try {
            connectPins();   // (pin to pin)
        } finally {
            nonCableOnly = false;
        }
        pinsChanged();
        fittingsFromJoints();
        cablesBuilt = !cables.conductors.isEmpty();
        fittingsBuilt = parts.stream().anyMatch(q -> fittingLoad(q) != null || fittingBus(q) != null);
        for (Direction dir : Direction.values()) {
            mods.eln.node.NodeBase other = getNeighbor(dir);
            if (other == null || !other.isAdded()) continue;
            if (other instanceof VoxelNode v) {
                acrossFromJoints(dir, v);
                nonCableOnly = true;
                try {
                    connectVoxel(dir, v);   // (element to element)
                    connectPinsAcross(dir, v);   // (pin to pin)
                } finally {
                    nonCableOnly = false;
                }
            } else connectLegacy(dir, other);
        }
        settle(false);   // (what the links to machines recorded)
        if (!frozen) pruneUnconfirmed();
        pending.clear();
    }

    /** The rules in record-only mode: every joint they give is confirmed for this connect; the new ones settled. */
    private void recordRules(boolean frozen) {
        recordOnly = true;
        try {
            cables.build();
            connectElementsToCables();
            connectPins();
            connectFittings();
            for (Direction dir : Direction.values()) {
                mods.eln.node.NodeBase other = getNeighbor(dir);
                if (other == null) {   // (a Machine API machine or circuit not hosted yet: its chunk unloaded, or loaded and queued)
                    if (frozen && pending.any() && mayHostLater(dir)) deferred.computeIfAbsent(dir.getInt(), f -> new Pending()).add(pending, dir.getInt());
                    continue;
                }
                if (!other.isAdded()) {   // (out of the simulation: what this edit touches there is recorded when it joins)
                    if (frozen && pending.any()) deferred.computeIfAbsent(dir.getInt(), f -> new Pending()).add(pending, dir.getInt());
                    continue;
                }
                if (other instanceof VoxelNode v) {
                    connectVoxel(dir, v);
                    connectPinsAcross(dir, v);
                    connectFittingsAcross(dir, v);
                } else recordLegacy(dir, other);
            }
        } finally {
            recordOnly = false;
        }
        settle(frozen);
    }

    /**
     * Per face (EA Direction int): what an edit made here that touches that face's neighbour, which wasn't in the
     * simulation when the edit was recorded (Stasis, or not loaded yet): its pieces, slots, fitting points, a machine's
     * face, or everything (a block never recorded). When the neighbour joins, this block records those again
     * (neighbourConnected, connectFromJoints); nothing else across that face. Saved ("ld").
     */
    final java.util.Map<Integer, Pending> deferred = new java.util.TreeMap<>();

    /**
     * Node n joined the simulation (a thaw, a chunk loaded, a voxel block connected): a voxel block beside it with an
     * edit's record waiting for it (deferred toward it) reconnects and records it.
     */
    public static void neighbourConnected(mods.eln.node.NodeBase n) {
        if (n.coordonate == null || mods.eln.node.NodeManager.instance == null) return;
        for (Direction d : Direction.values())
            if (n.getNeighbor(d) instanceof VoxelNode v && v.isAdded() && v.deferred.containsKey(d.getInverse().getInt())) v.reconnect();
    }

    /**
     * Links freeze, before a frozen connect: the rules' own joints (found under the rules, never written by an edit) go,
     * here and in the voxel neighbours, and so do this block's joints to what is surely gone (a piece, a device, a
     * fitting no longer in a block that is there; a machine's edge that is a voxel block now). Joints toward a block
     * not loaded yet stay (blocks load one by one).
     */
    private void purgeUntrusted() {
        List<VoxelNode> near = new ArrayList<>(List.of(this));
        for (Direction d : Direction.values()) if (getNeighbor(d) instanceof VoxelNode v) near.add(v);
        for (VoxelNode v : near)
            for (VoxelPart p : v.parts)
                if (p instanceof CablePart c && !c.ruleOnly.isEmpty()) {
                    c.joints.removeIf(c.ruleOnly::contains);
                    c.ruleOnly.clear();
                }
        for (VoxelPart p : parts)
            if (p instanceof CablePart c) c.joints.removeIf(this::surelyGone);
        dropTermsTowardVoxels();
    }

    /** Does joint j point at something that is surely not there (purgeUntrusted)? */
    private boolean surelyGone(int[] j) {
        int kind = CableLinks.kind(j);
        if (kind == CableLinks.TERM_NEIGHBOUR) return false;   // (toward a voxel block: dropTermsTowardVoxels)
        VoxelNode t = targetBlock(j);
        if (t == null) return false;
        return switch (kind) {
            case CableLinks.CONT, CableLinks.SPLICE, CableLinks.TOUCH -> !(t.partById(j[5]) instanceof CablePart);
            case CableLinks.TERM_ELEMENT -> j[5] < 0 || j[5] >= SLOTS || t.sideElementList[j[5]] == null && !t.isSideKept(j[5]);
            case CableLinks.TERM_FITTING -> {
                for (VoxelPart q : t.parts) if (q instanceof SignalFitting f && f.x() == j[2] && f.y() == j[3] && f.z() == j[4]) yield false;
                yield true;
            }
            default -> false;
        };
    }

    /**
     * The joints a non-voxel neighbour toward dir gives (record pass): each cable end EA's edge rule puts on an edge of
     * that face (TERM_EDGE, whatever the machine offers there: the masks decide the link, as tryConnectTwoNode does, so a
     * machine turned or set to another kind needs no new joint), a BusPeer's bus port (TERM_BUS), face pins (TERM_PIN).
     */
    private void recordLegacy(Direction dir, mods.eln.node.NodeBase other) {
        for (LRDU lrdu : LRDU.values()) {
            if (sideElementList[dir.applyLRDU(lrdu).getInt()] != null) continue;   // (that edge is a hosted device's)
            CablePart[] c = new CablePart[1];
            CablePart.Port p = legacyPort(dir, lrdu, c);
            if (p != null)
                CableLinks.add(c[0], CableLinks.implied(CableLinks.TERM_NEIGHBOUR, CableLinks.endOf(c[0], p), dir.getInt(), lrdu.toInt(), CableLinks.TERM_EDGE));
        }
        if (peerPort(other, dir) != null)
            for (LRDU lrdu : LRDU.values()) if (busPortAt(dir, lrdu) != null) recordNeighbour(dir, lrdu, CableLinks.TERM_BUS);
        connectPeerPins(dir, other);   // (records only)
    }

    /** Pins whose kinds changed since the last connect (a Hub's with its slots, a Temperature Probe's back pin): the
     *  player changed them, so what they touch now is recorded. */
    private void scopePins() {
        for (int i = 0; i < SLOTS; i++) {   // (face slots too: an old face-slot Hub's edges change with its slots)
            var e = sideElementList[i];
            int sig = 0;
            if (e != null) for (LRDU l : LRDU.values()) sig = sig * 31 + e.getConnectionMask(l);
            if (pinSig[i] != Integer.MIN_VALUE && pinSig[i] != sig) pending.slots.add(i);
            pinSig[i] = sig;
        }
    }

    /** Each off-centre slot's pin kinds at the last connect (MIN_VALUE: not seen yet). */
    private final int[] pinSig = filled(SLOTS, Integer.MIN_VALUE);

    private static int[] filled(int n, int v) {
        int[] a = new int[n];
        java.util.Arrays.fill(a, v);
        return a;
    }

    /**
     * The joints the connect added (CableLinks.fresh): those touching what an edit just made (pending, here or in the
     * neighbour the joint points at) are the editor's from now on; the rest a rule found by itself, contact no edit
     * asked for: kept for the rules' links but marked theirs (CablePart.ruleOnly), and reported.
     */
    private void settle(boolean frozen) {
        if (CableLinks.fresh == null || CableLinks.fresh.isEmpty()) return;
        Adoption adoption = frozen && adopting ? new Adoption(CableLinks.fresh.keySet()) : null;
        for (var e : new ArrayList<>(CableLinks.fresh.entrySet())) {
            int[] j = e.getKey();
            CablePart c = e.getValue();
            CableLinks.fresh.remove(j);
            VoxelNode h = holderOf(c);
            if (h == null) continue;
            if (h.inScope(c, j)) {
                j[0] &= ~CableLinks.IMPLIED;
                c.ruleOnly.remove(j);
                VoxelNode t = CableLinks.kind(j) == CableLinks.CONT ? h.targetBlock(j) : null;
                CableLinks.flagJoin(c, j, t != null && t.partById(j[5]) instanceof CablePart o ? o : null);   // (two runs laid apart)
                continue;
            }
            if (adoption != null && adoption.keeps(h, c, j)) continue;   // (completes an adopted save's joints, no new link)
            if (frozen) {   // (contact no edit wrote: no joint, no link; reported, but not the adoption's leftovers)
                c.joints.remove(j);
                CableLinks.pass.remove(j);
                if (adoption == null) Unwritten.add(h, c, j, false);
                else Unwritten.adoptionLeftover(h, c, j);
                continue;
            }
            c.ruleOnly.add(j);
            Unwritten.add(h, c, j, true);
        }
    }

    /** This connect adopts a block saved by the rules (lk without lf): see connectFromJoints. */
    private boolean adopting;

    /**
     * Links freeze, adopting a save written by the rules: its joints are what the old rules recorded, one touching pair per
     * conductor pair, so trimming the piece that held a pair would lose a link the rules would keep. The first frozen
     * connect keeps the rules' further joints that change no link: in the block or touching across a face between
     * pieces already joined (the same conductor, or conductors an existing joint pairs), and terminals already joined to
     * the same conductor through another piece. Not a CONT across a face (each is a link of its own) nor a terminal whose
     * kinds don't match now (it would link later without an edit; a kind changed by a player is an edit).
     */
    private final class Adoption {
        final java.util.Set<int[]> fresh = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        final java.util.Map<VoxelNode, java.util.Map<CablePart, Integer>> groups = new java.util.IdentityHashMap<>();

        Adoption(java.util.Set<int[]> fresh) {
            this.fresh.addAll(fresh);
        }

        /** n's pieces grouped as the stored joints make conductors (CableNet.groups, without the fresh joints). */
        java.util.Map<CablePart, Integer> group(VoxelNode n) {
            return groups.computeIfAbsent(n, x -> {
                List<CablePart> cs = new ArrayList<>();
                for (VoxelPart p : x.parts) if (p instanceof CablePart c) cs.add(c);
                int[] root = CableNet.groups(x, cs, j -> !fresh.contains(j), null);
                java.util.Map<CablePart, Integer> m = new java.util.IdentityHashMap<>();
                for (int i = 0; i < cs.size(); i++) m.put(cs.get(i), root[i]);
                return m;
            });
        }

        /** Does fresh joint j of piece c (block h) change no link? */
        boolean keeps(VoxelNode h, CablePart c, int[] j) {
            int kind = CableLinks.kind(j);
            Integer gc = group(h).get(c);
            if (gc == null) return false;
            if (kind == CableLinks.CONT || kind == CableLinks.SPLICE || kind == CableLinks.TOUCH) {
                VoxelNode t = h.targetBlock(j);
                if (t == null || !(t.partById(j[5]) instanceof CablePart q)) return false;
                Integer gq = group(t).get(q);
                if (gq == null) return false;
                if (t == h && gq.equals(gc)) return true;
                if (t == h && CableNet.joinsInto(c, q)) return false;   // (it would merge two conductors)
                if (t != h && kind == CableLinks.CONT) return false;   // (each CONT across a face is a link of its own: a parallel one)
                return joined(h, gc, t, gq);
            }
            CableNet.Conductor k = h.cables.of.get(c);
            // (a terminal whose kinds don't match now would link later without an edit: not kept. One that matches, only
            // as a second piece of a conductor already joined to that same terminal)
            if (k == null || !h.terminalMatches(k, j)) return false;
            for (var e : group(h).entrySet())
                if (e.getValue().equals(gc))
                    for (int[] o : e.getKey().joints)
                        if (!fresh.contains(o) && CableLinks.kind(o) == kind && java.util.Arrays.equals(java.util.Arrays.copyOfRange(o, 2, o.length),
                            java.util.Arrays.copyOfRange(j, 2, j.length))) return true;
            return false;
        }

        /** Does an existing joint join a piece of group ga in a to a piece of group gb in b? */
        boolean joined(VoxelNode a, int ga, VoxelNode b, int gb) {
            for (var e : group(a).entrySet()) {
                if (e.getValue() != ga) continue;
                for (int[] o : e.getKey().joints) {
                    int kind = CableLinks.kind(o);
                    if (fresh.contains(o) || (kind != CableLinks.CONT && kind != CableLinks.SPLICE && kind != CableLinks.TOUCH)) continue;
                    if (a.targetBlock(o) != b || !(b.partById(o[5]) instanceof CablePart q)) continue;
                    Integer g = group(b).get(q);
                    if (g != null && g == gb) return true;
                }
            }
            // (and from b's side: CONT and TOUCH are on both pieces, a SPLICE only on its branch)
            for (var e : group(b).entrySet()) {
                if (e.getValue() != gb) continue;
                for (int[] o : e.getKey().joints) {
                    int kind = CableLinks.kind(o);
                    if (fresh.contains(o) || kind != CableLinks.SPLICE) continue;
                    if (b.targetBlock(o) != a || !(a.partById(o[5]) instanceof CablePart q)) continue;
                    Integer g = group(a).get(q);
                    if (g != null && g == ga) return true;
                }
            }
            return false;
        }
    }

    /** The block (this or a face neighbour) holding piece c, or null. */
    private VoxelNode holderOf(CablePart c) {
        for (VoxelPart p : parts) if (p == c) return this;
        for (Direction d : Direction.values())
            if (getNeighbor(d) instanceof VoxelNode v) for (VoxelPart p : v.parts) if (p == c) return v;
        return null;
    }

    /** Does joint j of piece c (in this block) touch what an edit just made: c, or what j points at? */
    boolean inScope(CablePart c, int[] j) {
        if (apart(c, j)) return false;
        if (pending.all) return true;
        return scopedByEdit(c, j) && midRouteOk(c, j);
    }

    /**
     * Is joint j of piece c between two pieces of one route that aren't neighbours along it: the route passing beside, over
     * or up to its own earlier part, which joins nothing (a loop would be shorted at the touch)? Known while the route is
     * laid (CablePart.Lay), and from then on in what an edit left waiting (keepApart).
     */
    private boolean apart(CablePart c, int[] j) {
        int kind = CableLinks.kind(j);
        if (kind != CableLinks.CONT && kind != CableLinks.SPLICE && kind != CableLinks.TOUCH) return false;
        VoxelNode t = targetBlock(j);
        if (t == null || !(t.partById(j[5]) instanceof CablePart o)) return false;
        if (c.lay != null && c.lay == o.lay) return !c.lay.next(c, o);
        return pending.apart(c.id, j[2], j[3], j[4], o.id) || t.pending.apart(o.id, -j[2], -j[3], -j[4], c.id);
    }

    /**
     * A route was laid: where the record of a piece waits (its block, or one beside, out of the simulation), what of its own
     * route it must not be joined to when it is recorded waits with it (saved, "ld").
     */
    static void keepApart(net.minecraft.world.level.Level level, List<net.minecraft.core.BlockPos> at, List<CablePart> pieces, CablePart.Lay lay) {
        java.util.Map<net.minecraft.core.BlockPos, List<CablePart>> in = new java.util.HashMap<>();
        for (int i = 0; i < pieces.size(); i++) in.computeIfAbsent(at.get(i), b -> new ArrayList<>()).add(pieces.get(i));
        for (var e : in.entrySet()) {
            if (!(level.getBlockEntity(e.getKey()) instanceof VoxelNodeEntity ve) || !(ve.getNode() instanceof VoxelNode n)) continue;
            List<Pending> waiting = new ArrayList<>(n.deferred.values());
            if (n.pendingAtBoot != null) waiting.add(n.pendingAtBoot);
            if (!n.isAdded()) waiting.add(n.pending);
            if (waiting.isEmpty()) continue;
            for (int f = -1; f < 6; f++) {
                int[] d = f < 0 ? new int[3] : CableRouter.DV[f];
                for (CablePart o : in.getOrDefault(e.getKey().offset(d[0], d[1], d[2]), List.of()))
                    for (CablePart c : e.getValue())
                        if (!lay.next(c, o))
                            for (Pending p : waiting)
                                if (p.all || p.pieces.contains(c.id)) p.apart.computeIfAbsent(c.id, i -> new ArrayList<>()).add(new int[]{d[0], d[1], d[2], o.id});
            }
        }
    }

    /** Within this many voxels (each axis) of a laid route's own end, what it touches is recorded (its join, its
     *  terminal: the route's End there; as the router's join reach, JoinRun.REACH). */
    static final int ROUTE_END_REACH = 6;

    /**
     * May a laid route's record pass write joint j (piece c's): between pieces of the lay (neighbours: apart), at one of the route's own ends
     * (its start or finish: a join, a device, a pin, a fitting, a machine), or touching something within
     * ROUTE_END_REACH of one; not what its body merely touches on the way (Baughn 2026-12-02: with no clearance a route
     * lies beside and over cables, pins and fittings, and that must not link them). An old cable joins a routed lay (one
     * that knows its join points, CablePart.Lay) only at one of them (JOIN_REACH), at its ends too, and only the cable
     * joined there (joinedBy). Joints of pieces no
     * lay is laying (devices, fittings placed; a cut) are as the rules give them.
     */
    private boolean midRouteOk(CablePart c, int[] j) {
        int kind = CableLinks.kind(j);
        VoxelNode t = kind == CableLinks.CONT || kind == CableLinks.SPLICE || kind == CableLinks.TOUCH ? targetBlock(j) : null;
        CablePart tc = t != null && t.partById(j[5]) instanceof CablePart x ? x : null;
        boolean cr = c.lay != null, tr = tc != null && tc.lay != null;
        if (!cr && !tr) return true;
        if (cr && tr && c.lay == tc.lay) return true;
        double[] at = contactPoint(c, j, t, tc);
        // (an old cable joins a routed lay only at the lay's join point, even at its ends: a route that climbs over a cable
        // beside its pin rests on it, lashtear 2026-12-10; one joined to a cable doesn't take the one beside it)
        if (tc != null && cr != tr && (cr ? c.lay : tc.lay).joins() != null) {
            // (a knuckle's joint makes its contact at its point: a route that goes over an edge right at its join)
            if (at == null && c.isKnuckle() && c.points.length >= 3) at = new double[]{c.points[0], c.points[1], c.points[2]};
            return at != null && atJoin(cr ? c.lay : tc.lay, at) && (cr ? t.joinedBy(tc, c.lay) : joinedBy(c, tc.lay));
        }
        if (cr && j[1] >= 0 && j[1] < 8 && (c.layEnds >> j[1] & 1) != 0) return true;
        if (tr && kind == CableLinks.CONT && j.length >= 7 && j[6] >= 0 && j[6] < 2 && (tc.layEnds >> j[6] & 1) != 0) return true;
        if (at == null) return false;
        if (cr && nearLayEnd(c, at, 0, 0, 0)) return true;
        int[] o = CableLinks.offset(j);
        return tr && o != null && nearLayEnd(tc, at, o[0], o[1], o[2]);
    }

    /** How near (voxels, each axis) a lay's join point a contact with an old cable must be to join it: a thin cable's
     *  thickness (a route joined to one cable took the one beside it, lashtear's report 2026-12-10). A cable 2 voxels
     *  beside the one joined is within it: joinedBy tells them apart. */
    static final int JOIN_REACH = 2;

    /** Is one of the lay's join points on the line of old piece o of this block (joinedBy)? */
    private boolean joinedBy(CablePart o, CablePart.Lay lay) {
        net.minecraft.core.BlockPos b = coordonate.pos();
        for (long[] q : lay.joins())
            if (joinedBy(o, new int[]{(int) (q[0] - b.getX() * 16L), (int) (q[1] - b.getY() * 16L), (int) (q[2] - b.getZ() * 16L)})) return true;
        return false;
    }

    /** Is the point (this block's voxels) within JOIN_REACH of one of the lay's join points? */
    private boolean atJoin(CablePart.Lay lay, double[] at) {
        net.minecraft.core.BlockPos b = coordonate.pos();
        for (long[] q : lay.joins())
            if (Math.abs(q[0] - (b.getX() * 16L + at[0])) <= JOIN_REACH && Math.abs(q[1] - (b.getY() * 16L + at[1])) <= JOIN_REACH
                && Math.abs(q[2] - (b.getZ() * 16L + at[2])) <= JOIN_REACH) return true;
        return false;
    }

    /** Is the point (this block's voxels) within ROUTE_END_REACH of one of piece c's route ends, c in the block at offset? */
    private static boolean nearLayEnd(CablePart c, double[] at, int dx, int dy, int dz) {
        int[][] e = c.isKnuckle() ? new int[0][] : c.ends();
        for (int k = 0; k < e.length; k++) {
            if ((c.layEnds >> k & 1) == 0) continue;
            if (Math.abs(e[k][0] + 16 * dx - at[0]) <= ROUTE_END_REACH && Math.abs(e[k][1] + 16 * dy - at[1]) <= ROUTE_END_REACH
                && Math.abs(e[k][2] + 16 * dz - at[2]) <= ROUTE_END_REACH) return true;
        }
        return false;
    }

    /** Where joint j of piece c makes its contact, in this block's voxels (t, tc: its target block and piece for a cable
     *  joint), or null if unknown. */
    private double[] contactPoint(CablePart c, int[] j, VoxelNode t, CablePart tc) {
        int kind = CableLinks.kind(j);
        if ((kind == CableLinks.CONT || kind == CableLinks.SPLICE) && j[1] >= 0 && j[1] < 2 && !c.isKnuckle()) {
            int[] e = c.ends()[j[1]];
            return new double[]{e[0], e[1], e[2]};
        }
        if (kind == CableLinks.TOUCH && tc != null) {
            int[] o = CableLinks.offset(j);
            for (int[] a : c.boxes())
                for (int[] b : tc.boxes()) {
                    int[] bb = {b[0] + 16 * o[0], b[1] + 16 * o[1], b[2] + 16 * o[2], b[3] + 16 * o[0], b[4] + 16 * o[1], b[5] + 16 * o[2]};
                    double[] mid = new double[3];
                    boolean meet = true;
                    for (int k = 0; k < 3 && meet; k++) {
                        int lo = Math.max(a[k], bb[k]), hi = Math.min(a[k + 3], bb[k + 3]);
                        meet = lo <= hi;
                        mid[k] = (lo + hi) / 2.0;
                    }
                    if (meet) return mid;
                }
            return null;
        }
        if (kind == CableLinks.TERM_FITTING) {   // (its pin's contact, where a cable takes it; else its point)
            int[] o = j.length >= 8 ? new int[]{j[5], j[6], j[7]} : new int[3];
            VoxelNode n = at(o[0], o[1], o[2]);
            if (n != null)
                for (VoxelPart p : n.parts)
                    if (p instanceof SignalFitting f && f.x() == j[2] && f.y() == j[3] && f.z() == j[4] && f.pin() != null) {
                        int[] k = f.pin()[2];
                        return new double[]{(k[0] + k[3]) / 2.0 + 16 * o[0], (k[1] + k[4]) / 2.0 + 16 * o[1], (k[2] + k[5]) / 2.0 + 16 * o[2]};
                    }
            return new double[]{j[2] + 16 * o[0], j[3] + 16 * o[1], j[4] + 16 * o[2]};
        }
        if (kind == CableLinks.TERM_ELEMENT && j.length >= 7) {
            VoxelNode n = at(j[2], j[3], j[4]);
            if (n == null || j[5] < 0 || j[5] >= SLOTS || n.sideElementList[j[5]] == null) return null;
            if (j[5] >= 6) {
                for (Pin p : pins(n.sideElementList[j[5]]))
                    if (p.lrdu().toInt() == j[6])
                        return new double[]{(p.contact()[0] + p.contact()[3]) / 2.0 + 16 * j[2], (p.contact()[1] + p.contact()[4]) / 2.0 + 16 * j[3],
                            (p.contact()[2] + p.contact()[5]) / 2.0 + 16 * j[4]};
                return null;
            }
            for (End e : n.ends())
                if (e.elSide() == j[5] && e.lrdu() != null && e.lrdu().toInt() == j[6] && (j.length < 8 || e.pin() == j[7]))
                    return new double[]{e.x() + 16 * j[2], e.y() + 16 * j[3], e.z() + 16 * j[4]};
            return null;
        }
        return null;
    }

    /** Is joint j of piece c about what an edit made (the rules' scope: pending)? */
    private boolean scopedByEdit(CablePart c, int[] j) {
        int kind = CableLinks.kind(j);
        // (between two cable pieces: one of them itself, not its conductor. Two old pieces that touch unjoined stay so
        // when a cable is laid onto one: a route beside its own earlier part, a cable resting on another)
        boolean cable = kind == CableLinks.CONT || kind == CableLinks.SPLICE || kind == CableLinks.TOUCH;
        if ((cable ? pending.pieces.contains(c.id) : touchedConductor(c)) || pending.held(c.id, j)) return true;
        if (kind == CableLinks.TERM_NEIGHBOUR) return (pending.dirs & 1 << j[2]) != 0;
        VoxelNode t = targetBlock(j);
        if (t == null) return false;
        if (t.pending.all) return true;
        return switch (kind) {
            case CableLinks.CONT, CableLinks.SPLICE, CableLinks.TOUCH -> t.pending.pieces.contains(j[5]) || t.pending.held(j[5], CableLinks.reversed(j, c.id));
            case CableLinks.TERM_ELEMENT -> t.pending.slots.contains(j[5]);
            case CableLinks.TERM_FITTING -> t.pending.points.contains(Pending.point(j[2], j[3], j[4]));
            default -> false;
        };
    }

    /** Is piece c, or a piece of its conductor, new (pending)? An edit to a cable re-reads the pins and fittings all
     *  of it touches (a short piece takes a pin once the next piece of its run makes it a conductor). */
    private boolean touchedConductor(CablePart c) {
        if (pending.pieces.contains(c.id)) return true;
        if (pending.pieces.isEmpty()) return false;
        CableNet.Conductor k = cables.of.get(c);
        if (k != null) for (CablePart q : k.parts) if (pending.pieces.contains(q.id)) return true;
        return false;
    }

    /**
     * After a connect under the rules: the implied joints its rules didn't give any more go (as the old clear before
     * the connect did; kept: toward a block out of the simulation, on or toward a burnt piece), on its pieces and on its voxel
     * neighbours' pointing into it. Done after, so a joint the rules give again keeps its identity (and its mark).
     */
    private void pruneUnconfirmed() {
        dropTermsTowardVoxels();
        for (VoxelPart p : parts) {
            if (!(p instanceof CablePart c) || c.burnt != null) continue;
            c.joints.removeIf(j -> CableLinks.implied(j) && !CableLinks.confirmed(j) && !CableLinks.towardAbsent(this, j) && !CableLinks.toBurnt(this, j)
                && Unwritten.dropped(this, c, j));
        }
        for (Direction d : Direction.values()) {
            mods.eln.node.NodeBase other = getNeighbor(d);
            if (!(other instanceof VoxelNode v) || !other.isAdded()) continue;
            var st = d.toEnumFacing();
            int dx = -st.getStepX(), dy = -st.getStepY(), dz = -st.getStepZ();
            int back = d.getInverse().getInt();
            for (VoxelPart p : v.parts) {
                if (!(p instanceof CablePart c) || c.burnt != null) continue;
                c.joints.removeIf(j -> {
                    if (!CableLinks.implied(j) || CableLinks.confirmed(j) || CableLinks.kind(j) == CableLinks.TERM_NEIGHBOUR) return false;
                    if (CableLinks.toBurnt(v, j)) return false;
                    int[] o = CableLinks.offset(j);
                    return o != null && o[0] == dx && o[1] == dy && o[2] == dz && Unwritten.dropped(v, c, j);
                });
            }
        }
    }

    /** The confirmed joints of this block's working pieces (routing phase 3b), with each piece's conductor. */
    private void forConfirmed(java.util.function.BiConsumer<CableNet.Conductor, int[]> out) {
        for (CableNet.Conductor k : cables.live())
            for (CablePart c : k.parts)
                for (int[] j : c.joints) if (CableLinks.confirmed(j)) out.accept(k, j);
    }

    /**
     * Devices hosted in this block and its cables, from TERM_ELEMENT joints (routing phase 3b): a face element's end
     * (as connectElementsToCables: the element's flag, a bus link, an electrical link and with it a thermal one, where
     * both have loads), an off-centre device's pin on a cable (as connectPins: one link per pin and conductor).
     */
    private void elementsFromJoints() {
        elementLinksE.clear();
        elementLinksT.clear();
        java.util.Set<List<Object>> pinDone = new java.util.HashSet<>();
        forConfirmed((k, j) -> {
            if (CableLinks.kind(j) != CableLinks.TERM_ELEMENT || j[2] != 0 || j[3] != 0 || j[4] != 0) return;
            int slot = j[5];
            LRDU l = LRDU.fromInt(j[6]);
            if (slot < 0 || slot >= SLOTS || sideElementList[slot] == null) return;
            Object[] t = terminal(j);
            if (t == null || !terminalMatches(k, j)) return;
            if (slot >= 6) {
                if (!pinDone.add(List.of(slot, l, k))) return;
                sideElementList[slot].slotMask.set(l, true);
                link((ElectricalLoad) t[0], k.load, (ThermalLoad) t[1], k.thermal);
                mods.eln.bus.BusNet.link((mods.eln.bus.BusPort) t[2], k.port);
                return;
            }
            lrduElementMask.set(Direction.fromInt(slot), l, true);
            mods.eln.bus.BusNet.link((mods.eln.bus.BusPort) t[2], k.port);
            if (t[0] == null || k.load == null) return;
            var e = new mods.eln.sim.ElectricalConnection((ElectricalLoad) t[0], k.load);
            Eln.simulator.addElectricalComponent(e);
            elementLinksE.add(e);
            if (t[1] != null && k.thermal != null) {
                var th = new mods.eln.sim.ThermalConnection((ThermalLoad) t[1], k.thermal);
                Eln.simulator.addThermalConnection(th);
                elementLinksT.add(th);
            }
        });
    }

    /** Valves' and pipe sensors' signals in the simulation, linked to the signal cables their TERM_FITTING joints name
     *  (connectFittings records them; the same conductors, fittingCable(k)); a bus pin's port to the bus cables'. */
    private void fittingsFromJoints() {
        for (VoxelPart p : parts) {
            if (p instanceof ValvePart v && v.signal != null) Eln.simulator.addElectricalLoad(v.signal);
            if (p instanceof PipeSensorPart sp && sp.out != null) {
                Eln.simulator.addElectricalLoad(sp.out);
                Eln.simulator.addElectricalComponent(sp.outProcess);
            }
        }
        java.util.Set<List<Object>> done = new java.util.HashSet<>();
        forConfirmed((k, j) -> {
            if (CableLinks.kind(j) != CableLinks.TERM_FITTING || j.length >= 8) return;   // (across a face: acrossFromJoints)
            Object[] t = terminal(j);
            if (!fittingTakes(t, k) || !done.add(List.of(t[0] != null ? t[0] : t[2], k))) return;
            linkFitting(t, k, null, null);
        });
    }

    /**
     * Links across the face toward the voxel block v, from the joints this connect confirmed (routing phase 3b): ends
     * meeting ends (CONT: one link per joint; bus conductors a bus link), a cable end on a device's edge in either block
     * (TERM_ELEMENT, whichever side holds it), a pin on a cable across the face, and bodies touching (TOUCH: one per
     * conductor pair). As connectVoxel, connectTouching and pinToCables made them.
     */
    private void acrossFromJoints(Direction dir, VoxelNode v) {
        var st = dir.toEnumFacing();
        int dx = st.getStepX(), dy = st.getStepY(), dz = st.getStepZ();
        java.util.Set<List<Object>> touchDone = new java.util.HashSet<>(), pinDone = new java.util.HashSet<>();
        // (pairs joined end to end: a touch between them adds nothing, as connectTouching skips them)
        forConfirmed((k, j) -> {
            if (CableLinks.kind(j) != CableLinks.CONT || j[2] != dx || j[3] != dy || j[4] != dz) return;
            if (v.partById(j[5]) instanceof CablePart tc && v.conductorOf(tc) != null) touchDone.add(List.of(k, v.conductorOf(tc)));
        });
        // my pieces' joints toward v
        forConfirmed((k, j) -> {
            int kind = CableLinks.kind(j);
            if (kind != CableLinks.CONT && kind != CableLinks.TERM_ELEMENT && kind != CableLinks.TOUCH) return;
            if (j[2] != dx || j[3] != dy || j[4] != dz) return;
            if (kind == CableLinks.TERM_ELEMENT) {
                elementAcross(dir, v, this, k, j, pinDone);
                return;
            }
            if (!(v.partById(j[5]) instanceof CablePart tc) || tc.burnt != null) return;
            CableNet.Conductor kt = v.conductorOf(tc);
            if (kt == null || !kt.valid() || kt.isBurntNow() || !compareConnectionMask(k.mask(), kt.mask())) return;
            if (kind == CableLinks.TOUCH && !touchDone.add(List.of(k, kt))) return;
            cableAcross(dir, v, k, kt, kind == CableLinks.CONT);
        });
        // v's pieces' joints toward a device here
        v.forConfirmed((k, j) -> {
            if (CableLinks.kind(j) != CableLinks.TERM_ELEMENT || j[2] != -dx || j[3] != -dy || j[4] != -dz) return;
            elementAcross(dir.getInverse(), this, v, k, j, pinDone);
        });
        // fittings' pins across the face: my pieces' joints toward one in v, v's toward one here (as connectFittingsAcross)
        java.util.Set<List<Object>> fitDone = new java.util.HashSet<>();
        forConfirmed((k, j) -> {
            if (CableLinks.kind(j) != CableLinks.TERM_FITTING || j.length < 8 || j[5] != dx || j[6] != dy || j[7] != dz) return;
            Object[] t = terminal(j);
            if (fittingTakes(t, k) && fitDone.add(List.of(t[0] != null ? t[0] : t[2], k))) linkFitting(t, k, dir, v);
        });
        v.forConfirmed((k, j) -> {
            if (CableLinks.kind(j) != CableLinks.TERM_FITTING || j.length < 8 || j[5] != -dx || j[6] != -dy || j[7] != -dz) return;
            Object[] t = v.terminal(j);
            if (fittingTakes(t, k) && fitDone.add(List.of(t[0] != null ? t[0] : t[2], k))) linkFitting(t, k, dir, v);
        });
    }

    /** A cable link across the face (conductor k here, kt in v): a bus link, or a NodeConnection with what both have. */
    private void cableAcross(Direction dir, VoxelNode v, CableNet.Conductor k, CableNet.Conductor kt, boolean always) {
        if (k.port != null && kt.port != null) {
            mods.eln.bus.BusNet.link(k.port, kt.port);
            v.setNeedPublish(true);
            return;
        }
        mods.eln.sim.ElectricalConnection e = null;
        mods.eln.sim.ThermalConnection t = null;
        if (k.load != null && kt.load != null) {
            e = new mods.eln.sim.ElectricalConnection(k.load, kt.load);
            Eln.simulator.addElectricalComponent(e);
        }
        if (k.thermal != null && kt.thermal != null) {
            t = new mods.eln.sim.ThermalConnection(k.thermal, kt.thermal);
            Eln.simulator.addThermalConnection(t);
        }
        if (e == null && t == null && !always) return;   // (touching bodies with nothing in common: as connectTouching)
        var c = new mods.eln.node.NodeConnection(this, dir, LRDU.Up, v, dir.getInverse(), LRDU.Up, e, t);
        nodeConnectionList.add(c);
        v.nodeConnectionList.add(c);
        v.setNeedPublish(true);
    }

    /**
     * A TERM_ELEMENT joint across a face: cable conductor k in block `cable` (which holds joint j), the device in block
     * `dev` (toward dir from `cable`). The link is kept by both nodes, made from this node's connect.
     */
    private void elementAcross(Direction dir, VoxelNode dev, VoxelNode cable, CableNet.Conductor k, int[] j, java.util.Set<List<Object>> pinDone) {
        int slot = j[5];
        LRDU l = LRDU.fromInt(j[6]);
        if (slot < 0 || slot >= SLOTS || dev.sideElementList[slot] == null) return;
        Object[] t = cable.terminal(j);
        if (t == null || !cable.terminalMatches(k, j)) return;
        VoxelNode other = cable == this ? dev : cable;
        Direction toOther = cable == this ? dir : dir.getInverse();
        if (slot >= 6) {   // (a pin on a cable across the face: as pinToCables)
            if (!pinDone.add(List.of(dev, slot, l, k))) return;
            dev.sideElementList[slot].slotMask.set(l, true);
            if (t[2] != null && k.port != null) mods.eln.bus.BusNet.link((mods.eln.bus.BusPort) t[2], k.port);
            else across(toOther, other, (ElectricalLoad) t[0], k.load, (ThermalLoad) t[1], k.thermal);
            return;
        }
        dev.lrduElementMask.set(Direction.fromInt(slot), l, true);
        if (t[2] != null && k.port != null) {   // (bus links stay out of NodeConnections: fault networks)
            mods.eln.bus.BusNet.link((mods.eln.bus.BusPort) t[2], k.port);
            other.setNeedPublish(true);
            return;
        }
        mods.eln.sim.ElectricalConnection e = null;
        mods.eln.sim.ThermalConnection th = null;
        if (t[0] != null && k.load != null) {
            e = new mods.eln.sim.ElectricalConnection((ElectricalLoad) t[0], k.load);
            Eln.simulator.addElectricalComponent(e);
        }
        if (t[1] != null && k.thermal != null) {
            th = new mods.eln.sim.ThermalConnection((ThermalLoad) t[1], k.thermal);
            Eln.simulator.addThermalConnection(th);
        }
        var c = new mods.eln.node.NodeConnection(this, toOther, LRDU.Up, other, toOther.getInverse(), LRDU.Up, e, th);
        nodeConnectionList.add(c);
        other.nodeConnectionList.add(c);
        other.setNeedPublish(true);
    }

    /** Joints written by an editor that no rule gives now: not linked (an editor's mistake must not add a link); logged. */
    private void reportUnconfirmed() {
        for (VoxelPart p : parts)
            if (p instanceof CablePart c && c.burnt == null)
                for (int[] j : c.joints)
                    if (!CableLinks.implied(j) && !CableLinks.confirmed(j) && !towardAbsentBlock(j)) Unwritten.unconfirmed(this, c, j);
    }

    /** Is the joint toward a block that isn't in the simulation now (its links wait for that block)? */
    private boolean towardAbsentBlock(int[] j) {
        int[] o = CableLinks.offset(j);
        if (o == null || (o[0] == 0 && o[1] == 0 && o[2] == 0)) return false;
        VoxelNode v = at(o[0], o[1], o[2]);
        return v == null || !v.isAdded();
    }

    /** Links to a non-voxel neighbour toward dir: EA's edge rule, a bus peer's port, face pins. */
    private void connectLegacy(Direction dir, mods.eln.node.NodeBase other) {
        // (legacy() gives no cable on an edge with several pins: connectPeerPins links those)
        for (LRDU lrdu : LRDU.values()) tryConnectTwoNode(this, dir, lrdu, other, dir.getInverse(), lrdu.inverseIfLR());
        // a bus port on the face toward a bus cable here (a machine at another mod's block): a bus link
        if (peerPort(other, dir) instanceof mods.eln.bus.BusPort bp)
            for (LRDU lrdu : LRDU.values()) {
                mods.eln.bus.BusPort mine = busPortAt(dir, lrdu);
                mods.eln.bus.BusNet.link(bp, mine);
                if (mine != null) recordNeighbour(dir, lrdu, CableLinks.TERM_BUS);
            }
        connectPeerPins(dir, other);
    }

    private boolean hasFluid() {
        for (VoxelPart p : parts) if (!(p instanceof CablePart)) return true;
        return false;
    }

    /**
     * A connection point of this block (block-local voxels): a cable port, or an edge of a six-node element hosted here
     * (the midpoint of an edge of its face). out: the face it opens on (3D value); elSide/lrdu: the element's (or -1),
     * pin its terminal's place along the edge (0: the middle); part/pend: the cable piece and its end (CableLinks).
     */
    record End(int x, int y, int z, int out, int mask, ElectricalLoad load, ThermalLoad thermal, int elSide, LRDU lrdu,
               mods.eln.bus.BusPort bus, int pin, CablePart part, int pend) {
        boolean at(int[] p) {
            return x == p[0] && y == p[1] && z == p[2];
        }
    }

    List<End> ends() {
        return ends(false);
    }

    /** ends(), with burnt cables' ends too if burntToo: a record pass joins what is laid to one, as inside the block
     *  (CableNet.build), so that it is linked once the cable is repaired; links leave burnt cables out. */
    private List<End> ends(boolean burntToo) {
        List<End> out = new ArrayList<>();
        for (CableNet.Conductor k : burntToo ? cables.valid() : cables.live())
            for (CablePart c : k.parts)
                for (CablePart.Port p : c.cablePorts())
                    out.add(new End(p.x(), p.y(), p.z(), p.face(), k.mask(), k.load, k.thermal, -1, null, k.port, 0, c, CableLinks.endOf(c, p)));
        for (int f = 0; f < 6; f++) {
            var e = sideElementList[f];
            if (e == null) continue;
            Direction fs = Direction.fromInt(f);
            int af = fs.toEnumFacing().get3DDataValue();
            var edgePins = e.edgePins();
            for (LRDU l : LRDU.values()) {
                int dv = fs.applyLRDU(l).toEnumFacing().get3DDataValue();
                int[] c = {8, 8, 8};
                c[CablePart.normalAxis(af)] = CablePart.plane(af);
                c[CablePart.normalAxis(dv)] = dv % 2 == 0 ? 0 : 16;
                boolean burnt = e.isBurnt();
                boolean pinned = false;
                // several terminals on this edge: each its own point along it (SixNodeElement.edgePins)
                for (var p : edgePins) {
                    if (p.lrdu() != l) continue;
                    pinned = true;
                    int along = fs.applyLRDU(l.left()).toEnumFacing().get3DDataValue();
                    int[] q = c.clone();
                    q[CablePart.normalAxis(along)] = 8 + (along % 2 == 0 ? -p.offset() : p.offset());
                    out.add(new End(q[0], q[1], q[2], dv, p.mask(), burnt ? null : p.load(), null, f, l,
                        p.mask() == maskRs485 ? e.busPort(l) : null, p.offset(), null, -1));
                }
                if (!pinned)
                    out.add(new End(c[0], c[1], c[2], dv, e.getConnectionMask(l), burnt ? null : e.getElectricalLoad(l), burnt ? null : e.getThermalLoad(l), f, l,
                        e.busPort(l), 0, null, -1));
            }
        }
        return out;
    }

    /** Every bus port in this block: its bus conductors', its fittings' bus pins' and its devices' (a disconnect detaches them all). */
    public List<mods.eln.bus.BusPort> busPorts() {
        List<mods.eln.bus.BusPort> out = cables.busPorts();
        for (VoxelPart p : parts) {
            var port = fittingBus(p);
            if (port != null) out.add(port);
        }
        for (var e : sideElementList)
            if (e != null) for (LRDU l : LRDU.values()) {
                var p = e.busPort(l);
                if (p != null && !out.contains(p)) out.add(p);
            }
        return out;
    }

    /** Links between hosted elements and cables in this block (made in connectJob). */
    private final List<mods.eln.sim.ElectricalConnection> elementLinksE = new ArrayList<>();
    private final List<mods.eln.sim.ThermalConnection> elementLinksT = new ArrayList<>();

    /**
     * A pin of a device placed off centre (a slot past the faces): its tip on the face plane (block voxels), the box of
     * voxels just outside it that a touching cable takes (1 deep, 2 wide, 1 high), the direction it points (3D value),
     * and the element's mask and loads toward that edge.
     */
    record Pin(int slot, LRDU lrdu, int[] tip, int[] box, int[] contact, int out, int mask, ElectricalLoad load, ThermalLoad thermal,
               mods.eln.bus.BusPort bus) {}

    /** The pins of the element in a slot past the faces (one per edge with a connection). */
    static List<Pin> pins(mods.eln.node.six.SixNodeElement e) {
        List<Pin> out = new ArrayList<>();
        for (LRDU l : LRDU.values()) {
            int mask = e.getConnectionMask(l);
            if (mask == 0) continue;
            int[][] g = pinGeometry(e.sixNodeElementDescriptor, e.side, e.front, e.ox, e.oy, e.oz, l);
            int dv = e.side.applyLRDU(l).toEnumFacing().get3DDataValue();
            boolean burnt = e.isBurnt();
            out.add(new Pin(e.slot, l, g[0], g[1], g[2], dv, mask, burnt ? null : e.getElectricalLoad(l), burnt ? null : e.getThermalLoad(l),
                e.busPort(l)));
        }
        return out;
    }

    /** Test hook: every pin contact of the devices off centre here ({x0, y0, z0, x1, y1, z1}). */
    public List<int[]> pinContactsForTests() {
        List<int[]> out = new ArrayList<>();
        for (int i = 6; i < SLOTS; i++) if (sideElementList[i] != null) for (Pin p : pins(sideElementList[i])) out.add(p.contact().clone());
        return out;
    }

    public static boolean overlaps(int[] a, int[] b) {
        return a[0] < b[3] && b[0] < a[3] && a[1] < b[4] && b[1] < a[4] && a[2] < b[5] && b[2] < a[5];
    }

    /** Do two pins meet tip to tip, pointing at each other? */
    static boolean meet(Pin p, Pin q) {
        return java.util.Arrays.equals(p.tip, q.tip) && q.out == (p.out ^ 1);
    }

    private void link(ElectricalLoad a, ElectricalLoad b, ThermalLoad ta, ThermalLoad tb) {
        if (a != null && b != null) {
            var e = new mods.eln.sim.ElectricalConnection(a, b);
            Eln.simulator.addElectricalComponent(e);
            elementLinksE.add(e);
        }
        if (ta != null && tb != null) {
            var t = new mods.eln.sim.ThermalConnection(ta, tb);
            Eln.simulator.addThermalConnection(t);
            elementLinksT.add(t);
        }
    }

    /** Devices placed off centre: a pin touching a cable (the cable takes a voxel just past its tip) or another device's
     *  pin tip to tip is connected to it (Baughn: chips whose pins touch are connected). */
    private void connectPins() {
        List<Pin> all = new ArrayList<>();
        for (int i = 6; i < SLOTS; i++) if (sideElementList[i] != null) all.addAll(pins(sideElementList[i]));
        for (Pin p : all) {
            for (Taking t : nonCableOnly ? List.<Taking>of() : cableTaking(this, p.contact, 0, true))
                for (CablePart at : t.all()) CableLinks.add(at, CableLinks.implied(CableLinks.TERM_ELEMENT, -1, 0, 0, 0, p.slot, p.lrdu.toInt(), 0));
            for (Pin q : recordOnly ? List.<Pin>of() : all) {
                if (q.slot <= p.slot || !meet(p, q) || !compareConnectionMask(p.mask, q.mask)) continue;
                sideElementList[p.slot].slotMask.set(p.lrdu, true);
                sideElementList[q.slot].slotMask.set(q.lrdu, true);
                link(p.load, q.load, p.thermal, q.thermal);
                mods.eln.bus.BusNet.link(p.bus, q.bus);
            }
        }
    }

    /** A cable conductor taking a pin's contact, and its first piece that does (the piece a joint is recorded on). */
    record Taking(CableNet.Conductor k, CablePart at, List<CablePart> all) {
        Taking(CableNet.Conductor k, CablePart at) {
            this(k, at, List.of(at));
        }
    }

    /**
     * The live cable conductors of block b whose kind matches mask and whose boxes take the box contact (b's voxels), each
     * with its first piece that does and all that do (each records a joint: where a piece touches a pin is geometry, not
     * the conductor's order); mask 0: of any kind (a device's pin: the kinds decide the link, as its pins may change).
     * The one test a pin is joined to cables by, a device's pin in its block or across a face, and a fitting's pin
     * (Baughn: a pin touching a cable is connected to it; every cable it touches, Q4).
     */
    static List<Taking> cableTaking(VoxelNode b, int[] contact, int mask) {
        return cableTaking(b, contact, mask, false);
    }

    /** ... burnt ones too if burntToo (a record pass: ends(true)). */
    private static List<Taking> cableTaking(VoxelNode b, int[] contact, int mask, boolean burntToo) {
        List<Taking> out = new ArrayList<>();
        for (CableNet.Conductor k : burntToo ? b.cables.valid() : b.cables.live()) {
            if (mask != 0 && !compareConnectionMask(mask, k.mask())) continue;
            List<CablePart> all = new ArrayList<>();
            for (CablePart c : k.parts)
                for (int[] bx : c.boxes())
                    if (overlaps(bx, contact)) {
                        all.add(c);
                        break;
                    }
            if (!all.isEmpty()) out.add(new Taking(k, all.get(0), all));
        }
        return out;
    }

    /** Each off-centre device's pins as last published (slot * 4 + edge bits), to see them change. */
    private long publishedPins = -1;

    /**
     * Pins that come and go after placement (a Hub's with the cables in its slots, a Temperature Probe's back pin with
     * its slot): the clients get them (AdventurAgent: a Hub given cables showed no pins), and a pin that now lands on
     * something is reported in the log. Its links follow its kind in connectPins either way.
     */
    private void pinsChanged() {
        long sig = 0;
        for (int i = 6; i < SLOTS; i++) {
            var e = sideElementList[i];
            if (e == null) continue;
            int m = 0;
            for (LRDU l : LRDU.values()) if (e.getConnectionMask(l) != 0) m |= 1 << l.toInt();
            sig = sig * 31 + i * 16L + m;
        }
        if (sig == publishedPins) return;
        boolean first = publishedPins == -1;
        publishedPins = sig;
        setNeedPublish(true);
        if (first) return;
        for (int i = 6; i < SLOTS; i++) {
            var e = sideElementList[i];
            if (e == null) continue;
            String err = turnError(e, e.front);
            if (err != null) Eln.LOG.info("Electrical Age: {} at {} has pins in the way now: {}", e.sixNodeElementDescriptor.name, coordonate, err);
        }
    }

    /** How near a cable piece comes to the line from (x, y, z) down to the floor under it (squared voxels). */
    static double lineDistance(CablePart c, int x, int y, int z) {
        double bd = Double.MAX_VALUE;
        for (int[] b : c.boxes()) {
            // (a box takes voxels b[0]..b[3]-1: the cable laid to the fitting starts at its point, one beside it
            // ends there, and doesn't tie with it)
            double dx = Math.max(0, Math.max(b[0] - x, x - (b[3] - 1))), dz = Math.max(0, Math.max(b[2] - z, z - (b[5] - 1)));
            double dy = Math.max(0, b[1] - y);   // (the line runs from the floor, 0, up to y)
            bd = Math.min(bd, dx * dx + dy * dy + dz * dz);
        }
        return bd;
    }

    /** A cable piece of this block goes or is cut (removed, or replaced by the pieces now): an old fitting noting it
     *  notes the nearest of now instead (its cable's pieces left here), or none. */
    void handOnWire(CablePart gone, List<CablePart> now) {
        for (VoxelPart p : parts) {
            if (!(p instanceof SignalFitting f) || f.pinned() || gone.id < 0) continue;
            boolean held = false;   // (gone holds its stored link: it moves to the nearest piece of the cable left)
            for (int[] j : gone.joints)
                held |= CableLinks.fittingAt(j, f);
            if (!held && f.wire() != gone.id) continue;
            CablePart best = null;
            double bd = Double.MAX_VALUE;
            for (CablePart c : now) {
                if (c == null || c == gone || c.burnt != null || c.id < 0 || !parts.contains(c)) continue;
                double d = lineDistance(c, f.x(), f.y(), f.z());
                if (d < bd) {
                    bd = d;
                    best = c;
                }
            }
            f.wire(best == null ? -1 : best.id);
            // (and its joint goes with the note: the old rule's link is the editor's now, kept on the piece it moved to)
            if (best != null)
                for (int[] j : gone.joints)
                    if (CableLinks.fittingAt(j, f)) {
                        int[] m = j.clone();
                        m[0] &= ~CableLinks.IMPLIED;
                        CableLinks.carry(gone, j, best, m);   // (a rule's own joint stays one)
                    }
        }
    }

    /** The voxel block joint j points into (this one, or a face neighbour: CableLinks.offset), or null. */
    VoxelNode targetBlock(int[] j) {
        int[] o = CableLinks.offset(j);
        return o == null ? null : at(o[0], o[1], o[2]);
    }

    /**
     * Joints toward a machine's edge where a voxel block is now never stand (any flag): this block's toward its voxel
     * neighbours, and theirs toward it (a machine replaced by a voxel block, a six-node block converted).
     */
    private void dropTermsTowardVoxels() {
        for (Direction d : Direction.values())
            if (getNeighbor(d) instanceof VoxelNode v) {
                CableLinks.forgetNeighbourTerms(this, d.getInt());
                CableLinks.forgetNeighbourTerms(v, d.getInverse().getInt());
            }
    }

    /** Does a fitting's pin take this conductor: a working signal cable (the same test fittingsFromJoints links by)? */
    static boolean fittingCable(CableNet.Conductor k) {
        return k.load != null && k.d != null && k.d.signalWire;
    }

    /**
     * Fittings with a signal (SignalFitting: control and pressure valves' inputs, Baughn 2026-10-26; pipe sensors'
     * outputs) in the simulation, joined to every signal cable taking their pin's contact (Q4); a pinless one from an
     * older save to the signal cable nearest it in this block (fittingCable), as before the pins (plan #653, option B).
     */
    private void connectFittings() {
        for (VoxelPart p : parts) {
            if (fittingLoad(p) == null && fittingBus(p) == null) continue;
            SignalFitting f = (SignalFitting) p;
            int[][] pin = f.pin();
            List<Taking> to = new ArrayList<>();
            if (pin != null) {
                if (!SignalFitting.across(pin))   // (a tip on the face: connectFittingsAcross)
                    for (Taking t : cableTaking(this, pin[2], f.pinMask(), true)) if (fittingTakes(f, t.k())) to.add(t);
            } else if (!f.busPin()) {
                // (an old pinless fitting: no rule picks a cable for it any more, Baughn 2026-12-02: "no way to make them
                // sensible", they are listed for replacing, /elnlab oldfittings. A link it has as a stored joint stays.)
                for (CableNet.Conductor k : cables.live())
                    if (fittingCable(k))
                        for (CablePart q : k.parts)
                            for (int[] j : q.joints)
                                if (CableLinks.fittingAt(j, f))
                                    to.add(new Taking(k, q));
            }
            for (Taking t : to)
                for (CablePart at : t.all()) CableLinks.add(at, CableLinks.implied(CableLinks.TERM_FITTING, -1, f.x(), f.y(), f.z()));
        }
    }

    /** A fitting's signal load: a valve's input, a sensor's output; null for other parts (and on the client). */
    static ElectricalLoad fittingLoad(VoxelPart p) {
        return p instanceof ValvePart v ? v.signal : p instanceof PipeSensorPart sp ? sp.out : null;
    }

    /** A fitting's bus pin's port (SignalFitting.busPort); null for other parts (and on the client). */
    static mods.eln.bus.BusPort fittingBus(VoxelPart p) {
        return p instanceof SignalFitting f ? f.busPort() : null;
    }

    /** Does fitting f's pin take conductor k: a bus pin a bus cable, else a working signal cable (fittingCable)? */
    static boolean fittingTakes(SignalFitting f, CableNet.Conductor k) {
        return f.busPin() ? k.port != null : fittingCable(k);
    }

    /** Does what a TERM_FITTING joint's terminal offers ({load, thermal, bus port}) take conductor k? */
    static boolean fittingTakes(Object[] t, CableNet.Conductor k) {
        return t != null && (t[0] != null && fittingCable(k) || t[2] != null && k.port != null);
    }

    /** Link a fitting's terminal t ({signal load, -, bus port}) to conductor k: the load by link (or across, given),
     *  the port by a bus link. */
    private void linkFitting(Object[] t, CableNet.Conductor k, Direction across, VoxelNode v) {
        if (t[2] != null && k.port != null) {
            mods.eln.bus.BusNet.link((mods.eln.bus.BusPort) t[2], k.port);
            return;
        }
        if (t[0] == null || !fittingCable(k)) return;
        if (across == null) link((ElectricalLoad) t[0], k.load, null, null);
        else across(across, v, (ElectricalLoad) t[0], k.load, null, null);
    }

    /**
     * Fittings' pins whose tip is on the face toward the voxel block v (a large pipe's fitting at the block's middle,
     * SignalFitting): the signal cables there taking the pin's contact are joined to it across the face, mine against
     * theirs and theirs against mine, as a device's pin across a face (pinToCables).
     */
    private void connectFittingsAcross(Direction dir, VoxelNode v) {
        if (nonCableOnly) return;
        fittingsToCables(dir, this, v);
        fittingsToCables(dir.getInverse(), v, this);
    }

    /** a's fittings whose pin's tip is on its face toward dir, against b's cables (b the neighbour that way). */
    private void fittingsToCables(Direction dir, VoxelNode a, VoxelNode b) {
        int face = dir.toEnumFacing().get3DDataValue();
        var back = dir.getInverse().toEnumFacing();   // (from b's block to a's)
        for (VoxelPart p : a.parts) {
            if (fittingLoad(p) == null && fittingBus(p) == null || !(p instanceof SignalFitting f) || f.head() != face) continue;
            int[][] pin = f.pin();
            if (pin == null || !SignalFitting.across(pin)) continue;
            for (Taking t : cableTaking(b, shifted(pin[2], dir, 1), f.pinMask(), true)) {
                if (!fittingTakes(f, t.k())) continue;
                for (CablePart at : t.all())
                    CableLinks.add(at, CableLinks.implied(CableLinks.TERM_FITTING, -1, f.x(), f.y(), f.z(), back.getStepX(), back.getStepY(), back.getStepZ()));
            }
        }
    }

    /** Hosted elements and cable ends meeting at a point in this block (on the element's face, or an inner corner). */
    private void connectElementsToCables() {
        List<End> all = ends(recordOnly);
        for (End a : all) {
            if (a.elSide < 0) continue;
            for (End b : all) {
                if (b.elSide >= 0 || !a.at(new int[]{b.x, b.y, b.z})) continue;
                // (where a cable ends at a device's edge is geometry; the kinds decide the link, as a device's turn or a
                // Hub's slots change them: elementsFromJoints)
                CableLinks.add(b.part, CableLinks.implied(CableLinks.TERM_ELEMENT, b.pend, 0, 0, 0, a.elSide, a.lrdu.toInt(), a.pin));
            }
        }
    }

    /** A box moved by one block toward dir (block voxels: into the neighbour's coordinates, seen from there, it's -16). */
    static int[] shifted(int[] b, Direction dir, int sign) {
        int f = dir.toEnumFacing().get3DDataValue(), a = CablePart.normalAxis(f), d = (f % 2 == 1 ? -16 : 16) * sign;
        int[] r = b.clone();
        if (r.length == 6) {
            r[a] += d;
            r[a + 3] += d;
        } else r[a] += d;
        return r;
    }

    /**
     * Pins on the face toward a neighbouring voxel block (a device off centre at the block's edge): a pin touching a
     * cable there (its contact voxel in that block), or meeting a device's pin there tip to tip, either way round.
     */
    private void connectPinsAcross(Direction dir, VoxelNode v) {
        List<Pin> mine = new ArrayList<>(), theirs = new ArrayList<>();
        for (int i = 6; i < SLOTS; i++) if (sideElementList[i] != null) mine.addAll(pins(sideElementList[i]));
        for (int i = 6; i < SLOTS; i++) if (v.sideElementList[i] != null) theirs.addAll(pins(v.sideElementList[i]));
        if (mine.isEmpty() && theirs.isEmpty()) return;
        // my pins against their cables, theirs against mine (contact boxes in the other block's coordinates)
        if (!nonCableOnly) {
            for (Pin p : mine) pinToCables(dir, this, p, v, shifted(p.contact, dir, 1));
            for (Pin q : theirs) pinToCables(dir.getInverse(), v, q, this, shifted(q.contact, dir, -1));
        }
        if (recordOnly) return;
        for (Pin p : mine) {
            int[] tip = shifted(p.tip, dir, 1);
            for (Pin q : theirs) {
                if (!java.util.Arrays.equals(tip, q.tip) || q.out != (p.out ^ 1) || !compareConnectionMask(p.mask, q.mask)) continue;
                sideElementList[p.slot].slotMask.set(p.lrdu, true);
                v.sideElementList[q.slot].slotMask.set(q.lrdu, true);
                if (p.bus != null && q.bus != null) mods.eln.bus.BusNet.link(p.bus, q.bus);
                else across(dir, v, p.load, q.load, p.thermal, q.thermal);
            }
        }
    }

    private void pinToCables(Direction dir, VoxelNode a, Pin p, VoxelNode b, int[] contact) {
        var step = dir.getInverse().toEnumFacing();   // (from b's block to a's)
        for (Taking t : cableTaking(b, contact, 0, true))
            for (CablePart at : t.all())
                CableLinks.add(at, CableLinks.implied(CableLinks.TERM_ELEMENT, -1, step.getStepX(), step.getStepY(), step.getStepZ(), p.slot, p.lrdu.toInt(), 0));
    }

    /** A link to the neighbour v toward dir, kept by both nodes (dropped when either disconnects). */
    private void across(Direction dir, VoxelNode v, ElectricalLoad a, ElectricalLoad b, ThermalLoad ta, ThermalLoad tb) {
        mods.eln.sim.ElectricalConnection e = null;
        mods.eln.sim.ThermalConnection t = null;
        if (a != null && b != null) {
            e = new mods.eln.sim.ElectricalConnection(a, b);
            Eln.simulator.addElectricalComponent(e);
        }
        if (ta != null && tb != null) {
            t = new mods.eln.sim.ThermalConnection(ta, tb);
            Eln.simulator.addThermalConnection(t);
        }
        var c = new mods.eln.node.NodeConnection(this, dir, LRDU.Up, v, dir.getInverse(), LRDU.Up, e, t);
        nodeConnectionList.add(c);
        v.nodeConnectionList.add(c);
        v.setNeedPublish(true);
    }

    /**
     * Across a face to another voxel block: every end meeting one of its ends at the same point; then cables whose bodies
     * touch across the face though their ends don't meet (connectTouching).
     */
    private void connectVoxel(Direction dir, VoxelNode v) {
        int f = dir.toEnumFacing().get3DDataValue();
        List<End> theirs = v.ends(recordOnly);
        java.util.Set<java.util.List<Object>> joined = new java.util.HashSet<>();
        for (End a : ends(recordOnly)) {
            if (a.out != f) continue;
            CablePart.Port m = new CablePart.Port(a.out, a.x, a.y, a.z).mirrored();
            for (End b : theirs) {
                if (b.out != m.face() || b.x != m.x() || b.y != m.y() || b.z != m.z()) continue;
                boolean cable = a.part != null || b.part != null;
                if (cable ? nonCableOnly : recordOnly) continue;
                boolean element = a.part == null || b.part == null;
                if (element && recordOnly) recordAcross(dir, a, b);   // (a cable end at a device's edge: geometry, as in the block)
                if (!compareConnectionMask(a.mask, b.mask)) continue;
                if (!element || !recordOnly) recordAcross(dir, a, b);
                if (recordOnly) {   // (what the links would join, so touching bodies skip the pairs ends already join)
                    // (bus ends too: else connectTouching records a TOUCH for them, which CableMarks draws as a band)
                    if (a.bus != null && b.bus != null) joined.add(java.util.List.of(a.bus, b.bus));
                    if (a.load != null && b.load != null) joined.add(java.util.List.of(a.load, b.load));
                    if (a.thermal != null && b.thermal != null) joined.add(java.util.List.of(a.thermal, b.thermal));
                    continue;
                }
                if (a.elSide >= 0) lrduElementMask.set(Direction.fromInt(a.elSide), a.lrdu, true);
                if (b.elSide >= 0) v.lrduElementMask.set(Direction.fromInt(b.elSide), b.lrdu, true);
                if (a.bus != null && b.bus != null) {   // (bus links stay out of NodeConnections: fault networks)
                    mods.eln.bus.BusNet.link(a.bus, b.bus);
                    v.setNeedPublish(true);
                    continue;
                }
                mods.eln.sim.ElectricalConnection e = null;
                mods.eln.sim.ThermalConnection t = null;
                if (a.load != null && b.load != null) joined.add(java.util.List.of(a.load, b.load));
                if (a.thermal != null && b.thermal != null) joined.add(java.util.List.of(a.thermal, b.thermal));
                if (a.load != null && b.load != null) {
                    e = new mods.eln.sim.ElectricalConnection(a.load, b.load);
                    Eln.simulator.addElectricalComponent(e);
                }
                if (a.thermal != null && b.thermal != null) {
                    t = new mods.eln.sim.ThermalConnection(a.thermal, b.thermal);
                    Eln.simulator.addThermalConnection(t);
                }
                var c = new mods.eln.node.NodeConnection(this, dir, LRDU.Up, v, dir.getInverse(), LRDU.Up, e, t);
                nodeConnectionList.add(c);
                v.nodeConnectionList.add(c);
                v.setNeedPublish(true);
            }
        }
        if (!nonCableOnly) connectTouching(dir, f, v, joined);
    }

    /**
     * Cables in two voxel blocks whose bodies touch across the face between them, with an area of contact, though no
     * end meets an end there: an inner corner falling on the blocks' boundary (Baughn 2026-11-08: a cable along a
     * ceiling, up a shaft chiselled through the block above, drawn connected but carrying nothing; the ceiling piece
     * ends at its centre line, the shaft's piece lies on its wall's plane, a voxel apart). As one block's touching
     * conductors are joined (CableNet), these are.
     */
    private void connectTouching(Direction dir, int f, VoxelNode v, java.util.Set<java.util.List<Object>> joined) {
        int[] d = CableRouter.DV[f];
        int axis = d[0] != 0 ? 0 : d[1] != 0 ? 1 : 2, plane = d[axis] > 0 ? 16 : 0;
        for (CableNet.Conductor ka : cables.valid())   // (burnt ones too: ends(true))
            for (CableNet.Conductor kb : v.cables.valid()) {
                if (!compareConnectionMask(ka.mask(), kb.mask())) continue;
                if (ka.load != null && kb.load != null && joined.contains(java.util.List.of(ka.load, kb.load))) continue;
                if (ka.thermal != null && kb.thermal != null && joined.contains(java.util.List.of(ka.thermal, kb.thermal))) continue;
                if (ka.port != null && kb.port != null && joined.contains(java.util.List.of(ka.port, kb.port))) continue;
                List<CablePart[]> pqs = touchingPairs(ka, kb, axis, plane);
                if (pqs.isEmpty()) continue;
                for (CablePart[] pq : pqs) CableLinks.recordTouch(pq[0], pq[1], d[0], d[1], d[2]);   // (every pair: geometry)
            }
    }

    /** Every pair of pieces (ka's, kb's) that touch across the boundary plane, as touchAcross. */
    static List<CablePart[]> touchingPairs(CableNet.Conductor ka, CableNet.Conductor kb, int axis, int plane) {
        List<CablePart[]> out = new ArrayList<>();
        for (CablePart p : ka.parts) for (CablePart q : kb.parts) if (touchAcross(p, q, axis, plane)) out.add(new CablePart[]{p, q});
        return out;
    }

    /** Does a box of p's touching the boundary plane (axis, plane) overlap one of q's (on the other side) there? */
    static boolean touchAcross(CablePart p, CablePart q, int axis, int plane) {
        int other = 16 - plane;
        for (int[] a : p.boxes()) {
            if ((plane == 16 ? a[axis + 3] : a[axis]) != plane) continue;
            for (int[] b : q.boxes()) {
                if ((other == 16 ? b[axis + 3] : b[axis]) != other) continue;
                boolean over = true;
                for (int k = 0; k < 3 && over; k++)
                    if (k != axis) over = Math.min(a[k + 3], b[k + 3]) > Math.max(a[k], b[k]);
                if (over) return true;
            }
        }
        return false;
    }

    /** (Element stubs are set by the connections themselves; a neighbour dropping its links reconnects at once.) */
    @Override
    public void externalDisconnect(Direction side, LRDU lrdu) {
        if (isAdded()) CableLinks.changed(this);   // (a machine beside reconnecting: what its side takes may have changed, CableMarks)
    }

    /** A legacy neighbour linked to (side, edge): an element's stub, if it's an element's. */
    @Override
    public void newConnectionAt(Direction side, LRDU lrdu) {
        if (sideElementList[side.applyLRDU(lrdu).getInt()] != null) super.newConnectionAt(side, lrdu);
        else recordNeighbour(side, lrdu, CableLinks.TERM_EDGE);
        if (isAdded()) CableLinks.changed(this);   // (its kind there may match now: CableMarks)
    }

    /** Record a TERM_NEIGHBOUR joint on the cable end taking EA's (side, edge) connection (legacy), if any. */
    private void recordNeighbour(Direction side, LRDU lrdu, int sub) {
        if (linksFrozen && !recordOnly) return;   // (frozen: only an edit's record pass writes joints)
        CablePart[] c = new CablePart[1];
        CablePart.Port p = legacyPort(side, lrdu, c);
        if (p != null) CableLinks.add(c[0], CableLinks.implied(CableLinks.TERM_NEIGHBOUR, CableLinks.endOf(c[0], p), side.getInt(), lrdu.toInt(), sub));
    }

    /** A link across the face toward dir between my end a and v's end b (connectVoxel): the joint on the cable side(s). */
    private static void recordAcross(Direction dir, End a, End b) {
        var s = dir.toEnumFacing();
        int dx = s.getStepX(), dy = s.getStepY(), dz = s.getStepZ();
        if (a.part != null && b.part != null) CableLinks.recordAcross(a.part, a.pend, b.part, b.pend, dx, dy, dz);
        else if (a.part != null && b.elSide >= 0)
            CableLinks.add(a.part, CableLinks.implied(CableLinks.TERM_ELEMENT, a.pend, dx, dy, dz, b.elSide, b.lrdu.toInt(), b.pin));
        else if (b.part != null && a.elSide >= 0)
            CableLinks.add(b.part, CableLinks.implied(CableLinks.TERM_ELEMENT, b.pend, -dx, -dy, -dz, a.elSide, a.lrdu.toInt(), a.pin));
    }

    @Override
    public void disconnectJob() {
        super.disconnectJob();
        for (VoxelPart p : parts) if (p instanceof ValvePart v && v.signal != null) Eln.simulator.removeElectricalLoad(v.signal);
        for (VoxelPart p : parts)
            if (p instanceof PipeSensorPart s && s.out != null) {
                Eln.simulator.removeElectricalComponent(s.outProcess);
                Eln.simulator.removeElectricalLoad(s.out);
            }
        for (var e : elementLinksE) Eln.simulator.removeElectricalComponent(e);
        for (var t : elementLinksT) Eln.simulator.removeThermalConnection(t);
        elementLinksE.clear();
        elementLinksT.clear();
        cables.removeFromSimulation();
        mods.eln.bus.BusNet.detach(busPorts());
        FluidWorld.remove(this);
    }

    /**
     * Links freeze: the cable end that a stored joint puts on EA's (side, edge) connection (TERM_NEIGHBOUR, edge rule or a
     * bus peer's port), its piece in piece[0]; null if none. The machine's kind there decides the link, as always.
     */
    private CablePart.Port jointPort(Direction side, LRDU lrdu, CablePart[] piece) {
        int f = side.toEnumFacing().get3DDataValue();
        for (CableNet.Conductor k : cables.live())
            for (CablePart c : k.parts)
                for (int[] j : c.joints) {
                    if (CableLinks.kind(j) != CableLinks.TERM_NEIGHBOUR || j.length < 5 || c.ruleOnly.contains(j)) continue;
                    if (j[2] != side.getInt() || j[3] != lrdu.toInt() || j[4] != CableLinks.TERM_EDGE && j[4] != CableLinks.TERM_BUS) continue;
                    for (CablePart.Port p : c.cablePorts())
                        if (p.face() == f && CableLinks.endOf(c, p) == j[1]) {
                            piece[0] = c;
                            return p;
                        }
                }
        return null;
    }

    /** The cable conductor taking EA's (side, edge) connection, or null: see connectJob. Not for voxel neighbours
     *  (exact points) nor through air (no outer-corner wraps). */
    private CableNet.Conductor legacy(Direction side, LRDU lrdu) {
        CablePart[] c = new CablePart[1];
        return legacyPort(side, lrdu, c) == null ? null : cables.of.get(c[0]);
    }

    /** As legacy: the port taking the connection, its piece in piece[0]; null if none. */
    private CablePart.Port legacyPort(Direction side, LRDU lrdu, CablePart[] piece) {
        mods.eln.node.NodeBase other = getNeighbor(side);
        if (other == null || other instanceof VoxelNode) return null;
        if (linksFrozen && !recordOnly) return jointPort(side, lrdu, piece);
        int f = side.toEnumFacing().get3DDataValue(), a = side.applyLRDU(lrdu).toEnumFacing().get3DDataValue();
        if (other instanceof mods.eln.node.FacePins fp)   // an edge with several pins: only by pin (connectPeerPins)
            for (var pin : fp.facePins(side.getInverse()))
                if (side.getInverse().applyLRDU(pin.lrdu()).toEnumFacing().get3DDataValue() == a) return null;
        List<CableNet.Conductor> all = cables.live();
        // (a record pass: on a burnt one too, ends(true), but after the working ones: the edge takes one cable)
        if (recordOnly) for (CableNet.Conductor k : cables.valid()) if (k.isBurntNow()) all.add(k);
        for (CableNet.Conductor k : all)
            for (CablePart c : k.parts) {
                List<CablePart.Port> ps = c.cablePorts();
                for (CablePart.Port p : ps) {
                    if (p.face() != f) continue;
                    // a cable lying on a; a knuckle whose other side opens on a (the cable round the corner lies on it).
                    // Lying on the block's face a itself, not on a plane off it (an air run, a stair's step): the edge
                    // rule checks no height, so a raised cable ending at the machine's face, which only points at it,
                    // was recorded and linked when laid
                    if (c.isKnuckle() ? ps.stream().anyMatch(q -> q.face() == a) : k.face == a && c.onBlockFace()) {
                        piece[0] = c;
                        return p;
                    }
                }
            }
        return null;
    }

    /**
     * Links the pins of the neighbour toward dir (FacePins) to the cables here that end at them: a cable lying on the
     * pin's edge (the floor or ceiling here), with an end on the face toward the neighbour at the pin's point along the
     * edge (8 voxels plus its leftward, toward the left of someone here facing the neighbour). A bus pin takes a bus
     * link, the others an electrical one (kept by both nodes, dropped when either disconnects; never twice).
     */
    public void connectPeerPins(Direction dir, mods.eln.node.NodeBase other) {
        if (!(other instanceof mods.eln.node.FacePins fp) || isDestructing()) return;
        var fwd = dir.toEnumFacing();
        if (fwd.getAxis().isVertical()) return;   // (positions are on side faces)
        int lx = fwd.getStepZ(), lz = -fwd.getStepX();   // (left = up x forward)
        int f = fwd.get3DDataValue();
        for (var pin : fp.facePins(dir.getInverse())) {
            int a = dir.getInverse().applyLRDU(pin.lrdu()).toEnumFacing().get3DDataValue();
            int along = 8 + pin.leftward() * (lx != 0 ? lx : lz);
            boolean byJoint = linksFrozen && !recordOnly;   // (frozen: the pins its stored joints name)
            for (CableNet.Conductor k : recordOnly ? cables.valid() : cables.live()) {
                if (!byJoint && k.face != a) continue;
                CablePart at = null;
                CablePart.Port atPort = null;
                for (CablePart c : k.parts)
                    if (byJoint) {
                        for (int[] j : c.joints)
                            if (at == null && CableLinks.kind(j) == CableLinks.TERM_NEIGHBOUR && j.length >= 6 && j[4] == CableLinks.TERM_PIN && !c.ruleOnly.contains(j)
                                && j[2] == dir.getInt() && j[3] == pin.lrdu().toInt() && j[5] == pin.leftward()) at = c;
                    } else
                        for (CablePart.Port p : c.cablePorts())
                            if (at == null && !c.isKnuckle() && c.onBlockFace() && p.face() == f && (lx != 0 ? p.x() : p.z()) == along) {
                                at = c;
                                atPort = p;
                            }
                if (at == null) continue;
                if (byJoint) {
                    linkPeerPin(dir, other, pin, k);
                    continue;
                }
                if (pinTakes(pin, k))
                    CableLinks.add(at, CableLinks.implied(CableLinks.TERM_NEIGHBOUR, CableLinks.endOf(at, atPort), dir.getInt(), pin.lrdu().toInt(),
                        CableLinks.TERM_PIN, pin.leftward()));
                if (!recordOnly) linkPeerPin(dir, other, pin, k);
            }
        }
        if (CableLinks.pass == null) CableLinks.changed(this);   // (what its face pins take: CableMarks; in a connect, at its end)
    }

    /** A machine's face pin (toward dir) to conductor k: a bus link, or an electrical one if the kinds match (never twice). */
    private void linkPeerPin(Direction dir, mods.eln.node.NodeBase other, mods.eln.node.FacePins.FacePin pin, CableNet.Conductor k) {
        if (!pinTakes(pin, k)) return;
        if (pin.bus() != null) {
            mods.eln.bus.BusNet.link(pin.bus(), k.port);
            return;
        }
        for (var c : nodeConnectionList) if (c.electrical() != null && c.electrical().joins(k.load, pin.load())) return;
        var e = new mods.eln.sim.ElectricalConnection(k.load, pin.load());
        Eln.simulator.addElectricalComponent(e);
        var c = new mods.eln.node.NodeConnection(this, dir, LRDU.Up, other, dir.getInverse(), pin.lrdu(), e, null);
        nodeConnectionList.add(c);
        other.nodeConnectionList.add(c);
        other.setNeedPublish(true);
    }

    /** Is this cable piece's conductor linked electrically to the machine beside (GameTests)? */
    public boolean linkedForTests(CablePart part, mods.eln.node.NodeBase machine) {
        CableNet.Conductor k = cables.of.get(part);
        if (k == null || k.load == null) return false;
        for (var c : nodeConnectionList)
            if (c.other(this) == machine && c.electrical() != null && (c.electrical().aPin == k.load || c.electrical().bPin == k.load)) return true;
        return false;
    }

    /** Every live link this block made or holds (CableVerify): {layer 'E', 'T' or 'B', one end, the other}. */
    void liveLinks(java.util.function.Consumer<Object[]> out) {
        for (var e : cables.internalE) out.accept(new Object[]{'E', e.a(), e.b()});
        for (var t : cables.internalT) out.accept(new Object[]{'T', t.L1, t.L2});
        for (var b : cables.internalB) out.accept(new Object[]{'B', b[0], b[1]});
        for (var e : elementLinksE) out.accept(new Object[]{'E', e.a(), e.b()});
        for (var t : elementLinksT) out.accept(new Object[]{'T', t.L1, t.L2});
        for (var c : nodeConnectionList) {
            if (c.electrical() != null) out.accept(new Object[]{'E', c.electrical().a(), c.electrical().b()});
            if (c.thermal() != null) out.accept(new Object[]{'T', c.thermal().L1, c.thermal().L2});
        }
        for (CableNet.Conductor k : cables.live())
            if (k.port != null) for (var q : k.port.linked()) out.accept(new Object[]{'B', k.port, q});
    }

    /** Its conductors' loads, thermal loads and bus ports, named by block and piece ids (LinksDiff: stable across connects). */
    public java.util.Map<Object, String> conductorNames() {
        java.util.Map<Object, String> m = new java.util.IdentityHashMap<>();
        String at = coordonate.x + "," + coordonate.y + "," + coordonate.z;
        for (CableNet.Conductor k : cables.conductors) {
            List<Integer> ids = new ArrayList<>();
            for (CablePart c : k.parts) ids.add(c.id);
            java.util.Collections.sort(ids);
            String n = at + ids;
            if (k.load != null) m.put(k.load, n + ".E");
            if (k.thermal != null) m.put(k.thermal, n + ".T");
            if (k.port != null) m.put(k.port, n + ".B");
        }
        return m;
    }

    /** As liveLinks, each with the list it came from: {layer, one end, the other, source} (LinksDiff). */
    public void liveLinksForDiff(java.util.function.Consumer<Object[]> out) {
        for (var e : cables.internalE) out.accept(new Object[]{'E', e.a(), e.b(), "internal"});
        for (var t : cables.internalT) out.accept(new Object[]{'T', t.L1, t.L2, "internal"});
        for (var b : cables.internalB) out.accept(new Object[]{'B', b[0], b[1], "internal"});
        for (var e : elementLinksE) out.accept(new Object[]{'E', e.a(), e.b(), "element"});
        for (var t : elementLinksT) out.accept(new Object[]{'T', t.L1, t.L2, "element"});
        for (var c : nodeConnectionList) {
            if (c.electrical() != null) out.accept(new Object[]{'E', c.electrical().a(), c.electrical().b(), "node"});
            if (c.thermal() != null) out.accept(new Object[]{'T', c.thermal().L1, c.thermal().L2, "node"});
            if (c.electrical() == null && c.thermal() == null) out.accept(new Object[]{'N', "empty link to " + c.other(this).coordonate.x + "," + c.other(this).coordonate.y + "," + c.other(this).coordonate.z, "-", "node"});
        }
        for (CableNet.Conductor k : cables.live())
            if (k.port != null) for (var q : k.port.linked()) out.accept(new Object[]{'B', k.port, q, "bus"});
    }

    /** The conductor holding a piece of this block, or null (CableVerify). */
    CableNet.Conductor conductorOf(CablePart c) {
        return cables.of.get(c);
    }

    List<CableNet.Conductor> conductors() {
        return cables.conductors;
    }

    /** The voxel block at a joint's offset from this one (itself for 0, 0, 0), or null. */
    VoxelNode at(int dx, int dy, int dz) {
        if (dx == 0 && dy == 0 && dz == 0) return this;
        var d = net.minecraft.core.Direction.getNearest(dx, dy, dz, null);
        if (d == null || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) return null;
        return getNeighbor(Direction.fromEnumFacing(d)) instanceof VoxelNode v ? v : null;
    }

    /**
     * What a terminal joint (TERM_ELEMENT, TERM_NEIGHBOUR, TERM_FITTING) of a piece here leads to: {electrical load,
     * thermal load, bus port}, any null (a burnt device: both loads null); null if the device is gone (CableVerify).
     */
    /** Do the kinds of conductor k and the terminal joint j names match (NodeBase.compareConnectionMask), as the links
     *  are made: joints say where a cable meets a device's edge or pin, or ends at a machine's edge; what each offers
     *  there now (a device turned, a Hub's slots, a machine's faces) decides the link. */
    boolean terminalMatches(CableNet.Conductor k, int[] j) {
        int m = terminalMask(j);
        return m == -1 || compareConnectionMask(k.mask(), m);
    }

    /** Does a machine's face pin take conductor k: a bus pin a bus cable, else an electrical pin a cable of its kind
     *  (connectPeerPins, linkPeerPin, terminalJoins). */
    static boolean pinTakes(mods.eln.node.FacePins.FacePin pin, CableNet.Conductor k) {
        return pin.bus() != null ? k.port != null : k.load != null && pin.load() != null && compareConnectionMask(pin.mask(), k.mask());
    }

    /** The bus port a BusPeer neighbour (toward dir from here) offers on its face toward this block, or null. */
    static mods.eln.bus.BusPort peerPort(mods.eln.node.NodeBase other, Direction dir) {
        return other instanceof mods.eln.bus.BusPeer peer ? peer.busPortOn(dir.getInverse()) : null;
    }

    /**
     * Does terminal joint j of piece c link now (CableMarks draws only what does): the kinds checked as the links check
     * them, a machine's face pin and bus port and a fitting's signal included, and something there to link to (a burnt
     * device or machine offers no load). False for a piece out of the simulation.
     */
    boolean terminalJoins(CablePart c, int[] j) {
        CableNet.Conductor k = cables.of.get(c);
        if (k == null) return false;
        int kind = CableLinks.kind(j);
        if (kind == CableLinks.TERM_FITTING) return fittingTakes(terminal(j), k);
        if (kind == CableLinks.TERM_NEIGHBOUR && j.length > 4 && j[4] != CableLinks.TERM_EDGE) {
            Direction d = Direction.fromInt(j[2]);
            mods.eln.node.NodeBase other = getNeighbor(d);
            if (j[4] == CableLinks.TERM_BUS) return k.port != null && peerPort(other, d) != null;
            if (!(other instanceof mods.eln.node.FacePins fp) || j.length < 6) return false;
            for (var pin : fp.facePins(d.getInverse())) if (pin.lrdu().toInt() == j[3] && pin.leftward() == j[5]) return pinTakes(pin, k);
            return false;
        }
        int m = terminalMask(j);
        if (m == 0 || !terminalMatches(k, j)) return false;
        Object[] t = terminal(j);   // (what the link would join: none of it, as on a burnt device, links nothing)
        return t != null && (t[0] != null && k.load != null || t[1] != null && k.thermal != null || t[2] != null && k.port != null);
    }

    /** The kind (connection mask) of what terminal joint j names, 0 if nothing there, -1 if no kind is checked. */
    int terminalMask(int[] j) {
        int kind = CableLinks.kind(j);
        if (kind == CableLinks.TERM_NEIGHBOUR && j.length > 4 && j[4] == CableLinks.TERM_EDGE) {
            Direction d = Direction.fromInt(j[2]);
            mods.eln.node.NodeBase other = getNeighbor(d);
            return other == null ? 0 : other.getSideConnectionMask(d.getInverse(), LRDU.fromInt(j[3]).inverseIfLR());
        }
        if (kind != CableLinks.TERM_ELEMENT) return -1;
        VoxelNode n = at(j[2], j[3], j[4]);
        if (n == null || j[5] < 0 || j[5] >= SLOTS || n.sideElementList[j[5]] == null) return 0;
        var e = n.sideElementList[j[5]];
        LRDU l = LRDU.fromInt(j[6]);
        if (j[5] >= 6) return e.getConnectionMask(l);
        for (var p : e.edgePins()) if (p.lrdu() == l && p.offset() == j[7]) return p.mask();
        return j[7] != 0 ? 0 : e.getConnectionMask(l);
    }

    Object[] terminal(int[] j) {
        switch (CableLinks.kind(j)) {
            case CableLinks.TERM_ELEMENT -> {
                VoxelNode n = at(j[2], j[3], j[4]);
                if (n == null || j[5] < 0 || j[5] >= SLOTS || n.sideElementList[j[5]] == null) return null;
                var e = n.sideElementList[j[5]];
                LRDU l = LRDU.fromInt(j[6]);
                boolean burnt = e.isBurnt();
                if (j[5] >= 6) {
                    for (Pin p : pins(e)) if (p.lrdu == l) return new Object[]{p.load, p.thermal, p.bus};
                    return new Object[3];   // (no pin there now: a Hub's slot emptied; nothing to link, the device is there)
                }
                for (var p : e.edgePins())
                    if (p.lrdu() == l && p.offset() == j[7])
                        return new Object[]{burnt ? null : p.load(), null, p.mask() == maskRs485 ? e.busPort(l) : null};
                if (j[7] != 0) return null;
                return new Object[]{burnt ? null : e.getElectricalLoad(l), burnt ? null : e.getThermalLoad(l), e.busPort(l)};
            }
            case CableLinks.TERM_NEIGHBOUR -> {
                Direction d = Direction.fromInt(j[2]);
                mods.eln.node.NodeBase other = getNeighbor(d);
                if (other == null || other instanceof VoxelNode) return null;
                LRDU l = LRDU.fromInt(j[3]);
                switch (j[4]) {
                    case CableLinks.TERM_EDGE -> {
                        return new Object[]{other.getElectricalLoad(d.getInverse(), l.inverseIfLR()), other.getThermalLoad(d.getInverse(), l.inverseIfLR()), null};
                    }
                    case CableLinks.TERM_BUS -> {
                        return other instanceof mods.eln.bus.BusPeer ? new Object[]{null, null, peerPort(other, d)} : null;
                    }
                    default -> {
                        if (!(other instanceof mods.eln.node.FacePins fp) || j.length < 6) return null;
                        for (var pin : fp.facePins(d.getInverse()))
                            if (pin.lrdu() == l && pin.leftward() == j[5]) return new Object[]{pin.bus() != null ? null : pin.load(), null, pin.bus()};
                        return null;
                    }
                }
            }
            case CableLinks.TERM_FITTING -> {
                VoxelNode n = j.length >= 8 ? at(j[5], j[6], j[7]) : this;   // (a fitting in the neighbour: its pin's tip on the face)
                if (n == null) return null;
                for (VoxelPart p : n.parts)
                    if (p instanceof SignalFitting f && f.x() == j[2] && f.y() == j[3] && f.z() == j[4]) {
                        ElectricalLoad load = fittingLoad(p);
                        var port = fittingBus(p);
                        if (load != null || port != null) return new Object[]{load, null, port};
                    }
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    /** The bus port of the cable taking EA's (side, edge) connection toward a non-voxel neighbour (see legacy), or null. */
    public mods.eln.bus.BusPort busPortAt(Direction side, LRDU lrdu) {
        CableNet.Conductor k = legacy(side, lrdu);
        return k == null ? null : k.port;
    }

    /** The working cable conductor with a piece taking voxel (x, y, z): its electrical load (index 0) and thermal load
     *  (index 1), either null; null if none (tests). */
    public Object[] cableAt(int x, int y, int z) {
        int[] v = {x, y, z, x + 1, y + 1, z + 1};
        for (CableNet.Conductor k : cables.live())
            for (CablePart c : k.parts)
                for (int[] b : c.boxes()) if (overlaps(b, v)) return new Object[]{k.load, k.thermal};
        return null;
    }

    /** The pins of the device off centre in a slot: {LRDU int, tip x, y, z} each (tests). */
    public List<int[]> pinTips(int slot) {
        var e = sideElementList[slot];
        List<int[]> out = new ArrayList<>();
        if (slot < 6 || e == null) return out;
        for (Pin p : pins(e)) out.add(new int[]{p.lrdu().toInt(), p.tip()[0], p.tip()[1], p.tip()[2]});
        return out;
    }

    /** Each working cable conductor's voltage, current and temperature (C above ambient; NaN without one): tests. */
    public List<double[]> cableStates() {
        List<double[]> out = new ArrayList<>();
        for (CableNet.Conductor k : cables.live())
            out.add(new double[]{k.load == null ? Double.NaN : k.load.getU(), k.load == null ? Double.NaN : k.load.getI(), k.thermal == null ? Double.NaN : k.thermal.Tc});
        return out;
    }

    /** The load of the working cable conductor lying on face (3D value), or null. */
    public ElectricalLoad cableLoad(int face) {
        for (CableNet.Conductor k : cables.live()) if (k.face == face) return k.load;
        return null;
    }

    /** The thermal load of the working cable conductor lying on face (3D value), or null. */
    public ThermalLoad cableThermal(int face) {
        for (CableNet.Conductor k : cables.live()) if (k.face == face) return k.thermal;
        return null;
    }

    /** Has any cable here burnt out? */
    public boolean cableBurnt() {
        for (VoxelPart p : parts) if (p instanceof CablePart c && c.burnt != null) return true;
        return false;
    }

    /** The cables' watchdogs (FaultNetwork). */
    public List<mods.eln.sim.IProcess> slowProcesses() {
        return cables.slowProcesses();
    }

    // ---- node

    @Override
    public void initializeFromThat(Direction front, LivingEntity entityLiving, ItemStack itemStack) {
        connect();
    }

    @Override
    public void initializeFromNBT() {
        connect();
        showAdapters();
        invalidateCapabilities();
    }

    @Override
    public void onBreakBlock() {
        neighbourGone(this);   // (its neighbours' joints into it, and their edits waiting for it)
        for (VoxelPart p : parts) if (!partItem(p).isEmpty()) dropItem(partItem(p));
        // (the fittings' signal loads and sensors' output processes: disconnectJob takes only the parts still here, so
        // they are taken once the disconnect has let go of their links)
        List<VoxelPart> fittings = new ArrayList<>();
        for (VoxelPart p : parts) if (fittingLoad(p) != null) fittings.add(p);
        List<mods.eln.bus.BusPort> fittingPorts = new ArrayList<>();
        for (VoxelPart p : parts) if (fittingBus(p) != null) fittingPorts.add(fittingBus(p));
        boolean added = isAdded();
        parts.clear();
        super.onBreakBlock();
        mods.eln.bus.BusNet.detach(fittingPorts);
        // (a whole block gone, broken or blown up, takes no removePart: what rests on it across a face falls now)
        if (added) wakeRestsAcross();
        if (added)
            for (VoxelPart p : fittings) {
                if (p instanceof PipeSensorPart sp) Eln.simulator.removeElectricalComponent(sp.outProcess);
                Eln.simulator.removeElectricalLoad(fittingLoad(p));
            }
        invalidateCapabilities();
    }

    @Override
    public void unload() {
        super.unload();
        invalidateCapabilities();
    }

    @Override
    public int getSideConnectionMask(Direction side, LRDU lrdu) {
        int m = super.getSideConnectionMask(side, lrdu);   // (an element on that face)
        if (m != 0) return m;
        CableNet.Conductor k = legacy(side, lrdu);
        return k == null ? 0 : k.mask();
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        if (sideElementList[side.applyLRDU(lrdu).getInt()] != null) return super.getThermalLoad(side, lrdu);
        CableNet.Conductor k = legacy(side, lrdu);
        return k == null ? null : k.thermal;
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        if (sideElementList[side.applyLRDU(lrdu).getInt()] != null) return super.getElectricalLoad(side, lrdu);
        CableNet.Conductor k = legacy(side, lrdu);
        return k == null ? null : k.load;
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        // (other mods' pipes may have used an adapter since the last step: into the run, and the run into its pieces)
        if (isAdded()) {
            cables.save();
            syncAdapters();
            for (VoxelPart p : parts) if (p instanceof AdapterPart a && stubOf(a) != null) mods.eln.fluid.FluidWorld.writeBackOf(stubOf(a).fluid);
            showAdapters();
        }
        super.writeToNBT(nbt);
        // (and the node's own data at the top level too, as before voxel nodes hosted elements: a world saved by this
        // version still loads in the previous one, without the hosted elements)
        CompoundTag node = nbt.getCompoundOrEmpty("node");
        for (String k : node.keySet()) if (!nbt.contains(k)) nbt.put(k, node.get(k).copy());
        if (legacy != null) nbt.put("legacy", legacy);
        if (host != null) nbt.put("host", net.minecraft.nbt.NbtUtils.writeBlockState(host));
        if (carved != null && !carved.isEmpty()) nbt.putLongArray("carved", carved.toLongArray());
        nbt.putInt("parts", parts.size());
        nbt.putInt("nextPartId", nextPartId);
        if (linksRecorded) nbt.putBoolean("lk", true);
        if (linksFrozenBlock) nbt.putInt("lf", 1);
        // (edits waiting: per face for a neighbour out of the simulation; -1, this block's own while it is out)
        net.minecraft.nbt.ListTag ld = new net.minecraft.nbt.ListTag();
        for (var e : deferred.entrySet()) ld.add(livePart(e.getValue()).write(e.getKey()));
        if (!isAdded() && pending.any()) ld.add(livePart(pending).write(-1));
        if (pendingAtBoot != null) ld.add(livePart(pendingAtBoot).write(-1));
        if (!ld.isEmpty()) nbt.put("ld", ld);
        for (int i = 0; i < parts.size(); i++) {
            CompoundTag t = new CompoundTag();
            t.putString("kind", parts.get(i).kind());
            parts.get(i).write(t);
            if (linksFrozenBlock && parts.get(i) instanceof CablePart c) c.writeJoints(t, false);   // (the rules' own joints: not saved)
            if (parts.get(i).id >= 0) t.putInt("id", parts.get(i).id);
            nbt.put("p" + i, t);
        }
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        // Voxel nodes saved before they hosted elements have the node's own data at the top level, not under "node".
        boolean six = nbt.contains("node");
        coordonate.readFromNBT(six ? nbt.getCompoundOrEmpty("node") : nbt, "c");
        parts.clear();
        legacy = nbt.getCompound("legacy").orElse(null);
        host = nbt.getCompound("host").map(t -> net.minecraft.nbt.NbtUtils.readBlockState(net.minecraft.core.registries.BuiltInRegistries.BLOCK, t)).orElse(null);
        carved = nbt.getLongArray("carved").map(BitSet::valueOf).orElse(null);
        int n = nbt.getIntOr("parts", 0);
        nextPartId = nbt.getIntOr("nextPartId", 1);
        linksRecorded = nbt.getBooleanOr("lk", false);
        linksFrozenBlock = nbt.getIntOr("lf", 0) >= 1;
        deferred.clear();
        pendingAtBoot = null;
        var ld = nbt.getListOrEmpty("ld");
        for (int i = 0; i < ld.size(); i++) {
            Pending p = Pending.read(ld.getCompoundOrEmpty(i));
            int face = ld.getCompoundOrEmpty(i).getIntOr("f", -1);
            if (face >= 0 && face < 6) deferred.put(face, p);
            else {
                if (pendingAtBoot == null) pendingAtBoot = new Pending();
                pendingAtBoot.add(p, -1);
            }
        }
        migrateAtBoot = !linksRecorded;
        for (int i = 0; i < n; i++) {
            CompoundTag pt = nbt.getCompoundOrEmpty("p" + i);
            VoxelPart p = VoxelPart.read(pt, coordonate.y);
            if (p == null) continue;
            p.id = pt.getIntOr("id", -1);
            parts.add(p);
        }
        ensureIds(true);   // (parts saved before ids get theirs now, in list order, once)
        if (six) super.readFromNBT(nbt);
        else {
            CompoundTag wrap = new CompoundTag();
            wrap.put("node", nbt);
            super.readFromNBT(wrap);
        }
        markUsed();
    }

    /**
     * What the client's route view needs of the slots (router study G2; VoxelNodeEntity.clientVoxels), apart from the
     * devices' renders: the kept face slots (bit f; a kept slot's plate is used), then per device its slot, descriptor
     * id, face, front, offset and pins (a bit per edge it connects on): its boxes and pin contacts as fillUsed and
     * wireBoxes have them.
     */
    void writeRouteSlots(DataOutputStream stream) throws IOException {
        int kept = 0;
        for (int f = 0; f < 6; f++) if (isSideKept(f)) kept |= 1 << f;
        stream.writeByte(kept);
        int n = 0;
        for (int i = 0; i < SLOTS; i++) if (sideElementList[i] != null) n++;
        stream.writeByte(n);
        for (int i = 0; i < SLOTS; i++) {
            var e = sideElementList[i];
            if (e == null) continue;
            int pins = 0;
            for (LRDU l : LRDU.values()) if (e.getConnectionMask(l) != 0) pins |= 1 << l.toInt();
            stream.writeByte(i);
            stream.writeShort(sideElementIdList[i]);
            stream.writeByte(e.side.getInt());
            stream.writeByte(e.front.toInt());
            stream.writeByte(e.ox);
            stream.writeByte(e.oy);
            stream.writeByte(e.oz);
            stream.writeByte(pins);
        }
    }

    /** Client data: the part count, then each part's kind and length-prefixed bytes (an unknown kind is skipped), then a
     *  glow step byte per part (Incandescence), then the slots for the route view (writeRouteSlots); then SixNode's
     *  elements. */
    @Override
    protected void publishBeforeElements(DataOutputStream stream) throws IOException {
        {
            stream.writeInt(host == null ? 0 : net.minecraft.world.level.block.Block.getId(host));
            byte[] cv = carved == null ? new byte[0] : carved.toByteArray();
            stream.writeShort(cv.length);
            stream.write(cv);
            stream.writeShort(parts.size());
            for (VoxelPart p : parts) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                p.serialize(new DataOutputStream(b));
                stream.writeUTF(p.kind());
                stream.writeShort(b.size());
                stream.write(b.toByteArray());
            }
            // the thermal cables' glow, one step byte per part (Incandescence; not in the parts' bytes: no re-mesh)
            stream.write(cables.glowSteps(parts));
            writeRouteSlots(stream);
            publishReadings(stream);
        }
    }

    /**
     * The fluid bus sensors' readings (each row's value), after the parts: not in their bytes, which the client hashes to
     * decide on a re-mesh (VoxelNodeEntity.readReadings). A count, then per sensor its part index and ROWS floats.
     */
    public void publishReadings(DataOutputStream stream) throws IOException {
        int n = 0;
        for (VoxelPart p : parts) if (p instanceof PipeSensorPart s && s.sensing == PipeSensorPart.BUS) n++;
        stream.writeShort(n);
        for (int i = 0; i < parts.size(); i++)
            if (parts.get(i) instanceof PipeSensorPart s && s.sensing == PipeSensorPart.BUS) {
                stream.writeShort(i);
                for (var row : s.rows) stream.writeFloat((float) row.value);
            }
    }

    /** Each part's glow step as published (0: dark), for tests. */
    public byte[] glowSteps() {
        return cables.glowSteps(parts);
    }

    /** The block's light: its elements' and its hot thermal cables' (Incandescence). */
    @Override
    public void recalculateLightValue() {
        int light = cables.glowLight();
        for (mods.eln.node.six.SixNodeElement e : sideElementList) if (e != null && !e.isBurnt()) light = Math.max(light, e.getLightValue());
        setLightValue(light);
    }

    /** For the probe (Jade): a headline, and with details the run's contents, ratings and fittings. */
    public java.util.LinkedHashMap<String, String> getWaila(boolean details) {
        return getWaila(details, -1);
    }

    /**
     * The lines for the part under the crosshair (its index in parts, or -1): that pipe, the pipe a fitting sits on, the
     * cables if it is a cable (Baughn 2026-10-28: with several pipes in a block, Jade showed one, not the one looked at);
     * with none, a burst pipe, else the first pipe, else the cables.
     */
    public java.util.LinkedHashMap<String, String> getWaila(boolean details, int hit) {
        var out = mods.eln.compat.jade.ProbeLines.of();
        VoxelPart aimed = hit >= 0 && hit < parts.size() ? parts.get(hit) : null;
        PipePart pipe = pipeOf(hit);
        if (pipe == null && !(aimed instanceof CablePart))
            for (VoxelPart p : parts) if (p instanceof PipePart pp && pp.fluid != null && (pipe == null || pp.burst)) pipe = pp;
        if (pipe == null) {
            int n = 0;
            CableNet.Conductor only = conductorOf(hit);
            for (CableNet.Conductor k : cables.conductors) {
                if (!k.valid() || (only != null ? k != only : k.face < 0)) continue;
                String key = n++ == 0 ? "Cable" : "Cable " + n;
                if (k.isBurntNow()) {
                    out.headline(only != null ? mods.eln.i18n.I18N.tr("State") : key, only != null ? mods.eln.i18n.I18N.tr("BURNT") : k.name() + ", BURNT");
                    continue;
                }
                if (k.port != null) {   // the field bus: its channels in use, by number and name
                    var b = k.port.bus();
                    if (b == null) {
                        out.headline(mods.eln.i18n.I18N.tr("Bus"), mods.eln.i18n.I18N.tr("No devices"));
                        continue;
                    }
                    int used = 0;
                    for (int c = 0; c < mods.eln.bus.BusChannel.COUNT; c++) if (b.inUse(c)) used++;
                    int devices = b.deviceCount();
                    out.headline(mods.eln.i18n.I18N.tr("Bus"), devices == 0 ? mods.eln.i18n.I18N.tr("No devices")
                        : (used == 1 ? mods.eln.i18n.I18N.tr("1 channel") : mods.eln.i18n.I18N.tr("%1$ channels", used)) + ", "
                        + (devices == 1 ? mods.eln.i18n.I18N.tr("1 device") : mods.eln.i18n.I18N.tr("%1$ devices", devices)));
                    var addresses = b.addresses();
                    boolean dup = false;
                    if (!addresses.isEmpty()) {
                        StringBuilder sb = new StringBuilder();
                        for (var e : addresses.entrySet()) {
                            if (e.getValue() > 1) dup = true;
                            sb.append(sb.length() == 0 ? "" : ", ").append(e.getKey()).append(e.getValue() > 1 ? " (" + e.getValue() + "x, DUPLICATE)" : "");
                        }
                        if (dup) out.headlineFirst(mods.eln.i18n.I18N.tr("Devices"), sb.toString());
                        else if (used == 0) out.headline(mods.eln.i18n.I18N.tr("Devices"), sb.toString());
                        else if (details) out.detail(mods.eln.i18n.I18N.tr("Devices"), sb.toString());
                    }
                    if (b.droppedTotal() > 0) {
                        out.headlineFirst(mods.eln.i18n.I18N.tr("Packets"), b.delivered() + " per tick, " + b.droppedTotal() + " dropped so far");
                    } else if (b.delivered() > 0 && details) {
                        out.detail(mods.eln.i18n.I18N.tr("Packets"), b.delivered() + " per tick");
                    }
                    int shownCh = 0;
                    for (int c = 0; c < mods.eln.bus.BusChannel.COUNT; c++) {
                        if (!b.inUse(c)) continue;
                        int w = b.writers(c);
                        String chKey = "  " + mods.eln.bus.BusChannel.label(c);
                        String chVal = mods.eln.misc.Utils.plotVolt("", b.value(c) * mods.eln.Eln.SVU)
                            + (w > 1 ? " from " + w + " writers" : w == 0 ? " unwritten" : "");
                        if (shownCh++ < 2) out.headline(chKey, chVal);
                        else if (details) out.detail(chKey, chVal);
                    }
                    continue;
                }
                if (k.load == null) {   // thermal cable
                    if (only != null) {
                        out.headline(mods.eln.i18n.I18N.tr("Temperature"), mods.eln.misc.Utils.plotCelsius("", k.thermal.Tc));
                        out.headline(mods.eln.i18n.I18N.tr("Thermal power"), mods.eln.misc.Utils.plotPower("", k.thermal.getPower()));
                    } else {
                        out.headline(key, k.name() + ": " + mods.eln.misc.Utils.plotCelsius("", k.thermal.Tc) + " " + mods.eln.misc.Utils.plotPower("", k.thermal.getPower()));
                    }
                    continue;
                }
                if (only != null) {
                    out.headline(mods.eln.i18n.I18N.tr("Voltage"), mods.eln.misc.Utils.plotVolt("", k.load.getU()));
                    out.headline(mods.eln.i18n.I18N.tr("Current"), mods.eln.misc.Utils.plotAmpere("", k.load.getI()));
                } else {
                    out.headline(key, k.name() + ": " + mods.eln.misc.Utils.plotVolt("", k.load.getU()) + " " + mods.eln.misc.Utils.plotAmpere("", k.load.getI()));
                }
                if (k.thermal != null) {
                    String tKey = only != null ? mods.eln.i18n.I18N.tr("Temperature") : key + " temperature";
                    String tVal = mods.eln.misc.Utils.plotCelsius("", k.thermal.Tc);
                    if (k.thermal.Tc >= 70.0) out.headline(tKey, tVal);
                    else if (details) out.detail(tKey, tVal);
                }
            }
            return out;
        }
        // (pipe sensors: several to a block, plan #653; same-kind ones numbered by their place in the block, so each keeps
        // its key whichever is aimed at; the one aimed at first, its entry's headline)
        java.util.Map<VoxelPart, String> sensorKeys = new java.util.LinkedHashMap<>();
        java.util.Map<String, Integer> seen = new java.util.HashMap<>();
        for (VoxelPart p : parts)
            if (p instanceof PipeSensorPart s) {
                int k = seen.merge(s.name(), 1, Integer::sum);
                sensorKeys.put(s, k == 1 ? s.name() : s.name() + " " + k);
            }
        if (aimed instanceof PipeSensorPart own) out.headline(sensorKeys.get(own), sensorLine(own));
        var n = mods.eln.fluid.FluidWorld.nodeFor(pipe.fluid);
        double workPa = pipe.workingPa(n.T()), burstPa = pipe.burstPa(n.T());
        String pWarn = pipe.burst ? ", " + mods.eln.i18n.I18N.tr("BURST")
            : n.P() >= 0.85 * burstPa ? ", " + mods.eln.i18n.I18N.tr("near bursting")
            : n.P() > workPa ? ", " + mods.eln.i18n.I18N.tr("over working pressure") : "";
        out.headline(mods.eln.i18n.I18N.tr("Pressure"), EaUnits.pressureLine(n) + pWarn);
        out.headline(mods.eln.i18n.I18N.tr("Contents"), EaUnits.pipeContents(n));
        EaUnits.putPipeLiquid(out, n, details);
        for (VoxelPart p : parts)
            if (p instanceof SafetyValvePart sv && sv.breather) {
                String name = mods.eln.i18n.I18N.tr("Breather valve");
                out.headline(out.containsKey(name) ? name + " " + out.size() : name,
                    n.level() >= Math.min(sv.draw(), 0.95) && n.liquidVolume() > 0 ? mods.eln.i18n.I18N.tr("Shut by liquid") : sv.ventShown > 0 ? mods.eln.i18n.I18N.tr("Venting gas")
                        : sv.airShown > 0 ? mods.eln.i18n.I18N.tr("Drawing air") : mods.eln.i18n.I18N.tr("Idle"));
            } else if (p instanceof SafetyValvePart sv) {
                String name = sv.purge ? mods.eln.i18n.I18N.tr("Purge valve") : mods.eln.i18n.I18N.tr("Safety valve");
                out.headline(out.containsKey(name) ? name + " " + out.size() : name,
                    String.format(sv.purge ? "%.1f bar%s" : "%.0f bar%s", sv.setPa / 1e5, sv.opening(n.P()) <= 0 ? ""
                        : sv.purge && n.level() >= 0.999 ? ", " + mods.eln.i18n.I18N.tr("shut by liquid") : sv.purge ? ", " + mods.eln.i18n.I18N.tr("venting gas") : ", " + mods.eln.i18n.I18N.tr("blowing")));
            }
        for (VoxelPart p : parts)
            if (p instanceof ValvePart v) out.headline(switch (v.mode) {
                case ValvePart.CONTROL -> mods.eln.i18n.I18N.tr("Control valve");
                case ValvePart.THROTTLE -> mods.eln.i18n.I18N.tr("Throttle valve");
                case ValvePart.PRESSURE -> mods.eln.i18n.I18N.tr("Pressure valve");
                default -> mods.eln.i18n.I18N.tr("Valve");
            }, v.mode == ValvePart.ON_OFF ? (v.open ? mods.eln.i18n.I18N.tr("Open") : mods.eln.i18n.I18N.tr("Shut"))
                : v.mode == ValvePart.PRESSURE ? String.format("%s %.1f bar%s, %s",
                    v.pmode == ValvePart.RELIEF ? mods.eln.i18n.I18N.tr("Relief") : mods.eln.i18n.I18N.tr("Reducing"),
                    v.setPoint() / 1e5, v.signalled() ? " (" + mods.eln.i18n.I18N.tr("signal") + ")" : "", mods.eln.i18n.I18N.tr("%1$ open", mods.eln.misc.Utils.plotPercent(v.opening())))
                : mods.eln.i18n.I18N.tr("%1$ open", mods.eln.misc.Utils.plotPercent(v.opening())));
        for (VoxelPart p : parts)
            if (p instanceof PipeSensorPart s) out.headline(sensorKeys.get(s), sensorLine(s));
        // a fitting from before the pins (Baughn 2026-12-02: to be replaced, or given its pin by the wrench or a route)
        for (VoxelPart p : parts)
            if (p instanceof SignalFitting f && f.hasSignal() && !f.pinned())
                out.headline(mods.eln.i18n.I18N.tr("Signal"), mods.eln.i18n.I18N.tr("old fitting: replace it, or give it a pin with the wrench"));
        EaUnits.putViscosity(out, n, details);
        if (!details) return out;
        out.detail(mods.eln.i18n.I18N.tr("Run volume"), String.format("%.2f L", n.volume * 1000));
        out.detail(mods.eln.i18n.I18N.tr("Rated"), EaUnits.rating(workPa, burstPa));
        for (VoxelPart p : parts) if (p instanceof AdapterPart a) out.detail(mods.eln.i18n.I18N.tr("Adapter"), net.minecraft.core.Direction.from3DDataValue(a.face).getName());
        return out;
    }

    /** A pipe sensor's Jade line: its reading of full scale, its output volts, and its pin: wired or not (an old one's
     *  wiring has a line of its own). */
    String sensorLine(PipeSensorPart s) {
        if (s.sensing == PipeSensorPart.BUS) {
            // (its rows in use: reading and channel)
            List<String> rs = new ArrayList<>();
            for (var r : s.rows) if (r.what != PipeSensorPart.Row.OFF) rs.add(PipeSensorPart.rowText(r, null));
            String line = rs.isEmpty() ? mods.eln.i18n.I18N.tr("no readings set") : String.join(", ", rs);
            return line + ", " + (pinWired(s) ? mods.eln.i18n.I18N.tr("on a bus") : mods.eln.i18n.I18N.tr("pin not wired"));
        }
        String line = String.format(s.sensing == PipeSensorPart.PRESSURE ? "%.2f %s of %.0f: %.1f V" : "%.0f %s of %.0f: %.1f V",
            s.reading, s.unit(), s.scale, s.share() * mods.eln.Eln.SVU);
        if (s.pin) line += ", " + (pinWired(s) ? mods.eln.i18n.I18N.tr("on its pin") : mods.eln.i18n.I18N.tr("pin not wired"));
        return line;
    }

    /** The multimeter on a part: its cable's voltage and current, or its pipe run's pressure and contents (the run's
     *  lump: the piece's own node is only written back after each step); the temperature is the thermometer's part (an
     *  all-meter shows both). */
    public String multiMeterString(int part) {
        CableNet.Conductor k = conductorOf(part);
        if (k != null && k.load != null)
            return k.d.signalWire ? mods.eln.misc.Utils.plotSignal(k.load.getU(), k.load.getI()) : mods.eln.misc.Utils.plotUIP(k.load.getU(), k.load.getI());
        PipePart pipe = pipeOf(part);
        if (pipe == null) return "";
        var n = mods.eln.fluid.FluidWorld.nodeFor(pipe.fluid);
        return EaUnits.pressureOf(n) + (pipe.burst ? ", " + mods.eln.i18n.I18N.tr("BURST") : "") + "; " + EaUnits.composition(n) + "  ";
    }

    /** The thermometer on a part: its cable's or its pipe run's temperature. */
    public String thermoMeterString(int part) {
        CableNet.Conductor k = conductorOf(part);
        if (k != null && k.thermal != null) return mods.eln.misc.Utils.plotCelsius("T", k.thermal.Tc);
        PipePart pipe = pipeOf(part);
        return pipe == null ? "" : mods.eln.api.Meters.celsius(mods.eln.fluid.FluidWorld.nodeFor(pipe.fluid).T() - 273.15) + "  ";
    }

    /** By side (a face's hosted device; else the block's first cable, then its first pipe: callers without a hit). */
    @Override
    public String multiMeterString(Direction side) {
        if (sideElementList[side.getInt()] != null) return super.multiMeterString(side);
        return multiMeterString(firstPart());
    }

    @Override
    public String thermoMeterString(Direction side) {
        if (sideElementList[side.getInt()] != null) return super.thermoMeterString(side);
        return thermoMeterString(firstPart());
    }

    /** The first live cable's piece, else the first pipe (the readings without a hit). */
    private int firstPart() {
        for (CableNet.Conductor k : cables.live())
            if (!k.parts.isEmpty()) return parts.indexOf(k.parts.get(0));
        for (int i = 0; i < parts.size(); i++) if (parts.get(i) instanceof PipePart pp && pp.fluid != null) return i;
        return -1;
    }

    public boolean playerAskToBreakPart(Player player, int index) {
        boolean was = creativeRemoval;
        creativeRemoval = player != null && player.isCreative();
        try {
            return removePart(index, player == null || !player.isCreative());
        } finally {
            creativeRemoval = was;
        }
    }

    /** A creative player is taking a part out: what rests on it breaks, but drops nothing, as the part itself doesn't. */
    private boolean creativeRemoval;
}
