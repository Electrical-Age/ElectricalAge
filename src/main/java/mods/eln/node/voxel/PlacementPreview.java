package mods.eln.node.voxel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * The cable preview's search per placement (Baughn 2026-12-01, option A: "there'll be time to run the search while the
 * player is changing their aim"): for the plan's open leg one SurfaceRouter.Placement, from the start or the last
 * waypoint (the legs before it routed once, when the waypoint count changes), kept across preview jobs and grown by the
 * preview's worker while it is idle. Aims it can't answer (a pin, an end near wires, joins, the aim at the last waypoint)
 * are routed as before. One preview worker per key uses it: the client's (ClientRoutePreview.KEY), or the server's for
 * a player (cable routes previewed by the server: KitPreview.CLIENT_PREVIEW off).
 */
final class PlacementPreview {
    private PlacementPreview() {
    }

    /** A player's placement search: for which plan and revision of its waypoints, the legs before the open one. */
    private record Entry(RoutePlacer.Plan plan, int revision, int width, int height, SurfaceRouter.Placement search, List<CableRouter.Step> fixed,
                         long epoch) {
    }

    private static final Map<UUID, Entry> ENTRIES = new java.util.concurrent.ConcurrentHashMap<>();

    static void forget(UUID player) {
        ENTRIES.remove(player);
    }

    /**
     * The whole route (start, waypoints, to; as searched) by the player's placement search, or null to route it as
     * before: over s (the world with the route's joins: freed round a start on a cable), base (without them: what the
     * cache holds) and near (the join points), the placement's world cache.
     */
    static CableRouter.Result search(UUID player, RoutePlacer.Plan plan, int revision, CableRouter.Space s, CableRouter.Space base, List<long[]> near,
                                     RouteCache cache, int tier, CableSpec spec, CableRouter.End start, List<CableRouter.End> wps, CableRouter.End to,
                                     long budgetMs, BooleanSupplier cancel) {
        Entry e = entryFor(player, plan, revision, s, base, near, cache, tier, spec, start, wps, budgetMs, cancel);
        if (e == null) return null;
        CableRouter.Result r = e.search.answer(to, SurfaceRouter.deadline(budgetMs), cancel);
        if (r == null || r.error != null) return r;
        List<CableRouter.Step> steps = r.steps;
        if (e.fixed != null) {
            steps = new ArrayList<>(e.fixed);
            steps.addAll(r.steps.subList(1, r.steps.size()));
            steps = CableRouter.simplify(steps);
        }
        return new CableRouter.Result(steps, null);
    }

    /**
     * Begin the player's placement search before any aim (the client's preview, as soon as a route starts or gets a
     * waypoint): its tree grows from the start while the player turns to aim, so a first aim near enough is answered
     * from it. view: the snapshot with the placement's world cache; a start on a cable: the world freed round its join
     * as the route's own search has it (CablePlacer.placementSpaces).
     */
    static void warm(UUID player, RoutePlacer.Plan plan, int revision, RouteView view, int tier, CableSpec spec, CableRouter.End start, List<CableRouter.End> wps,
                     long budgetMs, BooleanSupplier cancel) {
        if (view.cache() == null) return;
        CableRouter.Space[] sp = CablePlacer.placementSpaces(view, tier, spec, start, plan.startJoin);
        Entry e = entryFor(player, plan, revision, sp[0], sp[1], plan.startJoin == null ? null : List.of(plan.startJoin), view.cache(), tier, spec, start, wps,
            budgetMs, cancel);
        if (e != null) e.search.begin();
    }

    /** The player's entry for this plan and revision (made, or made again if the world changed near its fixed legs), its
     *  search reading s, base and near; null if none can be (no cache, the fixed legs don't route). */
    private static Entry entryFor(UUID player, RoutePlacer.Plan plan, int revision, CableRouter.Space space, CableRouter.Space base, List<long[]> near,
                                  RouteCache cache, int tier, CableSpec spec, CableRouter.End start, List<CableRouter.End> wps, long budgetMs,
                                  BooleanSupplier cancel) {
        if (cache == null) return null;
        CablePart.Tier t = CablePlacer.tierOf(tier, spec);
        Entry e = ENTRIES.get(player);
        // (the legs before the open one were routed over the world as it was: again if it changed near them)
        boolean refix = e != null && e.fixed != null && e.epoch != cache.epoch && changedNear(cache, e);
        if (e != null && !refix && e.epoch != cache.epoch) ENTRIES.replace(player, e, e = new Entry(e.plan, e.revision, e.width, e.height, e.search, e.fixed, cache.epoch));
        if (refix || e == null || e.plan != plan || e.revision != revision || e.width != t.width() || e.height != t.height()) {
            e = entry(plan, revision, space, base, near, cache, RouteKind.cable("cable", t.width(), t.height()), start, wps, budgetMs, cancel);
            if (e == null) return null;
            ENTRIES.put(player, e);
            // (the placement ended meanwhile, its entry forgotten on another thread: not brought back)
            if (!live(player, plan)) ENTRIES.remove(player, e);
        }
        e.search.setSpace(space, base, wps.isEmpty() ? near : null);   // (the open leg from a waypoint isn't on the join)
        return e;
    }

