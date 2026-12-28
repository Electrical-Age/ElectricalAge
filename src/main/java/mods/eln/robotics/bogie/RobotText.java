package mods.eln.robotics.bogie;

import mods.eln.robotics.module.RobotModules;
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

    /** Why a module can't go there, or come off. */
    public static String of(RobotModules.Refusal r) {
        return switch (r) {
            case FULL -> tr("No room for more modules (%1$ at most)", RobotModules.MAX);
            case TOO_FAR -> tr("Too far from the robot's body");
            case TAKEN -> tr("No space there");
            case ONE_MAST -> tr("Only one mast per robot");
            case MAST_WAY -> tr("In the way of the mast");
            case SAW_WAY -> tr("In front of a saw");
            case MAST_END -> tr("Nothing attaches to the module on the mast's end");
            case HOLDS -> tr("Other modules are attached to it");
        };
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
            case INVALID -> tr("No such station or module");
            case BUSY -> tr("Still busy");
            case STOPPED -> tr("Stopped by order");
            case FULL -> tr("Its crates are full");
            case NOTHING_THERE -> tr("Nothing there to cut");
        };
    }
}
