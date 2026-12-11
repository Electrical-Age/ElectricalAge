package mods.eln.node.voxel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Knees drawn as bends (Baughn 2026-12-03, msg 1578005948591644854): where a cable leaves its face to climb (over a
 * cable it rests on, up a step, from the floor up a wall), the pieces meet at a right angle in the plane of the cable's
 * thickness. Drawn as boxes, the stripes turn a sharp corner there and a climb over a cable reads as a stub lying on a
 * four-way hub. Here such pieces, within one block, are joined into a chain drawn with the hung-span sweep. A knee
 * bending away from the cable's back (over the top) is rounded at half the thickness, its inner side sharp, so the
 * stripes bend round it as arcs. One bending toward its back (the foot of a climb, floor to wall) is mitred, so the
 * cable hugs what it climbs (a rounded foot left a void there) and the stripes turn as on a picture frame.
 *
 * Only drawn: boxes, picks and links are the pieces' own. A piece joins a chain when it is a single straight segment,
 * not a knuckle, not hung, and has no end drawn short outside the chain. A knee needs a joint at one of its two ends
 * (a lay's own corner has it on one side only), no other cable piece at its corner (a tee there keeps its joint mark),
 * and room for its radius; a knee without room splits the chain there. Everything else is drawn as boxes, as before.
 * Public for the GameTests (RestCases), which check that a laid climb chains.
 */
public final class CableKnees {
    private CableKnees() {
    }

    /** Arc links a knee (a quarter turn). */
    static final int LINKS = 6;

    /** A chain: its pieces (in order) and the sweep's centre line (bottom line, body normal and tangent per node). */
    public record Chain(List<CablePart> pieces, CablePart.Drawn drawn, double[] v) {
    }

    /** One end of a piece: its centre point, outward direction (unit axis), body normal. */
    record End(CablePart c, int e, double[] q, double[] d, double[] nn) {
    }

    /** The chains in a block's parts, keyed by each member piece. */
    public static Map<CablePart, Chain> chains(List<VoxelPart> parts) {
        List<CablePart> cs = new ArrayList<>();
        for (VoxelPart vp : parts)
            if (vp instanceof CablePart c && eligible(c)) cs.add(c);
        Map<CablePart, Chain> out = new IdentityHashMap<>();
        if (cs.isEmpty()) return out;
        // link.get(piece)[end] = the other piece's end at a knee there (null: none, or ambiguous)
        Map<CablePart, End[]> link = new IdentityHashMap<>();
        Map<CablePart, double[][]> corner = new IdentityHashMap<>();
        Map<CablePart, boolean[]> ambiguous = new IdentityHashMap<>();
        for (CablePart c : cs) {
            link.put(c, new End[2]);
            corner.put(c, new double[2][]);
            ambiguous.put(c, new boolean[2]);
        }
        for (int i = 0; i < cs.size(); i++)
            for (int j = i + 1; j < cs.size(); j++) {
                CablePart a = cs.get(i), b = cs.get(j);
                if (!a.sameCable(b) || (a.burnt != null) != (b.burnt != null) || VoxelGeometry.cableArgb(a) != VoxelGeometry.cableArgb(b)) continue;
                for (int ea = 0; ea < 2; ea++)
                    for (int eb = 0; eb < 2; eb++) {
                        double[] x = knee(end(a, ea), end(b, eb), a.tierInfo().height());
                        // (joined there: a lay's own corner has its joint on one side, the end lying on the other's line)
                        if (x == null || inOther(parts, a, b, x, 3 - axis(end(a, ea).d()) - axis(end(b, eb).d())) || ((a.endsJoined >> ea | b.endsJoined >> eb) & 1) == 0) continue;
                        mark(link, corner, ambiguous, a, ea, end(b, eb), x);
                        mark(link, corner, ambiguous, b, eb, end(a, ea), x);
                    }
            }
        for (CablePart c : cs)
            for (int e = 0; e < 2; e++) if (ambiguous.get(c)[e]) link.get(c)[e] = null;
        // (an end drawn short, unjoined against something, keeps its piece a box: the gap is the cue)
        for (CablePart c : cs) {
            double[][] shortTo = VoxelGeometry.shortEnds(c, parts);
            for (int e = 0; e < 2; e++)
                if (link.get(c)[e] == null && shortTo[e] != null) link.get(c)[0] = link.get(c)[1] = null;
        }
        // (links both ways only)
        for (CablePart c : cs)
            for (int e = 0; e < 2; e++) {
                End o = link.get(c)[e];
                if (o != null && (link.get(o.c())[o.e()] == null || link.get(o.c())[o.e()].c() != c)) link.get(c)[e] = null;
            }
        // (a knee without room for its radius splits its chain there, and the walk starts over)
        int[] bad = {-1};
        Map<CablePart, boolean[]> noVirt = new IdentityHashMap<>();
        walk:
        for (int c0 = 0; c0 < cs.size(); c0++) {
            CablePart c = cs.get(c0);
            if (out.containsKey(c)) continue;
            End[] l = link.get(c);
            if (l[0] == null && l[1] == null && virt(c, 0, noVirt) == null && virt(c, 1, noVirt) == null) continue;
            // walk back to a free end (a ring has none: skipped)
            CablePart start = c;
            int freeEnd = l[0] == null ? 0 : l[1] == null ? 1 : -1;
            if (freeEnd < 0) {
                Set<CablePart> seen = Collections.newSetFromMap(new IdentityHashMap<>());
                CablePart at = c;
                int from = 0;
                while (true) {
                    seen.add(at);
                    End nx = link.get(at)[from];
                    if (nx == null) { start = at; freeEnd = from; break; }
                    if (seen.contains(nx.c())) break;
                    at = nx.c();
                    from = 1 - nx.e();
                }
                if (freeEnd < 0) continue;
            }
            List<CablePart> members = new ArrayList<>();
            List<double[]> corners = new ArrayList<>();
            CablePart at = start;
            int in = freeEnd;
            while (at != null && !out.containsKey(at) && !members.contains(at)) {
                members.add(at);
                End nx = link.get(at)[1 - in];
                if (nx == null) break;
                corners.add(corner.get(at)[1 - in]);
                at = nx.c();
                in = nx.e();
            }
            int lastFree = 1 - in;
            CablePart last = members.get(members.size() - 1);
            double[][] v0 = virt(start, freeEnd, noVirt), v1 = virt(last, lastFree, noVirt);
            if (members.size() < 2 && v0 == null && v1 == null) continue;
            bad[0] = -1;
            Chain ch = centreLine(members, corners, start, freeEnd, lastFree, v0, v1, bad);
            if (ch == null) {
                if (bad[0] < 0) continue;
                // (the corner between segments bad and bad + 1, the virtual leg counted first if there is one)
                int m0 = bad[0] - (v0 != null ? 1 : 0);
                if (m0 < 0 || m0 + 1 >= members.size()) {
                    // (a knee onto the next block's piece without room: drawn without that leg)
                    if (m0 < 0) noVirt.computeIfAbsent(start, k -> new boolean[2])[freeEnd] = true;
                    else noVirt.computeIfAbsent(last, k -> new boolean[2])[lastFree] = true;
                    out.clear();
                    c0 = -1;
                    continue walk;
                }
                CablePart x = members.get(m0), y = members.get(m0 + 1);
                for (int e = 0; e < 2; e++) {
                    if (link.get(x)[e] != null && link.get(x)[e].c() == y) link.get(x)[e] = null;
                    if (link.get(y)[e] != null && link.get(y)[e].c() == x) link.get(y)[e] = null;
                }
                out.clear();
                c0 = -1;
                continue walk;
            }
            for (CablePart m : members) out.put(m, ch);
        }
        return out;
    }

    /**
     * The leg of a knee onto the lay's next piece in the block across a face, at end e of c (its KNEE hint, CableMarks:
     * c lies on that face and turns there): {the leg's start on the face, the corner, the leg's body normal}, or null.
     */
    static double[][] virt(CablePart c, int e, Map<CablePart, boolean[]> noVirt) {
        if (noVirt.containsKey(c) && noVirt.get(c)[e]) return null;
        for (CableMarks.Mark mk : CableMarks.read(c.marks)) {
            if (mk.kind() != CableMarks.KNEE || (mk.arg() & 1) != e) continue;
            int[] fd = CableRouter.DV[(mk.arg() >> 1) % 6];
            double[] f = {fd[0], fd[1], fd[2]};
            End en = end(c, e);
            // (c's back faces the face it lies on, and its end runs along it)
            if (dot(f, en.nn()) != -1 || dot(f, en.d()) != 0) return null;
            double r = c.tierInfo().height() / 2.0;
            double[] x = sub(en.q(), scale(en.d(), r));
            return new double[][]{add(x, scale(f, r)), x, en.d()};
        }
        return null;
    }

    static void mark(Map<CablePart, End[]> link, Map<CablePart, double[][]> corner, Map<CablePart, boolean[]> amb, CablePart c, int e, End o, double[] x) {
        if (link.get(c)[e] != null) amb.get(c)[e] = true;
        link.get(c)[e] = o;
        corner.get(c)[e] = x;
    }

    /**
     * Does anything else meet at corner x (thickness h) of the knee between a and b: another cable piece's box over it,
     * another piece's end within h of it in the knee's plane and half the width across (a tee at the knee), or a joint mark of a's or b's there (a ferrule, lug or
     * sleeve: a terminal or a branch)? Its joints are drawn as boxes then.
     */
    static boolean inOther(List<VoxelPart> parts, CablePart a, CablePart b, double[] x, int across) {
        double h = a.tierInfo().height(), w = a.tierInfo().width() / 2.0 + 0.5;
        for (CablePart c : new CablePart[]{a, b})
            for (CableMarks.Mark mk : CableMarks.read(c.marks))
                if (mk.kind() != CableMarks.BRIDGE && mk.kind() != CableMarks.KNEE && near(mk.point(), x, h, across, w)) return true;
        for (VoxelPart vp : parts) {
            if (vp == a || vp == b || !(vp instanceof CablePart o)) continue;
            // (the next piece of the same climb, at its own knee with a or b, isn't a tee)
            if (!o.isKnuckle() && !(eligible(o) && (kneeWith(o, a) || kneeWith(o, b))))
                for (int[] pt : o.ends()) if (near(new double[]{pt[0], pt[1], pt[2]}, x, h, across, w)) return true;
            for (int[] bx : o.boxes()) {
                boolean in = true;
                for (int k = 0; k < 3; k++) in &= x[k] >= bx[k] - 1e-6 && x[k] <= bx[k + 3] + 1e-6;
                if (in) return true;
            }
        }
        return false;
    }

    /** Do o and c (single straight segments) meet at a knee at any of their ends? */
    static boolean kneeWith(CablePart o, CablePart c) {
        if (!eligible(c) || !o.sameCable(c)) return false;
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) if (knee(end(o, i), end(c, j), o.tierInfo().height()) != null) return true;
        return false;
    }

    /** Within d of each other in the knee's plane, and within dw across it (a tee's end on the knee's side, not the
     *  climb beside it)? */
    static boolean near(double[] p, double[] q, double d, int across, double dw) {
        for (int k = 0; k < 3; k++) if (Math.abs(p[k] - q[k]) > (k == across ? dw : d) + 1e-6) return false;
        return true;
    }

    static boolean eligible(CablePart c) {
        return !c.isKnuckle() && c.points.length == 6 && c.drawn().isEmpty() && !VoxelGeometry.shaped(c);
    }

    /** End e of c (a single straight segment). */
    static End end(CablePart c, int e) {
        int[] p = c.points;
        int i = e == 0 ? 0 : 3, j = e == 0 ? 3 : 0;
        int n = CablePart.normalAxis(c.face);
        double h = c.tierInfo().height();
        double[] nn = new double[3];
        nn[n] = c.face % 2 == 0 ? 1 : -1;
        double[] d = new double[3];
        for (int a = 0; a < 3; a++) d[a] = Math.signum(p[i + a] - p[j + a]);
        double[] q = new double[3];
        for (int a = 0; a < 3; a++) q[a] = p[i + a] + nn[a] * h / 2;
        // (an odd width's box reaches half a voxel further on the high side: CablePart.boxes)
        q[3 - n - axis(d)] += c.tierInfo().width() % 2 / 2.0;
        return new End(c, e, q, d, nn);
    }

    /**
     * The corner of a knee between ends a and b (thickness h), or null: their directions square to each other, each
     * one's body normal along the other's direction (the bend lies in the plane of the thickness), their centre lines
     * meeting within half a thickness of both ends, and the bend's turn carrying a's normal onto b's.
     */
    static double[] knee(End a, End b, double h) {
        if (dot(a.d(), b.d()) != 0) return null;
        if (Math.abs(dot(a.nn(), b.d())) != 1 || Math.abs(dot(b.nn(), a.d())) != 1) return null;
        // the corner: a's centre line moved along a.d to b's line
        double[] x = new double[3];
        for (int k = 0; k < 3; k++) x[k] = a.d()[k] != 0 ? b.q()[k] : a.q()[k];
        for (int k = 0; k < 3; k++) if (b.d()[k] == 0 && Math.abs(x[k] - b.q()[k]) > 1e-6) return null;
        double sa = dot(sub(x, a.q()), a.d()), sb = dot(sub(x, b.q()), b.d());
        if (Math.abs(sa) > h / 2 + 1e-6 || Math.abs(sb) > h / 2 + 1e-6) return null;
        // travelling along a toward the corner (t0 = a.d), then away along b (t1 = -b.d): the turn takes t0 to t1 and
        // t1 to -t0, so a's normal (sigma t1) must become b's (-sigma t0)
        double[] t1 = scale(b.d(), -1);
        double sigma = dot(a.nn(), t1);
        if (sigma == 0) return null;
        for (int k = 0; k < 3; k++) if (Math.abs(-sigma * a.d()[k] - b.nn()[k]) > 1e-6) return null;
        return x;
    }

    /**
     * The chain's filleted centre line as a sweep's bottom line, or null where a knee has no room for its radius. Its
     * texture matches the boxes either side: run so that its across axis points the way a box's u grows, v per node the
     * position along its straight runs (as a box's), blended round each knee.
     */
    static Chain centreLine(List<CablePart> members, List<double[]> corners, CablePart start, int freeEnd, int lastFree,
                            double[][] legIn, double[][] legOut, int[] bad) {
        double h = start.tierInfo().height(), r = h / 2;
        // nodes: the free start, the corners, the free finish; each segment's normal between them (a knee onto the next
        // block's piece: its leg up to the face first or last, virt)
        List<double[]> nodes = new ArrayList<>();
        List<double[]> normals = new ArrayList<>();
        if (legIn != null) {
            nodes.add(legIn[0]);
            nodes.add(legIn[1]);
            normals.add(legIn[2]);
        } else nodes.add(end(start, freeEnd).q());
        for (int k = 0; k < members.size(); k++) normals.add(end(members.get(k), 0).nn());
        nodes.addAll(corners);
        CablePart last = members.get(members.size() - 1);
        if (legOut != null) {
            nodes.add(legOut[1]);
            nodes.add(legOut[0]);
            normals.add(legOut[2]);
        } else nodes.add(end(last, lastFree).q());
        // a knee bending toward the body (the cable's back on the outside, against what it lies on: the foot of a climb,
        // floor to wall) is mitred, so the cable hugs the corner; one bending away (over the top) is rounded, the outer
        // side in free air (Baughn 2026-12-03: a rounded foot left a void, seen as a missing triangle)
        boolean[] round = new boolean[nodes.size()];
        for (int k = 1; k + 1 < nodes.size(); k++)
            round[k] = dot(normals.get(k - 1), unit(sub(nodes.get(k + 1), nodes.get(k)))) < 0;
        // room: every knee takes r from each side (a rounded one's arc; a mitre's inner corner sits r back too)
        for (int k = 0; k + 1 < nodes.size(); k++) {
            double need = (k > 0 ? r : 0) + (k + 2 < nodes.size() ? r : 0);
            if (dist(nodes.get(k), nodes.get(k + 1)) < need - 1e-6) {
                // (give up a corner at either end, a rounded one first: node k is the corner between members k - 1 and k)
                bad[0] = round[k] || k + 2 >= nodes.size() ? k - 1 : k;
                return null;
            }
        }
        List<double[]> pts = new ArrayList<>(), nrm = new ArrayList<>(), tan = new ArrayList<>();
        List<Double> vs = new ArrayList<>();
        for (int k = 0; k < nodes.size(); k++) {
            double[] p = nodes.get(k);
            if (k == 0 || k == nodes.size() - 1) {
                double[] t = k == 0 ? unit(sub(nodes.get(1), p)) : unit(sub(p, nodes.get(k - 1)));
                double[] nn = normals.get(k == 0 ? 0 : normals.size() - 1);
                pts.add(sub(p, scale(nn, r)));
                nrm.add(nn);
                tan.add(t);
                vs.add(p[axis(t)] / 16);
                continue;
            }
            double[] t0 = unit(sub(p, nodes.get(k - 1))), t1 = unit(sub(nodes.get(k + 1), p));
            double[] n0 = normals.get(k - 1);
            double sigma = dot(n0, t1);
            if (!round[k]) {
                // the mitre: one node on the bisector, its section stretched by sqrt 2 along the sum of the normals
                double[] nm = add(n0, scale(t0, -sigma));
                // (a rounded knee r before it ends where this one is)
                if (dist(add(pts.get(pts.size() - 1), scale(nrm.get(nrm.size() - 1), r)), p) < 1e-6) {
                    pts.remove(pts.size() - 1);
                    nrm.remove(nrm.size() - 1);
                    tan.remove(tan.size() - 1);
                    vs.remove(vs.size() - 1);
                }
                pts.add(sub(p, scale(nm, r)));
                nrm.add(nm);
                tan.add(unit(add(t0, t1)));
                vs.add(p[axis(t0)] / 16);
                continue;
            }
            double[] s = sub(p, scale(t0, r)), cc = add(s, scale(t1, r));
            double v0 = s[axis(t0)] / 16, v1 = (p[axis(t1)] + r * t1[axis(t1)]) / 16;
            // (two knees a riser's length apart meet: the first one's last node is this one's first)
            for (int i = pts.isEmpty() || dist(add(pts.get(pts.size() - 1), scale(nrm.get(nrm.size() - 1), r)), sub(p, scale(t0, r))) > 1e-6 ? 0 : 1; i <= LINKS; i++) {
                double phi = Math.PI / 2 * i / LINKS, cs = Math.cos(phi), sn = Math.sin(phi);
                double[] c = add(cc, add(scale(t1, -r * cs), scale(t0, r * sn)));
                double[] t = add(scale(t1, sn), scale(t0, cs));
                double[] nn = scale(sub(scale(t1, cs), scale(t0, sn)), sigma);
                pts.add(sub(c, scale(nn, r)));
                nrm.add(nn);
                tan.add(t);
                vs.add(v0 + (v1 - v0) * i / LINKS);
            }
        }
        // (a box's u grows along its across axis; the sweep's along t x nn: run the other way where that points back)
        double[] bb = VoxelGeometry.cross(tan.get(0), nrm.get(0));
        if (bb[0] + bb[1] + bb[2] < 0) {
            java.util.Collections.reverse(pts);
            java.util.Collections.reverse(nrm);
            java.util.Collections.reverse(tan);
            java.util.Collections.reverse(vs);
            for (int k = 0; k < tan.size(); k++) tan.set(k, scale(tan.get(k), -1));
        }
        double[] v = new double[vs.size()];
        for (int k = 0; k < v.length; k++) v[k] = vs.get(k);
        return new Chain(members, new CablePart.Drawn(0, 0, pts.toArray(new double[0][]), nrm.toArray(new double[0][]), tan.toArray(new double[0][])), v);
    }

    /** The axis of a unit axis vector. */
    static int axis(double[] t) {
        return Math.abs(t[0]) > 0.5 ? 0 : Math.abs(t[1]) > 0.5 ? 1 : 2;
    }

    static double dot(double[] a, double[] b) {
        return VoxelGeometry.dot(a, b);
    }

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double[] add(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static double[] scale(double[] a, double s) {
        return new double[]{a[0] * s, a[1] * s, a[2] * s};
    }

    static double dist(double[] a, double[] b) {
        return Math.sqrt(VoxelGeometry.sq3(a, b));
    }

    static double[] unit(double[] v) {
        return VoxelGeometry.unit(v);
    }
}