    /** The placement search for the plan's open leg, the legs before it routed now; null if they don't route. */
    private static Entry entry(RoutePlacer.Plan plan, int revision, CableRouter.Space space, CableRouter.Space base, List<long[]> near, RouteCache cache,
                               RouteKind kind, CableRouter.End start, List<CableRouter.End> wps, long budgetMs, BooleanSupplier cancel) {
        CablePart.Tier t = CablePlacer.tierOf(plan.tier, (CableSpec) plan.spec);
        if (wps.isEmpty()) {
            SurfaceRouter.Placement p = new SurfaceRouter.Placement(space, kind, cache, start, start.attach(), -1, 0, true);
            p.setSpace(space, base, near);
            return new Entry(plan, revision, t.width(), t.height(), p, null, cache.epoch);
        }
        CableRouter.End last = wps.get(wps.size() - 1);
        CableRouter.Result fixed = SurfaceRouter.route(space, base, near, kind, start, wps.subList(0, wps.size() - 1), last, budgetMs, cache, cancel, false);
        if (fixed.error != null) return null;
        List<CableRouter.Step> st = fixed.steps;
        CableRouter.Step end = st.get(st.size() - 1);
        int lastDir = st.size() >= 2 ? CableRouter.dirOf(st.get(st.size() - 2), end) : -1;
        SurfaceRouter.Placement search = new SurfaceRouter.Placement(space, kind, cache, new CableRouter.End(end.x(), end.y(), end.z(), end.attach(), -1),
            end.attach(), lastDir, SurfaceRouter.LAST_AIR.get(), false);
        search.legNo = wps.size() + 1;
        search.setSpace(space, base, null);   // (the open leg starts at the last waypoint, not on the join)
        return new Entry(plan, revision, t.width(), t.height(), search, st, cache.epoch);
    }

    /** Did the world change near the entry's fixed legs since they were routed (a dirty block within two blocks of a run
     *  of them; anything, if changes were missed)? */
    private static boolean changedNear(RouteCache cache, Entry e) {
        if (cache.epoch != e.epoch + 1 || cache.lastDirty == null) return true;
        List<CableRouter.Step> f = e.fixed;
        for (long b : cache.lastDirty) {
            long x = net.minecraft.core.BlockPos.getX(b) * 16L, y = net.minecraft.core.BlockPos.getY(b) * 16L, z = net.minecraft.core.BlockPos.getZ(b) * 16L;
            for (int i = 0; i < f.size(); i++) {
                CableRouter.Step p = f.get(i), q = f.get(Math.max(0, i - 1));
                if (x + 16 > Math.min(p.x(), q.x()) - NEAR && x < Math.max(p.x(), q.x()) + NEAR && y + 16 > Math.min(p.y(), q.y()) - NEAR
                    && y < Math.max(p.y(), q.y()) + NEAR && z + 16 > Math.min(p.z(), q.z()) - NEAR && z < Math.max(p.z(), q.z()) + NEAR) return true;
            }
        }
        return false;
    }

    /** How near (voxels) a changed block may change a fixed leg's moves: a block's answers, and a query's reach. */
    private static final int NEAR = 32;

    /** The states the player's placement search has taken (0: none). */
    static int states(UUID player) {
        Entry e = ENTRIES.get(player);
        return e == null ? 0 : e.search.states();
    }

    /** The player's placement search's stats (Placement.stats), for the route debug kit; "none" if it has none. */
    static String stats(UUID player) {
        Entry e = ENTRIES.get(player);
        return e == null ? "none" : e.search.stats();
    }

    /** Grow the player's placement search by a slice (the worker being idle), if it is of the plan live now; false if
     *  there is none or it can't grow. */
    static boolean grow(UUID player, RoutePlacer.Plan live, int revision) {
        return grow(player, live, revision, null);
    }

    /** ... leaning toward a point (the way the player looks: the client's; null: none). */
    static boolean grow(UUID player, RoutePlacer.Plan live, int revision, long[] toward) {
        return grow(player, live, revision, toward, GROW_MS);
    }

    /** ... a slice taking at most sliceMs. */
    static boolean grow(UUID player, RoutePlacer.Plan live, int revision, long[] toward, long sliceMs) {
        Entry e = ENTRIES.get(player);
        if (e == null || live == null || e.plan != live || e.revision != revision) return false;
        return e.search.grow(SurfaceRouter.Placement.GROW_SLICE, System.nanoTime() + sliceMs * 1_000_000, toward);
    }

    /** Is plan the live plan of this key (a player's on the server, the client's own: ClientRoutePreview.KEY)? */
    private static boolean live(UUID key, RoutePlacer.Plan plan) {
        return RoutePreviewDriver.isDriver(key) ? RoutePreviewDriver.planOf(key) == plan : RoutePlacer.plan(key) == plan;
    }

    /** At most this long per growth slice, so a new aim waits little behind it. */
    static final long GROW_MS = 50;
}
