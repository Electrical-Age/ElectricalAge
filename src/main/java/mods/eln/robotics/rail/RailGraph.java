package mods.eln.robotics.rail;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * The robot rails of a level as a graph, loaded chunks or not: each rail's mount, arms and station name. Two rails are
 * joined only where both have an arm toward the other, so an arm pointing at nothing does no harm. Networks (all the
 * rails joined to one another) are found when asked for and kept until a rail of theirs, or beside them, changes. No
 * level here: RailGraphData saves it and keeps it to the blocks.
 */
public final class RailGraph {
    /** The longest station name, and what it may hold: printable ASCII (it goes over the bus). */
    public static final int MAX_STATION = 24;

    /** A rail: the side it is mounted on (null: a truss, on nothing), its arms (bit get3DDataValue), its station name. */
    public record Cell(@Nullable Direction mount, int arms, @Nullable String station) {
        public Cell {
            arms &= 0x3F;
            if (mount != null) arms &= ~bit(mount);
        }

        public boolean arm(Direction d) {
            return (arms & bit(d)) != 0;
        }
    }

    /** Rails joined to one another. Not the current one any more once stale() (a rail changed): ask the graph again. */
    public static final class Network {
        private final LongOpenHashSet cells = new LongOpenHashSet();
        private boolean stale;

        public LongSet cells() {
            return LongSets.unmodifiable(cells);
        }

        public boolean contains(BlockPos p) {
            return cells.contains(p.asLong());
        }

        public int size() {
            return cells.size();
        }

        public boolean stale() {
            return stale;
        }
    }

    /** A straight run of a route: this many rails on in one direction. */
    public record Leg(Direction dir, int length) {
    }

    private final Long2ObjectOpenHashMap<Cell> cells = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<LongOpenHashSet> byChunk = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Network> networks = new Long2ObjectOpenHashMap<>();

    public static int bit(Direction d) {
        return 1 << d.get3DDataValue();
    }

    /** May this be a station's name: 1 to MAX_STATION printable ASCII characters, no space at either end? */
    public static boolean validStation(@Nullable String s) {
        if (s == null || s.isEmpty() || s.length() > MAX_STATION || !s.strip().equals(s)) return false;
        return s.chars().allMatch(c -> c >= 0x20 && c < 0x7F);
    }

    public @Nullable Cell get(BlockPos p) {
        return cells.get(p.asLong());
    }

    public int size() {
        return cells.size();
    }

    public Iterable<Long2ObjectMap.Entry<Cell>> entries() {
        return cells.long2ObjectEntrySet();
    }

    /** The rails in a chunk (a copy: the caller may change them). */
    public long[] inChunk(int cx, int cz) {
        LongOpenHashSet s = byChunk.get(ChunkPos.pack(cx, cz));
        return s == null ? new long[0] : s.toLongArray();
    }

    /** The rail here has this mount and these arms (a new one, or changed; its station name stays). True if that's news. */
    public boolean put(BlockPos p, @Nullable Direction mount, int arms) {
        long k = p.asLong();
        Cell was = cells.get(k), now = new Cell(mount, arms, was == null ? null : was.station());
        if (now.equals(was)) return false;
        cells.put(k, now);
        if (was == null) byChunk.computeIfAbsent(chunk(p), q -> new LongOpenHashSet()).add(k);
        if (was == null || was.arms() != now.arms()) changed(p);
        return true;
    }

    /** No rail here (any more); its station name goes with it. True if there was one. */
    public boolean remove(BlockPos p) {
        long k = p.asLong();
        if (cells.remove(k) == null) return false;
        LongOpenHashSet s = byChunk.get(chunk(p));
        if (s != null && s.remove(k) && s.isEmpty()) byChunk.remove(chunk(p));
        changed(p);
        return true;
    }

    /** Name the rail here as a station, or take its name away (null). False: no rail, or not a name (validStation). */
    public boolean setStation(BlockPos p, @Nullable String name) {
        Cell c = get(p);
        if (c == null || name != null && !validStation(name)) return false;
        cells.put(p.asLong(), new Cell(c.mount(), c.arms(), name));
        return true;
    }

    private static long chunk(BlockPos p) {
        return ChunkPos.pack(p.getX() >> 4, p.getZ() >> 4);
    }

    private void changed(BlockPos p) {
        drop(p.asLong());
        for (Direction d : Direction.values()) drop(p.relative(d).asLong());
    }

