package mods.eln.node.voxel;

import org.erisia.cad.Box;
import org.erisia.cad.Face;
import org.erisia.cad.Flat;
import org.erisia.cad.preview.Raster;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Pictures of the cable look (Baughn 2026-12-02, BONDED: touching but unjoined must look unjoined): each scene drawn by
 * VoxelGeometry twice, with the same parts and camera, once with the marks and joined ends a joined layout publishes
 * (CableMarks) and once as the same parts unjoined; near, far, every size and jacket colour. Each piece is drawn from a
 * shape of its own (shaped: as cables laid since the cable shape are). -PcadPreviews=DIR writes cable-look-*.png there.
 */
public class CableLookPreviewTest {
    /** A block of the scene: its place (blocks) and its parts. */
    record Blk(int bx, int by, int bz, List<VoxelPart> parts) {
    }

    static final class Scene {
        final List<Blk> blocks = new ArrayList<>();
        final List<double[]> mock = new ArrayList<>();   // {x0 y0 z0 x1 y1 z1 rgb} world px: a device's body and pin
        double[] fit;
    }

    static final int LV = 1;

    static CablePart cable(int tier, CableSpec spec, int... pts) {
        CablePart c = spec != null ? new CablePart(tier, spec, 0, pts) : new CablePart(tier, 0, pts);
        if (!c.valid()) throw new IllegalArgumentException("invalid piece " + java.util.Arrays.toString(pts));
        return c;
    }

    static int[] mark(int kind, int arg, int x, int y, int z) {
        return new int[]{kind, arg, x, y, z};
    }

    // --- scenes: joined (marks and joined ends as published) or not (the same parts, no joint) ---

    /** Two cables side by side in neighbouring blocks, each two blocks long. */
    static Scene parallel(int tier, CableSpec spec, boolean joined) {
        Scene s = new Scene();
        CablePart probe = cable(tier, spec, 8, 0, 0, 8, 0, 16);
        int w = probe.tierInfo().width(), lo = w / 2, hi = w - w / 2, xa = 16 - hi, xb = lo;
        CablePart a0 = cable(tier, spec, xa, 0, 0, xa, 0, 16), a1 = cable(tier, spec, xa, 0, 0, xa, 0, 16);
        CablePart b0 = cable(tier, spec, xb, 0, 0, xb, 0, 16), b1 = cable(tier, spec, xb, 0, 0, xb, 0, 16);
        for (CablePart c : List.of(a0, a1, b0, b1)) c.endsJoined = 3;   // (their runs go on: shown as they are)
        if (joined) {
            a0.marks = CableMarks.of(mark(CableMarks.BRIDGE, 5, xa, 0, 8));
            b0.marks = CableMarks.of(mark(CableMarks.BRIDGE, 4, xb, 0, 8));
        }
        s.blocks.add(new Blk(0, 0, 0, List.of(a0)));
        s.blocks.add(new Blk(0, 0, 1, List.of(a1)));
        s.blocks.add(new Blk(1, 0, 0, List.of(b0)));
        s.blocks.add(new Blk(1, 0, 1, List.of(b1)));
        s.fit = new double[]{8, 0, 6, 24, 4, 26};
        return s;
    }

    /** Two runs end to end across a block face: one run, or two butted. */
    static Scene butt(boolean joined) {
        Scene s = new Scene();
        CablePart a = cable(LV, null, 2, 0, 8, 16, 0, 8), b = cable(LV, null, 0, 0, 8, 14, 0, 8);
        a.endsJoined = joined ? 3 : 1;
        b.endsJoined = joined ? 3 : 2;
        s.blocks.add(new Blk(0, 0, 0, List.of(a)));
        s.blocks.add(new Blk(1, 0, 0, List.of(b)));
        s.fit = new double[]{8, 0, 2, 24, 4, 14};
        return s;
    }

    /** A branch whose end lies on a run: spliced, or merely touching. */
    static Scene tee(int tier, CableSpec spec, boolean joined) {
        Scene s = new Scene();
        CablePart main = cable(tier, spec, 0, 0, 8, 16, 0, 8), br = cable(tier, spec, 8, 0, 8, 8, 0, 16), br1 = cable(tier, spec, 8, 0, 0, 8, 0, 12);
        br.endsJoined = joined ? 3 : 2;
        br1.endsJoined = 1;
        if (joined) main.marks = CableMarks.of(mark(CableMarks.SLEEVE, 0, 8, 0, 8));
        s.blocks.add(new Blk(0, 0, 0, List.of(main, br)));
        s.blocks.add(new Blk(0, 0, 1, List.of(br1)));
        s.fit = new double[]{0, 0, 2, 16, 4, 26};
        return s;
    }

