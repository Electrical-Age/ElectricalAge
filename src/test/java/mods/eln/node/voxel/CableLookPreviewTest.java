package mods.eln.node.voxel;

import net.minecraft.resources.Identifier;
import org.erisia.cad.Box;
import org.erisia.cad.Face;
import org.erisia.cad.Flat;
import org.erisia.cad.Model;
import org.erisia.cad.Solid;
import org.erisia.cad.preview.Raster;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Design prototype (cable look, joined vs merely touching; not shipped): previews of how a cable could show whether it
 * is joined to what it touches, now that stored joints alone decide links. Each scene is drawn twice with identical
 * parts and camera, once with the joints of a joined layout and once without, in four looks:
 * <ul>
 * <li>TODAY: VoxelGeometry as it is (its sleeves come from geometry, not joints);</li>
 * <li>MARKS: joint marks only, from the piece's joints (sleeve at a splice, a bridge band at a touch, a ferrule at a
 * terminal), in the jacket's own colour as today's sleeve;</li>
 * <li>BONDED: joint marks in the jacket's colour with a tinned ring round their middle, a dark rim painted along every jacket's top edges, and an end with no joint drawn
 * half a voxel short (a butt or an end on another cable then shows a gap);</li>
 * <li>STOOD: BONDED, plus a cable lying over another cable or a pipe stands a voxel off it on a pale insulator pad.</li>
 * </ul>
 * -PcadPreviews=DIR writes cable-look-*.png and cable-look-counts.txt there.
 */
public class CableLookPreviewTest {
    enum Look { TODAY, MARKS, BONDED, STOOD }

    /** A block of the scene: its place (blocks) and its parts. */
    record Blk(int bx, int by, int bz, List<VoxelPart> parts) {
    }

    /** A cable drawn over something (a crossing, a pipe): a mock of the planned resting cables, as a sweep. */
    record Over(int bx, int by, int bz, CablePart c, double[][] pts, double lift, double[] padLo, double[] padHi) {
    }

    /** A scene: blocks, cables lying over, mock boxes (a device's body and pins: drawn by the six-node renderer in play). */
    static final class Scene {
        final List<Blk> blocks = new ArrayList<>();
        final List<Over> overs = new ArrayList<>();
        final List<double[]> mock = new ArrayList<>();   // {x0 y0 z0 x1 y1 z1 rgb} world px
        /** The pin's contact centre in block (0, 0, 0) (block voxels): what the server resolves a pin joint's slot and
         *  edge to (VoxelNode.pinGeometry), as the joint itself carries no point. */
        double[] pinContact;
        double[] fit;
    }

    static final Identifier PLAIN = VoxelGeometry.PLAIN;
    static final int TIN = VoxelGeometry.rgb(0.60f, 0.60f, 0.57f);
    static final int PAD = VoxelGeometry.rgb(0.93f, 0.89f, 0.78f);

    // --- joints in CableLinks' format ---

    static int[] cont(int end, int dx, int dy, int dz, int id, int otherEnd) {
        return new int[]{CableLinks.CONT, end, dx, dy, dz, id, otherEnd};
    }

    static int[] splice(int end, int id, int x, int y, int z) {
        return new int[]{CableLinks.SPLICE, end, 0, 0, 0, id, x, y, z};
    }

    static int[] touch(int dx, int dy, int dz, int id) {
        return new int[]{CableLinks.TOUCH, -1, dx, dy, dz, id};
    }

    /** A pin's joint as connectPins records it: on the piece's body (end -1), naming the slot and edge, no point. */
    static int[] pinJoint() {
        return new int[]{CableLinks.TERM_ELEMENT, -1, 0, 0, 0, 6, 0, 0};
    }

    static CablePart cable(int tier, CableSpec spec, int id, int... pts) {
        CablePart c = spec != null ? new CablePart(tier, spec, 0, pts) : new CablePart(tier, 0, pts);
        c.id = id;
        if (!c.valid()) throw new IllegalArgumentException("invalid piece " + java.util.Arrays.toString(pts));
        return c;
    }

    // --- marks: what the server would publish per piece (kind, end, point), then how a block draws them ---

    /**
     * A mark to draw round piece c (block-local voxels): SLEEVE round c at p (a splice's end on its line), BRIDGE c's
     * half of a band across a touch (from c's far side to the face at p), FERRULE at c's end e.
     */
    record Mark(int kind, CablePart c, int end, double[] p) {
        static final int SLEEVE = 0, BRIDGE = 1, FERRULE = 2;
    }

