package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.voxel.CableLinks;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.Rests;
import mods.eln.node.voxel.VoxelNode;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * What a signal route laid with the kit joins (Baughn 2026-12-10, after lashtear's switch was joined to the floor cable
 * its route climbed). Sixteen random scenes a row on one pad, each in its own cell. Old signal cables lie along x
 * across the cell's middle rows, at random depths and lengths, each on nothing else; a signal source stands in the row
 * before them, its pin turned at random. The kit's router and lay (as a click finishes a route, with its join points;
 * rows: cables resting on cables as on our servers, not resting, and resting with old cables 4 and 2 voxels apart)
 * take a route from the source's pin to a data logger's pin in the row past the cables, or (odd scenes) to a point on
 * one old cable, joined there. After the lay, in every scene:
 * <ul>
 *   <li>every old piece is still there, whole, joined to the other old pieces as before (nothing cut or broken);</li>
 *   <li>no joint between the route and an old cable, except the joined one's;</li>
 *   <li>the logger reads the source (the signal passes), the joined cable carries it, every other old cable is at 0 V.</li>
 * </ul>
 * A route found but refused by the lay is a fault (the preview shows what the click won't lay). A scene may leave no way
 * (no route found), but most must lay, or the test proves nothing: at least
 * {@link Scenes#MIN_LAID} of each kind.
 */
public final class RouteJoinCases {
    private RouteJoinCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Scenes(true, 0));
        cases.add(new Scenes(false, 0));
        cases.add(new Scenes(true, 4));
        cases.add(new Scenes(true, 2));
        for (int tier = 0; tier < CablePart.TIERS.length; tier++)
            for (boolean from : new boolean[]{false, true})
                for (boolean rests : new boolean[]{true, false}) cases.add(new Pair(tier, from, rests));
    }

    static final class Scenes implements TestCase {
        static final int SIGNAL = CablePart.tierOf("Signal Cable");
        static final double U = Eln.SVU;
        /** Scenes, and the cells' grid: CELL_X x CELL_Z blocks each, 4 x 4 on the pad. */
        static final int N = 16, CELL_X = 14, CELL_Z = 10, MIN_LAID = 6;
        /** A cell: x 0..W-1; the source in row 1, old cables in rows 3 and 4, the logger in row 6 (block offsets). */
        static final int W = 9, SRC_ROW = 1, ROW0 = 3, ROWS = 2, END_ROW = 6;
        static final Direction[] TURNS = {Direction.XP, Direction.XN, Direction.ZP, Direction.ZN};
        final List<Scene> scenes = new ArrayList<>();
        /** Cables rest on cables ([cables] cableRests): on as our servers have it, off as the config's default. */
        final boolean rests;
        /** 0: one or two old cables in each row; else two to four side by side, that many voxels apart (2: the router's
         *  lattice step, the least it lays them at): a join has another cable beside it in most scenes. */
        final int spacing;

        Scenes(boolean rests, int spacing) {
            this.rests = rests;
            this.spacing = spacing;
        }

        public String id() {
            return "route_join_scenes" + (spacing == 0 ? "" : spacing == 4 ? "_dense" : "_dense" + spacing) + (rests ? "" : "_no_rests");
        }

        public int width() {
            return 58;
        }

        public int height() {
            return 4;
        }

        public int depth() {
            return 42;
        }

        /** Floor under every scene (the harness lays 3 rows by default: the scenes past them hung over nothing). */
        public int floorDepth() {
            return depth();
        }

        public int ticks() {
            return 40;
        }

        public void build(TestContext c) {
            boolean was = Rests.enabled;
            Rests.enabled = rests;
            try {
                for (int s = 0; s < N; s++) {
                    Scene sc = new Scene(s, spacing);
                    scenes.add(sc);
                    try {
                        sc.build(c);
                    } catch (RuntimeException ex) {
                        sc.err = ex + " (" + sc.scene + ")";
                    }
                }
            } finally {
                Rests.enabled = was;
            }
        }

        public void measure(TestContext c) {
            int laidLogger = 0, laidJoin = 0;
            for (Scene sc : scenes) {
                sc.measure(c);
                if (sc.laid && sc.join) laidJoin++;
                if (sc.laid && !sc.join) laidLogger++;
            }
            StringBuilder summary = new StringBuilder();
            for (Scene sc : scenes) summary.append("\n  ").append(sc.seed).append(": ").append(sc.scene);
            c.check(id() + ": routes to a logger laid: " + laidLogger + " of " + N / 2, laidLogger >= MIN_LAID, summary.toString());
            c.check(id() + ": routes joined to a cable laid: " + laidJoin + " of " + N / 2, laidJoin >= MIN_LAID, summary.toString());
            for (Scene sc : scenes) for (String f : sc.findings) c.check(id() + " scene " + sc.seed + ": " + f, false, sc.scene);
        }

        static final class Scene {
            final int seed;
            final boolean join;
            String err = "", scene = "";
            /** The old cables: {row, depth z, from block, to block (inclusive)}. */
            final List<int[]> olds = new ArrayList<>();
            /** Each old piece ("x,row#id") and its joints toward old pieces, as text, before the lay. */
            final Map<String, String> before = new HashMap<>();
            final List<String> findings = new ArrayList<>();
            int joined = -1, piecesBefore;
            mods.eln.sixnode.electricaldatalogger.ElectricalDataLoggerElement logger;
            boolean laid;

            final int spacing;

            Scene(int seed, int spacing) {
                this.seed = seed;
                this.spacing = spacing;
                this.join = (seed & 1) == 1;
            }

            TestContext ctx;

            BlockPos at(int x, int row) {
                return ctx.at((seed % 4) * CELL_X + x, 1, (seed / 4) * CELL_Z + row);
            }

            void build(TestContext c) {
                ctx = c;
                Random r = new Random(0x5eed762L * 31 + seed);
                // old cables: one to four per row (the second row in half the scenes)
                for (int row = ROW0; row < ROW0 + ROWS; row++) {
                    if (row > ROW0 && r.nextBoolean()) continue;
                    List<Integer> depths = new ArrayList<>(List.of(2, 6, 10, 14));
                    java.util.Collections.shuffle(depths, r);
                    int n = spacing > 0 ? 2 + r.nextInt(3) : 1 + r.nextInt(2);
                    if (spacing == 2) {
                        int z0 = 2 + 2 * r.nextInt(4);
                        depths = List.of(z0, z0 + 2, z0 + 4, z0 + 6);
                    }
                    for (int k = 0; k < n; k++) olds.add(new int[]{row, depths.get(k), r.nextInt(3), W - 1 - r.nextInt(3)});
                }
                for (int[] o : olds)
                    for (int x = o[2]; x <= o[3]; x++)
                        CableCases.voxel(c, at(x, o[0]), List.of(new CablePart(SIGNAL, CableCases.DOWN, new int[]{0, 0, o[1], 16, 0, o[1]})));
                for (int[] o : olds) scene += "old row " + o[0] + " z " + o[1] + " x " + o[2] + ".." + o[3] + "; ";
                for (int x = 0; x < W; x++)
                    for (int row = ROW0; row < ROW0 + ROWS; row++) {
                        VoxelNode v = c.voxelByEntity(at(x, row));
                        if (v != null) for (var p : v.parts) if (p instanceof CablePart cp) before.put(x + "," + row + "#" + cp.id, oldJoints(x, row, cp));
                    }
                int sx = 1 + r.nextInt(W - 2), lx = 1 + r.nextInt(W - 2);
                Direction st = TURNS[r.nextInt(4)], lt = TURNS[r.nextInt(4)];
                BlockPos sp = at(sx, SRC_ROW), lp = at(lx, END_ROW);
                var src = (mods.eln.sixnode.electricalsource.ElectricalSourceElement) CableCases.host(c, Wp9aCases.SIGNAL_SOURCE, sp, Direction.YN);
                Wp9aCases.orient(src, l -> l, st);
                c.setVolts(src, U);
                scene += "source " + sx + " pin " + st;
                // (the ends a click there gives: the source's pin; the logger's pin, or a point on one old cable's line, joined
                // there; routed and laid as the kit's click does, cables resting on cables as live)
                var a = CablePlacer.deviceEnd(CableAirCases.voxel(c, sp), sp, Direction.YN.getInt(), hit(st), true, SIGNAL);
                if (a == null) throw new IllegalStateException("no end at the source's pin");
                CableRouter.End b;
                long[] bj = null;
                if (!join) {
                    logger = (mods.eln.sixnode.electricaldatalogger.ElectricalDataLoggerElement) CableCases.host(c, Wp9cCases.DATA_LOGGER, lp, Direction.YN);
                    Wp9aCases.orient(logger, mods.eln.misc.LRDU::inverse, lt);
                    scene += ", logger " + lx + " pin " + lt;
                    b = CablePlacer.deviceEnd(CableAirCases.voxel(c, lp), lp, Direction.YN.getInt(), hit(lt), false, SIGNAL);
                    if (b == null) throw new IllegalStateException("no end at the logger's pin");
                    BlockPos fl = lp.relative(lt.toEnumFacing().getOpposite());
                    var dry = CablePlacer.routeForTests(c.level(), SIGNAL, a, new CableRouter.End(fl.getX() * 16L + 8, fl.getY() * 16L, fl.getZ() * 16L + 8, 0, -1));
                    scene += " (end " + (b.x() - lp.getX() * 16L) + "," + (b.y() - lp.getY() * 16L) + "," + (b.z() - lp.getZ() * 16L) + " a" + b.attach() + " d" + b.dir()
                        + (b.pin() ? " pin" : "") + "; to the floor beside it: " + (dry.error == null ? "routes" : dry.error) + ")";
                } else {
                    joined = r.nextInt(olds.size());
                    int[] o = olds.get(joined);
                    int jx = o[2] + r.nextInt(o[3] - o[2] + 1);
                    BlockPos jp = at(jx, o[0]);
                    bj = new long[]{jp.getX() * 16L + 2 + 2 * r.nextInt(7), jp.getY() * 16L, jp.getZ() * 16L + o[1]};
                    b = new CableRouter.End(bj[0], bj[1], bj[2], 0, -1);
                    scene += ", join on old #" + joined + " at block " + jx;
                }
                piecesBefore = pieces();
                String e = CablePlacer.routeAndLayJoinedForTests(c.level(), SIGNAL, a, null, b, bj);
                if (e != null) scene += "; refused: " + e;
                // (what the router finds the preview shows: the click must lay it)
                if (e != null && e.startsWith(CablePlacer.NOT_LAID)) findings.add(e);
            }

            /** Where a click names a centred device's pin: the edge its pin points to. */
            static double[] hit(Direction d) {
                return switch (d) {
                    case XP -> new double[]{0.98, 0.02, 0.5};
                    case XN -> new double[]{0.02, 0.02, 0.5};
                    case ZP -> new double[]{0.5, 0.02, 0.98};
                    default -> new double[]{0.5, 0.02, 0.02};
                };
            }

            /** Cable pieces in the cell. */
            int pieces() {
                int n = 0;
                for (int x = 0; x < W; x++)
                    for (int z = 0; z <= END_ROW; z++) {
                        VoxelNode v = ctx.voxelByEntity(at(x, z));
                        if (v != null) for (var p : v.parts) if (p instanceof CablePart) n++;
                    }
                return n;
            }

            /** Is cp one of the old cables' pieces (along x, at floor level, a whole block long)? */
            static boolean isOld(CablePart cp) {
                return cp.points.length == 6 && cp.points[1] == 0 && cp.points[4] == 0 && cp.points[2] == cp.points[5] && cp.points[0] == 0 && cp.points[3] == 16;
            }

            /** The piece joint j (of a piece in block b) points at, or null. */
            Object target(BlockPos b, int[] j) {
                VoxelNode v = ctx.voxelByEntity(b.offset(j[2], j[3], j[4]));
                return v == null ? null : v.partById(j[5]);
            }

            /** Piece cp's joints toward old pieces, sorted, as text. */
            String oldJoints(int x, int row, CablePart cp) {
                List<String> out = new ArrayList<>();
                for (int[] j : cp.joints) {
                    int k = CableLinks.kind(j);
                    if (k != CableLinks.CONT && k != CableLinks.SPLICE && k != CableLinks.TOUCH) continue;
                    if (target(at(x, row), j) instanceof CablePart t && isOld(t)) out.add(CableLinks.describe(j));
                }
                java.util.Collections.sort(out);
                return String.join("; ", out);
            }

            /** The old cable (index into olds) piece cp in block (x, row) belongs to, or -1. */
            int oldOf(int x, int row, CablePart cp) {
                if (!isOld(cp)) return -1;
                for (int i = 0; i < olds.size(); i++)
                    if (olds.get(i)[0] == row && olds.get(i)[1] == cp.points[2] && x >= olds.get(i)[2] && x <= olds.get(i)[3]) return i;
                return -1;
            }

            void measure(TestContext c) {
                if (!err.isEmpty()) {
                    findings.add("built: " + err);
                    return;
                }
                // (laid by now: a kit's search may finish in the ticks after the click)
                laid = pieces() > piecesBefore;
                if (!laid && !scene.contains("refused")) scene += "; nothing laid";
                // nothing of the old cables cut or broken
                StringBuilder changed = new StringBuilder();
                for (var en : before.entrySet()) {
                    String[] k = en.getKey().split("[,#]");
                    int x = Integer.parseInt(k[0]), row = Integer.parseInt(k[1]), id = Integer.parseInt(k[2]);
                    VoxelNode v = c.voxelByEntity(at(x, row));
                    if (!(v != null && v.partById(id) instanceof CablePart cp && isOld(cp))) {
                        changed.append(en.getKey()).append(" gone; ");
                        continue;
                    }
                    String now = oldJoints(x, row, cp);
                    if (!now.equals(en.getValue())) changed.append(en.getKey()).append(" {").append(en.getValue()).append("} -> {").append(now).append("}; ");
                }
                if (!changed.isEmpty()) findings.add("an old cable cut, broken or rejoined: " + changed);
                if (!laid) return;
                // the route's joints toward old cables: none but the joined one's
                StringBuilder joints = new StringBuilder();
                int joinedJoints = 0;
                for (int x = 0; x < W; x++)
                    for (int row = ROW0; row < ROW0 + ROWS; row++) {
                        BlockPos b = at(x, row);
                        VoxelNode v = c.voxelByEntity(b);
                        if (v == null) continue;
                        for (var p : v.parts) {
                            if (!(p instanceof CablePart cp)) continue;
                            for (int[] j : cp.joints) {
                                int k = CableLinks.kind(j);
                                if (k != CableLinks.CONT && k != CableLinks.SPLICE && k != CableLinks.TOUCH) continue;
                                if (!(target(b, j) instanceof CablePart t)) continue;
                                int mine = oldOf(x, row, cp), theirs = oldOf(x + j[2], row + j[4], t);
                                if ((mine >= 0) == (theirs >= 0)) continue;   // (old to old, or the route's own)
                                int o = Math.max(mine, theirs);
                                if (o == joined) joinedJoints++;
                                else joints.append(b.offset(j[2], j[3], j[4]).toShortString()).append(" old #").append(o).append(' ').append(CableLinks.describe(j)).append("; ");
                            }
                        }
                    }
                if (!joints.isEmpty()) findings.add("the route joined an old cable it wasn't clicked on: " + joints);
                if (join && joinedJoints == 0) findings.add("the route didn't join the cable it was clicked on");
                // the signal
                StringBuilder volts = new StringBuilder();
                for (int i = 0; i < olds.size(); i++) {
                    int[] o = olds.get(i);
                    Object[] k = c.voxelByEntity(at(o[3], o[0])).cableAt(14, 0, o[1]);
                    double u = k == null || k[0] == null ? Double.NaN : ((mods.eln.sim.ElectricalLoad) k[0]).getU();
                    double want = i == joined ? U : 0;
                    if (!(Math.abs(u - want) < 0.01 * U)) volts.append("old #").append(i).append(String.format(" %.2f V, want %.2f; ", u, want));
                }
                if (!volts.isEmpty()) findings.add("old cables' voltages: " + volts);
                if (!join) {
                    double u = ((mods.eln.sim.nbt.NbtElectricalGateInput[]) TestContext.field(logger, "inputs"))[0].getU();
                    if (!(Math.abs(u - U) < 0.01 * U)) findings.add(String.format("the logger reads %.2f V, not the source's %.2f V", u, U));
                }
            }
        }
    }

    /**
     * Two old cables of a tier side by side along x, as near as the router lays them; a route between the floor beyond
     * each and a point on the other one, joined there (from: it starts at the join, else it ends there), so the nearer one
     * is right in its way. It goes round or over, is laid as routed, and joins the one clicked on only: the two cables,
     * each with its route, stay two networks, by their joints and (an electrical cable) by their voltages.
     */
    static final class Pair implements TestCase {
        /** The old cables run through blocks 1..LONG, long enough that the way over is shorter than the way round. */
        static final int LONG = 12;
        static final double U = 5;
        final int tier, gap;
        final boolean from, rests;
        final List<String> bad = new ArrayList<>();
        /** The old cables' depths; per old cable, the floor end of the route joined to it (null: not laid). */
        final int[] zs;
        final long[][] ends = new long[2][];
        mods.eln.sim.mna.component.VoltageSource held;
        final List<String> refused = new ArrayList<>(), unrouted = new ArrayList<>();
        String note = "";

        Pair(int tier, boolean from, boolean rests) {
            this.tier = tier;
            this.from = from;
            this.rests = rests;
            int[] box = new CablePart(tier, CableCases.DOWN, new int[]{0, 0, 8, 16, 0, 8}).boxes().get(0);
            int w = box[5] - box[2];
            this.gap = Math.max(2, w + (w & 1));
            this.zs = new int[]{8, 8 + gap};
        }

        public String id() {
            return "route_join_pair_" + (from ? "from_" : "") + CablePart.TIERS[tier].name().toLowerCase(java.util.Locale.ROOT).replace(" cable", "").replace(' ', '_')
                + (rests ? "" : "_no_rests");
        }

        public int width() {
            return 14;
        }

        public void build(TestContext c) {
            boolean was = Rests.enabled;
            Rests.enabled = rests;
            try {
                for (int x = 1; x <= LONG; x++)
                    CableCases.voxel(c, c.at(x, 1, 1), List.of(new CablePart(tier, CableCases.DOWN, new int[]{0, 0, zs[0], 16, 0, zs[0]}),
                        new CablePart(tier, CableCases.DOWN, new int[]{0, 0, zs[1], 16, 0, zs[1]})));
                // (first more routes, only checked, over the nearer cable: none is found that the lay refuses. With no rests they
                // all go round, slow to search)
                int asked = 0, found = 0;
                for (int joined = 0; joined < 2 && rests; joined++)
                    for (int jx = 2; jx <= 14; jx += 6)
                        for (int fx = -16; fx <= 0; fx += 16)
                            for (int fz : new int[]{-10, 22}) {
                                BlockPos p = c.at(6, 1, 1);
                                long x = p.getX() * 16L + jx, y = p.getY() * 16L, z = p.getZ() * 16L;
                                long[] j = {x, y, z + zs[joined]};
                                CableRouter.End at = new CableRouter.End(j[0], j[1], j[2], 0, -1), floor = new CableRouter.End(x + fx, y, z + fz, 0, -1);
                                String e = from ? CablePlacer.routeAndCheckJoinedForTests(c.level(), tier, at, j, floor, null)
                                    : CablePlacer.routeAndCheckJoinedForTests(c.level(), tier, floor, null, at, j);
                                asked++;
                                if (e == null) found++;
                                else if (e.startsWith(CablePlacer.NOT_LAID)) refused.add("z " + zs[joined] + " x " + jx + " - z " + fz + " x " + (jx + fx) + ": " + e);
                                else unrouted.add("z " + zs[joined] + " x " + jx + " - z " + fz + " x " + (jx + fx) + ": " + e);
                            }
                if (!unrouted.isEmpty()) bad.add(unrouted.size() + " of " + asked + " routes not found, as " + unrouted.get(0));
                if (!refused.isEmpty()) bad.add(refused.size() + " of " + asked + " routes found but refused by the lay, as " + refused.get(0));
                note = found + " of " + asked + " routes found and allowed";
                for (int joined = 1; joined >= 0; joined--) {
                    // (between the north and the southern one in block 5, then the south and the northern one in block 8)
                    BlockPos p = c.at(joined == 1 ? 5 : 8, 1, 1);
                    long x = p.getX() * 16L + 8, y = p.getY() * 16L, z = p.getZ() * 16L;
                    long[] j = {x, y, z + zs[joined]}, f = {x, y, z + (joined == 1 ? -6 : 22)};
                    CableRouter.End at = new CableRouter.End(j[0], j[1], j[2], 0, -1), floor = new CableRouter.End(f[0], f[1], f[2], 0, -1);
                    String e = from ? CablePlacer.routeAndLayJoinedForTests(c.level(), tier, at, j, floor, null)
                        : CablePlacer.routeAndLayJoinedForTests(c.level(), tier, floor, null, at, j);
                    if (e != null) bad.add("joined to the cable at z " + zs[joined] + ": " + e);
                    else ends[joined] = f;
                }
                Map<String, Integer> net = networks(c);
                int[] old = new int[2];
                for (int i = 0; i < 2; i++) old[i] = net.get(key(c.at(1, 1, 1), piece(c, c.at(1, 1, 1), 8, 0, zs[i]).id));
                if (old[0] == old[1]) bad.add("the two old cables are one network, by the joints");
                for (int i = 0; i < 2; i++) {
                    if (ends[i] == null) continue;
                    BlockPos b = block(ends[i]);
                    CablePart e = piece(c, b, (int) Math.floorMod(ends[i][0], 16), 0, (int) Math.floorMod(ends[i][2], 16));
                    if (e == null || net.get(key(b, e.id)) != old[i]) bad.add("the route to z " + zs[i] + " isn't joined to it, by the joints");
                }
                var load = load(c, c.at(1, 1, 1), 8, zs[0]);
                if (load != null) held = TestContext.hold(load, U);
            } finally {
                Rests.enabled = was;
            }
        }

        private static BlockPos block(long[] p) {
            return new BlockPos((int) Math.floorDiv(p[0], 16), (int) Math.floorDiv(p[1], 16), (int) Math.floorDiv(p[2], 16));
        }

        private static String key(BlockPos b, int id) {
            return b.toShortString() + "#" + id;
        }

        /** The cable piece with (x, y, z) on its line, or null. */
        private static CablePart piece(TestContext c, BlockPos b, int x, int y, int z) {
            VoxelNode v = c.voxelByEntity(b);
            if (v != null) for (var q : v.parts) if (q instanceof CablePart cp && cp.passes(x, y, z)) return cp;
            return null;
        }

        /** The load of the cable with (x, 0, z) on its line, or null (none; a cable of another kind). */
        private static mods.eln.sim.ElectricalLoad load(TestContext c, BlockPos b, int x, int z) {
            CablePart p = piece(c, b, x, 0, z);
            if (p == null) return null;
            int[] box = p.boxes().get(0);
            Object[] k = c.voxelByEntity(b).cableAt(box[0], box[1], box[2]);
            return k == null ? null : (mods.eln.sim.ElectricalLoad) k[0];
        }

        /** Every cable piece of the scene, by its key, with the number of its network by the joints (either way). */
        private Map<String, Integer> networks(TestContext c) {
            Map<String, java.util.Set<String>> to = new HashMap<>();
            for (int x = 0; x < width(); x++)
                for (int y = 1; y < height(); y++)
                    for (int z = 0; z < depth(); z++) {
                        BlockPos b = c.at(x, y, z);
                        VoxelNode v = c.voxelByEntity(b);
                        if (v == null) continue;
                        for (var q : v.parts) {
                            if (!(q instanceof CablePart cp)) continue;
                            String k = key(b, cp.id);
                            to.computeIfAbsent(k, a -> new java.util.HashSet<>());
                            for (int[] j : cp.joints) {
                                int kind = CableLinks.kind(j);
                                if (kind != CableLinks.CONT && kind != CableLinks.SPLICE && kind != CableLinks.TOUCH) continue;
                                String t = key(b.offset(j[2], j[3], j[4]), j[5]);
                                to.get(k).add(t);
                                to.computeIfAbsent(t, a -> new java.util.HashSet<>()).add(k);
                            }
                        }
                    }
            Map<String, Integer> net = new HashMap<>();
            for (String k : to.keySet()) {
                if (net.containsKey(k)) continue;
                int n = net.size();
                java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>(List.of(k));
                net.put(k, n);
                while (!todo.isEmpty()) for (String t : to.get(todo.poll())) if (net.putIfAbsent(t, n) == null) todo.add(t);
            }
            return net;
        }

        public void measure(TestContext c) {
            if (held != null) {
                volts(c, "the cable at z " + zs[0], c.at(LONG, 1, 1), 8, zs[0], U);
                volts(c, "the cable at z " + zs[1], c.at(LONG, 1, 1), 8, zs[1], 0);
                for (int i = 0; i < 2; i++)
                    if (ends[i] != null) volts(c, "the end of the route to z " + zs[i], block(ends[i]), (int) Math.floorMod(ends[i][0], 16), (int) Math.floorMod(ends[i][2], 16), i == 0 ? U : 0);
                Eln.simulator.removeElectricalComponent(held);
            } else if (CablePart.TIERS[tier].kind() == CablePart.Tier.Kind.ELECTRICAL) bad.add("no load to hold");
            c.check(id() + ": each route is laid and joins the cable it was clicked on, and no other (" + note + ")", bad.isEmpty(), String.join("; ", bad));
        }

        private void volts(TestContext c, String what, BlockPos b, int x, int z, double want) {
            var l = load(c, b, x, z);
            double u = l == null ? Double.NaN : l.getU();
            if (!(Math.abs(u - want) < 0.05 * U)) bad.add(String.format(java.util.Locale.ROOT, "%s is at %.2f V, want %.2f", what, u, want));
        }
    }
}
