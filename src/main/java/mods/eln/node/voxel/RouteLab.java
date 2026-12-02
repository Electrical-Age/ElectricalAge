package mods.eln.node.voxel;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * The route lab: measures the cable router (Router.surface through CableRouter.route) on a world, a dumped one
 * (DumpSpace) in unit tests or the live one (`/elnlab routebench`). Random route ends on attachable faces, timed runs
 * with the expansions of each pass (Router.Trace), counted Space queries, and full traces of the nodes a search expands.
 * Measurement only: the router is run as the kit runs it.
 */
public final class RouteLab {
    private RouteLab() {
    }

    /** The LV cable as the tests route it (CableAirTest). */
    public static final RouteKind LV = RouteKind.cable("cable", 2, 1);

    /** Two route ends. */
    public record Pair(String id, CableRouter.End a, CableRouter.End b) {
        public double blocks() {
            double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
            return Math.sqrt(dx * dx + dy * dy + dz * dz) / 16;
        }

        static final String HEADER = "id,ax,ay,az,a_attach,a_dir,bx,by,bz,b_attach,b_dir";

        String csv() {
            return id + "," + a.x() + "," + a.y() + "," + a.z() + "," + a.attach() + "," + a.dir() + "," + b.x() + "," + b.y() + "," + b.z() + ","
                + b.attach() + "," + b.dir();
        }
    }

    public static void writePairs(Path p, List<Pair> pairs) throws IOException {
        try (Writer w = Files.newBufferedWriter(p)) {
            w.write(Pair.HEADER + "\n");
            for (Pair q : pairs) w.write(q.csv() + "\n");
        }
    }

    public static List<Pair> readPairs(Path p) throws IOException {
        List<Pair> out = new ArrayList<>();
        for (String line : Files.readAllLines(p)) {
            if (line.isBlank() || line.startsWith("id,")) continue;
            String[] f = line.split(",");
            out.add(new Pair(f[0], new CableRouter.End(Long.parseLong(f[1]), Long.parseLong(f[2]), Long.parseLong(f[3]), Integer.parseInt(f[4]), Integer.parseInt(f[5])),
                new CableRouter.End(Long.parseLong(f[6]), Long.parseLong(f[7]), Long.parseLong(f[8]), Integer.parseInt(f[9]), Integer.parseInt(f[10]))));
        }
        return out;
    }

    // --- timed runs ---

    /** One timed route and what its passes did. */
    public static final class Run {
        public String id;
        public double blocks;
        public long budgetMs;
        public double ms, supMs, airMs;
        /** Per pass (0 supports-only, 1 with air): nodes popped, stale pops, states pushed, searches (legs), legs that gave up. */
        public final long[] exp = new long[2], stale = new long[2], pushes = new long[2], searches = new long[2], gaveUp = new long[2];
        public boolean supFound, supRan;
        public String error;
        public int length, steps;
        /** From the counted run: Space queries, ns inside them (timed per call), its own wall time, queries outside the world. */
        public long calls = -1, outside = -1;
        public double spaceMs = -1, countedMs = -1;

        public static final String HEADER = "id,blocks,budget_ms,ms,sup_ms,air_ms,sup_ran,sup_found,sup_exp,air_exp,sup_stale,air_stale,"
            + "sup_pushes,air_pushes,sup_gave_up,air_gave_up,length_vox,steps,error,space_calls,space_ms,counted_ms,outside";

        public String csv() {
            return String.format(Locale.ROOT, "%s,%.2f,%d,%.3f,%.3f,%.3f,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%s,%d,%.3f,%.3f,%d", id, blocks, budgetMs, ms,
                supMs, airMs, supRan ? 1 : 0, supFound ? 1 : 0, exp[0], exp[1], stale[0], stale[1], pushes[0], pushes[1], gaveUp[0], gaveUp[1], length,
                steps, error == null ? "" : "\"" + error.replace("\"", "'") + "\"", calls, spaceMs, countedMs, outside);
        }
    }

    /** Totals of a route's passes (Router.Trace; nothing per node). */
    static final class Totals implements Router.Trace {
        final Run run;
        int pass = 1;
        long t0 = System.nanoTime(), tPass = t0;
        boolean supFound = true;

        Totals(Run run) {
            this.run = run;
        }

