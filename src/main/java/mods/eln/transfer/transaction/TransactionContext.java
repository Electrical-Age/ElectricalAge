package mods.eln.transfer.transaction;

/** An open transaction as seen by handlers: they journal their state in it before they change anything. */
public interface TransactionContext {
    /** 0 for an outermost transaction, 1 for one nested in it, and so on. */
    int depth();

    /** Runs the action once the outermost transaction commits; dropped if this or an enclosing one aborts. */
    void onRootCommit(Runnable action);
}
