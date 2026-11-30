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
    private static final class Totals implements Router.Trace {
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
}
