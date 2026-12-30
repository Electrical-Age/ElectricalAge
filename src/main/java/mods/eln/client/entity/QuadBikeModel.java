package mods.eln.client.entity;

import mods.eln.quadbike.QuadBikeShape;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * The quad bike (Baughn 2026-12-30). Its solids are QuadBikeShape's (the checked model library); the texture
 * (textures/entity/quad_bike.png, painted by QuadBikeTexture) is regions of one material each. The wheels turn with the
 * distance rolled; the front ones steer with the handlebars. A module's parts show when it is installed.
 */
public class QuadBikeModel extends EntityModel<QuadBikeRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Identifier.fromNamespaceAndPath("eln", "quad_bike"), "main");

    /** Every part (nested ones too) by name, with its parent's. */
    static final java.util.List<String[]> NAMES = new java.util.ArrayList<>();
    private final java.util.Map<String, ModelPart> parts = new java.util.LinkedHashMap<>();
    /** What setupAnim asks of each part, looked up once: its dye group and its module's place (null: none). */
    private record Drawn(ModelPart part, int group, mods.eln.quadbike.VehicleModule.@org.jspecify.annotations.Nullable Place place, boolean lamp, boolean flood) {
    }
    private final java.util.List<Drawn> drawn = new java.util.ArrayList<>();

    public QuadBikeModel(ModelPart root) {
        super(root);
        if (NAMES.isEmpty()) createLayer();
        for (String[] n : NAMES) parts.put(n[0], (n[1] == null ? root : parts.get(n[1])).getChild(n[0]));
        parts.forEach((name, p) -> drawn.add(new Drawn(p, QuadBikeShape.group(name), QuadBikeShape.module(name), name.equals("lamps"), name.equals("light_glass"))));
    }

    /** The layer from QuadBikeShape's solids, as vanilla cubes. */
    public static LayerDefinition createLayer() {
        NAMES.clear();
        return VehicleMesh.layer(QuadBikeShape.model(), QuadBikeShape.GROUND, QuadBikeShape.TEX_W, QuadBikeShape.TEX_H, p -> NAMES.add(new String[]{p.name(), p.parent()}));
    }

    @Override
    public void setupAnim(QuadBikeRenderState s) {
        super.setupAnim(s);
        for (Drawn d : drawn) {
            int group = d.lamp && s.lamp || d.flood && s.flood ? QuadBikeRenderState.LIT : d.group;
            // (one dye group per draw; skipDraw, not visible: parent parts still place their children)
            d.part.skipDraw = group != s.group || d.place != null && !s.shows(d.place);
        }
        float steer = s.steer * Mth.DEG_TO_RAD;   // (model space is y down: a right turn is +y)
        for (String w : new String[]{"front_l", "front_r", "rear_l", "rear_r"}) {
            parts.get(w).xRot = s.wheel;
            if (w.startsWith("front")) parts.get(w).yRot = steer;
        }
        parts.get("bars").yRot = steer;
    }
}
