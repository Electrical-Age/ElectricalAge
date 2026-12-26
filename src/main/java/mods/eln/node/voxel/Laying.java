package mods.eln.node.voxel;

import mods.eln.misc.Coordonate;
import mods.eln.registry.ElnRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Laying a routed run, all or nothing, for cables and pipes alike (Baughn 2026-11-11: no free cable or pipe on a refused
 * route). Every new part is checked against the world and against the route's other new parts in its block (two pieces
 * of the route may overlap only where an end of one lies on the other near one of its ends: as it turns, enters a block
 * or rounds a corner with a knuckle; checkAlone, which the preview asks too) before anything is placed; then all are
 * placed, and if one still fails, those already placed are taken back.
 */
public final class Laying {
    private Laying() {
    }

    /** Why a Pipes and Cables block at pos has no node: devices kept that this version cannot load, or not ready yet. */
    static String noNode(Level level, BlockPos pos) {
        String kept = mods.eln.node.NodeManager.instance.orphanNote(new Coordonate(pos, level));
        return kept != null ? kept : "the Pipes and Cables block here isn't ready; try again";
    }

    /** Put a part into the block at pos: a new voxel node in air (or anything replaceable), or into one already there. */
    public static String place(Level level, BlockPos pos, VoxelPart part, Player player) {
        if (level.isOutsideBuildHeight(pos)) return "outside the world's height";
        BlockState old = level.getBlockState(pos);
        VoxelNodeBlock block = ElnRegistry.VOXEL_NODE_BLOCK.get();
        if (old.getBlock() instanceof VoxelNodeBlock) {
            if (!(level.getBlockEntity(pos) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode node)) return noNode(level, pos);
            return node.addPart(part);
        }
        boolean mimic = Mimic.allowed(old);   // (a stair, fence, slab...: the voxel block takes its place and imitates it)
        if (!mimic && !(old.isAir() || old.canBeReplaced())) return "the block is solid";
        VoxelNode node = new VoxelNode();
        node.onBlockPlacedBy(new Coordonate(pos, level), mods.eln.misc.Direction.YN, player, ItemStack.EMPTY);
        if (mimic) {
            node.host = old;
            node.elementsChanged();
        }
        String err = node.addPart(part);
        if (err != null) {
            node.host = null;
            node.onBreakBlock();
            return err;
        }
        // (refused by the world, by another mod say. The node must not stay without its block, its pipe's port coupled
        // to the tank or pipe beside it. The part comes out first, without drops: nobody has paid for it yet, and a
        // node breaking drops its parts)
        if (!level.setBlock(pos, mimic ? VoxelNodeBlock.forHost(old) : block.stateFor(level, pos), 3)) {
            node.removePart(node.parts.indexOf(part), false);
            node.host = null;
            node.onBreakBlock();
            return "the block can't be placed here";
        }
        return null;
    }

    /** Why the parts (one per position, same order) can't all be laid, or null. */
    static String check(Level level, List<BlockPos> at, List<VoxelPart> parts) {
        return check(level, at, parts, null);
    }

