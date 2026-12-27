package mods.eln.robotics.motion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * Where a moving part is and how it is turned: its origin, and its turn about the upright axis (radians, clockwise seen
 * from above; 0 faces north). A part carried by another has its pose in the carrier's frame: then() gives it in the
 * carrier's own.
 */
public record Pose(double x, double y, double z, double turn) {
    /** The middle of a block, facing a level direction. */
    public static Pose of(BlockPos p, Direction facing) {
        return new Pose(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, turnOf(facing));
    }

    /** The turn that faces this way: north 0, east a quarter, south a half, west three quarters. */
    public static double turnOf(Direction facing) {
        return switch (facing) {
            case EAST -> Math.PI / 2;
            case SOUTH -> Math.PI;
            case WEST -> 1.5 * Math.PI;
            default -> 0;
        };
    }

    /** The pose of a part this one carries, given in this one's frame. */
    public Pose then(Pose local) {
        double cos = Math.cos(turn), sin = Math.sin(turn);
        return new Pose(x + local.x * cos - local.z * sin, y + local.y, z + local.x * sin + local.z * cos, turn + local.turn);
    }

    public Vec3 position() {
        return new Vec3(x, y, z);
    }

    /** The turn as an entity's yaw, degrees (0 faces south). */
    public float yaw() {
        return (float) net.minecraft.util.Mth.wrapDegrees(Math.toDegrees(turn) + 180);
    }
}
