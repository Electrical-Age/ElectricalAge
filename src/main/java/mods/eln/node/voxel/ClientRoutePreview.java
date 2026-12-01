package mods.eln.node.voxel;

import mods.eln.Eln;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.UUID;

/**
 * The cable route preview on the client (router study G4): the server's preview job (KitPreview.Job: the placement's
 * search, RouteCache, the router), run on the client's own worker over a snapshot of the client's world (RouteView
 * over what blocks publish, G2), for the client's copy of the plan and the end its aim resolves to (RouteSync, G3).
 * The answer (outline, line, the route as searched) is picked up on the client thread (latest) and drawn there; a click
 * sends the route of the answer for the aim clicked (clickBytes), which the server replays and lays (G1). Pipes and
 * tracks stay with the server's preview. Client thread, but for the worker; no client classes (client.RoutePreviewClient
 * draws).
 */
public final class ClientRoutePreview {
    private ClientRoutePreview() {
    }

    /** The key the client's placement search and world cache are kept under (PlacementPreview: in a single-player game
     *  the integrated server's players share those maps). */
    static final UUID KEY = new UUID(0x456c6563L, 0x436c69656e74L);

    /** What the preview shows: ok, its boxes, a machine's port, the line; for which plan, revision and aimed end;
     *  the route as searched (null: none to send); when the aim came and how long its snapshot and route took. */
    public record Shown(boolean ok, List<int[]> boxes, boolean port, String message, int plan, int revision, CableRouter.End aim,
                        List<CableRouter.Step> raw, long aimedNanos, long snapMs, long routeMs) {}

    private static volatile Shown latest;
    private static volatile boolean fresh;   // (latest not yet picked up)

    /** The answer not yet drawn, or null (once each). */
    public static Shown latest() {
        if (!fresh) return null;
        fresh = false;
        return latest;
    }

    private static void show(Shown s) {
        latest = s;
        fresh = true;
    }

    // the client's copy of the server's plan: one Plan object per server plan (its waypoints kept up to date), so the
    // placement's search and world cache last the placement
    private static int planId;
    private static volatile RoutePlacer.Plan plan;
    private static RouteCache cache;
    private static String lastKey;
    private static boolean active;

    /** The client's copy of the plan now (null: none). */
    static RoutePlacer.Plan current() {
        return plan;
    }

    private static RoutePlacer.Plan planFor(RouteSync.PlanState ps, Level level) {
        if (plan == null || planId != ps.id() || plan.tier != ps.tier() || !java.util.Objects.equals(plan.spec, ps.spec())) {
            plan = new RoutePlacer.Plan(RouteSync.kindOf(ps.kind()), ps.tier(), ps.spec(), ps.start(), ps.startJoin(), level.dimension());
            planId = ps.id();
            cache = new RouteCache();
            PlacementPreview.forget(KEY);
            snap = null;
        }
        if (!plan.waypoints.equals(ps.waypoints())) {
            plan.waypoints.clear();
            plan.waypoints.addAll(ps.waypoints());
        }
        return plan;
    }

    /** The preview is the client's now: a cable kit in hand, its plan active, of that kit. */
    static boolean ours(KitSupply kit, RouteSync.PlanState ps) {
        return KitPreview.CLIENT_PREVIEW && kit != null && ps.active() && RoutePlacer.of(kit) == CablePlacer.ROUTE && ps.kind() == RouteSync.kindId(CablePlacer.ROUTE)
            && ps.tier() == kit.tier() && java.util.Objects.equals(ps.spec(), kit.spec());
    }

    /** Is the preview the player's own client's for this plan and the kit in hand now (KitOutline drops the server's)? */
    public static boolean owns(Player player, RouteSync.PlanState ps) {
        return ours(KitSupply.held(player), ps);
    }

    /** Is the preview the client's now (as of the last tick)? */
    public static boolean active() {
        return active;
    }