    /**
     * ... cableJoins: for a routed cable (G1), its join points (world voxels): its pieces must then be clear of all a voxel
     * block uses (VoxelNode.canAddRouted: device plates and bodies, kept sides, what is left of its imitated block), old
     * cables included except where it joins them; null for the old check (any touching cable may overlap).
     */
    static String check(Level level, List<BlockPos> at, List<VoxelPart> parts, List<long[]> cableJoins) {
        Map<BlockPos, List<Integer>> inBlock = byBlock(at);
        for (int i = 0; i < parts.size(); i++) {
            VoxelPart part = parts.get(i);
            BlockPos bp = at.get(i);
            if (!level.isLoaded(bp)) return "not loaded at " + bp.toShortString();   // (never a chunk loaded to check)
            if (part instanceof PipePart pp && !pp.valid()) return "a piece of the route doesn't fit its block at " + bp.toShortString();
            if (part instanceof CablePart cp && !cp.valid()) return "a piece of the route doesn't fit its block at " + bp.toShortString();
            BlockState s = level.getBlockState(bp);
            VoxelNode existing = s.getBlock() instanceof VoxelNodeBlock && level.getBlockEntity(bp) instanceof VoxelNodeEntity ve
                && ve.getNode() instanceof VoxelNode n ? n : null;
            if (existing == null && Mimic.allowed(s)) {   // (through a stair, under a fence: clear of its own voxels)
                for (int[] hb : Mimic.boxes(s, level, bp))
                    for (int[] pb : part.taken())
                        if (VoxelNode.overlaps(hb, pb)) return "the " + s.getBlock().getName().getString() + " is in the way at " + bp.toShortString();
            } else if (existing == null && !(s.isAir() || s.canBeReplaced())) return "a block is in the way at " + bp.toShortString();
            if (existing != null) {
                String why;
                if (cableJoins != null && part instanceof CablePart cp) {
                    why = existing.canAddRouted(cp, local(cableJoins, bp));
                } else why = existing.canAdd(part);
                if (why != null) return why + " at " + bp.toShortString();
            }
            String self = crossing(at, parts, inBlock, i);
            if (self != null) return self;
        }
        return null;
    }

    /** Join points (world voxels) in the voxels of the block at bp. */
    static List<int[]> local(List<long[]> joins, BlockPos bp) {
        List<int[]> local = new ArrayList<>();
        for (long[] j : joins) local.add(new int[]{(int) (j[0] - bp.getX() * 16L), (int) (j[1] - bp.getY() * 16L), (int) (j[2] - bp.getZ() * 16L)});
        return local;
    }

    /** Does the route's part i overlap one of its own earlier parts in its block (not just touch it end to end)? */
    private static String crossing(List<BlockPos> at, List<VoxelPart> parts, Map<BlockPos, List<Integer>> inBlock, int i) {
        List<Cross> c = new ArrayList<>();
        crossings(at, parts, inBlock, i, c);
        return c.isEmpty() ? null : crossesAt(at.get(i));
    }

    /** The parts in each block, by index, ascending. */
    private static Map<BlockPos, List<Integer>> byBlock(List<BlockPos> at) {
        Map<BlockPos, List<Integer>> m = new java.util.HashMap<>();
        for (int i = 0; i < at.size(); i++) m.computeIfAbsent(at.get(i), k -> new ArrayList<>()).add(i);
        return m;
    }

    static String crossesAt(BlockPos b) {
        return "the route crosses itself at " + b.toShortString();
    }

    /** Where a route crosses itself: its pieces earlier and later (indices; the same: a piece over itself), and the
     *  voxels (world, {x0, y0, z0, x1, y1, z1}) they share. */
    record Cross(int earlier, int later, long[] box) {
    }

    /** Everywhere the route's parts cross each other, by the later part. */
    static List<Cross> crossings(List<BlockPos> at, List<VoxelPart> parts) {
        List<Cross> out = new ArrayList<>();
        Map<BlockPos, List<Integer>> inBlock = byBlock(at);
        for (int i = 0; i < parts.size(); i++) crossings(at, parts, inBlock, i, out);
        return out;
    }

