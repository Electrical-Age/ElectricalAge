package mods.eln.trailer;

import dev.ryanhcode.sable.companion.math.Pose3d;
import mods.eln.bed.Bed;
import mods.eln.bed.BedCarrier;
import mods.eln.bed.BedRules;
import mods.eln.bed.CarriedBed;
import mods.eln.quadbike.PowerPostElement;
import mods.eln.quadbike.QuadBike;
import mods.eln.registry.ElnRegistry;
import mods.eln.vehicle.OwnedVehicle;
import net.minecraft.core.UUIDUtil;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * The quad bike's trailer (Baughn 2026-12-31: "a few blocks of space that could be used to place machines on ... freeform rather than
 * hardcoded to specific machines", but not to be changed while moving): a deck of 3 x 4 blocks whose load is a bed's
 * (CarriedBed). Its place is the ground under the deck's middle, where its axles are.
 * <p>
 * Towed, it hangs on the bike: its place follows from the bike's and its own heading, which the driver's client works out
 * (Towing, QuadBike) and the server checks. Everyone draws it from the bike as they see it, so it can't lag behind. Nobody
 * driving, it stands level on four legs, and only then its deck may be used.
 */
public class Trailer extends OwnedVehicle implements BedCarrier {
    /** Half its width, and how far it reaches fore (the coupler) and aft of its middle, blocks. */
    static final double HALF_WIDTH = 1.55, FRONT = 3.5, REAR = 2.2;
    /** How near the bike's tow ball must be to the coupler to hitch up, blocks. */
    static final double HITCH_REACH = 1.5;
    /** The bike this much further off than its drawbar allows, it went by other means than driving: the hitch lets go. */
    static final double LOST = 8;
    /** The steepest it tilts (degrees), and how fast it climbs and falls (b/t, b/t^2). */
    static final double MAX_TILT = 25, CLIMB = 0.3, GRAVITY = 0.08;
    /** How far it lifts its deck on its legs over where it stood, blocks. */
    static final double MAX_LIFT = 1.25;
    /** How often a parked trailer looks at what it stands on (ticks). */
    static final int LOOK_EVERY = 20;
    /** From the axles' height, the coupler: forward and up (blocks); and the angle that makes with the frame. */
    private static final double L = Towing.LENGTH, UP = (TrailerShape.HITCH_Y - TrailerShape.R) / 16.0, AXLE = TrailerShape.R / 16.0;

    private static final EntityDataAccessor<Integer> DATA_PLOT = SynchedEntityData.defineId(Trailer.class, EntityDataSerializers.INT);
    /** The bike it is hitched to (its entity id; -1: none here). */
    private static final EntityDataAccessor<Integer> DATA_BIKE = SynchedEntityData.defineId(Trailer.class, EntityDataSerializers.INT);
    /** Hitched to a bike somebody drives: its legs are up. */
    private static final EntityDataAccessor<Boolean> DATA_TOWED = SynchedEntityData.defineId(Trailer.class, EntityDataSerializers.BOOLEAN);
    /** On its legs, level: the deck may be used. */
    private static final EntityDataAccessor<Boolean> DATA_STANDING = SynchedEntityData.defineId(Trailer.class, EntityDataSerializers.BOOLEAN);
    /** Its heading (an entity's own comes in steps of 1.4 degrees). */
    private static final EntityDataAccessor<Float> DATA_YAW = SynchedEntityData.defineId(Trailer.class, EntityDataSerializers.FLOAT);

    /** Client: tell the server where the driver has steered it (ElnClient sets it to send TrailerHeading; nothing on a server). */
    public static java.util.function.Consumer<Float> clientHeading = y -> {
    };

