package mods.eln.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import org.erisia.cad.Face;
import org.erisia.cad.Flat;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A baked entity model's polygons as vanilla draws them, as faces for the checker and the previews: model px turned
 * y up (y = 24 - y), each face's look its texture and its top-level part's dye group (a colour of its own per group).
 */
final class BikeFaces {
    private BikeFaces() {
    }

    static Object field(Object o, String name) {
        try {
            var f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static List<Face> of(ModelPart root, Map<String, ?> groups) {
        List<Face> out = new ArrayList<>();
        root.visit(new PoseStack(), (pose, path, index, cube) -> {
            String top = path.split("/").length > 1 ? path.split("/")[1] : path;
            Object group = groups.get(top);
            int argb = group == null ? 0xFFFFFFFF : 0xFF000000 | (group.toString().hashCode() & 0xFFFFFF);
            // (1.21.1: the cube's polygons and their vertices are package-private: read by reflection)
            for (Object poly : (Object[]) field(cube, "polygons")) {
                Object[] verts = (Object[]) field(poly, "vertices");
                int n = verts.length;
                double[] xyz = new double[3 * n];
                float[] uv = new float[2 * n];
                for (int i = 0; i < n; i++) {
                    // reversed: the reflection in y turns the winding round
                    Object v = verts[n - 1 - i];
                    Vector3f pos = (Vector3f) field(v, "pos");
                    Vector3f p = pose.pose().transformPosition(pos.x() / 16, pos.y() / 16, pos.z() / 16, new Vector3f());
                    xyz[3 * i] = p.x * 16;
                    xyz[3 * i + 1] = 24 - p.y * 16;
                    xyz[3 * i + 2] = p.z * 16;
                    uv[2 * i] = (float) field(v, "u");
                    uv[2 * i + 1] = (float) field(v, "v");
                }
                out.add(Flat.face(xyz, uv, argb, "bike texture", path + "#" + index));
            }
        });
        return out;
    }
}
