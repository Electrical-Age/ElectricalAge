package mods.eln.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import mods.eln.bed.Bed;
import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import mods.eln.bed.TrailerBed;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** A bed: its plot's blocks and their block entities, drawn where the bed stands. */
public class TrailerBedRenderer extends EntityRenderer<TrailerBed, TrailerBedRenderer.State> {
    public static class State extends EntityRenderState {
        @Nullable BlockPos anchor;
        final Quaternionf turn = new Quaternionf();
        final List<MovingBlockRenderState> blocks = new ArrayList<>();
        final List<BlockEntityRenderState> devices = new ArrayList<>();
        @Nullable VoxelShape outline;
        BlockPos outlined = BlockPos.ZERO;
    }

    /** A plain block on the deck, lit as the place where it really is, or by the lamps beside it there. */
    private static final class OnDeck extends MovingBlockRenderState {
        private final int sky, block;
        private final net.minecraft.world.level.Level level;

        OnDeck(BlockPos place, net.minecraft.world.level.Level l) {
            level = l;
            lightEngine = l.getLightEngine();
            sky = l.getBrightness(LightLayer.SKY, place);
            block = l.getBrightness(LightLayer.BLOCK, place);
        }

        @Override
        public int getBrightness(LightLayer layer, BlockPos p) {
            return layer == LightLayer.SKY ? sky : Math.max(block, level.getBrightness(LightLayer.BLOCK, p));
        }

        @Override
        public int getRawBrightness(BlockPos p, int darkening) {
            return Math.max(getBrightness(LightLayer.BLOCK, p), sky - darkening);
        }
    }

    public TrailerBedRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    /** What is under the crosshair, a bed's block if that is nearer than `was`. */
    public static HitResult pick(LocalPlayer p, Entity camera, float partial, HitResult was) {
        Vec3 eye = camera.getEyePosition(partial);
        double reach = p.blockInteractionRange();
        double best = was.getType() == HitResult.Type.MISS ? reach * reach : Math.min(reach * reach, was.getLocation().distanceToSqr(eye));
        Vec3 to = eye.add(camera.getViewVector(partial).scale(reach));
        HitResult found = was;
        var box = new BoundingBox3d(Math.min(eye.x, to.x), Math.min(eye.y, to.y), Math.min(eye.z, to.z), Math.max(eye.x, to.x), Math.max(eye.y, to.y), Math.max(eye.z, to.z));
        for (var s : SableCompanion.INSTANCE.getAllIntersecting(p.level(), box)) {
            if (!(s instanceof Bed b)) continue;   // (Sable's own are its to pick)
            Pose3dc pose = b.renderPose(partial);
            Vec3 from = pose.transformPositionInverse(eye);
            BlockHitResult h = p.level().clip(new ClipContext(from, pose.transformPositionInverse(to), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
            double d = h.getLocation().distanceToSqr(from);
            if (h.getType() == HitResult.Type.MISS || d >= best) continue;
            best = d;
            found = h;
        }
        return found;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    protected AABB getBoundingBoxForCulling(TrailerBed e, float partial) {
        return super.getBoundingBoxForCulling(e, partial).inflate(PlotGrid.MAX_Z + PlotGrid.HEIGHT + 2);
    }

    @Override
    public void extractRenderState(TrailerBed e, State s, float partial) {
        super.extractRenderState(e, s, partial);
        s.blocks.clear();
        s.devices.clear();
        s.outline = null;
        s.anchor = null;
        Bed bed = e.bed();
        if (bed == null) return;
        s.anchor = PlotGrid.anchor(bed.plot);
        Pose3dc pose = bed.renderPose(partial);
        s.turn.set(pose.orientation());
        Minecraft mc = Minecraft.getInstance();
        Vec3 camera = pose.transformPositionInverse(mc.gameRenderer.mainCamera().position());
        var l = mc.level;
        for (BlockPos p : PlotGrid.room(bed.plot)) {
            BlockState b = l.getBlockState(p);
            if (b.isAir()) continue;
            BlockPos at = p.immutable();
            if (b.getRenderShape() == RenderShape.MODEL) {
                MovingBlockRenderState m = new OnDeck(BedCompanion.place(l, at), l);
                m.randomSeedPos = at;
                m.blockPos = at;
                m.blockState = b;
                m.biome = l.getBiome(e.blockPosition());
                m.cardinalLighting = l.cardinalLighting();
                m.modelData = l.getModelData(at);
                s.blocks.add(m);
            }
            BlockEntity be = l.getBlockEntity(at);
            if (be != null) device(mc, be, s, partial, camera);
        }
        if (mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK && PlotGrid.contains(h.getBlockPos())
            && PlotGrid.plotOf(h.getBlockPos().getX() >> 4, h.getBlockPos().getZ() >> 4) == bed.plot) {
            s.outlined = h.getBlockPos();
            s.outline = l.getBlockState(s.outlined).getShape(l, s.outlined, CollisionContext.of(mc.player));
        }
    }

    private static <E extends BlockEntity, S extends BlockEntityRenderState> void device(Minecraft mc, E be, State s, float partial, Vec3 camera) {
        BlockEntityRenderer<E, S> r = mc.getBlockEntityRenderDispatcher().getRenderer(be);
        if (r == null) return;
        S d = r.createRenderState();
        r.extractRenderState(be, d, partial, camera, null);
        d.lightCoords = s.lightCoords;   // (its own is the plot's)
        s.devices.add(d);
    }

    private static void at(PoseStack pose, State s, BlockPos p) {
        pose.translate(p.getX() - s.anchor.getX() - 0.5, p.getY() - s.anchor.getY() - 1, p.getZ() - s.anchor.getZ() - (PlotGrid.MIN_Z + PlotGrid.MAX_Z + 1) / 2.0);
    }

    @Override
    public void submit(State s, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
        super.submit(s, pose, out, camera);
        if (s.anchor == null) return;
        pose.pushPose();
        pose.rotate(s.turn);
        for (MovingBlockRenderState b : s.blocks) {
            pose.pushPose();
            at(pose, s, b.blockPos);
            out.submitMovingBlock(pose, b, 0);
            pose.popPose();
        }
        for (BlockEntityRenderState d : s.devices) {
            pose.pushPose();
            at(pose, s, d.blockPos);
            Minecraft.getInstance().getBlockEntityRenderDispatcher().submit(d, pose, out, camera);
            pose.popPose();
        }
        if (s.outline != null && !s.outline.isEmpty()) {
            pose.pushPose();
            at(pose, s, s.outlined);
            out.submitShapeOutline(pose, s.outline, RenderTypes.lines(), 0x66000000, Minecraft.getInstance().gameRenderer.gameRenderState().windowRenderState.appropriateLineWidth, false);
            pose.popPose();
        }
        pose.popPose();
    }
}
