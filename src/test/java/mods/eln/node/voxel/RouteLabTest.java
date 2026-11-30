package mods.eln.node.voxel;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The route lab on dumped rooms (`/elnlab voxeldump`; tools/routelab/README.md). Dumps aren't in the repo: these run
 * only with ROUTELAB_DIR set to a directory holding NAME.json dumps (and its rooms.csv: name, room box and a seed block
 * inside it), and write their CSVs to ROUTELAB_DIR/out. `build.sh <worktree> test --tests '*RouteLabTest*'`.
 */
public class RouteLabTest {
    static Path dir, out;
    static final Map<String, Room> ROOMS = new TreeMap<>();

    /** A dumped room: the dump, the box route ends are drawn from (blocks, inclusive) and a block inside it. */
    record Room(String name, DumpSpace space, long[] box, long[] seed) {
    }

    @BeforeAll
    static void load() throws IOException {
        String d = System.getenv("ROUTELAB_DIR");
        Assumptions.assumeTrue(d != null && Files.isDirectory(Path.of(d)), "ROUTELAB_DIR not set");
        dir = Path.of(d);
        out = dir.resolve("out");
        Files.createDirectories(out);
        for (String line : Files.readAllLines(dir.resolve("rooms.csv"))) {
            if (line.isBlank() || line.startsWith("#") || line.startsWith("name,")) continue;
            String[] f = line.split(",");
            long[] v = new long[9];
            for (int i = 0; i < 9; i++) v[i] = Long.parseLong(f[i + 1].trim());
            ROOMS.put(f[0], new Room(f[0], DumpSpace.load(dir.resolve(f[0] + ".json")), new long[]{v[0], v[1], v[2], v[3], v[4], v[5]},
                new long[]{v[6], v[7], v[8]}));
        }
    }

    /** The dump answers the server's boxes as the snapshot's Space did (NAME.checks.csv). */
    @Test
    void dumpAnswersAsTheServer() throws IOException {
        for (Room r : ROOMS.values()) {
            int n = 0, bad = 0;
            for (String line : Files.readAllLines(dir.resolve(r.name + ".checks.csv"))) {
                if (line.startsWith("x0")) continue;
                String[] f = line.split(",");
                long[] q = new long[6];
                for (int i = 0; i < 6; i++) q[i] = Long.parseLong(f[i]);
                n++;
                if (r.space.solid(q[0], q[1], q[2], q[3], q[4], q[5]) != f[6].equals("1") || r.space.blocked(q[0], q[1], q[2], q[3], q[4], q[5]) != f[7].equals("1"))
                    bad++;
            }
            System.out.println(r.name + ": " + n + " checked boxes, " + bad + " differ");
            assertEquals(0, bad, r.name);
        }
    }

    /** The benchmark's pairs: 40 a room, seeded, 2 to 20 blocks apart, written to out/NAME.pairs.csv. */
    static List<RouteLab.Pair> pairs(Room r) throws IOException {
        Path p = out.resolve(r.name + ".pairs.csv");
        if (Files.exists(p)) return RouteLab.readPairs(p);
        List<RouteLab.Pair> pairs = RouteLab.pairs(r.space, RouteLab.LV, r.name + "-", r.box, r.seed, 20261130L + r.name.hashCode(), 40, 2, 20);
        RouteLab.writePairs(p, pairs);
        return pairs;
    }

    @Test
    void writePairs() throws IOException {
        for (Room r : ROOMS.values()) System.out.println(r.name + ": " + pairs(r).size() + " pairs");
    }