    /** ... the route's part i, and those before it in its block (inBlock: byBlock). */
    private static void crossings(List<BlockPos> at, List<VoxelPart> parts, Map<BlockPos, List<Integer>> inBlock, int i, List<Cross> out) {
        VoxelPart part = parts.get(i);
        BlockPos bp = at.get(i);
        // (a loop inside a block: whatever is put on it is bypassed where it comes back to its own line)
        int[] points = part instanceof PipePart p ? p.points : part instanceof CablePart c && !c.isKnuckle() ? c.points : null;
        if (points != null) {
            long[] over = loop(points);
            if (over != null) out.add(new Cross(i, i, round(new long[]{16L * bp.getX() + over[0], 16L * bp.getY() + over[1], 16L * bp.getZ() + over[2]})));
        }
        List<int[]> mine = part.taken();
        for (int j : inBlock.get(bp)) {
            if (j >= i) break;
            VoxelPart other = parts.get(j);
            // (pieces of the route meeting at their ends, as it turns, enters a block or rounds a corner with a knuckle,
            // overlap at their meeting; any other overlap, a run over another or one ending on another's middle, is the
            // route over itself)
            // (as the voxel block takes them, an end of one on the other: VoxelNode.canAdd; and there near an end of it; one
            // right after the other: two that the route comes back to after a way round cross, or lie along each other)
            if (part instanceof CablePart a && other instanceof CablePart b && (a.touches(b) || b.touches(a)) && meetAtEnds(a, b) && follows(at, parts, j, i)) continue;
            List<int[]> its = other.taken();
            for (int[] x : mine)
                for (int[] y : its) {
                    if (!VoxelNode.overlaps(x, y)) continue;
                    long[] box = new long[6];
                    for (int a = 0; a < 3; a++) {
                        long o = 16L * new int[]{bp.getX(), bp.getY(), bp.getZ()}[a];
                        box[a] = o + Math.max(x[a], y[a]);
                        box[a + 3] = o + Math.min(x[a + 3], y[a + 3]);
                    }
                    out.add(new Cross(j, i, box));
                }
        }
        ends(at, parts, i, out);
    }

    /**
     * Where a piece (its points) first runs over itself, having turned round inside its block (block-local voxels; null: nowhere):
     * the middles of two of its runs meet, other than at a bend between them. Not where only their walls do (a wide pipe's
     * way from a port to one close beside it), nor where it goes a step back the way it came (from a port off the lattice:
     * Router.jog). The first place only: runs that don't meet are few in a block, those of a piece that does may be thousands.
     */
    static long[] loop(int[] points) {
        List<long[]> line = new ArrayList<>();   // (its points, without the steps it takes back)
        for (int k = 0; k < points.length; k += 3) {
            long[] q = {points[k], points[k + 1], points[k + 2]};
            while (line.size() > 1 && PipeRouter.dirOf(line.getLast(), q) == (PipeRouter.dirOf(line.get(line.size() - 2), line.getLast()) ^ 1)) line.removeLast();
            if (line.isEmpty() || !java.util.Arrays.equals(line.getLast(), q)) line.add(q);
        }
        List<long[]> runs = new ArrayList<>();
        for (int k = 1; k < line.size(); k++) {
            long[] a = line.get(k - 1), b = line.get(k), run = {a[0], a[1], a[2], b[0], b[1], b[2]};
            for (int j = 0; j < k - 2; j++) {
                long[] m = shared(runs.get(j), run);
                if (m != null) return m;
            }
            runs.add(run);
        }
        return null;
    }

    /**
     * A free end of the route (its start, its finish) that lies on another piece of it, wherever that piece's own ends are
     * (near a block's edge they are near: meetAtEnds) and in the next block too. Not: two free ends that meet; an end
     * that lies along the other piece (a leg run back over itself). By the later piece i.
     */
    private static void ends(List<BlockPos> at, List<VoxelPart> parts, int i, List<Cross> out) {
        int[] outer = outer(parts);
        int first = outer[0], last = outer[1];
        if (i <= first || i > last || !(parts.get(i) instanceof CablePart c) || c.isKnuckle()) return;
        if (!(parts.get(first) instanceof CablePart f) || !(parts.get(last) instanceof CablePart l) || f.isKnuckle() || l.isKnuckle()) return;
        if (ring(at, parts, outer)) return;
        long[] s = line(at.get(first), f).getFirst(), e = line(at.get(last), l).getLast();
        long[] start = {s[0], s[1], s[2]}, end = {e[3], e[4], e[5]};
        long between = 0;
        for (int j = first; j < i; j++) if (parts.get(j) instanceof CablePart k) between += k.length();
        if (endsOn(start, s, line(at.get(i), c), between, meet(f, c))) out.add(new Cross(first, i, round(start)));
        if (i != last) return;
        between = c.length();
        for (int j = i - 1; j >= first; j--) {   // (an end on its own last piece isn't seen: docs/voxel-cables.md)
            if (!(parts.get(j) instanceof CablePart k) || k.isKnuckle()) continue;
            List<long[]> back = new ArrayList<>();   // (from the finish on: turned round)
            for (long[] q : line(at.get(j), k)) back.add(0, new long[]{q[3], q[4], q[5], q[0], q[1], q[2]});
            if (endsOn(end, e, back, between, meet(k, c))) out.add(new Cross(j, i, round(end)));
            between += k.length();
        }
    }