    private final CarriedBed bed = new CarriedBed(this, DATA_PLOT);
    /** Server: the bike it is hitched to, also while that isn't loaded. */
    private @Nullable UUID bikeId;
    /** Its heading: on the driver's client ahead of what the server knows. */
    private float heading = Float.NaN;
    /** How fast it falls, towed (b/t). */
    private double fall;
    /** Server: what the driver's client last said its heading is (NaN: nothing new), and how much it may have swung since. */
    private double said = Double.NaN, swing;
    /** Server: the bike's place and heading a tick ago, and a player to tell why the deck can't be used. */
    private double bikeX = Double.NaN, bikeY, bikeZ, bikeYaw;
    /** Server: for how many ticks its bike hasn't moved. */
    private int still;
    /** Server: where it last stood, or could have with its bike on the ground before it, and its heading there. */
    private @Nullable Vec3 ashore;
    private float ashoreYaw;
    private @Nullable Player drove;
    /** The place, heading and tilt a tick ago, and whether it was drawn from the bike then (client). */
    private Vec3 posO = Vec3.ZERO, posNow = Vec3.ZERO;
    private float yawO, pitchO, yawNow, pitchNow;
    private int ticked = -1;
    private boolean hung;
    /** Client: how far the wheels have rolled (radians), and how far each leg is swung down (degrees), now and a tick ago. */
    public float wheel, wheelO;
    public final float[] legs = new float[4], legsO = new float[4];
    private final float[] legsTo = new float[4];

    public Trailer(EntityType<? extends Trailer> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(DATA_PLOT, -1);
        data.define(DATA_BIKE, -1);
        data.define(DATA_TOWED, false);
        data.define(DATA_STANDING, false);
        data.define(DATA_YAW, 0f);
    }

    @Override
    protected Item getDropItem() {
        return ElnRegistry.QUAD_BIKE_TRAILER.get();
    }

    @Override
    public CarriedBed carried() {
        return bed;
    }

    @Override
    public boolean standing() {
        return entityData.get(DATA_STANDING);
    }

    @Override
    public String shut() {
        return towed() ? "moving" : "uneven";
    }

    /** What its bike feeds (server), or null: its plot isn't loaded yet. */
    public @Nullable PowerPostElement socket() {
        return level() instanceof ServerLevel l && bed.bed() instanceof Bed b ? HeadboardSocket.of(l, b.plot) : null;
    }

    public boolean towed() {
        return entityData.get(DATA_TOWED);
    }

    public boolean hitched() {
        return level().isClientSide() ? entityData.get(DATA_BIKE) >= 0 : bikeId != null;
    }

    // ---------------------------------------------------------------- the bike

    /** The bike it is hitched to, or null: none, or none loaded. */
    public @Nullable QuadBike bike() {
        Entity e = level() instanceof ServerLevel l ? bikeId == null ? null : l.getEntity(bikeId) : level().getEntity(entityData.get(DATA_BIKE));
        return e instanceof QuadBike q && !q.isRemoved() ? q : null;
    }

    /** Its heading, for the bike's driver to steer by. */
    public float heading() {
        return Float.isNaN(heading) ? getYRot() : heading;
    }

    /** The driver's client has steered it here (either side: on the server it is checked in the next tick). */
    public void headed(float yaw) {
        if (level().isClientSide()) {
            if (yaw != heading || tickCount % 20 == 0) clientHeading.accept(yaw);
            heading = yaw;
        } else if (Float.isFinite(yaw)) said = yaw;
    }

    /** Is it hitched to this bike, loaded or not (server)? */
    public boolean hitchedTo(QuadBike q) {
        return q.getUUID().equals(bikeId);
    }

    /** The hitch lets go (server): it stands where it is. */
    public void letGo() {
        if (level().isClientSide() || bikeId == null) return;
        bikeId = null;
        fall = 0;
        entityData.set(DATA_BIKE, -1);
        playSound(SoundEvents.CHAIN_BREAK, 0.8f, 0.8f);
    }

    /** Hitch up to a bike (server): the coupler goes over its ball. */
    public void hitch(QuadBike q) {
        bikeId = q.getUUID();
        bikeX = Double.NaN;
        entityData.set(DATA_BIKE, q.getId());
        Vec3 ball = ball(q.position(), q.getYRot());
        setPos(ball.x - L * Towing.dirX(getYRot()), getY(), ball.z - L * Towing.dirZ(getYRot()));
        park((ServerLevel) level(), true);
        if (bed.bed() instanceof Bed b) HeadboardSocket.fit((ServerLevel) level(), b.plot, true);
        playSound(SoundEvents.CHAIN_PLACE, 0.8f, 0.8f);
    }

