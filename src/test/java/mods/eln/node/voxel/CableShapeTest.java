package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CableShape over CableContinuityTest's random scenes (blocks, ledges, old cables and pipes, hops): the rings never
 * fold back, bend smoothly except at mitres, keep their frames, run the route's whole length in order; where the cable
 * lies on its supports the section stays inside the laid pieces' boxes, and over a hung span out of blocked voxels.
 * -Dcable.shape=FILE writes the report.
 */
public class CableShapeTest {
    static final int SCENES = Integer.getInteger("cable.shape.scenes", 60);

    @Test
    void shapesHoldTogether() throws Exception {
        List<String> found = new ArrayList<>();
        int routed = 0, rings = 0, spans = 0, hung = 0;
        List<String> unhung = new ArrayList<>();
        for (int seed = 0; seed < SCENES; seed++) {
            Object[] sc = CableContinuityTest.scene(seed);
            RestPreviewTest.World w = (RestPreviewTest.World) sc[0];
            int tier = (int) sc[1];
            boolean rests = (boolean) sc[4];
            Object[] l = RestPreviewTest.laid(w, tier, (long[]) sc[2], (long[]) sc[3], rests, 1500);
            if (l.length < 4) continue;
            routed++;
            @SuppressWarnings("unchecked") List<CableRouter.Step> steps = (List<CableRouter.Step>) l[2];
            @SuppressWarnings("unchecked") List<CablePart> cps = (List<CablePart>) l[3];
            CablePart.Tier t = CablePlacer.tierOf(tier, null);
            RouteKind kind = RouteKind.cable("cable/" + t.name(), t.width(), t.height());
            boolean was = Rests.enabled;
            Rests.enabled = rests;
            CableShape.Shape shape;
            List<CableHang.Hang> hangs;
            try {
                hangs = CableHang.hangs(w, kind, steps);
                // (free spans the solver found no curve for: drawn straight through the air)
                CableHang.Route r = CableHang.route(w, kind, steps);
                for (double[] sp : CableHang.spans(r)) {
                    if (CableHang.shortDrop(r, sp)) continue;
                    spans++;
                    boolean got = false;
                    for (CableHang.Hang h : hangs) got |= h.from() <= sp[0] + 1e-6 && h.to() >= sp[1] - 1e-6;
                    if (got) hung++;
                    else unhung.add("seed " + seed + " span " + sp[0] + ".." + sp[1]);
                }
                shape = CableShape.of(steps, kind, w);
            } finally {
                Rests.enabled = was;
            }
            rings += shape.rings().size();
            if (java.util.Arrays.asList(System.getProperty("cable.shape.debug", "").split(",")).contains(Integer.toString(seed))) {
                StringBuilder d = new StringBuilder("SHAPEDBG seed " + seed + "\n");
                for (CableRouter.Step st : steps) d.append("SHAPEDBG step ").append(st).append('\n');
                for (CableShape.Box b : shape.boxes()) d.append("SHAPEDBG box-shape s ").append(String.format("%.2f", b.s())).append(" ").append(p(b.lo())).append(" .. ").append(p(b.hi())).append('\n');
                for (CableShape.Ring r : shape.rings()) d.append("SHAPEDBG ring ").append(r.kind()).append(" s ").append(String.format("%.2f", r.s())).append(" c ").append(p(r.c())).append(" n ").append(p(r.n())).append(" b ").append(p(r.b())).append('\n');
                for (double[] b : boxes((RestPreviewTest.World) l[0], cps)) d.append("SHAPEDBG box ").append(java.util.Arrays.toString(b)).append('\n');
                for (CableHang.Hang h : hangs) d.append("SHAPEDBG hang ").append(h.from()).append("..").append(h.to()).append('\n');
                System.out.println(d);
            }
            String name = "seed " + seed + " (" + sc[5] + ")";
            for (String bad : check(shape, steps, hangs, boxes((RestPreviewTest.World) l[0], cps), w, rests)) found.add(name + ": " + bad);
        }
        StringBuilder rep = new StringBuilder(String.format("%d scenes, %d routed, %d rings, %d findings; %d of %d free spans hung%n",
            SCENES, routed, rings, found.size(), hung, spans));
        for (String u : unhung) rep.append("(not hung: ").append(u).append(")\n");
        for (String f : found) rep.append(f).append('\n');
        String out = System.getProperty("cable.shape");
        if (out != null) Files.writeString(Path.of(out), rep);
        org.junit.jupiter.api.Assertions.assertTrue(found.isEmpty(), rep.substring(0, Math.min(rep.length(), 4000)));
    }