    /** Does the route's end p (of its segment s) lie on a line, more than near voxels along the route from it, and not
     *  along it? The line's segments lead away from p; between: the voxels between p and the first. */
    private static boolean endsOn(long[] p, long[] s, List<long[]> line, long between, int near) {
        boolean on = false;
        for (long[] q : line) {
            if (shared(new long[]{p[0], p[1], p[2], p[0], p[1], p[2]}, q) != null) {
                if (along(s, q)) return false;
                on |= between + Math.abs(p[0] - q[0]) + Math.abs(p[1] - q[1]) + Math.abs(p[2] - q[2]) > near;
            }
            between += Math.abs(q[3] - q[0]) + Math.abs(q[4] - q[1]) + Math.abs(q[5] - q[2]);
        }
        return on;
    }

    /** Do two segments lie along each other for a voxel or more? */
    private static boolean along(long[] s, long[] q) {
        long[] m = shared(s, q);
        return m != null && (m[0] < m[3] || m[1] < m[4] || m[2] < m[5]);
    }

    /** A piece's line in world voxels, a segment {x0, y0, z0, x1, y1, z1} each. */
    private static List<long[]> line(BlockPos bp, CablePart c) {
        long[] o = {16L * bp.getX(), 16L * bp.getY(), 16L * bp.getZ()};
        List<long[]> l = new ArrayList<>();
        for (int k = 3; k + 3 <= c.points.length; k += 3) {
            long[] s = new long[6];
            for (int a = 0; a < 6; a++) s[a] = o[a % 3] + c.points[k - 3 + a];
            l.add(s);
        }
        return l;
    }

    /** Where two segments meet, or null. */
    private static long[] shared(long[] s, long[] q) {
        long[] m = new long[6];
        for (int a = 0; a < 3; a++) {
            m[a] = Math.max(Math.min(s[a], s[a + 3]), Math.min(q[a], q[a + 3]));
            m[a + 3] = Math.min(Math.max(s[a], s[a + 3]), Math.max(q[a], q[a + 3]));
            if (m[a] > m[a + 3]) return null;
        }
        return m;
    }

    /** The voxels round a point. */
    private static long[] round(long[] p) {
        return new long[]{p[0] - 1, p[1] - 1, p[2] - 1, p[0] + 1, p[1] + 1, p[2] + 1};
    }

    /** Do the two pieces meet at their ends: an end of one within MEET voxels (each axis) of an end of the other (a
     *  knuckle's ends lie a cable's thickness off the runs it joins)? */
    private static boolean meetAtEnds(CablePart a, CablePart b) {
        int m = meet(a, b);
        for (int[] e : a.ends())
            for (int[] f : b.ends())
                if (Math.abs(e[0] - f[0]) <= m && Math.abs(e[1] - f[1]) <= m && Math.abs(e[2] - f[2]) <= m) return true;
        return false;
    }

    /** Does piece i come right after piece j along the route: nothing between them but a tight bend's own pieces (over one
     *  corner and down the next: no longer than twice how far the ends may be apart, meet)? A way round may be as short: then
     *  the second comes back onto the first's line (back). In a route that ends where it starts, the first pieces
     *  come after the last. */
    private static boolean follows(List<BlockPos> at, List<VoxelPart> parts, int j, int i) {
        int near = 2 * meet((CablePart) parts.get(j), (CablePart) parts.get(i));
        int between = length(parts, j + 1, i, near);
        if (between == 0 || between <= near && !back(at, parts, j, i)) return true;
        if (length(parts, 0, j, near) + length(parts, i + 1, parts.size(), near) > near) return false;
        return ring(at, parts, outer(parts));
    }

