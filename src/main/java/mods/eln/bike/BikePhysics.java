package mods.eln.bike;

/**
 * The electric bike's riding rules, apart from Minecraft (unit-tested; ElectricBike applies them each tick on the side
 * that moves it). Baughn 2026-10-28: about an average horse on battery, a little faster than running without; speed is
 * the rider's input averaged over 2.5 s, so it rolls up and coasts down like a bicycle; half-block steps and stairs
 * ride, a full block stops you; a charged jump clears a little over one block. The tunables are EA config
 * ([bike] in eln-synced.toml, ElnConfig: the server's values reach the rider's client, which does the moving); the
 * values here are the defaults.
 */
public final class BikePhysics {
    /** Ticks of input averaged into the speed (2.5 s: Baughn's 2-3 s). */
    public static volatile int AVERAGE_TICKS = 50;
    /** Top speeds in blocks per tick: on battery 9.5 b/s (an average horse); pedalling 6.6 b/s (sprinting is 5.6). */
    public static volatile double VMAX_POWERED = 0.475, VMAX_PEDALLING = 0.33;
    /** Backing up (S held from a standstill): walking it backwards, 1 b/s. */
    public static final double REVERSE = 0.05;
    /** A living entity's fall: gravity per tick, then drag. */
    public static final double GRAVITY = 0.08, AIR_DRAG = 0.98;
    /**
     * Half slabs, stairs, snow layers ride; a full block doesn't. Counted from where the bike stands, so 0.13 over the
     * half block lets it ride a slab from a floor that sits low: a dirt path or farmland 1/16, mud or soul sand 1/8.
     */
    public static volatile float STEP_HEIGHT = 0.63f;
    /** Running into something at more than 3 b/s throws you off (Baughn: a full-block step; walls too, by default). */
    public static volatile double CRASH_SPEED = 0.15;
    /** Upward speed of a full-charge jump: peaks a little over one block (BikePhysicsTest computes it). */
    public static volatile double JUMP_VY = 0.43;
    /** How fast the bike swings round to where the rider looks, degrees per tick. */
    public static volatile float TURN_PER_TICK = 12;
    /** ...and at the powered top speed (Baughn: steering slows with speed); in between, linear in speed. */
    public static volatile float TURN_AT_TOP = 5;
    /** The motor at full speed, W (a Portable Battery's 100 W discharge: ~7 min on one, ~20 on a pack). */
    public static volatile double MOTOR_WATTS = 100;
    /** The front lamp's draw, W (Baughn 2026-10-29: like EA's flashlight). */
    public static volatile double LAMP_WATTS = 20;

    private float[] inputs = new float[AVERAGE_TICKS];
    private int next;
    private double sum;

    /** Add this tick's input (W = 1, S = -1, nothing = 0) and return the average over the last AVERAGE_TICKS. */
    public double input(float in) {
        if (inputs.length != AVERAGE_TICKS) {   // (the window was reconfigured)
            inputs = new float[AVERAGE_TICKS];
            reset();
        }
        in = Math.max(-1, Math.min(1, in));
        sum += in - inputs[next];
        inputs[next] = in;
        next = (next + 1) % inputs.length;
        if (next == 0) {   // (no drift from float sums)
            sum = 0;
            for (float f : inputs) sum += f;
        }
        return average();
    }

    public double average() {
        return sum / inputs.length;
    }

    /** Forget the input (dismounted, crashed). */
    public void reset() {
        java.util.Arrays.fill(inputs, 0);
        sum = 0;
        next = 0;
    }

    /** This tick's speed along the bike's heading (b/t) for this tick's input: the average times the top speed. */
    public double speed(float in, boolean powered) {
        return speedFor(input(in), in, powered);
    }

    /** Speed for an input average a: forward a * vmax; held back past zero, it backs up slowly. */
    public static double speedFor(double a, float in, boolean powered) {
        return speedFor(a, in, powered ? VMAX_POWERED : VMAX_PEDALLING, REVERSE);
    }

    /** speedFor with a vehicle's own top speeds, ahead and backwards (b/t). */
    public static double speedFor(double a, float in, double vmax, double reverse) {
        if (a > 0) return Math.min(1, a) * vmax;
        return in < 0 ? -reverse * Math.min(1, -a / 0.2) : 0;
    }

    /** Upward speed for a charged jump (scale 0..1 from the jump bar). */
    public static double jumpVelocity(float scale) {
        return jumpVelocity(scale, JUMP_VY);
    }

