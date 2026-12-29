package mods.eln.sim.fluid;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;

/**
 * SpikeCapture's latest records in memory, for bug reports (mods.eln.bugreport): trouble in the fluid solver has often
 * passed by the time a player reports it. Always on and bounded in size (-Deln.fluidRingMb, 8 by default, 0 = off);
 * nothing goes to disk, and a restart forgets it.
 */
public final class SpikeRing {
    /** Where a network was: its level and the blocks of its devices' ports. A player often rebuilds a plant before
     *  reporting it, so a record is found by its place as well as by its topology. */
    public record Place(Object level, long[] blocks) {
        public static final Place NOWHERE = new Place(null, new long[0]);

        public boolean near(Object level, Predicate<Long> in) {
            if (!java.util.Objects.equals(level, this.level)) return false;
            for (long b : blocks) if (in.test(b)) return true;
            return false;
        }
    }

    /** One recorded step: when (ms), its network's topology hash and place, and its SpikeCapture record. */
    public record Entry(long at, long topo, Place place, String text) {
    }

    private final long maxChars;
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private long chars;

    public SpikeRing(long maxChars) {
        this.maxChars = maxChars;
    }

    synchronized void add(Entry e) {
        if (e.text.length() > maxChars) return;
        entries.addLast(e);
        chars += e.text.length();
        while (chars > maxChars) chars -= entries.removeFirst().text.length();
    }

    /** The records since a time (ms) that a test accepts, newest first. */
    public synchronized List<Entry> since(long ms, Predicate<Entry> wanted) {
        List<Entry> out = new ArrayList<>();
        for (Iterator<Entry> i = entries.descendingIterator(); i.hasNext(); ) {
            Entry e = i.next();
            if (e.at < ms) break;
            if (wanted.test(e)) out.add(e);
        }
        return out;
    }

    public synchronized void clear() {
        entries.clear();
        chars = 0;
    }
}