    /** Does piece i, not the next after it, come back onto piece j's line, along it for a voxel or more: the other way, or without leaving the face?
     *  (The same way and over other faces: a step up or down, where thick pieces reach over its corners past each other.) */
    private static boolean back(List<BlockPos> at, List<VoxelPart> parts, int j, int i) {
        CablePart a = (CablePart) parts.get(j), b = (CablePart) parts.get(i);
        boolean flat = true;
        for (int k = j + 1; k <= i; k++) flat &= parts.get(k) instanceof CablePart c && c.face == a.face;
        for (long[] s : line(at.get(j), a))
            for (long[] q : line(at.get(i), b))
                if (along(s, q) && (flat || PipeRouter.dirOf(new long[]{s[0], s[1], s[2]}, new long[]{s[3], s[4], s[5]})
                    != PipeRouter.dirOf(new long[]{q[0], q[1], q[2]}, new long[]{q[3], q[4], q[5]}))) return true;
        return false;
    }

    /** The route's first and last pieces that aren't knuckles (indices). */
    private static int[] outer(List<? extends VoxelPart> parts) {
        int first = 0, last = parts.size() - 1;
        while (first < last && parts.get(first) instanceof CablePart k && k.isKnuckle()) first++;
        while (last > first && parts.get(last) instanceof CablePart k && k.isKnuckle()) last--;
        return new int[]{first, last};
    }

    /** The last and the first piece (indices) of a cable route that ends at the point it starts from, more than one between them:
     *  the first is the next after the last there. Null: no such route (nor a hairpin back to its start: what is put on it would
     *  be bypassed there, GameTest links_cut_hairpin_no_link). */
    static int[] closing(List<BlockPos> at, List<? extends VoxelPart> parts) {
        int[] outer = outer(parts);
        return outer[1] - outer[0] > 2 && ring(at, parts, outer) ? new int[]{outer[1], outer[0]} : null;
    }

    /** Does a cable route end at the point it starts from (outer: its first and last pieces)? */
    private static boolean ring(List<BlockPos> at, List<? extends VoxelPart> parts, int[] outer) {
        int first = outer[0], last = outer[1];
        if (!(parts.get(first) instanceof CablePart f) || !(parts.get(last) instanceof CablePart l) || f.isKnuckle() || l.isKnuckle()) return false;
        long[] s = line(at.get(first), f).getFirst(), e = line(at.get(last), l).getLast();
        return s[0] == e[3] && s[1] == e[4] && s[2] == e[5];
    }

    /** The length of the cable pieces from (inclusive) to to, counted till it is more than most. */
    private static int length(List<VoxelPart> parts, int from, int to, int most) {
        int n = 0;
        for (int k = from; k < to && n <= most; k++) if (parts.get(k) instanceof CablePart c) n += c.length();
        return n;
    }

    /** How near two pieces' ends must be to count as meeting (voxels): a cable's thickness and its clearance. */
    static final int MEET = 3;

    /** How near two pieces' ends must be for these two: MEET, or the cable's thickness and a voxel if more (a knuckle of
     *  a thick cable, the thermal's 4 x 4, lies its thickness off the runs it joins). */
    static int meet(CablePart a, CablePart b) {
        int t = Math.max(Math.max(a.tierInfo().width(), a.tierInfo().height()), Math.max(b.tierInfo().width(), b.tierInfo().height()));
        return Math.max(MEET, t + 1);
    }

    /** checkAlone for a cable route's steps as the lay cuts them into pieces (tests and lab: every route the router
     *  finds must pass). */
    static String checkAlone(int tier, CableSpec spec, List<CableRouter.Step> steps) {
        List<BlockPos> at = new ArrayList<>();
        List<CablePart> parts = new ArrayList<>();
        CablePlacer.parts(tier, spec, steps, at, parts);
        return checkAlone(at, new ArrayList<>(parts));
    }

