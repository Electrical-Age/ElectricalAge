package mods.eln.sim.fluid;

import mods.eln.fluidcore.Network;
import mods.eln.fluidcore.NetworkDump;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

/**
 * Sampled, bounded asynchronous recorder of fluid-solver spikes and slow steps (board #98).
 * <p>
 * Disabled by default (-Deln.fluidSpikeMaxMb=0, so unit tests and GameTests never touch disk). When enabled on a live
 * server (e.g. -Deln.fluidSpikeMaxMb=2048), CoreStep.finish() checks cheap integer triggers (failure, sub-steps/cut,
 * slow solve, or optional rare steady sampling), applies per-network exponential backoff plus a global rate limit,
 * formats the start state directly from Pending.m0/u0/h0 via NetworkDump.write (no re-flashing), and offers the text
 * to a bounded queue drained by one daemon thread into rolling gzipped shards under fluidcore-spikes/.
 * <p>
 * The server's own recorder (SHARED) also keeps the latest records in memory for bug reports (SpikeRing), with or
 * without the files.
 */
public final class SpikeCapture {
    public enum Reason { FAIL, SUBSTEP, SLOW, STEADY }

    private static final DateTimeFormatter HOUR_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HH", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final long BASE_COOLDOWN_NS = 10_000_000_000L;      // 10 s initial per-(network, reason) cooldown
    private static final long MAX_COOLDOWN_NS = 300_000_000_000L;      // 5 min cap when a plant repeats continuously
    private static final long RESET_QUIET_NS = 600_000_000_000L;       // 10 min quiet resets backoff to 10 s
    private static final long GLOBAL_REFILL_NS = 200_000_000L;         // 5 dumps/s global sustained rate
    private static final int GLOBAL_BURST = 10;
    private static final int QUEUE_CAP = 64;

    /** Shared server-wide recorder configured from -Deln.fluidSpike* system properties. */
    public static final SpikeCapture SHARED = fromProperties();

    private static SpikeCapture fromProperties() {
        long maxMb = Long.getLong("eln.fluidSpikeMaxMb", 0L);
        Path dir = Path.of(System.getProperty("eln.fluidSpikeDir", "fluidcore-spikes"));
        long slowMs = Long.getLong("eln.fluidSpikeSlowMs", 15L);
        int slowIters = Integer.getInteger("eln.fluidSpikeSlowIters", 12);
        int steadyEvery = Integer.getInteger("eln.fluidSpikeSteadyRate", 0);
        long maxBytes = maxMb > 0 ? maxMb * (1L << 20) : 0L;
        long shardBytes = maxBytes > 0 ? Math.max(64L << 10, Math.min(64L << 20, maxBytes / 8)) : 64L << 10;
        SpikeCapture c = new SpikeCapture(dir, maxBytes, shardBytes, slowMs, slowIters, steadyEvery, GLOBAL_BURST, true);
        long ringMb = Long.getLong("eln.fluidRingMb", 8L);
        if (ringMb > 0) c.ring = new SpikeRing(ringMb << 20);
        return c;
    }

    /** Per-CoreStep rate limiter (owned by CoreStep, so rebuilt networks never leak into a static map). */
    static final class Limiter {
        private final long[] lastTriggerNs = new long[Reason.values().length];
        private final long[] nextAllowedNs = new long[Reason.values().length];
        private final long[] backoffNs = new long[Reason.values().length];

        boolean allow(Reason r, long nowNs) {
            int i = r.ordinal();
            // (backoffNs[i] == 0 means never triggered; difference comparisons are safe across nanoTime() wraparound)
            if (backoffNs[i] != 0 && nowNs - nextAllowedNs[i] < 0) return false;
            long b = (backoffNs[i] == 0 || nowNs - lastTriggerNs[i] > RESET_QUIET_NS)
                ? BASE_COOLDOWN_NS
                : Math.min(MAX_COOLDOWN_NS, Math.max(BASE_COOLDOWN_NS, backoffNs[i] * 2));
            lastTriggerNs[i] = nowNs;
            backoffNs[i] = b;
            nextAllowedNs[i] = nowNs + b;
            return true;
        }
    }

