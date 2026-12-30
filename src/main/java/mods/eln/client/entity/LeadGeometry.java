package mods.eln.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** A slack rubber lead between two points: a square section swept along a parabola. (GridRender's catenary is a display list made once
 *  for two fixed ends; vanilla's leash is a flat brown ribbon.) */
final class LeadGeometry {
    private static final Identifier RUBBER = Identifier.withDefaultNamespace("textures/block/black_concrete.png");
    static final int PIECES = 14;
    /** Half its thickness, and how far its middle hangs (blocks; a share of its length more). */
    static final double HALF = 0.032, SAG = 0.12, SAG_SHARE = 0.12;

    private LeadGeometry() {
    }

    static Vec3 at(Vec3 from, Vec3 to, double t) {
        double sag = SAG + SAG_SHARE * from.distanceTo(to);
        return from.lerp(to, t).subtract(0, 4 * sag * t * (1 - t), 0);
    }

    static void submit(Vec3 from, Vec3 to, int light, PoseStack pose, SubmitNodeCollector out) {
        out.submitCustomGeometry(pose, RenderTypes.entitySolid(RUBBER), (p, vc) -> {
            Vec3 along = to.subtract(from).multiply(1, 0, 1);
            Vec3 side = along.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : new Vec3(-along.z, 0, along.x).normalize();
            Vec3[][] ring = new Vec3[PIECES + 1][];
            Vec3[] ups = new Vec3[PIECES + 1];
            for (int i = 0; i <= PIECES; i++) {
                double t = i / (double) PIECES;
                Vec3 c = at(from, to, t), dir = at(from, to, t + 0.01).subtract(at(from, to, t - 0.01)).normalize();
                Vec3 up = ups[i] = side.cross(dir).normalize(), s = side.scale(HALF), u = up.scale(HALF);
                ring[i] = new Vec3[]{c.add(s).add(u), c.subtract(s).add(u), c.subtract(s).subtract(u), c.add(s).subtract(u)};
            }
            for (int i = 0; i < PIECES; i++) for (int k = 0; k < 4; k++) {
                Vec3 n = k == 0 ? ups[i] : k == 1 ? side.reverse() : k == 2 ? ups[i].reverse() : side;
                Vec3[] q = {ring[i][k], ring[i][(k + 1) % 4], ring[i + 1][(k + 1) % 4], ring[i + 1][k]};
                // (counter-clockwise seen from outside, or its back would be culled)
                boolean turn = q[1].subtract(q[0]).cross(q[2].subtract(q[0])).dot(n) < 0;
                for (int j = 0; j < 4; j++) vertex(p, vc, q[turn ? 3 - j : j], n, j, light);
            }
        });
    }

    private static void vertex(PoseStack.Pose p, VertexConsumer vc, Vec3 at, Vec3 n, int corner, int light) {
        vc.addVertex(p, (float) at.x, (float) at.y, (float) at.z).setColor(0xFFFFFFFF).setUv(corner == 1 || corner == 2 ? 0.25f : 0, corner >= 2 ? 0.25f : 0)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, (float) n.x, (float) n.y, (float) n.z);
    }
}
