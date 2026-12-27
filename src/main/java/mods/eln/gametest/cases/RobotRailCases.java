package mods.eln.gametest.cases;

import com.mojang.serialization.JsonOps;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.robotics.Robotics;
import mods.eln.robotics.rail.RailGraph;
import mods.eln.robotics.rail.RailGraphData;
import mods.eln.robotics.rail.RobotRailBlock;
import mods.eln.server.PlayerKeys;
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

    public static void addTo(List<TestCase> cases) {
        cases.add(new Placing());
        cases.add(new Wrench());
        cases.add(new GraphAndBlocks());
        cases.add(new Claims());
        cases.add(new ForcedChunk());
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
            PlayerKeys.set(p, PlayerKeys.WRENCH, true);
            try {
                click(c, m, new Vec3(m.getX() + 0.05, y, m.getZ() + 0.5));
                c.check("its west arm off", text(l.getBlockState(m)).equals("down: east") && g.network(a).size() == 1, text(l.getBlockState(m)));
                click(c, m, new Vec3(m.getX() + 0.05, y, m.getZ() + 0.45));
                click(c, m, new Vec3(m.getX() + 0.55, y, m.getZ() + 0.1));
                c.check("back on, and one north", text(l.getBlockState(m)).equals("down: north west east") && g.network(a).size() == 3, text(l.getBlockState(m)));
                click(c, m, new Vec3(m.getX() + 0.5, y, m.getZ() + 0.55));
                c.check("its middle: the arm up", text(l.getBlockState(m)).equals("down: up north west east"), text(l.getBlockState(m)));
            } finally {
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
}
