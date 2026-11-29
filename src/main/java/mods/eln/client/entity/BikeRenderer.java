package mods.eln.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import mods.eln.bike.ElectricBike;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * The electric bike: BikeModel turned to its heading. Parked, it leans a little onto its kickstand (to the left); fallen,
 * it lies on its side; hit, it rocks like a boat.
 */
public class BikeRenderer extends EntityRenderer<ElectricBike> {
    static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath("eln", "textures/entity/electric_bike.png");
    final BikeModel model;

    public BikeRenderer(EntityRendererProvider.Context ctx) {
        this(ctx, false);
    }

    /** The electric bike's renderer, or the terrain bike's (its own, fatter model). */
    public BikeRenderer(EntityRendererProvider.Context ctx, boolean terrain) {
        super(ctx);
        model = new BikeModel(ctx.bakeLayer(terrain ? BikeModel.LAYER_TERRAIN : BikeModel.LAYER), terrain);
        shadowRadius = 0.45f;
    }

    @Override
    public ResourceLocation getTextureLocation(ElectricBike bike) {
        return TEXTURE;
    }

    void extractRenderState(ElectricBike bike, BikeRenderState s, float a) {
        s.yRot = bike.getViewYRot(a);
        s.wheel = Mth.lerp(a, bike.wheelO, bike.wheel);
        s.stand = Mth.lerp(a, bike.standO, bike.stand);
        s.crank = Mth.lerp(a, bike.crankO, bike.crank);
        s.mode = bike.mode();
        s.colors = bike.colors();
        s.type = bike.bikeType();
        s.lamp = bike.lampOn();
        s.hurtTime = bike.getHurtTime() - a;
        s.hurtDir = bike.getHurtDir();
        s.damageTime = Math.max(bike.getDamage() - a, 0);
    }

    @Override
    public void render(ElectricBike bike, float entityYaw, float partialTicks, PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers, int packedLight) {
        BikeRenderState s = new BikeRenderState();
        extractRenderState(bike, s, partialTicks);
        s.lightCoords = packedLight;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180 - s.yRot));
        // lean about the line where the tyres touch the ground: onto the stand when parked, flat when fallen
        // (the stand is on the model's -x, which the flip below puts on +x here; leaning that way is negative about z)
        float lean = s.mode == ElectricBike.Mode.FALLEN ? -90 : -8 * (1 - s.stand);
        if (s.mode == ElectricBike.Mode.FALLEN) pose.translate(0, 0.42f, 0);   // (on its side it rests on a grip)
        pose.mulPose(Axis.ZP.rotationDegrees(lean));
        if (s.hurtTime > 0) pose.mulPose(Axis.XP.rotationDegrees(Mth.sin(s.hurtTime) * s.hurtTime * s.damageTime / 10f * s.hurtDir));
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.5f, 0);
        // one draw per dye group, each tinted with its paint (the dyeable parts are neutral grey in the texture)
        var type = model.renderType(TEXTURE);
        for (BikeModel.Group g : BikeModel.Group.values()) {
            int tint, light = s.lightCoords;
            if (g == BikeModel.Group.BASE) tint = -1;
            else if (g == BikeModel.Group.LAMP) {   // on: its face full bright; off: dimmed
                tint = s.lamp ? -1 : 0xFF707070;
                if (s.lamp) light = net.minecraft.client.renderer.LightTexture.FULL_BRIGHT;
            } else tint = 0xFF000000 | mods.eln.bike.BikeColors.tint(s.type, g.ordinal() - 1, s.colors[g.ordinal() - 1]);
            model.setupAnim(s.forGroup(g));
            model.renderToBuffer(pose, buffers.getBuffer(type), light, OverlayTexture.NO_OVERLAY, tint);
        }
        pose.popPose();
        super.render(bike, entityYaw, partialTicks, pose, buffers, packedLight);
    }
}
