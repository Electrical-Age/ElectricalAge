package mods.eln.robotics.bogie;

import mods.eln.bus.BusPort;
import mods.eln.bus.Packet;
import mods.eln.bus.PacketType;
import mods.eln.robotics.bogie.Protocol.Command;
import mods.eln.robotics.bogie.Protocol.Frame;
import mods.eln.robotics.bogie.Protocol.Op;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.motion.Drive;
import mods.eln.robotics.rail.RailGraph;
import mods.eln.robotics.rail.RailGraphData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * What a robot does when told: the one way in for the bus, the pendant and tests (accept), and the bus side of it
 * (Protocol): its registers, its answers, and a request sent again answered again. It heeds packets to its own address only
 * (programs broadcast data to each other), and a request only from a sender with an address to answer to.
 */
public final class RobotCommands {
    /** Who asked for the move under way; null entry: loaded again since, so nothing to add the answer to. */
    private record Request(int source, int seq, Op op, Retries.@Nullable Entry entry) {
    }

    private final RobotBogie robot;
    public final BusPort port = new BusPort();
    private final Retries retries = new Retries();
    private @Nullable Request running;
    private int lastSeq;
    /** The robot's tick of its last search for a way. */
    private long searched = -1;
    private Result lastResult = Result.OK, fault = Result.OK;

    RobotCommands(RobotBogie robot) {
        this.robot = robot;
        port.listen(true);
    }

    /** Why it stands still: how the last move went wrong, or what is wrong right now; OK: nothing. */
    public Result fault() {
        if (robot.driver().stalled() || robot.job() != null && robot.job().starved()) return Result.LOW_POWER;
        Result r = robot.untold() == null ? fault : faultOf(robot.untold());
        if (r != Result.OK) return r;
        return robot.onRail() ? Result.OK : Result.NO_RAIL;
    }

    /** An end's fault: being told to stop is none. */
    private static Result faultOf(Result end) {
        return end == Result.STOPPED ? Result.OK : end;
    }

    public Protocol.State state() {
        if (!robot.driver().idle() && !robot.driver().stalled())
            return switch (robot.driver().motion().kind()) {
                case TURN -> Protocol.State.TURNING;
                case MAST -> Protocol.State.MAST;
                default -> Protocol.State.MOVING;
            };
        if (robot.job() != null && !robot.job().starved()) return Protocol.State.WORKING;
        return fault() == Result.OK ? Protocol.State.IDLE : Protocol.State.FAULT;
    }

    /** Do this, asked for by nobody in particular: OK: it has begun, or is done. */
    public Result accept(Command c) {
        return accept(c, robot.owner(), null);
    }

    /** Do this for a player at its controls: what a tool does then is that player's act, not the owner's (Baughn 2026-12-28). */
    public Result accept(Command c, Player by) {
        return c instanceof Command.Use && !by.mayBuild() ? Result.CLAIM_DENIED : accept(c, by.getUUID(), null);
    }

    /** Who: in whose name a tool works; null: nobody's, and it doesn't. */
    private Result accept(Command c, @Nullable UUID who, @Nullable Request from) {
        if (c instanceof Command.Describe || c instanceof Command.Inventory) return Result.OK;
        if (c instanceof Command.Stop) {
            robot.stopJob();
            robot.driver().stop(robot.clock());
            return Result.OK;
        }
        // (these before a way is looked for: that takes milliseconds on a network of thousands of rails)
        if (robot.busy()) return Result.BUSY;
        if (!robot.onRail()) return Result.NO_RAIL;
        if (robot.supply(robot.rail()) < Drive.STALL_SHARE) return Result.LOW_POWER;
        if (c instanceof Command.Goto) {   // (one search a tick, whoever asks)
            if (searched == robot.clock()) return Result.BUSY;
            searched = robot.clock();
        }
        if (c instanceof Command.Use) {
            settle();
            Result r = who == null ? Result.CLAIM_DENIED : robot.saw(who);
            if (r == Result.OK) {
                running = from;
                fault = Result.OK;
            }
            return r;
        }
        List<RobotDriver.Step> todo = switch (c) {
            case Command.Use u -> null;
            case Command.Inventory v -> null;
            case Command.Describe d -> null;
            case Command.Stop s -> null;
            case Command.Move m -> List.of(new RobotDriver.Step(m.way(), m.rails()));
            case Command.MoveRel m -> List.of(new RobotDriver.Step(m.way().of(robot.facing()), m.rails()));
            case Command.Turn t -> List.of(new RobotDriver.Step(null, t.quarters()));
            case Command.Mast m -> {
                if (robot.modules.mast() == null) yield null;
                int by = m.out() - robot.driver().motion().mast();
                yield by == 0 ? List.of() : List.of(RobotDriver.Step.mast(by));
            }
            case Command.Goto g -> {
                RailGraph graph = RailGraphData.get(robot.server()).graph;
                RailGraph.Network n = graph.network(robot.rail());
                if (n == null) yield null;
                var goals = graph.stations(n, g.station());
                if (goals.isEmpty()) yield null;
                var legs = graph.route(robot.rail(), goals);
                yield legs == null ? null : legs.stream().map(RobotDriver.Step::of).toList();
            }
        };
        if (todo == null) return Result.INVALID;   // (no such station on this network, or no mast)
        settle();   // (stopped and sent off again in one tick: the first one's end is told too)
        Result r = robot.driver().begin(todo, robot);
        if (r == Result.OK) {
            running = from;
            fault = Result.OK;
        }
        return r;
    }

