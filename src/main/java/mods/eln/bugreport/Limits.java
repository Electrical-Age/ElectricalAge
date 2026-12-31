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
    static final long COLLECT_EVERY = 120_000, UPLOAD_EVERY = 600_000, HOUR = 3_600_000, DAY = 24 * HOUR, EXPIRES = 180_000;
    static final int UPLOADS_AN_HOUR = 5, UPLOADS_A_PLAYER = 2, UPLOADS_A_DAY = 15, UPLOADS_A_PLAYER_A_DAY = 5, UPLOADS_AT_ONCE = 2, MAX_PENDING = 4;

    private record Offer<P>(UUID who, P report, long until) {
    }

    private final Map<UUID, Long> collected = new HashMap<>(), sent = new HashMap<>();
    /** The last day's uploads, oldest first. */
    private final ArrayDeque<Sent> day = new ArrayDeque<>();
    private final LinkedHashMap<String, Offer<P>> pending = new LinkedHashMap<>();
    private int uploading;

    private record Sent(UUID who, long at) {
    }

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

    /** The token of the report offered to this player ("" if none). */
    String offered(UUID who) {
        for (var e : pending.entrySet()) if (e.getValue().who.equals(who)) return e.getKey();
        return "";
    }

    boolean has(String token, UUID who, long now) {
        Offer<P> o = pending.get(token);
        return o != null && o.who.equals(who) && now < o.until;
    }

    /** Take a report offered to this player: once only, null if there is none. */
    P take(String token, UUID who, long now) {
        return has(token, who, now) ? pending.remove(token).report : null;
    }

    /** Forget the reports nobody answered for. */
    void expire(long now) {
        pending.values().removeIf(o -> now >= o.until);
    }

    /** Begin an upload: 0, or how long to wait. End it with uploaded. */
    long upload(UUID who, long now) {
        long wait = uploadWait(who, now);
        if (wait > 0) return wait;
        uploading++;
        day.addLast(new Sent(who, now));
        return 0;
    }

    /** How long until an upload may begin (0: now). */
    long uploadWait(UUID who, long now) {
        while (!day.isEmpty() && now - day.peekFirst().at >= DAY) day.removeFirst();
        long wait = Math.max(Math.max(wait(null, UPLOADS_A_DAY, DAY, now), wait(null, UPLOADS_AN_HOUR, HOUR, now)),
            Math.max(wait(who, UPLOADS_A_PLAYER, HOUR, now), wait(who, UPLOADS_A_PLAYER_A_DAY, DAY, now)));
        Long last = sent.get(who);
        if (last != null) wait = Math.max(wait, UPLOAD_EVERY - (now - last));
        return wait > 0 ? wait : uploading >= UPLOADS_AT_ONCE ? 30_000 : 0;
    }

    /** How long until this player (null: all of them) has had fewer than max uploads in the span. */
    private long wait(UUID who, int max, long span, long now) {
        long[] at = day.stream().filter(s -> (who == null || s.who.equals(who)) && now - s.at < span).mapToLong(Sent::at).toArray();
        return at.length < max ? 0 : span - (now - at[at.length - max]);
    }

    /** An upload ended. After a failed one its player may try again sooner, but it counts for the hour and the day all the
     *  same: the service counts it too. */
    void uploaded(UUID who, long now, boolean sent) {
        uploading = Math.max(0, uploading - 1);
        this.sent.values().removeIf(t -> now - t >= UPLOAD_EVERY);
        if (sent) this.sent.put(who, now);
    }
}
