package mods.eln.quad;

import mods.eln.quad.QuadPhysics.Mode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuadPhysicsTest {
    static void run(QuadPhysics q, int ticks, double f, double r, double u, Mode m, double p) {
        for (int i = 0; i < ticks; i++) q.step(f, r, u, m, p);
    }

    /** The most forward speed it reaches holding these keys for ticks (b/s). */
    static double peak(QuadPhysics q, int ticks, double f, Mode m, double p) {
        double max = 0;
        for (int i = 0; i < ticks; i++) {
            q.step(f, 0, 0, m, p);
            max = Math.max(max, q.fwd);
        }
        return max;
    }

    @Test
    void hoversWithHandsOff() {
        var q = new QuadPhysics();
        run(q, 200, 0, 0, 0, Mode.NORMAL, 1);
        assertEquals(0, q.up, 1e-9);
        assertEquals(0, q.fwd, 1e-9);
        assertEquals(0, q.pitch(), 1e-9);
    }

    @Test
    void itTipsFirstThenGoes() {
        var q = new QuadPhysics();
        q.step(1, 0, 0, Mode.NORMAL, 1);
        double tilt1 = q.pitch(), v1 = q.fwd;
        run(q, 5, 1, 0, 0, Mode.NORMAL, 1);
        assertTrue(tilt1 > 5 && q.pitch() > 30, "it tilts nose down, toward Normal's 35: " + tilt1 + ", " + q.pitch());
        assertTrue(q.pitch() <= 35 + 1e-6, "Normal tilts at most 35: " + q.pitch());
        assertTrue(v1 < 0.5, "the first tick mostly tilts: " + v1);
    }

    @Test
    void normalReachesTwelveAndFlaresToAHover() {
        var q = new QuadPhysics();
        double max = peak(q, 120, 1, Mode.NORMAL, 1);
        assertEquals(12, q.fwd, 0.05, "6 s of W");
        assertTrue(max < 12.3, "little overshoot: " + max);
        assertEquals(Math.toDegrees(Math.atan(QuadPhysics.drag(12) / QuadPhysics.G)), q.pitch(), 0.5, "tilted against the drag at speed");
        assertEquals(0, q.up, 0.01, "it holds its height");
        run(q, 4, 0, 0, 0, Mode.NORMAL, 1);
        assertTrue(q.pitch() < -10, "let go: it flares nose up to brake: " + q.pitch());
        run(q, 80, 0, 0, 0, Mode.NORMAL, 1);
        assertEquals(0, q.fwd, 0.05, "and stops");
        assertEquals(0, q.up, 0.01);
    }

    @Test
    void takesAFewSecondsToTopSpeed() {
        var q = new QuadPhysics();
        run(q, 20, 1, 0, 0, Mode.NORMAL, 1);
        assertTrue(q.fwd > 3 && q.fwd < 7, "1 s: " + q.fwd);
        run(q, 40, 1, 0, 0, Mode.NORMAL, 1);
        assertTrue(q.fwd > 11, "3 s: " + q.fwd);
    }

    @Test
    void dragSetsSportsTopSpeed() {
        var q = new QuadPhysics();
        run(q, 400, 1, 0, 0, Mode.SPORT, 1);
        assertTrue(q.fwd > 17.5 && q.fwd < 18 + 1e-6, "20 s of Sport: " + q.fwd);
        assertTrue(q.pitch() > 43 && q.pitch() <= 45 + 1e-6, "at full tilt: " + q.pitch());
        assertEquals(0, q.up, 0.01, "it holds its height");
    }

    @Test
    void diagonalsAreNoFaster() {
        var q = new QuadPhysics();
        run(q, 200, 1, 1, 0, Mode.NORMAL, 1);
        assertEquals(12, Math.hypot(q.fwd, q.right), 0.05);
        assertEquals(q.fwd, q.right, 1e-9);
    }

    @Test
    void cruiseKeepsWhatTheKeysSet() {
        var q = new QuadPhysics();
        run(q, 20, 1, 0, 0, Mode.CRUISE, 1);   // 1 s of W: 6 b/s held
        run(q, 120, 0, 0, 0, Mode.CRUISE, 1);
        assertEquals(6, q.fwd, 0.02);
        run(q, 200, 1, 0, 0, Mode.CRUISE, 1);
        assertEquals(12, q.fwd, 0.05, "capped at Normal's top speed");
    }

    @Test
    void climbsAndSinks() {
        var q = new QuadPhysics();
        run(q, 60, 0, 0, 1, Mode.NORMAL, 1);
        assertEquals(5, q.up, 0.05);
        run(q, 60, 0, 0, -1, Mode.NORMAL, 1);
        assertEquals(-5, q.up, 0.05);
    }

    @Test
    void weakEngineSinksAndHalfPowerHovers() {
        var q = new QuadPhysics();
        run(q, 40, 0, 0, 1, Mode.NORMAL, 0.4);
        assertTrue(q.up < -1, "at 40 % power it can't hold its height: " + q.up);
        q.reset();
        run(q, 40, 0, 0, 0, Mode.NORMAL, 0.5);
        assertEquals(0, q.up, 1e-9, "half power hovers");
        run(q, 40, 1, 0, 0, Mode.NORMAL, 0.5);
        assertEquals(0, q.fwd, 1e-9, "but has nothing left to tilt with");
    }

    @Test
    void holdingHeightComesBeforeTheDash() {
        var strong = new QuadPhysics();
        var weak = new QuadPhysics();
        run(strong, 20, 1, 0, 0, Mode.SPORT, 1);
        run(weak, 20, 1, 0, 0, Mode.SPORT, 0.6);
        assertTrue(weak.fwd < 0.7 * strong.fwd, "a fouled engine dashes slower: " + weak.fwd + " vs " + strong.fwd);
        assertEquals(0, weak.up, 0.02, "and holds its height");
        var climbing = new QuadPhysics();
        run(climbing, 20, 1, 0, 1, Mode.SPORT, 0.6);
        assertTrue(climbing.fwd < weak.fwd, "climbing too leaves less for the dash: " + climbing.fwd);
    }

    @Test
    void aTurnBanksToCarryTheSpeedRound() {
        var q = new QuadPhysics();
        q.fwd = 10;
        q.turnBy(90);
        assertEquals(0, q.fwd, 1e-9);
        assertEquals(-10, q.right, 1e-9, "turned right: the old motion is now to its left");
        q.reset();
        run(q, 200, 1, 0, 0, Mode.NORMAL, 1);
        double bank = 0;
        for (int i = 0; i < 60; i++) {   // 3 s at 20 degrees per second, right
            q.step(1, 0, 0, Mode.NORMAL, 1);
            q.turnBy(20 * QuadPhysics.DT);
            bank = q.roll();
        }
        double lean = Math.toDegrees(Math.atan(12 * Math.toRadians(20) / QuadPhysics.G));
        assertEquals(lean, bank, 3, "banked right into the turn");
        assertTrue(q.fwd > 11.5 && Math.abs(q.right) < 0.5, "and still flies along its nose: " + q.fwd + ", " + q.right);
        for (int i = 0; i < 60; i++) {   // 45 degrees per second needs more than Normal's tilt at 12 b/s: it slides wide and slows
            q.step(1, 0, 0, Mode.NORMAL, 1);
            q.turnBy(45 * QuadPhysics.DT);
        }
        assertTrue(Math.hypot(q.fwd, q.right) < 11 && q.right < -0.5, "too tight: " + q.fwd + ", " + q.right);
    }

    @Test
    void aJumpOrADiveInADashStillBrakes() {
        var q = new QuadPhysics();
        run(q, 400, 1, 0, 0, Mode.SPORT, 1);
        double v0 = q.fwd;
        run(q, 10, 0, 0, 1, Mode.SPORT, 1);
        assertTrue(q.fwd < v0 - 1, "climbing while braking: " + v0 + " -> " + q.fwd);
        var plain = new QuadPhysics();
        q.reset();
        run(q, 200, 1, 0, 0, Mode.NORMAL, 1);
        run(plain, 200, 1, 0, 0, Mode.NORMAL, 1);
        run(q, 10, 0, 0, -1, Mode.NORMAL, 1);
        run(plain, 10, 0, 0, 0, Mode.NORMAL, 1);
        assertTrue(12 - q.fwd > 0.6 * (12 - plain.fwd), "diving while braking: " + q.fwd + " vs " + plain.fwd);
    }

    @Test
    void turnsAtALimitedRate() {
        assertEquals(6, QuadPhysics.turn(0, 90), 1e-6);
        assertEquals(-6, QuadPhysics.turn(0, 270), 1e-6, "the short way round");
    }

    @Test
    void seenTiltIncludesTheDrag() {
        assertEquals(0, QuadPhysics.tilt(0, 0), 1e-9);
        assertEquals(45, QuadPhysics.tilt(0, 18), 1e-6, "at Sport's top speed");
        assertEquals(-QuadPhysics.tilt(3, 5), QuadPhysics.tilt(-3, -5), 1e-9);
    }

    @Test
    void rotorPowerHasABucketCurve() {
        assertEquals(1, QuadPhysics.fuelWatts(0, 0, 1), 1e-9, "a hover is the unit (45 min per bucket)");
        double best = Double.MAX_VALUE, bestV = 0;
        for (double v = 0; v <= 18; v += 0.5) {
            double w = QuadPhysics.fuelWatts(v, 0, 1);
            if (w < best) {
                best = w;
                bestV = v;
            }
        }
        // (a shallow dip: with a rider hanging under it, the frame's drag soon outweighs what fresh air saves)
        assertTrue(best < 0.995 && bestV >= 2 && bestV <= 8, "cheapest at a moderate speed: " + best + " at " + bestV);
        double normal = QuadPhysics.fuelWatts(12, 0, 1), sport = QuadPhysics.fuelWatts(18, 0, 1);
        assertTrue(normal > 1 && normal < 1.6, "Normal's top speed: " + normal);
        assertTrue(sport > 2 && sport < 3, "Sport's top speed: " + sport);
        double climb = QuadPhysics.fuelWatts(0, 5, 1), sink = QuadPhysics.fuelWatts(0, -5, 1);
        assertTrue(climb > 1.15 && climb < 1.6, "climbing costs more: " + climb);
        assertTrue(sink < 1 && sink > 0.3, "sinking costs less: " + sink);
    }
}
