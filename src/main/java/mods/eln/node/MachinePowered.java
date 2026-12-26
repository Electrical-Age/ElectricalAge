package mods.eln.node;

import mods.eln.api.element.ElementMachine;
import mods.eln.sim.ElectricalLoad;

/** A powered device on the machine API: its supply is its machine's power terminal, its voltage the spec's nominal. */
public interface MachinePowered extends PoweredDevice {
    ElementMachine machine();

    @Override
    default ElectricalLoad powerLoad() {
        return machine().powerLoad();
    }

    @Override
    default double nominalVolts() {
        return machine().spec().nominalVolts();
    }
}
