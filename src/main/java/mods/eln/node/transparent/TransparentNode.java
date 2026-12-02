package mods.eln.node.transparent;

import mods.eln.sim.process.destruct.Repair;
import mods.eln.Eln;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.Node;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;

public class TransparentNode extends Node implements mods.eln.bus.BusPeer, mods.eln.node.FacePins {

    public TransparentNodeElement element;

    /** Middle-click: the machine, as its item (#161). */
    @Override
    public net.minecraft.world.item.ItemStack pickItem(net.minecraft.world.phys.BlockHitResult hit, net.minecraft.world.level.LevelReader level) {
        return element == null ? net.minecraft.world.item.ItemStack.EMPTY : element.getPickItemStack();
    }
    public int elementId;
    public ServerPlayer removedByPlayer;

    @Override
    public boolean nodeAutoSave() {

        return false;
    }

    @Override
    public void onNeighborBlockChange() {
        super.onNeighborBlockChange();
        element.onNeighborBlockChange();
    }

    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt.getCompoundOrEmpty("node"));

        elementId = nbt.getShortOr("eid", (short) 0);
        // No device of this id in this version (removed or renamed), or it can't be built: throw, so that
        // NodeManager keeps the saved tag as an orphan instead of holding a node with no element.
        TransparentNodeDescriptor descriptor = Eln.transparentNodeItem.getDescriptor(elementId);
        if (descriptor == null) throw new IllegalStateException("no transparent node device with id " + elementId);
        try {
            element = (TransparentNodeElement) descriptor.ElementClass.getConstructor(TransparentNode.class, TransparentNodeDescriptor.class).newInstance(this, descriptor);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot build transparent node device " + elementId, e);
        }
        element.readFromNBT(nbt.getCompoundOrEmpty("element"));

    }

    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(Utils.newNbtTagCompund(nbt, "node"));

        nbt.putShort("eid", (short) elementId);

        element.writeToNBT(Utils.newNbtTagCompund(nbt, "element"));

    }

    /** A failure's destruction (no break, no drops): the element first lets go of what it owns elsewhere (its ghosts). */
    @Override
    public void physicalSelfDestruction(float explosionStrength) {
        if (!isDestructing() && element != null) element.onSelfDestruction();
        super.physicalSelfDestruction(explosionStrength);
    }

    @Override
    public void onBreakBlock() {

        element.onBreakElement();
        super.onBreakBlock();
        invalidateCapabilities();
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        if (element.isBurnt()) return null;
        return element.getElectricalLoad(side, lrdu);
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        if (element.isBurnt()) return null;
        return element.getThermalLoad(side, lrdu);
    }

    @Override
    public int getSideConnectionMask(Direction side, LRDU lrdu) {
        return element.getConnectionMask(side, lrdu);
    }

    @Override
    public String multiMeterString(Direction side) {
        return element.multiMeterString(side);
    }

    @Override
    public String thermoMeterString(Direction side) {
        return element.thermoMeterString(side);
    }

    /** Item handler of the element on a face (26.x item capability), null if none or burnt. */
    public net.neoforged.neoforge.transfer.ResourceHandler<net.neoforged.neoforge.transfer.item.ItemResource> getItemHandler(
        net.minecraft.core.Direction side) {
        if (element == null || element.isBurnt()) return null;
        return element.getItemHandler(side);
    }

    /** Forge Energy handler of the element on a face (26.x energy capability), null if none or burnt. */
    public net.neoforged.neoforge.transfer.energy.EnergyHandler getEnergyHandler(net.minecraft.core.Direction side) {
        if (element == null || element.isBurnt()) return null;
        return element.getEnergyHandler(side);
    }

    /** Fluid handler of the element (26.x fluid capability; fluid devices are ported with their batch). */
    public Object getFluidHandler() {
        return element.getFluidHandler();
    }

    @Override
    public void publishSerialize(DataOutputStream stream) {

        super.publishSerialize(stream);

        try {
            stream.writeShort(this.elementId);
            element.networkSerialize(stream);
        } catch (IOException e) {

            e.printStackTrace();
        }

    }

    public enum FrontType {
        BlockSide, PlayerView, PlayerViewHorizontal, BlockSideInv
    }

    ;

    @Override
    public void initializeFromThat(Direction side, LivingEntity entityLiving, ItemStack itemStack) {
        try {
            // Direction front = null;
            TransparentNodeDescriptor descriptor = Eln.transparentNodeItem.getDescriptor(itemStack);
            /*
			 * switch(descriptor.getFrontType()) { case BlockSide: front = side; break; case PlayerView: front = Utils.entityLivingViewDirection(entityLiving).getInverse(); break; case PlayerViewHorizontal: front = Utils.entityLivingHorizontalViewDirection(entityLiving).getInverse(); break;
			 * 
			 * }
			 */

            elementId = descriptor.parentItemDamage; // the 1.12 id, as in node NBT and client packets
            element = (TransparentNodeElement) descriptor.ElementClass.getConstructor(TransparentNode.class, TransparentNodeDescriptor.class).newInstance(this, descriptor);
            element.readItemStack(itemStack);
            element.initializeFromThat(side, entityLiving, mods.eln.generic.ItemNbt.get(itemStack));
            invalidateCapabilities();
        } catch (InstantiationException e) {

            e.printStackTrace();
        } catch (IllegalAccessException e) {

            e.printStackTrace();
        } catch (IllegalArgumentException e) {

            e.printStackTrace();
        } catch (InvocationTargetException e) {

            e.printStackTrace();
        } catch (NoSuchMethodException e) {

            e.printStackTrace();
        } catch (SecurityException e) {

            e.printStackTrace();
        }

    }

    @Override
    public void initializeFromNBT() {
        element.initialize();
        invalidateCapabilities();
    }

    public boolean onBlockActivated(Player entityPlayer, Direction side, float vx, float vy, float vz) {
        // Burnt: a meter reads it, anything else repairs it or says what it needs; no GUI, no use (Baughn).
        if (element.isBurnt()) return meterUse(entityPlayer, side) || Repair.onActivated(element, entityPlayer) || true;
        if (mods.eln.misc.Utils.isPlayerUsingWrench(entityPlayer) && element.wrenchTurn(entityPlayer)) {
            mods.eln.node.voxel.VoxelNode.neighbourPlaced(this);   // (turned: the voxel cables at its faces record what they meet now)
            return true;
        }
        if (element.onBlockActivated(entityPlayer, side, vx, vy, vz)) return true;
        if (mods.eln.fluid.FluidBuckets.use(entityPlayer, element.getFluidHandler())) return true;   // 26.x: buckets in and out
        return super.onBlockActivated(entityPlayer, side, vx, vy, vz);
    }

    @Override
    public boolean timeExempt() {
        return element != null && element.timeExempt();
    }

    @Override
    public boolean hasGui(Direction side) {
        if (element == null || element.isBurnt()) return false;
        return element.hasGui();
    }

    public Container getInventory(Direction side) {
        if (element == null) return null;
        return element.getInventory();
    }

    @Override
    public void networkUnserialize(DataInputStream stream, ServerPlayer player) {
        super.networkUnserialize(stream, player);

        Direction side;
        try {
            if (elementId == stream.readShort()) {
                element.networkUnserialize(stream, player);
            } else {
                Utils.println("Transparent node unserialize miss");
            }
        } catch (IOException e) {

            e.printStackTrace();
        }
    }

    @Override
    public void connectJob() {
        super.connectJob();
        // A burnt element keeps only its thermal loads in the simulation (see TransparentNodeElement.connectBurntJob).
        if (element.isBurnt()) element.connectBurntJob();
        else {
            element.connectJob();
            // its bus ports: linked to a voxel bus cable on their face (the cable links back from its side)
            for (Direction side : Direction.values())
                if (getNeighbor(side) instanceof mods.eln.node.voxel.VoxelNode v && v.isAdded()) {
                    if (element.busPortOn(side) instanceof mods.eln.bus.BusPort bp)
                        for (mods.eln.misc.LRDU l : mods.eln.misc.LRDU.values()) mods.eln.bus.BusNet.link(bp, v.busPortAt(side.getInverse(), l));
                    v.connectPeerPins(side.getInverse(), this);   // (its pins: the voxel cables ending at them)
                }
        }
    }

    @Override
    public void disconnectJob() {
        super.disconnectJob();
        if (element.isBurnt()) element.disconnectBurntJob();
        else element.disconnectJob();
        java.util.Set<mods.eln.bus.BusPort> ports = new java.util.HashSet<>();
        for (Direction side : Direction.values()) {
            if (element.busPortOn(side) instanceof mods.eln.bus.BusPort bp) ports.add(bp);
            for (var pin : element.facePins(side)) if (pin.bus() != null) ports.add(pin.bus());
        }
        if (!ports.isEmpty()) mods.eln.bus.BusNet.detach(ports);
    }

    @Override
    public mods.eln.bus.BusPort busPortOn(Direction side) {
        return element == null || element.isBurnt() ? null : element.busPortOn(side);
    }

    @Override
    public java.util.List<FacePin> facePins(Direction side) {
        return element == null || element.isBurnt() ? java.util.List.of() : element.facePins(side);
    }

    @Override
    public void checkCanStay(boolean onCreate) {

        super.checkCanStay(onCreate);
        element.checkCanStay(onCreate);
    }

    public void dropElement(ServerPlayer entityPlayer) {
        // A burnt device is slag: its contents drop, the device itself doesn't; a wreck gives scrap (Wreck)
        if (element != null && element.isWrecked() && Utils.mustDropItem(entityPlayer)
            && coordonate.world() instanceof net.minecraft.server.level.ServerLevel sl)
            for (var s : mods.eln.sim.process.destruct.Wreck.scrap(sl, element.transparentNodeDescriptor.newItemStack())) dropItem(s);
        if (element != null && !element.isBurnt())
            if (Utils.mustDropItem(entityPlayer))
                dropItem(element.getDropItemStack());
    }

    @Override
    public String getNodeUuid() {

        return "t";
    }

    @Override
    public void unload() {
        super.unload();
        if (element != null)
            element.unload();
        invalidateCapabilities();

    }

}
