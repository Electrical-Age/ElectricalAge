package mods.eln.cad;

import mods.eln.cad.models.RobotModules;
import org.erisia.cad.Mesh;
import org.erisia.cad.Solid;
import org.erisia.cad.obj.ObjReader;
import org.erisia.cad.obj.ObjWriter;
import org.erisia.cad.preview.Raster;
import org.erisia.cad.tex.Atlas;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static mods.eln.cad.RobotRailModelTest.arms;
import static mods.eln.cad.RobotRailModelTest.at;
import static mods.eln.cad.RobotRailModelTest.rail;
import static mods.eln.cad.RobotRailModelTest.robot;
import static mods.eln.cad.RobotRailModelTest.stone;

/** Pictures of what bolts onto a robot, and of the Rail Dock (-PcadPreviews=DIR). */
class RobotModulesPicTest {
    static final int NORTH = 0, EAST = 1, SOUTH = 2, WEST = 3;

    static List<Mesh> move(List<Mesh> l, java.util.function.Consumer<double[]> f) {
        List<Mesh> out = new ArrayList<>();
        for (Mesh m : l) out.add(m.mapped(f, false));
        return out;
    }

    static List<Mesh> part(String name) {
        return part(name, "main");
    }

    static List<Mesh> part(String name, String part) {
        List<Mesh> out = new ArrayList<>();
        for (Solid s : RobotModules.models().stream().filter(n -> n.name.equals("robot" + name)).findFirst().orElseThrow().parts.get(part).solids) out.add((Mesh) s);
        return out;
    }

    static List<Mesh> dock() {
        List<Mesh> out = new ArrayList<>();
        for (Solid s : RobotModules.blocks().get(0).model().solids) out.add((Mesh) s);
        return out;
    }

    static List<Mesh> flip(List<Mesh> l) {
        return move(l, p -> {
            p[0] = 16 - p[0];
            p[1] = 16 - p[1];
        });
    }

    /** From north, quarters clockwise. */
    static List<Mesh> turn(List<Mesh> l, int quarters) {
        for (int i = 0; i < quarters; i++) l = move(l, p -> {
            double x = p[0];
            p[0] = 16 - p[2];
            p[2] = x;
        });
        return l;
    }

    /** From north to down. */
    static List<Mesh> down(List<Mesh> l) {
        return move(l, p -> {
            double y = p[1];
            p[1] = p[2];
            p[2] = 16 - y;
        });
    }

    /** The mast's tubes, e blocks out of the case in the block above y 0. */
    static List<Mesh> tubes(double e) {
        List<Mesh> m = new ArrayList<>();
        double top = 4, all = 16 * e + 4;
        for (int i = 0; i < 4; i++) {
            double y1 = top - all * i / 4, y0 = top - all * (i + 1) / 4, at = top - 16 * (i + 1);
            int n = i;
            m.addAll(move(part("mast", "tube" + n), p -> p[1] = y0 + (p[1] - at) / 16 * (y1 - y0)));
            m.addAll(move(part("mast", "collar" + i), p -> p[1] += y0 - at));
        }
        return m;
    }

    static List<Mesh> saw(double out) {
        List<Mesh> m = new ArrayList<>(part("saw"));
        m.addAll(move(part("saw", "blade"), p -> p[2] -= out));
        return m;
    }

    /** Joined to the module (or the body) on the other side of this face. */
    static void linked(List<Mesh> m, int x, int y, int z, int way, boolean body) {
        m.addAll(at(turn(part(body ? "linkbody" : "link"), way), x, y, z));
        int dx = way == EAST ? 1 : way == WEST ? -1 : 0, dz = way == NORTH ? -1 : way == SOUTH ? 1 : 0;
        m.addAll(at(turn(part("link"), (way + 2) % 4), x + dx, y, z + dz));
    }

    static void hung(List<Mesh> m, int x, int y, int z, boolean body) {
        m.addAll(at(down(part(body ? "linkbody" : "link")), x, y, z));
        m.addAll(at(flip(down(part("link"))), x, y - 1, z));
    }

