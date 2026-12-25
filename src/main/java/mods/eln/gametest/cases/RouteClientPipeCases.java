package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.ClientRoutePreview;
import mods.eln.node.voxel.KitPreview;
import mods.eln.node.voxel.KitSupply;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.PipePlacer;
import mods.eln.node.voxel.RoutePlacer;
import mods.eln.node.voxel.RoutePreviewDriver;
import mods.eln.node.voxel.RouteSync;
import mods.eln.node.voxel.VoxelNode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Pipe routes a client sends with its clicks (RouteSync, PipePlacer's gate), as RouteClientClickCases has them for cables:
 * a route the server's rule allows is taken as it is and charged its own length, one that breaks it is refused with why,
 * and a click with none that is for it is routed by the server. And the client's preview of pipe routes up to that click;
 * for cables too: a click on a slow line, and who previews.
 */
public final class RouteClientPipeCases {
    private RouteClientPipeCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new ClickCase());
        cases.add(new PreviewCase());
        for (boolean pipe : new boolean[]{false, true}) cases.add(new LateCase(pipe));
        cases.add(new WhoCase());
        cases.add(new SwitchCase());
        cases.add(new OutOfTimeCase());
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
            return click(c, kit, p, Direction.UP, hit);
        }

        static String click(TestContext c, KitSupply kit, BlockPos p, Direction face, Vec3 hit) {
            var who = c.player();
            int before = kit.length();
            KitPreview.clearNoteForTests(who.getUUID());
            c.kitClick(who, kit, p, face, hit, false);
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

            // round and round a spot of the first block, four thousand turns, then on: refused at the first
            List<long[]> round = new ArrayList<>();
            for (int i = 0; i < 4062; i++) round.add(plus(g, (i + 1) / 2 % 2 * 4, -(i / 2 % 2 * 4)));
            round.add(new long[]{round.getLast()[0], g[1], g[2] + 16});
            round.add(plus(h, 0, 16));
            round.add(h);
            RouteSync.sendClickForTests(p, round, 0);
            var mem = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            long before = mem.getCurrentThreadAllocatedBytes();
            row("as long as a route may be, round and round one spot", click(c, kit, gb), "client, 0 waypoints, 0: Can't lay: the route crosses itself at ...");
            // (what it takes, in the memory it goes through; it was 700 MB)
            long mb = mem.getCurrentThreadAllocatedBytes() - before >> 20;
            row("... looked at in proportion to its length", mb < 100 ? "yes" : mb + " MB", "yes");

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
            row("a kit too short for the detour (112): nothing laid or taken", click(c, few, kb) + " " + c.level().getBlockState(c.at(3, 1, 8)).isAir(), "client, 1 waypoints, 0: Need 7 blocks of pipe (this kit has 6.25 blocks) true");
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

    /** p's click with what the client's preview says there sent first, as a client does (its route, or its refusal): the
     *  preview's line, whether the server took the route, and what the click did (ClickCase.click). */
    static String previewed(TestContext c, KitSupply kit, BlockPos on, Direction face, Vec3 hit) throws java.io.IOException {
        return clientSends(c, on, face, hit) + " | " + ClickCase.click(c, kit, on, face, hit);
    }

    /** A client's driver aimed there with the kit in p's hand till its preview is done, and what goes with a click then sent
     *  to the server: the preview's line. */
    static String clientSends(TestContext c, BlockPos on, Direction face, Vec3 hit) throws java.io.IOException {
        var p = c.player();
        var q = new RouteClientGrowthCases.Queue();
        RoutePreviewDriver d = RoutePreviewDriver.forTests(java.util.UUID.randomUUID(), q);
        try {
            RouteSync.PlanState ps = RouteSync.wireForTests(RouteSync.stateForTests(p.getUUID()));
            BlockHitResult bh = new BlockHitResult(hit, face, on, false);
            RouteSync.Aim aim = RouteSync.serverAimForTests(c.level(), p, bh, KitSupply.held(p));
            d.tick(c.level(), p, bh, ps, RouteSync.clickAt(aim, ps, c.level(), bh, null), 100);
            while (q.runOne() && d.treeStates() == 0) ;
            RoutePreviewDriver.Shown s = d.latest();
            RoutePlacer.Click k = RouteSync.clickAt(aim, ps, c.level(), bh, null);
            byte[] b = d.clickBytes(ps, k == null ? null : k.at(), 101);
            if (b != null) RouteSync.receiveForTests(p, java.util.Arrays.copyOfRange(b, 1, b.length));
            return s == null ? "no preview" : s.message();
        } finally {
            d.close();
        }
    }

    /**
     * The client's preview of a pipe route (RoutePreviewDriver, over a snapshot of the test's world as a client takes one):
     * the line and the outline the server's preview has at every aim (floor, an old pipe, a port aimed at, one beside the
     * point, the start, a place with no room, a taken port), and its route taken by the click and charged as it said; a
     * route the world changed under is refused, and worked out again.
     */
    static final class PreviewCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();

        public String id() {
            return "route_client_preview_pipe";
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

        static String text(List<int[]> boxes) {
            return boxes.stream().map(java.util.Arrays::toString).toList().toString();
        }

        /** The aim there: the server's line, "" if the client's and its outline are the same, else both. */
        static String both(TestContext c, KitSupply kit, BlockPos on, Direction face, Vec3 hit) {
            var p = c.player();
            KitPreview.Answer a = ClientRoutePreview.answerForTests(c.level(), p, on, face, hit);
            String line = KitPreview.previewForTests(p, kit, on, face, hit), mine = a == null ? "no preview" : a.message();
            List<int[]> server = KitPreview.previewBoxesForTests(p, kit, on, face, hit);
            boolean same = String.valueOf(line).equals(mine) && text(server).equals(text(a.boxes()));
            return line + (same ? "" : " BUT THE CLIENT: " + mine + " " + server.size() + " / " + (a == null ? 0 : a.boxes().size()) + " boxes");
        }

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.SURVIVAL, () -> {
                var p = c.player();
                RoutePlacer.forget(p.getUUID());
                KitPreview.forget(p.getUUID());
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, PipeKitItem.kitVoxels(0, 1024));
                try {
                    aims(c, KitSupply.of(p.getMainHandItem()));
                } catch (java.io.IOException e) {
                    row("the wire", e, "no exception");
                } finally {
                    RoutePlacer.forget(p.getUUID());
                    KitPreview.forget(p.getUUID());
                    p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                }
            });
        }

        void aims(TestContext c, KitSupply kit) throws java.io.IOException {
            var up = Direction.UP;
            var level = c.level();
            // a tank with one low port taken, a chest, an old pipe
            BlockPos t = c.at(5, 1, 3);
            PipeAimCases.Aim.tank(c);
            level.setBlockAndUpdate(c.at(2, 1, 6), Blocks.CHEST.defaultBlockState());
            BlockPos o1 = c.at(1, 0, 8), o2 = c.at(8, 0, 8);
            PipePlacer.lay(level, 0, List.of(over(o1), over(o2)), null);
            BlockPos a = c.at(1, 0, 1), b = c.at(8, 0, 1);
            row("with no route on, the preview is the server's", ClientRoutePreview.answerForTests(level, c.player(), a, up, top(a)), "null");
            ClickCase.start(c, kit, a, top(a));
            row("the start", both(c, kit, a, up, top(a)), "That's the start. Click elsewhere, or ...");
            row("the floor", both(c, kit, b, up, top(b)), "Pipe: 7 blocks \u2014 waypoint");
            row("behind the tank", both(c, kit, c.at(8, 0, 4), up, top(c.at(8, 0, 4))), "Pipe: ...");
            Vec3 beside = top(c.at(4, 0, 3)).add(0.3, 0, 0);
            row("beside the tank: a waypoint", both(c, kit, c.at(4, 0, 3), up, beside), "Pipe: ... \u2014 waypoint");
            c.kitClick(c.player(), kit, c.at(4, 0, 3), up, beside, false);
            row("there again: its port, by name", both(c, kit, c.at(4, 0, 3), up, beside), "Pipe: ... \u2014 connects: Low side port");
            RoutePlacer.undo(c.player(), level);
            Vec3 port = Vec3.atLowerCornerOf(t).add(0, 0.3, 0.5);
            row("the port itself", both(c, kit, t, Direction.WEST, port), "Pipe: ... \u2014 connects");
            row("the old pipe", both(c, kit, c.at(4, 1, 8), up, onPipe(c.at(4, 0, 8))), "Pipe: ... \u2014 joins");
            row("against the chest", both(c, kit, c.at(2, 0, 6), up, top(c.at(2, 0, 6)).add(-0.47, 0, 0)), "No room for a pipe there");
            for (int i = 0; i < 24; i++) {   // (all over the floor, off the blocks' middles)
                BlockPos f = c.at(1 + i * 7 % 8, 0, 1 + i * 3 % 7);
                row("the floor at " + f.subtract(c.at(0, 0, 0)).toShortString() + " " + i, both(c, kit, f, up, Vec3.atLowerCornerOf(f).add(0.05 + i * 0.037, 1, 0.95 - i * 0.033)), "...");
            }

            // the ends the client has by itself are the server's; it has them on plain blocks away from ports, none on a pipe
            RouteSync.PlanState ps = RouteSync.stateForTests(c.player().getUUID());
            int own = 0;
            List<String> not = new ArrayList<>(), by = new ArrayList<>();
            for (BlockPos f : BlockPos.betweenClosed(c.at(0, 0, 0), c.at(9, 1, 9)))
                for (Direction d : new Direction[]{Direction.UP, Direction.WEST, Direction.NORTH})
                    for (int i = 0; i < 9; i++) {
                        if (level.getBlockState(f).isAir() || f.getY() == c.at(0, 0, 0).getY() && d != Direction.UP) continue;
                        double u = 0.1 + i % 3 * 0.4, v = 0.1 + i / 3 * 0.4;
                        Vec3 at = Vec3.atLowerCornerOf(f).add(d == Direction.WEST ? 0 : u, d == Direction.UP ? 1 : v, d == Direction.NORTH ? 0 : d == Direction.UP ? v : u);
                        var bh = new net.minecraft.world.phys.BlockHitResult(at, d, f.immutable(), false);
                        RoutePlacer.Click mine = RouteSync.clickAt(null, ps, level, bh, VoxelNode.eyeOf(c.player()));
                        if (mine == null) continue;
                        own++;
                        RoutePlacer.Click server = RouteSync.serverAimForTests(level, c.player(), bh, kit).click();
                        String what = f.subtract(c.at(0, 0, 0)).toShortString() + " " + d + " " + mine.key();
                        if (!mine.key().equals(server.key())) not.add(what + ", the server's " + server.key());
                        if (level.getBlockEntity(f) instanceof mods.eln.node.NodeBlockEntity) by.add(what);
                    }
            row("the client's own ends are the server's", not.isEmpty() && by.isEmpty() && own > 300 ? "ok" : own + " " + not + " " + by, "ok");
            row("on a chest's side, by the pipe, by the tank, on the open floor", java.util.stream.Stream.of(c.at(2, 0, 6), c.at(4, 0, 7), c.at(4, 0, 3), c.at(8, 0, 1))
                .map(f -> RouteSync.clickAt(null, ps, level, new net.minecraft.world.phys.BlockHitResult(top(f).add(0, 0, 0.3), up, f, false), null) != null).toList(), "[true, true, false, true]");

            // taken with the click: a waypoint, the preview from there, laid at a click there again, a port, a join
            row("a waypoint", previewed(c, kit, b, up, top(b)), "Pipe: 7 blocks \u2014 waypoint | client, 1 waypoints, 0");
            row("on from the waypoint", both(c, kit, c.at(8, 0, 6), up, top(c.at(8, 0, 6))), "Pipe: 12 blocks \u2014 waypoint");
            row("there again: laid", previewed(c, kit, b, up, top(b)), "Pipe: 7 blocks \u2014 open end | client, laid, 112");
            ClickCase.start(c, kit, c.at(1, 0, 3), top(c.at(1, 0, 3)));
            String said = previewed(c, kit, t, Direction.WEST, port);
            int cost = said.contains("laid, ") ? Integer.parseInt(said.substring(said.indexOf("laid, ") + 6)) : -1;
            row("into the port: charged as it said", said.startsWith("Pipe: " + mods.eln.node.voxel.KitItem.blocksText(cost) + " \u2014 connects | client, laid") + " " + said, "true ...");
            ClickCase.start(c, kit, c.at(1, 0, 5), top(c.at(1, 0, 5)));
            row("the port, taken now", both(c, kit, t, Direction.WEST, port), "Port already connected");
            said = previewed(c, kit, c.at(4, 1, 8), up, onPipe(c.at(4, 0, 8)));
            row("onto the old pipe", said.contains(" \u2014 joins | client, laid, ") + " " + said, "true ...");
            ClickCase.start(c, kit, c.at(6, 1, 8), onPipe(c.at(6, 0, 8)));
            row("from the old pipe", previewed(c, kit, c.at(6, 0, 6), up, top(c.at(6, 0, 6))), "Pipe: 2 blocks \u2014 waypoint | client, 1 waypoints, 0");
            RoutePlacer.forget(c.player().getUUID());

            // the world changed under the route shown: seen by the client's watch; clicked before that, refused
            ClickCase.clear(c);
            BlockPos s = c.at(1, 0, 5), e = c.at(6, 0, 5);
            ClickCase.start(c, kit, s, top(s));
            boolean far = ClientRoutePreview.seesChangeForTests(level, c.player(), e, up, top(e), () -> level.setBlockAndUpdate(c.at(9, 1, 0), Blocks.STONE.defaultBlockState()));
            boolean on = ClientRoutePreview.seesChangeForTests(level, c.player(), e, up, top(e), () -> level.setBlockAndUpdate(c.at(3, 1, 5), Blocks.STONE.defaultBlockState()));
            row("a block put far off the route shown isn't seen, one on it is", far + " " + on, "false true");
            level.setBlockAndUpdate(c.at(3, 1, 5), Blocks.AIR.defaultBlockState());
            KitPreview.Answer was = ClientRoutePreview.answerForTests(level, c.player(), e, up, top(e));
            level.setBlockAndUpdate(c.at(3, 1, 5), Blocks.STONE.defaultBlockState());
            RouteSync.sendClickForTests(c.player(), (List<?>) was.raw(), 0);
            row("a block put on it before the click", ClickCase.click(c, kit, e), "client, 0 waypoints, 0: Can't add the waypoint: the route doesn't fit there now (something is in the way). ...");
            said = previewed(c, kit, e, up, top(e));
            row("previewed again: round it", said.endsWith(" \u2014 waypoint | client, 1 waypoints, 0") && !said.startsWith("Pipe: 5 blocks") ? "ok" : said, "ok");
        }

        public void measure(TestContext c) {
            for (String[] r : rows) {
                int d = r[2].indexOf("...");
                boolean ok = d < 0 ? r[1].equals(r[2]) : r[1].startsWith(r[2].substring(0, d)) && r[1].endsWith(r[2].substring(d + 3)) && !r[1].contains("BUT THE CLIENT");
                c.check(id() + ": " + r[0], ok, r[1] + " / " + r[2]);
            }
        }
    }

    /**
     * A click just after the aim moved, on a slow line (the server's answers and the client's packets ticks late, the
     * driver's worker run by hand): what the click does is what the server makes of that click by itself; the route shown
     * for the aim before is never laid at the new one.
     */
    static final class LateCase implements TestCase {
        final boolean pipe;
        final List<String[]> rows = new ArrayList<>();
        int failures;

        LateCase(boolean pipe) {
            this.pipe = pipe;
        }

        public String id() {
            return "route_client_late_click_" + (pipe ? "pipe" : "cable");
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

        /** Half the way there and back: 150 ms. */
        static final int LATE = 3;

        /** A client: its aim, its copy of the plan and the server's last answer, each LATE ticks old. */
        final class Client {
            final TestContext c;
            final KitSupply kit;
            final RouteClientGrowthCases.Queue q = new RouteClientGrowthCases.Queue();
            final RoutePreviewDriver d = RoutePreviewDriver.forTests(java.util.UUID.randomUUID(), q);
            final java.util.ArrayDeque<RouteSync.Aim> aims = new java.util.ArrayDeque<>();
            RouteSync.PlanState ps;
            RouteSync.Aim got;
            BlockPos at;
            long tick = 100;
            /** The lines shown, one after another. */
            final List<String> said = new ArrayList<>();
            /** The ticks a route was shown to where the crosshair was. */
            int here;

            Client(TestContext c, KitSupply kit) {
                this.c = c;
                this.kit = kit;
                ps = RouteSync.stateForTests(c.player().getUUID());
            }

            BlockHitResult hit() {
                return new BlockHitResult(top(at), Direction.UP, at, false);
            }

            RoutePlacer.Click click() {
                return RouteSync.clickAt(got, ps, c.level(), hit(), null);
            }

            /** n ticks aimed at p: the server hears of the aim and its answer comes back, LATE ticks in all; the worker keeps up (work) or not. */
            void look(BlockPos p, int n, boolean work) {
                at = p;
                for (int i = 0; i < n; i++) {
                    aims.add(RouteSync.serverAimForTests(c.level(), c.player(), hit(), kit));
                    if (aims.size() > LATE) got = aims.poll();
                    d.tick(c.level(), c.player(), hit(), ps, RouteSync.clickAt(got, ps, c.level(), hit(), null), tick++);
                    for (int k = 0; work && k < 5 && q.runOne(); k++) ;
                    RoutePreviewDriver.Shown s = d.latest();
                    if (s != null && s.ok() && s.aim() != null && Math.floorDiv(s.aim().x(), 16) == at.getX()) here++;
                    if (s != null && s.message() != null && (said.isEmpty() || !said.getLast().equals(s.message()))) said.add(s.message());
                }
            }

            /** The click there now: what goes with it, and what it does. */
            String press() throws java.io.IOException {
                RoutePlacer.Click k = click();
                byte[] b = d.clickBytes(ps, k == null ? null : k.at(), tick);
                if (b != null) RouteSync.receiveForTests(c.player(), java.util.Arrays.copyOfRange(b, 1, b.length));
                String did = ClickCase.click(c, kit, at);
                ps = RouteSync.stateForTests(c.player().getUUID());
                return (b == null ? "nothing sent" : "sent") + ", " + did + (ps.active() && !ps.waypoints().isEmpty() ? " at " + (Math.floorDiv(ps.waypoints().getLast().x(), 16) - c.at(0, 0, 0).getX()) : "");
            }
        }

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.SURVIVAL, () -> {
                var p = c.player();
                RoutePlacer.forget(p.getUUID());
                KitPreview.forget(p.getUUID());
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, pipe ? PipeKitItem.kitVoxels(0, 1024) : mods.eln.node.voxel.CableKitItem.kit(RouteClientClickCases.LV, 1024));
                try {
                    clicks(c, KitSupply.of(p.getMainHandItem()));
                } catch (java.io.IOException e) {
                    rows.add(new String[]{"the wire", e.toString(), "no exception"});
                } finally {
                    RoutePlacer.forget(p.getUUID());
                    KitPreview.forget(p.getUUID());
                    p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                }
            });
        }

        String press(TestContext c, KitSupply kit, java.util.function.Consumer<Client> look) throws java.io.IOException {
            ClickCase.start(c, kit, c.at(1, 0, 2), top(c.at(1, 0, 2)));
            Client l = new Client(c, kit);
            try {
                look.accept(l);
                return l.press();
            } finally {
                failures += l.d.failures;
                l.d.close();
            }
        }

        void clicks(TestContext c, KitSupply kit) throws java.io.IOException {
            BlockPos a = c.at(5, 0, 2), b = c.at(7, 0, 2);
            rows.add(new String[]{"the aim held: its route goes and is taken", press(c, kit, l -> l.look(a, 8, true)), "sent, client, 1 waypoints, 0 at 5"});
            // (an end on a plain floor the client knows by itself: it may have its route already)
            rows.add(new String[]{"moved on this tick", press(c, kit, l -> {
                l.look(a, 8, true);
                l.at = b;
            }), "nothing sent, server (none), 1 waypoints, 0 at 7"});
            rows.add(new String[]{"moved on two ticks ago", press(c, kit, l -> {
                l.look(a, 8, true);
                l.look(b, 2, true);
            }), "sent, client, 1 waypoints, 0 at 7"});
            rows.add(new String[]{"moved on long enough for the end, not yet for the route", press(c, kit, l -> {
                l.look(a, 8, true);
                l.look(b, 5, false);
            }), "nothing sent, server (none), 1 waypoints, 0 at 7"});
            rows.add(new String[]{"moved on long enough for both", press(c, kit, l -> {
                l.look(a, 8, true);
                l.look(b, 5, true);
            }), "sent, client, 1 waypoints, 0 at 7"});
            rows.add(new String[]{"there and back", press(c, kit, l -> {
                l.look(a, 8, true);
                l.look(b, 2, true);
                l.look(a, 1, true);
            }), "..., 1 waypoints, 0 at 5"});
            // the crosshair on the move, a block a tick: the preview follows at once
            int[] seen = new int[1];
            rows.add(new String[]{"on the move", press(c, kit, l -> {
                for (int i = 0; i < 12; i++) l.look(c.at(3 + (i < 6 ? i : 11 - i), 0, 2), 1, true);
                seen[0] = l.here;
            }), "sent, client, 1 waypoints, 0 at 3"});
            rows.add(new String[]{"... the preview shows a route to each place the crosshair is at, that very tick (the far end twice)", String.valueOf(seen[0]), "11"});
            // clicked twice faster than the plan comes back: the second click is the open end, its route for a plan before it
            ClickCase.start(c, kit, c.at(1, 0, 2), top(c.at(1, 0, 2)));
            Client l = new Client(c, kit);
            try {
                l.look(a, 8, true);
                RouteSync.PlanState before = l.ps;
                rows.add(new String[]{"a click", l.press(), "sent, client, 1 waypoints, 0 at 5"});
                l.ps = before;   // (the new plan is still on its way)
                rows.add(new String[]{"and at once another there: laid, by the server's route", l.press(), "sent, server (revision n, now n), laid, 64"});
            } finally {
                l.d.close();
            }
            // a quick turn and a click, the server's answer for the new aim still on its way when the plan comes back
            ClickCase.clear(c);
            ClickCase.start(c, kit, c.at(1, 0, 2), top(c.at(1, 0, 2)));
            Client t = new Client(c, kit);
            try {
                t.look(a, 8, true);
                t.at = b;
                t.press();
                t.said.clear();
                t.look(b, 8, true);
                String line = pipe ? "Pipe" : "Cable";
                rows.add(new String[]{"turned and clicked: from then on only what a click there would do", t.said.toString(), "[" + line + ": 6 blocks \u2014 open end]"});
            } finally {
                failures += t.d.failures;
                t.d.close();
            }
            // a click that can't be done says so on its own line, which the preview's next doesn't take away
            ClickCase.clear(c);
            PipeAimCases.Aim.tank(c);
            c.level().setBlockAndUpdate(c.at(2, 1, 6), Blocks.CHEST.defaultBlockState());
            BlockPos no = pipe ? c.at(2, 0, 6) : c.at(5, 1, 3);
            Vec3 there = pipe ? top(no).add(-0.47, 0, 0) : top(no);
            String why = pipe ? "No room for a pipe there" : "No cable port on that face";
            RoutePlacer.forget(c.player().getUUID());
            KitPreview.clearNoteForTests(c.player().getUUID());
            c.kitClick(c.player(), kit, no, Direction.UP, there, false);
            rows.add(new String[]{"a start where there is none", RoutePlacer.active(c.player().getUUID()) + " " + KitPreview.lastNoteForTests(c.player().getUUID()), "false " + why});
            ClickCase.start(c, kit, c.at(1, 0, 2), top(c.at(1, 0, 2)));
            rows.add(new String[]{"a click where there is no end", ClickCase.click(c, kit, no, there), "server (none), 0 waypoints, 0: " + why});
            KitSupply few = KitSupply.of(pipe ? PipeKitItem.kitVoxels(0, 40) : mods.eln.node.voxel.CableKitItem.kit(RouteClientClickCases.LV, 40));
            ClickCase.start(c, few, c.at(1, 0, 8), top(c.at(1, 0, 8)));
            ClickCase.click(c, few, c.at(6, 0, 8));
            rows.add(new String[]{"a finish the kit is too short for", ClickCase.click(c, few, c.at(6, 0, 8)),
                "server (none), 1 waypoints, 0: Need 5 blocks of " + (pipe ? "pipe" : "cable") + " (this kit has 2.5 blocks)"});
            nearPort(c, kit, few);
        }

        /** A waypoint beside a device's port, then clicked again: that finishes at the port (RoutePlacer.nearPort), in the
         *  client's preview too, but for no moment once the waypoint is taken back, on a slow line. */
        void nearPort(TestContext c, KitSupply kit, KitSupply few) throws java.io.IOException {
            if (!pipe) c.inVoxelBlocks(() -> c.source(Wp9aCases.SOURCE, c.at(5, 1, 5), 50));
            BlockPos start = c.at(1, 0, pipe ? 3 : 5), by = c.at(4, 0, pipe ? 3 : 5);
            ClickCase.start(c, few, start, top(start));
            ClickCase.click(c, few, by);
            String said = ClickCase.click(c, few, by);
            rows.add(new String[]{"beside a port again, the kit too short: the waypoint stays", said.replaceAll("[0-9.]+ blocks of", "n blocks of"),
                "server (none), 1 waypoints, 0: Need n blocks of " + (pipe ? "pipe" : "cable") + " (this kit has 2.5 blocks)"});
            rows.add(new String[]{"... where it was", String.valueOf(Math.floorDiv(RouteSync.stateForTests(c.player().getUUID()).waypoints().getLast().x(), 16) - by.getX()), "0"});
            ClickCase.start(c, kit, start, top(start));
            Client l = new Client(c, kit);
            try {
                l.look(by, 8, true);
                rows.add(new String[]{"beside a port: a waypoint", l.press(), "sent, client, 1 waypoints, 0 at 4"});
                l.said.clear();
                l.look(by, 8, true);
                rows.add(new String[]{"then only what a click there would do", l.said.toString().replaceAll("[0-9.]+ blocks", "n blocks"),
                    pipe ? "[Pipe: n blocks \u2014 connects: Low side port]" : "[Cable: n blocks \u2014 connects]"});
                RoutePlacer.undo(c.player(), (net.minecraft.server.level.ServerLevel) c.level());
                l.ps = RouteSync.stateForTests(c.player().getUUID());   // (the new plan before the new aim)
                l.said.clear();
                l.look(by, 8, true);
                rows.add(new String[]{"taken back: only the waypoint", l.said.toString().replaceAll("[0-9.]+ blocks", "n blocks"), "[" + (pipe ? "Pipe" : "Cable") + ": n blocks \u2014 waypoint]"});
                l.press();
                l.look(by, 8, true);
                rows.add(new String[]{"set and clicked again: the client's route to the port is laid", l.press().replaceAll("[0-9]+$", "n"), "sent, client, laid, n"});
            } finally {
                failures += l.d.failures;
                l.d.close();
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": no job of the client's worker failed", failures == 0, String.valueOf(failures));
            for (String[] r : rows) c.check(id() + ": " + r[0], r[2].startsWith("...") ? r[1].endsWith(r[2].substring(3)) : r[1].equals(r[2]), r[1] + " / " + r[2]);
        }
    }

    /**
     * Who previews a route: its client, once it has the world round the route's start and waypoints (RouteSync.sees); the
     * server for any other, and for all with -Deln.serverCablePreview (KitPreview.CLIENT_PREVIEW off): then
     * the client's driver leaves it alone, the server says and draws it, and the clicks go as before.
     */
    static final class WhoCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();

        public String id() {
            return "route_client_who_previews";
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

        /** What the server puts on p's action bar for its next tick aimed there ("nothing" if no line). */
        static String says(TestContext c, mods.eln.gametest.ListeningPlayer p, net.minecraft.world.item.ItemStack kit, Vec3 at) {
            int n = p.actionBar.size();
            PipeAimCases.Aim.aim(c, p, kit, at);
            KitPreview.awaitForTests();
            return p.actionBar.size() == n ? "nothing" : p.lastActionBar();
        }

        public void build(TestContext c) {
            var p = new mods.eln.gametest.ListeningPlayer(c.level(), "who_previews");
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            boolean was = KitPreview.CLIENT_PREVIEW;
            BlockPos s = c.at(1, 0, 2), e = c.at(5, 0, 2);
            var near = net.minecraft.server.level.ChunkTrackingView.of(net.minecraft.world.level.ChunkPos.containing(s), 6);
            var away = net.minecraft.server.level.ChunkTrackingView.of(new net.minecraft.world.level.ChunkPos((s.getX() >> 4) + 20, s.getZ() >> 4), 6);
            try {
                for (boolean pipe : new boolean[]{false, true}) {
                    String kind = pipe ? "a pipe: " : "a cable: ", line = (pipe ? "Pipe" : "Cable") + ": 4 blocks \u2014 waypoint";
                    var kit = pipe ? PipeKitItem.kitVoxels(0, 1024) : mods.eln.node.voxel.CableKitItem.kit(RouteClientClickCases.LV, 1024);
                    for (boolean on : new boolean[]{true, false}) {
                        KitPreview.CLIENT_PREVIEW = on;
                        String set = kind + (on ? "" : "the client's preview off, ");
                        RoutePlacer.forget(p.getUUID());
                        KitPreview.loggedOut(p.getUUID());
                        p.setChunkTrackingView(near);
                        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, kit);
                        c.kitClick(p, KitSupply.held(p), s, Direction.UP, top(s), false);
                        rows.add(new String[]{set + "its chunks there: the server says", says(c, p, kit, top(e)) + " " + RouteSync.clientDrawsForTests(p.getUUID()),
                            on ? "nothing true" : line + " false"});
                        // (the player far off since: the start's chunks gone from its view; the aim still the same)
                        p.setChunkTrackingView(away);
                        rows.add(new String[]{set + "the start out of its view", says(c, p, kit, top(e)) + " " + RouteSync.clientDrawsForTests(p.getUUID()),
                            (on ? line : "nothing") + " false"});
                        p.setChunkTrackingView(near);
                        rows.add(new String[]{set + "and in it again", says(c, p, kit, top(e)) + " " + RouteSync.clientDrawsForTests(p.getUUID()),
                            "nothing " + on});
                        // the client's side of it: its driver takes the route or leaves it
                        var q = new RouteClientGrowthCases.Queue();
                        RoutePreviewDriver d = RoutePreviewDriver.forTests(java.util.UUID.randomUUID(), q);
                        try {
                            RouteSync.PlanState ps = RouteSync.wireForTests(RouteSync.stateForTests(p.getUUID()));
                            BlockHitResult hit = new BlockHitResult(top(e), Direction.UP, e, false);
                            RoutePlacer.Click k = RouteSync.serverAimForTests(c.level(), p, hit, KitSupply.held(p)).click();
                            d.tick(c.level(), p, hit, ps, k, 100);
                            while (d.latest() == null && q.runOne()) ;
                            byte[] b = d.clickBytes(ps, k.at(), 101);
                            rows.add(new String[]{set + "the client's driver", RoutePreviewDriver.owns(p, ps) + " " + d.active() + " " + (b != null), on + " " + on + " " + on});
                        } finally {
                            d.close();
                        }
                        c.kitClick(p, KitSupply.held(p), e, Direction.UP, top(e), false);
                        c.kitClick(p, KitSupply.held(p), e, Direction.UP, top(e), false);
                        rows.add(new String[]{set + "clicked with no route sent", p.lastActionBar(), "Laid 4 blocks of " + (pipe ? "pipe" : "cable")});
                        ClickCase.clear(c);
                    }
                }
                // every pipe a kit can hold: the client knows the plan it is sent for the kit's own
                KitPreview.CLIENT_PREVIEW = true;
                int own = 0, of = 0;
                double[] sizes = java.util.Arrays.copyOf(mods.eln.node.voxel.PipeSpec.SIZES, mods.eln.node.voxel.PipeSpec.SIZES.length + 1);
                sizes[sizes.length - 1] = mods.eln.node.voxel.PipeSpec.XL;
                for (double size : sizes)
                    for (int w = 0; w < 4; w++) {
                        RoutePlacer.forget(p.getUUID());
                        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, PipeKitItem.forPipe(new mods.eln.node.voxel.PipeSpec(size, (w & 1) != 0, (w & 2) != 0), 1024));
                        c.kitClick(p, KitSupply.held(p), s, Direction.UP, top(s), false);
                        of++;
                        if (RoutePreviewDriver.owns(p, RouteSync.wireForTests(RouteSync.stateForTests(p.getUUID())))) own++;
                    }
                rows.add(new String[]{"every size and wall of pipe is the client's own", own + " of " + of, "28 of 28"});
            } catch (java.io.IOException x) {
                rows.add(new String[]{"the wire", x.toString(), "no exception"});
            } finally {
                KitPreview.CLIENT_PREVIEW = was;
                RoutePlacer.forget(p.getUUID());
                KitPreview.loggedOut(p.getUUID());
            }
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].equals(r[2]), r[1] + " / " + r[2]);
        }
    }

    /** Another kit, or another pipe set on the kit, with a route on. */
    static final class SwitchCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();

        public String id() {
            return "route_client_switch";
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

        void row(String what, Object got, Object want) {
            rows.add(new String[]{what, String.valueOf(got), String.valueOf(want)});
        }

        public void build(TestContext c) {
            var p = new mods.eln.gametest.ListeningPlayer(c.level(), "route_switch");
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            try {
                radial(c, p);
                ClickCase.clear(c);
                wider(c, p);
                ClickCase.clear(c);
                worker(c, p);
            } finally {
                RoutePlacer.forget(p.getUUID());
                KitPreview.loggedOut(p.getUUID());
            }
        }

        /** The kit's own radial: the route goes on in the pipe chosen. */
        void radial(TestContext c, mods.eln.gametest.ListeningPlayer p) {
            var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
            var two = new mods.eln.node.voxel.PipeSpec(2, false, false);
            BlockPos s = c.at(1, 0, 2), w = c.at(6, 0, 2), e = c.at(6, 0, 7);
            p.setItemInHand(hand, PipeKitItem.kitVoxels(0, 16 * 200));
            c.kitClick(p, KitSupply.held(p), s, Direction.UP, top(s), false);
            c.kitClick(p, KitSupply.held(p), w, Direction.UP, top(w), false);
            mods.eln.node.voxel.ToolbagItem.choice(p, mods.eln.node.voxel.ToolbagItem.CHOOSE, mods.eln.node.voxel.ToolbagItem.Kind.pipe(two));
            row("a size chosen: the route stays, and the player is told", RoutePlacer.waypoints(p.getUUID()) + " " + p.lastActionBar(), "1 Pipe kit: Iron pipe, 2, standard wall (route kept)");
            row("... previewed by the client as before", RoutePreviewDriver.owns(p, RouteSync.stateForTests(p.getUUID())), true);
            for (int i = 0; i < 2; i++) c.kitClick(p, KitSupply.held(p), e, Direction.UP, top(e), false);
            VoxelNode a = c.voxelByEntity(s.above()), b = c.voxelByEntity(e.above());
            row("laid from its start through its waypoint, in that size", p.lastActionBar() + " " + (a == null || b == null ? null : List.of(((PipePart) a.parts.get(0)).spec.equals(two),
                ((PipePart) b.parts.get(0)).spec.equals(two), c.voxelByEntity(w.above()) != null)), "Laid 10 blocks of pipe [true, true, true]");
            // (a cable's route still on in the tick the pipe kit comes to hand: not made a pipe's)
            p.setItemInHand(hand, mods.eln.node.voxel.CableKitItem.kit(RouteClientClickCases.LV, 1024));
            c.kitClick(p, KitSupply.held(p), s, Direction.UP, top(c.at(1, 0, 5)).add(0, 0, -3), false);
            p.setItemInHand(hand, PipeKitItem.kitVoxels(0, 1024));
            mods.eln.node.voxel.ToolbagItem.choice(p, mods.eln.node.voxel.ToolbagItem.CHOOSE, mods.eln.node.voxel.ToolbagItem.Kind.pipe(two));
            RouteSync.PlanState on = RouteSync.stateForTests(p.getUUID());
            row("another kit's route is left alone", p.lastActionBar() + " " + on.active() + " " + (on.spec() instanceof mods.eln.node.voxel.PipeSpec), "Pipe kit: Iron pipe, 2, standard wall true false");
            RoutePlacer.forget(p.getUUID());
            mods.eln.node.voxel.ToolbagItem.choice(p, mods.eln.node.voxel.ToolbagItem.CHOOSE, mods.eln.node.voxel.ToolbagItem.Kind.pipe(mods.eln.node.voxel.PipeSpec.IRON));
            row("with no route on, as ever", RoutePlacer.active(p.getUUID()) + " " + p.lastActionBar(), "false Pipe kit: Iron pipe, 1, standard wall");
        }

        /** ... to XL, three times as thick on the grid: from beside a wall, off an old pipe and from a port the route is laid in
         *  it; where it has no room at the start, the click says so. */
        void wider(TestContext c, mods.eln.gametest.ListeningPlayer p) {
            var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
            var xl = new mods.eln.node.voxel.PipeSpec(mods.eln.node.voxel.PipeSpec.XL, false, false);
            PipeAimCases.Aim.tank(c);
            c.level().setBlockAndUpdate(c.at(1, 1, 8), Blocks.STONE.defaultBlockState());
            for (int z : new int[]{1, 9}) {   // (old pipes: a thin one, an XL one)
                p.setItemInHand(hand, PipeKitItem.kitVoxels(0, 16 * 1000));
                if (z == 9) PipeKitItem.setSpec(p.getMainHandItem(), xl);
                for (BlockPos f : List.of(c.at(1, 0, z), c.at(8, 0, z), c.at(8, 0, z))) c.kitClick(p, KitSupply.held(p), f, Direction.UP, top(f), false);
            }
            record From(String what, BlockPos at, Direction face, Vec3 hit, BlockPos to, String want) {}
            for (From f : List.of(
                new From("a wall", c.at(2, 0, 8), Direction.UP, top(c.at(2, 0, 8)).add(-0.45, 0, 0), c.at(7, 0, 8), "Laid 5.25 blocks of pipe, XL: true"),
                new From("an old pipe", c.at(3, 1, 1), Direction.UP, top(c.at(3, 0, 1)).add(0, 0.3, 0), c.at(3, 0, 5), "Laid 4 blocks of pipe, XL: true"),
                new From("a port", c.at(5, 1, 3), Direction.WEST, Vec3.atLowerCornerOf(c.at(5, 1, 3)).add(0, 0.3, 0.5), c.at(1, 0, 4), "Laid 8 blocks of pipe, XL: true"),
                new From("close beside an old XL pipe", c.at(6, 0, 9), Direction.UP, top(c.at(6, 0, 9)).add(0, 0, -0.25), c.at(8, 0, 5), "Can't reach: no path. Sneak-click to cancel."))) {
                RoutePlacer.forget(p.getUUID());
                KitPreview.clearNoteForTests(p.getUUID());
                p.setItemInHand(hand, PipeKitItem.kitVoxels(0, 16 * 1000));
                c.kitClick(p, KitSupply.held(p), f.at, f.face, f.hit, false);
                mods.eln.node.voxel.ToolbagItem.choice(p, mods.eln.node.voxel.ToolbagItem.CHOOSE, mods.eln.node.voxel.ToolbagItem.Kind.pipe(xl));
                String kept = p.lastActionBar();
                for (int i = 0; i < 2; i++) c.kitClick(p, KitSupply.held(p), f.to, Direction.UP, top(f.to), false);
                VoxelNode b = c.voxelByEntity(f.to.above());
                row("to XL, from " + f.what, kept.contains("(route kept)") + "; " + (b == null ? KitPreview.lastNoteForTests(p.getUUID()) : p.lastActionBar() + ", XL: " + ((PipePart) b.parts.get(0)).spec.equals(xl)), "true; " + f.want);
            }
        }

        /** From a cable to a pipe with the cable's search still to begin on the client's worker: it doesn't. */
        void worker(TestContext c, mods.eln.gametest.ListeningPlayer p) {
            var q = new RouteClientGrowthCases.Queue();
            RoutePreviewDriver d = RoutePreviewDriver.forTests(java.util.UUID.randomUUID(), q);
            BlockPos s = c.at(1, 0, 2), w = c.at(6, 0, 2), e = c.at(6, 0, 7);
            var hit = new BlockHitResult(top(e), Direction.UP, e, false);
            try {
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, mods.eln.node.voxel.CableKitItem.kit(RouteClientClickCases.LV, 1024));
                c.kitClick(p, KitSupply.held(p), s, Direction.UP, top(s), false);
                c.kitClick(p, KitSupply.held(p), w, Direction.UP, top(w), false);   // (a leg to route before the search begins)
                RouteSync.PlanState cable = RouteSync.stateForTests(p.getUUID());
                d.tick(c.level(), p, null, cable, null, 100);
                row("the cable's search waits for the worker", q.jobs.size(), 1);
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, PipeKitItem.kitVoxels(0, 1024));
                RoutePlacer.forget(p.getUUID());
                c.kitClick(p, KitSupply.held(p), s, Direction.UP, top(s), false);
                RouteSync.PlanState pipe = RouteSync.stateForTests(p.getUUID());
                d.tick(c.level(), p, hit, pipe, RouteSync.clickAt(null, pipe, c.level(), hit, null), 101);
                String was = PipePlacer.routedForTests(c.level(), 0, new mods.eln.node.voxel.PipeRouter.End(over(s)[0], over(s)[1], over(s)[2], -1), null, List.of(),
                    new mods.eln.node.voxel.PipeRouter.End(over(s)[0] + 4, over(s)[1], over(s)[2], -1), null, new ArrayList<>());
                int before = mods.eln.node.voxel.Router.lastExpansionsForTests();
                q.runOne();
                row("begun no more once a pipe's route is on (" + was + ")", mods.eln.node.voxel.Router.lastExpansionsForTests() - before, 0);
                while (d.latest() == null && q.runOne()) ;
                row("the driver runs on", d.failures + " " + d.treeStates(), "0 0");
            } finally {
                d.close();
            }
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].equals(r[2]), r[1] + " / " + r[2]);
        }
    }

    /** A click the server's own search runs out of time for (into a closed box, across much open air) says so; where the
     *  client looks longer than the server does, that is no last word. */
    static final class OutOfTimeCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();

        public String id() {
            return "route_client_out_of_time";
        }

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        public int floorDepth() {
            return 24;
        }

        public void build(TestContext c) {
            var p = new mods.eln.gametest.ListeningPlayer(c.level(), "out_of_time");
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            boolean was = KitPreview.CLIENT_PREVIEW;
            BlockPos s = c.at(2, 0, 2), in = c.at(20, 1, 20), island = c.at(20, 3, 20);
            for (Direction f : Direction.values()) c.level().setBlockAndUpdate(in.relative(f), Blocks.STONE.defaultBlockState());
            try {
                p.setChunkTrackingView(net.minecraft.server.level.ChunkTrackingView.of(net.minecraft.world.level.ChunkPos.containing(s), 6));
                for (boolean pipe : new boolean[]{true, false}) {
                    if (!pipe)   // (half a block too far off the ground for a cable to cross to, which only a search of everything finds)
                        for (BlockPos b : BlockPos.betweenClosed(c.at(0, 3, 0), c.at(23, 3, 23))) c.level().setBlockAndUpdate(b, Blocks.STONE_SLAB.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.SlabBlock.TYPE, net.minecraft.world.level.block.state.properties.SlabType.TOP));
                    BlockPos to = pipe ? in.below() : island;
                    p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, pipe ? PipeKitItem.kitVoxels(0, 1024) : mods.eln.node.voxel.CableKitItem.kit(RouteClientClickCases.LV, 1024));
                    for (boolean on : new boolean[]{true, false}) {
                        KitPreview.CLIENT_PREVIEW = on;
                        RoutePlacer.forget(p.getUUID());
                        KitPreview.loggedOut(p.getUUID());
                        c.kitClick(p, KitSupply.held(p), s, Direction.UP, top(s), false);
                        c.kitClick(p, KitSupply.held(p), to, Direction.UP, top(to), false);
                        rows.add(new String[]{(pipe ? "a pipe, " : "a cable, ") + (on ? "the client previewing" : "the server previewing"),
                            RoutePlacer.waypoints(p.getUUID()) + " " + KitPreview.lastNoteForTests(p.getUUID()),
                            "0 Can't reach: too far or tangled" + (on ? ". If previewed, click again." : (pipe ? "" : "; max gap 2 blocks") + ". Sneak-click to cancel.")});
                    }
                }
            } finally {
                KitPreview.CLIENT_PREVIEW = was;
                RoutePlacer.forget(p.getUUID());
                KitPreview.loggedOut(p.getUUID());
            }
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].equals(r[2]), r[1] + " / " + r[2]);
        }
    }
}
