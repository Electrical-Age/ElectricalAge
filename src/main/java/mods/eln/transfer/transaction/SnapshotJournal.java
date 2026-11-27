package mods.eln.transfer.transaction;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * State that rolls back with transactions (26.x's SnapshotJournal): call {@link #updateSnapshots} before each change;
 * an abort restores the state from before the transaction's first change.
 */
public abstract class SnapshotJournal<T> {
    private final Map<Transaction, T> snapshots = new IdentityHashMap<>();

    protected abstract T createSnapshot();

    protected abstract void revertToSnapshot(T snapshot);

    /** Called once the outermost transaction commits, with the state from before it. */
    protected void onRootCommit(T originalState) {
    }

    /** Takes a snapshot for this transaction, unless it already has one. */
    public void updateSnapshots(TransactionContext transaction) {
        Transaction tx = (Transaction) transaction;
        if (!snapshots.containsKey(tx)) {
            snapshots.put(tx, createSnapshot());
            tx.enlist(this);
        }
    }

    void aborted(Transaction tx) {
        T s = snapshots.remove(tx);
        if (s != null) revertToSnapshot(s);
    }

    void nestedCommitted(Transaction tx, Transaction parent) {
        T s = snapshots.remove(tx);
        if (!snapshots.containsKey(parent)) {
            snapshots.put(parent, s);
            parent.enlist(this);
        }
    }

    void rootCommitted(Transaction tx) {
        onRootCommit(snapshots.remove(tx));
    }
}
