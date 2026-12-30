package mods.eln.quadbike;

/**
 * The quad bike's numbers, apart from Minecraft (unit-tested). Baughn 2026-12-30: "closer to a mobile base. Not the
 * fastest option". It rides by the bikes' rule (BikePhysics: the rider's input averaged), slower, over a full block, and
 * never falls over. The tunables are EA config ([quadBike] in eln-synced.toml).
 */
public final class QuadBikePhysics {
    private QuadBikePhysics() {
    }

    /** Top speed ahead and backwards, b/t (8 and 2 b/s). */
    public static volatile double VMAX = 0.4;
    public static final double REVERSE = 0.1;
    /** Rides up a full block from a floor that sits an eighth low (as the terrain bike). */
    public static volatile float STEP_HEIGHT = 1.13f;
    /** Water it fords (blocks); deeper, the engine stops. */
    public static final double FORD = 1.1;
    /** In water it goes at this share of its speed. */
    public static final double WADING = 0.5;
    /** Tank, mB (Baughn: 8 buckets). */
    public static volatile double TANK_MB = 8000;
    /** Minutes of full speed on a bucket of gasoline. */
    public static volatile double MINUTES_PER_BUCKET = 20;
    /** The share of the full-speed burn that is idling; the rest grows with the square of speed. */
    public static final double IDLE_SHARE = 0.2;
    /** Electricity from a bucket of gasoline, J: the 48V Fuel Generator's 300 W for 20 min on two buckets (Baughn: a charger at home stays worth building). */
    public static volatile double ELECTRIC_J_PER_BUCKET = 180000;
    /** The charger's four slots together, and the rider's worn gear, W. */
    public static volatile double CHARGER_WATTS = 400, WORN_WATTS = 100;
    /** The headlights, W (as the bikes' lamp). */
    public static final double LAMP_WATTS = 20;

    /** The share of a bucket burnt per second at speed v (b/t), idling included. */
    public static double bucketsPerSecond(double v) {
        double f = Math.min(1, Math.abs(v) / VMAX);
        return (IDLE_SHARE + (1 - IDLE_SHARE) * f * f) / (MINUTES_PER_BUCKET * 60);
    }

    /**
     * How far the front wheels are steered (degrees, right positive) in a tick that turned the bike by turn (degrees) and
     * rolled it so far (blocks, backwards negative) on this wheelbase (blocks): twice the real angle, so it shows at speed.
     */
    public static float steering(double turn, double rolled, double wheelbase) {
        return (float) (2 * Math.toDegrees(Math.atan(wheelbase * Math.toRadians(turn) / rolled)));
    }

    /** The share of a bucket burnt for this much electricity (J). */
    public static double bucketsFor(double joules) {
        return joules / ELECTRIC_J_PER_BUCKET;
    }
}
