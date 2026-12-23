package mods.eln.node.voxel;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Cables resting on cables and pipes (Baughn 2026-12-02: "cables superglued to pipes in spots"; a support taken away
 * breaks what rests on it into kits). Pure, block-local (voxels 0..16; a rest across a face one voxel out), the same on the server and the client.
 * <ul>
 * <li>Supports: pipes and junctions, and cable pieces that are themselves held (on their block's face, resting, or on
 * what is left of an imitated block), never one crossing the air (air allowances don't chain; Baughn 2026-11-11), nor
 * a knuckle.</li>
 * <li>A support's grown box: each face out to the next even voxel (the cable lattice), clipped to the block. On an
 * even-sided support a cable lies flush; on an odd one the next plane is a voxel off, and a cream pad fills that layer
 * (Baughn 2026-12-02: no forced stand-off; "pads are fine").</li>
 * <li>Ground: the voxels of the grown boxes that are the support's own, free, or a pad. The router counts a step on
 * ground as supported (CableRouter.Space.ground). On a plane that is a block face, whose layer below is the next
 * block's, a support there holds a cable flush only (Router.held; Baughn 2026-12-04: rests may cross a block face), so
 * a pad is always in its piece's block; such a rest's layer lies one voxel outside the piece's block (CablePart.across).</li>
 * <li>A piece laid on ground records its rests (CablePart.rests: of); when parts go, a rest whose support is gone breaks
 * its piece (lost; VoxelNode.settleRests).</li>
 * </ul>
 */
public final class Rests {
    private Rests() {
    }

    /** Config cables.cableRests (ElnConfig.refresh; synced to clients): cables may rest on supports. Off: the router's
     *  ground is what is solid, and no rest is laid. */
    public static volatile boolean enabled = false;

    /** Is this cable piece held where it lies (a support for another): on its block's face, resting, or on host boxes? */
    static boolean held(CablePart c, List<int[]> hostBoxes) {
        if (c.isKnuckle()) return false;
        if (c.onBlockFace() || c.resting()) return true;
        if (hostBoxes == null || hostBoxes.isEmpty()) return false;
        for (int[] b : c.boxes()) {
            int[] under = layer(b, c.face);
            if (!coveredBy(under, hostBoxes)) return false;
        }
        return true;
    }

    /** May the part hold a resting cable (a support)? */
    static boolean support(VoxelPart p, List<int[]> hostBoxes) {
        return p instanceof PipePart || p instanceof JunctionPart || p instanceof CablePart c && held(c, hostBoxes);
    }

    /** The box grown to the even voxels round it, inside the block. */
    static int[] grown(int[] b) {
        int[] g = new int[6];
        for (int a = 0; a < 3; a++) {
            g[a] = Math.max(0, b[a] - (b[a] & 1));
            g[a + 3] = Math.min(16, b[a + 3] + (b[a + 3] & 1));
        }
        return g;
    }

    /**
     * The block's ground (VoxelNode.voxel indices): the voxels of its supports' grown boxes that are the support's own,
     * free (not in used), or a pad. used: the block's used voxels (pads included); hostBoxes: what is left of an
     * imitated block (may be null).
     */
    static BitSet ground(List<VoxelPart> parts, BitSet used, List<int[]> hostBoxes) {
        BitSet out = new BitSet(4096), pads = new BitSet(4096);
        for (VoxelPart p : parts) if (p instanceof CablePart c) for (int[] b : c.pads()) VoxelNode.fill(pads, b);
        for (VoxelPart p : parts) {
            if (!support(p, hostBoxes)) continue;
            BitSet own = new BitSet(4096);
            for (int[] b : p.boxes()) VoxelNode.fill(own, b);
            for (int[] b : p.boxes()) {
                int[] g = grown(b);
                for (int x = g[0]; x < g[3]; x++)
                    for (int y = g[1]; y < g[4]; y++)
                        for (int z = g[2]; z < g[5]; z++) {
                            int i = VoxelNode.voxel(x, y, z);
                            if (own.get(i) || pads.get(i) || used == null || !used.get(i)) out.set(i);
                        }
            }
        }
        return out;
    }

    /** The block's supports' own voxels (VoxelNode.voxel indices). */
    static BitSet supportVoxels(List<VoxelPart> parts, List<int[]> hostBoxes) {
        BitSet out = new BitSet(4096);
        for (VoxelPart p : parts) if (support(p, hostBoxes)) for (int[] b : p.boxes()) VoxelNode.fill(out, b);
        return out;
    }

    /** The voxel layer just beyond a box on a cable's face's side (under a cable's box; beyond a pad, its support's). */
    static int[] layer(int[] b, int face) {
        int n = CablePart.normalAxis(face);
        int[] l = b.clone();
        if (face % 2 == 0) {   // (the cable lies on the -n side's plane, at b[n])
            l[n + 3] = b[n];
            l[n] = b[n] - 1;
        } else {
            l[n] = b[n + 3];
            l[n + 3] = b[n + 3] + 1;
        }
        return l;
    }

    /**
     * The rests of piece c laid among parts (its block's, c not among them): per stretch along its boxes, lattice step
     * by lattice step, where the layer under it is all ground and not on a block-face plane. A stretch on a pad-deep
     * layer (no support voxel in it) gets pads, 2 voxels long: one in its middle, or one at each end and one every 8
     * voxels between on a stretch longer than 8; a flush stretch one record for its whole length (no pad). CablePart.REST
     * ints each.
     */
    static int[] of(CablePart c, BitSet ground, List<VoxelPart> parts, List<int[]> hostBoxes) {
        return of(c, ground, parts, hostBoxes, null);
    }

    /**
     * of, and on a block-face plane flush on a support in the block across that face (Baughn 2026-12-04): across gives
     * that block as it is (Laying.Existing) by face (3D value), or null where there is none (a solid block, nothing).
     * Such a rest is flush only (a pad would lie in the other block), its layer kept in c's block's coordinates, one
     * voxel outside 0..16.
     */
    static int[] of(CablePart c, BitSet ground, List<VoxelPart> parts, List<int[]> hostBoxes, java.util.function.IntFunction<Laying.Existing> across) {
        if (c.isKnuckle()) return CablePart.NO_RESTS;
        int n = CablePart.normalAxis(c.face), plane = c.points[n];
        boolean onFace = c.onBlockFace();
        if (onFace ? across == null : ground == null || ground.isEmpty()) return CablePart.NO_RESTS;
        // (across a face: the block there, its supports' boxes, and the shift into its coordinates along n)
        int towards = c.face % 2 == 0 ? -1 : 1, faceAcross = n == 1 ? (towards < 0 ? 0 : 1) : n == 2 ? (towards < 0 ? 2 : 3) : (towards < 0 ? 4 : 5);
        Laying.Existing there = onFace ? across.apply(faceAcross) : null;
        if (onFace && there == null) return CablePart.NO_RESTS;
        List<int[]> thereSupports = new ArrayList<>();
        if (there != null) for (VoxelPart p : there.parts()) if (support(p, there.hostBoxes())) thereSupports.addAll(p.boxes());
        List<int[]> supports = new ArrayList<>();
        for (VoxelPart p : parts) if (p != c && support(p, hostBoxes)) supports.addAll(p.boxes());
        List<Integer> out = new ArrayList<>();
        int[] pts = c.points;
        int lo = c.tierInfo().width() / 2, hi = c.tierInfo().width() - lo;
        for (int i = 3; i < pts.length; i += 3) {
            int along = -1;
            for (int a = 0; a < 3; a++) if (pts[i - 3 + a] != pts[i + a]) along = a;
            if (along < 0) continue;
            int w = 3 - n - along, s0 = Math.min(pts[i - 3 + along], pts[i + along]), s1 = Math.max(pts[i - 3 + along], pts[i + along]);
            // (on the lattice the router stepped: a piece reaching past an outer corner ends a voxel off it)
            s0 += s0 & 1;
            s1 -= s1 & 1;
            int steps = Math.max(0, (s1 - s0) / 2);
            int[] kind = new int[steps];   // (per lattice step: 0 not resting, 1 on a pad-deep layer, 2 flush)
            int[][] layer = new int[steps][];
            for (int k = 0; k < steps; k++) {
                int[] l = new int[6];
                l[along] = s0 + 2 * k;
                l[along + 3] = l[along] + 2;
                l[w] = Math.max(0, pts[i + w] - lo);
                l[w + 3] = Math.min(16, pts[i + w] + hi);
                l[n] = c.face % 2 == 0 ? plane - 1 : plane;
                l[n + 3] = l[n] + 1;
                layer[k] = l;
                if (l[n] < 0 || l[n + 3] > 16) {
                    if (there == null) continue;
                    // (across the face: flush on a support there, the layer all its ground)
                    int[] t = l.clone();
                    t[n] -= 16 * towards;
                    t[n + 3] -= 16 * towards;
                    if (!all(there.ground(), t) || coveredBy(t, there.hostBoxes())) continue;
                    boolean flush = false;
                    for (int x = t[0]; x < t[3] && !flush; x++)
                        for (int y = t[1]; y < t[4] && !flush; y++)
                            for (int z = t[2]; z < t[5] && !flush; z++) flush = inAny(thereSupports, x, y, z);
                    kind[k] = flush ? 2 : 0;
                    continue;
                }
                if (!all(ground, l) || coveredBy(l, hostBoxes)) continue;
                boolean any = false;
                for (int x = l[0]; x < l[3] && !any; x++)
                    for (int y = l[1]; y < l[4] && !any; y++)
                        for (int z = l[2]; z < l[5] && !any; z++) any = inAny(supports, x, y, z);
                // (a layer with a support's voxel in it lies flush; else a pad fills it, over the support beyond)
                kind[k] = any ? 2 : beyondSupport(l, c.face, supports) ? 1 : 0;
            }
            for (int k = 0; k < steps; ) {
                if (kind[k] == 0) {
                    k++;
                    continue;
                }
                int e = k;
                while (e + 1 < steps && kind[e + 1] == kind[k]) e++;
                if (kind[k] == 2) {
                    int[] r = layer[k].clone();
                    r[along] = Math.min(layer[k][along], layer[e][along]);
                    r[along + 3] = Math.max(layer[k][along + 3], layer[e][along + 3]);
                    add(out, r, 0);
                } else {
                    int len = e - k + 1;   // (in 2-voxel steps)
                    List<Integer> at = new ArrayList<>();
                    if (len <= 4) at.add(k + len / 2);   // (the middle; of two, the far one: the near one meets a climb's pad)
                    else {
                        for (int q = k; q < e; q += 4) at.add(q);
                        at.add(e);
                    }
                    for (int q : at) add(out, layer[q], 1);
                }
                k = e + 1;
            }
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    private static void add(List<Integer> out, int[] box, int pad) {
        for (int v : box) out.add(v);
        out.add(pad);
    }

    /** Is a support's voxel in the layer just beyond l (a pad's support)? */
    private static boolean beyondSupport(int[] l, int face, List<int[]> supports) {
        int[] b = layer(l, face);
        for (int x = b[0]; x < b[3]; x++)
            for (int y = b[1]; y < b[4]; y++)
                for (int z = b[2]; z < b[5]; z++) if (inAny(supports, x, y, z)) return true;
        return false;
    }

    /**
     * Has piece c lost a support: is there a rest whose support is gone from parts (no cable piece, pipe or junction in
     * the layer beyond its pad, or in its flush layer)?
     */
    static boolean lost(CablePart c, List<VoxelPart> parts) {
        return lost(c, parts, null, null);
    }

    /**
     * lost, with what is left of its block's imitated block (hostBoxes, may be null) and the block across each face (3D
     * value: its parts and imitated block's remains, ground unused; null: no voxel block there any more) for rests across
     * a face; without that lookup (null) such rests aren't checked. Nodes stay in unloaded chunks, so null means gone.
     * What holds a rest is what may hold one when it is laid (support): a cable in mid-air or a knuckle doesn't.
     */
    static boolean lost(CablePart c, List<VoxelPart> parts, List<int[]> hostBoxes, java.util.function.IntFunction<Laying.Existing> across) {
        if (!c.resting()) return false;
        List<int[]> any = supportBoxes(parts, c, hostBoxes);
        int[] r = c.rests;
        for (int i = 0; i + CablePart.REST <= r.length; i += CablePart.REST) {
            int[] box = java.util.Arrays.copyOfRange(r, i, i + 6);
            int[] look = r[i + 6] != 0 ? layer(wholeStep(box, c), c.face) : box;
            List<int[]> in = any;
            if (CablePart.across(r, i)) {
                int f = acrossFace(look);
                if (across == null || f < 0) continue;
                Laying.Existing there = across.apply(f);
                if (there == null) return true;
                int[] d = CableRouter.DV[f];
                for (int a = 0; a < 3; a++) {
                    look[a] -= 16 * d[a];
                    look[a + 3] -= 16 * d[a];
                }
                in = supportBoxes(there.parts(), null, there.hostBoxes());   // (the block across, judged as Rests.of judges it)
            }
            boolean held = false;
            for (int x = look[0]; x < look[3] && !held; x++)
                for (int y = look[1]; y < look[4] && !held; y++)
                    for (int z = look[2]; z < look[5] && !held; z++) held = inAny(in, x, y, z);
            if (!held) return true;
        }
        return false;
    }

    /**
     * Half a pad of c grown to its whole lattice step (even voxels) along the cable: Laying keeps half a pad where another
     * piece's pad has the rest of its step (a turn), and that half may lie beside a support an odd number of voxels wide.
     * The step is what the piece was laid on (of), so the step is what has to be supported. Never across the cable, nor
     * past the segment: a neighbour there held a cable that didn't lie on it. A whole pad stays as it is.
     */
    private static int[] wholeStep(int[] pad, CablePart c) {
        int[] s = pad.clone();
        List<int[]> boxes = c.boxes();
        for (int i = 0; i < boxes.size(); i++) {
            int a = alongOver(c, boxes, i, pad);
            if (a < 0 || pad[a + 3] - pad[a] != 1) continue;
            int lo = pad[a] - (pad[a] & 1);
            s[a] = Math.max(lo, boxes.get(i)[a]);
            s[a + 3] = Math.min(lo + 2, boxes.get(i)[a + 3]);
        }
        return s;
    }

    /** The axis segment i of c (boxes: c's) runs along, if the segment covers the pad on the cable's plane; else -1. From the
     *  segment's points, not its box's longer side: a riser as long as the cable is wide has a square box. */
    static int alongOver(CablePart c, List<int[]> boxes, int i, int[] pad) {
        int n = CablePart.normalAxis(c.face);
        int[] b = boxes.get(i), q = c.points;
        for (int a = 0; a < 3; a++) if (a != n && (b[a] > pad[a] || pad[a + 3] > b[a + 3])) return -1;
        for (int a = 0; a < 3; a++) if (3 * i + 3 + a < q.length && q[3 * i + a] != q[3 * i + 3 + a]) return a;
        return -1;
    }

    /** The boxes of the supports (support: pipes, junctions, held cables) among parts, but c's. */
    private static List<int[]> supportBoxes(List<VoxelPart> parts, CablePart c, List<int[]> hostBoxes) {
        List<int[]> any = new ArrayList<>();
        for (VoxelPart p : parts) if (p != c && support(p, hostBoxes)) any.addAll(p.boxes());
        return any;
    }

    /** The face (3D value) a box one voxel outside the block lies across, or -1. */
    static int acrossFace(int[] b) {
        for (int a = 0; a < 3; a++) {
            if (b[a] < 0) return a == 1 ? 0 : a == 2 ? 2 : 4;
            if (b[a + 3] > 16) return a == 1 ? 1 : a == 2 ? 3 : 5;
        }
        return -1;
    }

    static boolean all(BitSet bits, int[] b) {
        for (int x = b[0]; x < b[3]; x++)
            for (int y = b[1]; y < b[4]; y++)
                for (int z = b[2]; z < b[5]; z++) {
                    if (x < 0 || y < 0 || z < 0 || x >= 16 || y >= 16 || z >= 16) return false;
                    if (!bits.get(VoxelNode.voxel(x, y, z))) return false;
                }
        return true;
    }

    static boolean inAny(List<int[]> boxes, int x, int y, int z) {
        for (int[] b : boxes) if (x >= b[0] && x < b[3] && y >= b[1] && y < b[4] && z >= b[2] && z < b[5]) return true;
        return false;
    }

    /** Is every voxel of the box inside one of boxes? */
    static boolean coveredBy(int[] box, List<int[]> boxes) {
        if (boxes == null || boxes.isEmpty()) return false;
        for (int x = box[0]; x < box[3]; x++)
            for (int y = box[1]; y < box[4]; y++)
                for (int z = box[2]; z < box[5]; z++) if (!inAny(boxes, x, y, z)) return false;
        return true;
    }
}
