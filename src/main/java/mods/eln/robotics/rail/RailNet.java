package mods.eln.robotics.rail;

import mods.eln.api.MachineState;
import mods.eln.bus.BusNet;
import mods.eln.bus.BusPort;
import mods.eln.robotics.bogie.RobotBogie;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * What a level's rail networks carry: power from their Rail Feeders, and one field bus. Not saved: feeders join as their
 * nodes do, robots as they load.
 * <p>
 * Power is an account, not a circuit (Baughn: the grids behind two feeders stay apart): a robot asks for joules, and the
 * running feeders share the ask by what each can give, each a 400 V machine on its own line. When the asks of a tick came to
 * more than the feeders can give, everybody's next grant is cut alike, so the robot that ticks first doesn't have it all.
 * <p>
 * The bus: a hub port per network, to which every member's port is linked. It holds through unloaded chunks, as the
 * graph does.
 */
public final class RailNet {
    /** What is on a network: a feeder, a robot. */
    public interface Member {
        /** The rail it is on now; null: none. */
        @Nullable BlockPos rail();

        /** Its bus port. */
        BusPort port();
    }

    private static final Map<ServerLevel, RailNet> LEVELS = new WeakHashMap<>();

    /** One network: its hub, its feeders, and what was asked of them this tick and the last (J). */
    private static final class Net {
        final BusPort hub = BusPort.ofCable();
        final List<RailFeederElement> feeders = new ArrayList<>();
        double asked, askedLast;

        /** What the feeders can give a tick, J. */
        double most() {
            double j = 0;
            for (RailFeederElement f : feeders) j += RailNet.most(f);
            return j;
        }
    }

    private final ServerLevel level;
    private final Set<Member> members = new LinkedHashSet<>();
    private Map<RailGraph.Network, Net> nets = new IdentityHashMap<>();

    private RailNet(ServerLevel level) {
        this.level = level;
    }

    public static RailNet of(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, RailNet::new);
    }

    static boolean runs(RailFeederElement f) {
        return f.machine.state() == MachineState.RUNNING;
    }

    /** What a feeder can give a tick, J: its rating, less on a sagging line (MachineCore's cap, by the voltage squared); 0 off. */
    private static double most(RailFeederElement f) {
        double u = Math.min(1, f.machine.voltageRatio());
        return runs(f) ? f.machine.ratedJoulesPerTick() * u * u : 0;
    }

    public void join(Member m) {
        members.add(m);
    }

    /** It is off the network: broken, stopped, unloaded. Its port keeps no link of the network's. */
    public void leave(Member m) {
        if (!members.remove(m)) return;
        for (Net n : nets.values()) {
            if (m instanceof RailFeederElement f) n.feeders.remove(f);
            if (n.hub.linked().contains(m.port())) relink(n);
        }
    }

    /** A hub without its links; the members still there are linked again in the tick. */
    private static void relink(Net n) {
        BusNet.detach(List.of(n.hub));
    }

    private @Nullable Net net(@Nullable BlockPos rail) {
        RailGraph.Network g = rail == null ? null : RailGraphData.get(level).graph.network(rail);
        return g == null ? null : nets.get(g);
    }

    /**
     * The start of a tick, before the simulator: each member on the network its rail is on now. A network that changed
     * gets a hub of its own; a port that lost its links (a cable laid at a feeder detaches it) is linked again.
     */
    private void tick() {
        RailGraph graph = RailGraphData.get(level).graph;
        nets.entrySet().removeIf(e -> {
            if (!e.getKey().stale()) return false;
            relink(e.getValue());
            return true;
        });
        for (Net n : nets.values()) {
            n.askedLast = n.asked;
            n.asked = 0;
            n.feeders.clear();
        }
        Set<Net> used = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (Member m : members) {
            BlockPos rail = m.rail();
            RailGraph.Network g = rail == null ? null : graph.network(rail);
            Net n = g == null ? null : nets.computeIfAbsent(g, k -> new Net());
            for (Net o : nets.values()) if (o != n && o.hub.linked().contains(m.port())) relink(o);   // (it was on another)
            if (n == null) continue;
            used.add(n);
            if (m instanceof RailFeederElement f) n.feeders.add(f);
        }
        for (Member m : members) {
            BlockPos rail = m.rail();
            Net n = net(rail);
            if (n != null) BusNet.link(n.hub, m.port());
        }
        nets.values().removeIf(n -> {
            if (used.contains(n)) return false;
            relink(n);
            return true;
        });
    }

    /** Up to this many joules for a robot on this rail; what it got. */
    public double take(BlockPos rail, double joules) {
        Net n = net(rail);
        if (n == null || !(joules > 0)) return 0;
        double most = n.most();
        if (most <= 0) return 0;
        n.asked += joules;
        double ask = joules * (n.askedLast > most ? most / n.askedLast : 1), got = 0;
        for (RailFeederElement f : n.feeders) {
            double j = most(f);
            if (j > 0) got += f.machine.takeJoules(Math.min(1, ask / most) * j);
        }
        return got;
    }

    /** What a robot on this rail would keep getting, a tick, of asking for this much every tick, J (take, but for the buffers). */
    public double grant(BlockPos rail, double joules) {
        Net n = net(rail);
        if (n == null || !(joules > 0)) return 0;
        double most = n.most();
        return Math.min(most, joules * (n.askedLast > most ? most / n.askedLast : 1));
    }

    /** The most this rail's feeders can give a tick, J. */
    public double most(BlockPos rail) {
        Net n = net(rail);
        return n == null ? 0 : n.most();
    }

    /** The running feeders' line voltage as a share of nominal, by their ratings; 0: none runs. */
    public double supply(BlockPos rail) {
        Net n = net(rail);
        if (n == null) return 0;
        double w = 0, v = 0;
        for (RailFeederElement f : n.feeders)
            if (runs(f)) {
                w += f.machine.spec().ratedWatts();
                v += f.machine.spec().ratedWatts() * f.machine.voltageRatio();
            }
        return w > 0 ? v / w : 0;
    }

    /** The robot at rest on this rail, or null. */
    public @Nullable RobotBogie robotAt(BlockPos rail) {
        for (Member m : members) if (m instanceof RobotBogie r && r.restsOn(rail)) return r;
        return null;
    }

    /** How many feeders, and how many run, on this rail's network. */
    public int[] feeders(BlockPos rail) {
        Net n = net(rail);
        return n == null ? new int[2] : new int[]{n.feeders.size(), (int) n.feeders.stream().filter(RailNet::runs).count()};
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, ServerTickEvent.Pre.class, e -> {
            for (RailNet n : List.copyOf(LEVELS.values())) n.tick();
        });
    }

    /** World stop: forget everything (the GameTest server and lab clones load several worlds in one JVM). */
    public static void clear() {
        LEVELS.clear();
    }
}
