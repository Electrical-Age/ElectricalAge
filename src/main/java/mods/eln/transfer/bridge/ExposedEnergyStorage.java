package mods.eln.transfer.bridge;

import mods.eln.transfer.energy.EnergyHandler;
import mods.eln.transfer.transaction.Transaction;
import net.neoforged.neoforge.energy.IEnergyStorage;

/** An EA energy handler as 21.1's IEnergyStorage, for other mods (simulate = a transaction that aborts). */
public record ExposedEnergyStorage(EnergyHandler handler) implements IEnergyStorage {
    @Override
    public int receiveEnergy(int toReceive, boolean simulate) {
        if (toReceive <= 0) return 0;
        try (Transaction tx = Transaction.openRoot()) {
            int n = handler.insert(toReceive, tx);
            if (!simulate) tx.commit();
            return n;
        }
    }

    @Override
    public int extractEnergy(int toExtract, boolean simulate) {
        if (toExtract <= 0) return 0;
        try (Transaction tx = Transaction.openRoot()) {
            int n = handler.extract(toExtract, tx);
            if (!simulate) tx.commit();
            return n;
        }
    }

    @Override
    public int getEnergyStored() {
        return handler.getAmountAsInt();
    }

    @Override
    public int getMaxEnergyStored() {
        return handler.getCapacityAsInt();
    }

    @Override
    public boolean canExtract() {
        return extractEnergy(1, true) > 0;
    }

    @Override
    public boolean canReceive() {
        return receiveEnergy(1, true) > 0;
    }
}
