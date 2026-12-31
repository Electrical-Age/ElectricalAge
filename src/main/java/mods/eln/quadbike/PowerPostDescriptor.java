package mods.eln.quadbike;

import mods.eln.Eln;
import mods.eln.api.MachineSpec;
import mods.eln.api.RelativeFace;
import mods.eln.api.Tier;
import mods.eln.bed.PlotGrid;
import mods.eln.bed.Plots;
import mods.eln.client.ItemTooltips;
import mods.eln.misc.Obj3D;
import mods.eln.node.transparent.FrontDrawnRender;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.List;

import static mods.eln.i18n.I18N.tr;

/**
 * The Vehicle Power Post (Baughn 2026-12-30, of the quad bike's options: "park by a small post and it powers a lamp, pump or
 * starter rig, up to 400 W"): 48 V on its back, from the engine of a quad bike parked near it. Model:
 * mods.eln.cad.models.PowerPost.
 */
public class PowerPostDescriptor extends TransparentNodeDescriptor implements FrontDrawnRender.Drawn {
    public static final double RATED_WATTS = 400;
    final Obj3D obj;

    public PowerPostDescriptor(String name, String model) {
        super(name, PowerPostElement.class, FrontDrawnRender.class);
        obj = Eln.obj.getObj(model);
        voltageLevelColor = mods.eln.sixnode.electricalcable.ElectricalCableDescriptor.voltageLevelColorOf(mods.eln.registry.ElnDeviceRegistry.lowVoltageCableDescriptor);
    }

    public static MachineSpec spec() {
        return MachineSpec.producer(Tier.V48).ratedWatts(RATED_WATTS).power(RelativeFace.BACK).build();
    }

    @Override
    public void draw() {
        if (obj == null) return;
        var m = obj.getPart("main");
        if (m != null) m.draw();
    }

    /** In a trailer's headboard it is the box in the model (TrailerParts.headboard), at the deck's edge. */
    private static final VoxelShape SOCKET = Block.box(3.4, 0, 0, 12.6, 10, 5), SOCKET_IN_BOARD = Shapes.or(SOCKET, Plots.HEADBOARD);

    @Override
    public @Nullable VoxelShape shapeAt(TransparentNodeEntity e, boolean collision) {
        return PlotGrid.contains(e.getBlockPos()) ? collision ? SOCKET_IN_BOARD : SOCKET : null;
    }

    /** What holds a trailer's socket is the headboard. */
    @Override
    public boolean isFloor(Block below) {
        return below == Plots.EDGE.get() || super.isFloor(below);
    }

    @Override
    public boolean hasItemDraw() {
        return true;
    }

    @Override
    public void drawItem(boolean entity) {
        draw();
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack stack, Player player, List list, boolean par4) {
        super.addInformation(stack, player, list, par4);
        list.add(tr("Park a Quad Bike within %1$ blocks to power cables wired to the back.", (int) PowerPostElement.REACH));
        ItemTooltips.detail(list, tr("Up to %1$. The engine starts and stops by itself.", mods.eln.api.Meters.watts(RATED_WATTS)));
    }
}
