package mods.eln.robotics.motion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayDeque;
import java.util.Random;
import java.util.function.IntToDoubleFunction;
import java.util.function.IntUnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/** A robot's run and turn as a client sees them, from a server that keeps up, lags, or stands still for a while. */
class MotionFollowerTest {
    /** The run: 40 rails at 3 m/s. */
    static final int RAILS = 40;
    static final double SPEED = 0.15;

    private record Word(int arrives, RobotMotion motion, long now) {
    }

    /** What the client saw: its farthest step on and back (blocks a tick), and how far it was from where the server had it. */
    private record Saw(double on, double back, double off) {
    }

    /**
     * A robot stands, runs, turns and stands again. The server runs pace(t) ticks in the client's tick t, and its word is
     * heard at the client's tick hears(t), 1 to 3 later (a client that hangs hears later).
     */
    private static Saw play(String what, long seed, IntToDoubleFunction pace, IntUnaryOperator hears) {
        var random = new Random(seed);
        BlockPos o = new BlockPos(0, 64, 0);
        RobotMotion now = RobotMotion.rest(0, o, Direction.NORTH), run = RobotMotion.run(100, o, Direction.NORTH, Direction.EAST, RAILS, SPEED, SPEED / 40),
            turn = null;
        var f = new MotionFollower(now, 0);
        var way = new ArrayDeque<Word>();
        long server = 0;
        int arrives = 0, still = 0;
        double due = 0, last = 0.5, on = 0, back = 0, off = 0;
        for (int t = 0; still < 60; t++) {
            assertTrue(t < 20000, "it never got there");
            for (due += pace.applyAsDouble(t); server < due; server++) {
                RobotMotion was = now;
                if (server == 100) now = run;
                if (now == run && run.arrived(server)) now = turn = RobotMotion.turn(server, run.end(), Direction.NORTH, 2, Math.PI / 40, Math.PI / 800);
                if (now == turn && turn != null && turn.arrived(server)) now = RobotMotion.rest(server, turn.end(), turn.endFacing());
                if (now != was || now.kind() != RobotMotion.Kind.REST && server % MotionFollower.WORD == 0)
                    way.add(new Word(arrives = Math.max(arrives, hears.applyAsInt(t) + 1 + random.nextInt(3)), now, server));
            }
            while (!way.isEmpty() && way.peek().arrives <= t) {
                Word w = way.poll();
                f.hear(w.motion, w.now);
            }
            if (hears.applyAsInt(t) > t) continue;   // (the client hangs)
            f.tick();
            Pose p = f.pose();
            on = Math.max(on, p.x() - last);
            back = Math.max(back, last - p.x());
            last = p.x();
            off = Math.max(off, Math.abs(p.x() - now.pose(server).x()));
            if (turn != null && now.kind() == RobotMotion.Kind.REST) still++;
        }
        assertEquals(RAILS + 0.5, last, 1e-3, "at its rail");
        assertEquals(0, Math.IEEEremainder(f.pose().turn() - Math.PI, 2 * Math.PI), 1e-3, "turned round");
        System.out.printf("%s: at most %.3f on and %.3f back a tick, %.2f off%n", what, on, back, off);
        return new Saw(on, back, off);
    }

    @ParameterizedTest
    @CsvSource({"20, 1", "15, 2", "12, 3", "10, 4", "5, 5", "2, 6"})
    void smoothWhateverTheServersPace(double tps, long seed) {
        Saw s = play(tps + " TPS", seed, t -> tps / 20, t -> t);
        assertTrue(s.on < SPEED * tps / 20 * 1.35 + 0.03, "no jump on: " + s);
        assertTrue(s.back < 0.02, "never back: " + s);
        assertTrue(s.off < 1.2, "not far off: " + s);
    }

    /** After a pause in which no word came, it starts when the server's word comes. */
    @ParameterizedTest
    @CsvSource({"5", "20", "30", "45", "54", "200"})
    void startsAtOnceAfterAPause(int pause) {
        BlockPos o = new BlockPos(0, 64, 0);
        var f = new MotionFollower(RobotMotion.rest(0, o, Direction.NORTH), 0);
        RobotMotion run = RobotMotion.run(pause, o, Direction.NORTH, Direction.EAST, 5, SPEED, SPEED / 40);
        for (int t = 1; t < pause + 150; t++) {
            if (t > pause && (t - pause - 1) % MotionFollower.WORD == 0) f.hear(run, t - 1);
            f.tick();
            assertEquals(run.pose(t).x(), f.pose().x(), 0.1, "at " + (t - pause) + " after a pause of " + pause);
        }
    }

    /** The server stands still for 2 s, and then goes on as before, or hurries to make up for it. */
    @Test
    void waitsForAServerThatStandsStill() {
        Saw s = play("stands still", 7, t -> t >= 200 && t < 240 ? 0 : 1, t -> t);
        assertTrue(s.on < 0.3 && s.back < 0.1 && s.off < 3, s + "");
        s = play("stands still, then hurries", 8, t -> t >= 200 && t < 240 ? 0 : t >= 240 && t < 260 ? 3 : 1, t -> t);
        assertTrue(s.on < 0.7 && s.back < 0.1 && s.off < 6, s + "");   // (it hurries after)
    }

    /** Time slowed to a tenth under it (a Stasis damper), and let go again. */
    @Test
    void waitsWhereTimeSlows() {
        Saw s = play("slowed to a tenth", 9, t -> t >= 200 && t < 800 ? 0.1 : 1, t -> t);
        assertTrue(s.on < 0.4 && s.back < 0.1 && s.off < 3, s + "");
    }

    /** The client hangs for 2 s: it is put right at once, and doesn't take the hitch for a pace. */
    @Test
    void aClientThatHangsCatchesUp() {
        Saw s = play("client hangs", 10, t -> 1, t -> t >= 200 && t < 240 ? 240 : t);
        assertTrue(s.back < 0.05, s + "");
    }

    /** A client in slowed time (its ticks last longer) sees it go faster. */
    @Test
    void fastSeenFromSlowedTime() {
        Saw s = play("seen from half time", 11, t -> 2, t -> t);
        assertTrue(s.on < SPEED * 2 * 1.35 + 0.03 && s.back < 0.02 && s.off < 2.5, s + "");
    }
}
