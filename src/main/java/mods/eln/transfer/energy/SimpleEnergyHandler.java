package mods.eln.transfer.energy;

import mods.eln.transfer.transaction.SnapshotJournal;
import mods.eln.transfer.transaction.TransactionContext;

/** An energy buffer with insert and extract limits per call (26.x's SimpleEnergyHandler). */
public class SimpleEnergyHandler extends SnapshotJournal<Integer> implements EnergyHandler {
    protected int energy;
    protected final int capacity, maxInsert, maxExtract;

    public SimpleEnergyHandler(int capacity) {
        this(capacity, capacity, capacity, 0);
    }

    public SimpleEnergyHandler(int capacity, int maxTransfer) {
        this(capacity, maxTransfer, maxTransfer, 0);
    }

    public SimpleEnergyHandler(int capacity, int maxInsert, int maxExtract) {
        this(capacity, maxInsert, maxExtract, 0);
    }

    public SimpleEnergyHandler(int capacity, int maxInsert, int maxExtract, int energy) {
        this.capacity = capacity;
        this.maxInsert = maxInsert;
        this.maxExtract = maxExtract;
        this.energy = Math.max(0, Math.min(capacity, energy));
    }

    @Override
    protected Integer createSnapshot() {
        return energy;
    }

    @Override
    protected void revertToSnapshot(Integer snapshot) {
        energy = snapshot;
    }

    @Override
    protected void onRootCommit(Integer originalState) {
        if (originalState != energy) onEnergyChanged(originalState);
    }

    /** After the outermost transaction that changed the amount commits. */
    protected void onEnergyChanged(int previousAmount) {
    }

    @Override
    public long getAmountAsLong() {
        return energy;
    }

    @Override
    public long getCapacityAsLong() {
        return capacity;
    }

    /** Sets the amount outside any transaction. */
    public void set(int amount) {
        energy = Math.max(0, Math.min(capacity, amount));
    }

    @Override
    public int insert(int amount, TransactionContext transaction) {
        int n = Math.min(Math.min(amount, maxInsert), capacity - energy);
        if (n <= 0) return 0;
        updateSnapshots(transaction);
        energy += n;
        return n;
    }

    @Override
    public int extract(int amount, TransactionContext transaction) {
        int n = Math.min(Math.min(amount, maxExtract), energy);
        if (n <= 0) return 0;
        updateSnapshots(transaction);
        energy -= n;
        return n;
    }
}
