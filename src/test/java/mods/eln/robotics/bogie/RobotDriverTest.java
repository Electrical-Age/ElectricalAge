package mods.eln.robotics.bogie;

import com.mojang.serialization.JsonOps;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.bogie.RobotDriver.Step;
import mods.eln.robotics.motion.Drive;
import mods.eln.robotics.motion.Footprint;
import mods.eln.robotics.motion.Pose;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** How a robot goes about its steps: where it ends, what it claims on the way, and what stops it. */
class RobotDriverTest {
    static final BlockPos O = new BlockPos(0, 64, 0);

    /** Rails everywhere but at `bad`, and a supply to play with. */
    static final class Fake implements RobotDriver.Ground {
        final Map<BlockPos, Result> bad = new HashMap<>();
        final Set<BlockPos> claimed = new HashSet<>();
        double share = 1, most = 500, used;
        int crumbs;

        @Override
        public Result next(BlockPos from, Direction way, Direction facing) {
            return bad.getOrDefault(from.relative(way), Result.OK);
        }

        @Override
        public Result turn(BlockPos at, Direction facing, boolean clockwise) {
            return Result.OK;
        }

        @Override
        public boolean claim(Collection<BlockPos> cells) {
            claimed.clear();
            claimed.addAll(cells);
            return true;
        }

        @Override
        public double supply(BlockPos rail) {
            return share;
        }

        @Override
        public double take(BlockPos rail, double joules) {
            double j = Math.min(joules, joules != RobotDriver.RUN.idleWatts() / 20 && crumbs-- > 0 ? 1e-3 : most);
            used += j;
            return j;
        }

        @Override
        public double grant(BlockPos rail, double joules) {
            return Math.min(joules, most);
        }

        @Override
        public Result mast(BlockPos at, Direction facing, int from, int to) {
            return to < 0 || to > 16 ? Result.INVALID : bad.getOrDefault(at.below(to), Result.OK);
        }

        /** A mast hanging straight down: out so far, it takes so many blocks. */
        @Override
        public Footprint footprint(int mast) {
            Set<Vec3i> s = new HashSet<>();
            for (int i = 0; i <= mast; i++) s.add(new Vec3i(0, -i, 0));
            return new Footprint(s);
        }

        @Override
        public double mastForce(boolean out) {
            return Drive.travelForce(50, out ? Direction.DOWN : Direction.UP);
        }

        @Override
        public double massKg() {
            return RobotBogie.CORE_KG;
        }
    }

    /** One tick, checking that it moved no faster than it may, and only through blocks it had claimed. */
    static void tick(RobotDriver d, long t, Fake g) {
        Pose a = d.motion().pose(t);
        d.tick(t, g);
        Pose b = d.motion().pose(t + 1);
        assertTrue(a.position().distanceTo(b.position()) <= 3 * 1.1 / 20 + 1e-6, "a jump at " + t + ": " + a + " to " + b);
        Vec3 p = b.position();
        for (double s : new double[]{-0.499, 0.499}) {
            BlockPos in = BlockPos.containing(p.x + (off(p.x) ? s : 0), p.y + (off(p.y) ? s : 0), p.z + (off(p.z) ? s : 0));
            assertTrue(g.claimed.contains(in), "in " + in + " at " + p + ", which isn't among " + g.claimed);
            double tip = d.motion().mast(t + 1);
            BlockPos end = BlockPos.containing(p.x + (off(p.x) ? s : 0), p.y - tip + (off(p.y) || off(tip + 0.5) ? s : 0), p.z + (off(p.z) ? s : 0));
            assertTrue(g.claimed.contains(end), "its mast's tip in " + end + ", which isn't among " + g.claimed);
        }
    }

    static boolean off(double x) {
        return Math.abs(x - Math.floor(x) - 0.5) > 1e-5;
    }

    static long run(RobotDriver d, long t, Fake g, int max) {
        for (int i = 0; i < max && !d.idle(); i++) tick(d, t++, g);
        assertTrue(d.idle(), "still going after " + max);
        return t;
    }

    @Test
    void stepsInTurn() {
        Fake g = new Fake();
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        assertEquals(Result.OK, d.begin(List.of(new Step(Direction.EAST, 5), new Step(null, 1), new Step(Direction.UP, 2)), g));
        assertEquals(Result.BUSY, d.begin(List.of(new Step(Direction.EAST, 1)), g));
        run(d, 0, g, 400);
        assertEquals(Result.OK, d.ended());
        assertNull(d.ended(), "said once");
        assertEquals(O.east(5).above(2), d.motion().from());
        assertEquals(Direction.EAST, d.motion().facing());
        assertEquals(Set.of(O.east(5).above(2)), g.claimed);
    }

