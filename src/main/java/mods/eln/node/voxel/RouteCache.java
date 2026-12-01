package mods.eln.node.voxel;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import java.util.HashMap;
import java.util.Map;

/**
 * The surface router's world answers, memoised per lattice point, face and direction: whether a step is supported,
 * whether it is in the way on a support or in the air, whether a wall stands beyond, whether the support goes on,
 * whether a knuckle fits (Router's predicates, one bit pair each), for the route preview: one per placement (KitPreview: from the first click to the route's end or cancel, Baughn 2026-11-30), carried across
 * preview jobs as the snapshot is refreshed: observe() drops what lies near blocks that changed between snapshots.
 * Answers are those of the world without the route's joins; SurfaceRouter asks the route's own space near its joins.
 * A route without a placement's cache asks its space directly: a lookup costs about what a snapshot's query does, so
 * the cache pays only across a placement's many previews.
 * Not thread-safe: the preview's one worker uses a placement's cache.
 */
final class RouteCache {
    /** What a cable's queries depend on besides the world. */
    private record Shape(int width, int height, int lattice, int clearance) {
    }

    private final Map<Shape, Memo> memos = new HashMap<>();
    /** The snapshot the answers are of (null: none observed yet, or a cache for one route). */
    private Object seen;
    /**
     * Where answers may be kept (world voxels, [x0, x1) etc.): the seen snapshot's box shrunk by REACH, so no query kept
     * reaches past it (a block outside a snapshot reads as not loaded: in the way, not solid, which the world may not
     * be); null: anywhere (a view of the whole world). Changed with each snapshot of another box (covEpoch).
     */
    long[] cov;
    long covEpoch;
    /** How far (voxels) a predicate's queries reach from their point: a cable's box and clearance, the face beyond, the
     *  air allowance ahead (Router: solidBeyond, headFor), with room to spare. */
    static final int REACH = 16 * 3;

    /** May an answer at point p be kept (inside cov)? */
    boolean covers(long[] p) {
        return cov == null || p[0] >= cov[0] && p[0] < cov[3] && p[1] >= cov[1] && p[1] < cov[4] && p[2] >= cov[2] && p[2] < cov[5];
    }
    /** Space queries made to fill it, and answers found (lab counters). */
    long misses, hits;

    /** The memo for this kind's shape, its offsets counted from origin (world voxels) the first time. */
    Memo memo(RouteKind kind, long[] origin) {
        return memos.computeIfAbsent(new Shape(kind.width(), kind.height(), kind.lattice(), kind.clearance()), s -> new Memo(this, origin, s.lattice));
    }

    /**
     * The world is now read through view: if it is another snapshot than the last one, forget every answer within a
     * block of a block that differs between the two (state, loaded, or a voxel block's used voxels and boxes). A view
     * that isn't a snapshot forgets everything. Blocks outside the old snapshot need nothing: the router never asked
     * there (a snapshot reaches past every search box it serves).
     */
    void observe(RouteView view) {
        if (view == seen) return;
        long[] box = null;
        if (view instanceof RouteView.Snapshot b) {
            box = b.voxelBox();
            for (int i = 0; i < 3; i++) {
                box[i] += REACH;
                box[i + 3] -= REACH;
            }
        }
        LongSet dirty = seen == null ? new LongOpenHashSet() : seen instanceof RouteView.Snapshot a && view instanceof RouteView.Snapshot b
            ? RouteView.Snapshot.changed(a, b) : null;
        observe(view, box, dirty);
    }

    /**
     * ... the world is now read through view (a token: what was seen last), answers may be kept inside box (null:
     * anywhere), and these blocks changed since the last (null: anything may have): forget the answers within a block
     * of a changed block, and those outside the new box (no change there would be seen). Answers inside the new box but
     * outside the old one were never kept.
     */
    void observe(Object view, long[] box, LongSet dirty) {
        if (view == seen) return;
        if (dirty == null) {
            // (a fresh memo per shape: live searches keep the old one, its answers cleared; it goes when they do)
            for (Memo m : memos.values()) m.clear();
            memos.clear();
            lastDirty = null;
            epoch++;
        } else if (!dirty.isEmpty()) {
            forget(dirty);
            lastDirty = dirty;
            epoch++;
        }
        if (!java.util.Arrays.equals(box, cov)) {
            if (box != null) for (Memo m : memos.values()) m.forgetOutside(box);
            cov = box;
            covEpoch++;
        }
        compact();
        seen = view;
    }

    /** Counts the world's changes seen (observe), with the last change's blocks (null: everything): a placement's search
     *  starts again when a change it missed or one inside its box comes (SurfaceRouter.Placement). */
    long epoch;
    LongSet lastDirty;

    /** A memo mostly of forgotten slots (they are never handed out again) is dropped for a fresh one, its answers
     *  cleared for the searches still holding it: a placement's cache stays bounded however much it forgets. */
    private void compact() {
        memos.values().removeIf(m -> {
            if (m.used < 1 << 16 || m.slots.size() * 4 >= m.used) return false;
            m.clear();
            return true;
        });
    }

