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
}
