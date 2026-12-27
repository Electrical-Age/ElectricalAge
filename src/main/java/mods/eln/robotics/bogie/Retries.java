package mods.eln.robotics.bogie;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The requests a robot has answered lately, so one sent again (its answer was lost: a bus drops packets over its cap) is
 * answered again and not done again. A request is the same if its sender, seq and every byte are; an answered one is
 * forgotten KEEP ticks after it was over, since a sender's seqs come round again and a computer that rebooted starts
 * anew.
 */
public final class Retries {
    public static final int KEEP = 200, MAX = 64;

    private record Key(int source, int seq) {
    }

    /** One request and what it was answered. */
    public static final class Entry {
        final int op;
        final byte[] args;
        final List<Protocol.Frame> answers = new ArrayList<>();
        private long over = Long.MAX_VALUE;

        private Entry(int op, byte[] args) {
            this.op = op;
            this.args = args;
        }

        /** An answer went out. */
        public void answered(Protocol.Frame f) {
            answers.add(f);
        }

        /** It is over (its last answer went out) at tick now. */
        public void over(long now) {
            over = now;
        }
    }

    private final Map<Key, Entry> entries = new LinkedHashMap<>();

    /** The answers to a request seen before, to send again; null: it is new (begin it). */
    public @Nullable List<Protocol.Frame> seen(long now, int source, int seq, int op, byte[] args) {
        entries.values().removeIf(e -> e.over != Long.MAX_VALUE && now - e.over > KEEP);
        Entry e = entries.get(new Key(source, seq));
        return e != null && e.op == op && Arrays.equals(e.args, args) ? List.copyOf(e.answers) : null;
    }

    /** A new request (one with the same sender and seq but other bytes is forgotten). */
    public Entry begin(int source, int seq, int op, byte[] args) {
        Entry e = new Entry(op, args.clone());
        entries.remove(new Key(source, seq));
        entries.put(new Key(source, seq), e);
        var it = entries.values().iterator();
        while (entries.size() > MAX) {
            it.next();
            it.remove();
        }
        return e;
    }

    public void clear() {
        entries.clear();
    }
}
