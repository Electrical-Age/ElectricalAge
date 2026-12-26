package mods.eln.client.entity;

import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import org.erisia.cad.Model;
import org.erisia.cad.entity.EntityLayout;

import java.util.function.Consumer;

/** An entity model's layer from a cad model's solids (the checked model library), as vanilla cubes. */
final class VehicleMesh {
    private VehicleMesh() {
    }

    /** The layer of model, its ground at height ground, on a texture of texW x texH; each gets every part, parents first. */
    static LayerDefinition layer(Model model, double ground, int texW, int texH, Consumer<EntityLayout.EPart> each) {
        MeshDefinition mesh = new MeshDefinition();
        java.util.Map<String, PartDefinition> made = new java.util.HashMap<>();
        for (EntityLayout.EPart p : EntityLayout.layout(model, ground)) {
            CubeListBuilder cubes = CubeListBuilder.create();
            for (EntityLayout.EBox b : p.boxes()) cubes.texOffs(b.u(), b.v()).addBox(b.x(), b.y(), b.z(), b.w(), b.h(), b.d());
            PartPose pose = PartPose.offsetAndRotation(p.ox(), p.oy(), p.oz(), p.rx(), p.ry(), p.rz());
            PartDefinition parent = p.parent() == null ? mesh.getRoot() : made.get(p.parent());
            made.put(p.name(), parent.addOrReplaceChild(p.name(), cubes, pose));
            each.accept(p);
        }
        return LayerDefinition.create(mesh, texW, texH);
    }
}
