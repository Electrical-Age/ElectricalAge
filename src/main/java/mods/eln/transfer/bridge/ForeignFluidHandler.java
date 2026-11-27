package mods.eln.transfer.bridge;

import mods.eln.transfer.ResourceHandler;
import mods.eln.transfer.fluid.FluidResource;
import mods.eln.transfer.transaction.TransactionContext;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * Another mod's IFluidHandler as an EA handler. Amounts come from a simulation; the real fill or drain runs when the
 * outermost transaction commits (none if it aborts). IFluidHandler has no per-tank fill: inserts go through index 0.
 */
public record ForeignFluidHandler(IFluidHandler handler) implements ResourceHandler<FluidResource> {
    @Override
    public int size() {
        return handler.getTanks();
    }

    @Override
    public FluidResource getResource(int index) {
        return FluidResource.of(handler.getFluidInTank(index));
    }

    @Override
    public long getAmountAsLong(int index) {
        return handler.getFluidInTank(index).getAmount();
    }

    @Override
    public long getCapacityAsLong(int index, FluidResource resource) {
        return handler.getTankCapacity(index);
    }

    @Override
    public boolean isValid(int index, FluidResource resource) {
        return !resource.isEmpty() && handler.isFluidValid(index, resource.toStack(1));
    }

    @Override
    public int insert(int index, FluidResource resource, int amount, TransactionContext transaction) {
        return index == 0 ? insert(resource, amount, transaction) : 0;
    }

    @Override
    public int insert(FluidResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0) return 0;
        int n = handler.fill(resource.toStack(amount), IFluidHandler.FluidAction.SIMULATE);
        if (n > 0) transaction.onRootCommit(() -> handler.fill(resource.toStack(n), IFluidHandler.FluidAction.EXECUTE));
        return Math.max(0, n);
    }

    @Override
    public int extract(int index, FluidResource resource, int amount, TransactionContext transaction) {
        if (index < 0 || index >= size() || !resource.matches(handler.getFluidInTank(index))) return 0;
        return extract(resource, amount, transaction);
    }

    @Override
    public int extract(FluidResource resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0) return 0;
        FluidStack got = handler.drain(resource.toStack(amount), IFluidHandler.FluidAction.SIMULATE);
        int n = resource.matches(got) ? got.getAmount() : 0;
        if (n > 0) transaction.onRootCommit(() -> handler.drain(resource.toStack(n), IFluidHandler.FluidAction.EXECUTE));
        return n;
    }
}
