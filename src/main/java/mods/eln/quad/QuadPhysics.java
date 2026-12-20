package mods.eln.quad;

/**
 * The quadcopter's flying rules, apart from Minecraft (unit-tested; Quadcopter applies them each tick on the side that
 * moves it). Baughn 2026-12-20: "effectively creative flight" with quadcopter behaviour, flown like a DJI drone in three
 * modes: Normal (proportional: the keys set the velocity, let go and it brakes to a hover where it is), Sport (the same,
 * faster) and Cruise (the keys move the speeds it holds; let go and it keeps them). Speeds are in blocks per second,
 * in the heading's frame (forward, right, up); the copter accelerates toward its target at a limited rate, and that
 * acceleration is what tilts it.
 */
public final class QuadPhysics {
    public enum Mode {
        NORMAL, SPORT, CRUISE;

        public Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** Top horizontal speeds (b/s): Normal and Cruise 12, Sport 18 (Baughn: faster than the bike, below elytras). */
    public static volatile double VMAX_NORMAL = 12, VMAX_SPORT = 18;
    /** Top climb and sink speed (b/s). */
    public static volatile double CLIMB = 5;
    /** Acceleration toward the target (b/s^2): Normal, Sport. */
    public static volatile double ACCEL_NORMAL = 8, ACCEL_SPORT = 14;
    /** Cruise: how fast a held key moves the held speed (b/s per s). */
    public static final double CRUISE_STEP = 6;
    /** Heading: how fast it swings round to where the rider looks (degrees per second). */
    public static volatile double TURN = 120;
    /** Tilt for the picture: atan(accel / g), at most this (degrees). */
    public static final double MAX_TILT = 25, G = 9.8;
    public static final double DT = 0.05;

    /** Velocity now (b/s, heading frame: forward, right, up). */
    public double fwd, right, up;
    /** Cruise: the speeds it holds (b/s, heading frame). */
    public double holdFwd, holdRight, holdUp;
    /** The last tick's acceleration (b/s^2, heading frame), for the tilt. */
    public double accFwd, accRight;

    public void reset() {
        fwd = right = up = holdFwd = holdRight = holdUp = accFwd = accRight = 0;
    }

    /** Top horizontal speed in a mode, at power p (0..1). */
    public static double vmax(Mode m, double p) {
        return (m == Mode.SPORT ? VMAX_SPORT : VMAX_NORMAL) * p;
    }

    /**
     * The most it can climb at power p (b/s): full climb at full power, nothing at half (it hovers), sinking below that,
     * at most CLIMB (Baughn: a fouled engine sputters and loses power, so it may not hold its height).
     */
    public static double climbMax(double p) {
        return CLIMB * Math.max(-1, Math.min(1, 2 * p - 1));
    }

    /**
     * One tick of flight: keys (forward -1..1, right -1..1, up -1..1), the mode, and the engine's power 0..1. Returns
     * nothing; fwd, right, up are the new velocity.
     */
    public void step(double inFwd, double inRight, double inUp, Mode mode, double p) {
        p = Math.max(0, Math.min(1, p));
        double vmax = vmax(mode, p), acc = (mode == Mode.SPORT ? ACCEL_SPORT : ACCEL_NORMAL) * Math.max(p, 0.25);
        double tf, tr, tu;
        if (mode == Mode.CRUISE) {
            holdFwd = clamp(holdFwd + inFwd * CRUISE_STEP * DT, vmax);
            holdRight = clamp(holdRight + inRight * CRUISE_STEP * DT, vmax);
            holdUp = clamp(holdUp + inUp * CRUISE_STEP * DT, CLIMB);
            tf = holdFwd;
            tr = holdRight;
            tu = holdUp;
        } else {
            holdFwd = fwd;
            holdRight = right;
            holdUp = 0;
            // proportional: the keys' deflection is the speed (diagonals no faster than straight)
            double n = Math.hypot(inFwd, inRight);
            double k = n > 1 ? 1 / n : 1;
            tf = inFwd * k * vmax;
            tr = inRight * k * vmax;
            tu = inUp * CLIMB;
        }
        // what the engine can give: horizontal speed capped by power, climb by climbMax (below half power it sinks)
        double h = Math.hypot(tf, tr);
        if (h > vmax && h > 0) {
            tf *= vmax / h;
            tr *= vmax / h;
        }
        tu = Math.min(tu, climbMax(p));
        double f0 = fwd, r0 = right;
        // toward the target at the acceleration limit (one limit for the horizontal vector, so it brakes in a line)
        double df = tf - fwd, dr = tr - right, d = Math.hypot(df, dr), step = acc * DT;
        if (d > step) {
            df *= step / d;
            dr *= step / d;
        }
        fwd += df;
        right += dr;
        up += Math.max(-step, Math.min(step, tu - up));
        accFwd = (fwd - f0) / DT;
        accRight = (right - r0) / DT;
    }

    /** Engine off or dry: it keeps no speed of its own (Minecraft's gravity and drag take over). */
    public void unpowered() {
        reset();
    }

    /** The pitch (nose down positive) and roll (right side down positive) for the picture, degrees. */
    public double pitch() {
        return tilt(accFwd);
    }

    public double roll() {
        return tilt(accRight);
    }

    static double tilt(double a) {
        return Math.max(-MAX_TILT, Math.min(MAX_TILT, Math.toDegrees(Math.atan(a / G))));
    }

    /** The heading after a tick, turning from yaw toward look at TURN degrees per second (degrees, Minecraft's yaw). */
    public static float turn(float yaw, float look) {
        float d = wrap(look - yaw), max = (float) (TURN * DT);
        return yaw + Math.max(-max, Math.min(max, d));
    }

    static float wrap(float d) {
        d %= 360;
        if (d >= 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    static double clamp(double v, double max) {
        return Math.max(-max, Math.min(max, v));
    }

    /**
     * The fuel's draw (W of fuel heat): hovering at hoverWatts, Normal and Cruise up to 1.5x at full speed, Sport twice
     * Normal (Baughn: ~45 min of Normal flight on a bucket of gasoline; Sport burns more).
     */
    public static double fuelWatts(Mode mode, double speed, double hoverWatts) {
        double f = 1 + 0.5 * Math.min(1, speed / VMAX_NORMAL);
        return hoverWatts * (mode == Mode.SPORT ? 2 * f : f);
    }
}