    /** A device off centre with a pin toward +x (body and pin: mocks after VoxelNode.pinGeometry; drawn by the six-node
     *  renderer in play): 0 a cable ending on the pin, 1 passing over its contact, tapped, 2 passing, not joined. */
    static Scene pin(int mode) {
        Scene s = new Scene();
        s.mock.add(new double[]{5, 0, 5, 11, 2.5, 11, VoxelGeometry.rgb(0.42f, 0.46f, 0.52f)});
        s.mock.add(new double[]{11, 0, 7, 12, 1, 9, VoxelGeometry.rgb(0.30f, 0.30f, 0.32f)});
        if (mode == 0) {
            CablePart c = cable(LV, null, 12, 0, 8, 16, 0, 8), c1 = cable(LV, null, 0, 0, 8, 12, 0, 8);
            c.marks = CableMarks.of(mark(CableMarks.FERRULE, 0, 12, 0, 8));
            c1.endsJoined = 1;
            s.blocks.add(new Blk(0, 0, 0, List.of(c)));
            s.blocks.add(new Blk(1, 0, 0, List.of(c1)));
        } else {
            CablePart c = cable(LV, null, 13, 0, 0, 13, 0, 16);
            if (mode == 1) c.marks = CableMarks.of(new int[]{CableMarks.SLEEVE, 0, 13, 0, 8});
            s.blocks.add(new Blk(0, 0, 0, List.of(c)));
            s.blocks.add(new Blk(1, 0, 0, List.of()));
        }
        s.fit = new double[]{4, 0, 1, 22, 4, 15};
        return s;
    }

    // --- pictures ---

    /** Each cable piece of the scene drawn as a fresh lay draws it: from a shape of its own line (CableShape, as if laid
     *  alone; its ends capped), so the pictures show what players see of cables laid since the cable shape. */
    static Scene shaped(Scene s) {
        for (Blk b : s.blocks)
            for (VoxelPart p : b.parts)
                if (p instanceof CablePart c && !c.isKnuckle() && c.shape == null) {
                    List<CableRouter.Step> steps = new ArrayList<>();
                    for (int i = 0; i < c.points.length; i += 3)
                        steps.add(new CableRouter.Step(b.bx * 16L + c.points[i], b.by * 16L + c.points[i + 1], b.bz * 16L + c.points[i + 2], c.face, false));
                    CableShape.Shape sh = CableShape.of(steps, c.tierInfo().width(), c.tierInfo().height(), List.of(), null);
                    c.shape = CableShape.encode(new CableShape.Slice(sh.chains(), sh.boxes()), b.bx, b.by, b.bz);
                }
        return s;
    }

    static List<Face> faces(Scene s) {
        shaped(s);
        List<Face> out = new ArrayList<>();
        for (Blk b : s.blocks)
            for (VoxelGeometry.Quad q : VoxelGeometry.of(b.parts)) {
                double[] p = new double[12];
                for (int i = 0; i < 12; i++) p[i] = q.xyz()[i] * 16 + 16 * (i % 3 == 0 ? b.bx : i % 3 == 1 ? b.by : b.bz);
                out.add(Flat.face(p, q.uv(), q.argb(), q.sprite().toString(), ""));
            }
        double[] f = s.fit;
        String plain = VoxelGeometry.PLAIN.toString();
        out.addAll(new Box(f[0] - 8, -2, f[2] - 8, f[3] + 8, 0, f[5] + 8).material(plain).argb(VoxelGeometry.rgb(0.50f, 0.50f, 0.49f)).faces());
        for (double[] k : s.mock) out.addAll(new Box(k[0], k[1], k[2], k[3], k[4], k[5]).material(plain).argb((int) (long) k[6]).faces());
        return out;
    }

    static int quads(Scene s) {
        shaped(s);
        int n = 0;
        for (Blk b : s.blocks) n += VoxelGeometry.of(b.parts).size();
        return n;
    }

