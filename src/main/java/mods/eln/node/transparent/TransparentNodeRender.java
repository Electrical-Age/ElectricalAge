package mods.eln.node.transparent;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.eln.client.render.ElnRenderErrors;
import mods.eln.client.render.GlSubmit;
import mods.eln.gl.GL11;
import mods.eln.gl.GlFrame;
import mods.eln.misc.UtilsClient;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Draws a transparent-node device (1.12 TransparentNodeRender TESR) through the GL11 shim; see SixNodeRender. */
public class TransparentNodeRender implements BlockEntityRenderer<TransparentNodeEntity, TransparentNodeRender.State> {
    public static class State extends BlockEntityRenderState {
        TransparentNodeElementRender render;
        TransparentNodeEntity entity;
        /** Beyond the renderer's range: a far frame, which only keeps the chunk's copy current. */
        boolean far;
        /** Drawn by {@link #onExtract} while its section is not: everything, none of it left to the chunk. */
        boolean offSection;
    }

    /** The frame being extracted (counts {@link #onExtract} calls), stamped on each device the game extracts itself. */
    private static long frame;
    /**
     * After the game's own extraction: a device that reaches past its block whose section was not drawn (out of view or
     * hidden), while what it draws is in view, is extracted here. The game draws a block entity only with its section,
     * so an autominer's drill pipe vanished as soon as the miner's section left the view (lashtear 1578272478382399630).
     */
    public static void onExtract(net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent e) {
        long now = frame++;
        var reaching = TransparentNodeElementRender.REACHING;
        if (reaching.isEmpty()) return;
        var mc = net.minecraft.client.Minecraft.getInstance();
        var dispatcher = mc.levelRenderer.blockEntityRenderDispatcher();
        long fade = net.minecraft.util.Util.toMillis(mc.options.chunkSectionFadeInTime().get());
        float partial = e.getRenderState().worldPartialTicks;
        for (var it = reaching.iterator(); it.hasNext(); ) {
            TransparentNodeEntity be = it.next();
            if (be.isRemoved() || be.getLevel() != e.getLevel() || be.elementRender == null || be.elementRender.renderBounds() == null) {
                it.remove();
                continue;
            }
            // (extracted by the game this frame; or its section is not meshed and faded in, when the game draws none)
            if (be.extractedFrame == now || !mc.levelRenderer.isSectionCompiledAndVisible(be.getBlockPos(), fade)) continue;
            var state = dispatcher.tryExtractRenderState(be, partial, null, false, e.getFrustum());
            if (state instanceof State s && !s.far) {
                s.offSection = true;
                e.getRenderState().blockEntityRenderStates.add(s);
            }
        }
    }

    /** Within the renderer's range: from the nearest point of what it draws, for a device that reaches past its block. */
    private boolean near(TransparentNodeEntity be, Vec3 cameraPosition) {
        AABB r = be.elementRender == null ? null : be.elementRender.renderBounds();
        if (r == null) return BlockEntityRenderer.super.shouldRender(be, cameraPosition);
        double d = getViewDistance();
        return r.distanceToSqr(cameraPosition) < d * d;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(TransparentNodeEntity be, State state, float partialTicks, Vec3 cameraPosition,
                                   ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(be, state, partialTicks, cameraPosition, breakProgress);
        state.render = be.elementRender;
        state.entity = be;
        state.offSection = false;
        be.extractedFrame = frame;
        // (the same answer shouldRender got: the same camera position in the same frame)
        state.far = !near(be, cameraPosition);
    }

    /** Beyond the renderer's range, a device that bakes is drawn when it is due a far frame. */
    @Override
    public boolean shouldRender(TransparentNodeEntity be, Vec3 cameraPosition) {
        if (near(be, cameraPosition)) return true;
        return be.elementRender != null && !be.elementRender.burnt && mods.eln.client.render.bake.ChunkBake.farDue(be);
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.render == null || state.far && state.render.burnt) return;
        long probe = mods.eln.gl.RenderProbe.start();
        GlFrame frame = GlSubmit.openBlock(poseStack);
        // (a burnt device draws twice, the second time as a soot overlay that needs the first one's depth)
        // (and its baked copy from before it burnt leaves the chunk: nothing else unsettles it, and the chunk kept drawing
        // the unburnt device under the soot, which z-fought with it: Baughn 2026-12-02)
        if (state.render.burnt) {
            frame.noBake(mods.eln.gl.Bake.BURNT);
            mods.eln.client.render.bake.ChunkBake.forget(state.entity);
        }
        // (its section is not drawn, so neither is its baked copy: the frame draws everything, and touches no bake state)
        else if (!state.offSection) mods.eln.client.render.bake.ChunkBake.attach(frame, state.entity, state.far);
        if (mods.eln.gl.BakeStats.ON && !state.far) mods.eln.gl.BakeStats.device(state.blockPos.asLong(), state.render.getClass().getSimpleName());
        try {
            GL11.glTranslatef(.5f, .5f, .5f);
            UtilsClient.glDefaultColor();
            long wreck = state.render.wrecked ? state.blockPos.asLong() * 0x9E3779B97F4A7C15L | 1 : 0;
            frame.wreck(wreck);
            if (wreck != 0) frame.tear(state.render.transparentNodedescriptor.wreckShell());
            GL11.glPushMatrix();
            state.render.draw();
            GL11.glPopMatrix();
            if (state.render.burnt) {
                frame.wreck(wreck);
                frame.soot = true;
                UtilsClient.glDefaultColor();
                state.render.draw();
                frame.soot = false;
            }
            frame.wreck(0);
        } catch (RuntimeException e) {
            ElnRenderErrors.report("transparent-node", e);
        } finally {
            mods.eln.gl.BakeStats.endDevice();
            GlFrame.close();
            if (probe != 0) mods.eln.gl.RenderProbe.device(probe, state.far);
        }
        if (!state.far) GlSubmit.submit(frame, poseStack, collector, state.lightCoords);
    }

    /** Multiblock devices (turbines, solar panels, poles) reach past their block: don't cull them by it. */
    @Override
    public AABB getRenderBoundingBox(TransparentNodeEntity be) {
        var r = be.elementRender == null ? null : be.elementRender.renderBounds();
        if (r != null) return r;
        return new AABB(be.getBlockPos()).inflate(3);
    }
}
