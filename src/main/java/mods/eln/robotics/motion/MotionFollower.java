package mods.eln.robotics.motion;

import net.minecraft.util.Mth;

/**
 * A client's view of a motion that runs by the server's clock. A server that lags, or time that runs slow where the thing is,
 * makes that clock slower than the client's ticks: it goes at the pace it has had between one word from the server and the
 * next, and what is still off in place when a word comes is eased out rather than jumped.
 */
public final class MotionFollower {
    /** Ticks off by which it is put right at once, and blocks. */
    private static final int LOST_TICKS = 40, LOST_BLOCKS = 4;
    /** The share of a clock's error one word puts right (its way here takes a tick more or less each time). */
    private static final double TRUST = 0.3;
    /** What is left of an offset after a tick. */
    private static final double EASE = 0.8;
    /** So many ticks at least tell a pace. */
    private static final int PACED = 8;

    private RobotMotion motion;
    private double clock, pace = 1;
    private long heard;
    private int since;
    private double dx, dy, dz, dturn;

    /** The motion m, at tick now of its clock. */
    public MotionFollower(RobotMotion m, long now) {
        motion = m;
        clock = heard = now;
    }

    /** Word from the server: this is its motion, and its clock is at now. */
    public void hear(RobotMotion m, long now) {
        Pose was = pose();
        if (since >= PACED) {
            pace += (Mth.clamp((now - heard) / (double) since, 0, 3) - pace) * Math.min(1, since / 20.0);   // (the longer, the surer)
            heard = now;
            since = 0;
        }
        motion = m;
        double off = now - clock;
        clock += Math.abs(off) > LOST_TICKS ? off : off * TRUST;
        Pose p = m.pose(clock);
        dx = was.x() - p.x();
        dy = was.y() - p.y();
        dz = was.z() - p.z();
        dturn = Math.IEEEremainder(was.turn() - p.turn(), 2 * Math.PI);
        if (dx * dx + dy * dy + dz * dz > LOST_BLOCKS * LOST_BLOCKS) dx = dy = dz = dturn = 0;
    }

    /** One of the client's ticks. */
    public void tick() {
        clock += pace;
        since++;
        dx *= EASE;
        dy *= EASE;
        dz *= EASE;
        dturn *= EASE;
    }

    public Pose pose() {
        Pose p = motion.pose(clock);
        return new Pose(p.x() + dx, p.y() + dy, p.z() + dz, p.turn() + dturn);
    }
}
