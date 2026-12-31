package mods.eln.quadbike;

import mods.eln.bike.BikePhysics;
import mods.eln.item.belt.BatteryBeltItem;
import mods.eln.item.electricalinterface.IItemEnergyBattery;
import mods.eln.item.headlamp.HeadlampItem;
import mods.eln.misc.Utils;
import mods.eln.registry.ElnRegistry;
import mods.eln.sim.fluid.FuelQuality;
import mods.eln.sound.ElnSounds;
import mods.eln.trailer.Towing;
import mods.eln.trailer.Trailer;
import mods.eln.vehicle.FuelTank;
import mods.eln.vehicle.RiddenVehicle;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * The quad bike (Baughn 2026-12-30: "closer to a mobile base": not the fastest, a fair bit of storage, an EA charger off
 * its gasoline engine, 8 buckets of fuel; the floodlight, the crafting table and the second seat are modules). The
 * rider's client moves it, as the bikes; a wall stops it, and it never throws its rider or falls over. Its engine has no
 * switch: it runs while the bike moves or something draws power, and stops KEEP_RUNNING after the last need. Its items
 * and numbers: QuadBikePhysics; its modules: VehicleModule.
 */
public class QuadBike extends RiddenVehicle {
    /** The trunk: the fuel slot (POWER_SLOT), the cargo, the charger, a slot per module place. */
    public static final int CARGO = 1, CARGO_SLOTS = 27, CHARGER = CARGO + CARGO_SLOTS, CHARGER_SLOTS = 4, MODULES = CHARGER + CHARGER_SLOTS,
        MODULE_SLOTS = VehicleModule.Place.values().length, SLOTS = MODULES + MODULE_SLOTS;

    /** A little narrower than it looks (1.9), for a two-wide gap; it is made for rough terrain, not for tunnels (Baughn: "I'd make it 1.8"). */
    public static final float WIDTH = 1.8f, HEIGHT = 1.4f;
    /** The wheels' radius in blocks, for turning them with the distance rolled. */
    public static final float WHEEL_RADIUS = 8f / 16;
    /** Slower than this (b/t) counts as stopped: 0.05 b/s. */
    static final double STOPPED = 0.0025;
    /** How long the engine runs on after the last need of it (ticks). */
    public static final int KEEP_RUNNING = 100;
    /**
     * The charger starts the stopped engine for an item this far from full, and for worn gear, which may be in use, for
     * one WORN_START down; what is WORN_KEEP down keeps the engine running (a lit headlamp would never let it stop).
     */
    static final double WORTH_STARTING = 0.02, WORN_START = 0.2, WORN_KEEP = 0.02;
    /** Nearer to full than this is full (a rounding error left in a belt would keep the engine running). */
    static final double FULL = 1e-6;
    /** Server: did something in this second's charging need the engine? */
    private boolean chargeNeeded;
    /** How fast the speed the burn goes by follows the bike's (over about a second: the rider's moves arrive bunched). */
    static final double SPEED_SMOOTH = 0.05;
    /** Where the lamps sit on the bike (forward, up; blocks). */
    static final double LAMP_FORWARD = 1.2, LAMP_UP = 0.95;