    private void drop(long k) {
        Network n = networks.get(k);
        if (n == null) return;
        n.stale = true;
        for (long c : n.cells) networks.remove(c);
    }

    /** Are the rail here and the next one in direction d joined: both there, each with an arm toward the other? */
    public boolean joined(BlockPos p, Direction d) {
        return joined(p.asLong(), d);
    }

    private boolean joined(long k, Direction d) {
        Cell a = cells.get(k);
        if (a == null || !a.arm(d)) return false;
        Cell b = cells.get(BlockPos.offset(k, d));
        return b != null && b.arm(d.getOpposite());
    }

    /** The network of the rail here, or null: no rail. The same object until it is stale. */
    public @Nullable Network network(BlockPos p) {
        long start = p.asLong();
        if (!cells.containsKey(start)) return null;
        Network known = networks.get(start);
        if (known != null) return known;
        Network n = new Network();
        LongArrayFIFOQueue q = new LongArrayFIFOQueue();
        n.cells.add(start);
        q.enqueue(start);
        while (!q.isEmpty()) {
            long k = q.dequeueLong();
            networks.put(k, n);
            for (Direction d : Direction.values()) {
                long next = BlockPos.offset(k, d);
                if (joined(k, d) && n.cells.add(next)) q.enqueue(next);
            }
        }
        return n;
    }

    private record Step(long cell, int dir, long cost, long order) {
    }

    /**
     * The way from one rail to the nearest of the goals, as straight legs: the fewest rails, then the fewest corners.
     * Empty: it is at a goal; null: none can be reached.
     */
    public @Nullable List<Leg> route(BlockPos from, LongSet goals) {
        long start = from.asLong();
        if (!cells.containsKey(start) || goals.isEmpty()) return null;
        if (goals.contains(start)) return List.of();
        // a rail entered going one way is a place of its own: corners depend on it (key: the rail, then the way in)
        Map<Long, long[]> best = new HashMap<>();   // rail -> cost by way in
        Map<Long, byte[]> cameBy = new HashMap<>();   // rail -> the way in of the step before, by way in
        PriorityQueue<Step> q = new PriorityQueue<>((a, b) -> a.cost != b.cost ? Long.compare(a.cost, b.cost) : Long.compare(a.order, b.order));
        long order = 0;
        q.add(new Step(start, -1, 0, order++));
        while (!q.isEmpty()) {
            Step s = q.poll();
            if (s.dir >= 0 && best.get(s.cell)[s.dir] < s.cost) continue;
            if (goals.contains(s.cell)) return legs(start, s, cameBy);
            for (Direction d : Direction.values()) {
                if (!joined(s.cell, d)) continue;
                int di = d.get3DDataValue();
                long next = BlockPos.offset(s.cell, d);
                long cost = s.cost + RAIL + (s.dir >= 0 && s.dir != di ? 1 : 0);
                long[] c = best.computeIfAbsent(next, k -> new long[]{Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE});
                if (cost >= c[di]) continue;
                c[di] = cost;
                cameBy.computeIfAbsent(next, k -> new byte[6])[di] = (byte) s.dir;
                q.add(new Step(next, di, cost, order++));
            }
        }
        return null;
    }

    /** A rail's cost against a corner's: a route never goes a rail further to save corners. */
    private static final long RAIL = 1L << 32;

    private static List<Leg> legs(long start, Step end, Map<Long, byte[]> cameBy) {
        List<Leg> out = new ArrayList<>();
        long k = end.cell;
        int d = end.dir, n = 0;
        while (true) {
            Direction dir = Direction.from3DDataValue(d);
            n++;
            int before = cameBy.get(k)[d];
            k = BlockPos.offset(k, dir.getOpposite());
            if (before != d) {
                out.add(new Leg(dir, n));
                n = 0;
            }
            if (before < 0) break;
            d = before;
        }
        if (k != start) throw new IllegalStateException("route doesn't lead back to its start");
        Collections.reverse(out);
        return out;
    }

    /** The rails of a network named so (several may share a name). */
    public LongSet stations(Network n, String name) {
        LongOpenHashSet out = new LongOpenHashSet();
        for (long k : n.cells) {
            Cell c = cells.get(k);
            if (c != null && name.equals(c.station())) out.add(k);
        }
        return out;
    }

    /** The station names on a network, in order, each once. */
    public List<String> stationNames(Network n) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        for (long k : n.cells) {
            Cell c = cells.get(k);
            if (c != null && c.station() != null) out.add(c.station());
        }
        return List.copyOf(out);
    }
}
