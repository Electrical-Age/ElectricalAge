package mods.eln.node.voxel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The cable kit's side of RoutePlacer (Baughn: the pipes' UX, but cables run against faces): where
 * a click ends (a block's face: the cable starts there, lying on it; a device: the cable starts at the edge of its face
 * nearest the click; a cable: it starts as a branch of it), how a cable is routed against faces and laid, and mending a
 * burnt run with a kit (ROUTE, the cable spec). The route's state and clicks are RoutePlacer's.
 */
public final class CablePlacer {
    private CablePlacer() {
    }

    /** The cable kit in RoutePlacer's one flow (a route's path: the router's steps). */
    static final RoutePlacer.Spec<List<CableRouter.Step>> ROUTE = new RoutePlacer.Spec<>("cable", "a device or cable", 0xFFB040, 0.7f, false, true) {
        @Override
        RoutePlacer.Click endAt(Level level, BlockPos pos, Direction face, Vec3 hit, Vec3 eye, int tier, KitSpec spec, boolean start, boolean click) {
            long[][] join = new long[1][];
            // (an old pinless fitting: the end is where its pin will be; it gets the pin only when the route lays, lay)
            CableRouter.End at = CablePlacer.endAt(level, pos, face, hit, eye, start, join, tier);
            if (at == null) {
                String why = portRefusal(level, pos, hit, eye);
                return why != null ? RoutePlacer.Click.refused(why) : RoutePlacer.Click.none(noEnd(level, pos));
            }
            // a machine's port: snapped to it and in its own colour (Baughn: it wasn't obvious that cables connect to machines)
            boolean fitting = at.dir() >= 0 && isFitting(level, pos, hit, eye);
            return new RoutePlacer.Click(at, join[0], at.dir() >= 0, isDevice(level, pos, hit, eye) || fitting, null);
        }

        /** A cable kind's port is the connector nearest the click of any kind's (tier -1), if it takes that one: on a
         *  face with power and signal edges, only the kind of the edge clicked near starts there; a power cable only
         *  of the device's voltage (tierFits). */
        @Override
        RoutePlacer.Click portStart(Level level, BlockPos pos, Direction face, Vec3 hit, Vec3 eye, int tier, KitSpec spec) {
            RoutePlacer.Click c = super.portStart(level, pos, face, hit, eye, tier, spec);
            if (c == null || c.at() == null) return c;
            RoutePlacer.Click any = endAt(level, pos, face, hit, eye, -1, null, true, false);
            if (any.at() == null || !RoutePlacer.sameSpot(any.at(), c.at())) return null;
            return tierFits(levelAt(level, pos, hit, eye), tier) ? c : null;
        }

        @Override
        RoutePlacer.Routed<List<CableRouter.Step>> route(RouteView view, int tier, KitSpec ks, CableRouter.End start, long[] startJoin,
                                                        List<CableRouter.End> wps, CableRouter.End end, long[] endJoin, long budgetMs) {
            CableSpec spec = (CableSpec) ks;   // (a cable kit's: KitSupply.spec)
            return CablePlacer.route(view, tier, spec, start, startJoin, wps, end, endJoin, budgetMs);
        }

        @Override
        String lay(Level level, int tier, KitSpec ks, RoutePlacer.Routed<List<CableRouter.Step>> r, long[] startJoin, long[] endJoin,
                   net.minecraft.world.entity.player.Player player) {
            CableSpec spec = (CableSpec) ks;   // (a cable kit's: KitSupply.spec)
            return CablePlacer.lay(level, tier, spec, r.path(), player);
        }

        @Override
        String lay(Level level, int tier, KitSpec ks, RoutePlacer.Routed<List<CableRouter.Step>> r, long[] startJoin, long[] endJoin,
                   net.minecraft.world.entity.player.Player player, CableRouter.End start, CableRouter.End end) {
            CableSpec spec = (CableSpec) ks;   // (a cable kit's: KitSupply.spec)
            return CablePlacer.lay(level, tier, spec, r.path(), player, List.of(start, end), joinPoints(r, startJoin, endJoin), r.legs());
        }

        @Override
        RoutePlacer.Routed<List<CableRouter.Step>> validate(ServerLevel level, net.minecraft.world.entity.player.Player player, RoutePlacer.Plan plan,
                                                           CableRouter.End end, long[] endJoin, RoutePlacer.Routed<List<CableRouter.Step>> r) {
            return validated(level, player, plan.tier, (CableSpec) plan.spec, plan.start, plan.startJoin, plan.waypoints, end, endJoin, r.raw());
        }

        @Override
        String layCheck(RoutePlacer.Routed<List<CableRouter.Step>> r, int tier, KitSpec ks) {
            CableSpec spec = (CableSpec) ks;   // (a cable kit's: KitSupply.spec)
            return Laying.checkAlone(tier, spec, r.path());
        }

        @Override
        List<int[]> boxes(RoutePlacer.Routed<List<CableRouter.Step>> r, int tier, KitSpec ks) {
            CableSpec spec = (CableSpec) ks;   // (a cable kit's: KitSupply.spec)
            List<BlockPos> at = new ArrayList<>();
            List<CablePart> parts = new ArrayList<>();
            parts(tier, spec, r.path(), at, parts);
            List<int[]> boxes = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                BlockPos bp = at.get(i);
                for (int[] b : parts.get(i).boxes())
                    boxes.add(new int[]{bp.getX() * 16 + b[0], bp.getY() * 16 + b[1], bp.getZ() * 16 + b[2], bp.getX() * 16 + b[3], bp.getY() * 16 + b[4],
                        bp.getZ() * 16 + b[5]});
            }
            return boxes;
        }

        @Override
        List<double[]> trace(RoutePlacer.Routed<List<CableRouter.Step>> r) {
            List<double[]> out = new ArrayList<>();
            for (CableRouter.Step st : r.path())   // (just off the face it lies on)
                out.add(new double[]{st.x(), st.y(), st.z(), CableRouter.DV[st.attach()][0] * -0.05, CableRouter.DV[st.attach()][1] * -0.05,
                    CableRouter.DV[st.attach()][2] * -0.05});
            return out;
        }

        @Override
        void writePath(List<CableRouter.Step> path, java.io.DataOutputStream out) throws java.io.IOException {
            RouteSync.writeSteps(path, out);
        }

        @Override
        List<CableRouter.Step> readPath(java.io.DataInputStream in) throws java.io.IOException {
            return RouteSync.readSteps(in);
        }

        @Override
        boolean endsAt(List<CableRouter.Step> path, CableRouter.End a, CableRouter.End b) {
            if (path.isEmpty()) return false;
            CableRouter.Step f = path.get(0), l = path.get(path.size() - 1);
            return f.x() == a.x() && f.y() == a.y() && f.z() == a.z() && l.x() == b.x() && l.y() == b.y() && l.z() == b.z();
        }