    /** The marks block b draws, from its pieces' joints (the server's view: it knows every piece's id and box). */
    static List<Mark> marks(Scene s, Blk b) {
        List<Mark> out = new ArrayList<>();
        for (VoxelPart vp : b.parts) {
            if (!(vp instanceof CablePart c) || c.isKnuckle()) continue;
            for (int[] j : c.joints) {
                switch (CableLinks.kind(j)) {
                    case CableLinks.SPLICE -> {
                        for (VoxelPart o : b.parts)
                            if (o instanceof CablePart t && t.id == j[5]) out.add(new Mark(Mark.SLEEVE, t, -1, new double[]{j[6], j[7], j[8]}));
                    }
                    case CableLinks.TOUCH -> {
                        // the point: the middle of the stretch both bodies share, on the face between the blocks
                        CablePart o = find(s, b.bx + j[2], b.by + j[3], b.bz + j[4], j[5]);
                        if (o == null) continue;
                        int[] mine = c.boxes().get(0), theirs = o.boxes().get(0);
                        double[] p = new double[3];
                        int faceAxis = j[2] != 0 ? 0 : j[3] != 0 ? 1 : 2;
                        for (int a = 0; a < 3; a++) {
                            int off = a == 0 ? j[2] : a == 1 ? j[3] : j[4];
                            double lo = Math.max(mine[a], theirs[a] + 16 * off), hi = Math.min(mine[a + 3], theirs[a + 3] + 16 * off);
                            p[a] = (lo + hi) / 2;
                        }
                        p[faceAxis] = (faceAxis == 0 ? j[2] : faceAxis == 1 ? j[3] : j[4]) > 0 ? 16 : 0;
                        out.add(new Mark(Mark.BRIDGE, c, faceAxis, p));
                    }
                    case CableLinks.TERM_ELEMENT, CableLinks.TERM_FITTING, CableLinks.TERM_NEIGHBOUR -> {
                        if (j[1] >= 0) {
                            int[] e = c.ends()[j[1]];
                            out.add(new Mark(Mark.FERRULE, c, j[1], new double[]{e[0], e[1], e[2]}));
                            continue;
                        }
                        // a body joint (a pin, a fitting): at its point (a fitting's is in the joint, a pin's the server
                        // resolves); near an end a ferrule there, else a clamp round the cable at the point (a tap)
                        double[] at = CableLinks.kind(j) == CableLinks.TERM_FITTING ? new double[]{j[2], j[3], j[4]} : s.pinContact;
                        if (at == null) continue;
                        int along = alongAt(c, at);
                        int done = -1;
                        for (int e = 0; e < 2; e++) {
                            int[] pe = c.ends()[e];
                            double d = 0;
                            for (int a = 0; a < 3; a++) if (a != CablePart.normalAxis(c.face)) d += Math.abs(pe[a] - at[a]);
                            if (d <= 2) done = e;
                        }
                        if (done >= 0) {
                            int[] e = c.ends()[done];
                            out.add(new Mark(Mark.FERRULE, c, done, new double[]{e[0], e[1], e[2]}));
                        } else {
                            double[] q = {c.points[0], c.points[1], c.points[2]};
                            q[along] = at[along];
                            out.add(new Mark(Mark.SLEEVE, c, -1, q));
                        }
                    }
                    default -> {
                    }
                }
            }
        }
        return out;
    }

    static CablePart find(Scene s, int bx, int by, int bz, int id) {
        for (Blk b : s.blocks)
            if (b.bx == bx && b.by == by && b.bz == bz)
                for (VoxelPart p : b.parts) if (p instanceof CablePart c && c.id == id) return c;
        return null;
    }

    /** The axis piece c runs along at point p (its segment through p). */
    static int alongAt(CablePart c, double[] p) {
        int[] q = c.points;
        for (int i = 3; i < q.length; i += 3) {
            boolean in = true;
            for (int a = 0; a < 3; a++) if (p[a] < Math.min(q[i - 3 + a], q[i + a]) - 1e-6 || p[a] > Math.max(q[i - 3 + a], q[i + a]) + 1e-6) in = false;
            if (in) for (int a = 0; a < 3; a++) if (q[i - 3 + a] != q[i + a]) return a;
        }
        return q[0] != q[3] ? 0 : q[1] != q[4] ? 1 : 2;
    }

    /** The box of c's segment through p. */
    static int[] boxAt(CablePart c, double[] p) {
        int[] q = c.points;
        List<int[]> boxes = c.boxes();
        for (int i = 3; i < q.length; i += 3) {
            boolean in = true;
            for (int a = 0; a < 3; a++) if (p[a] < Math.min(q[i - 3 + a], q[i + a]) - 1e-6 || p[a] > Math.max(q[i - 3 + a], q[i + a]) + 1e-6) in = false;
            if (in) return boxes.get(i / 3 - 1);
        }
        return boxes.get(0);
    }

