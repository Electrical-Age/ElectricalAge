package mods.eln.quad;

import mods.eln.misc.Utils;

/**
 * The quadcopter's flight, apart from Minecraft (unit-tested; Quadcopter applies it each tick on the side that moves
 * it). Baughn 2026-12-20: "effectively creative flight" with quadcopter behaviour, flown like a DJI drone in three modes:
 * Normal (the keys set the velocity, let go and it brakes to a hover where it is), Sport (the same, faster) and Cruise
 * (the keys move the speeds it holds; let go and it keeps them).
 * <p>
 * Baughn (later, 2026-12-20): a one-per-player entity can use real quadcopter math. So it moves as one does: the rotors
 * push along the frame's up axis, and nothing else pushes it. To move it tilts, the tilt following the command with a
 * lag (TILT_LAG); horizontal thrust minus air drag (k v|v|) accelerates it, and the drag sets Sport's top speed. Thrust
 * is one budget, up to TW times its weight at full power: holding height comes first, tilting gets the rest, so a weak
 * engine loses its dash and climb before its hover, and below half power it sinks. The keys still command a velocity
 * (a velocity controller picks the tilt and thrust), so it flies as before. Speeds are blocks (metres) per second, in
 * the heading's frame (forward, right, up).
 */
public final class QuadPhysics {
    public enum Mode {
        NORMAL, SPORT, CRUISE;

        public Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public static final double G = 9.81, DT = 0.05;
    /** Top horizontal speeds (b/s): Normal and Cruise 12 (the controller's limit), Sport 18 (where drag balances the most tilt). */
    public static final double VMAX_NORMAL = 12, VMAX_SPORT = 18;
    /** The most tilt it uses (degrees): Normal and Cruise, Sport (DJI's modes differ by this). */
    public static final double TILT_NORMAL = 35, TILT_SPORT = 45;
    /** Air drag (per block): k v|v| b/s^2, so Sport's full tilt holds 18 b/s (g tan 45 = k 18^2). */
    public static final double DRAG = G * Math.tan(Math.toRadians(TILT_SPORT)) / (VMAX_SPORT * VMAX_SPORT);
    /** Thrust at full power over its weight (a drone's usual 2: half power just hovers). */
    public static final double TW = 2;
    /** Top climb and sink speed the controller asks for (b/s). */
    public static final double CLIMB = 5;
    /** Cruise: how fast a held key moves the held speed (b/s per s). */
    public static final double CRUISE_STEP = 6;
    /** Heading: how fast it swings round to where the rider looks (degrees per second). */
    public static final double TURN = 120;
    /** The tilt's lag behind the command (s): a frame and motors this size. */
    public static final double TILT_LAG = 0.15;
    /** The velocity controller's gains (1/s): horizontal, vertical. */
    public static final double KV = 3, KU = 4;
    /**
     * The tilt it keeps for steering when climbing takes all the thrust (degrees; only from what's left over after
     * hovering), and the least vertical thrust while it sinks (of its weight): a jump or a dive in a dash still lets it
     * brake.
     */
    public static final double STEER_TILT = 10, MIN_LIFT = 0.5;
    /** The most tilt anyone sees drawn (degrees): past Sport's own, for a hard turn or a knock. */
    public static final double DRAWN_TILT = 60;

    /** Velocity now (b/s, heading frame: forward, right, up). */
    public double fwd, right, up;
    /** Cruise: the speeds it holds (b/s, heading frame). */
    public double holdFwd, holdRight, holdUp;
    /** The frame's tilt now, as the up axis' lean (tangent of the angle; forward = nose down, right = right side down). */
    public double tiltFwd, tiltRight;
    /** The last tick's turn (radians per second, right positive), for the controller's pull into it. */
    public double turnRate;

    public void reset() {
        fwd = right = up = holdFwd = holdRight = holdUp = tiltFwd = tiltRight = turnRate = 0;
    }

