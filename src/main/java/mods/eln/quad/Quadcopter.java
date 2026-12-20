package mods.eln.quad;

import mods.eln.misc.Utils;

import mods.eln.fluid.FluidSpecies;
import mods.eln.quad.QuadPhysics.Mode;
import mods.eln.sim.fluid.FuelQuality;
import mods.eln.sim.fluid.Species;
import mods.eln.sim.fluid.SpeciesRegistry;
import mods.eln.sound.ElnSounds;
import mods.eln.vehicle.RiddenVehicle;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * The quadcopter (Baughn 2026-12-20, "not a motorcycle" series): a gasoline quadcopter you ride on a children's swing
 * hanging under it. With the engine off it sits on its skids and the swing lies collapsed under it; the flight panel
 * (right-click) starts it, the frame rises to the top of a 3-block box as the rotors spin up and the swing hangs
 * taut, and then you sit on the swing. The entity's box holds the copter, the swing and its rider, with its bottom at
 * the rider's feet: it lands when the feet reach the ground, and won't fly through a gap the rider wouldn't fit.
 * Flown like a DJI drone (QuadPhysics); the rider's client moves it, the boat's way. Fuel: up to 1.5 buckets of a
 * light fuel, rated and fouling as the Fuel Generator's engine (FuelQuality). Dry, it stops and you fall (Baughn:
 * "that's their own fault"); hopped off in the air, it lands itself and stops.
 */
public class Quadcopter extends RiddenVehicle {
    public enum State {
        /** Engine off, on its skids, swing collapsed. */
        OFF,
        /** Spinning up: the frame rises to the top of the box (SPIN_UP ticks). */
        STARTING,
        /** Running, nobody on the swing: it holds where it is. */
        WAITING,
        /** Running, ridden. */
        FLYING,
        /** Running, its rider hopped off in the air: it sinks and stops on the ground. */
        LANDING,
        /** Engine stopped in the air (dry, choked, crashed): it falls and stops on the ground. */
        FALLING;

        public boolean running() {
            return this == STARTING || this == WAITING || this == FLYING || this == LANDING;
        }

        /** Whether the box is the tall one (the frame up, the swing hanging). */
        public boolean tall() {
            return this != OFF;
        }
    }

