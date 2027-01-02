package mods.eln.robotics.motion;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * What a robot is doing: standing on a rail, running one straight leg, turning by quarters, or moving its mast. A pure function of time,
 * so the server and each client work out the same motion from the same few numbers.
 *
 * @param from   the rail it started on
 * @param facing the way it faced when it started (level)
 * @param kind   what it does
 * @param way    a run's direction
 * @param quarters a turn's quarters: clockwise over 0, the other way under; a mast's blocks: out over 0, in under
 * @param segment how far it has gone (a run: metres from the middle of `from`; a turn: radians; a mast: blocks; always from 0 up)
 * @param mast   how far its mast was out when it started, blocks
 */
public record RobotMotion(BlockPos from, Direction facing, Kind kind, Direction way, int quarters, Segment segment, int mast) {
    public enum Kind {
        REST, RUN, TURN, MAST;

        /** REST for a number it doesn't know (a save or a packet of a later version). */
        public static Kind byId(int i) {
            return i < 0 || i >= values().length ? REST : values()[i];
        }
    }

    private static final Codec<Segment> SEGMENT = RecordCodecBuilder.create(i -> i.group(
        Codec.LONG.fieldOf("t").forGetter(Segment::startTick),
        Codec.DOUBLE.fieldOf("from").forGetter(Segment::from),
        Codec.DOUBLE.fieldOf("v").forGetter(Segment::v0),
        Codec.DOUBLE.fieldOf("to").forGetter(Segment::to),
        Codec.DOUBLE.fieldOf("vmax").forGetter(Segment::vmax),
        Codec.DOUBLE.fieldOf("accel").forGetter(Segment::accel)
    ).apply(i, Segment::new));

    public static final Codec<RobotMotion> CODEC = RecordCodecBuilder.create(i -> i.group(
        BlockPos.CODEC.fieldOf("from").forGetter(RobotMotion::from),
        Direction.CODEC.fieldOf("facing").forGetter(RobotMotion::facing),
        Codec.INT.xmap(Kind::byId, Kind::ordinal).fieldOf("kind").forGetter(RobotMotion::kind),
        Direction.CODEC.fieldOf("way").forGetter(RobotMotion::way),
        Codec.INT.fieldOf("quarters").forGetter(RobotMotion::quarters),
        SEGMENT.fieldOf("segment").forGetter(RobotMotion::segment),
        Codec.INT.optionalFieldOf("mast", 0).forGetter(RobotMotion::mast)
    ).apply(i, RobotMotion::new));

    public RobotMotion {
        if (facing.getAxis().isVertical()) throw new IllegalArgumentException("a robot faces a level way, not " + facing);
        from = from.immutable();
    }

    public static RobotMotion rest(long t, BlockPos at, Direction facing) {
        return rest(t, at, facing, 0);
    }

    public static RobotMotion rest(long t, BlockPos at, Direction facing, int mast) {
        return new RobotMotion(at, facing, Kind.REST, facing, 0, Segment.rest(t, 0), mast);
    }

    /** From standing, a run of this many rails; vmax and accel per tick. */
    public static RobotMotion run(long t, BlockPos from, Direction facing, Direction way, int rails, double vmax, double accel) {
        return new RobotMotion(from, facing, Kind.RUN, way, 0, new Segment(t, 0, 0, rails, vmax, accel), 0);
    }

    /** From standing, a turn; vmax and accel in radians per tick. */
    public static RobotMotion turn(long t, BlockPos at, Direction facing, int quarters, double vmax, double accel) {
        return new RobotMotion(at, facing, Kind.TURN, facing, quarters, new Segment(t, 0, 0, Math.abs(quarters) * Math.PI / 2, vmax, accel), 0);
    }

    public RobotMotion with(Segment s) {
        return new RobotMotion(from, facing, kind, way, quarters, s, mast);
    }

    public boolean arrived(double t) {
        return kind == Kind.REST || segment.arrived(t - segment.startTick());
    }

    /** Where it is at t, ticks, whole or not. */
    public Pose pose(double t) {
        double s = kind == Kind.REST ? 0 : segment.position(t - segment.startTick());
        double run = kind == Kind.RUN ? s : 0, turn = kind == Kind.TURN ? Math.signum(quarters) * s : 0;
        return new Pose(from.getX() + 0.5 + run * way.getStepX(), from.getY() + 0.5 + run * way.getStepY(), from.getZ() + 0.5 + run * way.getStepZ(),
            Pose.turnOf(facing) + turn);
    }

    /** How far its mast is out, blocks. */
    public double mast(double t) {
        return kind == Kind.MAST ? mast + Math.signum(quarters) * segment.position(t - segment.startTick()) : mast;
    }

    /** ... once the motion is over. */
    public int endMast() {
        return kind == Kind.MAST ? mast + (int) Math.round(Math.signum(quarters) * segment.to()) : mast;
    }

    /** The rail it stands on once the motion is over. */
    public BlockPos end() {
        return kind == Kind.RUN ? from.relative(way, (int) Math.round(segment.to())) : from;
    }

    /** The way it faces once the motion is over. */
    public Direction endFacing() {
        Direction d = facing;
        if (kind == Kind.TURN) for (int i = Math.floorMod((int) Math.round(Math.signum(quarters) * segment.to() / (Math.PI / 2)), 4); i > 0; i--) d = d.getClockWise();
        return d;
    }
}
