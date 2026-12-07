package mods.eln.oil;

import mods.eln.Eln;
import mods.eln.misc.Coordonate;
import mods.eln.registry.ElnRegistry;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.destruct.FailureCause;
import mods.eln.sim.process.destruct.IBurnable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Tank Minecart (Baughn 2026-11-25, todo #611): a vanilla minecart carrying an Iron or Alloy Tank, of that tier's
 * volume and burst rating. Its contents are one fluid node, held by the cart alone for its whole life: a Tank Loading
 * Station it stands on only couples that node to its flange while it is docked (TankStationEntity), so nothing is copied
 * on docking or leaving and nothing can be made or lost there. Saved as the tank item saves them (TankContents, key
 * "tank"). It trades heat with the ambient where it is (the tank's loss coefficient), and over its burst pressure it
 * bursts as a tank does (Failure.pressureVessel): the cart is destroyed and drops only the minecart. Broken, it drops a
 * minecart and the tank, with the contents by the tank's rule (TankDescriptor.dropStack).
 */
public class TankCart extends AbstractMinecart implements IBurnable, DockedTank {
    /** The tank's bottom above the rail block's floor and its inside height (m): where it sits on the cart. */
    public static final double TANK_Z = 6 / 16.0, TANK_H = 9 / 16.0;
    /** The cart counts as standing under this speed (blocks a tick); it docks at a station after DOCK_TICKS standing there. */
    static final double DOCK_SPEED = 0.05;
    static final int DOCK_TICKS = 5;
    /** Released by its station, a cart standing on it is sent off the way it came in at this speed (blocks a tick). */
    static final double RELEASE_SPEED = 0.1;

    public final boolean alloy;
    /** Its tank (made at the first use): its contents, heat and burst. */
    private TankVessel vessel;
    /** The station it is docked at, or null. */
    TankStationEntity dockedAt;
    /** Which way it last travelled (horizontal, unit), to leave a station the way it came in. */
    private Vec3 travel = Vec3.ZERO;
    private int heatTicks;
    /** Ticks it has stood on a station without being docked (DOCK_TICKS). */
    private int standing;
    private FailureCause burnt;

    public TankCart(EntityType<? extends TankCart> type, Level level) {
        super(type, level);
        alloy = type == ElnRegistry.ALLOY_TANK_MINECART_ENTITY.get();
    }

    /** Its tank's tier: the Iron or Alloy Tank. */
    public TankDescriptor desc() {
        return (TankDescriptor) Eln.transparentNodeItem.getDescriptor(alloy ? TankDescriptor.ALLOY_ID : TankDescriptor.IRON_ID);
    }

    /** Its tank: the tier's volume and ratings, sitting TANK_Z above the rail block's floor. */
    @Override
    public TankVessel vessel() {
        if (vessel == null) vessel = new TankVessel(this, desc(), TANK_Z, TANK_H);
        return vessel;
    }

    /** Its contents (server side), made on first use: what it was saved or placed with, else air at 1 atm and the ambient. */
    public FluidNode node() {
        return vessel().node();
    }

    /** Its node with its bottom at z (m), the same contents (TankVessel.rebase). Only while not in a network. */
    void rebase(double z) {
        vessel().rebase(z);
    }

    /** The ambient where it stands (K), read again when it has moved to another block. */
    public double ambientK() {
        return vessel().ambientK();
    }

    /** dt seconds of heat to the ambient where it stands (TankVessel.exchangeHeat). */
    void exchangeHeat(double dt) {
        vessel().exchangeHeat(dt);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide() || isRemoved()) return;
        Vec3 v = getDeltaMovement();
        double speed = v.horizontalDistance();
        if (speed > 0.01) travel = new Vec3(v.x / speed, 0, v.z / speed);
        TankVessel tank = vessel();
        if (tank.bursting()) {
            // (the burst ran: an explosion that left the cart standing, or none with explosions off)
            burn(FailureCause.OVERPRESSURE, Failure.Kind.PRESSURE_VESSEL);
            return;
        }
        if (tank.overBurst()) {
            queueBurst();
            undock();
            return;
        }
        dock(speed);
        if (dockedAt != null) {
            dockedAt.whileDocked();
            if (!dockedAt.released()) setDeltaMovement(Vec3.ZERO);   // (held)
            else if (speed < 0.01) setDeltaMovement(leaving().scale(RELEASE_SPEED));
        } else if (++heatTicks >= 20) {
            heatTicks = 0;
            exchangeHeat(1.0);
        }
    }

    /**
     * Docks at the station under it once it has stood there DOCK_TICKS, and leaves it only when it is no longer on it:
     * a docked cart jostled about on the station stays docked (each dock and undock rebuilds the fluid world).
     */
    private void dock(double speed) {
        BlockPos rail = getCurrentBlockPosOrRailBelow();
        TankStationEntity s = level().getBlockEntity(rail) instanceof TankStationEntity t ? t : null;
        if (dockedAt != null && dockedAt != s) undock();
        if (dockedAt != null || s == null) {
            standing = 0;
            return;
        }
        standing = speed < DOCK_SPEED ? standing + 1 : 0;
        if (standing >= DOCK_TICKS && s.dock(this)) dockedAt = s;
    }

    /**
     * Which way a released cart leaves its station: the way it came in; one never moved (placed there) along the rail
     * towards a rail beyond the station, else the other way.
     */
    private Vec3 leaving() {
        if (travel.lengthSqr() > 0) return travel;
        BlockPos p = dockedAt.getBlockPos();
        var shape = dockedAt.getBlockState().getValue(net.minecraft.world.level.block.PoweredRailBlock.SHAPE);
        boolean alongX = shape == net.minecraft.world.level.block.state.properties.RailShape.EAST_WEST
            || shape == net.minecraft.world.level.block.state.properties.RailShape.ASCENDING_EAST || shape == net.minecraft.world.level.block.state.properties.RailShape.ASCENDING_WEST;
        Vec3 d = alongX ? new Vec3(1, 0, 0) : new Vec3(0, 0, 1);
        BlockPos ahead = p.offset((int) d.x, 0, (int) d.z);
        boolean rail = net.minecraft.world.level.block.BaseRailBlock.isRail(level(), ahead) || net.minecraft.world.level.block.BaseRailBlock.isRail(level(), ahead.below());
        return rail ? d : d.scale(-1);
    }

    /** Leaves its station: the station drops its port; the contents stay in the cart's node, as they always were. */
    void undock() {
        TankStationEntity s = dockedAt;
        dockedAt = null;
        if (s != null) s.undock(this);
    }

    /** Its station went (broken, or its chunk unloaded). */
    @Override
    public void stationGone(TankStationEntity s) {
        if (dockedAt == s) dockedAt = null;
    }

    @Override
    public boolean gone() {
        return isRemoved();
    }

    /** Whether it still stands on s: s is the rail it is on (as dock finds its station). */
    @Override
    public boolean over(TankStationEntity s) {
        return getCurrentBlockPosOrRailBelow().equals(s.getBlockPos());
    }

    /** Removed for any reason (broken, killed, unloaded with its chunk, changing dimension): it leaves its station first. */
    @Override
    public void onRemoval(RemovalReason reason) {
        undock();
        super.onRemoval(reason);
    }

    /** Whether its burst is queued or done. */
    public boolean bursting() {
        return vessel().bursting();
    }

    /**
     * Over its burst pressure: the tank's failure (a pressure vessel's burst, scaled by what would flash), once; it runs
     * at the end of the simulator's tick (the cart's tick or its station's fluid step queue it). Returns the failure, or
     * null if one is queued already.
     */
    @Override
    public Failure queueBurst() {
        return vessel().queueBurst(this, "Tank Minecart at " + blockPosition().toShortString());
    }

    @Override
    public FailureCause getBurnt() {
        return burnt;
    }

    @Override
    public Failure.Kind getBurntKind() {
        return burnt == null ? null : Failure.Kind.PRESSURE_VESSEL;
    }

    /** Burst: the tank vented, the cart destroyed; only the minecart drops. */
    @Override
    public void burn(FailureCause cause, Failure.Kind kind) {
        if (burnt != null || isRemoved()) return;
        burnt = cause;
        vessel().markBursting();
        undock();
        if (level() instanceof ServerLevel sl) destroy(sl, sl.damageSources().generic());
    }

    @Override
    public void repair() {
    }

    @Override
    public Coordonate getBurnableCoordonate() {
        return new Coordonate(blockPosition(), level());
    }

    /** The tank as it would drop now (TankDescriptor.dropStack: with its contents, or plain). */
    @Override
    public ItemStack getDropItemStack() {
        return desc().dropStack(node());
    }

    /**
     * Removed for good (broken, killed by a command, discarded): its tank drops with its contents, as a chest minecart's
     * contents do (vanilla's destroy drops the minecart); a burst cart's tank is gone. Then it leaves its station.
     */
    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide() && reason.shouldDestroy() && !bursting() && !tankDropped && level() instanceof ServerLevel sl) {
            tankDropped = true;
            ItemStack tank = getDropItemStack();
            if (!tank.isEmpty()) spawnAtLocation(sl, tank);
        }
        super.remove(reason);
    }

    private boolean tankDropped;

    @Override
    protected Item getDropItem() {
        return Items.MINECART;
    }

    /** A plain cart: a copy of its contents is not a pick. */
    @Override
    public ItemStack getPickResult() {
        return new ItemStack(alloy ? ElnRegistry.ALLOY_TANK_MINECART.get() : ElnRegistry.IRON_TANK_MINECART.get());
    }

    @Override
    public BlockState getDefaultDisplayBlockState() {
        return ElnRegistry.TANK_CART_LOAD.get().defaultBlockState().setValue(TankCartLoadBlock.ALLOY, alloy);
    }

    /** Its saddles on the cart's floor, as a chest minecart's chest. */
    @Override
    public int getDefaultDisplayOffset() {
        return 8;
    }

    /** Placed from an item that carries contents (TankContents: not made in survival, but a command can give one). */
    @Override
    protected void applyImplicitComponents(DataComponentGetter components) {
        super.applyImplicitComponents(components);
        applyImplicitComponentIfPresent(components, ElnRegistry.TANK_CONTENTS.get());
    }

    @Override
    protected <T> boolean applyImplicitComponent(DataComponentType<T> type, T value) {
        if (type == ElnRegistry.TANK_CONTENTS.get()) {
            undock();   // (its station holds the old node: it docks again with the new one next tick)
            vessel().load((TankContents) value);
            return true;
        }
        return super.applyImplicitComponent(type, value);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        TankContents c = vessel == null ? null : vessel.contents();
        if (c != null) out.store("tank", TankContents.CODEC, c);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        in.read("tank", TankContents.CODEC).ifPresent(c -> {
            undock();   // (a command's data merge on a docked cart: its station holds the old node)
            vessel().load(c);
        });
    }

    /** Its Jade lines: a tank's (TankDescriptor.putProbe), and whether it is docked. */
    @Override
    public Map<String, String> waila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        vessel().putProbe(info);
        if (dockedAt != null) info.headline(mods.eln.i18n.I18N.tr("Station"), dockedAt.released() ? mods.eln.i18n.I18N.tr("Docked (released)")
            : mods.eln.i18n.I18N.tr("Docked (held)"));
        return info;
    }
}