    /** The air drag's deceleration at speed v (b/s^2, signed with v). */
    public static double drag(double v) {
        return DRAG * v * Math.abs(v);
    }

    /** Top horizontal speed the controller asks for in a mode. */
    public static double vmax(Mode m) {
        return m == Mode.SPORT ? VMAX_SPORT : VMAX_NORMAL;
    }

    static double maxTilt(Mode m) {
        return Math.tan(Math.toRadians(m == Mode.SPORT ? TILT_SPORT : TILT_NORMAL));
    }

    /**
     * One tick of flight: keys (forward -1..1, right -1..1, up -1..1), the mode, and the engine's power 0..1 (fouling and
     * sputter lower it). fwd, right, up are the new velocity; tiltFwd, tiltRight the frame's tilt.
     */
    public void step(double inFwd, double inRight, double inUp, Mode mode, double p) {
        p = Utils.limit(Utils.finiteOr(p, 0), 0, 1);
        double vmax = vmax(mode), tf, tr, tu;
        if (mode == Mode.CRUISE) {
            holdFwd = Utils.limit(holdFwd + inFwd * CRUISE_STEP * DT, -vmax, vmax);
            holdRight = Utils.limit(holdRight + inRight * CRUISE_STEP * DT, -vmax, vmax);
            holdUp = Utils.limit(holdUp + inUp * CRUISE_STEP * DT, -CLIMB, CLIMB);
            double h = Math.hypot(holdFwd, holdRight);
            if (h > vmax) {
                holdFwd *= vmax / h;
                holdRight *= vmax / h;
            }
            tf = holdFwd;
            tr = holdRight;
            tu = holdUp;
        } else {
            holdFwd = fwd;
            holdRight = right;
            holdUp = 0;
            // the keys' deflection is the speed (diagonals no faster than straight)
            double n = Math.hypot(inFwd, inRight);
            double k = n > 1 ? 1 / n : 1;
            tf = inFwd * k * vmax;
            tr = inRight * k * vmax;
            tu = inUp * CLIMB;
        }
        // the controller: the acceleration it wants (drag fed forward); vertical first, then the tilt for the rest
        // (and the last turn's swing of the velocity: a turn's pull inward, so it banks into a turn without sliding wide)
        double af = KV * (tf - fwd) + drag(fwd) - turnRate * right, ar = KV * (tr - right) + drag(right) + turnRate * fwd;
        double tMax = TW * G * p;
        double steer = Math.min(Math.tan(Math.toRadians(STEER_TILT)) * G, Math.sqrt(Math.max(0, tMax * tMax - G * G)));
        double av = Utils.limit(G + KU * (tu - up) + drag(up), Math.min(MIN_LIFT * G, tMax), Math.sqrt(tMax * tMax - steer * steer));
        // (the tilt is horizontal over vertical thrust; with little vertical thrust it is reckoned on half a weight)
        double vref = Math.max(av, 0.5 * G);
        double ahMax = Math.min(Math.sqrt(Math.max(0, tMax * tMax - av * av)), maxTilt(mode) * vref);
        double ah = Math.hypot(af, ar);
        if (ah > ahMax) {
            af *= ahMax / ah;
            ar *= ahMax / ah;
        }
        // the frame tilts toward that with a lag
        double lag = 1 - Math.exp(-DT / TILT_LAG);
        tiltFwd += (af / vref - tiltFwd) * lag;
        tiltRight += (ar / vref - tiltRight) * lag;
        // thrust along the frame's up axis: as much as the vertical wants at this tilt, within the budget
        double lean = Math.sqrt(1 + tiltFwd * tiltFwd + tiltRight * tiltRight);
        double vert = Math.min(av * lean, tMax) / lean;
        fwd += (vert * tiltFwd - drag(fwd)) * DT;
        right += (vert * tiltRight - drag(right)) * DT;
        up += (vert - G - drag(up)) * DT;
    }

