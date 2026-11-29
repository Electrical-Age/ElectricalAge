package mods.eln.transfer.energy;

import mods.eln.transfer.transaction.TransactionContext;

/** Stored energy in FE (26.x's EnergyHandler). Changes made in a transaction are undone when it aborts. */
public interface EnergyHandler {
    long getAmountAsLong();

    default int getAmountAsInt() {
        return (int) Math.min(Integer.MAX_VALUE, getAmountAsLong());
    }

    long getCapacityAsLong();

    default int getCapacityAsInt() {
        return (int) Math.min(Integer.MAX_VALUE, getCapacityAsLong());
    }

    /** Inserts up to amount FE; returns what was inserted. */
    int insert(int amount, TransactionContext transaction);

    /** Extracts up to amount FE; returns what was extracted. */
    int extract(int amount, TransactionContext transaction);
}
