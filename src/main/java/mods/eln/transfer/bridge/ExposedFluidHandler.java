package mods.eln.transfer.bridge;

import mods.eln.transfer.ResourceHandler;
import mods.eln.transfer.fluid.FluidResource;
import mods.eln.transfer.transaction.Transaction;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/** An EA fluid handler as 21.1's IFluidHandler, for other mods (simulate = a transaction that aborts). */
public record ExposedFluidHandler(ResourceHandler<FluidResource> handler) implements IFluidHandler {
    @Override
    public int getTanks() {
        return handler.size();
    }

    @Override
    public FluidStack getFluidInTank(int tank) {
        return handler.getResource(tank).toStack(handler.getAmountAsInt(tank));
    }

    @Override
    public int getTankCapacity(int tank) {
        return handler.getCapacityAsInt(tank, handler.getResource(tank));
    }

    @Override
    public boolean isFluidValid(int tank, FluidStack stack) {
        return handler.isValid(tank, FluidResource.of(stack));
    }

    @Override
    public int fill(FluidStack resource, FluidAction action) {
        if (resource.isEmpty()) return 0;
        try (Transaction tx = Transaction.openRoot()) {
            int n = handler.insert(FluidResource.of(resource), resource.getAmount(), tx);
            if (action.execute()) tx.commit();
            return n;
        }
    }

    @Override
    public FluidStack drain(FluidStack resource, FluidAction action) {
        if (resource.isEmpty()) return FluidStack.EMPTY;
        FluidResource r = FluidResource.of(resource);
        try (Transaction tx = Transaction.openRoot()) {
            int n = handler.extract(r, resource.getAmount(), tx);
            if (action.execute()) tx.commit();
            return r.toStack(n);
        }
    }

    @Override
    public FluidStack drain(int maxDrain, FluidAction action) {
        if (maxDrain <= 0) return FluidStack.EMPTY;
        for (int i = 0; i < handler.size(); i++) {
            FluidResource r = handler.getResource(i);
            if (r.isEmpty() || handler.getAmountAsLong(i) <= 0) continue;
            try (Transaction tx = Transaction.openRoot()) {
                int n = handler.extract(r, maxDrain, tx);
                if (n <= 0) continue;
                if (action.execute()) tx.commit();
                return r.toStack(n);
            }
        }
        return FluidStack.EMPTY;
    }
}
