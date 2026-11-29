package mods.eln.transfer;

import mods.eln.transfer.transaction.TransactionContext;

/**
 * Indexed storage of resources (26.x's ResourceHandler). Changes made in a transaction are undone when it aborts.
 */
public interface ResourceHandler<T extends Resource> {
    int size();

    T getResource(int index);

    long getAmountAsLong(int index);

    default int getAmountAsInt(int index) {
        return (int) Math.min(Integer.MAX_VALUE, getAmountAsLong(index));
    }

    long getCapacityAsLong(int index, T resource);

    default int getCapacityAsInt(int index, T resource) {
        return (int) Math.min(Integer.MAX_VALUE, getCapacityAsLong(index, resource));
    }

    boolean isValid(int index, T resource);

    /** Inserts up to amount into the index; returns what was inserted. */
    int insert(int index, T resource, int amount, TransactionContext transaction);

    /** Extracts up to amount from the index; returns what was extracted. */
    int extract(int index, T resource, int amount, TransactionContext transaction);

    /** Inserts into every index in order until amount is placed. */
    default int insert(T resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0) return 0;
        int done = 0;
        for (int i = 0; i < size() && done < amount; i++) done += insert(i, resource, amount - done, transaction);
        return done;
    }

    /** Extracts from every index in order until amount is taken. */
    default int extract(T resource, int amount, TransactionContext transaction) {
        if (resource.isEmpty() || amount <= 0) return 0;
        int done = 0;
        for (int i = 0; i < size() && done < amount; i++) done += extract(i, resource, amount - done, transaction);
        return done;
    }
}
