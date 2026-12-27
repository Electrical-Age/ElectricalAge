package mods.eln.robotics.motion;

/**
 * Something with a pose that may move: a robot on its rails, and what one carries (a mast's tip) or rides on (a gantry's
 * beam). The time is in ticks, whole or not, on the clock of whoever owns it.
 */
@FunctionalInterface
public interface MotionFrame {
    Pose pose(double t);

    /** This frame's part, whose own pose is given in this frame. */
    default MotionFrame carrying(MotionFrame local) {
        return t -> pose(t).then(local.pose(t));
    }
}
