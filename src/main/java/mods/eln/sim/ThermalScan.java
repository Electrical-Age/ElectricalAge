package mods.eln.sim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A stability report on one thermal list (/elnlab thermalscan, #760). The thermal step is explicit Euler, stable while
 * dt * lambda_max(C^-1 L) <= 2. Per list: the degree histogram, each load's own step k = dt sum_j g_ij / C (loads with
 * k over 1 are listed with their neighbours), and dt * lambda_max (power iteration on C^-1/2 L C^-1/2) of every network
 * holding such a load (with the loss through Rp). Simulator.thermalStep splits a step by its own, cheaper bound;
 * Simulator.thermalScan adds the substeps it takes now. Positions come from the namer; the report is for the server log.
 */
final class ThermalScan {
    private ThermalScan() {
    }

    /** Networks at or over this dt * lambda_max are listed one by one. */
    static final double LIST_FROM = 1.5;

    static void scan(List<String> out, String name, double dt, List<ThermalLoad> loads, List<ThermalConnection> cons, Function<ThermalLoad, String> namer) {
        Map<ThermalLoad, Integer> idx = new IdentityHashMap<>();
        for (ThermalLoad l : loads) idx.put(l, idx.size());
        int n = loads.size();
        List<List<double[]>> adj = new ArrayList<>();
        for (int i = 0; i < n; i++) adj.add(new ArrayList<>());
        double[] g = new double[n];
        int[] deg = new int[n];
        int stray = 0;
        for (ThermalConnection c : cons) {
            Integer a = idx.get(c.L1), b = idx.get(c.L2);
            if (a == null || b == null) {
                stray++;
                continue;
            }
            double gg = 1 / (c.L1.Rs + c.L2.Rs);
            adj.get(a).add(new double[]{b, gg});
            adj.get(b).add(new double[]{a, gg});
            g[a] += gg;
            g[b] += gg;
            deg[a]++;
            deg[b]++;
        }
        int[] hist = new int[12];
        int over1 = 0, maxDeg = 0;
        double kmax = 0;
        for (int i = 0; i < n; i++) {
            hist[Math.min(11, deg[i])]++;
            maxDeg = Math.max(maxDeg, deg[i]);
            ThermalLoad l = loads.get(i);
            double k = dt * g[i] / l.C;
            kmax = Math.max(kmax, k);
            if (k <= 1) continue;
            over1++;
            StringBuilder nb = new StringBuilder();
            for (double[] e : adj.get(i)) {
                ThermalLoad o = loads.get((int) e[0]);
                nb.append(" | ").append(namer.apply(o)).append(String.format(" (C %.3g Rs %.3g)", o.C, o.Rs));
            }
            out.add(name + ": over 1: " + namer.apply(l) + String.format(" deg %d k %.3f C %.3g Rs %.3g", deg[i], k, l.C, l.Rs) + " neighbours:" + nb);
        }
        out.add(name + ": " + n + " loads, " + cons.size() + " connections (" + stray + " to unlisted loads), degree histogram "
            + Arrays.toString(hist) + ", max degree " + maxDeg + ", own step dt*g/C max " + String.format("%.4f", kmax) + ", loads over 1: " + over1);

        int[] comp = new int[n];
        Arrays.fill(comp, -1);
        int nc = 0, unstable = 0;
        double worst = 0;
        for (int s0 = 0; s0 < n; s0++) {
            if (comp[s0] >= 0) continue;
            List<Integer> members = new ArrayList<>();
            ArrayDeque<Integer> q = new ArrayDeque<>();
            q.add(s0);
            comp[s0] = nc;
            boolean hot = false;
            while (!q.isEmpty()) {
                int u = q.poll();
                members.add(u);
                if (dt * g[u] / loads.get(u).C > 1) hot = true;
                for (double[] e : adj.get(u)) {
                    int v = (int) e[0];
                    if (comp[v] < 0) {
                        comp[v] = nc;
                        q.add(v);
                    }
                }
            }
            nc++;
            if (!hot) continue;
            double r = dt * lambdaMax(members, loads, adj, g);
            worst = Math.max(worst, r);
            if (r < LIST_FROM) continue;
            if (r > 2) unstable++;
            StringBuilder sb = new StringBuilder();
            int shown = 0;
            for (int u : members) {
                ThermalLoad l = loads.get(u);
                double k = dt * g[u] / l.C;
                if (k > 1 && shown++ < 4) sb.append(String.format(" [%s deg %d k %.2f C %.3g Rs %.3g]", namer.apply(l), deg[u], k, l.C, l.Rs));
            }
            out.add(name + ": network of " + members.size() + " loads: dt*lambda_max " + String.format("%.4f", r) + (r > 2 ? " DIVERGES" : "") + sb);
        }
        out.add(name + ": " + nc + " networks; worst dt*lambda_max among those with a load over 1: " + String.format("%.4f", worst) + "; diverging: " + unstable);
    }

    /** The largest eigenvalue of C^-1 L on one network (power iteration on the symmetric C^-1/2 L C^-1/2). */
    static double lambdaMax(List<Integer> members, List<ThermalLoad> loads, List<List<double[]>> adj, double[] g) {
        Map<Integer, Integer> local = new HashMap<>();
        for (int m : members) local.put(m, local.size());
        int m = members.size();
        double[] v = new double[m];
        for (int i = 0; i < m; i++) v[i] = ((i * 7919) % 13) - 5.5;
        double lam = 0;
        for (int it = 0; it < 3000; it++) {
            double[] w = new double[m];
            for (int i = 0; i < m; i++) {
                int u = members.get(i);
                double cu = loads.get(u).C;
                w[i] += (g[u] + 1 / loads.get(u).Rp) / cu * v[i];
                for (double[] e : adj.get(u)) w[i] -= e[1] / Math.sqrt(cu * loads.get((int) e[0]).C) * v[local.get((int) e[0])];
            }
            double norm = 0;
            for (double x : w) norm += x * x;
            norm = Math.sqrt(norm);
            if (norm == 0) break;
            lam = norm;
            for (int i = 0; i < m; i++) v[i] = w[i] / norm;
        }
        return lam;
    }
}