    /** Upward speed for a charged jump with a full-charge speed of vy. */
    public static double jumpVelocity(float scale, double vy) {
        return vy * Math.max(0, Math.min(1, scale));
    }

    /** The height a jump at vy reaches, falling as the bike does (move, then gravity and drag). */
    public static double jumpPeak(double vy) {
        double y = 0, peak = 0;
        for (int i = 0; i < 200 && (vy > 0 || y > 0); i++) {
            y += vy;
            peak = Math.max(peak, y);
            vy = (vy - GRAVITY) * AIR_DRAG;
        }
        return peak;
    }

    /** The upward speed whose jump peaks at height h (blocks): jumpPeak inverted, for the config's jump height. */
    public static double velocityForPeak(double h) {
        double lo = 0, hi = 3;
        for (int i = 0; i < 60; i++) {
            double mid = (lo + hi) / 2;
            if (jumpPeak(mid) < h) lo = mid;
            else hi = mid;
        }
        return (lo + hi) / 2;
    }

    /** How far a bike leans at most (degrees), and how fast it gets there (a share a tick): slower on a bike someone else rides, whose motion arrives uneven. */
    static final float MAX_LEAN = 28, LEAN_RATE = 0.2f, LEAN_RATE_SEEN = 0.08f;

    /**
     * The lean into a turn (degrees, right positive) a tick on from was: toward where the weight and the turn's pull meet along
     * the wheels, going this fast ahead (b/t) and turning this much to the right (degrees a tick). Only drawn: Baughn
     * 2026-12-30.
     */
    public static float lean(float was, double along, double turned, boolean own) {
        double pull = along * 20 * Math.toRadians(turned) * 20 / 9.81;
        float want = (float) Math.clamp(Math.toDegrees(Math.atan(pull)), -MAX_LEAN, MAX_LEAN);
        float now = was + (own ? LEAN_RATE : LEAN_RATE_SEEN) * (want - was);
        return want == 0 && Math.abs(now) < 0.05f ? 0 : now;
    }

    /**
     * A leaning bike's tilt about the line of sight (degrees, clockwise positive), looking this far to the right of its
     * heading and this far down (degrees): all of it ahead, none sideways or straight down, the other way round looking back.
     */
    public static float viewRoll(float lean, float lookRight, float lookDown) {
        return lean * (float) (Math.cos(Math.toRadians(lookRight)) * Math.cos(Math.toRadians(lookDown)));
    }

    /** The heading after a tick of turning toward target (degrees), at a standstill's rate. */
    public static float turn(float yaw, float target) {
        return turn(yaw, target, 0);
    }

    /** How fast it can turn at speed v (b/t), degrees per tick: TURN_PER_TICK standing, TURN_AT_TOP at top speed and above. */
    public static float turnRate(double v) {
        float f = (float) Math.min(1, Math.abs(v) / VMAX_POWERED);
        return TURN_PER_TICK + (TURN_AT_TOP - TURN_PER_TICK) * f;
    }

    /** The heading after a tick of turning toward target at speed v (b/t). */
    public static float turn(float yaw, float target, double v) {
        float d = wrap(target - yaw), r = turnRate(v);
        return yaw + Math.max(-r, Math.min(r, d));
    }

    static float wrap(float deg) {
        deg %= 360;
        if (deg >= 180) deg -= 360;
        if (deg < -180) deg += 360;
        return deg;
    }

    /** The motor's draw at speed v (b/t): MOTOR_WATTS at full speed, falling with the square of speed. */
    public static double motorWatts(double v) {
        return motorWatts(v, MOTOR_WATTS);
    }

    /** The draw at speed v of a motor of full the given watts at full speed. */
    public static double motorWatts(double v, double full) {
        double f = Math.min(1, Math.abs(v) / VMAX_POWERED);
        return full * f * f;
    }

    /** Whether running into something at horizontal speed v (b/t) throws the rider off. */
    public static boolean crashes(double v) {
        return Math.abs(v) > CRASH_SPEED;
    }

    /**
     * Whether a tick that ran into something throws the rider off: it was meant to go forward b/t along its heading,
     * went along, and is on the ground after the move. What counts is the speed lost along the heading, so brushing a
     * wall or a tree with the side of the bike doesn't throw you (only the part of the speed into it is lost), while
     * riding into it head-on does. In the air nothing throws you: the bike stops against the block, lands, and then
     * rides up it if it's a step (vanilla only steps on the ground), or throws you next tick if it isn't.
     */
    public static boolean crashes(boolean onGround, double forward, double along) {
        return onGround && crashes(forward - along);
    }
}
