package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.KitPreview;
import mods.eln.node.voxel.KitSupply;
import mods.eln.node.voxel.PipeKitItem;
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

    public static void addTo(List<TestCase> cases) {
        cases.add(new ClickCase());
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
                req(PipeKitItem.place(level, run, new CablePart(LV, 0, new int[]{0, 0, 8, 16, 0, 8}), null));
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
                req(PipeKitItem.place(level, c.at(8, 1, 1), new CablePart(LV, 0, new int[]{0, 8, 4, 16, 8, 4}), null));
                CableCases.host(c, Wp9cCases.NOT, c.at(8, 1, 3), Direction.YN);
                c.placeSix(Wp9aCases.SOURCE, c.at(8, 1, 6));   // (a device on the floor: its ports, snapToPort)
                req(PipeKitItem.place(level, c.at(9, 1, 9), new CablePart(SIGNAL, 0, new int[]{0, 0, 8, 16, 0, 8}), null));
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

        static void req(String err) {
            if (err != null) throw new IllegalStateException(err);
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].startsWith(r[2]), r[1]);
        }
    }
}