    static void drawMark(Model m, Mark k, Look look, Map<Solid, CablePart> owner) {
        CablePart c = k.c;
        boolean metal = look != Look.MARKS;
        // the sleeve in the jacket's colour (today's splice), so a joint reads as more of the same cable from afar;
        // BONDED and STOOD add a tinned ring round its middle, which reads up close on any jacket (2026-12-02: an
        // all-tin band near the floor's grey vanished at 40 px a block and the joined tee read as broken)
        int argb = c.tierInfo().bus() ? VoxelGeometry.rgb(0.62f, 0.38f, 0.80f) : VoxelGeometry.insulation(c);
        Identifier sprite = VoxelGeometry.cableSprite(c.tier);
        if (CableSpec.twisted(c.tier)) {
            sprite = VoxelGeometry.cableSprite(1);
            argb = VoxelGeometry.rgb(0.86f, 0.66f, 0.26f);
        }
        int n = CablePart.normalAxis(c.face);
        double g = 0.45;
        int along = alongAt(c, k.p);
        int[] bx = boxAt(c, k.p);
        int w = 3 - n - along;
        double[] lo = new double[3], hi = new double[3];
        lo[n] = bx[n] + 0.05;
        hi[n] = bx[n + 3] + g;
        switch (k.kind) {
            case Mark.SLEEVE -> {
                lo[along] = k.p[along] - 1.5;
                hi[along] = k.p[along] + 1.5;
                lo[w] = bx[w] - g;
                hi[w] = bx[w + 3] + g;
            }
            case Mark.BRIDGE -> {
                int fa = k.end;   // (the axis across the face between the blocks)
                lo[along] = k.p[along] - 1.5;
                hi[along] = k.p[along] + 1.5;
                if (k.p[fa] >= 16) {
                    lo[fa] = bx[fa] - g;
                    hi[fa] = 16;
                } else {
                    lo[fa] = 0;
                    hi[fa] = bx[fa + 3] + g;
                }
            }
            default -> {   // FERRULE: a band round the end, 1.5 voxels long
                int[] e = c.ends()[k.end];
                int[] other = c.ends()[1 - k.end];
                double dir = Math.signum(other[along] - e[along]);
                double a0 = e[along], a1 = e[along] + dir * 1.5;
                lo[along] = Math.min(a0, a1);
                hi[along] = Math.max(a0, a1);
                lo[w] = bx[w] - g;
                hi[w] = bx[w + 3] + g;
            }
        }
        for (int a = 0; a < 3; a++) {
            lo[a] = Math.max(0, lo[a]);
            hi[a] = Math.min(16, hi[a]);
        }
        VoxelGeometry.boxD(m, lo, hi, sprite).named("mark").argb(argb);
        if (metal) {
            double mid = (lo[along] + hi[along]) / 2;
            double[] rlo = lo.clone(), rhi = hi.clone();
            rlo[along] = mid - 0.4;
            rhi[along] = mid + 0.4;
            rhi[n] += 0.15;
            if (rlo[w] > 0) rlo[w] -= 0.15;
            if (rhi[w] < 16) rhi[w] += 0.15;
            // (a bridge's ring ends on the face between the blocks, as its sleeve does)
            if (k.kind == Mark.BRIDGE) {
                rlo[k.end] = Math.max(lo[k.end] - (lo[k.end] > 0 ? 0.15 : 0), 0);
                rhi[k.end] = Math.min(hi[k.end] + (hi[k.end] < 16 ? 0.15 : 0), 16);
            }
            VoxelGeometry.boxD(m, rlo, rhi, PLAIN).named("mark ring").argb(TIN);
        }
    }

    // --- the block's faces in a look ---

    /** A face of piece c gets the rim: its material names the half width, for the sampler. */
    static final String RIM = "rim|";