    /** Bright (Baughn 2026-11-29: brighter pictures), from above at yaw and pitch. */
    static Raster pic(Scene s, double yaw, double pitch, int size) {
        Raster r = new Raster(size, 0xFFE4E8EE);
        r.ambient = 0.7;
        r.direct = 0.5;
        r.headlight = 0.4;
        r.draw(faces(s), VoxelPreviewTest.SAMPLE, yaw, -pitch, s.fit);   // (Raster: a negative pitch looks from above)
        return r;
    }

    static Raster far(Scene s, double[] fit, double yaw, double pitch) {
        double[] keep = s.fit;
        s.fit = fit;
        Raster r = up(pic(s, yaw, pitch, 80), 3);
        s.fit = keep;
        return r;
    }

    /** Scaled up n times, nearest. */
    static Raster up(Raster r, int n) {
        Raster o = new Raster(r.size * n, 0);
        for (int y = 0; y < o.size; y++) for (int x = 0; x < o.size; x++) o.rgb[y * o.size + x] = r.rgb[(y / n) * r.size + x / n];
        return o;
    }

    /** Rows of pictures under column captions, a caption before each row (if the fonts allow). */
    static void sheet(Path out, String title, String[] cols, List<String> rows, List<List<Raster>> pics) throws Exception {
        int s = pics.get(0).get(0).size, gap = 6, left = 150, top = 46;
        int W = left + cols.length * (s + gap), H = top + rows.size() * (s + gap);
        var img = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, W, H);
        for (int r = 0; r < rows.size(); r++)
            for (int c = 0; c < pics.get(r).size(); c++) img.setRGB(left + c * (s + gap), top + r * (s + gap), s, s, pics.get(r).get(c).rgb, 0, s);
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(java.awt.Color.BLACK);
            g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 16));
            g.drawString(title, 8, 18);
            g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 14));
            for (int c = 0; c < cols.length; c++) g.drawString(cols[c], left + c * (s + gap) + 6, top - 8);
            for (int r = 0; r < rows.size(); r++) g.drawString(rows.get(r), 8, top + r * (s + gap) + s / 2);
        } catch (Throwable t) {
            System.err.println("no captions: " + t);
        }
        g.dispose();
        javax.imageio.ImageIO.write(img, "png", out.toFile());
    }

    static final String[] PAIR = {"joined", "not joined"};

    /** Every tier's tee, near (Baughn 2026-12-02: the joints must cover the whole joint on the thick tiers): spliced,
     *  from either side of the branch, and merely touching; -PcadPreviews=DIR writes cable-look-tees.png. */
    @Test
    void everyTiersTee() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        List<List<Raster>> rows = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int t = 0; t < CablePart.TIERS.length; t++) {
            CableSpec spec = CableSpec.power(t) ? CableSpec.preset(t) : null;
            Scene j = tee(t, spec, true), u = tee(t, spec, false);
            for (Scene sc : List.of(j, u)) sc.fit = new double[]{2, 0, 4, 14, 4, 16};
            rows.add(List.of(pic(j, 30, 40, 280), pic(j, 150, 40, 280), pic(u, 30, 40, 280)));
            names.add(CablePart.TIERS[t].name().replace(" Cable", ""));
        }
        sheet(Path.of(dir, "cable-look-tees.png"), "Every tier's tee", new String[]{"spliced", "spliced, from the other side", "touching"}, names, rows);
    }

    @Test
    void cableLook() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        StringBuilder counts = new StringBuilder("scene\tjoined quads\tunjoined quads\n");
        // near: one sheet of the basic layouts, joined | not joined
        {
            List<List<Raster>> rows = new ArrayList<>();
            List<String> names = new ArrayList<>();
            Object[][] pairs = {{"side by side", (java.util.function.Function<Boolean, Scene>) j -> parallel(LV, null, j), 28.0, 42.0},
                {"end to end", (java.util.function.Function<Boolean, Scene>) CableLookPreviewTest::butt, 25.0, 40.0},
                {"tee", (java.util.function.Function<Boolean, Scene>) j -> tee(LV, null, j), 30.0, 45.0}};
            for (Object[] p : pairs) {
                @SuppressWarnings("unchecked") var make = (java.util.function.Function<Boolean, Scene>) p[1];
                Scene sj = make.apply(true), su = make.apply(false);
                rows.add(List.of(pic(sj, (double) p[2], (double) p[3], 360), pic(su, (double) p[2], (double) p[3], 360)));
                names.add((String) p[0]);
                counts.append(p[0]).append('\t').append(quads(sj)).append('\t').append(quads(su)).append('\n');
            }
            sheet(Path.of(dir, "cable-look-near.png"), "BONDED, LV (48 V brown): joined | not joined", PAIR, names, rows);
        }
        // a device pin: ending on it, tapping its contact, passing over it
        {
            List<Raster> row = new ArrayList<>();
            StringBuilder q = new StringBuilder("pin (ends | taps | passes)");
            for (int mode = 0; mode < 3; mode++) {
                row.add(pic(pin(mode), -40, 40, 360));
                q.append('\t').append(quads(pin(mode)));
            }
            counts.append(q).append('\n');
            sheet(Path.of(dir, "cable-look-pin.png"), "A device pin (body and pin: mocks)", new String[]{"joined: ends on the pin", "joined: taps the contact",
                "not joined: passes over"}, List.of(""), List.of(row));
        }
        // sizes: signal, LV, HV, 1 kV, VHV, thermal; tee and side by side
        {
            int[] tiers = {0, 1, 3, CablePart.KV, 4, 5};
            String[] tn = {"Signal 1x1", "LV 2x1", "HV 3x1", "1kV 3x1", "VHV 4x2", "Thermal 4x4"};
            List<List<Raster>> rows = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (int i = 0; i < tiers.length; i++) {
                int t = tiers[i];
                CableSpec spec = CableSpec.power(t) ? CableSpec.preset(t) : null;
                List<Raster> row = new ArrayList<>(List.of(pic(tee(t, spec, true), 30, 45, 260), pic(tee(t, spec, false), 30, 45, 260)));
                if (t == 0) {   // (a 1-voxel cable can't lie against a block face with a valid end: no side-by-side pair)
                    row.add(new Raster(260, 0xFFFFFFFF));
                    row.add(new Raster(260, 0xFFFFFFFF));
                } else {
                    row.add(pic(parallel(t, spec, true), 28, 42, 260));
                    row.add(pic(parallel(t, spec, false), 28, 42, 260));
                }
                rows.add(row);
                names.add(tn[i]);
                counts.append(tn[i]).append(" tee\t").append(quads(tee(t, spec, true))).append('\t').append(quads(tee(t, spec, false))).append('\n');
            }
            sheet(Path.of(dir, "cable-look-sizes.png"), "Sizes", new String[]{"tee joined", "tee touching", "side by side joined", "not joined"}, names, rows);
        }
        // jacket colours
        {
            int[][] specs = {{LV, CableSpec.BROWN}, {LV, CableSpec.BLACK}, {LV, 0}, {LV, 4}, {LV, 11}, {CablePart.KV, CableSpec.RED}};
            String[] cn = {"brown (48V)", "black", "white", "yellow", "blue", "1kV twist"};
            List<List<Raster>> rows = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (int i = 0; i < specs.length; i++) {
                CableSpec spec = new CableSpec(4, specs[i][1]);
                int t = specs[i][0];
                rows.add(List.of(pic(tee(t, spec, true), 30, 45, 240), pic(tee(t, spec, false), 30, 45, 240),
                    pic(parallel(t, spec, true), 28, 42, 240), pic(parallel(t, spec, false), 28, 42, 240)));
                names.add(cn[i]);
            }
            sheet(Path.of(dir, "cable-look-colours.png"), "Jacket colours", new String[]{"tee joined", "tee touching", "side by side joined", "not joined"}, names, rows);
        }
        // far: about 40 px a block on screen, shown 3x
        {
            List<Raster> row = new ArrayList<>();
            for (boolean j : new boolean[]{true, false}) row.add(far(tee(LV, null, j), new double[]{-8, 0, -6, 24, 4, 34}, 30, 45));
            for (boolean j : new boolean[]{true, false}) row.add(far(parallel(LV, null, j), new double[]{-2, 0, -4, 34, 6, 36}, 28, 42));
            for (boolean j : new boolean[]{true, false}) row.add(far(butt(j), new double[]{-4, 0, -10, 36, 4, 26}, 25, 40));
            sheet(Path.of(dir, "cable-look-far.png"), "Far (about 40 px a block on screen, shown 3x)", new String[]{"tee joined", "tee touching", "pair joined",
                "pair not joined", "run", "butted"}, List.of(""), List.of(row));
        }
        java.nio.file.Files.writeString(Path.of(dir, "cable-look-counts.txt"), counts.toString());
    }
}
