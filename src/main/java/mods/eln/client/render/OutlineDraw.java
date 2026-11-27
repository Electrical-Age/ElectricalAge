package mods.eln.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 1.21.1 backport: a shape's edges as lines (26.x submitShapeOutline), at an offset from the pose's origin. */
public final class OutlineDraw {
    private OutlineDraw() {
    }

    public static void shape(PoseStack pose, MultiBufferSource buffers, VoxelShape shape, double x, double y, double z, int argb) {
        VertexConsumer vc = buffers.getBuffer(RenderType.lines());
        PoseStack.Pose p = pose.last();
        float a = (argb >>> 24) / 255f, r = (argb >> 16 & 255) / 255f, g = (argb >> 8 & 255) / 255f, b = (argb & 255) / 255f;
        shape.forAllEdges((x0, y0, z0, x1, y1, z1) -> {
            float dx = (float) (x1 - x0), dy = (float) (y1 - y0), dz = (float) (z1 - z0);
            float l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (l > 0) {
                dx /= l;
                dy /= l;
                dz /= l;
            }
            vc.addVertex(p, (float) (x + x0), (float) (y + y0), (float) (z + z0)).setColor(r, g, b, a).setNormal(p, dx, dy, dz);
            vc.addVertex(p, (float) (x + x1), (float) (y + y1), (float) (z + z1)).setColor(r, g, b, a).setNormal(p, dx, dy, dz);
        });
    }
}