    /** What check refuses of the route's parts by themselves, whatever the world: a bad piece, the route crossing
     *  itself (the preview asks it, so a route it shows is one a lay takes: KitPreview.answerOf). */
    static String checkAlone(List<BlockPos> at, List<VoxelPart> parts) {
        Map<BlockPos, List<Integer>> inBlock = byBlock(at);
        for (int i = 0; i < parts.size(); i++) {
            VoxelPart part = parts.get(i);
            if (part instanceof PipePart pp && !pp.valid() || part instanceof CablePart cp && !cp.valid()) return "a piece of the route doesn't fit its block at " + at.get(i).toShortString();
            String self = crossing(at, parts, inBlock, i);
            if (self != null) return self;
        }
        return null;
    }

    /** Check, then place every part; null if all are laid, else why not (and none is left laid). */
    static String lay(Level level, List<BlockPos> at, List<VoxelPart> parts, Player player) {
        return lay(level, at, parts, List.of(), player);
    }

    /**
     * A pipe joined into an old pipe of its block (VoxelNode.addJoined: the pipe there is split and a junction put in);
     * x, y, z block-local voxels of the join point.
     */
    record Join(BlockPos pos, PipePart part, int x, int y, int z) {
    }

    /**
     * The same with the route's joins into old pipes: each join is checked first (its own block, which the parts never
     * touch), then the parts; the joins go in after the parts, and a refused one takes the parts back. A join already
     * made can't be taken back (its pipe is split), so a second join in the same lay could leave the first; a route has a
     * join at each end at most, in two blocks, each checked beforehand, and nothing between the check and the join
     * changes those blocks.
     */
    static String lay(Level level, List<BlockPos> at, List<VoxelPart> parts, List<Join> joins, Player player) {
        return lay(level, at, parts, joins, player, null);
    }

    /** ... cableJoins: a routed cable's join points (strict check), or null. */
    static String lay(Level level, List<BlockPos> at, List<VoxelPart> parts, List<Join> joins, Player player, List<long[]> cableJoins) {
        return lay(level, at, parts, joins, player, cableJoins, null);
    }

