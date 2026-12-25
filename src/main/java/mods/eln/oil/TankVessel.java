package mods.eln.oil;

import mods.eln.fluid.FluidSaves;
import mods.eln.misc.Coordonate;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.destruct.FailureCause;
import mods.eln.sim.process.destruct.IBurnable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

/**
 * A tank carried by a vehicle (the Tank Minecart, the pressure tank cars): one fluid node of a fixed volume and pressure
 * rating, held by the vehicle for its whole life. A Tank Loading Station only couples that node to its flanges while the
 * vehicle is docked, so nothing is copied on docking or leaving. Made on first use from the contents it was saved or
 * placed with (TankContents), else air at 1 atm and the ambient where the vehicle stands. It trades heat with that
 * ambient through a tank's loss coefficient, and over its burst pressure it bursts as a tank does
 * (Failure.pressureVessel).
 */
public final class TankVessel {
    /** Its volume (m^3), the pressure it is rated for and the one it bursts at (Pa). */
    public final double volume, workingPa, burstPa;
    /** Its bottom above the floor of the rail block the vehicle stands on, and its inside height (m). */
    public final double tankZ, height;
    private final Entity host;
    /** Its contents (server only; made at the first use from `loaded`, or fresh). */
    private FluidNode node;
    /** Contents read from a save or the item it was placed from, to restore when the node is made. */
    private TankContents loaded;
    /** The ambient where it is (K) and the block it was read at: read again only when the vehicle moves to another block. */
    private double ambientK = Double.NaN;
    private BlockPos ambientAt;
    /** A burst queued (Failure, run at the end of the next simulator tick), or done; the failure queued. */
    private boolean bursting;
    private Failure burst;
    /** Its vehicle survives an explosion (a trainmod railcar): its burst burns it out after the blast too. */
    private boolean blastProof;
    /** The station it is docked at, or null; ticks its vehicle has stood still over a station undocked; ticks to its next heat step. */
    private TankStationEntity dockedAt;
    private int standing, heatTicks;

    /** Ticks a vehicle stands still over a station before it docks. */
    public static final int DOCK_TICKS = 5;

    public TankVessel(Entity host, double volume, double tankZ, double height, double workingPa, double burstPa) {
        this.host = host;
        this.volume = volume;
        this.tankZ = tankZ;
        this.height = height;
        this.workingPa = workingPa;
        this.burstPa = burstPa;
    }

    /** A vessel of a tank tier's volume and ratings (the Tank Minecart's). */
    public TankVessel(Entity host, TankDescriptor tier, double tankZ, double height) {
        this(host, tier.volume, tankZ, height, tier.workingPa, tier.burstPa);
    }

    /** Its contents (server side), made on first use: what it was saved or placed with, else air at 1 atm and the ambient. */
    public FluidNode node() {
        if (node == null) {
            node = newNode(Math.floor(host.getY()) + tankZ);
            if (loaded != null) {
                FluidSaves.restore(node, loaded.saved(), ambientK(), host);
                node.update();
                loaded = null;
            } else node.fill(0, Water.P_ATM, ambientK());
        }
        return node;
    }

    /** Its node if it has been made (no side effect), else null. */
    public FluidNode nodeIfMade() {
        return node;
    }

    private FluidNode newNode(double z) {
        return new FluidNode(volume, z, height, false);   // (no wall: its heat goes by exchangeHeat, docked or not)
    }

    /**
     * Its node with its bottom at z (m): a node's height is fixed, so a station at another height gets a new node with
     * the same contents, through the tank item's arrays (TankContents, FluidSaves), exactly. Only while not in a network.
     */
    public void rebase(double z) {
        FluidNode n = node();
        if (n.z == z) return;
        FluidNode m = newNode(z);
        FluidSaves.restore(m, TankContents.of(n).saved(), ambientK(), host);
        m.update();
        node = m;
    }

    /** The contents to restore when the node is next made (a save, or the item it was placed from); the node is dropped. */
    public void load(TankContents c) {
        loaded = c;
        node = null;
    }

    /** What to save: its node's contents, or those it was loaded with and has not made a node of yet; null if neither. */
    public TankContents contents() {
        return node != null ? TankContents.of(node) : loaded;
    }

    /** Whether its vehicle is removed from the world. */
    boolean hostGone() {
        return host.isRemoved();
    }

    /** The block its vehicle is in. */
    Coordonate hostAt() {
        return new Coordonate(host.blockPosition(), host.level());
    }

    /** The ambient where its vehicle stands (K), read again when it has moved to another block. */
    public double ambientK() {
        BlockPos p = host.blockPosition();
        if (Double.isNaN(ambientK) || !p.equals(ambientAt)) {
            ambientAt = p;
            ambientK = mods.eln.sim.Ambient.kelvin(host.level(), p);
        }
        return ambientK;
    }

