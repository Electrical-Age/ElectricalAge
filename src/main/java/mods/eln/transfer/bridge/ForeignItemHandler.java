package mods.eln.transfer.bridge;

import mods.eln.transfer.ResourceHandler;
import mods.eln.transfer.item.ItemResource;
import mods.eln.transfer.transaction.TransactionContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Another mod's IItemHandler as an EA handler. Amounts come from a simulation; the real insert or extract runs when
 * the outermost transaction commits (none if it aborts).
 */
public record ForeignItemHandler(IItemHandler handler) implements ResourceHandler<ItemResource> {
    @Override
    public int size() {
        return handler.getSlots();
    }

    @Override
    public ItemResource getResource(int index) {
        return ItemResource.of(handler.getStackInSlot(index));
    }

    @Override
    public long getAmountAsLong(int index) {
        return handler.getStackInSlot(index).getCount();
    }

    @Override
    public long getCapacityAsLong(int index, ItemResource resource) {
        int limit = handler.getSlotLimit(index);
        return resource.isEmpty() ? limit : Math.min(limit, resource.getMaxStackSize());
    }

    @Override
    public boolean isValid(int index, ItemResource resource) {
        return !resource.isEmpty() && handler.isItemValid(index, resource.toStack());
    }

    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0 || index < 0 || index >= size()) return 0;
        ItemStack left = handler.insertItem(index, resource.toStack(amount), true);
        int n = amount - left.getCount();
        if (n > 0) transaction.onRootCommit(() -> handler.insertItem(index, resource.toStack(n), false));
        return Math.max(0, n);
    }

    @Override
    public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0 || index < 0 || index >= size()) return 0;
        if (!resource.matches(handler.getStackInSlot(index))) return 0;
        ItemStack got = handler.extractItem(index, amount, true);
        int n = resource.matches(got) ? got.getCount() : 0;
        if (n > 0) transaction.onRootCommit(() -> handler.extractItem(index, n, false));
        return n;
    }
}