    static List<Face> blockFaces(Scene s, Blk b, Look look, int[] count) {
        List<Face> out = new ArrayList<>();
        double ox = 16 * b.bx, oy = 16 * b.by, oz = 16 * b.bz;
        if (look == Look.TODAY) {
            for (VoxelGeometry.Quad q : VoxelGeometry.of(b.parts)) {
                double[] p = new double[12];
                for (int i = 0; i < 12; i++) p[i] = q.xyz()[i] * 16 + (i % 3 == 0 ? ox : i % 3 == 1 ? oy : oz);
                out.add(Flat.face(p, q.uv(), q.argb(), q.sprite().toString(), ""));
            }
            count[0] += out.size();
            return out;
        }
        Model m = new Model();
        Map<Solid, CablePart> owner = new IdentityHashMap<>();
        boolean[] adapters = new boolean[6];
        List<int[]> cableBoxes = new ArrayList<>();
        for (VoxelPart p : b.parts) {
            int first = m.solids.size();
            VoxelGeometry.draw(m, p, b.parts, null, adapters, cableBoxes);
            if (p instanceof CablePart c) for (int i = first; i < m.solids.size(); i++) owner.put(m.solids.get(i), c);
        }
        for (Mark k : marks(s, b)) drawMark(m, k, look, owner);
        boolean rim = look != Look.MARKS;
        // ends with no joint, drawn short (BONDED, STOOD): {piece, axis, end coordinate, how far}
        List<double[]> pulls = new ArrayList<>();
        List<CablePart> pulled = new ArrayList<>();
        if (rim)
            for (VoxelPart vp : b.parts) {
                if (!(vp instanceof CablePart c) || c.isKnuckle()) continue;
                for (int e = 0; e < 2; e++) {
                    boolean joined = false;
                    for (int[] j : c.joints) joined |= j[1] == e;
                    if (joined) continue;
                    int[] pt = c.ends()[e], other = c.ends()[1 - e];
                    int along = alongAt(c, new double[]{pt[0], pt[1], pt[2]});
                    double dir = Math.signum(pt[along] - other[along]);   // (outward)
                    double pull = 0;
                    if (pt[along] == 0 || pt[along] == 16) pull = 0.5;   // (a butt across the face)
                    for (VoxelPart op : b.parts)   // (an end on another body here: back to its side, and half a voxel more)
                        if (op != c && op instanceof CablePart o)
                            for (int[] ob : o.boxes()) {
                                boolean in = true;
                                for (int a = 0; a < 3; a++) if (pt[a] < ob[a] || pt[a] > ob[a + 3]) in = false;
                                if (in) pull = Math.max(pull, (dir > 0 ? pt[along] - ob[along] : ob[along + 3] - pt[along]) + 1);
                            }
                    if (pull > 0) {
                        pulls.add(new double[]{along, pt[along], dir * pull});
                        pulled.add(c);
                    }
                }
            }
        m.emit(f -> {
            double[] p = f.xyz.clone();
            CablePart c = owner.get(f.solid);
            if (c != null)
                for (int i = 0; i < pulls.size(); i++) {
                    if (pulled.get(i) != c) continue;
                    int a = (int) pulls.get(i)[0];
                    double at = pulls.get(i)[1], by = pulls.get(i)[2];
                    // (clamped back to the new end: the drawn box may already stop short of the point, trimmed where
                    // another cable box covers it)
                    double end = at - by, dir = Math.signum(by);
                    for (int v = 0; v < f.n; v++) {
                        double x = p[3 * v + a];
                        if (Math.abs(x - at) <= Math.abs(by) + 2 && (x - end) * dir > 1e-9) p[3 * v + a] = end;
                    }
                }
            for (int i = 0; i < p.length; i++) p[i] += i % 3 == 0 ? ox : i % 3 == 1 ? oy : oz;
            Object mat = f.solid.material.toString();
            if (rim && c != null && !CableSpec.twisted(c.tier) && f.uv != null) mat = RIM + c.tierInfo().width() / 2.0 + "|" + mat;
            out.add(Flat.face(p, f.uv, f.solid.argb, mat, ""));
        });
        count[0] += out.size();
        return out;
    }

    static List<Face> overFaces(Over o, Look look, int[] count) {
        Model m = new Model();
        double lift = look == Look.STOOD ? o.lift : 0;
        double[][] pts = new double[o.pts.length][];
        for (int i = 0; i < pts.length; i++) {
            pts[i] = o.pts[i].clone();
            if (pts[i][1] > 0.01) pts[i][1] += lift * Math.min(1, pts[i][1] / Math.max(1e-6, maxY(o.pts)));
        }
        double[][] nrm = new double[pts.length][];
        for (int i = 0; i < pts.length; i++) nrm[i] = new double[]{0, 1, 0};
        CablePart c = o.c;
        int argb = VoxelGeometry.insulation(c);
        VoxelGeometry.sweep(m, new CablePart.Drawn(0, 1, pts, nrm, null), c.tierInfo().width(), c.tierInfo().height(), VoxelGeometry.cableSprite(c.tier), argb);
        if (look == Look.STOOD && o.padLo != null) VoxelGeometry.boxD(m, o.padLo, o.padHi, PLAIN).named("pad").argb(PAD);
        boolean rim = look != Look.TODAY && look != Look.MARKS;
        List<Face> out = new ArrayList<>();
        double ox = 16 * o.bx, oy = 16 * o.by, oz = 16 * o.bz;
        m.emit(f -> {
            double[] p = f.xyz.clone();
            for (int i = 0; i < p.length; i++) p[i] += i % 3 == 0 ? ox : i % 3 == 1 ? oy : oz;
            Object mat = f.solid.material.toString();
            if (rim && !"pad".equals(f.solid.name) && !CableSpec.twisted(c.tier)) mat = RIM + c.tierInfo().width() / 2.0 + "|" + mat;
            out.add(Flat.face(p, f.uv, f.solid.argb, mat, ""));
        });
        count[0] += out.size();
        return out;
    }

    static double maxY(double[][] pts) {
        double y = 0;
        for (double[] p : pts) y = Math.max(y, p[1]);
        return y;
    }