    /** Nothing to do is done at once; saved before that was told, it is told after. */
    @Test
    void anEndIsNotLostInASave() {
        Fake g = new Fake();
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        assertEquals(Result.OK, d.begin(List.of(new Step(Direction.EAST, 1)), g));
        d.stop(0);
        d = RobotDriver.CODEC.parse(JsonOps.INSTANCE, RobotDriver.CODEC.encodeStart(JsonOps.INSTANCE, d).getOrThrow()).getOrThrow();
        assertEquals(Result.STOPPED, d.ended());
        assertEquals(Result.OK, d.begin(List.of(), g));
        d = RobotDriver.CODEC.parse(JsonOps.INSTANCE, RobotDriver.CODEC.encodeStart(JsonOps.INSTANCE, d).getOrThrow()).getOrThrow();
        assertEquals(Result.OK, d.ended());
        d = RobotDriver.CODEC.parse(JsonOps.INSTANCE, RobotDriver.CODEC.encodeStart(JsonOps.INSTANCE, d).getOrThrow()).getOrThrow();
        assertNull(d.ended(), "said once");
    }

    /** Standing still it holds its place (another may have had it when this one was loaded). */
    @Test
    void holdsItsPlaceStandingStill() {
        Fake g = new Fake();
        RobotDriver.at(O, Direction.NORTH).tick(0, g);
        assertEquals(Set.of(O), g.claimed);
    }

    /** 10 blocks at 3 m/s and 1.5 m/s^2: 10/3 s and the 2 s it takes to get going and stop. */
    @Test
    void takesItsTime() {
        Fake g = new Fake();
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        d.begin(List.of(new Step(Direction.EAST, 10)), g);
        assertEquals((10 / 3.0 + 2) * 20, run(d, 0, g, 400), 2);
    }

    /** What it climbs with is what a lift takes: weight and friction over the efficiency. */
    @Test
    void paysForALift() {
        Fake g = new Fake();
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        d.begin(List.of(new Step(Direction.UP, 10)), g);
        long t = run(d, 0, g, 400);
        assertEquals(200 * 9.81 * 1.03 * 10 / 0.82 + t, g.used, 20);   // (and 20 W idle: 1 J a tick)
    }

    @Test
    void whatIsInTheWayStopsItBefore() {
        Fake g = new Fake();
        g.bad.put(O.east(4), Result.BLOCKED);
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        d.begin(List.of(new Step(Direction.EAST, 9), new Step(Direction.UP, 1)), g);
        long t = run(d, 0, g, 400);
        assertEquals(Result.BLOCKED, d.ended());
        assertEquals(O.east(3), d.motion().from());
        assertEquals(Result.BLOCKED, d.begin(List.of(new Step(Direction.EAST, 1)), g), "it won't begin");
        assertEquals(Result.OK, d.begin(List.of(new Step(Direction.WEST, 1)), g));
        run(d, t, g, 100);
        assertEquals(O.east(2), d.motion().from());
    }

    @Test
    void powerLostAndBack() {
        Fake g = new Fake();
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        d.begin(List.of(new Step(Direction.EAST, 9)), g);
        long t = 0;
        while (t < 45) tick(d, t++, g);
        g.share = 0;
        for (int i = 0; i < 20; i++) tick(d, t++, g);
        Vec3 held = d.motion().pose(t).position();
        assertTrue(d.stalled() && off(held.x), "held between rails, " + held);
        assertNull(d.ended(), "not over yet");
        g.share = 1;
        long short1 = t;
        while (t < short1 + 60) tick(d, t++, g);
        assertTrue(d.motion().pose(t).x() > held.x + 1, "on again");
        g.share = 0;
        for (int i = 0; i <= RobotDriver.GIVE_UP_TICKS; i++) tick(d, t++, g);
        assertEquals(Result.LOW_POWER, d.ended());
        assertFalse(d.idle());
        g.share = 1;
        t = run(d, t, g, 200);
        assertNull(d.ended(), "that one was over already");
        assertFalse(off(d.motion().pose(t).x()), "it went on to the next rail");
        assertTrue(d.motion().from().getX() < 9);
    }

    /** A feeder just switched on pays the first ticks short: the robot isn't slow for it afterwards. */
    @Test
    void crumbsAtTheStart() {
        Fake g = new Fake();
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        d.begin(List.of(new Step(Direction.EAST, 10)), g);
        g.crumbs = 5;
        assertEquals((10 / 3.0 + 2) * 20 + 5, run(d, 0, g, 400), 3);
    }

