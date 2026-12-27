package mods.eln.fluidcore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A network written out as text and read back, to replay a step that failed in the game in a test. Doubles go out
 * as their exact bits (hex), so the replay starts from the same state.
 * <pre>
 * dt BITS
 * species wa                                   (water and air, the fast path) or, per species:
 * species KEY GROUP KIND rho cpL cpV M tb lb
 * node V z H fixed U heat m0 m1 ... [w wallUA wallT]
 * edge a b fa fb g kind boost exchange conductance [gBack [qMax h0 speed eta [band [nozzle open drop [gas [setPa relief [gasOnly [anyPhase
 *     [rate phase minPa maxPa n supply0 .. supply(n-1) [openG]]]]]]]]]]       (n = 0: no supply)
 * </pre>
 */
public final class NetworkDump {
    private NetworkDump() {
    }

    public static String write(Network net, double dt) {
        return write(net, dt, null, null, null);
    }

    /**
     * Same replayable dump, taking each node's masses, energy and heat from m0/u0/h0 (in net.nodes order) when
     * non-null instead of reading the nodes' current state. Lets CoreStep dump a step's start state after the step
     * without restoring and re-flashing every node on the server thread.
     */
    public static String write(Network net, double dt, double[][] m0, double[] u0, double[] h0) {
        int nNodes = net.nodes.size();
        if (m0 != null && m0.length != nNodes || u0 != null && u0.length != nNodes || h0 != null && h0.length != nNodes)
            throw new IllegalArgumentException("snapshot array length must match net.nodes.size() (" + nNodes + ")");
        StringBuilder s = new StringBuilder();
        s.append("dt ").append(h(dt)).append('\n');
        Species[] sp = net.nodes.isEmpty() ? null : net.nodes.get(0).species;
        if (sp == null) s.append("species wa\n");
        else for (Species x : sp)
            s.append(String.format(Locale.ROOT, "species %s %s %s %s %s %s %s %s %s\n", x.key, x.group, x.kind, h(x.rho), h(x.cpL), h(x.cpV),
                h(x.molarMass), h(x.tb), h(x.lb)));
        java.util.Map<Network.Node, Integer> idx = new java.util.IdentityHashMap<>();
        for (int i = 0; i < nNodes; i++) {
            Network.Node n = net.nodes.get(i);
            idx.put(n, i);
            double u = u0 != null ? u0[i] : n.U;
            double heat = h0 != null ? h0[i] : n.heat;
            double[] ms = m0 != null ? m0[i] : n.m;
            s.append("node ").append(h(n.V)).append(' ').append(h(n.z)).append(' ').append(h(n.H)).append(' ').append(n.fixed)
                .append(' ').append(h(u)).append(' ').append(h(heat));
            for (double m : ms) s.append(' ').append(h(m));
            if (n.wallUA != 0) s.append(" w ").append(h(n.wallUA)).append(' ').append(h(n.wallT));
            s.append('\n');
        }
        for (Network.Edge e : net.edges) {
            s.append("edge ").append(idx.get(e.a)).append(' ').append(idx.get(e.b)).append(' ').append(h(e.fa)).append(' ').append(h(e.fb))
                .append(' ').append(h(e.g)).append(' ').append(e.kind).append(' ').append(h(e.boost)).append(' ').append(h(e.exchange))
                .append(' ').append(h(e.conductance)).append(' ').append(h(e.gBack)).append(' ').append(h(e.qMax)).append(' ').append(h(e.h0))
                .append(' ').append(h(e.speed)).append(' ').append(h(e.eta)).append(' ').append(h(e.band))
                .append(' ').append(h(e.nozzle)).append(' ').append(h(e.open)).append(' ').append(h(e.drop)).append(' ').append(e.gas).append(' ').append(h(e.setPa)).append(' ').append(e.relief).append(' ').append(e.gasOnly).append(' ').append(e.anyPhase);
            // (a FLOW edge's fields, on every edge; old dumps, without them, read as none)
            s.append(' ').append(h(e.rate)).append(' ').append(e.phase).append(' ').append(h(e.minPa)).append(' ').append(h(e.maxPa))
                .append(' ').append(e.supply == null ? 0 : e.supply.length);
            if (e.supply != null) for (double x : e.supply) s.append(' ').append(h(x));
            s.append(' ').append(h(e.openG)).append('\n');
        }
        return s.toString();
    }