    static List<Face> sceneFaces(Scene s, Look look, int[] count) {
        List<Face> out = new ArrayList<>();
        for (Blk b : s.blocks) out.addAll(blockFaces(s, b, look, count));
        for (Over o : s.overs) out.addAll(overFaces(o, look, count));
        // the floor (stone-light) and the mock boxes
        double[] f = s.fit;
        out.addAll(new Box(f[0] - 8, -2, f[2] - 8, f[3] + 8, 0, f[5] + 8).material(PLAIN.toString()).argb(VoxelGeometry.rgb(0.50f, 0.50f, 0.49f)).faces());
        for (double[] k : s.mock)
            out.addAll(new Box(k[0], k[1], k[2], k[3], k[4], k[5]).material(PLAIN.toString()).argb((int) (long) k[6]).faces());
        return out;
    }

    // --- pictures ---

    static final Raster.Sampler SAMPLE = (f, u, v) -> {
        String mat = (String) f.material();
        double half = -1;
        if (mat.startsWith(RIM)) {
            String[] parts = mat.split("\\|");
            half = Double.parseDouble(parts[1]);
            mat = parts[2];
        }
        int[] s = VoxelPreviewTest.sprite(mat);
        int w = s[s.length - 2], h = s[s.length - 1];
        int x = Math.max(0, Math.min(w - 1, (int) (u * w))), y = Math.max(0, Math.min(h - 1, (int) (v * h)));
        int col = Raster.tint(s[y * w + x], f.argb());
        if (half > 0) {
            // the rim: the top's outer 0.3 voxel and the side's top 0.3 voxel (the strip's u: 1/32 a voxel across the
            // top, 1/16 a voxel down the sides), darkened; a per-width jacket sprite in play
            double d = Math.abs(u - 0.25) * 32;
            double rimW = Math.min(0.25, half * 0.4);
            if (d > half - rimW && d < half + 2 * rimW) col = Raster.tint(col, 0xFF707070);
        }
        return col;
    };

    static Raster pic(List<Face> faces, double[] fit, double yaw, double pitch, int size) {
        Raster r = new Raster(size, 0xFFE4E8EE);
        r.ambient = 0.7;
        r.direct = 0.5;
        r.headlight = 0.4;
        r.draw(faces, SAMPLE, yaw, -pitch, fit);   // (Raster: negative pitch looks from above)
        return r;
    }

    /** One row per look, columns joined | unjoined, with captions if the fonts allow. */
    static void sheet(Path out, String title, String[] cols, List<String> rows, List<List<Raster>> pics) throws Exception {
        int s = pics.get(0).get(0).size, gap = 6, left = 150, top = 46;
        int W = left + cols.length * (s + gap), H = top + rows.size() * (s + gap);
        var img = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, W, H);
        for (int r = 0; r < rows.size(); r++)
            for (int c = 0; c < cols.length; c++) img.setRGB(left + c * (s + gap), top + r * (s + gap), s, s, pics.get(r).get(c).rgb, 0, s);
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

    // --- the scenes (joined: with the joints; unjoined: the same parts without) ---

    static final int LV = 1;

    /** Two parallel cables side by side in neighbouring blocks, each two blocks long (CONT along). */
    static Scene parallel(int tier, CableSpec spec, boolean joined) {
        Scene s = new Scene();
        int w = spec != null ? spec.width(tier) : CablePart.TIERS[tier].width();
        int lo = w / 2, hi = w - w / 2;
        int xa = 16 - hi, xb = lo;
        CablePart a0 = cable(tier, spec, 1, xa, 0, 0, xa, 0, 16), a1 = cable(tier, spec, 2, xa, 0, 0, xa, 0, 16);
        CablePart b0 = cable(tier, spec, 3, xb, 0, 0, xb, 0, 16), b1 = cable(tier, spec, 4, xb, 0, 0, xb, 0, 16);
        a0.joints.add(cont(1, 0, 0, 1, 2, 0));
        a1.joints.add(cont(0, 0, 0, -1, 1, 1));
        b0.joints.add(cont(1, 0, 0, 1, 4, 0));
        b1.joints.add(cont(0, 0, 0, -1, 3, 1));
        if (joined) {
            a0.joints.add(touch(1, 0, 0, 3));
            b0.joints.add(touch(-1, 0, 0, 1));
        }
        s.blocks.add(new Blk(0, 0, 0, List.of(a0)));
        s.blocks.add(new Blk(0, 0, 1, List.of(a1)));
        s.blocks.add(new Blk(1, 0, 0, List.of(b0)));
        s.blocks.add(new Blk(1, 0, 1, List.of(b1)));
        s.fit = new double[]{8, 0, 6, 24, 4, 26};
        return s;
    }

    /** Two runs end to end across a block face: one run (CONT) or two butted. */
    static Scene butt(boolean joined) {
        Scene s = new Scene();
        CablePart a = cable(LV, null, 1, 2, 0, 8, 16, 0, 8), b = cable(LV, null, 2, 0, 0, 8, 14, 0, 8);
        if (joined) {
            a.joints.add(cont(1, 1, 0, 0, 2, 0));
            b.joints.add(cont(0, -1, 0, 0, 1, 1));
        }
        s.blocks.add(new Blk(0, 0, 0, List.of(a)));
        s.blocks.add(new Blk(1, 0, 0, List.of(b)));
        s.fit = new double[]{8, 0, 2, 24, 4, 14};
        return s;
    }

