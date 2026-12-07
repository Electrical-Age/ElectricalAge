package mods.eln.compat.trainmod;

import mods.eln.Eln;
import mods.eln.i18n.I18N;
import mods.eln.misc.Coordonate;
import mods.eln.oil.DockedTank;
import mods.eln.oil.TankContents;
import mods.eln.oil.TankDescriptor;
import mods.eln.oil.TankStationEntity;
import mods.eln.oil.TankVessel;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.destruct.FailureCause;
import mods.eln.sim.process.destruct.IBurnable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.ja4.trainmod.api.RailcarBehavior;
import org.ja4.trainmod.api.RailcarType;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

/**
 * A pressure tank car's behaviour (PressureTankCars; Baughn 2026-12-07, Discord 1579545981798719539): one EA vessel of
 * 32 B (the Iron or Alloy Tank's volume x 32/12; a tank is 12 B) with that tank's ratings, held by the car for its whole
 * life (TankVessel). It fills and drains at a Tank Loading Station: standing still with its centre over one (the rail
 * block under it) for DOCK_TICKS, it docks, and the station couples its flanges to the car's own node; it undocks as
 * soon as its centre leaves the station. Nothing moves at docking or leaving, and the station does not hold the train.
 * Undocked it trades heat with the ambient where it stands (docked, the station steps it).
 *
 * <p>Its contents are in trainmod's state tag under "tank" (TankContents, as the tank item and the Tank Minecart save
 * them), kept current after every change (each heat step, each fluid step while docked): trainmod saves the tag on a
 * chunk unload before onRemoved runs, so a stale tag would lose or duplicate a step's flow. Broken (KILLED: trainmod
 * then puts the tag on the dropped car item) it keeps its contents by the tanks' one rule (TankDescriptor.kept), and
 * placed again it has them back. Over its burst pressure it bursts as a tank does (Failure.pressureVessel): the car is
 * destroyed and leaves nothing, no item and no contents (Baughn). Its contents add to the train's mass.
 */
public final class PressureTankCar extends RailcarBehavior implements DockedTank, IBurnable {
    /** The state tag's key for its contents (TankContents.CODEC). */
    public static final String TANK = "tank";
    /** Its tank's bottom above the floor of the rail block it stands on (rail level 0.25, the tank on a deck 0.5 above it) and its inside height (m). */
    public static final double TANK_Z = 0.75, TANK_H = 0.8;
    /** Its volume in buckets, and a tank's (the descriptor's volume is a tank's). */
    static final double BUCKETS = 32, TANK_BUCKETS = 12;
    /** Contents per trainmod mass unit (kg): a full 32 B built-in trainmod tank car is one unit, 32000 mB of water in EA's units. */
    public static final double KG_PER_UNIT = 32000 * EaUnits.KG_PER_MB_WATER;
    /** Ticks it stands still over a station (RailcarType.stationaryForTransfer) before it docks. */
    static final int DOCK_TICKS = 5;

    public final boolean alloy;
    /** Its tank (server only; made when it is added to the level, from the state tag). */
    private TankVessel vessel;
    /** The station it is docked at, or null. */
    private TankStationEntity dockedAt;
    private int standing, heatTicks;
    private FailureCause burnt;
    /** The contents last written to the state tag (TankVessel's raw W, A, U and species), or null. */
    private double[] written;

    PressureTankCar(Entity car, boolean alloy) {
        super(car);
        this.alloy = alloy;
    }

    /** Its tank's tier: the Iron or Alloy Tank. */
    public TankDescriptor tier() {
        return (TankDescriptor) Eln.transparentNodeItem.getDescriptor(alloy ? TankDescriptor.ALLOY_ID : TankDescriptor.IRON_ID);
    }

    @Override
    public TankVessel vessel() {
        if (vessel == null) {
            TankDescriptor t = tier();
            vessel = new TankVessel(entity(), t.volume() * BUCKETS / TANK_BUCKETS, TANK_Z, TANK_H, t.workingPa(), t.burstPa()).blastProof();
        }
        return vessel;
    }

