package mods.eln.transfer.bridge;

import mods.eln.transfer.energy.EnergyHandler;
import mods.eln.transfer.transaction.TransactionContext;
import net.neoforged.neoforge.energy.IEnergyStorage;

/**
 * Another mod's IEnergyStorage as an EA handler. Amounts come from a simulation; the real transfer runs when the
 * outermost transaction commits (none if it aborts).
 */
public record ForeignEnergyHandler(IEnergyStorage storage) implements EnergyHandler {
    @Override
    public long getAmountAsLong() {
        return storage.getEnergyStored();
    }

    @Override
    public long getCapacityAsLong() {
        return storage.getMaxEnergyStored();
    }

    @Override
    public int insert(int amount, TransactionContext transaction) {
        if (amount <= 0 || !storage.canReceive()) return 0;
        int n = storage.receiveEnergy(amount, true);
        if (n > 0) transaction.onRootCommit(() -> storage.receiveEnergy(n, false));
        return Math.max(0, n);
    }

    @Override
    public int extract(int amount, TransactionContext transaction) {
        if (amount <= 0 || !storage.canExtract()) return 0;
        int n = storage.extractEnergy(amount, true);
        if (n > 0) transaction.onRootCommit(() -> storage.extractEnergy(n, false));
        return Math.max(0, n);
    }
}
