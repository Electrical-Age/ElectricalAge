package mods.eln.node.voxel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cable routing's entry point and output stage (notes/cables/PLAN.md step 3; Baughn: cables share the pipes'
 * pathfinder, but run against a face, never in mid-air). The search is Router's, for a SURFACE kind: states are a world
 * voxel point on a block face plane, the face it lies against and the last move; moves go along the face (on solid
 * support), round inner corners (up a wall) and outer corners (over the support's edge, a knuckle in the block round the
 * corner). Cost = length + a penalty per bend + a little per block entered. Directions are
 * net.minecraft.core.Direction 3D values (0 down, 1 up, 2 north, 3 south, 4 west, 5 east). pieces() cuts a route into
 * per-block cable parts. Pure Java: the world is behind Space.
 */
public final class CableRouter {
    public static final int LATTICE = 2;
    static final int BEND = 4, BLOCK_ENTERED = 1;
    static final int MAX_EXPANSIONS = 400_000, MARGIN = 16 * 6;
    /** Air kept round a cable (voxels, across and above it): two cables never look touching unless joined (Baughn). */
    public static final int CLEARANCE = 1;

    /** The world: what's in the way (a box in world voxels), and whether every voxel of a box is solid enough to lay a
     *  cable on (full blocks, and the shapes of imitated decorative blocks: a stair's step). */
    public interface Space extends PipeRouter.Space {
        boolean solid(long x0, long y0, long z0, long x1, long y1, long z1);

        /** In the way and not a voxel block's part: a block, a machine, a decorative shape. An air run keeps its clearance
         *  from these and from wires, not from pipes and other parts (Baughn 2026-11-30, D3). Default: blocked. */
        default boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
            return blocked(x0, y0, z0, x1, y1, z1);
        }

        /** In the way, and not a cable piece: what a cable keeps its clearance from on a support (Router.surfaceStepBlocked;
         *  cables lie directly beside each other, Baughn 2026-12-02). Default: blocked. */
        default boolean bare(long x0, long y0, long z0, long x1, long y1, long z1) {
            return blocked(x0, y0, z0, x1, y1, z1);
        }

        /** May a cable lie on every voxel of the box: solid (CablePlacer.solid), or ground of a support it may rest on
         *  (Rests: a pipe, a held cable, their grown boxes; [cables] cableRests). Default: solid. */
        default boolean ground(long x0, long y0, long z0, long x1, long y1, long z1) {
            return solid(x0, y0, z0, x1, y1, z1);
        }

        /** Is a voxel of the box a support's own (Rests.support: a pipe's, a junction's, a held cable's)? Default: none. */
        default boolean support(long x0, long y0, long z0, long x1, long y1, long z1) {
            return false;
        }

        /** Voxels a cable touching them would be wired to (VoxelNode.wireBoxes: cables, device and fitting pin contacts;
         *  until joints alone decide links, #409). Default: blocked. */
        default boolean wires(long x0, long y0, long z0, long x1, long y1, long z1) {
            return blocked(x0, y0, z0, x1, y1, z1);
        }

        /** This world for a run lying on face (3D value; -1: a corner's knuckle). Only near a join may it differ: a run on
         *  another face than the cable joined may not run inside that one (CablePlacer.onItsFace). */
        default Space on(int face) {
            return this;
        }

