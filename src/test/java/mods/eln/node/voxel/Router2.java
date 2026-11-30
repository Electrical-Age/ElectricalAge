package mods.eln.node.voxel;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Router study step 5, a prototype (lab only, never called by the game): the surface router with
 * <ul>
 * <li>a primitive core: a state packed in a long (lattice offsets in the leg's box, attach, dir), one open-addressing
 * map from key to node, node arrays for g, parent and flags, a binary heap of (f, -g) packed in a long (ties go to the
 * larger g), and a cancel check beside the deadline;</li>
 * <li>air runs as edges: the key has no air counter. A move that leaves support starts an air stretch, which is
 * walked at once, depth first, through exactly the moves Router.surfaceLeg allows an air state (straight on along its
 * direction; an inner corner onto a wall met at any point, which keeps the air; an outer corner, which keeps it too;
 * after either corner a step in any direction of the new face, as from any dir -1 state). Every way out of it becomes
 * an edge: a supported step (the air run lands: air 0, a key), and the leg's end reached in mid-air (pushed with its
 * air, which carries into the next leg as Router's air[0] does). Nothing else leaves an air state in surfaceLeg: a
 * lift-off needs air 0, and an air state is otherwise only expanded into further air states;</li>
 * <li>one pass: no supports-only search first.</li>
 * </ul>
 * The moves, checks and costs are Router's (its static helpers are called), so with the same kind the optimal route
 * cost per leg must equal the old air pass's (uncapped). Router's dominance pruning of air states (a state reached as
 * cheaply with less air) has no counterpart: the stretches are enumerated whole.
 */
final class Router2 {
    private Router2() {
    }

    /** Totals of a route (all legs). */
    static final class Stats {
        long expansions, pushes, airStates, cost;
        boolean gaveUp, cancelled;
    }

    static final int MAX_EXPANSIONS = 5_000_000;

    static CableRouter.Result route(CableRouter.Space space, RouteKind kind, CableRouter.End start, List<CableRouter.End> waypoints, CableRouter.End end,
                                    long budgetMs, BooleanSupplier cancel, Stats st) {
        long deadline = System.nanoTime() + budgetMs * 1_000_000;
        if (kind.airLimit() > 0 && (end.pin() && Router.lineBlocked(space, kind, end, false)
            || waypoints.isEmpty() && start.pin() && Router.lineBlocked(space, kind, start, true)))
            return new CableRouter.Result(null, Router.PIN_BLOCKED);
        List<CableRouter.End> stops = new ArrayList<>();
        stops.add(start);
        stops.addAll(waypoints);
        stops.add(end);
        List<CableRouter.Step> out = new ArrayList<>();
        int lastDir = start.dir();
        int[] air = {0};
        try {
            for (int leg = 0; leg + 1 < stops.size(); leg++) {
                CableRouter.End a = stops.get(leg), b = stops.get(leg + 1);
                int attach = out.isEmpty() ? a.attach() : out.get(out.size() - 1).attach();
                int arrive = leg + 2 == stops.size() ? b.dir() : -1;
                Leg l = new Leg(space, kind, a, attach, lastDir, air[0], b, arrive, deadline, cancel, st);
                List<CableRouter.Step> p = l.run(air);
                if (p == null) return new CableRouter.Result(null, stops.size() == 2 ? "no path" : "no path on leg " + (leg + 1));
                if (!out.isEmpty()) p.remove(0);
                out.addAll(p);
                if (out.size() >= 2) lastDir = CableRouter.dirOf(out.get(out.size() - 2), out.get(out.size() - 1));
            }
        } catch (PipeRouter.GaveUp e) {
            return new CableRouter.Result(null, Router.GAVE_UP);
        }
        return new CableRouter.Result(CableRouter.simplify(out), null);
    }

    /** One leg's search. */
    private static final class Leg {
        final CableRouter.Space space;
        final RouteKind kind;
        final CableRouter.End a, b;
        final int lattice, arriveDir, attach0, lastDir, air0;
        final long[] s, t, lo, hi;
        final int ny, nz;
        final long deadline;
        final BooleanSupplier cancel;
        final Stats st;
        final boolean leavePort, underPin;
        final long land, approach;
        final long[] tail;

        // nodes
        long[] key = new long[1 << 12], g = new long[1 << 12];
        int[] parent = new int[1 << 12], air = new int[1 << 12], prevAttach = new int[1 << 12];
        boolean[] outer = new boolean[1 << 12];
        Object[] trail = new Object[1 << 12];
        int nodes;
        final Long2IntOpenHashMap index = new Long2IntOpenHashMap(1 << 12);
        // heap of (f << 24 | (2^24 - 1 - g)) with node indices
        long[] heapP = new long[1 << 12];
        int[] heapN = new int[1 << 12];
        int heapSize;

        Leg(CableRouter.Space space, RouteKind kind, CableRouter.End a, int attach0, int lastDir, int air0, CableRouter.End b, int arriveDir,
            long deadline, BooleanSupplier cancel, Stats st) {
            this.space = space;
            this.kind = kind;
            this.a = a;
            this.b = b;
            this.attach0 = attach0;
            this.lastDir = lastDir;
            this.air0 = air0;
            this.arriveDir = arriveDir;
            this.deadline = deadline;
            this.cancel = cancel;
            this.st = st;
            lattice = kind.lattice();
            s = new long[]{a.x(), a.y(), a.z()};
            t = new long[]{b.x(), b.y(), b.z()};
            lo = new long[3];
            hi = new long[3];
            for (int i = 0; i < 3; i++) {
                lo[i] = Math.min(s[i], t[i]) - kind.margin();
                hi[i] = Math.max(s[i], t[i]) + kind.margin();
            }
            ny = (int) ((hi[1] - lo[1]) / lattice + 1);
            nz = (int) ((hi[2] - lo[2]) / lattice + 1);
            index.defaultReturnValue(-1);
            leavePort = a.dir() >= 0 && lastDir == a.dir();
            land = leavePort && a.pin() ? Router.landing(space, kind, s, a.dir()) : -1;
            tail = arriveDir >= 0 ? Router.approachCost(space, kind, t, arriveDir) : null;
            approach = tail == null || !b.pin() ? -1 : (long) (tail.length - 1) * lattice;
            underPin = approach > 0 && Router.along(s, t, arriveDir) >= 0 && Router.along(s, t, arriveDir) <= approach;
        }

        long pack(long x, long y, long z, int attach, int dir) {
            long ix = (x - lo[0]) / lattice, iy = (y - lo[1]) / lattice, iz = (z - lo[2]) / lattice;
            return (((ix * ny + iy) * nz + iz) << 6) | ((long) (attach + 1) << 3) | (dir + 1);
        }

        long px(long k) {
            return lo[0] + ((k >>> 6) / ((long) ny * nz)) * lattice;
        }

        long py(long k) {
            return lo[1] + (((k >>> 6) / nz) % ny) * lattice;
        }

        long pz(long k) {
            return lo[2] + ((k >>> 6) % nz) * lattice;
        }

        static int attachOf(long k) {
            return (int) ((k >>> 3) & 7) - 1;
        }

        static int dirOf(long k) {
            return (int) (k & 7) - 1;
        }

        /**
         * The heuristic: Manhattan distance (every step costs at least its length) + the compulsory air before a pin or
         * device end in mid-air (Router.approachCost: air costs only) + bend x the least number of bend charges.
         * Admissible: the three parts bound disjoint parts of the cost (base step length, air surcharges, bend
         * surcharges). For the bends: a route that must still move along k axes makes at least k - 1 changes of moving
         * axis, and k when its last move's axis isn't one of them or points away from t (it can't reverse in place).
         * Each change of axis is paid for: a step in a direction other than the state's dir costs a bend, and a move
         * with no dir before it (dir -1) only follows a corner or lift-off, each of which cost a bend, or is the start's
         * first step (dir -1 at the start: the k - 1 case). Corners and the arrival rule only add bends.
         */
        long h(long x, long y, long z, int dir) {
            long dx = t[0] - x, dy = t[1] - y, dz = t[2] - z;
            long man = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
            int k = (dx != 0 ? 1 : 0) + (dy != 0 ? 1 : 0) + (dz != 0 ? 1 : 0);
            int bends = 0;
            if (k > 0) {
                bends = k - 1;
                if (dir >= 0) {
                    int ax = CableRouter.axis(dir);
                    long along = ax == 0 ? dx : ax == 1 ? dy : dz;
                    boolean toward = along != 0 && (dir % 2 == 1) == (along > 0);
                    if (!toward) bends = k;
                }
            }
            long ap = 0;
            if (tail != null) {
                long j = Router.along(new long[]{x, y, z}, t, arriveDir);
                int whole = tail.length - 1;
                ap = j >= 0 && j / lattice < whole ? tail[(int) (j / lattice)] : tail[whole];
            }
            return man + ap + (long) kind.bend() * bends;
        }

        boolean goal(long x, long y, long z, int attach, int dir, boolean out, int prevAtt) {
            return x == t[0] && y == t[1] && z == t[2] && (b.attach() < 0 || attach == b.attach())
                && (arriveDir < 0 || dir == arriveDir || dir < 0 && out && prevAtt == arriveDir);
        }

        int node(long k) {
            if (nodes == key.length) {
                int n = nodes * 2;
                key = Arrays.copyOf(key, n);
                g = Arrays.copyOf(g, n);
                parent = Arrays.copyOf(parent, n);
                air = Arrays.copyOf(air, n);
                prevAttach = Arrays.copyOf(prevAttach, n);
                outer = Arrays.copyOf(outer, n);
                trail = Arrays.copyOf(trail, n);
            }
            key[nodes] = k;
            index.put(k, nodes);
            return nodes++;
        }

        void heapPush(long f, long gg, int n) {
            if (heapSize == heapP.length) {
                heapP = Arrays.copyOf(heapP, heapSize * 2);
                heapN = Arrays.copyOf(heapN, heapSize * 2);
            }
            long p = (f << 24) | ((1L << 24) - 1 - gg);
            int i = heapSize++;
            while (i > 0) {
                int up = (i - 1) >>> 1;
                if (heapP[up] <= p) break;
                heapP[i] = heapP[up];
                heapN[i] = heapN[up];
                i = up;
            }
            heapP[i] = p;
            heapN[i] = n;
        }

        /** Pop: the node, its g in the high word... returned as {node, g}. */
        long heapPop() {
            long p0 = heapP[0];
            int n0 = heapN[0];
            long p = heapP[--heapSize];
            int nn = heapN[heapSize];
            int i = 0;
            while (true) {
                int c = 2 * i + 1;
                if (c >= heapSize) break;
                if (c + 1 < heapSize && heapP[c + 1] < heapP[c]) c++;
                if (heapP[c] >= p) break;
                heapP[i] = heapP[c];
                heapN[i] = heapN[c];
                i = c;
            }
            heapP[i] = p;
            heapN[i] = nn;
            long gg = (1L << 24) - 1 - (p0 & ((1L << 24) - 1));
            return (gg << 32) | n0;
        }

        /** Offer a state reached at cost gg from node `from` through the air states trailSteps (may be null). */
        void push(long x, long y, long z, int attach, int dir, long gg, int from, List<CableRouter.Step> trailSteps, boolean out, int prevAtt, int nAir) {
            long k = pack(x, y, z, attach, dir);
            int n = index.get(k);
            if (n >= 0 && gg >= g[n]) return;
            if (n < 0) n = node(k);
            g[n] = gg;
            parent[n] = from;
            air[n] = nAir;
            outer[n] = out;
            prevAttach[n] = prevAtt;
            trail[n] = trailSteps == null || trailSteps.isEmpty() ? null : new ArrayList<>(trailSteps);
            st.pushes++;
            heapPush(gg + h(x, y, z, dir), gg, n);
        }

        List<CableRouter.Step> run(int[] airOut) {
            // (nothing within reach of a mid-air end: no route can end there, as Router.surfaceLeg)
            if (tail != null && (tail.length - 1) * lattice > (b.pin() ? 2 : 1) * kind.airLimit()) return null;
            int n0 = node(pack(s[0], s[1], s[2], attach0, lastDir));
            g[0] = 0;
            parent[0] = -1;
            air[0] = air0;
            prevAttach[0] = -2;
            heapPush(h(s[0], s[1], s[2], lastDir), 0, n0);
            int expansions = 0;
            while (heapSize > 0) {
                if (++expansions > MAX_EXPANSIONS || System.nanoTime() > deadline) {
                    st.gaveUp = true;
                    st.expansions += expansions;
                    throw new PipeRouter.GaveUp();
                }
                if ((expansions & 255) == 0 && cancel != null && cancel.getAsBoolean()) {
                    st.cancelled = true;
                    st.expansions += expansions;
                    throw new PipeRouter.GaveUp();
                }
                long e = heapPop();
                int u = (int) e;
                long gu = e >>> 32;
                if (gu > g[u]) continue;
                long k = key[u];
                long x = px(k), y = py(k), z = pz(k);
                int att = attachOf(k), dir = dirOf(k);
                if (goal(x, y, z, att, dir, outer[u], prevAttach[u])) {
                    st.expansions += expansions;
                    st.cost += g[u];
                    airOut[0] = air[u];
                    return path(u);
                }
                moves(new long[]{x, y, z}, att, dir, air[u], u == 0, g[u], u, new ArrayList<>());
            }
            st.expansions += expansions;
            return null;
        }

        /**
         * The moves of state (p, attach, dir, air) as Router.surfaceLeg makes them, at cost g0 from node `from` (through
         * the air states in trailSteps): air 0 results are pushed as keys, air states walked on at once.
         */
        void moves(long[] p, int attach, int dir, int air, boolean isK0, long g0, int from, List<CableRouter.Step> trailSteps) {
            int n = CableRouter.axis(attach);
            for (int d = 0; d < 6; d++) {
                if (CableRouter.axis(d) == n) continue;
                if (isK0 && leavePort && d != a.dir()) continue;
                if (dir >= 0 && d == CableRouter.reverse(dir)) continue;
                if (air > 0 && dir >= 0 && d != dir) continue;
                long[] q = {p[0] + CableRouter.DV[d][0] * lattice, p[1] + CableRouter.DV[d][1] * lattice, p[2] + CableRouter.DV[d][2] * lattice};
                if (q[0] < lo[0] || q[1] < lo[1] || q[2] < lo[2] || q[0] > hi[0] || q[1] > hi[1] || q[2] > hi[2]) continue;
                if (Math.floorMod(p[3 - n - CableRouter.axis(d)], 16) == 0) continue;
                int nAir = 0, airCost = 0;
                if (!Router.surfaceSupported(space, kind, p, attach, d)) {
                    nAir = air + lattice;
                    airCost = kind.airCost(nAir <= kind.airLimit() ? nAir : Router.toPin(q, d, nAir, s, a.dir(), land, t, arriveDir, approach, kind.airLimit()));
                    if (airCost < 0 || Router.surfaceStepBlocked(space, kind, p, attach, d, true)) continue;
                } else if (Router.surfaceStepBlocked(space, kind, p, attach, d, false)) continue;
                long[] cp = CableRouter.cell(p, attach, d), cq = CableRouter.cell(q, attach, CableRouter.reverse(d));
                long gg = g0 + lattice + airCost + (dir >= 0 && dir != d ? kind.bend() : 0)
                    + (cp[0] != cq[0] || cp[1] != cq[1] || cp[2] != cq[2] ? kind.blockEntered() : 0);
                next(q, attach, d, nAir, false, attach, gg, from, trailSteps);
            }
            if (dir < 0 && !isK0) return;
            boolean airy = kind.airLimit() > 0;
            for (int e = 0; e < 6; e++) {
                if (CableRouter.axis(e) == n) continue;
                if (Router.solidBeyond(space, kind, p, attach, e, false)) {
                    next(p, e, -1, air, false, attach, g0 + kind.bend(), from, trailSteps);
                    continue;
                }
                if (airy && air == 0 && (e == dir || underPin && isK0 && dir < 0)) next(p, e, -1, 0, false, attach, g0 + kind.bend(), from, trailSteps);
                if (Router.solidBeyond(space, kind, p, attach, e, true)) continue;
                if (!Router.solidBeyond(space, kind, p, attach, CableRouter.reverse(e), true)) continue;
                if (Router.knuckleBlocked(space, kind, p, attach, e)) continue;
                next(p, CableRouter.reverse(e), -1, air, true, attach, g0 + kind.bend(), from, trailSteps);
            }
        }

        /** A move's result: a key if on a support (air 0), else an air state walked on (and the end, if it is the end). */
        void next(long[] q, int attach, int dir, int nAir, boolean out, int prevAtt, long gg, int from, List<CableRouter.Step> trailSteps) {
            if (nAir == 0) {
                push(q[0], q[1], q[2], attach, dir, gg, from, trailSteps, out, trailSteps.isEmpty() ? prevAtt : prevAtt, 0);
                return;
            }
            st.airStates++;
            if (goal(q[0], q[1], q[2], attach, dir, out, prevAtt)) push(q[0], q[1], q[2], attach, dir, gg, from, trailSteps, out, prevAtt, nAir);
            trailSteps.add(new CableRouter.Step(q[0], q[1], q[2], attach, out));
            moves(q.clone(), attach, dir, nAir, false, gg, from, trailSteps);
            trailSteps.remove(trailSteps.size() - 1);
        }

        @SuppressWarnings("unchecked")
        List<CableRouter.Step> path(int u) {
            List<CableRouter.Step> rev = new ArrayList<>();
            for (int v = u; v >= 0; v = parent[v]) {
                long k = key[v];
                rev.add(new CableRouter.Step(px(k), py(k), pz(k), attachOf(k), outer[v]));
                if (trail[v] != null) {
                    List<CableRouter.Step> tr = (List<CableRouter.Step>) trail[v];
                    for (int i = tr.size() - 1; i >= 0; i--) rev.add(tr.get(i));
                }
            }
            List<CableRouter.Step> out = new ArrayList<>(rev.size());
            for (int i = rev.size() - 1; i >= 0; i--) out.add(rev.get(i));
            return out;
        }
    }
}
