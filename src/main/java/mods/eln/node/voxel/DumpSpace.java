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
        return new DumpSpace(o.get(0).getAsLong(), o.get(1).getAsLong(), o.get(2).getAsLong(), d.get(0).getAsInt(), d.get(1).getAsInt(),
            d.get(2).getAsInt(), bits(dir.resolve(files.get("solid").getAsString())), bits(dir.resolve(files.get("blocked").getAsString())));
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

    @Override
    public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
        calls++;
        int[] c = clip(x0, y0, z0, x1, y1, z1);
        if (c == null) return false;
        for (int x = c[0]; x < c[3]; x++)
            for (int y = c[1]; y < c[4]; y++) {
                int base = index(x, y, 0), i = blocked.nextSetBit(base + c[2]);
                if (i >= 0 && i < base + c[5]) return true;
            }
        return false;
    }

    @Override
    public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
        calls++;
        int[] c = clip(x0, y0, z0, x1, y1, z1);
        if (c == null || c[6] != 0) return false;
        for (int x = c[0]; x < c[3]; x++)
            for (int y = c[1]; y < c[4]; y++) {
                int base = index(x, y, 0);
                if (solid.nextClearBit(base + c[2]) < base + c[5]) return false;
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
