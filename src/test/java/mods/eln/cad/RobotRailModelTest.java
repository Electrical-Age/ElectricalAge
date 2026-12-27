package mods.eln.cad;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mods.eln.cad.models.BlockModel;
import mods.eln.cad.models.RobotParts;
import org.erisia.cad.Mesh;
import org.erisia.cad.Solid;
import org.erisia.cad.obj.ObjReader;
import org.erisia.cad.obj.ObjWriter;
import org.erisia.cad.preview.Raster;
import org.erisia.cad.tex.Atlas;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Robot Rail's block state (ElnModels.robotRail) put together as the game does: track where its arms say, on its mount. */
class RobotRailModelTest {
    static final String[] DIRS = {"down", "up", "north", "south", "west", "east"};
    static final Map<String, List<Mesh>> MODELS = new HashMap<>();
    static JsonObject state;

    static {
        for (BlockModel b : RobotParts.blocks()) {
            List<Mesh> l = new ArrayList<>();
            for (Solid s : b.model().solids) l.add((Mesh) s);
            MODELS.put("eln:block/" + b.name(), l);
        }
    }

    static boolean holds(JsonObject when, String mount, int arms) {
        for (Map.Entry<String, JsonElement> e : when.entrySet()) {
            if (e.getKey().equals("OR")) {
                boolean any = false;
                for (JsonElement o : e.getValue().getAsJsonArray()) any |= holds(o.getAsJsonObject(), mount, arms);
                if (!any) return false;
                continue;
            }
            String is = e.getKey().equals("mount") ? mount : String.valueOf((arms >> Arrays.asList(DIRS).indexOf(e.getKey()) & 1) != 0);
            if (!Arrays.asList(e.getValue().getAsString().split("\\|")).contains(is)) return false;
        }
        return true;
    }

