package mods.eln.quad;

import mods.eln.misc.Utils;

/**
 * The swing under the quadcopter as a damped pendulum (Baughn 2026-12-20: it should have inertia and damped swing
 * physics, and moving fast the air resistance keeps it from hanging straight down even in a steady state, both side
 * to side and especially fore and aft). Two angles from plumb, each a pendulum of its own driven by its pivot's motion
 * (the swing bar, carried by the copter): back is the seat behind the bar (it trails when the copter speeds up or flies
 * forward), left is the seat left of it (it trails when the copter goes right). Per axis,
 * θ'' = (a cos θ - g' sin θ + D cos θ) / L - c θ', with a the bar's acceleration along that axis, g' gravity plus the
 * bar's upward acceleration, and D = k v|v| the rider's drag. Steady at speed v the swing hangs back at tan θ = k v² / g.
 * Every side runs it from the copter's own motion (the server too, for where the rider sits), so no sync is needed.
 */
public final class QuadSwing {
    /** Gravity (b/s²: a block is a metre here, so the swing's period is a real swing's, 2.3 s). */
    public static final double G = 9.81;
    /** The pendulum: from the bar to the seat (blocks). */
    public static final double L = 2 * QuadShape.LINK / 16;
    /** Drag (per block) fore and aft: hanging back 25° at 12 b/s (Normal's top speed), 46° at 18 (Sport's). */
    public static final double DRAG = G * Math.tan(Math.toRadians(25)) / (12 * 12);
    /** Side on, the rider shows less of themself to the wind. */
    public static final double SIDE_DRAG = 0.7 * DRAG;
    /** Damping (per second): a push dies to half in about two swings. */
    public static final double DAMPING = 0.6;
    /** The most it swings out (radians): short of the seat meeting the skids. */
    public static final double MAX = Math.toRadians(70);
    static final int SUBSTEPS = 4;

    /** Angles from plumb (radians) and their rates (rad/s): seat back of the bar, seat left of it. */
    public double back, left, backRate, leftRate;

    public void reset() {
        back = left = backRate = leftRate = 0;
    }

    /**
     * One tick (dt s) with the bar's velocity (forward, right; b/s) and acceleration (forward, right, up; b/s²) in the
     * copter's heading frame.
     */
    public void step(double vFwd, double vRight, double aFwd, double aRight, double aUp, double dt) {
        double g = Math.max(1, G + aUp), h = dt / SUBSTEPS;
        for (int i = 0; i < SUBSTEPS; i++) {
            backRate += h * accel(back, backRate, aFwd, DRAG * vFwd * Math.abs(vFwd), g);
            back = Utils.finiteOr(back + h * backRate, 0);
            leftRate += h * accel(left, leftRate, aRight, SIDE_DRAG * vRight * Math.abs(vRight), g);
            left = Utils.finiteOr(left + h * leftRate, 0);
            if (Math.abs(back) > MAX) {
                back = Math.copySign(MAX, back);
                backRate = 0;
            }
            if (Math.abs(left) > MAX) {
                left = Math.copySign(MAX, left);
                leftRate = 0;
            }
        }
    }

    static double accel(double th, double rate, double a, double drag, double g) {
        return ((a + drag) * Math.cos(th) - g * Math.sin(th)) / L - DAMPING * rate;
    }

    /**
     * Where the seat's top is from the bar (blocks: forward, right, up) at these angles. The two angles tilt the chains
     * fore-aft and sideways; the seat stays a pendulum's length from the bar.
     */
    public static double[] seat(double back, double left) {
        double sb = Math.sin(back), sl = Math.sin(left);
        return new double[]{-L * sb, -L * sl, -L * Math.sqrt(Math.max(0, 1 - sb * sb - sl * sl))};
    }

    /** The steady fore-aft angle at a forward speed (radians): tan θ = k v² / g. */
    public static double steadyBack(double vFwd) {
        return Math.atan(DRAG * vFwd * Math.abs(vFwd) / G);
    }
}
