package mods.eln.quad;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The swing's pendulum: it trails when the copter speeds up, settles where drag and gravity balance, and calms down. */
public class QuadSwingTest {
    static final double DT = QuadPhysics.DT;

    @Test
    void atSteadySpeedItHangsBackWhereDragBalancesGravity() {
        for (double v : new double[]{6, 12, 18}) {
            QuadSwing s = new QuadSwing();
            for (int t = 0; t < 20 * 30; t++) s.step(v, 0, 0, 0, 0, DT);
            assertEquals(QuadSwing.steadyBack(v), s.back, 1e-3, "at " + v + " b/s");
            assertEquals(0, s.left, 1e-9);
        }
        assertEquals(12.5, Math.toDegrees(QuadSwing.steadyBack(12)), 1e-6, "12.5 degrees at Normal's top speed");
        assertTrue(Math.toDegrees(QuadSwing.steadyBack(18)) > 20, "more than 20 at Sport's");
    }

    @Test
    void sidewaysItTrailsLess() {
        QuadSwing s = new QuadSwing();
        for (int t = 0; t < 20 * 30; t++) s.step(0, 12, 0, 0, 0, DT);
        assertTrue(s.left > 0 && s.left < QuadSwing.steadyBack(12), "trails left when flying right, less than fore and aft: " + s.left);
    }

    @Test
    void speedingUpItSwingsBackThenSettles() {
        QuadSwing s = new QuadSwing();
        double peak = 0;
        // a second of 8 b/s² forward (Normal's acceleration), then hovering again
        for (int t = 0; t < 20; t++) {
            s.step(8 * t * DT, 0, 8, 0, 0, DT);
            peak = Math.max(peak, s.back);
        }
        assertTrue(peak > Math.toRadians(10), "it trails while speeding up: " + Math.toDegrees(peak));
        for (int t = 0; t < 20 * 20; t++) s.step(0, 0, 0, 0, 0, DT);
        assertTrue(Math.abs(s.back) < Math.toRadians(1) && Math.abs(s.backRate) < 0.02, "it settles: " + s.back);
    }

    @Test
    void theSeatStaysAPendulumLengthFromTheBar() {
        for (double[] a : new double[][]{{0, 0}, {0.4, 0}, {0, -0.5}, {0.6, 0.6}}) {
            double[] p = QuadSwing.seat(a[0], a[1]);
            assertEquals(QuadSwing.L, Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]), 1e-9);
            assertTrue(p[2] < 0, "below the bar");
        }
    }
}
