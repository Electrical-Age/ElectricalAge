package mods.eln.transfer.transaction;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A transaction on the current thread (26.x's Transaction). Use with try-with-resources: closing without
 * {@link #commit()} aborts, which reverts every journal enlisted in it. A nested transaction's commit hands its
 * changes to the enclosing one; only the outermost commit makes them final.
 */
public final class Transaction implements TransactionContext, AutoCloseable {
    private static final ThreadLocal<Transaction> CURRENT = new ThreadLocal<>();

    private final Transaction parent;
    private final int depth;
    private final Thread thread = Thread.currentThread();
    private final List<SnapshotJournal<?>> journals = new ArrayList<>();
    private final List<Runnable> rootActions = new ArrayList<>();
    private boolean closed;

    private Transaction(Transaction parent) {
        this.parent = parent;
        this.depth = parent == null ? 0 : parent.depth + 1;
    }

    /**
     * Opens an outermost transaction. When one is already open on this thread (an adapter for another mod called
     * from inside EA's own transaction), the new one nests in it instead.
     */
    public static Transaction openRoot() {
        return open(null);
    }

    /** Opens a transaction nested in the given one (which must be the innermost open one), or an outermost one. */
    public static Transaction open(@Nullable TransactionContext parent) {
        Transaction current = CURRENT.get();
        if (parent != null && parent != current)
            throw new IllegalStateException("A transaction can only be nested in the innermost open transaction");
        Transaction t = new Transaction(current);
        CURRENT.set(t);
        return t;
    }

    /** The innermost open transaction on this thread, or null. */
    public static @Nullable TransactionContext getCurrentOpenedTransaction() {
        return CURRENT.get();
    }

    @Override
    public int depth() {
        return depth;
    }

    @Override
    public void onRootCommit(Runnable action) {
        checkOpen();
        rootActions.add(action);
    }

    void enlist(SnapshotJournal<?> journal) {
        checkOpen();
        journals.add(journal);
    }

    private void checkOpen() {
        if (closed) throw new IllegalStateException("Transaction is closed");
        if (Thread.currentThread() != thread) throw new IllegalStateException("Transaction used on another thread");
    }

    private void finish() {
        checkOpen();
        if (CURRENT.get() != this) throw new IllegalStateException("Only the innermost transaction can be closed");
        closed = true;
        CURRENT.set(parent);
    }

    /** Keeps the changes: final for an outermost transaction, handed to the enclosing one otherwise. */
    public void commit() {
        finish();
        if (parent == null) {
            for (SnapshotJournal<?> j : journals) j.rootCommitted(this);
            for (Runnable r : rootActions) r.run();
        } else {
            for (SnapshotJournal<?> j : journals) j.nestedCommitted(this, parent);
            parent.rootActions.addAll(rootActions);
        }
    }

    /** Reverts every change made in this transaction. */
    public void abort() {
        finish();
        for (int i = journals.size() - 1; i >= 0; i--) journals.get(i).aborted(this);
    }

    @Override
    public void close() {
        if (!closed) abort();
    }
}
