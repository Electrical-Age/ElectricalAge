package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.PipeSensorPart;
import mods.eln.node.voxel.SafetyValvePart;
import mods.eln.node.voxel.SignalFitting;
import mods.eln.node.voxel.ValvePart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * A fitting clicked onto a pipe points toward the player if it has room there, else across, away last (Baughn
 * 2026-12-02; Facing), and the wrench turns a safety valve about its pipe as it does the other fittings. A copper pipe
 * along x through the block's middle; the fitting clicked at the middle from an eye three blocks north, south or above
 * (voxel ways 2, 3, 1). "blocked": a second pipe along x at z 4 fills the north side.
 */
public final class FittingFacingCases {
    private FittingFacingCases() {
    }

    public static void addTo(List<TestCase> cases) {
        for (String kind : new String[]{"safety", "breather", "handwheel", "control", "sensor"})
            for (String eye : new String[]{"north", "south", "above"}) cases.add(new Aimed(kind, eye, false));
        for (String kind : new String[]{"safety", "handwheel", "control", "sensor"}) cases.add(new Aimed(kind, "north", true));
        cases.add(new WrenchSafety());
    }

    /** The way an eye at row's side stands from the block's middle. */
    static int way(String eye) {
        return switch (eye) {
            case "north" -> 2;
            case "south" -> 3;
            default -> 1;
        };
    }

    /** The way the fitting in n points: a safety valve's outlet, a valve's or sensor's head; -1 if none. */
    static int pointing(VoxelNode n) {
        for (VoxelPart q : n.parts) {
            if (q instanceof SafetyValvePart sv) return sv.outlet;
            if (q instanceof SignalFitting f) return f.head();
        }
        return -1;
    }

    abstract static class Scene implements TestCase {
        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public int ticks() {
            return 2;
        }
    }

    static final class Aimed extends Scene {
        final String kind, eye;
        final boolean blocked;
        String err;
        int got = -1;

        Aimed(String kind, String eye, boolean blocked) {
            this.kind = kind;
            this.eye = eye;
            this.blocked = blocked;
        }

        public String id() {
            return "fitting_facing_" + kind + "_" + eye + (blocked ? "_blocked" : "");
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 1, 3);
            PipeCases.lay(c, p, 0, 0, 8, 8, 16, 8, 8);
            if (blocked) PipeCases.lay(c, p, 0, 0, 8, 4, 16, 8, 4);
            VoxelNode n = c.voxelByEntity(p);
            Vec3 mid = Vec3.atLowerCornerOf(p).add(0.5, 0.5, 0.5);
            int w = way(eye);
            Vec3 from = mid.add(w == 2 ? 0 : 0, w == 1 ? 3 : 0, w == 2 ? -3 : w == 3 ? 3 : 0);
            err = switch (kind) {
                case "safety" -> n.addSafetyValveAimed(from, mid, SafetyValvePart.SAFETY);
                case "breather" -> n.addSafetyValveAimed(from, mid, SafetyValvePart.BREATHER);
                case "handwheel" -> n.addValveAimed(from, mid, ValvePart.ON_OFF);
                case "control" -> n.addValveAimed(from, mid, ValvePart.CONTROL);
                default -> n.addSensorAimed(from, mid, PipeSensorPart.PRESSURE);
            };
            got = pointing(n);
        }

        public void measure(TestContext c) {
            c.line(id() + ": points " + got + (err == null ? "" : ", " + err));
            c.check(id() + ": fitted", err == null, String.valueOf(err));
            int w = way(eye);
            if (!blocked) c.check(id() + ": points toward the player (" + w + ")", got == w, String.valueOf(got));
            else c.check(id() + ": the player's way blocked, it points across (up or down), not away", got == 0 || got == 1, String.valueOf(got));
            if (blocked && kind.equals("safety")) c.check(id() + ": across, up before down", got == 1, String.valueOf(got));
        }
    }

    /** A safety valve fitted with no player (outlet up), then a wrench click on it: a quarter turn about the pipe to the
     *  next way with room (SignalFitting.round along x: up, south, down, north); a second click with south blocked by a
     *  pipe beside it skips to down. */
    static final class WrenchSafety extends Scene {
        int before = -1, first = -1, second = -1;
        String err = "", said1 = "", said2 = "";
        boolean used;

        public String id() {
            return "fitting_facing_wrench_safety";
        }

        public void build(TestContext c) {
            BlockPos p = c.at(4, 1, 3);
            PipeCases.lay(c, p, 0, 0, 8, 8, 16, 8, 8);
            VoxelNode n = c.voxelByEntity(p);
            String e = n.addSafetyValveNear(0.5, 0.5, 0.5);
            if (e != null) err = e;
            before = pointing(n);
            String r = click(c, p, Vec3.atLowerCornerOf(p).add(0.5, 0.5 + 5 / 16.0, 0.5));
            used = r.startsWith("true|");
            said1 = r.substring(r.indexOf('|') + 1);
            first = pointing(n);
            // (back to up, then a pipe beside it on the south: the next turn skips south)
            int idx = -1;
            for (int i = 0; i < n.parts.size(); i++) if (n.parts.get(i) instanceof SafetyValvePart) idx = i;
            n.wrenchTurn(idx);
            n.wrenchTurn(idx);
            n.wrenchTurn(idx);
            PipeCases.lay(c, p, 0, 0, 8, 12, 16, 8, 12);
            n = c.voxelByEntity(p);
            for (int i = 0; i < n.parts.size(); i++) if (n.parts.get(i) instanceof SafetyValvePart) idx = i;
            int back = pointing(n);
            String s = n.wrenchTurn(idx);
            said2 = s == null ? "" : s;
            second = pointing(n);
            if (back != 1) err += " not back up before the second turn: " + back;
        }

        static String click(TestContext c, BlockPos p, Vec3 hit) {
            var lp = c.listener();
            mods.eln.server.PlayerKeys.set(lp, mods.eln.server.PlayerKeys.WRENCH, true);
            try {
                var r = c.rightClick(lp, p, net.minecraft.core.Direction.UP, hit);
                return r.consumesAction() + "|" + lp.lastActionBar();
            } finally {
                mods.eln.server.PlayerKeys.set(lp, mods.eln.server.PlayerKeys.WRENCH, false);
            }
        }

        public void measure(TestContext c) {
            c.line(id() + ": outlet " + before + " -> " + first + " (" + said1 + "), with south blocked 1 -> " + second + " (" + said2 + ")");
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": fitted with no player, outlet up", before == 1, String.valueOf(before));
            c.check(id() + ": the wrench click is used and turns it to south", used && first == 3, used + " " + first);
            c.check(id() + ": a blocked way is skipped (down)", second == 0, String.valueOf(second));
        }
    }
}
