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
                    List<int[]> local = new ArrayList<>();
                    for (long[] j : cableJoins) local.add(new int[]{(int) (j[0] - bp.getX() * 16L), (int) (j[1] - bp.getY() * 16L), (int) (j[2] - bp.getZ() * 16L)});
                    why = existing.canAddRouted(cp, local);
                } else why = existing.canAdd(part);
                if (why != null) return why + " at " + bp.toShortString();
            }
            String self = crossing(at, parts, i);
            if (self != null) return self;
        }
        return null;
    }

    /** Does the route's part i overlap one of its own earlier parts in its block (not just touch it end to end)? */
    private static String crossing(List<BlockPos> at, List<VoxelPart> parts, int i) {
        VoxelPart part = parts.get(i);
        BlockPos bp = at.get(i);
        for (int j = 0; j < i; j++) {
            if (!at.get(j).equals(bp)) continue;
            VoxelPart other = parts.get(j);
            // (pieces of the route meeting at their ends, as it turns, enters a block or rounds a corner with a knuckle,
            // overlap at their meeting; any other overlap, a run over another or one ending on another's middle, is the
            // route over itself)
            // (as the voxel block takes them, an end of one on the other: VoxelNode.canAdd; and there near an end of it)
            if (part instanceof CablePart a && other instanceof CablePart b && (a.touches(b) || b.touches(a)) && meetAtEnds(a, b)) continue;
            for (int[] x : part.taken())
                for (int[] y : other.taken())
                    if (VoxelNode.overlaps(x, y)) return "the route crosses itself at " + bp.toShortString();
        }
        return null;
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
        for (int i = 0; i < parts.size(); i++) {
            VoxelPart part = parts.get(i);
            if (part instanceof PipePart pp && !pp.valid() || part instanceof CablePart cp && !cp.valid()) return "a piece of the route doesn't fit its block at " + at.get(i).toShortString();
            String self = crossing(at, parts, i);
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
        for (Join j : joins) {
            if (!(level.getBlockEntity(j.pos()) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode n)) return "the pipe is gone";
            String err = n.joinError(j.part(), j.x(), j.y(), j.z());
            if (err != null) return err;
        }
        restsFor(level, at, parts);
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
        if (!Rests.enabled) return;
        // (a block beside the lay is asked only if loaded: it is never loaded for this)
        restsFor(at, parts, p -> level.isLoaded(p) && level.getBlockEntity(p) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n
            ? new Existing(n.groundCopy(), n.parts, n.hostBoxes()) : null);
    }

    /** A voxel block a lay goes into, as it is: its ground (Rests.ground), parts and what is left of its imitated block. */
    record Existing(java.util.BitSet ground, List<VoxelPart> parts, List<int[]> hostBoxes) {
    }

    /** restsFor over blocks as given (null: no voxel block there yet). */
    static void restsFor(List<BlockPos> at, List<VoxelPart> parts, java.util.function.Function<BlockPos, Existing> blocks) {
        // (the route's own pieces and the pads given so far, per block: two pieces meeting at a corner over a support may
        // both want its corner voxel for a pad; the first keeps it, the later pad goes)
        java.util.Map<BlockPos, java.util.BitSet> taken = new java.util.HashMap<>();
        for (int i = 0; i < parts.size(); i++)
            for (int[] b : parts.get(i).boxes()) VoxelNode.fill(taken.computeIfAbsent(at.get(i), k -> new java.util.BitSet(4096)), b);
        for (int i = 0; i < parts.size(); i++) {
            Existing n = parts.get(i) instanceof CablePart ? blocks.apply(at.get(i)) : null;
            // (a piece on a block face in a new block may still rest on a support across that face)
            if (n == null && parts.get(i) instanceof CablePart cf && cf.onBlockFace()) n = new Existing(new java.util.BitSet(4096), List.of(), List.of());
            if (n != null) {
                CablePart c = (CablePart) parts.get(i);
                BlockPos here = at.get(i);
                int[] r = Rests.of(c, n.ground(), n.parts(), n.hostBoxes(), f -> blocks.apply(here.relative(net.minecraft.core.Direction.from3DDataValue(f))));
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
        int n = CablePart.normalAxis(c.face), along = -1;
        List<int[]> boxes = c.boxes();
        int[] q = c.points;
        for (int i = 0; i < boxes.size(); i++) {   // (the axis its segment runs along over the pad)
            int[] b = boxes.get(i);
            boolean over = true;
            for (int a = 0; a < 3 && over; a++) if (a != n) over = b[a] <= pad[a] && pad[a + 3] <= b[a + 3];
            if (!over) continue;
            // (from the segment's points, not the box's longer side: a riser as long as the cable is wide has a square
            // box, and halving across it lost the pad where a corner's piece took a voxel: RestPropertyTest)
            for (int a = 0; a < 3; a++) if (q[3 * i + a] != q[3 * i + 3 + a]) along = a;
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