    /** The latest records in memory (null: none kept). */
    SpikeRing ring;

    private final Path dir;
    private final long maxBytes;
    private final long shardMaxBytes;
    private final long slowNanos;
    private final int slowIters;
    private final int steadyEvery;
    private final int globalBurst;
    private final boolean installShutdownHook;

    private final ArrayBlockingQueue<String> queue = new ArrayBlockingQueue<>(QUEUE_CAP);
    private final Object lifeLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong written = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong steadyCounter = new AtomicLong();

    // Global token bucket (guarded by lifeLock / synchronized helper)
    private double tokens;
    private long lastRefillNs;
    private boolean refillInit;

    // Lifecycle & writer state (writer guarded by lifeLock; active shard touched only by writer thread or after join)
    private volatile Thread writer;
    private boolean started;
    private Path currentShard;
    private String currentHour = "";
    private OutputStream rawOut;
    private GZIPOutputStream gzOut;
    private long currentShardRawEstimate;
    private int writesSincePrune;
    private int shardSeq;

    SpikeCapture(Path dir, long maxBytes, long shardMaxBytes, long slowMs, int slowIters, int steadyEvery, int globalBurst, boolean installShutdownHook) {
        this.dir = dir;
        this.maxBytes = maxBytes;
        long clampedShard = Math.max(1024, shardMaxBytes);
        this.shardMaxBytes = maxBytes > 0 ? Math.min(clampedShard, Math.max(1024, maxBytes / 2)) : clampedShard;
        this.slowNanos = slowMs * 1_000_000L;
        this.slowIters = slowIters;
        this.steadyEvery = steadyEvery;
        this.globalBurst = Math.max(1, globalBurst);
        this.tokens = this.globalBurst;
        this.installShutdownHook = installShutdownHook;
    }

    public boolean enabled() {
        return maxBytes > 0 && !closed.get();
    }

    /** Is anything kept, in files or in memory? */
    private boolean recording() {
        return enabled() || ring != null;
    }

    /** The latest records in memory, or null if none are kept. */
    public SpikeRing ring() {
        return ring;
    }

    public long written() {
        return written.get();
    }

    public long dropped() {
        return dropped.get();
    }

    /** Picks the highest-priority capture trigger for a completed step, or null if this step isn't interesting. */
    Reason classify(boolean failed, long substeps, boolean cut, long iters, long tookPerTickNs, boolean slept) {
        if (!recording()) return null;
        if (failed) return Reason.FAIL;
        if (slept) return null;
        if (substeps > 0 || cut) return Reason.SUBSTEP;
        if ((slowNanos > 0 && tookPerTickNs >= slowNanos) || (slowIters > 0 && iters >= slowIters)) return Reason.SLOW;
        if (steadyEvery > 0 && steadyCounter.incrementAndGet() % steadyEvery == 0) return Reason.STEADY;
        return null;
    }

    /**
     * Checks triggers and rate limits, formats the start-of-step NetworkDump without re-flashing, and enqueues it
     * non-blockingly for the writer thread. Defensive: telemetry errors never escape onto the server tick thread.
     */
    void maybeRecord(Limiter limiter, long topoHash, Network net, double dt, double[][] m0, double[] u0, double[] h0,
                     boolean failed, long substeps, boolean cut, long iters, long tookNs, long chordSteps, long chordRejects,
                     boolean background, int span, boolean slept) {
        maybeRecord(limiter, topoHash, net, dt, m0, u0, h0, failed, substeps, cut, iters, tookNs, chordSteps, chordRejects,
            background, span, slept, () -> SpikeRing.Place.NOWHERE);
    }