    /**
     * Each client tick: the preview for the aim hit (null: none, or sneaking) with the end it resolves to (at; null:
     * none known yet, or none: refusal), worked out on the worker when the aim, the plan or the kit changed.
     */
    public static void tick(Level level, Player player, BlockHitResult hit, RouteSync.PlanState ps, CableRouter.End at, long[] join, boolean finish,
                            boolean port, String refusal) {
        KitSupply kit = KitSupply.held(player);
        boolean now = ours(kit, ps);
        if (!now) {
            if (active) {
                active = false;
                lastKey = null;
                GEN.incrementAndGet();
            }
            if (!ps.active() && plan != null) {   // (the placement is over: its search and cache go)
                plan = null;
                cache = null;
                PlacementPreview.forget(KEY);
            }
            return;
        }
        active = true;
        long aimed = System.nanoTime();
        if (hit == null || player.isSecondaryUseActive()) {
            if (!"none".equals(lastKey)) {
                lastKey = "none";
                GEN.incrementAndGet();
                show(new Shown(true, List.of(), false, null, ps.id(), ps.revision(), null, null, aimed, 0, 0));
            }
            return;
        }
        String key = ps.id() + "|" + ps.revision() + "|" + (at == null ? "-" + refusal : at + java.util.Arrays.toString(join) + finish + port) + "|"
            + kit.length() + "|" + player.isCreative();
        if (key.equals(lastKey)) return;
        lastKey = key;
        long gen = GEN.incrementAndGet();
        if (at == null) {   // (no end here: why, if the server said; else wait for its answer)
            if (refusal != null) show(new Shown(false, List.of(), false, refusal, ps.id(), ps.revision(), null, null, aimed, 0, 0));
            return;
        }
        RoutePlacer.Plan p = planFor(ps, level);
        long t0 = System.nanoTime();
        List<long[]> ends = new java.util.ArrayList<>();
        for (CableRouter.End w : p.waypoints) ends.add(new long[]{w.x(), w.y(), w.z()});
        ends.add(new long[]{p.start.x(), p.start.y(), p.start.z()});
        ends.add(new long[]{at.x(), at.y(), at.z()});
        RouteView view = snapshotAround(level, ends);
        long snapMs = (System.nanoTime() - t0) / 1_000_000;
        RoutePlacer.Click c = new RoutePlacer.Click(at, join, finish, port, null);
        KitPreview.Job job = KitPreview.clientJob(KEY, view, cache, kit, player.isCreative(), p, c, () -> GEN.get() != gen);
        int id = ps.id(), rev = ps.revision();
        WORKER.execute(() -> {
            if (GEN.get() != gen) return;
            long tr = System.nanoTime();
            KitPreview.Answer a;
            try {
                a = job.answer();
            } catch (RuntimeException ex) {
                Eln.LOG.warn("cable route preview (client) failed", ex);
                return;
            }
            if (GEN.get() != gen) return;
            @SuppressWarnings("unchecked") List<CableRouter.Step> raw = a.ok() && a.raw() instanceof List<?> l ? (List<CableRouter.Step>) l : null;
            show(new Shown(a.ok(), a.boxes(), port && a.ok(), a.message(), id, rev, at, raw, aimed, snapMs, (System.nanoTime() - tr) / 1_000_000));
            growLater(gen);
        });
    }

    /**
     * The packetRouteClick bytes for a click now, aimed at the end at: the route of the last answer if it is for this
     * plan, revision and end and works; else null (the server routes the click). The preview starts afresh after.
     */
    public static byte[] clickBytes(RouteSync.PlanState ps, CableRouter.End at) {
        Shown s = latest;
        lastKey = null;   // (the next tick previews again, over a new snapshot: the click may change the world or be refused)
        snap = null;
        if (!active || s == null || !s.ok() || s.raw() == null || at == null || s.plan() != ps.id() || s.revision() != ps.revision()
            || !at.equals(s.aim())) return null;
        return RouteSync.cableClickBytes(ps.id(), ps.revision(), s.raw());
    }

    // ---- the worker ----

    private static final java.util.concurrent.atomic.AtomicLong GEN = new java.util.concurrent.atomic.AtomicLong();

