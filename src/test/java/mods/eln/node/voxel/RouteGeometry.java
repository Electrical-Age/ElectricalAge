package mods.eln.node.voxel;

import java.util.ArrayList;
import java.util.List;

/** Test helper: does a route's polyline cross itself (two of its runs, not next to each other, share a point)? A route
 *  that does is refused by the lay as crossing itself; one that doesn't must be laid as it is (Laying.checkAlone). */
final class RouteGeometry {
    private RouteGeometry() {
    }

    static boolean selfIntersects(List<CableRouter.Step> steps) {
        List<long[]> seg = new ArrayList<>();   // {x0, y0, z0, x1, y1, z1}, runs of length (corners dropped)
        for (int i = 1; i < steps.size(); i++) {
            CableRouter.Step a = steps.get(i - 1), b = steps.get(i);
            if (a.x() == b.x() && a.y() == b.y() && a.z() == b.z()) continue;
            seg.add(new long[]{Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()), Math.max(a.x(), b.x()), Math.max(a.y(), b.y()),
                Math.max(a.z(), b.z())});
        }
        for (int i = 0; i < seg.size(); i++)
            for (int j = i + 2; j < seg.size(); j++) {
                long[] p = seg.get(i), q = seg.get(j);
                if (p[0] <= q[3] && q[0] <= p[3] && p[1] <= q[4] && q[1] <= p[4] && p[2] <= q[5] && q[2] <= p[5]) return true;
            }
        return false;
    }

    /**
     * Does the route's cable, swept along its runs (width w across, height h off its face, as CablePart.boxes has it),
     * overlap itself between runs not next to each other (corners between them dropped)? An independent statement of a
     * route over itself for a cable of some thickness: a jog shorter than its width (two runs of a 4-wide cable 2
     * voxels apart) is one, two outer corners a block apart are not.
     */
    static boolean sweptOverlaps(List<CableRouter.Step> steps, int w, int h) {
        int lo = w / 2, hi = w - w / 2;
        List<long[]> box = new ArrayList<>();
        for (int i = 1; i < steps.size(); i++) {
            CableRouter.Step a = steps.get(i - 1), b = steps.get(i);
            if (a.x() == b.x() && a.y() == b.y() && a.z() == b.z()) continue;
            long[] p = {a.x(), a.y(), a.z()}, q = {b.x(), b.y(), b.z()};
            int n = CableRouter.axis(a.attach());
            long[] r = new long[6];
            for (int k = 0; k < 3; k++) {
                if (k == n) {
                    r[k] = a.attach() % 2 == 0 ? p[k] : p[k] - h;
                    r[k + 3] = a.attach() % 2 == 0 ? p[k] + h : p[k];
                } else if (p[k] == q[k]) {
                    r[k] = p[k] - lo;
                    r[k + 3] = p[k] + hi;
                } else {
                    r[k] = Math.min(p[k], q[k]);
                    r[k + 3] = Math.max(p[k], q[k]);
                }
            }
            box.add(r);
        }
        for (int i = 0; i < box.size(); i++)
            for (int j = i + 2; j < box.size(); j++) {
                long[] a = box.get(i), b = box.get(j);
                if (a[0] < b[3] && b[0] < a[3] && a[1] < b[4] && b[1] < a[4] && a[2] < b[5] && b[2] < a[5]) return true;
            }
        return false;
    }
}
