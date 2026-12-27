package mods.eln.robotics.motion;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A robot's runs and turns as poses, and what a drive's energy buys on them. */
class RobotMotionTest {
    static final BlockPos AT = new BlockPos(-3, 70, 8);

    @Test
    void aRunEndsOnItsRail() {
        for (Direction way : Direction.values()) {
            RobotMotion m = RobotMotion.run(100, AT, Direction.WEST, way, 7, 0.15, 0.004);
            double t = 100 + m.segment().duration();
            assertFalse(m.arrived(t - 1));
            assertTrue(m.arrived(t));
            assertEquals(AT.relative(way, 7), m.end());
            assertEquals(0, m.pose(t).position().distanceTo(Vec3.atCenterOf(m.end())), 1e-9);
            assertEquals(0, m.pose(100).position().distanceTo(Vec3.atCenterOf(AT)), 1e-9);
            assertEquals(Pose.turnOf(Direction.WEST), m.pose(t - 3).turn(), "it keeps facing the way it did");
        }
    }

    /** The turn on screen, an entity's yaw, and the blocks a footprint takes agree on which way is which. */
    @Test
    void turnsAgreeWithFootprints() {
        for (Direction f : Direction.Plane.HORIZONTAL) {
            for (int q : new int[]{1, -1, 2}) {
                RobotMotion m = RobotMotion.turn(0, AT, f, q, 0.08, 0.004);
                Pose end = m.pose(m.segment().duration());
                Direction to = m.endFacing();
                assertEquals(q == 1 ? f.getClockWise() : q == -1 ? f.getCounterClockWise() : f.getOpposite(), to);
                assertEquals(to, Direction.fromYRot(end.yaw()));
                Vec3i off = new Vec3i(1, 0, -1);
                Pose module = end.then(new Pose(off.getX(), off.getY(), off.getZ(), 0));
                assertEquals(0, module.position().distanceTo(Vec3.atCenterOf(AT.offset(Footprint.turned(off, to)))), 1e-9);
            }
        }
    }

    @Test
    void savedAndLoaded() {
        for (RobotMotion m : new RobotMotion[]{RobotMotion.rest(5, AT, Direction.EAST), RobotMotion.run(9, AT, Direction.SOUTH, Direction.UP, 3, 0.1, 0.01),
            RobotMotion.turn(7, AT, Direction.NORTH, -1, 0.1, 0.01)}) {
            var json = RobotMotion.CODEC.encodeStart(JsonOps.INSTANCE, m).getOrThrow();
            assertEquals(m, RobotMotion.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
        }
    }

    @Test
    void whatItRunsAgainst() {
        Drive d = new Drive(400, 3, 1.5, 100, 0.8, 200);
        double level = Drive.travelForce(200, Direction.EAST);
        assertEquals(200 * 9.81 * 0.03, level, 1e-9);
        assertTrue(d.joules(1, Drive.travelForce(200, Direction.UP)) > 30 * d.joules(1, level), "up costs its weight");
        assertEquals(0, d.joules(1, Drive.travelForce(200, Direction.DOWN)), "down its weight does the work");
        assertEquals(200 / 0.8, d.joules(Math.PI / 2, Drive.turnTorque(200)), 1e-9, "a quarter turn: 1 J/kg, over the efficiency");
    }
}
