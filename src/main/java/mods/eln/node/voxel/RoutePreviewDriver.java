package mods.eln.node.voxel;

import mods.eln.Eln;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.UUID;

/**
 * The cable and pipe route preview's scheduling (router study G4), apart from the client: ClientRoutePreview runs one on the
 * client's worker thread; a test runs one on a queue it drains by hand, with its own tick count. The server's preview
 * job (KitPreview.Job: a cable's placement search and RouteCache, the kind's router), run on the worker over a snapshot of the
 * client's world (RouteView over what blocks publish, G2), for the client's copy of the plan and the end its aim
 * resolves to (RouteSync, G3).
 * The answer (outline, line, the route as searched) is picked up on the client thread (latest) and drawn there; a click
 * sends the route of the answer for the aim clicked (clickBytes), which the server replays and lays (G1). What differs
 * between the kinds is their Spec (RoutePlacer.Spec: grows, points, the path on the wire); tracks stay with the server's
 * preview. Client thread, but for the worker; no client classes (client.RoutePreviewClient draws).
 */
public final class RoutePreviewDriver {
    /** Where the driver's jobs and growth run: the client's one worker thread, or a test's queue run by hand. */
    public interface Worker {
        void execute(Runnable job);

        /** Nothing queued (growth yields to anything queued). */
        boolean idle();
    }

    /** The key its placement search and world cache are kept under (PlacementPreview). */
    final UUID key;
    private final Worker worker;

    private static final java.util.Map<UUID, RoutePreviewDriver> BY_KEY = new java.util.concurrent.ConcurrentHashMap<>();

    RoutePreviewDriver(UUID key, Worker worker) {
        this.key = key;
        this.worker = worker;
        BY_KEY.put(key, this);
    }

    /** A driver for a test, under its own key, on its own worker (a queue it runs by hand). */
    public static RoutePreviewDriver forTests(UUID key, Worker worker) {
        return new RoutePreviewDriver(key, worker);
    }

    /** A test's driver is done: its key goes (and its placement's state). */
    public void close() {
        reset();
        BY_KEY.remove(key, this);
    }

    /** Jobs that ended in an exception (tests: none may). */
    public volatile int failures;

    private void failed(String what, RuntimeException ex) {
        failures++;
        Eln.LOG.warn("{} (client) failed", what, ex);
    }

    /** The states its placement search has taken (tests). */
    public int treeStates() {
        return PlacementPreview.states(key);
    }

    /** The driver's copy of the plan for a key (PlacementPreview.live), or null if no driver has the key. */
    static RoutePlacer.Plan planOf(UUID key) {
        RoutePreviewDriver d = BY_KEY.get(key);
        return d == null ? null : d.plan;
    }

    static boolean isDriver(UUID key) {
        return BY_KEY.containsKey(key);
    }

    /** What the preview shows: ok, its boxes, a machine's port, the line; for which plan, revision and aimed end;
     *  the route as searched (the kind's path; null: none to send) and the points it runs through; when the aim came and how long its snapshot and route took; the
     *  snapshot it was worked out over (null: none). */
    public record Shown(boolean ok, List<int[]> boxes, boolean port, String message, int plan, int revision, CableRouter.End aim,
                        Object raw, List<long[]> points, long aimedNanos, long snapMs, long routeMs, RouteView snap, String memoKey, String note, int why,
                        boolean finishing) {}

    private volatile Shown latest;
    private volatile boolean fresh;   // (latest not yet picked up)
    /** The answer drawn last, its route watched for changes in the world (watch); null once a change was seen. */
    private Shown drawn;

    /** The answer not yet drawn, or null (once each). */
    public Shown latest() {
        if (!fresh) return null;
        fresh = false;
        Shown s = latest;
        drawn = s;
        if (s != null && s.memoKey() != null) MEMO.put(s.memoKey(), s);
        return s;
    }