    /** With half of what a lift takes it goes up at half speed, and still gets there. */
    @Test
    void shortOfPower() {
        Fake g = new Fake();
        g.most = 200 * 9.81 * 1.03 * 3 / 0.82 / 20 / 2;
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        d.begin(List.of(new Step(Direction.UP, 12)), g);
        assertEquals(12 / 1.5 * 20, run(d, 0, g, 600), 30);
        assertEquals(O.above(12), d.motion().from());
    }

    @Provide
    Arbitrary<List<Step>> todos() {
        Arbitrary<Step> one = Arbitraries.oneOf(
            Combinators.combine(Arbitraries.of(Direction.class), Arbitraries.integers().between(1, 12)).as(Step::new),
            Arbitraries.of(new Step(null, 1), new Step(null, -1), new Step(null, 2)),
            Arbitraries.integers().between(-6, 6).filter(n -> n != 0).map(Step::mast));
        return one.list().ofMinSize(1).ofMaxSize(5).filter(l -> !l.getFirst().mast() || l.getFirst().n() > 0);
    }

    /**
     * Whatever comes in between (a stop, blocks in the way, a sagging, short or dead supply, a save and a load), it never
     * leaves the blocks it claimed, ends on the middle of a rail facing a side, and its command's end is said once.
     */
    @Property(tries = 300)
    void alwaysEndsOnARail(@ForAll("todos") List<Step> todo, @ForAll long seed) {
        var rnd = new java.util.Random(seed);
        Fake g = new Fake();
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        g.claim(d.cells(0, g::footprint));   // (as the entity does when it comes into the level)
        assertEquals(Result.OK, d.begin(todo, g));
        int ends = 0;
        long t = 0;
        boolean stopped = false;
        for (; t < 4000 && !d.idle(); t++) {
            int k = t < 1500 ? rnd.nextInt(400) : 0;
            if (k == 1) d.stop(t);
            stopped |= k == 1;
            if (k == 2) g.share = 0;
            if (k == 3) g.share = 0.2 + 1.2 * rnd.nextDouble();
            if (k == 4) g.most = 20 + 500 * rnd.nextDouble();
            if (k == 8) g.bad.put(d.rail(t).below(1 + rnd.nextInt(6)), Result.BLOCKED);
            if (k == 5) g.bad.put(d.rail(t).relative(d.motion().way(), rnd.nextInt(6)), Result.byId(1 + rnd.nextInt(2)));
            if (k == 6) d = RobotDriver.CODEC.parse(JsonOps.INSTANCE, RobotDriver.CODEC.encodeStart(JsonOps.INSTANCE, d).getOrThrow()).getOrThrow();
            if (t == 1500 || k == 7) {
                g.share = 1;
                g.most = 500;
            }
            tick(d, t, g);
            Result r = d.ended();
            if (r != null) {
                ends++;
                if (r == Result.STOPPED) assertTrue(stopped);
            }
        }
        assertTrue(d.idle(), "still going");
        assertEquals(1, ends, "its end is said once");
        Pose p = d.motion().pose(t);
        assertEquals(0, p.position().distanceTo(Vec3.atCenterOf(d.motion().from())), 1e-9);
        assertEquals(Pose.turnOf(d.motion().facing()), p.turn(), 1e-9);
        assertEquals(d.motion().mast(t), d.motion().mast(), 1e-9);
        assertEquals(g.footprint(d.motion().mast()).at(d.motion().from(), d.motion().facing()), g.claimed);
    }

    /** The mast goes out, stays out as the robot drives and through a save, and comes in; lifting it costs its weight's work. */
    @Test
    void theMast() {
        Fake g = new Fake();
        RobotDriver d = RobotDriver.at(O, Direction.NORTH);
        assertEquals(Result.INVALID, d.begin(List.of(Step.mast(-1)), g), "it is in");
        d.begin(List.of(Step.mast(6), new Step(Direction.EAST, 2)), g);
        long t = run(d, 0, g, 400);
        assertEquals(Result.OK, d.ended());
        assertEquals(6, d.motion().mast());
        assertEquals(7, g.claimed.size());
        d = RobotDriver.CODEC.parse(JsonOps.INSTANCE, RobotDriver.CODEC.encodeStart(JsonOps.INSTANCE, d).getOrThrow()).getOrThrow();
        assertEquals(6, d.motion().mast(), "saved");
        g.used = 0;
        d.begin(List.of(Step.mast(-6)), g);
        long t1 = run(d, t, g, 400);
        assertEquals(50 * 9.81 * 1.03 * 6 / 0.82 + (t1 - t), g.used, 10);
        assertEquals(0, d.motion().mast());
        g.bad.put(O.east(2).below(4), Result.BLOCKED);
        d.begin(List.of(Step.mast(9)), g);
        run(d, t1, g, 400);
        assertEquals(Result.BLOCKED, d.ended());
        assertEquals(3, d.motion().mast(), "as far as it could");
    }
}
