package mods.eln.node.voxel;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Router study step 5: the router (SurfaceRouter) against the one before it (LegacySurfaceRouter, uncapped, as ground truth), on the dumped rooms'
 * benchmark pairs, device and pin chains, the named island and dead-end traces, and synthetic air-only scenes. Runs
 * with ROUTELAB_DIR (RouteLabTest) and a big heap: `build.sh <wt> :test --tests '*SurfaceRouterLabTest*' -PtestHeap=8g`.
 * Writes out/router2-*.csv.
 */
public class SurfaceRouterLabTest {
    static Path out;
    static final List<Case> CASES = new ArrayList<>();

    /** A route to compare: start, waypoints, end, the space. */
    record Case(String id, String group, CableRouter.Space space, CableRouter.End a, List<CableRouter.End> wps, CableRouter.End b) {
        Case reversed() {
            List<CableRouter.End> w = new ArrayList<>(wps);
            java.util.Collections.reverse(w);
            return new Case(id + "~rev", group, space, flip(b, true), w, flip(a, false));
        }
    }

    /**
     * An end used the other way round: a direction to leave along becomes one to arrive along, reversed. A pin's end has
     * no face (attach -1) and its start a face whose plane holds its line, as CablePlacer.fittingEnd makes them.
     */
    static CableRouter.End flip(CableRouter.End e, boolean asStart) {
        int dir = e.dir() < 0 ? -1 : CableRouter.reverse(e.dir());
        int attach = e.attach();
        if (e.pin()) attach = -1;   // (a pin has no face, as a start or an end: CablePlacer.fittingEnd)
        return new CableRouter.End(e.x(), e.y(), e.z(), attach, dir, e.pin());
    }

    @BeforeAll
    static void load() throws IOException {
        RouteLabTest.load();
        out = RouteLabTest.out;
        for (RouteLabTest.Room r : RouteLabTest.ROOMS.values()) {
            for (RouteLab.Pair p : RouteLabTest.pairs(r)) CASES.add(new Case(p.id(), r.name() + "/pair", r.space(), p.a(), List.of(), p.b()));
            for (RouteLab.Chain c : RouteLabTest.chains(r))
                if (c.variant().equals("device") || c.variant().equals("pin"))
                    CASES.add(new Case(c.id() + "/" + c.variant(), r.name() + "/" + c.variant(), r.space(), c.start(), c.wps(), c.end()));
        }
        Path tr = RouteLabTest.dir.resolve("traces.csv");
        if (Files.exists(tr))
            for (String line : Files.readAllLines(tr)) {
                if (line.isBlank() || line.startsWith("room,")) continue;
                String[] f = line.split(",", 2);
                Path tmp = Files.createTempFile("pair", ".csv");
                Files.writeString(tmp, f[1] + "\n");
                RouteLab.Pair p = RouteLab.readPairs(tmp).get(0);
                Files.delete(tmp);
                if (p.id().startsWith("T2") || p.id().startsWith("T3") || p.id().startsWith("T6"))
                    CASES.add(new Case(p.id(), f[0] + "/named", RouteLabTest.ROOMS.get(f[0]).space(), p.a(), List.of(), p.b()));
            }
        synthetic();
    }

    // --- synthetic air-only scenes (block coordinates; a floor at y -1 over x, z in [-10, 10]) ---