    private static final java.util.concurrent.ThreadPoolExecutor WORKER = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0,
        java.util.concurrent.TimeUnit.MILLISECONDS, new java.util.concurrent.LinkedBlockingQueue<>(), r -> {
        Thread t = new Thread(r, "Electrical Age route preview (client)");
        t.setDaemon(true);
        return t;
    });

    /** While the worker is idle and the aim unchanged, grow the placement's search a slice at a time. */
    private static void growLater(long gen) {
        if (!WORKER.getQueue().isEmpty()) return;
        WORKER.execute(() -> {
            if (!WORKER.getQueue().isEmpty() || GEN.get() != gen) return;
            try {
                if (PlacementPreview.grow(KEY, plan)) growLater(gen);
            } catch (RuntimeException ex) {
                Eln.LOG.warn("cable placement search growth (client) failed", ex);
            }
        });
    }

    // ---- the snapshot ----

    private record Snap(RouteView view, int x0, int y0, int z0, int x1, int y1, int z1, long taken) {}

    private static Snap snap;

    /** A snapshot round these ends (world voxels), reused for half a second while it covers them (KitPreview's box). */
    static RouteView snapshotAround(Level level, List<long[]> ends) {
        long[] lo = {Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE}, hi = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        for (long[] v : ends)
            for (int k = 0; k < 3; k++) {
                lo[k] = Math.min(lo[k], Math.floorDiv(v[k], 16));
                hi[k] = Math.max(hi[k], Math.floorDiv(v[k], 16));
            }
        int m = CableRouter.MARGIN / 16 + 2;
        long now = level.getGameTime();
        Snap old = snap;
        if (old != null && now - old.taken >= 0 && now - old.taken < 10 && old.x0 <= lo[0] - m && old.y0 <= lo[1] - m && old.z0 <= lo[2] - m
            && old.x1 >= hi[0] + m && old.y1 >= hi[1] + m && old.z1 >= hi[2] + m) return old.view;
        int pad = m + 8;
        int x0 = (int) lo[0] - pad, y0 = (int) lo[1] - m, z0 = (int) lo[2] - pad, x1 = (int) hi[0] + pad, y1 = (int) hi[1] + m, z1 = (int) hi[2] + pad;
        RouteView v = RouteView.snapshot(level, x0, y0, z0, x1, y1, z1);
        snap = new Snap(v, x0, y0, z0, x1, y1, z1, now);
        return v;
    }

    /** Logged out: nothing of the placement is kept. */
    public static void reset() {
        GEN.incrementAndGet();
        plan = null;
        cache = null;
        snap = null;
        lastKey = null;
        active = false;
        latest = null;
        fresh = false;
        PlacementPreview.forget(KEY);
    }

    /**
     * The client's preview answer for the player's plan aimed at (pos, face, hit), worked out at once over a snapshot
     * of level as the client takes one of its own (GameTests: the client's path from the preview to the click). The
     * route sent with a click is its raw().
     */
    public static KitPreview.Answer answerForTests(Level level, Player player, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction face,
                                                   net.minecraft.world.phys.Vec3 hit) {
        RouteSync.PlanState ps = RouteSync.stateOf(RoutePlacer.plan(player.getUUID()));
        KitSupply kit = KitSupply.held(player);
        if (!ours(kit, ps)) return null;
        long[][] join = new long[1][];
        CableRouter.End at = CablePlacer.localEnd(level, pos, face, hit, null, false, join, kit.tier());
        if (at == null) return null;
        RoutePlacer.Plan p = planFor(ps, level);
        snap = null;
        List<long[]> ends = new java.util.ArrayList<>();
        for (CableRouter.End w : p.waypoints) ends.add(new long[]{w.x(), w.y(), w.z()});
        ends.add(new long[]{p.start.x(), p.start.y(), p.start.z()});
        ends.add(new long[]{at.x(), at.y(), at.z()});
        RouteView view = snapshotAround(level, ends);
        return KitPreview.clientJob(KEY, view, cache, kit, player.isCreative(), p, new RoutePlacer.Click(at, join[0], at.dir() >= 0, false, null), null).answer();
    }
}
