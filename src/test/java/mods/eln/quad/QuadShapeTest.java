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

    @Test
    void theSwingCollapsesInFrontOfTheSkids() {
        assertEquals(0, QuadShape.swing(1), 1e-9, "flying, the chains hang plumb");
        for (double rise : new double[]{1, 0.5, 0}) {
            double[] seat = null;
            for (double[] b : QuadShape.pickBoxes(rise)) if (b[0] == 2) seat = b;
            assertTrue(seat[2] >= -1e-6, "the seat never goes into the ground (rise " + rise + ")");
            if (rise == 1) assertEquals(QuadShape.SEAT_TOP, seat[5], 1e-6, "hanging, it is where the rider sits");
        }
        double[] seat = null;
        double skidsLo = Double.MAX_VALUE;
        for (double[] b : QuadShape.pickBoxes(0)) {
            if (b[0] == 2) seat = b;
            if (b[0] == 0) skidsLo = Math.min(skidsLo, b[2]);
        }
        assertEquals(0, skidsLo, 1e-6, "engine off, the skids stand on the ground");
        assertEquals(0, seat[2], 1e-6, "and the seat lies on it");
        assertTrue(seat[6] < -8, "in front of the skids, clear of the bar");
    }

    @Test
    void aGuardRimClickedFromTheSidePaintsTheGuard() {
        // from all round, 3 blocks out and level with the guards or a block over them, at the rim of the nearest guard
        // where it faces the player, running (rise 1) or off (rise 0)
        StringBuilder bad = new StringBuilder();
        for (double rise : new double[]{1, 0})
            for (int k = 0; k < 16; k++) {
                double a = k * Math.PI / 8, y = (QuadShape.HUB_Y + 4.3 - (1 - rise) * QuadShape.DROP) / 16;
                for (double up : new double[]{0, 1}) {
                    double[] eye = {3 * Math.sin(a), y + up, 3 * Math.cos(a)};
                    // the nearest guard's centre, and its rim toward the eye
                    double bestD = Double.MAX_VALUE, gx = 0, gz = 0;
                    for (int i = 0; i < 4; i++) {
                        double ga = Math.PI / 4 + i * Math.PI / 2, x = QuadShape.ARM / 16 * Math.sin(ga), z = QuadShape.ARM / 16 * Math.cos(ga);
                        double dd = Math.hypot(eye[0] - x, eye[2] - z);
                        if (dd < bestD) {
                            bestD = dd;
                            gx = x;
                            gz = z;
                        }
                    }
                    double rr = (QuadShape.RING + 0.5) / 16, h = Math.hypot(eye[0] - gx, eye[2] - gz);
                    double[] at = {gx + (eye[0] - gx) / h * rr, y, gz + (eye[2] - gz) / h * rr}, r = {at[0] - eye[0], at[1] - eye[1], at[2] - eye[2]};
                    double n = Math.sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2]);
                    for (int i = 0; i < 3; i++) r[i] /= n;
                    int g = QuadShape.pick(eye, r, rise);
                    if (g != 1) bad.append(String.format(" [rise %.0f, %d/16 turn, up %.0f: %d]", rise, k, up, g));
                }
            }
        assertTrue(bad.isEmpty(), "guard rims that don't pick the guards:" + bad);
    }
}
