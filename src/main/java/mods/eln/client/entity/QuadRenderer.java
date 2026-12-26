package mods.eln.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.eln.quad.Quadcopter;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/** The quadcopter: QuadModel turned to its heading, one draw per dye group; hit, it rocks like a boat. */
public class QuadRenderer extends VehicleRenderer<Quadcopter, QuadRenderState> {
    static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("eln", "textures/entity/quadcopter.png");
    /** Each group's colour when undyed: the frame EA blue, the guards safety orange, the seat red. */
    static final int[] DEFAULT_TINT = {0x3466BC, 0xE8781E, 0xC03028};
    final QuadModel model;

    public QuadRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        model = new QuadModel(ctx.bakeLayer(QuadModel.LAYER));
        shadowRadius = 1.1f;
    }

    @Override
    public QuadRenderState createRenderState() {
        return new QuadRenderState();
    }

    @Override
    public void extractRenderState(Quadcopter q, QuadRenderState s, float a) {
        super.extractRenderState(q, s, a);
        s.rotor = Mth.lerp(a, q.rotorO, q.rotor);
        s.rise = Mth.lerp(a, q.riseO, q.rise);
        s.pitch = Mth.lerp(a, q.pitchO, q.pitch);
        s.roll = Mth.lerp(a, q.rollO, q.roll);
        s.swingBack = Mth.lerp(a, q.swingBackO, (float) q.swing.back);
        s.swingLeft = Mth.lerp(a, q.swingLeftO, (float) q.swing.left);
    }

    /** A group's tint: its dye, or its default colour. */
    static int tint(int group, int[] colors) {
        int c = colors[group];
        return 0xFF000000 | (c == mods.eln.vehicle.RiddenVehicle.DEFAULT_COLOR ? DEFAULT_TINT[group] : c);
    }

    @Override
    void draw(QuadRenderState s, PoseStack pose, SubmitNodeCollector out) {
        var type = model.renderType(TEXTURE);
        for (int g = -1; g < DEFAULT_TINT.length; g++)
            out.submitModel(model, s.forGroup(g), pose, type, s.lightCoords, OverlayTexture.NO_OVERLAY, g < 0 ? -1 : tint(g, s.colors), null, s.outlineColor);
    }
}