    /**
     * Each pair at the preview's budget (1500 ms) and the click's (200 ms): the median of three timed runs (after a warm-up
     * round), one counted run (Space queries), and one at 10 s to tell "no route" from "gave up". out/bench.csv and
     * out/bench-summary.txt.
     */
    @Test
    void bench() throws Exception {
        List<String[]> rows = new ArrayList<>();
        StringBuilder sum = new StringBuilder();
        try (Writer w = Files.newBufferedWriter(out.resolve("bench.csv"))) {
            w.write("room,long_error," + RouteLab.Run.HEADER + "\n");
            for (Room r : ROOMS.values()) {
                List<RouteLab.Pair> pairs = pairs(r);
                for (RouteLab.Pair p : pairs) RouteLab.run(r.space, p, 1500, false);   // (warm-up)
                Map<Long, List<RouteLab.Run>> byBudget = new TreeMap<>();
                for (RouteLab.Pair p : pairs) {
                    RouteLab.Run longRun = RouteLab.run(r.space, p, 10_000, false);
                    for (long budget : new long[]{1500, 200}) {
                        List<RouteLab.Run> reps = new ArrayList<>();
                        for (int i = 0; i < 3; i++) reps.add(RouteLab.run(r.space, p, budget, i == 0));
                        RouteLab.Run counted = reps.get(0);
                        reps.sort(Comparator.comparingDouble(x -> x.ms));
                        RouteLab.Run med = reps.get(1);
                        med.calls = counted.calls;
                        med.spaceMs = counted.spaceMs;
                        med.countedMs = counted.countedMs;
                        med.outside = counted.outside;
                        byBudget.computeIfAbsent(budget, b -> new ArrayList<>()).add(med);
                        w.write(r.name + "," + (longRun.error == null ? "" : "\"" + longRun.error + "\"") + "," + med.csv() + "\n");
                    }
                    w.flush();
                }
                for (var e : byBudget.entrySet()) sum.append(summary(r.name, e.getKey(), e.getValue())).append('\n');
            }
        }
        Files.writeString(out.resolve("bench-summary.txt"), sum.toString());
        System.out.println(sum);
    }

    static String summary(String room, long budget, List<RouteLab.Run> runs) {
        double[] ms = runs.stream().mapToDouble(r -> r.ms).sorted().toArray();
        long fail = runs.stream().filter(r -> r.error != null).count();
        long gaveUp = runs.stream().filter(r -> r.error != null && r.error.startsWith(Router.GAVE_UP)).count();
        long exp = 0, calls = 0, outside = 0;
        double t = 0, space = 0, counted = 0;
        for (RouteLab.Run r : runs) {
            exp += r.exp[0] + r.exp[1];
            t += r.ms;
            calls += r.calls;
            space += r.spaceMs;
            counted += r.countedMs;
            outside += r.outside;
        }
        long supOnly = runs.stream().filter(r -> r.supFound).count();
        return String.format(Locale.ROOT, "%s @%d ms: %d pairs; time median %.1f, p90 %.1f, max %.1f ms; %d fail (%d gave up); "
                + "%.2f us/expansion; %.1f Space calls/expansion; Space %.0f%% of the counted runs' time; supports-only found %d; queries outside the dump %d",
            room, budget, runs.size(), ms[ms.length / 2], ms[(int) Math.min(ms.length - 1, Math.ceil(ms.length * 0.9) - 1)], ms[ms.length - 1], fail, gaveUp,
            t * 1000 / Math.max(1, exp), (double) calls / Math.max(1, exp), 100 * space / Math.max(1e-9, counted), supOnly, outside);
    }

    /** Named pairs traced node by node: out/trace-ID.nodes.csv and out/trace-ID.route.csv (ROUTELAB_DIR/traces.csv). */
    @Test
    void traces() throws IOException {
        Path f = dir.resolve("traces.csv");
        Assumptions.assumeTrue(Files.exists(f), "no traces.csv");
        StringBuilder sum = new StringBuilder();
        for (String line : Files.readAllLines(f)) {
            if (line.isBlank() || line.startsWith("#") || line.startsWith("room,")) continue;
            String[] c = line.split(",", 2);
            Room r = ROOMS.get(c[0]);
            RouteLab.Pair p = RouteLab.readPairs(writeTemp(c[1])).get(0);
            RouteLab.Run timed = RouteLab.run(r.space, p, 1500, true);
            CableRouter.Result res = RouteLab.trace(r.space, p, 60_000, out.resolve("trace-" + p.id() + ".nodes.csv"), out.resolve("trace-" + p.id() + ".route.csv"));
            boolean ea = RouteLab.attachable(r.space, RouteLab.LV, new long[]{p.a().x(), p.a().y(), p.a().z()}, p.a().attach());
            boolean eb = RouteLab.attachable(r.space, RouteLab.LV, new long[]{p.b().x(), p.b().y(), p.b().z()}, p.b().attach());
            sum.append(String.format(Locale.ROOT, "%s (%.1f blocks, ends attachable %s/%s): %s; timed @1500: %.1f ms, sup %d + air %d expansions, sup found %s, %d Space calls%n",
                p.id(), p.blocks(), ea, eb, res.error == null ? "length " + res.length() + " voxels" : res.error, timed.ms, timed.exp[0], timed.exp[1], timed.supFound,
                timed.calls));
        }
        Files.writeString(out.resolve("traces-summary.txt"), sum.toString());
        System.out.println(sum);
    }

