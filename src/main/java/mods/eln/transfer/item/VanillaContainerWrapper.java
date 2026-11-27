package mods.eln.transfer.item;

import mods.eln.transfer.ResourceHandler;
import mods.eln.transfer.transaction.SnapshotJournal;
import mods.eln.transfer.transaction.TransactionContext;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.WeakHashMap;

/** A vanilla Container as a transactional item handler (26.x's VanillaContainerWrapper). */
public final class VanillaContainerWrapper implements ResourceHandler<ItemResource> {
    private static final Map<Container, VanillaContainerWrapper> WRAPPERS = new WeakHashMap<>();

    private final Container container;
    private final SlotJournal[] journals;

    private VanillaContainerWrapper(Container container) {
        this.container = container;
        this.journals = new SlotJournal[container.getContainerSize()];
        for (int i = 0; i < journals.length; i++) journals[i] = new SlotJournal(i);
    }

    /** The wrapper of a container (one per container, so nested transactions see one journal per slot). */
    public static VanillaContainerWrapper of(Container container) {
        synchronized (WRAPPERS) {
            VanillaContainerWrapper w = WRAPPERS.get(container);
            if (w == null || w.journals.length != container.getContainerSize()) {
                w = new VanillaContainerWrapper(container);
                WRAPPERS.put(container, w);
            }
            return w;
        }
    }

    public Container getContainer() {
        return container;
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
        return container.getContainerSize();
    }

    @Override
    public ItemResource getResource(int index) {
        return ItemResource.of(container.getItem(index));
    }

    @Override
    public long getAmountAsLong(int index) {
        return container.getItem(index).getCount();
    }

    @Override
    public long getCapacityAsLong(int index, ItemResource resource) {
        int max = container.getMaxStackSize();
        return resource.isEmpty() ? max : Math.min(max, resource.getMaxStackSize());
    }

    @Override
    public boolean isValid(int index, ItemResource resource) {
        return !resource.isEmpty() && container.canPlaceItem(index, resource.toStack());
    }

    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0 || index < 0 || index >= size()) return 0;
        ItemStack in = container.getItem(index);
        if (!in.isEmpty() && !resource.matches(in)) return 0;
        if (in.isEmpty() && !isValid(index, resource)) return 0;
        int n = Math.min(amount, (int) getCapacityAsLong(index, resource) - in.getCount());
        if (n <= 0) return 0;
        journals[index].updateSnapshots(transaction);
        container.setItem(index, resource.toStack(in.getCount() + n));
        return n;
    }

    @Override
    public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0 || index < 0 || index >= size()) return 0;
        ItemStack in = container.getItem(index);
        if (in.isEmpty() || !resource.matches(in)) return 0;
        int n = Math.min(amount, in.getCount());
        journals[index].updateSnapshots(transaction);
        container.setItem(index, in.getCount() == n ? ItemStack.EMPTY : in.copyWithCount(in.getCount() - n));
        return n;
    }
}
