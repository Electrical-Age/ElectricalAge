package mods.eln.node.transparent;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.eln.client.render.ElnRenderErrors;
import mods.eln.client.render.GlSubmit;
import mods.eln.gl.GL11;
import mods.eln.gl.GlFrame;
import mods.eln.misc.UtilsClient;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.phys.AABB;

/** Draws a transparent-node device (1.12 TransparentNodeRender TESR) through the GL11 shim; see SixNodeRender. */
public class TransparentNodeRender implements BlockEntityRenderer<TransparentNodeEntity> {

    @Override
    public void render(TransparentNodeEntity be, float partialTicks, PoseStack poseStack, MultiBufferSource buffers, int light, int overlay) {
        TransparentNodeElementRender render = be.elementRender;
        if (render == null) return;
        GlFrame frame = GlSubmit.open(poseStack);
        try {
            GL11.glTranslatef(.5f, .5f, .5f);
            UtilsClient.glDefaultColor();
            GL11.glPushMatrix();
            render.draw();
            GL11.glPopMatrix();
            if (render.burnt) {
                frame.soot = true;
                UtilsClient.glDefaultColor();
                render.draw();
                frame.soot = false;
            }
        } catch (RuntimeException e) {
            ElnRenderErrors.report("transparent-node", e);
        } finally {
            GlFrame.close();
        }
        GlSubmit.submit(frame, poseStack, buffers, light);
    }

    /** Multiblock devices (turbines, solar panels, poles) reach past their block: don't cull them by it. */
    @Override
    public AABB getRenderBoundingBox(TransparentNodeEntity be) {
        var r = be.elementRender == null ? null : be.elementRender.renderBounds();
        if (r != null) return r;
        return new AABB(be.getBlockPos()).inflate(3);
    }
}
