package mods.eln.robotics.bogie;

import mods.eln.robotics.module.ModuleType;
import mods.eln.robotics.module.RobotModules;
import mods.eln.robotics.rail.RailGraph;
import net.minecraft.core.Direction;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What a robot and a computer say to each other over the bus, in data packets (Packet.data) of at most 64 bytes:
 * <ul>
 * <li>a request to the robot: index = the command (Op), data = [seq][arguments]; seq 1..255 is the sender's, and a request
 * sent again with the same seq is answered again, not done again (Retries);
 * <li>the robot at once: index = command | ACK, data = [seq][Result]: OK it has begun (or is done), else it won't;
 * <li>the robot when a move is over: index = command | DONE, data = [seq][Result];
 * <li>an answer with contents: index = command | ACK, data = [seq][OK][part][parts][bytes], as many as it takes.
 * </ul>
 * Plain READs of its registers (Reg) need none of this. Numbers here are saved in players' programs: never reuse one.
 */
public final class Protocol {
    private Protocol() {
    }

    public static final int ACK = 0x80, DONE = 0xC0;
    /** Contents' bytes in one part. */
    public static final int PART = mods.eln.bus.Packet.MAX_DATA - 4;

    /** The commands. PROBE and TRANSFER come later. */
    public enum Op {
        DESCRIBE(1), MOVE_REL(2), MOVE_AXIS(3), TURN(4), GOTO_STATION(5), MAST(6), PROBE(7), USE_TOOL(8), TRANSFER(9), INVENTORY(10), STOP(11);

        public final int id;

        Op(int id) {
            this.id = id;
        }

        public static @Nullable Op byId(int id) {
            for (Op o : values()) if (o.id == id) return o;
            return null;
        }
    }

    /** How a command came out, and a robot's fault. */
    public enum Result {
        OK(0), BLOCKED(1), NO_RAIL(2), LOW_POWER(3), OVERHEAT(4), CLAIM_DENIED(5), UNLOADED_EDGE(6), STASIS(7), INVALID(8), BUSY(9), STOPPED(10), FULL(11), NOTHING_THERE(12);

        public final int id;

        Result(int id) {
            this.id = id;
        }

        public static Result byId(int id) {
            for (Result r : values()) if (r.id == id) return r;
            return INVALID;
        }
    }

    public enum State {
        IDLE(0), MOVING(1), TURNING(2), MAST(3), WORKING(4), FAULT(5);

        public final int id;

        State(int id) {
            this.id = id;
        }
    }

    /** Its registers, for READ. The seq of the last move over and how it came out, and the seq of the one under way (0: none, or not from the bus). */
    public static final int REG_STATE = 0, REG_X = 1, REG_Y = 2, REG_Z = 3, REG_FACING = 4, REG_MAST = 5, REG_SUPPLY = 6, REG_FAULT = 7,
        REG_LAST_SEQ = 8, REG_LAST_RESULT = 9, REG_SEQ = 10;

