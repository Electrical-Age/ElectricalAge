package mods.eln.transparentnode.electricalfurnace;

import net.minecraft.world.entity.item.ItemEntity;


import mods.eln.network.ClientValues;
import mods.eln.registry.ElnDeviceRegistry;
import mods.eln.Eln;
import mods.eln.i18n.I18N;
import mods.eln.item.HeatingCorpElement;
import mods.eln.item.regulator.IRegulatorDescriptor;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.NodeBase;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.node.transparent.TransparentNodeElementInventory;
import mods.eln.sim.*;
import mods.eln.sim.mna.component.ResistorSwitch;
import mods.eln.sim.mna.misc.MnaConst;
import mods.eln.sim.nbt.NbtElectricalLoad;
import mods.eln.sim.nbt.NbtThermalLoad;
import mods.eln.sim.process.destruct.VoltageStateWatchDog;
import mods.eln.sim.process.destruct.Failure;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class ElectricalFurnaceElement extends TransparentNodeElement implements mods.eln.node.PoweredDevice {

    TransparentNodeElementInventory inventory = new ElectricalFurnaceInventory(5, 64, this);

    public static final int inSlotId = 0;
    public static final int outSlotId = 1;
    public static final int heatingCorpSlotId = 2;
    public static final int thermalIsolatorSlotId = 3;
    public static final int thermalRegulatorSlotId = 4;

    NbtElectricalLoad electricalLoad = new NbtElectricalLoad("electricalLoad");
    ResistorSwitch heatingCorpResistor = new ResistorSwitch("heatResistor", electricalLoad, ElectricalLoad.groundLoad);

    NbtThermalLoad thermalLoad = new NbtThermalLoad("thermalLoad");
    /** Where the smelting heat goes: the ambient where it stands (set in connectJob). */
    final ThermalLoad ambientSink = ThermalLoad.ambientSink();
    ThermalResistor smeltResistor = new ThermalResistor(thermalLoad, ambientSink);

    RegulatorThermalLoadToElectricalResistor thermalRegulator = new RegulatorThermalLoadToElectricalResistor("thermalRegulator", thermalLoad, heatingCorpResistor);

    ElectricalResistorHeatThermalLoad heatingCorpResistorHeatThermalLoad = new ElectricalResistorHeatThermalLoad(heatingCorpResistor, thermalLoad);
    ElectricalFurnaceProcess slowRefreshProcess = new ElectricalFurnaceProcess(this);

    boolean powerOn = false;
    boolean autoShutDown = true;
    ElectricalFurnaceDescriptor descriptor;

    VoltageStateWatchDog voltageWatchdog = new VoltageStateWatchDog();

    public static final byte unserializePowerOnId = 1;
    public static final byte unserializeTemperatureTarget = 2;
    public static final byte unserializeAutoShutDownId = 3;

    public ElectricalFurnaceElement(TransparentNode transparentNode, TransparentNodeDescriptor descriptor) {
        super(transparentNode, descriptor);
        this.descriptor = (ElectricalFurnaceDescriptor) descriptor;

        electricalLoad.setAsPrivate();

        //NOT SIMULATED electricalLoadList.add(negativeLoad);
        electricalLoadList.add(electricalLoad);
        electricalComponentList.add(heatingCorpResistor);
        //	electricalComponentList.add(new Resistor(electricalLoad, null).setR(100000000));

        thermalLoadList.add(thermalLoad);
        thermalFastProcessList.add(smeltResistor);

        thermalFastProcessList.add(heatingCorpResistorHeatThermalLoad);
        thermalFastProcessList.add(thermalRegulator);

        slowProcessList.add(slowRefreshProcess);

        Failure exp = new Failure(this).machine();
        slowProcessList.add(voltageWatchdog.set(electricalLoad).set(exp));
    }

    @Override
    public Container getInventory() {
        return inventory;
    }

    @Override
    public boolean hasGui() {
        return true;
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        return electricalLoad;
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        if (side == front.getInverse() && lrdu == LRDU.Down)
            return NodeBase.maskElectricalPower;
        return 0;
    }

    @Override
    public String multiMeterString(Direction side) {
        return Utils.plotUIP(electricalLoad.getU(), electricalLoad.getI());
    }

    @Override
    public String thermoMeterString(Direction side) {
        return Utils.plotCelsius("T:", thermalLoad.Tc);
    }

    @Override
    public void connectJob() {
        super.connectJob();
        ambientSink.sinkAt(ambient);
    }

    @Override
    public void initialize() {
        //ElectricalCableDescriptor.list[Eln.lowVoltageCableId].setElectricalLoad(positiveLoad, false);
        //ElectricalCableDescriptor.list[Eln.lowVoltageCableId].setElectricalLoad(negativeLoad, grounded);

        //thermalLoad.C = 10.0;

        descriptor.applyTo(thermalLoad);
        inventoryChange(getInventory());

        smeltResistor.highImpedance();
        if (!isBurnt()) slowRefreshProcess.process(0.05);   // (burnt: no smelting, loaded or not)

        ElnDeviceRegistry.lowVoltageCableDescriptor.applyTo(electricalLoad);
        //electricalLoad.setRs(MnaConst.highImpedance);


        //	ItemStack stack = new ItemStack(Item.coal);
        //	ItemEntity entity = new ItemEntity(node.coordonate.world(), node.coordonate.x + 0.5, node.coordonate.y + 0.5, node.coordonate.z + 1.5, stack);
        //	node.coordonate.world().spawnEntity(entity);

        connect();
    }

    @Override
    public void inventoryChange(Container inventory) {
        super.inventoryChange(inventory);
        setPhysicalValue();
        needPublish();
    }

    public void setPhysicalValue() {
        ItemStack itemStack;
        heatingCorpResistor.setState(powerOn);
        itemStack = inventory.getItem(heatingCorpSlotId);
        if (Utils.isEmpty(itemStack)) {
            thermalRegulator.setRmin(MnaConst.highImpedance);
            voltageWatchdog.setUNominal(100000);
        } else {
            HeatingCorpElement element = ((HeatingCorpElement) Utils.getItemObject(itemStack));
            element.applyTo(thermalRegulator);
            voltageWatchdog.setUNominal(element.electricalNominalU);
        }

        itemStack = inventory.getItem(thermalRegulatorSlotId);
        if (Utils.isEmpty(itemStack)) {
            thermalRegulator.setNone();
        } else {
            IRegulatorDescriptor element = ((IRegulatorDescriptor) Utils.getItemObject(itemStack));
            element.applyTo(thermalRegulator, 500.0, 10.0, 0.1, 0.1);
        }
    }

    @Override
    public boolean onBlockActivated(Player entityPlayer, Direction side, float vx, float vy, float vz) {
        return false;
    }

    public void networkSerialize(java.io.DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeByte((powerOn ? 1 : 0) + (heatingCorpResistor.getP() > 5 ? 2 : 0));

            stream.writeShort((int) thermalRegulator.getTarget());
            stream.writeShort((int) thermalLoad.Tc);

            ItemStack stack;
            if (Utils.isEmpty(stack = inventory.getItem(inSlotId))) {
                Utils.serialiseItemStack(stream, null);
            } else {
                Utils.serialiseItemStack(stream, stack); // 1.12: item id + metadata shorts; 26.x: registry id (P3 render)
            }

            stream.writeShort((int) heatingCorpResistor.getP());
            stream.writeFloat((float) electricalLoad.getU());
            stream.writeFloat((float) slowRefreshProcess.processState());
            stream.writeFloat((float) slowRefreshProcess.processStatePerSecond());

            stream.writeBoolean(autoShutDown);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        nbt.putBoolean("powerOn", powerOn);
        nbt.putBoolean("autoShutDown", autoShutDown);
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        powerOn = nbt.getBooleanOr("powerOn", false);
        autoShutDown = nbt.getBooleanOr("autoShutDown", false);
    }

    public void setPowerOn(boolean value) {
        if (powerOn != value) {
            powerOn = value;
            setPhysicalValue();
            needPublish();
        }
    }

    @Override
    public byte networkUnserialize(DataInputStream stream) {
        byte packetType = super.networkUnserialize(stream);
        try {
            switch (packetType) {
                case unserializePowerOnId:
                    setPowerOn(stream.readByte() != 0);
                    break;
                case unserializeAutoShutDownId:
                    autoShutDown = !autoShutDown;
                    needPublish();
                    break;
                case unserializeTemperatureTarget:
                    thermalRegulator.setTarget(ClientValues.clamp(stream.readFloat(), 0, 800, thermalRegulator.getTarget()));   // (the screen's slider)
                    needPublish();
                    break;
                default:
                    return packetType;
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return unserializeNulldId;
    }

    @Override
    public Map<String, String> getWaila() {
        ItemStack elem = inventory.getItem(heatingCorpSlotId);
        return mods.eln.compat.jade.ProbeLines.of()
            .headline(I18N.tr("Temperature"), Utils.plotCelsius("", thermalLoad.Tc))
            .headline(I18N.tr("Power"), powerOn ? Utils.plotPower("", heatingCorpResistor.getP()) : I18N.tr("Off"))
            .detail(I18N.tr("Heating element"), !Utils.isEmpty(elem) ? elem.getHoverName().getString() : I18N.tr("None"));
    }

    /** Its supply and its heating element's nominal voltage (none: 0, never "No power"; it can't heat anyway): Jade says "No power" under 2 % of it (node/PoweredDevice). */
    @Override
    public mods.eln.sim.ElectricalLoad powerLoad() {
        return electricalLoad;
    }

    @Override
    public double nominalVolts() {
        return heatingNominalU();
    }

    @Override
    public boolean switchedOn() {
        return powerOn;
    }

    private double heatingNominalU() {
        ItemStack s = inventory.getItem(heatingCorpSlotId);
        return !Utils.isEmpty(s) && Utils.getItemObject(s) instanceof HeatingCorpElement h ? h.electricalNominalU : 0;
    }
}
