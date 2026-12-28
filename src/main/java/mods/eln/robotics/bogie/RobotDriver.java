package mods.eln.robotics.bogie;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.motion.Drive;
import mods.eln.robotics.motion.Footprint;
import mods.eln.robotics.motion.RobotMotion;
import mods.eln.robotics.motion.Segment;
import mods.eln.robotics.rail.RailGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * What moves a robot: the steps left to do, the motion it is in, and what it may do next. Each tick it makes sure of the
 * blocks it couldn't stop short of (Ground.next, Ground.claim) and lets go of those behind it; when one can't be had it
 * stops on the last rail that is sure, so it always comes to rest in the middle of a rail, facing a block's side. It goes
 * no faster than its supply's voltage lets it, and no further than what it gets pays for (Drive). No level here: Ground is
 * what it knows of the world.
 */
public final class RobotDriver {
    /** A run, and a turn (positions in radians). 400 V (Baughn 2026-12-27); a lift at full speed takes 7.4 kW of a feeder's 10. */
    public static final Drive RUN = new Drive(400, 3, 1.5, 20, 0.82, 200), TURN = new Drive(400, 1.6, 3, 20, 0.82, 200),
        MAST = new Drive(400, 1.5, 1.5, 20, 0.82, 200);
    /** This long without power and the command under way is over (LOW_POWER). */
    public static final int GIVE_UP_TICKS = 100;
    /** The least ticks between two changes of speed, after a tick that wasn't paid in full too; and how much of a change counts. */
    static final int RETARGET_TICKS = 10, RETRY_TICKS = 40;
    static final double RETARGET_SHARE = 0.05;
    private static final double EPS = 1e-6;
    /** A top speed for a segment that has none paid for (m or radians a tick). */
    private static final double MIN_SPEED = 1e-3;

    /** What a robot knows of the world round it. */
    public interface Ground {
        /** May it go on from this rail to the next one that way: OK, or what is in the way? */
        Result next(BlockPos from, Direction way, Direction facing);

        /** May it make a quarter turn here? */
        Result turn(BlockPos at, Direction facing, boolean clockwise);

        /** May its mast go from this far out (blocks) to that far, one block on or back? INVALID: it has none, or not so long. */
        Result mast(BlockPos at, Direction facing, int from, int to);

        /** Have these blocks, and no others, kept for it; false (nothing changes): another robot has one. */
        boolean claim(Collection<BlockPos> cells);

        /** Its rail's voltage as a share of nominal; 0: no feeder runs. */
        double supply(BlockPos rail);

        /** Up to this much energy from its rail, J; what it got. */
        double take(BlockPos rail, double joules);

        /** What its rail would keep giving, a tick, if it asked for this much every tick, J. */
        double grant(BlockPos rail, double joules);

        /** The blocks it takes up with its mast this far out. */
        Footprint footprint(int mast);

        /** What its mast moves against going out (or in), N; under 0: it goes by its own weight. */
        double mastForce(boolean out);

        double massKg();
    }

    /** One thing after another: a straight run (way, that many rails), a turn (way null: quarters, clockwise over 0), or the mast (blocks out, in under 0). */
    public record Step(@Nullable Direction way, int n, boolean mast) {
        static final Codec<Step> CODEC = RecordCodecBuilder.create(i -> i.group(
            Direction.CODEC.optionalFieldOf("way").forGetter(s -> Optional.ofNullable(s.way)),
            Codec.INT.fieldOf("n").forGetter(Step::n),
            Codec.BOOL.optionalFieldOf("mast", false).forGetter(Step::mast)
        ).apply(i, (w, n, m) -> new Step(w.orElse(null), n, m)));

        public Step(@Nullable Direction way, int n) {
            this(way, n, false);
        }

        public static Step mast(int blocks) {
            return new Step(null, blocks, true);
        }