    /** A main run and a branch whose end lies on the main's line: spliced, or merely touching. */
    static Scene tee(boolean joined) {
        Scene s = new Scene();
        CablePart main = cable(LV, null, 1, 0, 0, 8, 16, 0, 8), br = cable(LV, null, 2, 8, 0, 8, 8, 0, 16);
        CablePart br1 = cable(LV, null, 3, 8, 0, 0, 8, 0, 12);
        br.joints.add(cont(1, 0, 0, 1, 3, 0));
        br1.joints.add(cont(0, 0, 0, -1, 2, 1));
        if (joined) br.joints.add(splice(0, 1, 8, 0, 8));
        s.blocks.add(new Blk(0, 0, 0, List.of(main, br)));
        s.blocks.add(new Blk(0, 0, 1, List.of(br1)));
        s.fit = new double[]{0, 0, 2, 16, 4, 26};
        return s;
    }

    /** A cable lying over the main run (the planned resting cables; a mock): no joint, on a pad in STOOD. */
    static Scene crossing() {
        Scene s = new Scene();
        CablePart main = cable(LV, null, 1, 0, 0, 8, 16, 0, 8);
        s.blocks.add(new Blk(0, 0, 0, List.of(main)));
        CablePart over = cable(LV, null, 2, 8, 0, 0, 8, 0, 16);
        List<double[]> pts = new ArrayList<>();
        for (int i = 0; i <= 40; i++) {
            double z = i * 26.0 / 40;
            double t = Math.abs(z - 8);
            double y = t < 1.6 ? 1 : t < 5.5 ? 1 - 0.5 * (1 - Math.cos(Math.PI * (t - 1.6) / 3.9)) : 0;
            pts.add(new double[]{8, y, z});
        }
        s.overs.add(new Over(0, 0, 0, over, pts.toArray(new double[0][]), 1, new double[]{7.3, 1.0, 7.3}, new double[]{8.7, 2.0, 8.7}));
        s.fit = new double[]{0, 0, 2, 16, 4, 26};
        return s;
    }

    /** A device off centre with a pin toward +x (body and pin: mocks after VoxelNode.pinGeometry), and a cable. */
    static Scene pin(int mode) {
        boolean joined = mode == 0;
        Scene s = new Scene();
        int grey = VoxelGeometry.rgb(0.42f, 0.46f, 0.52f), pinC = VoxelGeometry.rgb(0.30f, 0.30f, 0.32f);
        s.mock.add(new double[]{5, 0, 5, 11, 2.5, 11, grey});
        s.mock.add(new double[]{11, 0, 7, 12, 1, 9, pinC});
        if (joined) {
            CablePart c = cable(LV, null, 1, 12, 0, 8, 16, 0, 8), c1 = cable(LV, null, 2, 0, 0, 8, 12, 0, 8);
            c.joints.add(pinJoint());
            c.joints.add(cont(1, 1, 0, 0, 2, 0));
            c1.joints.add(cont(0, -1, 0, 0, 1, 1));
            s.blocks.add(new Blk(0, 0, 0, List.of(c)));
            s.blocks.add(new Blk(1, 0, 0, List.of(c1)));
        } else {
            // passing over the pin's contact voxel (x 12..13): tapped (the joint) or not
            CablePart c = cable(LV, null, 1, 13, 0, 0, 13, 0, 16);
            if (mode == 1) c.joints.add(pinJoint());
            s.blocks.add(new Blk(0, 0, 0, List.of(c)));
            s.blocks.add(new Blk(1, 0, 0, List.of()));
        }
        s.pinContact = new double[]{12.5, 0, 8};
        s.fit = new double[]{4, 0, 1, 22, 4, 15};
        return s;
    }

    /** A cable laid over a large alloy pipe (a mock of the planned resting cables). */
    static Scene onPipe() {
        Scene s = new Scene();
        s.blocks.add(new Blk(0, 0, 0, List.of(new PipePart(2, new int[]{0, 3, 8, 16, 3, 8}))));
        CablePart over = cable(LV, null, 2, 8, 0, 0, 8, 0, 16);
        List<double[]> pts = new ArrayList<>();
        for (int i = 0; i <= 48; i++) {
            double z = i * 16.0 / 48;
            double t = Math.abs(z - 8);
            double y = t < 2.6 ? 3 + Math.sqrt(Math.max(0, 9 - t * t)) : t < 7 ? 3 + Math.sqrt(9 - 6.76) * (1 - (t - 2.6) / 4.4) - 0.0 : 0;
            if (t >= 2.6) y = Math.max(0, 3 + Math.sqrt(9 - 6.76) - (t - 2.6) * 1.0);
            pts.add(new double[]{8, y, z});
        }
        s.overs.add(new Over(0, 0, 0, over, pts.toArray(new double[0][]), 1, new double[]{7.3, 5.9, 7.2}, new double[]{8.7, 7.0, 8.8}));
        s.fit = new double[]{0, 0, 0, 16, 8, 16};
        return s;
    }