    /** The laid pieces' boxes in world voxels {x0 y0 z0 x1 y1 z1}. */
    static List<double[]> boxes(RestPreviewTest.World w, List<CablePart> cps) {
        Set<Object> mine = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        mine.addAll(cps);
        List<double[]> out = new ArrayList<>();
        for (Map.Entry<List<Long>, List<VoxelPart>> e : w.blocks.entrySet())
            for (VoxelPart p : e.getValue())
                if (mine.contains(p))
                    for (int[] b : ((CablePart) p).boxes())
                        out.add(new double[]{e.getKey().get(0) * 16 + b[0], e.getKey().get(1) * 16 + b[1], e.getKey().get(2) * 16 + b[2],
                            e.getKey().get(0) * 16 + b[3], e.getKey().get(1) * 16 + b[4], e.getKey().get(2) * 16 + b[5]});
        return out;
    }

    /** What is wrong with the shape (the first few of each kind), or nothing. */
    static List<String> check(CableShape.Shape shape, List<CableRouter.Step> steps, List<CableHang.Hang> hangs, List<double[]> boxes,
                              CableRouter.Space space, boolean rests) {
        List<String> bad = new ArrayList<>();
        double total = 0;
        for (int i = 1; i < steps.size(); i++) {
            CableRouter.Step a = steps.get(i - 1), b = steps.get(i);
            total += Math.abs(b.x() - a.x()) + Math.abs(b.y() - a.y()) + Math.abs(b.z() - a.z());
        }
        // (from end to end: a chain's end ring, or a corner box holding the route's end within the cable's size of it)
        double first = Double.MAX_VALUE, last = -Double.MAX_VALUE, slack = Math.max(shape.width(), shape.height()) + 1;
        for (List<CableShape.Ring> c : shape.chains()) {
            first = Math.min(first, c.get(0).s());
            last = Math.max(last, c.get(c.size() - 1).s());
        }
        for (CableShape.Box b : shape.boxes()) {
            first = Math.min(first, b.s() - slack);
            last = Math.max(last, b.s() + slack);
        }
        if (first > 1e-6 || last < total - 1e-6) bad.add(String.format("covers s %.2f..%.2f of 0..%.2f", first, last, total));
        int folds = 0, kinks = 0, frames = 0, outside = 0, blocked = 0, order = 0, shortChain = 0, butts = 0;
        for (List<CableShape.Ring> rs : shape.chains()) {
            if (rs.size() < 2 && shortChain++ < 2) bad.add("a chain of one ring at " + p(rs.get(0).c()));
            for (int i = 0; i < rs.size(); i++) {
                CableShape.Ring r = rs.get(i);
                if (i > 0 && r.s() < rs.get(i - 1).s() - 1e-6 && order++ < 2) bad.add(String.format("s goes back at ring %d: %.2f after %.2f", i, r.s(), rs.get(i - 1).s()));
                if (r.kind() == CableShape.SMOOTH || r.kind() == CableShape.END || r.kind() == CableShape.BUTT) {
                    double ln = len(r.n()), lb = len(r.b()), nb = VoxelGeometry.dot(r.n(), r.b());
                    if ((Math.abs(ln - 1) > 1e-6 || Math.abs(lb - 1) > 1e-6 || Math.abs(nb) > 1e-6) && frames++ < 2)
                        bad.add(String.format("frame not square/unit at ring %d at %s (|n| %.3f |b| %.3f n.b %.3f)", i, p(r.c()), ln, lb, nb));
                } else if ((len(r.n()) > CableShape.MAX_STRETCH + 1e-6 || len(r.b()) > CableShape.MAX_STRETCH + 1e-6) && frames++ < 2)
                    bad.add("mitre stretched past the cap at ring " + i);
                if (r.kind() == CableShape.BUTT) {
                    // (flush on a corner box: its centre on one of the box's faces)
                    boolean on = false;
                    for (CableShape.Box b : shape.boxes()) on |= onFace(b, r.c());
                    if (!on && butts++ < 2) bad.add("a chain ends on no corner box at " + p(r.c()));
                }
                if (r.kind() == CableShape.SMOOTH && i > 0 && i + 1 < rs.size()) {
                    double[] d0 = CableShape.sub(r.c(), rs.get(i - 1).c()), d1 = CableShape.sub(rs.get(i + 1).c(), r.c());
                    if (len(d0) > 1e-6 && len(d1) > 1e-6) {
                        double ang = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, VoxelGeometry.dot(d0, d1) / len(d0) / len(d1)))));
                        if (ang > 35 && kinks++ < 3) bad.add(String.format("kink %.0f° at smooth ring %d at %s", ang, i, p(r.c())));
                    }
                }
            }
            for (int i = 0; i + 1 < rs.size(); i++) {
                double[][] a = shape.corners(rs.get(i)), b = shape.corners(rs.get(i + 1));
                double[] d = CableShape.sub(rs.get(i + 1).c(), rs.get(i).c());
                if (len(d) > 1e-6)
                    for (int k = 0; k < 4; k++)
                        if (VoxelGeometry.dot(CableShape.sub(b[k], a[k]), d) < -1e-6 && folds++ < 3) {
                            bad.add(String.format("folds back between rings %d and %d at %s", i, i + 1, p(rs.get(i).c())));
                            break;
                        }
                boolean hung = false;
                double sm = (rs.get(i).s() + rs.get(i + 1).s()) / 2;
                for (CableHang.Hang h : hangs) hung |= sm > h.from() + 1e-6 && sm < h.to() - 1e-6;
                for (double u : new double[]{0.05, 0.5, 0.95})
                    for (int k = 0; k < 5; k++) {
                        // (the corners pulled in a little, and the centre)
                        double[] q = new double[3];
                        for (int c = 0; c < 3; c++) {
                            double ctr = rs.get(i).c()[c] * (1 - u) + rs.get(i + 1).c()[c] * u;
                            double cor = k == 4 ? ctr : a[k][c] * (1 - u) + b[k][c] * u;
                            q[c] = ctr + (cor - ctr) * 0.9;
                        }
                        if (!hung) {
                            if (!inside(boxes, q) && outside++ < 3) bad.add(String.format("outside the laid boxes between rings %d and %d at %s", i, i + 1, p(q)));
                        } else if (inBlocked(space, rests, q, rs.get(i).n()) && blocked++ < 3)
                            bad.add(String.format("hung span in a blocked voxel between rings %d and %d at %s", i, i + 1, p(q)));
                    }
            }
        }
        for (CableShape.Box b : shape.boxes())
            for (int k = 0; k < 9; k++) {
                double[] q = new double[3];
                for (int c = 0; c < 3; c++) {
                    double mid = (b.lo()[c] + b.hi()[c]) / 2, cor = k == 8 ? mid : ((k >> c & 1) == 0 ? b.lo()[c] : b.hi()[c]);
                    q[c] = mid + (cor - mid) * 0.98;
                }
                // (a box may fill a corner the pieces' boxes leave notched, as a cable turning there would: but not into
                // anything else)
                if (inBlocked(space, rests, q, null) && blocked++ < 3) bad.add("corner box in a blocked voxel at " + p(q));
            }
        return bad;
    }

    /** Is q on a face of box b (and within it)? */
    static boolean onFace(CableShape.Box b, double[] q) {
        boolean within = true, face = false;
        for (int c = 0; c < 3; c++) {
            within &= q[c] >= b.lo()[c] - 1e-6 && q[c] <= b.hi()[c] + 1e-6;
            face |= Math.abs(q[c] - b.lo()[c]) < 1e-6 || Math.abs(q[c] - b.hi()[c]) < 1e-6;
        }
        return within && face;
    }

    /** Is q, given a fifth of a voxel toward the body (normal n, or none if null: a hung span may sink that little
     *  into a landing it meets level), in a blocked voxel? */
    static boolean inBlocked(CableRouter.Space space, boolean rests, double[] q, double[] n) {
        boolean was = Rests.enabled;
        Rests.enabled = rests;
        try {
            double[] nn = n == null ? new double[3] : CableShape.scale(n, 0.2 / len(n));
            long vx = (long) Math.floor(q[0] + nn[0]), vy = (long) Math.floor(q[1] + nn[1]), vz = (long) Math.floor(q[2] + nn[2]);
            return space.blocked(vx, vy, vz, vx + 1, vy + 1, vz + 1);
        } finally {
            Rests.enabled = was;
        }
    }

    static boolean inside(List<double[]> boxes, double[] q) {
        for (double[] b : boxes)
            if (q[0] >= b[0] - 1e-3 && q[0] <= b[3] + 1e-3 && q[1] >= b[1] - 1e-3 && q[1] <= b[4] + 1e-3 && q[2] >= b[2] - 1e-3 && q[2] <= b[5] + 1e-3)
                return true;
        return false;
    }

    static double len(double[] v) {
        return Math.sqrt(VoxelGeometry.dot(v, v));
    }

    static String p(double[] q) {
        return String.format("%.2f %.2f %.2f", q[0], q[1], q[2]);
    }
}