        /** Is every voxel of the box in the way (no cable lies anywhere in it: SurfaceRouter's block distances)? Default:
         *  asked voxel by voxel. */
        default boolean filled(long x0, long y0, long z0, long x1, long y1, long z1) {
            for (long x = x0; x < x1; x++)
                for (long y = y0; y < y1; y++)
                    for (long z = z0; z < z1; z++) if (!blocked(x, y, z, x + 1, y + 1, z + 1)) return false;
            return true;
        }
    }

    /** World s, asked for everything: what differs is overridden. */
    abstract static class Over implements Space {
        final Space s;

        Over(Space s) {
            this.s = s;
        }

        @Override
        public Space on(int face) {
            return s.on(face);
        }

        @Override
        public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
            return s.blocked(x0, y0, z0, x1, y1, z1);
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

    /** A routing end: a point on a face plane, the face its cable lies against (3D value), and, for a device or cable
     *  end, the direction the cable must arrive along (or leave along, for a start); -1 for a free point. RoutePlacer's
     *  end for both kinds: a pipe's has attach -1 and its dir as a face too (PipePlacer.end adapts it). pin: a pin's tip
     *  (a fitting's or an off-centre device's), which counts as a support for a cable's air limit (Router.toPin; Baughn
     *  2026-11-29, plan #653 Q3 (c)); a device's or machine's face connector is no pin. fit: an old pinless fitting
     *  this end is its would-be pin of (it gets the pin when the route lays: CablePlacer.lay), else null. */
    public record End(long x, long y, long z, int attach, int dir, boolean pin, Fit fit) {
        public End(long x, long y, long z, int attach, int dir) {
            this(x, y, z, attach, dir, false, null);
        }

        public End(long x, long y, long z, int attach, int dir, boolean pin) {
            this(x, y, z, attach, dir, pin, null);
        }

        /** This end on another face. */
        public End withAttach(int a) {
            return new End(x, y, z, a, dir, pin, fit);
        }
    }

    /** An old pinless fitting a route end was aimed at: its block (BlockPos.asLong), its part id, and the way its head
     *  will point when it gets its pin (SignalFitting). */
    public record Fit(long block, int part, int way) {
    }

    /** One step of a route: the point, the face the cable lies against there, and whether it came round an outer
     *  corner (then the previous step's face was another). */
    public record Step(long x, long y, long z, int attach, boolean outer) {
    }

    public static final class Result {
        public final List<Step> steps;
        public final String error;

        Result(List<Step> steps, String error) {
            this.steps = steps;
            this.error = error;
        }

        /** Length in voxels (corners add nothing). */
        /** Its length in voxels, summed as a long (a route from a client may be anything: CablePlacer.validated). */
        public long lengthLong() {
            long n = 0;
            for (int i = 1; i < steps.size(); i++) {
                Step a = steps.get(i - 1), b = steps.get(i);
                n += Math.abs(a.x - b.x) + Math.abs(a.y - b.y) + Math.abs(a.z - b.z);
            }
            return n;
        }

        public int length() {
            int n = 0;
            for (int i = 1; i < steps.size(); i++) {
                Step a = steps.get(i - 1), b = steps.get(i);
                n += (int) (Math.abs(a.x - b.x) + Math.abs(a.y - b.y) + Math.abs(a.z - b.z));
            }
            return n;
        }
    }

    /** Unit steps by face (0..5 = -y +y -z +z -x +x, the Direction 3D values): the one direction table, cables' and
     *  pipes' (Router's FREE kinds, PipeRouter.End.dir). axis: its coordinate index (0 x, 1 y, 2 z). */
    static final int[][] DV = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    static int axis(int dir) {
        return dir < 2 ? 1 : dir < 4 ? 2 : 0;
    }

    static int reverse(int dir) {
        return dir ^ 1;
    }

    public static Result route(Space space, int width, int height, End start, List<End> waypoints, End end) {
        return route(space, width, height, start, waypoints, end, PipeRouter.TIME_BUDGET_MS);
    }

    public static Result route(Space space, int width, int height, End start, List<End> waypoints, End end, long budgetMs) {
        return route(space, RouteKind.cable("cable", width, height), start, waypoints, end, budgetMs);
    }

    public static Result route(Space space, RouteKind kind, End start, List<End> waypoints, End end, long budgetMs) {
        return Router.surface(space, kind, start, waypoints, end, budgetMs);
    }

    static int dirOf(Step a, Step b) {
        long[] d = {b.x - a.x, b.y - a.y, b.z - a.z};
        for (int v = 0; v < 6; v++) {
            int ax = axis(v);
            if (d[ax] != 0 && Long.signum(d[ax]) == (v % 2 == 0 ? -1 : 1)) return v;
        }
        return -1;
    }

    /** Keep corners, face changes and ends. */
    static List<Step> simplify(List<Step> s) {
        List<Step> out = new ArrayList<>();
        for (int i = 0; i < s.size(); i++) {
            if (i > 0 && i + 1 < s.size()) {
                Step a = s.get(i - 1), b = s.get(i), c = s.get(i + 1);
                if (a.attach == b.attach && b.attach == c.attach && !b.outer && !c.outer && dirOf(a, b) == dirOf(b, c) && dirOf(a, b) >= 0) continue;
            }
            out.add(s.get(i));
        }
        return out;
    }

    /** The block a cable at p on attach's plane lies in, on its in-plane axes using `toward` to pick the side of a
     *  boundary the point sits on (-1: floor). */
    static long[] cell(long[] p, int attach, int toward) {
        long[] c = new long[3];
        int n = axis(attach);
        for (int a = 0; a < 3; a++) {
            // (on a block's face plane: the block on the cable's side; on a plane inside a block, a step's top: that block)
            if (a == n) c[a] = Math.floorDiv(p[a], 16) - (attach % 2 == 1 && Math.floorMod(p[a], 16) == 0 ? 1 : 0);
            else if (toward >= 0 && axis(toward) == a && Math.floorMod(p[a], 16) == 0 && toward % 2 == 0) c[a] = Math.floorDiv(p[a], 16) - 1;
            else c[a] = Math.floorDiv(p[a], 16);
        }
        return c;
    }

    /** A cable piece to lay: block, face (attach), local polyline; or a knuckle (face -1, one point). lo..hi: the route
     *  arc (along the steps' line) it was cut from; a knuckle or a corner's stub has lo == hi, the corner's. NaN when
     *  not cut from a route. */
    public record Piece(long bx, long by, long bz, int face, int[] points, double lo, double hi) {
        public Piece(long bx, long by, long bz, int face, int[] points) {
            this(bx, by, bz, face, points, Double.NaN, Double.NaN);
        }
    }

    /**
     * The route as pieces per block: each run on one face cut at block boundaries, local voxels (0..16), and a knuckle
     * in the block round each outer corner on a block edge. Round an outer corner inside a block (onto a top slab's
     * underside, over a bottom slab's edge) one of the two runs reaches {@code height} past the corner, so the cable
     * fills the corner (Baughn: a voxel was missing there; it only touched along an edge).
     */
    public static List<Piece> pieces(List<Step> steps, int width, int height) {
        List<Piece> out = new ArrayList<>();
        Gap gap = null;   // (an outer corner inside a block still to fill)
        List<Piece> afterGap = new ArrayList<>();   // (pieces laid right after the corner's own piece)
        int[] inner = null;   // (the faces of an inner corner the next run leaves from)
        // densify: a point at every block boundary crossed along a run
        List<Step> dense = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            Step b = steps.get(i);
            if (i > 0) {
                Step a = steps.get(i - 1);
                if (a.attach == b.attach && !b.outer) {
                    int d = dirOf(a, b);
                    if (d >= 0) {
                        int ax = axis(d);
                        long[] pa = {a.x, a.y, a.z}, pb = {b.x, b.y, b.z};
                        long step = pb[ax] > pa[ax] ? 1 : -1;
                        long next = step > 0 ? Math.floorDiv(pa[ax], 16) * 16 + 16 : Math.floorDiv(pa[ax] - 1, 16) * 16;
                        while (step > 0 ? next < pb[ax] : next > pb[ax]) {
                            long[] c = pa.clone();
                            c[ax] = next;
                            dense.add(new Step(c[0], c[1], c[2], a.attach, false));
                            next += 16 * step;
                        }
                    }
                }
            }
            dense.add(b);
        }
        // (the route arc at each dense step: the pieces' ranges, which CableShape slices by)
        double[] arc = new double[dense.size()];
        for (int i = 1; i < dense.size(); i++) {
            Step a = dense.get(i - 1), b = dense.get(i);
            arc[i] = arc[i - 1] + Math.abs(b.x - a.x) + Math.abs(b.y - a.y) + Math.abs(b.z - a.z);
        }
        double polyLo = 0;
        // group segments by (block, face)
        Map<List<Long>, List<long[]>> cur = new LinkedHashMap<>();
        List<Long> curKey = null;
        List<long[]> poly = null;
        for (int i = 1; i < dense.size(); i++) {
            Step a = dense.get(i - 1), b = dense.get(i);
            if (b.outer && !(Math.floorMod(new long[]{b.x, b.y, b.z}[axis(reverse(b.attach))], 16) == 0
                && Math.floorMod(new long[]{b.x, b.y, b.z}[axis(a.attach)], 16) == 0)) {
                // round a step inside a block (or across one block face): no knuckle, the faces just change, and the run
                // that stays in its block past the corner reaches over it
                gap = new Gap(new long[]{b.x, b.y, b.z}, a.attach, b.attach, height, arc[i]);
                boolean filled = gap.fillBefore(poly, curKey), nextFills = !filled && nextFills(dense, i, curKey, height);
                // (a next run reaching back over the corner covers this one's end there: with both reaching past the
                // corner point neither end lay on the other's line, so the lay saw the route cross itself, or the two
                // weren't joined; a one-voxel run toward + beside a next face on its near side needs the voxel, as a
                // piece from the corner point)
                long[] on = nextFills && width / 2 == 0 && b.attach % 2 == 1 ? pastEdge(poly, a.attach, b.attach, width) : null;
                if (filled) gap = null;
                else if (!nextFills) alongEdge(poly, curKey, a.attach, b.attach, width);
                flush(out, curKey, poly, polyLo, arc[i]);
                if (on != null) stub(out, poly.get(poly.size() - 1), on, a.attach, arc[i]);
                if (!filled && boundaryCorner(out, afterGap, poly, a.attach, b.attach, width, arc[i])) gap = null;
                curKey = null;
                poly = null;
                continue;
            }
            if (b.outer) {
                // knuckle in the block round the corner: the cable's block before the corner, beyond the edge
                int e = reverse(b.attach);
                long[] c = cell(new long[]{a.x, a.y, a.z}, a.attach, reverse(e));
                long[] w = {c[0] + DV[e][0], c[1] + DV[e][1], c[2] + DV[e][2]};
                flush(out, curKey, poly, polyLo, arc[i]);
                curKey = null;
                poly = null;
                out.add(new Piece(w[0], w[1], w[2], -1, new int[]{(int) (b.x - w[0] * 16), (int) (b.y - w[1] * 16), (int) (b.z - w[2] * 16)}, arc[i], arc[i]));
                continue;
            }
            if (a.attach != b.attach) {   // inner corner: same point, new face
                // (a run along the corner's edge, which only a stretch through the air allows, reaches on as round an
                // outer corner: a one-voxel cable dropping off a ceiling met its run along the floor at an edge only)
                long[] on = alongEdge(poly, curKey, a.attach, b.attach, width);
                flush(out, curKey, poly, polyLo, arc[i]);
                // (at a block boundary the run can't reach on: a short piece on its face in the next block does)
                if (on != null) stub(out, poly.get(poly.size() - 1), on, a.attach, arc[i]);
                curKey = null;
                poly = null;
                inner = new int[]{a.attach, b.attach};
                continue;
            }
            if (a.x == b.x && a.y == b.y && a.z == b.z) continue;
            long[] mid = {a.x + b.x, a.y + b.y, a.z + b.z};
            for (int k = 0; k < 3; k++) mid[k] = Math.floorDiv(mid[k], 2);
            long[] c = cell(mid, a.attach, -1);
            List<Long> key = List.of(c[0], c[1], c[2], (long) a.attach);
            if (!key.equals(curKey)) {
                flush(out, curKey, poly, polyLo, arc[i - 1]);
                curKey = key;
                polyLo = arc[i - 1];
                poly = new ArrayList<>();
                poly.add(new long[]{a.x, a.y, a.z});
            }
            poly.add(new long[]{b.x, b.y, b.z});
            if (inner != null && poly.size() == 2) alongEdgeStart(poly, curKey, inner[0], inner[1], width);
            inner = null;
            if (gap != null && poly.size() == 2) {
                if (!gap.fillAfter(poly, curKey)) {
                    gap.stub(out);
                    out.addAll(afterGap);
                    alongEdgeStart(poly, curKey, gap.from(), gap.to(), width);
                }
                afterGap.clear();
                gap = null;
            }
        }
        if (gap != null) gap.stub(out);
        out.addAll(afterGap);
        flush(out, curKey, poly, polyLo, arc[arc.length - 1]);
        return out;
    }

    /**
     * The corner of an outer turn inside a block, from face {@code from} to face {@code to} at c: the two runs only meet
     * along the edge, and the square beyond both (height x height, the cable's width along the edge) must be cable too.
     * The run before reaches into it if it comes at the corner across the edge, the run after if it leaves across it,
     * within their blocks; else a short piece on the new face fills it.
     */
    private record Gap(long[] c, int from, int to, int h, double s) {
        boolean fillBefore(List<long[]> poly, List<Long> key) {
            return poly != null && poly.size() >= 2 && dirOf(poly.get(poly.size() - 2), poly.get(poly.size() - 1)) == reverse(to)
                && reach(poly, key, h, true);
        }

        boolean fillAfter(List<long[]> poly, List<Long> key) {
            return dirOf(poly.get(0), poly.get(1)) == from && reach(poly, key, h, false);
        }

        void stub(List<Piece> out) {
            int e = reverse(from);
            long[] q = {c[0] + DV[e][0] * h, c[1] + DV[e][1] * h, c[2] + DV[e][2] * h};
            long[] mid = {Math.floorDiv(c[0] + q[0], 2), Math.floorDiv(c[1] + q[1], 2), Math.floorDiv(c[2] + q[2], 2)};
            long[] cell = cell(mid, to, -1);
            int[] local = new int[6];
            for (int a = 0; a < 3; a++) {
                local[a] = (int) (q[a] - cell[a] * 16);
                local[3 + a] = (int) (c[a] - cell[a] * 16);
            }
            out.add(new Piece(cell[0], cell[1], cell[2], to, local, s, s));
        }
    }

    /**
     * A run that comes along the edge to an outer corner ends at the corner point, but the next run's cross-section there
     * is the cable's width round it: reach on by that half of the width (as a bend inside a piece does), within the block.
     * Returns where it should have reached if the block ends first, else null.
     */
    private static long[] alongEdge(List<long[]> poly, List<Long> key, int from, int to, int width) {
        long[] on = key == null ? null : pastEdge(poly, from, to, width);
        if (on == null) return null;
        long[] end = poly.get(poly.size() - 1);
        int h = (int) (Math.abs(on[0] - end[0]) + Math.abs(on[1] - end[1]) + Math.abs(on[2] - end[2]));
        return reach(poly, key, h, true) ? null : on;
    }

    /** Where alongEdge's reach would end; null if the run doesn't come along the edge, or needs none (a one-voxel
     *  cable toward -). */
    private static long[] pastEdge(List<long[]> poly, int from, int to, int width) {
        if (poly == null || poly.size() < 2) return null;
        long[] end = poly.get(poly.size() - 1);
        int d = dirOf(poly.get(poly.size() - 2), end);
        if (d < 0 || axis(d) == axis(from) || axis(d) == axis(to)) return null;
        int h = d % 2 == 1 ? width - width / 2 : width / 2;
        return h == 0 ? null : new long[]{end[0] + DV[d][0] * h, end[1] + DV[d][1] * h, end[2] + DV[d][2] * h};
    }

    /** Does the run after the outer corner at dense step i leave it across the edge, and reach back over it (Gap.fillAfter)
     *  in the block of the run before it (key)? */
    private static boolean nextFills(List<Step> dense, int i, List<Long> key, int height) {
        Step b = dense.get(i);
        int from = dense.get(i - 1).attach;
        for (int j = i + 1; j < dense.size(); j++) {
            Step n = dense.get(j);
            if (n.attach != b.attach || n.outer) return false;
            if (n.x == b.x && n.y == b.y && n.z == b.z) continue;
            if (key == null || dirOf(b, n) != from) return false;
            long[] c = cell(new long[]{Math.floorDiv(b.x + n.x, 2), Math.floorDiv(b.y + n.y, 2), Math.floorDiv(b.z + n.z, 2)}, b.attach, -1);
            if (c[0] != key.get(0) || c[1] != key.get(1) || c[2] != key.get(2)) return false;
            List<long[]> next = new ArrayList<>(List.of(new long[]{b.x, b.y, b.z}, new long[]{n.x, n.y, n.z}));
            return reach(next, List.of(c[0], c[1], c[2], (long) b.attach), height, false);
        }
        return false;
    }

    /**
     * A one-voxel cable along the edge of an outer corner inside a block, whose corner point lies on a block boundary
     * along the run (#730): the run (on face from) ends at the boundary and the next (on face to) starts there, so they
     * met at an edge only (wider cables overlap there already). One voxel more joins them, clear of both supports:
     * <ul>
     * <li>off a face on the far side (odd), toward +: the run reaches on over the boundary (as at an inner corner);</li>
     * <li>from a near face onto a far one, toward +: the new face's cable reaches back into the run's block;</li>
     * <li>toward -, off a far face onto a near one: the run reaches on, which is the whole corner (its own piece goes);</li>
     * <li>toward -, between far faces: after the corner's own piece (when it is laid: not when the next run already
     *     reaches back over the corner), the new face's cable reaches back into the run's block.</li>
     * </ul>
     * Returns true when the corner's own piece is not wanted. Checked for every case by OuterCornerBoundaryTest.
     */
    private static boolean boundaryCorner(List<Piece> out, List<Piece> after, List<long[]> poly, int from, int to, int width, double s) {
        if (width / 2 != 0 || poly == null || poly.size() < 2) return false;
        long[] end = poly.get(poly.size() - 1);
        int d = dirOf(poly.get(poly.size() - 2), end);
        if (d < 0 || axis(d) == axis(from) || axis(d) == axis(to) || Math.floorMod(end[axis(d)], 16) != 0) return false;
        long[] on = {end[0] + DV[d][0], end[1] + DV[d][1], end[2] + DV[d][2]};
        long[] back = {end[0] - DV[d][0], end[1] - DV[d][1], end[2] - DV[d][2]};
        boolean plus = d % 2 == 1, farFrom = from % 2 == 1, farTo = to % 2 == 1;
        if (plus && farFrom) stub(out, end, on, from, s);
        else if (plus && farTo) stub(out, back, end, to, s);
        else if (!plus && farFrom && !farTo) {
            stub(out, end, on, from, s);
            return true;
        } else if (!plus && farFrom) stub(after, back, end, to, s);
        return false;
    }

    /** A straight piece from p to q on a face, in the block it lies in (at a corner: route arc s). */
    private static void stub(List<Piece> out, long[] p, long[] q, int face, double s) {
        long[] mid = {Math.floorDiv(p[0] + q[0], 2), Math.floorDiv(p[1] + q[1], 2), Math.floorDiv(p[2] + q[2], 2)};
        long[] cell = cell(mid, face, -1);
        int[] local = new int[6];
        for (int a = 0; a < 3; a++) {
            local[a] = (int) (p[a] - cell[a] * 16);
            local[3 + a] = (int) (q[a] - cell[a] * 16);
        }
        out.add(new Piece(cell[0], cell[1], cell[2], face, local, s, s));
    }

    /** ... and a run that leaves an outer corner along the edge reaches back by the other half. */
    private static void alongEdgeStart(List<long[]> poly, List<Long> key, int from, int to, int width) {
        int d = dirOf(poly.get(0), poly.get(1));
        if (d < 0 || axis(d) == axis(from) || axis(d) == axis(to)) return;
        int back = reverse(d);
        reach(poly, key, back % 2 == 1 ? width - width / 2 : width / 2, false);
    }

    /** The axis direction from a to b (a straight step), or -1. */
    private static int dirOf(long[] a, long[] b) {
        int d = -1;
        for (int k = 0; k < 3; k++) {
            if (a[k] == b[k]) continue;
            if (d >= 0) return -1;
            d = k == 1 ? (b[k] > a[k] ? 1 : 0) : k == 2 ? (b[k] > a[k] ? 3 : 2) : (b[k] > a[k] ? 5 : 4);
        }
        return d;
    }

    /**
     * Stretch a run by {@code h} past its end (or before its start), along its own direction, if that stays inside its
     * block (key). False if it can't.
     */
    private static boolean reach(List<long[]> poly, List<Long> key, int h, boolean atEnd) {
        if (poly == null || key == null || poly.size() < 2) return false;
        long[] p = atEnd ? poly.get(poly.size() - 1) : poly.get(0), q = atEnd ? poly.get(poly.size() - 2) : poly.get(1);
        long[] n = p.clone();
        int axes = 0;
        for (int k = 0; k < 3; k++) {
            long d = Long.signum(p[k] - q[k]);
            if (d == 0) continue;
            axes++;
            n[k] = p[k] + d * h;
            long local = n[k] - key.get(k) * 16;
            if (local < 0 || local > 16) return false;
        }
        if (axes != 1) return false;
        if (atEnd) poly.set(poly.size() - 1, n);
        else poly.set(0, n);
        return true;
    }

    private static void flush(List<Piece> out, List<Long> key, List<long[]> poly, double lo, double hi) {
        if (key == null || poly == null || poly.size() < 2) return;
        List<long[]> simple = new ArrayList<>();
        for (int i = 0; i < poly.size(); i++) {
            if (i > 0 && i + 1 < poly.size()) {
                long[] a = poly.get(i - 1), b = poly.get(i), c = poly.get(i + 1);
                boolean straight = true;
                for (int k = 0; k < 3; k++) if (Long.signum(b[k] - a[k]) != Long.signum(c[k] - b[k])) straight = false;
                if (straight) continue;
            }
            simple.add(poly.get(i));
        }
        int[] local = new int[simple.size() * 3];
        for (int i = 0; i < simple.size(); i++)
            for (int a = 0; a < 3; a++) local[3 * i + a] = (int) (simple.get(i)[a] - key.get(a) * 16);
        out.add(new Piece(key.get(0), key.get(1), key.get(2), key.get(3).intValue(), local, lo, hi));
    }
}
