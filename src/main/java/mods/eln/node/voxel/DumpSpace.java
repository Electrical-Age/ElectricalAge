package mods.eln.node.voxel;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.zip.GZIPInputStream;

/**
 * The cable router's world read from a voxel dump (`/elnlab voxeldump`, gametest/VoxelDump; format in
 * tools/routelab/README.md): one bit per world voxel for solid and one for blocked, in a box. Both of
 * CablePlacer.space's predicates are per voxel (solid: every voxel of the box; blocked: any voxel), so a box's answer
 * from the bits is the live one. Outside the dump: air with no support (blocked false, solid false); `outside` counts
 * the queries that reached past it, so a run can show it never did. Not thread-safe (the counters).
 */
public final class DumpSpace implements CableRouter.Space {
    /** The dump's lowest voxel (world voxels) and its size in voxels. */
    public final long ox, oy, oz;
    public final int nx, ny, nz;
    private final BitSet solid, blocked;
    /** Hard and wire voxels (CableRouter.Space.hard, wires), or null in a dump from before them (then: blocked). */
    private BitSet hard, wires;
    /** Blocked voxels that aren't a cable piece's (CableRouter.Space.bare; a version 3 dump's), or null. */
    private BitSet bare;
    /** Supports' ground (CableRouter.Space.ground: Rests; a version 3 dump's), or null; used only while Rests.enabled. */
    private BitSet ground;
    /** Queries answered, and those whose box reached outside the dump. */
    public long calls, outside;

    public DumpSpace(long ox, long oy, long oz, int nx, int ny, int nz, BitSet solid, BitSet blocked) {
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        this.nx = nx;
        this.ny = ny;
        this.nz = nz;
        this.solid = solid;
        this.blocked = blocked;
    }

    /** Give it hard and wire voxels (a version 2 dump's), same indexing. */
    public DumpSpace withHardWires(BitSet hard, BitSet wires) {
        this.hard = hard;
        this.wires = wires;
        return this;
    }

    /** Give it bare and ground voxels (a version 3 dump's), same indexing. */
    public DumpSpace withBareGround(BitSet bare, BitSet ground) {
        this.bare = bare;
        this.ground = ground;
        return this;
    }

    /** The bit index of a voxel (dump-relative): x major, then y, then z (numpy shape (nx, ny, nz), C order). */
    public int index(int x, int y, int z) {
        return (x * ny + y) * nz + z;
    }

    /** Load NAME.json and its bitmaps from the same directory. */
    public static DumpSpace load(Path header) throws IOException {
        JsonObject h = JsonParser.parseString(Files.readString(header)).getAsJsonObject();
        var o = h.getAsJsonArray("origin_voxels");
        var d = h.getAsJsonArray("dims_voxels");
        var files = h.getAsJsonObject("files");
        Path dir = header.getParent();
        DumpSpace ds = new DumpSpace(o.get(0).getAsLong(), o.get(1).getAsLong(), o.get(2).getAsLong(), d.get(0).getAsInt(), d.get(1).getAsInt(),
            d.get(2).getAsInt(), bits(dir.resolve(files.get("solid").getAsString())), bits(dir.resolve(files.get("blocked").getAsString())));
        if (files.has("hard")) ds.hard = bits(dir.resolve(files.get("hard").getAsString()));
        if (files.has("wires")) ds.wires = bits(dir.resolve(files.get("wires").getAsString()));
        if (files.has("bare")) ds.bare = bits(dir.resolve(files.get("bare").getAsString()));
        if (files.has("ground")) ds.ground = bits(dir.resolve(files.get("ground").getAsString()));
        return ds;
    }

    private static BitSet bits(Path p) throws IOException {
        try (InputStream in = new GZIPInputStream(Files.newInputStream(p))) {
            return BitSet.valueOf(in.readAllBytes());
        }
    }

    /** The dump's box in world voxels, {x0, y0, z0, x1, y1, z1} (exclusive upper). */
    public long[] box() {
        return new long[]{ox, oy, oz, ox + nx, oy + ny, oz + nz};
    }

