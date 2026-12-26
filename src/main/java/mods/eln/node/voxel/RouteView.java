package mods.eln.node.voxel;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the cable and pipe routers read of the world, per block: loaded or not, the block state, and for a voxel node
 * block its used voxels (or its parts' boxes) and the boxes left of its host block. Live (the level, server thread) or a
 * snapshot of a box of blocks, taken on the server thread and read on the route-preview thread (Baughn: the preview was
 * slow; the router ran on the server thread for every change of aim).
 */
public interface RouteView {
    /** The world as the router sees it: solid blocks and other devices are in the way, and so are used voxels of
     *  voxel nodes; air, replaceable blocks and liquids are free. */
    static PipeRouter.Space obstacles(Level level) {
        return obstacles(RouteView.live(level));
    }

    /** What the router makes of a block state: the one place every reading of the world (obstacles, hard, filled,
     *  CablePlacer.solid, a snapshot's change test) takes it from. */
    enum Kind {
        /** Air, replaceable, a liquid: nothing in the way. */
        FREE,
        /** A stair, slab, fence (Mimic.allowed): its own voxels in the way, solid there. */
        MIMIC,
        /** A voxel block: its used voxels in the way (its parts not hard), what is left of the block it imitates solid. */
        VOXEL,
        /** Another node (a machine, a six-node device): in the way whole, not solid. */
        NODE,
        /** A full block: in the way whole, solid. */
        FULL,
        /** Any other block: in the way whole, not solid. */
        PARTIAL;

        private static final Map<BlockState, Kind> KINDS = java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());
    }

    /** The router's kind of a state (its full-block test as a snapshot reads it: EmptyBlockGetter). */
    static Kind kind(BlockState s) {
        Kind k = Kind.KINDS.get(s);
        if (k == null) Kind.KINDS.put(s, k = computeKind(s));
        return k;
    }

    private static Kind computeKind(BlockState s) {
        if (s.isAir() || s.canBeReplaced() || s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) return Kind.FREE;
        if (Mimic.allowed(s)) return Kind.MIMIC;
        if (s.getBlock() instanceof VoxelNodeBlock) return Kind.VOXEL;
        if (s.getBlock() instanceof mods.eln.node.NodeBlock) return Kind.NODE;
        return s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) ? Kind.FULL : Kind.PARTIAL;
    }

    /** What's in the way, read through a view of the world (live, or a snapshot for the preview thread). */
    static PipeRouter.Space obstacles(RouteView view) {
        return (x0, y0, z0, x1, y1, z1) -> inWay(view, false, x0, y0, z0, x1, y1, z1);
    }

    /** In the way and not a cable piece (CableRouter.Space.bare): RouteView.obstacles with the voxel blocks' cable pieces
     *  left out. */
    static boolean bare(RouteView view, long x0, long y0, long z0, long x1, long y1, long z1) {
        return inWay(view, true, x0, y0, z0, x1, y1, z1);
    }

    /** Is anything in the way in the box: blocks, other nodes, decorative shapes' own voxels, a voxel block's used voxels
     *  (bare: but its cable pieces')? */
    private static boolean inWay(RouteView view, boolean bare, long x0, long y0, long z0, long x1, long y1, long z1) {
        for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
            for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++) {
                    BlockPos p = new BlockPos((int) bx, (int) by, (int) bz);
                    if (!view.loaded(p)) return true;
                    BlockState s = view.state(p);
                    Kind kind = kind(s);
                    if (kind == Kind.FREE) continue;
                    int lx0 = (int) (x0 - bx * 16), ly0 = (int) (y0 - by * 16), lz0 = (int) (z0 - bz * 16);
                    int lx1 = (int) (x1 - bx * 16), ly1 = (int) (y1 - by * 16), lz1 = (int) (z1 - bz * 16);
                    if (kind == Kind.MIMIC) {   // (a stair, fence, slab: only its own voxels are in the way)
                        for (int[] b : Mimic.boxes(s, view.shapes(), p))
                            if (b[0] < lx1 && lx0 < b[3] && b[1] < ly1 && ly0 < b[4] && b[2] < lz1 && lz0 < b[5]) return true;
                        continue;
                    }
                    if (kind == Kind.VOXEL) {
                        RouteView.Voxels v = view.voxels(p);
                        if (v != null) {
                            if (bare ? v.bareIn(lx0, ly0, lz0, lx1, ly1, lz1) : v.usedIn(lx0, ly0, lz0, lx1, ly1, lz1)) return true;
                            continue;
                        }
                    }
                    return true;
                }
        return false;
    }

    /** Every voxel of the box solid (CablePlacer.solid) or a voxel block's ground (CableRouter.Space.ground, Rests): per
     *  block, its voxel data read once. */
    static boolean ground(RouteView view, long x0, long y0, long z0, long x1, long y1, long z1) {
        if (CablePlacer.solid(view, x0, y0, z0, x1, y1, z1)) return true;
        for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
            for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++) {
                    BlockPos p = new BlockPos((int) bx, (int) by, (int) bz);
                    long cx0 = Math.max(x0, bx * 16), cy0 = Math.max(y0, by * 16), cz0 = Math.max(z0, bz * 16);
                    long cx1 = Math.min(x1, bx * 16 + 16), cy1 = Math.min(y1, by * 16 + 16), cz1 = Math.min(z1, bz * 16 + 16);
                    if (CablePlacer.solid(view, cx0, cy0, cz0, cx1, cy1, cz1)) continue;
                    Voxels v = view.loaded(p) && kind(view.state(p)) == Kind.VOXEL ? view.voxels(p) : null;
                    BitSet g = v == null ? null : v.ground();
                    if (g == null) return false;
                    for (long x = cx0; x < cx1; x++)
                        for (long y = cy0; y < cy1; y++)
                            for (long z = cz0; z < cz1; z++)
                                if (!g.get(VoxelNode.voxel((int) (x - bx * 16), (int) (y - by * 16), (int) (z - bz * 16)))
                                    && !CablePlacer.solid(view, x, y, z, x + 1, y + 1, z + 1)) return false;
                }
        return true;
    }

    /** Is a voxel of the box a support's own (CableRouter.Space.support, Rests.supportVoxels)? */
    static boolean support(RouteView view, long x0, long y0, long z0, long x1, long y1, long z1) {
        for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
            for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++) {
                    BlockPos p = new BlockPos((int) bx, (int) by, (int) bz);
                    Voxels v = view.loaded(p) && kind(view.state(p)) == Kind.VOXEL ? view.voxels(p) : null;
                    BitSet g = v == null ? null : v.support();
                    if (g == null || g.isEmpty()) continue;
                    for (long x = Math.max(x0, bx * 16); x < Math.min(x1, bx * 16 + 16); x++)
                        for (long y = Math.max(y0, by * 16); y < Math.min(y1, by * 16 + 16); y++)
                            for (long z = Math.max(z0, bz * 16); z < Math.min(z1, bz * 16 + 16); z++)
                                if (g.get(VoxelNode.voxel((int) (x - bx * 16), (int) (y - by * 16), (int) (z - bz * 16)))) return true;
                }
        return false;
    }

    /** In the way and no voxel block's part (CableRouter.Space.hard): RouteView.obstacles without the voxel blocks' parts
     *  (but with what is left of the blocks they imitate). */
    static boolean hard(RouteView view, long x0, long y0, long z0, long x1, long y1, long z1) {
        for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
            for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++) {
                    BlockPos p = new BlockPos((int) bx, (int) by, (int) bz);
                    if (!view.loaded(p)) return true;
                    BlockState s = view.state(p);
                    Kind kind = kind(s);
                    if (kind == Kind.FREE) continue;
                    if (kind == Kind.MIMIC) {
                        int lx0 = (int) (x0 - bx * 16), ly0 = (int) (y0 - by * 16), lz0 = (int) (z0 - bz * 16);
                        int lx1 = (int) (x1 - bx * 16), ly1 = (int) (y1 - by * 16), lz1 = (int) (z1 - bz * 16);
                        for (int[] b : Mimic.boxes(s, view.shapes(), p))
                            if (b[0] < lx1 && lx0 < b[3] && b[1] < ly1 && ly0 < b[4] && b[2] < lz1 && lz0 < b[5]) return true;
                        continue;
                    }
                    if (kind == Kind.VOXEL && view.voxels(p) != null) {
                        // (its parts: not hard; what is left of the block it imitates is, as the block was)
                        int lx0 = (int) (x0 - bx * 16), ly0 = (int) (y0 - by * 16), lz0 = (int) (z0 - bz * 16);
                        int lx1 = (int) (x1 - bx * 16), ly1 = (int) (y1 - by * 16), lz1 = (int) (z1 - bz * 16);
                        for (int[] b : view.voxels(p).hostBoxes())
                            if (b[0] < lx1 && lx0 < b[3] && b[1] < ly1 && ly0 < b[4] && b[2] < lz1 && lz0 < b[5]) return true;
                        continue;
                    }
                    return true;
                }
        return false;
    }

    /**
     * Is every voxel of the box in the way (CableRouter.Space.filled)? Per block it touches: not loaded, or a block in
     * the way whole (a machine, a full block; not a voxel block, a Mimic shape or anything free, which may leave room).
     * May say no where a closer look would say yes (it only loosens SurfaceRouter's block distances).
     */
    static boolean filled(RouteView view, long x0, long y0, long z0, long x1, long y1, long z1) {
        for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
            for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++) {
                    BlockPos p = new BlockPos((int) bx, (int) by, (int) bz);
                    if (!view.loaded(p)) continue;
                    Kind kind = kind(view.state(p));
                    if (kind == Kind.FREE || kind == Kind.MIMIC || kind == Kind.VOXEL) return false;
                }
        return true;
    }

    /** Does the box meet a voxel block's wire boxes (CableRouter.Space.wires)? Blocks one voxel round the box are looked
     *  at too: a pin's contact may lie one voxel past its block. */
    static boolean wires(RouteView view, long x0, long y0, long z0, long x1, long y1, long z1) {
        for (long bx = Math.floorDiv(x0 - 1, 16); bx <= Math.floorDiv(x1, 16); bx++)
            for (long by = Math.floorDiv(y0 - 1, 16); by <= Math.floorDiv(y1, 16); by++)
                for (long bz = Math.floorDiv(z0 - 1, 16); bz <= Math.floorDiv(z1, 16); bz++) {
                    BlockPos p = new BlockPos((int) bx, (int) by, (int) bz);
                    if (!view.loaded(p) || !(view.state(p).getBlock() instanceof VoxelNodeBlock)) continue;
                    Voxels v = view.voxels(p);
                    if (v == null) continue;
                    int lx0 = (int) (x0 - bx * 16), ly0 = (int) (y0 - by * 16), lz0 = (int) (z0 - bz * 16);
                    int lx1 = (int) (x1 - bx * 16), ly1 = (int) (y1 - by * 16), lz1 = (int) (z1 - bz * 16);
                    for (int[] b : v.wireBoxes())
                        if (b[0] < lx1 && lx0 < b[3] && b[1] < ly1 && ly0 < b[4] && b[2] < lz1 && lz0 < b[5]) return true;
                }
        return false;
    }

    /** Blocked as one space is, a FREE run resting against what it rests against in another (Space.rests). */
    static PipeRouter.Space resting(PipeRouter.Space blocked, PipeRouter.Space rest) {
        return new PipeRouter.Space() {
            @Override
            public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                return blocked.blocked(x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean rests(long x0, long y0, long z0, long x1, long y1, long z1) {
                return rest.rests(x0, y0, z0, x1, y1, z1);
            }
        };
    }

    /** The space, but free in the cube of half-side h round a junction point (a new pipe or cable may meet the old one there). */
    static PipeRouter.Space freeAround(PipeRouter.Space s, long[] p, int h) {
        return (x0, y0, z0, x1, y1, z1) -> {
            if (x0 >= p[0] - h && x1 <= p[0] + h && y0 >= p[1] - h && y1 <= p[1] + h && z0 >= p[2] - h && z1 <= p[2] + h) return false;
            // a box reaching into the cube: check only its part outside (axis by axis: enough for lattice steps)
            if (x0 < p[0] + h && x1 > p[0] - h && y0 < p[1] + h && y1 > p[1] - h && z0 < p[2] + h && z1 > p[2] - h) {
                long[][] parts = {{x0, Math.min(x1, p[0] - h)}, {Math.max(x0, p[0] + h), x1}};
                boolean b = false;
                for (long[] xr : parts) if (xr[0] < xr[1]) b |= s.blocked(xr[0], y0, z0, xr[1], y1, z1);
                long cx0 = Math.max(x0, p[0] - h), cx1 = Math.min(x1, p[0] + h);
                long[][] ys = {{y0, Math.min(y1, p[1] - h)}, {Math.max(y0, p[1] + h), y1}};
                for (long[] yr : ys) if (yr[0] < yr[1]) b |= s.blocked(cx0, yr[0], z0, cx1, yr[1], z1);
                long cy0 = Math.max(y0, p[1] - h), cy1 = Math.min(y1, p[1] + h);
                long[][] zs = {{z0, Math.min(z1, p[2] - h)}, {Math.max(z0, p[2] + h), z1}};
                for (long[] zr : zs) if (zr[0] < zr[1]) b |= s.blocked(cx0, cy0, zr[0], cx1, cy1, zr[1]);
                return b;
            }
            return s.blocked(x0, y0, z0, x1, y1, z1);
        };
    }

    /** The placement's world cache the router may use with this view (RouteCache), or none. */
    default RouteCache cache() {
        return null;
    }

    /** The view, with a placement's world cache for the router (KitPreview). */
    static RouteView cached(RouteView v, RouteCache cache) {
        return new RouteView() {
            @Override
            public boolean loaded(BlockPos p) {
                return v.loaded(p);
            }

            @Override
            public BlockState state(BlockPos p) {
                return v.state(p);
            }

            @Override
            public Voxels voxels(BlockPos p) {
                return v.voxels(p);
            }

            @Override
            public BlockGetter shapes() {
                return v.shapes();
            }

            @Override
            public List<VoxelPart> parts(BlockPos p) {
                return v.parts(p);
            }

            @Override
            public RouteCache cache() {
                return cache;
            }
        };
    }

    boolean loaded(BlockPos p);

    BlockState state(BlockPos p);

    /** The voxel node block's data at p, or null if p holds none. */
    Voxels voxels(BlockPos p);

    /** For block shapes (Mimic): the level, or nothing (a snapshot: decorative blocks' shapes follow their state). */
    BlockGetter shapes();

    /** The parts of the voxel node block at p (a copy of the list; empty if p holds none): the run a route joins (JoinRun). */
    List<VoxelPart> parts(BlockPos p);

    /**
     * The view with the voxels freed (by block: block-local, VoxelNode.voxel) taken out of the used voxels of those voxel
     * blocks: a route may pass through them (JoinRun: the old run near a join point, todo #516).
     */
    static RouteView freeing(RouteView v, Map<BlockPos, BitSet> freed) {
        return new RouteView() {
            @Override
            public boolean loaded(BlockPos p) {
                return v.loaded(p);
            }

            @Override
            public BlockState state(BlockPos p) {
                return v.state(p);
            }

            @Override
            public Voxels voxels(BlockPos p) {
                Voxels x = v.voxels(p);
                BitSet f = freed.get(p);
                if (x == null || x.used() == null || f == null) return x;
                BitSet used = (BitSet) x.used().clone();
                used.andNot(f);
                return new Voxels(used, x.partBoxes(), x.hostBoxes(), x.wireBoxes(), x.parts(), x.loose);
            }

            @Override
            public BlockGetter shapes() {
                return v.shapes();
            }

            @Override
            public List<VoxelPart> parts(BlockPos p) {
                return v.parts(p);
            }
        };
    }

    /** The view with a cable route's own earlier pieces in it (OwnLegs), its later leg's obstacles and supports. */
    static RouteView with(RouteView v, Map<BlockPos, OwnLegs.Own> own) {
        if (own.isEmpty()) return v;
        Map<BlockPos, Voxels> made = new HashMap<>();   // (each block's once: the router asks many times)
        return new RouteView() {
            @Override
            public boolean loaded(BlockPos p) {
                return v.loaded(p);
            }

            @Override
            public BlockState state(BlockPos p) {
                return own.containsKey(p) ? mods.eln.registry.ElnRegistry.VOXEL_NODE_BLOCK.get().defaultBlockState() : v.state(p);
            }

            @Override
            public Voxels voxels(BlockPos p) {
                OwnLegs.Own o = own.get(p);
                return o == null ? v.voxels(p) : made.computeIfAbsent(p, k -> added(v, k, o));
            }

            @Override
            public BlockGetter shapes() {
                return v.shapes();
            }

            @Override
            public List<VoxelPart> parts(BlockPos p) {
                return v.parts(p);
            }
        };
    }

    /** The block at p with a route's own pieces: a voxel block's data and them; else what a lay makes of the block there. */
    private static Voxels added(RouteView v, BlockPos p, OwnLegs.Own o) {
        Voxels x = kind(v.state(p)) == Kind.VOXEL ? v.voxels(p) : null;
        List<int[]> host = x != null ? x.hostBoxes() : kind(v.state(p)) == Kind.MIMIC ? Mimic.boxes(v.state(p), v.shapes(), p) : List.of();
        BitSet used = x != null && x.used() != null ? (BitSet) x.used().clone() : new BitSet(4096);
        if (x != null && x.used() == null) for (int[] b : x.partBoxes()) VoxelNode.fill(used, b);
        for (int[] b : host) VoxelNode.fill(used, b);
        used.or(o.taken());
        List<VoxelPart> parts = new java.util.ArrayList<>(x == null || x.parts() == null ? List.of() : x.parts());
        parts.addAll(o.holds());
        return new Voxels(used, List.of(), host, x == null ? List.of() : x.wireBoxes(), parts, o.loose());
    }

    /**
     * A voxel node block: used voxels if it has a node (else null), its parts' boxes if not, the host block's boxes, the
     * wire boxes (cables, pin contacts), and its parts (null: none known). From those, worked out when first asked and
     * kept: the used voxels that aren't a cable piece's or its pads (bare: what a cable keeps its clearance from), the
     * ground of its supports a cable may rest on (Rests.ground) and the supports' own voxels.
     */
    static final class Voxels {
        private final BitSet used;
        private final List<int[]> partBoxes, hostBoxes, wireBoxes;
        private final List<VoxelPart> parts;
        /** Cable pieces in the way that hold nothing (a route's own at the waypoint its next leg starts from: OwnLegs). */
        private final List<VoxelPart> loose;
        private volatile BitSet bare, ground, support;

        Voxels(BitSet used, List<int[]> partBoxes, List<int[]> hostBoxes) {
            this(used, partBoxes, hostBoxes, List.of(), null);
        }

        Voxels(BitSet used, List<int[]> partBoxes, List<int[]> hostBoxes, List<int[]> wireBoxes, List<VoxelPart> parts) {
            this(used, partBoxes, hostBoxes, wireBoxes, parts, List.of());
        }

        Voxels(BitSet used, List<int[]> partBoxes, List<int[]> hostBoxes, List<int[]> wireBoxes, List<VoxelPart> parts, List<VoxelPart> loose) {
            this.loose = loose;
            this.used = used;
            this.partBoxes = partBoxes;
            this.hostBoxes = hostBoxes;
            this.wireBoxes = wireBoxes;
            this.parts = parts;
        }

        BitSet used() {
            return used;
        }

        List<int[]> partBoxes() {
            return partBoxes;
        }

        List<int[]> hostBoxes() {
            return hostBoxes;
        }

        List<int[]> wireBoxes() {
            return wireBoxes;
        }

        List<VoxelPart> parts() {
            return parts;
        }

        /** The used voxels that aren't a cable piece's (nor its pads); null without used voxels or parts. */
        BitSet bare() {
            BitSet b = bare;
            if (b == null && used != null && parts != null) {
                b = (BitSet) used.clone();
                BitSet cable = new BitSet(4096);
                for (VoxelPart p : parts) if (p instanceof CablePart) for (int[] x : p.taken()) VoxelNode.fill(cable, x);
                for (VoxelPart p : loose) for (int[] x : p.taken()) VoxelNode.fill(cable, x);
                b.andNot(cable);
                bare = b;
            }
            return b;
        }

        /** Its supports' ground (Rests.ground); null without parts. */
        BitSet ground() {
            BitSet g = ground;
            if (g == null && parts != null) ground = g = Rests.ground(parts, used, hostBoxes);
            return g;
        }

        /** Its supports' own voxels (Rests.supportVoxels); null without parts. */
        BitSet support() {
            BitSet g = support;
            if (g == null && parts != null) support = g = Rests.supportVoxels(parts, hostBoxes);
            return g;
        }

        /** Is a voxel of the box used by something that isn't a cable piece (CableRouter.Space.bare)? */
        boolean bareIn(int x0, int y0, int z0, int x1, int y1, int z1) {
            BitSet b = bare();
            if (b == null) return usedIn(x0, y0, z0, x1, y1, z1);
            for (int x = Math.max(0, x0); x < Math.min(16, x1); x++)
                for (int y = Math.max(0, y0); y < Math.min(16, y1); y++)
                    for (int z = Math.max(0, z0); z < Math.min(16, z1); z++) if (b.get(VoxelNode.voxel(x, y, z))) return true;
            return false;
        }

        boolean usedIn(int x0, int y0, int z0, int x1, int y1, int z1) {
            if (used != null) {
                for (int x = Math.max(0, x0); x < Math.min(16, x1); x++)
                    for (int y = Math.max(0, y0); y < Math.min(16, y1); y++)
                        for (int z = Math.max(0, z0); z < Math.min(16, z1); z++) if (used.get(VoxelNode.voxel(x, y, z))) return true;
                return false;
            }
            for (int[] b : partBoxes)
                if (b[0] < x1 && x0 < b[3] && b[1] < y1 && y0 < b[4] && b[2] < z1 && z0 < b[5]) return true;
            return false;
        }
    }

    static Voxels voxelsOf(VoxelNodeEntity e) {
        if (e.getNode() instanceof VoxelNode n) return n.routeVoxels(e.hostBoxes());
        // (the client: from what the block publishes, as the server's node has it; router study G2)
        return e.clientVoxels();
    }

    static RouteView live(Level level) {
        return new RouteView() {
            @Override
            public boolean loaded(BlockPos p) {
                return level.isLoaded(p);
            }

            @Override
            public BlockState state(BlockPos p) {
                return level.getBlockState(p);
            }

            @Override
            public Voxels voxels(BlockPos p) {
                return level.getBlockEntity(p) instanceof VoxelNodeEntity e ? voxelsOf(e) : null;
            }

            @Override
            public BlockGetter shapes() {
                return level;
            }

            @Override
            public List<VoxelPart> parts(BlockPos p) {
                return level.getBlockEntity(p) instanceof VoxelNodeEntity e ? List.copyOf(e.parts()) : List.of();
            }
        };
    }

    /**
     * A copy of the blocks in [x0, x1] x [y0, y1] x [z0, z1] (block coordinates, inclusive): their states (straight from
     * the loaded chunks' sections) and the voxel node blocks' data. Outside the box, or in a chunk not loaded: not
     * loaded (in the way). Server thread.
     */
    static RouteView snapshot(Level level, int x0, int y0, int z0, int x1, int y1, int z1) {
        int nx = x1 - x0 + 1, ny = y1 - y0 + 1, nz = z1 - z0 + 1;
        BlockState[] states = new BlockState[nx * ny * nz];
        Map<Long, Voxels> voxels = new HashMap<>();
        Map<Long, List<VoxelPart>> parts = new HashMap<>();
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++)
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                if (!(level.getChunkSource().getChunkNow(cx, cz) instanceof LevelChunk chunk)) continue;
                for (int x = Math.max(x0, cx << 4); x <= Math.min(x1, (cx << 4) + 15); x++)
                    for (int z = Math.max(z0, cz << 4); z <= Math.min(z1, (cz << 4) + 15); z++)
                        for (int y = y0; y <= y1; y++) {
                            BlockState s = y < level.getMinY() || y > level.getMaxY() ? Blocks.AIR.defaultBlockState()
                                : chunk.getBlockState(new BlockPos(x, y, z));
                            states[((x - x0) * ny + (y - y0)) * nz + (z - z0)] = s;
                        }
                for (var be : chunk.getBlockEntities().values()) {
                    BlockPos p = be.getBlockPos();
                    if (be instanceof VoxelNodeEntity e && p.getX() >= x0 && p.getX() <= x1 && p.getY() >= y0 && p.getY() <= y1
                        && p.getZ() >= z0 && p.getZ() <= z1) {
                        voxels.put(p.asLong(), voxelsOf(e));
                        // (the part objects themselves, shared with the live node: what the preview thread reads of them, a
                        // cable's or pipe's tier, spec, face and points and a fitting's or junction's point, is final, and
                        // an edit replaces a part rather than changing those; joints, which change, aren't read)
                        parts.put(p.asLong(), List.copyOf(e.parts()));
                    }
                }
            }
        return new Snapshot(x0, y0, z0, nx, ny, nz, states, voxels, parts);
    }

    /**
     * Snapshots round a route's ends for its preview (a player's on the server, the client's own), the last one reused
     * while it still covers the ends with room round them and is young enough (blocks rarely change mid-aim). The box:
     * the ends' blocks with the routers' margin and 2 blocks round them (and 8 more across for the aim to wander), and
     * vertically RouteCache.REACH more, so the placement's world cache (which keeps answers a REACH inside it) covers a
     * leg's box. Not thread-safe: one owner's thread (the server's, the client's).
     */
    final class Around {
        private record Snap(RouteView view, int x0, int y0, int z0, int x1, int y1, int z1, long taken) {}

        private Snap last;
        private final int reuseTicks;

        /** reuseTicks: how long a snapshot may serve (game ticks). */
        public Around(int reuseTicks) {
            this.reuseTicks = reuseTicks;
        }

        /** The snapshot for these ends (world voxels) now; fresh: a new one whatever. */
        public RouteView take(Level level, List<long[]> ends, boolean fresh) {
            return take(level, ends, fresh, PAD);
        }

        /**
         * ... pad: room across (blocks) a new box takes round them (the client's warm-up takes a wide one). While the last
         * box still covers the ends it is kept: a snapshot past its time (or fresh) is taken again of the same box, so the
         * placement's world cache (RouteCache.cov) and its search's box stay.
         */
        public RouteView take(Level level, List<long[]> ends, boolean fresh, int pad) {
            return take(level, ends, fresh, pad, null, 0);
        }

        /** ... and a new box takes widePad round the point wide (the open leg's start, for the client's warm-up), not
         *  round every end (waypoints far apart would make it huge). */
        public RouteView take(Level level, List<long[]> ends, boolean fresh, int pad, long[] wide, int widePad) {
            int[] b = box(ends, pad);
            if (wide != null) {
                int[] w = box(List.of(wide), widePad);
                for (int i = 0; i < 3; i++) {
                    b[i] = Math.min(b[i], w[i]);
                    b[i + 3] = Math.max(b[i + 3], w[i + 3]);
                }
            }
            long now = level.getGameTime();
            int m = MARGIN_BLOCKS, up = MARGIN_BLOCKS + RouteCache.REACH / 16;
            Snap old = last;
            int[] e = box(ends, pad);   // (the ends' own box: does the last one still cover them?)
            boolean covers = old != null && old.x0 <= e[0] + pad - m && old.y0 <= e[1] + up - m && old.z0 <= e[2] + pad - m && old.x1 >= e[3] - pad + m
                && old.y1 >= e[4] - up + m && old.z1 >= e[5] - pad + m;
            if (covers && !fresh && !stale && now - old.taken >= 0 && now - old.taken < reuseTicks) return old.view;
            if (covers) b = new int[]{old.x0, old.y0, old.z0, old.x1, old.y1, old.z1};
            RouteView v = snapshot(level, b[0], b[1], b[2], b[3], b[4], b[5]);
            last = new Snap(v, b[0], b[1], b[2], b[3], b[4], b[5], now);
            stale = false;
            return v;
        }

        private boolean stale;

        /** These blocks changed (BlockPos.asLong): the last snapshot is patched with them, read again, rather than the
         *  whole box read again (a block flipping next to a route, a piston clock, comes often). */
        public void patch(Level level, it.unimi.dsi.fastutil.longs.LongSet blocks) {
            Snap old = last;
            if (old == null || !(old.view instanceof Snapshot s)) return;
            last = new Snap(s.patched(level, blocks), old.x0, old.y0, old.z0, old.x1, old.y1, old.z1, old.taken);
        }

        /** The world may have changed: the next take is a new snapshot (of the same box while it covers the ends). */
        public void stale() {
            stale = true;
        }

        /** Forget the last snapshot and its box. */
        public void clear() {
            last = null;
        }

        /** The routers' margin round a leg (blocks), with 2 to spare: pipes search further than cables. */
        static final int MARGIN_BLOCKS = Math.max(CableRouter.MARGIN, PipeRouter.MARGIN) / 16 + 2;
        /** Room across for the aim to wander without a new snapshot (blocks). */
        static final int PAD = MARGIN_BLOCKS + 8;

        /** The snapshot's box round these ends (block coordinates, inclusive). */
        public static int[] box(List<long[]> ends) {
            return box(ends, PAD);
        }

        static int[] box(List<long[]> ends, int pad) {
            return blockBox(ends, pad, MARGIN_BLOCKS + RouteCache.REACH / 16);
        }

        /** The blocks round these points (world voxels): their blocks' box with pad across and up more vertically
         *  (block coordinates, inclusive). */
        static int[] blockBox(List<long[]> points, int pad, int up) {
            long[] lo = {Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE}, hi = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
            for (long[] v : points)
                for (int k = 0; k < 3; k++) {
                    lo[k] = Math.min(lo[k], Math.floorDiv(v[k], 16));
                    hi[k] = Math.max(hi[k], Math.floorDiv(v[k], 16));
                }
            return new int[]{(int) lo[0] - pad, (int) lo[1] - up, (int) lo[2] - pad, (int) hi[0] + pad, (int) hi[1] + up, (int) hi[2] + pad};
        }
    }

    /** A copy of a box of blocks (snapshot()); immutable, read from any thread. */
    final class Snapshot implements RouteView {
        final int x0, y0, z0, nx, ny, nz;
        private final BlockState[] states;
        private final Map<Long, Voxels> voxels;
        private final Map<Long, List<VoxelPart>> parts;

        Snapshot(int x0, int y0, int z0, int nx, int ny, int nz, BlockState[] states, Map<Long, Voxels> voxels, Map<Long, List<VoxelPart>> parts) {
            this.x0 = x0;
            this.y0 = y0;
            this.z0 = z0;
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            this.states = states;
            this.voxels = voxels;
            this.parts = parts;
        }

        /** The box it covers, world voxels {x0, y0, z0, x1, y1, z1} ([x0, x1) etc.). */
        long[] voxelBox() {
            return new long[]{x0 * 16L, y0 * 16L, z0 * 16L, (x0 + nx) * 16L, (y0 + ny) * 16L, (z0 + nz) * 16L};
        }

        /** This snapshot's number (taken, or patched, later: higher); the client's preview names its answers by it. */
        final long seq = SEQ.incrementAndGet();
        private static final java.util.concurrent.atomic.AtomicLong SEQ = new java.util.concurrent.atomic.AtomicLong();

        /** A copy with these blocks (BlockPos.asLong) read again from level: their states and voxel data. */
        Snapshot patched(Level level, it.unimi.dsi.fastutil.longs.LongSet blocks) {
            BlockState[] st = states.clone();
            Map<Long, Voxels> vx = new HashMap<>(voxels);
            Map<Long, List<VoxelPart>> ps = new HashMap<>(parts);
            for (long k : blocks) {
                BlockPos p = BlockPos.of(k);
                int i = index(p);
                if (i < 0 || !level.isLoaded(p)) continue;
                st[i] = level.getBlockState(p);
                vx.remove(k);
                ps.remove(k);
                if (level.getBlockEntity(p) instanceof VoxelNodeEntity e) {
                    vx.put(k, voxelsOf(e));
                    ps.put(k, List.copyOf(e.parts()));
                }
            }
            return new Snapshot(x0, y0, z0, nx, ny, nz, st, vx, ps);
        }

        int index(BlockPos p) {
            int x = p.getX() - x0, y = p.getY() - y0, z = p.getZ() - z0;
            if (x < 0 || y < 0 || z < 0 || x >= nx || y >= ny || z >= nz) return -1;
            return (x * ny + y) * nz + z;
        }

        @Override
        public boolean loaded(BlockPos p) {
            int i = index(p);
            return i >= 0 && states[i] != null;
        }

        @Override
        public BlockState state(BlockPos p) {
            int i = index(p);
            return i < 0 || states[i] == null ? Blocks.BEDROCK.defaultBlockState() : states[i];
        }

        @Override
        public Voxels voxels(BlockPos p) {
            return voxels.get(p.asLong());
        }

        @Override
        public BlockGetter shapes() {
            return EmptyBlockGetter.INSTANCE;
        }

        @Override
        public List<VoxelPart> parts(BlockPos p) {
            return parts.getOrDefault(p.asLong(), List.of());
        }

        /**
         * The blocks (BlockPos.asLong) in both snapshots' boxes whose state, loaded or not, or voxel block data (used
         * voxels, part and host boxes) differ: what RouteCache forgets near.
         */
        static it.unimi.dsi.fastutil.longs.LongSet changed(Snapshot a, Snapshot b) {
            it.unimi.dsi.fastutil.longs.LongSet out = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
            int ax1 = a.x0 + a.nx, ay1 = a.y0 + a.ny, az1 = a.z0 + a.nz, bx1 = b.x0 + b.nx, by1 = b.y0 + b.ny, bz1 = b.z0 + b.nz;
            for (int x = Math.max(a.x0, b.x0); x < Math.min(ax1, bx1); x++)
                for (int y = Math.max(a.y0, b.y0); y < Math.min(ay1, by1); y++)
                    for (int z = Math.max(a.z0, b.z0); z < Math.min(az1, bz1); z++) {
                        BlockState sa = a.states[((x - a.x0) * a.ny + (y - a.y0)) * a.nz + (z - a.z0)];
                        BlockState sb = b.states[((x - b.x0) * b.ny + (y - b.y0)) * b.nz + (z - b.z0)];
                        if (sa != sb && (sa == null || sb == null || routerKey(sa) != routerKey(sb))) out.add(BlockPos.asLong(x, y, z));
                    }
            // voxel blocks: either side's
            java.util.Set<Long> keys = new java.util.HashSet<>(a.voxels.keySet());
            keys.addAll(b.voxels.keySet());
            for (long k : keys) {
                int x = BlockPos.getX(k), y = BlockPos.getY(k), z = BlockPos.getZ(k);
                if (x < Math.max(a.x0, b.x0) || x >= Math.min(ax1, bx1) || y < Math.max(a.y0, b.y0) || y >= Math.min(ay1, by1)
                    || z < Math.max(a.z0, b.z0) || z >= Math.min(az1, bz1)) continue;
                if (!sameVoxels(a.voxels.get(k), b.voxels.get(k))) out.add(k);
            }
            return out;
        }

        /**
         * What the router reads of a state: its kind (RouteView.kind), and a shape's boxes (a voxel block's data is
         * compared apart). Two states of one key route alike: a furnace lit, a wire powered, a crop grown change
         * nothing (they set off a placement's search again for nothing).
         */
        static Object routerKey(BlockState s) {
            return ROUTER_KEYS.computeIfAbsent(s, Snapshot::computeKey);
        }

        private static final Map<BlockState, Object> ROUTER_KEYS = java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());

        private static Object computeKey(BlockState s) {
            Kind kind = kind(s);
            if (kind != Kind.MIMIC) return kind;
            StringBuilder k = new StringBuilder("mimic");   // (a shape: its boxes too)
            for (int[] b : Mimic.boxes(s, EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) k.append(java.util.Arrays.toString(b));
            return k.toString().intern();
        }

        private static boolean sameVoxels(Voxels p, Voxels q) {
            if (p == q) return true;
            if (p == null || q == null) return false;
            // (the parts by identity: an edit replaces a part, and bare, ground and supports follow from them and used)
            return java.util.Objects.equals(p.used(), q.used()) && java.util.Objects.equals(p.parts(), q.parts()) && sameBoxes(p.partBoxes(), q.partBoxes()) && sameBoxes(p.hostBoxes(), q.hostBoxes())
                && sameBoxes(p.wireBoxes(), q.wireBoxes());
        }

        static boolean sameBoxes(List<int[]> p, List<int[]> q) {
            if (p.size() != q.size()) return false;
            for (int i = 0; i < p.size(); i++) if (!java.util.Arrays.equals(p.get(i), q.get(i))) return false;
            return true;
        }
    }
}
