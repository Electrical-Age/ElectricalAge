package mods.eln.client.entity;

import mods.eln.quad.QuadShape;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.erisia.cad.entity.EntityLayout;

/**
 * The quadcopter (Baughn 2026-12-20): an X frame with four guarded rotors, and a children's swing on two chains under
 * it. Its solids are QuadShape's (the checked model library); the texture (textures/entity/quadcopter.png, painted by
 * QuadTexture) is regions of one material each. Model space in pixels: y down, the ground at 24, the front toward -z.
 * <p>
 * With the engine off the frame sits on its skids and the swing lies collapsed in front of it; as the frame rises the
 * chains swing back under it until they hang (Baughn: the swing collapses when the engine is off). The frame tilts
 * with the flight; the chains hang from the bar as the swing swings (QuadSwing: it trails, and leans back with speed).
 */
public class QuadModel extends EntityModel<QuadRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Identifier.fromNamespaceAndPath("eln", "quadcopter"), "main");

    /** Every part (nested ones too) by name, and the dye group of each (QuadShape.group). */
    static final java.util.List<String[]> NAMES = new java.util.ArrayList<>();
    private final java.util.List<java.util.Map.Entry<ModelPart, Integer>> parts = new java.util.ArrayList<>();
    private final ModelPart copter, chainL, chainR, seat;
    private final ModelPart[] rotors = new ModelPart[4];
    private final float copterX, copterY, copterZ, seatX, seatY, seatZ;
    private final org.joml.Quaternionf frame = new org.joml.Quaternionf(), chain = new org.joml.Quaternionf();
    private final org.joml.Vector3f v = new org.joml.Vector3f();

    public QuadModel(ModelPart root) {
        super(root);
        if (NAMES.isEmpty()) createLayer();
        java.util.Map<String, ModelPart> byName = new java.util.HashMap<>();
        for (String[] n : NAMES) {
            ModelPart p = (n[1] == null ? root : byName.get(n[1])).getChild(n[0]);
            byName.put(n[0], p);
            parts.add(java.util.Map.entry(p, QuadShape.group(n[0])));
        }
        copter = byName.get("copter");
        chainL = byName.get("chain_l");
        chainR = byName.get("chain_r");
        seat = byName.get("seat");
        for (int i = 0; i < 4; i++) rotors[i] = byName.get("rotor" + i);
        copterX = copter.x;
        copterY = copter.y;
        copterZ = copter.z;
        seatX = seat.x;
        seatY = seat.y;
        seatZ = seat.z;
    }

    /** The layer from QuadShape's solids, as vanilla cubes. */
    public static LayerDefinition createLayer() {
        NAMES.clear();
        MeshDefinition mesh = new MeshDefinition();
        java.util.Map<String, PartDefinition> made = new java.util.HashMap<>();
        for (EntityLayout.EPart p : EntityLayout.layout(QuadShape.model(), QuadShape.GROUND)) {
            CubeListBuilder cubes = CubeListBuilder.create();
            for (EntityLayout.EBox b : p.boxes()) cubes.texOffs(b.u(), b.v()).addBox(b.x(), b.y(), b.z(), b.w(), b.h(), b.d());
            PartPose pose = PartPose.offsetAndRotation(p.ox(), p.oy(), p.oz(), p.rx(), p.ry(), p.rz());
            PartDefinition parent = p.parent() == null ? mesh.getRoot() : made.get(p.parent());
            made.put(p.name(), parent.addOrReplaceChild(p.name(), cubes, pose));
            NAMES.add(new String[]{p.name(), p.parent()});
        }
        return LayerDefinition.create(mesh, QuadShape.TEX_W, QuadShape.TEX_H);
    }

    @Override
    public void setupAnim(QuadRenderState s) {
        super.setupAnim(s);
        // one dye group per draw (QuadRenderer draws each with its colour); parent parts still place their children
        for (var e : parts) e.getKey().skipDraw = e.getValue() != s.group;
        // the frame: down on its skids with the engine off, tilted with the flight (nose down: +x; right side down:
        // the model's right is -x, so -z)
        float pitch = s.pitch * Mth.DEG_TO_RAD, roll = -s.roll * Mth.DEG_TO_RAD;
        copter.xRot = pitch;
        copter.zRot = roll;
        // it tilts about the swing bar, not the hub, so the swing (and its rider, who doesn't tilt) stays put: the hub
        // moves by the bar's offset less that offset turned (the part turns as Rz Rx; the bar is h px below the hub)
        float h = -QuadShape.BAR, cx = Mth.cos(pitch), sx = Mth.sin(pitch), cz = Mth.cos(roll), sz = Mth.sin(roll);
        copter.x = copterX + h * cx * sz;
        copter.y = copterY + (1 - s.rise) * QuadShape.DROP + h - h * cx * cz;
        copter.z = copterZ - h * sx;
        // the chains: from plumb (undoing the frame's tilt), swung forward (-z) when the seat lies on the ground, and
        // out as the swing swings (QuadSwing: back is +z; left is the model's +x, which a negative zRot swings toward);
        // the board turns with them, as a swing's does, and so with its rider, who leans along the chains (lying on
        // the ground it lies flat)
        // (the chains' turn in the frame is the frame's turn undone, then the swing's: as quaternions, since with both
        // pitch and roll the angles don't simply subtract; Baughn saw the rider leave the seat in steep turns)
        float sw = (float) QuadShape.swing(s.rise);
        frame.rotationZYX(roll, 0, pitch);
        chain.rotationZYX(-s.swingLeft, 0, s.swingBack - sw);
        org.joml.Quaternionf local = new org.joml.Quaternionf(frame).conjugate().mul(chain);
        local.getEulerAnglesZYX(v);
        for (ModelPart c : new ModelPart[]{chainL, chainR}) {
            c.xRot = v.x;
            c.yRot = v.y;
            c.zRot = v.z;
        }
        // the board under the bar's middle, where the rider sits (QuadSwing.seat): the chains hang from the tilted bar,
        // so the left chain's end is off the plumb line by the bar's half turned by the frame, not by the chains
        v.set(seatX, 0, 0);
        frame.transform(v);
        new org.joml.Quaternionf(chain).conjugate().transform(v);
        seat.x = v.x;
        seat.y = seatY + v.y;
        seat.z = seatZ + v.z;
        seat.xRot = sw;
        seat.zRot = 0;
        // the rotors: neighbours turn opposite ways, as a quadcopter's do
        for (int i = 0; i < 4; i++) rotors[i].yRot = i % 2 == 0 ? s.rotor : -s.rotor;
    }
}
