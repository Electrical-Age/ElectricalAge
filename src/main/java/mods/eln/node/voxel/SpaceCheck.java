package mods.eln.node.voxel;

import java.util.BitSet;

/**
 * The cable router's view of a box of blocks voxel by voxel, to compare two views of it (router study G2): the client's
 * route view, built from what voxel blocks publish, against the server's snapshot. Per voxel the answers the router
 * asks (CableRouter.Space solid, blocked, hard, wires, bare, ground, support), each over the unit voxel box; a block answered whole where the
 * whole-block answer settles it (nothing blocked, no wires, all solid), as VoxelDump does.
 */
public final class SpaceCheck {
    private SpaceCheck() {
    }

    /** Answers per voxel (block()). */
    static final int Q = 7;

    /** The answers for block (bx, by, bz): bit Q * voxel + q (q: 0 solid, 1 blocked, 2 hard, 3 wires, 4 bare, 5 ground, 6 support). */
    public static BitSet block(CableRouter.Space s, int bx, int by, int bz) {
        BitSet out = new BitSet(Q * 4096);
        long vx = bx * 16L, vy = by * 16L, vz = bz * 16L;
        boolean allSolid = s.solid(vx, vy, vz, vx + 16, vy + 16, vz + 16);
        boolean anyBlocked = s.blocked(vx, vy, vz, vx + 16, vy + 16, vz + 16);
        boolean anyHard = s.hard(vx, vy, vz, vx + 16, vy + 16, vz + 16);
        boolean anyWires = s.wires(vx, vy, vz, vx + 16, vy + 16, vz + 16);
        for (int x = 0; x < 16; x++)
            for (int y = 0; y < 16; y++)
                for (int z = 0; z < 16; z++) {
                    long wx = vx + x, wy = vy + y, wz = vz + z;
                    int i = Q * VoxelNode.voxel(x, y, z);
                    if (allSolid || s.solid(wx, wy, wz, wx + 1, wy + 1, wz + 1)) out.set(i);
                    if (anyBlocked && s.blocked(wx, wy, wz, wx + 1, wy + 1, wz + 1)) out.set(i + 1);
                    if (anyHard && s.hard(wx, wy, wz, wx + 1, wy + 1, wz + 1)) out.set(i + 2);
                    if (anyWires && s.wires(wx, wy, wz, wx + 1, wy + 1, wz + 1)) out.set(i + 3);
                    if (anyBlocked && s.bare(wx, wy, wz, wx + 1, wy + 1, wz + 1)) out.set(i + 4);
                    if (allSolid || s.ground(wx, wy, wz, wx + 1, wy + 1, wz + 1)) out.set(i + 5);
                    if (anyBlocked && s.support(wx, wy, wz, wx + 1, wy + 1, wz + 1)) out.set(i + 6);
                }
        return out;
    }

    /** A hash of block()'s answers (the same on client and server for the same view). */
    public static long hash(BitSet bits) {
        long h = 0xcbf29ce484222325L;
        for (long w : bits.toLongArray()) {
            h ^= w;
            h *= 0x100000001b3L;
            h ^= h >>> 29;
        }
        return h;
    }

    /** The per-block hashes of the box [b0, b1] (block coordinates, inclusive), x then y then z, and their hash last. */
    public static long[] fingerprint(CableRouter.Space s, int x0, int y0, int z0, int x1, int y1, int z1) {
        int n = (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        long[] out = new long[n + 1];
        long all = 17;
        int k = 0;
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++) {
                    out[k] = hash(block(s, x, y, z));
                    all = all * 31 + out[k++];
                }
        out[n] = all;
        return out;
    }

    /** Where two views of the box differ: null if nowhere, else the first few voxels and how (a's answers, then b's). */
    public static String compare(CableRouter.Space a, CableRouter.Space b, int x0, int y0, int z0, int x1, int y1, int z1) {
        StringBuilder out = new StringBuilder();
        int blocks = 0, voxels = 0;
        String[] q = {"solid", "blocked", "hard", "wires", "bare", "ground", "support"};
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++) {
                    BitSet p = block(a, x, y, z), r = block(b, x, y, z);
                    if (p.equals(r)) continue;
                    blocks++;
                    BitSet d = (BitSet) p.clone();
                    d.xor(r);
                    voxels += d.cardinality();
                    if (out.length() > 600) continue;
                    int i = d.nextSetBit(0), v = i / Q;
                    out.append("block ").append(x).append(',').append(y).append(',').append(z).append(" voxel ").append(v >> 8).append(',')
                        .append(v >> 4 & 15).append(',').append(v & 15).append(' ').append(q[i % Q]).append(' ').append(p.get(i)).append(" vs ")
                        .append(r.get(i)).append(" (").append(d.cardinality()).append(" answers differ there); ");
                }
        return blocks == 0 ? null : blocks + " blocks, " + voxels + " answers differ: " + out;
    }

    /** Lab check (`/elnc spacecheck`, `/elnlab spacecheck`): the fingerprint of the blocks within r of (x, y, z) through
     *  a snapshot of the level (client or server), written per block to dir/name.csv; returns the overall hash (hex). */
    public static String fingerprintAround(net.minecraft.world.level.Level level, int x, int y, int z, int r, java.nio.file.Path dir, String name)
        throws java.io.IOException {
        RouteView view = RouteView.snapshot(level, x - r - 1, y - r - 1, z - r - 1, x + r + 1, y + r + 1, z + r + 1);
        long[] f = fingerprint(CablePlacer.space(view), x - r, y - r, z - r, x + r, y + r, z + r);
        java.nio.file.Files.createDirectories(dir);
        try (java.io.Writer w = java.nio.file.Files.newBufferedWriter(dir.resolve(name + ".csv"))) {
            w.write("dx,dy,dz,block,hash\n");
            int k = 0;
            for (int i = -r; i <= r; i++)
                for (int j = -r; j <= r; j++)
                    for (int l = -r; l <= r; l++) {
                        var st = view.state(new net.minecraft.core.BlockPos(x + i, y + j, z + l));
                        w.write(i + "," + j + "," + l + "," + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()) + ","
                            + Long.toHexString(f[k++]) + "\n");
                    }
        }
        return Long.toHexString(f[f.length - 1]);
    }
}
