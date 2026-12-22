package mods.eln.node.voxel;

import mods.eln.misc.Utils;
import net.minecraft.resources.Identifier;
import org.erisia.cad.Box;
import org.erisia.cad.Face;
import org.erisia.cad.Frustum;
import org.erisia.cad.Model;
import org.erisia.cad.Ring;
import org.erisia.cad.Solid;
import org.erisia.cad.Mesh;
import org.erisia.cad.Sweep;
import org.erisia.cad.UvMap;

import java.util.ArrayList;
import java.util.List;

/**
 * What a voxel node's parts look like, as textured quads (notes/cables/PLAN.md step 8: baked into the chunk mesh, not
 * drawn every frame): round pipes with fittings and flanges, valves, adapters, and cables as boxes in their six-node
 * texture. Pure geometry, no client classes; VoxelModel (client) bakes it.
 * <p>
 * Made with the checked model library (org.erisia.cad, board #44): {@link #model} builds the block's solids in voxels
 * (px, y up, the block 0..16), with what they mean (a fitting stands on its pipe, inside its hitbox), and tests run the
 * checker over every tier, fitting, mode, orientation and route shape (VoxelGeometryCadTest).
 */
public final class VoxelGeometry {
    private VoxelGeometry() {
    }

    /**
     * One quad: its texture (block-atlas sprite id), colour (ARGB, multiplied in), corners (block-local 0..1, x y z each,
     * wound counter-clockwise seen from outside), UVs (0..1 of the sprite, u v each), and the block face it lies on
     * (3D value; -1 if inside the block), for culling.
     */
    public record Quad(Identifier sprite, int argb, float[] xyz, float[] uv, int face) {
    }

    /** Each pipe tier's sprite (PipePart.TIER_NAME order; the large alloy pipe is the alloy's metal, drawn wider). */
    public static final Identifier[] PIPE = {Identifier.fromNamespaceAndPath("eln", "block/pipe_iron"),
        Identifier.fromNamespaceAndPath("eln", "block/pipe_alloy"), Identifier.fromNamespaceAndPath("eln", "block/pipe_alloy")};
    static final int SIDES = 12;

    /**
     * A plain light sprite (near white, a little grain) for the parts that must read in their own colour: every other
     * part is tinted onto the pipe's metal (about 45 % grey), where the gauge's white dial read mid grey in play
     * (Baughn 2026-11-29: a white texture). The dial, the needle, the fittings' pins and the sensors' reading bands.
     */
    public static final Identifier PLAIN = Identifier.fromNamespaceAndPath("eln", "block/fitting_plain");

    /** A burnt cable's texture: charred insulation with ember cracks, untinted (Baughn 2026-11-11: a failed cable must
     *  look obviously failed; the old scorched-brown tint matched the 48 V cable's brown). */
    public static final Identifier BURNT = Identifier.fromNamespaceAndPath("eln", "block/cable/burnt");

    /** The cable texture of a tier (the six-node cable's, copied onto the block atlas: textures/block/cable/). */
    public static Identifier cableSprite(int tier) {
        if (CablePart.TIERS[tier].thermal()) return Identifier.fromNamespaceAndPath("eln", "block/cable/thermal");
        // the 1 kV tier: a red and black twist, in its own colours (Baughn 2026-11-25)
        if (CableSpec.twisted(tier)) return Identifier.fromNamespaceAndPath("eln", "block/cable/cable1kv");
        return Identifier.fromNamespaceAndPath("eln", CablePart.TIERS[tier].height() > 1 && CablePart.TIERS[tier].name().startsWith("Very")
            ? "block/cable/cablevhv" : "block/cable/cable");
    }

    public static List<Quad> of(List<VoxelPart> parts) {
        return of(parts, null);
    }

    /** ... with lugs where floor cables end at a terminal plate (lugs: conductor height px per horizontal face, or null). */
    public static List<Quad> of(List<VoxelPart> parts, float[] lugs) {
        List<Quad> out = new ArrayList<>();
        model(parts, lugs).emit(f -> out.add(quad(f)));
        return out;
    }

    /** The block's solids (and their relations, for the tests). */
    public static Model model(List<VoxelPart> parts, float[] lugs) {
        Model m = new Model();
        // the faces an adapter's flange covers: a pipe ending there draws no flange or cap of its own (they lay in the
        // flange's face and z-fought with it)
        boolean[] adapters = new boolean[6];
        for (VoxelPart part : parts) if (part instanceof AdapterPart a) adapters[a.face] = true;
        List<int[]> cableBoxes = new ArrayList<>();
        java.util.Map<CablePart, CableKnees.Chain> knees = CableKnees.chains(parts);
        // (a chain with a piece drawn from its shape isn't drawn as a chain: that piece draws itself, the rest as before)
        knees.values().removeIf(ch -> ch.pieces().stream().anyMatch(VoxelGeometry::shaped));
        for (VoxelPart part : parts) {
            int first = m.solids.size();
            draw(m, part, parts, lugs, adapters, cableBoxes, knees);
            // each part is a body of its own: its solids hang together (Checker.connectivity)
            // (a knee chain's pieces are one body: the sweep is its first piece's)
            Object body = part instanceof CablePart cp && knees.containsKey(cp) ? knees.get(cp).pieces().get(0) : part;
            for (int i = first; i < m.solids.size(); i++) if (m.solids.get(i).body == null) m.solids.get(i).body = body;
        }
        fittings(m, parts);
        return m;
    }

    /**
     * A junction body where three or more pipe ends meet with no junction part (old saves' branches, joined until the
     * converter turns them into junctions; Baughn: visible = connected). Cable joints are drawn from their joints
     * (CableMarks), never from where pieces happen to touch.
     */
    static void fittings(Model m, List<VoxelPart> parts) {
        java.util.Map<Integer, Integer> ends = new java.util.HashMap<>();
        java.util.Map<Integer, PipeSpec> specAt = new java.util.HashMap<>();
        java.util.Set<Integer> junctions = new java.util.HashSet<>();
        for (VoxelPart p : parts) if (p instanceof JunctionPart j) junctions.add(j.x << 10 | j.y << 5 | j.z);
        for (VoxelPart p : parts)
            if (p instanceof PipePart pipe)
                for (int[] e : pipe.innerEnds()) {
                    int k = e[0] << 10 | e[1] << 5 | e[2];
                    ends.merge(k, 1, Integer::sum);
                    specAt.merge(k, pipe.spec, PipeSpec::junctionOf);
                }
        for (var en : ends.entrySet()) {
            if (en.getValue() < 3 || junctions.contains(en.getKey())) continue;
            int k = en.getKey();
            JunctionPart shown = new JunctionPart(k >> 10, k >> 5 & 31, k & 31, specAt.get(k));
            box(m, shown.boxes().get(0), PIPE[shown.tier]).named("pipe junction (old)").rgb(0.82f, 0.82f, 0.86f);
        }
    }

    /** How far a joint's sleeve stands proud of its cable (voxels): half of the 0.45 it was (Baughn 2026-12-02: the
     *  joins looked unreasonably bulky). */
    static final double SLEEVE_PROUD = 0.225;
    /** Half a sleeve's length along a cable `width` voxels wide: half the width and 0.75 (a branch's width and a voxel
     *  and a half in all; off the voxel grid by a quarter, so its ends never lie in a branch's sides). */
    static double sleeveHalf(int width) {
        return width / 2.0 + 0.75;
    }
    /** A ferrule's length from the end it caps (voxels). */
    static final double FERRULE_LENGTH = 1.5;
    /** The tinned ring round a joint's middle: half its length, how far it stands out of the sleeve. */
    static final double RING_HALF = 0.4, RING_PROUD = 0.1;
    /** Tinned copper: the ring round a joint. */
    static final int TIN = rgb(0.62f, 0.62f, 0.59f);

    /**
     * The marks of c's joints (CableMarks, from what the server published): a sleeve round it, its half of a bridge band
     * across a face, a ferrule on an end, a lug at a machine's terminal plate (lugs: plate heights by horizontal face,
     * or null). Each in the jacket's colour with a tinned ring round its middle (Baughn 2026-12-02, BONDED); on the 1 kV
     * twist, brass, as its own pattern hides a sleeve of its jacket.
     */
    static void marks(Model m, CablePart c, float[] lugs, List<VoxelPart> parts) {
        if (c.isKnuckle() || c.marks.length == 0) return;
        List<CablePart.Drawn> hung = c.drawn();
        for (CableMarks.Mark k : CableMarks.read(c.marks)) {
            double[] p = k.point();
            // (long and tall enough for every cable meeting it there: past a branch's sides by 0.75 voxel, whatever its
            // width (an odd width's box lies off its line by half a voxel), and over its top)
            int[] cover = coverAt(c, p, parts);
            int al = alongAt(c, p);
            double half = sleeveHalf(c.tierInfo().width()), a0 = p[al] - half, a1 = p[al] + half;
            for (int[] ob : branchBoxes(c, p, parts)) {
                a0 = Math.min(a0, ob[al] - 0.75);
                a1 = Math.max(a1, ob[al + 3] + 0.75);
            }
            // (not on a hung span: it is drawn along the sag there, not where the marks' boxes would go)
            if (onHung(c, hung, p, k.kind() == CableMarks.FERRULE || k.kind() == CableMarks.LUG ? 0 : half)) continue;
            switch (k.kind()) {
                case CableMarks.SLEEVE -> band(m, c, p, a0, a1, (k.arg() & CableMarks.BUTT_HALF) != 0 ? BUTT : -1, cover[1]);
                case CableMarks.BRIDGE -> band(m, c, p, a0, a1, k.arg(), cover[1]);
                case CableMarks.FERRULE, CableMarks.LUG -> {
                    int end = k.arg() & 1;
                    CablePart.Port port = portAt(c, end);
                    if (k.kind() == CableMarks.LUG && lugs != null && c.face == 0 && port != null && port.face() >= 2 && lugs[port.face() - 2] > 0)
                        lug(m, c, port, lugs[port.face() - 2]);
                    else ferrule(m, c, end);
                }
                default -> {
                }
            }
        }
    }

    /** The boxes, at point p, of the other cables on c's face whose line passes p (a branch meeting a run there). */
    static List<int[]> branchBoxes(CablePart c, double[] p, List<VoxelPart> parts) {
        List<int[]> out = new ArrayList<>();
        int x = (int) Math.round(p[0]), y = (int) Math.round(p[1]), z = (int) Math.round(p[2]);
        if (parts == null || x != p[0] || y != p[1] || z != p[2]) return out;
        int along = alongAt(c, p);
        for (VoxelPart vp : parts)
            // (a branch across c, not c's own continuation: a butt joint's other half would stretch the sleeve over its
            // whole length (Baughn 2026-12-03, two lays joined mid-block))
            if (vp instanceof CablePart o && o != c && !o.isKnuckle() && o.face == c.face && o.passes(x, y, z) && alongAt(o, p) != along)
                out.add(boxAt(o, p));
        return out;
    }

    /** The widest and thickest cable here with an end or its line at point p (c itself at least): {width, height}. */
    static int[] coverAt(CablePart c, double[] p, List<VoxelPart> parts) {
        int w = c.tierInfo().width(), h = c.tierInfo().height();
        int x = (int) Math.round(p[0]), y = (int) Math.round(p[1]), z = (int) Math.round(p[2]);
        if (parts != null && x == p[0] && y == p[1] && z == p[2])
            for (VoxelPart vp : parts)
                if (vp instanceof CablePart o && o != c && !o.isKnuckle() && o.face == c.face && o.passes(x, y, z)) {
                    w = Math.max(w, o.tierInfo().width());
                    h = Math.max(h, o.tierInfo().height());
                }
        return new int[]{w, h};
    }

    /** Does a mark at point p of c, reaching `reach` voxels along it either way, overlap one of its hung spans? */
    static boolean onHung(CablePart c, List<CablePart.Drawn> hung, double[] p, double reach) {
        if (hung.isEmpty()) return false;
        int[] q = c.points;
        int seg = segAt(c, p);
        double s = 0;
        for (int i = 0; i < seg; i++) s += Math.abs(q[3 * i + 3] - q[3 * i]) + Math.abs(q[3 * i + 4] - q[3 * i + 1]) + Math.abs(q[3 * i + 5] - q[3 * i + 2]);
        for (int a = 0; a < 3; a++) s += Math.abs(Math.max(Math.min(p[a], Math.max(q[3 * seg + a], q[3 * seg + 3 + a])), Math.min(q[3 * seg + a], q[3 * seg + 3 + a])) - q[3 * seg + a]);
        for (CablePart.Drawn d : hung) if (s + reach > d.s0() && s - reach < d.s1()) return true;
        return false;
    }

    /** The port at end e of c (an end on the block's boundary), or null. */
    static CablePart.Port portAt(CablePart c, int e) {
        int[] pt = c.ends()[e];
        for (CablePart.Port port : c.cablePorts()) if (port.x() == pt[0] && port.y() == pt[1] && port.z() == pt[2]) return port;
        return null;
    }

    /** A ferrule capping end e of c: from just past the end (covering its face; on the block's face, just short of it)
     *  back along the cable. */
    static void ferrule(Model m, CablePart c, int e) {
        int[] pt = c.ends()[e], q = c.points;
        int k = e == 0 ? 3 : q.length - 6;   // (the end segment's other point)
        double[] p = {pt[0], pt[1], pt[2]};
        int along = alongAt(c, new double[]{(pt[0] + q[k]) / 2.0, (pt[1] + q[k + 1]) / 2.0, (pt[2] + q[k + 2]) / 2.0});
        double dir = Math.signum(q[k + along] - pt[along]);   // (inward)
        double a0 = pt[along] - dir * 0.05, a1 = pt[along] + dir * FERRULE_LENGTH;
        band(m, c, p, Math.min(a0, a1), Math.max(a0, a1), CAP);
    }

