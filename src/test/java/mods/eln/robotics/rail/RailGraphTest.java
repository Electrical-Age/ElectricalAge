package mods.eln.robotics.rail;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** The rail graph: what joins, networks across changes, and routes against a plain search. */
class RailGraphTest {
    static int arms(Direction... ds) {
        int m = 0;
        for (Direction d : ds) m |= RailGraph.bit(d);
        return m;
    }

    static final int ALL = 0x3F;

    static LongSet at(BlockPos p) {
        return LongSet.of(p.asLong());
    }

    @Test
    void bothArmsJoin() {
        RailGraph g = new RailGraph();
        BlockPos a = new BlockPos(0, 64, 0), b = a.east();
        g.put(a, Direction.DOWN, arms(Direction.EAST));
        g.put(b, Direction.DOWN, arms(Direction.NORTH));
        assertFalse(g.joined(a, Direction.EAST), "only one points at the other");
        assertNotSame(g.network(a), g.network(b));
        g.put(b, Direction.DOWN, arms(Direction.NORTH, Direction.WEST));
        assertTrue(g.joined(a, Direction.EAST) && g.joined(b, Direction.WEST));
        assertSame(g.network(a), g.network(b));
    }

    @Test
    void noArmIntoTheMount() {
        RailGraph g = new RailGraph();
        g.put(BlockPos.ZERO, Direction.DOWN, ALL);
        assertFalse(g.get(BlockPos.ZERO).arm(Direction.DOWN));
        assertTrue(g.get(BlockPos.ZERO).arm(Direction.UP));
    }

    @Test
    void aNetworkGoesStaleWhenItSplitsOrJoins() {
        RailGraph g = new RailGraph();
        for (int x = 0; x < 40; x++) g.put(new BlockPos(x, 64, 0), null, ALL);
        var n = g.network(BlockPos.ZERO.above(64));
        assertEquals(40, n.size());
        assertSame(n, g.network(new BlockPos(39, 64, 0)), "kept while nothing changes");
        g.setStation(new BlockPos(39, 64, 0), "dock");
        g.put(new BlockPos(5, 64, 0), Direction.DOWN, ALL);   // (it had no arm down to use)
        assertEquals(40, g.network(new BlockPos(39, 64, 0)).size());
        n = g.network(new BlockPos(0, 64, 0));
        g.remove(new BlockPos(20, 64, 0));
        assertTrue(n.stale());
        assertEquals(20, g.network(new BlockPos(0, 64, 0)).size());
        assertEquals(19, g.network(new BlockPos(39, 64, 0)).size());
        assertNull(g.network(new BlockPos(20, 64, 0)));
        assertNull(g.route(new BlockPos(0, 64, 0), at(new BlockPos(39, 64, 0))));
        g.put(new BlockPos(20, 64, 0), null, ALL);
        assertEquals(40, g.network(new BlockPos(0, 64, 0)).size());
    }

    @Test
    void stations() {
        RailGraph g = new RailGraph();
        for (int x = 0; x < 10; x++) g.put(new BlockPos(x, 64, 0), null, ALL);
        BlockPos far = new BlockPos(9, 64, 0), near = new BlockPos(3, 64, 0);
        assertFalse(g.setStation(new BlockPos(0, 65, 0), "dock"), "no rail");
        assertFalse(g.setStation(far, "a name of more than 24 letters"));
        assertFalse(g.setStation(far, "gr\u00f8nn"));
        assertFalse(g.setStation(far, " dock"));
        assertTrue(g.setStation(far, "dock") && g.setStation(near, "dock"));
        var n = g.network(far);
        assertEquals(List.of("dock"), g.stationNames(n));
        assertEquals(List.of(new RailGraph.Leg(Direction.EAST, 3)), g.route(new BlockPos(0, 64, 0), g.stations(n, "dock")), "the nearest");
        g.put(near, Direction.DOWN, ALL);
        assertEquals("dock", g.get(near).station(), "a wrenched rail keeps its name");
        g.remove(near);
        g.put(near, null, ALL);
        assertNull(g.get(near).station(), "a new one has none");
    }

    @Test
    void fewestCorners() {
        RailGraph g = new RailGraph();
        for (int x = 0; x <= 6; x++) for (int z = 0; z <= 6; z++) g.put(new BlockPos(x, 64, z), Direction.UP, ALL);
        var r = g.route(new BlockPos(0, 64, 0), at(new BlockPos(6, 64, 5)));
        assertEquals(2, r.size(), "one corner across a full field: " + r);
        assertEquals(11, r.stream().mapToInt(RailGraph.Leg::length).sum());
        assertEquals(List.of(), g.route(BlockPos.ZERO.above(64), at(BlockPos.ZERO.above(64))), "there already");
    }

    /** In a random maze every route walks along joins to a goal, and no plain search finds a shorter one. */
    @Property(tries = 300)
    void routesAreShortest(@ForAll long seed, @ForAll @IntRange(min = 2, max = 5) int size) {
        Random rnd = new Random(seed);
        RailGraph g = new RailGraph();
        for (int i = 0; i < size * size * size; i++)
            if (rnd.nextInt(10) < 9) g.put(new BlockPos(i % size - 2, i / size % size - 2, i / size / size - 2), null, rnd.nextInt(64) | rnd.nextInt(64));
        BlockPos from = new BlockPos(-2, -2, -2), to = new BlockPos(size - 3, size - 3, size - 3);
        Map<BlockPos, Integer> far = new HashMap<>();
        if (g.get(from) != null) {
            far.put(from, 0);
            ArrayDeque<BlockPos> q = new ArrayDeque<>(List.of(from));
            while (!q.isEmpty()) {
                BlockPos p = q.poll();
                for (Direction d : Direction.values())
                    if (g.joined(p, d) && far.putIfAbsent(p.relative(d), far.get(p) + 1) == null) q.add(p.relative(d));
            }
            assertEquals(far.size(), g.network(from).size(), "its network is what the search reaches");
        }
        var r = g.route(from, new LongOpenHashSet(new long[]{to.asLong()}));
        assertEquals(far.containsKey(to), r != null);
        if (r == null) return;
        BlockPos p = from;
        Direction last = null;
        for (var leg : r) {
            assertNotEquals(last, leg.dir(), "a straight run is one leg");
            for (int i = 0; i < leg.length(); i++) {
                assertTrue(g.joined(p, leg.dir()));
                p = p.relative(leg.dir());
            }
            last = leg.dir();
        }
        assertEquals(to, p);
        assertEquals(far.get(to), r.stream().mapToInt(RailGraph.Leg::length).sum());
    }
}
