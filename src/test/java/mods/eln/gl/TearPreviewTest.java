package mods.eln.gl;

import org.erisia.cad.Face;
import org.erisia.cad.obj.ObjReader;
import org.erisia.cad.preview.Raster;
import org.erisia.cad.tex.Sheet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Burst vessels torn open (Tear): the generated models' shells (a tank's "shell", the others' "main") torn with a few
 * seeds, the rest of the model drawn whole, from four sides and above. -PcadPreviews=DIR writes DIR/tear-NAME.png. Also
 * checks, with or without pictures, every variant of each: the cut stays in its budget, every corner is finite, the
 * same seed tears alike, and the tear takes some triangles away and keeps most of the shell's area.
 */
public class TearPreviewTest {
    static final String[][] MODELS = {{"tankiron", "shell"}, {"boiler", "shell"}, {"stillpot", "shell"}, {"steamturbine50v", "shell"}, {"shaftsteamhp", "shell"}, {"largeboiler", "shell"},
        {"steamturbine200v", "shell"}, {"shaftsteamlp", "shell"}, {"tankalloy", "shell"}};

    @Test
    void tears() throws Exception {
        Path root = Path.of(System.getProperty("eln.resources", "src/main/resources")).toAbsolutePath().getParent().getParent().getParent()
            .resolve("build/generated/cad/assets/eln/model");
        Assumptions.assumeTrue(Files.isDirectory(root), "the generated CAD models");
        String dir = System.getProperty("cad.previews");
        for (String[] m : MODELS) {
            Path obj = root.resolve(m[0]).resolve(m[0] + ".obj"), png = root.resolve(m[0]).resolve("tex.png");
            if (!Files.exists(obj)) continue;
            var faces = ObjReader.read(obj, false).faces();
            int[] size = new int[2];
            int[] tex = Files.exists(png) ? Sheet.readPng(png, size) : null;
            List<Face> rest = new ArrayList<>();
            List<float[]> shell = new ArrayList<>();
            for (Face f : faces) {
                if (String.valueOf(f.material()).startsWith(m[1] + "/")) {
                    for (int i = 1; i + 1 < f.n; i++) {
                        int[] k = {0, i, i + 1};
                        float[] t = new float[15];
                        for (int c = 0; c < 3; c++) {
                            for (int a = 0; a < 3; a++) t[c * 5 + a] = (float) f.xyz[3 * k[c] + a];
                            t[c * 5 + 3] = f.uv == null ? 0 : f.uv[2 * k[c]];
                            t[c * 5 + 4] = f.uv == null ? 0 : f.uv[2 * k[c] + 1];
                        }
                        shell.add(t);
                    }
                } else rest.add(f);
            }
            List<Raster> pics = new ArrayList<>();
            double whole = 0;
            for (float[] t : shell) whole += area(t[0], t[1], t[2], t[5], t[6], t[7], t[10], t[11], t[12]);
            for (int v = 0; v < Tear.VARIANTS; v++) {
                long seed = 0x7EA2L * (v + 1);
                float[] q = Tear.build(shell, seed);
                int quads = q.length / (GlFrame.STRIDE * 4);
                assertTrue(quads <= 2 * shell.size() + 5 * Tear.BUDGET,   // (outside and inside each, and rims along torn edges)
                     m[0] + " variant " + v + ": " + quads + " quads, over the budget");
                for (int i = 0; i < q.length; i += GlFrame.STRIDE)
                    for (int a = 0; a < 3; a++) assertTrue(Float.isFinite(q[i + a]), m[0] + " variant " + v + ": a corner is not finite");
                assertTrue(java.util.Arrays.equals(q, Tear.build(shell, seed)), m[0] + " variant " + v + ": the same seed tore differently");
                // (outside faces: the mesh's first lastOutside quads)
                double kept = 0;
                int outsideFloats = Tear.lastOutside * 4 * GlFrame.STRIDE;
                for (int i = 0; i + 4 * GlFrame.STRIDE <= outsideFloats; i += 4 * GlFrame.STRIDE)
                    kept += area(q[i], q[i + 1], q[i + 2], q[i + GlFrame.STRIDE], q[i + GlFrame.STRIDE + 1], q[i + GlFrame.STRIDE + 2],
                        q[i + 2 * GlFrame.STRIDE], q[i + 2 * GlFrame.STRIDE + 1], q[i + 2 * GlFrame.STRIDE + 2]);
                double share = kept / whole;
                System.out.println("tear " + m[0] + " variant " + v + ": " + shell.size() + " triangles -> " + quads + " quads, " + Math.round(share * 100) + " % of the shell kept");
                // (a petal's curl stretches it a little: the area can come out over the whole's. Up to 1.15: the large
                // boiler's variant 3 came to 1.10 with open seam bands, 1.11 with closed ones, whose ring ends curl too)
                assertTrue(share > 0.4 && share < 1.15 && Tear.lastGone > 0, m[0] + " variant " + v + ": " + share + " of the shell kept, "
                    + Tear.lastGone + " triangles torn away");
                if (dir == null || v >= 3) continue;
                List<Face> drawn = new ArrayList<>(rest);
                Map<Face, Float> shade = new IdentityHashMap<>();
                for (int i = 0; i + 4 * GlFrame.STRIDE <= q.length; i += 4 * GlFrame.STRIDE) {
                    double[] xyz = new double[9];
                    float[] uv = new float[6];
                    float g = 0;
                    for (int c = 0; c < 3; c++) {
                        int o = i + c * GlFrame.STRIDE;
                        xyz[3 * c] = q[o];
                        xyz[3 * c + 1] = q[o + 1];
                        xyz[3 * c + 2] = q[o + 2];
                        uv[2 * c] = q[o + 3];
                        uv[2 * c + 1] = q[o + 4];
                        g += ((Float.floatToRawIntBits(q[o + 5]) >> 16) & 255) / 255f / 3;
                    }
                    Face f = new Face(null, xyz, null, 0, i);
                    f.uv = uv;
                    drawn.add(f);
                    shade.put(f, g);
                }
                double[] fit = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
                for (Face f : faces)
                    for (int i = 0; i < f.n; i++)
                        for (int k = 0; k < 3; k++) {
                            fit[k] = Math.min(fit[k], f.xyz[3 * i + k]);
                            fit[k + 3] = Math.max(fit[k + 3], f.xyz[3 * i + k]);
                        }
                for (int k = 0; k < 3; k++) {
                    double c = (fit[k] + fit[k + 3]) / 2, h = (fit[k + 3] - fit[k]) / 2 * 1.5;
                    fit[k] = c - h;
                    fit[k + 3] = c + h;
                }
                Raster.Sampler s = (f, u, tv) -> {
                    int c = 0xFFB0B0B0;
                    if (tex != null && f.uv != null) {
                        int x = Math.max(0, Math.min(size[0] - 1, (int) Math.floor(u * size[0]))), y = Math.max(0, Math.min(size[1] - 1, (int) Math.floor((1 - tv) * size[1])));
                        c = tex[y * size[0] + x];
                    }
                    Float g = shade.get(f);
                    if (g == null) return c;
                    int k = Math.round(g * 255);
                    return Raster.tint(c, 0xFF000000 | k << 16 | k << 8 | k);
                };
                for (double[] view : new double[][]{{-135, -25}, {-45, -25}, {45, -25}, {135, -25}, {-90, -70}}) {
                    Raster r = new Raster(240, 0xFF2B2F36);
                    r.draw(drawn, s, view[0], view[1], fit);
                    pics.add(r);
                }
            }
            if (dir != null) Raster.writeRow(Path.of(dir, "tear-" + m[0] + ".png"), pics);
        }
    }

    static double area(double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz) {
        double ux = bx - ax, uy = by - ay, uz = bz - az, vx = cx - ax, vy = cy - ay, vz = cz - az;
        double x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx;
        return 0.5 * Math.sqrt(x * x + y * y + z * z);
    }
}
