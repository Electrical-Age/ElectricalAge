package mods.eln.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import mods.eln.gl.GlFrame;
import mods.eln.misc.UtilsClient;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;

import java.util.List;
import java.util.Map;

/** Writes a closed {@link GlFrame}'s vertex batches into a buffer source, one RenderType per batch key (P3). */
public final class GlSubmit {
    private GlSubmit() {
    }

    public static RenderType renderType(GlFrame.Key key) {
        if (key.blend() == GlFrame.Blend.LINES) return RenderType.lines();
        return ElnPipelines.type(key, key.texture() != null ? key.texture() : UtilsClient.WHITE);
    }

    /** Open a frame based on the renderer's pose (vertices come out in pose space). */
    public static GlFrame open(PoseStack poseStack) {
        PoseStack.Pose p = poseStack.last();
        return GlFrame.open(p.pose(), p.normal());
    }

    /** Write every batch of the frame (call after GlFrame.close()); light = the block's packed light coords. */
    public static void submit(GlFrame frame, PoseStack poseStack, MultiBufferSource buffers, int light) {
        // extras last, from a copy: an item drawn by EA's own item renderer (an x-ray scanner in a battery charger)
        // reopens the shared frame, which clears its batches and extras (that crashed the game)
        List<GlFrame.Extra> extras = frame.extras().isEmpty() ? List.of() : new java.util.ArrayList<>(frame.extras());
        for (Map.Entry<GlFrame.Key, GlFrame.Batch> e : frame.batches().entrySet()) {
            GlFrame.Batch b = e.getValue();
            if (b.floats == 0) continue;
            GlFrame.Key key = e.getKey();
            int l = key.fullBright() ? LightTexture.FULL_BRIGHT : light;
            float[] d = b.data;
            int n = b.floats;
            // the frame was opened with this pose: vertices and normals are already in its space
            if (key.blend() == GlFrame.Blend.LINES) {
                VertexConsumer vc = buffers.getBuffer(RenderType.lines());
                for (int i = 0; i < n; i += GlFrame.STRIDE)
                    vc.addVertex(d[i], d[i + 1], d[i + 2]).setColor(Float.floatToRawIntBits(d[i + 5]))
                        .setNormal(d[i + 6], d[i + 7], d[i + 8]);
                continue;
            }
            VertexConsumer vc = buffers.getBuffer(renderType(key));
            boolean lit = key.lit();
            for (int i = 0; i < n; i += GlFrame.STRIDE) {
                vc.addVertex(d[i], d[i + 1], d[i + 2])
                    .setColor(Float.floatToRawIntBits(d[i + 5]))
                    .setUv(d[i + 3], d[i + 4])
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(l);
                // unlit (1.12 GL_LIGHTING off): an up normal, which vanilla's two level lights shade fully
                if (lit) vc.setNormal(d[i + 6], d[i + 7], d[i + 8]);
                else vc.setNormal(0, 1, 0);
            }
        }
        submitExtras(extras, buffers, light);
    }

    /** Text and items the frame recorded, each at its own matrix (already in pose space). */
    static void submitExtras(List<GlFrame.Extra> extras, MultiBufferSource buffers, int light) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        for (GlFrame.Extra e : extras) {
            PoseStack ps = new PoseStack();
            ps.last().pose().set(e.matrix());
            ps.last().normal().set(new org.joml.Matrix3f(e.matrix()).invert().transpose());
            if (e.payload() instanceof GlFrame.Text t) {
                int argb = (t.color() & 0xFF000000) == 0 ? t.color() | 0xFF000000 : t.color();
                mc.font.drawInBatch(net.minecraft.network.chat.Component.literal(t.text()).getVisualOrderText(), t.x(), t.y(), argb, false,
                    ps.last().pose(), buffers, net.minecraft.client.gui.Font.DisplayMode.POLYGON_OFFSET, 0,
                    t.fullBright() ? LightTexture.FULL_BRIGHT : light);
            } else if (e.payload() instanceof GlFrame.FlatItem flat) {
                // lying flat: the item-frame view (generated items one block across, with their pixel-deep thickness)
                mc.getItemRenderer().renderStatic(flat.stack(), ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, ps, buffers, mc.level, 0);
            } else if (e.payload() instanceof net.minecraft.world.item.ItemStack stack) {
                // 1.12 drew an EntityItem: half a block, bottom at the origin
                ps.translate(0, 0.125f, 0);
                ps.scale(0.5f, 0.5f, 0.5f);
                mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.GROUND, light, OverlayTexture.NO_OVERLAY, ps, buffers, mc.level, 0);
            }
        }
    }
}
