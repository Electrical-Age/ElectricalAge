package mods.eln.node.voxel;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * The joints a cable piece keeps (CablePart.joints): what each of its ends, or its body, connects to. Each joint is an
 * int array {kind, end, ...}; end is 0 or 1 for the piece's ends (a knuckle: the index of its port), -1 for the body.
 * <ul>
 * <li>CONT {kind, end, dx, dy, dz, id, otherEnd}: the next piece of the run, in the block at (dx, dy, dz) from this one.
 * Kept on both pieces.</li>
 * <li>SPLICE {kind, end, dx, dy, dz, id, x, y, z}: this end meets that piece's line at (x, y, z) in that piece's block.
 * Kept on this piece only.</li>
 * <li>TERM_ELEMENT {kind, end, dx, dy, dz, slot, lrdu, offset}: a device hosted in the voxel block at (dx, dy, dz):
 * its slot, edge and the terminal's place along the edge (SixNodeElement.edgePins; 0 for the edge's middle).</li>
 * <li>TERM_NEIGHBOUR {kind, end, dir, lrdu, sub, ...}: the machine in the non-voxel neighbour toward dir: sub
 * TERM_EDGE (EA's edge rule), TERM_BUS (a BusPeer's bus port) or TERM_PIN (a FacePins pin, its leftward follows).</li>
 * <li>TERM_FITTING {kind, -1, x, y, z}: a control valve's or pipe sensor's signal, in this block, at its point; or
 * {kind, -1, x, y, z, dx, dy, dz}: one in the face neighbour at (dx, dy, dz), whose pin's tip is on the face between
 * (a large pipe's fitting at the block's middle: SignalFitting).</li>
 * <li>TOUCH {kind, -1, dx, dy, dz, id}: two pieces in face neighbours whose bodies touch across the face though no end
 * meets an end (VoxelNode.connectTouching). Kept on both pieces.</li>
 * </ul>
 * IMPLIED marks a joint recorded from a live connection the rules made, rather than written by the editor that laid the
 * pieces; implied joints are recorded afresh at every reconnect, so they always say what the network had.
 */
public final class CableLinks {
    public static final int CONT = 1, SPLICE = 2, TERM_ELEMENT = 3, TERM_NEIGHBOUR = 4, TERM_FITTING = 5, TOUCH = 6;
    public static final int IMPLIED = 0x100;
    /** On a CONT: written where a route was laid onto another run's open end (its join End), so the two runs were laid
     *  apart; between consecutive pieces of one lay there is none. Nothing draws from it (joins are fused, Baughn
     *  2026-12-03). Saved with the joint; older jars ignore it (kind() reads the low byte), and joints from before it
     *  have none. */
    public static final int JOIN = 0x200;
    /** On a joint between consecutive pieces of one lay (laid): the route's own corner, inner or outer (a riser filling
     *  an outer corner reaches past the next run's end, so that end lies on its line: a SPLICE), not a branch, and
     *  CableMarks draws no sleeve for it (AdventurAgent's client check of resting climbs, 2026-12-03). Also on a TOUCH
     *  between consecutive pieces across a face (an outer corner on the boundary): no band, a KNEE hint instead. Saved
     *  with the joint; older jars ignore it (a TOUCH then draws its band). */
    public static final int OWN = 0x400;
    public static final int TERM_EDGE = 0, TERM_BUS = 1, TERM_PIN = 2;
    static final String[] NAMES = {"?", "continue", "splice", "device", "neighbour", "fitting", "touch"};

    private CableLinks() {
    }

    public static int kind(int[] j) {
        return j[0] & 0xff;
    }

    public static boolean implied(int[] j) {
        return (j[0] & IMPLIED) != 0;
    }

    /** The joint's block offset from the piece holding it, or null if it isn't toward a voxel block (TERM_NEIGHBOUR's
     *  dir is a neighbour too, see neighbourDir). */
    static int[] offset(int[] j) {
        return switch (kind(j)) {
            case CONT, SPLICE, TERM_ELEMENT, TOUCH -> new int[]{j[2], j[3], j[4]};
            case TERM_FITTING -> j.length >= 8 ? new int[]{j[5], j[6], j[7]} : new int[]{0, 0, 0};
            default -> null;
        };
    }

