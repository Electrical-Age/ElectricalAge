package mods.eln.transfer.fluid;

import mods.eln.transfer.ResourceHandler;
import mods.eln.transfer.transaction.SnapshotJournal;
import mods.eln.transfer.transaction.TransactionContext;
import net.minecraft.core.NonNullList;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Fluid tanks in a list of stacks (26.x's FluidStacksResourceHandler): each index holds one fluid up to
 * {@link #getCapacity}; insert and extract journal the changed index, so an aborted transaction restores it, and
 * {@link #onContentsChanged} runs once the outermost transaction commits.
 */
public class FluidStacksResourceHandler implements ResourceHandler<FluidResource> {
    protected final NonNullList<FluidStack> stacks;
    protected final int capacity;
    private final IndexJournal[] journals;

    public FluidStacksResourceHandler(int size, int capacity) {
        this.stacks = NonNullList.withSize(size, FluidStack.EMPTY);
        this.capacity = capacity;
        this.journals = new IndexJournal[size];
        for (int i = 0; i < size; i++) journals[i] = new IndexJournal(i);
    }

    private final class IndexJournal extends SnapshotJournal<FluidStack> {
        final int index;

        IndexJournal(int index) {
            this.index = index;
        }

        @Override
        protected FluidStack createSnapshot() {
            return stacks.get(index).copy();
        }

        @Override
        protected void revertToSnapshot(FluidStack snapshot) {
            stacks.set(index, snapshot);
        }

        @Override
        protected void onRootCommit(FluidStack originalState) {
            if (!FluidStack.matches(originalState, stacks.get(index))) onContentsChanged(index, originalState);
        }
    }

    @Override
    public int size() {
        return stacks.size();
    }

    @Override
    public FluidResource getResource(int index) {
        return FluidResource.of(stacks.get(index));
    }

    @Override
    public long getAmountAsLong(int index) {
        return stacks.get(index).getAmount();
    }

    @Override
    public long getCapacityAsLong(int index, FluidResource resource) {
        return getCapacity(index, resource);
    }

    /** Most of the resource the index can hold. */
    protected int getCapacity(int index, FluidResource resource) {
        return capacity;
    }

    @Override
    public boolean isValid(int index, FluidResource resource) {
        return !resource.isEmpty();
    }

    @Override
    public int insert(int index, FluidResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0 || index < 0 || index >= stacks.size()) return 0;
        FluidStack in = stacks.get(index);
        if (!in.isEmpty() && !resource.matches(in)) return 0;
        if (in.isEmpty() && !isValid(index, resource)) return 0;
        int room = getCapacity(index, resource) - in.getAmount();
        int n = Math.min(amount, room);
        if (n <= 0) return 0;
        journals[index].updateSnapshots(transaction);
        stacks.set(index, resource.toStack(in.getAmount() + n));
        return n;
    }

    @Override
    public int extract(int index, FluidResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0 || index < 0 || index >= stacks.size()) return 0;
        FluidStack in = stacks.get(index);
        if (in.isEmpty() || !resource.matches(in)) return 0;
        int n = Math.min(amount, in.getAmount());
        if (n <= 0) return 0;
        journals[index].updateSnapshots(transaction);
        stacks.set(index, in.getAmount() == n ? FluidStack.EMPTY : in.copyWithAmount(in.getAmount() - n));
        return n;
    }

    /** Sets an index outside any transaction (loading, or a view showing its source); no change callback. */
    public void set(int index, FluidResource resource, int amount) {
        stacks.set(index, resource.toStack(amount));
    }

    /** After the outermost transaction that changed the index commits. */
    protected void onContentsChanged(int index, FluidStack previousContents) {
    }
}
