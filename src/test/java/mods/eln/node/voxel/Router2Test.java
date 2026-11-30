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
 * Router study step 5: the prototype Router2 against the router (uncapped, as ground truth), on the dumped rooms'
 * benchmark pairs, device and pin chains, the named island and dead-end traces, and synthetic air-only scenes. Runs
 * with ROUTELAB_DIR (RouteLabTest) and a big heap: `build.sh <wt> :test --tests '*Router2Test*' -PtestHeap=8g`.
 * Writes out/router2-*.csv.
 */
public class Router2Test {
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
        if (e.pin() && dir >= 0) attach = asStart ? (CableRouter.axis(dir) == 1 ? 2 : 0) : -1;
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
        int limit = Router.surfaceLimit;
        if (uncapped) Router.surfaceLimit = 60_000_000;
        OldCost t = new OldCost();
        Router.TRACE.set(t);
        long t0 = System.nanoTime();
        CableRouter.Result r;
        try {
            r = CableRouter.route(c.space, kind, c.a, c.wps, c.b, budget);
        } finally {
            Router.TRACE.remove();
            Router.surfaceLimit = limit;
        }
        double ms = (System.nanoTime() - t0) / 1e6;
        return new Res(r.error, r.error == null ? t.cost : -1, t.exp, ms, r.error == null ? r.length() : 0, r.steps);
    }

    static Res neu(Case c, RouteKind kind, long budget) {
        Router2.Stats st = new Router2.Stats();
        long t0 = System.nanoTime();
        CableRouter.Result r = Router2.route(c.space, kind, c.a, c.wps, c.b, budget, null, st);
        double ms = (System.nanoTime() - t0) / 1e6;
        return new Res(r.error, r.error == null ? st.cost : -1, st.expansions, ms, r.error == null ? r.length() : 0, r.steps);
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
            w.write("id,old_err,old_cost,old_exp,old_ms,new_err,new_cost,new_exp,new_ms,old_len,new_len\n");
            int n = 0;
            for (Case c : CASES) {
                if (!c.group.equals("synthetic") && !c.group.endsWith("named") && n++ >= 12) continue;
                Res ou = old(c, RouteLab.LV, 600_000, true), nu = neu(c, RouteLab.LV, 600_000);
                w.write(String.format(Locale.ROOT, "%s,%s,%d,%d,%.1f,%s,%d,%d,%.1f,%d,%d%n", c.id, e(ou.error), ou.cost, ou.exp, ou.ms, e(nu.error), nu.cost, nu.exp, nu.ms,
                    ou.len, nu.len));
                w.flush();
            }
        }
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
                + "o1500_ms,o1500_exp,o1500_err,n1500_ms,n1500_exp,n1500_err,o200_ms,o200_err,n200_ms,n200_err,o_calls_per_exp,n_calls_per_exp\n");
            for (Case c : CASES) {
                Res ou = old(c, lv, 600_000, true), nu = neu(c, lv, 600_000);
                int reps = c.group.endsWith("pair") || c.group.equals("synthetic") ? 3 : 1;
                Res o15 = timed(() -> old(c, lv, 1500, false), reps), n15 = timed(() -> neu(c, lv, 1500), reps);
                Res o2 = timed(() -> old(c, lv, 200, false), reps), n2 = timed(() -> neu(c, lv, 200), reps);
                RouteLab.Counted oc = new RouteLab.Counted(c.space, false), nc = new RouteLab.Counted(c.space, false);
                Res oCount = old(new Case(c.id, c.group, oc, c.a, c.wps, c.b), lv, 1500, false);
                Router2.Stats st = new Router2.Stats();
                Router2.route(nc, lv, c.a, c.wps, c.b, 1500, null, st);
                w.write(String.format(Locale.ROOT, "%s,%s,%s,%d,%d,%.1f,%s,%d,%d,%.1f,%d,%d,%.2f,%d,%s,%.2f,%d,%s,%.2f,%s,%.2f,%s,%.1f,%.1f%n", c.id, c.group,
                    e(ou.error), ou.cost, ou.exp, ou.ms, e(nu.error), nu.cost, nu.exp, nu.ms, ou.len, nu.len, o15.ms, o15.exp, e(o15.error), n15.ms, n15.exp,
                    e(n15.error), o2.ms, e(o2.error), n2.ms, e(n2.error), (double) oc.calls / Math.max(1, oCount.exp), (double) nc.calls / Math.max(1, st.expansions)));
                w.flush();
            }
        }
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
