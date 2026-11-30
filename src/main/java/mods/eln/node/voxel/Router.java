package mods.eln.node.voxel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * The one router for cables and pipes (Baughn 2026-11-11): an A* core shared by every kind, with the moves a kind's
 * placement allows. SURFACE kinds (cables) move along face planes against a solid support, round inner and outer
 * corners; FREE kinds (pipes) move through the middle of blocks, never in a face plane, paying for steps that rest
 * against nothing. Both search on their kind's lattice, with its bend and block costs, inside a margin round each leg,
 * under one wall-clock deadline. Stateless (the route preview calls it from a worker thread). Pure Java: the world is
 * behind the Space interfaces. CableRouter and PipeRouter are the kinds' entry points and output stages.
 */
public final class Router {
    /** Two route ends at the same point (within a voxel): a kit route must not end where it started (todo #497). */
    public static boolean sameSpot(long ax, long ay, long az, long bx, long by, long bz) {
        return Math.abs(ax - bx) <= 1 && Math.abs(ay - by) <= 1 && Math.abs(az - bz) <= 1;
    }

    private Router() {
    }

    // --- the core ---

    /** Where a search may step next from a state. */
    interface Expander<K> {
        /** Push each next state of k (reached at cost g) through push. */
        void expand(K k, long g, Push<K> push);
    }

    interface Push<K> {
        /** Offer nk at cost g, reached from k; false if it was already reached as cheaply. */
        boolean push(K k, K nk, long g);
    }

    interface Heuristic<K> {
        long h(K k);
    }

    interface Goal<K> {
        boolean at(K k);
    }

    private record Open<K>(K k, long g, long f) implements Comparable<Open<K>> {
        @Override
        public int compareTo(Open<K> o) {
            return Long.compare(f, o.f);
        }
    }

    /**
     * A* from k0 until goal; the goal state, its predecessors in `from`, or null if there is none. Throws
     * PipeRouter.GaveUp past the expansion limit or the deadline.
     */
    static <K> K search(K k0, Heuristic<K> h, Goal<K> goal, Expander<K> expander, Map<K, K> from, int maxExpansions, long deadline) {
        PriorityQueue<Open<K>> open = new PriorityQueue<>();
        Map<K, Long> best = new HashMap<>();
        best.put(k0, 0L);
        open.add(new Open<>(k0, 0, h.h(k0)));
        int[] pushes = {0};
        Push<K> push = (k, nk, g) -> {
            if (g >= best.getOrDefault(nk, Long.MAX_VALUE)) return false;
            best.put(nk, g);
            from.put(nk, k);
            open.add(new Open<>(nk, g, g + h.h(nk)));
            pushes[0]++;
            return true;
        };
        Trace trace = TRACE.get();   // (once per search: off, it costs a null test per search)
        boolean nodes = trace != null && trace.nodes();
        int expansions = 0, stale = 0;
        K found = null;
        boolean gaveUp = false;
        try {
        while (!open.isEmpty()) {
            if (++expansions > maxExpansions || System.nanoTime() > deadline) {
                gaveUp = true;
                throw new PipeRouter.GaveUp();
            }
            Open<K> o = open.poll();
            K k = o.k;
            if (o.g > best.getOrDefault(k, Long.MAX_VALUE)) {
                stale++;
                continue;
            }
            if (nodes) trace.node(k, o.g, o.f);
            if (goal.at(k)) return found = k;
            expander.expand(k, o.g, push);
        }
        return null;
        } finally {
            LAST_EXPANSIONS.set(expansions);
            if (trace != null) trace.searched(expansions, stale, pushes[0], found != null, gaveUp);
        }
    }

    /**
     * A measuring hook for the route lab (RouteLab: traces and benchmarks on dumped worlds), set per thread in TRACE; none
     * outside it. Told of each pass of a surface route, each search's totals, and with nodes() every node expanded.
     */
    interface Trace {
        /** Report every node expanded (node()); else only the totals. */
        default boolean nodes() {
            return false;
        }

        /** A surface route's pass begins: air false for the supports-only pass, true for the pass with the air allowance. */
        default void pass(boolean air) {
        }

        /** Node k expanded at cost g, with f = g + its heuristic. */
        default void node(Object k, long g, long f) {
        }

        /** A search (one leg of a pass) ended: nodes popped (the last may be the give-up), stale pops skipped, states pushed. */
        default void searched(int expansions, int stale, int pushes, boolean found, boolean gaveUp) {
        }
    }

    /** This thread's Trace (RouteLab), or none. */
    static final ThreadLocal<Trace> TRACE = new ThreadLocal<>();

    /** The expansions of this thread's last search (tests and benchmarks). */
    static final ThreadLocal<Integer> LAST_EXPANSIONS = ThreadLocal.withInitial(() -> 0);

    /** LAST_EXPANSIONS, for GameTests. */
    public static int lastExpansionsForTests() {
        return LAST_EXPANSIONS.get();
    }

    static long h(long[] p, long[] t) {
        return Math.abs(p[0] - t[0]) + Math.abs(p[1] - t[1]) + Math.abs(p[2] - t[2]);
    }

    private static boolean out(long[] q, long[] lo, long[] hi) {
        for (int i = 0; i < 3; i++) if (q[i] < lo[i] || q[i] > hi[i]) return true;
        return false;
    }

    // --- SURFACE kinds (cables): directions are net.minecraft.core.Direction 3D values ---

