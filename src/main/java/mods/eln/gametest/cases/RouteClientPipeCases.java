package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.KitPreview;
import mods.eln.node.voxel.KitSupply;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.PipePlacer;
import mods.eln.node.voxel.RoutePlacer;
import mods.eln.node.voxel.RouteSync;
import mods.eln.node.voxel.VoxelNode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Pipe routes a client sends with its clicks (RouteSync, PipePlacer's gate), as RouteClientClickCases has them for cables:
 * a route the server's rule allows is taken as it is and charged its own length, one that breaks it is refused with why,
 * and a click with none that is for it is routed by the server.
 */
public final class RouteClientPipeCases {
    private RouteClientPipeCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new ClickCase());
    }

    /** A pipe end over the middle of floor block p, in world voxels, as a click there ends (PipePlacer.surfacePoint). */
    static long[] over(BlockPos p) {
        return new long[]{p.getX() * 16L + 8, (p.getY() + 1) * 16L + 4, p.getZ() * 16L + 8};
    }

    static long[] plus(long[] p, long x, long z) {
        return new long[]{p[0] + x, p[1], p[2] + z};
    }

    static Vec3 top(BlockPos p) {
        return Vec3.atLowerCornerOf(p).add(0.5, 1, 0.5);
    }

    /** The middle of the top of an iron pipe lying along the floor over block p. */
    static Vec3 onPipe(BlockPos p) {
        return top(p).add(0, 5 / 16.0, 0);
    }

    static final class ClickCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();   // {what, got, expected; "..." at its end: how it begins}

        public String id() {
            return "route_client_click_pipe";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public int floorDepth() {
            return 10;
        }

        void row(String what, Object got, String want) {
            rows.add(new String[]{what, String.valueOf(got), want});
        }

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.SURVIVAL, () -> {
                try {
                    clicks(c);
                } catch (java.io.IOException e) {
                    row("the wire", e, "no exception");
                } finally {
                    RoutePlacer.forget(c.player().getUUID());
                    KitPreview.forget(c.player().getUUID());
                }
            });
        }

        /** The click on p with kit: whether the client's route was looked at (else why not), the waypoints or "laid", what
         *  was said on refusing, the voxels charged. */
        static String click(TestContext c, KitSupply kit, BlockPos p, Vec3 hit) {
            var who = c.player();
            int before = kit.length();
            KitPreview.clearNoteForTests(who.getUUID());
            c.kitClick(who, kit, p, Direction.UP, hit, false);
            String drop = RouteSync.lastDropForTests(who.getUUID()), note = KitPreview.lastNoteForTests(who.getUUID());
            return (drop == null ? "client" : "server (" + drop.replaceAll("\\d+", "n") + ")") + ", "
                + (RoutePlacer.active(who.getUUID()) ? RoutePlacer.waypoints(who.getUUID()) + " waypoints" : "laid") + ", " + (before - kit.length())
                + (note == null ? "" : ": " + note);
        }

        static String click(TestContext c, KitSupply kit, BlockPos p) {
            return click(c, kit, p, top(p));
        }

        /** A new route from there. */
        static void start(TestContext c, KitSupply kit, BlockPos p, Vec3 hit) {
            RoutePlacer.forget(c.player().getUUID());
            c.kitClick(c.player(), kit, p, Direction.UP, hit, false);
        }

        static void clear(TestContext c) {
            for (int x = 0; x < 10; x++) for (int y = 1; y < 5; y++) for (int z = 0; z < 10; z++) c.level().setBlockAndUpdate(c.at(x, y, z), Blocks.AIR.defaultBlockState());
        }

        void clicks(TestContext c) throws java.io.IOException {
            var p = c.player();
            RoutePlacer.forget(p.getUUID());
            KitPreview.forget(p.getUUID());
            var kit = KitSupply.of(PipeKitItem.kitVoxels(0, 1024));

            // lane 1: a detour, to a waypoint and there again: laid as sent
            BlockPos fa = c.at(1, 0, 1), fb = c.at(6, 0, 1);
            long[] a = over(fa), b = over(fb);
            List<long[]> detour = List.of(a, plus(a, 0, 32), plus(b, 0, 32), b);
            start(c, kit, fa, top(fa));
            RouteSync.sendClickForTests(p, detour, 0);
            row("the client's route to a waypoint", click(c, kit, fb), "client, 1 waypoints, 0");
            RouteSync.sendClickForTests(p, detour, 0);
            row("again there: laid, charged the detour (the server's route: 80)", click(c, kit, fb), "client, laid, 144");
            row("... where it went", String.valueOf(c.level().getBlockState(c.at(3, 1, 3)).isAir()) + " " + c.level().getBlockState(c.at(3, 1, 1)).isAir(), "false true");

            // lane 5, a stone in it: routes the server doesn't take, and what it does instead
            c.level().setBlockAndUpdate(c.at(4, 1, 5), Blocks.STONE.defaultBlockState());
            BlockPos ga = c.at(1, 0, 5), gb = c.at(6, 0, 5);
            long[] g = over(ga), h = over(gb);
            List<long[]> through = List.of(g, h);
            String way = "the route doesn't fit there now (something is in the way). ...";
            start(c, kit, ga, top(ga));
            RouteSync.sendClickForTests(p, through, 0);
            row("a waypoint through the stone", click(c, kit, gb), "client, 0 waypoints, 0: Can't add the waypoint: " + way);
            RouteSync.sendClickForTests(p, through, 1);
            row("... for another plan: the server's route", click(c, kit, gb), "server (dropped on arrival: plan n, now n), 1 waypoints, 0");
            RouteSync.sendClickForTests(p, through, 0);
            row("there again, through the stone", click(c, kit, gb), "client, 1 waypoints, 0: Can't lay: " + way);
            byte[] stale = RouteSync.clickBytesForTests(p, through);
            c.kitClick(p, kit, gb, Direction.UP, top(gb), true);   // (undo, and the waypoint again: a new revision)
            click(c, kit, gb);
            RouteSync.receiveForTests(p, stale);
            row("for the waypoints before an undo", click(c, kit, gb), "server (revision n, now n), laid, ...");
            clear(c);
            c.level().setBlockAndUpdate(c.at(4, 1, 5), Blocks.STONE.defaultBlockState());
            start(c, kit, ga, top(ga));
            RouteSync.sendClickForTests(p, List.of(g, plus(h, -8, 0)), 0);
            row("a route to another end", click(c, kit, gb), "server (another end), 1 waypoints, 0");
            start(c, kit, ga, top(ga));
            RouteSync.sendBytesForTests(p, new byte[]{1, 2, 3});
            row("bytes that are no route", click(c, kit, gb), "server (unreadable), 1 waypoints, 0");
            start(c, kit, ga, top(ga));
            RouteSync.sendBytesForTests(p, new byte[70_000]);
            row("more bytes than any route has", click(c, kit, gb), "server (dropped on arrival: n bytes), 1 waypoints, 0");

            // too long, too many points, out of the loaded world, out of the world
            List<long[]> shuttle = new ArrayList<>(List.of(g));
            while (shuttle.size() < 300) shuttle.add(shuttle.size() % 2 == 1 ? plus(g, -8, 0) : g);
            for (int i = 0; i < 200; i++) shuttle.add(i % 2 == 0 ? h : g);
            shuttle.add(h);
            start(c, kit, ga, top(ga));
            RouteSync.sendClickForTests(p, shuttle, 0);
            row("longer than any route", click(c, kit, gb), "client, 0 waypoints, 0: Can't add the waypoint: the route is too long. ...");
            List<long[]> dust = new ArrayList<>(List.of(g));
            while (dust.size() < 4200) dust.add(dust.size() % 2 == 1 ? plus(g, 4, 0) : g);
            dust.add(h);
            RouteSync.sendClickForTests(p, dust, 0);
            row("of more points than any route", click(c, kit, gb), "server (unreadable), 1 waypoints, 0");
            start(c, kit, ga, top(ga));
            long up = 16 * 400;
            RouteSync.sendClickForTests(p, List.of(g, plus(g, 0, up), plus(h, 0, up), h), 0);
            row("through blocks not loaded", click(c, kit, gb), "client, 0 waypoints, 0: Can't add the waypoint: part of the route isn't loaded. ...");

            // another size in hand than at the preview: that route is over, the click starts one of the new size
            RouteSync.sendClickForTests(p, through, 0);
            var alloy = KitSupply.of(PipeKitItem.kitVoxels(1, 1024));
            row("clicked with a pipe of another alloy", click(c, alloy, gb), "server (no plan), 0 waypoints, 0");
            RoutePlacer.forget(p.getUUID());

            // a kit short of the route sent
            var few = KitSupply.of(PipeKitItem.kitVoxels(0, 100));
            BlockPos ka = c.at(1, 0, 7), kb = c.at(6, 0, 7);
            long[] k = over(ka), l = over(kb);
            start(c, few, ka, top(ka));
            click(c, few, kb);
            RouteSync.sendClickForTests(p, List.of(k, plus(k, 0, 16), plus(l, 0, 16), l), 0);
            row("a kit too short for the detour (112): nothing laid or taken", click(c, few, kb) + " " + c.level().getBlockState(c.at(3, 1, 8)).isAir(), "client, 1 waypoints, 0 true");
            RoutePlacer.forget(p.getUUID());

            // an old pipe along lane 8: from it to a waypoint, onto it, along inside it, and burst since
            clear(c);
            BlockPos o1 = c.at(1, 0, 8), o2 = c.at(8, 0, 8), on = c.at(3, 0, 8), far = c.at(6, 0, 8), w = c.at(3, 0, 5);
            row("the old pipe", PipePlacer.lay(c.level(), 0, List.of(over(o1), over(o2)), null), "null");
            long[] j = over(on), v = over(w);
            start(c, kit, on.above(), onPipe(on));
            RouteSync.sendClickForTests(p, List.of(j, plus(j, 0, -16), plus(v, 32, 32), plus(v, 32, 0), v), 0);
            row("from the old pipe to a waypoint", click(c, kit, w), "client, 1 waypoints, 0");
            RouteSync.sendClickForTests(p, List.of(j, plus(j, 0, -16), plus(v, 32, 32), plus(v, 32, 0), v), 0);
            row("... laid there, charged the detour (the server's route: 48)", click(c, kit, w), "client, laid, 112");
            start(c, kit, o2.above(), onPipe(o2).add(-0.25, 0, 0));
            RouteSync.sendClickForTests(p, List.of(plus(over(o2), -4, 0), over(o2)), 0);
            row("along inside the old pipe", click(c, kit, o2.above(), onPipe(o2).add(-0.01, 0, 0)), "client, 0 waypoints, 0: That path is already laid. ...");
            BlockPos s = c.at(8, 0, 5);
            start(c, kit, s, top(s));
            RouteSync.sendClickForTests(p, List.of(over(s), plus(over(far), 32, -16), plus(over(far), 0, -16), over(far)), 0);
            row("onto the old pipe, not straight", click(c, kit, far.above(), onPipe(far)), "client, laid, 80");
            BlockPos q = c.at(2, 0, 5), b2 = c.at(2, 0, 8);
            start(c, kit, q, top(q));
            VoxelNode n = c.voxelByEntity(b2.above());
            JunctionCases.BurstPipe.burst(n, (PipePart) n.parts.get(0));
            RouteSync.sendClickForTests(p, List.of(over(q), over(b2)), 0);
            row("onto it, burst since", click(c, kit, b2.above(), onPipe(b2)), "client, 0 waypoints, 0: Can't join there: the pipe is burst; break it and lay a new one. ...");
        }

        public void measure(TestContext c) {
            for (String[] r : rows)
                c.check(id() + ": " + r[0], r[2].endsWith("...") ? r[1].startsWith(r[2].substring(0, r[2].length() - 3)) : r[1].equals(r[2]), r[1] + " / " + r[2]);
        }
    }
}
