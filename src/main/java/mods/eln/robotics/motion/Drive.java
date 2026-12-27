package mods.eln.robotics.motion;

/**
 * A drive's electrics and what its energy pays for. Its top speed follows the line
 * voltage, so a sagging supply makes the axis slow and below the stall share it holds; and it never moves further in a
 * tick than the energy it got pays for: moving against the net force (the load less the counterweight) costs the work
 * over the efficiency, moving with it costs nothing (idle losses are the machine's own draw, not counted here). Pure
 * numbers: positions in metres, segment speeds in m/tick.
 * <p>
 * ratedLoadKg is the net load (over the counterweight) it lifts at full speed on its rated power; heavier, it gets
 * no more power and goes slower.
 * <p>
 * A robot's axes (Baughn: 400 V): a run up or down carries its weight, a level one its wheels' friction, a turn a fixed
 * energy per kg (travelForce, turnTorque; a turn's positions are radians, its force a torque). Getting up to speed isn't
 * billed.
 */
public record Drive(double nominalVolts, double vmaxNominal, double accel, double idleWatts, double efficiency,
                    double ratedLoadKg) {
    /**
     * Below this share of nominal voltage the motor can't hold and stalls; it runs again once the line has been over
     * RESUME_SHARE for RESUME_TICKS (so a line hovering at the stall share doesn't start and stop it every tick).
     */
    public static final double STALL_SHARE = 0.3, RESUME_SHARE = 0.35;
    public static final int RESUME_TICKS = 10;
    /** Above nominal it runs at most this much faster. */
    public static final double OVERSPEED = 1.1;
    /** Gravity, m/s^2. */
    public static final double G = 9.81;
    /** A robot's wheels on its rail: friction as a share of its weight, on every run. */
    public static final double FRICTION = 0.03;
    /** What a quarter turn costs, J/kg. */
    public static final double TURN_J_PER_KG = 1;

    /** The force (N) along its way that a robot of this mass runs against: friction, and its weight going up; under 0 going down. */
    public static double travelForce(double kg, net.minecraft.core.Direction way) {
        return kg * G * (FRICTION + way.getStepY());
    }

    /** The torque (J/rad) a turning robot of this mass runs against: a quarter turn comes to TURN_J_PER_KG. */
    public static double turnTorque(double kg) {
        return kg * TURN_J_PER_KG / (Math.PI / 2);
    }

    /** Top speed (m/s) at this share of nominal voltage: 0 below the stall share, at most OVERSPEED x nominal. */
    public double vmaxAt(double voltageRatio) {
        if (!(voltageRatio >= STALL_SHARE)) return 0;
        return vmaxNominal * Math.min(OVERSPEED, voltageRatio);
    }

    /** The most it draws, W: idle plus lifting its rated load at full speed. */
    public double ratedWatts() {
        return idleWatts + G * ratedLoadKg * vmaxNominal / efficiency;
    }

    /**
     * The energy (J) to move dx metres along the axis against forceN (the force it must hold along the axis: positive
     * when a net weight pulls back along it), over the efficiency; 0 when the net weight does the work.
     */
    public double joules(double dx, double forceN) {
        double work = forceN * dx;
        return work > 0 ? work / efficiency : 0;
    }

    /** How far (m, signed as dx) joules pay for of a planned move dx against forceN: all of it when it costs nothing. */
    public double paidMetres(double dx, double forceN, double joules) {
        double need = joules(dx, forceN);
        if (need <= joules * (1 + 1e-9) + 1e-12) return dx;   // (rounding in the buffer is not a shortfall)
        return Math.signum(dx) * Math.max(0, joules) * efficiency / Math.abs(forceN);
    }

    /**
     * The motion after the tick from t0 on seg when the move got joules against forceN. Paid in full: seg itself.
     * Short: the axis went only as far as the joules pay for (a lift whose motor can't hold it is braked by its
     * load, harder than its acceleration limit), and a new segment starts there at t0 + 1 toward the same target, at
     * the speed paid for, or what it had braked to if that is less (continuous in position; the speed steps down). Its top speed is what the supply keeps
     * paying for, sustainJoules a tick (the line's delivery less the idle draw; a tick's shortfall may only be an
     * empty buffer), but at least the speed paid and at most seg's; with neither, it goes on from rest with seg's
     * limits (it stood still, waiting for the energy it asked for).
     */
    public Segment afterPaying(Segment seg, long t0, double forceN, double joules, double sustainJoules) {
        double dt = t0 - seg.startTick();
        double p = seg.position(dt), dx = seg.position(dt + 1) - p;
        double paid = paidMetres(dx, forceN, joules);
        if (paid == dx) return seg;
        double sustain = Math.abs(paidMetres(dx, forceN, Math.max(0, sustainJoules)));
        double vmax = Math.min(seg.vmax(), Math.max(Math.abs(paid), sustain));
        // (braking, it is slower at the tick's end than it was on the whole: with the tick's speed it would overshoot)
        double way = Math.signum(paid), v = way * Math.max(0, Math.min(Math.abs(paid), way * seg.velocity(dt + 1)));
        return new Segment(t0 + 1, p + paid, v, seg.to(), vmax > 0 ? vmax : seg.vmax(), seg.accel());
    }
}
