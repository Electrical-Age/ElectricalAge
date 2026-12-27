package mods.eln.robotics.bogie;

import mods.eln.robotics.motion.Drive;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.bogie.Protocol.State;

import static mods.eln.i18n.I18N.tr;

/** A robot's states and results in words, for its screen and its probe lines. */
public final class RobotText {
    private RobotText() {
    }

    public static String of(State s) {
        return switch (s) {
            case IDLE -> tr("Idle");
            case MOVING -> tr("Moving");
            case TURNING -> tr("Turning");
            case MAST -> tr("Moving its mast");
            case WORKING -> tr("Working");
            case FAULT -> tr("Stopped");
        };
    }

    /** A robot's fault, with its rails' supply: once the power is back, that its order went with it. */
    public static String fault(Result r, double supply) {
        return r == Result.LOW_POWER && supply >= Drive.RESUME_SHARE ? tr("Lost power: send it again") : of(r);
    }

    public static String of(Result r) {
        return switch (r) {
            case OK -> "";
            case BLOCKED -> tr("Something is in the way");
            case NO_RAIL -> tr("No rail there");
            case LOW_POWER -> tr("Not enough power");
            case OVERHEAT -> tr("Overheated");
            case CLAIM_DENIED -> tr("Not allowed here");
            case UNLOADED_EDGE -> tr("Area ahead isn't loaded");
            case STASIS -> tr("Time stands still ahead");
            case INVALID -> tr("No such station");
            case BUSY -> tr("Still busy");
            case STOPPED -> tr("Stopped by order");
        };
    }
}
