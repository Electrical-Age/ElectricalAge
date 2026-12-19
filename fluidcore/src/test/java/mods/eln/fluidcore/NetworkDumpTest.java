package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tests for NetworkDump's snapshot overload and comment-line handling (SpikeCapture). */
class NetworkDumpTest {

    @Test
    void writeWithStartStateMatchesRestoredDumpBitForBit() throws Exception {
        for (String name : new String[]{"plant69", "baughn-boiler-riser"}) {
            double[] dt = new double[1];
            Network net = NetworkDump.read(ReplayTest.resource(name), dt);
            int N = net.nodes.size();
            double[][] m0 = new double[N][];
            double[] u0 = new double[N], h0 = new double[N];
            for (int i = 0; i < N; i++) {
                Network.Node n = net.nodes.get(i);
                m0[i] = n.m.clone();
                u0[i] = n.U;
                h0[i] = n.heat;
            }
            String before = NetworkDump.write(net, dt[0]);
            // Advance the network and mutate heat so m, U and heat all differ from m0/u0/h0
            net.step(dt[0]);
            for (Network.Node n : net.nodes) if (!n.fixed) n.heat += 12345.0;
            String fromOverride = NetworkDump.write(net, dt[0], m0, u0, h0);
            assertEquals(before, fromOverride, name + ": override write matches start state bit-for-bit");
        }
    }

    @Test
    void readIgnoresMetadataCommentLines() throws Exception {
        String raw = ReplayTest.resource("air-pipe-first-steam");
        String wrapped = "# spike v1 ts=2026-12-19T18:35:00Z reason=substep nodes=4 edges=3\n" + raw + "# end\n";
        double[] dtA = new double[1], dtB = new double[1];
        Network a = NetworkDump.read(raw, dtA);
        Network b = NetworkDump.read(wrapped, dtB);
        assertEquals(dtA[0], dtB[0], 0.0);
        assertEquals(NetworkDump.write(a, dtA[0]), NetworkDump.write(b, dtB[0]));
    }
}
