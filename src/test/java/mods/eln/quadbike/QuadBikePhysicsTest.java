package mods.eln.quadbike;

import mods.eln.bike.BikePhysics;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuadBikePhysicsTest {
    @Test
    void aBucketLastsTwentyMinutesFlatOut() {
        assertEquals(1, QuadBikePhysics.bucketsPerSecond(QuadBikePhysics.VMAX) * 20 * 60, 1e-9);
        assertEquals(1, QuadBikePhysics.bucketsPerSecond(5 * QuadBikePhysics.VMAX) * 20 * 60, 1e-9, "a lag spike's speed burns no more");
        assertEquals(0.2, QuadBikePhysics.bucketsPerSecond(0) * 20 * 60, 1e-9, "idling: a fifth");
        assertEquals(0.4, QuadBikePhysics.bucketsPerSecond(QuadBikePhysics.VMAX / 2) * 20 * 60, 1e-9, "half speed: a fifth and a quarter of the rest");
    }

    @Test
    void aFullTankIsTwelveBatteryPacks() {
        assertEquals(1, QuadBikePhysics.bucketsFor(180000), 1e-9);
        assertEquals(1.44e6, QuadBikePhysics.TANK_MB / 1000 * QuadBikePhysics.ELECTRIC_J_PER_BUCKET, 1e-6);
    }

    @Test
    void slowerThanTheBikesAndItBacksUp() {
        var p = new BikePhysics();
        double v = 0;
        for (int i = 0; i < BikePhysics.AVERAGE_TICKS; i++) v = BikePhysics.speedFor(p.input(1), 1, QuadBikePhysics.VMAX, QuadBikePhysics.REVERSE);
        assertEquals(8, v * 20, 1e-6, "8 b/s once it has rolled up");
        assertTrue(v < BikePhysics.VMAX_POWERED);
        p.reset();
        for (int i = 0; i < BikePhysics.AVERAGE_TICKS; i++) v = BikePhysics.speedFor(p.input(-1), -1, QuadBikePhysics.VMAX, QuadBikePhysics.REVERSE);
        assertEquals(-2, v * 20, 1e-6, "2 b/s backwards");
    }

    /** 60 degrees a second at 8 b/s shows; to the right is positive; backwards the wheels point the other way. */
    @Test
    void theFrontWheelsSteerThroughATurn() {
        float a = QuadBikePhysics.steering(3, 0.4, 19 / 16.0);
        org.junit.jupiter.api.Assertions.assertEquals(17.7, a, 0.5);
        org.junit.jupiter.api.Assertions.assertEquals(-a, QuadBikePhysics.steering(3, -0.4, 19 / 16.0), 1e-6);
        org.junit.jupiter.api.Assertions.assertEquals(0, QuadBikePhysics.steering(0, 0.4, 19 / 16.0), 1e-6);
    }
}
