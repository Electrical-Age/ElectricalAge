package mods.eln.robotics.motion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayDeque;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** A robot's run and turn as a client sees them, from a server that keeps up or lags. */
class MotionFollowerTest {
    private record Word(double arrives, RobotMotion motion, long now) {
    }

    /** The server ticks `tps` times a second, and its word takes 1 to 3 client ticks; the client sees no jump, and nothing goes back. */
    @ParameterizedTest
    @CsvSource({"20, 1", "15, 2", "12, 3", "10, 4", "5, 5"})
    void smoothWhateverTheServersPace(double tps, long seed) {
        var random = new Random(seed);
        BlockPos o = new BlockPos(0, 64, 0);
        RobotMotion rest = RobotMotion.rest(0, o, Direction.NORTH), run = RobotMotion.run(200, o, Direction.NORTH, Direction.EAST, 25, 0.15, 0.00375),
            turn = null;
        double pace = tps / 20, last = 0.5, arrives = 0, fastest = 0, turned = 0, worst = 0;
        long server = 0, begun = 0;
        var f = new MotionFollower(rest, 0);
        var way = new ArrayDeque<Word>();
        RobotMotion now = rest;
        for (int t = 0; t < 1400 / pace; t++) {
            while (server < (t + 1) * pace) {
                RobotMotion was = now;
                if (server == 200) now = run;
                if (now == run && run.arrived(server)) {
                    begun = server;
                    now = turn = RobotMotion.turn(server, run.end(), Direction.NORTH, 2, Math.PI / 40, Math.PI / 800);
                }
                if (now == turn && turn != null && turn.arrived(server)) now = RobotMotion.rest(server, turn.end(), turn.endFacing());
                if (now != was || now.kind() != RobotMotion.Kind.REST && server % 10 == 0)
                    way.add(new Word(arrives = Math.max(arrives, t + 1 + random.nextInt(3)), now, server));
                server++;
            }
            while (!way.isEmpty() && way.peek().arrives <= t) {
                Word w = way.poll();
                f.hear(w.motion, w.now);
            }
            f.tick();
            Pose p = f.pose();
            double step = p.x() - last;
            assertTrue(step > -0.02, "back by " + step + " at " + t);
            fastest = Math.max(fastest, step);
            last = p.x();
            turned = p.turn();
            worst = Math.max(worst, Math.abs(p.x() - now.pose(server).x()));
        }
        assertTrue(begun > 0 && now.kind() == RobotMotion.Kind.REST, "it got there");
        assertEquals(25.5, last, 1e-3);
        assertEquals(0, Math.IEEEremainder(turned - Math.PI, 2 * Math.PI), 1e-3);
        System.out.printf("%.0f TPS: fastest %.3f blocks a tick (the server's %.3f), at most %.2f blocks off%n", tps, fastest, 0.15 * pace, worst);
        assertTrue(fastest < 0.15 * pace * 1.35 + 0.03, "no jump: " + fastest);
        assertTrue(worst < 1.2, "not far off: " + worst);
    }
}
