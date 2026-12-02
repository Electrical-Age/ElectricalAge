package mods.eln.node.six;

import mods.eln.node.ElementInventory;
import net.minecraft.world.item.ItemStack;

/** Inventory of a six-node element. Six-node devices expose no slots to hoppers or pipes. */
public class SixNodeElementInventory extends ElementInventory {
    private final SixNodeElement sixNodeElement;

    public SixNodeElementInventory(int size, int stackLimit, SixNodeElement sixNodeElement) {
        super(size, stackLimit);
        this.sixNodeElement = sixNodeElement;
    }

    @Override
    public String getInventoryName() {
        return "tco.SixNodeInventory";
    }

    @Override
    public void markDirty() {
        if (sixNodeElement != null && !sixNodeElement.sixNode.isDestructing()) {
            sixNodeElement.inventoryChanged();
            // (a player changed what it holds, perhaps what its edges offer, a Hub's cables: in a plain six-node block,
            // the voxel cables ending at its edges record their links to it, an edit; in a voxel block its pins do so)
            if (!(sixNodeElement.sixNode instanceof mods.eln.node.voxel.VoxelNode))
                mods.eln.node.voxel.VoxelNode.neighbourPlaced(sixNodeElement.sixNode);
        }
    }

    @Override
    public boolean isItemValidForSlot(int i, ItemStack itemstack) {
        return false;
    }
}