    /** Is j a TERM_FITTING joint to fitting f in the same block (the old rule's, or a pin's whose tip is inside)? */
    public static boolean fittingAt(int[] j, SignalFitting f) {
        return kind(j) == TERM_FITTING && j.length < 8 && j[2] == f.x() && j[3] == f.y() && j[4] == f.z();
    }

    /** The joint's target piece id (CONT, SPLICE, TOUCH), or -1. */
    static int target(int[] j) {
        return switch (kind(j)) {
            case CONT, SPLICE, TOUCH -> j[5];
            default -> -1;
        };
    }

    /** The end index of point (x, y, z) on c: 0 or 1 (its first or last point), -1 if neither. Knuckles: -1. */
    static int endAt(CablePart c, int x, int y, int z) {
        if (c.isKnuckle()) return -1;
        int[][] e = c.ends();
        for (int i = 0; i < 2; i++) if (e[i][0] == x && e[i][1] == y && e[i][2] == z) return i;
        return -1;
    }

    /** The end index of port p of c: its port index for a knuckle, else as endAt. */
    static int endOf(CablePart c, CablePart.Port p) {
        if (c.isKnuckle()) return c.cablePorts().indexOf(p);
        return endAt(c, p.x(), p.y(), p.z());
    }

    /** Add j to c's joints unless the same joint (implied or not) is there already; the joint c holds now. */
    static int[] add(CablePart c, int[] j) {
        for (int[] o : c.joints)
            if (same(o, j)) {
                if (!implied(j)) {   // (an editor's joint over one the rules recorded: it is meant now)
                    o[0] &= ~IMPLIED;
                    c.ruleOnly.remove(o);
                }
                o[0] |= j[0] & OWN;   // (a lay's own corner, written over what its record pass found)
                if (pass != null) pass.add(o);
                return o;
            }
        c.joints.add(j);
        if (pass != null) {
            pass.add(j);
            fresh.put(j, c);
        }
        return j;
    }

    /**
     * Joint j of piece from, copied as copy onto piece to (a recolour, a cut, an old fitting's note handed on): a rule's
     * own joint (ruleOnly) stays one, implied and marked, so moving it never makes it the editor's.
     */
    static void carry(CablePart from, int[] j, CablePart to, int[] copy) {
        if (!from.ruleOnly.contains(j)) {
            add(to, copy);
            return;
        }
        copy[0] |= IMPLIED;
        int[] held = add(to, copy);
        if (implied(held)) to.ruleOnly.add(held);
    }


    /**
     * The joints the rules gave in the connect under way (VoxelNode.connectJob): links are built only from these, so a
     * joint no rule gives now (an editor's mistake) never becomes a link. Null outside a connect.
     */
    static Set<int[]> pass;
    /** The joints the connect under way added that weren't there before, with their pieces (VoxelNode.settle decides
     *  which an edit wrote and which a rule found by itself). */
    static java.util.Map<int[], CablePart> fresh;
    /** Every stored joint counts as confirmed (links freeze: the joints decide, no rule confirms them). */
    static boolean trustAll;

    /** The pass state a connect saves and puts back (connects nest: a reconnect may reconnect a neighbour). */
    record PassState(Set<int[]> pass, java.util.Map<int[], CablePart> fresh, boolean trustAll) {
    }

    static PassState beginPass() {
        PassState was = new PassState(pass, fresh, trustAll);
        pass = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        fresh = new java.util.IdentityHashMap<>();
        trustAll = false;
        return was;
    }

    static void endPass(PassState was) {
        pass = was.pass();
        fresh = was.fresh();
        trustAll = was.trustAll();
    }

    static boolean confirmed(int[] j) {
        return trustAll || pass != null && pass.contains(j);
    }

