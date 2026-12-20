package mods.eln.quad;

import org.erisia.cad.Box;
import org.erisia.cad.Checker;
import org.erisia.cad.Model;
import org.erisia.cad.Solid;
import org.erisia.cad.entity.EntityLayout;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The quadcopter on the checked model library: it passes the checker, every net fits its region, and it fits its box. */
class QuadShapeTest {
    @Test
    void passesTheChecker() {
        List<String> bad = new ArrayList<>();
        for (Checker.Issue is : Checker.check(QuadShape.model())) bad.add(is.toString());
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    @Test
    void everyNetFitsItsRegion() {
        int n = QuadShape.REGIONS.length;
        for (int i = 0; i < n; i++) {
            int[] a = QuadShape.REGIONS[i], sa = QuadShape.REGION_SIZE[i];
            assertTrue(a[0] + sa[0] <= QuadShape.TEX_W && a[1] + sa[1] <= QuadShape.TEX_H, QuadShape.REGION_NAME[i] + " inside the texture");
            for (int j = i + 1; j < n; j++) {
                int[] b = QuadShape.REGIONS[j], sb = QuadShape.REGION_SIZE[j];
                boolean apart = a[0] + sa[0] <= b[0] || b[0] + sb[0] <= a[0] || a[1] + sa[1] <= b[1] || b[1] + sb[1] <= a[1];
                assertTrue(apart, QuadShape.REGION_NAME[i] + " and " + QuadShape.REGION_NAME[j] + " overlap");
            }
        }
        for (Solid s : QuadShape.model().solids) {
            int r = -1;
            for (int i = 0; i < n; i++) if (QuadShape.REGIONS[i] == s.material) r = i;
            assertTrue(r >= 0, s + " has a region");
            float[] net = EntityLayout.netBounds((Box) s);
            int[] at = QuadShape.REGIONS[r], size = QuadShape.REGION_SIZE[r];
            assertTrue(net[0] >= at[0] && net[1] >= at[1] && net[2] <= at[0] + size[0] + 1e-4 && net[3] <= at[1] + size[1] + 1e-4,
                s + "'s net " + java.util.Arrays.toString(net) + " overruns the " + QuadShape.REGION_NAME[r] + " region");
        }
    }

    @Test
    void layoutAndSeat() {
        Model m = QuadShape.model();
        EntityLayout.layout(m, QuadShape.GROUND);   // (only unrotated boxes in their parts)
        Box seat = (Box) m.solid("seat");
        var w = seat.part.world();
        double[] top = {0, seat.hi[1], 0};
        w.apply(top, 0);
        assertEquals(QuadShape.SEAT_TOP, top[1], 1e-6, "the seat's top is where the rider sits");
        for (Solid s : m.solids) {
            String g = s.part.name;
            int grp = QuadShape.group(g);
            boolean tinted = s.material == QuadShape.FRAME || s.material == QuadShape.GUARD || s.material == QuadShape.SEAT;
            assertEquals(tinted, grp >= 0, s + ": a dyed region in a dyed part, and only there");
        }
    }
}