    /**
     * What the air pass buys: each pair routed on supports only and with the air allowance, both with 10 s (out/air-gain.csv:
     * lengths, bends, the route cost as the router counts it is not exposed, so length and step count stand in).
     */
    @Test
    void airGain() throws IOException {
        try (Writer w = Files.newBufferedWriter(out.resolve("air-gain.csv"))) {
            w.write("room,id,blocks,sup_ms,sup_len,sup_steps,sup_error,air_ms,air_len,air_steps,air_error\n");
            for (Room r : ROOMS.values())
                for (RouteLab.Pair p : pairs(r)) {
                    long t0 = System.nanoTime();
                    CableRouter.Result a = CableRouter.route(r.space, RouteLab.LV.withAir(RouteKind.NO_AIR), p.a(), List.of(), p.b(), 10_000);
                    long t1 = System.nanoTime();
                    CableRouter.Result b = CableRouter.route(r.space, RouteLab.LV, p.a(), List.of(), p.b(), 10_000);
                    long t2 = System.nanoTime();
                    w.write(String.format(Locale.ROOT, "%s,%s,%.2f,%.1f,%d,%d,%s,%.1f,%d,%d,%s%n", r.name, p.id(), p.blocks(), (t1 - t0) / 1e6,
                        a.steps == null ? -1 : a.length(), a.steps == null ? -1 : a.steps.size(), a.error == null ? "" : "\"" + a.error + "\"",
                        (t2 - t1) / 1e6, b.steps == null ? -1 : b.length(), b.steps == null ? -1 : b.steps.size(), b.error == null ? "" : "\"" + b.error + "\""));
                }
        }
    }

    /** A JFR recording of every pair at the preview budget (out/bench.jfr; `jfr view hot-methods out/bench.jfr`). */
    @Test
    void profile() throws Exception {
        for (Room r : ROOMS.values()) for (RouteLab.Pair p : pairs(r)) RouteLab.run(r.space, p, 1500, false);   // (warm-up)
        try (jdk.jfr.Recording rec = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"))) {
            rec.start();
            for (Room r : ROOMS.values()) for (RouteLab.Pair p : pairs(r)) RouteLab.run(r.space, p, 1500, false);
            rec.stop();
            rec.dump(out.resolve("bench.jfr"));
        }
    }

    // --- the preview path (step 4) ---

    /** The free ends route ends are drawn from, per room (the same draw as the pairs' generator, its own seed). */
    static List<CableRouter.End> pool(Room r) {
        return RouteLab.ends(r.space, RouteLab.LV, RouteLab.room(r.space, r.box, r.seed), new java.util.Random(7L + r.name.hashCode()), 6000);
    }

    /** The preview chains (out/NAME.chains.csv, kept once written): each pair with 0, 2 and 5 waypoints, device ends, a pin. */
    static List<RouteLab.Chain> chains(Room r) throws IOException {
        Path p = out.resolve(r.name + ".chains.csv");
        if (Files.exists(p)) return RouteLab.readChains(p);
        List<RouteLab.Chain> c = RouteLab.chains(r.space, RouteLab.LV, pairs(r), pool(r), 99L + r.name.hashCode());
        RouteLab.writeChains(p, c);
        return c;
    }

