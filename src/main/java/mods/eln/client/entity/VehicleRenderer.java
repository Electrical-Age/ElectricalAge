package mods.eln.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import mods.eln.vehicle.RiddenVehicle;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;

/** A ridden vehicle turned to its heading; hit, it rocks like a boat. The subclass draws its model, one draw per dye group. */
abstract class VehicleRenderer<V extends RiddenVehicle, S extends VehicleRenderState> extends EntityRenderer<V, S> {
    VehicleRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    /** Lean it, in the frame of its heading (the ground at 0), before a hit rocks it. */
    void lean(S s, PoseStack pose) {
    }

    /** Submit the model, in model space (y down, the ground at 24 px). */
    abstract void draw(S s, PoseStack pose, SubmitNodeCollector out);

    @Override
    public void extractRenderState(V v, S s, float a) {
        super.extractRenderState(v, s, a);
        s.yRot = v.getYRot(a);
        s.colors = v.colors();
        s.hurtTime = v.getHurtTime() - a;
        s.hurtDir = v.getHurtDir();
        s.damageTime = Math.max(v.getDamage() - a, 0);
    }

    @Override
    public void submit(S s, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
        pose.pushPose();
        pose.rotateDegrees(Axis.YP, 180 - s.yRot);
        lean(s, pose);
        if (s.hurtTime > 0) pose.rotateDegrees(Axis.XP, Mth.sin(s.hurtTime) * s.hurtTime * s.damageTime / 10f * s.hurtDir);
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.5f, 0);
        draw(s, pose, out);
        pose.popPose();
        super.submit(s, pose, out, camera);
    }
}
