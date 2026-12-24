package mods.eln.node.voxel;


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
 * walked at once, depth first, through the moves legal() allows an air state (straight on along its direction, but any
 * way within PIN_LEAD of a pin's tip; an inner
 * corner onto a wall met at any point, which keeps the air; an outer corner, which keeps it too; after either a step in
 * any direction of the new face). Every way out becomes an edge: a supported step (it lands: a state), or the leg's
 * end reached in mid-air (pushed with its air, which carries into the next leg). Nothing else leaves an air state: a
 * lift-off needs air 0. The routes and costs are those of the router before it (two passes with an air counter,
 * LegacySurfaceRouter): equal on the route lab's 202 cases, before pin leads (PIN_LEAD), which it lacks.</li>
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

    /** Voxels from a pin's tip (|dx| + |dy| + |dz|) within which a cable in the air may bend: the lead off the pin, which
     *  points into open air, may turn down onto a pipe or toward a wall beside it (Baughn 1580346537593274429, #754: a
     *  sensor's pin pointing up, its pipe 6 voxels under the tip). Off a start pin, only in its first PIN_LEAD voxels of
     *  air. The stretch still counts toward the air allowance. (A cube round the tip, and any air, cost 30x the
     *  expansions on the case: every air walk near the pin turned at every point.) */
    static final int PIN_LEAD = 8;

    /** May a cable in the air bend at p, near pin tip tip (null: no pin; leadBend)? */
    static boolean nearTip(long[] p, long[] tip) {
        return tip != null && Math.abs(p[0] - tip[0]) + Math.abs(p[1] - tip[1]) + Math.abs(p[2] - tip[2]) <= PIN_LEAD;
    }

    /** The box round a pin's tip holding every point nearTip ({lo, hi}; the flood's bends: a superset), or null for no
     *  pin. (A pin with a stub cable on it: the stub's free end, the route's end there: CablePlacer.fittingEnd.) */
    static long[][] leadBox(long[] tip) {
        if (tip == null) return null;
        long[][] b = new long[2][3];
        for (int i = 0; i < 3; i++) {
            b[0][i] = tip[i] - PIN_LEAD;
            b[1][i] = tip[i] + PIN_LEAD;
        }
        return b;
    }

    /** Is p in a pin's lead box (leadBox; null: none)? */
    static boolean inLead(long[] p, long[][] box) {
        return box != null && !Router.out(p, box[0], box[1]);
    }

    /** Moves (legal()'s move argument). */
    static final int STEP = 0, INNER = 1, LIFT = 2, OUTER = 3;

    static final String TOO_LONG = "too long in the air";

    /** Why a move is refused (legal() returns -1 - the index). Text for replay's report and the validator. */
    static final String[] WHY = {
        "not along the face it lies on",                  // 0
        "doesn't leave the pin along its line",           // 1
        "doubles back",                                   // 2
        "bends in the air",                               // 3
        "goes out of the area searched for a route",     // 4
        "runs along a block edge",                        // 5
        TOO_LONG,                                         // 6
        "something is in the way",                        // 7
        "two corners at one point",                       // 8
        "no wall there to turn up",                       // 9
        "a wall there: it must turn up it",               // 10
        "can't lift off here",                            // 11
        "the support goes on there",                      // 12
        "no support to turn round",                       // 13
        "the corner is in the way",                       // 14
        "too thick to lie on that face there",            // 15
        "the support ends there: it must turn round it",  // 16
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
        return route(space, base, near, kind, start, waypoints, end, budgetMs, cache, cancel, fallback, null);
    }

    /** The world of each leg of a route whose legs don't all read the same one (OwnLegs: a route's own earlier legs in the
     *  way of its later ones). */
    interface Legs {
        /** What leg (0: the first) reads, before being the route up to its start (simplified; empty for the first leg), or
         *  null for the route's own space. */
        CableRouter.Space of(int leg, List<CableRouter.Step> before);

        /** The leg a search begins at: the legs before it are as start has them. */
        default int from() {
            return 0;
        }

        /** The route up to leg from and the state it goes on from (from > 0). */
        default OwnLegs.Start start() {
            return null;
        }

        /** Must this leg stay on supports (no air)? */
        default boolean grounded(int leg) {
            return false;
        }

        /** Told by a replay: leg (1 up) starts here. */
        default void at(int leg, List<CableRouter.Step> before, int dir, int air) {
        }
    }

    /** ... legs: each leg's own world, or null (all read space). A leg's own world is asked directly: it depends on the
     *  route, so its answers never go into the placement's cache. */
    static CableRouter.Result route(CableRouter.Space space, CableRouter.Space base, List<long[]> near, RouteKind kind, CableRouter.End start,
                                    List<CableRouter.End> waypoints, CableRouter.End end, long budgetMs, RouteCache cache, BooleanSupplier cancel,
                                    boolean fallback, Legs legs) {
        long deadline = deadline(budgetMs);
        if (cancel == null) cancel = cancel();
        Router.Trace trace = Router.TRACE.get();
        // (a pin whose line meets a part before anything a cable could come from: no route can reach it; say so at once
        // rather than search everything: a client test's valve had an old floor cable right under its pin)
        // (the pin's own contact is no wire in the way of a cable to it)
        if (kind.airLimit() > 0 && (end.pin() && Router.lineBlocked(space, kind, end, false)
            || waypoints.isEmpty() && start.pin() && Router.lineBlocked(space, kind, start, true))) {
            Router.LAST_EXPANSIONS.set(0);   // (no search)
            return new CableRouter.Result(null, Router.PIN_BLOCKED);
        }
        // (an end with no face, a pin in mid-air: a route on supports alone rarely reaches it, and that search would take the
        // time the other needs)
        if (fallback && kind.airLimit() > 0 && end.attach() >= 0 && start.attach() >= 0) {
            if (trace != null) trace.pass(false);
            CableRouter.Result onSupport = until(space, base, near, kind.withAir(RouteKind.NO_AIR), start, waypoints, end, deadline, cache, cancel, trace, legs);
            int exp = Router.LAST_EXPANSIONS.get();
            long cost = LAST_COST.get();
            if (trace != null) trace.pass(true);
            CableRouter.Result withAir = until(space, base, near, kind, start, waypoints, end, deadline, cache, cancel, trace, legs);
            Router.LAST_EXPANSIONS.set(Router.LAST_EXPANSIONS.get() + exp);
            if (withAir.error == null || onSupport.error != null) return withAir;
            LAST_COST.set(cost);
            return onSupport;
        }
        if (trace != null) trace.pass(true);
        return until(space, base, near, kind, start, waypoints, end, deadline, cache, cancel, trace, legs);
    }

    /** One search over all legs, until deadline (nanoTime). */
    private static CableRouter.Result until(CableRouter.Space space, CableRouter.Space base, List<long[]> near, RouteKind kind, CableRouter.End start,
                                            List<CableRouter.End> waypoints, CableRouter.End end, long deadline, RouteCache cache, BooleanSupplier cancel,
                                            Router.Trace trace, Legs legs) {
        long[] origin = {start.x(), start.y(), start.z()};
        World shared = new World(space, base, near, kind, cache, origin);
        List<CableRouter.End> stops = stops(start, waypoints, end);
        List<CableRouter.Step> out = new ArrayList<>();
        int lastDir = -1;   // (an end has no direction, Baughn 2026-11-30: a device's port is left any way the geometry allows)
        int[] air = {0};   // (voxels off a support at the end of the last leg: a waypoint in mid-air doesn't reset it)
        int expansions = 0, from = legs == null ? 0 : legs.from();
        if (from > 0) {   // (the legs before are kept as they are)
            out.addAll(legs.start().before());
            lastDir = legs.start().dir();
            air[0] = legs.start().air();
        }
        try {
            for (int leg = from; leg + 1 < stops.size(); leg++) {
                CableRouter.End a = stops.get(leg), b = stops.get(leg + 1);
                int attach = out.isEmpty() ? a.attach() : out.get(out.size() - 1).attach();
                CableRouter.Space own = legs == null ? null : legs.of(leg, CableRouter.simplify(out));
                World w = own == null ? shared : new World(own, own, null, kind, null, origin);
                if (legs != null && legs.grounded(leg)) w = new World(w.space, w.base, w.near, kind.withAir(RouteKind.NO_AIR), null, origin);
                w.own = own != null;
                Leg l = new Leg(w, a, attach, lastDir, air[0], b, leg == 0, leg + 2 == stops.size());
                List<CableRouter.Step> p;
                FLOOD_COUNT.get()[0] = 0;
                try {
                    // the constrained end first: a little of the search from the start, then from the far end (deadEnd).
                    // A dead end, a sealed pocket, an island out of reach is said at once instead of after the whole box
                    p = l.search(air, deadline, cancel, trace, FLOOD);
                    if (p == CAPPED && deadEnd(w, b, a, attach, l.lo, l.hi, deadline, cancel)) p = null;
                    if (p == CAPPED) p = l.search(air, deadline, cancel, trace, 0);
                    if (p != null) shared.cost += l.cost;
                } finally {
                    expansions += l.expansions + FLOOD_COUNT.get()[0];
                }
                if (p == null) {
                    // (with an air allowance, say how far it reaches: AdventurAgent read "no way" at a 3-block gap as a fault.
                    // Short: the kit's note line is cut at the screen's edges past about 60 characters; wording Neon's)
                    return new CableRouter.Result(null, noPath(kind, stops.size() == 2 ? 1 : leg + 1));
                }
                if (!out.isEmpty()) p.remove(0);
                out.addAll(p);
                lastDir = l.endDir;
            }
        } catch (PipeRouter.GaveUp e) {
            return new CableRouter.Result(null, kind.airLimit() > 0 ? Router.GAVE_UP + "; " + Router.maxGap(kind.airLimit()) : Router.GAVE_UP);
        } finally {
            Router.LAST_EXPANSIONS.set(expansions);
            LAST_COST.set(shared.cost);
            LAST_AIR.set(air[0]);
            LAST_DIR.set(lastDir);
        }
        return new CableRouter.Result(CableRouter.simplify(out), null);
    }

    /** Why a route can't be: no path (on leg n of several; 1: the only one), and how far the air reaches. */
    static String noPath(RouteKind kind, int leg) {
        boolean one = leg <= 1;
        return (one ? "no path" : "no path on leg " + leg) + (kind.airLimit() > 0 ? "; " + Router.maxGap(kind.airLimit()) : "");
    }

    /** The air walk's memory (air states walked from, per leg) is forgotten past this many entries (~32 bytes each). */
    static final int AIR_MEMO_MAX = 1 << 18;

    /** A placement search's cap on expansions (memory: about 110 bytes a state, so ~44 MB at the cap; see Placement). */
    static final int PLACEMENT_CAP = 200_000;

    /** Expansions each end's search may take before the other end's is tried (the constrained end). */
    static final int FLOOD = 4000;

    /** Use the blocks' distance in the heuristic (Leg.coarse). Lab only: SurfaceRouterLabTest turns it off to measure it;
     *  always on in play. */
    static volatile boolean COARSE = true;

    /** Leg.search's answer when it stopped at its cap with states left. */
    private static final List<CableRouter.Step> CAPPED = List.of();

    /**
     * Is end a dead end from start in the box (no route can reach it)? The forward search from end (FLOOD expansions,
     * quick) runs out of states only round a dead end, but proves nothing (a route reversed may break the rule); then
     * the flood (refuted), which does, decides. States both took in lastFlood.
     */
    static boolean deadEnd(World w, CableRouter.End end, CableRouter.End start, int startAttach, long[] lo, long[] hi, long deadline, BooleanSupplier cancel) {
        Budget bu = BUDGET.get();
        String key = end.x() + "," + end.y() + "," + end.z() + ">" + start.x() + "," + start.y() + "," + start.z() + " in " + Arrays.toString(lo) + Arrays.toString(hi);
        if (w.own) bu = null;   // (a leg's own world, the route's earlier legs in it: what the job found in the plain one doesn't hold)
        if (bu != null && bu.notDead.contains(key)) {   // (this job's flood found it no dead end in this box already)
            FLOOD_COUNT.get()[0] = 0;
            return false;
        }
        Leg back = new Leg(w, flip(end), end.attach(), -1, 0, flip(start).withAttach(startAttach), true, true);
        boolean out = back.search(new int[1], deadline, cancel, null, FLOOD) == null;
        int exp = back.expansions;
        boolean dead = out && refuted(w, end, start, lo, hi, FLOOD_STATES);
        FLOOD_COUNT.get()[0] = exp + (out ? FLOOD_COUNT.get()[0] : 0);
        if (out && !dead && bu != null) bu.notDead.add(key);   // (only what the flood itself found)
        return dead;
    }

    /** The flood's cap on states on a support (as the search's expansions count). */
    static final int FLOOD_STATES = 4 * FLOOD;

    /** The flood's cap on all its states, the air's too. */
    static final int FLOOD_ALL = 64 * FLOOD;

    /** States this thread's last flood (or dead-end check) took: on a support, all (lab counts, LAST_EXPANSIONS). */
    private static final ThreadLocal<int[]> FLOOD_COUNT = ThreadLocal.withInitial(() -> new int[2]);

    /**
     * Has the flood from end proved that no route from start reaches it in the box [lo, hi]? It runs out of states within
     * cap, never at start's point. It walks Leg.legal's moves backwards, each checked by the forward rule at the state it
     * comes from (exact: the same predicates at the same point), keeping what the forward rule needs of what follows: the
     * next move's direction (no U-turn; off a support, straight on, but free within a cube round either end's pin tip,
     * leadBox, which holds its pin lead) and the unsupported run's length (the air allowance, which counts the same
     * either way). It keeps less than the rule (no pin rules, two corners may meet at a point), so its moves are a
     * superset of every legal route reversed and running out is a proof. (The
     * forward search from the far end, used before, proved nothing: a route reversed may break the rule, as a mid-air
     * inner corner reversed is no lift-off, nor an outer corner always one.) A state: point, face and the next move's
     * direction, with the least air it was reached with.
     */
    static boolean refuted(World w, CableRouter.End end, CableRouter.End start, long[] lo, long[] hi, int cap) {
        RouteKind kind = w.kind;
        int l = kind.lattice();
        for (long v : new long[]{end.x(), end.y(), end.z(), start.x(), start.y(), start.z()}) if (Math.floorMod(v, l) != 0) return false;
        long nx = (hi[0] - lo[0]) / l + 1, ny = (hi[1] - lo[1]) / l + 1, nz = (hi[2] - lo[2]) / l + 1;
        if (nx * ny * nz > (1L << 40)) return false;   // (state numbers in a long, shifted 8 for the air in the queue)
        long[] e = {end.x(), end.y(), end.z()};
        if (e[0] < lo[0] || e[1] < lo[1] || e[2] < lo[2] || e[0] > hi[0] || e[1] > hi[1] || e[2] > hi[2]) return false;
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap best = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();   // state -> least air
        best.defaultReturnValue(Integer.MAX_VALUE);
        it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue open = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
        long ei = ((e[0] - lo[0]) / l * ny + (e[1] - lo[1]) / l) * nz + (e[2] - lo[2]) / l;
        for (int f = end.attach() >= 0 ? end.attach() : 0; f <= (end.attach() >= 0 ? end.attach() : 5); f++) offer(best, open, (ei * 6 + f) * CODES, 0, l);
        int taken = 0, all = 0;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet onSupport = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        Asks asks = new Asks(w, lo, ny, nz, l);
        long[] p = new long[3], q = new long[3];
        long[][] leadS = start.pin() ? leadBox(new long[]{start.x(), start.y(), start.z()}) : null, leadE = end.pin() ? leadBox(e) : null;
        try {
            while (!open.isEmpty()) {
                long sk = open.dequeueLong();
                long k = sk >>> 8;
                int air = (int) (sk & 0xFF) * l;
                if (best.get(k) < air) continue;
                // (counted by point and face on a support, as the search's states; in the air they are its walks' steps)
                if (air == 0 && onSupport.add(k / CODES) && ++taken > cap || ++all > FLOOD_ALL) return false;
                // (what follows: code 0 a corner or the end; 1..6 a step along code - 1; 7..12 a lift-off toward code - 7,
                // which only a state on a support arriving along that way may make)
                int code = (int) (k % CODES), a = (int) (k / CODES % 6);
                long qi = k / (6 * CODES);
                boolean lifts = code > 6;
                int next = lifts ? code - 7 : code - 1;
                q[2] = lo[2] + qi % nz * l;
                q[1] = lo[1] + qi / nz % ny * l;
                q[0] = lo[0] + qi / nz / ny * l;
                if (q[0] == start.x() && q[1] == start.y() && q[2] == start.z()) return false;
                // (off a support the next step goes straight on, but near a pin's tip, as the forward rule: PIN_LEAD)
                boolean bends = inLead(q, leadS) || inLead(q, leadE);
                // a step p -> q along d on face a, checked as the forward rule checks it at p
                int n = CableRouter.axis(a);
                for (int d = 0; d < 6; d++) {
                    if (CableRouter.axis(d) == n || next == CableRouter.reverse(d) || lifts && d != next) continue;
                    if ((q[3 - n - CableRouter.axis(d)] & 15) == 0) continue;   // (along a block's edge)
                    for (int i = 0; i < 3; i++) p[i] = q[i] - (long) CableRouter.DV[d][i] * l;
                    if (Router.out(p, lo, hi)) continue;
                    boolean sup = asks.ask(0, p, a, d);
                    if (!sup && (lifts || next >= 0 && next != d && !bends)) continue;   // (off a support, the next step goes straight on)
                    int nAir = sup ? 0 : air + l;
                    if (nAir > 0 && kind.airCost(nAir) < 0) continue;
                    if (asks.ask(sup ? 1 : 2, p, a, d)) continue;
                    long pi = ((p[0] - lo[0]) / l * ny + (p[1] - lo[1]) / l) * nz + (p[2] - lo[2]) / l;
                    offer(best, open, (pi * 6 + a) * CODES + d + 1, nAir, l);
                }
                // a corner at q from face c onto face a, checked as the forward rule checks it
                for (int c = 0; c < 6; c++) {
                    if (CableRouter.axis(c) == n) continue;
                    boolean wall = asks.ask(3, q, c, a);
                    int dOut = CableRouter.reverse(a);
                    boolean outer = !asks.ask(3, q, c, dOut) && !asks.ask(4, q, c, dOut) && asks.ask(4, q, c, a) && !asks.ask(5, q, c, dOut);
                    if (wall || outer) offer(best, open, (qi * 6 + c) * CODES, air, l);
                    // (a lift-off toward a: from a support, arriving along a; the step before must be on a support)
                    if (!wall && kind.airLimit() > 0 && supportedInto(asks, q, c, a, p, lo, hi, l)) offer(best, open, (qi * 6 + c) * CODES + 7 + a, 0, l);
                }
            }
            return true;
        } finally {
            FLOOD_COUNT.get()[0] = taken;
            FLOOD_COUNT.get()[1] = all;
        }
    }

    /** Does the step on face c arriving at q along d stand on a support (a lift-off at q toward d needs one: no air
     *  before it, arriving along d)? p: scratch. */
    private static boolean supportedInto(Asks asks, long[] q, int c, int d, long[] p, long[] lo, long[] hi, int l) {
        if (CableRouter.axis(d) == CableRouter.axis(c)) return false;
        for (int i = 0; i < 3; i++) p[i] = q[i] - (long) CableRouter.DV[d][i] * l;
        if (Router.out(p, lo, hi)) return false;
        return asks.ask(0, p, c, d);
    }

    /** The flood's codes for what follows a state (refuted). */
    private static final int CODES = 13;

    /** The flood's world answers, each asked once per point, face and direction (as a leg's point records keep them). */
    private static final class Asks {
        final World w;
        final long[] lo;
        final long ny, nz;
        final int l;
        final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap known = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap(), value =
            new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();

        Asks(World w, long[] lo, long ny, long nz, int l) {
            this.w = w;
            this.lo = lo;
            this.ny = ny;
            this.nz = nz;
            this.l = l;
        }

        boolean ask(int pred, long[] p, int a, int d) {
            long k = (((p[0] - lo[0]) / l * ny + (p[1] - lo[1]) / l) * nz + (p[2] - lo[2]) / l) * 6 + a;
            long bit = 1L << 6 * pred + d, kn = known.get(k);
            if ((kn & bit) != 0) return (value.get(k) & bit) != 0;
            boolean r = switch (pred) {
                case 0 -> w.sup(p, a, d);
                case 1 -> w.blocked(p, a, d, false);
                case 2 -> w.blocked(p, a, d, true);
                case 3 -> w.wall(p, a, d);
                case 4 -> w.beyond(p, a, d);
                case 5 -> w.knuckle(p, a, d);
                case 7 -> w.edgeReach(p, a, d);
                case 8 -> w.edgeVoxel(p, a, d);
                default -> w.onSolid(p, a, d);
            };
            known.put(k, kn | bit);
            if (r) value.put(k, value.get(k) | bit);
            return r;
        }
    }

    private static void offer(it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap best, it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue open, long k, int air, int l) {
        if (best.get(k) <= air) return;
        best.put(k, air);
        open.enqueue((long) k << 8 | air / l);
    }

    static int lastFloodForTests() {
        return FLOOD_COUNT.get()[0];
    }

    static int lastFloodAllForTests() {
        return FLOOD_COUNT.get()[1];
    }

    /** Lab and tests: refuted over the leg box of a to b (its own search's: margin round them). */
    static boolean refutedForTests(CableRouter.Space space, RouteKind kind, CableRouter.End a, CableRouter.End b) {
        World w = new World(space, space, null, kind, null, new long[]{a.x(), a.y(), a.z()});
        Leg l = new Leg(w, a, a.attach(), -1, 0, b, true, true);
        return refuted(w, b, a, l.lo, l.hi, FLOOD_STATES);
    }

    /** Lab: the flood before (the forward search from the far end, FLOOD expansions): did it run out of states? */
    static boolean oldFloodForTests(CableRouter.Space space, RouteKind kind, CableRouter.End a, CableRouter.End b) {
        World w = new World(space, space, null, kind, null, new long[]{a.x(), a.y(), a.z()});
        Leg back = new Leg(w, flip(b), b.attach(), -1, 0, flip(a), true, true);
        try {
            return back.search(new int[1], Long.MAX_VALUE, null, null, FLOOD) == null;
        } catch (PipeRouter.GaveUp g) {
            return false;
        }
    }

    /** Lab and tests: the leg a to b searched to the end, no flood (null: no route; "gave up": capped). */
    static String uncappedForTests(CableRouter.Space space, RouteKind kind, CableRouter.End a, CableRouter.End b) {
        World w = new World(space, space, null, kind, null, new long[]{a.x(), a.y(), a.z()});
        Leg l = new Leg(w, a, a.attach(), -1, 0, b, true, true);
        try {
            return l.search(new int[1], Long.MAX_VALUE, null, null, 0) == null ? null : "route";
        } catch (PipeRouter.GaveUp g) {
            return "gave up";
        }
    }

    /** A preview job's one budget (KitPreview.Job): every search it runs ends by its deadline and stops on its cancel;
     *  the legs found no dead end are not tried again (deadEnd). */
    private record Budget(long deadline, BooleanSupplier cancel, java.util.Set<String> notDead) {}

    private static final ThreadLocal<Budget> BUDGET = new ThreadLocal<>();

    /** Run job within budgetMs and cancel: its searches share them (the thread's). */
    static <T> T within(long budgetMs, BooleanSupplier cancel, java.util.function.Supplier<T> job) {
        Budget old = BUDGET.get();
        BUDGET.set(new Budget(System.nanoTime() + budgetMs * 1_000_000, cancel, new java.util.HashSet<>()));
        try {
            return job.get();
        } finally {
            BUDGET.set(old);
        }
    }

    /** A search's deadline for budgetMs from now, no later than its job's (within). */
    static long deadline(long budgetMs) {
        long d = System.nanoTime() + budgetMs * 1_000_000;
        Budget b = BUDGET.get();
        return b == null ? d : Math.min(d, b.deadline);
    }

    /** The cancel of a search's job (within), or null. */
    static BooleanSupplier cancel() {
        Budget b = BUDGET.get();
        return b == null ? null : b.cancel;
    }

    /** An end used the other way round: a direction to leave along becomes one to arrive along. */
    static CableRouter.End flip(CableRouter.End e) {
        return new CableRouter.End(e.x(), e.y(), e.z(), e.attach(), e.dir() < 0 ? -1 : CableRouter.reverse(e.dir()), e.pin(), e.fit());
    }

    /** The air (voxels off a support) at the end of this thread's last route found: a placement search from its end
     *  carries it (Placement). */
    static final ThreadLocal<Integer> LAST_AIR = ThreadLocal.withInitial(() -> 0);

    /** The direction that route ends in (a state's: right after a corner, Leg.afterCorner), carried the same way. */
    static final ThreadLocal<Integer> LAST_DIR = ThreadLocal.withInitial(() -> -1);

    // --- a placement's search (Baughn 2026-12-01, option A) ---

    /**
     * One search for a placement's open leg, from its fixed start (the start, or the last waypoint with the state the
     * fixed legs end in), kept and resumed as the player aims: Dijkstra order, so every settled state's route is optimal
     * and any aim already settled is answered at once; else the search goes on until the aim is settled. Between aims it
     * may grow (grow) up to PLACEMENT_CAP states. Its box: the first aim's leg box with SLACK round it, rebuilt larger
     * (the search started again) when an aim's leg box leaves it; a leg's own box always lies inside, so a route is never
     * dearer than a leg's own search finds and reaches at least as much. Not used for (null from answer): an end with no
     * face (a pin), an end near wires (the route's exemption at its end differs per aim), joins (the caller's).
     * About 110 bytes a state (node arrays ~37, heap ~12-24, point records ~368 / ~6.5 states, air walk map); the
     * placement cache answers the world. Not thread-safe: the preview's worker.
     */
    static final class Placement {
        /** Voxels round the first aim's leg box (and a grown one's) the box takes: room for the aim to move. */
        static final int SLACK = 16 * 8;
        /** Expansions a background growth step takes. */
        static final int GROW_SLICE = 20_000;
        /** An aim not settled yet: on toward it over the tree (Manhattan's heuristic, which the tree needs), but for the
         *  first FIRST_BY_LEG aims while the tree has fewer than TREE_MIN expansions the caller's own search (its full
         *  heuristic: a first aim's p50/p90 in the workshop 257/769 ms against 398/1274 over a fresh tree; later aims
         *  over the tree 15/185 against 117/428 by their own searches). Lab only to change (SurfaceRouterLabTest). */
        static volatile int TREE_MIN = 50_000, FIRST_BY_LEG = 1;

        CableRouter.Space space;
        final RouteKind kind;
        final RouteCache cache;
        final CableRouter.End start;
        final int attach0, lastDir, air0;
        final boolean first;
        Leg leg;
        World w;
        long[] lo, hi;
        /** The cache's cov when the search began (its covEpoch, and the box's part inside cov): a snapshot of another box
         *  that covers another part of the box starts it again (what lay outside read as in the way). */
        long covEpoch;
        long[] covPart;
        /** When this search began (nanoTime; the route debug kit's growth rate). */
        long began;
        /** Why the last answer was null (lab). */
        String why;
        /** Which leg of the route this search is (1: the only one), for its messages as the full search words them. */
        int legNo = 1;
        /** Searches started (1 + rebuilds for a bigger box or a changed world), aims answered from settled states. */
        int searches, instant, answered;
        long epoch;

        Placement(CableRouter.Space space, RouteKind kind, RouteCache cache, CableRouter.End start, int attach0, int lastDir, int air0, boolean first) {
            this.space = space;
            this.kind = kind;
            this.cache = cache;
            this.start = start;
            this.attach0 = attach0;
            this.lastDir = lastDir;
            this.air0 = air0;
            this.first = first;
            epoch = cache == null ? 0 : cache.epoch;
        }

        /** The route from the start to aim (simplified steps), its cost in LAST_COST; null if this search can't answer
         *  it (the caller routes it as before). */
        CableRouter.Result answer(CableRouter.End aim, long deadline, BooleanSupplier cancel) {
            why = "pin";
            if (aim.attach() < 0 || aim.pin()) return null;
            // (a start pin whose line meets a part: as the full search says it, route)
            if (first && start.pin() && kind.airLimit() > 0 && Router.lineBlocked(space, kind, start, true))
                return new CableRouter.Result(null, Router.PIN_BLOCKED);
            long[] t = {aim.x(), aim.y(), aim.z()}, s = {start.x(), start.y(), start.z()};
            why = "lattice";
            for (int i = 0; i < 3; i++) if (Math.floorMod(t[i], kind.lattice()) != 0) return null;
            try {
                stale();
                boolean inside = leg != null;
                for (int i = 0; i < 3 && inside; i++)
                    inside = Math.min(s[i], t[i]) - kind.margin() >= lo[i] && Math.max(s[i], t[i]) + kind.margin() <= hi[i];
                if (!inside) rebuild(t);
            } catch (PipeRouter.GaveUp e) {   // (a box too big: Leg.MAX_POINTS)
                why = "box";
                leg = null;
                lo = hi = null;
                return null;
            }
            answered++;
            Router.LAST_EXPANSIONS.set(0);
            leg.retarget(aim);
            leg.bestAirG = Long.MAX_VALUE;
            leg.recordAir = true;
            try {
                int before = leg.expansions;
                // the cheapest settled state at the aim, and the cheapest arrival through the air from a settled state
                // near it (no state is kept for those: re-walked here)
                int n = leg.settledGoal();
                leg.scanAir(n < 0 ? Long.MAX_VALUE : leg.g[n]);
                if (n < 0 && leg.bestAirG == Long.MAX_VALUE) {
                    // (the constrained end: a far end out of reach is refused at once, not after the whole box)
                    if (deadEnd(w, aim, start, attach0, lo, hi, deadline, cancel)) {
                        Router.LAST_EXPANSIONS.set(FLOOD_COUNT.get()[0]);
                        why = null;
                        return new CableRouter.Result(null, noPath(kind, legNo));
                    }
                    // (not settled, the placement's first aim, the tree still empty: the caller's own search, with its full
                    // heuristic, is quicker; the tree grows on behind. Later aims go on over the tree, which also grows it)
                    why = "first";
                    // (a tree that has been where the aim is answers it whatever its size)
                    if (answered <= FIRST_BY_LEG && leg.expansions < TREE_MIN
                        && !leg.visitedNear(t[0] - kind.lattice(), t[1] - kind.lattice(), t[2] - kind.lattice(), t[0] + kind.lattice() + 1, t[1] + kind.lattice() + 1,
                        t[2] + kind.lattice() + 1)) return null;
                }
                // on toward the aim until nothing open could end cheaper (Manhattan's heuristic is consistent: an open
                // state's f bounds every route through it)
                n = leg.finish(n, deadline, cancel);
                Router.LAST_EXPANSIONS.set(leg.expansions - before);
                if (leg.expansions == before) instant++;
                List<CableRouter.Step> p;
                if (leg.bestAirG < (n < 0 ? Long.MAX_VALUE : leg.g[n])) {
                    p = leg.path(leg.bestAirFrom);
                    p.addAll(leg.bestAirTrail);
                    leg.cost = leg.bestAirG;
                } else if (n >= 0) {
                    p = leg.path(n);
                    leg.cost = leg.g[n];
                } else {
                    why = "exhausted";
                    return null;   // (the box searched out without reaching it: the caller's search)
                }
                LAST_COST.set(leg.cost);
                why = null;
                return new CableRouter.Result(CableRouter.simplify(p), null);
            } catch (PipeRouter.GaveUp e) {
                // (out of states at the cap: the caller's own search; out of time or cancelled: as a search says)
                why = "cap";
                if (leg.expansions >= PLACEMENT_CAP) return null;
                return new CableRouter.Result(null, Router.GAVE_UP + "; " + Router.maxGap(kind.airLimit()));
            } finally {
                leg.recordAir = false;
                leg.bestAirTrail = null;
                leg.retarget(null);
            }
        }

        /** The world as it is read now (a preview job's snapshot): the search's answers stay, being the placement
         *  cache's, which follows the snapshots (stale() starts again when something changed inside the box). */
        void setSpace(CableRouter.Space s) {
            setSpace(s, s, null);
        }

        /** The world without the route's joins (base: what the cache holds; null: s) and with them (s: freed round them,
         *  near: the join points, asked uncached within World.NEAR); a route from a cable starts on its join. */
        void setSpace(CableRouter.Space s, CableRouter.Space b, List<long[]> near) {
            space = s;
            base = b == null ? s : b;
            if (!java.util.Objects.equals(this.near == null ? null : this.near.stream().map(Arrays::toString).toList(),
                near == null ? null : near.stream().map(Arrays::toString).toList())) {
                this.near = near;
                if (leg != null) rebuild(null);   // (World's near list is its own: a new search)
            }
            if (w != null) {
                w.space = s;
                w.base = base;
            }
        }

        CableRouter.Space base;
        List<long[]> near;

        int states() {
            Leg l = leg;
            return l == null ? 0 : l.expansions;
        }

        /** Its size and history for the route debug kit: states taken, searches begun, why the last aim wasn't answered. */
        String stats() {
            long ms = (System.nanoTime() - began) / 1_000_000;
            Leg l = leg;   // (once: the worker may drop it)
            return (l == null ? 0 : l.expansions) + " states (" + ms + " ms since it began), " + searches + " search" + (searches == 1 ? "" : "es") + ", " + answered + " aims"
                + (why == null ? "" : ", last not answered: " + why);
        }

        /** Begin the search round the start before any aim, its box as wide as the snapshot answers for (RouteCache.cov),
         *  up to WARM_REACH round the start: aims there are answered over its tree. For grow. */
        void begin() {
            if (leg != null) return;
            try {
                rebuild(null, WARM_REACH);
            } catch (PipeRouter.GaveUp e) {
                leg = null;
                lo = hi = null;
            }
        }

        /** Grow the search between aims (Dijkstra order round the start) by up to n expansions, until deadline; false once
         *  it can't grow (capped, or the box is all searched). */
        boolean grow(int n, long deadline) {
            return grow(n, deadline, null);
        }

        /** ... leaning toward the point toward (world voxels; null: no lean), the likely next aim (Leg.lean). */
        boolean grow(int n, long deadline, long[] toward) {
            if (leg == null) return false;
            try {
                stale();
            } catch (PipeRouter.GaveUp e) {
                leg = null;
                lo = hi = null;
                return false;
            }
            if (leg == null) return false;
            if (leg.expansions >= GROW_CAP) return false;
            if (!Arrays.equals(toward, leg.lean)) leg.lean(toward);
            try {
                return leg.search(new int[1], deadline, null, null, Math.min(n, GROW_CAP - leg.expansions)) == CAPPED;
            } catch (PipeRouter.GaveUp e) {
                // (a slice's time up, not the search's end: it goes on with the next slice; a slice that didn't fit its
                // time ended the growth for good before, so a client tree grew one slice, ~10000 states, and stopped)
                return leg.expansions < GROW_CAP;
            }
        }

        /** Growth stops this far short of the cap: an aim the tree hasn't reached goes on over it with room left (a tree
         *  grown to the cap could answer only aims it had settled; the rest went to their own searches). */
        static final int GROW_CAP = PLACEMENT_CAP - 50_000;

        /** A changed world (the placement cache's dirty blocks since this search began) inside the box, or a snapshot
         *  covering another part of it: start again. */
        private void stale() {
            if (cache == null || leg == null) return;
            if (cache.covEpoch != covEpoch) {
                covEpoch = cache.covEpoch;
                if (!Arrays.equals(covPart, part(lo, hi, cache.cov))) {
                    epoch = cache.epoch;
                    rebuild(null);
                    return;
                }
            }
            if (cache.epoch == epoch) return;
            boolean restart = cache.epoch != epoch + 1 || cache.lastDirty == null;
            if (!restart)
                for (long b : cache.lastDirty) {
                    // (answers within a block of a changed block are forgotten: points in [x - 16, x + 32) per axis; only
                    // a change where the search has been matters: a wide box sees changes far from what it explored,
                    // a lamp blinking at its far side, and started again for each)
                    long x = net.minecraft.core.BlockPos.getX(b) * 16L, y = net.minecraft.core.BlockPos.getY(b) * 16L, z = net.minecraft.core.BlockPos.getZ(b) * 16L;
                    if (x + 32 > lo[0] && x - 16 <= hi[0] && y + 32 > lo[1] && y - 16 <= hi[1] && z + 32 > lo[2] && z - 16 <= hi[2]
                        && (cache.lastDirty.size() > 64 || leg.visitedNear(x - 16, y - 16, z - 16, x + 32, y + 32, z + 32))) {
                        restart = true;
                        break;
                    }
                }
            epoch = cache.epoch;
            if (restart) rebuild(null);
        }

        /** The part of box [lo, hi] inside cov (null cov: all of it). */
        private static long[] part(long[] lo, long[] hi, long[] cov) {
            if (cov == null) return new long[]{lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]};
            long[] r = new long[6];
            for (int i = 0; i < 3; i++) {
                r[i] = Math.max(lo[i], cov[i]);
                r[i + 3] = Math.min(hi[i], cov[i + 3]);
            }
            return r;
        }

        /** Room round the start a search begun before any aim takes (begin; voxels). */
        static final int WARM_REACH = 16 * 40;

        /** A new search, its box covering the old one and aim t's leg box, with SLACK round it. */
        private void rebuild(long[] t) {
            rebuild(t, SLACK);
        }

        private void rebuild(long[] t, int slack) {
            long[] s = {start.x(), start.y(), start.z()};
            long[] nlo = new long[3], nhi = new long[3];
            int l = kind.lattice();
            for (int i = 0; i < 3; i++) {
                long a = t == null ? s[i] : Math.min(s[i], t[i]), b = t == null ? s[i] : Math.max(s[i], t[i]);
                nlo[i] = Math.floorDiv(a - kind.margin() - slack, l) * l;
                nhi[i] = Math.floorDiv(b + kind.margin() + slack + l - 1, l) * l;
                if (lo != null) {
                    nlo[i] = Math.min(nlo[i], lo[i]);
                    nhi[i] = Math.max(nhi[i], hi[i]);
                }
                // (no further than the snapshot answers for, RouteCache.cov; but always the leg's own box)
                if (cache != null && cache.cov != null) {
                    nlo[i] = Math.max(nlo[i], Math.min(Math.floorDiv(a - kind.margin(), l) * l, Math.floorDiv(cache.cov[i] + l - 1, l) * l));
                    nhi[i] = Math.min(nhi[i], Math.max(Math.floorDiv(b + kind.margin() + l - 1, l) * l, Math.floorDiv(cache.cov[i + 3] - 1, l) * l));
                }
            }
            lo = nlo;
            hi = nhi;
            if (cache != null) {
                covEpoch = cache.covEpoch;
                covPart = part(lo, hi, cache.cov);
            }
            w = new World(space, base == null ? space : base, near, kind, cache, s);
            leg = new Leg(w, start, attach0, lastDir, air0, null, first, true, lo, hi);
            began = System.nanoTime();
            searches++;
        }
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
        return replay(space, kind, start, waypoints, end, steps, null);
    }

    /** ... legs: each leg's own world, as the search had it (route), or null. */
    static Replay replay(CableRouter.Space space, RouteKind kind, CableRouter.End start, List<CableRouter.End> waypoints, CableRouter.End end,
                         List<CableRouter.Step> steps, Legs legs) {
        if (steps == null || steps.isEmpty()) return new Replay("no steps", 0, 0);
        World w = new World(space, space, null, kind, null, new long[]{start.x(), start.y(), start.z()});
        List<CableRouter.End> stops = stops(start, waypoints, end);
        int lattice = kind.lattice();
        CableRouter.Step s0 = steps.get(0);
        if (s0.x() != start.x() || s0.y() != start.y() || s0.z() != start.z()) return new Replay("doesn't begin at the start", 0, 0);
        if (start.attach() >= 0 && s0.attach() != start.attach()) return new Replay("doesn't begin on the start's face", 0, 0);
        for (int i = 0; i < steps.size(); i++) {
            CableRouter.Step st = steps.get(i);
            if (Math.floorMod(st.x(), lattice) != 0 || Math.floorMod(st.y(), lattice) != 0 || Math.floorMod(st.z(), lattice) != 0)
                return new Replay("off the lattice", i, 0);
            if (st.attach() < 0 || st.attach() > 5) return new Replay("a step on no face", i, 0);
        }
        try {
            return replaySteps(w, kind, stops, steps, legs);
        } catch (PipeRouter.GaveUp e) {
            return new Replay("its ends are too far apart", 0, 0);
        }
    }

    private static Replay replaySteps(World w, RouteKind kind, List<CableRouter.End> stops, List<CableRouter.Step> steps, Legs legs) {
        int lattice = kind.lattice();
        CableRouter.Step s0 = steps.get(0);
        long[] p = {s0.x(), s0.y(), s0.z()};
        int attach = s0.attach(), dir = -1, air = 0, leg = 0;
        long cost = 0;
        Leg l = replayLeg(w, stops.get(0), attach, dir, 0, stops.get(1), true, stops.size() == 2);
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
                if (n.outer()) return new Replay("an outer corner on a run", i, cost);
                d = CableRouter.dirOf(new CableRouter.Step(p[0], p[1], p[2], attach, false), n);
                long run = Math.abs(q[0] - p[0]) + Math.abs(q[1] - p[1]) + Math.abs(q[2] - p[2]);   // (voxels)
                if (run > KitItem.MAX) return new Replay("a run too long", i, cost);
                moves = (int) (run / lattice);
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
                        CableRouter.Space own = null;
                        if (legs != null) {   // (the route so far: the steps before this one, and the point reached)
                            List<CableRouter.Step> before = new ArrayList<>(steps.subList(0, i));
                            before.add(moves == 0 ? n : new CableRouter.Step(p[0], p[1], p[2], attach, false));
                            before = CableRouter.simplify(before);
                            legs.at(leg, before, dir, air);
                            own = legs.of(leg, before);
                        }
                        l = replayLeg(own == null ? w : new World(own, own, null, kind, null, w.origin), a, attach, dir, air, b, false, leg + 2 == stops.size());
                        k0 = true;
                    }
                }
            }
            // (each run ends at its step's point, on its face)
            if (!Arrays.equals(p, q) || attach != n.attach()) return new Replay("a step off its point", i, cost);
        }
        if (!done) return new Replay(leg + 1 == stops.size() - 1 ? "doesn't reach the end" : "misses waypoint " + (leg + 1), steps.size() - 1, cost);
        return new Replay(null, -1, cost);
    }

    /** A leg for replay: its box REPLAY_REACH voxels round its ends, wider than any search's (a box limits a search;
     *  it is no rule a route breaks: a placement search's box is wider than a leg's own). */
    private static Leg replayLeg(World w, CableRouter.End a, int attach, int dir, int air, CableRouter.End b, boolean first, boolean last) {
        long[] lo = new long[3], hi = new long[3], s = {a.x(), a.y(), a.z()}, t = {b.x(), b.y(), b.z()};
        int l = w.kind.lattice();
        for (int i = 0; i < 3; i++) {
            lo[i] = Math.floorDiv(Math.min(s[i], t[i]) - REPLAY_REACH, l) * l;
            hi[i] = Math.floorDiv(Math.max(s[i], t[i]) + REPLAY_REACH, l) * l;
        }
        Leg leg = new Leg(w, a, attach, dir, air, b, first, last, lo, hi);
        return leg;
    }

    static final int REPLAY_REACH = 16 * 32;   // (voxels)

    /** The most lattice points a leg's box may hold (its point index is an int, and 1 << 6 x it still a long). */
    static final long MAX_POINTS = 1L << 30;

    // --- the world, through a cache ---

    /** Router's predicates for one kind, answered through a RouteCache (the route's own space near its joins). */
    static final class World {
        CableRouter.Space space, base;
        final List<long[]> near;
        final RouteKind kind;
        final RouteCache cache;
        final RouteCache.Memo memo;
        long cost;
        final long[] origin;
        /** A leg's own world (Legs.of), not the route's. */
        boolean own;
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
            this.origin = origin;
            memo = cache == null ? null : cache.memo(kind, origin);
        }

        boolean sup(long[] p, int attach, int d) {
            return ask(0, p, attach, d);
        }

        boolean blocked(long[] p, int attach, int d, boolean inAir) {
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

        /** Is the reach past p of a run on face attach arriving along d, at a corner along its edge, in the way
         *  (Router.edgeReachBlocked)? */
        boolean edgeReach(long[] p, int attach, int d) {
            return ask(7, p, attach, d);
        }

        /** Is the one voxel past p along d on face attach, across a one-voxel cable's width, in the way (the stub such a
         *  cable gets at a corner on a block boundary: CableRouter.boundaryCorner)? */
        boolean edgeVoxel(long[] p, int attach, int d) {
            return ask(8, p, attach, d);
        }

        /** Is what holds a step from p along d solid (not a support part it rests on: Router.surfaceOnSolid)? */
        boolean onSolid(long[] p, int attach, int d) {
            return ask(6, p, attach, d);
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
            // (off the memo's range, or too near the snapshot's edge for an answer to be kept: RouteCache.cov)
            if (k < 0 || !cache.covers(p)) {
                cache.misses++;
                return compute(k < 0 ? space : base, pred, p, attach, d);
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

        /** Point p's slot in the placement cache (RouteCache.Memo.slot, made if new), or -1: no cache, near a join, far
         *  from its origin. */
        int memoSlot(long[] p) {
            if (memo == null) return -1;
            if (near != null)
                for (long[] j : near)
                    if (Math.abs(p[0] - j[0]) <= NEAR && Math.abs(p[1] - j[1]) <= NEAR && Math.abs(p[2] - j[2]) <= NEAR) return -1;
            long k = memo.key(p);
            return k < 0 ? -1 : memo.slot(k);
        }

        /** A predicate asked of the world without the joins (what the placement cache holds), not kept. */
        boolean fresh(int pred, long[] p, int attach, int d) {
            cache.misses++;
            return compute(base, pred, p, attach, d);
        }

        private boolean compute(CableRouter.Space s, int pred, long[] p, int attach, int d) {
            return switch (pred) {
                case 0 -> Router.surfaceSupported(s, kind, p, attach, d);
                case 1 -> Router.surfaceStepBlocked(s.on(attach), kind, p, attach, d, false);
                case 2 -> Router.surfaceStepBlocked(s.on(attach), kind, p, attach, d, true);
                case 3 -> Router.solidBeyond(s, kind, p, attach, d, false);
                case 4 -> Router.solidBeyond(s, kind, p, attach, d, true);
                case 5 -> Router.knuckleBlocked(s.on(-1), kind, p, attach, d);
                case 7 -> Router.edgeReachBlocked(s.on(attach), kind, p, attach, d);
                case 8 -> Router.edgeReachBlocked(s.on(attach), kind, p, attach, d, 1);
                default -> Router.surfaceOnSolid(s, kind, p, attach, d);
            };
        }
    }

    // --- one leg ---

    /** One leg from a to b: its box, its end rules, the move rule, and the search. */
    static final class Leg {
        final World w;
        final CableRouter.Space space;
        final RouteKind kind;
        final CableRouter.End a;
        /** The end (a placement search's current aim; null between aims). */
        CableRouter.End b;
        final int lattice, attach0, lastDir, air0, pinLeave;
        /** A resting step's surcharge (RouteKind.restSurcharge; 0 with rests off), read once a leg. */
        final int rest;
        int pinArrive;
        /** The start's and the end's pin tips (null: not a pin end of the route), near which the air may bend (PIN_LEAD). */
        final long[] tipA;
        long[] tipB;
        /** A placement search (Placement): Dijkstra order (no heuristic, no block distances), a box of its own, the end
         *  changing as the player aims, the tree kept. */
        final boolean placement;
        final long[] s, t, lo, hi;
        final int ny, nz;
        /** log2 of the lattice, or -1 if it isn't a power of two (pack divides then). */
        final int lsh;
        int expansions;

        /** attach0: the face at a, or -1 for none (a pin in mid-air: the leg starts on every face there); first, last: the
         *  route's first and last leg (where its start and end pins are). */
        Leg(World w, CableRouter.End a, int attach0, int lastDir, int air0, CableRouter.End b, boolean first, boolean last) {
            this(w, a, attach0, lastDir, air0, b, first, last, null, null);
        }

        /** ... boxLo, boxHi: a placement search's box (world voxels, lattice-aligned), or null for the leg's own. */
        Leg(World w, CableRouter.End a, int attach0, int lastDir, int air0, CableRouter.End b, boolean first, boolean last, long[] boxLo, long[] boxHi) {
            placement = boxLo != null;
            this.w = w;
            space = w.space;
            kind = w.kind;
            this.a = a;
            this.b = b;
            this.attach0 = attach0;
            this.lastDir = lastDir;
            this.air0 = air0;
            lattice = kind.lattice();
            rest = Rests.enabled ? RouteKind.restSurcharge() : 0;
            s = new long[]{a.x(), a.y(), a.z()};
            t = b == null ? s.clone() : new long[]{b.x(), b.y(), b.z()};
            lo = new long[3];
            hi = new long[3];
            for (int i = 0; i < 3; i++) {
                lo[i] = placement ? boxLo[i] : Math.min(s[i], t[i]) - kind.margin();
                hi[i] = placement ? boxHi[i] : Math.max(s[i], t[i]) + kind.margin();
            }
            // (points are indexed in an int, (x * ny + y) * nz + z: a box too big for that is refused, as a search out of room)
            long lx = (hi[0] - lo[0]) / lattice + 1, ly = (hi[1] - lo[1]) / lattice + 1, lz = (hi[2] - lo[2]) / lattice + 1;
            if (lx <= 0 || ly <= 0 || lz <= 0 || lx * ly * lz > MAX_POINTS) throw new PipeRouter.GaveUp();
            ny = (int) ly;
            nz = (int) lz;
            lsh = Integer.bitCount(lattice) == 1 ? Integer.numberOfTrailingZeros(lattice) : -1;
            if (w.memo == null) recMemo = new long[12 << 10];
            // (a pin is the one end with a direction: today's link rule wires a cable to it only if it covers the voxel past
            // its tip, which a cable does arriving along its line; until joints alone decide links, #409)
            pinLeave = first && a.pin() ? a.dir() : -1;
            pinArrive = last && b != null && b.pin() ? b.dir() : -1;
            tipA = pinLeave >= 0 ? s.clone() : null;
            tipB = pinArrive >= 0 ? t.clone() : null;
        }

        /**
         * Does a cable lying on face (attach) at p keep its cross-section inside one block (CablePart.valid: a piece is
         * one block's)? Its height runs from the plane away from the face; a thick cable (the thermal's 4) on a plane a
         * lattice step from a block's face would reach into the next block, which no piece can be.
         */
        boolean fits(long[] p, int face) {
            int h = kind.height();
            if (h <= lattice) return true;   // (planes on the lattice: a cable as high as a step always fits)
            int n = CableRouter.axis(face);
            int loc = (int) Math.floorMod(p[n], 16);
            if (face % 2 == 0) return loc + h <= 16;
            return (loc == 0 ? 16 : loc) - h >= 0;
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
                if (!fits(p, attach)) return -16;
                if (k0 && pinLeave >= 0 && d != pinLeave) return -2;
                if (dir >= 0 && d == CableRouter.reverse(dir)) return -3;
                // in the air a run goes straight on: one straight line from where it leaves a support to where it lands;
                // but near a pin's tip, its lead (PIN_LEAD)
                if (air > 0 && dir >= 0 && d != dir && !(air <= PIN_LEAD && nearTip(p, tipA)) && !nearTip(p, tipB)) return -4;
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
                } else {
                    if (ask(1, p, attach, d)) return -8;
                    // (resting on a cable or pipe: dearer than a block, so a route runs beside a cable, not along its top)
                    if (rest > 0 && !ask(6, p, attach, d)) airCost = rest;
                }
                // (what the pieces add at a turn: a bend's outer square, the run before it reaching on by half its width;
                // the reach back of a run leaving a corner along its edge)
                if (dir >= 0 ? dir != d && ask(7, p, attach, dir) : edgeOf(dir) == CableRouter.axis(d) && reachBackBlocked(p, attach, d)) return -8;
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
            rDir = afterCorner(3 - n - CableRouter.axis(d));
            rPrev = attach;
            rOuter = false;
            boolean wall = ask(3, p, attach, d);
            if (move == INNER) {
                if (!wall) return -10;
                if (!fits(p, d)) return -16;
                if (edgeReachBlocked(p, attach, dir, d)) return -8;
                rAttach = d;
                rAir = air;
                return (long) kind.bend() * UNIT;
            }
            if (wall) return -11;
            if (move == LIFT) {
                // lifting off: up off the face, as if a wall stood straight ahead; only from a support, and only ahead (or
                // anywhere at a leg's start, which has no way ahead: as a route arriving down onto it turns in there)
                if (!(kind.airLimit() > 0 && air == 0 && (d == dir || k0 && dir < 0))) return -12;
                // not at a leg's start on a support's edge toward the side the support goes on: that turn is round the
                // edge, an outer corner (its knuckle, checked; Baughn 2026-12-03: from a logger's port on the edge of the
                // block under it a lift-off went down the block's face, laid no knuckle, and its piece took no link)
                if (k0 && dir < 0 && ask(4, p, attach, d) && !ask(4, p, attach, CableRouter.reverse(d))) return -17;
                if (!fits(p, d)) return -16;
                if (edgeReachBlocked(p, attach, dir, d)) return -8;
                rAttach = d;
                rAir = 0;
                return (long) kind.bend() * UNIT;
            }
            // outer corner: round the support's edge onto its face toward d
            if (ask(4, p, attach, d)) return -13;
            if (!ask(4, p, attach, CableRouter.reverse(d))) return -14;
            if (ask(5, p, attach, d)) return -15;
            if (!fits(p, CableRouter.reverse(d))) return -16;
            // (inside a block the run before it reaches on past the corner; on a block's edge a knuckle joins them)
            if (Math.floorMod(p[CableRouter.axis(d)], 16) == 0 && Math.floorMod(p[n], 16) == 0) rDir = -1;
            else {
                if (edgeReachBlocked(p, attach, dir, CableRouter.reverse(d))) return -8;
                int stub = boundaryStub(p, attach, dir, CableRouter.reverse(d));
                if (stub == STUB_BLOCKED) return -8;
                if (stub == STUB_WHOLE || dir == d && fillsCorner(p, d)) rDir = -1;
            }
            rAttach = CableRouter.reverse(d);
            rAir = air;
            rOuter = true;
            return (long) kind.bend() * UNIT;
        }

        /** Does a turn at p from face attach onto face to, arriving along dir, have the run before it reach on past p
         *  into something (it runs along the corner's edge: Router.edgeReachBlocked)? */
        boolean edgeReachBlocked(long[] p, int attach, int dir, int to) {
            if (dir < 0) return false;
            int a = CableRouter.axis(dir);
            return a != CableRouter.axis(attach) && a != CableRouter.axis(to) && ask(7, p, attach, dir);
        }

        /** Does a run leaving a corner at p along its edge, toward d on face attach, reach back past p into something
         *  (CableRouter.alongEdgeStart: within its block only)? */
        private boolean reachBackBlocked(long[] p, int attach, int d) {
            int back = CableRouter.reverse(d);
            return ask(7, p, attach, back) && inCell(p, d, back, Router.edgeReach(kind, back));
        }

        /** Does the run arriving at an outer corner at p along d, across its edge, fill the corner (CableRouter.Gap
         *  .fillBefore: by the cable's height, within its block)? The next run doesn't reach back then. */
        private boolean fillsCorner(long[] p, int d) {
            return inCell(p, CableRouter.reverse(d), d, kind.height());
        }

        /** Does a reach of h voxels from p along d stay in the block of the run that lies from p toward run (on the same
         *  axis)? */
        private static boolean inCell(long[] p, int run, int d, int h) {
            int ax = CableRouter.axis(d);
            long at = p[ax] - 16 * cellAlong(p[ax], run) + (d % 2 == 1 ? h : -h);
            return at >= 0 && at <= 16;
        }

        /**
         * The voxel a one-voxel cable gets at an outer corner on a block boundary along its run (CableRouter
         * .boundaryCorner): 0 none, or none in the way; STUB_WHOLE the same, and it is the whole corner (the next run
         * doesn't reach back); STUB_BLOCKED in the way.
         */
        private int boundaryStub(long[] p, int from, int dir, int to) {
            if (kind.width() != 1 || dir < 0) return 0;
            int a = CableRouter.axis(dir);
            if (a == CableRouter.axis(from) || a == CableRouter.axis(to) || (p[a] & 15) != 0) return 0;
            boolean plus = dir % 2 == 1, farFrom = from % 2 == 1, farTo = to % 2 == 1;
            // (toward + off a far face: the run's own reach, checked already)
            if (plus) return !farFrom && farTo && ask(8, p, to, CableRouter.reverse(dir)) ? STUB_BLOCKED : 0;
            if (!farFrom) return 0;
            if (ask(8, p, farTo ? to : from, farTo ? CableRouter.reverse(dir) : dir)) return STUB_BLOCKED;
            return farTo ? 0 : STUB_WHOLE;
        }

        private static final int STUB_WHOLE = 1, STUB_BLOCKED = 2;

        /** The direction of a state right after a corner whose next run would reach back past it (reachBackBlocked) if it
         *  leaves along the corner's edge: below -1, by the edge's axis. (-1: no direction, nothing pending.) */
        static int afterCorner(int edgeAxis) {
            return -2 - edgeAxis;
        }

        /** The edge's axis of an afterCorner direction, else -1. */
        static int edgeOf(int dir) {
            return dir < -1 ? -2 - dir : -1;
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
            if (attach < 0) return worldAsk(pred, p, attach, d);   // (no state lies on no face: not kept)
            long bit = 1L << 6 * pred + d;
            if (w.memo != null) {
                // with a placement cache: its own answers, the point's slot there kept in the record (one lookup a point;
                // near a join, which differs by route, the world is asked as before)
                int slot = recSlot[rec];
                if (slot == -2) slot = recSlot[rec] = w.memoSlot(p);
                if (slot < 0 || !w.cache.covers(p)) return worldAsk(pred, p, attach, d);
                int at = 14 * slot + (attach + 1) * 2;
                long[] b = w.memo.bits;
                if ((b[at] & bit) != 0) {
                    w.cache.hits++;
                    return (b[at + 1] & bit) != 0;
                }
                boolean r = w.fresh(pred, p, attach, d);
                b = w.memo.bits;
                b[at] |= bit;
                if (r) b[at + 1] |= bit;
                return r;
            }
            int at = rec * 12 + attach * 2;
            if ((recMemo[at] & bit) != 0) return (recMemo[at + 1] & bit) != 0;
            boolean r = worldAsk(pred, p, attach, d);
            recMemo[at] |= bit;
            if (r) recMemo[at + 1] |= bit;
            return r;
        }

        private boolean worldAsk(int pred, long[] p, int attach, int d) {
            return switch (pred) {
                case 0 -> w.sup(p, attach, d);
                case 1 -> w.blocked(p, attach, d, false);
                case 2 -> w.blocked(p, attach, d, true);
                case 3 -> w.wall(p, attach, d);
                case 4 -> w.beyond(p, attach, d);
                case 5 -> w.knuckle(p, attach, d);
                case 7 -> w.edgeReach(p, attach, d);
                case 8 -> w.edgeVoxel(p, attach, d);
                default -> w.onSolid(p, attach, d);
            };
        }

        private long lastX = Long.MIN_VALUE, lastY, lastZ;
        private int lastRec;

        /** A placement search growing between aims leans toward this point (null: none, Dijkstra order): A* order with
         *  Manhattan's heuristic, which is consistent, so every state popped still has its least cost and the tree stays
         *  good for any aim; it only reaches the likely aim (the way the player looks) sooner. Not a goal. */
        long[] lean;

        void lean(long[] p) {
            lean = p;
            if (b == null) retarget(null);   // (the open states ordered for it again)
        }

        /** A placement search's new end (null: none, growing only), its open states ordered for it again. */
        void retarget(CableRouter.End nb) {
            b = nb;
            if (nb != null) {
                t[0] = nb.x();
                t[1] = nb.y();
                t[2] = nb.z();
            }
            pinArrive = nb != null && nb.pin() ? nb.dir() : -1;
            tipB = pinArrive >= 0 ? t.clone() : null;
            if (!started) return;
            // re-key the heap (dropping stale entries) and heapify
            int m = 0;
            for (int i = 0; i < heapSize; i++) {
                int n = heapN[i];
                long gg = (1L << 24) - 1 - (heapP[i] & ((1L << 24) - 1));
                if (gg > g[n] || closed[n]) continue;
                long k = key[n];
                heapP[m] = (gg + h(px(k), py(k), pz(k), dirOf(k))) << 24 | (heapP[i] & ((1L << 24) - 1));
                heapN[m] = n;
                m++;
            }
            heapSize = m;
            for (int i = m / 2 - 1; i >= 0; i--) siftDown(i);
        }

        private void siftDown(int i) {
            long p = heapP[i];
            int nn = heapN[i];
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
        }

        /** A placement search answering an aim: arrivals at it through the air recorded (next), the cheapest kept. */
        boolean recordAir;
        long bestAirG = Long.MAX_VALUE;
        int bestAirFrom;
        List<CableRouter.Step> bestAirTrail;

        /** Re-walk the moves of the settled states near the end (within an air stretch's reach), recording arrivals at it
         *  through the air (states in the air being kept by no one); only those that could beat settled (the cost of the
         *  settled state at the end, or Long.MAX_VALUE) and the best arrival so far. */
        void scanAir(long settled) {
            int r = (kind.airLimit() + 2 * lattice) / lattice;
            airExact.clear();   // (else the walks from before would be cut short where they were walked)
            for (int dx = -r; dx <= r; dx++)
                for (int dy = -r + Math.abs(dx); dy <= r - Math.abs(dx); dy++)
                    for (int dz = -r + Math.abs(dx) + Math.abs(dy); dz <= r - Math.abs(dx) - Math.abs(dy); dz++) {
                        long x = t[0] + (long) dx * lattice, y = t[1] + (long) dy * lattice, z = t[2] + (long) dz * lattice;
                        if (x < lo[0] || y < lo[1] || z < lo[2] || x > hi[0] || y > hi[1] || z > hi[2]) continue;
                        int rec = findRec((int) (pack(x, y, z, 0, 0) >>> 6));
                        if (rec < 0 || recNode[rec] < 0) continue;
                        for (int sub = 0; sub < SLOTS_PER_POINT; sub++) {
                            int n = nodeSlots[recNode[rec] + sub];
                            if (n < 0 || !closed[n]) continue;
                            // (every arrival from n costs at least g + Manhattan's distance, as finish() bounds it: none
                            // beats the settled answer or the best arrival so far, each kept only if strictly cheaper.
                            // Near a route's join every walk asks the world uncached: 90% of an aim's time without this)
                            if (g[n] + h(x, y, z, -1) >= Math.min(settled, bestAirG)) continue;
                            long[] pu = at(0);
                            pu[0] = x;
                            pu[1] = y;
                            pu[2] = z;
                            tLen = 0;
                            moves(pu, attachOf(key[n]), dirOf(key[n]), air[n], n < seeds, g[n], n);
                        }
                    }
        }

        /** Has the search a point record (it asked the world or kept a state there) in [x0, x1) etc.? */
        boolean visitedNear(long x0, long y0, long z0, long x1, long y1, long z1) {
            long ax = Math.max(lo[0], x0 + Math.floorMod(lo[0] - x0, lattice)), ay = Math.max(lo[1], y0 + Math.floorMod(lo[1] - y0, lattice)),
                az = Math.max(lo[2], z0 + Math.floorMod(lo[2] - z0, lattice));
            for (long x = ax; x < x1 && x <= hi[0]; x += lattice)
                for (long y = ay; y < y1 && y <= hi[1]; y += lattice)
                    for (long z = az; z < z1 && z <= hi[2]; z += lattice) if (findRec((int) (pack(x, y, z, 0, 0) >>> 6)) >= 0) return true;
            return false;
        }

        /** The record of the point with lattice index li, or -1 (none made). */
        int findRec(int li) {
            int mask = ptKeys.length - 1;
            int i = (li * 0x9E3779B1) >>> 7 & mask;
            while (ptKeys[i] != li) {
                if (ptKeys[i] == -1) return -1;
                i = i + 1 & mask;
            }
            return ptRec[i];
        }

        /** Expand toward the end (open states by g + Manhattan's distance) while an open state could end cheaper than the
         *  best found, settled at the end (node n, -1 none) or arriving through the air (bestAirG); the best node then. */
        int finish(int n, long deadline, BooleanSupplier cancel) {
            seed();   // (a search begun again, its tree empty until grown: from its start)
            while (heapSize > 0) {
                int u = heapN[0];
                long gu = (1L << 24) - 1 - (heapP[0] & ((1L << 24) - 1));
                if (gu > g[u] || closed[u]) {
                    heapPop();
                    continue;
                }
                long bound = Math.min(n < 0 ? Long.MAX_VALUE : g[n], bestAirG);
                if ((heapP[0] >>> 24) >= bound) break;
                if (++expansions > PLACEMENT_CAP || System.nanoTime() > deadline || (expansions & 255) == 0 && cancel != null && cancel.getAsBoolean())
                    throw new PipeRouter.GaveUp();
                heapPop();
                long k = key[u];
                long x = px(k), y = py(k), z = pz(k);
                int att = attachOf(k), dir = dirOf(k);
                closed[u] = true;
                if (airExact.size() > AIR_MEMO_MAX) airExact.clear();
                long[] pu = at(0);
                pu[0] = x;
                pu[1] = y;
                pu[2] = z;
                tLen = 0;
                moves(pu, att, dir, air[u], u < seeds, g[u], u);
                if (goal(x, y, z, att, dir, outer[u], prevAttach[u]) && (n < 0 || g[u] < g[n])) n = u;
            }
            return n;
        }

        /** The settled state at the end that ends the route most cheaply (the first settled: Dijkstra order), or -1. */
        int settledGoal() {
            long k = pack(t[0], t[1], t[2], 0, 0);
            int li = (int) (k >>> 6), mask = ptKeys.length - 1;
            int i = (li * 0x9E3779B1) >>> 7 & mask;
            while (ptKeys[i] != li) {
                if (ptKeys[i] == -1) return -1;
                i = i + 1 & mask;
            }
            int rec = ptRec[i], best = -1, base = recNode[rec];
            if (base < 0) return -1;
            for (int sub = 0; sub < SLOTS_PER_POINT; sub++) {
                int n = nodeSlots[base + sub];
                if (n < 0 || !closed[n]) continue;
                long kk = key[n];
                if (!goal(t[0], t[1], t[2], attachOf(kk), dirOf(kk), outer[n], prevAttach[n])) continue;
                if (best < 0 || g[n] < g[best]) best = n;
            }
            return best;
        }

        /** CableRouter.cell's coordinate along a step's own axis, toward (a direction on that axis). */
        static long cellAlong(long v, int toward) {
            return (v >> 4) - ((toward & 1) == 0 && (v & 15) == 0 ? 1 : 0);
        }

        /** Is this state the leg's end? At t, on its face (any face for an end with none). An end has no direction: it
         *  is reached any way the geometry allows (Baughn 2026-11-30: "these are voxels; why do they have
         *  orientation?"), so a route and its reverse cost the same; but a pin, reached along its line (pinArrive). */
        boolean goal(long x, long y, long z, int attach, int dir, boolean out, int prevAtt) {
            return b != null && x == t[0] && y == t[1] && z == t[2] && (b.attach() < 0 || attach == b.attach()) && (pinArrive < 0 || dir == pinArrive);
        }

        // --- the search's nodes ---
        long[] key = new long[1 << 10], g = new long[1 << 10];
        int[] parent = new int[1 << 10], air = new int[1 << 10], prevAttach = new int[1 << 10];
        boolean[] outer = new boolean[1 << 10];
        /** Popped with its g final (a placement search, Dijkstra order: every such state's route is optimal). */
        boolean[] closed = new boolean[1 << 10];
        Object[] trail = new Object[1 << 10];
        int nodes, pushes, seeds;
        // (points by lattice index: an open-addressing table to a record per point: its world answers and, once it has a
        // state, its node slots (face and direction), so a point's states sit together and one probe finds them)
        private int[] ptKeys = filled(1 << 12), ptRec = new int[1 << 12];
        private int ptCount;
        /** Per record: where its node slots start in nodeSlots, or -1. */
        int[] recNode = filled(1 << 10);
        /** Node slots a point's states take: face (attach + 1, 0..6) x direction (dir + 1, 0..6). */
        static final int SLOTS_PER_POINT = 49;
        int[] nodeSlots = filled(SLOTS_PER_POINT << 8);
        private int slotsUsed;

        private static int[] filled(int n) {
            int[] a = new int[n];
            Arrays.fill(a, -1);
            return a;
        }

        /** Per point record: its world answers (6 faces x known, value), with no placement cache; with one, its slot there
         *  (-2 not looked up yet). */
        long[] recMemo;
        int[] recSlot = filledN(1 << 10, -2);

        private static int[] filledN(int n, int v) {
            int[] a = new int[n];
            Arrays.fill(a, v);
            return a;
        }

        /** The slot in nodeSlots of state key k (its point's record and slots made if new). */
        int slotOf(long k) {
            int rec = recOf((int) (k >>> 6));
            int base = recNode[rec];
            if (base < 0) {
                if (slotsUsed + SLOTS_PER_POINT > nodeSlots.length) {
                    int old = nodeSlots.length;
                    nodeSlots = Arrays.copyOf(nodeSlots, old * 2);
                    Arrays.fill(nodeSlots, old, old * 2, -1);
                }
                base = recNode[rec] = slotsUsed;
                slotsUsed += SLOTS_PER_POINT;
            }
            int sub = (int) (k & 63);
            return base + ((sub >> 3) * 7 + (sub & 7));
        }

        /** Points with a record (lab). */
        int points() {
            return ptCount;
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
            if (rec >= recNode.length) {
                int old = recNode.length;
                recNode = Arrays.copyOf(recNode, old * 2);
                Arrays.fill(recNode, old, old * 2, -1);
                if (recMemo != null) recMemo = Arrays.copyOf(recMemo, old * 2 * 12);
                recSlot = Arrays.copyOf(recSlot, old * 2);
                Arrays.fill(recSlot, old, old * 2, -2);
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
            // (an afterCorner direction takes one of the two directions along its face's normal, which no run has)
            if (dir < -1) {
                int n = CableRouter.axis(attach);
                dir = attach / 2 * 2 + (edgeOf(dir) == (n + 1) % 3 ? 0 : 1);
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
            int d = (int) (k & 7) - 1, attach = attachOf(k);
            if (d < 0 || attach < 0 || d / 2 != attach / 2) return d;
            return afterCorner((CableRouter.axis(attach) + 1 + d % 2) % 3);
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
            // (a placement search: none while growing, Dijkstra order; toward an aim Manhattan's distance alone, which is
            // consistent: a state popped has its least cost whatever the aim, so the tree stays good for the next)
            if (placement) {
                long[] to = b != null ? t : lean;
                return to == null ? 0 : (Math.abs(to[0] - x) + Math.abs(to[1] - y) + Math.abs(to[2] - z)) * UNIT;
            }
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
                // (shut: every voxel solid, or every voxel in the way, a machine's block: no cable point lies inside it.
                // Only where that is sure: a block with any room, a voxel block's or a shape's, is open; shut wrongly, a
                // route through it would be lost, open wrongly only loosens the bound)
                boolean shut = space.solid(x, y, z, x + 16, y + 16, z + 16)
                    || space.blocked(x, y, z, x + 16, y + 16, z + 16) && space.filled(x, y, z, x + 16, y + 16, z + 16);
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
                closed = Arrays.copyOf(closed, n);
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
            int n = nodeSlots[at];
            if (n >= 0 && gg >= g[n]) return;
            long hq = h(q[0], q[1], q[2], dir);
            if (hq >= UNREACHABLE) return;   // (cut off from the end)
            if (n < 0) {
                n = node(k);
                nodeSlots[at] = n;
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
            seed();
            int until = cap > 0 ? expansions + cap : Integer.MAX_VALUE;
            boolean found = false, gaveUp = false, paused = false;
            try {
                while (heapSize > 0) {
                    if (expansions >= until) {
                        paused = true;
                        return CAPPED;
                    }
                    if (++expansions > (placement ? PLACEMENT_CAP : MAX_EXPANSIONS) || System.nanoTime() > deadline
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
                    boolean isGoal = goal(x, y, z, att, dir, outer[u], prevAttach[u]);
                    if (isGoal && !placement) {
                        found = true;
                        cost = g[u];
                        airOut[0] = air[u];
                        endDir = dir;
                        return path(u);
                    }
                    closed[u] = true;
                    // (the air walk's memory kept bounded: it only saves walks again, between one expansion's walk and the
                    // next; within a walk it stays whole)
                    if (airExact.size() > AIR_MEMO_MAX) airExact.clear();
                    long[] pu = at(0);
                    pu[0] = x;
                    pu[1] = y;
                    pu[2] = z;
                    tLen = 0;
                    moves(pu, att, dir, air[u], u < seeds, g[u], u);
                    // (a placement search goes on from its goal too: the tree serves the next aim)
                    if (isGoal) {
                        found = true;
                        cost = g[u];
                        airOut[0] = air[u];
                        endDir = dir;
                        return path(u);
                    }
                }
                return null;
            } finally {
                if (trace != null && !paused) trace.searched(expansions, stale, pushes, found, gaveUp);
            }
        }

        /** The start's states pushed, once (search, and a placement's finish after it began again). */
        void seed() {
            if (started) return;
            started = true;
            if (COARSE && !placement) buildCoarse();
            // (a start with no face, a pin in mid-air: on each face there)
            for (int f = attach0 >= 0 ? attach0 : 0; f <= (attach0 >= 0 ? attach0 : 5); f++) {
                long k0 = pack(s[0], s[1], s[2], f, lastDir);
                int n0 = node(k0);
                nodeSlots[slotOf(k0)] = n0;
                g[n0] = 0;
                parent[n0] = -1;
                air[n0] = air0;
                prevAttach[n0] = -2;
                heapPush(h(s[0], s[1], s[2], lastDir), 0, n0);
            }
            seeds = nodes;
        }

        private boolean started;
        /** The cost of the path found, and the direction of its last state (after a corner: afterCorner). */
        long cost;
        int endDir = -1;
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
            // (an end reached in mid-air; not in a placement search, whose tree outlives the aim: a state kept there with air
            // behind it would serve later aims as if it had to have it)
            if (!placement && goal(q[0], q[1], q[2], attach, dir, out, prev)) push(q, attach, dir, gg, from, out, prev, nAir);
            if (recordAir && gg < bestAirG && goal(q[0], q[1], q[2], attach, dir, out, prev)) {
                bestAirG = gg;
                bestAirFrom = from;
                List<CableRouter.Step> tr = new ArrayList<>(tLen + 1);
                for (int i = 0; i < tLen; i++) tr.add(new CableRouter.Step(tX[i], tY[i], tZ[i], tA[i], tO[i]));
                tr.add(new CableRouter.Step(q[0], q[1], q[2], attach, out));
                bestAirTrail = tr;
            }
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