    /** band's bridgeFace for a ferrule: no half (on the block face it stops a hair short, ring in its middle). */
    static final int CAP = -2;
    /** band's bridgeFace for a butt sleeve's half (CableMarks.BUTT_HALF): open on the block face its point is on. */
    static final int BUTT = -3;

    /**
     * A band round c at point p, from a0 to a1 along it: the jacket grown by `proud` across and on top, its face on the
     * support a hair off it; with a tinned ring round its middle. bridgeFace (3D value; -1 none, CAP a ferrule, BUTT a
     * butt sleeve's half): a bridge's half, from c's far side up to that block face (the other block draws the rest); a
     * butt sleeve's half reaches the block face its point is on along c, likewise. Other coordinates on the block's faces are pulled in a hair,
     * where the cable's own end lies.
     */
    static void band(Model m, CablePart c, double[] p, double a0, double a1, int bridgeFace) {
        band(m, c, p, a0, a1, bridgeFace, c.tierInfo().height());
    }

    /** ... reaching over cable `height` voxels thick there (a thicker branch meeting it). */
    static void band(Model m, CablePart c, double[] p, double a0, double a1, int bridgeFace, int height) {
        int n = CablePart.normalAxis(c.face);
        int along = alongAt(c, p);
        int[] bx = boxAt(c, p);
        int w = 3 - n - along;
        double g = proud(c.tierInfo().width(), Math.max(height, c.tierInfo().height())), h = 0.05;
        double[] lo = new double[3], hi = new double[3];
        lo[along] = a0;
        hi[along] = a1;
        lo[w] = bx[w] - g;
        hi[w] = bx[w + 3] + g;
        // (the block face a half meets its other half on, left there exactly and open: a bridge's, across the cable; a
        // butt sleeve's, along it, at a continuation across the face)
        int open = -1, openFace = -1;
        if (bridgeFace >= 0) {
            int fa = CablePart.normalAxis(bridgeFace);
            if (fa == w) {
                if (bridgeFace % 2 == 1) hi[w] = 16;
                else lo[w] = 0;
                open = w;
                openFace = bridgeFace;
            }
        } else if (bridgeFace == BUTT && (p[along] == 0 || p[along] == 16)) {
            open = along;
            openFace = along == 1 ? (p[along] == 16 ? 1 : 0) : along == 2 ? (p[along] == 16 ? 3 : 2) : (p[along] == 16 ? 5 : 4);
        }
        double top = Math.max(height, bx[n + 3] - bx[n]);
        if (c.face % 2 == 0) {
            lo[n] = bx[n] + h;
            hi[n] = bx[n] + top + g;
        } else {
            lo[n] = bx[n + 3] - top - g;
            hi[n] = bx[n + 3] - h;
        }
        for (int a = 0; a < 3; a++) {
            if (a == open) {
                lo[a] = Math.max(0, lo[a]);
                hi[a] = Math.min(16, hi[a]);
                continue;
            }
            lo[a] = Math.max(h, lo[a]);
            hi[a] = Math.min(16 - h, hi[a]);
        }
        if (hi[along] - lo[along] < 0.2) return;
        // (its face on the block face is left out: the other half's lies back to back with it, and it lay in the
        // cable's own face there)
        int skip = open < 0 ? 0 : 1 << FACE_BIT[openFace];
        int argb = c.burnt != null ? 0xFFFFFFFF : c.tierInfo().bus() ? rgb(0.62f, 0.38f, 0.80f) : insulation(c);
        Identifier sprite = c.burnt != null ? BURNT : cableSprite(c.tier);
        if (c.burnt == null && CableSpec.twisted(c.tier)) {
            sprite = cableSprite(1);
            argb = rgb(0.86f, 0.66f, 0.26f);   // (brass)
        }
        Box band = new Box(lo, hi);
        band.skip = skip;
        m.add(band).material(sprite).uv(BOX_UV).named("cable joint").argb(argb);
        // the ring: proud of the band all round but on the support, and where the band meets a block face (inside it there)
        double mid = (lo[along] + hi[along]) / 2;
        double[] rlo = lo.clone(), rhi = hi.clone();
        rlo[along] = mid - RING_HALF;
        rhi[along] = mid + RING_HALF;
        if (open == along) {   // (a butt sleeve's half: its ring's half, at the face)
            rlo[along] = p[along] == 16 ? 16 - RING_HALF : 0;
            rhi[along] = p[along] == 16 ? 16 : RING_HALF;
        }
        for (int a : new int[]{w, n}) {
            if (a == open) {   // (to the block face, as the band)
                rlo[a] = lo[a] <= 0 ? 0 : lo[a] - RING_PROUD;
                rhi[a] = hi[a] >= 16 ? 16 : hi[a] + RING_PROUD;
                continue;
            }
            rlo[a] = lo[a] <= h + 1e-9 ? lo[a] + h : (a == n && c.face % 2 == 0) ? lo[a] + h : lo[a] - RING_PROUD;
            rhi[a] = hi[a] >= 16 - h - 1e-9 ? hi[a] - h : (a == n && c.face % 2 == 1) ? hi[a] - h : hi[a] + RING_PROUD;
        }
        Box ring = new Box(rlo, rhi);
        ring.skip = skip;
        m.add(ring).material(PLAIN).uv(BOX_UV).named("cable joint ring").argb(c.burnt != null ? rgb(0.25f, 0.22f, 0.2f) : TIN);
    }

    /** How far a joint stands proud of a cable width x height voxels: SLEEVE_PROUD on the small ones, growing with the
     *  thick (Baughn 2026-12-02: on the thick tiers the old joint didn't cover the run; AdventurAgent: on the thermal
     *  and VHV cables it barely stood proud). */
    static double proud(int width, int height) {
        return SLEEVE_PROUD * Math.max(1, Math.max(width, height) / 2.0);
    }

    /** Box face bits (Box.skip: -x +x -y +y -z +z) by 3D direction value. */
    static final int[] FACE_BIT = {2, 3, 4, 5, 0, 1};