    /** Forget the answers at points within a block of these blocks (BlockPos.asLong). */
    void forget(LongSet blocks) {
        LongSet near = new LongOpenHashSet();
        for (long b : blocks) {
            int x = net.minecraft.core.BlockPos.getX(b), y = net.minecraft.core.BlockPos.getY(b), z = net.minecraft.core.BlockPos.getZ(b);
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) near.add(net.minecraft.core.BlockPos.asLong(x + dx, y + dy, z + dz));
        }
        for (Memo m : memos.values()) m.forget(near);
    }

    /**
     * One shape's answers: a slot per lattice point found through its key (lattice offsets from the origin, 16 bits
     * each); per slot and face two longs, bit 6p + d known and its answer, for predicate p toward d.
     */
    static final class Memo {
        final RouteCache owner;
        final long ox, oy, oz;
        final int lattice;
        final Long2IntOpenHashMap slots = new Long2IntOpenHashMap(1 << 12);
        long[] bits = new long[14 << 10];
        int used;

        Memo(RouteCache owner, long[] origin, int lattice) {
            this.owner = owner;
            this.lattice = lattice;
            ox = Math.floorDiv(origin[0], lattice) * lattice;
            oy = Math.floorDiv(origin[1], lattice) * lattice;
            oz = Math.floorDiv(origin[2], lattice) * lattice;
            slots.defaultReturnValue(-1);
        }

        /** The key of point p, or -1 if p lies off the lattice or too far from the origin. */
        long key(long[] p) {
            long dx = p[0] - ox, dy = p[1] - oy, dz = p[2] - oz;
            if (lattice == 2) {
                if (((dx | dy | dz) & 1) != 0) return -1;
                dx = (dx >> 1) + 32768;
                dy = (dy >> 1) + 32768;
                dz = (dz >> 1) + 32768;
            } else {
                if (dx % lattice != 0 || dy % lattice != 0 || dz % lattice != 0) return -1;
                dx = dx / lattice + 32768;
                dy = dy / lattice + 32768;
                dz = dz / lattice + 32768;
            }
            if ((dx | dy | dz) < 0 || dx > 65535 || dy > 65535 || dz > 65535) return -1;
            return (dx << 16 | dy) << 16 | dz;
        }

        /** The slot of a point's key (its answers: 14 longs from 14 x slot in bits, known and answers for each face,
         *  attach + 1), made if new. */
        int slot(long key) {
            int s = slots.get(key);
            if (s >= 0) return s;
            if (14 * used + 14 > bits.length) bits = java.util.Arrays.copyOf(bits, bits.length * 2);
            java.util.Arrays.fill(bits, 14 * used, 14 * used + 14, 0);
            slots.put(key, used);
            return used++;
        }

        // (a forgotten slot's answers are cleared, not just its key: a live search keeps slots it found at hand, World's
        // and Leg's tables, and must find them unknown; slots are never handed out again)

        void forget(LongSet near) {
            for (ObjectIterator<Long2IntOpenHashMap.Entry> it = slots.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
                Long2IntOpenHashMap.Entry e = it.next();
                long v = e.getLongKey();
                long x = ox + ((v >>> 32 & 0xFFFF) - 32768) * lattice, y = oy + ((v >>> 16 & 0xFFFF) - 32768) * lattice, z = oz + ((v & 0xFFFF) - 32768) * lattice;
                if (near.contains(net.minecraft.core.BlockPos.asLong((int) Math.floorDiv(x, 16), (int) Math.floorDiv(y, 16), (int) Math.floorDiv(z, 16)))) {
                    java.util.Arrays.fill(bits, 14 * e.getIntValue(), 14 * e.getIntValue() + 14, 0);
                    it.remove();
                }
            }
        }

        /** Forget the answers at points outside box (world voxels, [x0, x1) etc.). */
        void forgetOutside(long[] box) {
            for (ObjectIterator<Long2IntOpenHashMap.Entry> it = slots.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
                Long2IntOpenHashMap.Entry e = it.next();
                long v = e.getLongKey();
                long x = ox + ((v >>> 32 & 0xFFFF) - 32768) * lattice, y = oy + ((v >>> 16 & 0xFFFF) - 32768) * lattice, z = oz + ((v & 0xFFFF) - 32768) * lattice;
                if (x < box[0] || x >= box[3] || y < box[1] || y >= box[4] || z < box[2] || z >= box[5]) {
                    java.util.Arrays.fill(bits, 14 * e.getIntValue(), 14 * e.getIntValue() + 14, 0);
                    it.remove();
                }
            }
        }

        /** Forget every answer. */
        void clear() {
            slots.clear();
            java.util.Arrays.fill(bits, 0, 14 * used, 0);
        }
    }
}
