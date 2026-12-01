package mods.eln.node.voxel;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The cable (SURFACE kind) router (router study step 5, 2026-11-30; Baughn 1576958980779937895): an A* over states
 * (lattice point, face it lies against, last move) on Router's moves and costs, in one pass.
 * <ul>
 * <li>Every transition is one rule, {@link Leg#legal}: a step along the face, an inner corner up a wall, a lift-off, an
 * outer corner round the support's edge. The search asks it for each move it tries; {@link #replay} asks it for each
 * move of a given route (the server's check of a route it didn't search itself).</li>
 * <li>Air runs are edges: the state has no air counter. A move that leaves support starts an air stretch, which is
 * walked at once, depth first, through the moves legal() allows an air state (straight on along its direction; an inner
 * corner onto a wall met at any point, which keeps the air; an outer corner, which keeps it too; after either a step in
 * any direction of the new face). Every way out becomes an edge: a supported step (it lands: a state), or the leg's
 * end reached in mid-air (pushed with its air, which carries into the next leg). Nothing else leaves an air state: a
 * lift-off needs air 0. The routes and costs are those of the router before it (two passes with an air counter,
 * LegacySurfaceRouter): equal on the route lab's 202 cases.</li>
 * <li>The core: a state packed in a long (lattice offsets in the leg's box, face, direction), one primitive map from
 * key to node, node arrays, a binary heap on (f, larger g first), a cancel check beside the deadline.</li>
 * <li>World answers come from the space, or through the placement's RouteCache (KitPreview) across preview jobs.</li>
 * </ul>
 */
final class SurfaceRouter {
    private SurfaceRouter() {
    }

    /** Expansions a leg may take (as many as the router before it took in its two passes). */
    static final int MAX_EXPANSIONS = 2 * CableRouter.MAX_EXPANSIONS;

    /** Cost units per voxel on a support: a step costs lattice x UNIT, a bend bend x UNIT, a block entered blockEntered x
     *  UNIT; air surcharges are in these units (RouteKind.cableAir: 1.4x a supported voxel is +8 a 2-voxel step). */
    static final int UNIT = 10;

    /** Moves (legal()'s move argument). */
    static final int STEP = 0, INNER = 1, LIFT = 2, OUTER = 3;

    /** Why a move is refused (legal() returns -1 - the index). Text for replay's report and the validator. */
    static final String[] WHY = {
        "not along the face it lies on",                  // 0
        "doesn't leave the pin along its line",           // 1
        "doubles back",                                   // 2
        "bends in the air",                               // 3
        "leaves the search box",                          // 4
        "runs along a block edge",                        // 5
        "too long in the air",                            // 6
        "something is in the way",                        // 7
        "two corners at one point",                       // 8
        "no wall there to turn up",                       // 9
        "a wall there (an inner corner, not this)",       // 10
        "can't lift off here",                            // 11
        "the support goes on there",                      // 12
        "no support to turn round",                       // 13
        "the corner is in the way",                       // 14
    };

    // --- routing ---

    /**
     * A route along faces from start through the waypoints to end: Router.surface's contract (messages, pin rules,
     * the air carried through mid-air waypoints). cache: the placement's world cache, or null (the space is asked);
     * cancel: checked every 256 expansions (null: never).
     */
    static CableRouter.Result route(CableRouter.Space space, RouteKind kind, CableRouter.End start, List<CableRouter.End> waypoints, CableRouter.End end,
                                    long budgetMs, RouteCache cache, BooleanSupplier cancel) {
        return route(space, space, null, kind, start, waypoints, end, budgetMs, cache, cancel, false);
    }

    /**
     * ... base: the world without the route's joins (what a placement's cache holds), space: with them (asked within
     * NEAR voxels of the join points, near). fallback: first a search on supports only (no air), kept if the search
     * with the air runs out of time or expansions, as the router before did; without it a route the one search can't
     * finish in the budget fails. Clicks route with it (a click has 200 ms on the server thread: in the workshop dump
     * the one search alone failed 208 of 360 clicks the router before laid); the preview, with 1500 ms and the
     * placement's cache, without.
     */
    static CableRouter.Result route(CableRouter.Space space, CableRouter.Space base, List<long[]> near, RouteKind kind, CableRouter.End start,
                                    List<CableRouter.End> waypoints, CableRouter.End end, long budgetMs, RouteCache cache, BooleanSupplier cancel,
                                    boolean fallback) {
        long deadline = System.nanoTime() + budgetMs * 1_000_000;
        Router.Trace trace = Router.TRACE.get();
        // (a pin whose line meets a part before anything a cable could come from: no route can reach it; say so at once
        // rather than search everything: a client test's valve had an old floor cable right under its pin)
        // (the pin's own contact is no wire in the way of a cable to it)
        if (kind.airLimit() > 0 && (end.pin() && Router.lineBlocked(World.wiresFreeNear(space, List.of(end)), kind, end, false)
            || waypoints.isEmpty() && start.pin() && Router.lineBlocked(World.wiresFreeNear(space, List.of(start)), kind, start, true))) {
            Router.LAST_EXPANSIONS.set(0);   // (no search)
            return new CableRouter.Result(null, Router.PIN_BLOCKED);
        }
        // (an end with no face, a pin in mid-air: a route on supports alone rarely reaches it, and that search would take the
        // time the other needs)
        if (fallback && kind.airLimit() > 0 && end.attach() >= 0 && start.attach() >= 0) {
            if (trace != null) trace.pass(false);
            CableRouter.Result onSupport = until(space, base, near, kind.withAir(RouteKind.NO_AIR), start, waypoints, end, deadline, cache, cancel, trace);
            int exp = Router.LAST_EXPANSIONS.get();
            long cost = LAST_COST.get();
            if (trace != null) trace.pass(true);
            CableRouter.Result withAir = until(space, base, near, kind, start, waypoints, end, deadline, cache, cancel, trace);
            Router.LAST_EXPANSIONS.set(Router.LAST_EXPANSIONS.get() + exp);
            if (withAir.error == null || onSupport.error != null) return withAir;
            LAST_COST.set(cost);
            return onSupport;
        }
        if (trace != null) trace.pass(true);
        return until(space, base, near, kind, start, waypoints, end, deadline, cache, cancel, trace);
    }

    /** One search over all legs, until deadline (nanoTime). */
    private static CableRouter.Result until(CableRouter.Space space, CableRouter.Space base, List<long[]> near, RouteKind kind, CableRouter.End start,
                                            List<CableRouter.End> waypoints, CableRouter.End end, long deadline, RouteCache cache, BooleanSupplier cancel,
                                            Router.Trace trace) {
        World w = new World(space, base, near, kind, cache, new long[]{start.x(), start.y(), start.z()});
        List<CableRouter.End> stops = stops(start, waypoints, end);
        w.ends(stops);
        List<CableRouter.Step> out = new ArrayList<>();
        int lastDir = -1;   // (an end has no direction, Baughn 2026-11-30: a device's port is left any way the geometry allows)
        int[] air = {0};   // (voxels off a support at the end of the last leg: a waypoint in mid-air doesn't reset it)
        int expansions = 0;
        try {
            for (int leg = 0; leg + 1 < stops.size(); leg++) {
                CableRouter.End a = stops.get(leg), b = stops.get(leg + 1);
                int attach = out.isEmpty() ? a.attach() : out.get(out.size() - 1).attach();
                Leg l = new Leg(w, a, attach, lastDir, air[0], b, leg == 0, leg + 2 == stops.size());
                List<CableRouter.Step> p;
                Leg back = null;
                try {
                    // the constrained end first: a little of the search from each end. One that runs out of states has
                    // proved there is no route (a dead end, a sealed pocket, an island out of reach): said at once instead
                    // of after the whole search box. The far end's search only proves that; its route isn't taken
                    // reversed (a reversed route's outer corners aren't always legal, nor its knuckles in the same
                    // blocks), so the search from the start goes on
                    p = l.search(air, deadline, cancel, trace, FLOOD);
                    if (p == CAPPED) {
                        back = new Leg(w, flip(b), b.attach(), -1, 0, flip(a).withAttach(attach), true, true);
                        if (back.search(new int[1], deadline, cancel, null, FLOOD) == null) p = null;
                    }
                    if (p == CAPPED) p = l.search(air, deadline, cancel, trace, 0);
                    if (p != null) w.cost += l.cost;
                } finally {
                    expansions += l.expansions + (back == null ? 0 : back.expansions);
                }
                if (p == null) {
                    // (with an air allowance, say how far it reaches: AdventurAgent read "no way" at a 3-block gap as a fault.
                    // Short: the kit's note line is cut at the screen's edges past about 60 characters; wording Neon's)
                    boolean one = stops.size() == 2;
                    String why = (one ? "no path" : "no path on leg " + (leg + 1))
                        + (kind.airLimit() > 0 ? "; max gap " + Router.blocks(kind.airLimit()) + (one ? " blocks" : "") : "");
                    return new CableRouter.Result(null, why);
                }
                if (!out.isEmpty()) p.remove(0);
                out.addAll(p);
                if (out.size() >= 2) lastDir = CableRouter.dirOf(out.get(out.size() - 2), out.get(out.size() - 1));
            }
        } catch (PipeRouter.GaveUp e) {
            return new CableRouter.Result(null, kind.airLimit() > 0 ? Router.GAVE_UP + "; max gap " + Router.blocks(kind.airLimit()) : Router.GAVE_UP);
        } finally {
            Router.LAST_EXPANSIONS.set(expansions);
            LAST_COST.set(w.cost);
        }
        return new CableRouter.Result(CableRouter.simplify(out), null);
    }

    /** Expansions each end's search may take before the other end's is tried (the constrained end). */
    static final int FLOOD = 4000;

    /** Use the blocks' distance in the heuristic (Leg.coarse; a lab switch, to measure it). */
    static boolean COARSE = true;

    /** Leg.search's answer when it stopped at its cap with states left. */
    private static final List<CableRouter.Step> CAPPED = List.of();

    /** An end used the other way round: a direction to leave along becomes one to arrive along. */
    static CableRouter.End flip(CableRouter.End e) {
        return new CableRouter.End(e.x(), e.y(), e.z(), e.attach(), e.dir() < 0 ? -1 : CableRouter.reverse(e.dir()), e.pin(), e.fit());
    }

    /** The cost (UNITs) of this thread's last route found, summed over its legs (lab and tests). */
    static final ThreadLocal<Long> LAST_COST = ThreadLocal.withInitial(() -> 0L);

    private static List<CableRouter.End> stops(CableRouter.End start, List<CableRouter.End> waypoints, CableRouter.End end) {
        List<CableRouter.End> stops = new ArrayList<>();
        stops.add(start);
        stops.addAll(waypoints);
        stops.add(end);
        return stops;
    }

    // --- replay: a route checked move by move ---

    /** A replayed route: the first refused move (step index into the steps, why), or none, and the route's cost. */
    record Replay(String violation, int at, long cost) {
        boolean ok() {
            return violation == null;
        }
    }

    /**
     * Check a route (steps as the router returns them: corners, face changes and ends; any lattice points between on a
     * straight run may be there or not) against the rule the search uses, in time linear in its length: it must start at
     * start on its face, reach each waypoint and then end as the search's goal is reached (the first state that
     * satisfies it), every move between legal(). Returns the first violation, or the route's cost.
     */
    static Replay replay(CableRouter.Space space, RouteKind kind, CableRouter.End start, List<CableRouter.End> waypoints, CableRouter.End end,
                         List<CableRouter.Step> steps) {
        if (steps == null || steps.isEmpty()) return new Replay("no steps", 0, 0);
        World w = new World(space, space, null, kind, null, new long[]{start.x(), start.y(), start.z()});
        List<CableRouter.End> stops = stops(start, waypoints, end);
        w.ends(stops);
        int lattice = kind.lattice();
        CableRouter.Step s0 = steps.get(0);
        if (s0.x() != start.x() || s0.y() != start.y() || s0.z() != start.z()) return new Replay("doesn't begin at the start", 0, 0);
        if (start.attach() >= 0 && s0.attach() != start.attach()) return new Replay("doesn't begin on the start's face", 0, 0);
        for (CableRouter.Step st : steps)
            if (Math.floorMod(st.x(), lattice) != 0 || Math.floorMod(st.y(), lattice) != 0 || Math.floorMod(st.z(), lattice) != 0)
                return new Replay("off the lattice", steps.indexOf(st), 0);
        long[] p = {s0.x(), s0.y(), s0.z()};
        int attach = s0.attach(), dir = -1, air = 0, leg = 0;
        long cost = 0;
        Leg l = new Leg(w, stops.get(0), attach, dir, 0, stops.get(1), true, stops.size() == 2);
        boolean k0 = true, done = false;
        for (int i = 1; i < steps.size(); i++) {
            CableRouter.Step n = steps.get(i);
            if (done) return new Replay("runs on past the end", i, cost);
            long[] q = {n.x(), n.y(), n.z()};
            int moves;   // (lattice steps to n, or 0 for a corner)
            int d = -1;
            if (Arrays.equals(p, q)) {
                if (n.attach() == attach) continue;   // (a repeated point)
                moves = 0;
            } else {
                int axes = 0;
                for (int k = 0; k < 3; k++) if (p[k] != q[k]) axes++;
                if (axes != 1 || n.attach() != attach) return new Replay("a gap between steps", i, cost);
                d = CableRouter.dirOf(new CableRouter.Step(p[0], p[1], p[2], attach, false), n);
                moves = (int) (Math.abs(q[0] - p[0]) + Math.abs(q[1] - p[1]) + Math.abs(q[2] - p[2])) / lattice;
            }
            int left = moves == 0 ? 1 : moves;
            while (left-- > 0) {
                long c;
                if (moves == 0) {
                    if (n.outer()) c = l.legal(p, attach, dir, air, k0, OUTER, CableRouter.reverse(n.attach()));
                    else {
                        c = l.legal(p, attach, dir, air, k0, INNER, n.attach());
                        if (c < 0) {
                            long lift = l.legal(p, attach, dir, air, k0, LIFT, n.attach());
                            if (lift >= 0) c = lift;
                        }
                    }
                } else c = l.legal(p, attach, dir, air, k0, STEP, d);
                if (c < 0) return new Replay(WHY[(int) (-1 - c)], i, cost);
                cost += c;
                p = l.rq.clone();
                attach = l.rAttach;
                dir = l.rDir;
                air = l.rAir;
                k0 = false;
                if (l.goal(p[0], p[1], p[2], attach, dir, l.rOuter, l.rPrev)) {
                    if (++leg + 1 == stops.size()) {
                        done = true;
                        if (left > 0) return new Replay("runs on past the end", i, cost);
                    } else {
                        CableRouter.End a = stops.get(leg), b = stops.get(leg + 1);
                        l = new Leg(w, a, attach, dir, air, b, false, leg + 2 == stops.size());
                        k0 = true;
                    }
                }
            }
        }
        if (!done) return new Replay(leg + 1 == stops.size() - 1 ? "doesn't reach the end" : "misses waypoint " + (leg + 1), steps.size() - 1, cost);
        return new Replay(null, -1, cost);
    }

    // --- the world, through a cache ---

    /** Router's predicates for one kind, answered through a RouteCache (the route's own space near its joins). */
    static final class World {
        final CableRouter.Space space, base;
        final List<long[]> near;
        final RouteKind kind;
        final RouteCache cache;
        final RouteCache.Memo memo;
        long cost;
        private long lastKey = -1;
        private int lastSlot;
        private static final int SLOTS = 1 << 14;
        private final long[] slotKeys = new long[SLOTS];
        private final int[] slotVals = new int[SLOTS];
        {
            Arrays.fill(slotKeys, -1);
        }
        private long lx = Long.MIN_VALUE, ly, lz, lKnown, lValue;
        private int la;

        /** Within this many voxels (each axis) of a join point the route's own space is asked, uncached: the joins free
         *  the old run within JoinRun.REACH and a cube round the point (CablePlacer.around), and a query reaches a few
         *  voxels from its point. */
        static final int NEAR = 32;

        World(CableRouter.Space space, CableRouter.Space base, List<long[]> near, RouteKind kind, RouteCache cache, long[] origin) {
            this.space = space;
            this.base = base;
            this.near = near == null || near.isEmpty() ? null : near;
            this.kind = kind;
            this.cache = cache;
            memo = cache == null ? null : cache.memo(kind, origin);
        }

        /** The route's ends: an air step near one may touch its wires (the pin or cable it connects to there). */
        private long[][] ends = new long[0][];
        private CableRouter.Space endsFree;

        /** Within this many voxels (each axis) of an end, an air step's box may meet wires. */
        static final int END_NEAR = 6;

        void ends(List<CableRouter.End> stops) {
            ends = new long[stops.size()][];
            for (int i = 0; i < ends.length; i++) ends[i] = new long[]{stops.get(i).x(), stops.get(i).y(), stops.get(i).z()};
            endsFree = wiresFreeNear(space, stops);
        }

        /** The space with no wires within END_NEAR voxels of these ends (what a cable connects to there). */
        static CableRouter.Space wiresFreeNear(CableRouter.Space sp, List<CableRouter.End> stops) {
            long[][] e = new long[stops.size()][];
            for (int i = 0; i < e.length; i++) e[i] = new long[]{stops.get(i).x(), stops.get(i).y(), stops.get(i).z()};
            return new CableRouter.Space() {
                @Override
                public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                    return sp.blocked(x0, y0, z0, x1, y1, z1);
                }

                @Override
                public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
                    return sp.solid(x0, y0, z0, x1, y1, z1);
                }

                @Override
                public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
                    return sp.hard(x0, y0, z0, x1, y1, z1);
                }

                @Override
                public boolean wires(long x0, long y0, long z0, long x1, long y1, long z1) {
                    for (long[] q : e)
                        if (x0 < q[0] + END_NEAR && q[0] - END_NEAR < x1 && y0 < q[1] + END_NEAR && q[1] - END_NEAR < y1 && z0 < q[2] + END_NEAR && q[2] - END_NEAR < z1)
                            return false;
                    return sp.wires(x0, y0, z0, x1, y1, z1);
                }
            };
        }

        private boolean nearEnd(long[] p) {
            for (long[] q : ends)
                if (Math.abs(p[0] - q[0]) <= END_NEAR + 4 && Math.abs(p[1] - q[1]) <= END_NEAR + 4 && Math.abs(p[2] - q[2]) <= END_NEAR + 4) return true;
            return false;
        }

        boolean sup(long[] p, int attach, int d) {
            return ask(0, p, attach, d);
        }

        boolean blocked(long[] p, int attach, int d, boolean inAir) {
            // (in the air near an end: its own wires don't count, uncached since they differ by route)
            if (inAir && endsFree != null && nearEnd(p)) return Router.surfaceStepBlocked(endsFree, kind, p, attach, d, true);
            return ask(inAir ? 2 : 1, p, attach, d);
        }

        boolean wall(long[] p, int attach, int e) {
            return ask(3, p, attach, e);
        }

        boolean beyond(long[] p, int attach, int e) {
            return ask(4, p, attach, e);
        }

        boolean knuckle(long[] p, int attach, int e) {
            return ask(5, p, attach, e);
        }

        private boolean ask(int pred, long[] p, int attach, int d) {
            if (memo == null) {
                // (no placement cache: the space is asked, once per state's point and face for each answer)
                if (p[0] != lx || p[1] != ly || p[2] != lz || attach != la) {
                    lx = p[0];
                    ly = p[1];
                    lz = p[2];
                    la = attach;
                    lKnown = 0;
                    lValue = 0;
                }
                long bit = 1L << 6 * pred + d;
                if ((lKnown & bit) != 0) return (lValue & bit) != 0;
                boolean r = compute(space, pred, p, attach, d);
                lKnown |= bit;
                if (r) lValue |= bit;
                return r;
            }
            if (near != null)
                for (long[] j : near)
                    if (Math.abs(p[0] - j[0]) <= NEAR && Math.abs(p[1] - j[1]) <= NEAR && Math.abs(p[2] - j[2]) <= NEAR) {
                        cache.misses++;
                        return compute(space, pred, p, attach, d);
                    }
            long k = memo.key(p);
            if (k < 0) {
                cache.misses++;
                return compute(space, pred, p, attach, d);
            }
            // (the moves of one state all ask about its point and face: its slot is kept at hand; and recent slots in a
            // small direct-mapped table, before the memo's hash)
            int slot;
            if (k == lastKey) slot = lastSlot;
            else {
                int i = (int) (k ^ k >>> 21 ^ k >>> 42) & (SLOTS - 1);
                if (slotKeys[i] == k) slot = slotVals[i];
                else {
                    slot = memo.slot(k);
                    slotKeys[i] = k;
                    slotVals[i] = slot;
                }
            }
            lastKey = k;
            lastSlot = slot;
            long bit = 1L << 6 * pred + d;
            int at = 14 * slot + 2 * (attach + 1);
            long[] b = memo.bits;
            if ((b[at] & bit) != 0) {
                cache.hits++;
                return (b[at + 1] & bit) != 0;
            }
            cache.misses++;
            boolean r = compute(base, pred, p, attach, d);
            b = memo.bits;
            b[at] |= bit;
            if (r) b[at + 1] |= bit;
            return r;
        }

        /** What the placement cache knows of point p: the start of its 14 longs in memo.bits (RouteCache.Memo.slot), or
         *  -1 (none: no cache, near a join, far from its origin, not asked yet). */
        int known(long[] p) {
            if (memo == null) return -1;
            if (near != null)
                for (long[] j : near)
                    if (Math.abs(p[0] - j[0]) <= NEAR && Math.abs(p[1] - j[1]) <= NEAR && Math.abs(p[2] - j[2]) <= NEAR) return -1;
            long k = memo.key(p);
            if (k < 0) return -1;
            int slot = memo.slots.get(k);
            return slot < 0 ? -1 : 14 * slot;
        }

        private boolean compute(CableRouter.Space s, int pred, long[] p, int attach, int d) {
            return switch (pred) {
                case 0 -> Router.surfaceSupported(s, kind, p, attach, d);
                case 1 -> Router.surfaceStepBlocked(s, kind, p, attach, d, false);
                case 2 -> Router.surfaceStepBlocked(s, kind, p, attach, d, true);
                case 3 -> Router.solidBeyond(s, kind, p, attach, d, false);
                case 4 -> Router.solidBeyond(s, kind, p, attach, d, true);
                default -> Router.knuckleBlocked(s, kind, p, attach, d);
            };
        }
    }

    // --- one leg ---

    /** One leg from a to b: its box, its end rules, the move rule, and the search. */
    static final class Leg {
        final World w;
        final CableRouter.Space space;
        final RouteKind kind;
        final CableRouter.End a, b;
        final int lattice, attach0, lastDir, air0, pinLeave, pinArrive;
        final long[] s, t, lo, hi;
        final int ny, nz;
        /** log2 of the lattice, or -1 if it isn't a power of two (pack divides then). */
        final int lsh;
        int expansions;

        /** attach0: the face at a, or -1 for none (a pin in mid-air: the leg starts on every face there). */
        /** first, last: the route's first and last leg (where its start and end pins are). */
        Leg(World w, CableRouter.End a, int attach0, int lastDir, int air0, CableRouter.End b, boolean first, boolean last) {
            this.w = w;
            space = w.space;
            kind = w.kind;
            this.a = a;
            this.b = b;
            this.attach0 = attach0;
            this.lastDir = lastDir;
            this.air0 = air0;
            lattice = kind.lattice();
            s = new long[]{a.x(), a.y(), a.z()};
            t = new long[]{b.x(), b.y(), b.z()};
            lo = new long[3];
            hi = new long[3];
            for (int i = 0; i < 3; i++) {
                lo[i] = Math.min(s[i], t[i]) - kind.margin();
                hi[i] = Math.max(s[i], t[i]) + kind.margin();
            }
            ny = (int) ((hi[1] - lo[1]) / lattice + 1);
            nz = (int) ((hi[2] - lo[2]) / lattice + 1);
            lsh = Integer.bitCount(lattice) == 1 ? Integer.numberOfTrailingZeros(lattice) : -1;
            // (a pin is the one end with a direction: today's link rule wires a cable to it only if it covers the voxel past
            // its tip, which a cable does arriving along its line; until joints alone decide links, #409)
            pinLeave = first && a.pin() ? a.dir() : -1;
            pinArrive = last && b.pin() ? b.dir() : -1;
        }

        // legal()'s result: the state reached
        final long[] rq = new long[3];
        int rAttach, rDir, rAir, rPrev;
        boolean rOuter;

        /**
         * The one transition rule: may the state (p, attach, dir, air; k0: the leg's first state) make this move (STEP
         * along d, INNER corner up a wall toward d, LIFT off toward d, OUTER corner round the support's edge toward d)?
         * Its cost (UNIT per voxel stepped, the air surcharge, bends and blocks entered in UNITs), the state reached in
         * rq/rAttach/rDir/rAir/rOuter/rPrev; or -1 - the index of why not (WHY).
         */
        long legal(long[] p, int attach, int dir, int air, boolean k0, int move, int d) {
            int n = CableRouter.axis(attach);
            if (CableRouter.axis(d) == n) return -1;
            if (move == STEP) {
                if (k0 && pinLeave >= 0 && d != pinLeave) return -2;
                if (dir >= 0 && d == CableRouter.reverse(dir)) return -3;
                // in the air a run goes straight on: one straight line from where it leaves a support to where it lands
                if (air > 0 && dir >= 0 && d != dir) return -4;
                long qx = p[0] + CableRouter.DV[d][0] * lattice, qy = p[1] + CableRouter.DV[d][1] * lattice, qz = p[2] + CableRouter.DV[d][2] * lattice;
                if (qx < lo[0] || qy < lo[1] || qz < lo[2] || qx > hi[0] || qy > hi[1] || qz > hi[2]) return -5;
                // a cable stays inside its block: it crosses a block's edge, never runs along one
                if ((p[3 - n - CableRouter.axis(d)] & 15) == 0) return -6;
                int nAir = 0, airCost = 0;
                rq[0] = qx;
                rq[1] = qy;
                rq[2] = qz;
                if (!ask(0, p, attach, d)) {
                    // off a support: within the air allowance (from the last support, a pin's too), at its cost, with clearance on the support side too
                    nAir = air + lattice;
                    airCost = kind.airCost(nAir);
                    if (airCost < 0) return -7;
                    if (ask(2, p, attach, d)) return -8;
                } else if (ask(1, p, attach, d)) return -8;
                // (a block entered: CableRouter.cell of p toward d and of q back toward p differ; only along d can they)
                int ax = CableRouter.axis(d);
                boolean entered = cellAlong(p[ax], d) != cellAlong(rq[ax], CableRouter.reverse(d));
                rAttach = attach;
                rDir = d;
                rAir = nAir;
                rOuter = false;
                rPrev = attach;
                return (long) lattice * UNIT + airCost + (dir >= 0 && dir != d ? kind.bend() * UNIT : 0)
                    + (entered ? kind.blockEntered() * UNIT : 0);
            }
            // corners: not two at one point (a run of no length; two inner corners turned a cable through a diagonal edge)
            if (dir < 0 && !k0 || k0 && pinLeave >= 0) return -9;
            rq[0] = p[0];
            rq[1] = p[1];
            rq[2] = p[2];
            rDir = -1;
            rPrev = attach;
            rOuter = false;
            boolean wall = ask(3, p, attach, d);
            if (move == INNER) {
                if (!wall) return -10;
                rAttach = d;
                rAir = air;
                return (long) kind.bend() * UNIT;
            }
            if (wall) return -11;
            if (move == LIFT) {
                // lifting off: up off the face, as if a wall stood straight ahead; only from a support, and only ahead (or
                // anywhere at a leg's start, which has no way ahead: as a route arriving down onto it turns in there)
                if (!(kind.airLimit() > 0 && air == 0 && (d == dir || k0 && dir < 0))) return -12;
                rAttach = d;
                rAir = 0;
                return (long) kind.bend() * UNIT;
            }
            // outer corner: round the support's edge onto its face toward d
            if (ask(4, p, attach, d)) return -13;
            if (!ask(4, p, attach, CableRouter.reverse(d))) return -14;
            if (ask(5, p, attach, d)) return -15;
            rAttach = CableRouter.reverse(d);
            rAir = air;
            rOuter = true;
            return (long) kind.bend() * UNIT;
        }

        /**
         * A world answer (World's predicates by number) for state point p on face attach toward d, kept in p's record for
         * the leg (one record per point: one probe for all its faces and directions; the placement's cache, or the space,
         * asked once per point, face and answer).
         */
        boolean ask(int pred, long[] p, int attach, int d) {
            // (the moves of one state all ask about its point: its record kept at hand, no index arithmetic)
            int rec;
            if (p[0] == lastX && p[1] == lastY && p[2] == lastZ) rec = lastRec;
            else {
                rec = recOf((int) (pack(p[0], p[1], p[2], 0, 0) >>> 6));
                lastX = p[0];
                lastY = p[1];
                lastZ = p[2];
                lastRec = rec;
            }
            int at = rec * 14 + (attach + 1) * 2;
            long bit = 1L << 6 * pred + d;
            if ((recMemo[at] & bit) != 0) return (recMemo[at + 1] & bit) != 0;
            // (first time at this point: take all the placement cache knows of it, every face, at once; bit 63 marks it)
            if (recMemo[at] >= 0) {
                int from = w.known(p), base = rec * 14;
                for (int i = 0; i < 14; i += 2) {
                    if (from >= 0) {
                        recMemo[base + i] |= w.memo.bits[from + i];
                        recMemo[base + i + 1] |= w.memo.bits[from + i + 1];
                    }
                    recMemo[base + i] |= Long.MIN_VALUE;
                }
                if ((recMemo[at] & bit) != 0) return (recMemo[at + 1] & bit) != 0;
            }
            boolean r = switch (pred) {
                case 0 -> w.sup(p, attach, d);
                case 1 -> w.blocked(p, attach, d, false);
                case 2 -> w.blocked(p, attach, d, true);
                case 3 -> w.wall(p, attach, d);
                case 4 -> w.beyond(p, attach, d);
                default -> w.knuckle(p, attach, d);
            };
            recMemo[at] |= bit;
            if (r) recMemo[at + 1] |= bit;
            return r;
        }

        private long lastX = Long.MIN_VALUE, lastY, lastZ;
        private int lastRec;

        /** CableRouter.cell's coordinate along a step's own axis, toward (a direction on that axis). */
        static long cellAlong(long v, int toward) {
            return (v >> 4) - ((toward & 1) == 0 && (v & 15) == 0 ? 1 : 0);
        }

        /** Is this state the leg's end? At t, on its face (any face for an end with none). An end has no direction: it
         *  is reached any way the geometry allows (Baughn 2026-11-30: "these are voxels; why do they have
         *  orientation?"), so a route and its reverse cost the same; but a pin, reached along its line (pinArrive). */
        boolean goal(long x, long y, long z, int attach, int dir, boolean out, int prevAtt) {
            return x == t[0] && y == t[1] && z == t[2] && (b.attach() < 0 || attach == b.attach()) && (pinArrive < 0 || dir == pinArrive);
        }

        // --- the search's nodes ---
        long[] key = new long[1 << 10], g = new long[1 << 10];
        int[] parent = new int[1 << 10], air = new int[1 << 10], prevAttach = new int[1 << 10];
        boolean[] outer = new boolean[1 << 10];
        Object[] trail = new Object[1 << 10];
        int nodes, pushes, seeds;
        // (the states' nodes by point: an open-addressing table from a point's lattice index to a record of 64 node slots,
        // one per face and direction, so a point's states sit together and one probe finds them)
        private int[] ptKeys = filled(1 << 12), ptRec = new int[1 << 12];
        private int ptCount;
        int[] recNodes = filled(64 << 10);

        private static int[] filled(int n) {
            int[] a = new int[n];
            Arrays.fill(a, -1);
            return a;
        }

        /** Per point record: its world answers (7 faces x known, value). */
        long[] recMemo = new long[14 << 10];

        /** The slot in recNodes of state key k (its point's record made if new). */
        int slotOf(long k) {
            return recOf((int) (k >>> 6)) << 6 | (int) (k & 63);
        }

        /** The record of the point with lattice index li, made if new. */
        int recOf(int li) {
            int mask = ptKeys.length - 1;
            int i = (li * 0x9E3779B1) >>> 7 & mask;
            while (true) {
                int key = ptKeys[i];
                if (key == li) return ptRec[i];
                if (key == -1) break;
                i = i + 1 & mask;
            }
            int rec = ptCount++;
            if ((rec + 1) << 6 > recNodes.length) {
                int old = recNodes.length;
                recNodes = Arrays.copyOf(recNodes, old * 2);
                Arrays.fill(recNodes, old, old * 2, -1);
                recMemo = Arrays.copyOf(recMemo, old / 64 * 14 * 2);
            }
            ptKeys[i] = li;
            ptRec[i] = rec;
            if (ptCount * 2 > ptKeys.length) growPoints();
            return rec;
        }

        private void growPoints() {
            int[] ok = ptKeys, orr = ptRec;
            ptKeys = filled(ok.length * 2);
            ptRec = new int[ok.length * 2];
            int mask = ptKeys.length - 1;
            for (int j = 0; j < ok.length; j++) {
                if (ok[j] == -1) continue;
                int i = (ok[j] * 0x9E3779B1) >>> 7 & mask;
                while (ptKeys[i] != -1) i = i + 1 & mask;
                ptKeys[i] = ok[j];
                ptRec[i] = orr[j];
            }
        }
        /** The least cost each air state (point, face, direction, air) was walked on from. */

        long[] heapP = new long[1 << 10];
        int[] heapN = new int[1 << 10];
        int heapSize;

        long pack(long x, long y, long z, int attach, int dir) {
            long ix, iy, iz;
            if (lsh >= 0) {
                ix = (x - lo[0]) >> lsh;
                iy = (y - lo[1]) >> lsh;
                iz = (z - lo[2]) >> lsh;
            } else {
                ix = (x - lo[0]) / lattice;
                iy = (y - lo[1]) / lattice;
                iz = (z - lo[2]) / lattice;
            }
            return (((ix * ny + iy) * nz + iz) << 6) | ((long) (attach + 1) << 3) | (dir + 1);
        }

        long px(long k) {
            return lo[0] + ((k >>> 6) / ((long) ny * nz)) * lattice;
        }

        long py(long k) {
            return lo[1] + (((k >>> 6) / nz) % ny) * lattice;
        }

        long pz(long k) {
            return lo[2] + ((k >>> 6) % nz) * lattice;
        }

        static int attachOf(long k) {
            return (int) ((k >>> 3) & 7) - 1;
        }

        static int dirOf(long k) {
            return (int) (k & 7) - 1;
        }

        /**
         * The heuristic: Manhattan distance (every step costs at least its length) + bend x the least number of bend
         * charges. Admissible: the two parts bound disjoint parts of the cost (base step length, bend surcharges; air
         * surcharges and blocks entered only add). For the
         * bends: a route that must still move along k axes makes at least k - 1 changes of moving axis, and k when its
         * last move's axis isn't one of them or points away from t (it can't reverse in place). Each change of axis is
         * paid for: a step in a direction other than the state's dir costs a bend, and a step with no dir before it
         * (dir -1) only follows a corner or lift-off, each of which cost a bend, or is the leg's first move (dir -1
         * there: the k - 1 case). Corners and the arrival rule only add bends.
         */
        long h(long x, long y, long z, int dir) {
            long dx = t[0] - x, dy = t[1] - y, dz = t[2] - z;
            long man = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
            if (coarse != null) {
                int d = coarse(x, y, z);
                if (d == Integer.MAX_VALUE) return UNREACHABLE;
                man = Math.max(man, 16L * (d - 3));
            }
            int k = (dx != 0 ? 1 : 0) + (dy != 0 ? 1 : 0) + (dz != 0 ? 1 : 0);
            int bends = 0;
            if (k > 0) {
                bends = k - 1;
                if (dir >= 0) {
                    int ax = CableRouter.axis(dir);
                    long along = ax == 0 ? dx : ax == 1 ? dy : dz;
                    if (!(along != 0 && (dir % 2 == 1) == (along > 0))) bends = k;
                }
            }
            return man * UNIT + (long) kind.bend() * UNIT * bends;
        }

        /** h's answer for a state from which the end can't be reached (its blocks cut off from the end's). */
        static final long UNREACHABLE = Long.MAX_VALUE / 4;

        /**
         * The blocks' distance from the end's (block steps, 6 neighbours, through blocks not wholly solid or in the way: a
         * cable's points lie in or on such blocks), in the leg's box and a block round it; MAX_VALUE if cut off. A route from a point
         * whose least distance (over the blocks it touches) is d crosses at least d block boundaries, each axis's at
         * least 16 voxels apart, so it is at least 16 (d - 3) voxels long: the heuristic's other lower bound on length,
         * beside Manhattan's (it sees walls).
         */
        int[] coarse;
        int cx0, cy0, cz0, cnx, cny, cnz;

        void buildCoarse() {
            cx0 = (int) Math.floorDiv(lo[0], 16) - 1;
            cy0 = (int) Math.floorDiv(lo[1], 16) - 1;
            cz0 = (int) Math.floorDiv(lo[2], 16) - 1;
            cnx = (int) Math.floorDiv(hi[0], 16) + 2 - cx0;
            cny = (int) Math.floorDiv(hi[1], 16) + 2 - cy0;
            cnz = (int) Math.floorDiv(hi[2], 16) + 2 - cz0;
            int n = cnx * cny * cnz;
            int[] d = new int[n];
            Arrays.fill(d, Integer.MAX_VALUE);
            boolean[] open = new boolean[n], known = new boolean[n];
            int[] queue = new int[n];
            int head = 0, tail = 0;
            for (int[] c : touching(t[0], t[1], t[2])) {
                int i = cidx(c[0], c[1], c[2]);
                if (i < 0 || d[i] == 0 || !open(i, c, open, known)) continue;
                d[i] = 0;
                queue[tail++] = i;
            }
            while (head < tail) {
                int i = queue[head++];
                int x = i / (cny * cnz), y = (i / cnz) % cny, z = i % cnz;
                for (int[] v : CableRouter.DV) {
                    int nx = x + v[0], ny2 = y + v[1], nz2 = z + v[2];
                    if (nx < 0 || ny2 < 0 || nz2 < 0 || nx >= cnx || ny2 >= cny || nz2 >= cnz) continue;
                    int j = (nx * cny + ny2) * cnz + nz2;
                    if (d[j] != Integer.MAX_VALUE || !open(j, new int[]{nx + cx0, ny2 + cy0, nz2 + cz0}, open, known)) continue;
                    d[j] = d[i] + 1;
                    queue[tail++] = j;
                }
            }
            coarse = d;
        }

        private boolean open(int i, int[] c, boolean[] open, boolean[] known) {
            if (!known[i]) {
                known[i] = true;
                long x = c[0] * 16L, y = c[1] * 16L, z = c[2] * 16L;
                // (shut: every voxel solid, or every voxel in the way, a machine's block: no cable point lies inside it)
                boolean shut = space.solid(x, y, z, x + 16, y + 16, z + 16);
                if (!shut && space.blocked(x, y, z, x + 16, y + 16, z + 16)) {
                    shut = true;
                    for (int i0 = 0; i0 < 16 && shut; i0 += 4)
                        for (int j0 = 0; j0 < 16 && shut; j0 += 4)
                            for (int k0 = 0; k0 < 16 && shut; k0 += 4)
                                if (!space.blocked(x + i0, y + j0, z + k0, x + i0 + 4, y + j0 + 4, z + k0 + 4)) shut = false;
                }
                open[i] = !shut;
            }
            return open[i];
        }

        private int cidx(int bx, int by, int bz) {
            int x = bx - cx0, y = by - cy0, z = bz - cz0;
            if (x < 0 || y < 0 || z < 0 || x >= cnx || y >= cny || z >= cnz) return -1;
            return (x * cny + y) * cnz + z;
        }

        /** The blocks a point lies in or on (two along each axis it lies on a block boundary of). */
        private static List<int[]> touching(long x, long y, long z) {
            List<int[]> out = new ArrayList<>();
            long[] p = {x, y, z};
            int[][] opts = new int[3][];
            for (int a = 0; a < 3; a++) {
                int b = (int) Math.floorDiv(p[a], 16);
                opts[a] = Math.floorMod(p[a], 16) == 0 ? new int[]{b - 1, b} : new int[]{b};
            }
            for (int i : opts[0]) for (int j : opts[1]) for (int k : opts[2]) out.add(new int[]{i, j, k});
            return out;
        }

        /** The least coarse distance over the blocks a point touches. */
        int coarse(long x, long y, long z) {
            int bx = (int) (x >> 4), by = (int) (y >> 4), bz = (int) (z >> 4);
            boolean ex = (x & 15) == 0, ey = (y & 15) == 0, ez = (z & 15) == 0;
            int best = Integer.MAX_VALUE;
            for (int i = ex ? -1 : 0; i <= 0; i++)
                for (int j = ey ? -1 : 0; j <= 0; j++)
                    for (int k = ez ? -1 : 0; k <= 0; k++) {
                        int c = cidx(bx + i, by + j, bz + k);
                        if (c >= 0) best = Math.min(best, coarse[c]);
                    }
            return best;
        }

        int node(long k) {
            if (nodes == key.length) {
                int n = nodes * 2;
                key = Arrays.copyOf(key, n);
                g = Arrays.copyOf(g, n);
                parent = Arrays.copyOf(parent, n);
                air = Arrays.copyOf(air, n);
                prevAttach = Arrays.copyOf(prevAttach, n);
                outer = Arrays.copyOf(outer, n);
                trail = Arrays.copyOf(trail, n);
            }
            key[nodes] = k;
            return nodes++;
        }

        /** Heap entries: f in the high bits, then 2^24 - 1 - g (ties go to the larger g), with the node apart. */
        void heapPush(long f, long gg, int n) {
            if (heapSize == heapP.length) {
                heapP = Arrays.copyOf(heapP, heapSize * 2);
                heapN = Arrays.copyOf(heapN, heapSize * 2);
            }
            long p = (f << 24) | ((1L << 24) - 1 - gg);
            int i = heapSize++;
            while (i > 0) {
                int up = (i - 1) >>> 1;
                if (heapP[up] <= p) break;
                heapP[i] = heapP[up];
                heapN[i] = heapN[up];
                i = up;
            }
            heapP[i] = p;
            heapN[i] = n;
        }

        /** The top entry as g << 32 | node. */
        long heapPop() {
            long p0 = heapP[0];
            int n0 = heapN[0];
            long p = heapP[--heapSize];
            int nn = heapN[heapSize];
            int i = 0;
            while (true) {
                int c = 2 * i + 1;
                if (c >= heapSize) break;
                if (c + 1 < heapSize && heapP[c + 1] < heapP[c]) c++;
                if (heapP[c] >= p) break;
                heapP[i] = heapP[c];
                heapN[i] = heapN[c];
                i = c;
            }
            heapP[i] = p;
            heapN[i] = nn;
            return (((1L << 24) - 1 - (p0 & ((1L << 24) - 1))) << 32) | n0;
        }

        /** Offer a state reached at cost gg from node `from` through the air states on the trail (tLen of them). */
        void push(long[] q, int attach, int dir, long gg, int from, boolean out, int prevAtt, int nAir) {
            long k = pack(q[0], q[1], q[2], attach, dir);
            int at = slotOf(k);
            int n = recNodes[at];
            if (n >= 0 && gg >= g[n]) return;
            long hq = h(q[0], q[1], q[2], dir);
            if (hq >= UNREACHABLE) return;   // (cut off from the end)
            if (n < 0) {
                n = node(k);
                recNodes[at] = n;
            }
            g[n] = gg;
            parent[n] = from;
            air[n] = nAir;
            outer[n] = out;
            prevAttach[n] = prevAtt;
            if (tLen == 0) trail[n] = null;
            else {
                List<CableRouter.Step> tr = new ArrayList<>(tLen);
                for (int i = 0; i < tLen; i++) tr.add(new CableRouter.Step(tX[i], tY[i], tZ[i], tA[i], tO[i]));
                trail[n] = tr;
            }
            pushes++;
            heapPush(gg + hq, gg, n);
        }

        /** The leg's states start to end, or null if there is none; air[0] in: ignored (air0), out: the air at the end. */
        /** ... cap: stop after this many more expansions with states left, answering CAPPED; called again, it goes on
         *  (0: no cap). */
        List<CableRouter.Step> search(int[] airOut, long deadline, BooleanSupplier cancel, Router.Trace trace, int cap) {
            for (int i = 0; i < 3; i++) if (Math.floorMod(s[i], lattice) != 0 || Math.floorMod(t[i], lattice) != 0) return null;
            boolean nodesTrace = trace != null && trace.nodes();
            if (!started) {
                started = true;
                if (COARSE) buildCoarse();
                // (a start with no face, a pin in mid-air: on each face there)
                for (int f = attach0 >= 0 ? attach0 : 0; f <= (attach0 >= 0 ? attach0 : 5); f++) {
                    long k0 = pack(s[0], s[1], s[2], f, lastDir);
                    int n0 = node(k0);
                    recNodes[slotOf(k0)] = n0;
                    g[n0] = 0;
                    parent[n0] = -1;
                    air[n0] = air0;
                    prevAttach[n0] = -2;
                    heapPush(h(s[0], s[1], s[2], lastDir), 0, n0);
                }
                seeds = nodes;
            }
            int until = cap > 0 ? expansions + cap : Integer.MAX_VALUE;
            boolean found = false, gaveUp = false, paused = false;
            try {
                while (heapSize > 0) {
                    if (expansions >= until) {
                        paused = true;
                        return CAPPED;
                    }
                    if (++expansions > MAX_EXPANSIONS || System.nanoTime() > deadline
                        || (expansions & 255) == 0 && cancel != null && cancel.getAsBoolean()) {
                        gaveUp = true;
                        throw new PipeRouter.GaveUp();
                    }
                    long e = heapPop();
                    int u = (int) e;
                    long gu = e >>> 32;
                    if (gu > g[u]) {
                        stale++;
                        continue;
                    }
                    long k = key[u];
                    long x = px(k), y = py(k), z = pz(k);
                    int att = attachOf(k), dir = dirOf(k);
                    if (nodesTrace) trace.node(new Router.SKey(x, y, z, att, dir, air[u]), g[u], g[u] + h(x, y, z, dir));
                    if (goal(x, y, z, att, dir, outer[u], prevAttach[u])) {
                        found = true;
                        cost = g[u];
                        airOut[0] = air[u];
                        return path(u);
                    }
                    long[] pu = at(0);
                    pu[0] = x;
                    pu[1] = y;
                    pu[2] = z;
                    tLen = 0;
                    moves(pu, att, dir, air[u], u < seeds, g[u], u);
                }
                return null;
            } finally {
                if (trace != null && !paused) trace.searched(expansions, stale, pushes, found, gaveUp);
            }
        }

        private boolean started;
        /** The cost of the path found. */
        long cost;
        private int stale;

        /** The moves of state (p, attach, dir, air) by legal(), at cost g0 from node `from` through the air states in
         *  the trail: air 0 results are pushed, air states walked on at once (next). */
        void moves(long[] p, int attach, int dir, int air, boolean k0, long g0, int from) {
            int n = CableRouter.axis(attach);
            for (int d = 0; d < 6; d++) {
                if (CableRouter.axis(d) == n) continue;
                long c = legal(p, attach, dir, air, k0, STEP, d);
                if (c >= 0) next(g0 + c, from);
            }
            if (dir < 0 && !k0) return;
            // (legal() decides; the corners it would refuse anyway, most of them, are passed over by the answers it reads
            // first: a wall there means an inner corner and nothing else, a lift-off needs no air and the way ahead, an
            // outer corner needs the support to end there and go on behind)
            for (int e = 0; e < 6; e++) {
                if (CableRouter.axis(e) == n) continue;
                if (ask(3, p, attach, e)) {
                    long c = legal(p, attach, dir, air, k0, INNER, e);
                    if (c >= 0) next(g0 + c, from);
                    continue;
                }
                if (air == 0 && kind.airLimit() > 0 && (e == dir || k0 && dir < 0)) {
                    long c = legal(p, attach, dir, air, k0, LIFT, e);
                    if (c >= 0) next(g0 + c, from);
                }
                if (!ask(4, p, attach, e) && ask(4, p, attach, CableRouter.reverse(e))) {
                    long c = legal(p, attach, dir, air, k0, OUTER, e);
                    if (c >= 0) next(g0 + c, from);
                }
            }
        }

        /** legal()'s result reached at cost gg: a state if on a support (air 0), else an air state walked on (and the
         *  end, if it is the end). */
        void next(long gg, int from) {
            long[] q = at(tLen + 1);
            q[0] = rq[0];
            q[1] = rq[1];
            q[2] = rq[2];
            int attach = rAttach, dir = rDir, nAir = rAir, prev = rPrev;
            boolean out = rOuter;
            if (nAir == 0) {
                push(q, attach, dir, gg, from, out, prev, 0);
                return;
            }
            if (goal(q[0], q[1], q[2], attach, dir, out, prev)) push(q, attach, dir, gg, from, out, prev, nAir);
            // (an air state reached before as cheaply, from this state or another, has been walked on from already: what
            // follows it depends on it alone. Without this, zigzags between walls through corners walked an exponential
            // number of paths)
            long ak = pack(q[0], q[1], q[2], attach, dir) << 6 | nAir / lattice;
            long seen = airExact.get(ak);
            if (seen <= gg) return;
            airExact.put(ak, gg);
            if (tLen == tX.length) {
                int m = tLen * 2;
                tX = Arrays.copyOf(tX, m);
                tY = Arrays.copyOf(tY, m);
                tZ = Arrays.copyOf(tZ, m);
                tA = Arrays.copyOf(tA, m);
                tO = Arrays.copyOf(tO, m);
            }
            tX[tLen] = q[0];
            tY[tLen] = q[1];
            tZ[tLen] = q[2];
            tA[tLen] = attach;
            tO[tLen] = out;
            tLen++;
            moves(q, attach, dir, nAir, false, gg, from);
            tLen--;
        }

        // the air states walked to reach the state being offered (a stack, its depth tLen), and a point array per depth
        private long[] tX = new long[64], tY = new long[64], tZ = new long[64];
        private int[] tA = new int[64];
        private boolean[] tO = new boolean[64];
        private int tLen;
        /** The least cost each air state (point, face, direction, air) was walked on from. */
        private final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap airExact = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
        {
            airExact.defaultReturnValue(Long.MAX_VALUE);
        }
        private long[][] points = new long[64][3];

        /** The point array for walk depth i (reused: a state's point is read before anything deeper is walked). */
        private long[] at(int i) {
            if (i >= points.length) {
                long[][] n = Arrays.copyOf(points, points.length * 2);
                for (int j = points.length; j < n.length; j++) n[j] = new long[3];
                points = n;
            }
            return points[i];
        }

        @SuppressWarnings("unchecked")
        List<CableRouter.Step> path(int u) {
            List<CableRouter.Step> rev = new ArrayList<>();
            for (int v = u; v >= 0; v = parent[v]) {
                long k = key[v];
                rev.add(new CableRouter.Step(px(k), py(k), pz(k), attachOf(k), outer[v]));
                if (trail[v] != null) {
                    List<CableRouter.Step> tr = (List<CableRouter.Step>) trail[v];
                    for (int i = tr.size() - 1; i >= 0; i--) rev.add(tr.get(i));
                }
            }
            List<CableRouter.Step> out = new ArrayList<>(rev.size());
            for (int i = rev.size() - 1; i >= 0; i--) out.add(rev.get(i));
            return out;
        }
    }
}
