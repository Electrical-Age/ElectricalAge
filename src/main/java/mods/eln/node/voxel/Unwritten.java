package mods.eln.node.voxel;

import mods.eln.Eln;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The links freeze's diagnostics (todo #681): a joint a rule found at a connect that no edit wrote (contact nobody asked
 * for: under the rules it links, frozen it doesn't), and a stored joint the rules stopped giving. Logged at most once a
 * minute (with the count since), and the last few thousand kept for the GameTest harness (ElnGameTests.linksExplicit).
 */
public final class Unwritten {
    private Unwritten() {
    }

    /** One finding: where (dimension, block), when (game time), what (the joint as text), and whether it was a rule's
     *  new joint (true) or a stored joint the rules dropped (false). */
    public record Event(int dim, int x, int y, int z, long time, String what, boolean found) {
    }

    private static final int KEEP = 5000;
    private static final ArrayDeque<Event> EVENTS = new ArrayDeque<>();
    private static int sinceLog;
    private static long lastLog = Long.MIN_VALUE;

    /** A rule found joint j of piece c (block v) that no edit wrote: linked (the rules) or left out (frozen). */
    static void add(VoxelNode v, CablePart c, int[] j, boolean linked) {
        note(v, c, j, true, linked ? "a rule joined what no edit wrote" : "a contact no edit wrote, not linked");
    }

    /** Stored joint j of piece c (block v) isn't given by the rules any more and goes. True (for removeIf). */
    static boolean dropped(VoxelNode v, CablePart c, int[] j) {
        if (!c.ruleOnly.remove(j)) note(v, c, j, false, "the rules no longer give a stored joint");   // (a rule's own joint going needs no word)
        return true;
    }

    /** An editor's joint j of piece c (block v) that no rule gives now: not linked under the rules (an editor's mistake). */
    static void unconfirmed(VoxelNode v, CablePart c, int[] j) {
        note(v, c, j, false, "an editor's joint no rule gives now, not linked");
    }

    private static void note(VoxelNode v, CablePart c, int[] j, boolean found, String why) {
        var at = v.coordonate;
        long time = at.world() != null ? at.world().getGameTime() : 0;
        String what = "piece " + c.id + " " + CableLinks.describe(j);
        synchronized (EVENTS) {
            EVENTS.addLast(new Event(at.dimention, at.x, at.y, at.z, time, what, found));
            while (EVENTS.size() > KEEP) EVENTS.removeFirst();
        }
        sinceLog++;
        long now = System.currentTimeMillis();
        if (now - lastLog >= 60_000) {
            Eln.LOG.info("[eln links] {} at {}: {} ({} finding(s) since the last line)", why, at, what, sinceLog);
            lastLog = now;
            sinceLog = 0;
        }
    }

    /** The findings kept, oldest first. */
    public static List<Event> events() {
        synchronized (EVENTS) {
            return new ArrayList<>(EVENTS);
        }
    }
}