    /**
     * What the preview's worker does for each chain on the dump (CableRouter.route at 1500 ms as CablePlacer.route calls
     * it with no joins, then the spec's outline boxes): median of three after a warm-up; out/preview-offline.csv and a
     * summary per variant.
     */
    @Test
    void previewStages() throws IOException {
        StringBuilder sum = new StringBuilder();
        try (Writer w = Files.newBufferedWriter(out.resolve("preview-offline.csv"))) {
            w.write("room,id,variant,n_wps,route_ms,boxes_ms,boxes,sup_ran,sup_exp,air_exp,sup_ms,air_ms,length_vox,error\n");
            for (Room r : ROOMS.values()) {
                List<RouteLab.Chain> chains = chains(r);
                for (RouteLab.Chain c : chains) CableRouter.route(r.space, RouteLab.LV, c.start(), c.wps(), c.end(), 1500);   // (warm-up)
                Map<String, List<double[]>> byVariant = new TreeMap<>();
                for (RouteLab.Chain c : chains) {
                    List<Object[]> reps = new ArrayList<>();
                    for (int i = 0; i < 3; i++) {
                        RouteLab.Run run = new RouteLab.Run();
                        RouteLab.Totals t = new RouteLab.Totals(run);
                        Router.TRACE.set(t);
                        long t0 = System.nanoTime();
                        CableRouter.Result res;
                        try {
                            res = CableRouter.route(r.space, RouteLab.LV, c.start(), c.wps(), c.end(), 1500);
                        } finally {
                            Router.TRACE.remove();
                        }
                        double ms = (System.nanoTime() - t0) / 1e6;
                        t.end();
                        long t1 = System.nanoTime();
                        int nb = res.error == null ? CablePlacer.ROUTE.boxes(new RoutePlacer.Routed<>(null, res.length(), res.steps), 1, null).size() : 0;
                        double bms = (System.nanoTime() - t1) / 1e6;
                        reps.add(new Object[]{ms, bms, nb, run, res});
                    }
                    reps.sort(Comparator.comparingDouble(o -> (double) o[0]));
                    Object[] m = reps.get(1);
                    RouteLab.Run run = (RouteLab.Run) m[3];
                    CableRouter.Result res = (CableRouter.Result) m[4];
                    w.write(String.format(Locale.ROOT, "%s,%s,%s,%d,%.3f,%.3f,%d,%d,%d,%d,%.3f,%.3f,%d,%s%n", r.name, c.id(), c.variant(), c.wps().size(), (double) m[0],
                        (double) m[1], (int) m[2], run.supRan ? 1 : 0, run.exp[0], run.exp[1], run.supMs, run.airMs, res.error == null ? res.length() : 0,
                        res.error == null ? "" : "\"" + res.error + "\""));
                    byVariant.computeIfAbsent(c.variant(), v -> new ArrayList<>()).add(new double[]{(double) m[0], (double) m[1], res.error == null ? 0 : 1});
                }
                for (var e : byVariant.entrySet()) {
                    double[] ms = e.getValue().stream().mapToDouble(x -> x[0]).sorted().toArray();
                    double bmax = e.getValue().stream().mapToDouble(x -> x[1]).max().orElse(0);
                    long fail = e.getValue().stream().filter(x -> x[2] > 0).count();
                    sum.append(String.format(Locale.ROOT, "%s %s: %d chains; route median %.1f, p90 %.1f, max %.1f ms; %d fail; boxes max %.2f ms%n", r.name, e.getKey(),
                        ms.length, ms[ms.length / 2], ms[(int) Math.min(ms.length - 1, Math.ceil(ms.length * 0.9) - 1)], ms[ms.length - 1], fail, bmax));
                }
            }
        }
        Files.writeString(out.resolve("preview-offline-summary.txt"), sum.toString());
    }

