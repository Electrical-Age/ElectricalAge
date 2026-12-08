package org.erisia.cad;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The emitters' culling pass: the faces of solids drawn together (one part of a model, which moves and is drawn as a
 * whole, opaque) less those that can't be seen from any side, so that closed modelling (every solid closed, Baughn
 * 2026-12-08) costs no more faces than it must. Run on a model the checker has passed: the checker sees every face.
 * Conservative, it drops only what is provably hidden:
 * <ol>
 * <li>a face wholly inside another solid that is closed and convex (both checked here, not taken from Mesh.convex),
 * unless it lies in one of that solid's face planes facing the same way (it is that solid's surface there);</li>
 * <li>two faces of two closed solids lying back to back: in one plane, facing opposite ways, with the same corners
 * (each one faces into the other's solid).</li>
 * </ol>
 * A face either rule drops faces into the inside of a closed solid, so whatever looks at it looks through that solid's
 * surface first; dropping several such faces never uncovers one, as the first surface a sight line meets is never
 * dropped.
 */
public final class Cull {
    private Cull() {
    }

    /** How near (px) a corner must be to a plane or another corner to count as on it. */
    static final double TOL = 1e-6;

    /** The drawn faces of these solids that may be seen (ghosts left out; faces of no area kept, for the target to skip). */
    public static List<Face> visible(List<? extends Solid> solids) {
        Map<Solid, List<Face>> faces = new IdentityHashMap<>();
        List<Solid> closed = new ArrayList<>(), convex = new ArrayList<>();
        for (Solid s : solids) {
            if (s.ghost) continue;
            List<Face> fs = s.faces();
            faces.put(s, fs);
            if (Checker.open(fs) != null) continue;
            closed.add(s);
            if (convex(fs)) convex.add(s);
        }
        Map<Solid, double[]> box = new IdentityHashMap<>();
        for (Solid s : convex) box.put(s, Checker.bounds(faces.get(s)));
        Set<Face> hidden = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        // (1) inside a closed convex solid
        for (var e : faces.entrySet())
            for (Face f : e.getValue()) {
                if (f.nx == 0 && f.ny == 0 && f.nz == 0) continue;
                double[] fb = Checker.bounds(List.of(f)), facing = {f.nx, f.ny, f.nz};
                for (Solid c : convex) {
                    if (c == e.getKey()) continue;
                    double[] cb = box.get(c);
                    boolean apart = false;
                    for (int k = 0; k < 3 && !apart; k++) apart = fb[k] < cb[k] - TOL || fb[k + 3] > cb[k + 3] + TOL;
                    if (apart || !Geom.inConvex(f.xyz, faces.get(c), TOL, facing)) continue;
                    hidden.add(f);
                    break;
                }
            }
        // (2) back to back: grouped by their corners, sorted (a face and its twin share them)
        Set<Solid> isClosed = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        isClosed.addAll(closed);
        Map<String, List<Face>> byCorners = new HashMap<>();
        for (Solid s : closed)
            for (Face f : faces.get(s)) {
                if (f.nx == 0 && f.ny == 0 && f.nz == 0) continue;
                byCorners.computeIfAbsent(cornerKey(f), k -> new ArrayList<>()).add(f);
            }
        for (List<Face> group : byCorners.values())
            for (int i = 0; i < group.size(); i++)
                for (int j = i + 1; j < group.size(); j++) {
                    Face a = group.get(i), b = group.get(j);
                    if (a.solid == b.solid || !isClosed.contains(a.solid) || !isClosed.contains(b.solid)) continue;
                    if (a.nx * b.nx + a.ny * b.ny + a.nz * b.nz > -1 + 1e-9 || !sameCorners(a, b)) continue;
                    hidden.add(a);
                    hidden.add(b);
                }
        List<Face> out = new ArrayList<>();
        for (Solid s : solids) {
            if (s.ghost) continue;
            for (Face f : faces.get(s)) if (!hidden.contains(f)) out.add(f);
        }
        return out;
    }

    /** Is the closed surface of these faces convex: every corner on the inner side of every face's plane? */
    static boolean convex(List<Face> fs) {
        for (Face f : fs) {
            if (f.nx == 0 && f.ny == 0 && f.nz == 0) continue;
            double d = f.plane();
            for (Face g : fs)
                for (int i = 0; i < g.n; i++)
                    if (f.nx * g.xyz[3 * i] + f.ny * g.xyz[3 * i + 1] + f.nz * g.xyz[3 * i + 2] - d > TOL) return false;
        }
        return true;
    }

    /** The face's distinct corners, rounded and sorted, as a key (a candidate twin has the same; sameCorners decides). */
    static String cornerKey(Face f) {
        double[] d = Geom.distinct(f);
        List<String> cs = new ArrayList<>();
        for (int i = 0; i < d.length; i += 3)
            cs.add(Math.round(d[i] * 1e4) + "," + Math.round(d[i + 1] * 1e4) + "," + Math.round(d[i + 2] * 1e4));
        cs.sort(null);
        return String.join(";", new HashSet<>(cs).size() == cs.size() ? cs : List.of("dup", f.toString()));
    }

    /** Do two faces have the same corners (within TOL), each one's on the other's? */
    static boolean sameCorners(Face a, Face b) {
        double[] p = Geom.distinct(a), q = Geom.distinct(b);
        if (p.length != q.length) return false;
        for (int i = 0; i < p.length; i += 3) {
            boolean found = false;
            for (int j = 0; j < q.length && !found; j += 3)
                found = Math.abs(p[i] - q[j]) <= TOL && Math.abs(p[i + 1] - q[j + 1]) <= TOL && Math.abs(p[i + 2] - q[j + 2]) <= TOL;
            if (!found) return false;
        }
        return true;
    }
}
