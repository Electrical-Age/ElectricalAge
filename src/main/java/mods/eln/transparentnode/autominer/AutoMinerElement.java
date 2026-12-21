package mods.eln.transparentnode.autominer;

import mods.eln.api.Meters;
import mods.eln.i18n.I18N;
import mods.eln.item.ElectricalDrillDescriptor;
import mods.eln.item.MiningPipeDescriptor;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.AutoAcceptInventoryProxy;
import mods.eln.node.NodeBase;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.node.transparent.TransparentNodeElementInventory;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.nbt.NbtElectricalLoad;
import mods.eln.sim.process.destruct.VoltageStateWatchDog;
import mods.eln.sim.process.destruct.Failure;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.Container;
import net.minecraft.nbt.CompoundTag;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public class AutoMinerElement extends TransparentNodeElement implements mods.eln.node.PoweredDevice {

    AutoAcceptInventoryProxy inventory =
        (new AutoAcceptInventoryProxy(new TransparentNodeElementInventory(AutoMinerContainer.inventorySize, 64, this)))
            .acceptIfIncrement(2, 64, MiningPipeDescriptor.class)
            .acceptIfEmpty(0, ElectricalDrillDescriptor.class);

    NbtElectricalLoad inPowerLoad = new NbtElectricalLoad("inPowerLoad");
    AutoMinerSlowProcess slowProcess = new AutoMinerSlowProcess(this);
    Resistor powerResistor = new Resistor(inPowerLoad, null);

    final AutoMinerDescriptor descriptor;

    Coordonate lightCoordonate;

    private final VoltageStateWatchDog voltageWatchdog = new VoltageStateWatchDog();

    private final ArrayList<AutoMinerPowerNode> powerNodeList = new ArrayList<AutoMinerPowerNode>();

    boolean powerOk = false;

    // Network IDs.
    public static final byte pushLogId = 1;
    public static final byte toggleSilkTouch = 2;
    /** Packets to clients: the monitor's views (the drill head's Y, the pipes in stock, the slice and the cross GroundScans' bytes). */
    public static final byte viewId = 3;
    /** How often the monitor's view is redone while it has power (s). */
    static final double VIEW_S = 5;
    private double viewIn;
    private int seen;
    /** How near a player must be for the view to be made (blocks; the screen draws within 20). */
    static final double VIEW_RANGE = 24;

    public AutoMinerElement(TransparentNode transparentNode, TransparentNodeDescriptor descriptor) {
        super(transparentNode, descriptor);
        this.descriptor = (AutoMinerDescriptor) descriptor;
        electricalLoadList.add(inPowerLoad);
        electricalComponentList.add(powerResistor);
        slowProcessList.add(slowProcess);
        slowProcessList.add(this::view);

        Failure exp = new Failure(this).machine();
        slowProcessList.add(voltageWatchdog.set(inPowerLoad).setUNominal(this.descriptor.nominalVoltage).set(exp));
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        return inPowerLoad;
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        return NodeBase.maskElectricalPower;
    }

    @Override
    public String multiMeterString(Direction side) {
        return Utils.plotUIP(inPowerLoad.getU(), inPowerLoad.getCurrent());
    }

    @Override
    public String thermoMeterString(Direction side) {
        return "";
    }

    @Override
    public void initialize() {
        lightCoordonate = new Coordonate(this.descriptor.lightCoord);
        lightCoordonate.applyTransformation(front, node.coordonate);

        int idx = 0;
        for (Coordonate c : descriptor.getPowerCoordonate(node.coordonate.world())) {
            AutoMinerPowerNode n = new AutoMinerPowerNode();
            n.setElement(this);
            c.applyTransformation(front, node.coordonate);

            Direction dir;
            if (idx != 0)
                dir = front.left();
            else
                dir = front.right();

            n.onBlockPlacedBy(c, dir, null, null);

            powerNodeList.add(n);
            idx++;
        }

        descriptor.applyTo(inPowerLoad);

        connect();
    }

    @Override
    public void onBreakElement() {
        super.onBreakElement();
        slowProcess.onBreakElement();

        for (AutoMinerPowerNode n : powerNodeList) {
            n.onBreakBlock();
        }
        powerNodeList.clear();
    }

    @Override
    public boolean onBlockActivated(Player entityPlayer, Direction side, float vx, float vy, float vz) {
        return inventory.take(entityPlayer.getMainHandItem());
    }

    @Override
    public boolean hasGui() {
        return true;
    }

    @Override
    public Container getInventory() {
        return inventory.getInventory();
    }

    @Override
    public void ghostDestroyed(int UUID) {
        if (UUID == descriptor.getGhostGroupUuid()) {
            super.ghostDestroyed(UUID);
        }
        slowProcess.ghostDestroyed();
    }

    @Override
    public void networkSerialize(DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeShort(slowProcess.pipeLength);
            stream.writeByte(slowProcess.job.ordinal());
            stream.writeBoolean(powerOk);
            stream.writeBoolean(slowProcess.silkTouch);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void setPowerOk(boolean b) {
        if (powerOk != (powerOk = b)) {
            needPublish();
        }
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        nbt.putBoolean("powerOk", powerOk);
        nbt.putBoolean("silkTouch", slowProcess.silkTouch);
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        powerOk = nbt.getBooleanOr("powerOk", false);
        slowProcess.silkTouch = nbt.getBooleanOr("silkTouch", false);
    }

    /**
     * The monitor's views (Baughn: the black part of its screen, where 1.12 showed an ore scanner's picture, gets its
     * stats, the slice at its mining height and two vertical cuts through the cone from the miner down to bedrock with the
     * drill marked): scanned every VIEW_S while it has power and a player is near, to the players near it.
     */
    void view(double dt) {
        if (!powerOk || !(node.coordonate.world() instanceof net.minecraft.server.level.ServerLevel level)) return;
        // (only for someone near enough to see the screen; one who comes near gets it at once)
        var at = node.coordonate.pos();
        int near = 0;
        for (var p : level.players()) if (p.blockPosition().closerThan(at, VIEW_RANGE)) near++;
        if (near == 0) {
            viewIn = 0;
            seen = 0;
            return;
        }
        if ((viewIn -= dt) > 0 && near <= seen) return;
        viewIn = VIEW_S;
        seen = near;
        var head = new net.minecraft.core.BlockPos(node.coordonate.x, node.coordonate.y - slowProcess.pipeLength, node.coordonate.z);
        byte[] slice = mods.eln.transparentnode.groundradar.GroundRadarElement.minerSlice(level, head).encode();
        byte[] cross = mods.eln.transparentnode.groundradar.GroundRadarElement.minerCross(level, at).encode();
        var stock = getInventory().getItem(AutoMinerContainer.MiningPipeSlotId);
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(slice.length + cross.length + 32);
        java.io.DataOutputStream o = new java.io.DataOutputStream(bos);
        preparePacketForClient(o);
        try {
            o.writeByte(viewId);
            o.writeInt(head.getY());
            o.writeInt(Utils.isEmpty(stock) ? 0 : stock.getCount());
            o.writeInt(slice.length);
            o.write(slice);
            o.writeInt(cross.length);
            o.write(cross);
        } catch (IOException e) {
            return;
        }
        node.sendPacketToAllClient(bos, VIEW_RANGE);
    }

    void pushLog(String log) {
        sendStringToAllClient(pushLogId, log);
    }

    @Override
    public byte networkUnserialize(DataInputStream stream) {
        byte packetType = super.networkUnserialize(stream);
        switch (packetType) {
            case toggleSilkTouch:
                slowProcess.toggleSilkTouch();
                needPublish();
                break;
            default:
                return packetType;
        }
        return unserializeNulldId;
    }

    @Override
    public Map<String, String> getWaila() {
        String state = switch (slowProcess.job) {
            case ore -> I18N.tr("Mining ore");
            case pipeAdd -> I18N.tr("Drilling down");
            case pipeRemove -> I18N.tr("Retracting pipe");
            case done -> I18N.tr("Done");
            case full -> I18N.tr("Buffer full");
            case chestFull -> I18N.tr("Output chest missing or full");
            default -> I18N.tr("Idle");
        };
        return mods.eln.compat.jade.ProbeLines.of()
            .headline(I18N.tr("State"), state)
            .headline(I18N.tr("Depth"), Meters.of(slowProcess.pipeLength, "m"))
            .headline(I18N.tr("Power"), Utils.plotVolt("", inPowerLoad.getU()).trim())
            .detail(I18N.tr("Silk touch"), slowProcess.silkTouch ? I18N.tr("Yes") : I18N.tr("No"));
    }

    /** Its supply and nominal voltage: Jade says "No power" under 2 % of it (node/PoweredDevice). */
    @Override
    public mods.eln.sim.ElectricalLoad powerLoad() {
        return inPowerLoad;
    }

    @Override
    public double nominalVolts() {
        return descriptor.nominalVoltage;
    }
}