    static final EntityDataAccessor<Byte> DATA_STATE = SynchedEntityData.defineId(Quadcopter.class, EntityDataSerializers.BYTE);
    static final EntityDataAccessor<Byte> DATA_MODE = SynchedEntityData.defineId(Quadcopter.class, EntityDataSerializers.BYTE);
    /** The tank's fill (0..1), its fouling (0..FOUL_MAX), and the engine's power (0..1, sputter included). */
    static final EntityDataAccessor<Float> DATA_FUEL = SynchedEntityData.defineId(Quadcopter.class, EntityDataSerializers.FLOAT);
    /** How long the fuel lasts hovering (s): the server's sum over the tank's species (the client has no species data). */
    static final EntityDataAccessor<Float> DATA_ENDURANCE = SynchedEntityData.defineId(Quadcopter.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Float> DATA_FOUL = SynchedEntityData.defineId(Quadcopter.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Float> DATA_POWER = SynchedEntityData.defineId(Quadcopter.class, EntityDataSerializers.FLOAT);

    /** The species the hover draw is set by. */
    static final String GASOLINE = "eln:gasoline";
    /** The tank, mB (Baughn: it holds 1.5 buckets). */
    public static final double TANK_MB = 1500;
    /** Minutes of Normal hover on a bucket of gasoline (Baughn: 45 is plenty); sets the hover draw. */
    public static volatile double MINUTES_PER_BUCKET = 45;
    /** The box: flat on its skids, and tall with the swing hanging (blocks). */
    public static final float WIDTH = 2.4f, LOW = 1.0f, TALL = 3.0f;
    /** Spin-up, ticks. */
    public static final int SPIN_UP = 60;
    /** Riderless landing: sinks at this (b/s). */
    public static final double LAND_SPEED = 2;
    /** Losing more than this along the heading in one hit throws the rider (b/s). */
    public static final double CRASH_SPEED = 6;
    /** Sputter: once fouled past this, the engine misses now and then (Baughn: it sputters and loses power). */
    public static final double SPUTTER_FOUL = 0.1;
    /** The swing's seat top, up from the box's bottom (blocks): QuadShape's. */
    public static final double SEAT_Y = QuadShape.SEAT_TOP / 16;

    /** Menu actions (VehicleTrunkMenu.FIRST_ACTION on): start, stop. */
    public static final int ACTION_START = 10, ACTION_STOP = 11;

    /** The tank: mB by species key (a key, not an id: ids can move between data reloads). */
    final java.util.LinkedHashMap<String, Double> tank = new java.util.LinkedHashMap<>();
    double foul;
    final QuadPhysics physics = new QuadPhysics();

    /** Cruise's held velocity (forward, right, up; b/s): on the rider's client, which flies it. */
    public double[] cruiseHold() {
        return new double[]{physics.holdFwd, physics.holdRight, physics.holdUp};
    }
    /** Server: ticks into the spin-up; ticks of the current miss (sputter). */
    int spin, miss;
    /** Server: the position last tick, for the speed it flew (b/s). */
    double lastX = Double.NaN, lastY, lastZ, serverSpeed, serverClimb;
    /** The server's speed and climb for the burn: averaged over about a second. */
    static final double FUEL_SMOOTH = 0.05;
    /** Client: the rotors' turn and the frame's rise (0 down, 1 up), now and last tick; the tilt, smoothed. */
    public float rotor, rotorO, rise, riseO, pitch, pitchO, roll, rollO;
    /** The swing (every side runs it from the copter's motion: QuadSwing); its angles last tick, for drawing between ticks. */
    public final QuadSwing swing = new QuadSwing();
    public float swingBackO, swingLeftO;
    /** The copter's velocity last tick (world x, z, up; b/s), for its acceleration; NaN until it has one. */
    double lastVx = Double.NaN, lastVz, lastVu;
    /** Its acceleration in its heading frame (forward, right; b/s²), measured (turns included) and smoothed. */
    double measuredFwd, measuredRight;
    /** Its velocity in its heading frame (forward, right; b/s), measured, for the drag in its tilt. */
    double measuredVFwd, measuredVRight;
    /** Its velocity in the world (x, z, up; b/s), averaged over a few ticks: what it carries on with when its rider gets off. */
    double keptVx, keptVz, keptVu;
    /** Where it was at the last swing tick (NaN: start from xo). */
    double swingX = Double.NaN, swingY, swingZ;
    static final double KEPT_SMOOTH = 0.3;
    static final double ACC_SMOOTH = 0.2;
    /**
     * Where the rider's seat point is over the board's top (blocks): with the swing pose's legs (RiderPose) their thighs
     * then clear the board (AdventurAgent, Baughn: the board cut through the rider's thighs).
     */
    public static final double SIT = 1.0 / 16;
    /** The swing bar's height over the box's bottom (blocks), as it flies. */
    public static final double BAR_Y = (QuadShape.HUB_Y + QuadShape.BAR) / 16;
    double lastAlong;

    /** Client, controlling: the rider's keys (forward, right, up: -1..1; ElnClient reads them). */
    public static java.util.function.Supplier<double[]> clientInput = () -> new double[3];
    /** Client, every tick: the engine's sound (ElnClient sets it). */
    public static java.util.function.Consumer<Quadcopter> clientSound = q -> {
    };
    /** Client: tell the server the rider ran into something (ElnClient sends BikeCrash). */
    public static java.util.function.Consumer<Quadcopter> clientCrash = q -> {
    };

    public Quadcopter(EntityType<? extends Quadcopter> type, Level level) {
        super(type, level);
        this.blocksBuilding = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(DATA_STATE, (byte) State.OFF.ordinal());
        data.define(DATA_MODE, (byte) Mode.NORMAL.ordinal());
        data.define(DATA_FUEL, 0f);
        data.define(DATA_ENDURANCE, 0f);
        data.define(DATA_FOUL, 0f);
        data.define(DATA_POWER, 0f);
    }

    public State state() {
        return State.values()[Math.floorMod(entityData.get(DATA_STATE), State.values().length)];
    }

    void setState(State s) {
        if (s == state()) return;
        entityData.set(DATA_STATE, (byte) s.ordinal());
        refreshDimensions();
    }

    public Mode mode() {
        return Mode.values()[Math.floorMod(entityData.get(DATA_MODE), Mode.values().length)];
    }

    public void setMode(Mode m) {
        entityData.set(DATA_MODE, (byte) m.ordinal());
    }

    /** The tank's fill 0..1, its fouling, and the engine's power 0..1, as the server last sent them. */
    public float fuelFill() {
        return entityData.get(DATA_FUEL);
    }

    public float fouling() {
        return entityData.get(DATA_FOUL);
    }

    public float power() {
        return entityData.get(DATA_POWER);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_STATE.equals(key)) refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return EntityDimensions.scalable(WIDTH, state().tall() ? TALL : LOW);
    }

    @Override
    protected Item getDropItem() {
        return mods.eln.registry.ElnRegistry.QUADCOPTER.get();
    }

    @Override
    protected double getDefaultGravity() {
        return 0.08;
    }

    @Override
    protected InterpolationHandler createInterpolationHandler() {
        return net.minecraft.world.entity.LinearInterpolationHandler.create(this, 3);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected Entity.MovementEmission getMovementEmission() {
        return Entity.MovementEmission.EVENTS;
    }

    // ---------------------------------------------------------------- fuel

    /** Heat in one mB of species key's liquid (J; 0 if it isn't a fuel): from the species (LabAgent: no constant here). */
    static double joulesPerMb(String key) {
        int id = SpeciesRegistry.get().id(key);
        if (id < 2) return 0;
        Species sp = SpeciesRegistry.get().byId(id);
        return sp.heatingValue > 0 ? FluidSpecies.kgPerMb(id, false) * sp.heatingValue : 0;
    }

    /** The hover draw (W of fuel heat): a bucket of gasoline lasts MINUTES_PER_BUCKET hovering in Normal. */
    public static double hoverWatts() {
        return 1000 * joulesPerMb(GASOLINE) / (MINUTES_PER_BUCKET * 60);
    }

    /** How long the fuel lasts in level flight at this ground speed (s; client or server): the synced hover endurance, scaled by the draw. */
    public double secondsLeft(double speed) {
        return entityData.get(DATA_ENDURANCE) / QuadPhysics.fuelWatts(speed, 0, 1);
    }

    /** How long the tank lasts hovering (s, server). */
    double endurance() {
        double w = hoverWatts();
        return w > 0 ? fuelJoules() / w : 0;
    }

    /** Set the fouling (GameTests). */
    public void setFoul(double f) {
        foul = f;
        syncFuel();
    }

    /** mB in the tank. */
    public double fuelMb() {
        double mb = 0;
        for (double v : tank.values()) mb += v;
        return mb;
    }

    /** Heat left in the tank (J). */
    public double fuelJoules() {
        double j = 0;
        for (var e : tank.entrySet()) j += e.getValue() * joulesPerMb(e.getKey());
        return j;
    }

    /** The tank's mix by species id, for FuelQuality. */
    double[] mix() {
        double[] m = new double[SpeciesRegistry.get().size()];
        for (var e : tank.entrySet()) {
            int id = SpeciesRegistry.get().id(e.getKey());
            if (id >= 2 && id < m.length) m[id] += e.getValue();
        }
        return m;
    }

    /** The fuel as the Fuel Generator's spark-ignition engine rates it (gasoline and naphtha; heavier derates or chokes). */
    public FuelQuality.Rating rating() {
        return FuelQuality.rate(mix(), FuelQuality.GENERATOR_LO, FuelQuality.GENERATOR_HI);
    }

    /** The species key a fluid pours into the tank as, or null if it isn't a liquid fuel. */
    static String fuelKey(Fluid f) {
        var ph = FluidSpecies.of(f);
        if (ph == null || ph.vapour() || ph.id() < 2) return null;
        String key = SpeciesRegistry.get().byId(ph.id()).key;
        return joulesPerMb(key) > 0 ? key : null;
    }

    /** Whether the fuel slot takes this: a bucket of a liquid fuel. */
    @Override
    public boolean accepts(ItemStack s) {
        return acceptsFuel(s);
    }

    public static boolean acceptsFuel(ItemStack s) {
        if (!(s.getItem() instanceof net.minecraft.world.item.BucketItem b) || b.getContent() == null) return false;
        // (a client of a dedicated server has no species data: its trunk guesses any bucket of a fluid but water and
        // lava, and the server, which knows, has the last word)
        if (SpeciesRegistry.get().size() <= 2)
            return b.getContent() != net.minecraft.world.level.material.Fluids.EMPTY && !b.getContent().isSame(net.minecraft.world.level.material.Fluids.WATER)
                && !b.getContent().isSame(net.minecraft.world.level.material.Fluids.LAVA);
        return fuelKey(b.getContent()) != null;
    }

    @Override
    public float gauge() {
        return (float) Math.min(1, fuelMb() / TANK_MB);
    }

    /** Pour a bucket in if it's a fuel and there's room for all of it; true if poured. */
    public boolean pour(ItemStack bucket) {
        if (!acceptsFuel(bucket) || fuelMb() + 1000 > TANK_MB + 1e-6) return false;
        String key = fuelKey(((net.minecraft.world.item.BucketItem) bucket.getItem()).getContent());
        tank.merge(key, 1000.0, Double::sum);
        syncFuel();
        playSound(net.minecraft.sounds.SoundEvents.BUCKET_EMPTY, 0.8f, 1.2f);
        return true;
    }

    /** Burn j joules of heat out of the tank, from every fuel in it by its share. */
    void burn(double j) {
        double total = fuelJoules();
        if (total <= 0) return;
        double k = Math.max(0, 1 - j / total);
        tank.replaceAll((key, mb) -> mb * k);
        tank.values().removeIf(mb -> mb < 1e-6);
    }

    /** Take mb out of the tank, from every fuel in it by its share (GameTests). */
    public void drain(double mb) {
        double total = fuelMb();
        if (total <= 0) return;
        double k = Math.max(0, 1 - mb / total);
        tank.replaceAll((key, v) -> v * k);
        tank.values().removeIf(v -> v < 1e-6);
        syncFuel();
    }

    void syncFuel() {
        entityData.set(DATA_FUEL, gauge());
        entityData.set(DATA_ENDURANCE, (float) endurance());
        entityData.set(DATA_FOUL, (float) foul);
    }

    // ---------------------------------------------------------------- the engine

    /**
     * Why it won't start now, or null if it will: no fuel; choked fuel; fuel (or fouling) that leaves it too little
     * power to lift itself (at half power or less QuadPhysics.step can't hold its height); no room for the swing above it.
     */
    public Component cantStart() {
        if (fuelJoules() <= 0) return Component.translatable("message.eln.quadcopter.no_fuel");
        if (rating().choked(FuelQuality.PISTON_CHOKE)) return Component.translatable("message.eln.quadcopter.choked");
        if (rating().power() * (1 - foul) <= 0.5) return Component.translatable("message.eln.quadcopter.weak");
        var tall = EntityDimensions.scalable(WIDTH, TALL).makeBoundingBox(position());
        if (!level().noCollision(this, tall)) return Component.translatable("message.eln.quadcopter.no_room");
        return null;
    }

    /** Start the engine (server): it spins up, the frame rises and the swing hangs. */
    public boolean start(Player player) {
        if (state() != State.OFF) return false;
        Component why = cantStart();
        if (why != null) {
            if (player != null) player.sendOverlayMessage(why);
            return false;
        }
        spin = 0;
        setState(State.STARTING);
        playSound(ElnSounds.event("eln:quadcopter_start"), 1f, 1f);
        return true;
    }

    /** Stop the engine (server): on the ground, it settles on its skids; in the air, it falls. */
    public void stop() {
        if (!state().running()) return;
        ejectPassengers();
        setState(grounded() ? State.OFF : State.FALLING);
        physics.unpowered();
    }

    /** It stops in the air (dry, choked, crashed): the rider comes off and both fall (Baughn: it just stops, and you fall). */
    void stall() {
        ejectPassengers();
        physics.unpowered();
        setState(State.FALLING);
        playSound(ElnSounds.event("eln:quadcopter_stall"), 1f, 1f);
    }

    /** The engine's power now (server): the fuel's rating, its fouling, and a miss now and then once it's fouled. */
    double enginePower() {
        double p = rating().power() * (1 - foul);
        if (miss > 0) {
            miss--;
            return p * 0.3;
        }
        if (foul > SPUTTER_FOUL && random.nextFloat() < foul * 0.05) miss = 4 + random.nextInt(6);
        return p;
    }

    /** Standing on something now: a block just under the box (not the last move's flag, which a teleport leaves stale). */
    public boolean grounded() {
        return !level().noCollision(this, getBoundingBox().move(0, -0.06, 0));
    }

    // ---------------------------------------------------------------- ticking

    @Override
    public void tick() {
        if (getHurtTime() > 0) setHurtTime(getHurtTime() - 1);
        if (getDamage() > 0) setDamage(getDamage() - 1);
        super.tick();
        if (isLocalInstanceAuthoritative()) drive();
        else setDeltaMovement(Vec3.ZERO);
        swingTick();
        if (level().isClientSide()) clientTick();
        else serverTick();
    }

    /**
     * The swing, from how the copter moved this tick (on every side, so the rider sits where the swing is drawn). It
     * hangs only with the frame up; collapsed, it rests. (Public for GameTests.)
     */
    public void swingTick() {
        swingBackO = (float) swing.back;
        swingLeftO = (float) swing.left;
        if (!state().tall()) {
            swing.reset();
            lastVx = swingX = Double.NaN;
            measuredFwd = measuredRight = measuredVFwd = measuredVRight = keptVx = keptVz = keptVu = 0;
            return;
        }
        float yr = getYRot() * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yr), fz = Mth.cos(yr), dt = QuadPhysics.DT;
        // (from where it was at the last swing tick, not xo: on the server a ridden copter moves by the rider's packets
        // between ticks, after xo has caught up, so xo would read it as standing still)
        if (Double.isNaN(swingX)) {
            swingX = xo;
            swingY = yo;
            swingZ = zo;
        }
        double vx = (getX() - swingX) / dt, vz = (getZ() - swingZ) / dt, vu = (getY() - swingY) / dt;
        swingX = getX();
        swingY = getY();
        swingZ = getZ();
        // (a teleport or the first tick: no acceleration from it)
        if (Double.isNaN(lastVx) || Math.abs(vx - lastVx) + Math.abs(vz - lastVz) > 40) {
            lastVx = vx;
            lastVz = vz;
            lastVu = vu;
        }
        // the acceleration in the world, then in the heading frame: a turn's pull outward (v times the turn rate)
        // counts, so the swing swings out and the frame banks in a turn (AdventurAgent: it stayed level)
        // (smoothed over about a quarter of a second: a tick's step in the motion, a server correction or a remote
        // copter's interpolation, would otherwise shake the frame's tilt from tick to tick; Baughn saw it jitter)
        double ax = (vx - lastVx) / dt, az = (vz - lastVz) / dt;
        measuredFwd += ACC_SMOOTH * (ax * fx + az * fz - measuredFwd);
        measuredRight += ACC_SMOOTH * (-ax * fz + az * fx - measuredRight);
        if (Math.hypot(vx, vz) < 3 * QuadPhysics.VMAX_SPORT) {   // (not a teleport)
            keptVx += KEPT_SMOOTH * (vx - keptVx);
            keptVz += KEPT_SMOOTH * (vz - keptVz);
            keptVu += KEPT_SMOOTH * (vu - keptVu);
        }
        measuredVFwd = vx * fx + vz * fz;
        measuredVRight = -vx * fz + vz * fx;
        swing.step(measuredVFwd, measuredVRight, measuredFwd, measuredRight, (vu - lastVu) / dt, dt);
        lastVx = vx;
        lastVz = vz;
        lastVu = vu;
    }

    /** Where the seat's top is (blocks from the copter's position, world axes), the swing at these angles. */
    public Vec3 seatAt(double back, double left) {
        if (!state().tall()) return new Vec3(0, SEAT_Y + SIT, 0);
        // (SIT up along the chains from the board: the rider sits on it, not in it)
        double[] s = QuadSwing.seat(back, left);
        for (int i = 0; i < 3; i++) s[i] *= (QuadSwing.L - SIT) / QuadSwing.L;
        float yr = getYRot() * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yr), fz = Mth.cos(yr);
        // forward (fx, fz), right (-fz, fx)
        return new Vec3(s[0] * fx - s[1] * fz, BAR_Y + s[2], s[0] * fz + s[1] * fx);
    }