    static Raster shot(List<Mesh> m, int size, double yaw, double pitch, double x, double y, double z, double half) throws Exception {
        Path tmp = Files.createTempDirectory("robotmodules");
        Set<String> mats = new LinkedHashSet<>();
        for (Mesh q : m) mats.add(String.valueOf(q.material));
        Atlas a = new Atlas(8, mats.toArray(String[]::new));
        ObjWriter.eln(List.of(new ObjWriter.EPart("main", new ArrayList<Solid>(m))), a, tmp, "s", "tex.png");
        a.paint(7).writePng(tmp.resolve("tex.png"));
        Raster q = new Raster(size, 0xFF8FA9C4);
        q.ambient = 0.62;
        q.headlight = 0.2;
        q.draw(ObjReader.read(tmp.resolve("s.obj"), true).faces(), DeviceModelPreviewTest.sampler(tmp.resolve("tex.png")), yaw, pitch,
            new double[]{16 * (x - half), 16 * (y - half), 16 * (z - half), 16 * (x + half), 16 * (y + half), 16 * (z + half)});
        return q;
    }

    @Test
    void pictures() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null);
        // one of each, seen from the front
        List<Mesh> m = new ArrayList<>();
        m.add(stone(-1, -1, -1, 6, -0.6, 2));
        m.addAll(at(part("frame"), 4, 0, 0));
        m.addAll(at(part("crate"), 3, 0, 0));
        m.addAll(at(part("mast"), 2, 1, 0));
        m.addAll(at(tubes(0.7), 2, 1, 0));
        m.addAll(at(saw(0), 1, 0, 0));
        m.addAll(at(saw(RobotModules.REACH), 0, 0, 0));
        Raster.writeRow(Path.of(dir, "modules.png"), List.of(shot(m, 1200, 20, -22, 2.5, 0.6, 0.5, 2.0)));

        // a wide robot on a floor's rail, over a dock and beside a chest
        m = new ArrayList<>();
        for (int x = -2; x <= 2; x++) {
            if (x == 0) m.addAll(at(dock(), x, -1, 0));
            else m.add(stone(x, -1, 0, x + 1, 0, 1));
            m.addAll(at(rail("down", arms("west", "east")), x, 0, 0));
        }
        m.add(stone(-2, -1, 1, 3, 0, 2));
        m.addAll(at(part("crate"), 0, -1, -1));                                  // (stands for a chest)
        m.addAll(robot("truck", 0));
        m.addAll(robot("body", 0));
        linked(m, 0, 0, 0, SOUTH, true);
        m.addAll(at(part("crate"), 0, 0, 1));
        linked(m, 0, 0, 0, EAST, true);
        m.addAll(at(part("frame"), 1, 0, 0));
        Raster.writeRow(Path.of(dir, "dock.png"), List.of(shot(m, 900, 205, -20, 0.5, 0, 0.3, 1.7), shot(m, 900, 325, -28, 0.5, 0, 0.8, 1.7)));

        // the farm: under a ceiling, a crate each side, mast out, sawing; a dock in the ceiling
        m = new ArrayList<>();
        for (int x = -3; x <= 3; x++) {
            if (x == 2) m.addAll(at(flip(dock()), x, 1, 0));
            else m.add(stone(x, 1, 0, x + 1, 2, 1));
            m.addAll(at(rail("up", arms("west", "east")), x, 0, 0));
        }
        m.addAll(at(flip(robot("truck", 0)), 0, 0, 0));
        m.addAll(at(robot("body", 270), 0, 0, 0));
        linked(m, 0, 0, 0, EAST, true);
        m.addAll(at(part("crate"), 1, 0, 0));
        hung(m, 0, 0, 0, true);
        m.addAll(at(part("mast"), 0, -1, 0));
        m.addAll(at(tubes(3), 0, -1, 0));
        m.addAll(at(flip(down(part("link"))), 0, -5, 0));
        m.addAll(at(turn(saw(RobotModules.REACH), WEST), 0, -5, 0));
        m.add(mods.eln.cad.models.Mc.box(-16, -96, 0, 0, -48, 16, "wood"));
        m.add(mods.eln.cad.models.Mc.box(-32, -48, -16, 0, -20, 32, "paint_heater"));
        Raster.writeRow(Path.of(dir, "farm.png"), List.of(shot(m, 1300, 200, -6, 0.2, -2.1, 0.5, 3.6)));
    }
}
