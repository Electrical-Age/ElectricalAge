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
 * seat holding its chains.
 */
public final class RiderPose {
    private RiderPose() {
    }

    public static final ContextKey<Float> CRANK = new ContextKey<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "bike_crank"));
    /** Set on a player sitting on a quadcopter's swing. */
    public static final ContextKey<Boolean> SWING = new ContextKey<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "quad_swing"));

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
        state.setRenderData(SWING, avatar.getVehicle() instanceof mods.eln.quad.Quadcopter ? Boolean.TRUE : null);
    }

    /**
     * On the quadcopter's swing: the legs hang forward and down off the seat, and the hands hold the chains overhead
     * (they hang 5.5 px either side of the middle, where the shoulders are 5 px out: the arms go up and out a little).
     */
    static final float SWING_LEGS = -1.0f, SWING_ARMS = Mth.PI - 0.05f, SWING_OUT = 0.05f;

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

    public static void apply(HumanoidModel<?> m, HumanoidRenderState state) {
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