    /** What the game draws for this state, a block state's x and y turns as vanilla's (north goes down, then east). */
    static List<Mesh> rail(String mount, int arms) throws Exception {
        if (state == null) state = JsonParser.parseReader(new InputStreamReader(
            RobotRailModelTest.class.getResourceAsStream("/assets/eln/blockstates/robot_rail.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        List<Mesh> out = new ArrayList<>();
        for (JsonElement p : state.getAsJsonArray("multipart")) {
            JsonObject o = p.getAsJsonObject(), v = o.getAsJsonObject("apply");
            if (!holds(o.getAsJsonObject("when"), mount, arms)) continue;
            int x = v.has("x") ? v.get("x").getAsInt() / 90 : 0, y = v.has("y") ? v.get("y").getAsInt() / 90 : 0;
            for (Mesh m : MODELS.get(v.get("model").getAsString())) out.add(m.mapped(q -> {
                for (int i = 0; i < x; i++) {
                    double t = q[1];
                    q[1] = q[2];
                    q[2] = 16 - t;
                }
                for (int i = 0; i < y; i++) {
                    double t = q[0];
                    q[0] = 16 - q[2];
                    q[2] = t;
                }
            }, false));
        }
        return out;
    }

    static double[] box(Mesh m) {
        double[] b = {99, 99, 99, -99, -99, -99};
        m.mapped(p -> {
            for (int i = 0; i < 3; i++) {
                b[i] = Math.min(b[i], p[i]);
                b[i + 3] = Math.max(b[i + 3], p[i]);
            }
        }, false);
        return b;
    }

    static final int[] FACE = {1, 4, 2, 5, 0, 3};   // (DIRS' index into box())

    static boolean reaches(Mesh m, int dir) {
        double at = box(m)[FACE[dir]];
        return dir % 2 == 0 ? at < 0.01 : at > 15.99;
    }

    @Test
    void theTrackRunsWhereTheArmsSay() throws Exception {
        for (int mount = -1; mount < 6; mount++) {
            String on = mount < 0 ? "none" : DIRS[mount];
            for (int arms = 0; arms < 64; arms++) {
                if (mount >= 0 && (arms >> mount & 1) != 0) continue;   // (never placed)
                List<Mesh> l = rail(on, arms);
                for (int d = 0; d < 6; d++) {
                    if (d == mount) continue;
                    int n = 0;
                    for (Mesh m : l) if (reaches(m, d) && m.material.toString().equals(mount < 0 || d == (mount ^ 1) ? "darksteel" : "copper")) n++;
                    boolean arm = (arms >> d & 1) != 0;
                    if (mount < 0) assertEquals(4, n, "the cage's corners");
                    else if (d == (mount ^ 1)) assertEquals(arm ? 4 : 0, n, on + " " + arms + ": posts to " + DIRS[d]);
                    else assertEquals(arm ? 2 : 0, n, on + " " + arms + ": conductors to " + DIRS[d]);
                }
                if (mount < 0) {
                    int posts = 0;
                    for (Mesh m : l) if (m.material.toString().equals("steel")) posts++;
                    assertEquals(12 + 4 * Integer.bitCount(arms), posts, "the frame's beams, and a cage half for each arm " + arms);
                } else {
                    boolean lies = false;
                    for (Mesh m : l) lies |= reaches(m, mount);
                    assertEquals(true, lies, on + ": the bed is on the mount");
                }
            }
        }
    }

    static List<Mesh> at(List<Mesh> l, int x, int y, int z) {
        List<Mesh> out = new ArrayList<>();
        for (Mesh m : l) out.add(m.mapped(p -> {
            p[0] += 16 * x;
            p[1] += 16 * y;
            p[2] += 16 * z;
        }, false));
        return out;
    }

    static int arms(String... to) {
        int a = 0;
        for (String s : to) a |= 1 << Arrays.asList(DIRS).indexOf(s);
        return a;
    }

    static Mesh stone(double x0, double y0, double z0, double x1, double y1, double z1) {
        return mods.eln.cad.models.Mc.box(16 * x0, 16 * y0, 16 * z0, 16 * x1, 16 * y1, 16 * z1, "stackstone");
    }

    /** The robot's truck, carriage, or body with its lamp, turned. */
    static List<Mesh> robot(String part, double degrees) {
        var n = RobotParts.models().stream().filter(q -> q.name.equals("robot")).findFirst().orElseThrow();
        double c = Math.cos(Math.toRadians(degrees)), s = Math.sin(Math.toRadians(degrees));
        List<Mesh> out = new ArrayList<>();
        for (String p : part.equals("body") ? new String[]{"body", "lamp"} : new String[]{part})
            for (Solid q : n.parts.get(p).solids) out.add(((Mesh) q).mapped(v -> {
                double x = v[0] - 8, z = v[2] - 8;
                v[0] = 8 + c * x - s * z;
                v[2] = 8 + s * x + c * z;
            }, false));
        return out;
    }

    /** Pictures of a track on floor, wall and off its mount, and of the feeder at it (-PcadPreviews=DIR). */
    @Test
    void pictures() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null);
        List<Mesh> m = new ArrayList<>();
        m.add(stone(-1, -1, -3, 4, 0, 3));
        m.add(stone(-1, 0, -3, 0, 4, 1));
        for (int z = -2; z <= 1; z++) m.addAll(at(rail("down", z == 0 ? arms("north", "south", "west", "east") : z == -2 ? arms("south", "up") : arms("north", "south")), 2, 0, z));
        m.addAll(at(rail("none", arms("down", "up")), 2, 1, -2));
        m.addAll(at(rail("none", arms("down", "west")), 2, 2, -2));
        m.addAll(at(rail("none", arms("east", "west")), 1, 2, -2));
        m.addAll(at(rail("west", arms("east", "south")), 0, 2, -2));
        m.addAll(at(rail("west", arms("north", "south", "down")), 0, 2, -1));
        m.addAll(at(rail("west", arms("north")), 0, 2, 0));
        m.addAll(at(rail("west", arms("up", "down")), 0, 1, -1));
        m.addAll(at(rail("down", arms("west", "east")), 3, 0, 0));
        m.addAll(at(rail("down", arms("west", "east")), 1, 0, 0));
        m.addAll(at(rail("down", arms("east")), 0, 0, 0));
        // (the feeder's front is -x: here it stands at the end of the track to the east)
        for (var part : RobotParts.models().get(0).parts.values()) {
            List<Mesh> f = new ArrayList<>();
            for (Solid s : part.solids) f.add((Mesh) s);
            m.addAll(at(f, 4, 0, 0));
        }
        m.add(stone(4, -1, -1, 5, 0, 2));
        // robots on the floor, up the wall (turned on its truck) and in the cage
        m.addAll(at(robot("truck", 0), 2, 0, 1));
        m.addAll(at(robot("body", 0), 2, 0, 1));
        m.addAll(at(robot("truck", 0).stream().map(q -> q.mapped(p -> {
            double t = p[0];
            p[0] = p[1];
            p[1] = 16 - t;
        }, false)).toList(), 0, 2, -1));
        m.addAll(at(robot("body", 0), 0, 2, -1));
        m.addAll(at(robot("carriage", 0), 2, 1, -2));
        m.addAll(at(robot("body", 30), 2, 1, -2));
        Path tmp = Files.createTempDirectory("robotrail");
        Set<String> mats = new LinkedHashSet<>();
        for (Mesh q : m) mats.add(String.valueOf(q.material));
        Atlas a = new Atlas(8, mats.toArray(String[]::new));
        ObjWriter.eln(List.of(new ObjWriter.EPart("main", new ArrayList<Solid>(m))), a, tmp, "s", "tex.png");
        a.paint(7).writePng(tmp.resolve("tex.png"));
        List<Raster> r = new ArrayList<>();
        for (double yaw : new double[]{215, 325}) {
            Raster q = new Raster(1000, 0xFF8FA9C4);
            q.ambient = 0.62;
            q.headlight = 0.2;
            q.draw(ObjReader.read(tmp.resolve("s.obj"), true).faces(), DeviceModelPreviewTest.sampler(tmp.resolve("tex.png")), yaw, -30, new double[]{0, 0, -40, 80, 48, 32});
            r.add(q);
        }
        Raster.writeRow(Path.of(dir, "robotrail.png"), r);
    }
}