    private final java.util.Map<Long, Boolean> blockBlocked = new java.util.HashMap<>();

    @Override
    public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
        if (x1 - x0 == 16 && y1 - y0 == 16 && z1 - z0 == 16 && Math.floorMod(x0, 16) == 0 && Math.floorMod(y0, 16) == 0 && Math.floorMod(z0, 16) == 0) {
            long k = net.minecraft.core.BlockPos.asLong((int) (x0 >> 4), (int) (y0 >> 4), (int) (z0 >> 4));
            Boolean b = blockBlocked.get(k);
            if (b == null) blockBlocked.put(k, b = blockedBox(x0, y0, z0, x1, y1, z1));
            return b;
        }
        return blockedBox(x0, y0, z0, x1, y1, z1);
    }

    private boolean blockedBox(long x0, long y0, long z0, long x1, long y1, long z1) {
        calls++;
        int[] c = clip(x0, y0, z0, x1, y1, z1);
        if (c == null) return false;
        // (bit by bit: nextSetBit scans on past the box, far in open air)
        for (int x = c[0]; x < c[3]; x++)
            for (int y = c[1]; y < c[4]; y++) {
                int base = index(x, y, 0);
                for (int i = base + c[2]; i < base + c[5]; i++) if (blocked.get(i)) return true;
            }
        return false;
    }

    @Override
    public boolean filled(long x0, long y0, long z0, long x1, long y1, long z1) {
        int[] c = clip(x0, y0, z0, x1, y1, z1);
        if (c == null || c[6] == 1) return false;   // (outside the dump: free)
        for (int x = c[0]; x < c[3]; x++)
            for (int y = c[1]; y < c[4]; y++) {
                int base = index(x, y, 0);
                if (blocked.nextClearBit(base + c[2]) < base + c[5]) return false;
            }
        return true;
    }

    @Override
    public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
        return hard == null ? blocked(x0, y0, z0, x1, y1, z1) : any(hard, x0, y0, z0, x1, y1, z1);
    }

    /** Every voxel solid or a support's ground (a version 3 dump's bitmap, while Rests.enabled); else solid. */
    @Override
    public boolean ground(long x0, long y0, long z0, long x1, long y1, long z1) {
        if (ground == null || !Rests.enabled || solid(x0, y0, z0, x1, y1, z1)) return solid(x0, y0, z0, x1, y1, z1);
        int[] c = clip(x0, y0, z0, x1, y1, z1);
        if (c == null || c[6] == 1) return false;
        for (int x = c[0]; x < c[3]; x++)
            for (int y = c[1]; y < c[4]; y++)
                for (int z = c[2]; z < c[5]; z++) {
                    int i = index(x, y, z);
                    if (!ground.get(i) && !solid(ox + x, oy + y, oz + z, ox + x + 1, oy + y + 1, oz + z + 1)) return false;
                }
        return true;
    }

    /** A support's own voxel in the box: a version 3 dump's ground that is in the way (a support's voxels; pads, its other
     *  in-the-way ground, never lie in a dump taken with rests off), while Rests.enabled. */
    @Override
    public boolean support(long x0, long y0, long z0, long x1, long y1, long z1) {
        if (ground == null || !Rests.enabled) return false;
        int[] c = clip(x0, y0, z0, x1, y1, z1);
        if (c == null) return false;
        for (int x = c[0]; x < c[3]; x++)
            for (int y = c[1]; y < c[4]; y++) {
                int base = index(x, y, 0);
                for (int i = base + c[2]; i < base + c[5]; i++) if (ground.get(i) && blocked.get(i)) return true;
            }
        return false;
    }

    /** Blocked by something that isn't a cable piece: a version 3 dump's own bitmap; before it, blocked voxels that
     *  aren't wires (wires: cables and pin contacts, which are rarely in the way of anything else). */
    @Override
    public boolean bare(long x0, long y0, long z0, long x1, long y1, long z1) {
        if (bare != null) return any(bare, x0, y0, z0, x1, y1, z1);
        if (wires == null) return blocked(x0, y0, z0, x1, y1, z1);
        calls++;
        int[] c = clip(x0, y0, z0, x1, y1, z1);
        if (c == null) return false;
        for (int x = c[0]; x < c[3]; x++)
            for (int y = c[1]; y < c[4]; y++) {
                int base = index(x, y, 0);
                for (int i = base + c[2]; i < base + c[5]; i++) if (blocked.get(i) && !wires.get(i)) return true;
            }
        return false;
    }

    @Override
    public boolean wires(long x0, long y0, long z0, long x1, long y1, long z1) {
        return wires == null ? blocked(x0, y0, z0, x1, y1, z1) : any(wires, x0, y0, z0, x1, y1, z1);
    }

    private boolean any(BitSet bits, long x0, long y0, long z0, long x1, long y1, long z1) {
        calls++;
        int[] c = clip(x0, y0, z0, x1, y1, z1);
        if (c == null) return false;
        // (bit by bit: these maps are sparse, and nextSetBit would scan on far past the box)
        for (int x = c[0]; x < c[3]; x++)
            for (int y = c[1]; y < c[4]; y++) {
                int base = index(x, y, 0);
                for (int i = base + c[2]; i < base + c[5]; i++) if (bits.get(i)) return true;
            }
        return false;
    }

    /** Whole-block solid and blocked answers, kept (the router's block-level heuristic asks every block of a box; the
     *  game's Space answers a full block at once, this one voxel row by voxel row). */
    private final java.util.Map<Long, Boolean> blockSolid = new java.util.HashMap<>();

    @Override
    public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
        if (x1 - x0 == 16 && y1 - y0 == 16 && z1 - z0 == 16 && Math.floorMod(x0, 16) == 0 && Math.floorMod(y0, 16) == 0 && Math.floorMod(z0, 16) == 0) {
            long k = net.minecraft.core.BlockPos.asLong((int) (x0 >> 4), (int) (y0 >> 4), (int) (z0 >> 4));
            Boolean b = blockSolid.get(k);
            if (b == null) blockSolid.put(k, b = solidBox(x0, y0, z0, x1, y1, z1));
            return b;
        }
        return solidBox(x0, y0, z0, x1, y1, z1);
    }

    private boolean solidBox(long x0, long y0, long z0, long x1, long y1, long z1) {
        calls++;
        int[] c = clip(x0, y0, z0, x1, y1, z1);
        if (c == null || c[6] != 0) return false;
        for (int x = c[0]; x < c[3]; x++)
            for (int y = c[1]; y < c[4]; y++) {
                int base = index(x, y, 0);
                for (int i = base + c[2]; i < base + c[5]; i++) if (!solid.get(i)) return false;
            }
        return true;
    }

    /** One voxel's bits (dump-relative), for checks. */
    public boolean solidAt(int x, int y, int z) {
        return solid.get(index(x, y, z));
    }

    public boolean blockedAt(int x, int y, int z) {
        return blocked.get(index(x, y, z));
    }

    /** The box clipped to the dump (dump-relative, exclusive upper), and [6] 1 if it reached outside; null if wholly outside. */
    private int[] clip(long x0, long y0, long z0, long x1, long y1, long z1) {
        long ax = Math.max(x0, ox), ay = Math.max(y0, oy), az = Math.max(z0, oz);
        long bx = Math.min(x1, ox + nx), by = Math.min(y1, oy + ny), bz = Math.min(z1, oz + nz);
        boolean out = ax != x0 || ay != y0 || az != z0 || bx != x1 || by != y1 || bz != z1;
        if (out) outside++;
        if (ax >= bx || ay >= by || az >= bz) return null;
        return new int[]{(int) (ax - ox), (int) (ay - oy), (int) (az - oz), (int) (bx - ox), (int) (by - oy), (int) (bz - oz), out ? 1 : 0};
    }
}