    static boolean same(int[] a, int[] b) {
        if (a.length != b.length || kind(a) != kind(b)) return false;
        for (int i = 1; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }

    static int[] implied(int kind, int... rest) {
        return joint(kind | IMPLIED, rest);
    }

    /** A joint with kind (and flags) and fields. */
    static int[] joint(int kind, int... rest) {
        int[] j = new int[rest.length + 1];
        j[0] = kind;
        System.arraycopy(rest, 0, j, 1, rest.length);
        return j;
    }

    /** Record what joins two touching pieces of one block (CableNet): an end of one on the other's line, as a CONT if
     *  it is an end of both, else a SPLICE onto the piece whose line it lies on. Knuckles take body ends (-1). */
    static void recordTouching(CablePart a, CablePart b) {
        recordTouching(a, b, IMPLIED);
    }

    /** As recordTouching(a, b), the joints flagged flag (IMPLIED, or 0 for an editor's). */
    static void recordTouching(CablePart a, CablePart b, int flag) {
        boolean any = false;
        any |= recordEnds(a, b, flag);
        any |= recordEnds(b, a, flag);
        if (!any) {   // (a knuckle's point on a line: a splice of the knuckle's body)
            CablePart k = a.isKnuckle() ? a : b, o = k == a ? b : a;
            add(k, joint(SPLICE | flag, -1, 0, 0, 0, o.id, k.points[0], k.points[1], k.points[2]));
        }
    }

    private static boolean recordEnds(CablePart a, CablePart b, int flag) {
        if (a.isKnuckle()) return false;
        boolean any = false;
        int[][] e = a.ends();
        for (int i = 0; i < 2; i++) {
            int[] p = e[i];
            if (!b.passes(p[0], p[1], p[2])) continue;
            any = true;
            int be = endAt(b, p[0], p[1], p[2]);
            if (be >= 0) {
                add(a, joint(CONT | flag, i, 0, 0, 0, b.id, be));
                add(b, joint(CONT | flag, be, 0, 0, 0, a.id, i));
            } else add(a, joint(SPLICE | flag, i, 0, 0, 0, b.id, p[0], p[1], p[2]));
        }
        return any;
    }

    /** Record a CONT across a face: a's end ea to b's end eb, b in the block (dx, dy, dz) from a's. */
    static void recordAcross(CablePart a, int ea, CablePart b, int eb, int dx, int dy, int dz) {
        recordAcross(a, ea, b, eb, dx, dy, dz, IMPLIED);
    }

    static void recordAcross(CablePart a, int ea, CablePart b, int eb, int dx, int dy, int dz, int flag) {
        add(a, joint(CONT | flag, ea, dx, dy, dz, b.id, eb));
        add(b, joint(CONT | flag, eb, -dx, -dy, -dz, a.id, ea));
    }

    // ---------------------------------------------------------------- editors' joints

    /**
     * A route was laid (Laying.lay: parts at their blocks, in route order): consecutive pieces of the run are joined by
     * the layer's own joints (CONT, or a SPLICE through a knuckle; across a face where no end meets an end, a TOUCH),
     * written now, before the new blocks connect. The
     * route's two free ends keep what the rules give them (implied: a splice onto the cable it starts from, a device).
     */
    static void laid(java.util.List<net.minecraft.core.BlockPos> at, java.util.List<? extends VoxelPart> parts) {
        for (int i = 0; i + 1 < parts.size(); i++)
            if (parts.get(i) instanceof CablePart a && parts.get(i + 1) instanceof CablePart b) follow(a, at.get(i), b, at.get(i + 1));
        // (a route that ends where it starts goes on there from its last piece to its first)
        int[] closing = Laying.closing(at, parts);
        if (closing != null) follow((CablePart) parts.get(closing[0]), at.get(closing[0]), (CablePart) parts.get(closing[1]), at.get(closing[1]));
        // a lay's pieces two apart touching across a face (a climb's riser just past the face, against the floor piece
        // before the one it turns from): the lay's own contact too, not a band (AdventurAgent 2026-12-03; the connect
        // had recorded it as a TOUCH, so the link is as before)
        for (int i = 0; i + 2 < parts.size(); i++) {
            if (!(parts.get(i) instanceof CablePart a) || !(parts.get(i + 2) instanceof CablePart b) || a.isKnuckle() || b.isKnuckle()) continue;
            if (!CablePart.Lay.step(parts.get(i + 1))) continue;   // (a hairpin between them)
            var pa = at.get(i);
            var pb = at.get(i + 2);
            int dx = pb.getX() - pa.getX(), dy = pb.getY() - pa.getY(), dz = pb.getZ() - pa.getZ();
            if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1) ownTouch(a, b, dx, dy, dz);
        }
        // the route's own ends (the first and last pieces' ends no piece of the lay continues): a run met there end to
        // end was laid apart, and its continuation is written JOIN when the connect records it (VoxelNode.settle)
        CablePart first = null, last = null;
        for (VoxelPart p : parts)
            if (p instanceof CablePart c && !c.isKnuckle()) {
                if (first == null) first = c;
                last = c;
            }
        for (CablePart c : first == null ? List.<CablePart>of() : first == last ? List.of(first) : List.of(first, last))
            for (int e = 0; e < 2; e++) {
                boolean held = false;
                for (int[] j : c.joints) held |= j[1] == e;
                if (!held) c.joinEnds |= 1 << e;
            }
    }

