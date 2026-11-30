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

    private static Path writeTemp(String pairLine) throws IOException {
        Path t = Files.createTempFile("pair", ".csv");
        Files.writeString(t, pairLine + "\n");
        t.toFile().deleteOnExit();
        return t;
    }
}