    /** The segment of c nearest point p (the first of equals: at a bend, the one before it). */
    static int segAt(CablePart c, double[] p) {
        int[] q = c.points;
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 3; i < q.length; i += 3) {
            double d = 0;
            for (int a = 0; a < 3; a++) {
                double v = Math.max(Math.min(q[i - 3 + a], q[i + a]), Math.min(Math.max(q[i - 3 + a], q[i + a]), p[a]));
                d += (v - p[a]) * (v - p[a]);
            }
            if (d < bd - 1e-9) {
                bd = d;
                best = i / 3 - 1;
            }
        }
        return best;
    }

    /** The axis c runs along at point p (its segment nearest p). */
    static int alongAt(CablePart c, double[] p) {
        int[] q = c.points;
        int i = 3 * segAt(c, p);
        return q[i] != q[i + 3] ? 0 : q[i + 1] != q[i + 4] ? 1 : 2;
    }

    /** The box of c's segment nearest p. */
    static int[] boxAt(CablePart c, double[] p) {
        return c.boxes().get(segAt(c, p));
    }

    static void draw(Model m, VoxelPart part, List<VoxelPart> parts, float[] lugs, boolean[] adapters, List<int[]> cableBoxes,
                     java.util.Map<CablePart, CableKnees.Chain> knees) {
        {
            if (part instanceof ValvePart v) valve(m, v);
            else if (part instanceof SafetyValvePart sv) safetyValve(m, sv, parts);
            else if (part instanceof PipeSensorPart ps) sensor(m, ps, parts);
            else if (part instanceof JunctionPart j)
                // (a tee or cross: a body a voxel wider than the bore, where the arms meet; Baughn: visible = connected)
                box(m, j.boxes().get(0), PIPE[j.tier]).named("pipe junction").rgb(0.82f, 0.82f, 0.86f);
            else if (part instanceof AdapterPart a)
                box(m, a.boxes().get(0), PIPE[0]).named("adapter flange").rgb(0.75f, 0.55f, 0.3f);   // (brass)
            else if (part instanceof PipePart pipe) {
                // (burst: scorched)
                int argb = pipe.burst ? rgb(0.55f, 0.35f, 0.25f) : 0xFFFFFFFF;
                pipe(m, pipe, PIPE[pipe.tier], argb, adapters);
            } else if (part instanceof CablePart c) {
                // (insulation: a power cable's spec colour (Baughn 2026-11-06), else black; burnt: the char sprite)
                // (the field bus: violet, as real Profibus cable is)
                int argb = cableArgb(c);
                CableKnees.Chain chain = knees.get(c);
                if (shaped(c)) {
                    // (its slice of the route's shape: rings swept, corner boxes; its boxes still trim the old-drawn)
                    shape(m, c, drawnSlice(c, parts), argb);
                    cableBoxes.addAll(c.boxes());
                } else if (chain == null) cable(m, c, argb, cableBoxes, parts);
                else {
                    // (a knee chain: drawn once, by its first piece, as one swept bend; its boxes still trim later ones)
                    if (chain.pieces().get(0) == c) sweep(m, chain.drawn(), c.tierInfo().width(), c.tierInfo().height(), jacket(c), argb, chain.v());
                    cableBoxes.addAll(c.boxes());
                }
                marks(m, c, lugs, parts);
                pads(m, c, parts);
            }
        }
    }

    /** The cream of a resting cable's insulator pads (look C, 2026-12-02). */
    static final int PAD = rgb(0.93f, 0.89f, 0.76f);
    /** The glue's grooves, a shade darker (pads). */
    static final int PAD_GROOVE = rgb(0.80f, 0.76f, 0.64f);

    /**
     * A resting cable's glue (Baughn 2026-12-04: the pads "basically represent glue"; the hollow under a crossing filled,
     * ribbed, cream, from the top of what it crosses up to the cable): along each of its boxes, every voxel of the layer
     * just under it (on its face's side) that no part takes and that has a support's voxel just beyond, drawn as a cream
     * block, every other one a groove set in from the cable's sides. A pad of the old look is one such voxel pair; the
     * records (CablePart.rests) and what they occupy are unchanged. Down to the support's drawn surface (a thin pipe is
     * drawn narrower than the voxels it takes: PipeSpec.drawn).
     */
    static void pads(Model m, CablePart c, List<VoxelPart> parts) {
        if (!c.resting() || c.isKnuckle()) return;
        int n = CablePart.normalAxis(c.face);
        boolean up = c.face % 2 == 0;   // (the cable lies on the glue's +n side)
        List<int[]> taken = new ArrayList<>(), supports = new ArrayList<>(), piped = new ArrayList<>();
        java.util.Map<int[], Double> deeperOf = new java.util.IdentityHashMap<>();
        for (VoxelPart q : parts) {
            // (another part's own voxels and pads; this cable's own pads are where its glue goes)
            taken.addAll(q == c ? q.boxes() : q.taken());
            // (for the drawing, any cable but a knuckle: this cable's own rests vouch for the contact, and a cable on a
            // step is held by its host's boxes, which aren't known here)
            if (q != c && (q instanceof PipePart || q instanceof JunctionPart || q instanceof CablePart o && !o.isKnuckle()))
                for (int[] b : q.boxes()) {
                    supports.add(b);
                    deeperOf.put(b, q instanceof PipePart pipe ? (pipe.bore() - pipe.drawn()) / 2 : 0.0);
                    if (q instanceof PipePart) piped.add(b);
                }
        }
        List<int[]> boxes = c.boxes();
        int[] q = c.points;
        // (voxel by voxel, each once: a bend's corner square is walked by both segments)
        java.util.Set<Integer> done = new java.util.HashSet<>();
        // (not under a hung span: the cable is drawn along its sag there, away from its boxes)
        List<CablePart.Drawn> hung = c.drawn();
        for (int i = 0; i < boxes.size(); i++) {
            int[] b = boxes.get(i);
            int along = -1;
            for (int a = 0; a < 3; a++) if (q[3 * i + a] != q[3 * i + 3 + a]) along = a;
            if (along < 0) continue;
            int w = 3 - n - along;
            int layer = up ? b[n] - 1 : b[n + 3];
            if (layer < 0 || layer >= 16) continue;
            for (int t = b[along]; t < b[along + 3]; t++) {
                int[] v = new int[6];
                v[along] = t;
                v[along + 3] = t + 1;
                v[w] = b[w];
                v[w + 3] = b[w + 3];
                v[n] = layer;
                v[n + 3] = layer + 1;
                if (anyOverlap(taken, v)) continue;
                double[] onLine = {q[3 * i], q[3 * i + 1], q[3 * i + 2]};
                onLine[along] = t + 0.5;
                if (onHung(c, hung, onLine, 0.5)) continue;
                // (the cells across not yet glued, the longest run of them: at a bend the other segment has the rest)
                int best0 = -1, best1 = -1, run0 = -1;
                for (int k = b[w]; k <= b[w + 3]; k++) {
                    int[] cell = v.clone();
                    cell[w] = k;
                    boolean free = k < b[w + 3] && !done.contains(VoxelNode.voxel(cell[0], cell[1], cell[2]));
                    if (free && run0 < 0) run0 = k;
                    if (!free && run0 >= 0) {
                        if (k - run0 > best1 - best0) {
                            best0 = run0;
                            best1 = k;
                        }
                        run0 = -1;
                    }
                }
                if (best0 < 0) continue;
                boolean sideLo = best0 == b[w], sideHi = best1 == b[w + 3];
                v[w] = best0;
                v[w + 3] = best1;
                int[] beyond = v.clone();
                beyond[n] += up ? -1 : 1;
                beyond[n + 3] += up ? -1 : 1;
                double deeper = -1;
                double[] reach = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};   // (the support's drawn extent)
                for (int[] sb : supports)
                    if (VoxelNode.overlaps(sb, beyond)) {
                        double dd = deeperOf.get(sb);
                        deeper = Math.max(deeper, dd);
                        reach[0] = Math.min(reach[0], sb[along] + dd);
                        reach[1] = Math.max(reach[1], sb[along + 3] - dd);
                        reach[2] = Math.min(reach[2], sb[w] + dd);
                        reach[3] = Math.max(reach[3], sb[w + 3] - dd);
                    }
                if (deeper < 0) continue;
                boolean groove = (t & 1) == 1;
                double[] lo = {v[0], v[1], v[2]}, hi = {v[3], v[4], v[5]};
                // (no wider or longer than the support's drawn shape: no lip over a thin pipe's sides)
                lo[along] = Math.max(lo[along], reach[0]);
                hi[along] = Math.min(hi[along], reach[1]);
                lo[w] = Math.max(lo[w], reach[2]);
                hi[w] = Math.min(hi[w], reach[3]);
                // (in from the cable's sides, and from the block's faces, where pipes draw their flanges: no face in a
                // plane of theirs, by more than the checker's tolerance)
                if (sideLo) lo[w] = Math.max(lo[w], v[w] + 0.08);
                if (sideHi) hi[w] = Math.min(hi[w], v[w + 3] - 0.08);
                if (groove) {   // (set in from the glue's own width, so a narrow one over a thin pipe keeps its ribs)
                    double g = Math.min(0.3, (hi[w] - lo[w]) / 4);
                    if (sideLo) lo[w] += g;
                    if (sideHi) hi[w] -= g;
                }
                // (a pipe ending on the block face draws its flange there, up to a voxel deep on XL)
                double faceLo = 0.08, faceHi = 0.08;
                for (int[] pb : piped)
                    if (VoxelNode.overlaps(pb, beyond)) {
                        if (pb[along] == 0) faceLo = 1.08;
                        if (pb[along + 3] == 16) faceHi = 1.08;
                    }
                lo[along] = Math.max(lo[along], faceLo);
                hi[along] = Math.min(hi[along], 16 - faceHi);
                if (hi[along] - lo[along] < 0.05 || hi[w] - lo[w] < 0.05) continue;
                for (int k = v[w]; k < v[w + 3]; k++) {
                    int[] cell = v.clone();
                    cell[w] = k;
                    done.add(VoxelNode.voxel(cell[0], cell[1], cell[2]));
                }
                // (0.02 off the cable's underside: back to back with it, the two faces would fight)
                if (up) { lo[n] -= deeper; hi[n] -= 0.02; } else { hi[n] += deeper; lo[n] += 0.02; }
                boxD(m, lo, hi, PLAIN).named("rest pad").argb(groove ? PAD_GROOVE : PAD);
            }
        }
    }

    /** Does box v overlap one of boxes? */
    static boolean anyOverlap(List<int[]> boxes, int[] v) {
        for (int[] b : boxes) if (VoxelNode.overlaps(b, v)) return true;
        return false;
    }

    // --- the parts ---

    /**
     * A flat arrow lying on a face at height top on the normal axis, facing out along it (out: +1, or -1 toward -axis): a
     * shaft along axis from behind c to its middle, then a head of three steps narrowing toward flow's side, centred on
     * c across (px; 0.5 px proud of the face; widths times scale).
     */
    static void arrow(Model m, int axis, int across, int normal, int out, double[] c, int flow, double top, double scale) {
        double[][] seg = {{-1.8, 0, 0.35}, {0, 0.6, 1.8}, {0.6, 1.2, 1.2}, {1.2, 1.8, 0.6}};   // (from, to along the flow; half width)
        String[] name = {"flow arrow shaft", "flow arrow head", "flow arrow head 2", "flow arrow tip"};
        for (int i = 0; i < seg.length; i++) {
            double[] lo = new double[3], hi = new double[3];
            double a0 = c[axis] + flow * seg[i][0], a1 = c[axis] + flow * seg[i][1];
            lo[axis] = Math.min(a0, a1);
            hi[axis] = Math.max(a0, a1);
            lo[across] = c[across] - seg[i][2] * scale;
            hi[across] = c[across] + seg[i][2] * scale;
            lo[normal] = Math.min(top, top + out * 0.5);
            hi[normal] = Math.max(top, top + out * 0.5);
            boxD(m, lo, hi, PIPE[0]).named(name[i]).rgb(0.85f, 0.85f, 0.2f);
        }
    }

    /** A box from a to b along axis (either order), lo..hi across it. */
    static double[][] span(int axis, double a, double b, double[] lo, double[] hi) {
        lo[axis] = Math.min(a, b);
        hi[axis] = Math.max(a, b);
        return new double[][]{lo, hi};
    }

    /**
     * A gate valve: a body round the pipe, a stem, and a round handwheel wider than the pipe (Baughn: they looked like
     * buttons); the wheel red when shut, green when open. The control valve has a square actuator, the pressure valve a
     * dome and a nub showing its flow. All toward its head (ValvePart.head), and a control or pressure valve's signal pin
     * past it (pin; the pinned pressure valve's flow arrows on the dome's flanks, the pin standing on its top).
     */
    static void valve(Model m, ValvePart v) {
        int h = v.bore / 2 + 1, r = v.wheel(), s = v.reach();
        double[] c = {v.x, v.y, v.z};
        int[] o = others(v.axis);
        tube(m, v.axis, c[o[0]], c[o[1]], h, c[v.axis] - h, c[v.axis] + h, PIPE[0]).named("valve body").rgb(0.45f, 0.45f, 0.5f);
        int stem = CableRouter.axis(v.head), sg = v.head % 2 == 1 ? 1 : -1;   // (the stem's axis and way: up, or east on an upright pipe, until turned)
        int[] so = others(stem);
        double s0 = c[stem] + sg * (h - 0.5), s1 = c[stem] + sg * s;
        tube(m, stem, c[so[0]], c[so[1]], 0.75, Math.min(s0, s1), Math.max(s0, s1), PIPE[0]).named("valve stem").rgb(0.45f, 0.45f, 0.5f);
        // (the control and throttle valves: red shut, through yellow, to green open)
        float op = (float) (v.mode == ValvePart.ON_OFF ? (v.open ? 1 : 0) : v.opening());
        int shown = rgb(0.8f - 0.5f * op, 0.2f + 0.55f * op, 0.15f + 0.15f * op);
        double plane = c[stem] + sg * s;
        boolean pinned = v.pin() != null;
        if (v.mode == ValvePart.PRESSURE) {
            // the pressure valve: a dome actuator (brass relieving, steel reducing) and a nub on the body's downstream
            // side showing its flow (Baughn 2026-10-29)
            double dome = 1.5;
            double[] lo = new double[3], hi = new double[3];
            span(stem, plane, plane + sg * dome, lo, hi);
            lo[so[0]] = c[so[0]] - 2;
            hi[so[0]] = c[so[0]] + 2;
            lo[so[1]] = c[so[1]] - 2;
            hi[so[1]] = c[so[1]] + 2;
            Solid d = boxD(m, lo, hi, PIPE[0]).named("pressure dome").argb(v.pmode == ValvePart.RELIEF ? rgb(0.75f, 0.6f, 0.25f) : rgb(0.6f, 0.62f, 0.68f));
            double[] nlo = new double[3], nhi = new double[3];
            double tip = c[v.axis] + v.flow * (h + 1);
            int side = so[0] == v.axis ? so[1] : so[0];
            nlo[v.axis] = Math.min(c[v.axis] + v.flow * h, tip);
            nhi[v.axis] = Math.max(c[v.axis] + v.flow * h, tip);
            nlo[side] = c[side] - 0.75;
            nhi[side] = c[side] + 0.75;
            span(stem, c[stem] + sg * (h - 1.5), c[stem] + sg * h, nlo, nhi);
            boxD(m, nlo, nhi, PIPE[0]).named("flow nub").rgb(0.85f, 0.85f, 0.2f);
            // and an arrow on the dome's top along the pipe (Baughn 2026-11-15: the nub, a 1.5 px tab under the dome,
            // showed no direction to a player; the tooltip says "one way along its arrow"); with a pin standing there, a
            // narrower one on each of the dome's flanks
            if (!pinned) arrow(m, v.axis, side, stem, sg, c, v.flow, plane + sg * dome, 1);
            else {
                double[] mid = c.clone();
                mid[stem] = plane + sg * dome / 2;
                for (int f = -1; f <= 1; f += 2) arrow(m, v.axis, stem, side, f, mid, v.flow, c[side] + f * 2, dome / 2 / 1.8 * 0.9);
                m.abut(pin(m, v, plane + sg * dome), d);
            }
            return;
        }
        if (v.mode == ValvePart.CONTROL) {
            // a diaphragm actuator (plan #653 step 3): a "pancake" of two shallow cones back to back on a yoke of two posts
            // either side of the stem, coloured by the opening (its signal: on its pin); inside the disc's box
            Local l = new Local(c, v.axis, v.head);
            Solid lower = l.frustum(m, 'h', 0, 0, 0, 1.2, 2, s, s + 0.45, 12).named("actuator diaphragm").argb(shown);
            Solid upper = l.frustum(m, 'h', 0, 0, 0, 2, 1.0, s + 0.45, s + 1, 12).named("actuator cover").argb(shown);
            // (no caps where the two meet: they'd lie in one plane, hidden)
            double seam = l.world(l.ha, 0, s + 0.45, 0);
            for (Solid half : List.of(lower, upper)) {
                Frustum fr = (Frustum) half;
                fr.open(fr.a0 == seam, fr.a1 == seam);
            }
            for (int k = -1; k <= 1; k += 2)
                m.abut(l.box(m, k * 0.95, k * 0.75, h - 0.3, s, -0.25, 0.25).named("actuator yoke " + (k < 0 ? "a" : "b")).rgb(0.45f, 0.45f, 0.5f), lower);
            m.abut(upper, lower);
            if (pinned) m.abut(pin(m, v, plane + sg), upper);
            return;
        }
        // the rim: a ring (AdventurAgent: 16 cubes read as beads); two spokes across
        Ring rim = m.add(new Ring(stem, c[so[0]], c[so[1]], r - 1.1, r, Math.min(plane, plane + sg), Math.max(plane, plane + sg), 16));
        rim.named("handwheel").material(PIPE[0]).argb(shown).uv(RING_UV);
        for (int a = 0; a < 2; a++) {
            double[] lo = new double[3], hi = new double[3];
            span(stem, plane + sg * 0.2, plane + sg * 0.8, lo, hi);
            lo[so[a]] = c[so[a]] - r + 0.5;
            hi[so[a]] = c[so[a]] + r - 0.5;
            lo[so[1 - a]] = c[so[1 - a]] - 0.4;
            hi[so[1 - a]] = c[so[1 - a]] + 0.4;
            boxD(m, lo, hi, PIPE[0]).named("spoke " + a).argb(shown);
        }
    }

    /**
     * A signal pin's half width as drawn (px): well under its box's (the pick and contact boxes keep their size), so it
     * reads as a thin stub on the head (Baughn 2026-11-29: thinner; a device's pins are drawn on their own, PinBox).
     */
    static final double PIN_HALF = 0.5;

    /**
     * A fitting's signal pin (SignalFitting.pin): a stub in the device pins' signal colour (PinBox.SIGNAL_RGB) from
     * where its head is drawn to end (from, on the head's axis) to the pin's tip.
     */
    static Solid pin(Model m, SignalFitting f, double from) {
        int[] tip = f.pin()[0];
        int ax = CableRouter.axis(f.head());
        double[] lo = new double[3], hi = new double[3];
        for (int i = 0; i < 3; i++) {
            lo[i] = tip[i] - PIN_HALF;
            hi[i] = tip[i] + PIN_HALF;
        }
        span(ax, from, tip[ax], lo, hi);
        // (a bus pin in the device bus pins' violet)
        float[] rgb = f.busPin() ? mods.eln.node.six.PinBox.BUS_RGB : mods.eln.node.six.PinBox.SIGNAL_RGB;
        return boxD(m, lo, hi, PLAIN).named(f.busPin() ? "bus pin" : "signal pin").rgb(rgb[0], rgb[1], rgb[2]);
    }

    /** The drawn radius of the pipe a fitting sits on (the one through its point), or the narrowest of its grid width. */
    static double pipeRadius(List<VoxelPart> parts, int x, int y, int z, int bore) {
        for (VoxelPart p : parts) if (p instanceof PipePart pipe && pipe.passes(x, y, z)) return pipe.drawn() / 2;
        for (int t = 0; t < PipePart.TIER_NAME.length; t++) if (PipeSpec.ofTier(t).grid() == bore) return PipeSpec.ofTier(t).drawn() / 2;
        return bore / 2.0;
    }

    /**
     * A fitting's size step (px) on a pipe of drawn radius rp: the old fittings (made for the 4-voxel pipe, radius 2)
     * at their size on the large alloy pipe, and at half of it on iron (Baughn 2026-10-30: the safety valve looked
     * huge on the thin pipes), a little more on alloy so its body stays clear of the pipe's surface.
     */
    static double fittingScale(double rp) {
        return Math.min(1, Math.max(0.5, 0.8 * rp));
    }

    /** The pipe solid a fitting sits on (for its relations): the drawn pipe through its point along axis. */
    static Solid pipeUnder(Model m, int axis, double[] c, double rp) {
        int[] o = others(axis);
        return m.add(Frustum.cylinder(axis, c[o[0]], c[o[1]], rp, 0, 16)).named("pipe under").ghost();
    }

    /** The axis a fitting's outlet points along, and the pipe's axis (the first axis across it the pipe runs on). */
    static int outletAxis(int outlet) {
        return outlet / 2 == 0 ? 1 : outlet / 2 == 1 ? 2 : 0;
    }

    static int pipeAxis(List<VoxelPart> parts, int x, int y, int z, int outletAxis) {
        for (VoxelPart p : parts)
            if (p instanceof PipePart pipe && pipe.passes(x, y, z))
                for (int a = 0; a < 3; a++) {
                    if (a == outletAxis) continue;
                    int[] lo = {x, y, z}, hi = {x, y, z};
                    lo[a] -= 1;
                    hi[a] += 1;
                    if (pipe.passes(lo[0], lo[1], lo[2]) && pipe.passes(hi[0], hi[1], hi[2])) return a;
                }
        return outletAxis == 0 ? 1 : 0;
    }

    /**
     * The safety valve: a brass body standing on the pipe (from its axis, so it meets the round surface), a red cap
     * stacked on the body (Argon/Baughn 2026-10-30: the old cap ended in the body's top plane and z-fought), sized to the
     * pipe as drawn. On a pipe's upper end: endValve.
     */
    static void safetyValve(Model m, SafetyValvePart sv, List<VoxelPart> parts) {
        double rp = pipeRadius(parts, sv.x, sv.y, sv.z, sv.bore), s = fittingScale(rp);
        int ax = outletAxis(sv.outlet), dir = sv.outlet % 2 == 1 ? 1 : -1;
        double[] c = {sv.x, sv.y, sv.z};
        int[] o = others(ax);
        if (sv.end) {
            endValve(m, sv, parts, rp, s);
            return;
        }
        double base = c[ax], top = base + dir * (rp + 3 * s), end = top + dir * s;
        Solid body = tube(m, ax, c[o[0]], c[o[1]], 1.4 * s, Math.min(base, top), Math.max(base, top), PIPE[0]).named("safety valve body").rgb(0.8f, 0.6f, 0.3f);
        // (a purge valve's cap is blue: Baughn 2026-11-10; a breather's green, as its icon's hood)
        Solid cap = tube(m, ax, c[o[0]], c[o[1]], 2 * s, Math.min(top, end), Math.max(top, end), PIPE[0]).named("safety valve cap");
        if (sv.breather) cap.rgb(0.2f, 0.6f, 0.25f);
        else cap.rgb(sv.purge ? 0.2f : 0.75f, sv.purge ? 0.4f : 0.15f, sv.purge ? 0.8f : 0.12f);
        Solid hit = box(m, sv.boxes().get(0), null).named("safety valve hitbox").ghost();
        Solid pipe = pipeUnder(m, pipeAxis(parts, sv.x, sv.y, sv.z, ax), c, rp);
        double ref = Math.max(rp, 0.5);   // (thin 0.5-bore sensor stubs keep readable fittings without scaling down below 1.0-pipe proportions)
        m.attach(body, pipe, rp).abut(body, cap).within(cap, hit).disjoint(cap, pipe)
            .ratio("safety valve cap radius / pipe radius", 2 * s / ref, 0.5, 2).ratio("safety valve body radius / pipe radius", 1.4 * s / ref, 0.4, 1.5);
    }

    /**
     * The safety valve on a pipe's upper end (SafetyValvePart.end; Baughn 2026-11-28): the same body and cap in line with
     * the pipe, standing where the valve's box starts, half the pipe's grid width over its last point, and exactly as
     * tall as the box (SafetyValvePart.endHeight), so what is seen of the valve is what is picked as the valve. The
     * pipe is drawn only to its last point: a collar of its own look carries it up to the body's foot, inside the
     * pipe's box, where the crosshair reads the pipe.
     */
    static void endValve(Model m, SafetyValvePart sv, List<VoxelPart> parts, double rp, double s) {
        int tier = 0;
        for (VoxelPart p : parts) if (p instanceof PipePart pipe && pipe.passes(sv.x, sv.y, sv.z)) tier = pipe.tier;
        double foot = sv.y + sv.bore / 2.0, top = foot + SafetyValvePart.endHeight(sv.bore), neck = top - s;
        Solid collar = tube(m, 1, sv.x, sv.z, rp, sv.y, foot, PIPE[tier]).named("pipe end");
        Solid body = tube(m, 1, sv.x, sv.z, 1.4 * s, foot, neck, PIPE[0]).named("safety valve body").rgb(0.8f, 0.6f, 0.3f);
        Solid cap = tube(m, 1, sv.x, sv.z, 2 * s, neck, top, PIPE[0]).named("safety valve cap");
        if (sv.breather) cap.rgb(0.2f, 0.6f, 0.25f);
        else cap.rgb(sv.purge ? 0.2f : 0.75f, sv.purge ? 0.4f : 0.15f, sv.purge ? 0.8f : 0.12f);
        Solid hit = box(m, sv.boxes().get(0), null).named("safety valve hitbox").ghost();
        boolean bodyNarrower = 1.4 * s <= rp;
        double ref = Math.max(rp, 0.5);
        m.abut(bodyNarrower ? body : collar, bodyNarrower ? collar : body).abut(body, cap).within(cap, hit).within(body, hit).disjoint(cap, collar)
            .ratio("safety valve cap radius / pipe radius", 2 * s / ref, 0.5, 2).ratio("safety valve body radius / pipe radius", 1.4 * s / ref, 0.4, 1.5);
    }

    /**
     * A fitting's own frame (plan #653 step 3): coordinates along the pipe (p), out along the head (h, from the pipe's
     * axis toward the head's way) and across both (w), round the fitting's point; solids built in it land on the block's
     * axes (no rotation: boxes and cylinders stay axis-aligned, as the checker likes them).
     */
    static final class Local {
        final double[] c;
        final int pa, ha, wa, sg, ws;

        Local(double[] c, int pipeAxis, int head) {
            this(c, pipeAxis, head, false);
        }

        /** reversed: turned half round about the head's axis (PipeSensorPart.flip), so +w is the world's -across and +p
         *  its -along: a half turn, not a mirror, so what reads clockwise still does. */
        Local(double[] c, int pipeAxis, int head, boolean reversed) {
            this.c = c;
            this.pa = pipeAxis;
            this.ha = CableRouter.axis(head);
            this.wa = 3 - pipeAxis - ha;
            this.sg = head % 2 == 1 ? 1 : -1;
            this.ws = reversed ? -1 : 1;
        }

        /** The world coordinate on axis a of a point (p, h, w). */
        double world(int a, double p, double h, double w) {
            return a == pa ? c[a] + ws * p : a == ha ? c[a] + sg * h : c[a] + ws * w;
        }

        /** A box from (p0, h0, w0) to (p1, h1, w1). */
        Solid box(Model m, double p0, double p1, double h0, double h1, double w0, double w1) {
            double[] lo = new double[3], hi = new double[3];
            for (int a = 0; a < 3; a++) {
                double u = world(a, p0, h0, w0), v = world(a, p1, h1, w1);
                lo[a] = Math.min(u, v);
                hi[a] = Math.max(u, v);
            }
            return boxD(m, lo, hi, PIPE[0]);
        }

        /** A frustum along the local axis along ('p', 'h' or 'w'), centred at (p, h, w) across it, r0 at a0 and r1 at a1
         *  (local coordinates along it), sides corners (phase 0.5: flats facing the axes). */
        Solid frustum(Model m, char along, double p, double h, double w, double r0, double r1, double a0, double a1, int sides) {
            int ax = along == 'p' ? pa : along == 'h' ? ha : wa;
            int[] o = others(ax);
            double[] at = {world(0, p, h, w), world(1, p, h, w), world(2, p, h, w)};
            double b0 = along == 'p' ? world(ax, a0, h, w) : along == 'h' ? world(ax, p, a0, w) : world(ax, p, h, a0);
            double b1 = along == 'p' ? world(ax, a1, h, w) : along == 'h' ? world(ax, p, a1, w) : world(ax, p, h, a1);
            Frustum f = b0 <= b1 ? new Frustum(ax, at[o[0]], at[o[1]], r0, r1, b0, b1, sides, 0.5) : new Frustum(ax, at[o[0]], at[o[1]], r1, r0, b1, b0, sides, 0.5);
            return m.add(f).material(PIPE[0]).uv(TUBE_UV).culled();
        }

        /** A box from (p0, h0, w0) to (p1, h1, w1) as a chamfered box (VoxelGeometry.chamfered): its faces, then its
         *  bevels. */
        Solid[] chamfered(Model m, double p0, double p1, double h0, double h1, double w0, double w1, double b) {
            double[] lo = new double[3], hi = new double[3];
            for (int a = 0; a < 3; a++) {
                double u = world(a, p0, h0, w0), v = world(a, p1, h1, w1);
                lo[a] = Math.min(u, v);
                hi[a] = Math.max(u, v);
            }
            return VoxelGeometry.chamfered(m, lo, hi, b);
        }

        Solid cylinder(Model m, char along, double p, double h, double w, double r, double a0, double a1) {
            return frustum(m, along, p, h, w, r, r, a0, a1, 12);
        }
    }

    /**
     * The pipe sensors (Baughn 2026-10-27; own models, plan #653 step 3), told apart by shape alone (colourblind-safe),
     * each inside its boxes (PipeSensorPart.boxes: 4 across, 3 out from the pipe's grid width; the fluid bus sensor's
     * wider, with a cube round the pipe), standing on the pipe from its axis:
     * <ul>
     * <li>pressure: a bourdon gauge: a steel siphon stem, an eight-sided steel case facing across the pipe and the head, a
     * white dial with a needle swept by the reading's share of full scale (shown: published on a 5 % change, as the old
     * dial's colour), twelve o'clock up;</li>
     * <li>temperature: a thermowell: a hex boss on the pipe, a thin well, a round copper head with a band round it;</li>
     * <li>steam quality: a sampling probe: a thin sample tube up to a small square calorimeter can lying across, a band
     * round one end;</li>
     * <li>fluid bus: an analyzer, a sleeve round the pipe under a housing with a lamp for each row (analyzer);</li>
     * </ul>
     * The temperature and quality sensors' bands show the reading as the old
     * dial did, green at zero to red at full scale (Baughn 2026-11-29), so every kind shows it. A reversed sensor (PipeSensorPart.flip) is built in its
     * frame turned half round about the head: the dial faces the other way, the band at the can's other end.
     * Sized to the pipe as drawn (the old dial's step, fittingScale), its pin from the top of the head's box.
     */
    static void sensor(Model m, PipeSensorPart ps, List<VoxelPart> parts) {
        double rp = pipeRadius(parts, ps.x, ps.y, ps.z, ps.bore), s = fittingScale(rp), ref = Math.max(rp, 0.5);
        int ax = outletAxis(ps.outlet);
        double[] c = {ps.x, ps.y, ps.z};
        int pa = pipeAxis(parts, ps.x, ps.y, ps.z, ax);
        Local l = new Local(c, pa, ps.outlet, ps.flip);
        double top = ps.bore / 2.0 + 3;   // (the box's far side: the head reaches it, the pin starts there)
        Solid pipe = pipeUnder(m, pa, c, rp);
        Solid hit = box(m, ps.boxes().get(0), null).named("sensor hitbox").ghost();
        Solid stem, head;
        if (ps.sensing == PipeSensorPart.PRESSURE) {
            // (r: the case's flat radius, its flats facing the head's way and along the pipe; between the box's near side,
            // the grid width's half, and its far side; its dial faces across the pipe and the head, toward +across (-across
            // reversed: PipeSensorPart.flip), so it is read from beside the pipe; with a level pipe and the head to a side
            // that is up, or down reversed)
            double r = Math.min(1.8, (top - Math.max(rp, ps.bore / 2.0) - 0.3) / 2), mid = top - r, t = 1.0;   // (t: half its thickness, over the pin's)
            stem = l.cylinder(m, 'h', 0, 0, 0, 0.35 * s + 0.15, 0, mid - r).named("sensor siphon").rgb(0.62f, 0.63f, 0.66f);
            double k8 = Math.cos(Math.PI / 8);   // (eight sides)
            head = l.frustum(m, 'w', 0, mid, 0, r / k8, r / k8, -t, t, 8).named("gauge case").rgb(0.7f, 0.7f, 0.72f);
            Solid face = l.frustum(m, 'w', 0, mid, 0, (r - 0.25) / k8, (r - 0.25) / k8, t, t + 0.1, 8).named("gauge dial").material(PLAIN).rgb(0.95f, 0.95f, 0.92f);
            // the needle: built along +h from the dial's centre, turned about the dial's normal (+w) so it reads as a
            // gauge does in the world: twelve o'clock up (or, on a dial facing up, away from the pipe), from half past seven
            // at zero clockwise (seen from the dial) to half past four at full scale; a positive turn about +across is
            // anticlockwise seen from there
            Solid needle = l.box(m, -0.15, 0.15, mid - 0.15, mid + 0.9 * (r - 0.25), t + 0.1, t + 0.18).named("gauge needle").material(PLAIN).rgb(0.75f, 0.1f, 0.08f);
            double f = Utils.limit(ps.shown, 0, 1);
            double[] hv = new double[3], up = {0, 1, 0};
            hv[l.ha] = l.sg;
            int e1 = (l.wa + 1) % 3, e2 = (l.wa + 2) % 3;   // (right-handed about +across)
            double hAng = Math.atan2(hv[e2], hv[e1]);
            double upAng = Math.abs(up[e1]) + Math.abs(up[e2]) < 1e-9 ? hAng : Math.atan2(up[e2], up[e1]);
            double ang = upAng + l.ws * Math.toRadians(135 - 270 * f) - hAng;   // (reversed: the dial faces -across, seen from there)
            double[] at = {l.world(0, 0, mid, 0), l.world(1, 0, mid, 0), l.world(2, 0, mid, 0)};
            org.erisia.cad.Frame turn = l.wa == 0 ? org.erisia.cad.Frame.rotX(ang) : l.wa == 1 ? org.erisia.cad.Frame.rotY(ang) : org.erisia.cad.Frame.rotZ(ang);
            needle.at(org.erisia.cad.Frame.translation(at[0], at[1], at[2]).then(turn).then(org.erisia.cad.Frame.translation(-at[0], -at[1], -at[2])));
            m.abut(stem, head).abut(face, head).abut(needle, face).within(head, hit).within(face, hit)
                .ratio("gauge radius / pipe radius", r / ref, 0.4, 3.5);
            // (its pin comes out of the case's top, from just over the dial: the case's top flat is narrower than the pin)
            if (ps.pin() != null) m.attach(pin(m, ps, l.world(l.ha, 0, mid + r - 0.2, 0)), head, 0.21);
        } else if (ps.sensing == PipeSensorPart.TEMPERATURE) {
            double boss = rp + 0.6 * s, r = Math.min(1.4, 0.9 + 0.5 * s), h0 = top - 1.6 * s - 0.4;
            stem = l.frustum(m, 'h', 0, 0, 0, 0.8 * s + 0.45, 0.8 * s + 0.45, 0, boss, 6).named("thermowell boss").rgb(0.62f, 0.63f, 0.66f);
            Solid well = l.cylinder(m, 'h', 0, 0, 0, 0.25 * s + 0.1, boss, h0).named("thermowell").rgb(0.7f, 0.7f, 0.72f);
            head = l.cylinder(m, 'h', 0, 0, 0, r, h0, top).named("thermowell head").rgb(0.8f, 0.5f, 0.3f);
            // (the reading band round the head's middle, a tenth proud of it, as the calorimeter's)
            double hm = (h0 + top) / 2, bw = Math.min(0.4, (top - h0) / 4);
            Solid band = l.cylinder(m, 'h', 0, 0, 0, r + 0.1, hm - bw, hm + bw).named("thermowell band").material(PLAIN).argb(readingRgb(ps.shown));
            m.abut(well, stem).abut(well, head).within(head, hit).within(band, hit).ratio("thermowell head radius / pipe radius", r / ref, 0.4, 3);
        } else if (ps.sensing == PipeSensorPart.BUS) {
            analyzer(m, ps, l, rp, top);
            return;
        } else {
            // (a square can lying across, its top a tenth under the box's far side, where the pin stands on it; the reading
            // band round it off the pin's side, a tenth proud of it all round)
            double r = Math.min(0.9, (top - rp - 0.6) / 2), mid = top - 0.1 - r, len = Math.min(1.8, 1.2 + s);
            stem = l.cylinder(m, 'h', 0, 0, 0, Math.min(0.25 * s + 0.1, rp * 0.72), 0, mid - r).named("sample tube").rgb(0.62f, 0.63f, 0.66f);
            head = l.box(m, -r, r, mid - r, mid + r, -len, len).named("calorimeter can").rgb(0.7f, 0.7f, 0.72f);
            Solid band = l.box(m, -r - 0.1, r + 0.1, mid - r - 0.1, mid + r + 0.1, 0.9, 1.5).named("calorimeter band").material(PLAIN).argb(readingRgb(ps.shown));
            m.abut(stem, head).within(head, hit).within(band, hit).ratio("calorimeter size / pipe radius", r / ref, 0.3, 2.5);
            if (ps.pin() != null) m.abut(pin(m, ps, l.world(l.ha, 0, mid + r, 0)), head);
        }
        m.attach(stem, pipe, rp).disjoint(head, pipe);
        if (ps.pin() != null && ps.sensing == PipeSensorPart.TEMPERATURE) m.abut(pin(m, ps, l.world(l.ha, 0, top, 0)), head);
    }

    /**
     * The fluid bus sensor as an analyzer (Baughn 2026-12-18: it holds six sensors, so it should look like a device that
     * does; after the Stationeers pipe analyzer): an eight-sided steel sleeve clamped round the pipe with a gold collar
     * near each end (the bus contacts' gold), three probe bosses down each side (the six sensors), and on top a violet
     * housing, its edges bevelled in a lighter trim, with a dark screen facing across (the gauge dial's way; reversed with
     * the sensor) holding a lamp for each row in its reading colour (dark when off; Row.shown, stepped), the first row's
     * top left seen from in front on every sensor. The sleeve's radius fits the pipe's grid width where it can; its
     * length and the housing's grow with the pipe as a valve body does (PipeSensorPart.half). All inside its boxes; its
     * pin from the housing's top.
     */
    static void analyzer(Model m, PipeSensorPart ps, Local l, double rp, double top) {
        int half = ps.half();
        double k8 = Math.cos(Math.PI / 8);
        // (a ghost over its housing's and sleeve's boxes, for the checker's within)
        int[] hb = ps.boxes().get(0), rb = ps.boxes().get(1);
        Solid hit = box(m, new int[]{Math.min(hb[0], rb[0]), Math.min(hb[1], rb[1]), Math.min(hb[2], rb[2]),
            Math.max(hb[3], rb[3]), Math.max(hb[4], rb[4]), Math.max(hb[5], rb[5])}, null).named("sensor hitbox").ghost();
        double rs = Math.max(Math.max(0.95, rp + 0.3), Math.min(rp + 0.55, ps.bore / 2.0)), len = half - 0.1;
        Solid sleeve = l.frustum(m, 'p', 0, 0, 0, rs / k8, rs / k8, -len, len, 8).named("analyzer sleeve").rgb(0.36f, 0.37f, 0.40f);
        m.within(sleeve, hit);
        for (double e : new double[]{-1, 1}) {
            double at = e * (len - 0.3);   // (past the housing's ends, short of the sleeve's: faces closer than Checker.EPS z-fight)
            m.within(l.frustum(m, 'p', 0, 0, 0, (rs + 0.2) / k8, (rs + 0.2) / k8, at - 0.15, at + 0.15, 8).named("analyzer collar").material(PLAIN).rgb(0.85f, 0.68f, 0.24f), hit);
        }
        for (double side : new double[]{-1, 1})
            for (double pp : new double[]{-0.5 * len, 0, 0.5 * len}) {
                Solid probe = l.box(m, pp - 0.3, pp + 0.3, -0.3, 0.3, side < 0 ? -rs - 0.4 : rs, side < 0 ? -rs : rs + 0.4).named("analyzer probe").rgb(0.62f, 0.63f, 0.66f);
                m.abut(probe, sleeve).within(probe, hit);
            }
        // (the housing: its edges bevelled, the bevels in a lighter trim; Baughn 1583457697167319215; raised to fill its head box on thin pipes)
        double h0 = rs - 0.2, h1 = Math.min(top - 0.1, rs + 2.6), hw = Math.min(half - 0.1, Math.max(1.3, 0.6 * rp)), hl = len - 0.6, b = 0.22;
        float[] body = {0.5f, 0.34f, 0.62f}, trim = {0.66f, 0.55f, 0.74f};
        Solid[] housing = l.chamfered(m, -hl, hl, h0, h1, -hw, hw, b);
        Solid head = housing[0].named("analyzer housing").rgb(body[0], body[1], body[2]);
        housing[1].named("analyzer trim").rgb(trim[0], trim[1], trim[2]);
        double s0 = h0 + 0.35, s1 = h1 - 0.3;
        Solid screen = l.box(m, -hl + 0.3, hl - 0.3, s0, s1, hw, hw + 0.08).named("analyzer screen").material(PLAIN).rgb(0.08f, 0.16f, 0.1f);
        // (the lamps: two rows of three, the first row's top left as seen from the screen's side)
        double lw = Math.min(0.25, (hl - 0.3) / 3.4), lh = Math.min(0.24, (s1 - s0) / 5.2), sp = 2 * (hl - 0.3) / 3;
        // (the frame's handedness: (p, h, w) in the world is right- or left-handed by the axes' order and the head's way;
        // a half turn (reversed) keeps it, so the lamps read in one order on every sensor)
        int hand = ((l.ha - l.pa + 3) % 3 == 1 ? 1 : -1) * l.sg;
        for (int i = 0; i < PipeSensorPart.ROWS; i++) {
            var r = i < ps.rows.length ? ps.rows[i] : null;
            int argb = r == null || r.what == PipeSensorPart.Row.OFF ? rgb(0.12f, 0.2f, 0.14f) : readingRgb(r.shown);
            double pc = hand * sp * (i % 3 - 1), hc = (s0 + s1) / 2 + (i < 3 ? 1 : -1) * (s1 - s0) / 4;
            Solid lamp = l.box(m, pc - lw, pc + lw, hc - lh, hc + lh, hw + 0.08, hw + 0.14).named("analyzer lamp").material(PLAIN).argb(argb);
            m.abut(lamp, screen);
        }
        m.abut(screen, head).attach(head, sleeve, 0.25).within(head, hit).within(housing[1], hit).within(screen, hit);
        if (ps.pin() != null) m.abut(pin(m, ps, l.world(l.ha, 0, h1, 0)), head);
    }

    /**
     * A box from lo to hi with every edge bevelled by b, as two surfaces that close it together: its six faces (each
     * short of the box's by b at every edge), and the bevels (a strip along each edge and a triangle at each corner), so
     * the bevels may be drawn apart (a trim). Each polygon wound counter-clockwise seen from outside, and a quad (the
     * corners' triangles too: VoxelGeometry.quad).
     */
    static Solid[] chamfered(Model m, double[] lo, double[] hi, double b) {
        org.erisia.cad.Mesh faces = new org.erisia.cad.Mesh(null), bevels = new org.erisia.cad.Mesh(null);
        double[] c = new double[3];
        for (int a = 0; a < 3; a++) c[a] = (lo[a] + hi[a]) / 2;
        for (int a = 0; a < 3; a++) {
            int i = (a + 1) % 3, j = (a + 2) % 3;
            for (int sa = 0; sa < 2; sa++) {   // (a face)
                double[][] q = new double[4][3];
                for (int k = 0; k < 4; k++) {
                    q[k][a] = sa == 0 ? lo[a] : hi[a];
                    q[k][i] = (k == 1 || k == 2) ? hi[i] - b : lo[i] + b;
                    q[k][j] = k >= 2 ? hi[j] - b : lo[j] + b;
                }
                faces.poly(outward(q, c));
            }
            for (int si = 0; si < 2; si++)   // (the bevel along the edge parallel to a, at side si of i and sj of j)
                for (int sj = 0; sj < 2; sj++) {
                    double ci = si == 0 ? lo[i] : hi[i], di = si == 0 ? -b : b, cj = sj == 0 ? lo[j] : hi[j], dj = sj == 0 ? -b : b;
                    double[][] q = new double[4][3];
                    double[] along = {lo[a] + b, hi[a] - b, hi[a] - b, lo[a] + b};
                    for (int k = 0; k < 4; k++) {
                        q[k][a] = along[k];
                        q[k][i] = k < 2 ? ci : ci - di;
                        q[k][j] = k < 2 ? cj - dj : cj;
                    }
                    bevels.poly(outward(q, c));
                }
        }
        for (int corner = 0; corner < 8; corner++) {   // (a corner's triangle)
            double[] k = new double[3], d = new double[3];
            for (int a = 0; a < 3; a++) {
                boolean up = (corner >> a & 1) != 0;
                k[a] = up ? hi[a] : lo[a];
                d[a] = up ? b : -b;
            }
            double[][] q = new double[3][];
            for (int a = 0; a < 3; a++) {
                q[a] = new double[3];
                for (int e = 0; e < 3; e++) q[a][e] = e == a ? k[e] : k[e] - d[e];
            }
            // (as a quad with its last corner twice: a block model's faces are quads)
            double[][] t = outward(q, c);
            bevels.poly(t[0], t[1], t[2], t[2]);
        }
        return new Solid[]{m.add(faces).material(PLAIN).uv(FLAT_UV), m.add(bevels).material(PLAIN).uv(FLAT_UV)};
    }

    /** The polygon's corners turned to wind counter-clockwise seen from outside a convex solid about c. */
    static double[][] outward(double[][] q, double[] c) {
        double[] o = new double[3];
        for (double[] p : q) for (int a = 0; a < 3; a++) o[a] += p[a] / q.length;
        if (dot(cross(sub(q[1], q[0]), sub(q[2], q[0])), sub(o, c)) >= 0) return q;
        double[][] r = new double[q.length][];
        for (int k = 0; k < q.length; k++) r[k] = q[q.length - 1 - k];
        return r;
    }

    /** A sensor's reading colour (as the old dial's): green at zero, through amber, to red at full scale (share 0..1). */
    static int readingRgb(double share) {
        float f = (float) Utils.limit(share, 0, 1);
        return rgb(0.2f + 0.7f * f, 0.75f - 0.55f * f, 0.15f);
    }

    /** A pipe: a round tube along each straight piece, a fitting ring at each bend, a flange where it meets a face. */
    static void pipe(Model m, PipePart pipe, Identifier sprite, int argb, boolean[] adapters) {
        double r = pipe.drawn() / 2.0;
        int[] p = pipe.points;
        int n = p.length / 3;
        double[] pts = new double[p.length];
        for (int i = 0; i < p.length; i++) pts[i] = p[i];
        // run into the bend a little so the tubes meet without a gap
        List<Frustum> pieces = Sweep.along(pts, r, 0.7);
        for (int pi = 0; pi < pieces.size(); pi++) {
            Frustum piece = pieces.get(pi);
            m.add(piece).named("pipe").material(sprite).argb(argb).uv(TUBE_UV).culled();
            int f0 = piece.axis == 1 ? 0 : piece.axis == 2 ? 2 : 4;
            boolean open0 = piece.a0 == 0 && adapters[f0], open1 = piece.a1 == 16 && adapters[f0 + 1];
            if (pi == 0 && (pipe.tankEnds & 1) != 0) {
                if (p[piece.axis] == 0) open0 = true;
                if (p[piece.axis] == 16) open1 = true;
            }
            if (pi == pieces.size() - 1 && (pipe.tankEnds & 2) != 0) {
                int last = 3 * (n - 1);
                if (p[last + piece.axis] == 0) open0 = true;
                if (p[last + piece.axis] == 16) open1 = true;
            }
            piece.open(open0, open1);
        }
        // a fitting ring at each bend: {axis, c1, c2, from, to} (along the incoming piece, round the corner). Two bends
        // close together (a large pipe's S or U, a few voxels apart) share one sleeve along the piece between them: two
        // rings there crossed at right angles, and each one's end poked out through the other's side (AdventurAgent
        // 2026-10-30: a wedge on the S's knuckle; earlier their sides z-fought)
        // proportional ring reach (0.3 / 0.35 keeps XL's legacy r + 0.30 reach when pad hits its 0.35 cap)
        double pad = PipeSpec.bendPad(r), reach = r + pad * (0.3 / 0.35);
        List<double[]> rings = new ArrayList<>();
        int last = -1;
        for (int i = 1; i < n - 1; i++) {
            int[] c = {p[3 * i], p[3 * i + 1], p[3 * i + 2]};
            int axis = p[3 * i - 3] != c[0] ? 0 : p[3 * i - 2] != c[1] ? 1 : 2;
            int[] o = others(axis);
            double[] ring = {axis, c[o[0]], c[o[1]], c[axis] - reach, c[axis] + reach};
            if (last == i - 1 && !rings.isEmpty()) {
                // the previous bend is this piece's start: near enough that the rings would meet?
                int[] q = {p[3 * i - 3], p[3 * i - 2], p[3 * i - 1]};
                double gap = Math.abs(c[axis] - q[axis]);
                if (gap < 2 * (r + pad)) {
                    rings.set(rings.size() - 1, new double[]{axis, c[o[0]], c[o[1]], Math.min(c[axis], q[axis]) - reach, Math.max(c[axis], q[axis]) + reach});
                    last = -1;   // (merged: a third bend starts afresh)
                    continue;
                }
            }
            rings.add(ring);
            last = i;
        }
        for (double[] g : rings)
            m.add(new Frustum((int) g[0], g[1], g[2], r + pad, r + pad, g[3], g[4], SIDES, 0.5))
                .named("pipe fitting").material(sprite).argb(argb).uv(TUBE_UV).culled();
        double rf = PipeSpec.flangeRadius(r), fl = PipeSpec.flangeLength(r);
        for (int end = 0; end < 2; end++) {
            int i = end == 0 ? 0 : n - 1;
            int x = p[3 * i], y = p[3 * i + 1], z = p[3 * i + 2];
            int face = PipePart.faceOf(x, y, z);
            if (face < 0 || adapters[face] || (pipe.tankEnds & (1 << end)) != 0) continue;
            int axis = face <= 1 ? 1 : face <= 3 ? 2 : 0;
            int[] c = {x, y, z};
            int[] o = others(axis);
            double at = c[axis];
            tube(m, axis, c[o[0]], c[o[1]], rf, at == 0 ? 0 : 16 - fl, at == 0 ? fl : 16, sprite).named("pipe flange").argb(argb);
        }
    }

    /** A cable's jacket colour: a power cable's spec colour (Baughn 2026-11-06), else black; the field bus violet, as
     *  real Profibus cable is; a burnt one's char sprite untinted. */
    static int cableArgb(CablePart c) {
        return c.burnt != null ? 0xFFFFFFFF : c.tierInfo().bus() ? rgb(0.62f, 0.38f, 0.80f) : insulation(c);
    }

    /**
     * A cable: its boxes, textured as six-node cables are (CableRender): the strip of the texture's left half centred
     * on u = 1/4, across the cable on top and running down its sides, v along it.
     */
    static void cable(Model m, CablePart c, int argb, List<int[]> drawn, List<VoxelPart> parts) {
        List<int[]> boxes = c.boxes();
        int[] p = c.points;
        List<CablePart.Drawn> hung = c.isKnuckle() ? List.of() : c.drawn();
        double[][] shortTo = hung.isEmpty() ? shortEnds(c, parts) : new double[2][];
        double arc = 0;   // (the polyline's arc length at segment i's start: the hung spans are given in it)
        for (int i = 0; i < boxes.size(); i++) {
            int along, n;
            if (c.isKnuckle()) {
                along = p[0] != 0 && p[0] != 16 ? 0 : p[1] != 0 && p[1] != 16 ? 1 : 2;
                n = along == 1 ? 0 : 1;
            } else {
                int k = 3 * (i + 1);
                along = p[k] != p[k - 3] ? 0 : p[k + 1] != p[k - 2] ? 1 : 2;
                n = CablePart.normalAxis(c.face);
            }
            int[] raw = boxes.get(i).clone();
            if (!c.isKnuckle() && hung.isEmpty()) {
                if (i == 0) cornerFill(c, 0, raw, along, parts);
                if (i == boxes.size() - 1) cornerFill(c, 1, raw, along, parts);
            }
            int[] bx = trim(raw, along, drawn);
            if (bx == null) continue;
            drawn.add(bx);
            int w = 3 - along - n;
            double cw = (bx[w] + bx[w + 3]) / 2.0, half = (bx[w + 3] - bx[w]) / 2.0;
            boolean knuckle = c.isKnuckle();
            double top = c.isKnuckle() || CablePart.plane(c.face) == 0 ? bx[n + 3] : bx[n];
            final int alongF = along;
            // a riser no longer than the cable is thick (a climb over a support, a step up a stair): its sides take the
            // stripes of the runs either side, along its normal, not up it (Baughn: garbled stripes on a VHV crossing)
            int segLenUv = knuckle ? 0 : Math.abs(p[3 * (i + 1)] - p[3 * i]) + Math.abs(p[3 * (i + 1) + 1] - p[3 * i + 1]) + Math.abs(p[3 * (i + 1) + 2] - p[3 * i + 2]);
            boolean riser = !knuckle && boxes.size() == 1 && segLenUv <= Math.max(c.tierInfo().height(), 2) * 2 && along != n;
            final double riserTop = bx[along + 3];
            UvMap uv = f -> {
                // (the face's axis from its normal: a sagging cable's faces are a mesh's, a little tilted)
                int fa = Math.abs(f.nx) >= Math.abs(f.ny) && Math.abs(f.nx) >= Math.abs(f.nz) ? 0 : Math.abs(f.ny) >= Math.abs(f.nz) ? 1 : 2;
                float[] out = new float[8];
                for (int j = 0; j < 4; j++) {
                    double[] v = {f.xyz[3 * j], f.xyz[3 * j + 1], f.xyz[3 * j + 2]};
                    double u, vv = v[along] / 16;
                    double depth = Math.abs(top - v[n]);
                    if (knuckle) {
                        // (a knuckle round an outer corner: the strip across the cable, which here runs along the edge (its
                        // `along`), so the stripes go on round the corner from both runs; its two ends are the sides)
                        double ck = (bx[along] + bx[along + 3]) / 2.0, hk = (bx[along + 3] - bx[along]) / 2.0;
                        u = fa == along ? 0.25 + Math.signum(v[along] - ck) * hk / 32 : 0.25 + (v[along] - ck) / 32;
                        vv = 0.5;
                    } else if (fa == w && riser) {
                        u = 0.25 + Math.signum(v[w] - cw) * (half / 32 + Math.abs(riserTop - v[along]) / 16);
                        vv = v[n] / 16;
                    } else if (fa == w) u = 0.25 + Math.signum(v[w] - cw) * (half / 32 + depth / 16);
                    else u = 0.25 + (v[w] - cw) / 32;
                    if (fa == along && !knuckle) vv = 0.5 - depth / 16;
                    out[2 * j] = (float) Utils.limit(u, 0, 1);
                    out[2 * j + 1] = (float) Utils.limit(vv, 0, 1);
                }
                return out;
            };
            Identifier sprite = jacket(c);
            int segLen = knuckle ? 0 : Math.abs(p[3 * (i + 1)] - p[3 * i]) + Math.abs(p[3 * (i + 1) + 1] - p[3 * i + 1]) + Math.abs(p[3 * (i + 1) + 2] - p[3 * i + 2]);
            double[] cut = null;   // (an end with no joint, drawn short: shortEnds)
            for (int e = 0; e < 2 && !knuckle; e++)
                if (shortTo[e] != null && (int) shortTo[e][0] == (e == 0 ? 0 : boxes.size() - 1)) {
                    if (cut == null) cut = new double[]{bx[along], bx[along + 3]};
                    double to = shortTo[e][1];
                    if (shortTo[e][2] > 0) cut[1] = Math.min(cut[1], to);
                    else cut[0] = Math.max(cut[0], to);
                }
            if (cut != null && hung.isEmpty()) {
                if (cut[1] - cut[0] > 1e-3) {
                    double[] blo = {bx[0], bx[1], bx[2]}, bhi = {bx[3], bx[4], bx[5]};
                    blo[along] = cut[0];
                    bhi[along] = cut[1];
                    m.add(new Box(blo, bhi)).material(sprite).uv(BOX_UV).culled().named("cable box " + i).argb(argb).uv(uv);
                }
            } else if (hung.isEmpty() || knuckle) box(m, bx, sprite).named("cable box " + i).argb(argb).uv(uv);
            else {
                // the box where the cable lies as routed; over a hung span the sweep below draws it instead
                double from = p[3 * i + along], dirSign = Math.signum(p[3 * (i + 1) + along] - from);
                List<double[]> keep = new ArrayList<>();
                keep.add(new double[]{arc, arc + segLen});
                for (CablePart.Drawn d : hung) keep = cut(keep, d.s0(), d.s1());
                for (double[] k : keep) {
                    double u0 = from + dirSign * (k[0] - arc), u1 = from + dirSign * (k[1] - arc);
                    double lo = Math.max(bx[along], Math.min(u0, u1)), hi = Math.min(bx[along + 3], Math.max(u0, u1));
                    // (the box's own reach past the line's ends, at the polyline's two ends, stays)
                    if (k[0] <= arc + 1e-6) {
                        if (dirSign > 0) lo = bx[along];
                        else hi = bx[along + 3];
                    }
                    if (k[1] >= arc + segLen - 1e-6) {
                        if (dirSign > 0) hi = bx[along + 3];
                        else lo = bx[along];
                    }
                    if (hi - lo < 1e-3) continue;
                    double[] blo = {bx[0], bx[1], bx[2]}, bhi = {bx[3], bx[4], bx[5]};
                    blo[along] = lo;
                    bhi[along] = hi;
                    boxD(m, blo, bhi, sprite).named("cable box " + i).argb(argb).uv(uv);
                }
            }
            arc += segLen;
        }
        if (!hung.isEmpty()) {
            Identifier sprite = jacket(c);
            for (CablePart.Drawn d : hung) sweep(m, d, c.tierInfo().width(), c.tierInfo().height(), sprite, argb);
        }
    }

    /**
     * Box b of c's end segment (along its axis) reaching on past end e by half c's width where another piece of the same
     * cable on the same face turns off from that end, as a piece's own bends do (CablePart.boxes): two pieces meeting
     * at a corner (a join between two lays) otherwise leave a notch at its outside and overlap inside it, where the
     * overlap z-fights (Baughn 2026-12-03, an odd-width HV on Incognito). trim() then cuts the later box back.
     */
    static void cornerFill(CablePart c, int e, int[] b, int along, List<VoxelPart> parts) {
        if (parts == null || (c.endsJoined >> e & 1) == 0) return;
        int[] q = c.points, pt = c.ends()[e];
        int j = e == 0 ? 3 : q.length - 6;
        double dir = Math.signum(pt[along] - q[j + along]);
        for (VoxelPart vp : parts) {
            if (vp == c || !(vp instanceof CablePart o) || o.isKnuckle() || o.face != c.face || !o.sameCable(c)) continue;
            int[][] oe = o.ends();
            for (int k = 0; k < 2; k++) {
                if (oe[k][0] != pt[0] || oe[k][1] != pt[1] || oe[k][2] != pt[2]) continue;
                int[] r = o.points;
                int jj = k == 0 ? 3 : r.length - 6;
                if (r[jj + along] != oe[k][along]) continue;   // (it goes on along the same axis: no corner)
                int width = c.tierInfo().width(), lo = width / 2, hi = width - width / 2;
                if (dir > 0) b[along + 3] = Math.max(b[along + 3], Math.min(16, pt[along] + hi));
                else if (dir < 0) b[along] = Math.min(b[along], Math.max(0, pt[along] - lo));
                return;
            }
        }
    }

    /** How far an end without a joint stops short of a block face it butts (voxels). */
    static final double SHORT_AT_FACE = 0.5;
    /** How far an end without a joint stops short of another cable's body it lies on (voxels). */
    static final double SHORT_AT_BODY = 1;

    /**
     * Where c's ends that have no joint are drawn to (Baughn 2026-12-02: touching but unjoined must look unjoined): per
     * end {segment index, the new end along its axis, outward sign}, or null where it is drawn as it lies. An end on the
     * block's boundary stops SHORT_AT_FACE short of it, an end inside another cable's box here SHORT_AT_BODY short of
     * that box (a branch merely touching a run), unless that piece of the same cable has a joined end beside it (a lay's
     * own corner, its joint recorded on the other side only). Only drawn: its boxes, routes and connections stay.
     */
    static double[][] shortEnds(CablePart c, List<VoxelPart> parts) {
        double[][] out = new double[2][];
        if (c.isKnuckle() || c.endsJoined == 3) return out;
        int[] q = c.points;
        for (int e = 0; e < 2; e++) {
            if ((c.endsJoined >> e & 1) != 0) continue;
            int i = e == 0 ? 0 : q.length - 3, j = e == 0 ? 3 : q.length - 6;
            int along = q[i] != q[j] ? 0 : q[i + 1] != q[j + 1] ? 1 : 2;
            double dir = Math.signum(q[i + along] - q[j + along]);   // (outward)
            double end = q[i + along], to = Double.NaN;
            if (end == 0 || end == 16) to = end - dir * SHORT_AT_FACE;
            for (VoxelPart vp : parts) {
                if (vp == c || !(vp instanceof CablePart o)) continue;
                // (a lay's own corner: the next piece's joined end lies on this one's line, and this end has none)
                if (o.sameCable(c) && joinedEndNear(o, c, q[i], q[i + 1], q[i + 2], c.tierInfo().height())) continue;
                for (int[] ob : o.boxes()) {
                    boolean in = true;
                    for (int a = 0; a < 3; a++) if (q[i + a] < ob[a] || q[i + a] > ob[a + 3]) in = false;
                    if (!in) continue;
                    double t = (dir > 0 ? ob[along] : ob[along + 3]) - dir * SHORT_AT_BODY;
                    to = Double.isNaN(to) ? t : dir > 0 ? Math.min(to, t) : Math.max(to, t);
                }
            }
            if (!Double.isNaN(to)) out[e] = new double[]{e == 0 ? 0 : q.length / 3 - 2, to, dir};
        }
        return out;
    }

    /** Has o an end with a joint within d of (x, y, z) on every axis, lying on c's centre line, the two meeting as a
     *  lay's own corner does (CableKnees.knee: square, in the plane of the thickness; single straight pieces only)? */
    static boolean joinedEndNear(CablePart o, CablePart c, int x, int y, int z, int d) {
        if (!CableKnees.eligible(o) || !CableKnees.eligible(c)) return false;
        int[][] ends = o.ends();
        for (int e = 0; e < 2; e++)
            if ((o.endsJoined >> e & 1) != 0 && c.passes(ends[e][0], ends[e][1], ends[e][2]) && Math.abs(ends[e][0] - x) <= d && Math.abs(ends[e][1] - y) <= d && Math.abs(ends[e][2] - z) <= d)
                for (int ec = 0; ec < 2; ec++)
                    if (CableKnees.knee(CableKnees.end(o, e), CableKnees.end(c, ec), d) != null) return true;
        return false;
    }

    /** Is c drawn from its stored shape (laid since the cable shape; older and converted cables have none)? */
    static boolean shaped(CablePart c) {
        return c.shape != null;
    }

    /**
     * A piece's slice of its route's shape (CableShape): each stretch of rings swept, four flat quads between each two
     * rings, and capped at both ends (where it meets the next piece the caps are inside the cable, and a piece drawn
     * the old way beside it still meets a closed end); its corner boxes as boxes. The stripes run along the sweep as
     * on a hung span (sweep).
     */
    static void shape(Model m, CablePart c, CableShape.Slice sl, int argb) {
        if (sl == null) return;
        Identifier sprite = jacket(c);
        int k = 0;
        for (List<CableShape.Ring> rs : sl.chains())
            ringSweep(m, rs, c.tierInfo().width(), c.tierInfo().height(), sprite, argb, null, "cable shape " + k++);
        int i = 0;
        for (CableShape.Box b : sl.boxes())
            // (a flat one, where a roll over an edge had no clear side to reach into, isn't drawn: the runs meet as they are)
            if (b.hi()[0] - b.lo()[0] > 1e-6 && b.hi()[1] - b.lo()[1] > 1e-6 && b.hi()[2] - b.lo()[2] > 1e-6)
                boxD(m, b.lo(), b.hi(), sprite).named("cable shape box " + i++).argb(argb);
    }

    /**
     * What c draws of its slice among parts: the stored slice, with an end that has no joint and lies on a block face
     * or in another cable drawn short (shortEnds, as the box drawing does: BONDED, Baughn 2026-12-02, touching but
     * unjoined must look unjoined), cut there by CableShape.clip; as stored where it hangs, or where the cut would give
     * none. Null if c has no readable shape.
     */
    public static CableShape.Slice drawnSlice(CablePart c, List<VoxelPart> parts) {
        int[] a = c.shape;
        if (CableShape.decode(a) == null) return null;
        double[][] shortTo = c.drawn().isEmpty() ? shortEnds(c, parts) : new double[2][];
        // (only a route's own end, capped: an end of a piece inside its lay is a seam, a mitre or a box's)
        CableShape.Slice sl = CableShape.decode(a);
        // (an END ring at that end: placed along the line, at arc 0 or its length)
        double len0 = c.length();
        for (int e = 0; e < 2; e++)
            if (shortTo[e] != null) {
                boolean capped = false;
                for (List<CableShape.Ring> ch : sl.chains()) {
                    double[] arcs = CableShape.arcsAlong(c.points, ch);
                    int k = e == 0 ? 0 : ch.size() - 1;
                    capped |= ch.get(k).kind() == CableShape.END && Math.abs(arcs[k] - (e == 0 ? 0 : len0)) < 0.5 + 1e-9;
                }
                if (!capped) shortTo[e] = null;
            }
        if (shortTo[0] != null || shortTo[1] != null) {
            int[] q = c.points;
            double len = c.length(), lo = 0, hi = len;
            if (shortTo[0] != null) {
                int along = q[0] != q[3] ? 0 : q[1] != q[4] ? 1 : 2;
                lo = Math.abs(shortTo[0][1] - q[along]);
            }
            if (shortTo[1] != null) {
                int k = q.length - 3, along = q[k] != q[k - 3] ? 0 : q[k + 1] != q[k - 2] ? 1 : 2;
                hi = len - Math.abs(q[k + along] - shortTo[1][1]);
            }
            int[] cut = lo < hi ? CableShape.clip(a, q, lo, hi) : null;
            if (cut != null) a = cut;
        }
        return CableShape.decode(a);
    }

    /** How far a glow surface stands proud of the cable (voxels): over it, not z-fighting. */
    public static final double GLOW_PROUD = 0.1;

    /**
     * The glow surface of c drawn from its shape (Incandescence.drawCableGlow): every face of its sweep and corner boxes
     * as shape() draws them, GLOW_PROUD out along its normal, each {nx, ny, nz, then x y z per corner} in block-local
     * voxels; null if c isn't drawn from a shape. Its caps where it meets the next piece lie inside the cable, so the
     * cable hides them.
     */
    public static List<double[]> shapeGlow(CablePart c, List<VoxelPart> parts) {
        if (!shaped(c)) return null;
        CableShape.Slice sl = drawnSlice(c, parts);
        if (sl == null) return null;
        Model m = new Model();
        shape(m, c, sl, -1);
        List<double[]> out = new ArrayList<>();
        for (Face f : m.faces()) {
            if (f.n < 3 || f.area() < 1e-9) continue;
            double[] q = new double[3 + 3 * f.n];
            q[0] = f.nx;
            q[1] = f.ny;
            q[2] = f.nz;
            for (int i = 0; i < f.n; i++) {
                q[3 + 3 * i] = f.xyz[3 * i] + f.nx * GLOW_PROUD;
                q[4 + 3 * i] = f.xyz[3 * i + 1] + f.ny * GLOW_PROUD;
                q[5 + 3 * i] = f.xyz[3 * i + 2] + f.nz * GLOW_PROUD;
            }
            out.add(q);
        }
        return out;
    }

    /**
     * A tube through rings (CableShape.Ring: centre, half-extent directions n and b), width x height: four flat quads
     * between each two rings, capped at both ends, one closed mesh. The stripes run along it: v from the arc length, a
     * sprite every 16 voxels (each pair of rings cut where a sprite ends, so no quad wraps round it), or given per ring
     * (vAt, 0..1: a knee chain, CableKnees).
     */
    static void ringSweep(Model m, List<CableShape.Ring> rings, double width, double height, Identifier sprite, int argb, double[] vAt, String name) {
        int n0 = rings.size();
        if (n0 < 2) return;
        // (the arc at each ring; cut each pair where the arc crosses a multiple of 16)
        List<CableShape.Ring> rs = new ArrayList<>();
        List<Double> arc = new ArrayList<>(), vs = new ArrayList<>();
        double s = 0;
        for (int i = 0; i < n0; i++) {
            CableShape.Ring r = rings.get(i);
            if (i > 0) {
                CableShape.Ring q = rings.get(i - 1);
                double len = Math.sqrt(sq3(r.c(), q.c()));
                if (vAt == null)
                    for (double cut = Math.floor(s / 16) * 16 + 16; cut < s + len - 1e-9; cut += 16) {
                        double u = (cut - s) / len;
                        rs.add(new CableShape.Ring(0, lerp(q.c(), r.c(), u), lerp(q.n(), r.n(), u), lerp(q.b(), r.b(), u), CableShape.SEAM));
                        arc.add(cut);
                        vs.add(0.0);
                    }
                s += len;
            }
            rs.add(r);
            arc.add(s);
            vs.add(vAt != null ? vAt[i] : 0.0);
        }
        int n = rs.size();
        double half = width / 2, hh = height / 2;
        double[][] sec = {{-half, -hh}, {half, -hh}, {half, hh}, {-half, hh}};
        Mesh mesh = new Mesh(null);
        List<float[]> uvs = new ArrayList<>();
        for (int i = 0; i + 1 < n; i++) {
            CableShape.Ring a = rs.get(i), b = rs.get(i + 1);
            double v0, v1;
            if (vAt != null) {
                v0 = vs.get(i);
                v1 = vs.get(i + 1);
            } else {
                double band = Math.floor((arc.get(i) + arc.get(i + 1)) / 32) * 16;
                v0 = (arc.get(i) - band) / 16;
                v1 = (arc.get(i + 1) - band) / 16;
            }
            double[] mid = lerp(a.c(), b.c(), 0.5);
            for (int e = 0; e < 4; e++) {
                double[] c0 = sec[e], c1 = sec[(e + 1) % 4];
                double[][] q = {a.at(c0[0], c0[1]), b.at(c0[0], c0[1]), b.at(c1[0], c1[1]), a.at(c1[0], c1[1])};
                // (a knee's inner side, of radius 0: its faces there have no area)
                if (area(q) < 1e-9) continue;
                double[] cc = {c0[0], c0[0], c1[0], c1[0]}, yy = {c0[1], c0[1], c1[1], c1[1]}, vv = {v0, v1, v1, v0};
                float[] uv = new float[8];
                for (int j = 0; j < 4; j++) {
                    boolean side = e == 1 || e == 3;   // (the two sides: the strip runs down them)
                    double u = side ? 0.25 + Math.signum(cc[j]) * (half / 32 + (hh - yy[j]) / 16) : 0.25 + cc[j] / 32;
                    uv[2 * j] = (float) Utils.limit(u, 0, 1);
                    uv[2 * j + 1] = (float) Utils.limit(vv[j], 0, 1);
                }
                addQuad(mesh, uvs, q, uv, mid);
            }
        }
        for (int end = 0; end < 2; end++) {
            CableShape.Ring r = rs.get(end == 0 ? 0 : n - 1);
            double[][] q = {r.at(sec[0][0], sec[0][1]), r.at(sec[1][0], sec[1][1]), r.at(sec[2][0], sec[2][1]), r.at(sec[3][0], sec[3][1])};
            if (area(q) < 1e-9) continue;
            float[] uv = new float[8];
            for (int j = 0; j < 4; j++) {
                uv[2 * j] = (float) Utils.limit(0.25 + sec[j][0] / 32, 0, 1);
                uv[2 * j + 1] = (float) Utils.limit(0.5 - (hh - sec[j][1]) / 16, 0, 1);
            }
            addQuad(mesh, uvs, q, uv, rs.get(end == 0 ? 1 : n - 2).c());
        }
        mesh.closed(true);
        m.add(mesh).material(sprite);
        mesh.named(name).argb(argb).uv(f -> uvs.get(Math.min(f.index, uvs.size() - 1)));
    }

    /** The jacket sprite of c: its tier's, with a dark rim painted along the edges of a cable as wide as c (Baughn
     *  2026-12-02: two bodies side by side read as two), or the char of a burnt one. */
    static Identifier jacket(CablePart c) {
        return c.burnt != null ? BURNT : jacketSprite(c.tier, c.tierInfo().width());
    }

    /** The rimmed sprite of tier at width (1..4 voxels; textures/block/cable/rim/, tools/cable_rim_sprites.py). */
    public static Identifier jacketSprite(int tier, int width) {
        String base = cableSprite(tier).getPath();
        base = base.substring(base.lastIndexOf('/') + 1);
        return Identifier.fromNamespaceAndPath("eln", "block/cable/rim/" + base + "_" + Math.max(1, Math.min(4, width)));
    }

    /** The intervals minus [a, b]. */
    static List<double[]> cut(List<double[]> in, double a, double b) {
        List<double[]> out = new ArrayList<>();
        for (double[] k : in) {
            if (b <= k[0] || a >= k[1]) {
                out.add(k);
                continue;
            }
            if (a > k[0]) out.add(new double[]{k[0], a});
            if (b < k[1]) out.add(new double[]{b, k[1]});
        }
        return out;
    }

    /**
     * A hung span drawn (Baughn 2026-11-12): the cable's cross-section (width across, height off the line toward its
     * body) carried along the stored centre line with a frame that turns with it (tangent, the stored normal made square
     * to it, and their cross), link by link; a closed mesh, textured as the straight cable is (the strip across the
     * top and down the sides, v along the length).
     */
    static void sweep(Model m, CablePart.Drawn d, double width, double height, Identifier sprite, int argb) {
        sweep(m, d, width, height, sprite, argb, null);
    }

    /** sweep, with v per node given (0..1 of the sprite; null: the arc length, a sprite every 16 voxels). With v given
     *  (a knee chain, CableKnees) a normal's length stretches the section along it: a mitre's node. */
    static void sweep(Model m, CablePart.Drawn d, double width, double height, Identifier sprite, int argb, double[] vAt) {
        double[][] p = d.pts();
        int n = p.length;
        if (n < 2) return;
        List<CableShape.Ring> rings = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double[] a = p[Math.max(0, i - 1)], b = p[Math.min(n - 1, i + 1)];
            double[] t = d.tan() != null ? unit(d.tan()[i]) : unit(new double[]{b[0] - a[0], b[1] - a[1], b[2] - a[2]});
            double[] nr = d.nrm()[i];
            double dot = nr[0] * t[0] + nr[1] * t[1] + nr[2] * t[2];
            double[] nn = unit(new double[]{nr[0] - dot * t[0], nr[1] - dot * t[1], nr[2] - dot * t[2]});
            double[] bb = cross(t, nn);
            if (vAt != null) {
                double len = Math.sqrt(nr[0] * nr[0] + nr[1] * nr[1] + nr[2] * nr[2]);
                nn = new double[]{nn[0] * len, nn[1] * len, nn[2] * len};
            }
            // (an odd width's box reaches half a voxel further on its across axis's high side (CablePart.boxes): a hung
            // span of the stored line is shifted so, or its ends stand off the boxes it hangs from (Baughn 2026-12-03); a
            // knee chain's line, vAt given, is centred already)
            double shift = 0;
            if (vAt == null && Math.round(width) % 2 == 1) {
                int ax = Math.abs(bb[0]) >= Math.abs(bb[1]) && Math.abs(bb[0]) >= Math.abs(bb[2]) ? 0 : Math.abs(bb[1]) >= Math.abs(bb[2]) ? 1 : 2;
                shift = 0.5 * Math.signum(bb[ax]);
            }
            // (the line is the section's bottom: its centre is half the height up, its normal's length a mitre's stretch)
            double[] c = new double[3];
            for (int k = 0; k < 3; k++) c[k] = p[i][k] + bb[k] * shift + nn[k] * height / 2;
            rings.add(new CableShape.Ring(0, c, nn, bb, CableShape.SMOOTH));
        }
        ringSweep(m, rings, width, height, sprite, argb, vAt, "cable (hanging)");
    }

    /** Quad q's area (as two triangles). */
    static double area(double[][] q) {
        double a = 0;
        for (int k = 1; k <= 2; k++) {
            double[] u = {q[k][0] - q[0][0], q[k][1] - q[0][1], q[k][2] - q[0][2]}, v = {q[k + 1][0] - q[0][0], q[k + 1][1] - q[0][1], q[k + 1][2] - q[0][2]};
            double[] c = cross(u, v);
            a += Math.sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2]) / 2;
        }
        return a;
    }

    /** Add quad q to mesh, wound to face away from point inside, with its corners' uv (reordered with it). */
    static void addQuad(Mesh mesh, List<float[]> uvs, double[][] q, float[] uv, double[] inside) {
        // (Newell's normal: right for a quad with two corners in one, as a knee's inner side has)
        double[] nr = new double[3];
        for (int k = 0; k < 4; k++) {
            double[] a = q[k], b = q[(k + 1) % 4];
            nr[0] += (a[1] - b[1]) * (a[2] + b[2]);
            nr[1] += (a[2] - b[2]) * (a[0] + b[0]);
            nr[2] += (a[0] - b[0]) * (a[1] + b[1]);
        }
        double[] mid = {(q[0][0] + q[2][0]) / 2 - inside[0], (q[0][1] + q[2][1]) / 2 - inside[1], (q[0][2] + q[2][2]) / 2 - inside[2]};
        if (nr[0] * mid[0] + nr[1] * mid[1] + nr[2] * mid[2] >= 0) {
            mesh.poly(q[0], q[1], q[2], q[3]);
            uvs.add(uv);
        } else {
            mesh.poly(q[3], q[2], q[1], q[0]);
            uvs.add(new float[]{uv[6], uv[7], uv[4], uv[5], uv[2], uv[3], uv[0], uv[1]});
        }
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] add(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double[] scale(double[] a, double k) {
        return new double[]{a[0] * k, a[1] * k, a[2] * k};
    }

    /** a + (b - a) u. */
    static double[] lerp(double[] a, double[] b, double u) {
        return new double[]{a[0] + (b[0] - a[0]) * u, a[1] + (b[1] - a[1]) * u, a[2] + (b[2] - a[2]) * u};
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    /** v made unit length; a zero-length v (under 1e-12) gives up, {0, 1, 0}. The one helper (REVIEW.md). */
    static double[] unit(double[] v) {
        return unit(v, UP);
    }

    static final double[] UP = {0, 1, 0};

    /** v made unit length, or a copy of fallback for a zero-length v (a caller that must stay off up names its own). */
    static double[] unit(double[] v, double[] fallback) {
        double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return l < 1e-12 ? fallback.clone() : new double[]{v[0] / l, v[1] / l, v[2] / l};
    }

    /** The distance between points a and b. */
    static double dist(double[] a, double[] b) {
        return Math.sqrt(sq3(a, b));
    }

    /** a + k b. */
    static double[] axpy(double[] a, double[] b, double k) {
        return new double[]{a[0] + k * b[0], a[1] + k * b[1], a[2] + k * b[2]};
    }

    static double sq3(double[] a, double[] b) {
        return (a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]);
    }

    /** Add quad a b c d to mesh wound to face away from the box's centre line (along axis through centre). */
    static void quadOut(Mesh mesh, double[] centre, int along, double[] a, double[] b, double[] c, double[] d) {
        double[] e1 = {b[0] - a[0], b[1] - a[1], b[2] - a[2]}, e2 = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
        double[] nrm = {e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]};
        double[] mid = {(a[0] + c[0]) / 2, (a[1] + c[1]) / 2, (a[2] + c[2]) / 2};
        double[] out = {mid[0] - centre[0], mid[1] - centre[1], mid[2] - centre[2]};
        // (sides: away from the centre line, so not along it; the end caps: along it, away from the middle)
        boolean cap = a[along] == b[along] && b[along] == c[along];
        if (!cap) out[along] = 0;
        else for (int i = 0; i < 3; i++) if (i != along) out[i] = 0;
        double dot = nrm[0] * out[0] + nrm[1] * out[1] + nrm[2] * out[2];
        if (dot >= 0) mesh.poly(a, b, c, d);
        else mesh.poly(d, c, b, a);
    }

    /**
     * A cable box cut back along its length where an earlier cable box in the block covers its whole cross-section
     * there (a bend's corner, a branch's root): their tops overlapped, each with its own strip of texture, and z-fought.
     * Null if nothing is left.
     */
    static int[] trim(int[] b, int along, List<int[]> drawn) {
        for (int[] d : drawn) {
            boolean overlap = true, covers = true;
            for (int a = 0; a < 3; a++) {
                overlap &= b[a] < d[a + 3] && d[a] < b[a + 3];
                if (a != along) covers &= d[a] <= b[a] && d[a + 3] >= b[a + 3];
            }
            if (!overlap || !covers) continue;
            if (d[along] <= b[along]) b[along] = Math.max(b[along], d[along + 3]);
            else if (d[along + 3] >= b[along + 3]) b[along + 3] = Math.min(b[along + 3], d[along]);
            if (b[along + 3] <= b[along]) return null;
        }
        return b;
    }

    /**
     * A cable lug where a floor cable ends at a device's terminal plate (as six-node cables draw them, CableRender.drawKnuckles):
     * the cable turns up against the face, a copper crimp barrel tops it and a copper palm lies on the plate's middle
     * conductor, H px above the floor.
     */
    static void lug(Model m, CablePart c, CablePart.Port port, float H) {
        int along = port.face() >= 4 ? 0 : 2, across = 2 - along;
        double edge = along == 0 ? port.x() : port.z(), in = edge == 0 ? 1 : -1, mid = across == 0 ? port.x() : port.z();
        double w2 = c.tierInfo().width() / 2.0, h = c.tierInfo().height();
        // (its foot 0.1 px off the floor: on it, its underside lay in the cable box's and z-fought)
        lugBox(m, along, across, 0.1, H - 0.1, mid, w2 + 0.05, edge + in * 0.25, edge + in * (0.25 + h), cableSprite(c.tier)).named("lug riser")
            .argb(insulation(c));
        int copper = rgb(0.77f, 0.43f, 0.27f);   // (dull copper: a lug you can touch isn't bare metal, Baughn)
        lugBox(m, along, across, H - 0.1, H + 0.6, mid, w2 + 0.15, edge + in * 0.15, edge + in * (0.35 + h), PIPE[0]).named("lug barrel").argb(copper);
        lugBox(m, along, across, H - 0.85, H + 0.85, mid, Math.max(0.75, w2 - 0.25), edge, edge + in * 0.25, PIPE[0]).named("lug palm").argb(copper);
    }

    static Solid lugBox(Model m, int along, int across, double y0, double y1, double mid, double half, double a0, double a1, Identifier sprite) {
        double[] lo = new double[3], hi = new double[3];
        lo[1] = y0;
        hi[1] = y1;
        lo[across] = mid - half;
        hi[across] = mid + half;
        lo[along] = Math.min(a0, a1);
        hi[along] = Math.max(a0, a1);
        return boxD(m, lo, hi, sprite);
    }

    // --- the voxel target: solids, texture coordinates, quads ---

    static int[] others(int axis) {
        return axis == 0 ? new int[]{1, 2} : axis == 1 ? new int[]{0, 2} : new int[]{0, 1};
    }

    /** A cable's insulation colour: its spec's dye (black stays the 1.12 dark grey), else that dark grey; white (no tint)
     *  for a twisted jacket. */
    static int insulation(CablePart c) {
        if (CableSpec.twisted(c.tier)) return 0xFFFFFFFF;   // (its own colours: the twist sprite)
        if (c.spec == null || c.spec.colour() == CableSpec.BLACK) return rgb(0.22f, 0.22f, 0.24f);
        return 0xFF000000 | net.minecraft.world.item.DyeColor.byId(c.spec.colour()).getTextureDiffuseColor();
    }

    static int rgb(float r, float g, float b) {
        return 0xFF000000 | Math.round(r * 255) << 16 | Math.round(g * 255) << 8 | Math.round(b * 255);
    }

    /** A box in fractional voxels, its faces never culled against the block's. */
    static Solid boxD(Model m, double[] lo, double[] hi, Identifier sprite) {
        return m.add(new Box(lo, hi)).material(sprite).uv(BOX_UV);
    }

    /** A box in voxels (empty: none), its faces on the block's faces culled against the neighbour, UVs planar. */
    static Solid box(Model m, int[] bx, Identifier sprite) {
        Box b = new Box(bx[0], bx[1], bx[2], bx[3], bx[4], bx[5]);
        if (sprite != null) b.material(sprite).uv(BOX_UV).culled();
        if (bx[3] <= bx[0] || bx[4] <= bx[1] || bx[5] <= bx[2]) b.ghost();   // (nothing to draw)
        return m.add(b);
    }

    /** A capped tube along axis, centred at (c1, c2) on the other two, from a0 to a1 (voxels); caps on the block's faces culled. */
    static Solid tube(Model m, int axis, double c1, double c2, double r, double a0, double a1, Identifier sprite) {
        return m.add(Frustum.cylinder(axis, c1, c2, r, a0, a1)).material(sprite).uv(TUBE_UV).culled();
    }

    /** Planar UVs for any polygon: on the two axes its normal is least along, 16 voxels a sprite. */
    static final UvMap FLAT_UV = f -> {
        int n = f.xyz.length / 3, fa = Math.abs(f.nx) >= Math.abs(f.ny) && Math.abs(f.nx) >= Math.abs(f.nz) ? 0 : Math.abs(f.ny) >= Math.abs(f.nz) ? 1 : 2;
        float[] uv = new float[2 * n];
        for (int i = 0; i < n; i++) {
            double u = fa != 0 ? f.xyz[3 * i] : f.xyz[3 * i + 2], v = fa == 1 ? f.xyz[3 * i + 2] : f.xyz[3 * i + 1];
            uv[2 * i] = (float) (u / 16);
            uv[2 * i + 1] = (float) (1 - v / 16);
        }
        return uv;
    };

    /** Planar UVs on a box face's two other axes, at vanilla's density (16 voxels a sprite), v down. */
    static final UvMap BOX_UV = f -> {
        int fa = f.index / 2;
        float[] uv = new float[8];
        for (int i = 0; i < 4; i++) {
            double u = fa != 0 ? f.xyz[3 * i] : f.xyz[3 * i + 2], v = fa == 1 ? f.xyz[3 * i + 2] : f.xyz[3 * i + 1];
            uv[2 * i] = (float) (u / 16);
            uv[2 * i + 1] = (float) (1 - v / 16);
        }
        return uv;
    };

    /** A tube's sides wrap the sprite once round (u), v along the axis; its caps planar. */
    static final UvMap TUBE_UV = f -> {
        Frustum t = (Frustum) f.solid;
        int S = t.sides;
        int[] o = others(t.axis);
        float[] uv = new float[8];
        for (int i = 0; i < 4; i++) {
            if (f.kind == Frustum.SIDE) {
                int k1 = (f.index + 1) % S;
                uv[2 * i] = (float) ((f.index + (f.vid[i] % S == k1 && f.vid[i] < 2 * S ? 1 : 0)) / (double) S);
                uv[2 * i + 1] = (float) Utils.limit(f.xyz[3 * i + t.axis] / 16, 0, 1);
            } else {
                uv[2 * i] = (float) Utils.limit(f.xyz[3 * i + o[0]] / 16, 0, 1);
                uv[2 * i + 1] = (float) Utils.limit(f.xyz[3 * i + o[1]] / 16, 0, 1);
            }
        }
        return uv;
    };

    /** A ring's faces: the sprite across each segment. */
    static final UvMap RING_UV = f -> {
        int n = ((Ring) f.solid).n, k = f.index;
        return new float[]{k / (float) n, 0, (k + 1) / (float) n, 0, (k + 1) / (float) n, 1, k / (float) n, 1};
    };

    /** The block face (3D value) a face lies on, facing out, if its solid's faces may be culled; else -1. */
    static int cullFace(Face f) {
        if (!f.solid.cull || !(f.kind == Box.FACE || f.kind == Frustum.CAP0 || f.kind == Frustum.CAP1)) return -1;
        int axis = Math.abs(f.nx) > 0.5 ? 0 : Math.abs(f.ny) > 0.5 ? 1 : 2;
        double n = axis == 0 ? f.nx : axis == 1 ? f.ny : f.nz;
        for (int i = 0; i < f.n; i++) {
            double v = f.xyz[3 * i + axis];
            if (n < 0 ? v > 0 : v < 16) return -1;
        }
        return axis == 1 ? (n < 0 ? 0 : 1) : axis == 2 ? (n < 0 ? 2 : 3) : (n < 0 ? 4 : 5);
    }

    static Quad quad(Face f) {
        float[] xyz = new float[12];
        for (int i = 0; i < 12; i++) xyz[i] = (float) (f.xyz[i] / 16);
        return new Quad((Identifier) f.solid.material, f.solid.argb, xyz, f.uv, cullFace(f));
    }
}
