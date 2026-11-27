package mods.eln.transfer.item;

import mods.eln.transfer.ResourceHandler;
import mods.eln.transfer.transaction.SnapshotJournal;
import mods.eln.transfer.transaction.TransactionContext;
import net.minecraft.core.Direction;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;

/**
 * The slots a WorldlyContainer exposes on one face, as a transactional item handler (26.x's WorldlyContainerWrapper):
 * its canPlaceItemThroughFace / canTakeItemThroughFace rules apply; setChanged runs once the outermost transaction
 * commits.
 */
public final class WorldlyContainerWrapper implements ResourceHandler<ItemResource> {
    private final WorldlyContainer container;
    private final Direction side;
    private final int[] slots;
    private final SlotJournal[] journals;

    public WorldlyContainerWrapper(WorldlyContainer container, Direction side) {
        this.container = container;
        this.side = side;
        this.slots = container.getSlotsForFace(side);
        this.journals = new SlotJournal[slots.length];
        for (int i = 0; i < slots.length; i++) journals[i] = new SlotJournal(slots[i]);
    }

    private final class SlotJournal extends SnapshotJournal<ItemStack> {
        final int slot;

        SlotJournal(int slot) {
            this.slot = slot;
        }

        @Override
        protected ItemStack createSnapshot() {
            return container.getItem(slot).copy();
        }

        @Override
        protected void revertToSnapshot(ItemStack snapshot) {
            container.setItem(slot, snapshot);
        }

        @Override
        protected void onRootCommit(ItemStack originalState) {
            container.setChanged();
        }
    }

    @Override
    public int size() {
        return slots.length;
    }

    @Override
    public ItemResource getResource(int index) {
        return ItemResource.of(container.getItem(slots[index]));
    }

    @Override
    public long getAmountAsLong(int index) {
        return container.getItem(slots[index]).getCount();
    }

    @Override
    public long getCapacityAsLong(int index, ItemResource resource) {
        int max = container.getMaxStackSize();
        return resource.isEmpty() ? max : Math.min(max, resource.getMaxStackSize());
    }

    @Override
    public boolean isValid(int index, ItemResource resource) {
        if (resource.isEmpty()) return false;
        ItemStack s = resource.toStack();
        return container.canPlaceItem(slots[index], s) && container.canPlaceItemThroughFace(slots[index], s, side);
    }

    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0 || index < 0 || index >= slots.length || !isValid(index, resource)) return 0;
        int slot = slots[index];
        ItemStack in = container.getItem(slot);
        if (!in.isEmpty() && !resource.matches(in)) return 0;
        int n = Math.min(amount, (int) getCapacityAsLong(index, resource) - in.getCount());
        if (n <= 0) return 0;
        journals[index].updateSnapshots(transaction);
        container.setItem(slot, resource.toStack(in.getCount() + n));
        return n;
    }

    @Override
    public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0 || index < 0 || index >= slots.length) return 0;
        int slot = slots[index];
        ItemStack in = container.getItem(slot);
        if (in.isEmpty() || !resource.matches(in) || !container.canTakeItemThroughFace(slot, in, side)) return 0;
        int n = Math.min(amount, in.getCount());
        journals[index].updateSnapshots(transaction);
        container.setItem(slot, in.getCount() == n ? ItemStack.EMPTY : in.copyWithCount(in.getCount() - n));
        return n;
    }
}