    /**
     * dt seconds of heat to the ambient where it stands, through the tank's loss coefficient (TankElement.LOSS_W_PER_K),
     * never past it. A placed tank does the same inside the fluid core's step (TankElement.airK); a vessel on a vehicle is
     * in no network while undocked.
     */
    public void exchangeHeat(double dt) {
        FluidNode n = node();
        n.update();
        double ta = ambientK(), t = n.T();
        if (!(Math.abs(t - ta) > 1e-9)) return;
        double target = n.energyAt(ta);
        double dE = -TankElement.LOSS_W_PER_K * (t - ta) * dt;
        if (Math.abs(dE) > Math.abs(target - n.energy)) dE = target - n.energy;
        n.energy += dE;
        n.update();
    }

    /**
     * Its vehicle survives an explosion (a trainmod railcar takes damage only from a player's hit): its burst burns it
     * out at once after the blast (Failure.burnsAfterExplosion) rather than leaving it standing until its next tick.
     */
    public TankVessel blastProof() {
        blastProof = true;
        return this;
    }

    /** The burst queued (or run), or null. */
    public Failure queuedBurst() {
        return burst;
    }

    /**
     * One server tick of its vehicle (the Tank Minecart's, a pressure tank car's: their one docking rule). A burst queued
     * earlier and not yet run burns the vehicle out now; over its burst pressure it queues its burst and leaves its
     * station. Else it docks at the station under it (DockedTank.stationUnder) once it has stood still there (still:
     * the vehicle's own test) DOCK_TICKS, and leaves it only when no longer over it: a docked vehicle jostled about on
     * the station stays docked (each dock and undock rebuilds the fluid world). Docked, the station follows (whileDocked);
     * undocked, a heat step to the ambient every 20 ticks (docked, the station steps it). False if it burst (the vehicle
     * stops there).
     */
    public boolean tick(DockedTank owner, java.util.function.BooleanSupplier still) {
        if (bursting) {
            // (the burst ran: an explosion that left the vehicle standing, or none with explosions off)
            owner.burn(FailureCause.OVERPRESSURE, Failure.Kind.PRESSURE_VESSEL);
            return false;
        }
        if (overBurst()) {
            owner.queueBurst();
            undock(owner);
            return false;
        }
        TankStationEntity s = owner.stationUnder();
        if (dockedAt != null && dockedAt != s) undock(owner);
        if (dockedAt != null || s == null) standing = 0;
        else {
            standing = still.getAsBoolean() ? standing + 1 : 0;
            if (standing >= DOCK_TICKS && s.dock(owner)) dockedAt = s;
        }
        if (dockedAt != null) dockedAt.whileDocked();
        else if (++heatTicks >= 20) {
            heatTicks = 0;
            exchangeHeat(1.0);
        }
        return true;
    }

    /** The station it is docked at, or null. */
    public TankStationEntity dockedAt() {
        return dockedAt;
    }

    /** Leaves its station: the station drops its ports; the contents stay in its node, as they always were. */
    public void undock(DockedTank owner) {
        TankStationEntity s = dockedAt;
        dockedAt = null;
        if (s != null) s.undock(owner);
    }

    /** Its station went (broken, unloaded, or it let go of a vehicle no longer over it). */
    public void stationGone(TankStationEntity s) {
        if (dockedAt == s) dockedAt = null;
    }

    /** Whether its node is over its burst pressure. */
    public boolean overBurst() {
        return node().P() > burstPa;
    }

    /** Whether its burst is queued or done. */
    public boolean bursting() {
        return bursting;
    }

    /** Its burst is done (the vehicle burnt out by it). */
    public void markBursting() {
        bursting = true;
    }

    /**
     * Over its burst pressure: the tank's failure (a pressure vessel's burst, scaled by what would flash), once, of
     * target (the vehicle, which IBurnable.burn destroys); it runs at the end of the simulator's tick. Returns the
     * failure, or null if one is queued already.
     */
    public Failure queueBurst(IBurnable target, String what) {
        if (bursting) return null;
        bursting = true;
        FluidNode n = node();
        Failure f = new Failure(target, null, hostAt(), what)
            .pressureVessel(() -> TankElement.flashEnergy(n));
        if (blastProof) f.burnsAfterExplosion();
        f.spills(() -> {
            Spill s = new Spill(java.util.List.of(n));
            n.fill(0, Water.P_ATM, ambientK());
            java.util.List<BlockPos> cells = new java.util.ArrayList<>();
            var box = host.getBoundingBox().deflate(0.1);
            for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.getMinPosition()), BlockPos.containing(box.getMaxPosition()))) cells.add(p.immutable());
            return () -> {
                if (host.level() instanceof net.minecraft.server.level.ServerLevel sl) s.pour(sl, cells);
            };
        });
        burst = f;
        f.fail(FailureCause.OVERPRESSURE, n.P());
        return f;
    }

    /** What it drops as now, by the tanks' one rule (TankDescriptor.kept): its contents, or null for none (plain). */
    public TankContents dropContents() {
        return TankDescriptor.kept(node(), burstPa);
    }

    /** Its Jade lines as a tank's (TankDescriptor.putProbe: pressure with the rating's warning, contents, liquid). */
    public void putProbe(mods.eln.compat.jade.ProbeLines info) {
        FluidNode n = node();
        n.update();
        TankDescriptor.putProbe(info, n, workingPa, burstPa);
    }
}
