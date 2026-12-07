package mods.eln.oil;

import mods.eln.sim.process.destruct.Failure;

import java.util.Map;

/**
 * A vehicle's tank a Tank Loading Station can dock (TankStationEntity): the Tank Minecart, a pressure tank car. The
 * station couples its flanges to the vehicle's own node (vessel), at its tank's height (TankVessel.tankZ); the vehicle
 * keeps the node all along.
 */
public interface DockedTank {
    /** Its tank. */
    TankVessel vessel();

    /** Removed from the world: a station holding it lets it go. */
    boolean gone();

    /**
     * Whether it still stands over s. Asked by the station in its fluid step: a vehicle can be moved without its own
     * tick (a train car moved by its leader's tick, its own tick skipped), so the station checks for itself.
     */
    boolean over(TankStationEntity s);

    /** Its station went (broken, unloaded, or it let go of a vehicle no longer over it). */
    void stationGone(TankStationEntity s);

    /** Over its burst pressure: its burst, queued (TankVessel.queueBurst); null if one is queued already. */
    Failure queueBurst();

    /** Its Jade lines (a tank's, and whether it is docked). */
    Map<String, String> waila();

    /** After each fluid step while docked (its contents may have changed): what it keeps of them is brought up to date. */
    default void afterStep() {
    }
}
