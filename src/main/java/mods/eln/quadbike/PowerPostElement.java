package mods.eln.quadbike;

import mods.eln.api.element.ElementMachine;
import mods.eln.api.element.Machines;
import mods.eln.bed.PlotGrid;
import mods.eln.compat.jade.ProbeLines;
import mods.eln.fluid.FluidPlacement;
import mods.eln.i18n.I18N;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.MachinePowered;
import mods.eln.node.NodeManager;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * A Vehicle Power Post (PowerPostDescriptor): a 48 V producer whose energy a parked vehicle brings. The vehicle finds the
 * post (near) and gives to it each tick (give), so when it drives off, is unloaded or its time is stopped, the power ends by
 * itself; the post keeps only who gave last, and nothing of it is saved. One vehicle at a time.
 */
public class PowerPostElement extends TransparentNodeElement implements MachinePowered, FluidPlacement.Turnable {
    /** How far a vehicle's middle may be from the post's (blocks). */
    public static final double REACH = 4;
    /** Ticks without a word from its vehicle after which it is free. */
    static final int GONE_AFTER = 10;

    public final ElementMachine machine;
    private @Nullable Entity vehicle;
    private long heard;
    /** Taking energy until its buffer is full; then not before that is half empty, or a leak of a milliwatt would keep the engine running. */
    private boolean filling = true;

    public PowerPostElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        machine = Machines.forElement(this, PowerPostDescriptor.spec());
    }

    // ---- in a trailer

    /** Is it the socket in a trailer's headboard (HeadboardSocket), not a post of its own? */
    public boolean isSocket() {
        return PlotGrid.contains(pos());
    }

    /** A trailer's part drops nothing. */
    @Override
    public ItemStack getDropItemStack() {
        return isSocket() ? ItemStack.EMPTY : super.getDropItemStack();
    }

    @Override
    public Direction[] fronts() {
        return isSocket() ? new Direction[]{front} : FluidPlacement.horizontal();
    }

    // ---- the vehicle's side

    /** Where the lead comes out of a post's top. */
    public static Vec3 gland(BlockPos post) {
        return new Vec3(post.getX() + 0.5, post.getY() + 0.96, post.getZ() + 0.5);
    }

    /** The nearest post in reach of the vehicle that no other one is at, or null. */
    static @Nullable PowerPostElement near(Entity v) {
        PowerPostElement best = null;
        double d = REACH * REACH;
        int r = (int) REACH;
        for (BlockPos p : BlockPos.betweenClosed(v.blockPosition().offset(-r, -r, -r), v.blockPosition().offset(r, r, r))) {
            double e = Vec3.atBottomCenterOf(p).distanceToSqr(v.position());
            if (e > d || !(v.level().getBlockState(p).getBlock() instanceof mods.eln.node.transparent.TransparentNodeBlock)) continue;
            if (NodeManager.instance.getTransparentNodeFromCoordinate(new Coordonate(p, v.level())) instanceof PowerPostElement post && post.freeFor(v)) {
                best = post;
                d = e;
            }
        }
        return best;
    }

    private @Nullable Entity vehicle() {
        if (vehicle != null && (vehicle.isRemoved() || Math.abs(vehicle.level().getGameTime() - heard) > GONE_AFTER)) vehicle = null;
        return vehicle;
    }

    private static boolean canGive(Entity v) {
        return !(v instanceof QuadBike q) || q.hasUsableFuel();
    }

    private boolean freeFor(Entity v) {
        Entity has = vehicle();
        return has == null || has == v || !canGive(has) && canGive(v);   // (one that ran dry gives way)
    }

    /** Can the vehicle go on giving to it: still standing, in reach and not taken? */
    boolean holds(Entity v) {
        return NodeManager.instance.getNodeFromCoordonate(node.coordonate) == node && freeFor(v)
            && Vec3.atBottomCenterOf(pos()).distanceToSqr(v.position()) <= REACH * REACH;
    }

    /** The vehicle's energy for this tick (J, 0 when it has none; it stays connected); what the post took. */
    public double give(Entity v, double joules) {
        vehicle = v;
        heard = v.level().getGameTime();
        if (machine.bufferJoules() <= machine.bufferCapacityJoules() / 2) filling = true;
        if (!filling) return 0;
        double took = machine.giveJoules(joules);
        filling = machine.bufferJoules() < machine.bufferCapacityJoules() * (1 - 1e-6);
        return took;
    }

    BlockPos pos() {
        return node.coordonate.pos();
    }

    // ---- the device's

    @Override
    public ElementMachine elementMachine() {
        return machine;
    }

    @Override
    public void initialize() {
        connect();
    }

    @Override
    public boolean onBlockActivated(net.minecraft.world.entity.player.Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        return machine.electricalLoad(side, lrdu);
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        return machine.connectionMask(side, lrdu);
    }

    @Override
    public String multiMeterString(Direction side) {
        return Utils.plotUIP(machine.volts(), machine.amps());
    }

    @Override
    public String thermoMeterString(Direction side) {
        return "";
    }

    @Override
    public Map<String, String> getWaila() {
        var info = ProbeLines.of();
        Entity v = vehicle();
        info.headline(I18N.tr("Vehicle"), v == null ? I18N.tr("None in range")
            : v instanceof QuadBike q && q.cantRun() != null ? q.cantRun().getString() : v.getName().getString());
        machine.wailaLines().forEach(info::headline);
        return info;
    }
}