    /** A route along faces from start through the waypoints to end. */
    static CableRouter.Result surface(CableRouter.Space space, RouteKind kind, CableRouter.End start, List<CableRouter.End> waypoints,
                                      CableRouter.End end, long budgetMs) {
        long deadline = System.nanoTime() + budgetMs * 1_000_000;
        if (kind.airLimit() == 0) return surfaceUntil(space, kind, start, waypoints, end, deadline);
        // with an air allowance: first on supports only (as before air runs: fast), then with the air in what time is left.
        // The air search finds the cheaper route when it finishes; when it can't in the time left, the supported route
        // stands (on real terrain the air states made long ordinary routes give up at the click's budget: elnlab routetime)
        // (an end, or a start, in mid-air on a pin's line: no route on supports alone can reach it, and that search,
        // which then runs to its end among many surfaces, would take the time the air search needs: a pressure valve's
        // pin beside a pillar said "too far or tangled")
        // (a pin whose line meets a part before anything a cable could come from: no route can reach it; say so at once
        // rather than search everything: a client test's valve had an old floor cable right under its pin)
        if (end.pin() && lineBlocked(space, kind, end, false) || waypoints.isEmpty() && start.pin() && lineBlocked(space, kind, start, true)) {
            LAST_EXPANSIONS.set(0);   // (no search)
            return new CableRouter.Result(null, PIN_BLOCKED);
        }
        boolean midAir = inAir(space, kind, end, false) || waypoints.isEmpty() && inAir(space, kind, start, true);
        LAST_SUPPORT_PASS.set(!midAir);
        if (midAir) {
            if (TRACE.get() != null) TRACE.get().pass(true);
            return surfaceUntil(space, kind, start, waypoints, end, deadline);
        }
        Trace trace = TRACE.get();
        if (trace != null) trace.pass(false);
        CableRouter.Result onSupport = surfaceUntil(space, kind.withAir(RouteKind.NO_AIR), start, waypoints, end, deadline);
        if (trace != null) trace.pass(true);
        CableRouter.Result withAir = surfaceUntil(space, kind, start, waypoints, end, deadline);
        if (withAir.error == null || onSupport.error != null) return withAir;
        return onSupport;
    }

    /** Did this thread's last surface route run the supports-only search first (tests)? */
    static final ThreadLocal<Boolean> LAST_SUPPORT_PASS = ThreadLocal.withInitial(() -> false);

    /** Why a route to or from a pin can't be: something (a part, no block) is in the way on its line. */
    public static final String PIN_BLOCKED = "something blocks the line to the pin";

