package mods.eln.transparentnode.teleporter;


import mods.eln.api.Meters;
import mods.eln.i18n.I18N;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.network.ClientValues;
import mods.eln.node.NodePeriodicPublishProcess;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.IProcess;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.nbt.NbtElectricalLoad;
import mods.eln.sim.process.destruct.VoltageStateWatchDog;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sixnode.lampsocket.LightBlockEntity;
import mods.eln.sound.SoundCommand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TeleporterElement extends TransparentNodeElement implements ITeleporter, mods.eln.node.PoweredDevice {

    TeleporterDescriptor descriptor;
    NbtElectricalLoad powerLoad = new NbtElectricalLoad("powerLoad");
    Resistor powerResistor = new Resistor(powerLoad, null);
    TeleporterSlowProcess slowProcess = new TeleporterSlowProcess();

    NodePeriodicPublishProcess publisher;
    static public final ArrayList<ITeleporter> teleporterList = new ArrayList<ITeleporter>();

    public TeleporterElement(TransparentNode transparentNode,
                             TransparentNodeDescriptor descriptor) {
        super(transparentNode, descriptor);
        this.descriptor = (TeleporterDescriptor) descriptor;
        publisher = new NodePeriodicPublishProcess(node, 2, 1);
        powerLoad.isPrivateSubSystem();
        electricalLoadList.add(powerLoad);
        electricalComponentList.add(powerResistor);
        slowProcessList.add(slowProcess);
        slowProcessList.add(publisher);

        teleporterList.add(this);

        Failure exp = new Failure(this).machine();
        slowProcessList.add(voltageWatchdog.set(powerLoad).setUNominal(this.descriptor.cable.electricalNominalVoltage).set(exp));

    }

    VoltageStateWatchDog voltageWatchdog = new VoltageStateWatchDog();

    Coordonate lightCoordonate;

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {

        return powerLoad;
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {

        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {

        if (side == Direction.YP || side == Direction.YN) return 0;
        if (lrdu != LRDU.Down) return 0;
        return node.maskElectricalPower;
    }

    @Override
    public String multiMeterString(Direction side) {

        return null;
    }

    @Override
    public String thermoMeterString(Direction side) {

        return null;
    }

    @Override
    public boolean hasGui() {
        return true;
    }

    @Override
    public void initialize() {

        descriptor.cable.applyTo(powerLoad);

        powerResistor.highImpedance();

        for (Coordonate c : descriptor.getPowerCoordonate(node.coordonate.world())) {
            TeleporterPowerNode n = new TeleporterPowerNode();
            n.setElement(this);
            c.applyTransformation(front, node.coordonate);
            n.onBlockPlacedBy(c, Direction.XN, null, null);

            powerNodeList.add(n);
        }

        lightCoordonate = new Coordonate(this.descriptor.lightCoordonate);
        lightCoordonate.applyTransformation(front, node.coordonate);

        descriptor.ghostDoorClose.newRotate(front).eraseGeo(node.coordonate);
        descriptor.ghostDoorOpen.newRotate(front).plot(node.coordonate, node.coordonate, descriptor.getGhostGroupUuid());

        connect();
    }

    @Override
    public void onBreakElement() {

        super.onBreakElement();

        for (TeleporterPowerNode n : powerNodeList) {
            n.onBreakBlock();
        }
        powerNodeList.clear();
        unregister();
    }

    ArrayList<TeleporterPowerNode> powerNodeList = new ArrayList<TeleporterPowerNode>();

    @Override
    public void unload() {
        super.unload();
        unregister();
    }

    void unregister() {
        teleporterList.remove(this);
    }

    @Override
    public boolean onBlockActivated(Player entityPlayer, Direction side,
                                    float vx, float vy, float vz) {

        return false;
    }

    String name = "Unnamed";
    /** Where Start goes: another teleporter (by its teleport coordinate) or a point (Baughn 2026-12-06: a list like Waystones, and coordinates). */
    Target target = Target.NONE;
    /** A destination saved by name before the list (key "targetName"), matched once a teleporter of that name is loaded. */
    String legacyTargetName = "";
    double energyHit = 0;
    double energyTarget = 0;
    double powerCharge = 2000;

    @Override
    public void writeToNBT(CompoundTag nbt) {

        super.writeToNBT(nbt);

        nbt.putString("name", name);
        nbt.putByte("targetKind", target.kind());
        if (!legacyTargetName.isEmpty()) nbt.putString("targetName", legacyTargetName);
        nbt.putInt("targetX", target.x());
        nbt.putInt("targetY", target.y());
        nbt.putInt("targetZ", target.z());
        nbt.putDouble("powerCharge", powerCharge);
        nbt.putBoolean("reset", state != StateIdle);

    }

    @Override
    public void readFromNBT(CompoundTag nbt) {

        super.readFromNBT(nbt);

        name = nbt.getStringOr("name", "");
        byte kind = nbt.getByteOr("targetKind", Target.KIND_NONE);
        target = Target.of(kind, nbt.getIntOr("targetX", 0), nbt.getIntOr("targetY", 0), nbt.getIntOr("targetZ", 0));
        legacyTargetName = target.kind() == Target.KIND_NONE ? nbt.getStringOr("targetName", "") : "";
        // (the old default destination was "Unnamed", the default name: an unset booth must not pick up another)
        if (legacyTargetName.equals(name) || legacyTargetName.equals("Unnamed")) legacyTargetName = "";
        // (an older handler stored what the client sent: a negative charge power is a negative resistance)
        powerCharge = ClientValues.load(nbt.getDoubleOr("powerCharge", 2000), 2000, 20000, 2000);

        if (nbt.getBooleanOr("reset", false))
            state = StateReset;
    }

    public static final byte StateIdle = 0;
    public static final byte StateStart = 1;
    public static final byte StateClose = 2;
    public static final byte StateCharge = 3;
    public static final byte StateTeleport = 4;
    public static final byte StateOpen = 5;
    public static final byte StateReserved = 6;
    public static final byte StateReset = 7;
    /** Charged for a jump to coordinates: one landing try a tick (each may load a chunk), then StateTeleport. */
    public static final byte StateLanding = 8;

    byte state = StateIdle;
    float timeCounter;

    boolean doorState = true;

    void setState(byte state) {
        if (state != this.state) {
            timeCounter = 0;
            switch (this.state) {
                case StateCharge:
                    powerResistor.highImpedance();
                    publisher.reconfigure(2, 1);
                    energyHit = 0;
                    processRatio = 0;
                    break;

                case StateReserved:
                    publisher.reconfigure(2, 1);
                    doorState = true;
                    processRatio = 0;
                    break;
                case StateClose:
                    descriptor.ghostDoorOpen.newRotate(front).eraseGeo(node.coordonate);
                    break;
                case StateOpen:
                    descriptor.ghostDoorClose.newRotate(front).eraseGeo(node.coordonate);
                    break;
                default:
                    break;
            }

            this.state = state;

            switch (this.state) {
                case StateClose:
                    doorState = false;
                    descriptor.ghostDoorClose.newRotate(front).plot(node.coordonate, node.coordonate, descriptor.getGhostGroupUuid());
                    break;
                case StateOpen:
                    doorState = true;
                    descriptor.ghostDoorOpen.newRotate(front).plot(node.coordonate, node.coordonate, descriptor.getGhostGroupUuid());
                    break;
                case StateCharge:
                    powerResistor.setR(Math.pow(descriptor.cable.electricalNominalVoltage, 2) / powerCharge);
                    publisher.reconfigure(0.4, 0);
                    break;
                case StateReserved:
                    publisher.reconfigure(0.4, 0);
                    break;
                default:
                    break;
            }

            Utils.println("Teleporter state=" + state);
            needPublish();

        }
    }

    @Override
    public boolean powered() {
        return powerLoad.getU() >= descriptor.cable.electricalNominalVoltage * 0.8;
    }

    @Override
    public boolean reservate() {
        if (state != StateIdle) return false;
        if (!powered()) return false;

        setState(StateReserved);
        imMaster = false;
        return true;
    }

    @Override
    public void reservateRefresh(boolean doorState, float processRatio) {
        reservateRefreshed = true;
        if (this.doorState == false && doorState == true) {
            setState(StateOpen);
            // setState(StateReserved);
        }
        if (this.doorState == true && doorState == false) {
            setState(StateClose);
            // setState(StateReserved);
        }
        this.processRatio = processRatio;
    }

    boolean reservateRefreshed = false;

    float processRatio = 0;
    public static final byte eventNoTargetFind = 1;
    public static final byte eventMultipleoTargetFind = 2;
    public static final byte eventTargetFind = 3;
    public static final byte eventSameTarget = 4;
    public static final byte eventNotSameDimensionTarget = 5;
    public static final byte eventTargetBusy = 6;
    public static final byte eventInstablePowerSupply = 7;
    public static final byte eventLowVoltage = 8;
    public static final byte eventNoLanding = 9;
    public static final byte eventTargetNoPower = 10;
    boolean imMaster = false;

    class TeleporterSlowProcess implements IProcess {

        int dx, dy, dz;

        int blinkCounter = 0;
        int soundCounter = 0;
        Target trip = Target.NONE;
        int landingTries;

        @Override
        public void process(double time) {
            if (!legacyTargetName.isEmpty()) {
                ITeleporter t = byLegacyName(legacyTargetName);
                if (t != null) {
                    target = Target.of(t.getTeleportCoordonate());
                    legacyTargetName = "";
                }
            }
            List<ServerPlayer> viewers = mods.eln.gui.ElnNodeMenu.viewers(node);
            Target t = state == StateIdle ? target : trip;
            if (t.kind() != Target.KIND_NONE || !viewers.isEmpty()) loadEnergy = measureLoad();
            double distance = distanceTo(t);
            energyTarget = distance < 0 ? 0 : tripEnergy(loadEnergy, distance);
            sendList(viewers);

            if (++blinkCounter >= 9) {
                blinkCounter = 0;
                if ((powerLoad.getU() / descriptor.cable.electricalNominalVoltage - 0.5) * 3 > Math.random())
                    LightBlockEntity.addLight(lightCoordonate, 12, 11);
            }
            switch (state) {
                case StateReserved:
                    if (reservateRefreshed == false) {
                        if (doorState == false)
                            setState(StateOpen);
                        else
                            setState(StateIdle);
                    }
                    break;

                case StateIdle:
                    imMaster = false;
                    if (startFlag) {
                        trip = target;
                        energyHit = 0;
                        if (trip.kind() == Target.KIND_NONE) {
                            sendIdToAllClient(eventNoTargetFind);
                            break;
                        }
                        if (trip.isAt(getTeleportCoordonate())) {
                            sendIdToAllClient(eventSameTarget);
                            break;
                        }
                        ITeleporter other = getTarget(trip);
                        if (trip.kind() == Target.KIND_BOOTH && other == null) {
                            sendIdToAllClient(eventNoTargetFind);
                            break;
                        }
                        if (powerLoad.getU() < descriptor.cable.electricalNominalVoltage * 0.8) {
                            sendIdToAllClient(eventLowVoltage);
                            break;
                        }
                        if (other != null && !other.powered()) {
                            sendIdToAllClient(eventTargetNoPower);
                            break;
                        }
                        if (other != null && other.reservate() == false) {
                            sendIdToAllClient(eventTargetBusy);
                            break;
                        }

                        sendIdToAllClient(eventTargetFind);

					/*
                     * AABB bb = descriptor.getBB(node.coordonate,front); List list = node.coordonate.world().getEntitiesOfClass(ItemEntity.class, bb); for(Object o : list){ Entity e = (Entity)o; if(e instanceof EntityPlayerMP) ((EntityPlayerMP)e).setPositionAndUpdate(e.getX() + dx, e.getY() + dy, e.getZ() + dz); else e.setPosition(e.getX() + dx, e.getY() + dy, e.getZ() + dz); }
					 */
                        imMaster = true;
                        setState(StateStart);

                    }
                    break;

                case StateStart: {
                    int count = node.coordonate.world().getEntitiesOfClass(Entity.class, descriptor.getBB(node.coordonate, front)).size();
                    if (count == 0) {
                        timeCounter = 0;
                    } else {
                        timeCounter += time;
                        if (timeCounter > 2) {
                            setState(StateClose);
                        }
                    }
                }
                break;

                case StateClose:
                    timeCounter += time;
                    if (timeCounter > 3) {
                        if (reservateRefreshed)
                            setState(StateReserved);
                        else {
                            setState(StateCharge);
                            soundCounter = 0;
                        }
                    }
                    break;

                case StateCharge: {
                    if (soundCounter++ % 18 == 0)
                        play(new SoundCommand(descriptor.chargeSound).mulVolume(descriptor.chargeVolume, 1f));

                    if (trip.kind() == Target.KIND_BOOTH && getTarget(trip) == null) {
                        sendIdToAllClient(eventNoTargetFind);
                        setState(StateOpen);
                        break;
                    }
                    if (powerLoad.getU() < descriptor.cable.electricalNominalVoltage * 0.8) {
                        sendIdToAllClient(eventInstablePowerSupply);
                        AABB bb = descriptor.getBB(node.coordonate, front);
                        List list = node.coordonate.world().getEntitiesOfClass(Entity.class, bb);
                        for (Object o : list) {
                            Entity e = (Entity) o;
                            // thrown up to 1000 blocks each way (1.12), onto the nearest safe ground in that column; a few
                            // columns are tried, and with none safe it stays in the booth (each try may load a chunk, on
                            // this tick: two booth cells, so a handful at most)
                            double failDistance = 1000;
                            var level = e.level();
                            for (int tries = 0; tries < 4; tries++) {
                                int x = (int) Math.floor(e.getX() + (Math.random() * 2 - 1) * failDistance);
                                int z = (int) Math.floor(e.getZ() + (Math.random() * 2 - 1) * failDistance);
                                level.getChunk(x >> 4, z >> 4);
                                var p = TeleportLanding.nearestSafe(level, x, e.getBlockY(), z, TeleportLanding.lowestFeet(level),
                                    TeleportLanding.highestFeet(level));
                                if (p == null || !level.getWorldBorder().isWithinBounds(p)) continue;
                                Utils.serverTeleport(e, x + 0.5, p.getY(), z + 0.5);
                                break;
                            }
                        }
                        setState(StateOpen);
                    } else {
                        Coordonate c = getTeleportCoordonate();
                        energyHit += powerResistor.getP() * time;
                        processRatio = (float) (energyHit / energyTarget);

                        if (energyHit >= energyTarget) {
                            if (trip.kind() == Target.KIND_COORDS) {
                                landingTries = 0;
                                setState(StateLanding);
                                break;
                            }
                            Coordonate to = getTarget(trip).getTeleportCoordonate();
                            dx = to.x - c.x;
                            dy = to.y - c.y;
                            dz = to.z - c.z;
                            setState(StateTeleport);
                        }
                    }
                }
                break;

                case StateLanding: {
                    Coordonate c = getTeleportCoordonate();
                    Coordonate to = landing(trip);
                    if (to != null) {
                        dx = to.x - c.x;
                        dy = to.y - c.y;
                        dz = to.z - c.z;
                        setState(StateTeleport);
                    } else if (++landingTries >= TeleportLanding.ATTEMPTS) {
                        sendIdToAllClient(eventNoLanding);
                        setState(StateOpen);
                    }
                }
                break;

                case StateTeleport: {
                    timeCounter += time;
                    if (timeCounter > 0) {

                        AABB bb = descriptor.getBB(node.coordonate, front);
                        List list = node.coordonate.world().getEntitiesOfClass(Entity.class, bb);
                        for (Object o : list) {
                            Entity e = (Entity) o;
                            Utils.serverTeleport(e, e.getX() + dx, e.getY() + dy, e.getZ() + dz);

                        }
                        setState(StateOpen);
                    }
                }
                break;

                case StateOpen:
                    timeCounter += time;
                    if (timeCounter > 3) {
                        if (reservateRefreshed)
                            setState(StateReserved);
                        else
                            setState(StateIdle);
                    }
                    break;
                case StateReset:
                    setState(StateIdle);
                    break;

            }

            if (state != StateIdle && imMaster) {
                ITeleporter other = getTarget(trip);
                if (other != null) other.reservateRefresh(doorState, processRatio);
            }

            reservateRefreshed = false;

            startFlag = false;
        }

    }

    /** The teleporter a target names (same dimension, not this one), or null (a point, or the teleporter is gone). */
    ITeleporter getTarget(Target t) {
        if (t.kind() != Target.KIND_BOOTH) return null;
        for (ITeleporter o : teleporterList) {
            Coordonate c = o.getTeleportCoordonate();
            if (o != this && c.dimention == node.coordonate.dimention && t.isAt(c)) return o;
        }
        return null;
    }

    /** The one other teleporter in this dimension with that name (a save from before the list), or null. */
    ITeleporter byLegacyName(String str) {
        ITeleporter found = null;
        for (ITeleporter t : teleporterList) {
            if (t != this && t.getName().equals(str) && node.coordonate.dimention == t.getTeleportCoordonate().dimention) {
                if (found != null) return null;
                found = t;
            }
        }
        return found;
    }

    /** Metres from this teleporter's floor to a target, or -1 when there is nowhere to go. */
    public double distanceTo(Target t) {
        Coordonate c = getTeleportCoordonate();
        return switch (t.kind()) {
            case Target.KIND_BOOTH -> {
                ITeleporter o = getTarget(t);
                yield o == null ? -1 : c.trueDistanceTo(o.getTeleportCoordonate());
            }
            case Target.KIND_COORDS -> distance(c.x, c.y, c.z, t.x(), t.y(), t.z());
            default -> -1;
        };
    }

    /** The energy for what stands in the booth now, before the distance: 10 kJ, 40 kJ a player, 5 kJ a mob or item. */
    double measureLoad() {
        AABB bb = descriptor.getBB(node.coordonate, front);
        var w = node.coordonate.world();
        int playerCount = w.getEntitiesOfClass(Player.class, bb).size();
        int itemCount = w.getEntitiesOfClass(ItemEntity.class, bb).size();
        int petCount = w.getEntitiesOfClass(LivingEntity.class, bb).size() - playerCount;
        return 10000 + 40000 * playerCount + 5000 * petCount + 5000 * itemCount;
    }

    /** Metres between two block positions. */
    public static double distance(int x1, int y1, int z1, int x2, int y2, int z2) {
        return Math.sqrt(Math.pow(x2 - x1, 2) + Math.pow(y2 - y1, 2) + Math.pow(z2 - z1, 2));
    }

    /** A trip's energy: the load's, times 1 + sqrt(d / 250). The same for a point as for a teleporter (Baughn 2026-12-06). */
    public static double tripEnergy(double load, double distance) {
        return load * (1.0 + Math.pow(distance / 250.0, 0.5));
    }

    /** Where the booth's floor lands: the target teleporter's floor, or one try at a safe spot near the point; null if none. */
    public Coordonate landing(Target t) {
        if (t.kind() == Target.KIND_BOOTH) {
            ITeleporter o = getTarget(t);
            return o == null ? null : o.getTeleportCoordonate();
        }
        if (t.kind() != Target.KIND_COORDS || !(node.coordonate.world() instanceof net.minecraft.server.level.ServerLevel level)) return null;
        var p = TeleportLanding.attempt(level, new net.minecraft.core.BlockPos(t.x(), t.y(), t.z()), getTeleportCoordonate().y,
            distanceTo(t), level.getRandom());
        return p == null ? null : new Coordonate(p.getX(), p.getY(), p.getZ(), node.coordonate.dimention);
    }

    double loadEnergy = 0;

    /** The current destination. */
    public Target target() {
        return target;
    }

    boolean startFlag = false;

    public static final byte setNameId = 1;
    public static final byte startId = 2;
    /** 3 was the typed destination name, before the list. */
    public static final byte setChargePowerId = 4;
    public static final byte setTargetBoothId = 5;
    public static final byte setTargetCoordsId = 6;
    /** Calls off a start still waiting for someone to step in (else a stray Start held the booth for good). */
    public static final byte cancelId = 7;
    /** At most this many teleporters in the screen's list, nearest first (a packet's size). */
    public static final int LIST_MAX = 128;
    /** Coordinates a jump may ask for, before the world border (Minecraft's own limit). */
    static final int COORD_MAX = 30_000_000;

    @Override
    public byte networkUnserialize(DataInputStream stream) {

        byte id = super.networkUnserialize(stream);
        switch (id) {
            case setNameId:
                if (state != StateIdle) break;
                try {
                    name = ClientValues.readString(stream);
                } catch (IOException e) {

                    e.printStackTrace();
                }
                needPublish();
                break;
            case setTargetBoothId:
            case setTargetCoordsId: {
                if (state != StateIdle) break;
                try {
                    int x = stream.readInt(), y = stream.readInt(), z = stream.readInt();
                    target = chosen(id, x, y, z);
                    legacyTargetName = "";
                } catch (IOException e) {
                    e.printStackTrace();
                }
                needPublish();
                break;
            }
            case startId:
                startFlag = true;
                break;
            case cancelId:
                // (the target booth, no longer refreshed by this master, frees itself on its next tick)
                if (state == StateStart) setState(StateIdle);
                break;
            case setChargePowerId:
                if (state != StateIdle) break;
                try {
                    powerCharge = ClientValues.clamp(stream.readFloat(), 2000, 20000, powerCharge);   // (the screen's slider)
                } catch (IOException e) {

                    e.printStackTrace();
                }
                needPublish();
                break;
        }
        return unserializeNulldId;
    }

    /**
     * The target a screen's packet asks for, checked: a teleporter must be one in this dimension (else the old target
     * stays); a point is clamped to Minecraft's coordinate limit and the build height.
     */
    public Target chosen(byte id, int x, int y, int z) {
        if (id == setTargetBoothId) {
            Target t = Target.of(Target.KIND_BOOTH, x, y, z);
            return getTarget(t) != null ? t : target;
        }
        var w = node.coordonate.world();
        return Target.of(Target.KIND_COORDS, (int) Utils.limit(x, -COORD_MAX, COORD_MAX),
            (int) Utils.limit(y, TeleportLanding.lowestFeet(w), TeleportLanding.highestFeet(w)), (int) Utils.limit(z, -COORD_MAX, COORD_MAX));
    }

    /** The other teleporters in this dimension, nearest first, at most LIST_MAX. */
    public List<ITeleporter> listed() {
        Coordonate c = getTeleportCoordonate();
        record Far(ITeleporter t, double d) {
        }
        List<Far> far = new ArrayList<>();
        for (ITeleporter t : teleporterList) {
            Coordonate o = t.getTeleportCoordonate();
            if (t != this && o.dimention == c.dimention) far.add(new Far(t, distance(c.x, c.y, c.z, o.x, o.y, o.z)));
        }
        far.sort(java.util.Comparator.comparingDouble(Far::d));
        List<ITeleporter> out = new ArrayList<>();
        for (int k = 0; k < far.size() && k < LIST_MAX; k++) out.add(far.get(k).t());
        return out;
    }

    /** The packet id of the list (sent to players with the screen open; the events use 1..9). */
    public static final byte LIST_ID = 100;
    byte[] listBytes;
    final java.util.Set<java.util.UUID> listSentTo = new java.util.HashSet<>();
    int listAge;

    /**
     * The list to each player with the screen open: built again every second while anyone looks, and sent to who
     * hasn't had this version (opening the screen again resends it).
     */
    void sendList(List<ServerPlayer> viewers) {
        listSentTo.retainAll(viewers.stream().map(Player::getUUID).toList());
        if (viewers.isEmpty()) {
            listBytes = null;
            return;
        }
        if (listBytes == null || ++listAge >= 20) {
            listAge = 0;
            byte[] b = encodeList();
            if (listBytes == null || !java.util.Arrays.equals(b, listBytes)) listSentTo.clear();
            listBytes = b;
        }
        for (ServerPlayer p : viewers) {
            if (!listSentTo.add(p.getUUID())) continue;
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(listBytes.length + 32);
            DataOutputStream o = new DataOutputStream(bos);
            preparePacketForClient(o);
            try {
                o.writeByte(LIST_ID);
                o.write(listBytes);
            } catch (IOException e) {
                continue;
            }
            node.sendPacketToClient(bos, p);
        }
    }

    /** The list as the screen reads it: a count, then each teleporter's floor and name. */
    byte[] encodeList() {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(bos);
        try {
            List<ITeleporter> list = listed();
            o.writeShort(list.size());
            for (ITeleporter t : list) {
                Coordonate c = t.getTeleportCoordonate();
                o.writeInt(c.x);
                o.writeInt(c.y);
                o.writeInt(c.z);
                o.writeUTF(t.getName());
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bos.toByteArray();
    }

    @Override
    public void networkSerialize(DataOutputStream stream) {

        super.networkSerialize(stream);
        try {
            stream.writeUTF(name);
            stream.writeByte(target.kind());
            stream.writeInt(target.x());
            stream.writeInt(target.y());
            stream.writeInt(target.z());
            Coordonate c = getTeleportCoordonate();
            stream.writeInt(c.x);
            stream.writeInt(c.y);
            stream.writeInt(c.z);
            stream.writeFloat((float) loadEnergy);
            stream.writeFloat((float) powerCharge);
            stream.writeByte(state);
            stream.writeByte(
                (doorState ? 0x1 : 0x0)
            );
            stream.writeFloat(processRatio);
            stream.writeFloat((float) powerLoad.getU());
            stream.writeFloat((float) energyHit);
            stream.writeFloat((float) energyTarget);
            // stream.writeFloat((float) energyHit);
            // stream.writeFloat((float) energyTarget);

        } catch (IOException e) {

            e.printStackTrace();
        }

    }

    @Override
    public Coordonate getTeleportCoordonate() {

        return descriptor.getTeleportCoordonate(front, node.coordonate);
    }

    @Override
    public String getName() {

        return name;
    }

    @Override
    public Map<String, String> getWaila() {
        mods.eln.compat.jade.ProbeLines info = mods.eln.compat.jade.ProbeLines.of();
        switch (target.kind()) {
            case Target.KIND_BOOTH -> {
                var t = getTarget(target);
                info.headline(I18N.tr("Destination"), t == null ? I18N.tr("gone") : t.getName());
            }
            case Target.KIND_COORDS -> info.headline(I18N.tr("Destination"), target.x() + " " + target.y() + " " + target.z());
            default -> info.headline(I18N.tr("Destination"), I18N.tr("none"));
        }
        double d = distanceTo(target);
        if (d >= 0) info.headline(I18N.tr("Distance"), Meters.of(d, "m"));
        info.headline(I18N.tr("Required energy"), Utils.plotEnergy("", energyTarget));
        info.detail(I18N.tr("Charge power"), Utils.plotPower("", powerCharge));
        return info;
    }

    /** Its supply and nominal voltage: Jade says "No power" under 2 % of it (node/PoweredDevice). */
    @Override
    public mods.eln.sim.ElectricalLoad powerLoad() {
        return powerLoad;
    }

    @Override
    public double nominalVolts() {
        return descriptor.cable.electricalNominalVoltage;
    }
}