        @Override
        boolean repair(ServerPlayer player, ServerLevel level, BlockPos pos, Vec3 hit, Vec3 eye, KitSupply kit) {
            return CablePlacer.repair(player, level, pos, hit, eye, kit, kit.tier(), (CableSpec) kit.spec());
        }
    };

    /** Drop the player's route if it is a cable's (tests: mock players share one UUID). */
    public static void forget(UUID player) {
        RoutePlacer.forget(player, ROUTE);
    }

    /** The world for the cable router: the pipe router's obstacles, and full solid blocks to lay cables on. */
    public static CableRouter.Space space(Level level) {
        return space(RouteView.live(level));
    }

    /** ... read through a view of the world (live, or a snapshot for the preview thread). */
    public static CableRouter.Space space(RouteView view) {
        PipeRouter.Space blocked = RouteView.obstacles(view);
        return new CableRouter.Space() {
            @Override
            public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                return blocked.blocked(x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
                return CablePlacer.solid(view, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
                return RouteView.hard(view, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean bare(long x0, long y0, long z0, long x1, long y1, long z1) {
                return RouteView.bare(view, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean ground(long x0, long y0, long z0, long x1, long y1, long z1) {
                return Rests.enabled ? RouteView.ground(view, x0, y0, z0, x1, y1, z1) : CablePlacer.solid(view, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean support(long x0, long y0, long z0, long x1, long y1, long z1) {
                return Rests.enabled && RouteView.support(view, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean wires(long x0, long y0, long z0, long x1, long y1, long z1) {
                return RouteView.wires(view, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean filled(long x0, long y0, long z0, long x1, long y1, long z1) {
                return RouteView.filled(view, x0, y0, z0, x1, y1, z1);
            }
        };
    }

    /**
     * Does cable part c in the block at pos lie on a support all along (the voxel layer beyond its face plane under each of
     * its boxes solid)? Read live, not stored: a cable crossing air (routing phase 2) may be landed on later, or its
     * support mined out. A knuckle wraps an edge: supported.
     */
    public static boolean supported(Level level, BlockPos pos, CablePart c) {
        if (c.isKnuckle()) return true;
        RouteView view = RouteView.live(level);
        int n = CablePart.normalAxis(c.face);
        long[] o = {pos.getX() * 16L, pos.getY() * 16L, pos.getZ() * 16L};
        for (int[] b : c.boxes()) {
            long[] lo = {o[0] + b[0], o[1] + b[1], o[2] + b[2]}, hi = {o[0] + b[3], o[1] + b[4], o[2] + b[5]};
            if (c.face % 2 == 0) hi[n] = lo[n]--;
            else lo[n] = hi[n]++;
            if (!solid(view, lo[0], lo[1], lo[2], hi[0], hi[1], hi[2])) return false;
        }
        return true;
    }

    /**
     * Is every voxel of the box (world voxels) solid enough to lay a cable on: a full solid block, or inside the shape of
     * a decorative block (a stair's step, a slab), real or imitated by a voxel block (Mimic)?
     */
    static boolean solid(RouteView view, long x0, long y0, long z0, long x1, long y1, long z1) {
        for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
            for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++) {
                    BlockPos p = new BlockPos((int) bx, (int) by, (int) bz);
                    if (!view.loaded(p)) return false;
                    BlockState s = view.state(p);
                    RouteView.Kind kind = RouteView.kind(s);   // (the one classifier: RouteView.kind)
                    if (kind == RouteView.Kind.FULL) continue;
                    List<int[]> boxes = null;
                    if (kind == RouteView.Kind.MIMIC) boxes = Mimic.boxes(s, view.shapes(), p);
                    else if (kind == RouteView.Kind.VOXEL) {
                        RouteView.Voxels v = view.voxels(p);
                        if (v != null) boxes = v.hostBoxes();
                    }
                    if (boxes == null || boxes.isEmpty()) return false;
                    // every voxel of the box's part in this block inside one of the shape's boxes
                    int lx0 = (int) Math.max(0, x0 - bx * 16), ly0 = (int) Math.max(0, y0 - by * 16), lz0 = (int) Math.max(0, z0 - bz * 16);
                    int lx1 = (int) Math.min(16, x1 - bx * 16), ly1 = (int) Math.min(16, y1 - by * 16), lz1 = (int) Math.min(16, z1 - bz * 16);
                    for (int x = lx0; x < lx1; x++)
                        for (int y = ly0; y < ly1; y++)
                            for (int z = lz0; z < lz1; z++) {
                                boolean in = false;
                                for (int[] b : boxes) if (x >= b[0] && x < b[3] && y >= b[1] && y < b[4] && z >= b[2] && z < b[5]) { in = true; break; }
                                if (!in) return false;
                            }
                }
        return true;
    }

    /**
     * A cable route from start over the waypoints to end, each end maybe on an old cable (join point or null): free round
     * the joins (around), and through the old cable itself near them where it is the kit's own (JoinRun); a route that
     * runs inside the old cable there is cut where it leaves it, so no piece is laid over it (todo #516).
     */
    static RoutePlacer.Routed<List<CableRouter.Step>> route(RouteView view, int tier, CableSpec spec, CableRouter.End start, long[] startJoin,
                                                             List<CableRouter.End> wps, CableRouter.End end, long[] endJoin, long budgetMs) {
        return route(view, tier, spec, start, startJoin, wps, end, endJoin, budgetMs, null);
    }

    /** A search a caller puts in the place of the router's (a placement's: PlacementPreview.search): the whole route over
     *  s (with the joins), base (without) and the join points; null: the router's own. */
    interface Searcher {
        CableRouter.Result search(CableRouter.Space s, CableRouter.Space base, List<long[]> joins);
    }

    /** ... with searcher (null: none) for the route freed round its joins, the one the preview shows. */
    static RoutePlacer.Routed<List<CableRouter.Step>> route(RouteView view, int tier, CableSpec spec, CableRouter.End start, long[] startJoin,
                                                             List<CableRouter.End> wps, CableRouter.End end, long[] endJoin, long budgetMs, Searcher searcher) {
        JoinRun sj = startJoin == null ? null : JoinRun.cable(view, startJoin, start.attach(), tier, spec);
        JoinRun ej = endJoin == null ? null : JoinRun.cable(view, endJoin, end.attach(), tier, spec);
        boolean free = true, onFace = false;
        OwnLegs own = new OwnLegs(tier, spec, start, wps, end);
        RoutePlacer.Routed<List<CableRouter.Step>> crossed = null;
        RoutePlacer.Routed<List<CableRouter.Step>> r = route(view, tier, spec, start, startJoin, sj, wps, end, endJoin, ej, free, onFace, budgetMs, searcher, own, false);
        // (a route that came back onto or across the old cable away from its cut, as after a waypoint: the freed voxels
        // let it. Routed again without them, as before JoinRun, it goes round; through the free cube round the join
        // point it still can, and is refused rather than laid over the old cable or refused only by the click)
        // (one with a piece the lay would refuse over the old cable, as a riser inside a wide cable beside its line: routed
        // again with only runs on the old cable's own face free to run inside it. Each fault is tried once, so three
        // searches at most, and one for nearly every route)
        // (one that crosses itself, #687: again with its earlier legs in the way of its later ones, and what else OwnLegs
        // tries. None goes round: the route that crosses itself is the answer, and the preview and the lay say so. budgetMs
        // is each search's: on the server's thread 200 ms, so the three with joins can take 600 ms, and with the three for a
        // way round at most (OwnLegs.SEARCHES) 1.2 s; one of those that runs out of its time ends the tries)
        CablePart.Tier ti = tierOf(tier, spec);
        while (true) {
            boolean crosses = crosses(r, sj, ej, ti);
            if (!crosses && !overOld(view, r, tier, spec, startJoin, endJoin)) {
                if (r.error() != null && crossed == null) break;
                OwnLegs.Next next = r.error() != null ? own.none(r.error()) : own.next(r.raw(), r.path(), r.head());
                if (next == OwnLegs.Next.FINE) {
                    // (the lay is told of its legs by the gate's rule: only if one rests on an earlier one)
                    if (r.legs() != null && !(own.replay(r.raw()).ok() && own.over())) r = r.withLegs(null, r.head());
                    break;
                }
                if (crossed == null) crossed = r;
                if (next == OwnLegs.Next.NONE) return crossed;
            } else {
                if (crosses && free) free = false;
                else if (!onFace) onFace = true;
                else if (free) free = false;
                else return crossed != null ? crossed : new RoutePlacer.Routed<>("it crosses the cable it joins", 0, null);
                own.afresh();
            }
            r = route(view, tier, spec, start, startJoin, sj, wps, end, endJoin, ej, free, onFace, budgetMs, null, own, true);
        }
        // (to a fitting's pin in mid-air, which a cable reaches only along its line, within the air allowance like any
        // stretch: the wrench points it elsewhere)
        if (r.error() != null && !r.sentence() && end.attach() < 0 && end.dir() >= 0 && end.pin() && r.error().startsWith("no path;"))
            return new RoutePlacer.Routed<>(PIN_HINT, 0, null);
        return r;
    }

    /** The most steps a route may have (a full kit at one lattice step each: no route the router finds comes near it). */
    static final int MAX_ROUTE_STEPS = KitItem.MAX / CableRouter.LATTICE + 64;

    /**
     * The server's gate for a cable route (G1): the raw route (start to end through the waypoints, as searched, before
     * the cut at its joins) may be laid as it is, by this player, in the live world, now? Checked: its size (a full kit,
     * in creative too), every block it reaches loaded (none is loaded to check), the route replayed by the router's own
     * move rule (SurfaceRouter.replay: from the plan's start, through its waypoints, ending as the plan's end; with the
     * old run near a join freed as the router frees it, or not, as CablePlacer.route tries both; and where it breaks the
     * rule so, with its earlier legs in the world for its later ones, which may rest on them: OwnLegs), the cut at its joins
     * and the crossing check, the player allowed to build in each block it lays in. The route to lay, its length
     * recomputed from it (the kit's charge), or why not. The clicked route from the client (G4) and the server's own both
     * pass here; laying then checks each piece against what the blocks use (Laying.check, VoxelNode.canAddRouted).
     */
    static RoutePlacer.Routed<List<CableRouter.Step>> validated(ServerLevel level, net.minecraft.world.entity.player.Player player, int tier, CableSpec spec,
                                                                CableRouter.End start, long[] startJoin, List<CableRouter.End> wps, CableRouter.End end,
                                                                long[] endJoin, List<CableRouter.Step> raw) {
        if (raw == null || raw.isEmpty()) return new RoutePlacer.Routed<>(TR_NO_ROUTE, 0, null);
        if (raw.size() > MAX_ROUTE_STEPS || new CableRouter.Result(raw, null).lengthLong() > KitItem.MAX) return new RoutePlacer.Routed<>(TR_TOO_LONG, 0, null);
        // (every block within a block of a step, along each run: what the replay's queries reach)
        for (int i = 0; i < raw.size(); i++) {
            CableRouter.Step a = raw.get(i), b = raw.get(i == 0 ? 0 : i - 1);
            long x0 = Math.floorDiv(Math.min(a.x(), b.x()), 16) - 1, x1 = Math.floorDiv(Math.max(a.x(), b.x()), 16) + 1;
            long y0 = Math.floorDiv(Math.min(a.y(), b.y()), 16) - 1, y1 = Math.floorDiv(Math.max(a.y(), b.y()), 16) + 1;
            long z0 = Math.floorDiv(Math.min(a.z(), b.z()), 16) - 1, z1 = Math.floorDiv(Math.max(a.z(), b.z()), 16) + 1;
            for (long x = x0; x <= x1; x++)
                for (long y = y0; y <= y1; y++)
                    for (long z = z0; z <= z1; z++)
                        if (!level.isLoaded(new BlockPos((int) x, (int) y, (int) z))) return new RoutePlacer.Routed<>(TR_NOT_LOADED, 0, null);
        }
        RouteView view = RouteView.live(level);
        JoinRun sj = startJoin == null ? null : JoinRun.cable(view, startJoin, start.attach(), tier, spec);
        JoinRun ej = endJoin == null ? null : JoinRun.cable(view, endJoin, end.attach(), tier, spec);
        CablePart.Tier t = tierOf(tier, spec);
        RoutePlacer.Routed<List<CableRouter.Step>> ok = null;
        String why = null;
        for (boolean free : new boolean[]{true, false}) {
            OwnLegs own = new OwnLegs(tier, spec, start, wps, end).in(own(view, v -> joinSpace(v, sj, ej, startJoin, endJoin, free)));
            SurfaceRouter.Replay rp = own.replay(raw);
            if (!rp.ok()) {
                if (why == null) why = rp.violation();
                continue;
            }
            List<CableRouter.Step> steps = raw;
            if (sj != null) steps = sj.trimStepsHead(steps);
            long head = steps == null ? 0 : length(raw) - length(steps);
            if (ej != null && steps != null) steps = ej.trimStepsTail(steps);
            if (steps == null) return RoutePlacer.Routed.said(RoutePlacer.INSIDE);
            long[] from = startJoin == null ? null : new long[]{steps.get(0).x(), steps.get(0).y(), steps.get(0).z()};
            CableRouter.Step last = steps.get(steps.size() - 1);
            long[] to = endJoin == null ? null : new long[]{last.x(), last.y(), last.z()};
            RoutePlacer.Routed<List<CableRouter.Step>> r = new RoutePlacer.Routed<>(null, new CableRouter.Result(steps, null).length(), steps, from, to).withRaw(raw);
            if (own.over()) r = r.withLegs(own.ends(head), head);
            if (crosses(r, sj, ej, t) || overOld(view, r, tier, spec, startJoin, endJoin)) {
                if (why == null) why = "it crosses the cable it joins";
                continue;
            }
            ok = r;
            break;
        }
        if (ok == null) return new RoutePlacer.Routed<>(mods.eln.i18n.I18N.tr("the route doesn't fit there now (%1$)", why), 0, null);
        // (the player may build in every block it lays in: spawn protection, claims, adventure mode)
        for (CableRouter.Piece pc : CableRouter.pieces(ok.path(), t.width(), t.height())) {
            BlockPos bp = new BlockPos((int) pc.bx(), (int) pc.by(), (int) pc.bz());
            if (player != null && (!player.mayBuild() || !level.mayInteract(player, bp)))
                return new RoutePlacer.Routed<>(mods.eln.i18n.I18N.tr("you may not build at %1$", bp.toShortString()), 0, null);
        }
        return ok;
    }

    /** validated for GameTests: why the raw route may not be laid, or "ok <length>". */
    public static String validatedForTests(ServerLevel level, net.minecraft.world.entity.player.Player player, int tier, CableRouter.End start,
                                           List<CableRouter.End> wps, CableRouter.End end, List<CableRouter.Step> raw) {
        var r = validated(level, player, tier, null, start, null, wps, end, null, raw);
        return r.error() != null ? r.error() : "ok " + r.length();
    }

    /** Laying.check of one cable piece at pos for GameTests: joins null for the old check, else the strict one. */
    public static String layCheckForTests(Level level, BlockPos pos, CablePart part, List<long[]> joins) {
        return Laying.check(level, List.of(pos), List.of(part), joins);
    }

    static final String TR_NO_ROUTE = mods.eln.i18n.I18N.tr("no route");
    static final String TR_TOO_LONG = mods.eln.i18n.I18N.tr("the route is longer than a full kit");
    static final String TR_NOT_LOADED = mods.eln.i18n.I18N.tr("part of the route isn't loaded");

    /** A route to a fitting's pin that found no path, in place of the router's reason: and how to point the pin elsewhere
     *  (plan #653). Short: the kit's note is cut past about 60 characters. */
    static final String PIN_HINT = mods.eln.i18n.I18N.tr("pin out of reach; the wrench turns it");

    /** The points at which a route may meet old cables when it is laid: its joins as clicked, and where it was cut. */
    private static List<long[]> joinPoints(RoutePlacer.Routed<?> r, long[] startJoin, long[] endJoin) {
        List<long[]> joins = new ArrayList<>();
        for (long[] j : new long[][]{r.startJoin(), r.endJoin(), startJoin, endJoin}) if (j != null) joins.add(j);
        return joins;
    }

    /** Does a route found come back onto or across the old cable at either join away from its cut (JoinRun.crosses)? */
    private static boolean crosses(RoutePlacer.Routed<List<CableRouter.Step>> r, JoinRun sj, JoinRun ej, CablePart.Tier t) {
        if (r.error() != null || sj == null && ej == null) return false;
        List<long[]> pts = new ArrayList<>();
        List<Integer> attach = new ArrayList<>();
        for (CableRouter.Step st : r.path()) {
            pts.add(new long[]{st.x(), st.y(), st.z()});
            attach.add(st.attach());
        }
        int lo = t.width() / 2, hi = t.width() - lo;
        boolean s = sj != null, e = ej != null;
        return s && sj.crosses(pts, attach, s, e, lo, hi, t.height()) || e && ej.crosses(pts, attach, s, e, lo, hi, t.height());
    }

    /**
     * Would the lay refuse a piece of the route for lying over an old cable near its joins (VoxelNode.mayMeet, the lay's own
     * rule, on the pieces the lay would make)? The router can't ask it: what a piece touches is known once the route is cut
     * into pieces. Away from the joins it goes through no cable anyway.
     */
    private static boolean overOld(RouteView view, RoutePlacer.Routed<List<CableRouter.Step>> r, int tier, CableSpec spec, long[] startJoin, long[] endJoin) {
        if (r.error() != null || startJoin == null && endJoin == null) return false;
        List<BlockPos> at = new ArrayList<>();
        List<CablePart> cps = new ArrayList<>();
        parts(tier, spec, r.path(), at, cps);
        List<long[]> joins = joinPoints(r, startJoin, endJoin);
        for (int i = 0; i < cps.size(); i++) {
            BlockPos b = at.get(i);
            boolean near = false;   // (the voxels a join frees lie within a block of it: around, JoinRun.REACH)
            for (long[] j : joins)
                near |= Math.abs(Math.floorDiv(j[0], 16) - b.getX()) <= 1 && Math.abs(Math.floorDiv(j[1], 16) - b.getY()) <= 1 && Math.abs(Math.floorDiv(j[2], 16) - b.getZ()) <= 1;
            if (!near) continue;
            CablePart c = cps.get(i);
            List<int[]> local = Laying.local(joins, b);
            for (VoxelPart q : view.parts(b)) {
                if (!(q instanceof CablePart o) || VoxelNode.mayMeet(o, c, local)) continue;
                for (int[] x : o.boxes()) for (int[] y : c.boxes()) if (VoxelNode.overlaps(x, y)) return true;
            }
        }
        return false;
    }

    /** One routing: free through the old cable near the joins (free) or not, only for runs on its face (onFace) or for all,
     *  cut where it leaves them; own: its earlier legs in its way (once own.on); again: not the first search. */
    private static RoutePlacer.Routed<List<CableRouter.Step>> route(RouteView view, int tier, CableSpec spec, CableRouter.End start, long[] startJoin,
                                                                     JoinRun sj, List<CableRouter.End> wps, CableRouter.End end, long[] endJoin,
                                                                     JoinRun ej, boolean free, boolean onFace, long budgetMs, Searcher searcher, OwnLegs own, boolean again) {
        CableRouter.Space s = joinSpace(view, sj, ej, startJoin, endJoin, free);
        if (onFace) s = onItsFace(view, s, sj, ej, start, startJoin, end, endJoin, free);
        own.in(own(view, v -> {
            CableRouter.Space j = joinSpace(v, sj, ej, startJoin, endJoin, free);
            return onFace ? onItsFace(v, j, sj, ej, start, startJoin, end, endJoin, free) : j;
        }));
        SurfaceRouter.Legs legs = own.on() ? own : null;
        CablePart.Tier t = tierOf(tier, spec);
        // (the placement's world cache, if the preview gave one: it holds the world without the joins, so the route's own
        // space is asked near them)
        RouteCache cache = view.cache();
        List<long[]> joins = new ArrayList<>();
        if (startJoin != null) joins.add(startJoin);
        if (endJoin != null) joins.add(endJoin);
        CableRouter.Result r = searcher == null ? null : searcher.search(s, space(view), joins);
        // (the first search with a placement's cache goes without the supports-only fallback, as the preview's time allows;
        // one after it, the time part spent, with it, as a click's: else the preview refused a route the server finds)
        if (r == null) r = SurfaceRouter.route(s, cache == null ? s : space(view), cache == null ? null : joins, RouteKind.cable("cable", t.width(), t.height()),
            start, wps, end, budgetMs, cache, null, cache == null || again, legs);
        if (r.error != null) return new RoutePlacer.Routed<>(r.error, 0, null);
        List<CableRouter.Step> steps = r.steps;
        if (sj != null && steps != null) steps = sj.trimStepsHead(steps);
        long head = steps == null ? 0 : length(r.steps) - length(steps);
        if (ej != null && steps != null) steps = ej.trimStepsTail(steps);
        if (steps == null) return RoutePlacer.Routed.said(RoutePlacer.INSIDE);
        long[] from = startJoin == null ? null : new long[]{steps.get(0).x(), steps.get(0).y(), steps.get(0).z()};
        CableRouter.Step last = steps.get(steps.size() - 1);
        long[] to = endJoin == null ? null : new long[]{last.x(), last.y(), last.z()};
        return new RoutePlacer.Routed<>(null, new CableRouter.Result(steps, null).length(), steps, from, to).withRaw(r.steps)
            .withLegs(legs == null || wps.isEmpty() ? null : own.ends(head), head);
    }

    private static long length(List<CableRouter.Step> steps) {
        return new CableRouter.Result(steps, null).lengthLong();
    }

    /** The world for a route's own earlier legs (OwnLegs) over view, read by the router as space makes it of one. */
    private static OwnLegs.World own(RouteView view, java.util.function.Function<RouteView, CableRouter.Space> space) {
        java.util.function.Function<BlockPos, Laying.Existing> at = OwnLegs.existing(view);
        return new OwnLegs.World() {
            @Override
            public Laying.Existing at(BlockPos p) {
                return at.apply(p);
            }

            @Override
            public CableRouter.Space with(java.util.Map<BlockPos, OwnLegs.Own> own) {
                return space.apply(RouteView.with(view, own));
            }
        };
    }

    /** The spaces a placement's search reads for a route from start (on a cable at startJoin, or null): {with the join
     *  (freed through the old cable near it and round the point, as route frees them), without it}. */
    static CableRouter.Space[] placementSpaces(RouteView view, int tier, CableSpec spec, CableRouter.End start, long[] startJoin) {
        CableRouter.Space base = space(view);
        if (startJoin == null) return new CableRouter.Space[]{base, base};
        return new CableRouter.Space[]{joinSpace(view, JoinRun.cable(view, startJoin, start.attach(), tier, spec), null, startJoin, null, true), base};
    }

    /** The world a route with joins reads (the one helper: route, validated, a placement's search): free through the old
     *  cables near the joins (free; sj, ej: their runs, or null) and round the join points. */
    static CableRouter.Space joinSpace(RouteView view, JoinRun sj, JoinRun ej, long[] startJoin, long[] endJoin, boolean free) {
        RouteView v = view;
        if (free && sj != null) v = sj.freeing(v);
        if (free && ej != null) v = ej.freeing(v);
        CableRouter.Space s = space(v);
        if (startJoin == null && endJoin == null) return s;
        // (what stays in the way near the joins: all but the cables joined there)
        java.util.Map<BlockPos, java.util.BitSet> joined = new java.util.HashMap<>();
        if (startJoin != null) joinedAt(view, startJoin, joined);
        if (endJoin != null) joinedAt(view, endJoin, joined);
        CableRouter.Space rest = space(RouteView.freeing(v, joined));
        if (startJoin != null) s = around(s, rest, startJoin);
        if (endJoin != null) s = around(s, rest, endJoin);
        return s;
    }

    /**
     * joinSpace's world s, but for a run on another face than a cable it joins that cable is in the way too (Space.on): such a
     * run seldom touches the cable's line, and then the lay refuses it (VoxelNode.mayMeet). Not always, so the router asks
     * this only once a route has failed (route).
     */
    private static CableRouter.Space onItsFace(RouteView view, CableRouter.Space s, JoinRun sj, JoinRun ej, CableRouter.End start, long[] startJoin,
                                               CableRouter.End end, long[] endJoin, boolean free) {
        CableRouter.Space[] on = new CableRouter.Space[7];   // (by face; 6: none)
        for (int f = 0; f <= 6; f++) {
            boolean a = startJoin != null && start.attach() == f, b = endJoin != null && end.attach() == f;
            on[f] = joinSpace(view, a ? sj : null, b ? ej : null, a ? startJoin : null, b ? endJoin : null, free);
        }
        return new BlockedOn(s, s, on);
    }

    /** World s, with what is in the way (blocked) taken from by; on(face): from on[face] (6: no face), or s itself. */
    private record BlockedOn(CableRouter.Space s, CableRouter.Space by, CableRouter.Space[] on) implements CableRouter.Space {
        @Override
        public CableRouter.Space on(int face) {
            return new BlockedOn(s, on[face < 0 ? 6 : face], on);
        }

        @Override
        public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
            return by.blocked(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
            return s.solid(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
            return s.hard(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean bare(long x0, long y0, long z0, long x1, long y1, long z1) {
            return s.bare(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean ground(long x0, long y0, long z0, long x1, long y1, long z1) {
            return s.ground(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean support(long x0, long y0, long z0, long x1, long y1, long z1) {
            return s.support(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean wires(long x0, long y0, long z0, long x1, long y1, long z1) {
            return s.wires(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean filled(long x0, long y0, long z0, long x1, long y1, long z1) {
            return s.filled(x0, y0, z0, x1, y1, z1);
        }
    }

    /** The voxels (by block, added to out) of the old cables a route may meet at join point p, by the lay's own rule:
     *  the pieces with p on their line (VoxelNode.joinedBy); not their pads, nor another cable beside them. */
    private static void joinedAt(RouteView view, long[] p, java.util.Map<BlockPos, java.util.BitSet> out) {
        for (long bx = Math.floorDiv(p[0] - 1, 16); bx <= Math.floorDiv(p[0], 16); bx++)
            for (long by = Math.floorDiv(p[1] - 1, 16); by <= Math.floorDiv(p[1], 16); by++)
                for (long bz = Math.floorDiv(p[2] - 1, 16); bz <= Math.floorDiv(p[2], 16); bz++) {
                    BlockPos b = new BlockPos((int) bx, (int) by, (int) bz);
                    int[] j = {(int) (p[0] - bx * 16), (int) (p[1] - by * 16), (int) (p[2] - bz * 16)};
                    for (VoxelPart q : view.parts(b))
                        if (q instanceof CablePart c && VoxelNode.joinedBy(c, j))
                            for (int[] x : c.boxes()) VoxelNode.fill(out.computeIfAbsent(b, k -> new java.util.BitSet(4096)), x);
                }
    }

    /** The cable parts a route's steps make, as the lay cuts them (pieces per block, knuckles at outer corners): parts and
     *  their blocks filled in route order; the pieces returned. */
    static List<CableRouter.Piece> parts(int tier, CableSpec spec, List<CableRouter.Step> steps, List<BlockPos> at, List<CablePart> parts) {
        CablePart.Tier t = tierOf(tier, spec);
        List<CableRouter.Piece> pieces = CableRouter.pieces(steps, t.width(), t.height());
        for (CableRouter.Piece pc : pieces) {
            parts.add(pc.face() < 0 ? CablePart.knuckle(tier, spec, pc.points()[0], pc.points()[1], pc.points()[2]) : new CablePart(tier, spec, pc.face(), pc.points()));
            at.add(new BlockPos((int) pc.bx(), (int) pc.by(), (int) pc.bz()));
        }
        return pieces;
    }

    /** What a lay stores on its pieces besides their points: the hung spans (hang2) and each piece's slice of the
     *  route's shape (shape, CableShape: what the piece is drawn as), in space (what's in the way). The tests' lays share
     *  it. */
    static void shapeParts(List<CablePart> cps, List<CableRouter.Piece> pieces, List<CableRouter.Step> steps, CableRouter.Space space, RouteKind kind) {
        CableHang.Laid hung = CableHang.laid(space, kind, steps);
        for (int i = 0; i < cps.size(); i++) if (!cps.get(i).isKnuckle()) cps.get(i).hang2 = CableHang.encode(pieces.get(i), hung.route(), hung.hangs());
        List<CableShape.Slice> slices;
        try {
            slices = CableShape.slices(CableShape.of(steps, kind.width(), kind.height(), hung.hangs(), space), pieces);
        } catch (RuntimeException e) {
            // (no shape: the pieces are drawn from their boxes, as before)
            mods.eln.Eln.LOG.warn("Electrical Age: no cable shape for a route of {} steps", steps.size(), e);
            return;
        }
        for (int i = 0; i < cps.size(); i++) {
            CableRouter.Piece pc = pieces.get(i);
            cps.get(i).shape = CableShape.encode(slices.get(i), pc.bx(), pc.by(), pc.bz());
        }
    }

    /** Free round a junction point (the new cable meets the old one there), a cube of 8 voxels. A route's own voxels may
     *  take there only what the lay lets it: the cable joined (rest: the world without it; all else, solid or another
     *  cable beside it, stays in the way: a route ran through a cable 2 or 4 voxels from the one joined, shown by the
     *  preview and refused by the click). Its clearance there gives way to all but solid blocks. Hard things and wires are the
     *  space's (no wires in the cube); filled never in it. */
    static CableRouter.Space around(CableRouter.Space s, CableRouter.Space rest, long[] p) {
        final int h = 4;
        PipeRouter.Space free = RouteView.freeAround(s, p, h), freeBare = RouteView.freeAround(s::bare, p, h);
        // (the cube's voxels worked out once: asked per query, each voxel of a voxel block recomputed that block's
        // shapes, and a route from a cable spent 100 ms over 43 steps on the server thread: Baughn's slow start)
        boolean[] solidIn = new boolean[8 * h * h * h], inWay = new boolean[8 * h * h * h];
        for (int x = 0; x < 2 * h; x++)
            for (int y = 0; y < 2 * h; y++)
                for (int z = 0; z < 2 * h; z++) {
                    long wx = p[0] - h + x, wy = p[1] - h + y, wz = p[2] - h + z;
                    int i = (x * 2 * h + y) * 2 * h + z;
                    solidIn[i] = s.solid(wx, wy, wz, wx + 1, wy + 1, wz + 1);
                    inWay[i] = solidIn[i] || rest.blocked(wx, wy, wz, wx + 1, wy + 1, wz + 1);
                }
        return new CableRouter.Space() {
            @Override
            public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                return free.blocked(x0, y0, z0, x1, y1, z1) || in(inWay, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean bare(long x0, long y0, long z0, long x1, long y1, long z1) {
                return freeBare.blocked(x0, y0, z0, x1, y1, z1) || in(solidIn, x0, y0, z0, x1, y1, z1);
            }

            /** Is one of the cube's voxels marked in cube in the box? */
            private boolean in(boolean[] cube, long x0, long y0, long z0, long x1, long y1, long z1) {
                long cx0 = Math.max(x0, p[0] - h), cx1 = Math.min(x1, p[0] + h), cy0 = Math.max(y0, p[1] - h), cy1 = Math.min(y1, p[1] + h),
                    cz0 = Math.max(z0, p[2] - h), cz1 = Math.min(z1, p[2] + h);
                for (long x = cx0; x < cx1; x++)
                    for (long y = cy0; y < cy1; y++)
                        for (long z = cz0; z < cz1; z++)
                            if (cube[(int) (((x - p[0] + h) * 2 * h + (y - p[1] + h)) * 2 * h + (z - p[2] + h))]) return true;
                return false;
            }

            @Override
            public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
                return s.solid(x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean ground(long x0, long y0, long z0, long x1, long y1, long z1) {
                return s.ground(x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean support(long x0, long y0, long z0, long x1, long y1, long z1) {
                return s.support(x0, y0, z0, x1, y1, z1);
            }

            // (hard things and wires as the space has them, but the old cable's wires in the cube round the junction:
            // the defaults took everything in the way for both, so a route from a cable kept an air run's clearance
            // from every pipe and part, and a placement's search took the floor at its aim for wires)
            @Override
            public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
                return s.hard(x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean wires(long x0, long y0, long z0, long x1, long y1, long z1) {
                if (x0 >= p[0] - h && x1 <= p[0] + h && y0 >= p[1] - h && y1 <= p[1] + h && z0 >= p[2] - h && z1 <= p[2] + h) return false;
                return s.wires(x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean filled(long x0, long y0, long z0, long x1, long y1, long z1) {
                // (a box reaching into the cube may hold room the cube freed: as blocked has it, not filled)
                if (x0 < p[0] + h && x1 > p[0] - h && y0 < p[1] + h && y1 > p[1] - h && z0 < p[2] + h && z1 > p[2] - h) return false;
                return s.filled(x0, y0, z0, x1, y1, z1);
            }
        };
    }

    /** Is the clicked thing a device (a machine's face, hosted in a voxel block or a block of its own)? */
    static boolean isDevice(Level level, BlockPos pos, Vec3 hit, Vec3 eye) {
        var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level));
        if (n == null) return false;
        if (!(n instanceof VoxelNode v)) return true;
        return v.aimed(eye, hit).element() >= 0;
    }

    /** Why a click is no end: on a machine, no connector on that edge (AdventurAgent: say so); else no place for one. */
    /** May a kit of tier b branch off a cable of tier a? The same tier, or both power cables (any voltage). */
    static boolean joins(int a, int b) {
        return a == b || CableSpec.power(a) && CableSpec.power(b);
    }

    public static String noEndForTests(Level level, BlockPos pos) {
        return noEnd(level, pos);
    }

    /** Drops a player's unfinished route (tests: mock players share one UUID, so a plan left over leaks into the next case). */
    public static void cancelForTests(UUID player) {
        forget(player);
    }

    public static String noEndForTests(Level level, BlockPos pos, Vec3 hit) {
        return noEnd(level, pos, hit, null);
    }

    /** The same, for a click at hit: a Lamp Socket still in Lamp Supply mode (as every socket ships) has no cable pin;
     *  it says how to give it one (AdventurAgent, the handbook play-through: "Not a place for a cable" told nothing). */
    static final String LAMP_SUPPLY = mods.eln.i18n.I18N.tr("Socket is set to wireless Lamp Supply");

    static String noEnd(Level level, BlockPos pos, Vec3 hit, Vec3 eye) {
        String why = portRefusal(level, pos, hit, eye);
        return why != null ? why : noEnd(level, pos);
    }

    /** The voltage level of the machine or device clicked (its descriptor's colour mark), or None if not known. */
    static mods.eln.misc.VoltageLevelColor levelAt(Level level, BlockPos pos, Vec3 hit, Vec3 eye) {
        var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level));
        if (n instanceof VoxelNode v && hit != null) {
            int el = v.aimed(eye, hit).element();
            var e = el < 0 ? null : v.getElement(el);
            return e == null ? mods.eln.misc.VoltageLevelColor.None : e.sixNodeElementDescriptor.voltageLevelColor;
        }
        if (n instanceof mods.eln.node.transparent.TransparentNode t && t.element != null) return t.element.transparentNodeDescriptor.voltageLevel();
        return mods.eln.misc.VoltageLevelColor.None;
    }

    /** May a power cable of tier take a terminal of a device at level? Of its own level (a 230V machine: 230V cable; a
     *  high-voltage one: 400V and 1kV); any power tier where the level says no voltage (neutral, a resistor, a
     *  transformer of two). Other tiers: their connectors decide (kindOn). */
    static boolean tierFits(mods.eln.misc.VoltageLevelColor level, int tier) {
        if (!CableSpec.power(tier)) return true;
        return switch (level) {
            case LowVoltage, MediumVoltage, HighVoltage, VeryHighVoltage -> mods.eln.misc.VoltageLevelColor.fromVoltage(CableSpec.volts(tier)) == level;
            default -> true;
        };
    }

    /** Why a cable can't take the port clicked at hit (a pin whose cable runs on, a socket in Lamp Supply mode), or null. */
    static String portRefusal(Level level, BlockPos pos, Vec3 hit, Vec3 eye) {
        var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level));
        if (n instanceof VoxelNode v && hit != null) {
            int pi = v.met(eye, hit).what().part();
            if (pi >= 0 && v.parts.get(pi) instanceof SignalFitting f && f.pinned() && v.pinCable(f) != null) return PIN_TAKEN;
            int el = v.aimed(eye, hit).element();
            if (el >= 0 && v.sideElementList[el] instanceof mods.eln.sixnode.lampsocket.LampSocketElement ls && ls.poweredByLampSupply())
                return LAMP_SUPPLY;
        } else if (n instanceof mods.eln.node.six.SixNode six)   // (a socket in an old six-node block)
            for (var e : six.sideElementList)
                if (e instanceof mods.eln.sixnode.lampsocket.LampSocketElement ls && ls.poweredByLampSupply()) return LAMP_SUPPLY;
        return null;
    }

    static String noEnd(Level level, BlockPos pos) {
        var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level));
        if (n instanceof mods.eln.node.transparent.TransparentNode t && t.element instanceof mods.eln.gridnode.electricalpole.ElectricalPoleElement pole
            && !pole.hasTransformer())
            return mods.eln.i18n.I18N.tr("Pole needs a Pole Transformer");
        return n != null && !(n instanceof VoxelNode) ? mods.eln.i18n.I18N.tr("No cable port on that face") : mods.eln.i18n.I18N.tr("Not a place for a cable");
    }

    /** A click as a routing end: on a device, its face's nearest edge; on a cable, a point of it; else a point on the
     *  face clicked. join (out) gets the junction point for a cable. */
    static CableRouter.End endAt(Level level, BlockPos pos, Direction face, Vec3 hit, boolean start, long[][] join) {
        return endAt(level, pos, face, hit, null, start, join, -1);
    }

    /** The same for a kit of that tier (-1: any): a device off centre ends at its nearest pin of the kit's kind. What
     *  is clicked: VoxelPick, by the line of sight from eye (null: the point hit alone); where on it (the pin, the
     *  branch point): nearest where that line met it (VoxelPick.Met), not the hit, which may be on another part's outline. */
    static CableRouter.End endAt(Level level, BlockPos pos, Direction face, Vec3 hit, Vec3 eye, boolean start, long[][] join, int tier) {
        var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level));
        double hx = hit.x - pos.getX(), hy = hit.y - pos.getY(), hz = hit.z - pos.getZ();
        if (n instanceof VoxelNode v) {
            // a device hosted here: the edge of its face nearest the click that has a connector (a trimmer has one, on
            // its front); the cable comes from the next block, on the same face plane, and ends at that edge's midpoint
            // (its port)
            VoxelPick.Met met = v.met(eye, hit);
            int el = met.what().element(), idx = met.what().part();
            if (el >= 0) return deviceEnd(v, pos, el, new double[]{met.x(), met.y(), met.z()}, start, tier);
            // a fitting with a signal (a control or pressure valve, a pipe sensor; AdventurAgent: clicking its actuator or
            // dial was "not a place for a cable"): its pin (plan #653)
            if (idx >= 0 && v.parts.get(idx) instanceof SignalFitting f && f.hasSignal()) return fittingEnd(v, pos, idx, start, tier, join);
            if (idx >= 0 && v.parts.get(idx) instanceof CablePart clicked && !clicked.isKnuckle()) {
                CableRouter.End b = branchEnd(level, pos, v.parts, clicked, met, tier, join);
                if (b != null || !Rests.enabled) return b;
            }
            // a support a cable may rest on (a pipe; a cable it doesn't branch from): its grown face nearest the click
            if (idx >= 0 && Rests.enabled && Rests.support(v.parts.get(idx), v.hostBoxes())) {
                CableRouter.End r = restEnd(pos, v.parts.get(idx), new double[]{hx * 16, hy * 16, hz * 16}, face.get3DDataValue());
                if (r != null) return r;
            }
            if (v.host != null) return surface(pos, face, hx, hy, hz);   // (the imitated stair's surface)
            return null;
        }
        if (n != null) {
            // a device: the edge of the clicked face nearest the click that has a connector (a click high on a face whose
            // connector is at the floor still finds it, AdventurAgent); the cable lies in the block in front, against the
            // face beyond that edge, and meets the device there (EA's edge rule)
            int f = face.get3DDataValue();
            int fa = CableRouter.axis(f);
            double[] h = {hx, hy, hz};
            var side = mods.eln.misc.Direction.fromEnumFacing(face);
            int edge = -1;
            double bd = Double.MAX_VALUE;
            for (int g = 0; g < 6; g++) {
                if (CableRouter.axis(g) == fa) continue;
                int m = n.getSideConnectionMask(side, side.getLRDUGoingTo(mods.eln.misc.Direction.fromEnumFacing(Direction.from3DDataValue(g))));
                // (a connector of the kit's kind: an LV kit laid to a heater's thermal back said "Laid" and carried
                // nothing, AdventurAgent's handbook replay)
                if (m == 0 || !kindOn(n, side, g, m, tier)) continue;
                double d = g % 2 == 0 ? h[CableRouter.axis(g)] : 1 - h[CableRouter.axis(g)];
                if (d < bd) {
                    bd = d;
                    edge = g;
                }
            }
            // (no connector on any edge of that face, as the steam turbine's flanks: not an end, AdventurAgent)
            if (edge < 0) return null;
            long[] p = new long[3];
            long[] base = {pos.getX() * 16L, pos.getY() * 16L, pos.getZ() * 16L};
            p[fa] = base[fa] + (f % 2 == 0 ? 0 : 16);
            int ga = CableRouter.axis(edge);
            p[ga] = base[ga] + (edge % 2 == 0 ? 0 : 16);
            int w = 3 - fa - ga;
            p[w] = base[w] + 8;   // (the middle of the edge: the connector's centre, where a terminal plate's lug sits, Baughn)
            // an edge with several pins (FacePins: the servo drive's flanks): the pin of the kit's kind nearest the click,
            // a quarter block either side of the middle (AdventurAgent: a bus kit always ended at the middle pin)
            if (n instanceof mods.eln.node.FacePins fp) {
                double best = Double.MAX_VALUE;
                for (var pin : fp.facePins(side)) {
                    if (side.applyLRDU(pin.lrdu()).toEnumFacing().get3DDataValue() != edge) continue;
                    if (!DevicePlacer.fits(pin.mask(), tier)) continue;
                    int at = facePinAt(face, w, pin.leftward());
                    double d = Math.abs(at - h[w] * 16);
                    if (d < best) {
                        best = d;
                        p[w] = base[w] + at;
                    }
                }
            }
            return new CableRouter.End(p[0], p[1], p[2], edge, start ? f : CableRouter.reverse(f));
        }
        CableRouter.End snapped = snapToPort(level, pos, face, hx, hy, hz, start, join, tier);
        if (snapped != null) return snapped;
        return surface(pos, face, hx, hy, hz);
    }

    /** Where along axis w (block voxels) a face pin leftward of the middle of its edge sits on face (left as seen facing
     *  the face from outside). */
    static int facePinAt(Direction face, int w, int leftward) {
        int lw = w == 0 ? -face.getStepZ() : w == 2 ? face.getStepX() : 0;
        return 8 + leftward * lw;
    }

    /** A branch from a cable in the block at pos (parts: the block's), clicked (met) on clicked: the point nearest the
     *  click on a cable of the kit's tier there (join: out), or null. Server (endAt) and client (localEnd) alike. */
    static CableRouter.End branchEnd(Level level, BlockPos pos, List<VoxelPart> parts, CablePart clicked, VoxelPick.Met met, int tier, long[][] join) {
        // a branch of a cable of the kit's own tier: the clicked one, or the nearest such in the block
        // (AdventurAgent: a bus kit started on a signal cable crossing the cell began a separate bus, "Laid")
        List<CablePart> cands = new ArrayList<>();
        // (power cables of any voltage join each other: players know what they mean, Baughn 2026-11-12: a 230 V
        // kit couldn't branch off a 48 V cable; signal, bus and thermal stay apart)
        if (tier < 0 || joins(clicked.tier, tier)) cands.add(clicked);
        else for (VoxelPart vp : parts) if (vp instanceof CablePart o && !o.isKnuckle() && joins(o.tier, tier)) cands.add(o);
        // not a cable crossing the air: a branch from it would start its own air allowance afresh and could chain
        // past the 1.2-block limit (Baughn 2026-11-11)
        // (a cable resting on a support is held there too: a branch may start on it)
        cands.removeIf(c -> !supported(level, pos, c) && !(Rests.enabled && c.resting()));
        long[] best = null;
        int bestFace = -1;
        double bd = Double.MAX_VALUE;
        // (inside the block, never on its faces: a branch from a point on a face looked, from either block, like
        // a plain corner, and got no sleeve; AdventurAgent)
        for (CablePart c : cands)
        for (int a = 2; a <= 14; a += 2)
            for (int b = 2; b <= 14; b += 2) {
                int[] q = new int[3];
                int nx = CablePart.normalAxis(c.face);
                int[] o = VoxelGeometry.others(nx);
                q[nx] = c.points[nx];
                q[o[0]] = a;
                q[o[1]] = b;
                if (!c.passes(q[0], q[1], q[2])) continue;
                double d = sq(q[0] - met.x() * 16) + sq(q[1] - met.y() * 16) + sq(q[2] - met.z() * 16);
                if (d < bd) {
                    bd = d;
                    best = new long[]{pos.getX() * 16L + q[0], pos.getY() * 16L + q[1], pos.getZ() * 16L + q[2]};
                    bestFace = c.face;
                }
            }
        if (best == null) return null;
        join[0] = best;
        return new CableRouter.End(best[0], best[1], best[2], bestFace, -1);
    }

    /**
     * Client (router study G3): the end at a plain surface or a branch from the client's world alone, as endAt has it
     * there; null where the server's answer is needed (a device, a machine, a fitting, a surface near a machine whose
     * port it may snap to, nothing to end at). The server's answer replaces it when it comes (RouteSync.Aim).
     */
    public static CableRouter.End localEnd(Level level, BlockPos pos, Direction face, Vec3 hit, Vec3 eye, boolean start, long[][] join, int tier) {
        double hx = hit.x - pos.getX(), hy = hit.y - pos.getY(), hz = hit.z - pos.getZ();
        if (level.getBlockEntity(pos) instanceof VoxelNodeEntity e) {
            VoxelPick.Met met = VoxelPick.meet(e.scene(), pos, eye, hit);
            int el = met.what().element(), idx = met.what().part();
            List<VoxelPart> parts = e.parts();
            if (el >= 0 || idx >= parts.size()) return null;
            if (idx >= 0 && parts.get(idx) instanceof CablePart clicked && !clicked.isKnuckle()) return branchEnd(level, pos, parts, clicked, met, tier, join);
            if (idx >= 0) return null;
            return e.host() != null ? surface(pos, face, hx, hy, hz) : null;
        }
        if (level.getBlockState(pos).getBlock() instanceof mods.eln.node.NodeBlock) return null;
        // (a machine or device beside the cable's block, near the click: the server may snap the end to its port, snapToPort)
        for (Near near : nearPorts(pos, face, hx, hy, hz)) {
            BlockPos nb = near.at();
            if (!(level.getBlockState(nb).getBlock() instanceof mods.eln.node.NodeBlock)) continue;
            // (a voxel block: only a device on the same surface has a port there, as snapToPort reads it)
            if (level.getBlockEntity(nb) instanceof VoxelNodeEntity ve && !ve.hasElementAt(mods.eln.misc.Direction.fromEnumFacing(face.getOpposite()).getInt())) continue;
            return null;
        }
        return surface(pos, face, hx, hy, hz);
    }

    /**
     * The end at a fitting with a signal (SignalFitting, plan #653): its pin's tip, left straight out along the head or
     * reached arriving along it, for a kit its pin takes (a signal kit; a bus pin's, a field bus kit; any: tier -1); null
     * for another kit. An old pinless fitting: where its
     * pin will be (it gets it when a route laid there lays: lay), or the floor under it, as the old rule's cable
     * was laid, if it has no room for a pin or the kit isn't a signal kit.
     */
    static CableRouter.End fittingEnd(VoxelNode v, BlockPos pos, int idx, boolean start, int tier) {
        return fittingEnd(v, pos, idx, start, tier, new long[1][]);
    }

    /** GameTests: fittingEnd for a kit of tier (null: that kit has no end at the fitting's pin). */
    public static CableRouter.End fittingEndForTests(VoxelNode v, BlockPos pos, int idx, int tier) {
        return fittingEnd(v, pos, idx, true, tier);
    }

    /**
     * ... join (out) the junction point when its pin already has a cable whose far end is free (a stub left when the
     * block the rest of it lay in went: setblock, an explosion, a break): the end is then that end, the new cable
     * continuing it, arriving along the pin's line (a lab test: the stub on the pin left every route from the floor
     * searching to its limit). A pin whose cable runs on elsewhere: no end (noEnd says why).
     */
    static CableRouter.End fittingEnd(VoxelNode v, BlockPos pos, int idx, boolean start, int tier, long[][] join) {
        SignalFitting f = (SignalFitting) v.parts.get(idx);
        // (a kit its pin takes: a signal kit, or for a bus pin a field bus kit; an old pinless fitting is a signal one)
        boolean signal = DevicePlacer.fits(f.pinMask(), tier);
        if (signal && f.pinned()) {
            Object[] w = v.pinCable(f);
            if (w != null) {
                VoxelNode cn = (VoxelNode) w[0];
                CablePart c = (CablePart) w[1];
                int far = v.farEnd(f, cn, c);
                if (far < 0) return null;
                int[] e = c.ends()[far];
                long[] p = {cn.coordonate.x * 16L + e[0], cn.coordonate.y * 16L + e[1], cn.coordonate.z * 16L + e[2]};
                join[0] = p;
                int toward = f.head() ^ 1;   // (along the pin's line, toward its tip)
                return new CableRouter.End(p[0], p[1], p[2], c.face, start ? f.head() : toward, true);
            }
        }
        int way = f.pinned() ? f.head() : signal ? v.pinWay(idx) : -1;
        if (way < 0) return f.pinned() ? null : new CableRouter.End(pos.getX() * 16L + f.x(), pos.getY() * 16L, pos.getZ() * 16L + f.z(), 0, -1);
        if (!signal) return null;
        int[] tip = f.pinToward(way)[0];
        // (no face either way: the route may lie on any face there; an end has no direction, Baughn 2026-11-30)
        // (an old fitting: which one and its way go with the end, for the lay to give it its pin)
        CableRouter.Fit fit = f.pinned() ? null : new CableRouter.Fit(pos.asLong(), ((VoxelPart) f).id, way);
        return new CableRouter.End(pos.getX() * 16L + tip[0], pos.getY() * 16L + tip[1], pos.getZ() * 16L + tip[2], -1,
            start ? way : CableRouter.reverse(way), true, fit);
    }

    /** A kit clicked on a fitting whose pin's cable runs on elsewhere (route from that cable instead). */
    static final String PIN_TAKEN = mods.eln.i18n.I18N.tr("Pin already connected");

    /** What a signal kit's laid route did to an old fitting at its ends (lay): the player is told. */
    public static final String REWIRED = mods.eln.i18n.I18N.tr("Rewired to its pin: the old cable no longer drives it");


    /** Is the part aimed at a fitting with a signal (its pin a machine's port, for the preview's colour)? */
    static boolean isFitting(Level level, BlockPos pos, Vec3 hit, Vec3 eye) {
        var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level));
        if (!(n instanceof VoxelNode v)) return false;
        int i = v.aimed(eye, hit).part();
        return i >= 0 && v.parts.get(i) instanceof SignalFitting f && f.hasSignal();
    }

    /**
     * Has the machine's face side a connector of the kit's tier on edge g (mask m)? On a FacePins edge only its pins
     * count: such an edge takes no plain connection.
     */
    static boolean kindOn(mods.eln.node.NodeBase n, mods.eln.misc.Direction side, int g, int m, int tier) {
        if (n instanceof mods.eln.node.FacePins fp) {
            boolean pinned = false;
            for (var pin : fp.facePins(side)) {
                if (side.applyLRDU(pin.lrdu()).toEnumFacing().get3DDataValue() != g) continue;
                pinned = true;
                if (DevicePlacer.fits(pin.mask(), tier)) return true;
            }
            if (pinned) return false;
        }
        return DevicePlacer.fits(m, tier);
    }

    /** The end at the hosted device in slot el (0..5: centred on that face) of v: the edge of its face nearest the block-local
     *  point h that has a connector; null if it has none. */
    static CableRouter.End deviceEnd(VoxelNode v, BlockPos pos, int el, double[] h, boolean start) {
        return deviceEnd(v, pos, el, h, start, -1);
    }

    /** The same for a kit of that tier (-1: any). */
    public static CableRouter.End deviceEnd(VoxelNode v, BlockPos pos, int el, double[] h, boolean start, int tier) {
        if (el >= 6) {   // (a device placed off centre: its pins, the one nearest the click)
            var e = v.getElement(el);
            if (e == null) return null;
            VoxelNode.Pin best = null;
            double bd = Double.MAX_VALUE;
            for (VoxelNode.Pin p : VoxelNode.pins(e)) {
                // a pin of the kit's kind (AdventurAgent: a thermal kit ended at a thermal probe's signal pin)
                if (!DevicePlacer.fits(p.mask(), tier))
                    continue;
                double d = sq(p.tip()[0] - h[0] * 16) + sq(p.tip()[1] - h[1] * 16) + sq(p.tip()[2] - h[2] * 16);
                if (d < bd) {
                    bd = d;
                    best = p;
                }
            }
            if (best == null) return null;
            int f = e.side.toEnumFacing().get3DDataValue();
            return new CableRouter.End(pos.getX() * 16L + best.tip()[0], pos.getY() * 16L + best.tip()[1], pos.getZ() * 16L + best.tip()[2], f,
                start ? best.out() : CableRouter.reverse(best.out()), true);
        }
        var side = mods.eln.misc.Direction.fromInt(el);
        int f = side.toEnumFacing().get3DDataValue();
        int fa = CableRouter.axis(f);
        // an element with several terminals on an edge (edgePins: the three-channel logger, the Bus I/O Module, the
        // signal processor's bus pin): each is its own point along the edge, as VoxelNode.ends() puts them; the one of
        // the kit's kind nearest the click (AdventurAgent: a bus kit couldn't reach the processor's bus pin)
        var host = v.getElement(el);
        if (host != null && !host.edgePins().isEmpty()) {
            long[] best = null;
            int bestOut = -1;
            double bd = Double.MAX_VALUE;
            for (var lrdu : mods.eln.misc.LRDU.values()) {
                int dv = side.applyLRDU(lrdu).toEnumFacing().get3DDataValue();
                int[] c = {8, 8, 8};
                c[fa] = CablePart.plane(f);
                c[CableRouter.axis(dv)] = dv % 2 == 0 ? 0 : 16;
                List<int[]> points = new java.util.ArrayList<>();   // {x, y, z, mask}
                boolean pinned = false;
                for (var pin : host.edgePins()) {
                    if (pin.lrdu() != lrdu) continue;
                    pinned = true;
                    int along = side.applyLRDU(lrdu.left()).toEnumFacing().get3DDataValue();
                    int[] q = c.clone();
                    q[CableRouter.axis(along)] = 8 + (along % 2 == 0 ? -pin.offset() : pin.offset());
                    points.add(new int[]{q[0], q[1], q[2], pin.mask()});
                }
                if (!pinned) points.add(new int[]{c[0], c[1], c[2], host.getConnectionMask(lrdu)});
                for (int[] q : points) {
                    if (q[3] == 0 || !DevicePlacer.fits(q[3], tier)) continue;
                    double d = sq(q[0] - h[0] * 16) + sq(q[1] - h[1] * 16) + sq(q[2] - h[2] * 16);
                    if (d < bd) {
                        bd = d;
                        best = new long[]{pos.getX() * 16L + q[0], pos.getY() * 16L + q[1], pos.getZ() * 16L + q[2]};
                        bestOut = dv;
                    }
                }
            }
            if (best == null) return null;
            return new CableRouter.End(best[0], best[1], best[2], f, start ? bestOut : CableRouter.reverse(bestOut));
        }
        int edge = -1;
        double bd = Double.MAX_VALUE;
        for (int g = 0; g < 6; g++) {
            if (CableRouter.axis(g) == fa) continue;
            var out = mods.eln.misc.Direction.fromEnumFacing(Direction.from3DDataValue(g));
            int m = v.getSideConnectionMask(out, out.getLRDUGoingTo(side));
            if (m == 0 || !DevicePlacer.fits(m, tier)) continue;
            double d = g % 2 == 0 ? h[CableRouter.axis(g)] : 1 - h[CableRouter.axis(g)];
            if (d < bd) {
                bd = d;
                edge = g;
            }
        }
        if (edge < 0) return null;   // (no connector at all, as a wireless button)
        long[] base = {pos.getX() * 16L, pos.getY() * 16L, pos.getZ() * 16L};
        long[] p = {base[0] + 8, base[1] + 8, base[2] + 8};
        p[fa] = base[fa] + CablePart.plane(f);
        p[CableRouter.axis(edge)] = base[CableRouter.axis(edge)] + (edge % 2 == 0 ? 0 : 16);
        return new CableRouter.End(p[0], p[1], p[2], f, start ? edge : CableRouter.reverse(edge));
    }

    /**
     * A click on the surface within three quarters of a block of a machine beside it (so anywhere from the middle of the
     * next cell on), where the machine has a connector on that edge: the end goes to its port, as if the machine had
     * been clicked (AdventurAgent: a run laid from the floor next to a Signal Source stopped short of it, looked
     * connected and wasn't; Baughn: a cable must never look connected without being so). The machine is a transparent
     * node, or a six-node device on the same surface (hosted in a VoxelNode). Null if there's no such machine.
     */
    static CableRouter.End snapToPort(Level level, BlockPos pos, Direction face, double hx, double hy, double hz, boolean start, long[][] join, int tier) {
        CableRouter.End best = null;
        double bd = PORT_REACH;
        for (Near near : nearPorts(pos, face, hx, hy, hz)) {
            Direction d = near.d();
            double dist = near.dist();
            if (dist > bd) continue;
            BlockPos nb = near.at();
            var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(nb, level));
            if (n == null) continue;
            CableRouter.End e;
            if (n instanceof VoxelNode v) {
                // a device on the same surface: its edge toward the cable, if it has a connector there
                var side = mods.eln.misc.Direction.fromEnumFacing(face.getOpposite());
                if (v.sideElementList[side.getInt()] == null) continue;
                var out = mods.eln.misc.Direction.fromEnumFacing(d.getOpposite());
                if (v.getSideConnectionMask(out, out.getLRDUGoingTo(side)) == 0) continue;
                Vec3 hit = Vec3.atCenterOf(nb).add(-d.getStepX() * 0.47, -d.getStepY() * 0.47, -d.getStepZ() * 0.47)
                    .add(-face.getStepX() * 0.47, -face.getStepY() * 0.47, -face.getStepZ() * 0.47);
                e = deviceEnd(v, nb, side.getInt(), new double[]{hit.x - nb.getX(), hit.y - nb.getY(), hit.z - nb.getZ()}, start, tier);
                if (e == null || e.dir() < 0) continue;
            } else {
                // the machine's face toward the cable, low on the edge the cable lies along
                Vec3 hit = Vec3.atCenterOf(nb).add(-d.getStepX() * 0.5, -d.getStepY() * 0.5, -d.getStepZ() * 0.5)
                    .add(-face.getStepX() * 0.45, -face.getStepY() * 0.45, -face.getStepZ() * 0.45);
                e = endAt(level, nb, d.getOpposite(), hit, null, start, join, tier);
                if (e == null) continue;   // (no connector on that edge)
            }
            best = e;
            bd = dist;
        }
        return best;
    }

    /** How near (blocks) a click must be to a neighbour's edge for a port there to take the end (snapToPort). */
    static final double PORT_REACH = 0.75;

    /** A block beside the cable's block, toward d, the click dist (blocks) from that edge. */
    record Near(Direction d, BlockPos at, double dist) {}

    /** The blocks beside the cable's block (in front of face of pos) whose edge the click (hx, hy, hz in the block) is
     *  within PORT_REACH of: where snapToPort (the server: their nodes) and localEnd (the client: their states) look. */
    static List<Near> nearPorts(BlockPos pos, Direction face, double hx, double hy, double hz) {
        BlockPos cb = pos.relative(face);
        double[] h = {hx, hy, hz};
        List<Near> out = new ArrayList<>(4);
        for (Direction d : Direction.values()) {
            if (d.getAxis() == face.getAxis()) continue;
            int ax = d.getAxis().ordinal();
            double dist = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 - h[ax] : h[ax];
            if (dist <= PORT_REACH) out.add(new Near(d, cb.relative(d), dist));
        }
        return out;
    }

    /** A point on the surface clicked (a block's face, or a stair's step inside its block), the cable lying on it. */
    static CableRouter.End surface(BlockPos pos, Direction face, double hx, double hy, double hz) {
        int f = face.get3DDataValue();
        int fa = CableRouter.axis(f);
        double[] h = {hx, hy, hz};
        long[] base = {pos.getX() * 16L, pos.getY() * 16L, pos.getZ() * 16L};
        long[] p = new long[3];
        for (int a = 0; a < 3; a++) {
            long v = snapHit(base[a] / 16.0 + h[a]);
            p[a] = a == fa ? v : Math.max(base[a] + CableRouter.LATTICE, Math.min(base[a] + 16 - CableRouter.LATTICE, v));
        }
        return new CableRouter.End(p[0], p[1], p[2], CableRouter.reverse(f), -1);
    }

    /** The one snapping of a hit coordinate (blocks) to the lattice (world voxels): the click's hit and the aim's alike
     *  (surface; RouteSync.cell is its cell), so one crosshair spot is one end on both sides. */
    static long snapHit(double v) {
        return Math.round(v * 16 / CableRouter.LATTICE) * CableRouter.LATTICE;
    }

    /** The router's route (as searched, before any cut) from a to b on the live world, or null (GameTests). */
    public static List<CableRouter.Step> rawRouteForTests(Level level, int tier, CableRouter.End a, CableRouter.End b) {
        RoutePlacer.Routed<List<CableRouter.Step>> r = route(RouteView.live(level), tier, null, a, null, List.of(), b, null, PipeRouter.TIME_BUDGET_MS);
        return r.error() != null ? null : r.raw();
    }

    public static CableRouter.End endAtForTests(Level level, BlockPos pos, Direction face, Vec3 hit, boolean start, long[][] join) {
        return endAt(level, pos, face, hit, start, join);
    }

    public static CableRouter.End endAtForTests(Level level, BlockPos pos, Direction face, Vec3 hit, boolean start, long[][] join, int tier) {
        return endAt(level, pos, face, hit, null, start, join, tier);
    }

    /** ... as a real player's click, traced from eye. */
    public static CableRouter.End endAtForTests(Level level, BlockPos pos, Direction face, Vec3 hit, Vec3 eye, boolean start, long[][] join, int tier) {
        return endAt(level, pos, face, hit, eye, start, join, tier);
    }

    /**
     * A route end resting on a support part, clicked at met (block voxels) on the clicked face (3D value): on the face of
     * its grown box (Rests.grown) facing that way, else the one nearest the click, not one on the block's face (a rest there is held by nothing: Router.held), at the lattice point
     * nearest it, the cable lying against the support. Null if none.
     */
    static CableRouter.End restEnd(BlockPos pos, VoxelPart part, double[] met, int clicked) {
        int[] best = null;
        double bd = Double.MAX_VALUE;
        for (int[] b : part.boxes()) {
            double d = 0;
            for (int a = 0; a < 3; a++) d += sq(Math.max(0, Math.max(b[a] - met[a], met[a] - b[a + 3])));
            if (d < bd) {
                bd = d;
                best = b;
            }
        }
        if (best == null) return null;
        int[] g = Rests.grown(best);
        // (the face facing the way the click came from, the clicked face's; else the nearest the click)
        int face = -1;
        double fd = Double.MAX_VALUE;
        for (int f = 0; f < 6; f++) {
            int a = CableRouter.axis(f);
            int plane = f % 2 == 0 ? g[a] : g[a + 3];
            if (plane == 0 || plane == 16) continue;
            double d = f == clicked ? -1 : Math.abs(met[a] - plane);
            if (d < fd) {
                fd = d;
                face = f;
            }
        }
        if (face < 0) return null;
        int n = CableRouter.axis(face);
        long[] p = new long[3];
        long[] base = {pos.getX() * 16L, pos.getY() * 16L, pos.getZ() * 16L};
        for (int a = 0; a < 3; a++) {
            if (a == n) p[a] = base[a] + (face % 2 == 0 ? g[a] : g[a + 3]);
            else {   // (the lattice point nearest the click on the face; the box's middle if it is narrower than a step)
                int lo = g[a] + Math.floorMod(-g[a], 2), hi = g[a + 3] - Math.floorMod(g[a + 3], 2);
                int v = (int) Math.round(met[a] / 2) * 2;
                p[a] = base[a] + (lo > hi ? (g[a] + g[a + 3]) / 2 / 2 * 2 : Math.max(lo, Math.min(hi, v)));
            }
        }
        return new CableRouter.End(p[0], p[1], p[2], face ^ 1, -1);
    }

    /** A lattice coordinate inside the block (not on its edge). */
    static int snap(double v) {
        int s = (int) Math.round(v / CableRouter.LATTICE) * CableRouter.LATTICE;
        return Math.max(CableRouter.LATTICE, Math.min(16 - CableRouter.LATTICE, s));
    }

    static double sq(double v) {
        return v * v;
    }

    /** A cable kit used on a block face: start, extend or finish a route (RoutePlacer). Returns true if it handled the click. */
    public static boolean use(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, ItemStack kit, Vec3 hit) {
        return use(player, level, pos, face, KitSupply.of(kit), hit, player.isSecondaryUseActive());
    }

    /** The same, laid from a supply (a kit, or several taken as one); sneak: the click takes back a waypoint or cancels. */
    public static boolean use(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, KitSupply kit, Vec3 hit, boolean sneak) {
        return RoutePlacer.use(player, level, pos, face, kit, hit, sneak);
    }

    /**
     * Is the click a real one within reach: its point on or in the clicked block, and no further from the player's eyes
     * than they can reach (AdventurAgent: a click past reach, its point in mid-air, made a waypoint in the air and left a
     * riser stub)?
     */
    public static boolean reachable(net.minecraft.world.entity.player.Player p, BlockPos pos, Vec3 hit) {
        if (hit == null) return false;
        var box = new net.minecraft.world.phys.AABB(pos).inflate(0.01);
        // (the player's own reach, a little slack for the eye moving between client and server: the server takes a click
        // up to a block past it, which a client only sends with more reach than the server gives; AdventurAgent's clicks
        // past reach still laid with a block's slack)
        return box.contains(hit) && p.getEyePosition().distanceTo(hit) <= p.blockInteractionRange() + REACH_SLACK;
    }

    /** Blocks past the player's reach a click may be (client and server eyes differ by a tick's movement). */
    static final double REACH_SLACK = 0.25;

    /** The waypoints of the player's cable route (-1 if none). */
    public static int waypoints(UUID player) {
        RoutePlacer.Plan p = RoutePlacer.plan(player);
        return p == null || p.kind != ROUTE ? -1 : p.waypoints.size();
    }

    /** Is a cable route being laid by this player? */
    public static boolean active(UUID player) {
        return RoutePlacer.active(player, ROUTE);
    }

    /** How many blocks of burnt cable one repair click mends at most (the burnt run, followed from the clicked piece). */
    static final int REPAIR_MAX_BLOCKS = 512;

    /**
     * A kit clicked on a burnt cable of its kind mends the burnt run there, like a repair part on a machine (Baughn
     * 2026-11-11): every burnt piece joined to the clicked one through the blocks' faces, for the kit length they
     * hold. False if the click isn't on a burnt cable (the kit then routes as usual).
     */
    static boolean repair(ServerPlayer player, ServerLevel level, BlockPos pos, Vec3 hit, Vec3 eye, KitSupply kit, int tier, CableSpec spec) {
        if (!(level.getBlockEntity(pos) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode n)) return false;
        int idx = n.aimed(eye, hit).part();
        if (idx < 0 || !(n.parts.get(idx) instanceof CablePart c) || c.burnt == null) return false;
        if (c.tier != tier || spec != null && c.spec != null && spec.mm2() != c.spec.mm2()) {
            player.sendOverlayMessage(Component.literal(mods.eln.i18n.I18N.tr("Kit doesn't match burnt cable")));
            return true;
        }
        List<Object[]> run = burntRun(level, pos, n, c);
        int len = 0;
        for (Object[] r : run) len += ((CablePart) r[1]).isKnuckle() ? 0 : ((CablePart) r[1]).length();
        boolean creative = player.isCreative();
        if (!creative && kit.length() < len) {
            player.sendOverlayMessage(Component.literal(KitPreview.shortage(len, ROUTE.noun, kit.holder(), kit.length())));
            return true;
        }
        for (Object[] r : run) ((VoxelNode) r[0]).repairCable((CablePart) r[1]);
        if (!creative) {
            kit.take(len);
        }
        player.sendOverlayMessage(Component.literal(mods.eln.i18n.I18N.tr("Mended %1$ of cable", KitItem.blocksText(len))));
        return true;
    }

    /** The burnt pieces joined to c (same cable, through mirrored ports), as {node, piece} pairs, c's first. */
    static List<Object[]> burntRun(Level level, BlockPos pos, VoxelNode n, CablePart c) {
        List<Object[]> out = new ArrayList<>();
        java.util.Set<CablePart> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.ArrayDeque<Object[]> todo = new java.util.ArrayDeque<>();
        todo.add(new Object[]{n, c, pos});
        seen.add(c);
        java.util.Set<BlockPos> blocks = new java.util.HashSet<>();
        while (!todo.isEmpty()) {
            Object[] cur = todo.poll();
            VoxelNode cn = (VoxelNode) cur[0];
            CablePart cp = (CablePart) cur[1];
            BlockPos cpos = (BlockPos) cur[2];
            out.add(new Object[]{cn, cp});
            blocks.add(cpos);
            if (blocks.size() >= REPAIR_MAX_BLOCKS) break;
            // the same burnt conductor in this block
            for (VoxelPart q : cn.parts)
                if (q instanceof CablePart o && o.burnt != null && o.sameCable(cp) && !seen.contains(o) && touchesIn(o, cp)) {
                    seen.add(o);
                    todo.add(new Object[]{cn, o, cpos});
                }
            for (CablePart.Port p : cp.cablePorts()) {
                BlockPos np = cpos.relative(net.minecraft.core.Direction.from3DDataValue(p.face()));
                if (!(level.getBlockEntity(np) instanceof VoxelNodeEntity ne) || !(ne.getNode() instanceof VoxelNode nn)) continue;
                CablePart.Port m = p.mirrored();
                for (VoxelPart q : nn.parts)
                    if (q instanceof CablePart o && o.burnt != null && o.sameCable(cp) && !seen.contains(o) && o.cablePorts().contains(m)) {
                        seen.add(o);
                        todo.add(new Object[]{nn, o, np});
                    }
            }
        }
        return out;
    }

    /** Do two pieces in one block meet (an end of one on the other's line, or sharing a point)? */
    static boolean touchesIn(CablePart a, CablePart b) {
        return a.touches(b) || b.touches(a);
    }

    /** A tier's cross-section with a spec (power cables: by cross-section and insulation). */
    static CablePart.Tier tierOf(int tier, CableSpec spec) {
        return new CablePart(tier, spec, 0, new int[0]).tierInfo();
    }

    /** Route between two ends, each maybe joining an old cable (join point or null), and lay it as a kit's click does:
     *  with its join points, the only places it may join old cables (GameTests). Null if laid, else why not. */
    public static String routeAndLayJoinedForTests(Level level, int tier, CableRouter.End start, long[] startJoin, CableRouter.End end, long[] endJoin) {
        var r = route(RouteView.live(level), tier, null, start, startJoin, List.of(), end, endJoin, PipeRouter.TIME_BUDGET_MS);
        if (r.error() != null) return r.error();
        String e = lay(level, tier, null, r.path(), null, List.of(start, end), joinPoints(r, startJoin, endJoin), r.legs());
        return e == null ? null : NOT_LAID + e;
    }

    /** The route routeAndLayJoinedForTests would lay, asked of the server's gate (validated) and the lay's check but not laid:
     *  null if all take it, NOT_LAID and why if only the router does, else why there is no route. */
    public static String routeAndCheckJoinedForTests(ServerLevel level, int tier, CableRouter.End start, long[] startJoin, CableRouter.End end, long[] endJoin) {
        var r = route(RouteView.live(level), tier, null, start, startJoin, List.of(), end, endJoin, PipeRouter.TIME_BUDGET_MS);
        if (r.error() != null) return r.error();
        var gate = validated(level, null, tier, null, start, startJoin, List.of(), end, endJoin, r.raw());
        if (gate.error() != null) return NOT_LAID + gate.error();
        List<BlockPos> at = new ArrayList<>();
        List<CablePart> cps = new ArrayList<>();
        parts(tier, null, gate.path(), at, cps);
        List<VoxelPart> parts = new ArrayList<>(cps);
        Laying.restsFor(level, at, parts);
        String e = Laying.check(level, at, parts, joinPoints(gate, startJoin, endJoin));
        return e == null ? null : NOT_LAID + e;
    }

    /** How routeAndLayJoinedForTests begins its answer when the router found a route the lay then refused. */
    public static final String NOT_LAID = "routed, but not laid: ";

    /** Lay a route as a kit lays it, with these join points (none: an empty list), the only places it may join old cables
     *  (GameTests). Null if laid, else why not. */
    public static String layAsKitForTests(Level level, int tier, List<CableRouter.Step> steps, List<long[]> joins) {
        return lay(level, tier, null, steps, null, List.of(), joins);
    }

    /** Route between two ends with a kit of that tier, without laying (GameTests: how far a route reaches). */
    public static CableRouter.Result routeForTests(Level level, int tier, CableRouter.End start, CableRouter.End end) {
        CablePart.Tier t = tierOf(tier, null);
        return CableRouter.route(space(level), t.width(), t.height(), start, List.of(), end);
    }

    /** Route between two ends and lay it (GameTests). Null if done, else why not. */
    /**
     * Lab timing (elnlab routetime): an LV route between the tops of two blocks' columns on the live world, with and
     * without the air allowance, at the click's budget: result, length, milliseconds and expansions of each.
     */
    public static String routeTimeForTests(Level level, BlockPos a0, BlockPos b0) {
        // (on the tops of their columns: the surface at those x, z)
        var hm = net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
        BlockPos a = new BlockPos(a0.getX(), level.getHeight(hm, a0.getX(), a0.getZ()) - 1, a0.getZ());
        BlockPos b = new BlockPos(b0.getX(), level.getHeight(hm, b0.getX(), b0.getZ()) - 1, b0.getZ());
        CableRouter.End ea = new CableRouter.End(a.getX() * 16L + 8, (a.getY() + 1) * 16L, a.getZ() * 16L + 8, 0, -1);
        CableRouter.End eb = new CableRouter.End(b.getX() * 16L + 8, (b.getY() + 1) * 16L, b.getZ() * 16L + 8, 0, -1);
        StringBuilder sb = new StringBuilder(a.toShortString() + " -> " + b.toShortString() + ": ");
        for (boolean air : new boolean[]{false, true}) {
            RouteKind k = RouteKind.cable("cable", 2, 1);
            if (!air) k = k.withAir(RouteKind.NO_AIR);
            long t0 = System.nanoTime();
            var r = CableRouter.route(space(level), k, ea, List.of(), eb, PipeRouter.TIME_BUDGET_MS);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            sb.append(air ? " | air: " : "no air: ").append(r.error != null ? r.error : String.format("%.1f blocks", r.length() / 16.0))
                .append(", ").append(ms).append(" ms, ").append(Router.LAST_EXPANSIONS.get()).append(" expansions");
        }
        return sb.toString();
    }

    /**
     * `/elnlab routecompare`: an LV route between two blocks' tops (as routetime) by the router and by the router before
     * it (LegacySurfaceRouter, for removal), on the live world: their lengths, costs where known, times and expansions.
     */
    /**
     * `/elnlab routecompare` (lab only, op; the router before is for removal): the route between two columns' tops by the
     * router and the router before, over a snapshot taken now on the server thread and routed on a lab thread of its
     * own (both may take their whole budgets); done gets the line, on that thread.
     */
    public static void routeCompareForTests(Level level, BlockPos a0, BlockPos b0, java.util.function.Consumer<String> done) {
        var hm = net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
        BlockPos a = new BlockPos(a0.getX(), level.getHeight(hm, a0.getX(), a0.getZ()) - 1, a0.getZ());
        BlockPos b = new BlockPos(b0.getX(), level.getHeight(hm, b0.getX(), b0.getZ()) - 1, b0.getZ());
        CableRouter.End ea = new CableRouter.End(a.getX() * 16L + 8, (a.getY() + 1) * 16L, a.getZ() * 16L + 8, 0, -1);
        CableRouter.End eb = new CableRouter.End(b.getX() * 16L + 8, (b.getY() + 1) * 16L, b.getZ() * 16L + 8, 0, -1);
        RouteKind k = RouteKind.cable("cable", 2, 1);
        int m = CableRouter.MARGIN / 16 + 2;
        CableRouter.Space snap = space(RouteView.snapshot(level, Math.min(a.getX(), b.getX()) - m, Math.min(a.getY(), b.getY()) - m, Math.min(a.getZ(), b.getZ()) - m,
            Math.max(a.getX(), b.getX()) + m, Math.max(a.getY(), b.getY()) + m, Math.max(a.getZ(), b.getZ()) + m));
        Thread t = new Thread(() -> {
            long t0 = System.nanoTime();
            var n = CableRouter.route(snap, k, ea, List.of(), eb, KitPreview.PREVIEW_BUDGET_MS);
            long nMs = (System.nanoTime() - t0) / 1_000_000;
            int nExp = Router.LAST_EXPANSIONS.get();
            long cost = SurfaceRouter.LAST_COST.get();
            t0 = System.nanoTime();
            var o = LegacySurfaceRouter.route(snap, k, ea, List.of(), eb, KitPreview.PREVIEW_BUDGET_MS);
            long oMs = (System.nanoTime() - t0) / 1_000_000;
            done.accept(a.toShortString() + " -> " + b.toShortString() + ": router " + (n.error != null ? n.error : String.format("%.1f blocks, cost %d", n.length() / 16.0, cost))
                + ", " + nMs + " ms, " + nExp + " expansions | before " + (o.error != null ? o.error : String.format("%.1f blocks", o.length() / 16.0)) + ", " + oMs + " ms");
        }, "Electrical Age route compare (lab)");
        t.setDaemon(true);
        t.start();
    }

    public static String routeAndLayForTests(Level level, int tier, CableRouter.End start, CableRouter.End end) {
        CablePart.Tier t = tierOf(tier, null);   // (the preset's cross-section, as lay() lays it)
        var r = CableRouter.route(space(level), t.width(), t.height(), start, List.of(), end);
        if (r.error != null) return r.error;
        return lay(level, tier, null, r.steps, null, List.of(start, end));   // (an end aimed at an old fitting gives it its pin, as a kit's)
    }

    /** Lay a route: a cable part per block piece (and the knuckles); checked first, all or nothing. */
    public static String lay(Level level, int tier, List<CableRouter.Step> steps, net.minecraft.world.entity.player.Player player) {
        return lay(level, tier, null, steps, player);
    }

    public static String lay(Level level, int tier, CableSpec spec, List<CableRouter.Step> steps, net.minecraft.world.entity.player.Player player) {
        return lay(level, tier, spec, steps, player, List.of());
    }

    /**
     * ... and give the old fittings the ends were aimed at their pins (CableRouter.End.fit, plan #653: once the route is
     * laid, not before, so a live valve on old wiring stays on its old cable through a cancelled or failed route). Their
     * heads and pins are checked first against the block as it will be (the route's pieces in, the other fittings
     * turned: VoxelNode.pinsFit), and the lay refused if one has no room now. An end not aimed at an old fitting (a
     * floor, the old rule's floor end, another pin) never changes one.
     */
    public static String lay(Level level, int tier, CableSpec spec, List<CableRouter.Step> steps, net.minecraft.world.entity.player.Player player,
                             List<CableRouter.End> ends) {
        return lay(level, tier, spec, steps, player, ends, null);
    }

    /** ... joins: the route's join points (world voxels), the only places its pieces may meet old cables (a routed lay,
     *  checked strictly: Laying.check); null for the old check. */
    static String lay(Level level, int tier, CableSpec spec, List<CableRouter.Step> steps, net.minecraft.world.entity.player.Player player,
                      List<CableRouter.End> ends, List<long[]> joins) {
        return lay(level, tier, spec, steps, player, ends, joins, null);
    }

    /** ... legs: where the route's legs but the last end, if a later one rests on an earlier one (Routed.legs), or null. */
    static String lay(Level level, int tier, CableSpec spec, List<CableRouter.Step> steps, net.minecraft.world.entity.player.Player player,
                      List<CableRouter.End> ends, List<long[]> joins, double[] legs) {
        List<BlockPos> at = new ArrayList<>();
        List<CablePart> cps = new ArrayList<>();
        List<CableRouter.Piece> pieces = parts(tier, spec, steps, at, cps);
        // (how its spans across the air hang: worked out once, now, and stored on the pieces; CableHang)
        RouteKind kind = RouteKind.cable(tier, spec);
        List<VoxelPart> parts = new ArrayList<>(cps);
        // (what the later legs rest on of the earlier ones: they lie on it, nothing hangs through it)
        List<List<VoxelPart>> holders = legs == null || !Rests.enabled ? null : OwnLegs.holders(tier, spec, steps, pieces, at, cps, legs);
        RouteView view = RouteView.live(level);
        if (holders != null) {
            Laying.restsFor(level, at, parts, holders);
            view = OwnLegs.held(view, at, cps, holders);
        }
        shapeParts(cps, pieces, steps, space(view), kind);
        // (the lay these pieces are, and the route's own ends: what its record pass may join; VoxelNode.midRouteOk)
        CablePart.Lay lay = new CablePart.Lay(joins, cps);
        long[] s0 = {steps.get(0).x(), steps.get(0).y(), steps.get(0).z()};
        long[] s1 = {steps.get(steps.size() - 1).x(), steps.get(steps.size() - 1).y(), steps.get(steps.size() - 1).z()};
        for (int i = 0; i < cps.size(); i++) {
            CablePart c = cps.get(i);
            c.lay = lay;
            c.layEnds = 0;
            BlockPos b = at.get(i);
            int[][] e = c.isKnuckle() ? new int[][]{c.points, c.points} : c.ends();   // (a knuckle: its point, all its ports)
            for (int k = 0; k < 2; k++) {
                long x = b.getX() * 16L + e[k][0], y = b.getY() * 16L + e[k][1], z = b.getZ() * 16L + e[k][2];
                // (within a cable's thickness of the route's start or finish: a knuckle at a pin, a piece cut at a face)
                if (Math.max(Math.abs(x - s0[0]), Math.max(Math.abs(y - s0[1]), Math.abs(z - s0[2]))) <= 4
                    || Math.max(Math.abs(x - s1[0]), Math.max(Math.abs(y - s1[1]), Math.abs(z - s1[2]))) <= 4) c.layEnds |= c.isKnuckle() ? 0xff : 1 << k;
            }
        }
        try {
            String err = layPieces(level, tier, at, parts, ends, joins, player, holders);
            if (err == null) VoxelNode.keepApart(level, at, cps, lay);
            return err;
        } finally {
            for (CablePart c : cps) c.lay = null;
        }
    }

    /** The rest of lay: an old fitting's pin given, the pieces laid. */
    private static String layPieces(Level level, int tier, List<BlockPos> at, List<VoxelPart> parts, List<CableRouter.End> ends, List<long[]> joins,
                                    net.minecraft.world.entity.player.Player player, List<List<VoxelPart>> holders) {
        List<VoxelNode.PinChange> old = new ArrayList<>();
        for (CableRouter.End e : ends) {
            if (e == null || !e.pin() || e.fit() == null || !DevicePlacer.fits(VoxelNode.maskElectricalGate, tier)) continue;
            if (!(mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(BlockPos.of(e.fit().block()), level)) instanceof VoxelNode v)
                || !(v.partById(e.fit().part()) instanceof SignalFitting f) || !f.hasSignal())
                return mods.eln.i18n.I18N.tr("the fitting it ends at is gone");
            if (f.pinned()) {
                if (f.head() != e.fit().way()) return mods.eln.i18n.I18N.tr("its pin has no room there now");
                continue;
            }
            old.add(new VoxelNode.PinChange(v, f, e.fit().way()));
        }
        if (!old.isEmpty() && VoxelNode.pinsFit(old, at, parts) != null) return mods.eln.i18n.I18N.tr("its pin has no room there now");
        String err = Laying.lay(level, at, parts, List.of(), player, joins, holders);   // (all or nothing)
        if (err != null) return err;
        if (old.isEmpty()) return null;
        boolean given = VoxelNode.pinsFit(old, List.of(), List.of()) == null;   // (again: what was laid is in the blocks now)
        if (given) VoxelNode.applyPins(old);
        if (player instanceof net.minecraft.server.level.ServerPlayer sp) KitPreview.note(sp, given ? REWIRED : PIN_LOST);
        return null;
    }

    /** A route laid to an old fitting whose pin then had no room after all (it stays on its old cable; not expected:
     *  checked before laying). */
    static final String PIN_LOST = mods.eln.i18n.I18N.tr("Laid, but the fitting had no room for its pin: still on its old cable");
}
