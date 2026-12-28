package mods.eln.robotics.motion;

import net.minecraft.util.Mth;

import java.util.Arrays;

/**
 * A client's view of a motion that runs by the server's clock. A server that lags, or time that runs slow where the thing is,
 * makes that clock slower than the client's ticks: it goes at the pace it has had between one word from the server and the
 * next, only so far past the last word, and what is still off in place when a word comes is eased out rather than jumped.
 */
public final class MotionFollower {
    /** The server sends word this often (its clock's ticks) of a motion under way. */
    public static final int WORD = 10;
    /** So far past the last word's clock it goes: a server that stands still, or slows, is waited for. */
    private static final int AHEAD = WORD + 5;
    /** Ticks off by which it is put right at once, and blocks. */
    private static final int LOST_TICKS = 40, LOST_BLOCKS = 4;
    /** The share of a clock's error one word puts right (its way here takes a tick more or less each time). */
    private static final double TRUST = 0.3;
    /** What is left of an offset after a tick. */
    private static final double EASE = 0.8;
    /** So many ticks at least tell a pace; so many are sure of it. A client in slowed time sees it go faster than its own ticks. */
    private static final int PACED = 8, SURE = 40, FASTEST = 20;

    private RobotMotion motion;
    private double clock, pace = 1;
    /** The last word's clock; that of the last one its pace was told from, and the client's ticks since. */
    private long said, heard;
    private int since;
    /** The last three paces seen: their middle one counts, so one hitch at either end doesn't. */
    private final double[] seen = {1, 1, 1};
    private int next;
    private double dx, dy, dz, dturn, dmast;

    /** The motion m, at tick now of its clock. */
    public MotionFollower(RobotMotion m, long now) {
        motion = m;
        clock = said = heard = now;
    }

    /** Word from the server: this is its motion, and its clock is at now. */
    public void hear(RobotMotion m, long now) {
        Pose was = pose();
        double mastWas = mast();
        if (since >= PACED) {
            double p = Mth.clamp((now - heard) / (double) since, 0, FASTEST);
            if (since >= SURE) Arrays.fill(seen, p);
            else seen[next++ % 3] = p;
            double[] s = seen.clone();
            Arrays.sort(s);
            pace += (s[1] - pace) * Math.min(1, since / 20.0);
            heard = now;
            since = 0;
        }
        boolean stood = motion.kind() == RobotMotion.Kind.REST;   // (no word came while it did: its clock says nothing)
        motion = m;
        said = now;
        double off = now - clock;
        clock += stood || Math.abs(off) > LOST_TICKS ? off : off * TRUST;
        Pose p = m.pose(clock);
        dx = was.x() - p.x();
        dy = was.y() - p.y();
        dz = was.z() - p.z();
        dturn = Math.IEEEremainder(was.turn() - p.turn(), 2 * Math.PI);
        dmast = mastWas - m.mast(clock);
        if (Math.abs(dmast) > LOST_BLOCKS) dmast = 0;
        if (dx * dx + dy * dy + dz * dz > LOST_BLOCKS * LOST_BLOCKS) dx = dy = dz = dturn = 0;
    }

    /** One of the client's ticks. */
    public void tick() {
        clock = Math.max(clock, Math.min(clock + pace, said + AHEAD));
        since++;
        dx *= EASE;
        dy *= EASE;
        dz *= EASE;
        dturn *= EASE;
        dmast *= EASE;
    }

    /** How far its mast is out, blocks. */
    public double mast() {
        return motion.mast(clock) + dmast;
    }

    public Pose pose() {
        Pose p = motion.pose(clock);
        return new Pose(p.x() + dx, p.y() + dy, p.z() + dz, p.turn() + dturn);
    }
}
