package mods.eln.sixnode.resistor;

import mods.eln.api.Meters;
import mods.eln.Eln;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.NodeBase;
import mods.eln.node.six.SixNode;
import mods.eln.node.six.SixNodeDescriptor;
import mods.eln.node.six.SixNodeElement;
import mods.eln.node.six.SixNodeElementInventory;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ResistorProcess;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.mna.misc.MnaConst;
import mods.eln.sim.nbt.NbtElectricalGateInput;
import mods.eln.sim.nbt.NbtElectricalLoad;
import mods.eln.sim.nbt.NbtThermalLoad;
import mods.eln.sim.process.destruct.ThermalLoadWatchDog;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.heater.ResistorHeatThermalLoad;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.Container;

import javax.annotation.Nullable;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class ResistorElement extends SixNodeElement {
    /** 1.12 ResistorContainer.coreId */
    public static final int coreSlotId = 0;


    ResistorDescriptor descriptor;
    NbtElectricalLoad aLoad = new NbtElectricalLoad("aLoad");
    NbtElectricalLoad bLoad = new NbtElectricalLoad("bLoad");
    Resistor r = new Resistor(aLoad, bLoad);

    public NbtElectricalGateInput control;

    ThermalLoadWatchDog thermalWatchdog = new ThermalLoadWatchDog();
    NbtThermalLoad thermalLoad = new NbtThermalLoad("thermalLoad");
    ResistorHeatThermalLoad heater = new ResistorHeatThermalLoad(r, thermalLoad);
    ResistorProcess resistorProcess;

    public double nominalRs = 1;

    SixNodeElementInventory inventory = new SixNodeElementInventory(2, 64, this);

    public ResistorElement(SixNode SixNode, Direction side, SixNodeDescriptor descriptor) {
        super(SixNode, side, descriptor);
        this.descriptor = (ResistorDescriptor) descriptor;

        electricalLoadList.add(aLoad);
        electricalLoadList.add(bLoad);
        aLoad.setRs(MnaConst.terminalImpedance);
        bLoad.setRs(MnaConst.terminalImpedance);
        electricalComponentList.add(r);
        if (this.descriptor.isRheostat) {
            control = new NbtElectricalGateInput("control");
            electricalLoadList.add(control);
        }

        thermalLoadList.add(thermalLoad);
        thermalSlowProcessList.add(heater);
        thermalLoad.setAsSlow();
        double thermalC = this.descriptor.thermalMaximalPowerDissipated * this.descriptor.thermalNominalHeatTime / (this.descriptor.thermalWarmLimit);
        double thermalRp = this.descriptor.thermalWarmLimit / this.descriptor.thermalMaximalPowerDissipated;
        double thermalRs = this.descriptor.thermalConductivityTao / thermalC / 2;
        thermalLoad.set(thermalRs, thermalRp, thermalC);
        slowProcessList.add(thermalWatchdog);
        thermalWatchdog
            .set(thermalLoad)
            .setLimit(this.descriptor.thermalWarmLimit, this.descriptor.thermalCoolLimit)
            .set(new Failure(this).electronics());

        // it can't get hot enough to glow for real (130 C), so it glows on its own scale as it nears burnout, a
        // warning (Baughn 2026-10-28: what heats up on the outside glows); publish when the look changes
        slowProcessList.add(t -> {
            double c = glowCelsius();
            int step = mods.eln.misc.Incandescence.step(c);
            if (step != glowStep) {
                glowStep = step;
                needPublish();
            }
            if (glow.update(sixNode.coordonate.world(), c)) sixNode.recalculateLightValue();
        });

        resistorProcess = new ResistorProcess(this, r, thermalLoad, this.descriptor);
        if (this.descriptor.tempCoef != 0 || this.descriptor.isRheostat) {
            slowProcessList.add(resistorProcess);
        }
    }

    /** The control signal (0..1); full resistance with nothing on the control pin (Baughn 2026-11-27). */
    public double controlNormalized() {
        return control.normalizedOr(1);
    }

    final mods.eln.misc.Incandescence.Light glow = new mods.eln.misc.Incandescence.Light();
    int glowStep;

    /** Its glow temperature (C) on the warning scale of its own limit. */
    double glowCelsius() {
        return mods.eln.misc.Incandescence.warningCelsius(thermalLoad.Tc, descriptor.thermalWarmLimit);
    }

    @Override
    public int getLightValue() {
        return glow.level;
    }

    @Override
    public void networkSerialize(DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            if (descriptor.isRheostat)
                stream.writeFloat((float) controlNormalized());
            stream.writeFloat((float) glowCelsius());
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public ElectricalLoad getElectricalLoad(LRDU lrdu) {
        if (lrdu == front.right()) return aLoad;
        if (lrdu == front.left()) return bLoad;
        if (lrdu == front) return control;
        return null;
    }

    @Override
    public ThermalLoad getThermalLoad(LRDU lrdu) {
        return thermalLoad;
    }

    @Override
    public int getConnectionMask(LRDU lrdu) {
        if (lrdu == front.right() || lrdu == front.left()) return NodeBase.maskElectricalPower;
        if (lrdu == front && descriptor.isRheostat) return NodeBase.maskElectricalInputGate;
        return 0;
    }

    @Override
    public String multiMeterString() {
        double u = -Math.abs(aLoad.getU() - bLoad.getU());
        double i = Math.abs(r.getI());
        return Utils.plotOhm(Utils.plotUIP(u, i), r.getR()) +
            (control != null ? Utils.plotPercent("C", controlNormalized()) : "");
    }

    @Nullable
    @Override
    public Map<String, String> getWaila() {
        return mods.eln.compat.jade.ProbeLines.of()
            .headline(I18N.tr("Resistance"), Meters.ohms(r.getR()))
            .headline(I18N.tr("Voltage drop"), Utils.plotVolt("", Math.abs(r.getU())))
            .detail(I18N.tr("Current"), Utils.plotAmpere("", Math.abs(r.getI())));
    }

    @Override
    public String thermoMeterString() {
        return Utils.plotCelsius("T", thermalLoad.Tc);
    }

    @Override
    public void initialize() {
        setupPhysical();
    }

    @Override
    public void inventoryChanged() {
        super.inventoryChanged();
        setupPhysical();
    }

    public void setupPhysical() {
        nominalRs = descriptor.getRsValue(inventory);
        resistorProcess.process(0);
    }

    @Override
    public Container getInventory() {
        return inventory;
    }

    @Override
    public boolean hasGui() {
        return true;
    }

    /** A burnt resistor/diode is simply replaced. */
    @Override
    public net.minecraft.world.item.ItemStack getRepairPart() {
        return mods.eln.sim.process.destruct.Repair.sameItem(this);
    }
}
