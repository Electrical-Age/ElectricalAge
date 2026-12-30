package mods.eln.misc;

import mods.eln.gl.GlFrame;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A model's flat four-cornered faces are drawn as quads, not as two triangles each: fewer vertices, the same surface and texture. */
class Obj3DQuadsTest {
    /** A triangle's corners (x y z u v each), begun at its least one, rounded: equal for the same triangle drawn the same way round. */
    static String key(float[] v) {
        String[] c = new String[3];
        for (int i = 0; i < 3; i++) c[i] = String.format(java.util.Locale.ROOT, "%.4f %.4f %.4f %.4f %.4f", v[5 * i] + 0f, v[5 * i + 1] + 0f, v[5 * i + 2] + 0f, v[5 * i + 3], v[5 * i + 4]).replace("-0.0000", "0.0000");
        int least = 0;
        for (int i = 1; i < 3; i++) if (c[i].compareTo(c[least]) < 0) least = i;
        return c[least] + " | " + c[(least + 1) % 3] + " | " + c[(least + 2) % 3];
    }

    @Test
    void theSameTrianglesInFewerVertices() {
        for (String name : new String[]{"quadbike/quadbike.obj", "robot/robot.obj", "RobustLampSuspended/RobustLampSuspended.obj"}) {
            Obj3D obj = new Obj3D();
            assertTrue(obj.loadFile(name), name);
            int quads = 0, triangles = 0;
            for (Obj3D.Obj3DPart p : obj.parts()) {
                List<float[]> want = new ArrayList<>();
                p.trianglesUv(want);
                GlFrame f = GlFrame.open(new Matrix4f(), null);
                p.drawNoBind();
                GlFrame.close();
                var left = new TreeMap<String, Integer>();
                for (float[] t : want) left.merge(key(t), 1, Integer::sum);
                int vertices = 0;
                for (GlFrame.Batch b : f.batches().values()) {
                    vertices += b.vertices();
                    for (int q = 0; q < b.floats; q += 4 * GlFrame.STRIDE)
                        for (int[] tri : new int[][]{{0, 1, 2}, {2, 3, 0}}) {   // (as the game draws a quad)
                            float[] t = new float[15];
                            for (int c = 0; c < 3; c++) System.arraycopy(b.data, q + tri[c] * GlFrame.STRIDE, t, 5 * c, 5);
                            if (tri[0] == 2 && t[0] == t[5] && t[1] == t[6] && t[2] == t[7]) continue;   // (a lone triangle's second half: nothing)
                            left.merge(key(t), -1, Integer::sum);
                        }
                }
                left.values().removeIf(n -> n == 0);
                assertTrue(left.isEmpty(), name + " " + p.name() + ": triangles drawn otherwise than the model has them: " + left);
                assertEquals(4 * p.quads(), vertices, name + " " + p.name());
                quads += p.quads();
                triangles += want.size();
            }
            // (the 1.12 models' triangles aren't in an order that shows their halves)
            assertTrue(!mods.eln.cad.DeviceModelPreviewTest.generated().resolve(name).toFile().exists() || quads < 0.65 * triangles, name + ": " + triangles + " triangles in " + quads + " quads");
            System.out.println(name + ": " + triangles + " triangles in " + quads + " quads");
        }
    }
}
