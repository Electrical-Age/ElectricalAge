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
        int routed = 0, rings = 0;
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
                shape = CableShape.of(steps, kind, w);
            } finally {
                Rests.enabled = was;
            }
            rings += shape.rings().size();
            if (java.util.Arrays.asList(System.getProperty("cable.shape.debug", "").split(",")).contains(Integer.toString(seed))) {
                StringBuilder d = new StringBuilder("SHAPEDBG seed " + seed + "\n");
                for (CableRouter.Step st : steps) d.append("SHAPEDBG step ").append(st).append('\n');
                for (CableShape.Ring r : shape.rings()) d.append("SHAPEDBG ring ").append(r.kind()).append(" s ").append(String.format("%.2f", r.s())).append(" c ").append(p(r.c())).append(" n ").append(p(r.n())).append(" b ").append(p(r.b())).append('\n');
                for (double[] b : boxes((RestPreviewTest.World) l[0], cps)) d.append("SHAPEDBG box ").append(java.util.Arrays.toString(b)).append('\n');
                for (CableHang.Hang h : hangs) d.append("SHAPEDBG hang ").append(h.from()).append("..").append(h.to()).append('\n');
                System.out.println(d);
            }
            String name = "seed " + seed + " (" + sc[5] + ")";
            for (String bad : check(shape, steps, hangs, boxes((RestPreviewTest.World) l[0], cps), w, rests)) found.add(name + ": " + bad);
        }
        StringBuilder rep = new StringBuilder(String.format("%d scenes, %d routed, %d rings, %d findings%n", SCENES, routed, rings, found.size()));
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
        List<CableShape.Ring> rs = shape.rings();
        if (rs.size() < 2) {
            bad.add("fewer than 2 rings");
            return bad;
        }
        double total = 0;
        for (int i = 1; i < steps.size(); i++) {
            CableRouter.Step a = steps.get(i - 1), b = steps.get(i);
            total += Math.abs(b.x() - a.x()) + Math.abs(b.y() - a.y()) + Math.abs(b.z() - a.z());
        }
        if (Math.abs(rs.get(0).s()) > 1e-6 || Math.abs(rs.get(rs.size() - 1).s() - total) > 1e-6)
            bad.add(String.format("covers s %.2f..%.2f of 0..%.2f", rs.get(0).s(), rs.get(rs.size() - 1).s(), total));
        int folds = 0, kinks = 0, frames = 0, outside = 0, blocked = 0, order = 0;
        for (int i = 0; i < rs.size(); i++) {
            CableShape.Ring r = rs.get(i);
            if (i > 0 && r.s() < rs.get(i - 1).s() - 1e-6 && order++ < 2) bad.add(String.format("s goes back at ring %d: %.2f after %.2f", i, r.s(), rs.get(i - 1).s()));
            if (r.kind() == CableShape.SMOOTH || r.kind() == CableShape.END) {
                double ln = len(r.n()), lb = len(r.b()), nb = VoxelGeometry.dot(r.n(), r.b());
                if ((Math.abs(ln - 1) > 1e-6 || Math.abs(lb - 1) > 1e-6 || Math.abs(nb) > 1e-6) && frames++ < 2)
                    bad.add(String.format("frame not square/unit at ring %d at %s (|n| %.3f |b| %.3f n.b %.3f)", i, p(r.c()), ln, lb, nb));
            } else if ((len(r.n()) > CableShape.MAX_STRETCH + 1e-6 || len(r.b()) > CableShape.MAX_STRETCH + 1e-6) && frames++ < 2)
                bad.add("mitre stretched past the cap at ring " + i);
            if (r.kind() == CableShape.SMOOTH && i > 0 && i + 1 < rs.size()) {
                double[] d0 = CableShape.sub(r.c(), rs.get(i - 1).c()), d1 = CableShape.sub(rs.get(i + 1).c(), r.c());
                if (len(d0) > 1e-6 && len(d1) > 1e-6) {
                    double ang = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, VoxelGeometry.dot(d0, d1) / len(d0) / len(d1)))));
                    if (ang > 35 && kinks++ < 3) bad.add(String.format("kink %.0f° at smooth ring %d at %s", ang, i, p(r.c())));
                }
            }
        }
        for (int i = 0; i + 1 < rs.size(); i++) {
            double[][] a = shape.corners(i), b = shape.corners(i + 1);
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
                    } else {
                        boolean was = Rests.enabled;
                        Rests.enabled = rests;
                        try {
                            // (a fifth of a voxel's give toward the body: the sag bump dips a little under a landing it meets level)
                            double[] nn = CableShape.scale(rs.get(i).n(), 0.2 / len(rs.get(i).n()));
                            long vx = (long) Math.floor(q[0] + nn[0]), vy = (long) Math.floor(q[1] + nn[1]), vz = (long) Math.floor(q[2] + nn[2]);
                            if (space.blocked(vx, vy, vz, vx + 1, vy + 1, vz + 1) && blocked++ < 3)
                                bad.add(String.format("hung span in a blocked voxel between rings %d and %d at %s", i, i + 1, p(q)));
                        } finally {
                            Rests.enabled = was;
                        }
                    }
                }
        }
        return bad;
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