    /** The network a single dump holds (split multi-record .nd.gz files on "# end" first); its step length goes into dt[0]. */
    public static Network read(String text, double[] dt) {
        Network net = new Network();
        List<Species> sp = new ArrayList<>();
        boolean wa = false;
        List<Network.Node> nodes = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] w = line.trim().split(" ");
            switch (w[0]) {
                case "dt" -> dt[0] = d(w[1]);
                case "species" -> {
                    if (w[1].equals("wa")) wa = true;
                    else if (w[1].equals(Species.WATER.key)) sp.add(Species.WATER);
                    else if (w[1].equals(Species.AIR.key)) sp.add(Species.AIR);
                    else {
                        Species.Kind k = Species.Kind.valueOf(w[3]);
                        sp.add(switch (k) {
                            case CURVE -> Species.curve(w[1], w[2], d(w[4]), d(w[5]), d(w[6]), d(w[7]), d(w[8]), d(w[9]));
                            case NONE -> Species.none(w[1], w[2], d(w[4]), d(w[5]), d(w[7]));
                            case GAS -> Species.gas(w[1], d(w[6]), d(w[7]));
                            case WATER -> Species.WATER;
                        });
                    }
                }
                case "node" -> {
                    Network.Node n = new Network.Node(d(w[1]), d(w[2]), d(w[3]), Boolean.parseBoolean(w[4]), wa ? null : sp.toArray(new Species[0]));
                    n.U = d(w[5]);
                    n.heat = d(w[6]);
                    for (int j = 0; j < n.m.length; j++) n.m[j] = d(w[7 + j]);
                    if (w.length > 7 + n.m.length + 2 && w[7 + n.m.length].equals("w")) {
                        n.wallUA = d(w[8 + n.m.length]);
                        n.wallT = d(w[9 + n.m.length]);
                    }
                    n.update();
                    nodes.add(net.add(n));
                }
                case "edge" -> {
                    Network.Edge e = net.connect(nodes.get(Integer.parseInt(w[1])), d(w[3]), nodes.get(Integer.parseInt(w[2])), d(w[4]), d(w[5]));
                    e.kind = Network.Kind.valueOf(w[6]);
                    e.boost = d(w[7]);
                    e.exchange = d(w[8]);
                    e.conductance = d(w[9]);
                    if (w.length > 10) e.gBack = d(w[10]);
                    if (w.length > 14) {
                        e.qMax = d(w[11]);
                        e.h0 = d(w[12]);
                        e.speed = d(w[13]);
                        e.eta = d(w[14]);
                    }
                    if (w.length > 15) e.band = d(w[15]);
                    if (w.length > 18) {
                        e.nozzle = d(w[16]);
                        e.open = d(w[17]);
                        e.drop = d(w[18]);
                    }
                    if (w.length > 19) e.gas = Boolean.parseBoolean(w[19]);
                    if (w.length > 21) {
                        e.setPa = d(w[20]);
                        e.relief = Boolean.parseBoolean(w[21]);
                    }
                    if (w.length > 22) e.gasOnly = Boolean.parseBoolean(w[22]);
                    if (w.length > 23) e.anyPhase = Boolean.parseBoolean(w[23]);
                    if (w.length > 28) {
                        e.rate = d(w[24]);
                        e.phase = Network.Phase.valueOf(w[25]);
                        e.minPa = d(w[26]);
                        e.maxPa = d(w[27]);
                        int n = Integer.parseInt(w[28]);
                        if (n > 0) {
                            e.supply = new double[n];
                            for (int j = 0; j < n; j++) e.supply[j] = d(w[29 + j]);
                        }
                        if (w.length > 29 + n) e.openG = d(w[29 + n]);
                    }
                }
                default -> {
                }
            }
        }
        return net;
    }

    private static String h(double x) {
        return Double.toHexString(x);
    }

    private static double d(String s) {
        return Double.parseDouble(s);
    }
}
