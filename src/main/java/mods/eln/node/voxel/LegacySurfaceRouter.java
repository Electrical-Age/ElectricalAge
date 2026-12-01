package mods.eln.node.voxel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * FOR REMOVAL: the cable router as it was before SurfaceRouter (router study step 5, 2026-11-30), two passes
 * (supports only, then air states with an air counter in the key). Kept only so the lab can compare the two
 * (`/elnlab routecompare`, Router2Test); nothing in the game routes with it. Delete with the comparison once
 * SurfaceRouter has shipped a release.
 */
final class LegacySurfaceRouter {
    private LegacySurfaceRouter() {
    }

    /** Its air tiers (+4 per lattice step up to 10 voxels, +16 up to 20, in its own units: 2 a step). */
    static final int[][] AIR = {{10, 4}, {20, 16}};

    /** A route along faces from start through the waypoints to end: supports only first, then with the air (its tiers). */
    static CableRouter.Result route(CableRouter.Space space, RouteKind kind, CableRouter.End start, List<CableRouter.End> waypoints,
                                      CableRouter.End end, long budgetMs) {
        if (kind.airLimit() > 0) kind = kind.withAir(AIR);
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
        if (end.pin() && Router.lineBlocked(space, kind, end, false) || waypoints.isEmpty() && start.pin() && Router.lineBlocked(space, kind, start, true)) {
            Router.LAST_EXPANSIONS.set(0);   // (no search)
            return new CableRouter.Result(null, Router.PIN_BLOCKED);
        }
        boolean midAir = inAir(space, kind, end, false) || waypoints.isEmpty() && inAir(space, kind, start, true);
        if (midAir) {
            if (Router.TRACE.get() != null) Router.TRACE.get().pass(true);
            return surfaceUntil(space, kind, start, waypoints, end, deadline);
        }
        Router.Trace trace = Router.TRACE.get();
        if (trace != null) trace.pass(false);
        CableRouter.Result onSupport = surfaceUntil(space, kind.withAir(RouteKind.NO_AIR), start, waypoints, end, deadline);
        if (trace != null) trace.pass(true);
        CableRouter.Result withAir = surfaceUntil(space, kind, start, waypoints, end, deadline);
        if (withAir.error == null || onSupport.error != null) return withAir;
        return onSupport;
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
                    boolean pin = leg + 2 == stops.size() && b.pin() && b.dir() >= 0 && Router.approachCost(space, kind, new long[]{b.x(), b.y(), b.z()}, b.dir()) != null
                        || leg == 0 && a.pin() && a.dir() >= 0 && Router.approachCost(space, kind, new long[]{a.x(), a.y(), a.z()}, CableRouter.reverse(a.dir())) != null;
                    String why = (one ? "no path" : "no path on leg " + (leg + 1))
                        + (kind.airLimit() > 0 ? "; max gap " + Router.blocks((pin ? 2 : 1) * kind.airLimit()) + (one ? " blocks" : "") : "");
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
            return new CableRouter.Result(null, kind.airLimit() > 0 ? Router.GAVE_UP + "; max gap " + Router.blocks((pin ? 2 : 1) * kind.airLimit()) : Router.GAVE_UP);
        }
        return new CableRouter.Result(CableRouter.simplify(out), null);
    }

    /** A surface leg's expansion limit: CableRouter.MAX_EXPANSIONS; the route lab raises it for uncapped baselines. */
    static int surfaceLimit = CableRouter.MAX_EXPANSIONS;

    /** One leg from a to b; air[0] is the air run at a on entry and at b on return. */
    private static List<CableRouter.Step> surfaceLeg(CableRouter.Space space, RouteKind kind, CableRouter.End a, int attach0, int lastDir,
                                             int[] air, CableRouter.End b, int arriveDir, long deadline) {
        int lattice = kind.lattice();
        long[] s = {a.x(), a.y(), a.z()}, t = {b.x(), b.y(), b.z()};
        for (int i = 0; i < 3; i++) if (Math.floorMod(s[i], lattice) != 0 || Math.floorMod(t[i], lattice) != 0) return null;
        long[] lo = new long[3], hi = new long[3];
        for (int i = 0; i < 3; i++) {
            lo[i] = Math.min(s[i], t[i]) - kind.margin();
            hi[i] = Math.max(s[i], t[i]) + kind.margin();
        }
        Map<Router.SKey, Router.SKey> from = new HashMap<>();
        Map<Router.SKey, Boolean> outer = new HashMap<>();
        Router.SKey k0 = new Router.SKey(s[0], s[1], s[2], attach0, lastDir, air[0]);
        boolean leavePort = a.dir() >= 0 && lastDir == a.dir();
        // with an air allowance: a state reached as cheaply with no more air behind it makes this one pointless (it can do
        // everything this one can); without that pruning the air states multiplied the search past its budget wherever
        // the air opened new ground (a gap over a floor: 250 ms for a 5-block bridge)
        int airSlots = kind.airLimit() / lattice + 1;
        Map<Router.SKey, long[]> byAir = new HashMap<>();
        // (a pin counts as a support for the air limit, Baughn 2026-11-29: a stretch leaving a pin in mid-air may run to
        // twice the limit, to where it lands)
        long land = leavePort && a.pin() ? landing(space, kind, s, a.dir()) : -1;
        // the end: at t, on its face, arriving along arriveDir; or round an outer corner at t from the face whose support
        // lies toward arriveDir, the way a route that starts at a device may leave it (a pin at the edge of a block on a
        // pillar: up the pillar's side and over its edge onto the pin. Baughn 2026-11-18, #514: routes started at the
        // three-channel logger's inputs went down the side, routes to them found no way)
        // (an end in mid-air reached along arriveDir: the air stretch to it is compulsory, and a heuristic that knows its
        // least cost keeps the search off the open ground round it: a floor 2 blocks under a pin gave up on the budget)
        long[] tail = arriveDir >= 0 ? Router.approachCost(space, kind, t, arriveDir) : null;
        // (nothing within reach of it: no route can end there; a pin is reached from twice as far, Q3 (c))
        if (tail != null && (tail.length - 1) * lattice > (b.pin() ? 2 : 1) * kind.airLimit()) return null;
        long approach = tail == null || !b.pin() ? -1 : (long) (tail.length - 1) * lattice;   // (the air that must lie straight before a pin)
        // (a start on the pin's line, under it: it may lift off straight there, toward the pin, as if a step had brought it
        // there; a route started on a cable right under a pin rises from it)
        boolean underPin = approach > 0 && along(s, t, arriveDir) >= 0 && along(s, t, arriveDir) <= approach;
        Router.SKey goal = Router.search(k0, k -> Router.h(new long[]{k.x(), k.y(), k.z()}, t) + (tail == null ? 0 : approachLeft(tail, new long[]{k.x(), k.y(), k.z()}, t, arriveDir, lattice)),
            k -> k.x() == t[0] && k.y() == t[1] && k.z() == t[2] && (b.attach() < 0 || k.attach() == b.attach())
                && (arriveDir < 0 || k.dir() == arriveDir
                    || k.dir() < 0 && outer.getOrDefault(k, false) && from.get(k) != null && from.get(k).attach() == arriveDir),
            (k, g0, push0) -> {
                Router.Push<Router.SKey> push = airSlots == 1 ? push0 : (kk, nk, g) -> {
                    // (past the limit only on a pin's line, a few states: not pruned, and the array stays the limit's size)
                    if (nk.air() > kind.airLimit()) return push0.push(kk, nk, g);
                    long[] best = byAir.computeIfAbsent(new Router.SKey(nk.x(), nk.y(), nk.z(), nk.attach(), nk.dir(), 0), q -> {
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
                    if (Router.out(q, lo, hi)) continue;
                    // a cable stays inside its block: it crosses a block's edge, never runs along one (it would straddle two)
                    if (Math.floorMod(p[3 - n - CableRouter.axis(d)], 16) == 0) continue;
                    // off a support (a gap, a ledge, lifted off a face): only within the kind's air allowance, at its
                    // tier's extra cost, and with clearance on the support side too (parts aren't support: an air run
                    // must not lie on a pipe or another cable). A supported step lands: the air run starts over
                    int nAir = 0, airCost = 0;
                    if (!Router.surfaceSupported(space, kind, p, k.attach(), d)) {
                        nAir = k.air() + lattice;
                        // past the limit only on a straight stretch to or from a pin, priced by the distance to that end
                        airCost = kind.airCost(nAir <= kind.airLimit() ? nAir : toPin(q, d, nAir, s, a.dir(), land, t, arriveDir, approach, kind.airLimit()));
                        if (airCost < 0 || Router.surfaceStepBlocked(space, kind, p, k.attach(), d, true)) continue;
                    } else if (Router.surfaceStepBlocked(space, kind, p, k.attach(), d, false)) continue;
                    long[] cp = CableRouter.cell(p, k.attach(), d), cq = CableRouter.cell(q, k.attach(), CableRouter.reverse(d));
                    long g = g0 + lattice + airCost + (k.dir() >= 0 && k.dir() != d ? kind.bend() : 0)
                        + (cp[0] != cq[0] || cp[1] != cq[1] || cp[2] != cq[2] ? kind.blockEntered() : 0);
                    Router.SKey nk = new Router.SKey(q[0], q[1], q[2], k.attach(), d, nAir);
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
                    if (Router.solidBeyond(space, kind, p, k.attach(), e, false)) {
                        // inner corner: up the wall met here
                        Router.SKey nk = new Router.SKey(p[0], p[1], p[2], e, -1, k.air());
                        if (push.push(k, nk, g0 + kind.bend())) outer.remove(nk);
                        continue;
                    }
                    // lifting off: a kind that may leave its support turns up off the face it lies on, anywhere on it, as
                    // if a wall stood straight ahead; the steps after it are air steps until it lands. Only from a support,
                    // and only ahead: toward another side the turn would wrap round the support's own edge, which is an
                    // outer corner (a knuckle), not this
                    if (airy && k.air() == 0 && (e == k.dir() || underPin && k.equals(k0) && k.dir() < 0)) {
                        Router.SKey nk = new Router.SKey(p[0], p[1], p[2], e, -1, 0);
                        if (push.push(k, nk, g0 + kind.bend())) outer.remove(nk);
                    }
                    // outer corner: round the support's edge onto its face toward e
                    if (Router.solidBeyond(space, kind, p, k.attach(), e, true)) continue;
                    if (!Router.solidBeyond(space, kind, p, k.attach(), CableRouter.reverse(e), true)) continue;
                    if (Router.knuckleBlocked(space, kind, p, k.attach(), e)) continue;
                    Router.SKey nk = new Router.SKey(p[0], p[1], p[2], CableRouter.reverse(e), -1, k.air());
                    if (push.push(k, nk, g0 + kind.bend())) outer.put(nk, true);
                }
            }, from, surfaceLimit, deadline);
        if (goal == null) return null;
        air[0] = goal.air();
        List<CableRouter.Step> path = new ArrayList<>();
        for (Router.SKey c = goal; c != null; c = from.get(c)) path.add(0, new CableRouter.Step(c.x(), c.y(), c.z(), c.attach(), outer.getOrDefault(c, false)));
        return path;
    }

    // (the pin helpers only the router before used: moved from Router)

    /** Is a route end in mid-air on its line (nothing in reach where the cable must arrive, or leave from a start)? */
    static boolean inAir(CableRouter.Space space, RouteKind kind, CableRouter.End e, boolean start) {
        if (e.dir() < 0) return false;
        return Router.approachCost(space, kind, new long[]{e.x(), e.y(), e.z()}, start ? CableRouter.reverse(e.dir()) : e.dir()) != null;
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

    /** The heuristic's share of approachCost for a state at p: the steps left on t's line, or the whole stretch off it. */
    static long approachLeft(long[] tail, long[] p, long[] t, int d, int lattice) {
        long j = along(p, t, d);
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
        long[] tail = Router.approachCost(space, kind, s, CableRouter.reverse(d));
        if (tail == null) return -1;
        long land = (long) (tail.length - 1) * kind.lattice();
        return land <= 2L * kind.airLimit() ? land : -1;
    }
}