    static final EntityDataAccessor<Boolean> DATA_ENGINE = SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.BOOLEAN);
    /** Can the engine run: fuel it burns, and not under water (the server decides; the rider's client drives by it). */
    static final EntityDataAccessor<Boolean> DATA_USABLE = SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.BOOLEAN);
    static final EntityDataAccessor<Boolean> DATA_LAMP = SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.BOOLEAN);
    /** The tank's fill (0..1), how long it lasts at what it burns now (s), the engine's fouling. */
    static final EntityDataAccessor<Float> DATA_FUEL = SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Float> DATA_ENDURANCE = SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Float> DATA_FOUL = SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.FLOAT);
    /** The modules the player switched off, a bit per place. */
    static final EntityDataAccessor<Byte> DATA_OFF = SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.BYTE);
    /** The modules that are working (VehicleModule.tick), a bit per place. */
    static final EntityDataAccessor<Byte> DATA_WORKING = SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.BYTE);
    /** The Vehicle Power Post it is plugged into while parked (clients draw the lead). */
    static final EntityDataAccessor<Optional<net.minecraft.core.BlockPos>> DATA_POST = SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);
    /** The module in each place (clients draw them), and what each says it is doing. */
    static final List<EntityDataAccessor<ItemStack>> DATA_MODULE = List.of(
        SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.ITEM_STACK), SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.ITEM_STACK),
        SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.ITEM_STACK), SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.ITEM_STACK));
    static final List<EntityDataAccessor<Optional<Component>>> DATA_STATUS = List.of(
        SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.OPTIONAL_COMPONENT), SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.OPTIONAL_COMPONENT),
        SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.OPTIONAL_COMPONENT), SynchedEntityData.defineId(QuadBike.class, EntityDataSerializers.OPTIONAL_COMPONENT));

    final FuelTank tank = new FuelTank(() -> QuadBikePhysics.TANK_MB);
    final BikePhysics physics = new BikePhysics();
    /** Server: each installed module's own state (VehicleModule). */
    final CompoundTag[] moduleData = new CompoundTag[MODULE_SLOTS];
    /** Server: ticks since it last moved; a bike just placed or loaded is parked. */
    static final int PARKED_AFTER = 10;
    int still = PARKED_AFTER;
    /** Server: ticks the engine still runs. */
    int running;
    /** Server: the position last tick (NaN: none yet), and the speed it goes at, averaged (b/t). */
    double lastX = Double.NaN, lastZ, serverSpeed;
    /** Server: what it burns (buckets of gasoline a second), averaged, for how long the fuel lasts. */
    double burnRate;
    /** Server: the post it is plugged into (DATA_POST). */
    private @org.jspecify.annotations.Nullable PowerPostElement post;
    /** Client: wheel turn (radians) and steering (degrees), now and last tick. */
    public float wheel, wheelO, steer, steerO;

    /** Client, every tick: the engine's sound (ElnClient sets it). */
    public static java.util.function.Consumer<QuadBike> clientSound = q -> {
    };

    public QuadBike(EntityType<? extends QuadBike> type, Level level) {
        super(type, level, SLOTS);
        for (int i = 0; i < MODULE_SLOTS; i++) moduleData[i] = new CompoundTag();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(DATA_ENGINE, false);
        data.define(DATA_USABLE, false);
        data.define(DATA_LAMP, false);
        data.define(DATA_FUEL, 0f);
        data.define(DATA_ENDURANCE, 0f);
        data.define(DATA_FOUL, 0f);
        data.define(DATA_OFF, (byte) 0);
        data.define(DATA_WORKING, (byte) 0);
        data.define(DATA_POST, Optional.empty());
        for (var d : DATA_MODULE) data.define(d, ItemStack.EMPTY);
        for (var d : DATA_STATUS) data.define(d, Optional.empty());
    }

    public boolean engineRunning() {
        return entityData.get(DATA_ENGINE);
    }

    /** Whether its engine can run: it has fuel that doesn't choke it, and isn't under water. */
    public boolean hasUsableFuel() {
        return entityData.get(DATA_USABLE);
    }

    /** The tank's fill (0..1), the engine's fouling, and how long the fuel lasts at what it burns now (s), as the server last sent them. */
    public float fuelFill() {
        return entityData.get(DATA_FUEL);
    }

    public float fouling() {
        return entityData.get(DATA_FOUL);
    }

    public float secondsLeft() {
        return entityData.get(DATA_ENDURANCE);
    }

    @Override
    protected Item getDropItem() {
        return ElnRegistry.QUAD_BIKE.get();
    }

    @Override
    public float maxUpStep() {
        return QuadBikePhysics.STEP_HEIGHT;
    }

    @Override
    protected double getDefaultGravity() {
        return BikePhysics.GRAVITY;
    }

    // ---------------------------------------------------------------- fuel

    @Override
    public boolean accepts(ItemStack s) {
        return FuelTank.accepts(s) || s.has(ElnRegistry.TANK_CONTENTS.get());
    }

    @Override
    public float gauge() {
        return tank.fill();
    }

    public double fuelMb() {
        return tank.mb();
    }

    /** Set the fouling (GameTests). */
    public void setFoul(double f) {
        tank.foul = f;
        syncFuel();
    }

    /** Take mb out of the tank (GameTests). */
    public void drain(double mb) {
        tank.drain(mb);
        syncFuel();
    }

    /** Pour a bucket or a carried tank in: what the container is afterwards, or null if nothing went in. */
    @Nullable ItemStack pour(ItemStack s) {
        ItemStack left;
        if (tank.pour(s)) left = new ItemStack(Items.BUCKET);
        else if (s.has(ElnRegistry.TANK_CONTENTS.get())) {
            left = s.copy();
            if (tank.pourTank(left) <= 0) return null;
        } else return null;
        syncFuel();
        playSound(SoundEvents.BUCKET_EMPTY, 0.8f, 1.2f);
        return left;
    }

    /** Pour what's in the fuel slot in, if there's room; what's left of it stays there. True if anything went in. */
    private boolean pourFromSlot() {
        ItemStack s = trunk.getItem(POWER_SLOT);
        if (!accepts(s) || !(pour(s) instanceof ItemStack left)) return false;
        trunk.setItem(POWER_SLOT, left);
        return true;
    }

    /** Pour the fuel away (the screen's button: a spoiled mix would otherwise have to be burnt). */
    public void flush() {
        tank.flush();
        syncFuel();
        playSound(SoundEvents.BUCKET_EMPTY, 0.8f, 0.7f);
    }

    /** Send the fuel, and whether the engine can run on it. */
    void syncFuel() {
        entityData.set(DATA_FUEL, tank.fill());
        entityData.set(DATA_FOUL, (float) tank.foul);
        entityData.set(DATA_USABLE, canRun());
        entityData.set(DATA_ENDURANCE, (float) (burnRate > 0 ? buckets() / burnRate : 0));
    }

    /** What the tank is worth in this engine, in buckets of gasoline burnt clean. */
    double buckets() {
        double bucket = FuelTank.BUCKET_MB * FuelTank.joulesPerMb(FuelTank.GASOLINE);
        return bucket > 0 ? tank.joules() / bucket * quality() : 0;
    }

    /** How well the engine burns what it has: the fuel's rating and the fouling (never nothing: a bad engine is a thirsty one). */
    double quality() {
        return Math.max(0.1, tank.rating().power() * (1 - tank.foul));
    }

    boolean canRun() {
        return tank.joules() > 0 && !tank.rating().choked(FuelQuality.PISTON_CHOKE) && !drowned();
    }

    /** Deeper in water than it fords. */
    public boolean drowned() {
        return getFluidHeight(net.minecraft.tags.FluidTags.WATER) > QuadBikePhysics.FORD;
    }

    /** Why the engine won't run, or null if it will (either side; as the server last sent it). */
    public @Nullable Component cantRun() {
        if (hasUsableFuel()) return null;
        return Component.translatable("message.eln.quad_bike." + (fuelFill() <= 0 ? "no_fuel" : drowned() ? "drowned" : "choked"));
    }

    // ---------------------------------------------------------------- modules

    /** The module installed at a place (either side), or an empty stack. */
    public ItemStack module(VehicleModule.Place place) {
        return entityData.get(DATA_MODULE.get(place.ordinal()));
    }

    public boolean has(VehicleModule.Place place) {
        return !module(place).isEmpty();
    }

    /** Is the module at this place switched on (a new one is as its VehicleModule.startsOn says)? */
    public boolean switchedOn(VehicleModule.Place place) {
        return (entityData.get(DATA_OFF) & 1 << place.ordinal()) == 0;
    }

    public void setSwitch(VehicleModule.Place place, boolean on) {
        setBit(DATA_OFF, place, !on);
        sendStatus(place);   // (at once: it may be what stops the bike, with its ticks)
    }

    /** Server: tell clients what the module at this place says it is doing. */
    private void sendStatus(VehicleModule.Place place) {
        if (level().isClientSide()) return;
        int i = place.ordinal();
        ItemStack s = trunk.getItem(MODULES + i);
        entityData.set(DATA_STATUS.get(i), Optional.ofNullable(VehicleModule.of(s) instanceof VehicleModule m ? m.status(this, s, moduleData[i]) : null));
    }

    /**
     * Another mod has stopped time for the bike and cancels its ticks (Stasis Delvers): to be called each tick instead
     * (server). The engine and the modules are off, and once a second clients hear why it won't run and what the modules say.
     */
    public void standStill() {
        boolean ran = running > 0 || engineRunning() || entityData.get(DATA_WORKING) != 0;
        running = 0;
        entityData.set(DATA_ENGINE, false);
        entityData.set(DATA_WORKING, (byte) 0);
        if (post != null) plug(null);   // (the headlights stay as they are switched)
        if (!ran && (level().getGameTime() + getId()) % 20 != 0) return;
        syncFuel();
        for (var place : VehicleModule.Place.values()) sendStatus(place);
    }

    /** Was the module at this place working in the last tick (either side; its renderer asks)? */
    public boolean working(VehicleModule.Place place) {
        return (entityData.get(DATA_WORKING) & 1 << place.ordinal()) != 0;
    }

    private void setWorking(VehicleModule.Place place, boolean on) {
        setBit(DATA_WORKING, place, on);
    }

    private void setBit(EntityDataAccessor<Byte> bits, VehicleModule.Place place, boolean set) {
        int bit = 1 << place.ordinal(), was = entityData.get(bits);
        entityData.set(bits, (byte) (set ? was | bit : was & ~bit));
    }

    /** What the module at this place says it is doing, as the server last sent it. */
    public Optional<Component> status(VehicleModule.Place place) {
        return entityData.get(DATA_STATUS.get(place.ordinal()));
    }

    /** Whether a slot of the trunk takes this (the screen's slots and shift-click ask; the cargo takes anything). */
    public static boolean fits(int slot, ItemStack s) {
        if (slot >= MODULES) return VehicleModule.of(s) instanceof VehicleModule m && m.place().ordinal() == slot - MODULES;
        if (slot >= CHARGER) return BatteryBeltItem.battery(s) != null;
        return true;
    }

    /** The trunk changed (server): fuel in the fuel slot pours in at once (a bike stopped in time has no ticks), and modules come and go. */
    @Override
    protected void trunkChanged() {
        if (level().isClientSide()) return;
        if (pourFromSlot()) return;   // (the slot's change brought us back here for the rest)
        for (var place : VehicleModule.Place.values()) {
            int i = place.ordinal();
            ItemStack now = trunk.getItem(MODULES + i), was = module(place);
            if (ItemStack.isSameItemSameComponents(now, was)) continue;
            CompoundTag held = moduleData[i];
            moduleData[i] = new CompoundTag();
            setSwitch(place, !(VehicleModule.of(now) instanceof VehicleModule m) || m.startsOn());
            entityData.set(DATA_MODULE.get(i), now.copy());
            entityData.set(DATA_STATUS.get(i), Optional.empty());
            setWorking(place, false);
            letGo(was, held);   // (last: it may bring us back here)
        }
        // (one pass: another mod may refuse a dismount)
        List<Entity> riders = List.copyOf(getPassengers());
        for (int i = seats(); i < riders.size(); i++) riders.get(i).stopRiding();
    }

    /** A module lets go of what it holds in the world. */
    private void letGo(ItemStack s, CompoundTag held) {
        if (VehicleModule.of(s) instanceof VehicleModule m) m.removed(this, s, held);
    }

    /** Gone from its level, however (broken up, unloaded, through a portal). */
    @Override
    public void onRemoval(Entity.RemovalReason reason) {
        if (!level().isClientSide()) for (var place : VehicleModule.Place.values()) {
            int i = place.ordinal();
            ItemStack was = module(place);
            CompoundTag held = moduleData[i];
            entityData.set(DATA_MODULE.get(i), ItemStack.EMPTY);   // (saved or copied by now; and only once: letGo may touch the trunk)
            moduleData[i] = new CompoundTag();
            letGo(was, held);
        }
        // (a trailer whose bike is only unloaded waits for it)
        if (reason != Entity.RemovalReason.UNLOADED_TO_CHUNK && reason != Entity.RemovalReason.UNLOADED_WITH_PLAYER && trailer != null && trailer.hitchedTo(this)) trailer.letGo();   // (trailer() no longer finds a removed bike)
        super.onRemoval(reason);
    }

    // ---------------------------------------------------------------- its trailer

    /** The trailer hitched to it, which says so each tick (either side). */
    private @Nullable Trailer trailer;

    public @Nullable Trailer trailer() {
        if (trailer != null && (trailer.isRemoved() || trailer.bike() != this)) trailer = null;
        return trailer;
    }

    /** This trailer is hitched to it: false if another is. */
    public boolean towing(Trailer t) {
        Trailer had = trailer();
        if (had != null && had != t) return false;
        trailer = t;
        return true;
    }

    // ---------------------------------------------------------------- ticking

    @Override
    public void tick() {
        super.tick();
        if (isLocalInstanceAuthoritative()) drive();
        else {
            setDeltaMovement(Vec3.ZERO);
            physics.reset();   // (not when anyone gets off: a client seats everyone anew for that)
        }
        if (level().isClientSide()) clientTick();
        else serverTick();
    }

    /** On the side that moves it: the rider's input into speed and steering (client); else it stands. */
    void drive() {
        double vy = getDeltaMovement().y, forward = 0;
        Trailer t = trailer();
        float had = getYRot();
        Towing.Rig rig = t == null ? null : new Towing.Rig(getX(), getZ(), had, t.heading()), to = rig;
        if (level().isClientSide() && getControllingPassenger() instanceof Player p) {
            // (over its head in water the engine is off, and the rider walks it out)
            boolean walked = drowned();
            float in = !walked && !hasUsableFuel() ? 0 : p.zza > 0.01f ? 1 : p.zza < -0.01f ? -1 : 0;
            forward = BikePhysics.speedFor(physics.input(in), in, walked ? QuadBikePhysics.REVERSE : t != null ? Math.min(QuadBikePhysics.VMAX, Towing.VMAX) : QuadBikePhysics.VMAX, QuadBikePhysics.REVERSE);
            if (!walked && isInWater()) forward *= QuadBikePhysics.WADING;
            // (four wheels turn only as they roll)
            if (Math.abs(forward) > STOPPED) {
                if (rig == null) setYRot(BikePhysics.turn(getYRot(), p.getYRot(), forward));
                else {
                    to = Towing.drive(rig, forward, p.getYRot());
                    setYRot((float) to.yaw());
                }
            }
        } else {
            physics.reset();
        }
        float yr = getYRot() * Mth.DEG_TO_RAD;
        setDeltaMovement(to == rig ? new Vec3(-Mth.sin(yr) * forward, vy, Mth.cos(yr) * forward) : new Vec3(to.x() - getX(), vy, to.z() - getZ()));
        double far = getDeltaMovement().horizontalDistance();
        double x0 = getX(), z0 = getZ();
        move(MoverType.SELF, getDeltaMovement());
        double along = -Mth.sin(yr) * (getX() - x0) + Mth.cos(yr) * (getZ() - z0);
        if (horizontalCollision && onGround() && Math.abs(along) < Math.abs(forward) / 2) physics.reset();   // (a wall stops it)
        if (t != null && level().isClientSide() && getControllingPassenger() != null) {
            // where it got to is where the trailer follows; backing into something, neither turns
            boolean all = Math.hypot(getX() - x0, getZ() - z0) > far - 1e-4;
            if (!all && forward < 0) setYRot(had);
            t.headed((float) (all ? to : forward < 0 ? rig : rig.dragged(getX(), getZ(), getYRot())).trailer());
        }
        setDeltaMovement(0, (getDeltaMovement().y - BikePhysics.GRAVITY) * BikePhysics.AIR_DRAG, 0);
    }

    void clientTick() {
        wheelO = wheel;
        steerO = steer;
        float yr = getYRot() * Mth.DEG_TO_RAD;
        double rolled = -Mth.sin(yr) * (getX() - xo) + Mth.cos(yr) * (getZ() - zo);
        wheel += (float) (rolled / WHEEL_RADIUS);
        // the handlebars and front wheels as the turn it makes needs them; standing, toward where the rider looks
        float want = Math.abs(rolled) > 0.01 ? QuadBikePhysics.steering(Mth.wrapDegrees(getYRot() - yRotO), rolled, QuadBikeShape.AXLE_Z / 8)
            : getControllingPassenger() instanceof Player p ? Mth.wrapDegrees(p.getYRot() - getYRot()) : 0;
        want = Mth.clamp(want, -QuadBikeShape.STEER, QuadBikeShape.STEER);
        steer += (want - steer) * 0.3f;
        clientSound.accept(this);
    }

    /** The server side of a tick: the engine, its loads, its fuel (public for GameTests). */
    public void serverTick() {
        if (Double.isNaN(lastX)) {
            lastX = getX();
            lastZ = getZ();
        }
        // (each tick's move capped at a few ticks' worth, so bunched moves average out and a teleport burns nothing)
        double v = Math.min(3 * QuadBikePhysics.VMAX, Math.hypot(getX() - lastX, getZ() - lastZ));
        serverSpeed += SPEED_SMOOTH * (v - serverSpeed);
        still = v > STOPPED ? 0 : Math.min(PARKED_AFTER, still + 1);
        lastX = getX();
        lastZ = getZ();
        boolean usable = canRun();
        boolean moving = usable && !parked() && getControllingPassenger() != null;   // (not by the averaged speed, which takes seconds to die away)
        // what the tank could give as electricity (J), less than a second's worth of driving set aside
        double left = usable ? Math.max(0, buckets() - QuadBikePhysics.bucketsPerSecond(serverSpeed)) * QuadBikePhysics.ELECTRIC_J_PER_BUCKET : 0;
        double joules = runModules(left);
        if (lampOn()) {
            if (joules + QuadBikePhysics.LAMP_WATTS * DT <= left) {
                joules += QuadBikePhysics.LAMP_WATTS * DT;
                lightTheWay(LAMP_FORWARD, LAMP_UP);
            } else entityData.set(DATA_LAMP, false);
        }
        joules += feedPost(left - joules);
        boolean need = joules > 0;
        // (once a second: each charge changes the item, and clients are sent every change)
        if (tickCount % 20 == 0) {
            pourFromSlot();   // (what had no room when it was put there)
            chargeNeeded = false;
            boolean drawing = joules > 0;
            joules += chargeWorn(left - joules);
            joules += chargeSlots(left - joules);
            need = drawing || chargeNeeded;
        }
        if (moving || need) {
            if (running == 0) playSound(ElnSounds.event("eln:quad_bike_start"), 0.5f, 0.8f);
            running = KEEP_RUNNING;
        } else if (running > 0) running--;
        if (!usable) running = 0;
        double burnt = 0;
        if (running > 0 || joules > 0) {   // (also what the last tick gave)
            burnt = QuadBikePhysics.bucketsPerSecond(serverSpeed) * DT + QuadBikePhysics.bucketsFor(joules);
            double bucket = FuelTank.BUCKET_MB * FuelTank.joulesPerMb(FuelTank.GASOLINE);
            double load = Math.min(1, burnt / DT * QuadBikePhysics.MINUTES_PER_BUCKET * 60), coking = tank.rating().coking();
            tank.burn(burnt * bucket / quality());
            tank.foul = FuelQuality.foulEngine(tank.foul, coking, load, DT);
        }
        // how long the fuel lasts: at what it burns, averaged over some seconds (the charger draws once a second); stopped, at full speed
        double full = QuadBikePhysics.bucketsPerSecond(QuadBikePhysics.VMAX);
        burnRate = running == 0 ? full : burnRate + 0.01 * (burnt / DT - burnRate);
        if ((running > 0) != engineRunning()) entityData.set(DATA_ENGINE, running > 0);
        if (tickCount % 20 == 0 || canRun() != hasUsableFuel()) syncFuel();
    }

    static final double DT = 1 / 20.0;

    /** Its trailer's socket gets what it takes of this much electricity (J), or, parked, the Vehicle Power Post it plugs into; what that was. */
    private double feedPost(double left) {
        PowerPostElement socket = trailer() instanceof Trailer t ? t.socket() : null;
        if (socket != null) {
            if (post != null) plug(null);
            return socket.give(this, Math.min(left, PowerPostDescriptor.RATED_WATTS * DT));
        }
        PowerPostElement at = !parked() ? null : post != null && post.holds(this) ? post : tickCount % 20 == 0 ? PowerPostElement.near(this) : null;
        if (at != post) plug(at);
        return at == null ? 0 : at.give(this, Math.min(left, PowerPostDescriptor.RATED_WATTS * DT));
    }

    private void plug(@org.jspecify.annotations.Nullable PowerPostElement at) {
        post = at;
        entityData.set(DATA_POST, Optional.ofNullable(at).map(PowerPostElement::pos));
        playSound(at != null ? SoundEvents.LEAD_TIED : SoundEvents.LEAD_UNTIED, 0.6f, 0.9f);
    }

    /** The Vehicle Power Post it is plugged into, if any (either side). */
    public Optional<net.minecraft.core.BlockPos> pluggedInto() {
        return entityData.get(DATA_POST);
    }

    /** The modules' tick, given at most this much electricity (J); what they drew. */
    private double runModules(double left) {
        double drawn = 0;
        for (var place : VehicleModule.Place.values()) {
            int i = place.ordinal();
            ItemStack s = trunk.getItem(MODULES + i);
            if (!(VehicleModule.of(s) instanceof VehicleModule m)) continue;
            double j = Math.max(0, m.watts(this, s, moduleData[i])) * DT;
            boolean powered = j <= 0 || drawn + j <= left;
            if (powered) drawn += j;
            boolean was = working(place);
            setWorking(place, m.tick(this, s, moduleData[i], powered));
            if (tickCount % 20 == 0 || working(place) != was) sendStatus(place);
        }
        return drawn;
    }

    // ---------------------------------------------------------------- the charger

    /** The riders' worn EA gear (armour, the headlamp, the battery belt), for a second of WORN_WATTS each: what it took (J). */
    private double chargeWorn(double left) {
        double took = 0;
        for (Entity e : getPassengers()) {
            if (!(e instanceof Player p)) continue;
            java.util.Set<ItemStack> worn = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (EquipmentSlot slot : EquipmentSlot.values()) if (slot.isArmor()) worn.add(p.getItemBySlot(slot));
            worn.add(HeadlampItem.worn(p));
            worn.add(BatteryBeltItem.worn(p));
            double budget = Math.min(QuadBikePhysics.WORN_WATTS, left - took);
            for (ItemStack s : worn) {
                double j = charge(s, budget, WORN_START, WORN_KEEP);
                budget -= j;
                took += j;
            }
        }
        return took;
    }

    /** The charger's slots, for a second of CHARGER_WATTS: what they took (J). */
    private double chargeSlots(double left) {
        double took = 0, budget = Math.min(QuadBikePhysics.CHARGER_WATTS, left);
        for (int k = CHARGER; k < CHARGER + CHARGER_SLOTS; k++) took += charge(trunk.getItem(k), budget - took, WORTH_STARTING, 0);
        return took;
    }

    /**
     * Charge an item for a second with at most this much (J): what it took. A stopped engine starts for one at least
     * start of its capacity from full; one more than keep from full needs the engine, a nearer one is only topped up.
     */
    private double charge(ItemStack s, double joules, double start, double keep) {
        IItemEnergyBattery b = s.isEmpty() || joules <= 0 ? null : BatteryBeltItem.battery(s);
        if (b == null) return 0;
        double room = b.getEnergyMax(s) - b.getEnergy(s);
        if (room <= FULL * b.getEnergyMax(s) || !engineRunning() && room < start * b.getEnergyMax(s)) return 0;
        double took = Math.max(0, b.charge(s, joules, 1, 1));
        if (took > 0 && room > keep * b.getEnergyMax(s)) chargeNeeded = true;
        return took;
    }

    // ---------------------------------------------------------------- the headlights

    @Override
    public boolean hasLamp() {
        return true;
    }

    @Override
    public boolean lampOn() {
        return entityData.get(DATA_LAMP);
    }

    @Override
    public void toggleLamp() {
        boolean on = !lampOn() && hasUsableFuel();
        entityData.set(DATA_LAMP, on);
        playSound(ElnSounds.event("eln:bike_lamp"), 0.4f, on ? 1.4f : 1.1f);
    }

    // ---------------------------------------------------------------- using it

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
        InteractionResult sup = super.interact(player, hand, location);
        if (sup != InteractionResult.PASS) return sup;
        InteractionResult dyed = dye(player, hand);
        if (dyed != InteractionResult.PASS) return dyed;
        ItemStack held = player.getItemInHand(hand);
        if (accepts(held)) {
            if (!level().isClientSide()) {
                ItemStack left = pour(held);
                if (left != null) {
                    if (!player.getAbilities().instabuild) player.setItemInHand(hand, left);
                } else player.sendOverlayMessage(Component.translatable(tank.fill() > 1 - 1e-6 ? "message.eln.quad_bike.full"
                    : held.has(ElnRegistry.TANK_CONTENTS.get()) ? "message.eln.quad_bike.only_fuel" : "message.eln.quad_bike.no_room"));
            }
            return InteractionResult.SUCCESS;
        }
        if (held.is(Items.BUCKET) && fuelFill() > 0) {
            if (!level().isClientSide()) {
                ItemStack full = tank.scoop();
                if (full.isEmpty()) player.sendOverlayMessage(Component.translatable(tank.mb() < FuelTank.BUCKET_MB ? "message.eln.quad_bike.no_bucketful" : "message.eln.quad_bike.mixed"));
                else {
                    syncFuel();
                    playSound(SoundEvents.BUCKET_FILL, 0.8f, 1.2f);
                    player.setItemInHand(hand, ItemUtils.createFilledResult(held, player, full));
                }
            }
            return InteractionResult.SUCCESS;
        }
        // (as the quadcopter's and the Fuel Generator's: wool cleans the stopped engine)
        if (!engineRunning() && fouling() > 0.01 && held.is(net.minecraft.tags.ItemTags.WOOL)) {
            if (!level().isClientSide() && FuelQuality.cleanWithWool(player, held, tank.foul)) {
                tank.foul = 0;
                syncFuel();
            }
            return InteractionResult.SUCCESS;
        }
        if (player.isSecondaryUseActive()) {
            openCustomInventoryScreen(player);
            return InteractionResult.SUCCESS;
        }
        if (!canAddPassenger(player)) return InteractionResult.PASS;
        if (!level().isClientSide()) {
            if (!player.startRiding(this)) return InteractionResult.PASS;
            Component why = cantRun();
            if (why != null && getControllingPassenger() == player) player.sendOverlayMessage(why);
        }
        return InteractionResult.SUCCESS;
    }

    /** Standing still, for PARKED_AFTER ticks (server; the rider's moves arrive bunched, with still ticks between them). */
    public boolean parked() {
        return still >= PARKED_AFTER;
    }

    /** The driver's seat, and the second seat's if it's installed. */
    public int seats() {
        return has(VehicleModule.Place.SEAT) ? 2 : 1;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPassengers().size() < seats();
    }

    /** Fording deep water its rider holds their breath rather than being put off (the bike could never leave a lake). */
    @Override
    public boolean canBeRiddenUnderFluidType(net.neoforged.neoforge.fluids.FluidType type, Entity rider) {
        return true;
    }

    /** Where a rider is attached (blocks: up, forward), with the player's 0.6 vehicle attachment: hips just over the saddle, and the seat behind it (QuadBikeShape). */
    public static final double SEAT_Y = 0.9, SEAT_Z = -0.15, REAR_SEAT_Y = 1.24, REAR_SEAT_Z = -0.58;
    /** Where the passenger is with a ceiling two blocks up: their eyes under it (the driver's always are), or they would suffocate. */
    public static final double REAR_SEAT_DUCKED_Y = 0.93;

    /** Is there anything in the room the passenger's head needs over two blocks up? */
    private boolean lowCeiling() {
        Vec3 seat = position().add(new Vec3(0, 0, REAR_SEAT_Z).yRot(-getYRot() * Mth.DEG_TO_RAD));
        return !level().noBlockCollision(this, new net.minecraft.world.phys.AABB(seat.x - 0.3, seat.y + 1.95, seat.z - 0.3, seat.x + 0.3, seat.y + 2.4, seat.z + 0.3));
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
        boolean rear = getPassengers().indexOf(passenger) > 0;
        return new Vec3(0, rear ? lowCeiling() ? REAR_SEAT_DUCKED_Y : REAR_SEAT_Y : SEAT_Y, rear ? REAR_SEAT_Z : SEAT_Z).yRot(-getYRot() * Mth.DEG_TO_RAD);
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        return dismountBeside(passenger);
    }

    // ---------------------------------------------------------------- the screen

    /** Menu buttons (VehicleTrunkMenu.FIRST_ACTION on): pour the fuel away, the lamp, and from ACTION_SWITCH a place's module on or off. */
    public static final int ACTION_FLUSH = 10, ACTION_LAMP = 11, ACTION_SWITCH = 12;

    @Override
    protected boolean menuAction(Player player, int id) {
        if (id == ACTION_FLUSH) flush();
        else if (id == ACTION_LAMP) toggleLamp();
        else {
            int i = id - ACTION_SWITCH;
            if (i < 0 || i >= MODULE_SLOTS) return false;
            var place = VehicleModule.Place.values()[i];
            if (!(VehicleModule.of(module(place)) instanceof VehicleModule m) || !m.switchable()) return false;
            setSwitch(place, !switchedOn(place));
        }
        return true;
    }

    /** A button of its screen (QuadBikeMenu, server). */
    boolean action(Player player, int id) {
        return menuAction(player, id);
    }

    @Override
    public void openCustomInventoryScreen(Player player) {
        if (player instanceof ServerPlayer sp && isAlive())
            sp.openMenu(new net.minecraft.world.SimpleMenuProvider((id, inv, pl) -> new QuadBikeMenu(id, inv, this), trunkTitle()), buf -> buf.writeVarInt(getId()));
    }

    @Override
    protected Component trunkTitle() {
        return Component.translatable("container.eln.quad_bike");
    }

    @Override
    protected int paintGroupAt(Player player) {
        return QuadBikeShape.pick(player.getEyePosition().subtract(position()), player.getViewVector(1), getYRot(), this::has);
    }

    // ---------------------------------------------------------------- picking it up

    /** Does it carry anything that would spill (the modules and the fuel go with its item)? */
    boolean loaded() {
        for (int k = 0; k < MODULES; k++) if (!trunk.getItem(k).isEmpty()) return true;
        return false;
    }

    /** With cargo aboard only a sneaking player's hit breaks it: a stray one would spill everything they own. */
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        if (loaded() && !(source.getDirectEntity() instanceof Player p && p.isShiftKeyDown())) {
            if (source.getDirectEntity() instanceof Player p) p.sendOverlayMessage(Component.translatable("message.eln.quad_bike.sneak_to_break"));
            return false;
        }
        return super.hurtServer(level, source, damage);
    }

    /** Its fuel, fouling and modules (with their switches) go with the item, as its paint does; the rest spills. */
    @Override
    public ItemStack asItem() {
        ItemStack s = super.asItem();
        NonNullList<ItemStack> m = NonNullList.withSize(MODULE_SLOTS, ItemStack.EMPTY);
        for (var place : VehicleModule.Place.values()) m.set(place.ordinal(), trunk.getItem(MODULES + place.ordinal()).copyWithCount(1));
        QuadBikeLoad load = new QuadBikeLoad(tank.contents(), tank.foul, ItemContainerContents.fromItems(m), entityData.get(DATA_OFF));
        if (!load.equals(QuadBikeLoad.NONE)) s.set(ElnRegistry.QUAD_BIKE_LOAD.get(), load);
        return s;
    }

    @Override
    protected void packed() {
        for (int k = MODULES; k < SLOTS; k++) trunk.setItem(k, ItemStack.EMPTY);
    }

    @Override
    public void readItem(ItemStack s) {
        super.readItem(s);
        QuadBikeLoad load = s.get(ElnRegistry.QUAD_BIKE_LOAD.get());
        if (load == null) return;
        tank.set(load.fuel(), load.foul());
        NonNullList<ItemStack> m = NonNullList.withSize(MODULE_SLOTS, ItemStack.EMPTY);
        load.modules().copyInto(m);
        for (int i = 0; i < MODULE_SLOTS; i++) trunk.setItem(MODULES + i, m.get(i).copyWithCount(1));
        entityData.set(DATA_OFF, (byte) load.off());   // (after the modules: putting one in sets its switch)
        syncFuel();
    }

    // ---------------------------------------------------------------- saving

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        tank.save(out);
        out.putBoolean("lamp", lampOn());
        out.putInt("modulesOff", entityData.get(DATA_OFF));
        for (int i = 0; i < MODULE_SLOTS; i++)
            if (!moduleData[i].isEmpty()) out.store("module" + i, CompoundTag.CODEC, moduleData[i]);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        tank.load(in);
        entityData.set(DATA_LAMP, in.getBooleanOr("lamp", false));
        entityData.set(DATA_OFF, (byte) in.getIntOr("modulesOff", 0));
        for (int i = 0; i < MODULE_SLOTS; i++) {
            moduleData[i] = in.read("module" + i, CompoundTag.CODEC).orElseGet(CompoundTag::new);
            entityData.set(DATA_MODULE.get(i), trunk.getItem(MODULES + i).copy());
        }
        syncFuel();
    }
}