    /** Join a route's piece a (in block pa) to b (in pb), the next after it. */
    private static void follow(CablePart a, net.minecraft.core.BlockPos pa, CablePart b, net.minecraft.core.BlockPos pb) {
        int dx = pb.getX() - pa.getX(), dy = pb.getY() - pa.getY(), dz = pb.getZ() - pa.getZ();
        if (dx == 0 && dy == 0 && dz == 0) {
            if (a.touches(b)) recordTouching(a, b, OWN);
            return;
        }
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) return;
        int f = net.minecraft.core.Direction.getNearest(dx, dy, dz, null).get3DDataValue();
        boolean across = false;
        for (CablePart.Port p : a.cablePorts()) {
            if (p.face() != f) continue;
            CablePart.Port m = p.mirrored();
            for (CablePart.Port q : b.cablePorts())
                if (q.equals(m)) {
                    recordAcross(a, endOf(a, p), b, endOf(b, q), dx, dy, dz, 0);
                    across = true;
                }
        }
        // an outer corner on the face between the blocks: the riser lies on the face, reaching past the run's end
        // there, so no end meets an end; their bodies touch: a TOUCH, the lay's own (no band drawn; a knee hint)
        if (!across) ownTouch(a, b, dx, dy, dz);
    }

    /** a and b (b in the block (dx, dy, dz) from a's), pieces of one lay, touching across the face between them: a
     *  TOUCH flagged OWN on both (CableMarks draws no band for it). */
    private static void ownTouch(CablePart a, CablePart b, int dx, int dy, int dz) {
        if (!touching(a, b, dx, dy, dz)) return;
        add(a, joint(TOUCH | OWN, -1, dx, dy, dz, b.id));
        add(b, joint(TOUCH | OWN, -1, -dx, -dy, -dz, a.id));
    }

    /** Does a's body touch b's (in the block (dx, dy, dz) from a's) across the face between them? */
    private static boolean touching(CablePart a, CablePart b, int dx, int dy, int dz) {
        return VoxelNode.touchAcross(a, b, dx != 0 ? 0 : dy != 0 ? 1 : 2, dx + dy + dz > 0 ? 16 : 0);
    }

    /** Joint j of piece c (a fresh continuation an edit's record pass wrote) joins c, or the piece it names (other),
     *  at a route's own end: flagged JOIN. */
    static void flagJoin(CablePart c, int[] j, CablePart other) {
        // (not with a knuckle: it draws no marks, so the run's piece would show half a sleeve open onto nothing)
        if (kind(j) != CONT || j.length < 7 || c.isKnuckle() || other != null && other.isKnuckle()) return;
        boolean mine = j[1] >= 0 && j[1] < 2 && (c.joinEnds >> j[1] & 1) != 0;
        boolean theirs = other != null && j[6] >= 0 && j[6] < 2 && (other.joinEnds >> j[6] & 1) != 0;
        if (mine || theirs) j[0] |= JOIN;
    }

    /** A piece of node (by id) goes: every joint pointing at it, in its block and the face neighbours, goes too. */
    static void forgetPiece(VoxelNode node, int id) {
        if (id < 0) return;
        node.forgetWaiting(id);
        for (int f = 0; f < 6; f++) {
            int[] d = CableRouter.DV[f];
            VoxelNode v = node.at(d[0], d[1], d[2]);
            if (v != null) dropTargeting(v, -d[0], -d[1], -d[2], id);
        }
        dropTargeting(node, 0, 0, 0, id);
    }

    private static void dropTargeting(VoxelNode v, int dx, int dy, int dz, int id) {
        boolean any = false, drawn = false;
        for (VoxelPart p : v.parts)
            if (p instanceof CablePart c) {
                boolean lost = c.joints.removeIf(j -> {
                    int[] o = offset(j);
                    return target(j) == id && o != null && o[0] == dx && o[1] == dy && o[2] == dz;
                });
                any |= lost;
                if (lost && c.shape != null) {   // (a piece whose share of the shape that piece drew: drawn from its boxes now)
                    CableShape.Slice sl = CableShape.decode(c.shape);
                    if (sl != null && sl.isEmpty()) {
                        c.shape = null;
                        drawn = true;
                    }
                }
            }
        if (any) changed(v);
        if (drawn) v.setNeedPublish(true);
    }

    /** v's joints may have changed: what it draws of them (CableMarks) is published again if it differs. */
    static void changed(VoxelNode v) {
        if (CableMarks.derive(v)) v.setNeedPublish(true);
    }

    /**
     * A device was put on a cable (DevicePlacer): the piece old was replaced by a and b (either null; a trim leaves one).
     * Each of old's ends that a new piece still has keeps its joints there, and the joints others had on that end follow
     * it; a splice onto old moves to the piece whose line holds its point; a touch goes to each piece that still touches
     * the other (also a burnt one, or one in a block out of the simulation, which no record pass would find). The editors'
     * joints only: the implied ones and a pin on its side are recorded afresh as the block reconnects, for the pieces that
     * still reach what old was joined to (held, VoxelNode.noteCut). Joints at ends the device now takes are dropped.
     */
    static void cut(VoxelNode node, CablePart old, CablePart a, CablePart b) {
        int[][] oe = old.ends();
        CablePart[] to = new CablePart[2];
        int[] toEnd = {-1, -1};
        for (int i = 0; i < 2; i++)
            for (CablePart n : new CablePart[]{a, b}) {
                if (n == null || to[i] != null) continue;
                int k = endAt(n, oe[i][0], oe[i][1], oe[i][2]);
                if (k >= 0) {
                    to[i] = n;
                    toEnd[i] = k;
                }
            }
        for (int[] j : old.joints) {
            if (!implied(j) && kind(j) == TOUCH && node.targetBlock(j) instanceof VoxelNode t && t.partById(j[5]) instanceof CablePart o)
                for (CablePart n : new CablePart[]{a, b}) if (n != null && touching(n, o, j[2], j[3], j[4])) carry(old, j, n, j.clone());
            if (implied(j) || j[1] < 0 || to[j[1]] == null) continue;
            int[] c = j.clone();
            c[1] = toEnd[j[1]];
            carry(old, j, to[j[1]], c);
        }
        for (int f = 0; f <= 6; f++) {
            int[] d = f < 6 ? CableRouter.DV[f] : new int[3];
            VoxelNode v = node.at(d[0], d[1], d[2]);
            if (v == null) continue;
            int dx = -d[0], dy = -d[1], dz = -d[2];
            boolean edited = false;
            for (VoxelPart p : v.parts) {
                if (!(p instanceof CablePart c) || c == a || c == b) continue;
                List<int[][]> moved = new java.util.ArrayList<>();
                edited |= c.joints.removeIf(j -> {
                    int[] o = offset(j);
                    if (target(j) != old.id || o == null || o[0] != dx || o[1] != dy || o[2] != dz) return false;
                    if (implied(j)) return true;
                    if (kind(j) == CONT && j[6] >= 0 && j[6] < 2 && to[j[6]] != null) {
                        int[] m = j.clone();
                        m[5] = to[j[6]].id;
                        m[6] = toEnd[j[6]];
                        moved.add(new int[][]{j, m});
                    } else if (kind(j) == TOUCH) {
                        for (CablePart n : new CablePart[]{a, b})
                            if (n != null && touching(c, n, dx, dy, dz)) {
                                int[] m = j.clone();
                                m[5] = n.id;
                                moved.add(new int[][]{j, m});
                            }
                    } else if (kind(j) == SPLICE)
                        for (CablePart n : new CablePart[]{a, b})
                            if (n != null && n.passes(j[6], j[7], j[8])) {
                                int[] m = j.clone();
                                m[5] = n.id;
                                moved.add(new int[][]{j, m});
                                break;
                            }
                    return true;
                });
                for (int[][] m : moved) {
                    boolean rule = c.ruleOnly.remove(m[0]);
                    int[] held = add(c, m[1]);
                    if (rule && implied(held)) c.ruleOnly.add(held);
                }
            }
            if (edited) changed(v);
        }
    }

    /** What piece old, just cut out of node, was joined to: its joints, and the others' onto it (a splice is the branch's
     *  only), as old would hold them, without the rules' own finds. */
    static List<int[]> held(VoxelNode node, CablePart old) {
        List<int[]> out = new java.util.ArrayList<>();
        for (int[] j : old.joints) if (!old.ruleOnly.contains(j)) out.add(j.clone());
        for (int f = 0; f <= 6; f++) {
            int[] d = f < 6 ? CableRouter.DV[f] : new int[3];
            VoxelNode v = node.at(d[0], d[1], d[2]);
            if (v == null) continue;
            for (VoxelPart p : v.parts)
                if (p instanceof CablePart c)
                    for (int[] j : c.joints)
                        if (target(j) == old.id && !c.ruleOnly.contains(j) && j[2] == -d[0] && j[3] == -d[1] && j[4] == -d[2]) out.add(reversed(j, c.id));
        }
        return out;
    }

    /** Cable joint j of the piece with this id, as the piece it points at would hold it (kind and target only). */
    static int[] reversed(int[] j, int id) {
        return new int[]{kind(j), -1, -j[2], -j[3], -j[4], id};
    }

    /** Does joint b of a piece left by a cut lead where a, held by the whole cable, did: the same piece, device pin, machine
     *  edge or fitting (whichever end)? A touch only if a is one: the cable may go on into a piece that comes back against
     *  its other half, and joined there too the current would go round the device. */
    static boolean sameTarget(int[] a, int[] b) {
        boolean cable = target(a) >= 0;
        if (kind(b) == TOUCH && kind(a) != TOUCH) return false;
        if (cable != target(b) >= 0 || !cable && (kind(a) != kind(b) || a.length != b.length)) return false;
        for (int i = 2; i < (cable ? 6 : a.length); i++) if (a[i] != b[i]) return false;
        return true;
    }

    /** The device in slot of node goes or is turned (its pins move): joints toward it, here and in the face neighbours,
     *  go (whatever comes there records its own: a device placed or turned is an edit). */
    static void forgetSlot(VoxelNode node, int slot) {
        forgetToward(node, (j, o) -> kind(j) == TERM_ELEMENT && j[5] == slot && j[2] == o[0] && j[3] == o[1] && j[4] == o[2]);
    }

    /** The fitting at (x, y, z) of node goes, turns or gets its pin: joints toward it, here and across its faces, go. */
    static void forgetPoint(VoxelNode node, int x, int y, int z) {
        forgetToward(node, (j, o) -> kind(j) == TERM_FITTING && j[2] == x && j[3] == y && j[4] == z
            && (j.length >= 8 ? j[5] == o[0] && j[6] == o[1] && j[7] == o[2] : o[0] == 0 && o[1] == 0 && o[2] == 0));
    }

    /** v's joints toward a machine's edge on the face toward dir (EA Direction int) go: the machine went, or a voxel block
     *  is there now. */
    static void forgetNeighbourTerms(VoxelNode v, int dir) {
        boolean any = false;
        for (VoxelPart p : v.parts)
            if (p instanceof CablePart c) any |= c.joints.removeIf(j -> kind(j) == TERM_NEIGHBOUR && j[2] == dir && (c.ruleOnly.remove(j) || true));
        if (any) changed(v);
    }

    /** Every joint of node's pieces and its voxel neighbours' that match, given its holder's offset to node. */
    private static void forgetToward(VoxelNode node, java.util.function.BiPredicate<int[], int[]> match) {
        for (int f = 0; f <= 6; f++) {
            int[] d = f < 6 ? CableRouter.DV[f] : new int[3];
            VoxelNode v = node.at(d[0], d[1], d[2]);
            if (v == null) continue;
            int[] o = {-d[0], -d[1], -d[2]};
            boolean any = false;
            for (VoxelPart p : v.parts)
                if (p instanceof CablePart c) any |= c.joints.removeIf(j -> match.test(j, o) && (c.ruleOnly.remove(j) || true));
            if (any) changed(v);
        }
    }

    /** Record bodies touching across a face (TOUCH), b in the block (dx, dy, dz) from a's. */
    static void recordTouch(CablePart a, CablePart b, int dx, int dy, int dz) {
        add(a, implied(TOUCH, -1, dx, dy, dz, b.id));
        add(b, implied(TOUCH, -1, -dx, -dy, -dz, a.id));
    }

    /** Is the joint's target piece burnt? (Burnt pieces are out of the network until repaired in place, so their joints
     *  aren't re-recorded meanwhile: they are kept, on both sides.) */
    static boolean toBurnt(VoxelNode node, int[] j) {
        int id = target(j);
        if (id < 0) return false;
        int[] o = offset(j);
        VoxelNode at = node;
        if (o[0] != 0 || o[1] != 0 || o[2] != 0) {
            var other = node.getNeighbor(mods.eln.misc.Direction.fromEnumFacing(net.minecraft.core.Direction.getNearest(o[0], o[1], o[2], null)));
            if (!(other instanceof VoxelNode v)) return false;
            at = v;
        }
        return at.partById(id) instanceof CablePart c && c.burnt != null;
    }

    /** The block of `node` goes (broken, or reverted to a six-node block): drop its voxel neighbours' joints into it
     *  (whatever takes its place records its own links when it connects). */
    static void forget(VoxelNode node) {
        node.forgetWaiting(-1);
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (!(node.getNeighbor(mods.eln.misc.Direction.fromEnumFacing(d)) instanceof VoxelNode v)) continue;
            int dx = -d.getStepX(), dy = -d.getStepY(), dz = -d.getStepZ();
            boolean any = false;
            for (VoxelPart p : v.parts)
                if (p instanceof CablePart c)
                    any |= c.joints.removeIf(j -> {
                        int[] o = offset(j);
                        return o != null && o[0] == dx && o[1] == dy && o[2] == dz;
                    });
            if (any) changed(v);
        }
    }

    static boolean towardAbsent(VoxelNode node, int[] j) {
        mods.eln.node.NodeBase other;
        if (kind(j) == TERM_NEIGHBOUR) other = node.getNeighbor(mods.eln.misc.Direction.fromInt(j[2]));
        else {
            int[] o = offset(j);
            if (o == null || (o[0] == 0 && o[1] == 0 && o[2] == 0)) return false;
            other = node.getNeighbor(mods.eln.misc.Direction.fromEnumFacing(net.minecraft.core.Direction.getNearest(o[0], o[1], o[2], null)));
        }
        return other == null || !other.isAdded();
    }

    /** A joint as text for reports: its kind, end and fields. */
    public static String describe(int[] j) {
        int k = kind(j);
        return (implied(j) ? "implied " : "") + ((j[0] & JOIN) != 0 ? "join " : "") + (k < NAMES.length ? NAMES[k] : "kind" + k) + " end " + j[1] + " "
            + Arrays.toString(Arrays.copyOfRange(j, 2, j.length));
    }

    /** Count of joints by kind (index kind, plus kind + 8 for implied ones) over these pieces. */
    static int[] counts(List<CablePart> pieces) {
        int[] n = new int[16];
        for (CablePart c : pieces) for (int[] j : c.joints) n[Math.min(7, kind(j)) + (implied(j) ? 8 : 0)]++;
        return n;
    }
}
