package mods.eln.gametest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import mods.eln.network.BuildInfo;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.DumpSpace;
import mods.eln.node.voxel.RouteView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.GZIPOutputStream;

/**
 * `/elnlab voxeldump X0 Y0 Z0 X1 Y1 Z1 NAME`: the cable router's view of a box of blocks, written under the world's
 * eln-dumps/ for routing experiments off the server (DumpSpace in Java, tools/routelab in Python; format in
 * tools/routelab/README.md). Per voxel: solid (CableRouter.Space.solid of that voxel) and blocked (Space.blocked), read
 * through a snapshot as the route preview reads the world; per block its block id. Then checked: random boxes answered
 * from the bits against the snapshot's Space and the live level's (their answers, and the time a query takes in each, go
 * in the header; the boxes and answers in NAME.checks.csv). Server thread; a box of ~30k blocks takes some seconds.
 */
public final class VoxelDump {
    private VoxelDump() {
    }

    public static String dump(ServerLevel level, BlockPos a, BlockPos b, String name) throws IOException {
        if (!name.matches("[A-Za-z0-9_-]+")) return "bad name";
        int bx0 = Math.min(a.getX(), b.getX()), by0 = Math.min(a.getY(), b.getY()), bz0 = Math.min(a.getZ(), b.getZ());
        int bx1 = Math.max(a.getX(), b.getX()), by1 = Math.max(a.getY(), b.getY()), bz1 = Math.max(a.getZ(), b.getZ());
        int nbx = bx1 - bx0 + 1, nby = by1 - by0 + 1, nbz = bz1 - bz0 + 1;
        if ((long) nbx * nby * nbz > 120_000) return "box too big (" + (long) nbx * nby * nbz + " blocks; 120000 at most)";
        long t0 = System.nanoTime();
        for (int cx = bx0 >> 4; cx <= bx1 >> 4; cx++)
            for (int cz = bz0 >> 4; cz <= bz1 >> 4; cz++) level.getChunk(cx, cz);   // (loads it: the snapshot takes loaded chunks only)
        RouteView view = RouteView.snapshot(level, bx0, by0, bz0, bx1, by1, bz1);
        int unloaded = 0;
        for (int x = bx0; x <= bx1; x++)
            for (int y = by0; y <= by1; y++)
                for (int z = bz0; z <= bz1; z++) if (!view.loaded(new BlockPos(x, y, z))) unloaded++;
        if (unloaded > 0) return unloaded + " blocks of the box not loaded; nothing written";
        CableRouter.Space snap = CablePlacer.space(view), live = CablePlacer.space(level);
        int nx = nbx * 16, ny = nby * 16, nz = nbz * 16;
        long ox = bx0 * 16L, oy = by0 * 16L, oz = bz0 * 16L;
        BitSet solid = new BitSet(nx * ny * nz), blocked = new BitSet(nx * ny * nz), hard = new BitSet(nx * ny * nz), wires = new BitSet(nx * ny * nz);
        // (3: bare, what a cable keeps its clearance from; ground, supports' ground a cable may rest on, read with rests on)
        BitSet bare = new BitSet(nx * ny * nz), ground = new BitSet(nx * ny * nz);
        boolean restsWere = mods.eln.node.voxel.Rests.enabled;
        Map<String, Integer> palette = new LinkedHashMap<>();
        short[] blocks = new short[nbx * nby * nbz];
        List<int[]> odd = new ArrayList<>();   // (blocks neither wholly free nor wholly solid and blocked: where checks look)
        long perVoxel = 0;
        mods.eln.node.voxel.Rests.enabled = true;
        try {
        for (int i = 0; i < nbx; i++)
            for (int j = 0; j < nby; j++)
                for (int k = 0; k < nbz; k++) {
                    BlockPos p = new BlockPos(bx0 + i, by0 + j, bz0 + k);
                    BlockState s = view.state(p);
                    String id = String.valueOf(BuiltInRegistries.BLOCK.getKey(s.getBlock()));
                    blocks[(i * nby + j) * nbz + k] = (short) (int) palette.computeIfAbsent(id, q -> palette.size());
                    long vx = ox + i * 16L, vy = oy + j * 16L, vz = oz + k * 16L;
                    boolean allSolid = snap.solid(vx, vy, vz, vx + 16, vy + 16, vz + 16);
                    boolean anyBlocked = snap.blocked(vx, vy, vz, vx + 16, vy + 16, vz + 16);
                    // (a full block, not a node: solid() takes it whole and blocked() is true anywhere in it, as CablePlacer.solid and
                    // RouteView.obstacles read it)
                    if (allSolid && anyBlocked && !(s.getBlock() instanceof mods.eln.node.NodeBlock)
                        && s.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, p)) {
                        setBlock(solid, i, j, k, ny, nz);
                        setBlock(blocked, i, j, k, ny, nz);
                        setBlock(hard, i, j, k, ny, nz);
                        setBlock(bare, i, j, k, ny, nz);
                        // (wires: a pin's contact may stick into a full block's voxels from a neighbour; looked at per voxel)
                        if (snap.wires(vx, vy, vz, vx + 16, vy + 16, vz + 16))
                            for (int x = 0; x < 16; x++)
                                for (int y = 0; y < 16; y++)
                                    for (int z = 0; z < 16; z++)
                                        if (snap.wires(vx + x, vy + y, vz + z, vx + x + 1, vy + y + 1, vz + z + 1))
                                            wires.set(((i * 16 + x) * ny + j * 16 + y) * nz + k * 16 + z);
                        continue;
                    }
                    if (!anyBlocked && s.isAir() && !snap.wires(vx, vy, vz, vx + 16, vy + 16, vz + 16)) continue;   // (air: nothing, every voxel)
                    odd.add(new int[]{i, j, k});
                    for (int x = 0; x < 16; x++)
                        for (int y = 0; y < 16; y++)
                            for (int z = 0; z < 16; z++) {
                                long wx = vx + x, wy = vy + y, wz = vz + z;
                                int idx = ((i * 16 + x) * ny + j * 16 + y) * nz + k * 16 + z;
                                if (allSolid || snap.solid(wx, wy, wz, wx + 1, wy + 1, wz + 1)) solid.set(idx);
                                if (anyBlocked && snap.blocked(wx, wy, wz, wx + 1, wy + 1, wz + 1)) blocked.set(idx);
                                if (anyBlocked && snap.hard(wx, wy, wz, wx + 1, wy + 1, wz + 1)) hard.set(idx);
                                if (snap.wires(wx, wy, wz, wx + 1, wy + 1, wz + 1)) wires.set(idx);
                                if (anyBlocked && snap.bare(wx, wy, wz, wx + 1, wy + 1, wz + 1)) bare.set(idx);
                                if (!solid.get(idx) && snap.ground(wx, wy, wz, wx + 1, wy + 1, wz + 1)) ground.set(idx);
                                perVoxel++;
                            }
                }
        } finally {
            mods.eln.node.voxel.Rests.enabled = restsWere;
        }
        long tBits = System.nanoTime();
        DumpSpace dump = new DumpSpace(ox, oy, oz, nx, ny, nz, solid, blocked).withHardWires(hard, wires).withBareGround(bare, ground);