    /** The same, with where the network is (asked only for a step that is recorded). */
    void maybeRecord(Limiter limiter, long topoHash, Network net, double dt, double[][] m0, double[] u0, double[] h0,
                     boolean failed, long substeps, boolean cut, long iters, long tookNs, long chordSteps, long chordRejects,
                     boolean background, int span, boolean slept, java.util.function.Supplier<SpikeRing.Place> place) {
        if (!recording()) return;
        try {
            Reason reason = classify(failed, substeps, cut, iters, tookNs / Math.max(1, span), slept);
            if (reason == null) return;
            long now = System.nanoTime();
            if (!hasGlobalToken(now)) {
                dropped.incrementAndGet();
                return;
            }
            if (limiter != null && !limiter.allow(reason, now)) return;
            if (!takeGlobalToken(now)) {
                dropped.incrementAndGet();
                return;
            }
            String header = String.format(Locale.ROOT,
                "# spike v1 ts=%s reason=%s topo=%016x nodes=%d edges=%d dt=%.6g iters=%d subs=%d cut=%d took_ms=%.2f chord=%d chord_rej=%d bg=%s span=%d\n",
                Instant.now().toString(), reason.name().toLowerCase(Locale.ROOT), topoHash,
                net.nodes.size(), net.edges.size(), dt, iters, substeps, cut ? 1 : 0, tookNs / 1e6,
                chordSteps, chordRejects, background, span);
            String body = NetworkDump.write(net, dt, m0, u0, h0);
            String record = header + body + "# end\n";
            if (ring != null) ring.add(new SpikeRing.Entry(System.currentTimeMillis(), topoHash, place.get(), record));
            if (enabled()) enqueue(record);
        } catch (RuntimeException e) {
            dropped.incrementAndGet();
        }
    }

    private synchronized boolean hasGlobalToken(long nowNs) {
        refillTokens(nowNs);
        return tokens >= 1.0;
    }

    private synchronized boolean takeGlobalToken(long nowNs) {
        refillTokens(nowNs);
        if (tokens < 1.0) return false;
        tokens -= 1.0;
        return true;
    }

    private void refillTokens(long nowNs) {
        if (!refillInit) {
            refillInit = true;
            lastRefillNs = nowNs;
            return;
        }
        long elapsed = nowNs - lastRefillNs;
        if (elapsed > 0) {
            tokens = Math.min(globalBurst, tokens + elapsed / (double) GLOBAL_REFILL_NS);
            lastRefillNs = nowNs;
        }
    }

    private void enqueue(String record) {
        synchronized (lifeLock) {
            if (closed.get()) {
                dropped.incrementAndGet();
                return;
            }
            if (!started) {
                started = true;
                Thread t = new Thread(this::runWriter, "EA-Fluid-SpikeWriter");
                t.setDaemon(true);
                writer = t;
                t.start();
                if (installShutdownHook) {
                    try {
                        Runtime.getRuntime().addShutdownHook(new Thread(this::flushAndClose, "EA-Fluid-SpikeShutdown"));
                    } catch (IllegalStateException ignored) {
                        // JVM shutdown already in progress; daemon thread drains what it can
                    }
                }
            }
            if (!queue.offer(record)) dropped.incrementAndGet();
        }
    }