    /** Its live state tag (server, while it is in the level). */
    Optional<CompoundTag> state() {
        return PressureTankCars.of(alloy).state(entity());
    }

    /** Restores its contents from the tag once (onLoaded, or the first tick if that didn't run), and writes them back. */
    private void loadFrom(CompoundTag state) {
        if (vessel != null) return;
        TankContents c = state.read(TANK, TankContents.CODEC).orElse(null);
        if (c != null) vessel().load(c);
        vessel().node();   // (made now, where it stands: fresh air at 1 atm and the ambient if the tag had none)
        written = null;
        save(state);
    }

    @Override
    public void onLoaded(ServerLevel level, CompoundTag state) {
        loadFrom(state);
    }

    @Override
    public void serverTick(ServerLevel level, CompoundTag state) {
        loadFrom(state);
        if (burnt != null) return;
        TankVessel v = vessel;
        if (v.bursting()) {
            // (its failure, queued in an earlier tick, burns it out at the end of the simulator's tick, blast or not;
            // should it not have, the car goes now)
            burn(FailureCause.OVERPRESSURE, Failure.Kind.PRESSURE_VESSEL);
            return;
        }
        if (v.overBurst()) {
            queueBurst();
            undock();
            return;
        }
        dock();
        if (dockedAt != null) dockedAt.whileDocked();
        else if (++heatTicks >= 20) {
            heatTicks = 0;
            v.exchangeHeat(1.0);
        }
        save(state);
    }

    /**
     * Docks at the station under its centre once its whole train has stood still (RailcarType.stationaryForTransfer)
     * for DOCK_TICKS, and leaves it as soon as its centre is no longer over it.
     */
    private void dock() {
        TankStationEntity s = stationUnder();
        if (dockedAt != null && dockedAt != s) undock();
        if (dockedAt != null || s == null) {
            standing = 0;
            return;
        }
        standing = RailcarType.stationaryForTransfer(entity()) ? standing + 1 : 0;
        if (standing >= DOCK_TICKS && s.dock(this)) dockedAt = s;
    }

    /** The Tank Loading Station that is the rail block under its centre (or the block under that), or null. */
    private TankStationEntity stationUnder() {
        Level level = entity().level();
        BlockPos p = entity().blockPosition();
        if (level.getBlockEntity(p) instanceof TankStationEntity s) return s;
        return level.getBlockEntity(p.below()) instanceof TankStationEntity s ? s : null;
    }

    /** The station it is docked at, or null. */
    public TankStationEntity dockedAt() {
        return dockedAt;
    }

    /** Leaves its station: the station drops its ports; the contents stay in the car's node, as they always were. */
    void undock() {
        TankStationEntity s = dockedAt;
        dockedAt = null;
        if (s != null) s.undock(this);
    }

    @Override
    public boolean gone() {
        return entity().isRemoved();
    }

    @Override
    public boolean over(TankStationEntity s) {
        return !entity().isRemoved() && stationUnder() == s;
    }

    @Override
    public void stationGone(TankStationEntity s) {
        if (dockedAt == s) dockedAt = null;
    }

    /** After each fluid step while docked: the state tag follows the contents. */
    @Override
    public void afterStep() {
        saveContents();
    }

    /** Writes its contents to the state tag if they changed since last written (its station's step, a test's fill). */
    public void saveContents() {
        state().ifPresent(this::save);
    }

    private void save(CompoundTag state) {
        FluidNode n = vessel == null ? null : vessel.nodeIfMade();
        if (n == null) return;
        double[] now = raw(n);
        if (written != null && Arrays.equals(now, written) && state.contains(TANK)) return;
        state.store(TANK, TankContents.CODEC, TankContents.of(n));
        written = now;
    }

