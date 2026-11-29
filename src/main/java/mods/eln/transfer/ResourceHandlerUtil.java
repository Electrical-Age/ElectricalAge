package mods.eln.transfer;

import mods.eln.transfer.transaction.TransactionContext;

/** Helpers over {@link ResourceHandler}. */
public final class ResourceHandlerUtil {
    private ResourceHandlerUtil() {
    }

    /** Inserts into indices that already hold the resource first, then into the others; returns what was inserted. */
    public static <T extends Resource> int insertStacking(ResourceHandler<T> handler, T resource, int amount, TransactionContext transaction) {
        if (handler == null || resource.isEmpty() || amount <= 0) return 0;
        int done = 0;
        for (int i = 0; i < handler.size() && done < amount; i++)
            if (resource.equals(handler.getResource(i))) done += handler.insert(i, resource, amount - done, transaction);
        for (int i = 0; i < handler.size() && done < amount; i++)
            if (handler.getResource(i).isEmpty()) done += handler.insert(i, resource, amount - done, transaction);
        return done;
    }
}