    /** ... own: the route's own earlier pieces each may rest on (restsFor), or null. */
    static String lay(Level level, List<BlockPos> at, List<VoxelPart> parts, List<Join> joins, Player player, List<long[]> cableJoins,
                      List<List<VoxelPart>> own) {
        for (Join j : joins) {
            if (!(level.getBlockEntity(j.pos()) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode n)) return "the pipe is gone";
            String err = n.joinError(j.part(), j.x(), j.y(), j.z());
            if (err != null) return err;
        }
        restsFor(level, at, parts, own);
        String err = check(level, at, parts, cableJoins);
        if (err != null) return err;
        // (each block the lay makes or changes, as it was: offered to claims and protections as a placement, below)
        java.util.LinkedHashMap<BlockPos, net.neoforged.neoforge.common.util.BlockSnapshot> before = new java.util.LinkedHashMap<>();
        if (player != null && level instanceof net.minecraft.server.level.ServerLevel) {
            for (BlockPos p : at) before.computeIfAbsent(p.immutable(), q -> net.neoforged.neoforge.common.util.BlockSnapshot.create(level.dimension(), level, q));
            for (Join j : joins) before.computeIfAbsent(j.pos().immutable(), q -> net.neoforged.neoforge.common.util.BlockSnapshot.create(level.dimension(), level, q));
        }
        List<Integer> placed = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            err = place(level, at.get(i), parts.get(i), player);
            if (err != null) {
                takeBack(level, at, parts, placed);
                return err + " at " + at.get(i).toShortString();
            }
            placed.add(i);
        }
        // (a block placed by the player for each, as a block placed by hand is: a claim or protection that cancels one
        // refuses the whole lay)
        for (var b : before.values())
            if (net.neoforged.neoforge.event.EventHooks.onBlockPlace(player, b, net.minecraft.core.Direction.UP)) {
                takeBack(level, at, parts, placed);
                return mods.eln.i18n.I18N.tr("you may not build at %1$", b.getPos().toShortString());
            }
        for (Join j : joins) {
            err = level.getBlockEntity(j.pos()) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n
                ? n.addJoined(j.part(), j.x(), j.y(), j.z()) : "the pipe is gone";
            if (err != null) {
                takeBack(level, at, parts, placed);
                return err;
            }
        }
        CableLinks.laid(at, parts);
        // (its own corners' joints flagged now, after the connects that drew them: drawn again without their sleeves)
        for (BlockPos p : new java.util.LinkedHashSet<>(at))
            if (level.getBlockEntity(p) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n) CableLinks.changed(n);
        return null;
    }

    /**
     * The rests of the cable pieces laid into existing voxel blocks (CablePart.rests: what each lies on there, Rests.of),
     * with cables resting on supports on ([cables] cableRests). The route's own pieces are no support for each other: they
     * aren't in yet.
     */
    static void restsFor(Level level, List<BlockPos> at, List<VoxelPart> parts) {
        restsFor(level, at, parts, null);
    }

    /** ... but own: per part, the earlier ones it may rest on (a later leg over an earlier one: OwnLegs), or null. */
    static void restsFor(Level level, List<BlockPos> at, List<VoxelPart> parts, List<List<VoxelPart>> own) {
        if (!Rests.enabled) return;
        if (own != null) {
            restsFor(at, parts, OwnLegs.existing(RouteView.live(level)), own);
            return;
        }
        // (a block beside the lay is asked only if loaded: it is never loaded for this)
        restsFor(at, parts, p -> level.isLoaded(p) && level.getBlockEntity(p) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n
            ? new Existing(n.groundCopy(), n.parts, n.hostBoxes()) : null);
    }

    /** A voxel block a lay goes into, as it is: its ground (Rests.ground), parts and what is left of its imitated block. */
    record Existing(java.util.BitSet ground, List<VoxelPart> parts, List<int[]> hostBoxes) {
    }

    /** restsFor over blocks as given (null: no voxel block there yet). */
    static void restsFor(List<BlockPos> at, List<VoxelPart> parts, java.util.function.Function<BlockPos, Existing> blocks) {
        restsFor(at, parts, blocks, null);
    }

    /** The block as it is (n; null: none) with the route's own pieces own in it. */
    private static Existing withOwn(Existing n, List<VoxelPart> own) {
        if (own.isEmpty()) return n;
        List<VoxelPart> all = new ArrayList<>(n == null ? List.of() : n.parts());
        all.addAll(own);
        List<int[]> host = n == null ? List.of() : n.hostBoxes();
        java.util.BitSet used = new java.util.BitSet(4096);
        for (VoxelPart p : all) for (int[] b : p.taken()) VoxelNode.fill(used, b);
        for (int[] b : host) VoxelNode.fill(used, b);
        java.util.BitSet ground = Rests.ground(own, used, host);
        if (n != null && n.ground() != null) ground.or(n.ground());
        return new Existing(ground, all, host);
    }

    /** ... own: per part, the route's own earlier pieces it may rest on too (OwnLegs.holders: a later leg over an earlier
     *  one), or null for none. */
    static void restsFor(List<BlockPos> at, List<VoxelPart> parts, java.util.function.Function<BlockPos, Existing> blocks, List<List<VoxelPart>> own) {
        java.util.Map<VoxelPart, BlockPos> where = new java.util.IdentityHashMap<>();
        if (own != null) for (int i = 0; i < parts.size(); i++) where.put(parts.get(i), at.get(i));
        // (the route's own pieces and the pads given so far, per block: two pieces meeting at a corner over a support may
        // both want its corner voxel for a pad; the first keeps it, the later pad goes)
        java.util.Map<BlockPos, java.util.BitSet> taken = new java.util.HashMap<>();
        for (int i = 0; i < parts.size(); i++)
            for (int[] b : parts.get(i).boxes()) VoxelNode.fill(taken.computeIfAbsent(at.get(i), k -> new java.util.BitSet(4096)), b);
        for (int i = 0; i < parts.size(); i++) {
            List<VoxelPart> mine = own == null ? List.of() : own.get(i);
            java.util.function.Function<BlockPos, Existing> there = mine.isEmpty() ? blocks : p -> withOwn(blocks.apply(p), mine.stream().filter(q -> where.get(q).equals(p)).toList());
            Existing n = parts.get(i) instanceof CablePart ? there.apply(at.get(i)) : null;
            // (a piece on a block face in a new block may still rest on a support across that face)
            if (n == null && parts.get(i) instanceof CablePart cf && cf.onBlockFace()) n = new Existing(new java.util.BitSet(4096), List.of(), List.of());
            if (n != null) {
                CablePart c = (CablePart) parts.get(i);
                BlockPos here = at.get(i);
                int[] r = Rests.of(c, n.ground(), n.parts(), n.hostBoxes(), f -> there.apply(here.relative(net.minecraft.core.Direction.from3DDataValue(f))));
                java.util.BitSet t = taken.get(at.get(i));
                List<Integer> keep = new ArrayList<>();
                for (int k = 0; k + CablePart.REST <= r.length; k += CablePart.REST) {
                    int[] box = java.util.Arrays.copyOfRange(r, k, k + 6);
                    if (r[k + 6] != 0) {
                        box = padFree(box, c, t);
                        if (box == null) continue;
                        java.util.BitSet want = new java.util.BitSet(4096);
                        VoxelNode.fill(want, box);
                        t.or(want);
                        for (int v = 0; v < 6; v++) r[k + v] = box[v];
                    }
                    for (int v = 0; v < CablePart.REST; v++) keep.add(r[k + v]);
                }
                c.rests = keep.stream().mapToInt(Integer::intValue).toArray();
            }
        }
    }

    /** The pad, or its half along the cable that is clear of taken (a corner voxel another piece's pad holds), or null. */
    private static int[] padFree(int[] pad, CablePart c, java.util.BitSet taken) {
        java.util.BitSet want = new java.util.BitSet(4096);
        VoxelNode.fill(want, pad);
        if (!want.intersects(taken)) return pad;
        int along = -1;
        List<int[]> boxes = c.boxes();
        for (int i = 0; i < boxes.size(); i++) {   // (the axis its segment runs along over the pad)
            int a = Rests.alongOver(c, boxes, i, pad);
            if (a >= 0) along = a;
        }
        if (along < 0 || pad[along + 3] - pad[along] < 2) return null;
        for (int half = 0; half < 2; half++) {
            int[] h = pad.clone();
            if (half == 0) h[along + 3] = h[along] + 1;
            else h[along] = h[along + 3] - 1;
            java.util.BitSet w = new java.util.BitSet(4096);
            VoxelNode.fill(w, h);
            if (!w.intersects(taken)) return h;
        }
        return null;
    }

    /** Take back the parts placed so far (indices into at and parts), last first. */
    private static void takeBack(Level level, List<BlockPos> at, List<VoxelPart> parts, List<Integer> placed) {
        for (int k = placed.size() - 1; k >= 0; k--) takeBack(level, at.get(placed.get(k)), parts.get(placed.get(k)));
    }

    /** Remove a part just laid (by identity), and its block if nothing else is left in it. */
    static void takeBack(Level level, BlockPos pos, VoxelPart part) {
        if (!(level.getBlockEntity(pos) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode n)) return;
        int idx = -1;
        for (int i = 0; i < n.parts.size(); i++) if (n.parts.get(i) == part) idx = i;
        if (idx >= 0 && n.removePart(idx, false)) n.removeEmptyBlock();
    }

    /** For tests: lay these parts with a failure forced at index failAt (as if placing it failed). */
    static String layFailingAtForTests(Level level, List<BlockPos> at, List<VoxelPart> parts, int failAt) {
        String err = check(level, at, parts);
        if (err != null) return err;
        List<Integer> placed = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            err = i == failAt ? "forced" : place(level, at.get(i), parts.get(i), null);
            if (err != null) {
                for (int k = placed.size() - 1; k >= 0; k--) takeBack(level, at.get(placed.get(k)), parts.get(placed.get(k)));
                return err;
            }
            placed.add(i);
        }
        return null;
    }
}