    static final double[][] VIEW = {{32, 38}};

    @Test
    void cableLook() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        StringBuilder counts = new StringBuilder("scene\tlook\tjoined quads\tunjoined quads\tz-fights\n");
        Look[] looks = Look.values();
        record Pair(String name, String title, java.util.function.Function<Boolean, Scene> make, double yaw, double pitch, Look[] looks) {
        }
        List<Pair> pairs = List.of(
            new Pair("parallel", "Two LV cables side by side across a block face", j -> parallel(LV, null, j), 28, 42, new Look[]{Look.TODAY, Look.MARKS, Look.BONDED}),
            new Pair("butt", "Two LV runs end to end across a block face", CableLookPreviewTest::butt, 25, 40, new Look[]{Look.TODAY, Look.MARKS, Look.BONDED}),
            new Pair("tee", "A branch end on a run: spliced | touching", CableLookPreviewTest::tee, 30, 45, new Look[]{Look.TODAY, Look.MARKS, Look.BONDED}),
            new Pair("tee-vs-crossing", "Spliced tee | a cable lying over (mock)", j -> j ? tee(true) : crossing(), 30, 30, new Look[]{Look.TODAY, Look.BONDED, Look.STOOD}));
        for (Pair p : pairs) {
            List<List<Raster>> rows = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (Look look : p.looks) {
                int[] cj = new int[1], cu = new int[1];
                Scene sj = p.make.apply(true), su = p.make.apply(false);
                List<Face> fj = sceneFaces(sj, look, cj), fu = sceneFaces(su, look, cu);
                int fights = 0;
                for (Scene sc : new Scene[]{sj, su})
                    for (Blk b : sc.blocks) fights += org.erisia.cad.Checker.fights(blockFaces(sc, b, look, new int[1])).size();
                counts.append(p.name).append('\t').append(look).append('\t').append(cj[0]).append('\t').append(cu[0]).append('\t').append(fights).append('\n');
                rows.add(List.of(pic(fj, sj.fit, p.yaw, p.pitch, 360), pic(fu, sj.fit, p.yaw, p.pitch, 360)));
                names.add(look.name());
            }
            String[] cols = p.name.equals("tee-vs-crossing") ? new String[]{"joined (splice)", "not joined (lying over)"} : new String[]{"joined", "not joined"};
            sheet(Path.of(dir, "cable-look-" + p.name + ".png"), p.title, cols, names, rows);
        }
        // a device pin: a cable ending on it (joined), passing over its contact tapped (joined), and passing untapped
        {
            List<List<Raster>> rows = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (Look look : new Look[]{Look.TODAY, Look.MARKS, Look.BONDED}) {
                List<Raster> row = new ArrayList<>();
                StringBuilder q = new StringBuilder();
                int fights = 0;
                for (int mode = 0; mode < 3; mode++) {
                    int[] c = new int[1];
                    Scene sc = pin(mode);
                    row.add(pic(sceneFaces(sc, look, c), sc.fit, -40, 40, 330));
                    q.append('\t').append(c[0]);
                    for (Blk b : sc.blocks) fights += org.erisia.cad.Checker.fights(blockFaces(sc, b, look, new int[1])).size();
                }
                counts.append("pin (ends | tap | passes)\t").append(look).append(q).append('\t').append(fights).append('\n');
                rows.add(row);
                names.add(look.name());
            }
            sheet(Path.of(dir, "cable-look-pin.png"), "A cable at a device pin (body and pin: mocks)", new String[]{"joined: ends on the pin", "joined: taps the contact", "not joined: passes over"}, names, rows);
        }
        // resting on a pipe: the look's cue only (cables never join pipes)
        {
            List<List<Raster>> rows = new ArrayList<>();
            List<Raster> row = new ArrayList<>();
            for (Look look : new Look[]{Look.TODAY, Look.BONDED, Look.STOOD}) {
                int[] c = new int[1];
                Scene s = onPipe();
                row.add(pic(sceneFaces(s, look, c), s.fit, 35, 25, 360));
                counts.append("pipe\t").append(look).append('\t').append(c[0]).append("\t-\t-\n");
            }
            rows.add(row);
            sheet(Path.of(dir, "cable-look-pipe.png"), "A cable lying over a large pipe (mock)", new String[]{"TODAY (rim off)", "BONDED", "STOOD"}, List.of(""), rows);
        }
        // thick and thin (BONDED): signal, LV, 1 kV, VHV, thermal; a tee and a side-by-side pair, joined | not joined
        // (a 1-voxel cable can't lie against a block face with its end valid, so signal has no side-by-side pair)
        {
            int[] tiers = {0, 1, CablePart.KV, 4, 5};
            String[] tn = {"Signal 1x1", "LV 2x1", "1kV 3x1", "VHV 4x2", "Thermal 4x4"};
            List<List<Raster>> rows = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (int i = 0; i < tiers.length; i++) {
                int t = tiers[i];
                CableSpec spec = CableSpec.power(t) ? CableSpec.preset(t) : null;
                Scene tj = tee(true), tu = tee(false);
                retier(tj, t, spec);
                retier(tu, t, spec);
                int[] c = new int[1];
                List<Raster> row = new ArrayList<>(List.of(pic(sceneFaces(tj, Look.BONDED, c), tj.fit, 30, 45, 260), pic(sceneFaces(tu, Look.BONDED, c), tj.fit, 30, 45, 260)));
                if (t == 0) {
                    row.add(new Raster(260, 0xFFFFFFFF));
                    row.add(new Raster(260, 0xFFFFFFFF));
                } else {
                    Scene sj = parallel(t, spec, true), su = parallel(t, spec, false);
                    row.add(pic(sceneFaces(sj, Look.BONDED, c), sj.fit, 28, 42, 260));
                    row.add(pic(sceneFaces(su, Look.BONDED, c), sj.fit, 28, 42, 260));
                }
                rows.add(row);
                names.add(tn[i]);
            }
            sheet(Path.of(dir, "cable-look-sizes.png"), "Sizes, BONDED", new String[]{"tee joined", "tee touching", "side by side joined", "not joined"}, names, rows);
        }
        // jacket colours (BONDED, LV 2.5 mm2): brown, black, white, yellow, and the 1 kV twist
        {
            int[][] specs = {{LV, CableSpec.BROWN}, {LV, CableSpec.BLACK}, {LV, 0}, {LV, 4}, {CablePart.KV, CableSpec.RED}};
            String[] cn = {"brown (48V)", "black", "white", "yellow", "1kV twist"};
            List<List<Raster>> rows = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (int i = 0; i < specs.length; i++) {
                CableSpec spec = new CableSpec(4, specs[i][1]);
                Scene sj = tee(true), su = tee(false);
                retier(sj, specs[i][0], spec);
                retier(su, specs[i][0], spec);
                Scene pj = parallel(specs[i][0], spec, true), pu = parallel(specs[i][0], spec, false);
                int[] c = new int[1];
                rows.add(List.of(pic(sceneFaces(sj, Look.BONDED, c), sj.fit, 30, 45, 240), pic(sceneFaces(su, Look.BONDED, c), sj.fit, 30, 45, 240),
                    pic(sceneFaces(pj, Look.BONDED, c), pj.fit, 28, 42, 240), pic(sceneFaces(pu, Look.BONDED, c), pj.fit, 28, 42, 240)));
                names.add(cn[i]);
            }
            sheet(Path.of(dir, "cable-look-colours.png"), "Jacket colours, BONDED", new String[]{"tee joined", "tee touching", "side by side joined", "not joined"}, names, rows);
        }
        // far: the tee and the parallel pair at about 40 px a block (drawn small, shown 3x)
        {
            List<List<Raster>> rows = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (Look look : new Look[]{Look.TODAY, Look.BONDED}) {
                int[] c = new int[1];
                List<Raster> row = new ArrayList<>();
                for (boolean j : new boolean[]{true, false}) row.add(up(pic(sceneFaces(tee(j), look, c), new double[]{-8, 0, -6, 24, 4, 34}, 30, 45, 80), 3));
                for (boolean j : new boolean[]{true, false}) row.add(up(pic(sceneFaces(parallel(LV, null, j), look, c), new double[]{-2, 0, -4, 34, 6, 36}, 28, 42, 80), 3));
                rows.add(row);
                names.add(look.name());
            }
            sheet(Path.of(dir, "cable-look-far.png"), "Far (about 40 px a block on screen, shown 3x)", new String[]{"tee joined", "tee touching", "pair joined", "pair not joined"}, names, rows);
        }
        java.nio.file.Files.writeString(Path.of(dir, "cable-look-counts.txt"), counts.toString());
    }

    static void retier(Scene s, int tier, CableSpec spec) {
        for (int i = 0; i < s.blocks.size(); i++) {
            Blk b = s.blocks.get(i);
            List<VoxelPart> ps = new ArrayList<>();
            for (VoxelPart p : b.parts) {
                if (p instanceof CablePart c) {
                    CablePart n = new CablePart(tier, spec == null ? null : spec.forTier(tier), c.face, c.points);
                    n.id = c.id;
                    n.joints = c.joints;
                    ps.add(n);
                } else ps.add(p);
            }
            s.blocks.set(i, new Blk(b.bx, b.by, b.bz, ps));
        }
    }

    /** Scaled up n times, nearest. */
    static Raster up(Raster r, int n) {
        Raster o = new Raster(r.size * n, 0);
        for (int y = 0; y < o.size; y++) for (int x = 0; x < o.size; x++) o.rgb[y * o.size + x] = r.rgb[(y / n) * r.size + x / n];
        return o;
    }
}
