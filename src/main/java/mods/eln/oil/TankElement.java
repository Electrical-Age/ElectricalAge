package mods.eln.oil;

import mods.eln.fluid.FluidWorld;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.node.NodePeriodicPublishProcess;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * TankDescriptor: one fluid-core vessel and its ports; it bursts over its rating. Blocks of a tier filling a box are one
 * vessel (TankGroup): `own` is this block's share, `vessel` the node in use (its own, or the box's).
 */
public class TankElement extends TransparentNodeElement implements FluidDevice, mods.eln.fluid.FluidPlacement.Turnable {
    final TankDescriptor desc;

    /** Its tier's descriptor (ratings, the pipe that suits it). */
    public TankDescriptor descriptor() {
        return desc;
    }
    /** Its ports' conductance (m^3): made for a large alloy pipe (they take any; the pipe's own end limits a smaller one). */
    public static final double PORT_K = mods.eln.node.voxel.PipePart.LARGE_END_K;
    /** Heat it trades with the air where it stands (W/K; its node's wall link, FluidNode.wallUA): a bare steel vessel's. */
    static final double LOSS_W_PER_K = 1.0;
    /** The low (liquid) and high (vapour) side ports' heights (voxels, on the pipe lattice). */
    public static final int LOW = 4, HIGH = 12;
    /** Half a side flange's bore (px): a small pipe's. */
    static final int FLANGE_HALF = 1;
    /** Its ports' names (the HUD line): one vessel, so they differ only by where they draw. */
    static final String TOP_LABEL = I18N.tr("Top port"), BOTTOM_LABEL = I18N.tr("Bottom port"),
        LOW_LABEL = I18N.tr("Low side port"), HIGH_LABEL = I18N.tr("High side port");
    public FluidNode vessel, own;
    /** The box it is part of, or null alone. */
    public TankGroup group;
    private double[] loaded;
    private List<FluidPort> ports = List.of();
    /** The water's share of its volume, and whether its gas is mostly steam, last published (the sight glass). */
    float shownFill = -1;
    boolean shownSteam;
    int shownLayers;

    /** Its liquid layers for the sight glass, from the bottom: each one's top (share of the volume) and colour. */
    float[] layerTops() {
        return SightGlass.tops(vessel);
    }

    int[] layerColours() {
        return SightGlass.colours(vessel);
    }

    /** What the sight glass's layers look like, to publish when it changes: their count and colours, tops to 2 %. */
    int layerSignature() {
        if (vessel == null || vessel.layers() <= 1) return 0;
        int h = vessel.layers();
        for (float t : layerTops()) h = 31 * h + Math.round(t * 50);
        for (int c : layerColours()) h = 31 * h + c;
        return h;
    }
    /**
     * Which of its ports have something coupled to them (Baughn: a flange only where a pipe meets it; 2026-10-29 for a
     * merged box, 2026-11-03 for a lone tank too): bit 2 * face + (0 low, 1 high) for the side faces (Direction 3D
     * values 2..5), bit 12 the top, bit 13 the underside. Published when it changes.
     */
    public int coupled;
    /**
     * Connected pipe spec per coupled port (indexed by port bit 4..12: side low/high, top): 0 if uncoupled, else
     * (alloy ? 0x80 : 0) | clamp(round(drawn * 16), 1, 127). Published whenever a port couples or its pipe changes.
     */
    public int[] portSpec = new int[13];
    private int portCheck;

    /** Whether TankRender draws a port continuation and collar for tank port q (all ports except the underside). */
    public static boolean drawsPort(FluidPort q) {
        return q != null && q.face() != 0;
    }

