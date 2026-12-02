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
            SixNode host = sixNodeElement.sixNode;
            // (a player changed what it holds, perhaps what its edges offer, a Hub's cables: an edit. In a voxel block,
            // what its pins or edges touch is recorded (saved if the block is frozen); in a plain six-node block, the voxel
            // cables ending at its faces record their links to it, if what the block offers there changed)
            if (host instanceof mods.eln.node.voxel.VoxelNode v) v.scopeHeld(sixNodeElement.slot);
            int before = host.sideMaskSig;
            sixNodeElement.inventoryChanged();
            if (!(host instanceof mods.eln.node.voxel.VoxelNode) && host.sideMasks() != before)
                mods.eln.node.voxel.VoxelNode.neighbourPlaced(host);
        }
    }

    @Override
    public boolean isItemValidForSlot(int i, ItemStack itemstack) {
        return false;
    }
}
