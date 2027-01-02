package mods.eln.gametest.cases;

import com.mojang.serialization.JsonOps;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.robotics.Robotics;
import mods.eln.bus.BusNet;
import mods.eln.bus.BusPort;
import mods.eln.bus.Packet;
import mods.eln.bus.PacketType;
import mods.eln.robotics.rail.RailFeederElement;
import mods.eln.robotics.rail.RailGraph;
import mods.eln.robotics.rail.RailGraphData;
import mods.eln.robotics.rail.RailNet;
import mods.eln.robotics.rail.RobotRailBlock;
import mods.eln.server.PlayerKeys;
import mods.eln.sim.IProcess;
import mods.eln.sim.mna.component.VoltageSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/** Robot rails (robotics v2, board #117): placing, the wrench, the saved graph against the blocks, claims on places. */
public final class RobotRailCases {
    private RobotRailCases() {
    }

    /** Set blocks as an editor may: no neighbour told, no hook run. */
    static final int SILENT = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;

    /** A rail feeder on the rail's side, its front against it. */
    static RailFeederElement feeder(TestContext c, BlockPos rail, Direction side) {
        var f = (RailFeederElement) c.placeTransparent(Feeders.FEEDER, rail.relative(side));
        f.front = mods.eln.misc.Direction.fromEnumFacing(side.getOpposite());
        f.reconnect();
        return f;
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Placing());
        cases.add(new Wrench());
        cases.add(new GraphAndBlocks());
        cases.add(new Claims());
        cases.add(new ForcedChunk());
        cases.add(new Feeders());
        cases.add(new FeedersUnderAndOver());
    }

    static RobotRailBlock rail() {
        return Robotics.ROBOT_RAIL.get();
    }

    static int arms(Direction... ds) {
        int m = 0;
        for (Direction d : ds) m |= RailGraph.bit(d);
        return m;
    }

    /** A rail as "down: north south". */
    static String text(BlockState s) {
        if (!(s.getBlock() instanceof RobotRailBlock)) return s.getBlock().toString();
        StringBuilder b = new StringBuilder(s.getValue(RobotRailBlock.MOUNT).getSerializedName()).append(':');
        for (Direction d : Direction.values()) if (RobotRailBlock.arm(s, d)) b.append(' ').append(d.getSerializedName());
        return b.toString();
    }

    /** A straight row of rails on the floor. */
    static void row(TestContext c, BlockPos from, Direction way, int n) {
        for (int i = 0; i < n; i++) c.level().setBlock(from.relative(way, i), rail().state(Direction.DOWN, arms(way, way.getOpposite())), Block.UPDATE_ALL);
    }

    abstract static class Room implements TestCase {
        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public int floorDepth() {
            return 7;
        }

        public int ticks() {
            return 5;
        }
    }

    /** Placed by hand: a run goes on straight, a click on a rail's side adds a branch, up a wall it holds on to it. */
    static final class Placing extends Room {
        public String id() {
            return "robot_rail_placing";
        }

        void put(TestContext c, BlockPos on, Direction face, float yaw, float pitch) {
            var p = c.player();
            Vec3 hit = Vec3.atCenterOf(on).relative(face, 0.5);
            c.holding(new ItemStack(Robotics.ROBOT_RAIL_ITEM.get()), q -> c.withPlayerAt(p, hit.add(0, 0.5, 0), yaw, pitch, () -> c.useOn(p, on, face, hit)));
        }

        public void build(TestContext c) {
            var l = c.level();
            BlockPos a = c.at(2, 1, 3);
            put(c, a.below(), Direction.UP, -90, 40);   // looking east, a little down
            c.check("alone: along the look", text(l.getBlockState(a)).equals("down: west east"), text(l.getBlockState(a)));
            put(c, a, Direction.EAST, -90, 40);
            put(c, a.east(), Direction.EAST, 0, 40);   // (the look doesn't matter against a rail)
            c.check("a run goes on straight", text(l.getBlockState(a.east(2))).equals("down: west east"), text(l.getBlockState(a.east(2))));
            put(c, a.east(2), Direction.SOUTH, 0, 40);
            c.check("a click on its side: a branch", text(l.getBlockState(a.east(2))).equals("down: south west east"), text(l.getBlockState(a.east(2))));
            c.check("... with the new rail joined", text(l.getBlockState(a.east(2).south())).equals("down: north south"), text(l.getBlockState(a.east(2).south())));
            // up a wall at the row's west end
            BlockPos w = a.west();
            for (int y = 0; y < 4; y++) l.setBlockAndUpdate(w.west().above(y), Blocks.STONE.defaultBlockState());
            put(c, a, Direction.WEST, 90, 40);
            put(c, w.west().above(), Direction.EAST, 90, 0);
            c.check("a click on the wall over the row's end: joined", text(l.getBlockState(w.above())).equals("west: down up") && text(l.getBlockState(w)).equals("down: up west east"),
                text(l.getBlockState(w.above())) + ", " + text(l.getBlockState(w)));
            l.setBlockAndUpdate(w.above(), Blocks.AIR.defaultBlockState());
            l.setBlockAndUpdate(w, rail().state(Direction.DOWN, arms(Direction.WEST, Direction.EAST)));
            put(c, a.east().below().north(), Direction.UP, 0, 40);
            c.check("beside a row, across it: the row is left alone", text(l.getBlockState(a.east())).equals("down: west east"), text(l.getBlockState(a.east())));
            l.setBlockAndUpdate(a.east().north(), Blocks.AIR.defaultBlockState());
            put(c, w, Direction.UP, 90, 40);
            c.check("up from the floor: on the wall ahead", text(l.getBlockState(w.above())).equals("west: down up"), text(l.getBlockState(w.above())));
            put(c, w.above(), Direction.UP, 0, 40);
            c.check("... and on up it", text(l.getBlockState(w.above(2))).equals("west: down up"), text(l.getBlockState(w.above(2))));
            put(c, w.above(2), Direction.EAST, 90, 0);
            c.check("into the open: a truss", text(l.getBlockState(w.above(2).east())).equals("none: west east"), text(l.getBlockState(w.above(2).east())));
            var g = RailGraphData.get(l).graph;
            var net = g.network(a);
            c.check("one network of all eight", net != null && net.size() == 8, net == null ? "none" : net.size() + "");
            l.setBlockAndUpdate(w.west().above(), Blocks.AIR.defaultBlockState());
            c.check("its wall gone: a truss, still joined", text(l.getBlockState(w.above())).equals("none: down up") && g.network(a).size() == 8, text(l.getBlockState(w.above())));
        }

        public void measure(TestContext c) {
        }
    }

    static final class Wrench extends Room {
        public String id() {
            return "robot_rail_wrench";
        }

        public void build(TestContext c) {
            var l = c.level();
            BlockPos a = c.at(3, 1, 3);
            row(c, a, Direction.EAST, 3);
            BlockPos m = a.east();
            var p = c.player();
            double y = m.getY() + 2.6 / 16;
            var g = RailGraphData.get(l).graph;
            c.check("joined", g.network(a).size() == 3, "");
            var ctx = net.minecraft.world.phys.shapes.CollisionContext.of(p);
            double wide = l.getBlockState(m).getShape(l, m, ctx).bounds().getZsize();
            PlayerKeys.set(p, PlayerKeys.WRENCH, true);
            try {
                c.check("to the wrench it is as wide as its block", wide < 0.6 && l.getBlockState(m).getShape(l, m, ctx).bounds().getZsize() == 1, wide + "");
                click(c, m, new Vec3(m.getX() + 0.05, y, m.getZ() + 0.5));
                c.check("its west arm off", text(l.getBlockState(m)).equals("down: east") && g.network(a).size() == 1, text(l.getBlockState(m)));
                click(c, m, new Vec3(m.getX() + 0.05, y, m.getZ() + 0.45));
                click(c, m, new Vec3(m.getX() + 0.55, y, m.getZ() + 0.1));
                c.check("back on, and one north", text(l.getBlockState(m)).equals("down: north west east") && g.network(a).size() == 3, text(l.getBlockState(m)));
                click(c, m, new Vec3(m.getX() + 0.5, y, m.getZ() + 0.55));
                c.check("its middle: the arm up", text(l.getBlockState(m)).equals("down: up north west east"), text(l.getBlockState(m)));
                p.getAbilities().mayBuild = false;
                click(c, m, new Vec3(m.getX() + 0.05, y, m.getZ() + 0.5));
                c.check("not by one who may not build", text(l.getBlockState(m)).equals("down: up north west east"), text(l.getBlockState(m)));
            } finally {
                p.getAbilities().mayBuild = true;
                PlayerKeys.set(p, PlayerKeys.WRENCH, false);
            }
            click(c, m, new Vec3(m.getX() + 0.05, y, m.getZ() + 0.5));
            c.check("no wrench: nothing", text(l.getBlockState(m)).equals("down: up north west east"), text(l.getBlockState(m)));
        }

        static void click(TestContext c, BlockPos on, Vec3 hit) {
            c.rightClick(c.player(), on, Direction.UP, hit);
        }

        public void measure(TestContext c) {
        }
    }

    /** The graph saves and loads; a chunk whose blocks changed behind its back puts it right as it loads. */
    static final class GraphAndBlocks extends Room {
        public String id() {
            return "robot_rail_graph_follows_blocks";
        }

        public void build(TestContext c) {
            var l = c.level();
            var data = RailGraphData.get(l);
            BlockPos a = c.at(1, 1, 2);
            row(c, a, Direction.EAST, 6);
            c.check("a station", data.setStation(a.east(5), "dock"), "");
            var json = RailGraphData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
            var back = RailGraphData.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
            c.check("saved and loaded", back.graph.network(a).size() == 6 && "dock".equals(back.graph.get(a.east(5)).station())
                && back.graph.get(a).equals(data.graph.get(a)), "");
            // an editor's changes: one gone, one new, one with another mount
            l.setBlock(a.east(2), Blocks.AIR.defaultBlockState(), SILENT);
            l.setBlock(a.east(6), rail().state(Direction.DOWN, arms(Direction.WEST)), SILENT);
            l.setBlock(a.east(3), rail().state(null, arms(Direction.EAST)), SILENT);
            c.check("the graph can't know yet", data.graph.network(a).size() == 6, "");
            c.check("looked at: put right", data.look(l, a.east(2)) == null && data.graph.network(a).size() == 2, data.graph.network(a).size() + "");
            for (int x = 0; x < 8; x++)
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.ChunkEvent.Load(l.getChunkAt(a.east(x)), false));
        }

        public void measure(TestContext c) {
            var g = RailGraphData.get(c.level()).graph;
            BlockPos a = c.at(1, 1, 2);
            var n = g.network(a.east(4));
            c.check("its chunk loaded: the graph is the blocks'", n != null && n.size() == 4 && g.get(a.east(3)).mount() == null && g.get(a.east(6)) != null, n == null ? "none" : n.size() + "");
            c.check("an unchanged rail keeps its station", "dock".equals(g.get(a.east(5)).station()), "");
        }
    }

    /** A robot's places keep another's out; one that is gone with its chunk's data loses them when someone asks. */
    static final class Claims extends Room {
        public String id() {
            return "robot_claims_places";
        }

        public void build(TestContext c) {
        }

        public void measure(TestContext c) {
            var l = c.level();
            var data = RailGraphData.get(l);
            BlockPos a = c.at(2, 1, 2), far = a.offset(40000, 0, 0);
            UUID gone = UUID.randomUUID(), away = UUID.randomUUID(), me = UUID.randomUUID();
            c.check("claimed", data.claim(l, gone, List.of(a, a.above())) && data.claim(l, away, List.of(far)), "");
            c.check("one in an unloaded chunk keeps its place", !data.claim(l, me, List.of(a.west(), far)) && data.claimOf(me).isEmpty(), "");
            var json = RailGraphData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
            c.check("... saved", RailGraphData.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().claimOf(away).equals(java.util.Set.of(far)), "");
            c.check("one that isn't there though its chunk is: its place is free", data.claim(l, me, List.of(a, a.west())) && data.claimOf(gone).isEmpty(), "");
            c.check("moved on: what it left is free", data.claim(l, me, List.of(a.west())) && data.blocker(l, away, List.of(a)) == null, "");
            data.release(me);
            data.release(away);
        }
    }

    /**
     * A chunk held by a force ticket alone, no player near, ticks its entities, and the server says so
     * (isPositionEntityTicking): what keeps a robot running under a chunk loader (Baughn: "assuming chunkloaders function
     * as normal"). Two chunks on from it nothing ticks.
     */
    static final class ForcedChunk extends Room {
        BlockPos in, out;
        net.minecraft.world.entity.Entity e;

        public String id() {
            return "robot_forced_chunk_ticks_entities";
        }

        public int ticks() {
            return 120;
        }

        public void build(TestContext c) {
            var l = c.level();
            BlockPos o = c.at(0, 0, 0).offset(0, 0, -5000);
            in = new BlockPos((o.getX() & ~15) + 8, 200, (o.getZ() & ~15) + 8);
            out = in.east(32);
            l.setChunkForced(in.getX() >> 4, in.getZ() >> 4, true);
            // (a chunk ticks once those round it are there; the test server's ticks don't wait for them to be made)
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) l.getChunk((in.getX() >> 4) + x, (in.getZ() >> 4) + z);
            c.after(60, () -> {
                e = new net.minecraft.world.entity.item.ItemEntity(l, in.getX(), in.getY(), in.getZ(), new ItemStack(net.minecraft.world.item.Items.STICK), 0, 0, 0);
                e.setNoGravity(true);
                l.addFreshEntity(e);
            });
        }

        public void measure(TestContext c) {
            var l = c.level();
            c.check("the forced chunk ticks entities", l.isPositionEntityTicking(in) && e.tickCount > 30, "ticked " + e.tickCount + ", says " + l.isPositionEntityTicking(in));
            c.check("two chunks on: not", !l.isPositionEntityTicking(out), "loaded " + l.isLoaded(out));
            e.discard();
            l.setChunkForced(in.getX() >> 4, in.getZ() >> 4, false);
        }
    }

    /** A robot's stand-in on a rail: its port, and what it gets of what it asks each tick. */
    static final class Rider implements RailNet.Member {
        final BlockPos rail;
        final BusPort port = new BusPort();
        double ask, got;

        Rider(BlockPos rail, int address) {
            this.rail = rail;
            port.setAddress(address);
            port.listen(true);
        }

        @Override
        public BlockPos rail() {
            return rail;
        }

        @Override
        public BusPort port() {
            return port;
        }
    }

    /** Placed under a floor's rail and over a ceiling's a feeder faces it, needs no floor, and takes a cable up or down a wall at its back. */
    static final class FeedersUnderAndOver extends Room {
        RailFeederElement under, over;
        VoltageSource su, so;
        BlockPos low, high;

        public String id() {
            return "rail_feeders_under_and_over";
        }

        public int ticks() {
            return 30;
        }

        private void cable(TestContext c, BlockPos p) {
            c.level().setBlock(p.west(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            CableCases.voxel(c, p, mods.eln.node.voxel.CablePart.arms(3, CableCases.WEST, CableCases.DOWN, CableCases.UP));
        }

        public void build(TestContext c) {
            low = c.at(2, 3, 3);
            high = c.at(6, 3, 3);
            c.level().setBlock(low, rail().state(Direction.DOWN, arms(Direction.EAST)), Block.UPDATE_ALL);
            c.level().setBlock(high, rail().state(Direction.UP, arms(Direction.EAST)), Block.UPDATE_ALL);
            under = (RailFeederElement) c.placeTransparent(Feeders.FEEDER, low.below());
            over = (RailFeederElement) c.placeTransparent(Feeders.FEEDER, high.above());
            c.check("each faces its rail", under.rail().equals(low) && over.rail().equals(high), under.front + ", " + over.front);
            cable(c, low.below(2));
            cable(c, high.above(2));
            su = TestContext.hold(under.machine.powerLoad(), 400);
            so = TestContext.hold(over.machine.powerLoad(), 400);
        }

        private double volts(TestContext c, BlockPos p) {
            double u = 0;
            for (double[] s : c.voxelAt(p).cableStates()) u = Math.max(u, s[0]);
            return u;
        }

        public void measure(TestContext c) {
            var l = c.level();
            c.check("both stay without a floor", c.nodeAt(low.below()) != null && c.nodeAt(high.above()) != null, "");
            c.checkValue("the cable below is on its power port [V]", volts(c, low.below(2)), 400);
            c.checkValue("... and the one above on the other's [V]", volts(c, high.above(2)), 400);
            c.check("both feed", RailNet.of(l).feeders(low)[1] == 1 && RailNet.of(l).feeders(high)[1] == 1, "");
            mods.eln.Eln.simulator.removeElectricalComponent(su);
            mods.eln.Eln.simulator.removeElectricalComponent(so);
        }
    }

    /**
     * Two feeders on one rail, on grids of their own (400 V and 340 V): they share a robot's draw, neither line sees the
     * other; asked for more than they have, two robots get the same; the bus reaches the robots, also after a cable laid at
     * a feeder has made its node connect anew; the rail cut, each end has its own feeder.
     */
    static final class Feeders extends Room {
        static final int BUS = mods.eln.node.voxel.CablePart.BUS;
        static final int FEEDER = Ids.transparent("Rail Feeder");
        RailFeederElement a, b;
        VoltageSource sa, sb;
        Rider r1, r2;
        BlockPos rail;
        BusPort pc = new BusPort();
        IProcess watch;
        double fromA, fromB;

        public String id() {
            return "rail_feeders_share_and_carry_the_bus";
        }

        public int ticks() {
            return 90;
        }

        public void build(TestContext c) {
            var l = c.level();
            rail = c.at(4, 1, 1);
            row(c, rail, Direction.SOUTH, 5);
            a = feeder(c, rail, Direction.NORTH);
            BlockPos beside = rail.south(2).east();
            var turned = (RailFeederElement) c.placeTransparent(FEEDER, beside);
            c.check("placed beside a rail it faces it", turned.rail().equals(beside.west()), turned.front + "");
            var p = c.player();
            mods.eln.server.PlayerKeys.set(p, mods.eln.server.PlayerKeys.WRENCH, true);
            try {
                c.rightClick(p, beside, Direction.UP, Vec3.atCenterOf(beside).add(0, 0.5, 0));
            } finally {
                mods.eln.server.PlayerKeys.set(p, mods.eln.server.PlayerKeys.WRENCH, false);
            }
            c.check("the wrench turns it", !turned.rail().equals(beside.west()), turned.front + "");
            l.setBlockAndUpdate(beside, Blocks.AIR.defaultBlockState());
            b = feeder(c, rail.south(4), Direction.SOUTH);
            sa = TestContext.hold(a.machine.powerLoad(), 400);
            sb = TestContext.hold(b.machine.powerLoad(), 340);
            RailNet net = RailNet.of(l);
            net.join(r1 = new Rider(rail.south(), 60));
            net.join(r2 = new Rider(rail.south(3), 61));
            pc.setAddress(20);
            pc.listen(true);
            r1.ask = 400;
            mods.eln.Eln.simulator.addSlowProcess(watch = dt -> {
                for (Rider r : new Rider[]{r1, r2}) if (r.ask > 0) r.got = net.take(r.rail, r.ask);
            });
            double rated = a.machine.ratedJoulesPerTick();
            c.after(10, () -> {   // (both on, and their voltages settled)
                fromA = a.machine.joulesTaken();
                fromB = b.machine.joulesTaken();
            });
            c.after(20, () -> {
                c.check("one network, both feeders on", java.util.Arrays.equals(net.feeders(rail), new int[]{2, 2}), java.util.Arrays.toString(net.feeders(rail)));
                c.checkValue("it gets what it asks [J]", r1.got, 400);
                c.checkValue("... from each by what its line can give", (b.machine.joulesTaken() - fromB) / (a.machine.joulesTaken() - fromA), 0.7225);
                c.checkValue("the lines stay apart [V]", b.machine.volts(), 340);
                c.checkValue("supply, by rating", net.supply(rail), 0.925);
                r1.ask = r2.ask = 800;   // (together more than the two feeders have)
            });
            c.after(40, () -> {
                c.checkValue("short: alike for both [J]", r1.got, r2.got);
                c.checkValue("... and all there is [J]", r1.got + r2.got, 1.7225 * rated);
                r1.ask = r2.ask = 0;
                // a cable at A's bus flank: its node connects anew, all its port's links dropped on the way
                for (var d : mods.eln.misc.Direction.values())
                    if (a.busPortOn(d) != null) {
                        BlockPos at = a.node.coordonate.pos().relative(d.toEnumFacing());
                        BusModuleCases.across(c, at, BUS);
                        BusNet.link(pc, c.voxelAt(at).busPorts().get(0));
                    }
                a.reconnect();
            });
            c.after(45, () -> {
                pc.send(new Packet(60, 20, PacketType.READ, 3, 0));
                r2.port.send(new Packet(20, 61, PacketType.REPLY, 5, 1.5f));
            });
            c.after(50, () -> {
                Packet k = r1.port.poll(), q = pc.poll();
                c.check("the bus at a feeder reaches a robot", k != null && k.type() == PacketType.READ && k.index() == 3, k + "");
                c.check("... and back", q != null && q.source() == 61 && q.index() == 5, q + "");
                c.check("... each only its own", r2.port.poll() == null, "");
                l.setBlockAndUpdate(rail.south(2), Blocks.AIR.defaultBlockState());
            });
            c.after(55, () -> pc.send(new Packet(0, 20, PacketType.PRESS, 1, 0)));
            c.after(60, () -> {
                c.check("cut: a feeder at each end", net.feeders(rail)[0] == 1 && net.feeders(rail.south(4))[0] == 1, "");
                c.checkValue("... this one's supply", net.supply(rail), 1);
                c.checkValue("... the other's", net.supply(rail.south(4)), 0.85);
                c.check("... and the bus only on this side", r1.port.poll() != null && r2.port.poll() == null, "");
                sa.setU(700);
            });
        }

        public void measure(TestContext c) {
            RailNet net = RailNet.of(c.level());
            c.check("overvoltage: the feeder trips, and feeds nothing", !a.isBurnt() && net.feeders(rail)[1] == 0 && net.supply(rail) == 0 && net.take(rail, 100) == 0,
                a.machine.state() + ", burnt " + a.isBurnt());
            mods.eln.Eln.simulator.removeSlowProcess(watch);
            mods.eln.Eln.simulator.removeElectricalComponent(sa);
            mods.eln.Eln.simulator.removeElectricalComponent(sb);
            net.leave(r1);
            net.leave(r2);
            BusNet.detach(List.of(pc, r1.port, r2.port));
        }
    }
}