        RobotMotion.Kind kind() {
            return mast ? RobotMotion.Kind.MAST : way == null ? RobotMotion.Kind.TURN : RobotMotion.Kind.RUN;
        }

        public static Step of(RailGraph.Leg l) {
            return new Step(l.dir(), l.length());
        }
    }

    private RobotMotion motion;
    /** The motion under way ends this many rails (quarters) on, and it is sure of this many. */
    private int goal, sure;
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    /** How the command under way will have ended once it stands (OK until something comes up). */
    private Result ending = Result.OK;
    /** There is a command nobody has heard the end of. */
    private boolean open;
    private @Nullable Result ended;
    private boolean stalled;
    private int resumeTicks, stalledTicks, sinceChange, sinceShort = RETRY_TICKS;
    private double speed;

    public static final Codec<RobotDriver> CODEC = RecordCodecBuilder.create(i -> i.group(
        RobotMotion.CODEC.fieldOf("motion").forGetter(d -> d.motion),
        Codec.INT.optionalFieldOf("goal", 0).forGetter(d -> d.goal),
        Codec.INT.optionalFieldOf("sure", 0).forGetter(d -> d.sure),
        Step.CODEC.listOf().optionalFieldOf("steps", List.of()).forGetter(d -> List.copyOf(d.steps)),
        Codec.INT.xmap(Result::byId, r -> r.id).optionalFieldOf("ending", Result.OK).forGetter(d -> d.ending),
        Codec.BOOL.optionalFieldOf("open", false).forGetter(d -> d.open)
    ).apply(i, (m, goal, sure, steps, ending, open) -> {
        RobotDriver d = new RobotDriver(m);
        d.goal = goal;
        d.sure = sure;
        d.steps.addAll(steps);
        d.ending = ending;
        d.open = open;
        if (open && d.idle()) d.ended = ending;   // (saved before it was told)
        return d;
    }));

    private RobotDriver(RobotMotion m) {
        motion = m;
    }

    public static RobotDriver at(BlockPos rail, Direction facing) {
        return new RobotDriver(RobotMotion.rest(0, rail, facing, 0));
    }

    public RobotMotion motion() {
        return motion;
    }

    /** At rest on a rail, with nothing left to do. */
    public boolean idle() {
        return motion.kind() == RobotMotion.Kind.REST && steps.isEmpty();
    }

    /** Held where it is for want of power. */
    public boolean stalled() {
        return stalled;
    }

    /** Its speed over the last tick, m/s (radians/s in a turn). */
    public double speed() {
        return speed;
    }

    private double unit() {
        return motion.kind() == RobotMotion.Kind.TURN ? Math.PI / 2 : 1;
    }

    private double at(long t) {
        return motion.segment().position(t - motion.segment().startTick());
    }

    /** The rail it is on (a run: the nearest). */
    public BlockPos rail(long t) {
        return motion.kind() == RobotMotion.Kind.RUN ? motion.from().relative(motion.way(), (int) Math.round(at(t))) : motion.from();
    }

    /** The blocks it is in, and those it is sure of ahead. */
    public Set<BlockPos> cells(long t, IntFunction<Footprint> f) {
        return cells(t, f, sure);
    }

    private Set<BlockPos> cells(long t, IntFunction<Footprint> byMast, int sure) {
        Footprint f = byMast.apply(motion.mast());
        Set<BlockPos> out = new LinkedHashSet<>();
        Direction facing = motion.facing();
        int from = motion.kind() == RobotMotion.Kind.REST ? 0 : (int) Math.floor(at(t) / unit() + EPS);
        switch (motion.kind()) {
            case REST -> out.addAll(f.at(motion.from(), facing));
            case RUN -> {
                for (int i = from; i <= Math.max(from, sure); i++) out.addAll(f.at(motion.from().relative(motion.way(), i), facing));
            }
            case TURN -> {
                boolean cw = motion.quarters() > 0;
                if (from >= sure) out.addAll(f.at(motion.from(), turned(facing, cw, from)));
                for (int i = from; i < sure; i++) out.addAll(f.turning(motion.from(), turned(facing, cw, i), cw));
            }
            case MAST -> {
                int sign = Integer.signum(motion.quarters());
                for (int i = from; i <= Math.max(from, sure); i++) out.addAll(byMast.apply(motion.mast() + sign * i).at(motion.from(), facing));
            }
        }
        return out;
    }

