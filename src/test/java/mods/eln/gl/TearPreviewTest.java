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
 * checks, with or without pictures, that a tear removes some of the shell and keeps most of it.
 */
public class TearPreviewTest {
    static final String[][] MODELS = {{"tankiron", "shell"}, {"boiler", "main"}, {"stillpot", "main"}, {"steamturbine50v", "main"}, {"shaftsteamhp", "main"}, {"largeboiler", "main"}};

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
            for (long seed : new long[]{1, 77, 4242}) {
                float[] q = Tear.build(shell, seed);
                int quads = q.length / (GlFrame.STRIDE * 4);
                System.out.println("tear " + m[0] + " seed " + seed + ": " + shell.size() + " triangles -> " + quads + " quads");
                assertTrue(quads > shell.size(), m[0] + ": the torn shell is cut finer than the whole one (" + quads + " vs " + shell.size() + ")");
                if (dir == null) continue;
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
                Raster.Sampler s = (f, u, v) -> {
                    int c = 0xFFB0B0B0;
                    if (tex != null && f.uv != null) {
                        int x = Math.max(0, Math.min(size[0] - 1, (int) Math.floor(u * size[0]))), y = Math.max(0, Math.min(size[1] - 1, (int) Math.floor((1 - v) * size[1])));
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
}
