package mods.eln.node.voxel;

import org.erisia.cad.Face;
import org.erisia.cad.Flat;
import org.erisia.cad.preview.Raster;
import org.erisia.cad.tex.Sheet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Before/after pictures of the safety valve and the pipe sensor on each pipe tier: -PcadPreviews=DIR (board #44). */
public class VoxelPreviewTest {
    static final Map<String, int[]> SPRITES = new HashMap<>();

    static int[] sprite(String id) {
        return SPRITES.computeIfAbsent(id, k -> {
            try {
                int[] size = new int[2];
                int[] px = Sheet.readPng(Path.of(System.getProperty("eln.resources"), "assets/eln/textures/" + k.replace("eln:", "") + ".png"), size);
                int[] out = new int[size[0] * size[1] + 2];
                System.arraycopy(px, 0, out, 0, size[0] * size[1]);
                out[out.length - 2] = size[0];
                out[out.length - 1] = size[1];
                return out;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    static List<Face> faces(List<?> quads) {
        List<Face> out = new ArrayList<>();
        for (Object o : quads) {
            float[] xyz;
            float[] uv;
            int argb;
            String sprite;
            if (o instanceof VoxelGeometry.Quad q) {
                xyz = q.xyz(); uv = q.uv(); argb = q.argb(); sprite = q.sprite().toString();
            } else {
                var q = (LegacyVoxelGeometry.Quad) o;
                xyz = q.xyz(); uv = q.uv(); argb = q.argb(); sprite = q.sprite().toString();
            }
            double[] p = new double[12];
            for (int i = 0; i < 12; i++) p[i] = xyz[i] * 16;
            out.add(Flat.face(p, uv, argb, sprite, ""));
        }
        return out;
    }

    static final Raster.Sampler SAMPLE = (f, u, v) -> {
        int[] s = sprite((String) f.material());
        int w = s[s.length - 2], h = s[s.length - 1];
        int x = Math.max(0, Math.min(w - 1, (int) (u * w))), y = Math.max(0, Math.min(h - 1, (int) (v * h)));
        return Raster.tint(s[y * w + x], f.argb());
    };

    static Raster pic(List<Face> faces, double[] fit) {
        return pic(faces, fit, 30, 25, false);
    }

    /** ... marked: faces that z-fight drawn magenta-striped (the checker's pairs). */
    static Raster pic(List<Face> faces, double[] fit, double yaw, double pitch, boolean mark) {
        return pic(faces, fit, yaw, pitch, mark, false);
    }

    /**
     * ... bright: lit about half as strongly again as the game draws (ambient, the light and a headlight), so the dark
     * metal parts read (Baughn 2026-11-29: brighter pictures); else the default light, about the game's.
     */
    static Raster pic(List<Face> faces, double[] fit, double yaw, double pitch, boolean mark, boolean bright) {
        Raster r = new Raster(320, 0xFF2B2F36);
        if (bright) {
            r.ambient = 0.7;
            r.direct = 0.5;
            r.headlight = 0.4;
        }
        java.util.Set<Face> fighting = new java.util.HashSet<>();
        if (mark) for (Face[] p : org.erisia.cad.Checker.fights(faces)) java.util.Collections.addAll(fighting, p);
        r.draw(faces, (f, u, v) -> fighting.contains(f) && ((int) (u * 64 + v * 64) & 1) == 0 ? 0xFFFF00FF : SAMPLE.at(f, u, v), yaw, pitch, fit);
        return r;
    }

    @Test
    void junctionsAndAdapters() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        // cables: a bend and a cross on the floor (Medium Voltage), from above; magenta: faces that z-fought (before only)
        int tier = 1;
        List<VoxelPart> bend = new ArrayList<>(CablePart.arms(tier, 0, 2, 4)), cross = new ArrayList<>(CablePart.arms(tier, 0, 2, 3, 4, 5));
        double[] floor = {0, 0, 0, 16, 4, 16};
        Raster.writeRow(Path.of(dir, "cable-junctions.png"), List.of(pic(faces(LegacyVoxelGeometry.of(bend)), floor, 20, 60, true),
            pic(faces(VoxelGeometry.of(bend)), floor, 20, 60, false), pic(faces(LegacyVoxelGeometry.of(cross)), floor, 20, 60, true),
            pic(faces(VoxelGeometry.of(cross)), floor, 20, 60, false)));
        // an adapter on the block's top, the iron and the large pipe's stubs under it, seen from above
        List<Raster> row = new ArrayList<>();
        for (int t : new int[]{0, 2}) {
            List<VoxelPart> ad = List.of(new AdapterPart(1), new PipePart(t, AdapterPart.stub(1)));
            double[] fit = {2, 6, 2, 14, 16, 14};
            row.add(pic(faces(LegacyVoxelGeometry.of(ad)), fit, 30, 55, true));
            row.add(pic(faces(VoxelGeometry.of(ad)), fit, 30, 55, false));
        }
        Raster.writeRow(Path.of(dir, "adapter.png"), row);
        // the large pipe's S: two bends 6 voxels apart
        List<VoxelPart> s = List.of(new PipePart(2, new int[]{0, 8, 8, 6, 8, 8, 6, 12, 8, 16, 12, 8}));
        double[] fit = {0, 2, 2, 16, 16, 14};
        Raster.writeRow(Path.of(dir, "large-pipe-s.png"), List.of(pic(faces(LegacyVoxelGeometry.of(s)), fit, 0, 10, true),
            pic(faces(VoxelGeometry.of(s)), fit, 0, 10, false)));
    }

    @Test
    void safetyValveAndSensor() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        for (int tier = 0; tier < PipePart.TIER_NAME.length; tier++) {
            PipePart pipe = new PipePart(tier, new int[]{0, 8, 8, 16, 8, 8});
            List<VoxelPart> sv = List.of(pipe, new SafetyValvePart(8, 8, 8, 1, PipeSpec.ofTier(tier).grid(), 10e5));
            PipeSensorPart sensor = new PipeSensorPart(8, 8, 8, 1, PipeSpec.ofTier(tier).grid(), PipeSensorPart.PRESSURE, 1);
            sensor.shown = 0.3;
            List<VoxelPart> ps = List.of(pipe, sensor);
            double[] fit = {3, 4, 3, 13, 14, 13};
            List<Raster> row = List.of(pic(faces(LegacyVoxelGeometry.of(sv)), fit), pic(faces(VoxelGeometry.of(sv)), fit),
                pic(faces(LegacyVoxelGeometry.of(ps)), fit), pic(faces(VoxelGeometry.of(ps)), fit));
            Raster.writeRow(Path.of(dir, "fittings-" + PipePart.TIER_NAME[tier].replace(' ', '-') + ".png"), row);
        }
    }
    /** The pipe pressure valve before and after its flow arrow (2026-11-15), both flows, along x and along z. */
    @Test
    void pressureValveArrow() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        List<Raster> row = new java.util.ArrayList<>();
        for (int flow : new int[]{1, -1}) {
            PipePart pipe = new PipePart(0, new int[]{0, 8, 8, 16, 8, 8});
            ValvePart v = new ValvePart(8, 8, 8, 0, PipeSpec.IRON.grid(), ValvePart.PRESSURE);
            v.pmode = ValvePart.REDUCING;
            v.flow = flow;
            List<VoxelPart> parts = List.of(pipe, v);
            double[] fit = {3, 4, 3, 13, 14, 13};
            // (from above: the arrow lies on the dome's top; marked: faces that z-fight)
            row.add(pic(faces(LegacyVoxelGeometry.of(parts)), fit, 30, -55, true));
            row.add(pic(faces(VoxelGeometry.of(parts)), fit, 30, -55, true));
        }
        Raster.writeRow(Path.of(dir, "pressure-valve-arrow.png"), row);
    }
    /**
     * The fittings' own models (plan #653 step 3): each sensor kind and the control and pressure valves, pinned, head up
     * and head down (as fitted in play), on a half block of iron and of large pipe, from two sides (the second into the
     * gauge's dial, which faces across); one row per
     * tier and view: pressure, temperature, steam quality sensor, control valve, pressure valve.
     * Run before and after a change for the pair to compare: -PcadPreviews=DIR.
     */
    @Test
    void fittingModels() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        for (int tier : new int[]{0, 2})
            for (int headWay : new int[]{1, 0}) {
            int bore = PipeSpec.ofTier(tier).grid();
            for (double[] view : new double[][]{{35, 25}, {125, 10}}) {
                List<Raster> row = new ArrayList<>();
                for (int k = 0; k < 5; k++) {
                    List<VoxelPart> ps = new ArrayList<>();
                    if (k < 3) {
                        ps.add(new PipePart(tier, new int[]{4, 8, 8, 12, 8, 8}));
                        PipeSensorPart sp = new PipeSensorPart(8, 8, 8, headWay, bore, k, 1);
                        sp.shown = 0.3;
                        sp.pin = true;
                        ps.add(sp);
                    } else {
                        ps.add(new PipePart(tier, new int[]{4, 8, 8, 8, 8, 8}));
                        ps.add(new PipePart(tier, new int[]{8, 8, 8, 12, 8, 8}));
                        ValvePart v = new ValvePart(8, 8, 8, 0, bore, k == 3 ? ValvePart.CONTROL : ValvePart.PRESSURE);
                        v.pin = true;
                        v.head = headWay;
                        v.shown = 0.6;
                        ps.add(v);
                    }
                    row.add(pic(faces(VoxelGeometry.of(ps)), new double[]{2, 2, 3, 14, 16, 13}, view[0], view[1], false, true));
                }
                Raster.writeRow(Path.of(dir, "fitting-models-" + PipePart.TIER_NAME[tier].replace(' ', '-') + "-head-" + (headWay == 1 ? "up" : "down") + "-"
                    + (int) view[0] + ".png"), row);
            }
            }
    }
    /**
     * The pressure gauge's dial and needle (plan #653 step 3): on a half block of iron pipe, the head down (as fitted in
     * play), up and to a side, the needle at zero, half and full scale; one row per head way, and head down reversed, seen
     * from the dial's side (yaw: the view's turn).
     */
    @Test
    void gaugeNeedle() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        double yaw = Double.parseDouble(System.getProperty("cad.yaw", "125"));
        String[] way = {"down", "up", "north"};
        for (int k = 0; k < 3; k++) {
            List<Raster> row = new ArrayList<>();
            for (double f : new double[]{0, 0.5, 1}) {
                PipeSensorPart g = new PipeSensorPart(8, 8, 8, k, 2, PipeSensorPart.PRESSURE, 1);
                g.pin = true;
                g.shown = f;
                List<VoxelPart> ps = List.of(new PipePart(0, new int[]{4, 8, 8, 12, 8, 8}), g);
                row.add(pic(faces(VoxelGeometry.of(ps)), new double[]{4, 2, 2, 12, 14, 14}, yaw, k == 2 ? -75 : 10, false, true));
            }
            Raster.writeRow(Path.of(dir, "gauge-head-" + way[k] + ".png"), row);
        }
        // (head down reversed, PipeSensorPart.flip: the dial on the pipe's other side, seen from there)
        List<Raster> rev = new ArrayList<>();
        for (double f : new double[]{0, 0.5, 1}) {
            PipeSensorPart g = new PipeSensorPart(8, 8, 8, 0, 2, PipeSensorPart.PRESSURE, 1);
            g.pin = true;
            g.flip = true;
            g.shown = f;
            rev.add(pic(faces(VoxelGeometry.of(List.of(new PipePart(0, new int[]{4, 8, 8, 12, 8, 8}), g))), new double[]{4, 2, 2, 12, 14, 14}, yaw + 180, 10, false, true));
        }
        Raster.writeRow(Path.of(dir, "gauge-head-down-reversed.png"), rev);
        // (and head down in the default light, about as bright as the game draws it: the dial still white)
        List<Raster> row = new ArrayList<>();
        for (double f : new double[]{0, 0.5, 1}) {
            PipeSensorPart g = new PipeSensorPart(8, 8, 8, 0, 2, PipeSensorPart.PRESSURE, 1);
            g.pin = true;
            g.shown = f;
            row.add(pic(faces(VoxelGeometry.of(List.of(new PipePart(0, new int[]{4, 8, 8, 12, 8, 8}), g))), new double[]{4, 2, 2, 12, 14, 14}, yaw, 10, false));
        }
        Raster.writeRow(Path.of(dir, "gauge-head-down-game-light.png"), row);
    }

    /**
     * The fluid bus sensor's analyzer (VoxelGeometry.analyzer): from three sides on iron pipe, its lamps lit for a
     * pressure, a temperature, a fraction and a quantity; then on each pipe tier, and reversed.
     */
    @Test
    void fluidBusAnalyzer() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        List<Raster> row = new ArrayList<>();
        for (double[] v : new double[][]{{35, 20}, {120, 25}, {80, 60}})
            row.add(pic(faces(VoxelGeometry.of(analyzerOn(0, false))), new double[]{3, 4, 4, 13, 14, 12}, v[0], v[1], false, true));
        Raster.writeRow(Path.of(dir, "fluid-bus-analyzer.png"), row);
        row = new ArrayList<>();
        for (int t = 0; t < PipePart.TIER_NAME.length; t++)
            row.add(pic(faces(VoxelGeometry.of(analyzerOn(t, false))), new double[]{1, 2, 2, 15, 16, 14}, 35, 20, false, true));
        row.add(pic(faces(VoxelGeometry.of(analyzerOn(0, true))), new double[]{3, 4, 4, 13, 14, 12}, 35, 20, false, true));
        Raster.writeRow(Path.of(dir, "fluid-bus-analyzer-tiers.png"), row);
    }

    static List<VoxelPart> analyzerOn(int tier, boolean flip) {
        PipeSensorPart g = new PipeSensorPart(8, 8, 8, 1, PipeSpec.ofTier(tier).grid(), PipeSensorPart.BUS, 1);
        g.pin = true;
        g.flip = flip;
        g.rows[0].shown = 0.1;
        g.rows[1].shown = 0.75;
        g.rows[2].what = PipeSensorPart.Row.FRACTION;
        g.rows[2].shown = 0.6;
        g.rows[3].what = PipeSensorPart.Row.QUANTITY;
        g.rows[3].shown = 1;
        return List.of(new PipePart(tier, new int[]{1, 8, 8, 15, 8, 8}), g);
    }

    /**
     * The temperature and steam quality sensors' reading bands (Baughn 2026-11-29): on a half block of iron pipe, the
     * head down, the reading at zero, half and full scale (green to red); one row per kind.
     */
    @Test
    void sensorBands() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        String[] kind = {"", "temperature", "quality"};
        for (int k : new int[]{PipeSensorPart.TEMPERATURE, PipeSensorPart.QUALITY}) {
            List<Raster> row = new ArrayList<>();
            for (double f : new double[]{0, 0.5, 1}) {
                PipeSensorPart g = new PipeSensorPart(8, 8, 8, 0, 2, k, 1);
                g.pin = true;
                g.shown = f;
                List<VoxelPart> ps = List.of(new PipePart(0, new int[]{4, 8, 8, 12, 8, 8}), g);
                row.add(pic(faces(VoxelGeometry.of(ps)), new double[]{4, 2, 2, 12, 14, 14}, 35, 15, false, true));
            }
            Raster.writeRow(Path.of(dir, "sensor-band-" + kind[k] + ".png"), row);
        }
    }
}
