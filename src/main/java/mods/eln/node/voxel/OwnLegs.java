package mods.eln.node.voxel;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A cable route's own earlier legs (the stretches between two clicks) in the way of its later ones: a route that crossed
 * itself is searched again so (JoinLoop; #687). For each later leg the pieces the legs before it lay stand in the
 * world as old cables would: in the way, and, with cables resting on supports ([cables] cableRests), climbed over. Round
 * the waypoint a leg starts at the piece it goes on from is free, and holds nothing. The search, the server's gate
 * (CablePlacer.validated's replay) and the lay (Laying.restsFor) take the pieces and what may rest on what from here.
 * Besides: boxes a leg may not take (bar), where it crossed itself.
 */
final class OwnLegs implements JoinLoop.Own<List<CableRouter.Step>>, SurfaceRouter.Legs {
    /** The world without the route. */
    interface World {
        /** The voxel block at p as a lay finds it, or null (OwnLegs.existing). */
        Laying.Existing at(BlockPos p);

        /** What the router reads with these pieces in it (by block; none: as it is). */
        CableRouter.Space with(Map<BlockPos, Own> own);
    }

    /** The route's own pieces in a block: the voxels they take there from a later leg, those a later leg may rest on, and
     *  the rest of them. */
    record Own(BitSet taken, List<VoxelPart> holds, List<VoxelPart> loose) {
        Own() {
            this(new BitSet(4096), new ArrayList<>(), new ArrayList<>());
        }
    }

    private record Bar(int leg, long[] box) {
    }

    /** Where a leg starts: the route up to it, and the state it goes on from (SurfaceRouter's: direction, voxels in the air). */
    record Start(List<CableRouter.Step> before, int dir, int air) {
    }

    private final int tier;
    private final CableSpec spec;
    private final CableRouter.End start, end;
    private final List<CableRouter.End> wps;
    private final int reach;
    private World world;
    /** Where each leg but the last ends (voxels along the route as searched), of the last search or replay. */
    private final long[] ends;

    OwnLegs(int tier, CableSpec spec, CableRouter.End start, List<CableRouter.End> wps, CableRouter.End end) {
        this.tier = tier;
        this.spec = spec;
        this.start = start;
        this.wps = wps;
        this.end = end;
        reach = reach(CablePlacer.tierOf(tier, spec));
        ends = new long[wps.size()];
    }

    /** The world for the next search or replay. */
    OwnLegs in(World w) {
        world = w;
        return this;
    }

    /** Where the legs but the last end, along the route as searched less its first head voxels (cut at its join). */
    double[] ends(long head) {
        double[] e = new double[ends.length];
        for (int i = 0; i < e.length; i++) e[i] = Math.max(0, ends[i] - head);
        return e;
    }

    @Override
    public CableRouter.Space of(int leg, List<CableRouter.Step> before) {
        CableRouter.Space s = null;
        if (leg > 0) {
            ends[leg - 1] = length(before);
            s = world.with(own(before, leg));
        }
        List<long[]> boxes = new ArrayList<>();
        for (Bar b : bars) if (b.leg == leg) boxes.add(b.box);
        return boxes.isEmpty() ? s : new Barred(s == null ? world.with(Map.of()) : s, boxes);
    }

    /** The first leg replayed with the earlier legs in the world (0: none; the ones before it in the world as it is). */
    private int first;

    /**
     * The route (as searched) by the router's rule (SurfaceRouter.replay): in the world as it is; where it breaks the rule
     * so, from that leg on with the earlier legs in the world, on which it may rest (over). If that leg is then too long in
     * the air, once more from the leg before it, which may have passed as an air run over an earlier leg and left it too
     * little. Never more than three times over the route: this runs for a client's route on the server's thread.
     */
    SurfaceRouter.Replay replay(List<CableRouter.Step> raw) {
        CablePart.Tier t = CablePlacer.tierOf(tier, spec);
        RouteKind kind = RouteKind.cable("cable", t.width(), t.height());
        CableRouter.Space plain = world.with(Map.of());
        starts = new Start[wps.size() + 1];
        first = 0;
        int[] last = {0};
        SurfaceRouter.Legs legs = new SurfaceRouter.Legs() {
            @Override
            public CableRouter.Space of(int leg, List<CableRouter.Step> before) {
                ends[leg - 1] = length(before);
                last[0] = leg;
                return first > 0 && leg >= first ? world.with(own(before, leg)) : null;
            }

            @Override
            public void at(int leg, List<CableRouter.Step> before, int dir, int air) {
                starts[leg] = new Start(before, dir, air);
            }
        };
        SurfaceRouter.Replay rp = SurfaceRouter.replay(plain, kind, start, wps, end, raw, legs);
        if (rp.ok() || last[0] == 0 || !Rests.enabled) return rp;
        first = last[0];
        SurfaceRouter.Replay again = SurfaceRouter.replay(plain, kind, start, wps, end, raw, legs);
        if (!again.ok() && first > 1 && last[0] == first && SurfaceRouter.TOO_LONG.equals(again.violation())) {
            first--;
            again = SurfaceRouter.replay(plain, kind, start, wps, end, raw, legs);
        }
        if (again.ok()) return again;
        first = 0;
        return rp;
    }

    /** Could the route last replayed only be with its own earlier legs to rest on? */
    boolean over() {
        return first > 0;
    }

    private static long length(List<CableRouter.Step> steps) {
        return new CableRouter.Result(steps, null).lengthLong();
    }

    /** The pieces of the route so far, as the leg that goes on from its end finds them. */
    private Map<BlockPos, Own> own(List<CableRouter.Step> before, int leg) {
        List<BlockPos> at = new ArrayList<>();
        List<CablePart> cps = new ArrayList<>();
        List<CableRouter.Piece> pieces = CablePlacer.parts(tier, spec, before, at, cps);
        List<VoxelPart> parts = new ArrayList<>(cps);
        double[] legs = java.util.Arrays.copyOf(ends(0), leg);
        if (Rests.enabled) Laying.restsFor(at, parts, world::at, holders(tier, spec, before, pieces, at, cps, legs));
        CableRouter.Step w = before.get(before.size() - 1);
        long[] p = {w.x(), w.y(), w.z()};
        Map<BlockPos, Own> out = new HashMap<>();
        for (int i = 0; i < cps.size(); i++) {
            BlockPos b = at.get(i);
            Own o = out.computeIfAbsent(b, k -> new Own());
            (near(cps.get(i), b, p, reach) ? o.loose : o.holds).add(cps.get(i));
            for (int[] x : cps.get(i).taken()) VoxelNode.fill(o.taken, x);
        }
        BitSet cube = new BitSet(4096);
        for (var e : out.entrySet()) {
            BlockPos b = e.getKey();
            int[] c = new int[6];
            for (int a = 0; a < 3; a++) {
                c[a] = (int) Math.max(0, p[a] - reach - 16L * b.get(axis(a)));
                c[a + 3] = (int) Math.min(16, p[a] + reach - 16L * b.get(axis(a)));
            }
            if (c[0] >= c[3] || c[1] >= c[4] || c[2] >= c[5]) continue;
            cube.clear();
            VoxelNode.fill(cube, c);
            e.getValue().taken.andNot(cube);
        }
        return out;
    }

    private static net.minecraft.core.Direction.Axis axis(int a) {
        return net.minecraft.core.Direction.Axis.VALUES[a];
    }

    /** How far round its first point a leg may take its own route's voxels: past the end of the run it goes on from, whose
     *  cross-section its first step may turn through. */
    private static int reach(CablePart.Tier t) {
        return Math.max(t.width(), t.height()) + 1;
    }

    /** Does the piece (in block b) reach into the cube of half-side r round p? */
    private static boolean near(CablePart c, BlockPos b, long[] p, int r) {
        for (int[] x : c.boxes()) {
            boolean in = true;
            for (int a = 0; a < 3; a++) {
                long o = 16L * b.get(axis(a));
                in &= o + x[a] < p[a] + r && o + x[a + 3] > p[a] - r;
            }
            if (in) return true;
        }
        return false;
    }

    /**
     * For each piece of a route, the route's own earlier pieces it may rest on: those of the legs before its own, but for
     * the ones round the waypoint its leg starts at (as own has them). legs: where each leg but the last ends (voxels
     * along steps). Only those near enough to lie on; null if there are none for any piece.
     */
    static List<List<VoxelPart>> holders(int tier, CableSpec spec, List<CableRouter.Step> steps, List<CableRouter.Piece> pieces, List<BlockPos> at,
                                         List<CablePart> cps, double[] legs) {
        int reach = reach(CablePlacer.tierOf(tier, spec));
        List<List<VoxelPart>> out = new ArrayList<>();
        boolean any = false;
        for (int i = 0; i < cps.size(); i++) {
            int leg = legAt(pieces.get(i).hi(), legs);
            List<VoxelPart> l = new ArrayList<>();
            if (leg > 0) {
                long[] w = pointAt(steps, legs[leg - 1]);
                for (int j = 0; j < i; j++)
                    if (beside(cps.get(i), at.get(i), cps.get(j), at.get(j)) && legAt(pieces.get(j).hi(), legs) < leg && !near(cps.get(j), at.get(j), w, reach)) l.add(cps.get(j));
            }
            any |= !l.isEmpty();
            out.add(l);
        }
        return any ? out : null;
    }

    /** Are two pieces (in blocks p and q) within 2 voxels of each other: a rest's pad and its support's grown edge reach less. */
    private static boolean beside(CablePart a, BlockPos p, CablePart b, BlockPos q) {
        int[] d = {16 * (q.getX() - p.getX()), 16 * (q.getY() - p.getY()), 16 * (q.getZ() - p.getZ())};
        if (Math.max(Math.abs(d[0]), Math.max(Math.abs(d[1]), Math.abs(d[2]))) > 16) return false;
        for (int[] x : a.boxes())
            for (int[] y : b.boxes()) {
                boolean in = true;
                for (int k = 0; k < 3; k++) in &= y[k] + d[k] <= x[k + 3] + 2 && x[k] <= y[k + 3] + d[k] + 2;
                if (in) return true;
            }
        return false;
    }

    /** The view with the pieces others of the route rest on in it (holders: per piece; its rests given): how its free
     *  spans hang is worked out over them. */
    static RouteView held(RouteView view, List<BlockPos> at, List<CablePart> cps, List<List<VoxelPart>> holders) {
        java.util.Set<VoxelPart> under = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int i = 0; i < cps.size(); i++) if (cps.get(i).resting()) under.addAll(holders.get(i));
        Map<BlockPos, Own> own = new HashMap<>();
        for (int i = 0; i < cps.size(); i++) {
            if (!under.contains(cps.get(i))) continue;
            Own o = own.computeIfAbsent(at.get(i), k -> new Own());
            o.holds.add(cps.get(i));
            for (int[] x : cps.get(i).taken()) VoxelNode.fill(o.taken, x);
        }
        return RouteView.with(view, own);
    }

    /** The leg a point s voxels along the route lies in. */
    static int legAt(double s, double[] legs) {
        int k = 0;
        while (k < legs.length && s > legs[k]) k++;
        return k;
    }

    /** The leg in which a piece of the route comes nearest to a box (world voxels), the first time or, last, the last: a
     *  piece may go on through a waypoint, and come over itself after it. */
    private static int legAt(List<CableRouter.Step> steps, CableRouter.Piece p, long[] box, double[] legs, boolean last) {
        int first = legAt(p.lo(), legs), leg = legAt(p.hi(), legs);
        if (first == leg) return leg;
        long best = Long.MAX_VALUE;
        for (double s = p.lo(); s <= p.hi(); s++) {
            long[] q = pointAt(steps, s);
            long d = 0;
            for (int a = 0; a < 3; a++) d += Math.abs(2 * q[a] - box[a] - box[a + 3]);
            if (d > best || d == best && !last) continue;
            best = d;
            leg = legAt(s, legs);
        }
        return leg;
    }

    /** The point s voxels along the steps. */
    private static long[] pointAt(List<CableRouter.Step> steps, double s) {
        for (int i = 1; i < steps.size(); i++) {
            CableRouter.Step a = steps.get(i - 1), b = steps.get(i);
            long n = Math.abs(b.x() - a.x()) + Math.abs(b.y() - a.y()) + Math.abs(b.z() - a.z()), k = (long) s;
            if (k <= n) return new long[]{a.x() + Long.signum(b.x() - a.x()) * k, a.y() + Long.signum(b.y() - a.y()) * k, a.z() + Long.signum(b.z() - a.z()) * k};
            s -= n;
        }
        CableRouter.Step e = steps.get(steps.size() - 1);
        return new long[]{e.x(), e.y(), e.z()};
    }

    /** World.at over a view: a voxel block as it is, a decorative block as the voxel block a lay makes of it; else null. */
    static Function<BlockPos, Laying.Existing> existing(RouteView view) {
        return p -> {
            if (!view.loaded(p)) return null;
            RouteView.Kind k = RouteView.kind(view.state(p));
            if (k == RouteView.Kind.MIMIC) return new Laying.Existing(new BitSet(4096), List.of(), Mimic.boxes(view.state(p), view.shapes(), p));
            RouteView.Voxels v = k == RouteView.Kind.VOXEL ? view.voxels(p) : null;
            return v == null || v.parts() == null ? null : new Laying.Existing(v.ground(), v.parts(), v.hostBoxes());
        };
    }

    /** World s with boxes (world voxels) in the way. */
    private static final class Barred extends CableRouter.Over {
        private final List<long[]> boxes;

        Barred(CableRouter.Space s, List<long[]> boxes) {
            super(s);
            this.boxes = boxes;
        }

        @Override
        public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
            for (long[] b : boxes) if (b[0] < x1 && x0 < b[3] && b[1] < y1 && y0 < b[4] && b[2] < z1 && z0 < b[5]) return true;
            return super.blocked(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public CableRouter.Space on(int face) {
            return new Barred(s.on(face), boxes);
        }
    }

    // --- searching again ---

    /** Searches for a way round at most (of some 500 random routes that found one, none took more). */
    static final int SEARCHES = 3;
    /** Searches with boxes barred at most (each bars where the one before still crossed itself). */
    static final int BARS = 2;

    private final List<Bar> bars = new ArrayList<>();
    private boolean on;
    private int from, searches, barred, grounded = -1, wasGrounded = -1;
    private Start[] starts;
    private List<Bar> crossed = List.of();

    /** Is the route searched with this (after a first route that crossed itself)? */
    boolean on() {
        return on;
    }

    @Override
    public int from() {
        return from;
    }

    @Override
    public Start start() {
        return starts[from];
    }

    @Override
    public boolean grounded(int leg) {
        return leg == grounded;
    }

    @Override
    public void afresh() {
        from = 0;
        grounded = -1;
        bars.clear();
    }

    /**
     * One that crosses itself, by the lay's own rule, is searched again from the first leg that comes over an earlier part;
     * the legs before stay as they are:
     * <ul>
     * <li>over an earlier leg: with the earlier legs in the way (of);</li>
     * <li>over its own beginning, having started in mid-air, where a cable can't turn (a wide cable along the top of a thin
     * one hangs over it, unsupported): with the leg before it kept on supports, so that it starts on one;</li>
     * <li>else, over itself: with the places where it did barred to it.</li>
     * </ul>
     */
    @Override
    public JoinLoop.Next next(RoutePlacer.Routed<List<CableRouter.Step>> r) {
        List<CableRouter.Step> path = r.path();
        List<BlockPos> at = new ArrayList<>();
        List<CablePart> cps = new ArrayList<>();
        List<CableRouter.Piece> pieces = CablePlacer.parts(tier, spec, path, at, cps);
        List<Laying.Cross> crossings = Laying.crossings(at, new ArrayList<>(cps));
        if (crossings.isEmpty()) return JoinLoop.Next.FINE;
        if (!replay(r.raw()).ok()) return JoinLoop.Next.NONE;   // (rare: a leg found in one world, its air run counted on into the next leg's in the other)
        double[] legs = ends(r.head());
        int leg = Integer.MAX_VALUE;
        for (Laying.Cross c : crossings) leg = Math.min(leg, legAt(path, pieces.get(c.later()), c.box(), legs, c.earlier() == c.later()));
        boolean over = false;
        crossed = new ArrayList<>();
        for (Laying.Cross c : crossings) {
            if (legAt(path, pieces.get(c.later()), c.box(), legs, c.earlier() == c.later()) != leg) continue;
            over |= legAt(path, pieces.get(c.earlier()), c.box(), legs, false) < leg;
            crossed.add(new Bar(leg, c.box()));
        }
        boolean avoided = on && leg >= from;   // (searched with the legs before it in its way already)
        on = true;
        if (over && !avoided) {
            from = leg;
            return again();
        }
        if (leg > 0 && starts[leg].air > 0 && wasGrounded != leg - 1) {
            from = grounded = wasGrounded = leg - 1;
            return again();
        }
        return bar();
    }

    /** What to do when the search found no route (error): if the leg before was to end on a support, let it be and bar the
     *  places; else give up. */
    @Override
    public JoinLoop.Next none(String error) {
        if (grounded < 0 || error.startsWith(Router.GAVE_UP)) return JoinLoop.Next.NONE;
        grounded = -1;
        return bar();
    }

    /** Bars the places the route crossed itself to the leg. The next time also what lies beyond them, the way the crossing
     *  moved: in a long narrow gap it would only move a little further along each time. */
    private JoinLoop.Next bar() {
        if (crossed.isEmpty() || barred++ >= BARS) return JoinLoop.Next.NONE;
        from = crossed.get(0).leg;
        List<Bar> before = List.copyOf(bars);
        for (Bar c : crossed) {
            long[] x = c.box.clone();
            for (Bar b : before)
                for (int a = 0; a < 3; a++)
                    if (b.leg == c.leg && b.box[a] != c.box[a]) {
                        x[a] = Math.min(x[a], c.box[a] - 2 * reach);
                        x[a + 3] = Math.max(x[a + 3], c.box[a + 3] + 2 * reach);
                    }
            bars.add(new Bar(c.leg, x));
        }
        return again();
    }

    private JoinLoop.Next again() {
        return searches++ < SEARCHES ? JoinLoop.Next.AGAIN : JoinLoop.Next.NONE;
    }
}
