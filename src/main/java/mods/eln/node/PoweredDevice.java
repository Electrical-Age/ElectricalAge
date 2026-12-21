package mods.eln.node;

import mods.eln.sim.ElectricalLoad;

/**
 * A device that needs line power to work. Jade's lines for it (compat/jade/VoxelProbe.lines) say "State: No power" at
 * the top while it is switched on and its supply is under MachineCore.UNPOWERED_RATIO of its nominal voltage, in place
 * of whatever state it last had (Baughn 2026-12-21: one rule for every machine; an oil pump cut off by an unjoined
 * cable said "Pumping crude"). A device switched off says so itself: "Off" wins over "No power".
 */
public interface PoweredDevice {
    /** The load its power comes in on, or null for none now (then it is never "No power"). */
    ElectricalLoad powerLoad();

    /** The voltage it is made for. */
    double nominalVolts();

    /** Is it switched on (by its own switch, a lever, a GUI toggle)? Off, it is not "No power". */
    default boolean switchedOn() {
        return true;
    }

    /** Is o a powered device that is switched on with its supply under the threshold? */
    static boolean noPower(Object o) {
        if (!(o instanceof PoweredDevice d) || !d.switchedOn()) return false;
        ElectricalLoad l = d.powerLoad();
        return l != null && Math.abs(l.getU()) < mods.eln.api.impl.MachineCore.UNPOWERED_RATIO * d.nominalVolts();
    }
}