    /** Answers by end, plan, revision, the snapshot they were worked out over (its number) and the kit (length, tier,
     *  creative): aimed there again so, the answer is shown again without a job (the aim back and forth; the tp, then the
     *  aim, in a test). Cleared with the plan. */
    private final java.util.Map<String, Shown> MEMO = new java.util.LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, Shown> e) {
            return size() > 16;
        }
    };

    /** After a click, the preview waits (for the plan's change, a note, or HOLD_TICKS): an answer for the plan before
     *  the click would say "\u2014 connects" over the server's "Laid". */
    private int holdPlan = -1, holdRev;
    private long holdUntil;
    static final int HOLD_TICKS = 20;
    /** How young a refusal must be to go with a click (nanoseconds). */
    static final long REFUSAL_FRESH_NS = 2_000_000_000L;
    /** The route debug kit is on (RoutePreviewClient): the answers carry the search's figures. */
    public volatile boolean debug;
    /** How long a growth slice may take (ms; a test sets it long, so a slice is its states, whatever the machine). */
    public volatile long sliceMs = PlacementPreview.GROW_MS;

    /** The server's note on a refused click came (RouteNoteHud): the preview goes on at once. */
    public void release() {
        holdUntil = 0;
        lastKey = null;
    }

    private void show(Shown s) {
        latest = s;
        fresh = true;
    }

    // the client's copy of the server's plan: one Plan object per server plan (its waypoints kept up to date), so the
    // placement's search and world cache last the placement
    private int planId;
    private volatile RoutePlacer.Plan plan;
    private RouteCache cache;
    private String lastKey;
    private volatile boolean active;
    /** The server's revision of the plan's waypoints (the one the client keys its search on: the client's Plan counts
     *  its own changes, which differ). */
    private volatile int serverRev;

    /** The client's copy of the plan now (null: none). */
    RoutePlacer.Plan current() {
        return plan;
    }

    private RoutePlacer.Plan planFor(RouteSync.PlanState ps, Level level) {
        if (plan == null || planId != ps.id() || plan.tier != ps.tier() || !java.util.Objects.equals(plan.spec, ps.spec())) {
            plan = new RoutePlacer.Plan(RouteSync.kindOf(ps.kind()), ps.tier(), ps.spec(), ps.start(), ps.startJoin(), level.dimension());
            planId = ps.id();
            cache = plan.kind.grows() ? new RouteCache() : null;
            WARM.incrementAndGet();   // (the old plan's search grows no more: with a kind that has none, no warm-up says so)
            PlacementPreview.forget(key);
            AROUND.clear();
            MEMO.clear();
            drawn = null;
        }
        serverRev = ps.revision();
        if (!plan.waypoints.equals(ps.waypoints())) {
            plan.waypoints.clear();
            plan.waypoints.addAll(ps.waypoints());
        }
        return plan;
    }

    /** The preview is the client's now: the server leaves it to it, and the kit in hand is its plan's. */
    static boolean ours(KitSupply kit, RouteSync.PlanState ps) {
        return ps.clientPreview() && kit != null && ps.active() && ps.kind() == RouteSync.kindId(RoutePlacer.of(kit))
            && ps.tier() == kit.tier() && java.util.Objects.equals(ps.spec(), kit.spec());
    }

    /** Is the preview the player's own client's for this plan and the kit in hand now (KitOutline drops the server's)? */
    public static boolean owns(Player player, RouteSync.PlanState ps) {
        return ours(KitSupply.held(player), ps);
    }

    /** Is the preview the client's now (as of the last tick)? */
    public boolean active() {
        return active;
    }

    /**
     * Each client tick: the preview for the aim hit (null: none, or sneaking) with the click there (c; null: not known yet;
     * its end, or why none), worked out on the worker when the aim, the plan or the kit changed.
     */
    public void tick(Level level, Player player, BlockHitResult hit, RouteSync.PlanState ps, RoutePlacer.Click c) {
        tick(level, player, hit, ps, c, level.getGameTime());
    }

    /** ... at game tick nowTick (a test's clock). */
    public void tick(Level level, Player player, BlockHitResult hit, RouteSync.PlanState ps, RoutePlacer.Click c, long nowTick) {
        KitSupply kit = KitSupply.held(player);
        boolean now = ours(kit, ps);
        if (!now) {
            if (active) {
                active = false;
                lastKey = null;
                GEN.incrementAndGet();
            }
            if (!ps.active() && plan != null) {   // (the placement is over: its search, cache, snapshots and answers go)
                plan = null;
                cache = null;
                PlacementPreview.forget(key);
                AROUND.clear();
                MEMO.clear();
                drawn = null;
                WARM.incrementAndGet();
                warmedPlan = -1;
            }
            return;
        }
        if (!active) {
            active = true;
            kickGrowth();   // (back in hand: the search grows on)
        }
        if (ps.id() == holdPlan && ps.revision() == holdRev && nowTick < holdUntil && nowTick >= holdUntil - HOLD_TICKS) return;
        // (the search grows from the start before the first aim, and from the last waypoint before the next)
        if (RouteSync.kindOf(ps.kind()).grows() && (warmedPlan != ps.id() || warmedRev != ps.revision())) warm(level, kit, player.isCreative(), ps);
        // (the route drawn: the world changed on or near it, a block put there, a part published: work it out again)
        if (nowTick % 2 == 0 && nowTick - lastWatchFire >= WATCH_GAP) {
            it.unimi.dsi.fastutil.longs.LongSet changed = changedUnder(level, ps);
            if (changed != null && !changed.isEmpty()) {
                drawn = null;
                lastKey = null;
                lastWatchFire = nowTick;
                AROUND.patch(level, changed);   // (just those blocks read again)
            }
        }
        long aimed = System.nanoTime();
        if (hit == null || player.isSecondaryUseActive()) {
            if (!"none".equals(lastKey)) {
                lastKey = "none";
                GEN.incrementAndGet();
                show(new Shown(true, List.of(), false, null, ps.id(), ps.revision(), null, null, null, aimed, 0, 0, null, null, null, KitPreview.FINE, false));
            }
            return;
        }
        String aimKey = ps.id() + "|" + ps.revision() + "|" + (c == null ? "-" : c.key()) + "|" + kit.length() + "|" + player.isCreative();
        if (aimKey.equals(lastKey)) return;
        lastKey = aimKey;
        long gen = GEN.incrementAndGet();
        CableRouter.End at = c == null ? null : c.at();
        if (at == null) {   // (no end here: why, if the server said; else wait for its answer)
            if (c != null && c.refusal() != null) show(new Shown(false, List.of(), false, c.refusal(), ps.id(), ps.revision(), null, null, null, aimed, 0, 0, null, null, null, KitPreview.ROUTE, false));
            return;
        }
        RoutePlacer.Plan p = planFor(ps, level);
        long t0 = System.nanoTime();
        RouteView view = AROUND.take(level, KitPreview.endsOf(p, at), false);
        long snapMs = (System.nanoTime() - t0) / 1_000_000;
        // (this end, plan and revision answered over this very snapshot with this kit already: shown again, no job)
        String memoKey = ps.id() + "|" + ps.revision() + "|" + c.key() + "|"
            + (view instanceof RouteView.Snapshot sn ? sn.seq : -1) + "|" + kit.length() + "|" + kit.tier() + "|" + player.isCreative();
        Shown known = MEMO.get(memoKey);
        if (known != null) {
            show(new Shown(known.ok(), known.boxes(), known.port(), known.message(), known.plan(), known.revision(), known.aim(), known.raw(), known.points(), aimed, snapMs, 0,
                known.snap(), memoKey, "as before", known.why(), known.finishing()));
            return;
        }
        KitPreview.Job job = KitPreview.build(p, ps.revision(), c, kit, player.isCreative(), e -> view, cache, key, () -> GEN.get() != gen);
        int id = ps.id(), rev = ps.revision();
        // (the route debug kit: how far the warm-up grew before this aim; only then: it reads the worker's search)
        String treeAtAim = debug && p.kind.grows() ? PlacementPreview.stats(key) + ", " + growthRates() : null;
        boolean finishing = c.finish() || c.join() != null || job.again();
        worker.execute(() -> {
            if (GEN.get() != gen) {   // (stale: growth goes on)
                kickGrowth();
                return;
            }
            long tr = System.nanoTime();
            KitPreview.Answer a;
            try {
                a = job.answer();
            } catch (RuntimeException ex) {
                failed(p.kind.noun + " route preview", ex);
                return;
            }
            if (GEN.get() != gen) {   // (stale: growth goes on)
                kickGrowth();
                return;
            }
            Object raw = a.ok() ? a.raw() : null;
            show(new Shown(a.ok(), a.boxes(), c.port() && a.ok(), a.message(), id, rev, at, raw, pointsOf(p.kind, raw), aimed, snapMs, (System.nanoTime() - tr) / 1_000_000, job.snap(),
                memoKey, treeAtAim == null ? null : "search at the aim: " + treeAtAim + "; after: " + PlacementPreview.stats(key), a.why(), finishing));
            kickGrowth();
        });
    }

    /** The points of a path of kind k (null: none). */
    @SuppressWarnings("unchecked")
    private static <P> List<long[]> pointsOf(RoutePlacer.Spec<P> k, Object raw) {
        return raw == null ? null : k.points((P) raw);
    }

    /**
     * The packetRouteClick bytes for a click now, aimed at the end at: the route of the last answer if it is for this
     * plan, revision and end and works; else null (the server routes the click). The preview starts afresh after.
     */
    /** Why the last click went without the preview's route (null: it went with it), for the route debug kit. */
    public volatile String noSend;

    public byte[] clickBytes(RouteSync.PlanState ps, CableRouter.End at, long gameTime) {
        Shown s = latest;
        lastKey = null;   // (the preview goes on afresh, over a new snapshot, once the click is answered: hold)
        AROUND.stale();
        if (active) {
            holdPlan = ps.id();
            holdRev = ps.revision();
            holdUntil = gameTime + HOLD_TICKS;
        }
        noSend = !active ? "no preview" : s == null ? "no answer yet" : at == null ? "no end here"
            : s.plan() != ps.id() || s.revision() != ps.revision() ? "the answer is for another plan or revision"
            : !at.equals(s.aim()) ? "the answer is for " + s.aim() + ", the click at " + at
            : !s.ok() ? "the preview found no route" : s.raw() == null ? "the answer has no route" : null;
        if (!active || s == null || at == null || s.plan() != ps.id() || s.revision() != ps.revision() || !at.equals(s.aim())) return null;
        // (the preview refused this end: the click goes as that refusal, the server says it and routes nothing; only a
        // refusal the server would make too (the start, a waypoint too many, a route the lay refuses, a kit short for a finishing click) and
        // only a fresh one: a route not found within the client's budget or snapshot the server routes itself, and an
        // old refusal (the world may have changed) is not sent)
        if (!s.ok() && s.message() != null && System.nanoTime() - s.aimedNanos() < REFUSAL_FRESH_NS
            && (s.why() == KitPreview.START || s.why() == KitPreview.LAY || s.why() == KitPreview.KIT && s.finishing()))
            return RouteSync.refusalBytes(ps.id(), ps.revision(), at, s.message());
        if (!s.ok() || s.raw() == null) return null;
        return RouteSync.clickBytes(ps.kind(), ps.id(), ps.revision(), s.raw());
    }

    // ---- the world under the route drawn ----

    /** Has the world changed on or near the route drawn since the snapshot it was worked out over (a block of its
     *  box, two blocks round its steps, by what the router reads: RouteView.Snapshot.changed)? */
    private it.unimi.dsi.fastutil.longs.LongSet changedUnder(Level level, RouteSync.PlanState ps) {
        Shown s = drawn;
        if (s == null || s.points() == null || s.points().isEmpty() || !(s.snap() instanceof RouteView.Snapshot was) || s.plan() != ps.id() || s.revision() != ps.revision())
            return null;
        int[] b = RouteView.Around.blockBox(s.points(), 2, 2);
        if ((long) (b[3] - b[0] + 1) * (b[4] - b[1] + 1) * (b[5] - b[2] + 1) > WATCH_MAX) return null;
        RouteView now = RouteView.snapshot(level, b[0], b[1], b[2], b[3], b[4], b[5]);
        return RouteView.Snapshot.changed(was, (RouteView.Snapshot) now);
    }

    /** A change seen under the route works the preview out again at most this often (ticks): a block flipping there
     *  (a piston clock) doesn't keep the worker busy. */
    static final int WATCH_GAP = 10;
    private long lastWatchFire = Long.MIN_VALUE / 2;

    /** The most blocks the route's box may hold to be watched (a snapshot of it every other tick). */
    static final long WATCH_MAX = 40_000;

    // ---- warming the search ----

    private int warmedPlan = -1, warmedRev;

    /** Room across (blocks) the warm-up's snapshot takes round the start: later aims within it keep that box (and the
     *  search's), so the tree grown before them serves them. */
    static final int WARM_PAD = 44;

    /** Begin the placement's search for the plan as it is now, on the worker (PlacementPreview.warm), and grow it. */
    private void warm(Level level, KitSupply kit, boolean creative, RouteSync.PlanState ps) {
        warmedPlan = ps.id();
        warmedRev = ps.revision();
        RoutePlacer.Plan p = planFor(ps, level);
        RouteCache c = cache;
        int rev = ps.revision();
        // (wide round the open leg's start only: the last waypoint, or the start)
        CableRouter.End open = p.waypoints.isEmpty() ? p.start : p.waypoints.get(p.waypoints.size() - 1);
        RouteView view = AROUND.take(level, KitPreview.endsOf(p, null), false, RouteView.Around.PAD, new long[]{open.x(), open.y(), open.z()}, WARM_PAD);
        List<CableRouter.End> wps = List.copyOf(p.waypoints);
        // (its own cancel: only a change of the plan or its waypoints stops it, not the aims that follow)
        long token = WARM.incrementAndGet();
        grownStates = 0;
        grownCpuNanos = 0;
        grownSince = System.nanoTime();
        java.util.function.BooleanSupplier off = () -> WARM.get() != token;
        worker.execute(() -> {
            if (off.getAsBoolean()) return;
            try {
                SurfaceRouter.within(KitPreview.PREVIEW_BUDGET_MS, off, () -> {
                    c.observe(view);
                    PlacementPreview.warm(key, p, rev, RouteView.cached(view, c), p.tier, (CableSpec) p.spec, p.start, wps, KitPreview.PREVIEW_BUDGET_MS, off);
                    return null;
                });
            } catch (RuntimeException ex) {
                failed("cable placement search warm-up", ex);
                return;
            }
            kickGrowth();
        });
    }

    /** Where the player looks, far (world voxels, on the lattice; null: at nothing): the search grows toward it
     *  between aims (Placement.grow's lean). Set each tick (lean). */
    private volatile long[] lean;

    /** The point the player looks at, up to LEAN_REACH away (RoutePreviewClient's long pick), or null. */
    public void lean(net.minecraft.world.phys.Vec3 at) {
        if (at == null) {
            lean = null;
            return;
        }
        long x = Math.floorDiv((long) Math.floor(at.x * 16), 2) * 2, y = Math.floorDiv((long) Math.floor(at.y * 16), 2) * 2, z = Math.floorDiv((long) Math.floor(at.z * 16), 2) * 2;
        long[] old = lean;
        // (a new lean re-orders the search's open states: only when it moved a block or more)
        if (old == null || Math.abs(old[0] - x) + Math.abs(old[1] - y) + Math.abs(old[2] - z) >= 16) lean = new long[]{x, y, z};
    }

    /** How far the long pick for the lean reaches (blocks). */
    public static final double LEAN_REACH = 48;

    /** The warm-up's own token (warm): a new plan or revision makes it stale. */
    private final java.util.concurrent.atomic.AtomicLong WARM = new java.util.concurrent.atomic.AtomicLong();


    // ---- the worker ----

    private final java.util.concurrent.atomic.AtomicLong GEN = new java.util.concurrent.atomic.AtomicLong();


    /** Growth scheduled (one slice queued at a time). */
    private final java.util.concurrent.atomic.AtomicBoolean GROWING = new java.util.concurrent.atomic.AtomicBoolean();
    /** States grown, wall and worker CPU time spent growing, for the placement now (the route debug kit's rates). */
    private volatile long grownStates, grownCpuNanos, grownSince;
    private static final java.lang.management.ThreadMXBean CPU = java.lang.management.ManagementFactory.getThreadMXBean();

    /**
     * Grow the placement's search a slice at a time on the worker while it has nothing else to do, for the plan and
     * revision now (the warm-up's token), whatever the aim does: a job queued takes its turn first, and growth goes on
     * after it (every job kicks it). Before, growth was tied to the last aim's job: an aim at nothing (a miss, looking
     * along the line to the next point) ended it until the next job, so a second's look grew ~10000 states.
     */
    private void kickGrowth() {
        RoutePlacer.Plan p = plan;
        if (p == null || !p.kind.grows() || !GROWING.compareAndSet(false, true)) return;
        long token = WARM.get();
        int rev = serverRev;
        worker.execute(() -> {
            GROWING.set(false);
            // (the job queued kicks it again when done; the kit put away: on again when back in hand, tick)
            if (!worker.idle() || WARM.get() != token || !active) return;
            boolean more;
            try {
                int before = PlacementPreview.states(key);
                long c0 = CPU.getCurrentThreadCpuTime();
                more = PlacementPreview.grow(key, plan, rev, lean, sliceMs);
                grownCpuNanos += CPU.getCurrentThreadCpuTime() - c0;
                grownStates += Math.max(0, PlacementPreview.states(key) - before);
            } catch (RuntimeException ex) {
                failed("cable placement search growth", ex);
                return;
            }
            if (more) kickGrowth();
        });
    }

    /** The growth figures for the route debug kit: states grown per second of wall time (since the warm-up) and per
     *  second of the worker's CPU spent growing. */
    String growthRates() {
        long wall = (System.nanoTime() - grownSince) / 1_000_000, cpu = grownCpuNanos / 1_000_000, n = grownStates;
        return "grown " + n + " states in " + wall + " ms (" + (wall > 0 ? n * 1000 / wall : 0) + "/s of wall time, " + (cpu > 0 ? n * 1000 / cpu : 0)
            + "/s of worker CPU)";
    }

    // ---- the snapshot ----

    /** The client's snapshots round its route's ends (two seconds each: changes on the route drawn are watched apart, changedUnder). */
    private final RouteView.Around AROUND = new RouteView.Around(40);

    /** Logged out: nothing of the placement is kept. */
    public void reset() {
        GEN.incrementAndGet();
        WARM.incrementAndGet();
        drawn = null;
        MEMO.clear();
        warmedPlan = -1;
        holdUntil = 0;
        plan = null;
        cache = null;
        AROUND.clear();
        lastKey = null;
        active = false;
        latest = null;
        fresh = false;
        PlacementPreview.forget(key);
    }

    /**
     * GameTests: the player's preview to (pos, face, hit) worked out as the client does and taken as drawn; then change
     * runs (a block put somewhere); does the watch on the route drawn see it (changedUnder)?
     */
    public boolean seesChangeForTests(Level level, Player player, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction face,
                                             net.minecraft.world.phys.Vec3 hit, Runnable change) {
        RouteSync.PlanState ps = RouteSync.stateOf(RoutePlacer.plan(player.getUUID()));
        KitSupply kit = KitSupply.held(player);
        if (!ours(kit, ps)) return false;
        RoutePlacer.Click c = clickForTests(level, player, pos, face, hit, ps, kit);
        if (c.at() == null) return false;
        RoutePlacer.Plan p = planFor(ps, level);
        KitPreview.Job job = KitPreview.build(p, ps.revision(), c, kit, player.isCreative(),
            ends -> AROUND.take(level, ends, true), cache, key, null);
        KitPreview.Answer a = job.answer();
        drawn = new Shown(a.ok(), a.boxes(), false, a.message(), ps.id(), ps.revision(), c.at(), a.raw(), pointsOf(p.kind, a.raw()), 0, 0, 0, job.snap(), null, null, a.why(), false);
        change.run();
        var ch = changedUnder(level, ps);
        boolean seen = ch != null && !ch.isEmpty();
        drawn = null;
        return seen;
    }

    /** The click at the aim as the client has it in the end: the server's, by the wire (RouteSync.Aim). */
    static RoutePlacer.Click clickForTests(Level level, Player player, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction face,
                                           net.minecraft.world.phys.Vec3 hit, RouteSync.PlanState ps, KitSupply kit) {
        BlockHitResult bh = new BlockHitResult(hit, face, pos, false);
        RouteSync.Aim a = RouteSync.serverAimForTests(level, player, bh, kit);
        if (!a.of(ps, bh)) throw new IllegalStateException("the aim's answer isn't its own: " + a);
        return a.click();
    }

    /**
     * The client's preview answer for the player's plan aimed at (pos, face, hit), worked out at once over a snapshot
     * of level as the client takes one of its own (GameTests: the client's path from the preview to the click). The
     * route sent with a click is its raw().
     */
    public KitPreview.Answer answerForTests(Level level, Player player, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction face,
                                                   net.minecraft.world.phys.Vec3 hit) {
        RouteSync.PlanState ps = RouteSync.stateOf(RoutePlacer.plan(player.getUUID()));
        KitSupply kit = KitSupply.held(player);
        if (!ours(kit, ps)) return null;
        RoutePlacer.Click c = clickForTests(level, player, pos, face, hit, ps, kit);
        if (c.at() == null) return new KitPreview.Answer(false, List.of(), c.refusal());
        RoutePlacer.Plan p = planFor(ps, level);
        return KitPreview.build(p, ps.revision(), c, kit, player.isCreative(), ends -> AROUND.take(level, ends, true), cache, key,
            null).answer();
    }
}
