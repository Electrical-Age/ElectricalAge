package mods.eln.vehicle;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Which painted part of a vehicle a player's look ray meets first (RiddenVehicle.paintGroupAt), in the vehicle's own frame. */
public final class PaintPick {
    private PaintPick() {
    }

    /** How far a dye reaches along the look ray (blocks): a player's entity interaction range and a little. */
    public static final double REACH = 4.5;

    /** A world vector in the frame of a vehicle facing yaw (degrees): side, up, forward. */
    public static double[] inFrame(Vec3 v, float yaw) {
        float yr = yaw * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yr), fz = Mth.cos(yr);   // forward; side is (fz, -fx)
        return new double[]{v.x * fz - v.z * fx, v.y, v.x * fx + v.z * fz};
    }

    /**
     * The group of the box the ray from o along the unit vector r enters first within REACH, or -1. A box is {group, lo x,
     * y, z, hi x, y, z}, in blocks and in the ray's frame.
     */
    public static int first(double[] o, double[] r, Iterable<double[]> boxes) {
        int best = -1;
        double bestT = Double.MAX_VALUE;
        for (double[] b : boxes) {
            double t = enters(o, r, b);
            if (t >= 0 && t <= REACH && t < bestT) {
                bestT = t;
                best = (int) b[0];
            }
        }
        return best;
    }

    /** Slab test: the distance along r where the ray from o enters the box, or -1 if it misses. */
    public static double enters(double[] o, double[] r, double[] box) {
        double t0 = 0, t1 = 16;
        for (int i = 0; i < 3; i++) {
            double lo = box[i + 1], hi = box[i + 4];
            if (Math.abs(r[i]) < 1e-9) {
                if (o[i] < lo || o[i] > hi) return -1;
                continue;
            }
            double a = (lo - o[i]) / r[i], b = (hi - o[i]) / r[i];
            t0 = Math.max(t0, Math.min(a, b));
            t1 = Math.min(t1, Math.max(a, b));
            if (t0 > t1) return -1;
        }
        return t0;
    }
}