    private void runWriter() {
        try {
            while (!closed.get() || !queue.isEmpty()) {
                String rec = queue.poll(250, TimeUnit.MILLISECONDS);
                if (rec == null) continue;
                writeRecord(rec);
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            closeActiveShard();
        }
    }

    private void writeRecord(String record) {
        try {
            String hour = HOUR_FMT.format(Instant.now());
            if (gzOut == null || !hour.equals(currentHour) || currentShardSize() >= shardMaxBytes) {
                rotateShard(hour);
            }
            byte[] bytes = record.getBytes(StandardCharsets.UTF_8);
            gzOut.write(bytes);
            // syncFlush=true flushes a readable deflate block so a server crash keeps every completed record
            gzOut.flush();
            currentShardRawEstimate += bytes.length;
            written.incrementAndGet();
            if (++writesSincePrune >= 64) {
                writesSincePrune = 0;
                pruneOldShards();
            }
        } catch (IOException e) {
            dropped.incrementAndGet();
            closeActiveShard();
        }
    }

    private long currentShardSize() {
        if (currentShard == null) return 0;
        try {
            return Files.size(currentShard);
        } catch (IOException e) {
            return currentShardRawEstimate / 3;
        }
    }

    private void rotateShard(String hour) throws IOException {
        closeActiveShard();
        Files.createDirectories(dir);
        pruneOldShards();
        if (!hour.equals(currentHour)) {
            currentHour = hour;
            shardSeq = maxExistingSeq(hour);
        }
        Path target;
        do {
            shardSeq++;
            target = dir.resolve(String.format(Locale.ROOT, "spikes-%s-%06d.nd.gz", hour, shardSeq));
        } while (Files.exists(target));
        currentShard = target;
        rawOut = new BufferedOutputStream(Files.newOutputStream(target), 16384);
        gzOut = new GZIPOutputStream(rawOut, 8192, true);
        currentShardRawEstimate = 0;
    }

    /** Highest numeric sequence already on disk for this UTC hour (0 if none), so same-hour restarts stay monotonic. */
    private int maxExistingSeq(String hour) {
        String prefix = "spikes-" + hour + "-";
        int max = 0;
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.toList()) {
                String name = p.getFileName().toString();
                if (!name.startsWith(prefix) || !name.endsWith(".nd.gz")) continue;
                int seq = parseSeq(name);
                if (seq > max) max = seq;
            }
        } catch (IOException ignored) {
        }
        return max;
    }

    private static String parseHour(String name) {
        // spikes-YYYYMMDD-HH-NNNNNN.nd.gz
        int lastDash = name.lastIndexOf('-');
        return lastDash > 7 ? name.substring(7, lastDash) : "";
    }

    private static int parseSeq(String name) {
        int lastDash = name.lastIndexOf('-');
        int dot = name.indexOf(".nd.gz");
        if (lastDash < 0 || dot <= lastDash + 1) return 0;
        try {
            return Integer.parseInt(name.substring(lastDash + 1, dot));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final Comparator<Path> SHARD_ORDER = Comparator
        .comparing((Path p) -> parseHour(p.getFileName().toString()))
        .thenComparingInt(p -> parseSeq(p.getFileName().toString()))
        .thenComparing(p -> p.getFileName().toString());

    private void pruneOldShards() {
        if (maxBytes <= 0 || !Files.isDirectory(dir)) return;
        List<Path> shards = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> p.getFileName().toString().startsWith("spikes-") && p.getFileName().toString().endsWith(".nd.gz"))
                .forEach(shards::add);
        } catch (IOException ignored) {
            return;
        }
        shards.sort(SHARD_ORDER);
        long total = 0;
        for (Path p : shards) total += sizeOf(p);
        int idx = 0;
        while (total > maxBytes && idx < shards.size()) {
            Path victim = shards.get(idx++);
            if (victim.equals(currentShard)) continue;
            long sz = sizeOf(victim);
            try {
                if (Files.deleteIfExists(victim)) total -= sz;
            } catch (IOException ignored) {
                // leave it for the next pass
            }
        }
    }

    private static long sizeOf(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }

    private void closeActiveShard() {
        if (gzOut != null) {
            try {
                gzOut.close();
            } catch (IOException ignored) {
            }
            gzOut = null;
            rawOut = null;
        } else if (rawOut != null) {
            try {
                rawOut.close();
            } catch (IOException ignored) {
            }
            rawOut = null;
        }
        currentShard = null;
        currentShardRawEstimate = 0;
    }

    /** Drains queued records and closes the active gzip shard cleanly (shutdown hook and tests). */
    void flushAndClose() {
        Thread t;
        synchronized (lifeLock) {
            if (!closed.compareAndSet(false, true)) return;
            t = writer;
        }
        if (t != null) {
            try {
                t.join(5000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        } else {
            closeActiveShard();
        }
    }

    /**
     * Order-invariant, ULP-insensitive structural topology hash (2 rounds of 1-WL color refinement over quantised
     * geometry and edge kinds; no world coordinates or dynamic contents) so the same plant hashes identically across
     * chunk-load permutations and server restarts for leak-free train/holdback splitting.
     */
    static long topologyHash(Network net) {
        int n = net.nodes.size();
        long[] color = new long[n];
        java.util.Map<Network.Node, Integer> idx = new java.util.IdentityHashMap<>(n * 2);
        for (int i = 0; i < n; i++) {
            Network.Node nd = net.nodes.get(i);
            idx.put(nd, i);
            long c = 0x9E3779B97F4A7C15L;
            c = mix(c ^ quantLog(nd.V));
            c = mix(c ^ quantLog(nd.H));
            c = mix(c ^ (nd.fixed ? 1L : 0L) ^ ((long) nd.m.length << 4));
            color[i] = c;
        }
        int m = net.edges.size();
        int[] ea = new int[m], eb = new int[m];
        long[] eTagA = new long[m], eTagB = new long[m];
        for (int k = 0; k < m; k++) {
            Network.Edge e = net.edges.get(k);
            Integer ia = idx.get(e.a), ib = idx.get(e.b);
            ea[k] = ia == null ? -1 : ia;
            eb[k] = ib == null ? -1 : ib;
            boolean symmetric = e.kind == Network.Kind.PIPE && e.exchange == 0 && !e.gasOnly;
            long qFa = Math.round(e.fa * 1000.0), qFb = Math.round(e.fb * 1000.0), qDz = Math.round(e.dz * 1000.0);
            long base = mix(0x517CC1B727220A95L ^ e.kind.ordinal() ^ (e.gasOnly ? 0x100L : 0L) ^ (e.exchange > 0 ? 0x200L : 0L));
            eTagA[k] = mix(mix(mix(base ^ qFa) ^ qFb) ^ qDz) ^ (symmetric ? 0L : 0xA0761D6478BD642FL);
            eTagB[k] = mix(mix(mix(base ^ qFb) ^ qFa) ^ (-qDz)) ^ (symmetric ? 0L : 0xE7037ED1A0B428DBL);
        }
        long[] sum = new long[n], xor = new long[n];
        for (int round = 0; round < 2; round++) {
            java.util.Arrays.fill(sum, 0);
            java.util.Arrays.fill(xor, 0);
            for (int k = 0; k < m; k++) {
                int a = ea[k], b = eb[k];
                if (a < 0 || b < 0) continue;
                long msgToA = mix(color[b] ^ eTagA[k]);
                long msgToB = mix(color[a] ^ eTagB[k]);
                sum[a] += msgToA;
                xor[a] ^= msgToA;
                sum[b] += msgToB;
                xor[b] ^= msgToB;
            }
            for (int i = 0; i < n; i++) color[i] = mix(color[i] ^ mix(sum[i]) ^ mix(xor[i] + 0x9E3779B97F4A7C15L));
        }
        long accSum = 0, accXor = 0;
        for (long c : color) {
            accSum += c;
            accXor ^= mix(c + 1);
        }
        return mix(mix(n ^ ((long) m << 32)) ^ mix(accSum) ^ mix(accXor));
    }

    /** Quantises a positive physical quantity in log10 space (~0.2 % bins) to ignore 1-ULP summation drift across restarts. */
    private static long quantLog(double x) {
        if (!(x > 0) || !Double.isFinite(x)) return Long.MIN_VALUE;
        return Math.round(Math.log10(x) * 1000.0);
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
