package mods.eln.quadbike;

import mods.eln.cad.DeviceModelPreviewTest;
import mods.eln.cad.models.Catalog;
import mods.eln.cad.models.NodeModel;
import org.erisia.cad.Face;
import org.erisia.cad.Solid;
import org.erisia.cad.preview.Raster;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The quad bike's model (cadmodels QuadBikeParts; generateCadModels runs the checker over it) against the numbers the game
 * has of it (QuadBikeShape), and what moves on it against what doesn't.
 */
class QuadBikeShapeTest {
    static final NodeModel MODEL = Catalog.ofClass("QuadBikeParts").get(0);

    /** A corner of the model in the bike's frame (the catalog's is half a block off). */
    static double[] at(Face f, int i) {
        return new double[]{f.xyz[3 * i] - 8, f.xyz[3 * i + 1], f.xyz[3 * i + 2] - 8};
    }

    /** The highest point of a part (px) over (0, z). */
    static double top(String part, double z) {
        double best = 0;
        for (Solid s : MODEL.parts.get(part).solids)
            for (Face f : s.faces())
                for (int k = 1; k + 1 < f.n; k++)
                    for (double[] p : samples(at(f, 0), at(f, k), at(f, k + 1), 0.2)) if (Math.abs(p[0]) < 0.3 && Math.abs(p[2] - z) < 0.2) best = Math.max(best, p[1]);
        return best;
    }