    private static Direction turned(Direction d, boolean clockwise, int quarters) {
        for (int i = 0; i < quarters; i++) d = clockwise ? d.getClockWise() : d.getCounterClockWise();
        return d;
    }

    /** Begin these steps. OK, or why it won't: BUSY, no power, or the very first one can't be done. */
    public Result begin(List<Step> todo, Ground g) {
        if (!idle()) return Result.BUSY;
        if (todo.isEmpty()) {
            open = true;
            end(Result.OK);
            return Result.OK;
        }
        if (g.supply(motion.from()) < Drive.STALL_SHARE) return Result.LOW_POWER;
        Step s = todo.getFirst();
        Result r = check(s, 0, motion, g);
        if (r != Result.OK) return r;
        steps.addAll(todo);
        ending = Result.OK;
        ended = null;
        open = true;
        stalled = false;
        stalledTicks = 0;
        return Result.OK;
    }

    /** The step's i-th rail, quarter or block on from where m started. */
    private static Result check(Step s, int i, RobotMotion m, Ground g) {
        BlockPos from = m.from();
        Direction facing = m.facing();
        if (s.mast) {
            int sign = Integer.signum(s.n), at = m.mast() + sign * i;
            return g.mast(from, facing, at, at + sign);
        }
        return s.way != null ? g.next(from.relative(s.way, i), s.way, facing) : g.turn(from, turned(facing, s.n > 0, i), s.n > 0);
    }

    /** Stop on the next rail (quarter) it can; what was under way ends STOPPED. */
    public void stop(long t) {
        steps.clear();
        if (motion.kind() == RobotMotion.Kind.REST) {
            if (ended == null) end(Result.STOPPED);
            return;
        }
        double v = motion.segment().velocity(t - motion.segment().startTick());
        goal = Math.min(goal, Math.max(0, (int) Math.ceil((at(t) + v * v / (2 * motion.segment().accel())) / unit() - EPS)));
        if (ending == Result.OK) ending = Result.STOPPED;
    }

    private void end(Result r) {
        if (!open) return;
        ended = ending = r;
    }

    /** How the last command came out, if ended() hasn't told it yet. */
    public @Nullable Result untold() {
        return ended;
    }

    /** How the last command came out, once: null: nothing new. */
    public @Nullable Result ended() {
        Result r = ended;
        if (r != null) {
            ended = null;
            open = false;
        }
        return r;
    }

