package mods.eln.node.voxel;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * `/elnlab routebench NAME`: the route lab's pairs (eln-dumps/NAME.pairs.csv, RouteLab.writePairs) routed in the running
 * world, for comparison with the same pairs on the dump: each as a click routes (the live level, server thread, 200 ms)
 * and as the preview does (a snapshot round the ends as KitPreview takes it, then the route off the server thread at
 * 1500 ms and at 200 ms). One route per server task, so the server keeps ticking between them. Results in
 * eln-dumps/NAME.bench-live.csv; the log says when it is done.
 */
public final class RouteBench {
    private RouteBench() {
    }

    private static volatile boolean running;

    public static String start(ServerLevel level, String name) {
        if (!name.matches("[A-Za-z0-9_-]+")) return "bad name";
        if (running) return "a bench is running";
        Path dir = level.getServer().getWorldPath(LevelResource.ROOT).resolve("eln-dumps");
        List<RouteLab.Pair> pairs;
        try {
            pairs = RouteLab.readPairs(dir.resolve(name + ".pairs.csv"));
        } catch (Exception e) {
            return "no pairs: " + e;
        }
        running = true;
        MinecraftServer server = level.getServer();
        Thread t = new Thread(() -> {
            try (Writer w = Files.newBufferedWriter(dir.resolve(name + ".bench-live.csv"))) {
                w.write("mode,snap_ms," + RouteLab.Run.HEADER + "\n");
                for (int rep = 0; rep < 2; rep++)   // (the first round warms the JIT; both are written, rep in the mode)
                    for (RouteLab.Pair p : pairs) {
                        RouteLab.Run live = server.submit(() -> RouteLab.run(CablePlacer.space(level), p, PipeRouter.TIME_BUDGET_MS, true)).join();
                        w.write("live200_" + rep + ",0," + live.csv() + "\n");
                        long[] snapNs = new long[1];
                        RouteView view = server.submit(() -> {
                            long t0 = System.nanoTime();
                            RouteView v = snapshot(level, p);
                            snapNs[0] = System.nanoTime() - t0;
                            return v;
                        }).join();
                        CableRouter.Space snap = CablePlacer.space(view);
                        for (long budget : new long[]{KitPreview.PREVIEW_BUDGET_MS, PipeRouter.TIME_BUDGET_MS}) {
                            RouteLab.Run r = RouteLab.run(snap, p, budget, true);
                            w.write(String.format(Locale.ROOT, "snap%d_%d,%.3f,%s%n", budget, rep, snapNs[0] / 1e6, r.csv()));
                        }
                        w.flush();
                    }
                mods.eln.misc.Utils.println("routebench " + name + " done: " + pairs.size() + " pairs");
            } catch (Exception e) {
                mods.eln.misc.Utils.println("routebench " + name + " failed: " + e);
            } finally {
                running = false;
            }
        }, "eln-routebench");
        t.setDaemon(true);
        t.start();
        return "routebench " + name + ": " + pairs.size() + " pairs started";
    }

    /** The snapshot KitPreview.snapshotAround takes round these two ends (its margin and padding). */
    static RouteView snapshot(ServerLevel level, RouteLab.Pair p) {
        long[] lo = new long[3], hi = new long[3];
        long[] a = {p.a().x(), p.a().y(), p.a().z()}, b = {p.b().x(), p.b().y(), p.b().z()};
        for (int k = 0; k < 3; k++) {
            lo[k] = Math.min(Math.floorDiv(a[k], 16), Math.floorDiv(b[k], 16));
            hi[k] = Math.max(Math.floorDiv(a[k], 16), Math.floorDiv(b[k], 16));
        }
        int m = Math.max(CableRouter.MARGIN, PipeRouter.MARGIN) / 16 + 2, pad = m + 8;
        return RouteView.snapshot(level, (int) lo[0] - pad, (int) lo[1] - m, (int) lo[2] - pad, (int) hi[0] + pad, (int) hi[1] + m, (int) hi[2] + pad);
    }
}
