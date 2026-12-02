package mods.eln.node.six;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.eln.client.render.ElnRenderErrors;
import mods.eln.client.render.GlSubmit;
import mods.eln.gl.GL11;
import mods.eln.gl.GlFrame;
import mods.eln.misc.Direction;
import mods.eln.misc.UtilsClient;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Draws a six-node block's elements (1.12 SixNodeRender TESR). Each element render runs its 1.12 draw() against the
 * GL11 shim inside a GlFrame; the frame's batches are submitted as custom geometry. The render objects are read in
 * submit (not copied in extract): extract and submit run on the render thread in the same frame (P3 plan, point 5).
 */
public class SixNodeRender<E extends SixNodeEntity> implements BlockEntityRenderer<E, SixNodeRender.State> {
    public static class State extends BlockEntityRenderState {
        SixNodeElementRender[] renders = new SixNodeElementRender[SixNode.SLOTS];
        /** A voxel block's glowing thermal cable boxes (Incandescence). */
        java.util.List<float[]> glow = java.util.List.of();
        int daylight;
        SixNodeEntity entity;
        /** Beyond the renderer's range: a far frame, which only keeps the chunk's copy current. */
        boolean far;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    /**
     * Only blocks with elements or glowing cables (voxel blocks of plain cables and pipes are drawn by their block
     * model). Beyond the renderer's range, a block with elements is drawn when it is due a far frame.
     */
    @Override
    public boolean shouldRender(E be, Vec3 cameraPosition) {
        boolean elements = false;
        for (SixNodeElementRender r : be.elementRenderList) if (r != null) elements = true;
        boolean glow = be instanceof mods.eln.node.voxel.VoxelNodeEntity v && !v.clientGlow.isEmpty();
        if (!elements) mods.eln.client.render.bake.ChunkBake.forget(be);   // (else its last device's baked copy stayed)
        if (!elements && !glow) return false;
        if (BlockEntityRenderer.super.shouldRender(be, cameraPosition)) return true;
        return elements && mods.eln.client.render.bake.ChunkBake.farDue(be);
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
    public void extractRenderState(E be, State state, float partialTicks, Vec3 cameraPosition,
                                   ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(be, state, partialTicks, cameraPosition, breakProgress);
        System.arraycopy(be.elementRenderList, 0, state.renders, 0, SixNode.SLOTS);
        state.entity = be;
        // (the same answer shouldRender got: the same camera position in the same frame)
        state.far = !BlockEntityRenderer.super.shouldRender(be, cameraPosition);
        state.glow = be instanceof mods.eln.node.voxel.VoxelNodeEntity v ? v.clientGlow : java.util.List.of();
        state.daylight = state.glow.isEmpty() ? 0 : mods.eln.misc.UtilsClient.hooks.skyLight(be.getLevel(), be.getBlockPos());
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        long probe = mods.eln.gl.RenderProbe.start();
        GlFrame frame = GlSubmit.openBlock(poseStack);
        mods.eln.client.render.bake.ChunkBake.attach(frame, state.entity, state.far);
        if (mods.eln.gl.BakeStats.ON && !state.far) mods.eln.gl.BakeStats.device(state.blockPos.asLong(), "six");
        try {
            GL11.glTranslatef(.5f, .5f, .5f);
            for (int idx = 0; idx < SixNode.SLOTS; idx++) {
                SixNodeElementRender render = state.renders[idx];
                if (render == null || state.far && render.burnt) continue;
                if (mods.eln.gl.BakeStats.ON) mods.eln.gl.BakeStats.label(render.getClass().getSimpleName());
                UtilsClient.glDefaultColor();
                frame.bakePause = render.burnt;   // (its soot overlay needs the depth of its own draw)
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
                    // 1.12 BurntRender.overlay: the same draw again, drawn again under ash (GlFrame.soot)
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
            frame.bakePause = false;
            if (!state.far) {
                if (mods.eln.gl.BakeStats.ON) mods.eln.gl.BakeStats.label("cable-glow");
                mods.eln.misc.Incandescence.drawCableGlow(state.glow, state.daylight);
            }
        } catch (RuntimeException e) {
            ElnRenderErrors.report("six-node", e);
        } finally {
            mods.eln.gl.BakeStats.endDevice();
            GlFrame.close();
            if (probe != 0) mods.eln.gl.RenderProbe.device(probe, state.far);
        }
        if (!state.far) GlSubmit.submit(frame, poseStack, collector, state.lightCoords);
    }
}