    /** On the side that moves it: the rider's client when ridden, else the server. */
    void drive() {
        State st = state();
        if (st == State.FLYING && level().isClientSide() && getControllingPassenger() instanceof Player p) {
            double[] in = clientInput.get();
            physics.step(in[0], in[1], in[2], mode(), power());
            float yaw = QuadPhysics.turn(getYRot(), p.getYRot());
            physics.turnBy(yaw - getYRot());
            setYRot(yaw);
        } else if (st == State.WAITING || st == State.STARTING) {
            physics.step(0, 0, 0, Mode.NORMAL, 1);
        } else if (st == State.LANDING) {
            physics.step(0, 0, -LAND_SPEED / QuadPhysics.CLIMB, Mode.NORMAL, 1);
        } else if (st == State.FLYING) {
            return;   // (the server takes the rider's moves)
        } else {
            // off or falling: Minecraft's gravity and drag
            physics.unpowered();
            Vec3 v = getDeltaMovement();
            setDeltaMovement(v.x * 0.9, v.y - getGravity(), v.z * 0.9);
            move(MoverType.SELF, getDeltaMovement());
            setDeltaMovement(getDeltaMovement().multiply(1, 0.98, 1));
            return;
        }
        double dt = QuadPhysics.DT;
        // (the heading after this tick's turn: turnBy has put the velocity in its frame)
        float yr = getYRot() * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yr), fz = Mth.cos(yr);   // forward; right is (-fz, fx)
        Vec3 want = new Vec3((fx * physics.fwd - fz * physics.right) * dt, physics.up * dt, (fz * physics.fwd + fx * physics.right) * dt);
        double x0 = getX(), z0 = getZ();
        move(MoverType.SELF, want);
        double along = (fx * (getX() - x0) + fz * (getZ() - z0)) / dt;
        if (level().isClientSide() && horizontalCollision && physics.fwd - along > CRASH_SPEED) {
            physics.unpowered();
            clientCrash.accept(this);
        }
        // what the blocks allowed is the velocity now (a wall stops it, the ground stops the sink)
        physics.fwd = Math.min(physics.fwd, Math.max(along, -Math.abs(physics.fwd)));
        if (verticalCollision) physics.up = 0;
        setDeltaMovement(Vec3.ZERO);
    }

    void clientTick() {
        rotorO = rotor;
        riseO = rise;
        pitchO = pitch;
        rollO = roll;
        State st = state();
        float spinRate = st.running() ? (st == State.STARTING ? 0.6f : 1.6f) * (0.4f + 0.6f * power()) : 0;
        rotor += spinRate;
        rise = Mth.approach(rise, st.tall() ? 1 : 0, st == State.STARTING ? 1f / SPIN_UP : 0.1f);
        if (st == State.FLYING && isLocalInstanceAuthoritative()) {
            // the rider's client flies it: the frame's own tilt (it tips, then goes)
            pitch = (float) physics.pitch();
            roll = (float) physics.roll();
        } else {
            // anyone else: the tilt that moves it as it moved (drag included, a turn banking it), smoothed
            pitch = Mth.lerp(0.2f, pitch, (float) QuadPhysics.tilt(measuredFwd, measuredVFwd));
            roll = Mth.lerp(0.2f, roll, (float) QuadPhysics.tilt(measuredRight, measuredVRight));
        }
        clientSound.accept(this);
    }

    /** The server side of a tick: states, fuel, fouling (public for GameTests). */
    public void serverTick() {
        if (Double.isNaN(lastX)) {
            lastX = getX();
            lastY = getY();
            lastZ = getZ();
        }
        // (over about a second, each tick's move capped: the rider's moves arrive bunched, and the burn grows faster
        // than the speed, so a raw tick's speed, a teleport or a lag spike would burn minutes of fuel at once)
        // (the cap is a few ticks' worth, so bunched moves still average out to the speed flown)
        double cap = QuadPhysics.VMAX_SPORT * 3, climbCap = QuadPhysics.CLIMB * 3;
        double v = Math.min(cap, Math.hypot(getX() - lastX, getZ() - lastZ) / QuadPhysics.DT);
        double vc = Utils.limit((getY() - lastY) / QuadPhysics.DT, -climbCap, climbCap);
        serverSpeed += FUEL_SMOOTH * (v - serverSpeed);
        serverClimb += FUEL_SMOOTH * (vc - serverClimb);
        lastX = getX();
        lastY = getY();
        lastZ = getZ();
        State st = state();
        if (st == State.FLYING && getControllingPassenger() == null) takeOver();
        if (st == State.STARTING && ++spin >= SPIN_UP) setState(State.WAITING);
        if (st == State.LANDING && grounded()) setState(State.OFF);
        if (st == State.FALLING && grounded()) setState(State.OFF);
        st = state();
        if (st.running()) {
            if (rating().choked(FuelQuality.PISTON_CHOKE) || fuelJoules() <= 0) {
                stall();
            } else {
                double p = enginePower();
                // the rotors' power as it flies (QuadPhysics.powerRatio); the engine's load is half of it, at most all
                double climb = st == State.FLYING ? serverClimb : 0;
                double ratio = QuadPhysics.fuelWatts(serverSpeed, climb, 1);
                double load = Math.min(1, 0.5 * ratio);
                burn(ratio * hoverWatts() * QuadPhysics.DT);
                foul = FuelQuality.foulEngine(foul, rating().coking(), load, QuadPhysics.DT);
                if (Math.abs(p - power()) > 0.01) entityData.set(DATA_POWER, (float) p);
                if (fuelJoules() <= 0) stall();
            }
        } else if (power() != 0) {
            entityData.set(DATA_POWER, 0f);
        }
        if (Math.abs(gauge() - fuelFill()) > 0.001 || Math.abs(foul - fouling()) > 0.001
            || Math.abs(endurance() - entityData.get(DATA_ENDURANCE)) > 1) syncFuel();
        pourFromSlot();
    }

    /** A bucket of fuel in the fuel slot pours in when there's room, and the empty bucket stays there. */
    void pourFromSlot() {
        ItemStack s = trunk.getItem(POWER_SLOT);
        if (pour(s)) trunk.setItem(POWER_SLOT, new ItemStack(Items.BUCKET));
    }

    // ---------------------------------------------------------------- riding

    @Override
    protected void crashed() {
        if (state() == State.FLYING) stall();
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
        InteractionResult sup = super.interact(player, hand, location);
        if (sup != InteractionResult.PASS) return sup;
        InteractionResult dyed = dye(player, hand);
        if (dyed != InteractionResult.PASS) return dyed;
        ItemStack held = player.getItemInHand(hand);
        if (acceptsFuel(held)) {
            if (!level().isClientSide() && pour(held) && !player.getAbilities().instabuild)
                player.setItemInHand(hand, new ItemStack(Items.BUCKET));
            return InteractionResult.SUCCESS;
        }
        State st = state();
        // wool on a fouled engine cleans it, and the wool is used; what came off gives carbon black (as the Fuel
        // Generator's); only with the engine stopped
        if (!st.running() && fouling() > 0.01 && held.is(net.minecraft.tags.ItemTags.WOOL)) {
            if (!level().isClientSide() && FuelQuality.cleanWithWool(player, held, foul)) {
                foul = 0;
                syncFuel();
            }
            return InteractionResult.SUCCESS;
        }
        if (player.isSecondaryUseActive() || !(st == State.WAITING)) {
            openCustomInventoryScreen(player);   // (the flight panel: fuel, start and stop, the trunk)
            return InteractionResult.SUCCESS;
        }
        if (isVehicle()) return InteractionResult.PASS;
        if (!level().isClientSide() && !player.startRiding(this)) return InteractionResult.PASS;
        return InteractionResult.SUCCESS;
    }

    @Override
    protected boolean menuAction(Player player, int id) {
        switch (id) {
            case ACTION_START -> {
                return start(player);
            }
            case ACTION_STOP -> {
                if (state() == State.WAITING || state() == State.STARTING) stop();
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /** The flight panel on the trunk screen: the state (its ordinal + 1), and the fouling in thousandths. */
    @Override
    protected int panel(int i) {
        return i == 0 ? state().ordinal() + 1 : (int) Math.round(Math.min(1, foul) * 1000);
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPassengers().isEmpty() && state() == State.WAITING;
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        physics.reset();   // (on each side: nothing left over from the last flight)
        // (only a copter waiting for its rider takes off: a forced mount, /ride, on one that's off leaves it off)
        if (!level().isClientSide() && state() == State.WAITING) setState(State.FLYING);
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (!level().isClientSide() && state() == State.FLYING) takeOver();
    }

    /**
     * The rider is gone (server): it carries on from how it was moving, then lands itself or waits. (The server's
     * physics didn't fly it while it was ridden; a copter left at speed would otherwise stop dead in the air.)
     */
    void takeOver() {
        physics.reset();
        if (grounded()) {
            setState(State.WAITING);
            return;
        }
        // (averaged over a few ticks, since the rider's moves arrive bunched, and within what it can fly: a teleport can
        // read anything)
        float yr = getYRot() * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yr), fz = Mth.cos(yr), v = QuadPhysics.VMAX_SPORT;
        physics.fwd = Utils.limit(keptVx * fx + keptVz * fz, -v, v);
        physics.right = Utils.limit(-keptVx * fz + keptVz * fx, -v, v);
        physics.up = Utils.limit(keptVu, -QuadPhysics.CLIMB, QuadPhysics.CLIMB);
        physics.tiltFwd = Math.tan(Math.toRadians(QuadPhysics.tilt(measuredFwd, physics.fwd)));
        physics.tiltRight = Math.tan(Math.toRadians(QuadPhysics.tilt(measuredRight, physics.right)));
        setState(State.LANDING);
    }

    /** On the swing's seat: under the bar, where the swing has swung (collapsed, over the middle). */
    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
        return seatAt(swing.back, swing.left);
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction moveFunction) {
        super.positionRider(passenger, moveFunction);
        if (passenger instanceof LivingEntity l) l.setYBodyRot(getYRot());
    }

    /** Off the swing: where the rider sits, as the swing hangs over open space (Baughn: in the air, you fall). */
    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        return new Vec3(getX(), getY(), getZ());
    }

    /** The rider's mode key (QuadMode): the next of Normal, Sport, Cruise. */
    public static void onModeKey(ServerPlayer player) {
        if (player.getVehicle() instanceof Quadcopter q && q.getControllingPassenger() == player) q.setMode(q.mode().next());
    }

    @Override
    protected Component trunkTitle() {
        return Component.translatable("container.eln.quadcopter");
    }

    /** The dyed part (frame, guards, seat) the player looks at. */
    @Override
    protected int paintGroupAt(Player player) {
        // the look ray in the copter's frame (blocks: side, up, back as QuadShape's x, y, z)
        float yr = getYRot() * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yr), fz = Mth.cos(yr);
        Vec3 d = player.getEyePosition().subtract(position()), dir = player.getViewVector(1);
        return QuadShape.pick(new double[]{d.x * fz - d.z * fx, d.y, -(d.x * fx + d.z * fz)},
            new double[]{dir.x * fz - dir.z * fx, dir.y, -(dir.x * fx + dir.z * fz)}, state().tall() ? 1 : 0);
    }



    // ---------------------------------------------------------------- saving

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        // running states come back as the nearest stopped one: a saved hover or flight is in the air, so it falls
        State st = state();
        out.putInt("state", (st == State.OFF ? State.OFF : st == State.WAITING && grounded() ? State.OFF : State.FALLING).ordinal());
        out.putInt("mode", mode().ordinal());
        out.putDouble("foul", foul);
        var list = out.childrenList("tank");
        for (var e : tank.entrySet()) {
            var c = list.addChild();
            c.putString("species", e.getKey());
            c.putDouble("mb", e.getValue());
        }
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        setState(State.values()[Math.floorMod(in.getIntOr("state", 0), State.values().length)]);
        setMode(Mode.values()[Math.floorMod(in.getIntOr("mode", 0), Mode.values().length)]);
        foul = Utils.limit(Utils.finiteOr(in.getDoubleOr("foul", 0), 0), 0, 1);
        tank.clear();
        for (var c : in.childrenListOrEmpty("tank")) c.getString("species").ifPresent(k -> {
            double mb = Utils.finiteOr(c.getDoubleOr("mb", 0), 0);
            if (mb > 0) tank.merge(k, Math.min(mb, TANK_MB), Double::sum);
        });
        syncFuel();
    }
}