    /** Solid blocks, and blocks in the way but no support (a voxel block full of pipes). */
    static CableRouter.Space scene(Set<List<Long>> solid, Set<List<Long>> parts) {
        return new CableRouter.Space() {
            boolean any(Set<List<Long>> set, long x0, long y0, long z0, long x1, long y1, long z1) {
                for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
                    for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                        for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++)
                            if (set.contains(List.of(bx, by, bz))) return true;
                return false;
            }

            @Override
            public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                return any(solid, x0, y0, z0, x1, y1, z1) || any(parts, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
                for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
                    for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                        for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++)
                            if (!solid.contains(List.of(bx, by, bz))) return false;
                return true;
            }
        };
    }

    static Set<List<Long>> floor() {
        Set<List<Long>> s = new HashSet<>();
        for (long x = -10; x <= 10; x++) for (long z = -10; z <= 10; z++) s.add(List.of(x, -1L, z));
        return s;
    }

    static CableRouter.End onFloor(long bx, long bz) {
        return new CableRouter.End(bx * 16 + 8, 0, bz * 16 + 8, 0, -1);
    }

    static void synthetic() {
        // a floating block one block over the floor: its top, from the floor 5 blocks off
        Set<List<Long>> f1 = floor();
        f1.add(List.of(0L, 1L, 0L));
        CableRouter.Space island = scene(f1, Set.of());
        CableRouter.End top = new CableRouter.End(8, 32, 8, 0, -1);
        CASES.add(new Case("S-island-up", "synthetic", island, onFloor(5, 0), List.of(), top));
        // a block standing on a voxel block of pipes (in the way, no support): its top
        Set<List<Long>> f2 = floor();
        f2.add(List.of(0L, 1L, 0L));
        CableRouter.Space onPipes = scene(f2, Set.of(List.of(0L, 0L, 0L)));
        CASES.add(new Case("S-on-pipes-up", "synthetic", onPipes, onFloor(5, 0), List.of(), top));
        // a row of three blocks on pipes, the far end's top from the floor
        Set<List<Long>> f3 = floor();
        Set<List<Long>> p3 = new HashSet<>();
        for (long x = 0; x < 3; x++) {
            f3.add(List.of(x, 1L, 0L));
            p3.add(List.of(x, 0L, 0L));
        }
        CASES.add(new Case("S-on-pipes-row", "synthetic", scene(f3, p3), onFloor(-4, 3), List.of(), new CableRouter.End(2 * 16 + 8, 32, 8, 0, -1)));
        // pins in mid-air over the floor at block (0, 0): 1, 1.5, 2.5 and 3 blocks up (3 is past twice the limit)
        CableRouter.Space flat = scene(floor(), Set.of());
        for (int h : new int[]{16, 24, 40, 48})
            CASES.add(new Case("S-pin-" + h, "synthetic", flat, onFloor(4, 1), List.of(), new CableRouter.End(8, h, 8, -1, 1, true)));
        // a waypoint in mid-air over a one-block gap in a strip
        Set<List<Long>> strip = new HashSet<>();
        for (long x : new long[]{0, 1, 2, 4, 5, 6}) strip.add(List.of(x, -1L, 0L));
        CableRouter.Space gap = scene(strip, Set.of());
        CASES.add(new Case("S-midair-waypoint", "synthetic", gap, onFloor(1, 0), List.of(new CableRouter.End(3 * 16 + 8, 0, 8, 0, -1)), onFloor(5, 0)));
        // a device end facing an island: a connector on the floor pointing at the floating block
        CASES.add(new Case("S-device-to-island", "synthetic", island, new CableRouter.End(4 * 16 + 8, 0, 8, 0, 4), List.of(), top));
    }

    // --- running both ---

    /** The old router's route and its cost (the air pass's goal g, summed over legs; Router.Trace). */
    static final class OldCost implements Router.Trace {
        int pass = 1;
        long lastG, cost;
        long exp;

        @Override
        public boolean nodes() {
            return true;
        }

        @Override
        public void pass(boolean air) {
            pass = air ? 1 : 0;
            if (air) cost = 0;
        }

        @Override
        public void node(Object k, long g, long f) {
            lastG = g;
        }

        @Override
        public void searched(int expansions, int stale, int pushes, boolean found, boolean gaveUp) {
            exp += expansions;
            if (pass == 1 && found) cost += lastG;
        }
    }

    record Res(String error, long cost, long exp, double ms, int len, List<CableRouter.Step> steps) {
    }

    static Res old(Case c, RouteKind kind, long budget, boolean uncapped) {
        int limit = LegacySurfaceRouter.surfaceLimit;
        if (uncapped) LegacySurfaceRouter.surfaceLimit = 60_000_000;
        OldCost t = new OldCost();
        Router.TRACE.set(t);
        long t0 = System.nanoTime();
        CableRouter.Result r;
        try {
            r = LegacySurfaceRouter.route(c.space, kind, c.a, c.wps, c.b, budget);
        } finally {
            Router.TRACE.remove();
            LegacySurfaceRouter.surfaceLimit = limit;
        }
        double ms = (System.nanoTime() - t0) / 1e6;
        return new Res(r.error, r.error == null ? t.cost : -1, t.exp, ms, r.error == null ? r.length() : 0, r.steps);
    }

    /** The router (SurfaceRouter, through CableRouter.route), with a placement cache or one of its own (null). */
    static Res neu(Case c, RouteKind kind, long budget) {
        return neu(c, kind, budget, null);
    }

    static Res neu(Case c, RouteKind kind, long budget, RouteCache cache) {
        long t0 = System.nanoTime();
        CableRouter.Result r = SurfaceRouter.route(c.space, kind, c.a, c.wps, c.b, budget, cache, null);
        double ms = (System.nanoTime() - t0) / 1e6;
        return new Res(r.error, r.error == null ? SurfaceRouter.LAST_COST.get() : -1, Router.LAST_EXPANSIONS.get(), ms, r.error == null ? r.length() : 0, r.steps);
    }

    /** The router as a click calls it (Router.surface: with the supports-only fallback). */
    static Res click(Case c, RouteKind kind, long budget) {
        long t0 = System.nanoTime();
        CableRouter.Result r = CableRouter.route(c.space, kind, c.a, c.wps, c.b, budget);
        double ms = (System.nanoTime() - t0) / 1e6;
        return new Res(r.error, r.error == null ? SurfaceRouter.LAST_COST.get() : -1, Router.LAST_EXPANSIONS.get(), ms, r.error == null ? r.length() : 0, r.steps);
    }

    static Res timed(java.util.function.Supplier<Res> f, int reps) {
        List<Res> l = new ArrayList<>();
        for (int i = 0; i < reps; i++) l.add(f.get());
        l.sort(java.util.Comparator.comparingDouble(Res::ms));
        return l.get(l.size() / 2);
    }

    static String e(String s) {
        return s == null ? "" : "\"" + s + "\"";
    }

    /** A quick check before the gates: synthetic scenes and the first pairs, uncapped, old against new. */
    @Test
    void smoke() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        try (Writer w = Files.newBufferedWriter(out.resolve("router2-smoke.csv"))) {
            w.write("id,old_err,old_cost,old_exp,old_ms,new_err,new_cost,new_exp,new_ms,old_len,new_len,new_calls_per_exp\n");
            int n = 0;
            for (Case c : CASES) {
                if (!c.group.equals("synthetic") && !c.group.endsWith("named") && n++ >= 12) continue;
                Res ou = old(c, RouteLab.LV, 600_000, true), nu = neu(c, RouteLab.LV, 600_000);
                RouteLab.Counted cs = new RouteLab.Counted(c.space, false);
                neu(new Case(c.id, c.group, cs, c.a, c.wps, c.b), RouteLab.LV, 600_000);
                w.write(String.format(Locale.ROOT, "%s,%s,%d,%d,%.1f,%s,%d,%d,%.1f,%d,%d,%.1f%n", c.id, e(ou.error), ou.cost, ou.exp, ou.ms, e(nu.error), nu.cost, nu.exp, nu.ms,
                    ou.len, nu.len, (double) cs.calls / Math.max(1, nu.exp)));
                w.flush();
            }
        }
    }

    /** Every route the router finds on the cases replays clean (SurfaceRouter.replay) at the cost the search paid. */
    @Test
    void foundRoutesReplayClean() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        int found = 0;
        List<String> bad = new ArrayList<>();
        for (Case c : CASES)
            for (Case k : List.of(c, c.reversed())) {
                Res r = neu(k, RouteLab.LV, 600_000);
                if (r.error != null) continue;
                found++;
                SurfaceRouter.Replay rp = SurfaceRouter.replay(k.space, RouteLab.LV, k.a, k.wps, k.b, r.steps);
                if (!rp.ok() || rp.cost() != r.cost) bad.add(k.id + ": " + rp + " (search cost " + r.cost + ")");
                // (and the lay takes it as it is: the route by itself, Laying.checkAlone)
                String alone = Laying.checkAlone(CablePart.tierOf("Low Voltage Cable"), null, r.steps);
                if (alone != null && !RouteGeometry.selfIntersects(r.steps)) bad.add(k.id + ": the lay refuses it: " + alone + " " + r.steps);
            }
        Files.writeString(out.resolve("surface-replay.txt"), found + " routes replayed, " + bad.size() + " refused or at another cost\n" + String.join("\n", bad) + "\n");
        org.junit.jupiter.api.Assertions.assertTrue(bad.isEmpty(), bad.toString());
    }

    /**
     * The placement cache (A3): per pair, a placement's previews as the aim moves round its end (the end and up to 9
     * free ends within 3 blocks of it), each routed by the router before (as shipped, capped), by the router with a
     * cache of its own per route, and with one cache for the whole placement. out/surface-cache.csv: per preview its
     * time, expansions and Space queries.
     */
    @Test
    void placementCache() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        try (Writer w = Files.newBufferedWriter(out.resolve("surface-cache.csv"))) {
            w.write("room,pair,aim,budget,mode,ms,exp,space_calls,err\n");
            for (RouteLabTest.Room room : RouteLabTest.ROOMS.values()) {
                List<CableRouter.End> pool = RouteLabTest.pool(room);
                List<RouteLab.Pair> pairs = RouteLabTest.pairs(room);
                for (RouteLab.Pair p : pairs) {   // (warm-up)
                    Case c = new Case(p.id(), "", room.space(), p.a(), List.of(), p.b());
                    old(c, RouteLab.LV, 300, false);
                    neu(c, RouteLab.LV, 300);
                }
                for (RouteLab.Pair p : pairs) {
                    List<CableRouter.End> aims = aims(pool, p);
                    for (long budget : new long[]{1500, 200}) {
                        RouteCache placement = new RouteCache();
                        for (int i = 0; i < aims.size(); i++) {
                            CableRouter.End b = aims.get(i);
                            for (String mode : new String[]{"before", "route_cache", "placement_cache"}) {
                                RouteLab.Counted cs = new RouteLab.Counted(room.space(), false);
                                Case c = new Case(p.id(), "", cs, p.a(), List.of(), b);
                                Res r = switch (mode) {
                                    case "before" -> old(c, RouteLab.LV, budget, false);
                                    case "route_cache" -> neu(c, RouteLab.LV, budget, null);
                                    default -> neu(c, RouteLab.LV, budget, placement);
                                };
                                w.write(String.format(Locale.ROOT, "%s,%s,%d,%d,%s,%.3f,%d,%d,%s%n", room.name(), p.id(), i, budget, mode, r.ms, r.exp, cs.calls, e(r.error)));
                            }
                        }
                    }
                    w.flush();
                }
            }
        }
    }

    /** A JFR recording of the router on the first pairs (out/surface.jfr; `jfr view hot-methods out/surface.jfr`). */
    @Test
    void profile() throws Exception {
        Assumptions.assumeTrue(!CASES.isEmpty());
        List<Case> some = new ArrayList<>(CASES.subList(0, 12));
        String ids = System.getenv("ROUTELAB_SLOW");
        if (ids != null) {
            some.clear();
            for (String id : ids.split(",")) for (Case c : CASES) if (c.id.equals(id)) some.add(c);
        }
        boolean warm = System.getenv().getOrDefault("ROUTELAB_SWITCHES", "").contains("warm");
        java.util.Map<Case, RouteCache> caches = new java.util.HashMap<>();
        for (Case c : some) {
            caches.put(c, warm ? new RouteCache() : null);
            neu(c, RouteLab.LV, 30_000, caches.get(c));
        }
        try (jdk.jfr.Recording rec = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"))) {
            rec.start();
            for (int i = 0; i < 3; i++) for (Case c : some) neu(c, RouteLab.LV, 30_000, caches.get(c));
            rec.stop();
            rec.dump(out.resolve("surface.jfr"));
        }
    }

    /** A placement's aims for a pair: its end and up to 9 free ends within 3 blocks of it. */
    static List<CableRouter.End> aims(List<CableRouter.End> pool, RouteLab.Pair p) {
        List<CableRouter.End> aims = new ArrayList<>();
        aims.add(p.b());
        for (CableRouter.End e : pool) {
            if (aims.size() >= 10) break;
            if (Math.abs(e.x() - p.b().x()) <= 48 && Math.abs(e.y() - p.b().y()) <= 48 && Math.abs(e.z() - p.b().z()) <= 48
                && !Router.sameSpot(e.x(), e.y(), e.z(), p.a().x(), p.a().y(), p.a().z())) aims.add(e);
        }
        return aims;
    }

    /** out/NAME.placements.csv for `/elnlab placebench`: per pair its start, then its aims (x,y,z,attach,dir each). */
    @Test
    void writePlacements() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        for (RouteLabTest.Room room : RouteLabTest.ROOMS.values()) {
            List<CableRouter.End> pool = RouteLabTest.pool(room);
            StringBuilder sb = new StringBuilder("# pair, then start and aims: x,y,z,attach,dir each\n");
            for (RouteLab.Pair p : RouteLabTest.pairs(room)) {
                sb.append(p.id());
                List<CableRouter.End> l = new ArrayList<>();
                l.add(p.a());
                l.addAll(aims(pool, p));
                for (CableRouter.End e : l) sb.append(',').append(e.x()).append(',').append(e.y()).append(',').append(e.z()).append(',').append(e.attach()).append(',').append(e.dir());
                sb.append('\n');
            }
            Files.writeString(out.resolve(room.name() + ".placements.csv"), sb.toString());
        }
    }

    /**
     * The rule-change snapshot (router study D1-D4): every case both ways round, routed as the preview does (one search,
     * 1500 ms) and as a click (200 ms, with its fallback); out/rules-LABEL.csv (LABEL: ROUTELAB_LABEL) with each route's
     * steps, for tools/routelab/compare_rules.py.
     */
    @Test
    void rules() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        String label = System.getenv().getOrDefault("ROUTELAB_LABEL", "now");
        for (Case c : CASES) neu(c, RouteLab.LV, 300);   // (warm-up)
        try (Writer w = Files.newBufferedWriter(out.resolve("rules-" + label + ".csv"))) {
            w.write("id,group,err,cost,len,ms1500,click200_ms,click200_err,steps\n");
            for (Case c : CASES)
                for (Case k : List.of(c, c.reversed())) {
                    Res r = timed(() -> neu(k, RouteLab.LV, 1500), 3);
                    Res cl = click(k, RouteLab.LV, 200);
                    StringBuilder st = new StringBuilder();
                    if (r.steps != null) for (CableRouter.Step s : r.steps) st.append(s.x()).append(' ').append(s.y()).append(' ').append(s.z()).append(' ').append(s.attach()).append(';');
                    w.write(String.format(Locale.ROOT, "%s,%s,%s,%d,%d,%.2f,%.2f,%s,%s%n", k.id, k.group, e(r.error), r.cost, r.len, r.ms, cl.ms, e(cl.error), st));
                }
        }
    }

    /**
     * The slowest cases (ROUTELAB_SLOW: ids, comma-separated), one search, every expanded node: out/slow/ID.nodes.csv
     * (order, x, y, z, attach, dir, air, g, h) and ID.route.csv.
     */
    @Test
    void slowTraces() throws IOException {
        String ids = System.getenv("ROUTELAB_SLOW");
        Assumptions.assumeTrue(ids != null && !CASES.isEmpty());
        Path dir = out.resolve("slow");
        Files.createDirectories(dir);
        for (String id : ids.split(","))
            for (Case c : CASES) {
                if (!c.id.equals(id)) continue;
                String f = id.replace('/', '_');
                try (Writer w = Files.newBufferedWriter(dir.resolve(f + ".nodes.csv"))) {
                    w.write("order,x,y,z,attach,dir,air,g,h\n");
                    long[] n = {0};
                    Router.TRACE.set(new Router.Trace() {
                        @Override
                        public boolean nodes() {
                            return true;
                        }

                        @Override
                        public void node(Object k, long g, long fv) {
                            Router.SKey s = (Router.SKey) k;
                            try {
                                w.write(n[0]++ + "," + s.x() + "," + s.y() + "," + s.z() + "," + s.attach() + "," + s.dir() + "," + s.air() + "," + g + "," + (fv - g) + "\n");
                            } catch (IOException e) {
                                throw new java.io.UncheckedIOException(e);
                            }
                        }
                    });
                    CableRouter.Result r;
                    try {
                        r = SurfaceRouter.route(c.space, RouteLab.LV, c.a, c.wps, c.b, 30_000, null, null);
                    } finally {
                        Router.TRACE.remove();
                    }
                    try (Writer rw = Files.newBufferedWriter(dir.resolve(f + ".route.csv"))) {
                        rw.write("# " + (r.error == null ? "cost " + SurfaceRouter.LAST_COST.get() : r.error) + ", expansions " + Router.LAST_EXPANSIONS.get() + "\n");
                        rw.write("x,y,z,attach,outer\n");
                        if (r.steps != null) for (CableRouter.Step s : r.steps) rw.write(s.x() + "," + s.y() + "," + s.z() + "," + s.attach() + "," + (s.outer() ? 1 : 0) + "\n");
                    }
                }
            }
    }

    /** The slowest cases (ROUTELAB_SLOW) timed: one search, uncapped (30 s), median of 3; out/slow-LABEL.csv. */
    @Test
    void slowBench() throws IOException {
        String ids = System.getenv("ROUTELAB_SLOW");
        Assumptions.assumeTrue(ids != null && !CASES.isEmpty());
        String label = System.getenv().getOrDefault("ROUTELAB_LABEL", "now");
        String sw = System.getenv().getOrDefault("ROUTELAB_SWITCHES", "");
        SurfaceRouter.COARSE = !sw.contains("nocoarse");
        List<Case> some = new ArrayList<>();
        for (String id : ids.split(",")) for (Case c : CASES) if (c.id.equals(id)) some.add(sw.contains("reverse") ? c.reversed() : c);
        for (Case c : some) neu(c, RouteLab.LV, 30_000);   // (warm-up)
        try (Writer w = Files.newBufferedWriter(out.resolve("slow-" + label + ".csv"))) {
            w.write("id,ms,exp,cost,err\n");
            for (Case c : some) {
                RouteCache warm = sw.contains("warm") ? new RouteCache() : null;
                if (warm != null) neu(c, RouteLab.LV, 30_000, warm);   // (the placement's cache warmed by the same route)
                long h0 = warm == null ? 0 : warm.hits, m0 = warm == null ? 0 : warm.misses;
                // (the fastest of 5: the least disturbed by the machine's other load)
                Res r = null;
                for (int i = 0; i < 5; i++) {
                    Res x = neu(c, RouteLab.LV, 30_000, warm != null ? warm : sw.contains("memo") ? new RouteCache() : null);
                    if (r == null || x.ms < r.ms) r = x;
                }
                String hm = warm == null ? "" : " hits " + (warm.hits - h0) / 5 + " misses " + (warm.misses - m0) / 5;
                w.write(String.format(Locale.ROOT, "%s,%.1f,%d,%d,%s%s%n", c.id, r.ms, r.exp, r.cost, e(r.error), hm));
            }
        }
    }

    /** A placement search's answer to aim (or, where it can't answer, the route as before), timed and replayed. */
    record Aim(double ms, boolean instant, boolean fallback, String err, long cost, boolean replayOk, int exp, String why) {
    }

    static Aim placementAnswer(SurfaceRouter.Placement pl, CableRouter.Space space, RouteCache cache, CableRouter.End a, CableRouter.End aim, long budget) {
        int inst = pl.instant;
        long t0 = System.nanoTime();
        CableRouter.Result r = pl.answer(aim, System.nanoTime() + budget * 1_000_000, null);
        boolean fb = r == null;
        if (fb) r = SurfaceRouter.route(space, RouteLab.LV, a, List.of(), aim, budget, cache, null);
        double ms = (System.nanoTime() - t0) / 1e6;
        long cost = r.error == null ? SurfaceRouter.LAST_COST.get() : -1;
        int exp = Router.LAST_EXPANSIONS.get();
        boolean ok = true;
        if (r.error == null) {
            SurfaceRouter.Replay rp = SurfaceRouter.replay(space, RouteLab.LV, a, List.of(), aim, r.steps);
            ok = rp.ok() && rp.cost() == cost;
        }
        return new Aim(ms, pl.instant > inst, fb, r.error, cost, ok, exp, fb ? pl.why : "");
    }

    /**
     * The placement search (option A) on the benchmark pairs, as a preview meets it: per pair a placement of 10 aims
     * (its end and free ends within 3 blocks), PLACEMENT_IDLE ms of growth between aims; and camera sweeps of 20 aims at
     * 50 ms with growth in what each tick leaves. Every route returned is replayed. out/placement-sim.csv; the first aims
     * against the leg's own search (cost, reach) in out/placement-gate.csv.
     */
    @Test
    void placementSim() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        long idle = Long.parseLong(System.getenv().getOrDefault("PLACEMENT_IDLE", "250"));
        String sws = System.getenv().getOrDefault("ROUTELAB_SWITCHES", "");
        SurfaceRouter.Placement.TREE_MIN = sws.contains("legastar") ? Integer.MAX_VALUE : sws.contains("tree") ? 0 : sws.contains("min10k") ? 10_000 : 50_000;
        try (Writer w = Files.newBufferedWriter(out.resolve("placement-sim.csv"));
             Writer gw = Files.newBufferedWriter(out.resolve("placement-gate.csv"))) {
            w.write("room,mode,place,aim,ms,instant,fallback,err,cost,replay_ok,exp,why\n");
            gw.write("id,leg_cost,leg_err,placement_cost,placement_err,fallback\n");
            for (RouteLabTest.Room room : RouteLabTest.ROOMS.values()) {
                List<CableRouter.End> pool = RouteLabTest.pool(room);
                List<RouteLab.Pair> pairs = RouteLabTest.pairs(room);
                for (RouteLab.Pair p : pairs) neu(new Case(p.id(), "", room.space(), p.a(), List.of(), p.b()), RouteLab.LV, 300);   // (warm-up)
                for (RouteLab.Pair p : pairs) {
                    RouteCache cache = new RouteCache();
                    SurfaceRouter.Placement pl = new SurfaceRouter.Placement(room.space(), RouteLab.LV, cache, p.a(), p.a().attach(), -1, 0, true);
                    List<CableRouter.End> aims = aims(pool, p);
                    for (int i = 0; i < aims.size(); i++) {
                        Aim x = placementAnswer(pl, room.space(), cache, p.a(), aims.get(i), 1500);
                        w.write(String.format(Locale.ROOT, "%s,place,%s,%d,%.3f,%d,%d,%s,%d,%d,%d,%s%n", room.name(), p.id(), i, x.ms, x.instant ? 1 : 0, x.fallback ? 1 : 0,
                            e(x.err), x.cost, x.replayOk ? 1 : 0, x.exp, x.why));
                        if (i == 0) {
                            Res leg = neu(new Case(p.id(), "", room.space(), p.a(), List.of(), p.b()), RouteLab.LV, 1500);
                            gw.write(String.format(Locale.ROOT, "%s,%d,%s,%d,%s,%d%n", p.id(), leg.cost, e(leg.error), x.cost, e(x.err), x.fallback ? 1 : 0));
                        }
                        long until = System.nanoTime() + idle * 1_000_000;
                        while (System.nanoTime() < until && pl.grow(SurfaceRouter.Placement.GROW_SLICE, until)) {
                        }
                    }
                    w.flush();
                }
                // sweeps: 20 floor ends round a start, one each 50 ms
                java.util.Random rnd = new java.util.Random(5L + room.name().hashCode());
                for (int sw = 0; sw < 12; sw++) {
                    CableRouter.End a = pairs.get(rnd.nextInt(pairs.size())).a();
                    List<CableRouter.End> ring = new ArrayList<>();
                    for (CableRouter.End e : pool) {
                        double d = Math.hypot(e.x() - a.x(), e.z() - a.z()) / 16;
                        if (e.attach() == 0 && d >= 2 && d <= 12 && Math.abs(e.y() - a.y()) <= 16) ring.add(e);
                    }
                    if (ring.size() < 20) continue;
                    ring.sort(java.util.Comparator.comparingDouble(e -> Math.atan2(e.z() - a.z(), e.x() - a.x())));
                    int from = rnd.nextInt(ring.size() - 20);
                    RouteCache cache = new RouteCache();
                    SurfaceRouter.Placement pl = new SurfaceRouter.Placement(room.space(), RouteLab.LV, cache, a, a.attach(), -1, 0, true);
                    for (int i = 0; i < 20; i++) {
                        long tick = System.nanoTime() + 50_000_000L;
                        Aim x = placementAnswer(pl, room.space(), cache, a, ring.get(from + i), 1500);
                        w.write(String.format(Locale.ROOT, "%s,sweep,%d,%d,%.3f,%d,%d,%s,%d,%d,%d,%s%n", room.name(), sw, i, x.ms, x.instant ? 1 : 0, x.fallback ? 1 : 0,
                            e(x.err), x.cost, x.replayOk ? 1 : 0, x.exp, x.why));
                        while (System.nanoTime() < tick && pl.grow(SurfaceRouter.Placement.GROW_SLICE / 4, tick)) {
                        }
                    }
                    w.flush();
                }
            }
        }
    }

    /** Bytes per state of a placement search grown to its cap (heap used, after GC, before and after), on a workshop pair. */
    @Test
    void placementMemory() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        StringBuilder sb = new StringBuilder();
        for (RouteLabTest.Room room : RouteLabTest.ROOMS.values()) {
            RouteLab.Pair p = RouteLabTest.pairs(room).get(5);
            RouteCache cache = new RouteCache();
            SurfaceRouter.Placement pl = new SurfaceRouter.Placement(room.space(), RouteLab.LV, cache, p.a(), p.a().attach(), -1, 0, true);
            SurfaceRouter.Placement.FIRST_BY_LEG = 0;
            pl.answer(p.b(), System.nanoTime() + 30_000_000_000L, null);
            SurfaceRouter.Placement.FIRST_BY_LEG = 1;
            for (int i = 0; i < 3; i++) System.gc();
            Runtime rt = Runtime.getRuntime();
            long before = rt.totalMemory() - rt.freeMemory();
            long t0 = System.nanoTime();
            while (pl.grow(SurfaceRouter.Placement.GROW_SLICE, System.nanoTime() + 60_000_000_000L)) {
            }
            double ms = (System.nanoTime() - t0) / 1e6;
            for (int i = 0; i < 3; i++) System.gc();
            long after = rt.totalMemory() - rt.freeMemory();
            int states = pl.leg.nodes, exp = pl.leg.expansions;
            sb.append(String.format(Locale.ROOT, "%s: grown to %d expansions (%d states) in %.0f ms; heap +%.1f MB, %.0f bytes a state, %.0f an expansion; points %d%n",
                room.name(), exp, states, ms, (after - before) / 1e6, (double) (after - before) / states, (double) (after - before) / exp, pl.leg.points()));
            if (pl.leg == null) sb.append("");
        }
        Files.writeString(out.resolve("placement-memory.txt"), sb.toString());
    }

    /** Debug: one placement's sequence (ROUTELAB_PAIR), every bad replay printed. */
    @Test
    void placementDebug() throws IOException {
        String id = System.getenv("ROUTELAB_PAIR");
        Assumptions.assumeTrue(id != null && !CASES.isEmpty());
        StringBuilder sb = new StringBuilder();
        for (RouteLabTest.Room room : RouteLabTest.ROOMS.values()) {
            List<CableRouter.End> pool = RouteLabTest.pool(room);
            for (RouteLab.Pair p : RouteLabTest.pairs(room)) {
                if (!p.id().equals(id)) continue;
                RouteCache cache = new RouteCache();
                SurfaceRouter.Placement pl = new SurfaceRouter.Placement(room.space(), RouteLab.LV, cache, p.a(), p.a().attach(), -1, 0, true);
                List<CableRouter.End> aims = aims(pool, p);
                for (int i = 0; i < aims.size(); i++) {
                    CableRouter.End aim = aims.get(i);
                    CableRouter.Result r = pl.answer(aim, System.nanoTime() + 1_500_000_000L, null);
                    boolean fb = r == null;
                    if (fb) r = SurfaceRouter.route(room.space(), RouteLab.LV, p.a(), List.of(), aim, 1500, cache, null);
                    long cost = SurfaceRouter.LAST_COST.get();
                    CableRouter.Result clean = SurfaceRouter.route(room.space(), RouteLab.LV, p.a(), List.of(), aim, 30_000, null, null);
                    long cleanCost = SurfaceRouter.LAST_COST.get();
                    if (r.error == null) {
                        SurfaceRouter.Replay rp = SurfaceRouter.replay(room.space(), RouteLab.LV, p.a(), List.of(), aim, r.steps);
                        sb.append(i).append(fb ? " fallback" : " tree").append(" cost ").append(cost).append(" replay ").append(rp).append(" uncached ").append(cleanCost)
                            .append(clean.error == null ? "" : clean.error).append('\n');
                        if (!rp.ok()) sb.append("   steps ").append(r.steps).append("\n   clean ").append(clean.steps).append('\n');
                    } else sb.append(i).append(" ").append(r.error).append('\n');
                    long until = System.nanoTime() + 250_000_000L;
                    while (System.nanoTime() < until && pl.grow(SurfaceRouter.Placement.GROW_SLICE, until)) {
                    }
                }
            }
        }
        Files.writeString(out.resolve("placement-debug.txt"), sb.toString());
    }

    /** Gates 1-3: the uncapped old router's cost against Router2's on every case, and both timed at 200 and 1500 ms. */
    @Test
    void gates() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        RouteKind lv = RouteLab.LV;
        for (Case c : CASES) {   // (warm-up)
            old(c, lv, 300, false);
            neu(c, lv, 300);
        }
        try (Writer w = Files.newBufferedWriter(out.resolve("router2-gates.csv"))) {
            w.write("id,group,old_err,old_cost,old_exp,old_ms,new_err,new_cost,new_exp,new_ms,old_len,new_len,"
                + "o1500_ms,o1500_exp,o1500_err,n1500_ms,n1500_exp,n1500_err,o200_ms,o200_err,n200_ms,n200_err,o_calls_per_exp,n_calls_per_exp,c200_ms,c200_err\n");
            for (Case c : CASES) {
                Res ou = old(c, lv, 600_000, true), nu = neu(c, lv, 600_000);
                int reps = c.group.endsWith("pair") || c.group.equals("synthetic") ? 3 : 1;
                Res o15 = timed(() -> old(c, lv, 1500, false), reps), n15 = timed(() -> neu(c, lv, 1500), reps);
                Res o2 = timed(() -> old(c, lv, 200, false), reps), n2 = timed(() -> neu(c, lv, 200), reps), c2 = timed(() -> click(c, lv, 200), reps);
                RouteLab.Counted oc = new RouteLab.Counted(c.space, false), nc = new RouteLab.Counted(c.space, false);
                Res oCount = old(new Case(c.id, c.group, oc, c.a, c.wps, c.b), lv, 1500, false);
                SurfaceRouter.route(nc, lv, c.a, c.wps, c.b, 1500, null, null);
                long nExp = Router.LAST_EXPANSIONS.get();
                w.write(String.format(Locale.ROOT, "%s,%s,%s,%d,%d,%.1f,%s,%d,%d,%.1f,%d,%d,%.2f,%d,%s,%.2f,%d,%s,%.2f,%s,%.2f,%s,%.1f,%.1f,%.2f,%s%n", c.id, c.group,
                    e(ou.error), ou.cost, ou.exp, ou.ms, e(nu.error), nu.cost, nu.exp, nu.ms, ou.len, nu.len, o15.ms, o15.exp, e(o15.error), n15.ms, n15.exp,
                    e(n15.error), o2.ms, e(o2.error), n2.ms, e(n2.error), (double) oc.calls / Math.max(1, oCount.exp), (double) nc.calls / Math.max(1, nExp), c2.ms, e(c2.error)));
                w.flush();
            }
        }
    }

    /** The constrained end's flood is a proof (SurfaceRouter.refuted): every leg it refutes, either way round, the search
     *  run to its end (uncapped) finds no route for. out/flood-proof.txt. */
    @Test
    void floodProof() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        int legs = 0, refuted = 0, open = 0;
        long maxNs = 0, maxRefutedNs = 0, oldMaxNs = 0;
        int oldRefuted = 0, oldWrong = 0, oldOnly = 0;
        List<String> oldOnlyIds = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        for (Case c : CASES)
            for (Case k : List.of(c, c.reversed())) {
                List<CableRouter.End> stops = new ArrayList<>();
                stops.add(k.a);
                stops.addAll(k.wps);
                stops.add(k.b);
                for (int i = 0; i + 1 < stops.size(); i++) {
                    legs++;
                    CableRouter.End a = stops.get(i), b = stops.get(i + 1);
                    long t0 = System.nanoTime();
                    boolean r = SurfaceRouter.refutedForTests(k.space, RouteLab.LV, a, b);
                    long ns = System.nanoTime() - t0;
                    String counts = SurfaceRouter.lastFloodForTests() + "/" + SurfaceRouter.lastFloodAllForTests();
                    maxNs = Math.max(maxNs, ns);
                    long t1 = System.nanoTime();
                    boolean old = SurfaceRouter.oldFloodForTests(k.space, RouteLab.LV, a, b);
                    oldMaxNs = Math.max(oldMaxNs, System.nanoTime() - t1);
                    if (old) {
                        oldRefuted++;
                        if (!r) {
                            oldOnly++;
                            oldOnlyIds.add(k.id + " leg " + (i + 1) + " (" + counts + ")");
                        }
                        if (!r && "route".equals(SurfaceRouter.uncappedForTests(k.space, RouteLab.LV, a, b))) oldWrong++;
                    }
                    if (!r) continue;
                    maxRefutedNs = Math.max(maxRefutedNs, ns);
                    refuted++;
                    String s = SurfaceRouter.uncappedForTests(k.space, RouteLab.LV, a, b);
                    if ("route".equals(s)) bad.add(k.id + " leg " + (i + 1));
                    else if (s != null) open++;
                }
            }
        Files.writeString(out.resolve("flood-proof.txt"), legs + " legs, " + refuted + " refuted, " + open + " of them the search couldn't finish, " + bad.size()
            + " with a route: " + bad + String.format(Locale.ROOT, "; the flood took at most %.1f ms (%.1f ms refuting); the flood before refuted %d (%d not refuted now, %d of them wrongly: a route), at most %.1f ms%n",
            maxNs / 1e6, maxRefutedNs / 1e6, oldRefuted, oldOnly, oldWrong, oldMaxNs / 1e6) + "not refuted now (states on a support / all): " + oldOnlyIds + "\n");
        org.junit.jupiter.api.Assertions.assertTrue(bad.isEmpty(), bad.toString());
    }

    /** Gate 4: each case both ways round, uncapped, old and new: reachability and cost. */
    @Test
    void reversibility() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        try (Writer w = Files.newBufferedWriter(out.resolve("router2-reverse.csv"))) {
            w.write("id,group,old_fwd_cost,old_rev_cost,new_fwd_cost,new_rev_cost,old_fwd_err,old_rev_err,new_fwd_err,new_rev_err\n");
            for (Case c : CASES) {
                Case r = c.reversed();
                Res of = old(c, RouteLab.LV, 600_000, true), orv = old(r, RouteLab.LV, 600_000, true);
                Res nf = neu(c, RouteLab.LV, 600_000), nr = neu(r, RouteLab.LV, 600_000);
                w.write(String.format(Locale.ROOT, "%s,%s,%d,%d,%d,%d,%s,%s,%s,%s%n", c.id, c.group, of.cost, orv.cost, nf.cost, nr.cost, e(of.error), e(orv.error),
                    e(nf.error), e(nr.error)));
                w.flush();
            }
        }
    }

    /** The routes of the cases whose cost differs by direction (out/router2-asym.txt): both ways, step by step. */
    @Test
    void asymmetry() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        Set<String> ids = Set.of("workshop-27/pin", "turbine-5/pin", "turbine-19/device", "turbine-12/device");
        StringBuilder sb = new StringBuilder();
        for (Case c : CASES) {
            if (!ids.contains(c.id)) continue;
            for (Case k : List.of(c, c.reversed())) {
                Res r = neu(k, RouteLab.LV, 600_000);
                sb.append(k.id).append(": cost ").append(r.cost).append(", a ").append(k.a).append(", b ").append(k.b).append('\n');
                CableRouter.Step prev = null;
                for (CableRouter.Step st : r.steps) {
                    String sup = "";
                    if (prev != null) {
                        int d = CableRouter.dirOf(prev, st);
                        if (d >= 0) sup = Router.surfaceSupported(k.space, RouteLab.LV, new long[]{prev.x(), prev.y(), prev.z()}, st.attach(), d) ? " supported" : " AIR(first step)";
                    }
                    sb.append("   ").append(st.x() - k.a.x()).append(',').append(st.y() - k.a.y()).append(',').append(st.z() - k.a.z()).append(" attach ").append(st.attach())
                        .append(st.outer() ? " outer" : "").append(sup).append('\n');
                    prev = st;
                }
            }
        }
        Files.writeString(out.resolve("router2-asym.txt"), sb.toString());
    }

    /** The flat air price (+1 per lattice step, up to the same limit). */
    static final RouteKind FLAT = RouteLab.LV.withAir(new int[][]{{20, 1}});

    /** Gate 5: Router2 with the flat air price against today's price: time, changed routes, and the routes to draw. */
    @Test
    void flatPrice() throws IOException {
        Assumptions.assumeTrue(!CASES.isEmpty());
        for (Case c : CASES) neu(c, FLAT, 300);   // (warm-up)
        try (Writer w = Files.newBufferedWriter(out.resolve("router2-flat.csv"));
             Writer rw = Files.newBufferedWriter(out.resolve("router2-flat-routes.csv"))) {
            w.write("id,group,today_cost,today_len,today_err,flat_cost,flat_len,flat_err,changed,today1500_ms,flat1500_ms,flat200_ms,flat200_err,flat_exp\n");
            rw.write("id,which,i,x,y,z,attach\n");
            for (Case c : CASES) {
                Res a = neu(c, RouteLab.LV, 600_000), b = neu(c, FLAT, 600_000);
                Res a15 = timed(() -> neu(c, RouteLab.LV, 1500), 3), b15 = timed(() -> neu(c, FLAT, 1500), 3), b2 = timed(() -> neu(c, FLAT, 200), 3);
                boolean changed = a.steps != null && b.steps != null && !a.steps.equals(b.steps) || (a.steps == null) != (b.steps == null);
                w.write(String.format(Locale.ROOT, "%s,%s,%d,%d,%s,%d,%d,%s,%d,%.2f,%.2f,%.2f,%s,%d%n", c.id, c.group, a.cost, a.len, e(a.error), b.cost, b.len, e(b.error),
                    changed ? 1 : 0, a15.ms, b15.ms, b2.ms, e(b2.error), b.exp));
                if (changed && !c.group.equals("synthetic")) {
                    Map<String, List<CableRouter.Step>> both = new LinkedHashMap<>();
                    both.put("today", a.steps);
                    both.put("flat", b.steps);
                    for (var en : both.entrySet())
                        if (en.getValue() != null)
                            for (int i = 0; i < en.getValue().size(); i++) {
                                CableRouter.Step s = en.getValue().get(i);
                                rw.write(c.id + "," + en.getKey() + "," + i + "," + s.x() + "," + s.y() + "," + s.z() + "," + s.attach() + "\n");
                            }
                }
                w.flush();
            }
        }
    }
}
