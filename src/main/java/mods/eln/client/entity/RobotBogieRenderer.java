package mods.eln.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import mods.eln.Eln;
import mods.eln.client.render.ElnRenderErrors;
import mods.eln.client.render.GlSubmit;
import mods.eln.gl.GL11;
import mods.eln.gl.GlFrame;
import mods.eln.misc.Obj3D;
import mods.eln.misc.UtilsClient;
import mods.eln.robotics.bogie.Protocol;
import mods.eln.robotics.bogie.RobotBogie;
import mods.eln.robotics.motion.Pose;
import mods.eln.robotics.rail.RobotRailBlock;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * A robot (model robot, cadmodels RobotParts) where its motion has it at this frame: the truck on the rail it is nearest,
 * turned to that rail's mount (in a cage: the carriage), and the body, always upright, turned as it faces.
 */
public class RobotBogieRenderer extends EntityRenderer<RobotBogie, RobotBogieRenderer.State> {
    public static class State extends EntityRenderState {
        /** Clockwise from above, degrees; 0 faces north. */
        float turn;
        @Nullable Direction mount;
        Protocol.State lamp = Protocol.State.IDLE;
        float hurtTime, damageTime;
        int hurtDir;
    }

    private @Nullable Obj3D obj;

    public RobotBogieRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(RobotBogie r, State s, float partial) {
        super.extractRenderState(r, s, partial);
        Pose p = r.pose(partial);
        s.x = p.x();
        s.y = p.y() - RobotBogie.SIZE / 2;
        s.z = p.z();
        s.turn = (float) Math.toDegrees(p.turn());
        BlockState rail = r.level().getBlockState(BlockPos.containing(p.x(), p.y(), p.z()));
        s.mount = rail.getBlock() instanceof RobotRailBlock ? RobotRailBlock.mount(rail) : null;
        s.lamp = r.shownState();
        s.hurtTime = r.getHurtTime() - partial;
        s.hurtDir = r.getHurtDir();
        s.damageTime = Math.max(r.getDamage() - partial, 0);
    }

    /** Its whole block: the truck reaches past the entity's box. */
    @Override
    protected AABB getBoundingBoxForCulling(RobotBogie r, float partial) {
        return super.getBoundingBoxForCulling(r, partial).inflate(0.1);
    }

    /** The model's floor to the rail's mount. */
    private static void toMount(PoseStack pose, Direction mount) {
        switch (mount) {
            case DOWN -> {
            }
            case UP -> pose.rotateDegrees(Axis.ZP, 180);
            case NORTH -> pose.rotateDegrees(Axis.XP, 90);
            case SOUTH -> pose.rotateDegrees(Axis.XP, -90);
            case WEST -> pose.rotateDegrees(Axis.ZP, -90);
            case EAST -> pose.rotateDegrees(Axis.ZP, 90);
        }
    }

    private static void lamp(Protocol.State s) {
        switch (s) {
            case IDLE -> GL11.glColor3f(0.25f, 0.9f, 0.3f);
            case FAULT -> GL11.glColor3f(1f, 0.2f, 0.12f);
            default -> GL11.glColor3f(1f, 0.75f, 0.2f);
        }
    }

    private void draw(State s, PoseStack pose, SubmitNodeCollector out, String... parts) {
        GlFrame frame = GlSubmit.open(pose);
        try {
            UtilsClient.glDefaultColor();
            for (String name : parts) {
                Obj3D.Obj3DPart part = obj.getPart(name);
                if (part == null) continue;
                if (name.equals("lamp")) {
                    lamp(s.lamp);
                    UtilsClient.drawLight(part);
                    UtilsClient.glDefaultColor();
                } else part.draw();
            }
        } catch (RuntimeException e) {
            ElnRenderErrors.report("robot", e);
        } finally {
            GlFrame.close();
        }
        GlSubmit.submit(frame, pose, out, s.lightCoords);
    }

    @Override
    public void submit(State s, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
        if (obj == null) obj = Eln.obj.getObj("robot");
        if (obj != null) {
            pose.pushPose();
            pose.translate(0, RobotBogie.SIZE / 2, 0);
            pose.pushPose();
            if (s.mount != null) toMount(pose, s.mount);
            draw(s, pose, out, s.mount == null ? "carriage" : "truck");
            pose.popPose();
            pose.rotateDegrees(Axis.YP, -s.turn);
            if (s.hurtTime > 0) pose.rotateDegrees(Axis.XP, Mth.sin(s.hurtTime) * s.hurtTime * s.damageTime / 10f * s.hurtDir);
            draw(s, pose, out, "body", "lamp");
            pose.popPose();
        }
        super.submit(s, pose, out, camera);
    }
}
