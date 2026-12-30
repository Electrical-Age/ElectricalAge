package mods.eln.client.entity;

import mods.eln.bike.ElectricBike;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.context.ContextKey;

/**
 * A player riding the electric bike sits on its saddle with feet on the pedals and hands on the grips (Baughn
 * 2026-10-28). The crank angle (ElectricBike.crank: it turns with the wheel, freewheeling while the bike slows) goes
 * into the player's render state through a NeoForge render-state modifier, so other players' riders pedal too;
 * HumanoidModelMixin calls apply after vanilla's setupAnim. The player model has no knees: each leg points from the hip
 * at its pedal, and when the pedal is nearer than a leg's length the hip rises by the difference so the foot still
 * meets it (within 2 px; at the bottom of the stroke the hip drops up to 1.5 px). Geometry from BikeModel and ElectricBike.SEAT_Y, in model pixels (y down, front toward -z), relative to
 * the hips.
 * <p>
 * On the quadcopter (Baughn 2026-12-20: a swing set, like children would play with) the player sits on the swing's
 * seat holding its chains. On the quad bike the driver sits astride with hands on the handlebars, a passenger behind them.
 */
public final class RiderPose {
    private RiderPose() {
    }

    public static final ContextKey<Float> CRANK = new ContextKey<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "bike_crank"));
    /** Set on a player sitting on a quadcopter's swing. */
    public static final ContextKey<Boolean> SWING = new ContextKey<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "quad_swing"));
    /** How the rider leans with a quadcopter's swing or a bike in a turn: {up x, y, z (world), the height it is about in the rider's frame}. */
    public static final ContextKey<float[]> TILT = new ContextKey<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "rider_tilt"));

    /** On a quad bike: its steering (degrees) for the driver, PASSENGER for whoever sits behind them. */
    public static final ContextKey<Float> QUAD = new ContextKey<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "quad_bike"));
    static final float PASSENGER = 1000;

    /** The bottom bracket below and ahead of the hips; crank length to the pedal; the grips from the shoulders. */
    static final float BB_DOWN = 10.8f, BB_AHEAD = 2.5f, CRANK_LEN = 3.5f, LEG = 12;
    /**
     * The upper body leans forward this much (radians) about the hips, and the hands go to the grips: 9.8 px below the
     * player's top and 9.3 px ahead of its origin (BikeModel's grips; Baughn: the hands should be on the handles).
     */
    static final float LEAN = 0.35f, GRIP_Y = 9.82f, GRIP_Z = -9.32f, HAND = 9.3f;

    /** The render-state modifier (players, AvatarRenderer): one on an ElectricBike carries its crank angle. */
    public static void extract(net.minecraft.world.entity.Entity avatar, HumanoidRenderState state) {
        if (avatar.getVehicle() instanceof ElectricBike b) {
            float a = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
            state.setRenderData(CRANK, Mth.lerp(a, b.crankO, b.crank));
        } else {
            state.setRenderData(CRANK, null);
        }
        Float quad = null;
        if (avatar.getVehicle() instanceof mods.eln.quadbike.QuadBike q)
            quad = q.getFirstPassenger() != avatar ? PASSENGER : Mth.lerp(net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false), q.steerO, q.steer);
        state.setRenderData(QUAD, quad);
        state.setRenderData(SWING, avatar.getVehicle() instanceof mods.eln.quad.Quadcopter ? Boolean.TRUE : null);
        float[] tilt = null;
        if (avatar.getVehicle() instanceof mods.eln.quad.Quadcopter q && (q.swing.back != 0 || q.swing.left != 0)) {
            // the rider leans with the swing: their up along the chains, from the seat to the bar
            float a = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
            double sb = Math.sin(Mth.lerp(a, q.swingBackO, (float) q.swing.back)), sl = Math.sin(Mth.lerp(a, q.swingLeftO, (float) q.swing.left));
            double c = Math.sqrt(Math.max(0, 1 - sb * sb - sl * sl));
            float yr = q.getYRot(a) * Mth.DEG_TO_RAD;
            double fx = -Mth.sin(yr), fz = Mth.cos(yr);
            tilt = new float[]{(float) (sb * fx - sl * fz), (float) c, (float) (sb * fz + sl * fx),
                (float) avatar.getVehicleAttachmentPoint(q).y};
        }
        if (avatar.getVehicle() instanceof ElectricBike b && (b.lean != 0 || b.leanO != 0)) {
            // with the bike, about the ground under its tyres (BikeRenderer.lean)
            float a = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
            float lean = Mth.lerp(a, b.leanO, b.lean) * Mth.DEG_TO_RAD, yr = b.getYRot(a) * Mth.DEG_TO_RAD;
            tilt = new float[]{-Mth.cos(yr) * Mth.sin(lean), Mth.cos(lean), -Mth.sin(yr) * Mth.sin(lean), (float) (b.getPosition(a).y - avatar.getPosition(a).y)};
        }
        state.setRenderData(TILT, tilt);
    }

    /** The rider states whose pose this frame leans (tiltPre pushed; tiltPost pops). */
    static final java.util.Set<Object> TILTED = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /**
     * Before a living entity is drawn (RenderLivingEvent.Pre, lowest priority, so nothing cancels it after us): a rider
     * leans with a swinging swing, about the seat, or with a bike in a turn, about the ground. The renderer's own pose comes inside this one.
     */
    public static void tiltPre(net.neoforged.neoforge.client.event.RenderLivingEvent.Pre<?, ?, ?> e) {
        if (!(e.getRenderState() instanceof HumanoidRenderState s)) return;
        float[] t = s.getRenderData(TILT);
        if (t == null) return;
        var pose = e.getPoseStack();
        pose.pushPose();
        pose.translate(0, t[3], 0);
        pose.mulPose(new org.joml.Matrix4f().rotation(new org.joml.Quaternionf().rotationTo(0, 1, 0, t[0], t[1], t[2])));
        pose.translate(0, -t[3], 0);
        TILTED.add(s);
    }

    public static void tiltPost(net.neoforged.neoforge.client.event.RenderLivingEvent.Post<?, ?, ?> e) {
        if (TILTED.remove(e.getRenderState())) e.getPoseStack().popPose();
    }

    /**
     * On the quadcopter's swing: the legs reach forward off the seat (nearly level, as vanilla's sitting legs: lower,
     * they went through the board), and the hands hold the chains overhead
     * (they hang 5.5 px either side of the middle, where the shoulders are 5 px out: the arms go up and out a little).
     */
    static final float SWING_LEGS = -1.4f, SWING_ARMS = Mth.PI - 0.05f, SWING_OUT = 0.05f;

    static void swing(HumanoidModel<?> m) {
        m.rightLeg.xRot = SWING_LEGS;
        m.leftLeg.xRot = SWING_LEGS;
        m.rightLeg.yRot = 0.1f;
        m.leftLeg.yRot = -0.1f;
        m.rightLeg.zRot = 0;
        m.leftLeg.zRot = 0;
        m.rightArm.xRot = SWING_ARMS;
        m.leftArm.xRot = SWING_ARMS;
        m.rightArm.yRot = 0;
        m.leftArm.yRot = 0;
        m.rightArm.zRot = -SWING_OUT;
        m.leftArm.zRot = SWING_OUT;
    }

    /**
     * Astride the quad bike: the driver's feet on the footwells (forward and out from the hips), a passenger's legs out past
     * the driver over the fenders.
     */
    static final float QUAD_LEGS = -0.72f, QUAD_OUT = 0.8f, REAR_LEGS = -1.35f, REAR_OUT = 0.85f, REAR_ARMS = 0.33f;

    static void quadBike(HumanoidModel<?> m, float steer) {
        boolean rear = steer == PASSENGER;
        m.rightLeg.xRot = m.leftLeg.xRot = rear ? REAR_LEGS : QUAD_LEGS;
        m.rightLeg.yRot = rear ? REAR_OUT : QUAD_OUT;
        m.leftLeg.yRot = -m.rightLeg.yRot;
        m.rightLeg.zRot = m.leftLeg.zRot = 0;
        if (rear) {   // (their arms back, clear of the driver)
            m.rightArm.xRot += REAR_ARMS;
            m.leftArm.xRot += REAR_ARMS;
            return;
        }
        // each hand to its grip, from the shoulder (10 px over the hips, 5 out), as the handlebars turn; a player's model is drawn at 15/16
        double hipY = (mods.eln.quadbike.QuadBike.SEAT_Y - 0.6) * 16 + 12 * 0.9375, hipZ = -mods.eln.quadbike.QuadBike.SEAT_Z * 16;
        double down = hipY / 0.9375 + 10 - mods.eln.quadbike.QuadBikeShape.BARS_Y / 0.9375, ahead = (hipZ - mods.eln.quadbike.QuadBikeShape.BARS_Z) / 0.9375;
        double turn = mods.eln.quadbike.QuadBikeShape.GRIP_X / 0.9375 * Mth.sin(steer * Mth.DEG_TO_RAD);
        m.rightArm.xRot = (float) -Math.atan2(ahead - turn, down);
        m.leftArm.xRot = (float) -Math.atan2(ahead + turn, down);
        m.rightArm.yRot = m.leftArm.yRot = 0;
        m.rightArm.zRot = 0.12f;
        m.leftArm.zRot = -0.12f;
    }

    public static void apply(HumanoidModel<?> m, HumanoidRenderState state) {
        Float quad = state.getRenderData(QUAD);
        if (quad != null) {
            quadBike(m, quad);
            return;
        }
        if (state.getRenderData(SWING) != null) {
            swing(m);
            return;
        }
        Float crank = state.getRenderData(CRANK);
        if (crank == null) return;
        // the bike's left crank (model -x) is under the rider's right leg (also -x); the other is half a turn on
        leg(m.rightLeg, crank, -1.9f);
        leg(m.leftLeg, crank + Mth.PI, 1.9f);
        // lean the body about the hips (its pivot is the neck: move the neck so the hips stay), the head with it
        float c = Mth.cos(LEAN), sn = Mth.sin(LEAN), neckY = 12 * (1 - c), neckZ = -12 * sn;
        m.body.xRot = LEAN;
        m.body.y = neckY;
        m.body.z = neckZ;
        m.head.y = neckY;
        m.head.z = neckZ;
        // the shoulders ride on the body; each arm points at its grip
        float shY = neckY + 2 * c, shZ = neckZ + 2 * sn;
        for (var arm : new net.minecraft.client.model.geom.ModelPart[]{m.rightArm, m.leftArm}) {
            arm.y = shY;
            arm.z = shZ;
            arm.xRot = (float) Math.atan2(GRIP_Z - shZ, GRIP_Y - shY);
            arm.yRot = 0;
            arm.zRot = arm == m.rightArm ? 0.08f : -0.08f;   // (out a little to the grips)
        }
    }

    static void leg(net.minecraft.client.model.geom.ModelPart leg, float angle, float x) {
        // pedal relative to the hip: the crank turned about x (as BikeModel turns it)
        float dy = BB_DOWN + CRANK_LEN * Mth.cos(angle), dz = -BB_AHEAD + CRANK_LEN * Mth.sin(angle);
        float d = Mth.sqrt(dy * dy + dz * dz);
        // no knee: the hip comes up (or down a little at the bottom) instead; the foot then misses its pedal by under 2 px
        float lift = Math.max(-1.5f, Math.min(4, LEG - d));
        leg.xRot = (float) Math.atan2(dz, dy);
        leg.yRot = 0;
        leg.zRot = 0;
        leg.x = x;
        leg.y = 12 - lift;
    }
}
