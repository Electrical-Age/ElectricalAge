package mods.eln.transparentnode.pipebender;

import mods.eln.Eln;
import mods.eln.api.Brownout;
import mods.eln.api.MachineSpec;
import mods.eln.api.RelativeFace;
import mods.eln.api.element.Machines;
import mods.eln.misc.Obj3D;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipeKitRecipes;
import mods.eln.node.voxel.PipeSpec;
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.List;

import static mods.eln.i18n.I18N.tr;

/**
 * A pipe bender (Baughn 2026-12-06, option A: the wire drawers' twin): rolls plates into a pipe kit of a chosen size,
 * wall and length, a third cheaper in metal than the hand recipe (PipeKitRecipes.BENDER_STOCK_PER_PLATE). The metal is
 * the plates': the 48 V machine bends iron only, up to size 1.25; the 230 V machine iron and alloy, every size and XL
 * (alloy pipe comes only from it). Power on the back. Model: mods.eln.cad.models.PipeBender.
 */
public class PipeBenderDescriptor extends TransparentNodeDescriptor {
    /** Its supply and rating. */
    public final double nominalU, nominalP;
    /** The largest size it bends (PipeSpec.sizeIndex: XL after the sizes), and whether it bends alloy. */
    public final int maxSizeIndex;
    public final boolean alloy;
    final Obj3D obj;

    /** Energy to bend a block of size-1 standard pipe, J; any other pipe by its metal (Baughn 2026-12-06: ~4 kJ, twice
     *  the wire drawer's block of 2.5 mm² wire: a 64-block size-1 kit takes about 4 minutes at 1 kW). */
    public static final double JOULES_PER_BLOCK = 4000;
    /** The 48 V machine's largest size (PipeSpec.sizeIndex): 1.25 (Baughn 2026-12-06). */
    public static final int SMALL_MAX_INDEX = 3;
    /** Longest kit, blocks (fewer where a kit's capacity holds fewer: maxBlocks). */
    public static final int MAX_BLOCKS = 64;

    public PipeBenderDescriptor(String name, String model, double nominalU, double nominalP, ElectricalCableDescriptor cable,
                                int maxSizeIndex, boolean alloy) {
        super(name, PipeBenderElement.class, PipeBenderRender.class);
        this.nominalU = nominalU;
        this.nominalP = nominalP;
        this.maxSizeIndex = maxSizeIndex;
        this.alloy = alloy;
        obj = Eln.obj.getObj(model);
        voltageLevelColor = ElectricalCableDescriptor.voltageLevelColorOf(cable);
        cableTerminals = mods.eln.cable.CableTerminals.BACK;
    }

    /** Its machine: a consumer at nominalU drawing nominalP from the back face, slower on a sagging line. */
    public MachineSpec spec() {
        return MachineSpec.consumer(nominalU).ratedWatts(nominalP).onBrownout(Brownout.SLOW)
            .burnsOnOvervoltage(Machines.BURNS_OUT).power(RelativeFace.BACK).build();
    }

    /** Bends plates of this metal tier (0 iron, 1 alloy). */
    public boolean bends(int metal) {
        return metal == 0 || metal == 1 && alloy;
    }

    /** Plates this machine bends (its slot's filter, hoppers too: the 48 V machine takes no alloy plates). */
    public boolean takes(ItemStack s) {
        int t = PipeKitRecipes.plateTier(s);
        return t >= 0 && bends(t);
    }

    // ---- costs (per block of pipe: 16 voxels of its spec)

    /** Stock a block of spec's pipe takes (PipeSpec.UNITS a voxel of size-1 standard pipe). */
    public static int stockPerBlock(PipeSpec spec) {
        return 16 * spec.stockPerVoxel();
    }

    /** Plates a block (of spec's metal). */
    public static double platesPerBlock(PipeSpec spec) {
        return (double) stockPerBlock(spec) / PipeKitRecipes.BENDER_STOCK_PER_PLATE[spec.alloy() ? 1 : 0];
    }

    /** Energy a block: JOULES_PER_BLOCK for size-1 pipe's metal, by the metal it takes. */
    public static double energyPerBlock(PipeSpec spec) {
        return JOULES_PER_BLOCK * spec.stockPerVoxel() / PipeSpec.UNITS;
    }

    /** The longest kit of spec, blocks: MAX_BLOCKS, or what one kit holds (XL standard pipe: 28). */
    public static int maxBlocks(PipeSpec spec) {
        return Math.max(1, Math.min(MAX_BLOCKS, PipeKitItem.CAPACITY / stockPerBlock(spec)));
    }

    void draw() {
        draw(0, 0);
    }

    /** The machine, its lower rolls and its upper roll turned by these angles (degrees, about x). */
    void draw(float lower, float upper) {
        if (obj == null) return;
        var m = obj.getPart("main");
        if (m != null) m.draw();
        for (String r : new String[]{"roll1", "roll2"}) {
            var p = obj.getPart(r);
            if (p != null) p.draw(lower, 1, 0, 0);
        }
        var t = obj.getPart("rolltop");
        if (t != null) t.draw(upper, 1, 0, 0);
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
    public void addInformation(ItemStack itemStack, Player entityPlayer, List list, boolean par4) {
        super.addInformation(itemStack, entityPlayer, list, par4);
        String size = PipeSpec.sizeLabel(PipeSpec.sizeAt(maxSizeIndex));
        list.add(alloy ? tr("Bends iron and alloy plates into pipe kits (up to size %1$).", size)
            : tr("Bends iron plates into pipe kits (up to size %1$).", size));
        list.add(tr("Nominal power: %1$", mods.eln.api.Meters.watts(nominalP)));
    }
}
