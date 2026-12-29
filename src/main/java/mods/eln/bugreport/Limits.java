package mods.eln.bugreport;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * How often reports may be made and sent, and the finished ones awaiting Send or Cancel. Times in ms, from any clock
 * that only runs forward; server thread only. The service counts a whole server as one sender (6 reports an hour), so
 * one player may not use all of it.
 */
final class Limits<P> {
    static final long COLLECT_EVERY = 120_000, UPLOAD_EVERY = 600_000, HOUR = 3_600_000, EXPIRES = 180_000;
    static final int UPLOADS_AN_HOUR = 5, UPLOADS_AT_ONCE = 2, MAX_PENDING = 4;

    private record Offer<P>(UUID who, P report, long until) {
    }

    private final Map<UUID, Long> collected = new HashMap<>(), uploaded = new HashMap<>();
    private final ArrayDeque<Long> hour = new ArrayDeque<>();
    private final LinkedHashMap<String, Offer<P>> pending = new LinkedHashMap<>();
    private int uploading;

    /** Start gathering a report for this player: 0, or how long they must wait. Gathering is what costs the server,
     *  so it counts whether or not the report is sent. */
    long collect(UUID who, long now) {
        collected.values().removeIf(t -> now - t >= COLLECT_EVERY);
        Long last = collected.get(who);
        if (last != null) return COLLECT_EVERY - (now - last);
        collected.put(who, now);
        return 0;
    }

    /** Offer a finished report to its player, in place of an earlier one of theirs. */
    void offer(String token, UUID who, P report, long now) {
        pending.values().removeIf(o -> o.who.equals(who) || now >= o.until);
        while (pending.size() >= MAX_PENDING) pending.pollFirstEntry();
        pending.put(token, new Offer<>(who, report, now + EXPIRES));
    }

    boolean has(String token, UUID who, long now) {
        Offer<P> o = pending.get(token);
        return o != null && o.who.equals(who) && now < o.until;
    }

    /** Take a report offered to this player: once only, null if there is none. */
    P take(String token, UUID who, long now) {
        return has(token, who, now) ? pending.remove(token).report : null;
    }

    /** Begin an upload: 0, or how long to wait. End it with uploaded. */
    long upload(UUID who, long now) {
        uploaded.values().removeIf(t -> now - t >= UPLOAD_EVERY);
        while (!hour.isEmpty() && now - hour.peekFirst() >= HOUR) hour.removeFirst();
        Long last = uploaded.get(who);
        if (last != null) return UPLOAD_EVERY - (now - last);
        if (hour.size() >= UPLOADS_AN_HOUR) return HOUR - (now - hour.peekFirst());
        if (uploading >= UPLOADS_AT_ONCE) return 30_000;
        uploading++;
        hour.addLast(now);
        uploaded.put(who, now);
        return 0;
    }

    /** An upload ended. A failed one doesn't make its player wait, but still counts for the hour. */
    void uploaded(UUID who, long now, boolean sent) {
        uploading = Math.max(0, uploading - 1);
        if (!sent) uploaded.remove(who);
    }
}