    /** Points all over a triangle, at most about step apart. */
    static List<double[]> samples(double[] a, double[] b, double[] c, double step) {
        double longest = 0;
        for (double[][] e : new double[][][]{{a, b}, {b, c}, {c, a}}) longest = Math.max(longest, Math.hypot(Math.hypot(e[0][0] - e[1][0], e[0][1] - e[1][1]), e[0][2] - e[1][2]));
        int n = Math.max(1, (int) Math.ceil(longest / step));
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i <= n; i++)
            for (int j = 0; i + j <= n; j++) {
                double u = i / (double) n, v = j / (double) n, w = 1 - u - v;
                out.add(new double[]{w * a[0] + u * b[0] + v * c[0], w * a[1] + u * b[1] + v * c[1], w * a[2] + u * b[2] + v * c[2]});
            }
        return out;
    }

    @Test
    void theGameKnowsWhereItsPartsAre() {
        double[] hub = MODEL.origins.get("wheel"), bars = MODEL.origins.get("bars");
        org.junit.jupiter.api.Assertions.assertArrayEquals(new double[]{QuadBikeShape.WHEEL_X + 8, QuadBikeShape.R, 8 - QuadBikeShape.AXLE_Z}, hub, 1e-5, "the wheel's hub");
        org.junit.jupiter.api.Assertions.assertArrayEquals(new double[]{8, QuadBikeShape.BARS_Y, 8 + QuadBikeShape.BARS_Z}, bars, 1e-5, "the handlebars' pivot");
        double[] lo = {99, 99, 99}, hi = {-99, -99, -99};
        for (Solid s : MODEL.parts.get("bars").solids)
            if ("rubber".equals(s.material))
                for (Face f : s.faces())
                    for (int i = 0; i < f.n; i++)
                        for (int k = 0; k < 3; k++)
                            if (at(f, i)[0] > 0) {
                                lo[k] = Math.min(lo[k], at(f, i)[k]);
                                hi[k] = Math.max(hi[k], at(f, i)[k]);
                            }
        double[] hand = {QuadBikeShape.GRIP_X, QuadBikeShape.BARS_Y, QuadBikeShape.BARS_Z};
        for (int k = 0; k < 3; k++) assertEquals(hand[k], (lo[k] + hi[k]) / 2, 0.15, "the right grip's middle is where the hand goes, " + "xyz".charAt(k));
        assertEquals(QuadBikeShape.SADDLE_TOP, top("saddle", -QuadBike.SEAT_Z * 16), 0.15, "the saddle's top is where the driver sits");
        assertEquals(QuadBikeShape.REAR_SEAT_TOP, top("rear_seat", -QuadBike.REAR_SEAT_Z * 16), 0.15);
        assertTrue(QuadBike.REAR_SEAT_Y - QuadBike.SEAT_Y > 0.3, "the passenger's eyes are over the driver's head (its top is 0.26 over their eyes)");
        double lowest = 9, widest = 0;
        for (Solid s : MODEL.parts.get("tread").solids)
            for (Face f : s.faces())
                for (int i = 0; i < f.n; i++) {
                    lowest = Math.min(lowest, at(f, i)[1]);
                    widest = Math.max(widest, at(f, i)[0]);
                }
        assertEquals(0, lowest, 0.1, "the tyres stand on the ground");
        assertTrue(widest <= QuadBike.WIDTH * 8 + 0.2, "the tyres are within the hitbox: " + widest);
    }

    /** A dye group's parts are made of what takes a dye, and nothing else is. */
    @Test
    void whatIsDyedCanBe() {
        for (var e : MODEL.parts.entrySet())
            for (Solid s : e.getValue().solids)
                assertEquals(QuadBikeShape.group(e.getKey()) >= 0, String.valueOf(s.material).startsWith("dye"), e.getKey() + ": " + s);
    }

    /** The tyres clear everything on the bike: the front ones however they steer, the rear ones as they roll. */
    @Test
    void theWheelsTurnAndSteerClear() {
        double r = QuadBikeShape.R + 0.05, half = 3.1, bead = 4.5;   // (inside the bead is the rim: the axle and the arms run into it)
        List<double[]> points = new ArrayList<>();
        List<Solid> of = new ArrayList<>();
        for (var e : MODEL.parts.entrySet()) {
            if (QuadBikeShape.TURNING.contains(e.getKey())) continue;
            for (Solid s : e.getValue().solids)
                for (Face f : s.faces())
                    for (int k = 1; k + 1 < f.n; k++)
                        for (double[] p : samples(at(f, 0), at(f, k), at(f, k + 1), 0.4)) {
                            points.add(p);
                            of.add(s);
                        }
        }
        for (int end = -1; end <= 1; end += 2)
            for (double deg = end < 0 ? -QuadBikeShape.STEER : 0; deg <= (end < 0 ? QuadBikeShape.STEER : 0); deg += 5) {
                double cs = Math.cos(Math.toRadians(deg)), sn = Math.sin(Math.toRadians(deg));
                for (int i = 0; i < points.size(); i++) {
                    double[] p = points.get(i);
                    double dx = Math.abs(p[0]) - QuadBikeShape.WHEEL_X, dz = p[2] - end * QuadBikeShape.AXLE_Z, dy = p[1] - QuadBikeShape.R;
                    double across = dx * cs - dz * sn, out = Math.hypot(dx * sn + dz * cs, dy);
                    assertTrue(Math.abs(across) > half || out > r || out < bead, of.get(i) + " is in a " + (end < 0 ? "front" : "rear") + " tyre's way at " + deg + " degrees: "
                        + p[0] + ", " + p[1] + ", " + p[2]);
                }
            }
    }

    /** The handlebars turn with the wheels and meet nothing on the way but the stem they sit on. */
    @Test
    void theHandlebarsTurnClear() {
        List<double[]> bars = new ArrayList<>();
        for (Solid s : MODEL.parts.get("bars").solids)
            for (Face f : s.faces())
                for (int k = 1; k + 1 < f.n; k++) bars.addAll(samples(at(f, 0), at(f, k), at(f, k + 1), 0.5));
        List<Solid> fixed = new ArrayList<>();
        for (var e : MODEL.parts.entrySet()) if (!QuadBikeShape.TURNING.contains(e.getKey())) fixed.addAll(e.getValue().solids);
        for (double deg = -QuadBikeShape.STEER; deg <= QuadBikeShape.STEER; deg += 5) {
            double cs = Math.cos(Math.toRadians(deg)), sn = Math.sin(Math.toRadians(deg));
            for (double[] p : bars) {
                double dz = p[2] - QuadBikeShape.BARS_Z, x = p[0] * cs + dz * sn, z = QuadBikeShape.BARS_Z - p[0] * sn + dz * cs;
                if (Math.hypot(x, z - QuadBikeShape.BARS_Z) < 2.6) continue;
                for (Solid s : fixed) assertTrue(!inBounds(s, x, p[1], z), s + " is in the handlebars' way at " + deg + " degrees: " + x + ", " + p[1] + ", " + z);
            }
        }
    }

    private static final Map<Solid, double[]> BOUNDS = new IdentityHashMap<>();

    /** Is the point in the solid's box (which is no smaller than the solid)? */
    static boolean inBounds(Solid s, double x, double y, double z) {
        double[] b = BOUNDS.computeIfAbsent(s, k -> {
            double[] r = {99, 99, 99, -99, -99, -99};
            for (Face f : k.faces())
                for (int i = 0; i < f.n; i++)
                    for (int c = 0; c < 3; c++) {
                        r[c] = Math.min(r[c], at(f, i)[c]);
                        r[c + 3] = Math.max(r[c + 3], at(f, i)[c]);
                    }
            return r;
        });
        return x > b[0] && y > b[1] && z > b[2] && x < b[3] && y < b[4] && z < b[5];
    }

    @Test
    void aClickPaintsThePartItLooksAt() {
        // from the right, 2 blocks out, level with the part
        assertEquals(0, QuadBikeShape.pick(new double[]{0, 2, -11.0 / 16}, new double[]{0, -1, 0}, p -> true), "the nose from above");
        assertEquals(1, QuadBikeShape.pick(new double[]{2, 17.5 / 16, 13.0 / 16}, new double[]{-1, 0, 0}, p -> true), "a rear fender");
        assertEquals(1, QuadBikeShape.pick(new double[]{9 / 16.0, 12 / 16.0, 0}, new double[]{0, 0, 1}, p -> true), "the same from the footwell");
        assertEquals(2, QuadBikeShape.pick(new double[]{0, 2, 2.0 / 16}, new double[]{0, -1, 0}, p -> true), "the saddle from above");
        assertEquals(3, QuadBikeShape.pick(new double[]{0, 23 / 16.0, 3}, new double[]{0, 0, -1}, p -> true), "the cargo box from behind");
        double[] tail = {0, 2, 9 / 16.0}, down = {0, -1, 0};
        assertEquals(2, QuadBikeShape.pick(tail, down, p -> true), "the second seat");
        assertEquals(0, QuadBikeShape.pick(tail, down, p -> false), "the tail under it, without that module");
        // the same in the world: a bike facing east (yaw -90), its nose there and its tail to the west
        var fall = new net.minecraft.world.phys.Vec3(0, -1, 0);
        assertEquals(0, QuadBikeShape.pick(new net.minecraft.world.phys.Vec3(11.0 / 16, 2, 0), fall, -90, p -> true), "the nose, east");
        assertEquals(2, QuadBikeShape.pick(new net.minecraft.world.phys.Vec3(-9.0 / 16, 2, 0), fall, -90, p -> true), "the second seat, west");
        assertEquals(3, QuadBikeShape.pick(new net.minecraft.world.phys.Vec3(-3, 23 / 16.0, 0), new net.minecraft.world.phys.Vec3(1, 0, 0), -90, p -> true), "the cargo box, from the west");
    }

    /** The boxes a click is tested against follow the dyed parts: each part inside its group's, no box where there is none of it. */
    @Test
    void theClickBoxesFitTheParts() {
        Map<double[], Integer> held = new IdentityHashMap<>();
        Map<String, String> out = new java.util.TreeMap<>();
        for (var e : MODEL.parts.entrySet()) {
            int g = QuadBikeShape.group(e.getKey());
            if (g < 0) continue;
            for (Solid s : e.getValue().solids)
                for (Face f : s.faces())
                    for (int k = 1; k + 1 < f.n; k++)
                        for (double[] p : samples(at(f, 0), at(f, k), at(f, k + 1), 1)) {
                            boolean in = false;
                            for (double[] b : QuadBikeShape.PICK.get(QuadBikeShape.module(e.getKey()))) {
                                if (b[0] != g) continue;
                                boolean here = true;
                                for (int i = 0; i < 3; i++) here &= p[i] >= b[1 + i] - 0.1 && p[i] <= b[4 + i] + 0.1;
                                if (here) held.merge(b, 1, Integer::sum);
                                in |= here;
                            }
                            if (!in) out.putIfAbsent(String.valueOf(s), s + " of " + e.getKey() + " is outside its boxes at " + p[0] + ", " + p[1] + ", " + p[2]);
                        }
        }
        for (var boxes : QuadBikeShape.PICK.values()) for (double[] b : boxes) if (!held.containsKey(b)) out.put(java.util.Arrays.toString(b), "nothing of its group in " + java.util.Arrays.toString(b));
        assertTrue(out.isEmpty(), String.join("\n", out.values()));
    }

    /** -PcadPreviews=DIR: the bike as generated, textured, in its default colours: bare, and with its modules, two riders and a player beside it. */
    @Test
    void preview() throws Exception {
        String dir = System.getProperty("cad.previews");
        org.junit.jupiter.api.Assumptions.assumeTrue(dir != null);
        var root = DeviceModelPreviewTest.generated().resolve("quadbike");
        var generated = org.erisia.cad.obj.ObjReader.read(root.resolve("quadbike.obj"), true).faces();
        var tex = DeviceModelPreviewTest.sampler(root.resolve("tex.png"));
        int[] tint = {0x3466BC, 0x54585E, 0x3A3430, 0x6C7680}, clothes = {0xFFC05038, 0xFF58A0A0, 0xFFB8A070};
        for (boolean modules : new boolean[]{false, true}) {
            List<Face> faces = new ArrayList<>();
            Map<Face, Integer> group = new IdentityHashMap<>();
            for (Face f : generated) {
                String part = String.valueOf(f.solid.material).split("/")[0];
                if (!modules && QuadBikeShape.module(part) != null) continue;
                for (int w = 0; w < (QuadBikeShape.TURNING.contains(part) && !part.equals("bars") ? 4 : 1); w++) {
                    double[] xyz = f.xyz.clone();
                    for (int i = 0; i < f.n && w > 0; i++) {   // (the other wheels: turned about, and on the rear axle)
                        if ((w & 1) != 0) {
                            xyz[3 * i] = 16 - xyz[3 * i];
                            xyz[3 * i + 2] = 2 * (8 - QuadBikeShape.AXLE_Z) - xyz[3 * i + 2];
                        }
                        if ((w & 2) != 0) xyz[3 * i + 2] += 2 * QuadBikeShape.AXLE_Z;
                    }
                    Face g = new Face(f.solid, xyz, f.vid, f.kind, f.index);
                    g.uv = f.uv;
                    faces.add(g);
                    group.put(g, QuadBikeShape.group(part));
                }
            }
            double h = 15.0 / 16;
            double[][] at = {{0, (QuadBike.SEAT_Y - 0.6) * 16 + 12 * h, -QuadBike.SEAT_Z * 16}, {0, (QuadBike.REAR_SEAT_Y - 0.6) * 16 + 12 * h, -QuadBike.REAR_SEAT_Z * 16}, {28, 12 * h, 0}};
            for (int who = 0; modules && who < 3; who++)
                for (double[] b : new double[][]{{-4, 0, -2, 4, 12, 2}, {-3.75, 12.1, -4, 3.75, 20, 4}, who == 2 ? new double[]{-4, -12, -2, 4, -0.1, 2} : new double[]{-6, -7, -7, -3, 0, -2}, who == 2 ? null : new double[]{3, -7, -7, 6, 0, -2}}) {
                    if (b == null) continue;
                    double x = at[who][0] + 8, y = at[who][1], z = at[who][2] + 8;
                    for (Face f : new org.erisia.cad.Box((float) (x + b[0] * h), (float) (y + b[1] * h), (float) (z + b[2] * h), (float) (x + b[3] * h), (float) (y + b[4] * h), (float) (z + b[5] * h)).faces()) {
                        faces.add(f);
                        group.put(f, -2 - who);
                    }
                }
            List<Raster> pics = new ArrayList<>();
            for (double[] view : new double[][]{{38, -20}, {-140, -20}, {90, -5}, {0, -5}}) {
                Raster r = new Raster(510, 0xFFB8C4D0);
                r.headlight = 0.18;
                r.draw(faces, (f, u, v) -> {
                    int g = group.get(f);
                    return g <= -2 ? clothes[-2 - g] : g < 0 ? tex.at(f, u, v) : Raster.tint(tex.at(f, u, v), 0xFF000000 | tint[g]);
                }, view[0], view[1], modules ? new double[]{-20, -8, -20, 36, 48, 36} : new double[]{-15, -8, -15, 31, 38, 31});
                pics.add(r);
            }
            Raster.writeRow(java.nio.file.Path.of(dir, "quadbike" + (modules ? "-modules" : "") + ".png"), pics);
        }
    }
}