    /** A click on the drawbar (server): hitch up to the bike whose tow ball is at it, or let go. */
    private void toggle(ServerPlayer p) {
        Component no = BedRules.keepsOut(p, owner(), blockPosition(), p.getMainHandItem(), InteractionHand.MAIN_HAND, net.minecraft.core.Direction.UP, false);
        if (no != null) {
            p.sendOverlayMessage(no);
            return;
        }
        if (bikeId != null) {
            letGo();
            return;
        }
        Vec3 coupler = position().add(L * Towing.dirX(getYRot()), 0, L * Towing.dirZ(getYRot()));
        QuadBike best = null;
        double d = HITCH_REACH;
        for (QuadBike q : level().getEntitiesOfClass(QuadBike.class, new AABB(coupler, coupler).inflate(4))) {
            Vec3 ball = ball(q.position(), q.getYRot());
            double e = Math.hypot(ball.x - coupler.x, ball.z - coupler.z);
            if (e <= d && Math.abs(q.getY() - getY()) < HITCH_REACH && q.trailer() == null) {
                best = q;
                d = e;
            }
        }
        if (best != null && (no = BedRules.keepsOut(p, best.owner(), best.blockPosition(), p.getMainHandItem(), InteractionHand.MAIN_HAND, net.minecraft.core.Direction.UP, false)) != null)
            p.sendOverlayMessage(no);
        else if (best == null) p.sendOverlayMessage(Component.translatable("message.eln.trailer.no_bike"));
        else if (Math.abs(Mth.wrapDegrees(best.getYRot() - getYRot())) > Towing.MAX_ANGLE) p.sendOverlayMessage(Component.translatable("message.eln.trailer.askew"));
        else hitch(best);
    }

    /** A bike's tow ball, at the ground's height. */
    private static Vec3 ball(Vec3 bike, float yaw) {
        return bike.subtract(Towing.BALL * Towing.dirX(yaw), 0, Towing.BALL * Towing.dirZ(yaw));
    }

    // ---------------------------------------------------------------- where it is

    /** The tilt (degrees, nose up positive) that brings the coupler to this height over the axles' (blocks). */
    private static double tilt(double up) {
        return Math.toDegrees(Math.asin(Math.clamp(up / Math.hypot(L, UP), -1, 1)) - Math.atan2(UP, L));
    }

    /** The coupler over the axles at this tilt, blocks. */
    private static double couplerUp(double tilt) {
        double a = Math.toRadians(tilt);
        return L * Math.sin(a) + UP * Math.cos(a);
    }

    /** The trailer's middle, hanging on this ball at this heading and tilt, at the height y. */
    private static Vec3 hangs(Vec3 ball, double yaw, double tilt, double y) {
        double a = Math.toRadians(tilt), along = L * Math.cos(a) - UP * Math.sin(a);
        return new Vec3(ball.x - along * Towing.dirX(yaw), y, ball.z - along * Towing.dirZ(yaw));
    }

    /** Behind the bike: on the ground its wheels roll on, tilted to the tow ball. */
    private void hang(QuadBike q, float yaw) {
        Vec3 ball = ball(q.position(), q.getYRot()), at = hangs(ball, yaw, -getXRot(), getY());
        double ground = Double.NaN;
        for (int side = -1; side <= 1; side++) {
            double g = Ground.at(this, at.x + side * 1.3 * Towing.dirZ(yaw), at.z - side * 1.3 * Towing.dirX(yaw), getY() + 1.3, getY() - fall - 0.5);
            if (!Double.isNaN(g) && !(g <= ground)) ground = g;
        }
        fall = (fall + GRAVITY) * 0.98;
        double y = getY() - fall;
        if (y <= ground) {   // (false for NaN)
            y = Math.min(ground, getY() + CLIMB);
            fall = 0;
        }
        // no further up or down than the drawbar lets it: it is dragged through what is in the way
        double coupler = q.getY() + TrailerShape.HITCH_Y / 16.0 - AXLE, held = Math.clamp(y, coupler - couplerUp(MAX_TILT), coupler - couplerUp(-MAX_TILT));
        if (held != y) fall = 0;
        double tilt = tilt(coupler - held);
        setYRot(yaw);
        setXRot((float) -tilt);
        setPos(hangs(ball, yaw, tilt, held));
    }

    /** What is under a parked trailer: the highest under its frame, where its wheels stand, the lowest under a leg (NaN: nothing). */
    private record Under(double frame, double wheels, double leg) {
    }