    /**
     * A camera turn as the preview sees it: a new aim each server tick (50 ms) along a sweep of floor ends round a start,
     * then the aim held. The jobs go to one worker as KitPreview's do (newest generation wins; a job is skipped only if a
     * newer one was asked for before it started; a running route isn't stopped). Per sweep: how long after the last aim
     * its outline came, how stale the outline was during the turn, jobs routed and skipped. out/sweeps.csv.
     */
    @Test
    void sweeps() throws Exception {
        java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        try (Writer w = Files.newBufferedWriter(out.resolve("sweeps.csv"))) {
            w.write("room,sweep,aims,aim_step_blocks,last_aim_to_outline_ms,mean_outline_age_ms,max_outline_age_ms,routed,skipped,mean_route_ms,max_route_ms\n");
            for (Room r : ROOMS.values()) {
                List<CableRouter.End> pool = pool(r);
                List<RouteLab.Pair> pairs = pairs(r);
                for (RouteLab.Pair p : pairs) RouteLab.run(r.space, p, 1500, false);   // (warm-up)
                java.util.Random rnd = new java.util.Random(5L + r.name.hashCode());
                for (int sw = 0; sw < 12; sw++) {
                    CableRouter.End a = pairs.get(rnd.nextInt(pairs.size())).a();
                    // floor ends 2 to 12 blocks off, at the start's height or within a block of it, ordered round the start
                    List<CableRouter.End> ring = new ArrayList<>();
                    for (CableRouter.End e : pool) {
                        double d = Math.hypot(e.x() - a.x(), e.z() - a.z()) / 16;
                        if (e.attach() == 0 && d >= 2 && d <= 12 && Math.abs(e.y() - a.y()) <= 16) ring.add(e);
                    }
                    if (ring.size() < 20) continue;
                    ring.sort(Comparator.comparingDouble(e -> Math.atan2(e.z() - a.z(), e.x() - a.x())));
                    int from = rnd.nextInt(ring.size() - 20);
                    List<CableRouter.End> aims = ring.subList(from, from + 20);
                    double step = 0;
                    for (int i = 1; i < aims.size(); i++) step += Math.sqrt(sq(aims.get(i).x() - aims.get(i - 1).x()) + sq(aims.get(i).z() - aims.get(i - 1).z())) / 16;
                    java.util.concurrent.atomic.AtomicLong gen = new java.util.concurrent.atomic.AtomicLong();
                    long[] posted = new long[aims.size()], done = new long[aims.size()];
                    double[] routeMs = new double[aims.size()];
                    java.util.concurrent.atomic.AtomicInteger routed = new java.util.concurrent.atomic.AtomicInteger(), skipped = new java.util.concurrent.atomic.AtomicInteger();
                    long t0 = System.nanoTime();
                    for (int i = 0; i < aims.size(); i++) {
                        long due = t0 + i * 50_000_000L;
                        while (System.nanoTime() < due) Thread.sleep(1);
                        int idx = i;
                        long g = gen.incrementAndGet();
                        posted[i] = System.nanoTime();
                        CableRouter.End b = aims.get(i);
                        worker.execute(() -> {
                            if (gen.get() != g) {
                                skipped.incrementAndGet();
                                return;
                            }
                            long s0 = System.nanoTime();
                            CableRouter.route(r.space, RouteLab.LV, a, List.of(), b, 1500);
                            routeMs[idx] = (System.nanoTime() - s0) / 1e6;
                            routed.incrementAndGet();
                            if (gen.get() == g) done[idx] = System.nanoTime();
                        });
                    }
                    worker.submit(() -> { }).get();   // (the last aim held: wait for its answer)
                    int last = aims.size() - 1;
                    // the outline shown at each tick of the turn: the newest aim answered by then; its age = now - that aim's post
                    double ageSum = 0, ageMax = 0;
                    int ticks = 0;
                    for (long tick = posted[0] + 50_000_000L; tick <= done[last]; tick += 50_000_000L) {
                        long shownPost = -1;
                        for (int i = 0; i <= last; i++) if (done[i] != 0 && done[i] <= tick) shownPost = Math.max(shownPost, posted[i]);
                        double age = shownPost < 0 ? (tick - posted[0]) / 1e6 : (tick - shownPost) / 1e6;
                        ageSum += age;
                        ageMax = Math.max(ageMax, age);
                        ticks++;
                    }
                    double rmean = 0, rmax = 0;
                    int n = 0;
                    for (double x : routeMs) if (x > 0) { rmean += x; rmax = Math.max(rmax, x); n++; }
                    w.write(String.format(Locale.ROOT, "%s,%d,%d,%.2f,%.1f,%.1f,%.1f,%d,%d,%.1f,%.1f%n", r.name, sw, aims.size(), step / (aims.size() - 1),
                        (done[last] - posted[last]) / 1e6, ticks == 0 ? 0 : ageSum / ticks, ageMax, routed.get(), skipped.get(), n == 0 ? 0 : rmean / n, rmax));
                    w.flush();
                }
            }
        } finally {
            worker.shutdownNow();
        }
    }

    private static double sq(double v) {
        return v * v;
    }

    private static Path writeTemp(String pairLine) throws IOException {
        Path t = Files.createTempFile("pair", ".csv");
        Files.writeString(t, pairLine + "\n");
        t.toFile().deleteOnExit();
        return t;
    }
}