    /**
     * The heading turned by dYaw degrees (Minecraft's yaw, clockwise from above): the velocity keeps its direction in
     * the world, so the controller has to bank to carry it round (a fast turn swings wide). The tilt and Cruise's
     * held speeds belong to the frame, so they turn with it.
     */
    public void turnBy(double dYaw) {
        double a = Math.toRadians(dYaw), c = Math.cos(a), s = Math.sin(a);
        turnRate = a / DT;
        double f = fwd, r = right;
        fwd = f * c + r * s;
        right = r * c - f * s;
    }

    /** Engine off or dry: it keeps no speed of its own (Minecraft's gravity and drag take over). */
    public void unpowered() {
        reset();
    }

    /** The frame's pitch (nose down positive) and roll (right side down positive), degrees. */
    public double pitch() {
        return Math.toDegrees(Math.atan(tiltFwd));
    }

    public double roll() {
        return Math.toDegrees(Math.atan(tiltRight));
    }

    /**
     * The tilt that gives this acceleration at this speed in level flight (degrees; a heading-frame axis): for anyone
     * who sees it fly, from how it moved. Drag included, so at top speed it stays tilted.
     */
    public static double tilt(double accel, double speed) {
        return Utils.limit(Math.toDegrees(Math.atan((accel + drag(speed)) / G)), -DRAWN_TILT, DRAWN_TILT);
    }

    /** The heading after a tick, turning from yaw toward look at TURN degrees per second (degrees, Minecraft's yaw). */
    public static float turn(float yaw, float look) {
        float d = net.minecraft.util.Mth.wrapDegrees(look - yaw), max = (float) (TURN * DT);
        return yaw + Utils.limit(d, -max, max);
    }

    // ---------------------------------------------------------------- the rotors' power (fuel)

    /** Induced velocity in a hover at its weight (b/s; sets the disk loading), and the blades' drag as a share of it. */
    static final double VH = 10, PROFILE = 0.25;
    /** Blade tip speed (b/s), for the blades' drag rising with forward speed. */
    static final double TIP = 150;

    /**
     * The rotors' power over the power to hover (momentum theory). Induced power is the thrust times the air it pushes
     * through the disks: less in forward flight, which brings fresh air (Glauert), more in a climb. Then the blades'
     * own drag, and pushing the frame through the air. Level at speed v (b/s), climbing at vc (b/s, negative sinking),
     * thrust n times the weight. Sinking saves power down to a floor (a real rotor's vortex ring isn't modelled). The
     * climb is taken within +-CLIMB, where the induced velocity's iteration settles.
     */
    public static double powerRatio(double v, double vc, double n) {
        v = Math.abs(Utils.finiteOr(v, 0));
        vc = Utils.limit(Utils.finiteOr(vc, 0), -CLIMB, CLIMB);
        n = Utils.finiteOr(n, 1);
        double vi = VH;
        for (int i = 0; i < 40; i++) {
            double next = n * VH * VH / Math.max(1e-3, Math.hypot(v, vc + vi));
            vi = 0.5 * (vi + Math.min(next, 4 * VH));
        }
        double induced = n * Math.max(0.2 * VH, vi + vc) / VH;
        double profile = PROFILE * (1 + 4.65 * (v / TIP) * (v / TIP));
        double parasitic = DRAG * v * v * v / (G * VH);
        return (induced + profile + parasitic) / (1 + PROFILE);
    }

    /** Thrust over weight in steady level flight at speed v: weight and drag. */
    public static double levelThrust(double v) {
        return Math.hypot(1, drag(v) / G);
    }

    /**
     * The fuel's draw (W of fuel heat) at ground speed v and climb vc (b/s): hoverWatts times the rotors' power ratio
     * (Baughn: ~45 min hovering on a bucket of gasoline). Sport burns more only by flying faster.
     */
    public static double fuelWatts(double v, double vc, double hoverWatts) {
        return hoverWatts * powerRatio(v, vc, levelThrust(v));
    }
}