        @Override
        public void pass(boolean air) {
            long now = System.nanoTime();
            if (air && pass == 0) run.supMs = (now - tPass) / 1e6;
            tPass = now;
            pass = air ? 1 : 0;
            if (!air) run.supRan = true;
        }

        @Override
        public void searched(int expansions, int stale, int pushes, boolean found, boolean gaveUp) {
            run.exp[pass] += expansions;
            run.stale[pass] += stale;
            run.pushes[pass] += pushes;
            run.searches[pass]++;
            if (gaveUp) run.gaveUp[pass]++;
            if (pass == 0 && !found) supFound = false;
        }

        void end() {
            long now = System.nanoTime();
            if (pass == 1) run.airMs = (now - tPass) / 1e6;
            else run.supMs = (now - tPass) / 1e6;
            run.supFound = run.supRan && supFound;
        }
    }

    /** A Space that counts its queries and the time spent in them. */
    static final class Counted implements CableRouter.Space {
        final CableRouter.Space s;
        final boolean timed;
        long calls, ns;

        Counted(CableRouter.Space s, boolean timed) {
            this.s = s;
            this.timed = timed;
        }

        @Override
        public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
            calls++;
            if (!timed) return s.blocked(x0, y0, z0, x1, y1, z1);
            long t = System.nanoTime();
            boolean r = s.blocked(x0, y0, z0, x1, y1, z1);
            ns += System.nanoTime() - t;
            return r;
        }

