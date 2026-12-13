package mods.eln.sixnode.electricalsensor;


import mods.eln.network.ClientValues;
import mods.eln.registry.ElnDeviceRegistry;
import mods.eln.Eln;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.AutoAcceptInventoryProxy;
import mods.eln.node.NodeBase;
import mods.eln.node.six.SixNode;
import mods.eln.node.six.SixNodeDescriptor;
import mods.eln.node.six.SixNodeElement;
import mods.eln.node.six.SixNodeElementInventory;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.nbt.NbtElectricalGateOutputProcess;
import mods.eln.sim.nbt.NbtElectricalLoad;
import mods.eln.sim.process.destruct.VoltageStateWatchDog;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class ElectricalSensorElement extends SixNodeElement {

    VoltageStateWatchDog voltageWatchDog = new VoltageStateWatchDog();
    //ResistorCurrentWatchdog currentWatchDog = new ResistorCurrentWatchdog();

    public ElectricalSensorDescriptor descriptor;
    public NbtElectricalLoad aLoad, bLoad;
    public NbtElectricalLoad outputGate = new NbtElectricalLoad("outputGate");
    public NbtElectricalGateOutputProcess outputGateProcess = new NbtElectricalGateOutputProcess("outputGateProcess", outputGate);
    public ElectricalSensorProcess slowProcess = new ElectricalSensorProcess(this);

    public Resistor resistor;

    /**
     * 1.12's cable slot (Baughn 2026-10-17: removed, the probe has a built-in LV cable without watchdog). Kept, hidden,
     * so a cable left in it by an older world stays in the saved data and drops when the probe is broken.
     */
    private final SixNodeElementInventory inventory = new SixNodeElementInventory(1, 64, this);

    static final byte dirNone = 0, dirAB = 1, dirBA = 2;
    byte dirType = dirNone;
    static final byte powerType = 0, currantType = 1, voltageType = 2;
    int typeOfSensor = voltageType;
    float lowValue = 0, highValue = (float) mods.eln.Eln.LVU;   // (the default range: the 48 V tier)

    public static final byte setTypeOfSensorId = 1;
    public static final byte setValueId = 2;
    public static final byte setDirType = 3;

    public ElectricalSensorElement(SixNode sixNode, Direction side, SixNodeDescriptor descriptor) {
        super(sixNode, side, descriptor);
        this.descriptor = (ElectricalSensorDescriptor) descriptor;

        aLoad = new NbtElectricalLoad("aLoad");
        electricalLoadList.add(aLoad);
        Failure exp = new Failure(this).electronics();

        if (!this.descriptor.voltageOnly) {
            bLoad = new NbtElectricalLoad("bLoad");
            resistor = new Resistor(aLoad, bLoad);
            electricalLoadList.add(bLoad);
            electricalComponentList.add(resistor);

            //	slowProcessList.add(currentWatchDog);
            //	currentWatchDog.set(resistor).set(exp);

        }
        electricalLoadList.add(outputGate);
        electricalComponentList.add(outputGateProcess);
        electricalProcessList.add(slowProcess);

        slowProcessList.add(voltageWatchDog);
        voltageWatchDog.set(aLoad).set(exp);
    }

    public Container getInventory() {
        return inventory;
    }

    public static boolean canBePlacedOnSide(Direction side, int type) {
        return true;
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        byte value = nbt.getByteOr("front", (byte) 0);
        front = LRDU.fromInt((value >> 0) & 0x3);
        typeOfSensor = nbt.getByteOr("typeOfSensor", (byte) 0);
        lowValue = ClientValues.finite(nbt.getFloatOr("lowValue", 0f), 0f);
        highValue = ClientValues.finite(nbt.getFloatOr("highValue", 0f), (float) mods.eln.Eln.LVU);
        dirType = nbt.getByteOr("dirType", (byte) 0);
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        nbt.putByte("front", (byte) (front.toInt() << 0));
        nbt.putByte("typeOfSensor", (byte) typeOfSensor);
        nbt.putFloat("lowValue", lowValue);
        nbt.putFloat("highValue", highValue);
        nbt.putByte("dirType", dirType);
    }

    @Override
    public ElectricalLoad getElectricalLoad(LRDU lrdu) {
        if (!descriptor.voltageOnly) {
            if (front.left() == lrdu) return aLoad;
            if (front.right() == lrdu) return bLoad;
            if (front == lrdu) return outputGate;
        } else {
            if (front.inverse() == lrdu) return aLoad;
            if (front == lrdu) return outputGate;
        }
        return null;
    }

    @Override
    public ThermalLoad getThermalLoad(LRDU lrdu) {
        return null;
    }

    /** A and B as its screen's current direction (A => B) names them. */
    @Override
    public String portLabel(LRDU lrdu, int offset) {
        if (front == lrdu) return I18N.tr("Reading (signal output)");
        if (!descriptor.voltageOnly) {
            if (front.left() == lrdu) return I18N.tr("Measured line A");
            if (front.right() == lrdu) return I18N.tr("Measured line B");
        } else {
            if (front.inverse() == lrdu) return I18N.tr("Measured line");
        }
        return null;
    }

    @Override
    public int getConnectionMask(LRDU lrdu) {
        boolean cable = true; // built in (1.12: a cable in the slot)
        if (!descriptor.voltageOnly) {
            if (front.left() == lrdu && cable) return NodeBase.maskElectricalAll;
            if (front.right() == lrdu && cable) return NodeBase.maskElectricalAll;
            if (front == lrdu) return NodeBase.maskElectricalOutputGate;
        } else {
            if (front.inverse() == lrdu && cable) return NodeBase.maskElectricalAll;
            if (front == lrdu) return NodeBase.maskElectricalOutputGate;
        }
        return 0;
    }

    @Override
    public String multiMeterString() {
        if (!descriptor.voltageOnly)
            return Utils.plotUIP(aLoad.getU(), aLoad.getCurrent());
        else
            return Utils.plotVolt("Uin:", aLoad.getU()) + Utils.plotVolt("Uout:", outputGate.getU());
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        switch (typeOfSensor) {
            case voltageType:
                info.headline(I18N.tr("Measured voltage"), Utils.plotVolt("", aLoad.getU()));
                break;

            case currantType:
                info.headline(I18N.tr("Measured current"), Utils.plotAmpere("", aLoad.getI()));
                break;

            case powerType:
                info.headline(I18N.tr("Measured power"), Utils.plotPower("", aLoad.getU() * aLoad.getI()));
                break;
        }
        info.headline(I18N.tr("Output voltage"), Utils.plotVolt("", outputGate.getU()));
        return info;
    }

    @Override
    public String thermoMeterString() {
        return "";
    }

    @Override
    public void networkSerialize(DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeByte(typeOfSensor);
            stream.writeFloat(lowValue);
            stream.writeFloat(highValue);
            stream.writeByte(dirType);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void initialize() {
        ElnDeviceRegistry.signalCableDescriptor.applyTo(outputGate);
        computeElectricalLoad();
        ElnDeviceRegistry.applySmallRs(aLoad);
        if (bLoad != null) ElnDeviceRegistry.applySmallRs(bLoad);
    }

    public void computeElectricalLoad() {
        // built-in LV cable (1.12: the cable in the slot), without its watchdog: the 1 GV nominal of 1.12's empty slot
        if (resistor != null) ElnDeviceRegistry.lowVoltageCableDescriptor.applyTo(resistor, 2);
        voltageWatchDog.setUNominal(1000000000);
    }

    @Override
    public boolean onBlockActivated(Player entityPlayer, Direction side, float vx, float vy, float vz) {
        return onBlockActivatedRotate(entityPlayer);
    }

    @Override
    public void networkUnserialize(DataInputStream stream) {
        super.networkUnserialize(stream);
        try {
            switch (stream.readByte()) {
                case setTypeOfSensorId:
                    int t = stream.readByte();
                    if (t < 0 || t > voltageType) break;
                    typeOfSensor = t;
                    needPublish();
                    break;
                case setValueId:
                    // (typed: any finite numbers; a bound of Infinity made every output NaN, and was saved)
                    float low = stream.readFloat(), high = stream.readFloat();
                    if (!Float.isFinite(low) || !Float.isFinite(high)) break;
                    lowValue = low;
                    highValue = high;
                    if (lowValue == highValue) highValue += 0.0001;
                    needPublish();
                    break;
                case setDirType:
                    byte d = stream.readByte();
                    if (d < dirNone || d > dirBA) break;
                    dirType = d;
                    needPublish();
                    break;
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public boolean hasGui() {
        return true;
    }
}
