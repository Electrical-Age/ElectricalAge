package mods.eln.transparentnode.pipebender;

import mods.eln.node.transparent.TransparentNodeElementInventory;
import net.minecraft.world.item.ItemStack;

/** Hoppers may feed plates the machine bends (any face) and take the finished kit. */
public class PipeBenderInventory extends TransparentNodeElementInventory {
    final PipeBenderElement bender;

    public PipeBenderInventory(PipeBenderElement element) {
        super(2, 64, element);
        bender = element;
    }

    @Override
    public int[] getAccessibleSlotsFromSide(int side) {
        return new int[]{PipeBenderElement.PLATES, PipeBenderElement.OUT};
    }

    @Override
    public boolean canInsertItem(int slot, ItemStack stack, int side) {
        return slot == PipeBenderElement.PLATES && bender.takes(stack);
    }

    @Override
    public boolean canExtractItem(int slot, ItemStack stack, int side) {
        return slot == PipeBenderElement.OUT;
    }
}