    private Under under(double from) {
        double frame = Double.NaN, wheels = Double.NaN, leg = Double.NaN;
        for (int i = -2; i <= 2; i++)
            for (int k = -4; k <= 4; k++) {
                double g = ground(i * 0.7, k * 0.475, from);
                if (Double.isNaN(g)) continue;
                if (!(g <= frame)) frame = g;
                if (Math.abs(i) == 2 && Math.abs(k) <= 1 && !(g <= wheels)) wheels = g;
            }
        for (int i = 0; i < 4; i++) {
            double g = ground(legX(i), legZ(i), from);
            if (Double.isNaN(g)) return new Under(frame, wheels, Double.NaN);
            if (!(g >= leg)) leg = g;
        }
        return new Under(frame, wheels, leg);
    }

    /** About where a leg's foot stands, from the trailer's middle: to the right, forward (blocks; 0, 1 the front ones). */
    private static double legX(int i) {
        return (i % 2 == 0 ? 1 : -1) * TrailerShape.LEG_X / 16;
    }

    private static double legZ(int i) {
        return i < 2 ? 1.25 : -1.25;
    }

    /** The ground at this place on its frame (to the right, forward; blocks), a little over `from` down to three blocks under it. */
    private double ground(double right, double ahead, double from) {
        double yaw = getYRot(), fx = Towing.dirX(yaw), fz = Towing.dirZ(yaw);   // (its right is (-fz, fx))
        return Ground.at(this, getX() + ahead * fx - right * fz, getZ() + ahead * fz + right * fx, from + MAX_LIFT, from - 3);
    }

    /** Down on its legs, level, just over the highest ground under it or as high as its bike stands: whether they can. Where it stands well already it stays, unless afresh. */
    private boolean park(ServerLevel l, boolean afresh) {
        AABB b = getBoundingBox();
        Vec3 was = position();
        QuadBike q = bike();
        if (!l.hasChunksAt(Mth.floor(b.minX), Mth.floor(b.minZ), Mth.floor(b.maxX), Mth.floor(b.maxZ))) return standing();
        if (afresh && q != null) {   // (level, its coupler is a little further from its middle)
            Vec3 at = hangs(ball(q.position(), q.getYRot()), getYRot(), 0, getY());
            setPos(at);
        }
        Under u = under(getY());
        double over = TrailerShape.CLEARANCE / 16.0, reach = TrailerShape.LEG_REACH / 16.0, y = getY();
        boolean stands = !Double.isNaN(u.leg);
        // (its bike stands higher: up to that on its legs, for the coupler to stay on the ball)
        double up = q != null && isDown(q) ? Math.min(q.getY(), Math.min(u.leg + reach, y + MAX_LIFT)) : Double.NaN;
        if (stands && (afresh || up > y + 1e-3 || !standing() || u.frame > y + over + 1e-3 || u.wheels > y + 1e-3 || y - u.leg > reach + 1e-3)) {
            y = Double.isNaN(u.wheels) ? u.frame - over : Math.max(u.wheels, u.frame - over);
            if (up > y) {   // (false for NaN; not into what is above the ground it sees from here)
                Under v = under(up);
                if (!(v.frame > up + over + 1e-3 || v.wheels > up + 1e-3)) y = up;
            }
            stands = y - u.leg <= reach + 1e-6 && y <= getY() + MAX_LIFT;
        }
        if (stands) {
            setXRot(0);
            setPos(getX(), y, getZ());
            fall = 0;
            ashore = position();
            ashoreYaw = getYRot();
        } else setPos(was);
        entityData.set(DATA_STANDING, stands);
        return stands;
    }

    /** Does this bike stand on something? */
    private static boolean isDown(QuadBike q) {
        return q.onGround() || onBlocks(q);
    }

    private static boolean onBlocks(QuadBike q) {
        return !q.level().noBlockCollision(q, q.getBoundingBox().move(0, -0.1, 0));
    }

    /** Not on its legs, and its bike without a driver still falls or rolls, or it does itself? (A bike in the air for a second without falling is held there.) */
    private boolean goesOn(QuadBike q) {
        return !standing() && (fall > 0 || still < 10 || still < 20 && !isDown(q));
    }

    /** What it would stand on without its legs: the height of that, or NaN: nothing within three blocks. */
    private double support() {
        Under u = under(getY());
        double frame = u.frame - TrailerShape.CLEARANCE / 16.0;
        return Double.isNaN(u.wheels) ? frame : Math.max(u.wheels, frame);
    }

