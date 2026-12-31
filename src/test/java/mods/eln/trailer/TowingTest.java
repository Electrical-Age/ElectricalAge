package mods.eln.trailer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TowingTest {
    static final Towing.Rig STRAIGHT = new Towing.Rig(0, 0, 0, 0);

    static Towing.Rig drive(Towing.Rig r, double v, java.util.function.ToDoubleFunction<Towing.Rig> look, int ticks) {
        for (int i = 0; i < ticks; i++) {
            Towing.Rig n = Towing.drive(r, v, (float) look.applyAsDouble(r));
            assertTrue(Math.abs(n.angle()) <= Math.max(Towing.MAX_ANGLE, Math.abs(r.angle())) + 1e-6, "past the stop: " + n);
            r = n;
        }
        return r;
    }

    @Test
    void straightAheadItFollows() {
        Towing.Rig r = drive(STRAIGHT, 0.3, x -> 0, 100);
        assertEquals(30, r.z(), 1e-6);
        assertEquals(0, r.trailer(), 1e-6);
        assertEquals(30 - Towing.BALL - Towing.LENGTH, r.axleZ(), 1e-6);
        assertEquals(0, r.axleX(), 1e-6);
    }

    /** The axle never slides sideways: ahead or backing, it goes where the trailer points (but for what a tick is too coarse for, a fortieth). */
    @Test
    void theAxleRolls() {
        for (double v : new double[]{0.3, -0.1}) {
            Towing.Rig r = STRAIGHT;
            for (int i = 0; i < 200; i++) {
                Towing.Rig n = Towing.drive(r, v, 80 * (float) Math.sin(i / 20.0));
                double dx = n.axleX() - r.axleX(), dz = n.axleZ() - r.axleZ(), mid = (n.trailer() + r.trailer()) / 2;
                assertEquals(0, dx * Towing.dirZ(mid) - dz * Towing.dirX(mid), Math.abs(v) / 40, v + " tick " + i);
                r = n;
            }
        }
    }

    /** The steering hard over at any speed: the angle stays within the stop, and it still comes round. */
    @Test
    void hardOverItNeverFoldsUp() {
        for (double v : new double[]{0.025, 0.05, 0.1, 0.2, 0.3}) {
            int ticks = (int) (13 / v);
            assertTrue(drive(STRAIGHT, v, r -> r.yaw() + 90, ticks).yaw() > 180, "a U-turn ahead in 13 blocks at " + v);
        }
        for (double v : new double[]{0.025, 0.05, 0.1})
            assertTrue(drive(STRAIGHT, -v, r -> r.trailer() + 89, (int) (15 / v)).trailer() > 90, "a turn backing at " + v);
    }

    /** Backing up a little askew: the bike falls in line behind the trailer, which keeps its heading. */
    @Test
    void backingIsSteady() {
        Towing.Rig r = drive(new Towing.Rig(0, 0, 25, 0), -0.1, x -> 0, 80);
        assertEquals(0, r.trailer(), 1e-6);
        assertTrue(Math.abs(r.angle()) < 0.3, r + "");
        // looking over the shoulder means the same as looking ahead
        Towing.Rig over = drive(new Towing.Rig(0, 0, 25, 0), -0.1, x -> 180, 80);
        assertEquals(r.z(), over.z(), 1e-6);
        assertEquals(r.angle(), over.angle(), 1e-6);
    }

    /** From a trailer that already stands past the stop (hitched up so, or knocked), it eases. */
    @Test
    void pastTheStopItEases() {
        for (double v : new double[]{0.2, -0.1}) assertTrue(Math.abs(drive(new Towing.Rig(0, 0, 75, 0), v, r -> v > 0 ? 160 : -80, 60).angle()) <= 75);
        assertTrue(Math.abs(drive(new Towing.Rig(0, 0, 75, 0), 0.2, r -> 160, 60).angle()) < 62);
    }

    /** All an honest client says is believed, also when several of its bike's moves arrive at once or late; a made-up heading isn't. */
    @Test
    void theServerBelievesWhatCanBe() {
        for (double v : new double[]{0.3, 0.05, -0.1})
            for (int late = 0; late <= 4; late += 2) {
                Towing.Rig r = STRAIGHT;
                Towing.Rig[] was = new Towing.Rig[400];
                double had = 0, budget = 0;
                for (int i = 0; i < 400; i++) {
                    was[i] = r;
                    r = Towing.drive(r, v, (float) ((v > 0 ? r.yaw() : r.trailer()) + (i / 60 % 2 == 0 ? 70 : -70)));
                    // the bike's moves of `late + 1` ticks arrive together, at the end of them
                    if (i % (late + 1) != late) continue;
                    Towing.Rig a = was[Math.max(0, i - late)];
                    budget = Towing.swing(Math.hypot(r.x() - a.x(), r.z() - a.z()), net.minecraft.util.Mth.wrapDegrees(r.yaw() - a.yaw()));
                    had = Towing.believed(had, r.trailer(), budget, r.yaw());
                    assertEquals(0, net.minecraft.util.Mth.wrapDegrees(had - r.trailer()), 1e-6, v + " tick " + i + " late " + late);
                }
            }
        assertEquals(Towing.SLACK, Towing.believed(0, 170, 0, 0), 1e-6);
        assertEquals(10 - Towing.MAX_SEEN, Towing.believed(0, -170, 500, 10), 1e-6);
    }
}
