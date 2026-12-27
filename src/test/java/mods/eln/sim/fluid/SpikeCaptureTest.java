package mods.eln.sim.fluid;

import mods.eln.fluidcore.Network;
import mods.eln.fluidcore.NetworkDump;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpikeCaptureTest {

    private static List<String> readAllBlocks(Path dir) throws Exception {
        List<Path> shards;
        try (Stream<Path> s = Files.list(dir)) {
            shards = s.filter(p -> p.getFileName().toString().endsWith(".nd.gz")).sorted().toList();
        }
        List<String> blocks = new ArrayList<>();
        for (Path p : shards) {
            String text;
            try (InputStream in = new GZIPInputStream(Files.newInputStream(p))) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                in.transferTo(baos);
                text = baos.toString(StandardCharsets.UTF_8);
            }
            StringBuilder cur = new StringBuilder();
            for (String line : text.split("\n")) {
                if (line.equals("# end")) {
                    blocks.add(cur.toString());
                    cur.setLength(0);
                } else {
                    cur.append(line).append('\n');
                }
            }
        }
        return blocks;
    }

    private static Network makeChain(int n) {
        Network net = new Network();
        Network.Node[] ns = new Network.Node[n];
        for (int i = 0; i < n; i++) {
            ns[i] = net.add(new Network.Node(0.05, 0, 1.0, false).fill(10 + i * 0.13, 0.05 + i * 0.001, 320 + i * 1.7));
            if (i > 0) net.connect(ns[i - 1], 0.5, ns[i], 0.5, 1e-6);
        }
        return net;
    }

    @Test
    void disabledByDefaultCreatesNothing(@TempDir Path dir) {
        Path out = dir.resolve("spikes");
        SpikeCapture cap = new SpikeCapture(out, 0, 65536, 15, 12, 0, 10, false);
        assertFalse(cap.enabled());
        assertNull(cap.classify(true, 10, true, 50, 100_000_000L, false));
        cap.flushAndClose();
        assertFalse(Files.exists(out), "disabled capture must not create directory");
    }

    @Test
    void triggerClassificationPriorityAndSleepFilter(@TempDir Path dir) {
        SpikeCapture cap = new SpikeCapture(dir, 1L << 20, 65536, 15, 12, 2, 10, false);
        assertEquals(SpikeCapture.Reason.FAIL, cap.classify(true, 5, true, 20, 50_000_000L, false));
        assertEquals(SpikeCapture.Reason.FAIL, cap.classify(true, 0, false, 0, 0L, true), "failures still record even if slept flag set");
        assertEquals(SpikeCapture.Reason.SUBSTEP, cap.classify(false, 1, false, 20, 50_000_000L, false));
        assertEquals(SpikeCapture.Reason.SUBSTEP, cap.classify(false, 0, true, 1, 1_000_000L, false), "cut-short steps count as SUBSTEP");
        assertEquals(SpikeCapture.Reason.SLOW, cap.classify(false, 0, false, 12, 1_000_000L, false));
        assertEquals(SpikeCapture.Reason.SLOW, cap.classify(false, 0, false, 3, 15_000_000L, false));
        assertNull(cap.classify(false, 0, false, 3, 100_000_000L, true), "sleeping steps ignore GC-pause slowness");
        assertNull(cap.classify(false, 0, false, 3, 1_000_000L, true), "sleeping steps skip steady sampling");
        assertNull(cap.classify(false, 0, false, 3, 1_000_000L, false), "first steady step skipped (rate=2)");
        assertEquals(SpikeCapture.Reason.STEADY, cap.classify(false, 0, false, 3, 1_000_000L, false), "second steady step sampled");
        cap.flushAndClose();
    }

    @Test
    void perNetworkExponentialBackoffAndReset() {
        SpikeCapture.Limiter lim = new SpikeCapture.Limiter();
        long t = 1_000_000_000L;
        assertTrue(lim.allow(SpikeCapture.Reason.SUBSTEP, t));
        // Blocked within 10 s initial cooldown
        assertFalse(lim.allow(SpikeCapture.Reason.SUBSTEP, t + 5_000_000_000L));
        // Separate reason is independent
        assertTrue(lim.allow(SpikeCapture.Reason.SLOW, t + 5_000_000_000L));
        // Allowed at 10 s; next backoff doubles to 20 s
        assertTrue(lim.allow(SpikeCapture.Reason.SUBSTEP, t + 10_000_000_000L));
        assertFalse(lim.allow(SpikeCapture.Reason.SUBSTEP, t + 25_000_000_000L));
        assertTrue(lim.allow(SpikeCapture.Reason.SUBSTEP, t + 30_000_000_000L));
        // Quiet for > 10 min resets backoff back to 10 s
        long quiet = t + 700_000_000_000L;
        assertTrue(lim.allow(SpikeCapture.Reason.SUBSTEP, quiet));
        assertTrue(lim.allow(SpikeCapture.Reason.SUBSTEP, quiet + 10_000_000_000L));
    }

    @Test
    void coreStepCapturesReplayableStartState(@TempDir Path dir) throws Exception {
        SpikeCapture prev = CoreStep.spikeCapture;
        SpikeCapture cap = new SpikeCapture(dir, 65_536, 16_384, 0, 1, 0, 10, false);
        try {
            CoreStep.spikeCapture = cap;
            FluidNetwork fn = new FluidNetwork();
            FluidNode a = fn.add(new FluidNode(0.05, 0, 1.0, false));
            FluidNode b = fn.add(new FluidNode(0.05, 0, 1.0, false));
            a.fill(20, 0.04, 420);
            b.fill(5, 0.05, 300);
            fn.connect(a, 0.5, b, 0.5, 1e-6);

            double aWater0 = a.mWater, aEnergy0 = a.energy;
            fn.step(0.05);
            double aWater1 = a.mWater, aEnergy1 = a.energy;
            assertNotEquals(aWater0, aWater1, 1e-9, "step must actually change state so start vs end is distinct");
            cap.flushAndClose();

            assertEquals(1, cap.written(), "one spike written");
            List<String> blocks = readAllBlocks(dir);
            assertEquals(1, blocks.size(), "one readable gzipped spike block");
            String first = blocks.get(0);
            assertTrue(first.startsWith("# spike v1 "), "metadata header present: " + first.split("\n")[0]);
            assertTrue(first.contains("reason="), "reason tag present");
            assertTrue(first.contains("topo="), "topo hash present");
            assertTrue(first.contains("cut="), "cut tag present");

            // Replay the captured start-state block directly through NetworkDump.read() and verify step matches
            double[] dt = new double[1];
            Network replayed = NetworkDump.read(first, dt);
            assertEquals(0.05, dt[0], 1e-12);
            assertEquals(2, replayed.nodes.size());
            assertEquals(aWater0, replayed.nodes.get(0).mw(), 1e-12, "start-of-step water mass preserved");
            assertEquals(aEnergy0, replayed.nodes.get(0).U, 1e-9, "start-of-step energy preserved");
            replayed.step(dt[0]);
            assertEquals(0, replayed.stats.failures, "replayed start state solves");
            assertEquals(aWater1, replayed.nodes.get(0).mw(), 1e-9, "replayed end water matches live step");
            assertEquals(aEnergy1, replayed.nodes.get(0).U, 1e-4, "replayed end energy matches live step");
        } finally {
            CoreStep.spikeCapture = prev;
            cap.flushAndClose();
        }
    }

    @Test
    void shardRotationAndDiskCapPruning(@TempDir Path dir) throws Exception {
        // 1.5 KB shards and 4 KB cap: writing 25 varied records forces multiple rotations and prunes oldest shards
        SpikeCapture cap = new SpikeCapture(dir, 4_096, 1_536, 0, 0, 1, 64, false);
        Network net = makeChain(25);
        double[][] m0 = new double[25][];
        double[] u0 = new double[25], h0 = new double[25];
        for (int i = 0; i < 25; i++) {
            m0[i] = net.nodes.get(i).m.clone();
            u0[i] = net.nodes.get(i).U;
        }
        long topo = SpikeCapture.topologyHash(net);
        for (int i = 0; i < 25; i++) {
            m0[i % 25][0] += 0.017 * (i + 1);
            u0[i % 25] += 1234.5 * (i + 1);
            cap.maybeRecord(null, topo, net, 0.05, m0, u0, h0, false, 2, false, 15, 20_000_000L, 0, 0, false, 1, false);
        }
        cap.flushAndClose();
        assertEquals(25, cap.written());
        List<Path> shards;
        try (Stream<Path> s = Files.list(dir)) {
            shards = s.filter(p -> p.getFileName().toString().endsWith(".nd.gz")).sorted().toList();
        }
        assertTrue(shards.size() >= 2, "rotated into multiple shards: " + shards.size());
        long totalBytes = 0;
        for (Path p : shards) totalBytes += Files.size(p);
        assertTrue(totalBytes <= 4_096 + 2_048, "disk cap enforced (total=" + totalBytes + " bytes)");
        List<String> blocks = readAllBlocks(dir);
        assertFalse(blocks.isEmpty());
        assertTrue(blocks.size() < 25, "oldest shard was pruned (kept " + blocks.size() + " of 25)");
        for (String b : blocks) {
            double[] dt = new double[1];
            Network r = NetworkDump.read(b, dt);
            assertEquals(25, r.nodes.size());
        }
    }

    @Test
    void sameHourRestartContinuesSequenceAndPrunesOldest(@TempDir Path dir) throws Exception {
        String hour = DateTimeFormatter.ofPattern("yyyyMMdd-HH", Locale.ROOT)
            .withZone(ZoneOffset.UTC).format(Instant.now());
        // Simulate an earlier server run in the same UTC hour that reached shard 000003
        Path prior = dir.resolve("spikes-" + hour + "-000003.nd.gz");
        // (it and one full new shard are over the cap, whatever a record compresses to: pruned at the first rotation)
        Files.write(prior, new byte[2_600]);

        // Cap 4 KB, shard 1.5 KB: new run must start at 000004 (not 000001) and prune 000003 first
        SpikeCapture cap = new SpikeCapture(dir, 4_096, 1_536, 0, 0, 1, 64, false);
        Network net = makeChain(25);
        double[][] m0 = new double[25][];
        double[] u0 = new double[25], h0 = new double[25];
        for (int i = 0; i < 25; i++) {
            m0[i] = net.nodes.get(i).m.clone();
            u0[i] = net.nodes.get(i).U;
        }
        long topo = SpikeCapture.topologyHash(net);
        for (int i = 0; i < 12; i++) {
            m0[i % 25][0] += 0.031 * (i + 1);
            u0[i % 25] += 2345.0 * (i + 1);
            cap.maybeRecord(null, topo, net, 0.05, m0, u0, h0, false, 1, false, 10, 10_000_000L, 0, 0, false, 1, false);
        }
        cap.flushAndClose();

        assertFalse(Files.exists(prior), "older pre-restart shard 000003 must be pruned before newer shards");
        List<String> names;
        try (Stream<Path> s = Files.list(dir)) {
            names = s.map(p -> p.getFileName().toString()).sorted().toList();
        }
        assertFalse(names.isEmpty(), "new shards remain");
        for (String name : names) {
            if (name.startsWith("spikes-" + hour + "-")) {
                int seq = Integer.parseInt(name.substring(name.lastIndexOf('-') + 1, name.indexOf(".nd.gz")));
                assertTrue(seq >= 4, "same-hour restart sequence must continue past 3, got " + name);
            }
        }
    }

    @Test
    void topologyHashIsOrderAndUlpInvariant() {
        Network a = new Network();
        Network.Node a0 = a.add(new Network.Node(0.05, 0.0, 1.0, false));
        Network.Node a1 = a.add(new Network.Node(0.20, 1.5, 2.0, false));
        Network.Node a2 = a.add(new Network.Node(1.00, 1.5, 1.0, true));
        a.connect(a0, 0.25, a1, 0.75, 1e-6);
        Network.Edge aCheck = a.connect(a1, 0.5, a2, 0.5, 1e-6);
        aCheck.kind = Network.Kind.CHECK;

        // Same plant with reversed node order, reversed edge order, flipped undirected pipe, and 1e-12 ULP noise
        Network b = new Network();
        Network.Node b2 = b.add(new Network.Node(1.00 * (1.0 + 1e-12), 1.5, 1.0, true));
        Network.Node b1 = b.add(new Network.Node(0.20 * (1.0 - 1e-12), 1.5, 2.0 * (1.0 + 1e-12), false));
        Network.Node b0 = b.add(new Network.Node(0.05 * (1.0 + 1e-12), 0.0, 1.0, false));
        Network.Edge bCheck = b.connect(b1, 0.5, b2, 0.5, 1e-6);
        bCheck.kind = Network.Kind.CHECK;
        b.connect(b1, 0.75, b0, 0.25, 1e-6);

        assertEquals(SpikeCapture.topologyHash(a), SpikeCapture.topologyHash(b),
            "permuted node/edge order, flipped undirected pipe, and 1e-12 ULP drift must hash identically");

        // Flipping a directed CHECK valve must change the hash
        Network c = new Network();
        Network.Node c0 = c.add(new Network.Node(0.05, 0.0, 1.0, false));
        Network.Node c1 = c.add(new Network.Node(0.20, 1.5, 2.0, false));
        Network.Node c2 = c.add(new Network.Node(1.00, 1.5, 1.0, true));
        c.connect(c0, 0.25, c1, 0.75, 1e-6);
        Network.Edge cCheck = c.connect(c2, 0.5, c1, 0.5, 1e-6);
        cCheck.kind = Network.Kind.CHECK;

        assertNotEquals(SpikeCapture.topologyHash(a), SpikeCapture.topologyHash(c),
            "reversing a directed CHECK edge must produce a distinct hash");
    }

    @Test
    void globalThrottleCountsDropsAndCloseIsIdempotent(@TempDir Path dir) {
        SpikeCapture cap = new SpikeCapture(dir, 65_536, 16_384, 0, 0, 1, 2, false);
        Network net = makeChain(3);
        double[][] m0 = new double[3][];
        double[] u0 = new double[3], h0 = new double[3];
        for (int i = 0; i < 3; i++) {
            m0[i] = net.nodes.get(i).m.clone();
            u0[i] = net.nodes.get(i).U;
        }
        long topo = SpikeCapture.topologyHash(net);
        for (int i = 0; i < 6; i++) {
            cap.maybeRecord(null, topo, net, 0.05, m0, u0, h0, false, 1, false, 10, 10_000_000L, 0, 0, false, 1, false);
        }
        cap.flushAndClose();
        long writtenAfterFirstClose = cap.written();
        assertTrue(writtenAfterFirstClose >= 1 && writtenAfterFirstClose <= 3, "burst=2 limits rapid writes: " + writtenAfterFirstClose);
        assertTrue(cap.dropped() >= 3, "excess rapid writes counted as dropped: " + cap.dropped());

        // Second close and post-close calls are safe no-ops
        cap.flushAndClose();
        cap.maybeRecord(null, topo, net, 0.05, m0, u0, h0, true, 5, true, 20, 50_000_000L, 0, 0, false, 1, false);
        assertEquals(writtenAfterFirstClose, cap.written(), "post-close calls must not write");
    }
}