    /** Alone with nothing under it, it falls; where there is no ground at all it stays. */
    private void drop(ServerLevel l) {
        AABB b = getBoundingBox();
        if (!l.hasChunksAt(Mth.floor(b.minX), Mth.floor(b.minZ), Mth.floor(b.maxX), Mth.floor(b.maxZ))) return;
        double on = support();
        if (on >= getY() - 1e-3 || Double.isNaN(on) && Double.isNaN(Ground.at(this, getX(), getZ(), getY(), l.getMinY()))) {
            fall = 0;
            return;
        }
        fall = Math.min(2, (fall + GRAVITY) * 0.98);   // (under looks three blocks down)
        double y = getY() - fall;
        if (y <= on) {   // (false for NaN)
            y = on;
            fall = 0;
        }
        setPos(getX(), y, getZ());
        if (fall == 0) park(l, true);
    }

    @Override
    public void carry() {
        if (Float.isNaN(heading)) heading = getYRot();
        QuadBike q = bike();
        if (q != null && !q.towing(this)) {   // (it hitched up to another while this one wasn't loaded)
            letGo();
            q = null;
        }
        if (level() instanceof ServerLevel l) serverCarry(l, q);
        else clientCarry(q);
    }

    private void serverCarry(ServerLevel l, @Nullable QuadBike q) {
        if (q != null && ashore != null && q.getY() < l.getMinY() - 4) {   // (into the void: it doesn't go with it)
            letGo();
            q = null;
            setYRot(ashoreYaw);
            setPos(ashore);
            entityData.set(DATA_TOWED, false);
            park(l, true);
        }
        if (q != null) {
            if (q.position().distanceTo(position()) > L + Towing.BALL + MAX_LIFT + LOST) {
                letGo();
                q = null;
            } else entityData.set(DATA_BIKE, q.getId());
        }
        still = q == null || !(q.position().distanceTo(new Vec3(bikeX, bikeY, bikeZ)) <= 0.005) ? 0 : still + 1;   // (false for NaN)
        Player p = q != null && q.getControllingPassenger() instanceof Player d ? d : null;
        if (p != null || q != null && goesOn(q)) {
            if (!towed()) {
                entityData.set(DATA_TOWED, true);
                entityData.set(DATA_STANDING, false);
                fall = swing = 0;
                said = Double.NaN;
            }
            if (p != null) drove = p;
            if (!Double.isNaN(bikeX)) swing = Math.min(90, swing + Towing.swing(Math.hypot(q.getX() - bikeX, q.getZ() - bikeZ), Mth.wrapDegrees(q.getYRot() - bikeYaw)));
            float yaw = getYRot();
            if (!Double.isNaN(said)) {
                yaw = (float) Towing.believed(yaw, said, swing, q.getYRot());
                said = Double.NaN;
                swing = 0;
            }
            hang(q, yaw);
            if ((l.getGameTime() + getId()) % 10 == 0 && fall == 0 && Math.abs(getXRot()) < MAX_TILT - 5 && onBlocks(q) && fitsHere()) {
                ashore = position();
                ashoreYaw = yaw;
            }
        } else if (towed() || !parked) {
            parked = true;
            boolean afresh = towed();
            fall = 0;
            entityData.set(DATA_TOWED, false);
            if (!park(l, afresh) && drove != null) drove.sendOverlayMessage(Component.translatable("message.eln.trailer.uneven"));
            drove = null;
        } else if (bikeId == null && !standing() && fall != 0) drop(l);
        else if ((l.getGameTime() + getId()) % LOOK_EVERY == 0 && !park(l, false)) {
            if (q != null) fall = support() >= getY() - 1e-3 ? 0 : 1e-3;   // (what it stood on is gone: goesOn)
            else if (bikeId == null) drop(l);
        }
        if (q == null) bikeX = Double.NaN;
        else {
            bikeX = q.getX();
            bikeY = q.getY();
            bikeZ = q.getZ();
            bikeYaw = q.getYRot();
        }
        heading = getYRot();
        entityData.set(DATA_YAW, heading);
        Bed b = bed.bed();
        if (b != null) {
            b.ownedBy(owner());
            b.setOpen(l, standing());
            HeadboardSocket.fit(l, b.plot, false);
        }
    }

