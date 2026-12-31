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
import mods.eln.trailer.Trailer;
import mods.eln.trailer.TrailerShape;
import mods.eln.vehicle.OwnedVehicle;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** The quad bike's trailer: the model trailer (cadmodels TrailerParts), its wheels rolling, its legs down while it stands, and what is on its deck. */
public class TrailerRenderer extends VehicleRenderer<Trailer, TrailerRenderState> {
    /** Undyed: the skirts EA blue, the headboard dark grey, as the bike's body and fenders. */
    private static final int[] DEFAULT_TINT = {QuadBikeRenderer.DEFAULT_TINT[0], QuadBikeRenderer.DEFAULT_TINT[1]};
    private static final float AXLE = TrailerShape.R / 16;
    private @Nullable Obj3D obj;

    public TrailerRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        shadowRadius = 1.6f;
    }

    @Override
    public TrailerRenderState createRenderState() {
        return new TrailerRenderState();
    }

    /** With a full load on it. */
    @Override
    protected AABB getBoundingBoxForCulling(Trailer t, float partial) {
        return super.getBoundingBoxForCulling(t, partial).expandTowards(0, 3, 0).inflate(1);
    }

    @Override
    public void extractRenderState(Trailer t, TrailerRenderState s, float a) {
        super.extractRenderState(t, s, a);
        Trailer.Drawn d = t.drawn(a);
        s.x = d.at().x;
        s.y = d.at().y;
        s.z = d.at().z;
        s.yRot = d.yaw();
        s.pitch = d.pitch();
        s.wheel = Mth.lerp(a, t.wheelO, t.wheel);
        for (int i = 0; i < 4; i++) s.legs[i] = Mth.lerp(a, t.legsO[i], t.legs[i]);
        DeckRenderer.extract(t.carried().bed(), s.deck, a, s.lightCoords);
    }

    /** About its axles' height. */
    @Override
    void lean(TrailerRenderState s, PoseStack pose) {
        pose.translate(0, AXLE, 0);
        pose.rotateDegrees(Axis.XP, -s.pitch);
        pose.translate(0, -AXLE, 0);
    }

    @Override
    public void submit(TrailerRenderState s, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
        super.submit(s, pose, out, camera);
        pose.pushPose();
        pose.translate(s.deck.at.x - s.x, s.deck.at.y - s.y, s.deck.at.z - s.z);
        DeckRenderer.submit(s.deck, pose, out, camera);
        pose.popPose();
    }

    private static void parts(Obj3D obj, TrailerRenderState s) {
        GL11.glTranslated(0, 0.5, 0);   // (centred on a block standing on the ground, as the bike's)
        boolean fine = s.distanceToCameraSq < QuadBikeRenderer.FINE * QuadBikeRenderer.FINE;
        for (Obj3D.Obj3DPart p : obj.parts()) {
            String name = p.name();
            if (name.equals("wheel") || name.equals("tread") || name.equals("leg") || name.equals("details") && !fine) continue;
            int group = TrailerShape.group(name);
            if (group >= 0) QuadBikeRenderer.color(s.colors[group] == OwnedVehicle.DEFAULT_COLOR ? DEFAULT_TINT[group] : s.colors[group]);
            p.draw();
            if (group >= 0) UtilsClient.glDefaultColor();
        }
        Obj3D.Obj3DPart wheel = obj.getPart("wheel"), tread = obj.getPart("tread"), leg = obj.getPart("leg");
        float[] hub = wheel.origin(), pivot = leg.origin();
        for (int i = 0; i < 4; i++) {
            int side = i % 2 == 0 ? 1 : -1, end = i < 2 ? 1 : -1;
            GL11.glPushMatrix();
            GL11.glTranslatef(side * hub[0], hub[1], end * hub[2]);
            GL11.glRotatef(-s.wheel * Mth.RAD_TO_DEG, 1, 0, 0);
            if (side < 0) GL11.glRotatef(180, 0, 1, 0);   // (it is the right one, its hub cap outward)
            GL11.glTranslatef(-hub[0], -hub[1], -hub[2]);
            wheel.draw();
            if (fine) tread.draw();
            GL11.glPopMatrix();
            // (the front right one: the rear ones are it turned about, so it is the other side's)
            GL11.glPushMatrix();
            GL11.glTranslatef(side * pivot[0], pivot[1], end * pivot[2]);
            if (end < 0) GL11.glRotatef(180, 0, 1, 0);
            GL11.glRotatef(-s.legs[i], 1, 0, 0);
            GL11.glTranslatef(-pivot[0], -pivot[1], -pivot[2]);
            leg.draw();
            GL11.glPopMatrix();
        }
    }

    @Override
    void draw(TrailerRenderState s, PoseStack pose, SubmitNodeCollector out) {
        if (obj == null) obj = Eln.obj.getObj("trailer");
        if (obj == null) return;
        pose.translate(0, 1.5f, 0);   // (from model space back to y up from the ground)
        pose.scale(-1, -1, 1);
        GlFrame frame = GlSubmit.open(pose);
        try {
            UtilsClient.glDefaultColor();
            parts(obj, s);
        } catch (RuntimeException e) {
            ElnRenderErrors.report("trailer", e);
        } finally {
            GlFrame.close();
        }
        GlSubmit.submit(frame, pose, out, s.lightCoords);
    }
}