    /**
     * Does a pin's line (the straight air stretch a cable must take to it, or from it for a start) meet something in the
     * way, a part, before anything a cable could come from (a support beside it, or a block to land on)? approachCost's
     * walk, and at the point it stops: no support there and no solid block one step on.
     */
    static boolean lineBlocked(CableRouter.Space space, RouteKind kind, CableRouter.End e, boolean start) {
        if (e.dir() < 0 || kind.airLimit() == 0) return false;
        int d = start ? CableRouter.reverse(e.dir()) : e.dir(), r = CableRouter.reverse(d), lattice = kind.lattice();
        long[] t = {e.x(), e.y(), e.z()};
        long[] tail = approachCost(space, kind, t, d);
        int steps = tail == null ? 0 : tail.length - 1;   // (none: something is in reach at the pin's tip itself, a cable left on it say)
        long[] p = t.clone();
        for (int i = 0; i < 3; i++) p[i] += (long) CableRouter.DV[r][i] * lattice * steps;
        for (int f = 0; f < 6; f++) {
            if (CableRouter.axis(f) == CableRouter.axis(d)) continue;
            if (surfaceSupported(space, kind, p, f, d) || surfaceSupported(space, kind, p, f, r)) return false;
        }
        int a = CableRouter.axis(r);
        long[] lo = new long[3], hi = new long[3];
        for (int i = 0; i < 3; i++) {
            lo[i] = p[i] - 1;
            hi[i] = p[i] + 1;
        }
        lo[a] = r % 2 == 1 ? p[a] : p[a] - 1;
        hi[a] = lo[a] + 1;
        if (space.solid(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]) || (long) steps * lattice > 2L * kind.airLimit()) return false;
        if (steps > 0) return true;
        // (at the tip itself: only if the line's first step is what's in the way)
        for (int f = 0; f < 6; f++)
            if (CableRouter.axis(f) != CableRouter.axis(d) && surfaceStepBlocked(space, kind, p, f, r, true)) return true;
        return false;
    }

    /** Is a route end in mid-air on its line (nothing in reach where the cable must arrive, or leave from a start)? */
    static boolean inAir(CableRouter.Space space, RouteKind kind, CableRouter.End e, boolean start) {
        if (e.dir() < 0) return false;
        return approachCost(space, kind, new long[]{e.x(), e.y(), e.z()}, start ? CableRouter.reverse(e.dir()) : e.dir()) != null;
    }

    /** One search over all legs, until deadline (nanoTime). */
    private static CableRouter.Result surfaceUntil(CableRouter.Space space, RouteKind kind, CableRouter.End start, List<CableRouter.End> waypoints,
                                                   CableRouter.End end, long deadline) {
        List<CableRouter.End> stops = new ArrayList<>();
        stops.add(start);
        stops.addAll(waypoints);
        stops.add(end);
        List<CableRouter.Step> out = new ArrayList<>();
        int lastDir = start.dir();
        int[] air = {0};   // (voxels off a support at the end of the last leg: a waypoint in mid-air doesn't reset it)
        try {
            for (int leg = 0; leg + 1 < stops.size(); leg++) {
                CableRouter.End a = stops.get(leg), b = stops.get(leg + 1);
                int attach = out.isEmpty() ? a.attach() : out.get(out.size() - 1).attach();
                int arrive = leg + 2 == stops.size() ? b.dir() : -1;
                List<CableRouter.Step> p = surfaceLeg(space, kind, a, attach, lastDir, air, b, arrive, deadline);
                if (p == null) {
                    // (with an air allowance, say how far it reaches: AdventurAgent read "no way" at a 3-block gap as a fault.
                    // Short: the kit's note line is cut at the screen's edges past about 60 characters; wording Neon's)
                    // (a leg to or from a pin in mid-air reaches twice as far through the air: say that reach)
                    boolean one = stops.size() == 2;
                    boolean pin = leg + 2 == stops.size() && b.pin() && b.dir() >= 0 && approachCost(space, kind, new long[]{b.x(), b.y(), b.z()}, b.dir()) != null
                        || leg == 0 && a.pin() && a.dir() >= 0 && approachCost(space, kind, new long[]{a.x(), a.y(), a.z()}, CableRouter.reverse(a.dir())) != null;
                    String why = (one ? "no path" : "no path on leg " + (leg + 1))
                        + (kind.airLimit() > 0 ? "; max gap " + blocks((pin ? 2 : 1) * kind.airLimit()) + (one ? " blocks" : "") : "");
                    return new CableRouter.Result(null, why);
                }
                if (!out.isEmpty()) p.remove(0);
                out.addAll(p);
                if (out.size() >= 2) {
                    CableRouter.Step x = out.get(out.size() - 2), y = out.get(out.size() - 1);
                    lastDir = CableRouter.dirOf(x, y);
                }
            }
        } catch (PipeRouter.GaveUp e) {
            // (to or from a pin in mid-air: its reach)
            boolean pin = end.pin() && inAir(space, kind, end, false) || start.pin() && inAir(space, kind, start, true);
            return new CableRouter.Result(null, kind.airLimit() > 0 ? GAVE_UP + "; max gap " + blocks((pin ? 2 : 1) * kind.airLimit()) : GAVE_UP);
        }
        return new CableRouter.Result(CableRouter.simplify(out), null);
    }

    /** Why a search ran out of its budget (expansions or time), for the kit's note line (wording Neon's). */
    static final String GAVE_UP = "too far or tangled";

    /** Voxels as blocks for a message, without rounding 20 voxels up to "1.3" (AdventurAgent): 1.25. */
    static String blocks(int voxels) {
        return java.math.BigDecimal.valueOf(voxels / 16.0).stripTrailingZeros().toPlainString();
    }

    /** A surface search state: the point, the face it lies against, the last move (-1 just after a corner), and the
     *  voxels since the last support (0 on a support; only kinds with an air allowance leave it). */
    record SKey(long x, long y, long z, int attach, int dir, int air) {
    }

    /** A surface leg's expansion limit: CableRouter.MAX_EXPANSIONS; the route lab raises it for uncapped baselines. */
    static int surfaceLimit = CableRouter.MAX_EXPANSIONS;

    /** One leg from a to b; air[0] is the air run at a on entry and at b on return. */
    static List<CableRouter.Step> surfaceLeg(CableRouter.Space space, RouteKind kind, CableRouter.End a, int attach0, int lastDir,
                                             int[] air, CableRouter.End b, int arriveDir, long deadline) {
        int lattice = kind.lattice();
        long[] s = {a.x(), a.y(), a.z()}, t = {b.x(), b.y(), b.z()};
        for (int i = 0; i < 3; i++) if (Math.floorMod(s[i], lattice) != 0 || Math.floorMod(t[i], lattice) != 0) return null;
        long[] lo = new long[3], hi = new long[3];
        for (int i = 0; i < 3; i++) {
            lo[i] = Math.min(s[i], t[i]) - kind.margin();
            hi[i] = Math.max(s[i], t[i]) + kind.margin();
        }
        Map<SKey, SKey> from = new HashMap<>();
        Map<SKey, Boolean> outer = new HashMap<>();
        SKey k0 = new SKey(s[0], s[1], s[2], attach0, lastDir, air[0]);
        boolean leavePort = a.dir() >= 0 && lastDir == a.dir();
        // with an air allowance: a state reached as cheaply with no more air behind it makes this one pointless (it can do
        // everything this one can); without that pruning the air states multiplied the search past its budget wherever
        // the air opened new ground (a gap over a floor: 250 ms for a 5-block bridge)
        int airSlots = kind.airLimit() / lattice + 1;
        Map<SKey, long[]> byAir = new HashMap<>();
        // (a pin counts as a support for the air limit, Baughn 2026-11-29: a stretch leaving a pin in mid-air may run to
        // twice the limit, to where it lands)
        long land = leavePort && a.pin() ? landing(space, kind, s, a.dir()) : -1;
        // the end: at t, on its face, arriving along arriveDir; or round an outer corner at t from the face whose support
        // lies toward arriveDir, the way a route that starts at a device may leave it (a pin at the edge of a block on a
        // pillar: up the pillar's side and over its edge onto the pin. Baughn 2026-11-18, #514: routes started at the
        // three-channel logger's inputs went down the side, routes to them found no way)
        // (an end in mid-air reached along arriveDir: the air stretch to it is compulsory, and a heuristic that knows its
        // least cost keeps the search off the open ground round it: a floor 2 blocks under a pin gave up on the budget)
        long[] tail = arriveDir >= 0 ? approachCost(space, kind, t, arriveDir) : null;
        // (nothing within reach of it: no route can end there; a pin is reached from twice as far, Q3 (c))
        if (tail != null && (tail.length - 1) * lattice > (b.pin() ? 2 : 1) * kind.airLimit()) return null;
        long approach = tail == null || !b.pin() ? -1 : (long) (tail.length - 1) * lattice;   // (the air that must lie straight before a pin)
        // (a start on the pin's line, under it: it may lift off straight there, toward the pin, as if a step had brought it
        // there; a route started on a cable right under a pin rises from it)
        boolean underPin = approach > 0 && along(s, t, arriveDir) >= 0 && along(s, t, arriveDir) <= approach;
        SKey goal = search(k0, k -> h(new long[]{k.x(), k.y(), k.z()}, t) + (tail == null ? 0 : approachLeft(tail, k, t, arriveDir, lattice)),
            k -> k.x() == t[0] && k.y() == t[1] && k.z() == t[2] && (b.attach() < 0 || k.attach() == b.attach())
                && (arriveDir < 0 || k.dir() == arriveDir
                    || k.dir() < 0 && outer.getOrDefault(k, false) && from.get(k) != null && from.get(k).attach() == arriveDir),
            (k, g0, push0) -> {
                Push<SKey> push = airSlots == 1 ? push0 : (kk, nk, g) -> {
                    // (past the limit only on a pin's line, a few states: not pruned, and the array stays the limit's size)
                    if (nk.air() > kind.airLimit()) return push0.push(kk, nk, g);
                    long[] best = byAir.computeIfAbsent(new SKey(nk.x(), nk.y(), nk.z(), nk.attach(), nk.dir(), 0), q -> {
                        long[] fresh = new long[airSlots];
                        java.util.Arrays.fill(fresh, Long.MAX_VALUE);
                        return fresh;
                    });
                    int i = nk.air() / lattice;
                    for (int j = 0; j <= i; j++) if (best[j] <= g) return false;
                    if (!push0.push(kk, nk, g)) return false;
                    best[i] = g;
                    return true;
                };
                long[] p = {k.x(), k.y(), k.z()};
                int n = CableRouter.axis(k.attach());
                // along the face
                for (int d = 0; d < 6; d++) {
                    if (CableRouter.axis(d) == n) continue;
                    if (k.equals(k0) && leavePort && d != a.dir()) continue;   // (leave a device straight out)
                    if (k.dir() >= 0 && d == CableRouter.reverse(k.dir())) continue;
                    // in the air a run goes straight on: an air stretch is one straight line from where it leaves a support
                    // (off an edge, or lifted off a face) to where it lands or ends. Bends and turns in the air made the
                    // search 10x dearer (a cloud of air states round every edge) for nothing a straight stretch can't do
                    if (k.air() > 0 && k.dir() >= 0 && d != k.dir()) continue;
                    long[] q = {p[0] + CableRouter.DV[d][0] * lattice, p[1] + CableRouter.DV[d][1] * lattice, p[2] + CableRouter.DV[d][2] * lattice};
                    if (out(q, lo, hi)) continue;
                    // a cable stays inside its block: it crosses a block's edge, never runs along one (it would straddle two)
                    if (Math.floorMod(p[3 - n - CableRouter.axis(d)], 16) == 0) continue;
                    // off a support (a gap, a ledge, lifted off a face): only within the kind's air allowance, at its
                    // tier's extra cost, and with clearance on the support side too (parts aren't support: an air run
                    // must not lie on a pipe or another cable). A supported step lands: the air run starts over
                    int nAir = 0, airCost = 0;
                    if (!surfaceSupported(space, kind, p, k.attach(), d)) {
                        nAir = k.air() + lattice;
                        // past the limit only on a straight stretch to or from a pin, priced by the distance to that end
                        airCost = kind.airCost(nAir <= kind.airLimit() ? nAir : toPin(q, d, nAir, s, a.dir(), land, t, arriveDir, approach, kind.airLimit()));
                        if (airCost < 0 || surfaceStepBlocked(space, kind, p, k.attach(), d, true)) continue;
                    } else if (surfaceStepBlocked(space, kind, p, k.attach(), d, false)) continue;
                    long[] cp = CableRouter.cell(p, k.attach(), d), cq = CableRouter.cell(q, k.attach(), CableRouter.reverse(d));
                    long g = g0 + lattice + airCost + (k.dir() >= 0 && k.dir() != d ? kind.bend() : 0)
                        + (cp[0] != cq[0] || cp[1] != cq[1] || cp[2] != cq[2] ? kind.blockEntered() : 0);
                    SKey nk = new SKey(q[0], q[1], q[2], k.attach(), d, nAir);
                    if (push.push(k, nk, g)) outer.remove(nk);
                }
                // corners, toward e (across the face): a wall met here (inner), or the support ending here (outer); at a
                // block's edge or at a step inside a block (a stair's riser, a slab's edge). Not two in a row at one point:
                // that is a run of no length, and two inner corners turned a cable round to the far side of a plane, through
                // the edge where two blocks meet diagonally (the cable's width reached the far block and read as a wall)
                if (k.dir() < 0 && !k.equals(k0)) return;
                boolean airy = kind.airLimit() > 0;
                for (int e = 0; e < 6; e++) {
                    if (CableRouter.axis(e) == n) continue;
                    if (solidBeyond(space, kind, p, k.attach(), e, false)) {
                        // inner corner: up the wall met here
                        SKey nk = new SKey(p[0], p[1], p[2], e, -1, k.air());
                        if (push.push(k, nk, g0 + kind.bend())) outer.remove(nk);
                        continue;
                    }
                    // lifting off: a kind that may leave its support turns up off the face it lies on, anywhere on it, as
                    // if a wall stood straight ahead; the steps after it are air steps until it lands. Only from a support,
                    // and only ahead: toward another side the turn would wrap round the support's own edge, which is an
                    // outer corner (a knuckle), not this
                    if (airy && k.air() == 0 && (e == k.dir() || underPin && k.equals(k0) && k.dir() < 0)) {
                        SKey nk = new SKey(p[0], p[1], p[2], e, -1, 0);
                        if (push.push(k, nk, g0 + kind.bend())) outer.remove(nk);
                    }
                    // outer corner: round the support's edge onto its face toward e
                    if (solidBeyond(space, kind, p, k.attach(), e, true)) continue;
                    if (!solidBeyond(space, kind, p, k.attach(), CableRouter.reverse(e), true)) continue;
                    if (knuckleBlocked(space, kind, p, k.attach(), e)) continue;
                    SKey nk = new SKey(p[0], p[1], p[2], CableRouter.reverse(e), -1, k.air());
                    if (push.push(k, nk, g0 + kind.bend())) outer.put(nk, true);
                }
            }, from, surfaceLimit, deadline);
        if (goal == null) return null;
        air[0] = goal.air();
        List<CableRouter.Step> path = new ArrayList<>();
        for (SKey c = goal; c != null; c = from.get(c)) path.add(0, new CableRouter.Step(c.x(), c.y(), c.z(), c.attach(), outer.getOrDefault(c, false)));
        return path;
    }

    /**
     * A pin counts as a support for the air limit (Baughn 2026-11-29, plan #653 Q3 (c)): the air allowance is measured
     * from the nearest support at either end of an air stretch, so a straight stretch from a floor or wall to a pin, or
     * from a pin to where it lands, may be twice the allowance. For a step to q along d with nAir voxels of air behind
     * it: its distance from the end ahead when that end is the leg's pin (t, arrived at along arriveDir) reached through
     * the air (within approach voxels of it, the air before it: approachCost; -1 for an end on a support, which a
     * stretch lands before reaching) or, on the stretch leaving the start's pin (s, along startDir), the landing found
     * before the search (land voxels from s); else nAir (no pin ahead).
     */
    static int toPin(long[] q, int d, int nAir, long[] s, int startDir, long land, long[] t, int arriveDir, long approach, int limit) {
        if (arriveDir >= 0 && d == arriveDir) {
            long ahead = along(q, t, d);
            // (the whole stretch at most twice the limit: its middle no further than the limit from either end)
            if (ahead >= 0 && ahead <= approach && nAir + ahead <= 2L * limit) return (int) ahead;
        }
        if (startDir >= 0 && d == startDir && land > 0 && along(s, q, d) == nAir) return (int) Math.max(0, land - nAir);
        return nAir;
    }

    /**
     * The least extra air cost of the straight stretch that must end at t along d, by the steps left: tail[i] for the
     * last i steps (tail.length - 1: the whole stretch, from the nearest point behind t at which anything is in reach,
     * a support or an obstacle). Each step is priced at least as toPin prices it (by the nearer of its distances from
     * the stretch's two ends), so the heuristic stays admissible. Null if t has something in reach (no compulsory air).
     */
    static long[] approachCost(CableRouter.Space space, RouteKind kind, long[] t, int d) {
        if (kind.airLimit() == 0) return null;
        int lattice = kind.lattice(), r = CableRouter.reverse(d), steps = 0;
        long[] p = t.clone();
        for (; steps * lattice <= 2 * kind.airLimit() + lattice; steps++) {
            boolean near = false;
            for (int f = 0; f < 6 && !near; f++) {
                if (CableRouter.axis(f) == CableRouter.axis(d)) continue;
                near = surfaceSupported(space, kind, p, f, d) || surfaceSupported(space, kind, p, f, r) || surfaceStepBlocked(space, kind, p, f, r, true);
            }
            if (near) break;
            for (int i = 0; i < 3; i++) p[i] += (long) CableRouter.DV[r][i] * lattice;
        }
        if (steps == 0) return null;
        int top = kind.airTiers()[kind.airTiers().length - 1][1], whole = steps * lattice;
        long[] tail = new long[steps + 1];
        for (int i = 1; i <= steps; i++) {
            int m = (i - 1) * lattice, c = kind.airCost(Math.max(0, Math.min(m, whole - m)));
            tail[i] = tail[i - 1] + (c < 0 ? top : c);
        }
        return tail;
    }

    /** The heuristic's share of approachCost for state k: the steps left on t's line, or the whole stretch off it. */
    private static long approachLeft(long[] tail, SKey k, long[] t, int d, int lattice) {
        long j = along(new long[]{k.x(), k.y(), k.z()}, t, d);
        int whole = tail.length - 1;
        return j >= 0 && j / lattice < whole ? tail[(int) (j / lattice)] : tail[whole];
    }

    /** How far b lies ahead of a along d (voxels), or -1 if b is not on that line ahead of a. */
    static long along(long[] a, long[] b, int d) {
        int ax = CableRouter.axis(d);
        for (int i = 0; i < 3; i++) if (i != ax && a[i] != b[i]) return -1;
        long m = (b[ax] - a[ax]) * (d % 2 == 1 ? 1 : -1);
        return m >= 0 ? m : -1;
    }

    /**
     * How far a stretch leaving the pin at s along d runs through the air before anything is in reach (a support, an
     * obstacle: where it lands), in voxels from s, by the same test as the air before a pin ahead (approachCost, so a
     * route gets the same reach either way round); -1 if the pin has something in reach (it stands on a support: no
     * doubling), or nothing is within twice the air limit.
     */
    static long landing(CableRouter.Space space, RouteKind kind, long[] s, int d) {
        long[] tail = approachCost(space, kind, s, CableRouter.reverse(d));
        if (tail == null) return -1;
        long land = (long) (tail.length - 1) * kind.lattice();
        return land <= 2L * kind.airLimit() ? land : -1;
    }

    /** The cable's cross-section swept from p one step along d (world voxels), with its clearance (on the support side
     *  too for a step in the air). */
    static boolean surfaceStepBlocked(CableRouter.Space space, RouteKind kind, long[] p, int attach, int d, boolean inAir) {
        int lattice = kind.lattice(), width = kind.width(), height = kind.height(), clearance = kind.clearance();
        long[] q = {p[0] + CableRouter.DV[d][0] * lattice, p[1] + CableRouter.DV[d][1] * lattice, p[2] + CableRouter.DV[d][2] * lattice};
        int n = CableRouter.axis(attach), along = CableRouter.axis(d), w = 3 - n - along;
        long[] lo = new long[3], hi = new long[3];
        lo[along] = Math.min(p[along], q[along]);
        hi[along] = Math.max(p[along], q[along]);
        lo[w] = p[w] - width / 2 - clearance;
        hi[w] = p[w] + (width - width / 2) + clearance;
        int under = inAir ? clearance : 0;
        if (attach % 2 == 0) {
            lo[n] = p[n] - under;
            hi[n] = p[n] + height + clearance;
        } else {
            lo[n] = p[n] - height - clearance;
            hi[n] = p[n] + under;
        }
        return space.blocked(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    /** Is what's under a step from p along d solid (one voxel deep on attach's side, the cable's width)? */
    static boolean surfaceSupported(CableRouter.Space space, RouteKind kind, long[] p, int attach, int d) {
        int width = kind.width(), lattice = kind.lattice();
        int n = CableRouter.axis(attach), along = CableRouter.axis(d), w = 3 - n - along;
        long[] lo = new long[3], hi = new long[3];
        lo[along] = Math.min(p[along], p[along] + CableRouter.DV[d][along] * lattice);
        hi[along] = Math.max(p[along], p[along] + CableRouter.DV[d][along] * lattice);
        lo[w] = p[w] - width / 2;
        hi[w] = p[w] + (width - width / 2);
        lo[n] = attach % 2 == 0 ? p[n] - 1 : p[n];
        hi[n] = lo[n] + 1;
        return space.solid(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    /** One voxel beyond p along e, the cable's width across: on the cable's side (a wall there?) or the support's side
     *  (does the support go on?). */
    static boolean solidBeyond(CableRouter.Space space, RouteKind kind, long[] p, int attach, int e, boolean supportSide) {
        int width = kind.width(), height = kind.height();
        int n = CableRouter.axis(attach), ea = CableRouter.axis(e), w = 3 - n - ea;
        long[] lo = new long[3], hi = new long[3];
        lo[ea] = e % 2 == 1 ? p[ea] : p[ea] - 1;
        hi[ea] = lo[ea] + 1;
        lo[w] = p[w] - width / 2;
        hi[w] = p[w] + (width - width / 2);
        if (supportSide) {
            lo[n] = attach % 2 == 0 ? p[n] - 1 : p[n];
            hi[n] = lo[n] + 1;
        } else if (attach % 2 == 0) {
            lo[n] = p[n];
            hi[n] = p[n] + height;
        } else {
            lo[n] = p[n] - height;
            hi[n] = p[n];
        }
        return space.solid(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    /** The knuckle round an outer corner at p (a box at the edge, in the block round the corner) with clearance. */
    static boolean knuckleBlocked(CableRouter.Space space, RouteKind kind, long[] p, int attach, int e) {
        int width = kind.width(), height = kind.height(), clearance = kind.clearance();
        int n = CableRouter.axis(attach), ea = CableRouter.axis(e), w = 3 - n - ea;
        long[] lo = new long[3], hi = new long[3];
        lo[w] = p[w] - width / 2 - clearance;
        hi[w] = p[w] + (width - width / 2) + clearance;
        if (attach % 2 == 0) { lo[n] = p[n]; hi[n] = p[n] + height + clearance; }
        else { lo[n] = p[n] - height - clearance; hi[n] = p[n]; }
        if (e % 2 == 1) { lo[ea] = p[ea]; hi[ea] = p[ea] + height + clearance; }
        else { lo[ea] = p[ea] - height - clearance; hi[ea] = p[ea]; }
        return space.blocked(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    // --- FREE kinds (pipes): directions 0..5 = -x +x -y +y -z +z (PipeRouter.D) ---

    /** A route through the middle of blocks from start through the waypoints to end; off-lattice ports jog onto it. */
    static PipeRouter.Result free(PipeRouter.Space space, RouteKind kind, PipeRouter.End start, List<PipeRouter.End> waypoints,
                                  PipeRouter.End end, long budgetMs) {
        long deadline = System.nanoTime() + budgetMs * 1_000_000;
        try {
            // (a port off the lattice, a device's drawn flange between its points: straight out, then across onto it)
            List<long[]> head = jog(space, kind, start), tail = jog(space, kind, end);
            if (head != null) {
                long[] r = head.get(head.size() - 1);
                start = new PipeRouter.End(r[0], r[1], r[2], -1);
            }
            if (tail != null) {
                long[] r = tail.get(tail.size() - 1);
                end = new PipeRouter.End(r[0], r[1], r[2], -1);
            }
            PipeRouter.Result inner = freeLegs(space, kind, start, waypoints, end, deadline);
            if (inner.error != null || head == null && tail == null) return inner;
            List<long[]> pts = new ArrayList<>();
            if (head != null) pts.addAll(head.subList(0, head.size() - 1));
            pts.addAll(inner.points);
            if (tail != null) for (int i = tail.size() - 2; i >= 0; i--) pts.add(tail.get(i));
            return new PipeRouter.Result(PipeRouter.simplify(pts), null);
        } catch (PipeRouter.GaveUp e) {
            return new PipeRouter.Result(null, GAVE_UP);
        }
    }

    /**
     * For a port off the lattice (only across its direction): the points from it one lattice step straight out, then
     * across to the nearest lattice point a run of this bore can reach, ending there; null if it is on the lattice (or
     * no such point is free: the route then fails as before).
     */
    static List<long[]> jog(PipeRouter.Space space, RouteKind kind, PipeRouter.End e) {
        if (e.dir() < 0) return null;
        int lattice = kind.lattice();
        long[] p = {e.x(), e.y(), e.z()};
        int along = e.dir() / 2;
        boolean off = false;
        for (int a = 0; a < 3; a++) if (Math.floorMod(p[a], lattice) != 0) off = true;
        if (!off || Math.floorMod(p[along], lattice) != 0) return null;
        long[] q = {p[0] + PipeRouter.D[e.dir()][0] * lattice, p[1] + PipeRouter.D[e.dir()][1] * lattice, p[2] + PipeRouter.D[e.dir()][2] * lattice};
        if (segmentBlocked(space, kind, p, q)) return null;
        // the cross axes' lattice points either side, nearest first
        int[] cross = new int[2];
        int n = 0;
        for (int a = 0; a < 3; a++) if (a != along) cross[n++] = a;
        List<long[]> options = new ArrayList<>();
        for (int i = 0; i < 2; i++)
            for (int j = 0; j < 2; j++) {
                long[] r = q.clone();
                for (int c = 0; c < 2; c++) {
                    int a = cross[c];
                    long m = Math.floorMod(r[a], lattice);
                    if (m == 0) continue;
                    r[a] = (c == 0 ? i : j) == 0 ? r[a] - m : r[a] - m + lattice;
                }
                options.add(r);
            }
        options.sort(java.util.Comparator.comparingLong(r -> Math.abs(r[cross[0]] - q[cross[0]]) + Math.abs(r[cross[1]] - q[cross[1]])));
        for (long[] r : options) {
            long[] mid = q.clone();
            mid[cross[0]] = r[cross[0]];
            if (segmentBlocked(space, kind, q, mid) || segmentBlocked(space, kind, mid, r)) continue;
            List<long[]> out = new ArrayList<>(List.of(p, q));
            if (!java.util.Arrays.equals(mid, q) && !java.util.Arrays.equals(mid, r)) out.add(mid);
            if (!java.util.Arrays.equals(r, q)) out.add(r);
            return out;
        }
        return null;
    }

    /** Does a run of this bore along the straight segment a..b hit anything (across the bore; along it, the segment)? */
    static boolean segmentBlocked(PipeRouter.Space space, RouteKind kind, long[] a, long[] b) {
        if (java.util.Arrays.equals(a, b)) return false;
        long h = kind.width() / 2;
        int axis = a[0] != b[0] ? 0 : a[1] != b[1] ? 1 : 2;
        long[] lo = new long[3], hi = new long[3];
        for (int i = 0; i < 3; i++) {
            long e = i == axis ? 0 : h;
            lo[i] = Math.min(a[i], b[i]) - e;
            hi[i] = Math.max(a[i], b[i]) + e;
        }
        return space.blocked(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    static PipeRouter.Result freeLegs(PipeRouter.Space space, RouteKind kind, PipeRouter.End start, List<PipeRouter.End> waypoints,
                                      PipeRouter.End end, long deadline) {
        List<PipeRouter.End> stops = new ArrayList<>();
        stops.add(start);
        stops.addAll(waypoints);
        stops.add(end);
        List<long[]> pts = new ArrayList<>();
        int arriveDir = -1;
        for (int leg = 0; leg + 1 < stops.size(); leg++) {
            PipeRouter.End a = stops.get(leg), b = stops.get(leg + 1);
            // leave a port along its direction; a waypoint continues the way the last leg arrived (no forced bend)
            int leaveDir = leg == 0 ? a.dir() : -1;
            int arrive = leg + 2 == stops.size() && b.dir() >= 0 ? b.dir() ^ 1 : -1;   // (arrive into a port: opposite its out-direction)
            List<long[]> p = freeLeg(space, kind, a, b, leaveDir, arriveDir, arrive, deadline);
            if (p == null) return new PipeRouter.Result(null, leg == 0 && stops.size() == 2 ? "no path" : "no path on leg " + (leg + 1));
            if (!pts.isEmpty()) p.remove(0);
            pts.addAll(p);
            arriveDir = p.size() >= 2 ? PipeRouter.dirOf(pts.get(pts.size() - 2), pts.get(pts.size() - 1)) : arriveDir;
        }
        return new PipeRouter.Result(PipeRouter.simplify(pts), null);
    }

    /** A free search state: the point and the last move. */
    private record FKey(long x, long y, long z, int dir) {
    }

    /** One leg: A* over (point, last direction). The lattice points, start and end included, or null. */
    static List<long[]> freeLeg(PipeRouter.Space space, RouteKind kind, PipeRouter.End a, PipeRouter.End b, int leaveDir, int lastDir,
                                int arriveDir, long deadline) {
        int lattice = kind.lattice();
        long[] s = {a.x(), a.y(), a.z()}, t = {b.x(), b.y(), b.z()};
        for (int i = 0; i < 3; i++) if (Math.floorMod(s[i], lattice) != 0 || Math.floorMod(t[i], lattice) != 0) return null;
        long[] lo = new long[3], hi = new long[3];
        for (int i = 0; i < 3; i++) {
            lo[i] = Math.min(s[i], t[i]) - kind.margin();
            hi[i] = Math.max(s[i], t[i]) + kind.margin();
        }
        Map<FKey, FKey> from = new HashMap<>();
        FKey k0 = new FKey(s[0], s[1], s[2], lastDir);
        FKey goal = search(k0, k -> h(new long[]{k.x(), k.y(), k.z()}, t),
            k -> k.x() == t[0] && k.y() == t[1] && k.z() == t[2] && (arriveDir < 0 || k.dir() == arriveDir),
            (k, g0, push) -> {
                long[] p = {k.x(), k.y(), k.z()};
                for (int d = 0; d < 6; d++) {
                    if (k.equals(k0) && leaveDir >= 0 && d != leaveDir) continue;   // (leave a port straight out)
                    if (k.dir() >= 0 && d == (k.dir() ^ 1)) continue;               // (no doubling back)
                    long[] q = {p[0] + PipeRouter.D[d][0] * lattice, p[1] + PipeRouter.D[d][1] * lattice, p[2] + PipeRouter.D[d][2] * lattice};
                    if (out(q, lo, hi)) continue;
                    // a run stays inside blocks: it crosses a face plane, never runs in one (or it would straddle two)
                    boolean inPlane = false;
                    for (int x = 0; x < 3; x++) if (x != d / 2 && Math.floorMod(q[x], 16) == 0) inPlane = true;
                    if (inPlane) continue;
                    if (freeStepBlocked(space, kind, p, d)) continue;
                    long g = g0 + lattice + (k.dir() >= 0 && k.dir() != d ? kind.bend() : 0) + (freeSupported(space, kind, q, d) ? 0 : kind.unsupported())
                        + (Math.floorDiv(q[0], 16) != Math.floorDiv(p[0], 16) || Math.floorDiv(q[1], 16) != Math.floorDiv(p[1], 16)
                        || Math.floorDiv(q[2], 16) != Math.floorDiv(p[2], 16) ? kind.blockEntered() : 0);
                    push.push(k, new FKey(q[0], q[1], q[2], d), g);
                }
            }, from, PipeRouter.MAX_EXPANSIONS, deadline);
        if (goal == null) return null;
        List<long[]> path = new ArrayList<>();
        for (FKey c = goal; c != null; c = from.get(c)) path.add(0, new long[]{c.x(), c.y(), c.z()});
        return path;
    }

    /** Does a run of this bore, moved one lattice step from p along dir, hit anything? */
    static boolean freeStepBlocked(PipeRouter.Space space, RouteKind kind, long[] p, int dir) {
        long h = kind.width() / 2;
        int lattice = kind.lattice();
        long[] q = {p[0] + PipeRouter.D[dir][0] * lattice, p[1] + PipeRouter.D[dir][1] * lattice, p[2] + PipeRouter.D[dir][2] * lattice};
        long[] lo = new long[3], hi = new long[3];
        for (int a = 0; a < 3; a++) {
            // across the bore; along the move only the step itself (a pipe leaving a device's face doesn't reach into it)
            long e = a == dir / 2 ? 0 : h;
            lo[a] = Math.min(p[a], q[a]) - e;
            hi[a] = Math.max(p[a], q[a]) + e;
        }
        return space.blocked(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    /** Does a run at q (moving along d) rest against something on any side across its run? */
    static boolean freeSupported(PipeRouter.Space space, RouteKind kind, long[] q, int d) {
        long h = kind.width() / 2;
        int rest = kind.rest();
        int along = d / 2;
        for (int side = 0; side < 3; side++) {
            if (side == along) continue;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                long[] lo = new long[3], hi = new long[3];
                for (int a = 0; a < 3; a++) {
                    lo[a] = q[a] - h;
                    hi[a] = q[a] + h;
                }
                if (sgn < 0) {
                    lo[side] = q[side] - h - rest;
                    hi[side] = q[side] - h;
                } else {
                    lo[side] = q[side] + h;
                    hi[side] = q[side] + h + rest;
                }
                if (space.rests(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2])) return true;
            }
        }
        return false;
    }
}
