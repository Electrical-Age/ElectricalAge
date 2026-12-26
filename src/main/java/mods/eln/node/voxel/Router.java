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
     * PipeRouter.GaveUp past the expansion limit or the deadline, or when cancel (null: never; asked every 256 expansions)
     * says so.
     */
    static <K> K search(K k0, Heuristic<K> h, Goal<K> goal, Expander<K> expander, Map<K, K> from, int maxExpansions, long deadline,
                        java.util.function.BooleanSupplier cancel) {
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
            if (++expansions > maxExpansions || System.nanoTime() > deadline || (expansions & 255) == 0 && cancel != null && cancel.getAsBoolean()) {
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

    static boolean out(long[] q, long[] lo, long[] hi) {
        for (int i = 0; i < 3; i++) if (q[i] < lo[i] || q[i] > hi[i]) return true;
        return false;
    }

    // --- SURFACE kinds (cables): directions are net.minecraft.core.Direction 3D values ---

    /** A route along faces from start through the waypoints to end (SurfaceRouter, with the supports-only fallback a
     *  click needs). */
    static CableRouter.Result surface(CableRouter.Space space, RouteKind kind, CableRouter.End start, List<CableRouter.End> waypoints,
                                      CableRouter.End end, long budgetMs) {
        return SurfaceRouter.route(space, space, null, kind, start, waypoints, end, budgetMs, null, null, true);
    }

    /** Why a route to or from a pin can't be: something (a part, no block) is in the way on its line. */
    public static final String PIN_BLOCKED = "something blocks the line to the pin";

    /**
     * Does a pin's line meet something in the way, a part, at its tip, before anything a cable could come from (a support
     * beside it, or a block to land on)? The first step off (or last onto) a pin is along its line; past it the lead may
     * bend (SurfaceRouter.PIN_LEAD), so a part further along the line proves nothing: only nothing in reach past the tip
     * (approachCost) but something at it, no support there, no solid block one step on, and the first step in the way.
     */
    static boolean lineBlocked(CableRouter.Space space, RouteKind kind, CableRouter.End e, boolean start) {
        if (e.dir() < 0 || kind.airLimit() == 0) return false;
        int d = start ? CableRouter.reverse(e.dir()) : e.dir(), r = CableRouter.reverse(d);
        long[] t = {e.x(), e.y(), e.z()};
        // (something in reach only past the tip: the lead may bend round it, the search decides; none: something is in
        // reach at the pin's tip itself, a cable left on it say)
        if (approachCost(space, kind, t, d) != null) return false;
        long[] p = t;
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
        if (space.solid(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2])) return false;
        // (at the tip itself: only if the line's first step is what's in the way)
        for (int f = 0; f < 6; f++)
            if (CableRouter.axis(f) != CableRouter.axis(d) && surfaceStepBlocked(space, kind, p, f, r, true)) return true;
        return false;
    }

    /** Why a search ran out of its budget (expansions or time), for the kit's note line (wording Neon's). */
    static final String GAVE_UP = "too far or tangled";

    /** A note's air allowance: "max gap 1.25 blocks" (KitItem.blocksText, so it reads as every other kit length). */
    static String maxGap(int voxels) {
        return "max gap " + KitItem.blocksText(voxels);
    }

    /** A surface search state: the point, the face it lies against, the last move (-1 just after a corner), and the
     *  voxels since the last support (0 on a support; only kinds with an air allowance leave it). */
    record SKey(long x, long y, long z, int attach, int dir, int air) {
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

    /**
     * The cable's cross-section swept from p one step along d (world voxels), with its clearance (on the support side
     * too for a step in the air). Its own voxels must be free. On a support the clearance is kept from what is in the
     * way but no cable (Space.bare); in the air only from hard things, so it may pass beside or over pipes and other
     * parts (one part per voxel; Baughn 2026-11-30, D3). Cables lie directly beside and on each other, and over pins'
     * contacts (Baughn 2026-12-02: the no-adjacent rule goes): frozen links come only from joints, and a laid route
     * records them only between its pieces and at its ends (VoxelNode.midRouteOk). Under the rules (linksFrozen off)
     * such contact links.
     */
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
        if (inAir ? space.hard(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]) : space.bare(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2])) return true;
        // (the cable's own voxels)
        long[] ol = lo.clone(), oh = hi.clone();
        ol[w] = p[w] - width / 2;
        oh[w] = p[w] + (width - width / 2);
        if (attach % 2 == 0) {
            ol[n] = p[n];
            oh[n] = p[n] + height;
        } else {
            ol[n] = p[n] - height;
            oh[n] = p[n];
        }
        return space.blocked(ol[0], ol[1], ol[2], oh[0], oh[1], oh[2]);
    }

    /**
     * May a cable on plane `plane` (its coordinate on the normal axis) lie on the box: ground (solid, or a support's:
     * Space.ground). On a block's face the layer is the next block's: there it lies on a support only flush, a support's
     * voxel in the layer itself (no pad across a face; Rests.of; Baughn 2026-12-04: rests may cross a face).
     */
    static boolean held(CableRouter.Space space, long plane, int axis, int away, long x0, long y0, long z0, long x1, long y1, long z1) {
        if (space.solid(x0, y0, z0, x1, y1, z1)) return true;
        if (Math.floorMod(plane, 16) == 0) return space.ground(x0, y0, z0, x1, y1, z1) && space.support(x0, y0, z0, x1, y1, z1);
        if (!space.ground(x0, y0, z0, x1, y1, z1)) return false;
        // (on a support: one of its voxels in the layer (flush) or in the layer beyond it, away from the cable (a pad's): as
        // Rests.of records a rest, so no step is held by a grown box's corner alone)
        if (space.support(x0, y0, z0, x1, y1, z1)) return true;
        long[] lo = {x0, y0, z0}, hi = {x1, y1, z1};
        lo[axis] += away;
        hi[axis] += away;
        return space.support(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    /** Is what's under a step from p along d held (one voxel deep on attach's side, the cable's width: held)? */
    static boolean surfaceSupported(CableRouter.Space space, RouteKind kind, long[] p, int attach, int d) {
        long[] b = under(kind, p, attach, d);
        int n = CableRouter.axis(attach);
        return held(space, p[n], n, attach % 2 == 0 ? -1 : 1, b[0], b[1], b[2], b[3], b[4], b[5]);
    }

    /** surfaceSupported by what is solid alone, not a support part's ground (CableHang keeps rests from peeling). */
    static boolean surfaceOnSolid(CableRouter.Space space, RouteKind kind, long[] p, int attach, int d) {
        long[] b = under(kind, p, attach, d);
        return space.solid(b[0], b[1], b[2], b[3], b[4], b[5]);
    }

    /** The voxel layer under a step from p along d, the cable's width across: {x0, y0, z0, x1, y1, z1}. */
    static long[] under(RouteKind kind, long[] p, int attach, int d) {
        int width = kind.width(), lattice = kind.lattice();
        int n = CableRouter.axis(attach), along = CableRouter.axis(d), w = 3 - n - along;
        long[] lo = new long[3], hi = new long[3];
        lo[along] = Math.min(p[along], p[along] + CableRouter.DV[d][along] * lattice);
        hi[along] = Math.max(p[along], p[along] + CableRouter.DV[d][along] * lattice);
        lo[w] = p[w] - width / 2;
        hi[w] = p[w] + (width - width / 2);
        lo[n] = attach % 2 == 0 ? p[n] - 1 : p[n];
        hi[n] = lo[n] + 1;
        return new long[]{lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]};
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
        // (the support's side: a cable on the plane p[n]; the cable's side: a wall it may turn up onto, on the plane p[ea])
        // (a corner's probe of one voxel: a grown box's corner counts, so a cable turns round a support's grown edge; the
        // steps either side are held only beside the support itself: surfaceSupported)
        // (on a block face, a support across it counts flush only, as held has it)
        long plane = supportSide ? p[n] : p[ea];
        if (space.solid(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2])) return true;
        return Math.floorMod(plane, 16) == 0 ? space.ground(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]) && space.support(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2])
            : space.ground(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    /** The knuckle round an outer corner at p (a box at the edge, in the block round the corner): free, and its clearance
     *  free of what is in the way but no cable (Space.bare, as a step on a support). */
    static boolean knuckleBlocked(CableRouter.Space space, RouteKind kind, long[] p, int attach, int e) {
        return knuckleBox(space, kind, p, attach, e, kind.clearance(), true) || knuckleBox(space, kind, p, attach, e, 0, false);
    }

    /**
     * The reach of a run on face attach arriving at p along d past p, at a corner along whose edge it runs (an inner
     * corner, a lift-off, an outer corner inside a block): CableRouter.pieces stretches it by the half of its width on
     * d's side (alongEdge), its own cross-section, to meet the next run's. Its step swept only up to p
     * (surfaceStepBlocked). Is any of those voxels in the way? (Merge queue #179-#182: a cable rising under a top slab's
     * overhang turned onto the slab's corner as a wall, its riser's stretch inside the slab.)
     */
    static boolean edgeReachBlocked(CableRouter.Space space, RouteKind kind, long[] p, int attach, int d) {
        return edgeReachBlocked(space, kind, p, attach, d, edgeReach(kind, d));
    }

    /** How far a run reaches past a corner's point along d: the half of its width on that side. */
    static int edgeReach(RouteKind kind, int d) {
        return d % 2 == 1 ? kind.width() - kind.width() / 2 : kind.width() / 2;
    }

    /** ... by h voxels. */
    static boolean edgeReachBlocked(CableRouter.Space space, RouteKind kind, long[] p, int attach, int d, int h) {
        int width = kind.width(), height = kind.height();
        if (h == 0) return false;
        int n = CableRouter.axis(attach), along = CableRouter.axis(d), w = 3 - n - along;
        long[] lo = new long[3], hi = new long[3];
        lo[along] = d % 2 == 1 ? p[along] : p[along] - h;
        hi[along] = lo[along] + h;
        lo[w] = p[w] - width / 2;
        hi[w] = p[w] + (width - width / 2);
        lo[n] = attach % 2 == 0 ? p[n] : p[n] - height;
        hi[n] = lo[n] + height;
        return space.blocked(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    private static boolean knuckleBox(CableRouter.Space space, RouteKind kind, long[] p, int attach, int e, int clearance, boolean bare) {
        int width = kind.width(), height = kind.height();
        int n = CableRouter.axis(attach), ea = CableRouter.axis(e), w = 3 - n - ea;
        long[] lo = new long[3], hi = new long[3];
        lo[w] = p[w] - width / 2 - clearance;
        hi[w] = p[w] + (width - width / 2) + clearance;
        if (attach % 2 == 0) { lo[n] = p[n]; hi[n] = p[n] + height + clearance; }
        else { lo[n] = p[n] - height - clearance; hi[n] = p[n]; }
        if (e % 2 == 1) { lo[ea] = p[ea]; hi[ea] = p[ea] + height + clearance; }
        else { lo[ea] = p[ea] - height - clearance; hi[ea] = p[ea]; }
        return bare ? space.bare(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]) : space.blocked(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    // --- FREE kinds (pipes): directions are faces, as the cables' (CableRouter.DV, axis) ---

    /** A route through the middle of blocks from start through the waypoints to end; off-lattice ports jog onto it. Within
     *  budgetMs, and within the budget and cancel of the job it is part of, if any (SurfaceRouter.within). */
    static PipeRouter.Result free(PipeRouter.Space space, RouteKind kind, PipeRouter.End start, List<PipeRouter.End> waypoints,
                                  PipeRouter.End end, long budgetMs) {
        return free(space, kind, start, waypoints, end, budgetMs, (s, at) -> s);
    }

    /** What the legs after the first of a free route read (PipeLegs: a route's own earlier legs in the way). */
    interface Legs {
        /** s as the leg that begins at at reads it. */
        PipeRouter.Space of(PipeRouter.Space s, LegStart at);

        /** The leg the search begins at, the legs before it staying as they are there; null: the route's first. */
        default LegStart start() {
            return null;
        }
    }

    /** Where a leg after the first begins: its number (1 up), the route before it (from its start, a port's jog too; at
     *  least a point) and the direction it may not double back on: the last step's, however short the leg it was on. */
    record LegStart(int leg, List<long[]> before, int dir) {
    }

    /** ... each leg after the first in the space legs makes for it. (The jogs are the space's own: replayFree has them so.) */
    static PipeRouter.Result free(PipeRouter.Space space, RouteKind kind, PipeRouter.End start, List<PipeRouter.End> waypoints,
                                  PipeRouter.End end, long budgetMs, Legs legs) {
        long deadline = SurfaceRouter.deadline(budgetMs);
        LAST_EXPANSIONS.set(0);   // (none, if the first leg is shut)
        try {
            Jogs j = jogs(space, kind, start, end);
            List<long[]> tail = j.tail;
            PipeRouter.Result inner = freeLegs(space, kind, j.start, waypoints, j.end, deadline, j.head, legs);
            if (inner.error != null || tail == null) return inner;
            List<long[]> pts = new ArrayList<>(inner.points);
            for (int i = tail.size() - 2; i >= 0; i--) pts.add(tail.get(i));
            return new PipeRouter.Result(PipeRouter.simplify(pts), null);
        } catch (PipeRouter.GaveUp e) {
            return new PipeRouter.Result(null, GAVE_UP);
        }
    }

    /** A route's ends on the lattice, and the way from each port off it (jog: a device's drawn flange between the lattice's
     *  points; straight out, then across onto it), or null: the end is where it was. */
    private record Jogs(PipeRouter.End start, PipeRouter.End end, List<long[]> head, List<long[]> tail) {
    }

    private static Jogs jogs(PipeRouter.Space space, RouteKind kind, PipeRouter.End start, PipeRouter.End end) {
        List<long[]> head = jog(space, kind, start), tail = jog(space, kind, end);
        return new Jogs(head == null ? start : last(head), tail == null ? end : last(tail), head, tail);
    }

    /** The last of a jog's points, as a free end. */
    private static PipeRouter.End last(List<long[]> jog) {
        long[] r = jog.get(jog.size() - 1);
        return new PipeRouter.End(r[0], r[1], r[2], -1);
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
        int along = CableRouter.axis(e.dir());
        boolean off = false;
        for (int a = 0; a < 3; a++) if (Math.floorMod(p[a], lattice) != 0) off = true;
        if (!off || Math.floorMod(p[along], lattice) != 0) return null;
        long[] q = {p[0] + CableRouter.DV[e.dir()][0] * lattice, p[1] + CableRouter.DV[e.dir()][1] * lattice, p[2] + CableRouter.DV[e.dir()][2] * lattice};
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

    /** May a run leave port e (or, the other way, arrive in it): the search's first step straight out, or its jog? */
    static boolean open(PipeRouter.Space space, RouteKind kind, PipeRouter.End e) {
        long[] p = {e.x(), e.y(), e.z()};
        for (long v : p) if (Math.floorMod(v, kind.lattice()) != 0) return jog(space, kind, e) != null;
        return freeRefused(space, kind, p, -1, e.dir()) == null;
    }

    /** Lattice points shut looks at from a leg's end: more than a pocket a pipe doesn't fit out of has, few to a search. */
    private static final int POCKET = 64;

    /**
     * Is a leg's end b shut in from its start a: every step into it refused (a port's: the one straight into it), or every
     * way back from there at its end within POCKET points? Any direction is taken from each point, doubling back too, so what
     * the search finds is never refused; one it isn't sure of is left to it.
     */
    private static boolean shut(PipeRouter.Space space, RouteKind kind, PipeRouter.End a, PipeRouter.End b) {
        List<PipeRouter.End> found = new ArrayList<>(List.of(b));
        java.util.Set<PipeRouter.End> seen = new java.util.HashSet<>();
        for (int i = 0; i < found.size(); i++) {
            PipeRouter.End e = found.get(i);
            long[] p = {e.x(), e.y(), e.z()};
            if (at(p, a)) return false;
            for (int d = 0; d < 6; d++) {
                if (e.dir() >= 0 && d != e.dir() || freeRefused(space, kind, p, -1, d) != null) continue;   // (a step in, seen from the end)
                int[] v = CableRouter.DV[d];
                PipeRouter.End q = new PipeRouter.End(p[0] + v[0] * kind.lattice(), p[1] + v[1] * kind.lattice(), p[2] + v[2] * kind.lattice(), -1);
                if (seen.add(q)) found.add(q);
            }
            if (found.size() > POCKET) return false;
        }
        return true;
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

    /** The legs from start to end, one after another, after head: the jog before start, or null. */
    private static PipeRouter.Result freeLegs(PipeRouter.Space space, RouteKind kind, PipeRouter.End start, List<PipeRouter.End> waypoints,
                                              PipeRouter.End end, long deadline, List<long[]> head, Legs legs) {
        List<PipeRouter.End> stops = stops(start, waypoints, end);
        LegStart kept = legs.start();
        List<long[]> pts = new ArrayList<>(kept != null ? kept.before : head == null ? List.of() : head.subList(0, head.size() - 1));
        int arriveDir = kept == null ? -1 : kept.dir;
        for (int leg = kept == null ? 0 : kept.leg; leg + 1 < stops.size(); leg++) {
            PipeRouter.End a = stops.get(leg), b = stops.get(leg + 1);
            // leave a port along its direction; a waypoint continues the way the last leg arrived (no forced bend)
            int leaveDir = leg == 0 ? a.dir() : -1;
            int arrive = arrive(stops, leg);
            PipeRouter.Space s = leg == 0 ? space : legs.of(space, new LegStart(leg, List.copyOf(pts), arriveDir));
            // (a stop with no way in, on the route's own earlier part or in a gap too narrow for this pipe, also one it could
            // move a step or two in, is told at once: in the open the search would go on to its limits)
            List<long[]> p = shut(s, kind, a, b) ? null : freeLeg(s, kind, a, b, leaveDir, arriveDir, arrive, deadline);
            if (p == null) return new PipeRouter.Result(null, leg == 0 && stops.size() == 2 ? "no path" : "no path on leg " + (leg + 1));
            int steps = p.size() - 1;
            if (leg > 0) p.remove(0);
            pts.addAll(p);
            if (steps > 0) arriveDir = PipeRouter.dirOf(pts.get(pts.size() - 2), pts.get(pts.size() - 1));
        }
        return new PipeRouter.Result(PipeRouter.simplify(pts), null);
    }

    private static List<PipeRouter.End> stops(PipeRouter.End start, List<PipeRouter.End> waypoints, PipeRouter.End end) {
        List<PipeRouter.End> stops = new ArrayList<>();
        stops.add(start);
        stops.addAll(waypoints);
        stops.add(end);
        return stops;
    }

    /** The direction a leg must arrive in: into a port, opposite its out-direction; -1 (any) at a waypoint or a free end. */
    private static int arrive(List<PipeRouter.End> stops, int leg) {
        PipeRouter.End b = stops.get(leg + 1);
        return leg + 2 == stops.size() && b.dir() >= 0 ? b.dir() ^ 1 : -1;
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
                    long[] q = {p[0] + CableRouter.DV[d][0] * lattice, p[1] + CableRouter.DV[d][1] * lattice, p[2] + CableRouter.DV[d][2] * lattice};
                    if (out(q, lo, hi)) continue;
                    if (freeRefused(space, kind, p, k.dir(), d) != null) continue;
                    long g = g0 + lattice + (k.dir() >= 0 && k.dir() != d ? kind.bend() : 0) + (freeSupported(space, kind, q, d) ? 0 : kind.unsupported())
                        + (Math.floorDiv(q[0], 16) != Math.floorDiv(p[0], 16) || Math.floorDiv(q[1], 16) != Math.floorDiv(p[1], 16)
                        || Math.floorDiv(q[2], 16) != Math.floorDiv(p[2], 16) ? kind.blockEntered() : 0);
                    push.push(k, new FKey(q[0], q[1], q[2], d), g);
                }
            }, from, PipeRouter.MAX_EXPANSIONS, deadline, SurfaceRouter.cancel());
        if (goal == null) return null;
        List<long[]> path = new ArrayList<>();
        for (FKey c = goal; c != null; c = from.get(c)) path.add(0, new long[]{c.x(), c.y(), c.z()});
        return path;
    }

    /**
     * Why a run at p that came along last (-1: from nowhere) may not go one lattice step along d, or null: the one rule of
     * a free move, asked by the search for every step it tries and by replayFree for every step of a given route.
     */
    static String freeRefused(PipeRouter.Space space, RouteKind kind, long[] p, int last, int d) {
        if (last >= 0 && d == (last ^ 1)) return "doubles back";
        // a run stays inside blocks: it crosses a face plane, never runs in one (or it would straddle two)
        for (int x = 0; x < 3; x++) if (x != CableRouter.axis(d) && Math.floorMod(p[x], 16) == 0) return "runs along a block's face";
        return freeStepBlocked(space, kind, p, d) ? "something is in the way" : null;
    }

    /**
     * Check a free route (points as the router returns them: corners and ends; others on a straight run may be there too)
     * against the rule the search uses, in time linear in its length: from start, along its direction if it is a port (its
     * jog if it is off the lattice), through the waypoints in order to end, into its port the same way, every lattice step
     * freeRefused's. Each leg ends as the search's does, at the first point that satisfies it. Why not, or null. Only the
     * search's margin round a leg isn't asked: a bound of its time, not a rule of the route.
     */
    static String replayFree(PipeRouter.Space space, RouteKind kind, PipeRouter.End start, List<PipeRouter.End> waypoints, PipeRouter.End end,
                             List<long[]> pts) {
        if (pts.isEmpty() || !at(pts.get(0), start)) return "doesn't begin at the start";
        for (int i = 1; i < pts.size(); i++) {
            int axes = 0;
            for (int a = 0; a < 3; a++) if (pts.get(i)[a] != pts.get(i - 1)[a]) axes++;
            if (axes != 1) return "a gap between points";
        }
        Jogs j = jogs(space, kind, start, end);
        List<PipeRouter.End> stops = stops(j.start, waypoints, j.end);
        int lattice = kind.lattice();
        for (PipeRouter.End s : stops)
            if (Math.floorMod(s.x(), lattice) != 0 || Math.floorMod(s.y(), lattice) != 0 || Math.floorMod(s.z(), lattice) != 0) return "an end off the lattice";
        Walk w = new Walk(pts);
        if (j.head != null && !w.along(j.head)) return "doesn't leave the port straight out";
        int last = -1;
        for (int leg = 0; leg + 1 < stops.size(); leg++) {
            PipeRouter.End a = stops.get(leg), b = stops.get(leg + 1);
            int arrive = arrive(stops, leg), dir = last, steps = 0;
            while (!at(w.p, b) || arrive >= 0 && dir != arrive) {
                int d = w.dir();
                if (d < 0) return leg + 2 < stops.size() ? "misses waypoint " + (leg + 1) : at(w.p, b) ? "doesn't end straight into the port" : "doesn't reach the end";
                if (leg == 0 && steps == 0 && a.dir() >= 0 && d != a.dir()) return "doesn't leave the port straight out";
                long[] p = w.p.clone();
                if (!w.go(d, lattice)) return "bends off the lattice";
                String why = freeRefused(space, kind, p, dir, d);
                if (why != null) return why;
                dir = d;
                steps++;
            }
            if (steps > 0) last = dir;
        }
        if (j.tail != null) {
            List<long[]> in = new ArrayList<>(j.tail);
            java.util.Collections.reverse(in);
            if (!w.along(in)) return "doesn't end straight into the port";
        }
        return w.dir() < 0 ? null : "runs on past the end";
    }

    static boolean at(long[] p, PipeRouter.End e) {
        return p[0] == e.x() && p[1] == e.y() && p[2] == e.z();
    }

    /** A place on a route's polyline, moved along it. */
    private static final class Walk {
        final List<long[]> pts;
        final long[] p;
        /** The point ahead. */
        private int next = 1;

        Walk(List<long[]> pts) {
            this.pts = pts;
            p = pts.get(0).clone();
        }

        /** The direction it goes on in, or -1 at the end. */
        int dir() {
            return next < pts.size() ? PipeRouter.dirOf(p, pts.get(next)) : -1;
        }

        /** Go n voxels on; false if it doesn't go straight along d so far. */
        boolean go(int d, long n) {
            while (n > 0) {
                if (dir() != d) return false;
                long left = h(p, pts.get(next)), m = Math.min(n, left);
                for (int a = 0; a < 3; a++) p[a] += CableRouter.DV[d][a] * m;
                if (m == left) next++;
                n -= m;
            }
            return true;
        }

        /** Go along a polyline that begins here; false if the route doesn't. */
        boolean along(List<long[]> line) {
            for (int i = 1; i < line.size(); i++) if (!go(PipeRouter.dirOf(line.get(i - 1), line.get(i)), h(line.get(i - 1), line.get(i)))) return false;
            return true;
        }
    }

    /** Does a run of this bore, moved one lattice step from p along dir, hit anything? */
    static boolean freeStepBlocked(PipeRouter.Space space, RouteKind kind, long[] p, int dir) {
        long h = kind.width() / 2;
        int lattice = kind.lattice();
        long[] q = {p[0] + CableRouter.DV[dir][0] * lattice, p[1] + CableRouter.DV[dir][1] * lattice, p[2] + CableRouter.DV[dir][2] * lattice};
        long[] lo = new long[3], hi = new long[3];
        for (int a = 0; a < 3; a++) {
            // across the bore; along the move only the step itself (a pipe leaving a device's face doesn't reach into it)
            long e = a == CableRouter.axis(dir) ? 0 : h;
            lo[a] = Math.min(p[a], q[a]) - e;
            hi[a] = Math.max(p[a], q[a]) + e;
        }
        return space.blocked(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    /** Does a run at q (moving along d) rest against something on any side across its run? */
    static boolean freeSupported(PipeRouter.Space space, RouteKind kind, long[] q, int d) {
        long h = kind.width() / 2;
        int rest = kind.rest();
        int along = CableRouter.axis(d);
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
