package mods.eln.quad;

import mods.eln.quad.QuadPhysics.Mode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuadPhysicsTest {
    static void run(QuadPhysics q, int ticks, double f, double r, double u, Mode m, double p) {
        for (int i = 0; i < ticks; i++) q.step(f, r, u, m, p);
    }

    @Test
    void normalReachesTwelveAndBrakesToAHover() {
        var q = new QuadPhysics();
        run(q, 60, 1, 0, 0, Mode.NORMAL, 1);
        assertEquals(12, q.fwd, 1e-9);
        run(q, 40, 0, 0, 0, Mode.NORMAL, 1);
        assertEquals(0, q.fwd, 1e-9, "hands off: it brakes and holds");
        assertEquals(0, q.up, 1e-9);
    }

    @Test
    void sportIsFasterAndDiagonalsAreNot() {
        var q = new QuadPhysics();
        run(q, 60, 1, 0, 0, Mode.SPORT, 1);
        assertEquals(18, q.fwd, 1e-9);
        q.reset();
        run(q, 60, 1, 1, 0, Mode.NORMAL, 1);
        assertEquals(12, Math.hypot(q.fwd, q.right), 1e-9);
    }

    @Test
    void cruiseKeepsWhatTheKeysSet() {
        var q = new QuadPhysics();
        run(q, 20, 1, 0, 0, Mode.CRUISE, 1);   // 1 s of W: 6 b/s held
        run(q, 60, 0, 0, 0, Mode.CRUISE, 1);
        assertEquals(6, q.fwd, 1e-9);
        run(q, 100, 1, 0, 0, Mode.CRUISE, 1);
        assertEquals(12, q.fwd, 1e-9, "capped at Normal's top speed");
    }

    @Test
    void weakEngineSinks() {
        var q = new QuadPhysics();
        run(q, 40, 0, 0, 1, Mode.NORMAL, 0.4);
        assertTrue(q.up < 0, "at 40 % power it can't hold its height: " + q.up);
        q.reset();
        run(q, 40, 0, 0, 0, Mode.NORMAL, 0.5);
        assertEquals(0, q.up, 1e-9, "half power hovers");
    }

    @Test
    void tiltFollowsAcceleration() {
        var q = new QuadPhysics();
        q.step(1, 0, 0, Mode.NORMAL, 1);
        assertEquals(Math.min(25, Math.toDegrees(Math.atan(8 / 9.8))), q.pitch(), 1e-6, "capped at 25 degrees");
        run(q, 60, 1, 0, 0, Mode.NORMAL, 1);
        assertEquals(0, q.pitch(), 1e-9, "steady speed: level");
    }

    @Test
    void turnsAtALimitedRate() {
        assertEquals(6, QuadPhysics.turn(0, 90), 1e-6);
        assertEquals(-6, QuadPhysics.turn(0, 270), 1e-6, "the short way round");
    }

    @Test
    void fortyFiveMinutesPerBucket() {
        double bucketJ = 2.2e6, hover = bucketJ / (45 * 60);
        assertEquals(hover, QuadPhysics.fuelWatts(Mode.NORMAL, 0, hover), 1e-9);
        assertEquals(3 * hover, QuadPhysics.fuelWatts(Mode.SPORT, 12, hover), 1e-9);
    }
}
