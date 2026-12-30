package mods.eln.quadbike;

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

/** The quad bike on the checked model library: it passes the checker, every net fits its region. */
class QuadBikeShapeTest {
    @Test
    void passesTheChecker() {
        List<String> bad = new ArrayList<>();
        for (Checker.Issue is : Checker.check(QuadBikeShape.model())) bad.add(is.toString());
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    @Test
    void everyNetFitsItsRegion() {
        int n = QuadBikeShape.REGIONS.length;
        for (int i = 0; i < n; i++) {
            int[] a = QuadBikeShape.REGIONS[i], sa = QuadBikeShape.REGION_SIZE[i];
            assertTrue(a[0] + sa[0] <= QuadBikeShape.TEX_W && a[1] + sa[1] <= QuadBikeShape.TEX_H, QuadBikeShape.REGION_NAME[i] + " inside the texture");
            for (int j = i + 1; j < n; j++) {
                int[] b = QuadBikeShape.REGIONS[j], sb = QuadBikeShape.REGION_SIZE[j];
                boolean apart = a[0] + sa[0] <= b[0] || b[0] + sb[0] <= a[0] || a[1] + sa[1] <= b[1] || b[1] + sb[1] <= a[1];
                assertTrue(apart, QuadBikeShape.REGION_NAME[i] + " and " + QuadBikeShape.REGION_NAME[j] + " overlap");
            }
        }
        for (Solid s : QuadBikeShape.model().solids) {
            int r = -1;
            for (int i = 0; i < n; i++) if (QuadBikeShape.REGIONS[i] == s.material) r = i;
            assertTrue(r >= 0, s + " has a region");
            float[] net = EntityLayout.netBounds((Box) s);
            int[] at = QuadBikeShape.REGIONS[r], size = QuadBikeShape.REGION_SIZE[r];
            assertTrue(net[0] >= at[0] && net[1] >= at[1] && net[2] <= at[0] + size[0] + 1e-4 && net[3] <= at[1] + size[1] + 1e-4,
                s + "'s net " + java.util.Arrays.toString(net) + " overruns the " + QuadBikeShape.REGION_NAME[r] + " region");
        }
    }

    @Test
    void layoutAndSeats() {
        Model m = QuadBikeShape.model();
        EntityLayout.layout(m, QuadBikeShape.GROUND);   // (only unrotated boxes in their parts)
        assertEquals(QuadBikeShape.SADDLE_TOP, ((Box) m.solid("saddle")).hi[1], 1e-6, "the saddle's top is where the driver sits");
        assertEquals(QuadBikeShape.REAR_SEAT_TOP, ((Box) m.solid("rear_seat")).hi[1], 1e-6);
        assertTrue(QuadBike.REAR_SEAT_Y - QuadBike.SEAT_Y > 0.3, "the passenger's eyes are over the driver's head (its top is 0.26 over their eyes)");
        int[][] tinted = {QuadBikeShape.PAINT, QuadBikeShape.FENDER, QuadBikeShape.SEAT, QuadBikeShape.TRUNK};
        for (Solid s : m.solids) {
            int g = QuadBikeShape.group(s.part.name);
            assertTrue(g < 0 ? !java.util.Arrays.asList(tinted).contains(s.material) : s.material == tinted[g], s + ": a dyed region in its dye group's part, and only there");
        }
    }

    /** The front tyres clear the body and the footwells however they steer: each solid's corners against the wheel's box, turned. */
    @Test
    void theFrontWheelsSteerClear() {
        double r = QuadBikeShape.R + 0.05, half = 3;
        for (double deg = -QuadBikeShape.STEER; deg <= QuadBikeShape.STEER; deg += 5)
            for (Solid s : QuadBikeShape.model().solids) {
                if (s.part.movingAncestor() != null || s.part.name.equals("chassis") && s.material == QuadBikeShape.METAL) continue;   // (the axles run into the hubs)
                Box b = (Box) s;
                double a = Math.toRadians(deg), cs = Math.cos(a), sn = Math.sin(a);
                for (double x = b.lo[0]; x <= b.hi[0] + 1e-9; x += (b.hi[0] - b.lo[0]) / 24)
                    for (double y = b.lo[1]; y <= b.hi[1] + 1e-9; y += (b.hi[1] - b.lo[1]) / 8)
                        for (double z = b.lo[2]; z <= b.hi[2] + 1e-9; z += (b.hi[2] - b.lo[2]) / 24) {
                            double dx = Math.abs(x) - QuadBikeShape.WHEEL_X, dz = z + QuadBikeShape.AXLE_Z, dy = y - QuadBikeShape.R;
                            double across = dx * cs - dz * sn, along = dx * sn + dz * cs;
                            assertTrue(Math.abs(across) > half || Math.hypot(along, dy) > r, s + " is in the front tyre's way at " + deg + " degrees: " + x + ", " + y + ", " + z);
                        }
            }
    }

    @Test
    void aClickPaintsThePartItLooksAt() {
        // from the right, 2 blocks out, level with the part
        assertEquals(0, QuadBikeShape.pick(new double[]{2, 13 / 16.0, -16.0 / 16}, new double[]{-1, 0, 0}, p -> true), "the nose");
        assertEquals(1, QuadBikeShape.pick(new double[]{2, 16.8 / 16, 10.0 / 16}, new double[]{-1, 0, 0}, p -> true), "a rear fender");
        assertEquals(2, QuadBikeShape.pick(new double[]{0, 2, 2.0 / 16}, new double[]{0, -1, 0}, p -> true), "the saddle from above");
        assertEquals(3, QuadBikeShape.pick(new double[]{0, 23 / 16.0, 3}, new double[]{0, 0, -1}, p -> true), "the cargo box from behind");
        double[] tail = {0, 2, 9 / 16.0}, down = {0, -1, 0};
        assertEquals(2, QuadBikeShape.pick(tail, down, p -> true), "the second seat");
        assertEquals(0, QuadBikeShape.pick(tail, down, p -> false), "the tail under it, without that module");
    }

    @Test
    void theCommittedTextureIsPainted() throws Exception {
        var png = java.nio.file.Path.of(System.getProperty("eln.resources", "src/main/resources"), "assets/eln/textures/entity/quad_bike.png");
        org.junit.jupiter.api.Assertions.assertArrayEquals(QuadBikeTexture.paint().argb, org.erisia.cad.tex.Sheet.readPng(png, new int[2]),
            "quad_bike.png is stale: run ./gradlew quadBikeTexture");
    }

    /** -PcadPreviews=DIR: the bike from four sides, with its modules and without, in its default colours. */
    @Test
    void preview() throws Exception {
        String dir = System.getProperty("cad.previews");
        org.junit.jupiter.api.Assumptions.assumeTrue(dir != null);
        var tex = QuadBikeTexture.paint();
        int[] tint = {0x3466BC, 0x54585E, 0x3A3430, 0x6C7680};
        for (boolean modules : new boolean[]{false, true}) {
            List<org.erisia.cad.Face> faces = new ArrayList<>();
            for (Solid s : QuadBikeShape.model().solids) if (modules || QuadBikeShape.module(s.part.name) == null) faces.addAll(s.faces());
            if (modules) {   // (two riders, and a player beside it, for scale)
                double h = 15.0 / 16;
                double[][] at = {{0, (QuadBike.SEAT_Y - 0.6) * 16 + 12 * h, -QuadBike.SEAT_Z * 16, 1}, {0, (QuadBike.REAR_SEAT_Y - 0.6) * 16 + 12 * h, -QuadBike.REAR_SEAT_Z * 16, 1}, {26, 12 * h, 0, 0}};
                var figures = new org.erisia.cad.Model();
                for (int i = 0; i < at.length; i++) {
                    double x = at[i][0], y = at[i][1], z = at[i][2];
                    var part = figures.part("figure" + i, null, 0, 0, 0, 0, 0, 0);
                    double[][] boxes = {{-4, 0, -2, 4, 12, 2}, {-3.75, 12.1, -4, 3.75, 20, 4}, at[i][3] == 0 ? new double[]{-4, -12, -2, 4, -0.1, 2} : new double[]{-6, -7, -7, -3, 0, -2}, at[i][3] == 0 ? null : new double[]{3, -7, -7, 6, 0, -2}};
                    for (double[] b : boxes) if (b != null) faces.addAll(figures.add(new Box((float) (x + b[0] * h), (float) (y + b[1] * h), (float) (z + b[2] * h), (float) (x + b[3] * h), (float) (y + b[4] * h), (float) (z + b[5] * h)))
                        .in(part).tex(0, 0).material(QuadBikeShape.SEAT).named(part.name).uv(QuadBikeShape.UV).faces());
                }
            }
            List<org.erisia.cad.preview.Raster> pics = new ArrayList<>();
            for (double[] view : new double[][]{{35, -25}, {-145, -25}, {90, -5}, {0, -5}}) {
                var r = new org.erisia.cad.preview.Raster(480, 0xFFB8C4D0);
                r.draw(faces, (f, u, v) -> {
                    if (f.solid.part.name.startsWith("figure")) return new int[]{0xFFC05038, 0xFF58A0A0, 0xFFB8A070}[f.solid.part.name.charAt(6) - '0'];
                    int c = tex.get(Math.min(tex.w - 1, (int) (u * tex.w)), Math.min(tex.h - 1, (int) (v * tex.h)));
                    int g = QuadBikeShape.group(f.solid.part.name);
                    return g < 0 ? c : org.erisia.cad.preview.Raster.tint(c, 0xFF000000 | tint[g]);
                }, view[0], view[1], modules ? new double[]{-24, 0, -24, 24, 42, 24} : new double[]{-18, 0, -23, 18, 30, 23});
                pics.add(r);
            }
            org.erisia.cad.preview.Raster.writeRow(java.nio.file.Path.of(dir, "quadbike" + (modules ? "-modules" : "") + ".png"), pics);
        }
    }
}