    /** A direction as its register gives it: north 0, east 1, south 2, west 3. */
    public static int facing(Direction d) {
        return switch (d) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    /** A way as the robot sees it: ahead, back, left, right, up, down (MOVE_REL's first argument). */
    public enum Way {
        FORWARD(Direction.NORTH), BACK(Direction.SOUTH), LEFT(Direction.WEST), RIGHT(Direction.EAST), UP(Direction.UP), DOWN(Direction.DOWN);

        /** As a direction of the robot's own (RobotModules.toWorld). */
        private final Direction own;

        Way(Direction own) {
            this.own = own;
        }

        public Direction of(Direction facing) {
            return mods.eln.robotics.module.RobotModules.toWorld(own, facing);
        }
    }

    /** What a robot is asked to do, read and checked. */
    public sealed interface Command {
        record Describe() implements Command {
        }

        record Move(Direction way, int rails) implements Command {
        }

        record MoveRel(Way way, int rails) implements Command {
        }

        /** Quarters clockwise: 1 right, -1 left, 2 around. */
        record Turn(int quarters) implements Command {
        }

        record Goto(String station) implements Command {
        }

        /** The mast to this many blocks out. */
        record Mast(int out) implements Command {
        }

        /** Use this tool: one that has something in front of it. */
        record Use(ModuleType tool) implements Command {
        }

        /** What its crates hold. */
        record Inventory() implements Command {
        }

        record Stop() implements Command {
        }
    }

    /** USE_TOOL's argument. */
    static final byte TOOL_SAW = 1;
    /** The longest move in one command. */
    public static final int MAX_RAILS = 0xFFFF;

    /** The command in these arguments (after the seq), or null: it makes no sense (Result.INVALID). */
    public static @Nullable Command read(Op op, byte[] args) {
        return switch (op) {
            case DESCRIBE -> args.length == 0 ? new Command.Describe() : null;
            case STOP -> args.length == 0 ? new Command.Stop() : null;
            case MOVE_REL, MOVE_AXIS -> {
                if (args.length != 3 || args[0] < 0 || args[0] > 5) yield null;
                int n = (args[1] & 0xFF) << 8 | args[2] & 0xFF;
                if (n == 0) yield null;
                yield op == Op.MOVE_REL ? new Command.MoveRel(Way.values()[args[0]], n) : new Command.Move(Direction.from3DDataValue(args[0]), n);
            }
            case TURN -> args.length != 1 ? null : switch (args[0]) {
                case 0 -> new Command.Turn(-1);
                case 1 -> new Command.Turn(1);
                case 2 -> new Command.Turn(2);
                default -> null;
            };
            case GOTO_STATION -> {
                String s = new String(args, StandardCharsets.US_ASCII);
                yield RailGraph.validStation(s) ? new Command.Goto(s) : null;
            }
            case MAST -> args.length == 1 && args[0] >= 0 && args[0] <= RobotModules.MAST_REACH ? new Command.Mast(args[0]) : null;
            case USE_TOOL -> args.length == 1 && args[0] == TOOL_SAW ? new Command.Use(ModuleType.SAW) : null;
            case INVENTORY -> args.length == 0 ? new Command.Inventory() : null;
            case PROBE, TRANSFER -> null;
        };
    }

    public static Op op(Command c) {
        return switch (c) {
            case Command.Describe d -> Op.DESCRIBE;
            case Command.Move m -> Op.MOVE_AXIS;
            case Command.MoveRel m -> Op.MOVE_REL;
            case Command.Turn t -> Op.TURN;
            case Command.Goto g -> Op.GOTO_STATION;
            case Command.Mast m -> Op.MAST;
            case Command.Use u -> Op.USE_TOOL;
            case Command.Inventory v -> Op.INVENTORY;
            case Command.Stop s -> Op.STOP;
        };
    }

    /** A command's arguments: what read() takes. */
    public static byte[] args(Command c) {
        return switch (c) {
            case Command.Describe d -> new byte[0];
            case Command.Stop s -> new byte[0];
            case Command.Move m -> new byte[]{(byte) m.way().get3DDataValue(), (byte) (m.rails() >> 8), (byte) m.rails()};
            case Command.MoveRel m -> new byte[]{(byte) m.way().ordinal(), (byte) (m.rails() >> 8), (byte) m.rails()};
            case Command.Turn t -> new byte[]{(byte) (t.quarters() == -1 ? 0 : t.quarters())};
            case Command.Mast m -> new byte[]{(byte) m.out()};
            case Command.Use u -> new byte[]{TOOL_SAW};
            case Command.Inventory v -> new byte[0];
            case Command.Goto g -> g.station().getBytes(StandardCharsets.US_ASCII);
        };
    }

    /** One answer, before it is addressed: a data packet's index and bytes. */
    public record Frame(int index, byte[] data) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Frame f && f.index == index && Arrays.equals(f.data, data);
        }

        @Override
        public int hashCode() {
            return 31 * index + Arrays.hashCode(data);
        }
    }

    public static Frame ack(Op op, int seq, Result r) {
        return new Frame(ACK | op.id, new byte[]{(byte) seq, (byte) r.id});
    }

    public static Frame done(Op op, int seq, Result r) {
        return new Frame(DONE | op.id, new byte[]{(byte) seq, (byte) r.id});
    }

    /** An answer's contents, in parts (one, empty, if there are none). */
    public static List<Frame> contents(Op op, int seq, byte[] bytes) {
        int parts = Math.max(1, (bytes.length + PART - 1) / PART);
        if (parts > 255) throw new IllegalArgumentException(bytes.length + " bytes are too many for one answer");
        List<Frame> out = new ArrayList<>();
        for (int i = 0; i < parts; i++) {
            int n = Math.min(PART, bytes.length - i * PART);
            out.add(new Frame(ACK | op.id, ByteBuffer.allocate(4 + n).put((byte) seq).put((byte) 0).put((byte) i).put((byte) parts)
                .put(bytes, i * PART, n).array()));
        }
        return out;
    }
}