    public TankElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        desc = (TankDescriptor) d;
        water = new TankLiquid(desc.workingPa, () -> group == null ? null : group.master().water);
        slowProcessList.add(new NodePeriodicPublishProcess(node, 2, 1));
        slowProcessList.add(time -> {
            if (vessel == null) return;
            if (vessel.P() > desc.burstPa)
                new mods.eln.sim.process.destruct.Failure(TankElement.this).pressureVessel(() -> flashEnergy(vessel))
                    .fail(mods.eln.sim.process.destruct.FailureCause.OVERPRESSURE, vessel.P());
            if (Math.abs(fill() - shownFill) > 0.02 || steamy() != shownSteam || layerSignature() != shownLayers) needPublish();
            // a lone tank whose neighbours fill a box with it re-forms the box (AdventurAgent 2026-10-29: a 2 x 2 x 2 iron
            // tank came back from a server restart as eight one-block tanks; not reproduced in a reload test: the log line
            // says when this catches one)
            if (group == null && ++boxCheck % 20 == 0 && !neighbours().isEmpty() && TankGroup.wouldBox(this)) {
                List<TankElement> seeds = neighbours();
                seeds.add(this);
                TankGroup.regroup(seeds, null);
                if (group != null) mods.eln.Eln.LOG.info("Electrical Age: tank box at {} re-formed late ({} tanks)", node.coordonate, group.members.size());
            }
            if (portCheck-- <= 0) {
                portCheck = 9;
                refreshCoupled();
            }
        });
    }

    /**
     * What n's contents set free flashing to 1 atm (J), of a tank or a tank vehicle: the blast of its burst. Their energy
     * over what stays as liquid there: at its boiling point at the most, so cold liquid sets nothing free.
     */
    public static double flashEnergy(mods.eln.sim.fluid.FluidNode n) {
        var reg = mods.eln.sim.fluid.SpeciesRegistry.get();
        double T = n.T(), e = n.energy;
        for (int id = 0; id < n.speciesBound(); id++) {
            var s = reg.byId(id);
            if (!s.gas()) e -= n.mass(id) * s.uLiquid(s.condensable() ? Math.min(T, s.tb) : T);
        }
        return e;
    }

    /** Recompute coupled port bitmask and connected pipe specs, publishing on any change. Returns true if republished. */
    public boolean refreshCoupled() {
        int[] specs = new int[13];
        int c = coupledPorts(specs);
        if (c != coupled || !java.util.Arrays.equals(specs, portSpec)) {
            coupled = c;
            portSpec = specs;
            needPublish();
            return true;
        }
        return false;
    }

    private int boxCheck;

    /** The liquid's share of its volume (all its liquids). */
    public double fill() {
        return vessel == null ? 0 : Math.min(1, vessel.liquidVolume() / vessel.volume);
    }

    /** Whether its gas is mostly steam (over half its pressure; else air, or nothing to see): the sight glass shows it. */
    public boolean steamy() {
        return vessel != null && vessel.mVapour() > 1e-7 && vessel.pVapour() > 0.5 * vessel.P();
    }

    /** Its liquid as a fluid capability (buckets; another mod's pipes): a view of its vessel (TankLiquid). */
    public final TankLiquid water;

    @Override
    public Object getFluidHandler() {
        return water;
    }

    /** The vessel takes what a bucket or a pipe put in or took out since the last step, then shows its liquid again. */
    public void syncWater() {
        if (vessel == null) return;
        water.sync(vessel, own.wallT);   // (at the ambient)
        showWater();
    }

    /** The round of its box's steps it last stepped in (TankGroup.stepping). */
    long round;

    /** This block's wall to the ambient where it stands now (K; Ambient). True if that changed. */
    boolean refreshWall() {
        double k = mods.eln.sim.Ambient.kelvin(node.coordonate);
        if (own.wallT == k) return false;
        own.wallT = k;
        return true;
    }

    /** The ambient (K) its vessel's wall is at: where it stands, or its box's blocks' mean. */
    public double ambientK() {
        return vessel == null ? mods.eln.sim.Ambient.kelvin(node.coordonate) : vessel.wallT;
    }

    public void showWater() {
        if (vessel != null) water.show(vessel);
    }

    @Override
    public void beforeFluidStep(double dt) {
        // (the ambient asked for before every step, as pipe walls' is: Ambient keeps it between, and the solve's threads
        // only read the wall. A box's once, by whichever block steps first, for all of them)
        if (group != null) group.stepping(this);
        else if (own != null) refreshWall();
        syncWater();
    }

    @Override
    public void afterFluidStep(double dt) {
        showWater();
    }

    @Override
    public Object fluidLevel() {
        return node.coordonate.dimention;
    }

    @Override
    public List<FluidPort> fluidPorts() {
        return ports;
    }

    @Override
    public Object machine() {
        return group == null ? this : group;
    }

    /** A side face's port spot at height y (voxels): the face's other axes in x, y, z order (FluidPort.at). */
    public static int sideSpot(int face, int y) {
        return face <= 3 ? 8 * 17 + y : y * 17 + 8;   // (north/south: x then y; west/east: y then z)
    }

    @Override
    public Direction[] fronts() {
        // (one of a box, or about to be: it stays as placed; turning would re-form the box under it)
        if (group != null || !neighbours().isEmpty()) return new Direction[]{front};
        return mods.eln.fluid.FluidPlacement.horizontal();
    }

    @Override
    public void remakePorts() {
        long at = node.coordonate.pos().asLong();
        List<FluidPort> out = new ArrayList<>();
        if (group == null) {
            out.add(new FluidPort(vessel, at, 1, 1.0, PORT_K).labelled(TOP_LABEL));   // top: vapour
            out.add(new FluidPort(vessel, at, 0, 0.0, PORT_K).labelled(BOTTOM_LABEL));   // bottom: liquid
            // (side ports draw at their true height, Baughn 2026-11-10: the low flange at its bottom edge, as liquid leaves a
            // flange over its bottom; the high flange at its own height, its centre (Baughn 2026-11-24: at its top edge,
            // liquid piped into it stood in the pipe); below the low flange is dead space, as in a real tank: drain it from
            // the underside port, now that a tank needs no floor)
            for (Direction d : new Direction[]{front.left(), front.right(), front.back()}) {
                int f = d.toEnumFacing().get3DDataValue();
                out.add(new FluidPort(vessel, at, f, (LOW - FLANGE_HALF) / 16.0, PORT_K, sideSpot(f, LOW)).labelled(LOW_LABEL));    // low: liquid
                out.add(new FluidPort(vessel, at, f, HIGH / 16.0, PORT_K, sideSpot(f, HIGH)).labelled(HIGH_LABEL));  // high: vapour
            }
        } else {
            // in a box: the ports on its outer faces, each drawing at its height in the whole vessel
            var c = node.coordonate;
            int j = c.y - group.y0, h = group.sy;
            if (j == h - 1) out.add(new FluidPort(vessel, at, 1, 1.0, PORT_K).labelled(TOP_LABEL));
            if (j == 0) out.add(new FluidPort(vessel, at, 0, 0.0, PORT_K).labelled(BOTTOM_LABEL));
            for (Direction d : new Direction[]{Direction.XN, Direction.XP, Direction.ZN, Direction.ZP}) {
                if (TankGroup.neighbour(this, d, null) != null && group.members.contains(TankGroup.neighbour(this, d, null))) continue;
                int f = d.toEnumFacing().get3DDataValue();
                // (at their true height, Baughn 2026-11-10; the bottom row's low ports used to dip to the floor, since a
                // box tank 9 % full gave nothing at its low flange and nothing could be piped under a tank: now one can)
                out.add(new FluidPort(vessel, at, f, (j * 16 + LOW - FLANGE_HALF) / (16.0 * h), PORT_K, sideSpot(f, LOW)).labelled(LOW_LABEL));
                out.add(new FluidPort(vessel, at, f, (j * 16 + HIGH) / (16.0 * h), PORT_K, sideSpot(f, HIGH)).labelled(HIGH_LABEL));
            }
        }
        ports = out;
    }

    /** Which of its ports couple to a port of whatever is beside it (a pipe's end, a device's flange; FluidPlacement.partners): see `coupled`. */
    int coupledPorts(int[] specs) {
        int mask = 0;
        var level = node.coordonate.world();
        for (FluidPort p : ports) {
            var partners = mods.eln.fluid.FluidPlacement.partners(level, p);
            if (partners.isEmpty()) continue;
            int bit;
            if (p.face() == 0) bit = 13;   // (its underside port: counted, not drawn)
            else if (p.face() == 1) bit = 12;
            else if (p.face() >= 2) bit = 2 * p.face() + (p.at() == sideSpot(p.face(), HIGH) ? 1 : 0);
            else continue;
            mask |= 1 << bit;
            if (specs != null && bit < specs.length) specs[bit] = encodePortPipe(level, p);
        }
        return mask;
    }

    /** Connected pipe's drawn width and metal for port p (matched by FluidWorld.couples on the neighbour's pipes; default: tank's tier). */
    private int encodePortPipe(net.minecraft.world.level.Level level, FluidPort p) {
        var spec = mods.eln.node.voxel.PipeSpec.ofTier(desc.pipeTier());
        if (level != null) {
            long facing = mods.eln.fluid.FluidWorld.facing(p);
            var there = net.minecraft.core.BlockPos.of(facing);
            var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(there, level));
            if (n instanceof mods.eln.node.voxel.VoxelNode v) {
                outer:
                for (var part : v.parts)
                    if (part instanceof mods.eln.node.voxel.PipePart pipe)
                        for (FluidPort qp : pipe.ports(facing))
                            if (mods.eln.fluid.FluidWorld.couples(p, qp)) {
                                spec = pipe.spec;
                                break outer;
                            }
            }
        }
        int w = Math.max(1, Math.min(127, (int) Math.round(spec.drawn() * 16)));
        return (spec.alloy() ? 0x80 : 0) | w;
    }

    /** The tanks of its tier on its six sides (for regrouping). */
    List<TankElement> neighbours() {
        List<TankElement> out = new ArrayList<>();
        for (Direction d : TankGroup.DIRS) {
            TankElement o = TankGroup.neighbour(this, d, null);
            if (o != null) out.add(o);
        }
        return out;
    }

    @Override
    public void connectJob() {
        super.connectJob();
        if (vessel != null) {
            remakePorts();
            FluidWorld.add(this);
            // (with its neighbours: a box may form)
            List<TankElement> seeds = neighbours();
            seeds.add(this);
            TankGroup.regroup(seeds, null);
            showWater();
            portCheck = 0;
            refreshCoupled();
        }
    }

    /**
     * The box this wreck was part of when it burst (x0 y0 z0 sx sy sz; null alone, or once the box is broken up): a box
     * bursts as one (Baughn 2026-12-04, todo #710), and its lowest corner draws one torn shell over all of it. Saved
     * "wreckBox" (additive: an older jar draws each block's own wreck).
     */
    int[] wreckBox;

    @Override
    public java.util.Collection<mods.eln.sim.fluid.FluidNode> burstVessels() {
        return vessel == null ? List.of() : List.of(vessel);
    }

    /**
     * A burst tank holds air (TransparentNodeElement.onWrecked). A box bursts whole (Baughn 2026-12-04: one tear for the
     * box): every block of it is wrecked with this one, by the one blast this one's failure made, and remembers the box.
     */
    @Override
    protected void onWrecked() {
        if (group != null) {
            TankGroup g = group;
            int[] box = {g.x0, g.y0, g.z0, g.sx, g.sy, g.sz};
            List<TankElement> members = new ArrayList<>(g.members);
            for (TankElement m : members) {
                m.group = null;
                m.vessel = m.own;
                m.wreckBox = m == this || !m.isBurnt() ? box.clone() : null;   // (one burnt before, not wrecked, stays out of it)
                if (m.own != null) m.own.fill(0, mods.eln.sim.fluid.Water.P_ATM, mods.eln.sim.Ambient.kelvin(m.node.coordonate));
                m.needPublish();
            }
            for (TankElement m : members)
                if (m != this && !m.isBurnt()) m.wreck(getBurnt(), getBurntKind(), getBurntValue());
            return;
        }
        leaveGroup();
        if (own != null) own.fill(0, mods.eln.sim.fluid.Water.P_ATM, mods.eln.sim.Ambient.kelvin(node.coordonate));
        vessel = own;
    }

    /** Out of its box: the box's contents written back to its members, the rest re-formed without this one. */
    private void leaveGroup() {
        if (group == null) return;
        TankGroup g = group;
        g.writeBack();
        List<TankElement> rest = new ArrayList<>(g.members);
        rest.remove(this);
        group = null;
        vessel = own;
        TankGroup.regroup(rest, this);
    }

    /** The wrecked box's blocks (their elements, loaded or not: null where not loaded or no longer this box's wreck). */
    private List<TankElement> wreckBoxMembers(boolean[] broken) {
        List<TankElement> out = new ArrayList<>();
        int[] b = wreckBox;
        for (int x = 0; x < b[3]; x++)
            for (int y = 0; y < b[4]; y++)
                for (int z = 0; z < b[5]; z++) {
                    var here = node.coordonate;
                    var c = here.newWithOffset(b[0] + x - here.x, b[1] + y - here.y, b[2] + z - here.z);
                    if (mods.eln.node.NodeManager.instance.getNodeFromCoordonate(c) instanceof TransparentNode n
                        && n.element instanceof TankElement t && t.desc == desc && t.isWrecked() && !n.isDestructing()
                        && java.util.Arrays.equals(t.wreckBox, b)) out.add(t);
                    else if (c.getBlockExist()) broken[0] = true;   // (not loaded and no node: taken as still there)
                }
        return out;
    }

    /** Whether its wrecked box is still whole (every loaded block of it is a wreck of it); if not, it draws alone. */
    private boolean wreckBoxWhole() {
        if (wreckBox == null) return false;
        boolean[] broken = {false};
        wreckBoxMembers(broken);
        return !broken[0];
    }

    /** Blocks of its burst box are spared by its blast (Wreck.ownBlock): the box stays standing as one wreck. */
    @Override
    public boolean wreckedWith(TransparentNodeElement other) {
        return wreckBox != null && other instanceof TankElement t && t.desc == desc && java.util.Arrays.equals(t.wreckBox, wreckBox);
    }

    /** The box it is drawn as part of (x0 y0 z0 sx sy sz), or null alone: its box, or while it is whole the burst box its
     *  wreck belongs to. */
    public int[] drawnBox() {
        if (group != null) return new int[]{group.x0, group.y0, group.z0, group.sx, group.sy, group.sz};
        return wreckBoxWhole() ? wreckBox.clone() : null;
    }

    /** A wrecked box's block broken or repaired: the box breaks up, and every block of it draws its own wreck again. */
    private void breakWreckBox() {
        if (wreckBox == null) return;
        for (TankElement t : wreckBoxMembers(new boolean[1])) {
            if (t == this) continue;
            t.wreckBox = null;
            t.needPublish();
        }
        wreckBox = null;
        needPublish();
    }

    @Override
    public void repair() {
        breakWreckBox();
        super.repair();
    }

    /** (Here, not in the disconnect: a block frozen by Stasis is broken without one.) */
    @Override
    public void onBreakElement() {
        breakWreckBox();
        super.onBreakElement();
    }

    @Override
    public void disconnectJob() {
        super.disconnectJob();
        FluidWorld.remove(this);
        // Only a block that goes away splits the box (its share leaves with it, the rest re-form). One merely out of the
        // simulation (frozen by Stasis, reconnected after a neighbour's block changed) stays in it: splitting there left
        // the running rest as lone tanks whenever its reconnect was vetoed, on every boot of lab anvil (the late
        // re-form below then caught it); it re-forms the box with its neighbours when it connects again.
        if (node.isDestructing()) leaveGroup();
    }

    @Override
    public void initialize() {
        own = new FluidNode(desc.volume, node.coordonate.y, 1.0, false);
        own.wallUA = LOSS_W_PER_K;
        own.wallT = mods.eln.sim.Ambient.kelvin(node.coordonate);
        if (loaded != null) {
            mods.eln.fluid.FluidSaves.restore(own, loaded, own.wallT, node.coordonate);
            own.update();
        } else own.fill(0, Water.P_ATM, own.wallT);
        vessel = own;
        remakePorts();
        connect();
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        return 0;
    }

    @Override
    public String multiMeterString(Direction side) {
        return "";
    }

    @Override
    public String thermoMeterString(Direction side) {
        return vessel == null ? "" : mods.eln.misc.Utils.plotCelsius("T:", vessel.T() - mods.eln.sim.PhysicalConstant.Tref);
    }

    @Override
    public boolean onBlockActivated(net.minecraft.world.entity.player.Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public void networkSerialize(java.io.DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            shownFill = (float) fill();
            stream.writeFloat(shownFill);
            shownSteam = steamy();
            stream.writeBoolean(shownSteam);
            // (its layers: none for one liquid, which the glass draws as before)
            shownLayers = layerSignature();
            float[] tops = shownLayers == 0 ? new float[0] : layerTops();
            int[] cols = shownLayers == 0 ? new int[0] : layerColours();
            stream.writeByte(tops.length);
            for (int l = 0; l < tops.length; l++) {
                stream.writeFloat(tops[l]);
                stream.writeInt(cols[l]);
            }
            // the box: whether it draws it (its lowest corner), and its size (a lone tank: 1 1 1)
            // (a burst box's wrecks as the box was: its lowest corner draws one torn shell over all of it)
            var c = node.coordonate;
            int[] box = drawnBox();
            boolean draws = box == null || (c.x == box[0] && c.y == box[1] && c.z == box[2]);
            stream.writeBoolean(draws);
            stream.writeByte(box == null ? 1 : box[3]);
            stream.writeByte(box == null ? 1 : box[4]);
            stream.writeByte(box == null ? 1 : box[5]);
            stream.writeShort(coupled);
            // (its place in the box, for the nozzles from its flanges in to the box's shell)
            stream.writeByte(box == null ? 0 : c.x - box[0]);
            stream.writeByte(box == null ? 0 : c.y - box[1]);
            stream.writeByte(box == null ? 0 : c.z - box[2]);
            for (int b = 4; b <= 12; b++) if ((coupled & (1 << b)) != 0) stream.writeByte(portSpec[b]);
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        if (group != null) group.writeBack();   // (its share of the box)
        if (own != null) {
            // (to float precision: a box re-formed on load from these shares and written back differs in the last bits)
            nbt.putDouble("vesselW", (float) own.mWater);
            nbt.putDouble("vesselA", (float) own.mAir);
            nbt.putDouble("vesselU", (float) own.energy);
            mods.eln.fluid.FluidSaves.putExtra(nbt, "vesselS", own);
            nbt.putInt("vesselFv", mods.eln.fluid.FluidSaves.FORMAT);
        }
        if (wreckBox != null) nbt.putIntArray("wreckBox", wreckBox);
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        if (nbt.contains("vesselW"))
            loaded = mods.eln.fluid.FluidSaves.array(nbt, "vessel");
        int[] box = nbt.getIntArray("wreckBox").orElse(null);
        wreckBox = isWrecked() && box != null && box.length == 6 ? box : null;
    }

    /**
     * Baughn 2026-11-25: a broken tank drops as an item that keeps its contents (any mix, a partial fill, a gas), frozen
     * until placed back; a block of a box takes its share, by layer (TankGroup.share), and the rest keeps the rest. One
     * that holds what a fresh tank does (TankContents.empty), or is over its burst pressure, drops plain, so it stacks. Called as the block breaks, before
     * the node leaves the box (disconnectJob), which then re-forms the rest from their shares without this one's.
     */
    @Override
    public net.minecraft.world.item.ItemStack getDropItemStack() {
        if (own == null) return desc.newItemStack();
        // (what buckets and other mods' pipes put in or took out since the last step first: a box's go through its master's view)
        for (TankElement m : group == null ? List.of(this) : group.members) m.syncWater();
        if (group != null) group.writeBack();
        return desc.dropStack(own);
    }

    /** Middle-click gives a plain tank: a copy of its contents is not a pick. */
    @Override
    public net.minecraft.world.item.ItemStack getPickItemStack() {
        return desc.newItemStack();
    }

    /** A tank item's contents (TankContents) go into the placed tank as they were taken: initialize restores them. */
    @Override
    public void readItemStack(net.minecraft.world.item.ItemStack stack) {
        TankContents c = stack.get(mods.eln.registry.ElnRegistry.TANK_CONTENTS.get());
        if (c != null) loaded = c.saved();
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        if (vessel == null) return info;
        desc.putProbe(info, vessel);
        info.detail(I18N.tr("Vessel"), group == null ? I18N.tr("1 block") : String.format("%d×%d×%d (%.0f B)", group.sx, group.sy, group.sz,
            vessel.volume * Water.RHO_L / EaUnits.KG_PER_MB_WATER / 1000));
        int piped = 0;
        for (TankElement t : group == null ? List.of(this) : group.members) piped += Integer.bitCount(t.coupled);
        info.detail(I18N.tr("Pipes"), piped == 0 ? I18N.tr("None connected") : String.format(I18N.tr("%d connected"), piped));
        return info;
    }
}
