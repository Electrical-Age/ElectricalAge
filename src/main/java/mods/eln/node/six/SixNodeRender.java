package mods.eln.node.six;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.eln.client.render.ElnRenderErrors;
import mods.eln.client.render.GlSubmit;
import mods.eln.gl.GL11;
import mods.eln.gl.GlFrame;
import mods.eln.misc.Direction;
import mods.eln.misc.UtilsClient;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.phys.Vec3;

/**
 * Draws a six-node block's elements (1.12 SixNodeRender TESR). Each element render runs its 1.12 draw() against the
 * GL11 shim inside a GlFrame; the frame's batches are submitted as custom geometry. The render objects are read in
 * submit (not copied in extract): 1.21.1: drawn straight from the block entity in render().
 */
public class SixNodeRender<E extends SixNodeEntity> implements BlockEntityRenderer<E> {

    /** Only blocks with elements or glowing cables (voxel blocks of plain cables and pipes are drawn by their block model). */
    @Override
    public boolean shouldRender(E be, Vec3 cameraPosition) {
        if (be instanceof mods.eln.node.voxel.VoxelNodeEntity v && !v.clientGlow.isEmpty())
            return BlockEntityRenderer.super.shouldRender(be, cameraPosition);
        for (SixNodeElementRender r : be.elementRenderList) if (r != null) return BlockEntityRenderer.super.shouldRender(be, cameraPosition);
        return false;
    }

    /**
     * A device whose model reaches out of its block (a street light, a long suspended lamp) widens the box, or it
     * vanished whenever its own block was off screen (AGE 6a84416c). Plain blocks keep the block's box.
     */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox(E be) {
        int reach = 0;
        for (SixNodeElementRender r : be.elementRenderList) if (r != null) reach = Math.max(reach, r.renderReach());
        return new net.minecraft.world.phys.AABB(be.getBlockPos()).inflate(reach);
    }

    @Override
    public void render(E be, float partialTicks, PoseStack poseStack, MultiBufferSource buffers, int light, int overlay) {
        SixNodeElementRender[] renders = be.elementRenderList;
        java.util.List<float[]> glow = be instanceof mods.eln.node.voxel.VoxelNodeEntity v ? v.clientGlow : java.util.List.of();
        int daylight = glow.isEmpty() ? 0 : mods.eln.misc.UtilsClient.hooks.skyLight(be.getLevel(), be.getBlockPos());
        GlFrame frame = GlSubmit.open(poseStack);
        try {
            GL11.glTranslatef(.5f, .5f, .5f);
            for (int idx = 0; idx < SixNode.SLOTS; idx++) {
                SixNodeElementRender render = renders[idx];
                if (render == null) continue;
                UtilsClient.glDefaultColor();
                GL11.glPushMatrix();
                GL11.glTranslatef(render.ox / 16f, render.oy / 16f, render.oz / 16f);   // (off centre: a slot past the faces)
                render.side.glRotateXnRef();
                GL11.glTranslatef(-0.5f, 0f, 0f);
                if (render.burnt && render.drawBurnt()) {
                    GL11.glPopMatrix();
                    continue;
                }
                render.draw();
                GL11.glPopMatrix();
                if (render.burnt) {
                    // 1.12 BurntRender.overlay: the same draw again, multiplied in soot
                    frame.soot = true;
                    UtilsClient.glDefaultColor();
                    GL11.glPushMatrix();
                    GL11.glTranslatef(render.ox / 16f, render.oy / 16f, render.oz / 16f);
                    render.side.glRotateXnRef();
                    GL11.glTranslatef(-0.5f, 0f, 0f);
                    render.draw();
                    GL11.glPopMatrix();
                    frame.soot = false;
                }
            }
            mods.eln.misc.Incandescence.drawCableGlow(glow, daylight);
        } catch (RuntimeException e) {
            ElnRenderErrors.report("six-node", e);
        } finally {
            GlFrame.close();
        }
        GlSubmit.submit(frame, poseStack, buffers, light);
    }
}
