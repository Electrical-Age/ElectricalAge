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

    /**
     * `/elnlab previewbench NAME`: KitPreview's work for each of eln-dumps/NAME.chains.csv (RouteLab.chains), stage by
     * stage: the aim's end (CablePlacer.endAt, server thread), the snapshot round the ends (KitPreview's box, fresh;
     * server thread), the route (CablePlacer.route at the preview's budget, off it, with each pass's expansions) and the
     * outline (the spec's boxes). Then snapshots of growing cubes round the first chain's start. Two rounds (the first
     * warms the JIT). NAME.preview-live.csv and NAME.snapshot-size.csv.
     */
    public static String startPreview(ServerLevel level, String name) {
        if (!name.matches("[A-Za-z0-9_-]+")) return "bad name";
        if (running) return "a bench is running";
        Path dir = level.getServer().getWorldPath(LevelResource.ROOT).resolve("eln-dumps");
        List<RouteLab.Chain> chains;
        try {
            chains = RouteLab.readChains(dir.resolve(name + ".chains.csv"));
        } catch (Exception e) {
            return "no chains: " + e;
        }
        running = true;
        MinecraftServer server = level.getServer();
        Thread t = new Thread(() -> {
            try (Writer w = Files.newBufferedWriter(dir.resolve(name + ".preview-live.csv"))) {
                w.write("rep,id,variant,n_wps,snap_blocks,endat_ms,snap_ms,route_ms,boxes_ms,boxes,sup_ran,sup_exp,air_exp,sup_ms,air_ms,length_vox,error\n");
                for (int rep = 0; rep < 2; rep++)
                    for (RouteLab.Chain c : chains) {
                        RouteView[] got = new RouteView[1];
                        double[] sv = server.submit(() -> {
                            double endAt = endAtMs(level, c.end());
                            long t0 = System.nanoTime();
                            int[] box = box(c.all());
                            RouteView v = RouteView.snapshot(level, box[0], box[1], box[2], box[3], box[4], box[5]);
                            double snapMs = (System.nanoTime() - t0) / 1e6;
                            got[0] = v;
                            return new double[]{endAt, snapMs, (double) (box[3] - box[0] + 1) * (box[4] - box[1] + 1) * (box[5] - box[2] + 1)};
                        }).join();
                        RouteView view = got[0];
                        RouteLab.Run run = new RouteLab.Run();
                        RouteLab.Totals tot = new RouteLab.Totals(run);
                        Router.TRACE.set(tot);
                        long t1 = System.nanoTime();
                        RoutePlacer.Routed<List<CableRouter.Step>> r;
                        try {
                            r = CablePlacer.route(view, 1, null, c.start(), null, c.wps(), c.end(), null, KitPreview.PREVIEW_BUDGET_MS);
                        } finally {
                            Router.TRACE.remove();
                        }
                        double routeMs = (System.nanoTime() - t1) / 1e6;
                        tot.end();
                        long t2 = System.nanoTime();
                        int boxes = r.error() == null ? CablePlacer.ROUTE.boxes(r, 1, null).size() : 0;
                        double boxMs = (System.nanoTime() - t2) / 1e6;
                        w.write(String.format(Locale.ROOT, "%d,%s,%s,%d,%.0f,%.3f,%.3f,%.3f,%.3f,%d,%d,%d,%d,%.3f,%.3f,%d,%s%n", rep, c.id(), c.variant(), c.wps().size(),
                            sv[2], sv[0], sv[1], routeMs, boxMs, boxes, run.supRan ? 1 : 0, run.exp[0], run.exp[1], run.supMs, run.airMs,
                            r.error() == null ? r.length() : 0, r.error() == null ? "" : "\"" + r.error().replace("\"", "'") + "\""));
                        w.flush();
                    }
                // snapshot cost by size: cubes round the first chain's start
                try (Writer s = Files.newBufferedWriter(dir.resolve(name + ".snapshot-size.csv"))) {
                    s.write("half_blocks,blocks,ms_min_of_5\n");
                    CableRouter.End c0 = chains.get(0).start();
                    int cx = (int) Math.floorDiv(c0.x(), 16), cy = (int) Math.floorDiv(c0.y(), 16), cz = (int) Math.floorDiv(c0.z(), 16);
                    for (int h : new int[]{4, 8, 12, 16, 20, 24, 32}) {
                        double best = server.submit(() -> {
                            double b = Double.MAX_VALUE;
                            for (int i = 0; i < 5; i++) {
                                long t0 = System.nanoTime();
                                RouteView.snapshot(level, cx - h, cy - h, cz - h, cx + h, cy + h, cz + h);
                                b = Math.min(b, (System.nanoTime() - t0) / 1e6);
                            }
                            return b;
                        }).join();
                        s.write(String.format(Locale.ROOT, "%d,%d,%.3f%n", h, (long) (2 * h + 1) * (2 * h + 1) * (2 * h + 1), best));
                    }
                }
            } catch (Exception e) {
                mods.eln.misc.Utils.println("previewbench " + name + " failed: " + e);
            } finally {
                running = false;
            }
        }, "eln-previewbench");
        t.setDaemon(true);
        t.start();
        return "previewbench " + name + ": " + chains.size() + " chains started";
    }

    /** KitPreview.snapshotAround's box round these ends (block coordinates, inclusive). */
    static int[] box(List<CableRouter.End> ends) {
        long[] lo = {Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE}, hi = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        for (CableRouter.End e : ends) {
            long[] v = {e.x(), e.y(), e.z()};
            for (int k = 0; k < 3; k++) {
                lo[k] = Math.min(lo[k], Math.floorDiv(v[k], 16));
                hi[k] = Math.max(hi[k], Math.floorDiv(v[k], 16));
            }
        }
        int m = Math.max(CableRouter.MARGIN, PipeRouter.MARGIN) / 16 + 2, pad = m + 8;
        return new int[]{(int) lo[0] - pad, (int) lo[1] - m, (int) lo[2] - pad, (int) hi[0] + pad, (int) hi[1] + m, (int) hi[2] + pad};
    }

    /** The time CablePlacer.endAt takes for a click on the face a free end lies against (its support's face), the eye 1.6
     *  blocks out from it; -1 for a pin (no face). */
    static double endAtMs(ServerLevel level, CableRouter.End e) {
        if (e.attach() < 0) return -1;
        int[] d = CableRouter.DV[e.attach()];
        net.minecraft.core.BlockPos pos = new net.minecraft.core.BlockPos((int) Math.floorDiv(e.x() + d[0], 16), (int) Math.floorDiv(e.y() + d[1], 16),
            (int) Math.floorDiv(e.z() + d[2], 16));
        net.minecraft.world.phys.Vec3 hit = new net.minecraft.world.phys.Vec3(e.x() / 16.0, e.y() / 16.0, e.z() / 16.0);
        net.minecraft.world.phys.Vec3 eye = hit.add(-d[0] * 1.6, -d[1] * 1.6, -d[2] * 1.6);
        long t0 = System.nanoTime();
        CablePlacer.endAt(level, pos, net.minecraft.core.Direction.from3DDataValue(e.attach() ^ 1), hit, eye, false, new long[1][], 1);
        return (System.nanoTime() - t0) / 1e6;
    }

    /**
     * `/elnlab placebench NAME`: placements as the preview sees them, on the running world. For each of
     * eln-dumps/NAME.placements.csv's lines (a start, then aims), each aim gets a fresh snapshot round the start and
     * the aim (KitPreview's box) on the server thread, then is routed off it three ways: by the router before
     * (LegacySurfaceRouter), by the router asking the snapshot, and by the router through one RouteCache for the whole
     * placement (observing each snapshot, as KitPreview's worker does). Each at 1500 and 200 ms; two rounds, the first
     * warms the JIT. NAME.placebench.csv: per aim and way, time, expansions, Space queries, error.
     */
    public static String startPlacements(ServerLevel level, String name) {
        if (!name.matches("[A-Za-z0-9_-]+")) return "bad name";
        if (running) return "a bench is running";
        Path dir = level.getServer().getWorldPath(LevelResource.ROOT).resolve("eln-dumps");
        List<List<CableRouter.End>> places = new java.util.ArrayList<>();
        try {
            for (String line : Files.readAllLines(dir.resolve(name + ".placements.csv"))) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] f = line.split(",");
                List<CableRouter.End> l = new java.util.ArrayList<>();
                for (int i = 1; i + 4 < f.length; i += 5)
                    l.add(new CableRouter.End(Long.parseLong(f[i]), Long.parseLong(f[i + 1]), Long.parseLong(f[i + 2]), Integer.parseInt(f[i + 3]), Integer.parseInt(f[i + 4])));
                places.add(l);
            }
        } catch (Exception e) {
            return "no placements: " + e;
        }
        running = true;
        MinecraftServer server = level.getServer();
        RouteKind kind = RouteKind.cable("cable", 2, 1);
        Thread t = new Thread(() -> {
            try (Writer w = Files.newBufferedWriter(dir.resolve(name + ".placebench.csv"))) {
                w.write("rep,place,aim,budget,mode,snap_ms,ms,exp,space_calls,err\n");
                for (int rep = 0; rep < 2; rep++)
                    for (int pi = 0; pi < places.size(); pi++) {
                        List<CableRouter.End> pl = places.get(pi);
                        CableRouter.End a = pl.get(0);
                        for (long budget : new long[]{KitPreview.PREVIEW_BUDGET_MS, PipeRouter.TIME_BUDGET_MS}) {
                            RouteCache cache = new RouteCache();
                            for (int ai = 1; ai < pl.size(); ai++) {
                                CableRouter.End b = pl.get(ai);
                                long[] sn = new long[1];
                                RouteView snap = server.submit(() -> {
                                    long t0 = System.nanoTime();
                                    int[] bx = box(List.of(a, b));
                                    RouteView v = RouteView.snapshot(level, bx[0], bx[1], bx[2], bx[3], bx[4], bx[5]);
                                    sn[0] = System.nanoTime() - t0;
                                    return v;
                                }).join();
                                for (String mode : new String[]{"before", "router", "placement_cache"}) {
                                    RouteLab.Counted cs = new RouteLab.Counted(CablePlacer.space(snap), false);
                                    long t0 = System.nanoTime();
                                    CableRouter.Result r;
                                    if (mode.equals("before")) r = LegacySurfaceRouter.route(cs, kind, a, List.of(), b, budget);
                                    else if (mode.equals("router")) r = SurfaceRouter.route(cs, kind, a, List.of(), b, budget, null, null);
                                    else {
                                        cache.observe(snap);
                                        r = SurfaceRouter.route(cs, kind, a, List.of(), b, budget, cache, null);
                                    }
                                    double ms = (System.nanoTime() - t0) / 1e6;
                                    w.write(String.format(Locale.ROOT, "%d,%d,%d,%d,%s,%.3f,%.3f,%d,%d,%s%n", rep, pi, ai, budget, mode, sn[0] / 1e6, ms, Router.LAST_EXPANSIONS.get(),
                                        cs.calls, r.error == null ? "" : "\"" + r.error + "\""));
                                }
                            }
                        }
                        w.flush();
                    }
            } catch (Exception e) {
                mods.eln.misc.Utils.println("placebench " + name + " failed: " + e);
            } finally {
                running = false;
            }
        }, "eln-placebench");
        t.setDaemon(true);
        t.start();
        return "placebench " + name + ": " + places.size() + " placements started";
    }
}