    /** n's masses and energy as they are (no update): water, air, energy, the other species. */
    private static double[] raw(FluidNode n) {
        int k = n.extra == null ? 0 : n.extra.length;
        double[] s = new double[3 + k];
        s[0] = n.mWater;
        s[1] = n.mAir;
        s[2] = n.energy;
        if (k > 0) System.arraycopy(n.extra, 0, s, 3, k);
        return s;
    }

    /**
     * Leaving the level for any reason: it leaves its station first. Broken (KILLED; trainmod copies the tag onto the
     * dropped car item after this) its contents go by the tanks' one rule: kept, or none if fresh or over its burst
     * pressure (a plain car).
     */
    @Override
    public void onRemoved(ServerLevel level, Entity.RemovalReason reason, CompoundTag state) {
        undock();
        if (reason == Entity.RemovalReason.KILLED && burnt == null && vessel != null) {
            TankContents keep = vessel.dropContents();
            if (keep == null) state.remove(TANK);
            else state.store(TANK, TankContents.CODEC, keep);
        }
    }

    /**
     * The contents' mass in trainmod's units (KG_PER_UNIT). Read-only (trainmod samples it from other cars' ticks): the
     * node's masses as they are, or the tag's before the node is made.
     */
    @Override
    public double additionalMass(ServerLevel level, CompoundTag state) {
        FluidNode n = vessel == null ? null : vessel.nodeIfMade();
        double kg = 0;
        if (n != null) {
            kg = n.mWater + n.mAir;
            if (n.extra != null) for (double x : n.extra) kg += x;
        } else {
            TankContents c = state.read(TANK, TankContents.CODEC).orElse(null);
            if (c != null) {
                kg = c.water() + c.air();
                for (double x : c.species().values()) kg += x;
            }
        }
        return Math.max(0, mods.eln.misc.Utils.finiteOr(kg / KG_PER_UNIT, 0));
    }

    /** A click on the body: its pressure, contents and temperature, and its liquid fill, on the action bar. */
    @Override
    public void interact(RailcarType.Interaction click) {
        FluidNode n = vessel().node();
        n.update();
        double mbPerM3 = Water.RHO_L / EaUnits.KG_PER_MB_WATER;
        click.player().sendOverlayMessage(Component.translatable("message.eln.pressure_tank_car.reading",
            EaUnits.pressureLine(n), EaUnits.tank(n.liquidVolume() * mbPerM3, n.volume * mbPerM3)));
    }

    /** Its Jade lines: a tank's (TankVessel.putProbe), and whether it is docked. */
    @Override
    public Map<String, String> waila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        vessel().putProbe(info);
        if (dockedAt != null) info.headline(I18N.tr("Station"), I18N.tr("Docked"));
        return info;
    }

    /** Over its burst pressure: the tank's failure, once (TankVessel.queueBurst); null if one is queued already. */
    @Override
    public Failure queueBurst() {
        return vessel().queueBurst(this, "Pressure Tank Car at " + entity().blockPosition().toShortString());
    }

    @Override
    public FailureCause getBurnt() {
        return burnt;
    }

    @Override
    public Failure.Kind getBurntKind() {
        return burnt == null ? null : Failure.Kind.PRESSURE_VESSEL;
    }

    /**
     * Burst: the car is destroyed and leaves nothing (Baughn): its contents are taken off the tag first, and it is
     * discarded, which drops no item (trainmod drops the car item only when it is broken).
     */
    @Override
    public void burn(FailureCause cause, Failure.Kind kind) {
        if (burnt != null || entity().isRemoved()) return;
        burnt = cause;
        vessel().markBursting();
        state().ifPresent(s -> s.remove(TANK));
        undock();
        entity().discard();
    }

    @Override
    public void repair() {
    }

    @Override
    public Coordonate getBurnableCoordonate() {
        return new Coordonate(entity().blockPosition(), entity().level());
    }

    /** No part of it drops on its own: the whole car is the tank. */
    @Override
    public ItemStack getDropItemStack() {
        return ItemStack.EMPTY;
    }
}
