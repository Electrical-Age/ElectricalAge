package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.voxel.Laying;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.KitPreview;
import mods.eln.node.voxel.KitSupply;
import mods.eln.node.voxel.RoutePlacer;
import mods.eln.node.voxel.RouteSync;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Routing on the client, the server deciding (router study G3, RouteSync). A click that brings the client's route
 * lays that route, charged its length (a detour, not the server's straight route), to an open end and to a join; a
 * waypoint whose route runs through a block is refused with the reason; a route for another plan, another end, or
 * bytes that don't read are not taken: the server routes the click as before. The wire forms of a router's route, a
 * plan and an aim come back as they went. Where the client resolves an end itself (CablePlacer.localEnd: plain
 * surfaces, branches), it is the server's end (endAt), over hits on a floor, a wall, a stair, cables of the kit's tier
 * and another, beside a device and on one in a voxel block.
 */
public final class RouteClientClickCases {
    private RouteClientClickCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), SIGNAL = CablePart.tierOf("Signal Cable");

    /** Throw when a placing step returned an error (RouteClientViewCases uses it too). */
    static void req(String err) {
        if (err != null) throw new IllegalStateException(err);
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new ClickCase());
        cases.add(new PreviewCase());
        cases.add(new StaleCase());
        cases.add(new StubCase());
        cases.add(new LayableCase(true));
        cases.add(new LayableCase(false));
    }

    /**
     * Stubs on one block's face (Baughn 2026-12-01: any valid cable, a stub to a probe too): from the middle of a floor
     * block's top to a point 2 and 6 voxels off on the same face, previewed and laid; the start's own spot says "That's
     * the start".
     */
    static final class StubCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();

        public String id() {
            return "route_stub_on_one_face";
        }

        public int width() {
            return 10;
        }

        public void build(TestContext c) {
            var p = c.player();
            var up = net.minecraft.core.Direction.UP;
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            try {
                int i = 0;
                for (int off : new int[]{2, 6}) {
                    RoutePlacer.forget(p.getUUID());
                    KitPreview.forget(p.getUUID());
                    var kit = KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(LV, 16 * 4));
                    BlockPos b = c.at(2 + 4 * i++, 0, 1);
                    Vec3 mid = ClickCase.hitTop(b), off2 = Vec3.atLowerCornerOf(b).add(0.5 + off / 16.0, 1, 0.5);
                    c.kitClick(p, kit, b, up, mid, false);
                    String atStart = String.valueOf(KitPreview.previewForTests(p, kit, b, up, mid));
                    String stub = String.valueOf(KitPreview.previewForTests(p, kit, b, up, off2));
                    int before = kit.length();
                    c.kitClick(p, kit, b, up, off2, false);   // (a waypoint, then again there: the stub ends)
                    c.kitClick(p, kit, b, up, off2, false);
                    String laid = "active " + RoutePlacer.active(p.getUUID()) + ", charged " + (before - kit.length());
                    rows.add(new String[]{"the start's spot says so (" + off + ")", atStart, "That's the start"});
                    rows.add(new String[]{"a " + off + "-voxel stub previews", stub, "Cable: "});
                    rows.add(new String[]{"... and lays, charged " + off, laid, "active false, charged " + off});
                }
            } finally {
                RoutePlacer.forget(p.getUUID());
                KitPreview.forget(p.getUUID());
            }
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].startsWith(r[2]), r[1]);
        }
    }

    /**
     * A route the preview shows is one the click lays (AdventurAgent pass 3: "8.1 blocks \u2014 connects", then "Can't
     * lay: the route crosses itself"): start, a waypoint past the furnace's side, then aimed at the furnace's port on
     * the side the first leg passes (the last leg coming back over it). Whatever the preview says, a preview of a
     * route (connects) must lay; one that can't says so.
     */
    static final class LayableCase implements TestCase {
        /** The first leg made to turn down the furnace's column (stone beside it), which the last comes back up: the
         *  route crosses itself; else the plain route, which lays. */
        final boolean crossing;
        String preview = "", after = "", withRefusal = "";

        LayableCase(boolean crossing) {
            this.crossing = crossing;
        }
        /** The refusal the client's preview sent (its own words, to tell it from the server's). */
        static final String SHOWN = "Can't reach: as the preview showed";

        public String id() {
            return crossing ? "route_preview_layable" : "route_preview_lays";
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

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.CREATIVE, () -> clicks(c));
        }

        void clicks(TestContext c) {
            var p = c.player();
            var up = net.minecraft.core.Direction.UP;
            RoutePlacer.forget(p.getUUID());
            KitPreview.forget(p.getUUID());
            var kit = KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(LV, 16 * 30));
            try {
                BlockPos furnace = c.at(4, 1, 2);
                c.placeTransparent(Ids.transparent("Electrical Furnace"), furnace);
                // (stone south-west of the start: the first leg goes east, then turns south down the furnace's column, which
                // the last leg comes back up: it runs over the first leg's corner)
                if (crossing)
                    for (int x = 1; x <= 3; x++) for (int z = 5; z <= 7; z++) c.level().setBlockAndUpdate(c.at(x, 1, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                BlockPos s = c.at(2, 0, 4), w = c.at(4, 0, 7);
                c.kitClick(p, kit, s, up, ClickCase.hitTop(s), false);
                c.kitClick(p, kit, w, up, ClickCase.hitTop(w), false);
                var south = net.minecraft.core.Direction.SOUTH;
                Vec3 hit = Vec3.atLowerCornerOf(furnace).add(0.5, 0.1, 1);
                preview = String.valueOf(KitPreview.previewForTests(p, kit, furnace, south, hit));
                // the click with the client's preview refused: refused so, nothing routed or laid
                if (crossing) {
                    long[][] j = new long[1][];
                    CableRouter.End at = CablePlacer.endAtForTests(c.level(), furnace, south, hit, false, j, LV);
                    KitPreview.clearNoteForTests(p.getUUID());
                    RouteSync.sendRefusalForTests(p, at, SHOWN);
                    c.kitClick(p, kit, furnace, south, hit, false);
                    withRefusal = "active " + RoutePlacer.active(p.getUUID()) + ", " + KitPreview.lastNoteForTests(p.getUUID());
                }
                // the click with nothing from the client: the server routes it; whatever it lays passed the lay's checks
                KitPreview.clearNoteForTests(p.getUUID());
                c.kitClick(p, kit, furnace, south, hit, false);
                after = "active " + RoutePlacer.active(p.getUUID()) + ", " + KitPreview.lastNoteForTests(p.getUUID());
            } catch (java.io.IOException e) {
                after = e.toString();
            } finally {
                RoutePlacer.forget(p.getUUID());
                KitPreview.forget(p.getUUID());
            }
        }

        public void measure(TestContext c) {
            if (crossing) {
                c.check(id() + ": the preview says the route crosses itself", preview.startsWith("Can't lay: the route crosses itself"), preview);
                c.check(id() + ": a click with the preview's refusal is refused in its words, nothing laid", withRefusal.startsWith("active true, " + SHOWN), withRefusal);
                c.check(id() + ": a click the server routes is refused the same way", after.startsWith("active true, Can't lay: the route crosses itself"), after);
            } else {
                c.check(id() + ": the preview shows a route to the port", preview.startsWith("Cable:") && preview.contains("connects"), preview);
                c.check(id() + ": the click lays it", after.startsWith("active false"), after);
            }
        }
    }

    /**
     * A client route for the plan before an undo and a new waypoint at the same place (the waypoint count the same, the
     * plan's revision not): not taken, the server routes the click (charged its own straight route, not the detour).
     */
    static final class StaleCase implements TestCase {
        String got = "";

        public String id() {
            return "route_client_stale";
        }

        public int width() {
            return 10;
        }

        public int depth() {
            return 3;
        }

        public void build(TestContext c) {
            var p = c.player();
            var up = net.minecraft.core.Direction.UP;
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            RoutePlacer.forget(p.getUUID());
            KitPreview.forget(p.getUUID());
            var kit = KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(LV, 16 * 30));
            BlockPos fa = c.at(1, 0, 0), fb = c.at(6, 0, 0);
            long[] a = ClickCase.top(fa), b = ClickCase.top(fb);
            try {
                c.kitClick(p, kit, fa, up, ClickCase.hitTop(fa), false);
                c.kitClick(p, kit, fb, up, ClickCase.hitTop(fb), false);
                byte[] stale = RouteSync.clickBytesForTests(p, ClickCase.path(a, new long[]{a[0], a[1], a[2] + 32}, new long[]{b[0], b[1], b[2] + 32}, b));
                c.kitClick(p, kit, fb, up, ClickCase.hitTop(fb), true);   // (undo)
                c.kitClick(p, kit, fb, up, ClickCase.hitTop(fb), false);   // (the waypoint again: one waypoint, a new revision)
                int before = kit.length();
                RouteSync.receiveForTests(p, stale);
                c.kitClick(p, kit, fb, up, ClickCase.hitTop(fb), false);
                got = "active " + RoutePlacer.active(p.getUUID()) + ", charged " + (before - kit.length());
            } catch (java.io.IOException e) {
                got = e.toString();
            } finally {
                RoutePlacer.forget(p.getUUID());
                KitPreview.forget(p.getUUID());
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": the stale client route is not taken: laid by the server's route (80, not the detour's 144)", got.equals("active false, charged 80"), got);
        }
    }

    /**
     * The client's preview to the click (G4, ClientRoutePreview: the preview job the client runs, here over a snapshot of
     * the test's world): its route sent with the click is taken for a waypoint and laid at the open end, charged the
     * length the preview said; a block put into its path after the preview (another player's) gets the click refused,
     * and the preview worked out again goes round it and is taken.
     */
    static final class PreviewCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();

        public String id() {
            return "route_client_preview";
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

        public void build(TestContext c) {
            var level = c.level();
            var p = c.player();
            var up = net.minecraft.core.Direction.UP;
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            RoutePlacer.forget(p.getUUID());
            KitPreview.forget(p.getUUID());
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, mods.eln.node.voxel.CableKitItem.kit(LV, 16 * 30));
            var kit = KitSupply.of(p.getMainHandItem());
            try {
                BlockPos fa = c.at(1, 0, 1), fb = c.at(6, 0, 1);
                c.kitClick(p, kit, fa, up, ClickCase.hitTop(fa), false);
                KitPreview.Answer a = mods.eln.node.voxel.ClientRoutePreview.answerForTests(level, p, fb, up, ClickCase.hitTop(fb));
                rows.add(new String[]{"the client's preview to a waypoint", a == null ? "none" : a.ok() + " " + a.message() + " " + (a.raw() != null), "true Cable: 5 blocks"});
                if (a != null && a.raw() != null) send(p, a);
                c.kitClick(p, kit, fb, up, ClickCase.hitTop(fb), false);
                rows.add(new String[]{"its route taken with the click: a waypoint", String.valueOf(RoutePlacer.waypoints(p.getUUID())), "1"});
                int before = kit.length();
                KitPreview.Answer b = mods.eln.node.voxel.ClientRoutePreview.answerForTests(level, p, fb, up, ClickCase.hitTop(fb));
                rows.add(new String[]{"the preview there again: the open end", b == null ? "none" : b.ok() + " " + b.message(), "true Cable: 5 blocks \u2014 open end"});
                if (b != null && b.raw() != null) send(p, b);
                c.kitClick(p, kit, fb, up, ClickCase.hitTop(fb), false);
                rows.add(new String[]{"laid, charged what the preview said", "active " + RoutePlacer.active(p.getUUID()) + ", charged " + (before - kit.length()),
                    "active false, charged 80"});

                // the client's watch on the route drawn (lane 8, nothing laid there): a block far off it changes nothing
                // seen, a block put on it is seen (the preview is worked out again then)
                BlockPos wa = c.at(1, 0, 8), wb = c.at(6, 0, 8);
                c.kitClick(p, kit, wa, up, ClickCase.hitTop(wa), false);
                boolean far = mods.eln.node.voxel.ClientRoutePreview.seesChangeForTests(level, p, wb, up, ClickCase.hitTop(wb),
                    () -> level.setBlockAndUpdate(c.at(9, 1, 3), Blocks.STONE.defaultBlockState()));
                boolean on = mods.eln.node.voxel.ClientRoutePreview.seesChangeForTests(level, p, wb, up, ClickCase.hitTop(wb),
                    () -> level.setBlockAndUpdate(c.at(3, 1, 8), Blocks.STONE.defaultBlockState()));
                rows.add(new String[]{"the client's watch: a block far off the route drawn unseen, one on it seen", far + " " + on, "false true"});
                RoutePlacer.forget(p.getUUID());

                // lane 5: previewed, then a block put into the path before the click
                BlockPos ga = c.at(1, 0, 5), gb = c.at(6, 0, 5);
                c.kitClick(p, kit, ga, up, ClickCase.hitTop(ga), false);
                KitPreview.Answer d = mods.eln.node.voxel.ClientRoutePreview.answerForTests(level, p, gb, up, ClickCase.hitTop(gb));
                level.setBlockAndUpdate(c.at(3, 1, 5), Blocks.STONE.defaultBlockState());
                KitPreview.clearNoteForTests(p.getUUID());
                if (d != null && d.raw() != null) send(p, d);
                c.kitClick(p, kit, gb, up, ClickCase.hitTop(gb), false);
                rows.add(new String[]{"a block put into the previewed path: the click refused", RoutePlacer.waypoints(p.getUUID()) + " " + KitPreview.lastNoteForTests(p.getUUID()),
                    "0 Can't add the waypoint: the route doesn't fit there now"});
                KitPreview.Answer e = mods.eln.node.voxel.ClientRoutePreview.answerForTests(level, p, gb, up, ClickCase.hitTop(gb));
                if (e != null && e.raw() != null) send(p, e);
                c.kitClick(p, kit, gb, up, ClickCase.hitTop(gb), false);
                rows.add(new String[]{"the preview again goes round it: taken", (e != null && e.ok()) + " " + (e == null ? "" : e.message()) + ", " + RoutePlacer.waypoints(p.getUUID()) + " waypoint(s)",
                    "true Cable: "});
                rows.add(new String[]{"(... and the click added the waypoint)", String.valueOf(RoutePlacer.waypoints(p.getUUID())), "1"});
            } catch (java.io.IOException ex) {
                rows.add(new String[]{"sending the route", ex.toString(), "no exception"});
            } finally {
                RoutePlacer.forget(p.getUUID());
                KitPreview.forget(p.getUUID());
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }

        @SuppressWarnings("unchecked")
        static void send(net.minecraft.server.level.ServerPlayer p, KitPreview.Answer a) throws java.io.IOException {
            RouteSync.sendClickForTests(p, (List<CableRouter.Step>) a.raw(), 0);
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].startsWith(r[2]), r[1]);
        }
    }

    static final class ClickCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();   // {what, got, expected prefix}

        public String id() {
            return "route_client_click";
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

        /** The middle of floor block p's top, in world voxels, as a click there ends (CablePlacer.surface). */
        static long[] top(BlockPos p) {
            return new long[]{p.getX() * 16L + 8, (p.getY() + 1) * 16L, p.getZ() * 16L + 8};
        }

        static CableRouter.Step st(long x, long y, long z) {
            return new CableRouter.Step(x, y, z, 0, false);
        }

        /** A route on the floor from a over the points to b, a step at each corner. */
        static List<CableRouter.Step> path(long[] a, long[]... rest) {
            List<CableRouter.Step> out = new ArrayList<>();
            out.add(st(a[0], a[1], a[2]));
            for (long[] r : rest) out.add(st(r[0], r[1], r[2]));
            return out;
        }

        static Vec3 hitTop(BlockPos p) {
            return Vec3.atLowerCornerOf(p).add(0.5, 1, 0.5);
        }

        public void build(TestContext c) {
            var level = c.level();
            var p = c.player();
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            RoutePlacer.forget(p.getUUID());
            KitPreview.forget(p.getUUID());
            var up = net.minecraft.core.Direction.UP;
            try {
                // the wire forms: a route the router found round a block (corners, air), a plan, an aim
                level.setBlockAndUpdate(c.at(4, 1, 5), Blocks.STONE.defaultBlockState());
                long[] a5 = top(c.at(1, 0, 5)), b5 = top(c.at(6, 0, 5));
                CableRouter.End e5a = new CableRouter.End(a5[0], a5[1], a5[2], 0, -1), e5b = new CableRouter.End(b5[0], b5[1], b5[2], 0, -1);
                var found = CablePlacer.rawRouteForTests(level, LV, e5a, e5b);
                rows.add(new String[]{"the wire forms come back as they went", found == null ? "no route" : RouteSync.roundTripForTests(found, e5a, a5), "ok"});
                rows.add(new String[]{"(the route found round the block has corners)", (found != null && found.size() > 2) + " " + found, "true"});

                // a detour on lane 1, to a waypoint and then again there: laid as sent, charged its length
                var kit = KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(LV, 16 * 30));
                BlockPos fa = c.at(1, 0, 1), fb = c.at(6, 0, 1);
                long[] a = top(fa), b = top(fb);
                List<CableRouter.Step> detour = path(a, new long[]{a[0], a[1], a[2] + 32}, new long[]{b[0], b[1], b[2] + 32}, b);
                int before = kit.length();
                c.kitClick(p, kit, fa, up, hitTop(fa), false);
                RouteSync.sendClickForTests(p, detour, 0);
                c.kitClick(p, kit, fb, up, hitTop(fb), false);
                rows.add(new String[]{"the client's route to a waypoint is taken", String.valueOf(RoutePlacer.waypoints(p.getUUID())), "1"});
                RouteSync.sendClickForTests(p, detour, 0);
                c.kitClick(p, kit, fb, up, hitTop(fb), false);
                rows.add(new String[]{"again there: laid, charged the detour's 144 voxels (the server's route: 80)",
                    "active " + RoutePlacer.active(p.getUUID()) + ", charged " + (before - kit.length()), "active false, charged 144"});

                // lane 5: a waypoint whose route runs through the stone: refused with the reason
                BlockPos ga = c.at(1, 0, 5), gb = c.at(6, 0, 5);
                c.kitClick(p, kit, ga, up, hitTop(ga), false);
                KitPreview.clearNoteForTests(p.getUUID());
                RouteSync.sendClickForTests(p, path(a5, b5), 0);
                c.kitClick(p, kit, gb, up, hitTop(gb), false);
                rows.add(new String[]{"a waypoint through a block: refused", RoutePlacer.waypoints(p.getUUID()) + " " + KitPreview.lastNoteForTests(p.getUUID()),
                    "0 Can't add the waypoint: the route doesn't fit there now"});
                // ... for another plan: not taken, the server routes round the stone
                RouteSync.sendClickForTests(p, path(a5, b5), 1);
                c.kitClick(p, kit, gb, up, hitTop(gb), false);
                rows.add(new String[]{"a route for another plan: the server routes", String.valueOf(RoutePlacer.waypoints(p.getUUID())), "1"});
                RouteSync.dropForTests(p);
                RoutePlacer.forget(p.getUUID());
                // ... to another end: not taken, the server routes
                c.kitClick(p, kit, ga, up, hitTop(ga), false);
                RouteSync.sendClickForTests(p, path(a5, new long[]{b5[0] + 16, b5[1], b5[2]}), 0);
                c.kitClick(p, kit, gb, up, hitTop(gb), false);
                rows.add(new String[]{"a route to another end: the server routes", String.valueOf(RoutePlacer.waypoints(p.getUUID())), "1"});
                RoutePlacer.forget(p.getUUID());
                // ... bytes that don't read: not taken, the server routes
                c.kitClick(p, kit, ga, up, hitTop(ga), false);
                RouteSync.sendBytesForTests(p, new byte[]{1, 2, 3});
                c.kitClick(p, kit, gb, up, hitTop(gb), false);
                rows.add(new String[]{"bytes that don't read: the server routes", String.valueOf(RoutePlacer.waypoints(p.getUUID())), "1"});
                RoutePlacer.forget(p.getUUID());

                // lane 8: a detour joining an old LV cable (a branch): laid as sent, joined
                BlockPos run = c.at(6, 1, 8);
                req(Laying.place(level, run, new CablePart(LV, 0, new int[]{0, 0, 8, 16, 0, 8}), null));
                Vec3 onRun = Vec3.atLowerCornerOf(run).add(0.5, 1.01 / 16, 0.5);
                long[][] join = new long[1][];
                CableRouter.End je = CablePlacer.endAtForTests(level, run, up, onRun, false, join, LV);
                BlockPos ja = c.at(1, 0, 8);
                long[] a8 = top(ja);
                int before8 = kit.length();
                c.kitClick(p, kit, ja, up, hitTop(ja), false);
                if (je != null) {
                    List<CableRouter.Step> toJoin = path(a8, new long[]{a8[0], a8[1], a8[2] - 32}, new long[]{je.x(), a8[1], a8[2] - 32}, new long[]{je.x(), je.y(), je.z()});
                    RouteSync.sendClickForTests(p, toJoin, 0);
                }
                c.kitClick(p, kit, run, up, onRun, false);
                long want = je == null ? -1 : 32 + Math.abs(je.x() - a8[0]) + 32, got = before8 - kit.length();
                // (the end inside the old cable is cut where it enters it: a few voxels less)
                rows.add(new String[]{"a detour to a join: laid, charged its length (" + want + " less the cut)", (!RoutePlacer.active(p.getUUID()) && got <= want && got >= want - 4 ? "ok" : "bad")
                    + ": active " + RoutePlacer.active(p.getUUID()) + ", charged " + got, "ok"});

                // where the client resolves an end itself, it is the server's
                level.setBlockAndUpdate(c.at(8, 1, 1), Blocks.STONE_STAIRS.defaultBlockState());
                req(Laying.place(level, c.at(8, 1, 1), new CablePart(LV, 0, new int[]{0, 8, 4, 16, 8, 4}), null));
                CableCases.host(c, Wp9cCases.NOT, c.at(8, 1, 3), Direction.YN);
                c.placeSix(Wp9aCases.SOURCE, c.at(8, 1, 6));   // (a device on the floor: its ports, snapToPort)
                req(Laying.place(level, c.at(9, 1, 9), new CablePart(SIGNAL, 0, new int[]{0, 0, 8, 16, 0, 8}), null));
                level.setBlockAndUpdate(c.at(9, 1, 4), Blocks.STONE.defaultBlockState());
                int local = 0, same = 0, branch = 0;
                List<String> diff = new ArrayList<>();
                Object[][] sites = {{c.at(3, 0, 9), up}, {c.at(8, 1, 1), up}, {c.at(6, 1, 8), up}, {c.at(9, 1, 9), up}, {c.at(7, 0, 6), up},
                    {c.at(8, 0, 7), up}, {c.at(8, 1, 3), up}, {c.at(9, 1, 4), net.minecraft.core.Direction.WEST}, {c.at(8, 0, 4), up}};
                for (Object[] s : sites) {
                    BlockPos pos = (BlockPos) s[0];
                    var face = (net.minecraft.core.Direction) s[1];
                    for (int i = 0; i < 5; i++)
                        for (int j = 0; j < 5; j++) {
                            double u = 0.1 + 0.2 * i, v = 0.1 + 0.2 * j;
                            Vec3 hit = face == up ? Vec3.atLowerCornerOf(pos).add(u, 1, v) : Vec3.atLowerCornerOf(pos).add(0, u, v);
                            if (face == up && level.getBlockEntity(pos) instanceof mods.eln.node.voxel.VoxelNodeEntity)
                                hit = Vec3.atLowerCornerOf(pos).add(u, pos.equals(c.at(8, 1, 1)) ? 0.5 : 1.01 / 16, v);
                            Vec3 eye = hit.add(face.getStepX() * 0.6, face == up ? 0.6 : 0.3, face.getStepZ() * 0.6);
                            long[][] lj = new long[1][], sj = new long[1][];
                            CableRouter.End le = CablePlacer.localEnd(level, pos, face, hit, eye, false, lj, LV);
                            if (le == null) continue;
                            local++;
                            CableRouter.End se = CablePlacer.endAtForTests(level, pos, face, hit, eye, false, sj, LV);
                            if (le.equals(se) && java.util.Arrays.equals(lj[0], sj[0])) {
                                same++;
                                if (lj[0] != null) branch++;
                            } else if (diff.size() < 4)
                                diff.add(pos.subtract(c.at(0, 0, 0)).toShortString() + " " + face + " " + u + "," + v + ": " + le + " vs " + se);
                        }
                }
                rows.add(new String[]{"the client's own ends are the server's", local + " local, " + same + " the same (" + branch + " branches) " + diff,
                    local + " local, " + local + " the same"});
                rows.add(new String[]{"(the client resolves some ends itself, branches among them)", String.valueOf(local > 20 && branch > 0), "true"});
            } catch (java.io.IOException e) {
                rows.add(new String[]{"the wire forms", e.toString(), "no exception"});
            } finally {
                RoutePlacer.forget(p.getUUID());
                KitPreview.forget(p.getUUID());
            }
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].startsWith(r[2]), r[1]);
        }
    }
}
