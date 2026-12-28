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
import mods.eln.robotics.module.ModuleType;
import mods.eln.robotics.module.RobotModule;
import mods.eln.robotics.module.RobotPart;
import mods.eln.robotics.rail.RobotRailBlock;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A robot (model robot, cadmodels RobotParts): the truck on the rail it is nearest,
 * turned to that rail's mount (in a cage: the carriage), and the body, always upright, turned as it faces, with what is
 * bolted onto it (cadmodels RobotModules).
 */
public class RobotBogieRenderer extends EntityRenderer<RobotBogie, RobotBogieRenderer.State> {
    public static class State extends EntityRenderState {
        float yRot;
        @Nullable Direction mount;
        Protocol.State lamp = Protocol.State.IDLE;
        float hurtTime, damageTime;
        int hurtDir;
        /** What is bolted on, the core (type null) first; none: empty. */
        final List<Module> modules = new ArrayList<>();
        double mast;
        float blade;
    }

    /** One of them, where it is in the robot's frame, `end`: moved out with the mast; links: the sides something is bolted to. */
    private record Module(@Nullable ModuleType type, Vec3i at, @Nullable Direction end, Direction facing, List<Direction> links) {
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
        s.yRot = r.getYRot(partial);
        BlockState rail = r.level().getBlockState(BlockPos.containing(s.x, s.y + RobotBogie.SIZE / 2, s.z));
        s.mount = rail.getBlock() instanceof RobotRailBlock ? RobotRailBlock.mount(rail) : null;
        s.lamp = r.shownState();
        s.hurtTime = r.getHurtTime() - partial;
        s.hurtDir = r.getHurtDir();
        s.damageTime = Math.max(r.getDamage() - partial, 0);
        s.modules.clear();
        s.mast = r.mast(partial);
        s.blade = r.blade(partial);
        if (r.modules.all().isEmpty()) return;
        s.modules.add(new Module(null, Vec3i.ZERO, null, Direction.NORTH, r.modules.links(Vec3i.ZERO)));
        RobotModule tip = r.modules.tip();
        for (RobotModule m : r.modules.all())
            s.modules.add(new Module(m.type, m.at, m == tip ? r.modules.mast().facing() : null, m.facing(), r.modules.links(m.at)));
    }

    /** Its whole block: the truck reaches past the entity's box. */
    @Override
    protected AABB getBoundingBoxForCulling(RobotBogie r, float partial) {
        AABB b = super.getBoundingBoxForCulling(r, partial).inflate(0.1);
        for (var p : r.getParts()) b = b.minmax(p.getBoundingBox().inflate(p instanceof RobotPart q && q.module.type == ModuleType.SAW ? 0.6 : 0.4));
        return b;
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

    /** What is drawn to the north, turned to this side. */
    private static void toSide(Direction d) {
        switch (d) {
            case NORTH -> {
            }
            case SOUTH -> GL11.glRotatef(180, 0, 1, 0);
            case WEST -> GL11.glRotatef(90, 0, 1, 0);
            case EAST -> GL11.glRotatef(-90, 0, 1, 0);
            case UP -> GL11.glRotatef(90, 1, 0, 0);
            case DOWN -> GL11.glRotatef(-90, 1, 0, 0);
        }
    }

    private static void part(String model, String part) {
        Obj3D o = Eln.obj.getObj(model);
        Obj3D.Obj3DPart p = o == null ? null : o.getPart(part);
        if (p != null) p.draw();
    }

    /** The mast's four tubes, drawn hanging from 1/4 above its case's floor, their length shared out over how far they are out. */
    private static void tubes(double out) {
        double top = 4 / 16.0, each = (out + top) / 4;
        for (int i = 0; i < 4; i++) {
            double floor = top - (i + 1), y = top - each * (i + 1);   // (the tube's lower end as drawn, and where it goes; from the block's floor)
            GL11.glPushMatrix();
            GL11.glTranslated(0, y - 0.5, 0);
            GL11.glPushMatrix();
            GL11.glScaled(1, each, 1);
            GL11.glTranslated(0, 0.5 - floor, 0);
            part("robotmast", "tube" + i);
            GL11.glPopMatrix();
            GL11.glTranslated(0, 0.5 - floor, 0);
            part("robotmast", "collar" + i);
            GL11.glPopMatrix();
        }
    }

    private void modules(State s, PoseStack pose, SubmitNodeCollector out) {
        GlFrame frame = GlSubmit.open(pose);
        try {
            UtilsClient.glDefaultColor();
            for (Module m : s.modules) {
                GL11.glPushMatrix();
                double by = m.end == null ? 0 : s.mast;
                Direction e = m.end == null ? Direction.NORTH : m.end;
                GL11.glTranslated(m.at.getX() + by * e.getStepX(), m.at.getY() + by * e.getStepY(), m.at.getZ() + by * e.getStepZ());
                for (Direction d : m.links) {
                    GL11.glPushMatrix();
                    toSide(d);
                    part(m.type == null ? "robotlinkbody" : "robotlink", "main");
                    GL11.glPopMatrix();
                }
                if (m.type != null) switch (m.type) {
                    case FRAME -> part("robotframe", "main");
                    case CRATE -> part("robotcrate", "main");
                    case MAST -> {
                        toSide(m.facing);
                        GL11.glRotatef(90, 1, 0, 0);   // (drawn hanging down)
                        part("robotmast", "main");
                        tubes(s.mast);
                    }
                    case SAW -> {
                        toSide(m.facing);
                        part("robotsaw", "main");
                        GL11.glTranslated(0, 0, -5.5 / 16 * s.blade);   // (RobotModules.REACH)
                        part("robotsaw", "blade");
                    }
                }
                GL11.glPopMatrix();
            }
        } catch (RuntimeException e) {
            ElnRenderErrors.report("robot modules", e);
        } finally {
            GlFrame.close();
        }
        GlSubmit.submit(frame, pose, out, s.lightCoords);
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
            pose.rotateDegrees(Axis.YP, 180 - s.yRot);
            if (s.hurtTime > 0) pose.rotateDegrees(Axis.XP, Mth.sin(s.hurtTime) * s.hurtTime * s.damageTime / 10f * s.hurtDir);
            draw(s, pose, out, "body", "lamp");
            if (!s.modules.isEmpty()) modules(s, pose, out);
            pose.popPose();
        }
        super.submit(s, pose, out, camera);
    }
}