    /** The tick from t to t + 1. True: it moves otherwise than it did (clients are told). */
    public boolean tick(long t, Ground g) {
        RobotMotion was = motion;
        BlockPos rail = rail(t);
        double share = g.supply(rail);
        g.take(rail, RUN.idleWatts() / 20);
        speed = 0;
        if (share < Drive.STALL_SHARE) {
            stalled = true;
            resumeTicks = 0;
        } else if (stalled) {
            resumeTicks = share >= Drive.RESUME_SHARE ? resumeTicks + 1 : 0;
            if (resumeTicks >= Drive.RESUME_TICKS) stalled = false;
        }

        if (motion.kind() == RobotMotion.Kind.REST) {
            if (steps.isEmpty()) {
                stalledTicks = 0;
                g.claim(cells(t, g::footprint));   // (its place, if another had it when this one was loaded)
                return false;
            }
            Step s = steps.poll();
            goal = Math.abs(s.n);
            sure = 0;
            motion = new RobotMotion(motion.from(), motion.facing(), s.kind(), s.way == null ? motion.facing() : s.way, s.way == null ? s.n : 0, Segment.rest(t, 0), motion.mast());
        }
        boolean turn = motion.kind() == RobotMotion.Kind.TURN, mast = motion.kind() == RobotMotion.Kind.MAST;
        Drive drive = turn ? TURN : mast ? MAST : RUN;
        double unit = unit(), accel = drive.accel() / 400, vmax = drive.vmaxAt(share) / 20;
        double force = turn ? Drive.turnTorque(g.massKg()) : mast ? g.mastForce(motion.quarters() > 0) : Drive.travelForce(g.massKg(), motion.way());

        stalledTicks = stalled ? stalledTicks + 1 : 0;
        if (stalledTicks == GIVE_UP_TICKS) {   // (it goes on to the next rail once there is power; the command is over)
            stop(t);
            ending = Result.LOW_POWER;
            end(ending);
        }

        // where to, and how fast
        Segment seg = motion.segment(), next = seg;
        double p = at(t), v = seg.velocity(t - seg.startTick());
        sinceChange++;
        sinceShort++;
        if (stalled) {
            if (v != 0 || seg.to() != p) next = Segment.rest(t, p);   // (its brakes hold it)
        } else {
            boolean slower = vmax < (1 - RETARGET_SHARE) * seg.vmax(), faster = vmax > (1 + RETARGET_SHARE) * seg.vmax();
            if (seg.to() != goal * unit || sinceChange >= RETARGET_TICKS && (slower || faster && sinceShort >= RETRY_TICKS)) next = seg.retarget(t, goal * unit, vmax, accel);
            // what it can't stop short of any more must be clear, and its own
            double dt = t + 1 - next.startTick(), v1 = next.velocity(dt);
            int need = Math.min(goal, (int) Math.ceil((next.position(dt) + v1 * v1 / (2 * accel)) / unit - EPS));
            Step s = new Step(turn || mast ? null : motion.way(), turn || mast ? motion.quarters() : goal, mast);
            while (sure < need) {
                Result r = check(s, sure, motion, g);
                if (r == Result.OK && !g.claim(cells(t, g::footprint, sure + 1))) r = Result.BLOCKED;
                if (r != Result.OK) {
                    goal = sure;
                    steps.clear();
                    if (ending == Result.OK) ending = r;
                    next = seg.retarget(t, goal * unit, Math.max(vmax, v), accel);
                    break;
                }
                sure++;
            }
        }

        // no further than it pays for
        double dx = next.position(t + 1 - next.startTick()) - p, joules = drive.joules(dx, force);
        if (joules > 0) {
            double got = g.take(rail, joules);
            Segment paid = drive.afterPaying(next, t, force, got, 0);
            if (paid != next) {
                // (on at the speed the rail can keep up, not this tick's: a feeder just switched on has little in store)
                double keeps = Math.min(next.vmax(), g.grant(rail, drive.joules(next.vmax(), force)) * drive.efficiency() / force);
                paid = new Segment(paid.startTick(), paid.from(), paid.v0(), paid.to(), Math.max(keeps, Math.max(paid.v0(), MIN_SPEED)), accel);
                sinceShort = 0;
            }
            next = paid;
        }
        if (next != seg) {
            motion = motion.with(next);
            sinceChange = 0;
        }
        double p1 = at(t + 1);
        speed = (p1 - p) * 20;
        if (goal * unit - p1 < EPS && motion.segment().arrived(t + 1 - motion.segment().startTick())) {
            RobotMotion m = motion.with(Segment.rest(t + 1, goal * unit));
            motion = RobotMotion.rest(t + 1, m.end(), m.endFacing(), m.endMast());
            goal = sure = 0;
            if (steps.isEmpty()) end(ending);
        }
        g.claim(cells(t + 1, g::footprint));
        return !motion.equals(was);
    }
}
