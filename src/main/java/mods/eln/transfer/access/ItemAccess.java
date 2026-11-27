package mods.eln.transfer.access;

import mods.eln.transfer.ResourceHandler;
import mods.eln.transfer.item.ItemResource;
import mods.eln.transfer.item.VanillaContainerWrapper;
import mods.eln.transfer.transaction.SnapshotJournal;
import mods.eln.transfer.transaction.Transaction;
import mods.eln.transfer.transaction.TransactionContext;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.ItemCapability;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Where an item lives, as item capabilities see it (26.x's ItemAccess): its resource and count, and a transactional
 * way to replace it (a battery's charge is a new resource of the same item).
 */
public interface ItemAccess {
    ItemResource getResource();

    int getAmount();

    /** Replaces up to count items of the current resource by as many of the new one; returns how many were replaced. */
    int exchange(ItemResource newResource, int count, TransactionContext transaction);

    /** The stack capabilities are looked up on: the live stack where there is one, else a copy. */
    ItemStack capabilityStack();

    /** The capability of the item here, or null. */
    default <T> @Nullable T getCapability(ItemCapability<T, ItemAccess> capability) {
        ItemStack s = capabilityStack();
        return s.isEmpty() ? null : s.getCapability(capability, this);
    }

    /** The stack itself: exchanges change it in place (same item, whole stack only), journaled. */
    static ItemAccess forStack(ItemStack stack) {
        return new StackAccess(stack);
    }

    /** One index of a handler: exchanges extract the old resource there and insert the new one. */
    static ItemAccess forHandlerIndexStrict(ResourceHandler<ItemResource> handler, int index) {
        return new HandlerIndexAccess(handler, index);
    }

    /** Sets the stack's components to exactly those of the patch (relative to the item's defaults). */
    static void setComponents(ItemStack stack, DataComponentPatch target) {
        Set<DataComponentType<?>> types = new HashSet<>();
        for (Map.Entry<DataComponentType<?>, Optional<?>> e : stack.getComponentsPatch().entrySet()) types.add(e.getKey());
        for (Map.Entry<DataComponentType<?>, Optional<?>> e : target.entrySet()) types.add(e.getKey());
        for (DataComponentType<?> type : types) reset(stack, type, target.get(type));
    }

    @SuppressWarnings({"unchecked", "rawtypes", "OptionalAssignedToNull"})
    private static void reset(ItemStack stack, DataComponentType type, @Nullable Optional wanted) {
        if (wanted == null) {
            Object proto = stack.getPrototype().get(type);
            if (proto != null) stack.set(type, proto);
            else stack.remove(type);
        } else if (wanted.isPresent()) stack.set(type, wanted.get());
        else stack.remove(type);
    }

    final class StackAccess extends SnapshotJournal<ItemStack> implements ItemAccess {
        private final ItemStack stack;

        StackAccess(ItemStack stack) {
            this.stack = stack;
        }

        @Override
        protected ItemStack createSnapshot() {
            return stack.copy();
        }

        @Override
        protected void revertToSnapshot(ItemStack snapshot) {
            stack.setCount(snapshot.getCount());
            setComponents(stack, snapshot.getComponentsPatch());
        }

        @Override
        public ItemResource getResource() {
            return ItemResource.of(stack);
        }

        @Override
        public int getAmount() {
            return stack.getCount();
        }

        @Override
        public int exchange(ItemResource newResource, int count, TransactionContext transaction) {
            if (newResource.isEmpty() || stack.isEmpty() || count < stack.getCount() || !newResource.is(stack.getItem())) return 0;
            updateSnapshots(transaction);
            setComponents(stack, newResource.getComponentsPatch());
            return stack.getCount();
        }

        @Override
        public ItemStack capabilityStack() {
            return stack;
        }
    }

    record HandlerIndexAccess(ResourceHandler<ItemResource> handler, int index) implements ItemAccess {
        @Override
        public ItemResource getResource() {
            return handler.getResource(index);
        }

        @Override
        public int getAmount() {
            return handler.getAmountAsInt(index);
        }

        @Override
        public int exchange(ItemResource newResource, int count, TransactionContext transaction) {
            ItemResource cur = getResource();
            if (cur.isEmpty() || newResource.isEmpty() || count <= 0) return 0;
            try (Transaction tx = Transaction.open(transaction)) {
                int out = handler.extract(index, cur, count, tx);
                if (out <= 0 || handler.insert(index, newResource, out, tx) != out) return 0;
                tx.commit();
                return out;
            }
        }

        @Override
        public ItemStack capabilityStack() {
            if (handler instanceof VanillaContainerWrapper w) return w.getContainer().getItem(index);
            return getResource().toStack(getAmount());
        }
    }
}