        @Override
        public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
            calls++;
            if (!timed) return s.solid(x0, y0, z0, x1, y1, z1);
            long t = System.nanoTime();
            boolean r = s.solid(x0, y0, z0, x1, y1, z1);
            ns += System.nanoTime() - t;
            return r;
        }

        // (the other predicates as the space has them, counted)
        @Override
        public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
            calls++;
            return s.hard(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean bare(long x0, long y0, long z0, long x1, long y1, long z1) {
            calls++;
            return s.bare(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean wires(long x0, long y0, long z0, long x1, long y1, long z1) {
            calls++;
            return s.wires(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean filled(long x0, long y0, long z0, long x1, long y1, long z1) {
            return s.filled(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean ground(long x0, long y0, long z0, long x1, long y1, long z1) {
            calls++;
            return s.ground(x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean support(long x0, long y0, long z0, long x1, long y1, long z1) {
            calls++;
            return s.support(x0, y0, z0, x1, y1, z1);
        }
    }

    /** Route a pair as the kit does (CableRouter.route, LV) under budgetMs: timed, then again with the Space counted if count. */
    public static Run run(CableRouter.Space space, Pair p, long budgetMs, boolean count) {
        Run r = new Run();
        r.id = p.id();
        r.blocks = p.blocks();
        r.budgetMs = budgetMs;
        Totals t = new Totals(r);
        Router.TRACE.set(t);
        CableRouter.Result res;
        long t0 = System.nanoTime();
        try {
            res = CableRouter.route(space, LV, p.a(), List.of(), p.b(), budgetMs);
        } finally {
            Router.TRACE.remove();
        }
        r.ms = (System.nanoTime() - t0) / 1e6;
        t.end();
        r.error = res.error;
        if (res.steps != null) {
            r.length = res.length();
            r.steps = res.steps.size();
        }
        if (count) {
            long out0 = space instanceof DumpSpace d ? d.outside : 0;
            Counted c = new Counted(space, true);
            long t1 = System.nanoTime();
            CableRouter.route(c, LV, p.a(), List.of(), p.b(), budgetMs);
            r.countedMs = (System.nanoTime() - t1) / 1e6;
            r.calls = c.calls;
            r.spaceMs = c.ns / 1e6;
            r.outside = space instanceof DumpSpace d ? d.outside - out0 : -1;
        }
        return r;
    }

    // --- traces ---

    /** Every node the search expands, in order: pass (0 supports-only, 1 air), search (leg) index, then the node. */
    private static final class Nodes implements Router.Trace {
        final Writer w;
        int pass = 1, search, order;
        IOException failed;

        Nodes(Writer w) {
            this.w = w;
        }

        @Override
        public boolean nodes() {
            return true;
        }

        @Override
        public void pass(boolean air) {
            pass = air ? 1 : 0;
            order = 0;
        }

        @Override
        public void node(Object k, long g, long f) {
            Router.SKey s = (Router.SKey) k;
            try {
                w.write(pass + "," + search + "," + order++ + "," + s.x() + "," + s.y() + "," + s.z() + "," + s.attach() + "," + s.dir() + "," + s.air()
                    + "," + g + "," + (f - g) + "," + f + "\n");
            } catch (IOException e) {
                failed = e;
            }
        }

        @Override
        public void searched(int expansions, int stale, int pushes, boolean found, boolean gaveUp) {
            try {
                w.write("# search " + search + " pass " + pass + ": expansions " + expansions + ", stale " + stale + ", pushes " + pushes + ", found " + found
                    + ", gave up " + gaveUp + "\n");
            } catch (IOException e) {
                failed = e;
            }
            search++;
        }
    }

    /**
     * Route a pair with every expanded node written to nodesCsv (pass, search, order, x, y, z, attach, dir, air, g, h, f;
     * world voxels, directions as Direction 3D values) and the route's steps to routeCsv. Slower than a timed run (it
     * writes as it goes), so give it a budget that lets it finish.
     */
    public static CableRouter.Result trace(CableRouter.Space space, Pair p, long budgetMs, Path nodesCsv, Path routeCsv) throws IOException {
        CableRouter.Result res;
        try (Writer w = Files.newBufferedWriter(nodesCsv)) {
            w.write("pass,search,order,x,y,z,attach,dir,air,g,h,f\n");
            Nodes n = new Nodes(w);
            Router.TRACE.set(n);
            try {
                res = CableRouter.route(space, LV, p.a(), List.of(), p.b(), budgetMs);
            } finally {
                Router.TRACE.remove();
            }
            if (n.failed != null) throw n.failed;
        }
        try (Writer w = Files.newBufferedWriter(routeCsv)) {
            w.write("# " + p.csv() + "; " + (res.error == null ? "length " + res.length() + " voxels" : "error: " + res.error) + "\n");
            w.write("i,x,y,z,attach,outer\n");
            if (res.steps != null)
                for (int i = 0; i < res.steps.size(); i++) {
                    CableRouter.Step s = res.steps.get(i);
                    w.write(i + "," + s.x() + "," + s.y() + "," + s.z() + "," + s.attach() + "," + (s.outer() ? 1 : 0) + "\n");
                }
        }
        return res;
    }

    // --- route ends ---

    /**
     * Can a free route end lie at p against face attach (as a click on a surface makes one): p on the lattice, its two
     * in-plane coordinates off block boundaries (a cable crosses a block's edge, never runs along it), and a supported,
     * unblocked step from it along some direction in the plane?
     */
    public static boolean attachable(CableRouter.Space s, RouteKind kind, long[] p, int attach) {
        int n = CableRouter.axis(attach);
        for (int a = 0; a < 3; a++) {
            if (Math.floorMod(p[a], kind.lattice()) != 0) return false;
            if (a != n && Math.floorMod(p[a], 16) == 0) return false;
        }
        for (int d = 0; d < 6; d++) {
            if (CableRouter.axis(d) == n) continue;
            if (Router.surfaceSupported(s, kind, p, attach, d) && !Router.surfaceStepBlocked(s, kind, p, attach, d, false)) return true;
        }
        return false;
    }

    /**
     * The blocks of the room reachable from seed (block coordinates) through blocks not wholly in the way, inside room
     * {x0, y0, z0, x1, y1, z1} (inclusive): where route ends are drawn from, so sealed pockets in the walls round it
     * aren't.
     */
    public static List<long[]> room(CableRouter.Space s, long[] room, long[] seed) {
        Set<List<Long>> seen = new HashSet<>();
        List<long[]> out = new ArrayList<>();
        ArrayDeque<long[]> todo = new ArrayDeque<>();
        todo.add(seed);
        seen.add(List.of(seed[0], seed[1], seed[2]));
        while (!todo.isEmpty()) {
            long[] b = todo.poll();
            if (!open(s, b)) continue;
            out.add(b);
            for (int[] d : CableRouter.DV) {
                long[] q = {b[0] + d[0], b[1] + d[1], b[2] + d[2]};
                if (q[0] < room[0] || q[1] < room[1] || q[2] < room[2] || q[0] > room[3] || q[1] > room[4] || q[2] > room[5]) continue;
                if (seen.add(List.of(q[0], q[1], q[2]))) todo.add(q);
            }
        }
        return out;
    }

    /** Has the block some room in it (a 4-voxel cube not in the way)? */
    private static boolean open(CableRouter.Space s, long[] b) {
        long x = b[0] * 16, y = b[1] * 16, z = b[2] * 16;
        if (!s.blocked(x, y, z, x + 16, y + 16, z + 16)) return true;
        for (int i = 0; i < 16; i += 4)
            for (int j = 0; j < 16; j += 4)
                for (int k = 0; k < 16; k += 4) if (!s.blocked(x + i, y + j, z + k, x + i + 4, y + j + 4, z + k + 4)) return true;
        return false;
    }

    /** Up to n attachable route ends (free points, dir -1) in the given blocks, drawn at random. */
    public static List<CableRouter.End> ends(CableRouter.Space s, RouteKind kind, List<long[]> blocks, Random rnd, int n) {
        List<CableRouter.End> out = new ArrayList<>();
        for (int tries = 0; out.size() < n && tries < n * 400; tries++) {
            long[] b = blocks.get(rnd.nextInt(blocks.size()));
            int attach = rnd.nextInt(6), na = CableRouter.axis(attach);
            long[] p = new long[3];
            for (int a = 0; a < 3; a++) p[a] = b[a] * 16 + 2 + 2L * rnd.nextInt(7);
            // on the block's face toward the support mostly, else a plane inside it (a slab's top, a stair's step)
            if (rnd.nextInt(10) < 7) p[na] = b[na] * 16 + (attach % 2 == 0 ? 0 : 16);
            else p[na] = b[na] * 16 + 2L * rnd.nextInt(8);
            if (attachable(s, kind, p, attach)) out.add(new CableRouter.End(p[0], p[1], p[2], attach, -1));
        }
        return out;
    }

    /**
     * n route pairs from the room's attachable ends, seeded: a distance drawn evenly in [minBlocks, maxBlocks], then an
     * end pair about that far apart (within half a block).
     */
    public static List<Pair> pairs(CableRouter.Space s, RouteKind kind, String prefix, long[] room, long[] seed, long rngSeed, int n,
                                   double minBlocks, double maxBlocks) {
        Random rnd = new Random(rngSeed);
        List<CableRouter.End> ends = ends(s, kind, room(s, room, seed), rnd, 6000);
        List<Pair> out = new ArrayList<>();
        for (int tries = 0; out.size() < n && tries < n * 200; tries++) {
            double want = minBlocks + rnd.nextDouble() * (maxBlocks - minBlocks);
            CableRouter.End a = ends.get(rnd.nextInt(ends.size()));
            List<CableRouter.End> near = new ArrayList<>();
            for (CableRouter.End b : ends) {
                double d = new Pair("", a, b).blocks();
                if (Math.abs(d - want) <= 0.5 && !Router.sameSpot(a.x(), a.y(), a.z(), b.x(), b.y(), b.z())) near.add(b);
            }
            if (near.isEmpty()) continue;
            out.add(new Pair(prefix + out.size(), a, near.get(rnd.nextInt(near.size()))));
        }
        return out;
    }

    // --- preview chains: the routes a kit preview asks for ---

    /**
     * A preview's route as the kit asks for it: a start, waypoints and the aim. variant: "wp0", "wp2", "wp5" (waypoints near
     * the line between the pair's ends), "device" (both ends a machine's face connector: left and reached straight
     * along a direction) or "pin" (the aim a pin a block over the floor, reached going up through the air).
     */
    public record Chain(String id, String variant, CableRouter.End start, List<CableRouter.End> wps, CableRouter.End end) {
        public List<CableRouter.End> all() {
            List<CableRouter.End> l = new ArrayList<>();
            l.add(start);
            l.addAll(wps);
            l.add(end);
            return l;
        }

        String csv() {
            StringBuilder sb = new StringBuilder(id + "," + variant + "," + wps.size());
            for (CableRouter.End e : all())
                sb.append(',').append(e.x()).append(',').append(e.y()).append(',').append(e.z()).append(',').append(e.attach()).append(',').append(e.dir())
                    .append(',').append(e.pin() ? 1 : 0);
            return sb.toString();
        }
    }

    public static void writeChains(Path p, List<Chain> chains) throws IOException {
        try (Writer w = Files.newBufferedWriter(p)) {
            w.write("id,variant,n_wps,then per end (start, waypoints, end): x,y,z,attach,dir,pin\n");
            for (Chain c : chains) w.write(c.csv() + "\n");
        }
    }

    public static List<Chain> readChains(Path p) throws IOException {
        List<Chain> out = new ArrayList<>();
        for (String line : Files.readAllLines(p)) {
            if (line.isBlank() || line.startsWith("id,")) continue;
            String[] f = line.split(",");
            int n = Integer.parseInt(f[2]);
            List<CableRouter.End> ends = new ArrayList<>();
            for (int i = 0; i < n + 2; i++) {
                int o = 3 + 6 * i;
                ends.add(new CableRouter.End(Long.parseLong(f[o]), Long.parseLong(f[o + 1]), Long.parseLong(f[o + 2]), Integer.parseInt(f[o + 3]),
                    Integer.parseInt(f[o + 4]), f[o + 5].equals("1")));
            }
            out.add(new Chain(f[0], f[1], ends.get(0), List.copyOf(ends.subList(1, n + 1)), ends.get(n + 1)));
        }
        return out;
    }

    /** The preview chains for these pairs: each pair with 0, 2 and 5 waypoints, with device ends, and to a pin. */
    public static List<Chain> chains(CableRouter.Space s, RouteKind kind, List<Pair> pairs, List<CableRouter.End> pool, long seed) {
        Random rnd = new Random(seed);
        List<Chain> out = new ArrayList<>();
        for (Pair p : pairs) {
            out.add(new Chain(p.id(), "wp0", p.a(), List.of(), p.b()));
            for (int k : new int[]{2, 5}) {
                List<CableRouter.End> wps = new ArrayList<>();
                CableRouter.End prev = p.a();
                for (int i = 1; i <= k; i++) {
                    double f = i / (k + 1.0);
                    double[] at = {p.a().x() + f * (p.b().x() - p.a().x()), p.a().y() + f * (p.b().y() - p.a().y()), p.a().z() + f * (p.b().z() - p.a().z())};
                    CableRouter.End best = null;
                    double bd = 48 * 48;   // (within 3 blocks of its place on the line)
                    for (int t = 0; t < 400; t++) {
                        CableRouter.End e = pool.get(rnd.nextInt(pool.size()));
                        double d = sq(e.x() - at[0]) + sq(e.y() - at[1]) + sq(e.z() - at[2]);
                        if (d < bd && !Router.sameSpot(e.x(), e.y(), e.z(), prev.x(), prev.y(), prev.z())) {
                            bd = d;
                            best = e;
                        }
                    }
                    if (best == null) break;
                    wps.add(best);
                    prev = best;
                }
                if (wps.size() == k) out.add(new Chain(p.id(), "wp" + k, p.a(), List.copyOf(wps), p.b()));
            }
            CableRouter.End da = device(s, kind, p.a(), true), db = device(s, kind, p.b(), false);
            if (da != null && db != null) out.add(new Chain(p.id(), "device", da, List.of(), db));
            CableRouter.End pin = pin(s, kind, p.b());
            if (pin != null) out.add(new Chain(p.id(), "pin", p.a(), List.of(), pin));
        }
        return out;
    }

    private static double sq(double v) {
        return v * v;
    }

    /** A free end made a machine's face connector: a direction in its plane it can be left along (start) or reached along. */
    static CableRouter.End device(CableRouter.Space s, RouteKind kind, CableRouter.End e, boolean start) {
        long[] p = {e.x(), e.y(), e.z()};
        for (int d = 0; d < 6; d++) {
            if (CableRouter.axis(d) == CableRouter.axis(e.attach())) continue;
            int step = start ? d : CableRouter.reverse(d);   // (an end is reached along d: the step back from it is the other way)
            if (Router.surfaceSupported(s, kind, p, e.attach(), step) && !Router.surfaceStepBlocked(s, kind, p, e.attach(), step, false))
                return new CableRouter.End(e.x(), e.y(), e.z(), e.attach(), d);
        }
        return null;
    }

    /** A pin one block over a floor end, reached going up from the floor (as RouterPinTest's), or null if the air there isn't free. */
    static CableRouter.End pin(CableRouter.Space s, RouteKind kind, CableRouter.End e) {
        if (e.attach() != 0) return null;
        int h = kind.width() / 2 + kind.clearance();
        if (s.blocked(e.x() - h, e.y(), e.z() - h, e.x() + h, e.y() + 16 + kind.height() + kind.clearance(), e.z() + h)) return null;
        return new CableRouter.End(e.x(), e.y() + 16, e.z(), -1, 1, true);
    }
}
