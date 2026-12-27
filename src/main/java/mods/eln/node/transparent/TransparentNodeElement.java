package mods.eln.node.transparent;

import mods.eln.Eln;
import mods.eln.ghost.GhostObserver;
import mods.eln.misc.*;
import mods.eln.node.INodeElement;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.IProcess;
import mods.eln.sim.ThermalConnection;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.mna.component.Component;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.nbt.NbtThermalLoad;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.destruct.FailureCause;
import mods.eln.sim.process.destruct.IBurnable;
import mods.eln.sim.process.destruct.ValueWatchdog;
import mods.eln.sound.IPlayer;
import mods.eln.sound.SoundCommand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public abstract class TransparentNodeElement implements GhostObserver, IPlayer, INodeElement, IBurnable {

    public ArrayList<IProcess> slowProcessList = new ArrayList<IProcess>(4);
    /** Run each tick before the electrical step (Simulator's slow pre-processes), e.g. to plan the step's loads. */
    public ArrayList<IProcess> slowPreProcessList = new ArrayList<IProcess>(1);

    public ArrayList<IProcess> electricalProcessList = new ArrayList<IProcess>(4);
    public ArrayList<Component> electricalComponentList = new ArrayList<Component>(4);
    public ArrayList<State> electricalLoadList = new ArrayList<State>(4);

    public ArrayList<IProcess> thermalFastProcessList = new ArrayList<IProcess>(4);
    public ArrayList<ThermalConnection> thermalConnectionList = new ArrayList<ThermalConnection>(4);
    public ArrayList<NbtThermalLoad> thermalLoadList = new ArrayList<NbtThermalLoad>(4);


    public static final byte unserializeGroundedId = -127;
    public static final byte unserializeNulldId = -128;
    public TransparentNodeDescriptor transparentNodeDescriptor;

    public TransparentNodeDescriptor getDescriptor() {
        return transparentNodeDescriptor;
    }

    protected void serialiseItemStack(DataOutputStream stream, ItemStack stack) throws IOException {
        Utils.serialiseItemStack(stream, stack);
    }

    public void connectJob() {
        // If we are about to destruct ourselves, do not add any elements to the simulation anymore.
        if (node != null && node.isDestructing()) return;
        
        Eln.simulator.addAllSlowProcess(slowProcessList);
        for (IProcess p : slowPreProcessList) Eln.simulator.addSlowPreProcess(p);

        Eln.simulator.addAllElectricalComponent(electricalComponentList);
        for (State load : electricalLoadList) Eln.simulator.addElectricalLoad(load);
        Eln.simulator.addAllElectricalProcess(electricalProcessList);

        Eln.simulator.addAllThermalConnection(thermalConnectionList);
        ambient = mods.eln.sim.Ambient.relative(node.coordonate);
        mods.eln.sim.Ambient.stamp(thermalLoadList, ambient);
        for (NbtThermalLoad load : thermalLoadList) Eln.simulator.addThermalLoad(load);
        Eln.simulator.addAllThermalFastProcess(thermalFastProcessList);
    }

    /** Its pins on side's edges with several pins (FacePins), or none. */
    public java.util.List<mods.eln.node.FacePins.FacePin> facePins(mods.eln.misc.Direction side) {
        return java.util.List.of();
    }

    /** What its port on side toward lrdu is for, as the player reads it pointing at it (node.voxel.PortAt; translated),
     *  or null for the kind its mask and load say (PortLabels.generic). leftward: a face pin's (FacePins), else 0; a
     *  shaft's port is asked with lrdu null. */
    public String portLabel(mods.eln.misc.Direction side, mods.eln.misc.LRDU lrdu, int leftward) {
        return null;
    }

    /** Its field bus port on side, or null (TransparentNode links it to a voxel bus cable on that face). */
    public mods.eln.bus.BusPort busPortOn(mods.eln.misc.Direction side) {
        return null;
    }

    /** The ambient where it stands, on the Tc scale (Ambient; stamped on its thermal loads in connectJob). */
    public double ambient;

    public void disconnectJob() {
        Eln.simulator.removeAllSlowProcess(slowProcessList);
        for (IProcess p : slowPreProcessList) Eln.simulator.removeSlowPreProcess(p);

        Eln.simulator.removeAllElectricalComponent(electricalComponentList);
        for (State load : electricalLoadList) Eln.simulator.removeElectricalLoad(load);
        Eln.simulator.removeAllElectricalProcess(electricalProcessList);

        Eln.simulator.removeAllThermalConnection(thermalConnectionList);
        for (NbtThermalLoad load : thermalLoadList) Eln.simulator.removeThermalLoad(load);
        Eln.simulator.removeAllThermalFastProcess(thermalFastProcessList);
    }

    public TransparentNode node;
    public Direction front;
    public boolean grounded = true;


    public void onGroundedChangedByClient() {
        needPublish();
    }

    public byte networkUnserialize(DataInputStream stream, ServerPlayer player) {
        return networkUnserialize(stream);
    }

    public byte networkUnserialize(DataInputStream stream) {
        byte readed;
        try {
            switch (readed = stream.readByte()) {
                case unserializeGroundedId:
                    grounded = stream.readByte() != 0 ? true : false;
                    onGroundedChangedByClient();
                    return unserializeNulldId;
                default:
                    return readed;
            }
        } catch (IOException e) {

            e.printStackTrace();
        }
        return unserializeNulldId;
    }

    public int getLightValue() {
        return 0;
    }

    public boolean hasGui() {
        return false;
    }

    /** Stasis Delvers: keep this device running in stopped land (NodeBase.timeExempt). */
    public boolean timeExempt() {
        return false;
    }

    public Container getInventory() {
        return null;
    }

    public void preparePacketForClient(DataOutputStream stream) {
        node.preparePacketForClient(stream);
    }

    public void sendIdToAllClient(byte id) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(64);
        DataOutputStream packet = new DataOutputStream(bos);

        preparePacketForClient(packet);

        try {
            packet.writeByte(id);
        } catch (IOException e) {

            e.printStackTrace();
        }

        sendPacketToAllClient(bos);
    }


    public void sendStringToAllClient(byte id, String str) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(64);
        DataOutputStream packet = new DataOutputStream(bos);

        preparePacketForClient(packet);

        try {
            packet.writeByte(id);
            packet.writeUTF(str);
        } catch (IOException e) {

            e.printStackTrace();
        }

        sendPacketToAllClient(bos);
    }


    private void sendPacketToAllClient(ByteArrayOutputStream bos) {
        node.sendPacketToAllClient(bos);
    }

    public TransparentNodeElement(TransparentNode transparentNode, TransparentNodeDescriptor descriptor) {
        this.node = transparentNode;
        this.transparentNodeDescriptor = descriptor;
        if (descriptor.hasGhostGroup()) Eln.ghostManager.addObserver(this);
    }

    /** The element's fluid handler (26.x fluid capability), null if none; fluid devices come with their batch. */
    public Object getFluidHandler() {
        return null;
    }

    /**
     * The element's items as seen from a block face (26.x item capability: hoppers, pipes): the inventory's own sided
     * rules (getAccessibleSlotsFromSide / canInsertItem / canExtractItem), null where it exposes no slot on that face,
     * for the null side, and while burnt. Plain TransparentNodeElementInventory exposes nothing, so devices whose
     * slots are upgrades (cores, cables, regulators...) stay closed. WorldlyContainerWrapper defers setChanged (and
     * so inventoryChange) to the commit of the outermost transaction.
     */
    @Nullable
    public net.neoforged.neoforge.transfer.ResourceHandler<net.neoforged.neoforge.transfer.item.ItemResource> getItemHandler(
        @Nullable net.minecraft.core.Direction side) {
        if (side == null || isBurnt()) return null;
        if (!(getInventory() instanceof net.minecraft.world.WorldlyContainer wc) || wc.getSlotsForFace(side).length == 0) return null;
        return new net.neoforged.neoforge.transfer.item.WorldlyContainerWrapper(wc, side);
    }


    /**
     * The element's Forge Energy handler on a block face (26.x energy capability), null if none; TransparentNode
     * hides it while burnt.
     */
    @Nullable
    public net.neoforged.neoforge.transfer.energy.EnergyHandler getEnergyHandler(@Nullable net.minecraft.core.Direction side) {
        return null;
    }


    public void onNeighborBlockChange() {
        checkCanStay(false);
    }


    public void checkCanStay(boolean onCreate) {
        Block block;
        boolean needDestroy = false;
        if (transparentNodeDescriptor.mustHaveFloor()) {
            if (!node.isBlockOpaque(Direction.YN)) {
                // (devices that may stand on more than solid blocks: a boiler on a turbine)
                var below = node.coordonate.world().getBlockState(node.coordonate.pos().below()).getBlock();
                if (!transparentNodeDescriptor.isFloor(below)) needDestroy = true;
            }
        }
        if (transparentNodeDescriptor.mustHaveCeiling()) {
            if (!node.isBlockOpaque(Direction.YP)) needDestroy = true;
        }
        if (transparentNodeDescriptor.mustHaveWallFrontInverse()) {
            if (!node.isBlockOpaque(front.getInverse())) needDestroy = true;
        }
        if (transparentNodeDescriptor.mustHaveWall()) {
            boolean wall = false;

            if (node.isBlockOpaque(Direction.XN)) wall = true;
            if (node.isBlockOpaque(Direction.XP)) wall = true;
            if (node.isBlockOpaque(Direction.ZN)) wall = true;
            if (node.isBlockOpaque(Direction.ZP)) wall = true;

            if (!wall) needDestroy = true;
        }

        if (needDestroy) {
            selfDestroy();
        }
    }

    /**
     * Destroyed by a failure (NodeBase.physicalSelfDestruction: no break, nothing dropped): let go of what it owns outside
     * its block, as a multiblock's ghost cells (a burst Still Pot left its seven ghosts behind). Default: nothing.
     */
    public void onSelfDestruction() {
    }

    /**
     * Lost its support (or a ghost of its group): broken like a block, with the break effects, and dropped with its
     * contents by the block entity's removal (onBreakElement). Baughn: devices vanished instead of dropping, because
     * physicalSelfDestruction (the failure path) drops nothing.
     */
    public void selfDestroy() {
        if (node.isDestructing()) return;
        node.coordonate.world().destroyBlock(node.coordonate.pos(), false);
    }
    /*
	public static boolean canBePlacedOnSide(Direction side,int type)
	{
		return true;
	}
	*/

    public void stop(int uuid) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8);
        DataOutputStream stream = new DataOutputStream(bos);

        try {
            stream.writeByte(Eln.packetDestroyUuid);
            stream.writeInt(uuid);

            sendPacketToAllClient(bos);
        } catch (IOException e) {

            e.printStackTrace();

        }
    }

    public void onBreakElement() {
        if (useUuid()) stop(uuid);

        if (transparentNodeDescriptor.hasGhostGroup()) {
            Eln.ghostManager.removeObserver(node.coordonate);
            Eln.ghostManager.removeGhostAndBlockWithObserver(node.coordonate);
            //transparentNodeDescriptor.getGhostGroup(front).erase(node.coordonate);
        }
        node.dropInventory(getInventory());
        node.dropElement(node.removedByPlayer);

    }

    public ItemStack getDropItemStack() {
        ItemStack itemStack = transparentNodeDescriptor.newItemStack();
        mods.eln.generic.ItemNbt.set(itemStack, getItemStackNBT());
        return itemStack;
    }

    public CompoundTag getItemStackNBT() {
        return null;
    }

    /** Middle-click's item (TransparentNode.pickItem): the drop, unless the drop carries what a copy must not (a tank's contents). */
    public ItemStack getPickItemStack() {
        return getDropItemStack();
    }

    /** The placing stack, before initializeFromThat: for what an item carries outside its custom data (an item component). */
    public void readItemStack(ItemStack stack) {
    }


    public abstract ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu);

    public abstract ThermalLoad getThermalLoad(Direction side, LRDU lrdu);

    public abstract int getConnectionMask(Direction side, LRDU lrdu);


    public abstract String multiMeterString(Direction side);

    public abstract String thermoMeterString(Direction side);


    /** Bit in the header byte of networkSerialize: the element is burnt out. */
    public static final int HEADER_BURNT = 0x10;
    /** ... and wrecked by its own explosion (Wreck). */
    public static final int HEADER_WRECKED = 0x20;

    public void networkSerialize(DataOutputStream stream) {
        try {
            stream.writeByte(front.getInt() + (grounded ? 8 : 0) + (isBurnt() ? HEADER_BURNT : 0) + (isWrecked() ? HEADER_WRECKED : 0));
        } catch (IOException e) {

            e.printStackTrace();
        }
    }


    public void initializeFromThat(Direction front, LivingEntity entityLiving, CompoundTag itemStackNbt) {
        this.front = front;
        readItemStackNBT(itemStackNbt);
        initialize();
    }

    public abstract void initialize();

    public void readItemStackNBT(CompoundTag nbt) {

    }


    //  public abstract void destroyFrom(SixNode sixNode);

    public abstract boolean onBlockActivated(Player entityPlayer, Direction side,
                                             float vx, float vy, float vz);

    /**
     * The wrench key and a click turn the device a quarter turn, where it may turn (Baughn 2026-10-31: placing a
     * machine had turned its neighbours, and nothing turned them back). True when it turned. A device that
     * implements FluidPlacement.Turnable (any that just takes a quarter turn) turns by it; one with more to turn overrides this (an antenna's terminals, a
     * shaft machine's shaft); most devices don't turn.
     */
    public boolean wrenchTurn(Player player) {
        return mods.eln.fluid.FluidPlacement.turn(this);
    }


    public void readFromNBT(CompoundTag nbt) {
        Container inv = getInventory();
        if (inv != null) {
            Utils.readFromNBT(nbt, "inv", inv);
        }

        INBTTReady.readAll(nbt, electricalLoadList, thermalLoadList, electricalComponentList,
            slowProcessList, electricalProcessList, thermalFastProcessList, slowPreProcessList);

        byte b = nbt.getByteOr("others", (byte) 0);
        front = Direction.fromInt(b & 0x7);
        grounded = (b & 8) != 0;
        burnt = nbt.contains("burnt") ? FailureCause.fromOrdinal(nbt.getByteOr("burnt", (byte) 0) - 1) : null;
        burntKind = burnt != null ? Failure.Kind.fromOrdinal(nbt.getByteOr("burntKind", (byte) 0)) : null;
        wrecked = burnt != null && nbt.getBooleanOr("wrecked", false);
        burntValue = burnt != null ? nbt.getDoubleOr("burntValue", Double.NaN) : Double.NaN;
    }


    public void writeToNBT(CompoundTag nbt) {
        if (burnt != null) {
            nbt.putByte("burnt", (byte) (burnt.ordinal() + 1));
            nbt.putByte("burntKind", (byte) burntKind.ordinal());
            if (wrecked) nbt.putBoolean("wrecked", true);
            if (!Double.isNaN(burntValue)) nbt.putDouble("burntValue", burntValue);
        }

        Container inv = getInventory();
        if (inv != null) {
            Utils.writeToNBT(nbt, "inv", inv);
        }

        INBTTReady.writeAll(nbt, electricalLoadList, thermalLoadList, electricalComponentList,
            slowProcessList, electricalProcessList, thermalFastProcessList, slowPreProcessList);


        nbt.putByte("others", (byte) (front.getInt() + (grounded ? 8 : 0)));
    }

    public void reconnect() {
        node.reconnect();
    }

    public void needPublish() {
        node.setNeedPublish(true);
    }


    public void connect() {
        node.connect();
    }

    public void disconnect() {
        node.disconnect();
    }

    @Override
    public void inventoryChange(Container inventory) {
    }

    public float getLightOpacity() {

        return 0f;
    }

    public Coordonate getGhostObserverCoordonate() {
        return node.coordonate;

    }

    public void ghostDestroyed(int UUID) {
        if (UUID == transparentNodeDescriptor.getGhostGroupUuid()) {
            selfDestroy();
        }
    }

    public boolean ghostBlockActivated(int UUID, Player entityPlayer, Direction side, float vx, float vy, float vz) {
        if (UUID == transparentNodeDescriptor.getGhostGroupUuid()) {
            return node.onBlockActivated(entityPlayer, side, vx, vy, vz);
        }
        return false;
    }


    public Level world() {

        return node.coordonate.world();
    }

    public Coordonate coordonate() {
        return node.coordonate;
    }


    private int uuid = 0;

    public int getUuid() {
        if (uuid == 0) {
            uuid = Utils.getUuid();
        }
        return uuid;
    }

    public boolean useUuid() {
        return uuid != 0;
    }

    public void play(SoundCommand s) {
        s.addUuid(getUuid());
        s.set(node.coordonate);
        s.play();
    }

    public void unload() {

    }

    /** Set when the device burnt out (see Failure); null while it works. */
    @Nullable
    private FailureCause burnt;
    @Nullable
    private Failure.Kind burntKind;

    /** Wrecked by its own explosion (Wreck; saved "wrecked", additive: an older jar sees it burnt). */
    private boolean wrecked;
    /** The watched value when it failed (saved "burntValue"); NaN if not kept. */
    private double burntValue = Double.NaN;

    @Override
    public boolean isWrecked() {
        return burnt != null && wrecked;
    }

    @Override
    public double getBurntValue() {
        return burntValue;
    }

    /** Burn out as a wreck (Failure, outcome EXPLODE; Wreck): burnt, and drawn and dropped as one. */
    public void wreck(FailureCause cause, Failure.Kind kind, double value) {
        burn(cause, kind);
        if (burnt == null) return;
        wrecked = true;
        burntValue = value;
        onWrecked();
        needPublish();
    }

    /**
     * Burst open: what it held escapes. Without this a burst vessel kept the pressure that burst it, and one rebuilt
     * (failure.wrecksRepairable) burst again on its first tick (review 2026-12-02). Default: a fluid device's own port
     * nodes go to air at 1 atm and the ambient temperature; stubs lumped into a pipe run (a boiler's feed) are the run's
     * and keep what the run holds; a tank box bursts whole (TankElement.onWrecked).
     */
    protected void onWrecked() {
        for (var n : burstVessels()) n.fill(0, mods.eln.sim.fluid.Water.P_ATM, mods.eln.sim.Ambient.kelvin(node.coordonate));
    }

    /** What its burst lets out and spills (oil/Spill): a fluid device's own port nodes. */
    public java.util.Collection<mods.eln.sim.fluid.FluidNode> burstVessels() {
        java.util.Set<mods.eln.sim.fluid.FluidNode> own = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        if (this instanceof mods.eln.sim.fluid.FluidDevice fd)
            for (var p : fd.fluidPorts()) if (p.node() != null && !p.node().fixed && !p.node().lumpable) own.add(p.node());
        return own;
    }

    /** Whether other was wrecked with it as one machine (a tank box burst whole), so its blast spares other's block too. */
    public boolean wreckedWith(TransparentNodeElement other) {
        return false;
    }

    /** A wreck is rebuilt with one of the same machine, and only if the config allows it (Wreck.repairable). */
    @Override
    public ItemStack getRepairPart() {
        if (!isWrecked()) return mods.eln.sim.process.destruct.IBurnable.super.getRepairPart();
        return mods.eln.sim.process.destruct.Wreck.repairable ? mods.eln.sim.process.destruct.Repair.sameItem(this) : ItemStack.EMPTY;
    }

    @Override
    @Nullable
    public Failure.Kind getBurntKind() {
        return burntKind;
    }

    @Override
    @Nullable
    public FailureCause getBurnt() {
        return burnt;
    }

    @Override
    public Coordonate getBurnableCoordonate() {
        return coordonate();
    }

    /** Burn out: stay in the world, out of the simulation but for its thermal loads (connectBurntJob), until repaired. */
    @Override
    public void burn(FailureCause cause, Failure.Kind kind) {
        if (burnt != null) return;
        node.disconnect();
        burnt = cause;
        burntKind = kind;
        node.connect();
        node.setLightValue(0);   // (a glow process sets it again after repair)
        needPublish();
        node.invalidateCapabilities();
    }

    /**
     * In the simulation while burnt (TransparentNode calls it instead of connectJob): only the thermal loads and the
     * connections among them, so it cools to ambient through Rp and does nothing else. Baughn: a damaged machine
     * should tick, but should stop doing useful things.
     */
    public void connectBurntJob() {
        if (node != null && node.isDestructing()) return;
        ambient = mods.eln.sim.Ambient.relative(node.coordonate);
        mods.eln.sim.Ambient.stamp(thermalLoadList, ambient);
        for (NbtThermalLoad load : thermalLoadList) Eln.simulator.addThermalLoad(load);
        Eln.simulator.addAllThermalConnection(burntThermalConnections(thermalConnectionList, thermalLoadList));
    }

    public void disconnectBurntJob() {
        for (NbtThermalLoad load : thermalLoadList) Eln.simulator.removeThermalLoad(load);
        Eln.simulator.removeAllThermalConnection(burntThermalConnections(thermalConnectionList, thermalLoadList));
    }

    /** The connections with both ends in loads: one to a load left out of the simulation would pile up its heat. */
    public static java.util.List<ThermalConnection> burntThermalConnections(java.util.List<ThermalConnection> connections,
                                                                            java.util.List<? extends ThermalLoad> loads) {
        java.util.List<ThermalConnection> out = new ArrayList<>();
        for (ThermalConnection c : connections) if (loads.contains(c.L1) && loads.contains(c.L2)) out.add(c);
        return out;
    }

    @Override
    public void repair() {
        if (burnt == null) return;
        node.disconnect();
        burnt = null;
        burntKind = null;
        wrecked = false;
        burntValue = Double.NaN;
        for (NbtThermalLoad load : thermalLoadList) load.Tc = load.ambient;
        for (IProcess p : slowProcessList) if (p instanceof ValueWatchdog) ((ValueWatchdog) p).reset();
        for (IProcess p : electricalProcessList) if (p instanceof ValueWatchdog) ((ValueWatchdog) p).reset();
        for (IProcess p : thermalFastProcessList) if (p instanceof ValueWatchdog) ((ValueWatchdog) p).reset();
        node.connect();
        needPublish();
        node.invalidateCapabilities();
    }

    public Map<String, String> getWaila() {
        var wailaList = mods.eln.compat.jade.ProbeLines.of();
        String info = multiMeterString(this.front);
        if (info != null && !info.isEmpty()) wailaList.headline("Info", info);
        return wailaList;
    }
}
