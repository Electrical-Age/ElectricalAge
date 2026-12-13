package mods.eln.node;

import mods.eln.i18n.I18N;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.nbt.NbtElectricalGateInput;
import mods.eln.sim.nbt.NbtElectricalGateInputOutput;
import mods.eln.sim.nbt.NbtElectricalGateOutput;

/**
 * The names a port goes by when its device doesn't name it (node.voxel.PortAt: Baughn 2026-12-13, pointing at a port
 * names it, in all cases): the kind its connection mask says, a signal's way by its load.
 */
public final class PortLabels {
    private PortLabels() {
    }

    public static final String BUS = I18N.tr("Field bus");
    public static final String SIGNAL = I18N.tr("Signal");
    public static final String SIGNAL_IN = I18N.tr("Signal input");
    public static final String SIGNAL_OUT = I18N.tr("Signal output");
    public static final String POWER = I18N.tr("Power");
    public static final String HEAT = I18N.tr("Heat");
    public static final String SHAFT = I18N.tr("Shaft");
    public static final String PIPE = I18N.tr("Pipe port");

    /** The kind of a terminal with connection mask mask and load load (null: not known), or null for no connection. */
    public static String generic(int mask, ElectricalLoad load) {
        if ((mask & NodeBase.maskRs485) != 0) return BUS;
        // (a signal load is a signal pin whatever else the mask takes; a terminal that takes power or a signal, as a
        // breaker's, is a power one)
        if (load instanceof NbtElectricalGateInputOutput) return SIGNAL;
        if (load instanceof NbtElectricalGateInput) return SIGNAL_IN;
        if (load instanceof NbtElectricalGateOutput) return SIGNAL_OUT;
        if ((mask & (NodeBase.maskElectricalPower | NodeBase.maskElectricalWire)) != 0) return POWER;
        if ((mask & (NodeBase.maskElectricalGate | NodeBase.maskSignal)) != 0) return SIGNAL;
        if ((mask & NodeBase.maskThermal) != 0) return HEAT;
        return null;
    }
}
