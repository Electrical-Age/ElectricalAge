package mods.eln.oil;

import mods.eln.compat.jade.ProbeLines;
import mods.eln.i18n.I18N;
import mods.eln.misc.Coordonate;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.destruct.IBurnable;

import java.util.Map;

/**
 * A vehicle's tank a Tank Loading Station can dock (TankStationEntity): the Tank Minecart, a pressure tank car. The
 * station couples its flanges to the vehicle's own node (vessel), at its tank's height (TankVessel.tankZ); the vehicle
 * keeps the node all along. Its docking (when it docks, when it leaves, its heat while undocked) is TankVessel.tick's;
 * a burst burns it out (IBurnable.burn, the vehicle's own; what else a burnable vehicle answers is here).
 */
public interface DockedTank extends IBurnable {
    /** Its tank. */
    TankVessel vessel();

    /** Removed from the world: a station holding it lets it go. */
    default boolean gone() {
        return vessel().hostGone();
    }

    /** The station it stands over (the rail under it, by its own rule), or null. */
    TankStationEntity stationUnder();

    /**
     * Whether it still stands over s. Asked by the station in its fluid step: a vehicle can be moved without its own
     * tick (a train car moved by its leader's tick, its own tick skipped), so the station checks for itself.
     */
    default boolean over(TankStationEntity s) {
        return !gone() && stationUnder() == s;
    }

    /** Leaves its station: the station drops its ports; the contents stay in the vehicle's node, as they always were. */
    default void undock() {
        vessel().undock(this);
    }

    /** Its station went (broken, unloaded, or it let go of a vehicle no longer over it). */
    default void stationGone(TankStationEntity s) {
        vessel().stationGone(s);
    }

    /** Over its burst pressure: its burst, queued (TankVessel.queueBurst); null if one is queued already. */
    Failure queueBurst();

    @Override
    default Failure.Kind getBurntKind() {
        return isBurnt() ? Failure.Kind.PRESSURE_VESSEL : null;
    }

    /** Never: burnt out, the vehicle is destroyed. */
    @Override
    default void repair() {
    }

    @Override
    default Coordonate getBurnableCoordonate() {
        return vessel().hostAt();
    }

    /** Its Jade lines: a tank's (TankVessel.putProbe), and whether it is docked. */
    default Map<String, String> waila() {
        var info = ProbeLines.of();
        vessel().putProbe(info);
        TankStationEntity s = vessel().dockedAt();
        if (s != null) info.headline(I18N.tr("Station"), dockedText(s));
        return info;
    }

    /** What its Jade "Station" line says while it is docked at s. */
    default String dockedText(TankStationEntity s) {
        return I18N.tr("Docked");
    }

    /**
     * Before each fluid step while docked, first of all: what it keeps of its contents may have been replaced between
     * ticks (a command's data merge on a train car), and it follows that now, before the step moves anything into its
     * old node (it may let go of the station here).
     */
    default void beforeStep() {
    }

    /** After each fluid step while docked (its contents may have changed): what it keeps of them is brought up to date. */
    default void afterStep() {
    }
}