    private void clientCarry(@Nullable QuadBike q) {
        boolean first = ticked < 0, hang = q != null && towed();
        float known = entityData.get(DATA_YAW);
        if (q == null || !q.isLocalInstanceAuthoritative()) heading = first || !hang ? known : heading + 0.5f * Mth.wrapDegrees(known - heading);
        if (hang) {
            if (!hung) fall = 0;
            getInterpolation().cancel();
            hang(q, heading);
        } else {
            if (ticked == tickCount) getInterpolation().interpolate();   // (its own ticks, which do this, are stopped)
            setYRot(heading);
            if (standing()) setXRot(0);   // (what is sent is in steps of 1.4 degrees: a smaller tilt it had here would stay)
            setPos(position());   // (its box turns)
        }
        ticked = tickCount;
        hung = hang;
        posO = first ? position() : posNow;
        yawO = first ? getYRot() : yawNow;
        pitchO = first ? getXRot() : pitchNow;
        posNow = position();
        yawNow = getYRot();
        pitchNow = getXRot();
        wheelO = wheel;
        Vec3 went = position().subtract(posO);
        wheel += (float) ((went.x * Towing.dirX(heading) + went.z * Towing.dirZ(heading)) / AXLE);
        if (!standing()) java.util.Arrays.fill(legsTo, 0);
        else if ((level().getGameTime() + getId()) % LOOK_EVERY == 0 || legsTo[0] == 0 || went.y != 0)
            for (int i = 0; i < 4; i++) {
                double g = ground(legX(i), legZ(i), getY());
                legsTo[i] = Double.isNaN(g) ? 0 : TrailerShape.swing((float) (getY() - g) * 16);
            }
        for (int i = 0; i < 4; i++) {
            legsO[i] = legs[i];
            legs[i] += (legsTo[i] - legs[i]) * (first ? 1 : 0.3f);
        }
    }

    /** Where it is drawn, at this part of a tick. */
    public record Drawn(Vec3 at, float yaw, float pitch) {
    }

    /** Towed, from the bike as that is drawn: the drawbar never leaves the ball. */
    public Drawn drawn(float partial) {
        if (!level().isClientSide()) return new Drawn(position(), getYRot(), getXRot());
        float yaw = Mth.rotLerp(partial, yawO, getYRot()), pitch = Mth.lerp(partial, pitchO, getXRot());
        double y = Mth.lerp(partial, posO.y, getY());
        QuadBike q = hung ? bike() : null;
        if (q == null) return new Drawn(posO.lerp(position(), partial), yaw, pitch);
        return new Drawn(hangs(ball(q.getPosition(partial), q.getYRot(partial)), yaw, -pitch, y), yaw, pitch);
    }

    @Override
    public Pose3d deck(int plot, float partial) {
        Drawn d = drawn(partial);
        // (it tilts about its axles)
        double a = Math.toRadians(d.pitch), up = TrailerShape.TOP / 16.0 - AXLE, back = -up * Math.sin(a);
        return Bed.pose(plot, d.at.add(-back * Towing.dirX(d.yaw), AXLE + up * Math.cos(a), -back * Towing.dirZ(d.yaw)), d.yaw, d.pitch);
    }

    /** All of it, however it is turned: clicks are measured from here. */
    @Override
    protected AABB makeBoundingBox(Vec3 at) {
        double fx = Towing.dirX(getYRot()), fz = Towing.dirZ(getYRot()), wx = Math.abs(fz) * HALF_WIDTH, wz = Math.abs(fx) * HALF_WIDTH;
        return new AABB(at.x + Math.min(FRONT * fx, -REAR * fx) - wx, at.y, at.z + Math.min(FRONT * fz, -REAR * fz) - wz,
            at.x + Math.max(FRONT * fx, -REAR * fx) + wx, at.y + 2, at.z + Math.max(FRONT * fz, -REAR * fz) + wz);
    }

    // ---------------------------------------------------------------- using it

    /** Not by its box, which would be in the way of the machines on it: TrailerPick asks its shape. */
    @Override
    public boolean isPickable() {
        return false;
    }

