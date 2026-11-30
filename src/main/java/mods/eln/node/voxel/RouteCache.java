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
    private RouteView seen;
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
        if (seen instanceof RouteView.Snapshot a && view instanceof RouteView.Snapshot b) {
            LongSet dirty = RouteView.Snapshot.changed(a, b);
            if (!dirty.isEmpty()) forget(dirty);
        } else if (seen != null) {
            for (Memo m : memos.values()) {
                m.slots.clear();
                m.used = 0;
            }
        }
        seen = view;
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
     * One shape's answers: a slot per (lattice point, face) found through its key (lattice offsets from the origin, 16
     * bits each, and attach + 1); per slot two longs, bit 6p + d known and its answer, for predicate p toward d.
     */
    static final class Memo {
        final RouteCache owner;
        final long ox, oy, oz;
        final int lattice;
        final Long2IntOpenHashMap slots = new Long2IntOpenHashMap(1 << 12);
        long[] bits = new long[1 << 13];
        int used;

        Memo(RouteCache owner, long[] origin, int lattice) {
            this.owner = owner;
            this.lattice = lattice;
            ox = Math.floorDiv(origin[0], lattice) * lattice;
            oy = Math.floorDiv(origin[1], lattice) * lattice;
            oz = Math.floorDiv(origin[2], lattice) * lattice;
            slots.defaultReturnValue(-1);
        }

        /** The key of (p, attach), or -1 if p lies off the lattice or too far from the origin. */
        long key(long[] p, int attach) {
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
            return (((dx << 16 | dy) << 16 | dz) << 3) | (attach + 1);
        }

        /** The slot of a key (2 longs at 2 x slot in bits), made if new. */
        int slot(long key) {
            int s = slots.get(key);
            if (s >= 0) return s;
            if (2 * used + 2 > bits.length) bits = java.util.Arrays.copyOf(bits, bits.length * 2);
            bits[2 * used] = 0;
            bits[2 * used + 1] = 0;
            slots.put(key, used);
            return used++;
        }

        void forget(LongSet near) {
            for (ObjectIterator<Long2IntOpenHashMap.Entry> it = slots.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
                long k = it.next().getLongKey();
                long v = k >>> 3;
                long x = ox + ((v >>> 32 & 0xFFFF) - 32768) * lattice, y = oy + ((v >>> 16 & 0xFFFF) - 32768) * lattice, z = oz + ((v & 0xFFFF) - 32768) * lattice;
                if (near.contains(net.minecraft.core.BlockPos.asLong((int) Math.floorDiv(x, 16), (int) Math.floorDiv(y, 16), (int) Math.floorDiv(z, 16))))
                    it.remove();
            }
        }
    }
}