        // checks: random boxes, half round the odd blocks, answered by the bits, the snapshot and the live level
        Random rnd = new Random(name.hashCode());
        int n = 40_000, mDumpSnap = 0, mSnapLive = 0;
        List<String> examples = new ArrayList<>();
        List<long[]> boxes = new ArrayList<>(n);
        for (int c = 0; c < n; c++) {
            long[] bx = new long[6];
            int[] centre = !odd.isEmpty() && rnd.nextBoolean() ? odd.get(rnd.nextInt(odd.size())) : new int[]{rnd.nextInt(nbx), rnd.nextInt(nby), rnd.nextInt(nbz)};
            int[] size = {nx, ny, nz};
            for (int ax = 0; ax < 3; ax++) {
                int len = 1 + (rnd.nextInt(4) == 0 ? rnd.nextInt(24) : rnd.nextInt(5));
                long lo = centre[ax] * 16L + rnd.nextInt(16) - len / 2;
                lo = Math.max(0, Math.min(size[ax] - len, lo));
                bx[ax] = (ax == 0 ? ox : ax == 1 ? oy : oz) + lo;
                bx[3 + ax] = bx[ax] + len;
            }
            boxes.add(bx);
        }
        Path dir = level.getServer().getWorldPath(LevelResource.ROOT).resolve("eln-dumps");
        Files.createDirectories(dir);
        try (Writer w = Files.newBufferedWriter(dir.resolve(name + ".checks.csv"))) {
            w.write("x0,y0,z0,x1,y1,z1,solid,blocked,live_solid,live_blocked\n");
            for (int c = 0; c < n; c++) {
                long[] q = boxes.get(c);
                boolean ds = dump.solid(q[0], q[1], q[2], q[3], q[4], q[5]), db = dump.blocked(q[0], q[1], q[2], q[3], q[4], q[5]);
                boolean ss = snap.solid(q[0], q[1], q[2], q[3], q[4], q[5]), sb = snap.blocked(q[0], q[1], q[2], q[3], q[4], q[5]);
                boolean ls = live.solid(q[0], q[1], q[2], q[3], q[4], q[5]), lb = live.blocked(q[0], q[1], q[2], q[3], q[4], q[5]);
                boolean dh = dump.hard(q[0], q[1], q[2], q[3], q[4], q[5]), sh = snap.hard(q[0], q[1], q[2], q[3], q[4], q[5]);
                boolean dw = dump.wires(q[0], q[1], q[2], q[3], q[4], q[5]), sw = snap.wires(q[0], q[1], q[2], q[3], q[4], q[5]);
                if (ds != ss || db != sb || dh != sh || dw != sw) {
                    mDumpSnap++;
                    if (examples.size() < 10) examples.add("dump/snap " + java.util.Arrays.toString(q) + " " + ds + db + " vs " + ss + sb);
                }
                if (ss != ls || sb != lb) {
                    mSnapLive++;
                    if (examples.size() < 20) examples.add("snap/live " + java.util.Arrays.toString(q) + " " + ss + sb + " vs " + ls + lb);
                }
                if (c < 4000) w.write(q[0] + "," + q[1] + "," + q[2] + "," + q[3] + "," + q[4] + "," + q[5] + "," + b(ss) + "," + b(sb) + "," + b(ls) + "," + b(lb) + "\n");
            }
        }
        // the time a query takes, on small boxes round the odd blocks (router-sized), in each space
        List<long[]> small = new ArrayList<>();
        for (long[] q : boxes) if (q[3] - q[0] <= 4 && q[4] - q[1] <= 4 && q[5] - q[2] <= 4) small.add(q);
        JsonObject timing = new JsonObject();
        timing.addProperty("boxes", small.size());
        timing.addProperty("dump_ns_per_call", nsPerCall(dump, small));
        timing.addProperty("snapshot_ns_per_call", nsPerCall(snap, small));
        timing.addProperty("live_ns_per_call", nsPerCall(live, small));

        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(dir.resolve(name + ".solid.bin.gz")))) {
            o.write(packed(solid, nx * ny * nz));
        }
        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(dir.resolve(name + ".blocked.bin.gz")))) {
            o.write(packed(blocked, nx * ny * nz));
        }
        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(dir.resolve(name + ".hard.bin.gz")))) {
            o.write(packed(hard, nx * ny * nz));
        }
        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(dir.resolve(name + ".wires.bin.gz")))) {
            o.write(packed(wires, nx * ny * nz));
        }
        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(dir.resolve(name + ".bare.bin.gz")))) {
            o.write(packed(bare, nx * ny * nz));
        }
        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(dir.resolve(name + ".ground.bin.gz")))) {
            o.write(packed(ground, nx * ny * nz));
        }
        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(dir.resolve(name + ".blocks.bin.gz")))) {
            byte[] raw = new byte[blocks.length * 2];
            for (int i = 0; i < blocks.length; i++) {
                raw[2 * i] = (byte) blocks[i];
                raw[2 * i + 1] = (byte) (blocks[i] >> 8);
            }
            o.write(raw);
        }
        JsonObject h = new JsonObject();
        h.addProperty("format", "eln-voxeldump");
        h.addProperty("version", 3);   // (2: hard and wires bitmaps; 3: bare and ground)
        h.addProperty("name", name);
        h.addProperty("world", level.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().toString());
        h.addProperty("dimension", String.valueOf(level.dimension()));
        h.addProperty("commit", BuildInfo.COMMIT);
        h.addProperty("game_time", level.getGameTime());
        h.addProperty("written", java.time.Instant.now().toString());
        h.add("blocks_box", arr(bx0, by0, bz0, bx1, by1, bz1));
        h.add("origin_voxels", arr(ox, oy, oz));
        h.add("dims_voxels", arr(nx, ny, nz));
        h.add("dims_blocks", arr(nbx, nby, nbz));
        h.addProperty("encoding", "voxel bitmaps: bit i = voxel (x, y, z) dump-relative with i = (x*ny + y)*nz + z (numpy shape "
            + "(nx, ny, nz), C order); byte i>>3, bit i&7 counted from the least significant (numpy unpackbits bitorder='little'); "
            + "gzip. blocks: uint16 little-endian palette index per block, (bx*nby + by)*nbz + bz; gzip");
        h.addProperty("semantics", "solid: CablePlacer.space(snapshot).solid of that one voxel (a cable may lie on it); blocked: .blocked of it "
            + "(in a route's way); hard: .hard (in the way, no voxel block's part); wires: .wires (cables and pin contacts); bare: .bare (in the "
            + "way and no cable piece: what a cable keeps its clearance from); ground: .ground with cables resting on supports, not solid "
            + "(a support's ground, Rests). "
            + "Space.solid(box) = every voxel solid; blocked, hard, wires(box) = any voxel. Outside the dump the "
            + "lab answers air with no support (DumpSpace).");
        JsonObject files = new JsonObject();
        files.addProperty("solid", name + ".solid.bin.gz");
        files.addProperty("blocked", name + ".blocked.bin.gz");
        files.addProperty("blocks", name + ".blocks.bin.gz");
        files.addProperty("hard", name + ".hard.bin.gz");
        files.addProperty("wires", name + ".wires.bin.gz");
        files.addProperty("bare", name + ".bare.bin.gz");
        files.addProperty("ground", name + ".ground.bin.gz");
        files.addProperty("checks", name + ".checks.csv");
        h.add("files", files);
        JsonArray pal = new JsonArray();
        for (String id : palette.keySet()) pal.add(id);
        h.add("palette", pal);
        JsonObject check = new JsonObject();
        check.addProperty("boxes", n);
        check.addProperty("dump_vs_snapshot_mismatches", mDumpSnap);
        check.addProperty("snapshot_vs_live_mismatches", mSnapLive);
        JsonArray ex = new JsonArray();
        examples.forEach(ex::add);
        check.add("examples", ex);
        h.add("check", check);
        h.add("query_timing", timing);
        h.addProperty("odd_blocks", odd.size());
        h.addProperty("per_voxel_queries", perVoxel);
        h.addProperty("bits_ms", (tBits - t0) / 1_000_000);
        h.addProperty("solid_voxels", solid.cardinality());
        h.addProperty("blocked_voxels", blocked.cardinality());
        Files.writeString(dir.resolve(name + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(h));
        return name + ": " + nbx + "x" + nby + "x" + nbz + " blocks, " + odd.size() + " mixed; checks " + n + " boxes: dump/snapshot "
            + mDumpSnap + " differ, snapshot/live " + mSnapLive + "; ns/call dump " + timing.get("dump_ns_per_call") + ", snapshot "
            + timing.get("snapshot_ns_per_call") + ", live " + timing.get("live_ns_per_call") + "; " + (System.nanoTime() - t0) / 1_000_000 + " ms";
    }

    private static void setBlock(BitSet bits, int i, int j, int k, int ny, int nz) {
        for (int x = 0; x < 16; x++)
            for (int y = 0; y < 16; y++) {
                int base = ((i * 16 + x) * ny + j * 16 + y) * nz + k * 16;
                bits.set(base, base + 16);
            }
    }

    private static byte[] packed(BitSet bits, int n) {
        byte[] out = new byte[(n + 7) / 8];
        byte[] b = bits.toByteArray();
        System.arraycopy(b, 0, out, 0, b.length);
        return out;
    }

    private static double nsPerCall(CableRouter.Space s, List<long[]> boxes) {
        long best = Long.MAX_VALUE;
        int sink = 0;
        for (int rep = 0; rep < 5; rep++) {
            long t = System.nanoTime();
            for (long[] q : boxes) {
                if (s.solid(q[0], q[1], q[2], q[3], q[4], q[5])) sink++;
                if (s.blocked(q[0], q[1], q[2], q[3], q[4], q[5])) sink++;
            }
            best = Math.min(best, System.nanoTime() - t);
        }
        if (sink < 0) throw new IllegalStateException();
        return Math.round(best / (2.0 * Math.max(1, boxes.size())) * 10) / 10.0;
    }

    private static String b(boolean v) {
        return v ? "1" : "0";
    }

    private static JsonArray arr(long... v) {
        JsonArray a = new JsonArray();
        for (long x : v) a.add(x);
        return a;
    }
}