    /** If the move under way is over, say how it came out. */
    void settle() {
        Result r = robot.ended();
        if (r == null) return;
        fault = faultOf(r);
        lastResult = r;
        Request q = running;
        running = null;
        lastSeq = q == null ? 0 : q.seq;
        if (q == null) return;
        Frame f = Protocol.done(q.op, q.seq, r);
        send(q.source, f);
        if (q.entry != null) {
            q.entry.answered(f);
            q.entry.over(robot.clock());
        }
    }

    // ---- the bus

    /** Every packet that came since the last tick. */
    void serve() {
        for (Packet p; (p = port.poll()) != null; ) {
            if (port.address() == 0 || p.target() != port.address() || !Packet.deviceAddress(p.source())) continue;
            if (p.type() == PacketType.READ) port.send(new Packet(p.source(), port.address(), PacketType.REPLY, p.index(), register(p.index())));
            else if (p.type() == PacketType.DATA && Op.byId(p.index()) instanceof Op op && p.dataLength() > 0) {
                byte[] d = p.data();
                request(p.source(), d[0] & 0xFF, op, Arrays.copyOfRange(d, 1, d.length));
            }
        }
    }

    /** Forget what came while it stood still in time. */
    void flush() {
        while (port.poll() != null) ;
    }

    private void request(int source, int seq, Op op, byte[] args) {
        if (seq == 0) return;
        List<Frame> again = retries.seen(robot.clock(), source, seq, op.id, args);
        if (again != null) {
            again.forEach(f -> send(source, f));
            return;
        }
        Retries.Entry e = retries.begin(source, seq, op.id, args);
        Command c = Protocol.read(op, args);
        Result r = c == null ? Result.INVALID : accept(c, robot.owner(), new Request(source, seq, op, e));
        String told = c instanceof Command.Describe ? describe() : c instanceof Command.Inventory ? inventory() : null;
        List<Frame> out = told != null ? Protocol.contents(op, seq, told.getBytes(StandardCharsets.US_ASCII)) : List.of(Protocol.ack(op, seq, r));
        for (Frame f : out) {
            send(source, f);
            e.answered(f);
        }
        if (r != Result.OK || told != null || c instanceof Command.Stop) e.over(robot.clock());
    }

    private void send(int to, Frame f) {
        port.send(Packet.data(to, port.address(), f.index(), f.data()));
    }

    float register(int i) {
        var at = robot.rail();
        return switch (i) {
            case Protocol.REG_STATE -> state().id;
            case Protocol.REG_X -> at.getX();
            case Protocol.REG_Y -> at.getY();
            case Protocol.REG_Z -> at.getZ();
            case Protocol.REG_FACING -> Protocol.facing(robot.facing());
            case Protocol.REG_MAST -> robot.driver().motion().mast();
            case Protocol.REG_SUPPLY -> (float) robot.supply(at);
            case Protocol.REG_FAULT -> fault().id;
            case Protocol.REG_LAST_SEQ -> lastSeq;
            case Protocol.REG_LAST_RESULT -> lastResult.id;
            case Protocol.REG_SEQ -> running == null ? 0 : running.seq;
            default -> 0;
        };
    }

    /** Itself as a Janet struct (printable ASCII). */
    String describe() {
        var at = robot.rail();
        StringBuilder b = new StringBuilder(String.format(Locale.ROOT, "{:pos [%d %d %d] :facing :%s :state :%s :fault %s :supply %.2f :mast %s :modules [%s] :stations [",
            at.getX(), at.getY(), at.getZ(), robot.facing().getSerializedName(), name(state()), fault() == Result.OK ? "nil" : ":" + name(fault()), robot.supply(at),
            robot.modules.mast() == null ? "nil" : robot.driver().motion().mast(), robot.modules.all().stream().map(m -> ":" + m.type.getSerializedName()).collect(java.util.stream.Collectors.joining(" "))));
        RailGraph graph = RailGraphData.get(robot.server()).graph;
        RailGraph.Network n = graph.network(at);
        if (n != null) {
            boolean first = true;
            for (String s : graph.stationNames(n)) {
                if (b.length() > MAX_DESCRIBE) break;
                b.append(first ? "\"" : " \"").append(s.replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
                first = false;
            }
        }
        return b.append("]}").toString();
    }

    /** What its crates hold as a Janet struct: slots, how many are free, and how many of each item. */
    String inventory() {
        int slots = 0, free = 0;
        Map<String, Integer> items = new TreeMap<>();
        for (var c : robot.crates()) for (ItemStack s : c) {
            slots++;
            if (s.isEmpty()) free++;
            else items.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), Integer::sum);
        }
        StringBuilder b = new StringBuilder("{:slots " + slots + " :free " + free + " :items {");
        for (var e : items.entrySet()) {
            if (b.length() > MAX_DESCRIBE) break;
            b.append('"').append(e.getKey()).append("\" ").append(e.getValue()).append(' ');
        }
        return b.append("}}").toString();
    }

    /** So many characters and no more stations (items) are added: a tick's bus takes 64 packets of them all. */
    private static final int MAX_DESCRIBE = 1200;

    private static String name(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    // ---- saved

    void save(ValueOutput out) {
        out.putInt("address", port.address());
        out.putInt("last_seq", lastSeq);
        out.putInt("last_result", lastResult.id);
        out.putInt("fault", fault.id);
        if (running != null) {
            out.putInt("from", running.source);
            out.putInt("seq", running.seq);
            out.putInt("op", running.op.id);
        }
    }

    void load(ValueInput in) {
        port.setAddress(in.getIntOr("address", 0));
        lastSeq = in.getIntOr("last_seq", 0);
        lastResult = Result.byId(in.getIntOr("last_result", 0));
        fault = Result.byId(in.getIntOr("fault", 0));
        Op op = Op.byId(in.getIntOr("op", 0));
        running = op == null ? null : new Request(in.getIntOr("from", 0), in.getIntOr("seq", 0), op, null);
    }
}