    /** What of it a player looks at, and how far off. */
    public TrailerShape.Hit lookedAt(Vec3 eye, Vec3 look, float partial) {
        Drawn d = drawn(partial);
        return TrailerShape.pick(eye.subtract(d.at), look, d.yaw, d.pitch);
    }

    @Override
    protected int paintGroupAt(Player player) {
        int what = lookedAt(player.getEyePosition(), player.getViewVector(1), 1).what();
        return what < PAINT_GROUPS ? what : -1;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
        InteractionResult sup = super.interact(player, hand, location);
        if (sup != InteractionResult.PASS) return sup;
        InteractionResult dyed = dye(player, hand);
        if (dyed != InteractionResult.PASS) return dyed;
        if (hand != InteractionHand.MAIN_HAND || !player.getMainHandItem().isEmpty()
            || lookedAt(player.getEyePosition(), player.getViewVector(1), 1).what() != TrailerShape.HITCH) return InteractionResult.PASS;
        if (player instanceof ServerPlayer p) toggle(p);
        return InteractionResult.SUCCESS;
    }

    // ---------------------------------------------------------------- picking it up

    /** Room for its item to stand: ground its legs can reach. */
    @Override
    protected boolean fitsHere() {
        Under u = under(getY());
        return !Double.isNaN(u.leg) && Math.max(u.frame - TrailerShape.CLEARANCE / 16.0, Double.isNaN(u.wheels) ? u.leg : u.wheels) - u.leg <= TrailerShape.LEG_REACH / 16.0;
    }

    /** Only a player's own hit counts, and only once its deck is clear: a creative player's too. */
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        if (!(source.getDirectEntity() instanceof ServerPlayer p)) return false;
        Component no = BedRules.keepsOut(p, owner(), blockPosition(), p.getMainHandItem(), InteractionHand.MAIN_HAND, net.minecraft.core.Direction.UP, true);
        if (no == null && !bed.isEmpty()) no = Component.translatable("message.eln.trailer.loaded");
        if (no != null) {
            p.sendOverlayMessage(no);
            return false;
        }
        breaking = true;
        try {
            return super.hurtServer(level, source, damage);
        } finally {
            breaking = false;
        }
    }

    private boolean breaking;
    /** Server: has it been put on its legs since it was loaded? (By its ticks it can't be told: a mod may stop those.) */
    private boolean parked;

    /** Broken up, its bed goes with it. Anything else that removes it (a command) leaves the load where it is (Beds). */
    @Override
    public void remove(RemovalReason reason) {
        if (breaking && reason.shouldDestroy() && !isRemoved()) {
            if (level() instanceof ServerLevel l && bed.bed() instanceof Bed b) HeadboardSocket.takeOut(l, b.plot);
            bed.giveUp();
        }
        super.remove(reason);
    }

    @Override
    public boolean ignoreExplosion(Explosion explosion) {
        return true;
    }

    /** It doesn't get lost in the void either. */
    @Override
    protected void onBelowWorld() {
    }

    /** (Its bed stays in its own level.) */
    @Override
    public boolean canUsePortal(boolean ignorePassenger) {
        return false;
    }

    // ---------------------------------------------------------------- its level

    @Override
    public void startSeenByPlayer(ServerPlayer p) {
        super.startSeenByPlayer(p);
        bed.startSeenBy(p);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer p) {
        super.stopSeenByPlayer(p);
        bed.stopSeenBy(p);
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        bed.addedToLevel();
    }

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        bed.removedFromLevel();
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        if (bikeId != null) out.store("bike", UUIDUtil.CODEC, bikeId);
        out.putBoolean("standing", standing());
        // (whose and where too: a copy of this entity, or this one in another level, has no claim to the plot)
        out.putInt("plot", bed.plot());
        out.store("plot_of", UUIDUtil.CODEC, getUUID());
        out.store("plot_in", Level.RESOURCE_KEY_CODEC, level().dimension());
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        bikeId = in.read("bike", UUIDUtil.CODEC).orElse(null);
        entityData.set(DATA_STANDING, in.getBooleanOr("standing", false));
        boolean its = in.read("plot_of", UUIDUtil.CODEC).filter(getUUID()::equals).isPresent() && in.read("plot_in", Level.RESOURCE_KEY_CODEC).filter(level().dimension()::equals).isPresent();
        bed.had(its ? in.getIntOr("plot", -1) : -1);
    }
}
