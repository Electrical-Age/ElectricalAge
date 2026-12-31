package mods.eln.trailer;

import mods.eln.vehicle.PaintPick;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * What the game knows of the trailer's model (mods.eln.cad.models.TrailerParts in src/cadmodels makes it, model trailer;
 * TrailerShapeTest holds the two together), in px about the deck's middle: x to the right, y up from the ground, the front toward -z.
 */
public final class TrailerShape {
    private TrailerShape() {
    }

    /** The deck's top; the wheels' radius (the trailer tilts about their axle's height), the hubs from the middle; the coupler. */
    public static final float TOP = 16, R = 6, AXLE_Z = 7, WHEEL_X = 21.2f, HITCH_Y = 11, HITCH_Z = -54;
    /** The front right leg's pivot, its length, and its foot's radius. */
    public static final float LEG_X = 13.5f, LEG_Y = 10.6f, LEG_Z = -1.5f, LEG = 28, FOOT = 1.6f;
    /** The lowest of the frame over the ground (the beams' underside), where ground may stick up under a parked trailer. */
    public static final float CLEARANCE = 9;
    /** How far a leg reaches below the ground its wheels stand on (px), not quite upright. */
    public static final float LEG_REACH = 17;

    /** What a click can hit: the drawbar (hitching), the parts that take paint (their dye group), or the rest of it. */
    public static final int HITCH = 10, BODY = 11, SKIRTS = 0, BOARD = 1;

    /** The dye group a part's solids are in (the part's name), -1: unpainted. */
    public static int group(String part) {
        return part.equals("panels") ? SKIRTS : part.equals("board") ? BOARD : -1;
    }

    /** {what, x0, y0, z0, x1, y1, z1}, px. The deck's top isn't among them: what stands there is clicked, and its floor. */
    static final List<double[]> BOXES = List.of(
        new double[]{HITCH, -3.5, 9.5, -56, 3.5, 15, -47}, new double[]{HITCH, -11, 10.5, -47, 11, 14, -35.7},
        new double[]{BOARD, -23.4, 17, -35.6, 23.4, 31.2, -32.8}, new double[]{BODY, -23.4, 10.6, -35.6, 23.4, 17, -32.2},
        new double[]{SKIRTS, -24.7, 8.2, -32, -23, 13.6, -14.4}, new double[]{SKIRTS, 23, 8.2, -32, 24.7, 13.6, -14.4},
        new double[]{SKIRTS, -24.7, 8.2, 14.4, -23, 13.6, 32}, new double[]{SKIRTS, 23, 8.2, 14.4, 24.7, 13.6, 32},
        new double[]{BODY, -24.2, 0, -13.2, -18.2, 13.6, 13.2}, new double[]{BODY, 18.2, 0, -13.2, 24.2, 13.6, 13.2},
        new double[]{BODY, -24, 11.6, -32, 24, 15.7, 32}, new double[]{BODY, -23.4, 9.6, 32, 23.4, 15.9, 34.5});

    /** What a look ray meets first, or -1, and how far along it (blocks). */
    public record Hit(int what, double at) {
    }

    /** eye: from the trailer's own place; look: a unit vector, both in the world; the trailer facing yaw and tilted by pitch (the game's: nose down positive). */
    public static Hit pick(Vec3 eye, Vec3 look, float yaw, float pitch) {
        double[] o = inFrame(eye.subtract(0, R / 16, 0), yaw, pitch), r = inFrame(look, yaw, pitch);
        o[1] += R / 16;
        Hit best = new Hit(-1, Double.MAX_VALUE);
        for (double[] b : BOXES) {
            double t = PaintPick.enters(o, r, new double[]{b[0], b[1] / 16, b[2] / 16, b[3] / 16, b[4] / 16, b[5] / 16, b[6] / 16});
            if (t >= 0 && t < best.at) best = new Hit((int) b[0], t);
        }
        return best;
    }

    /** A world vector in the model's frame: right, up, back. */
    private static double[] inFrame(Vec3 v, float yaw, float pitch) {
        double[] f = PaintPick.inFrame(v, yaw);   // (left, up, forward)
        double a = Math.toRadians(pitch), up = f[1] * Math.cos(a) + f[2] * Math.sin(a), ahead = f[2] * Math.cos(a) - f[1] * Math.sin(a);
        return new double[]{-f[0], up, -ahead};
    }

    /** How far a leg swings down (degrees from lying along the frame) for its foot to stand this far below the trailer's own ground (px). */
    public static float swing(float below) {
        return (float) Math.toDegrees(Math.asin(Math.clamp((LEG_Y - FOOT + below) / LEG, 0, 1)));
    }
}
