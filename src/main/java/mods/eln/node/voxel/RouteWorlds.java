package mods.eln.node.voxel;

import mods.eln.registry.ElnRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

/**
 * Random little worlds with old cables and pipes in them, and the routes the two kinds' placers find there, for
 * RouteWorldCases (GameTests: block kinds need the registries). A kit's whole route: joins, waypoints, its own earlier
 * legs and refusals, not one search of a router (PipeRoutePropertyTest). The world is a RouteView of its own, no level.
 * No budget decides: a search has minutes, its expansion caps end it.
 */
public final class RouteWorlds {
    private RouteWorlds() {
    }

    private static final int NX = 6, NY = 4, NZ = 6;
    private static final long MS = 600_000;

    /** What a group of scenes is made of. */
    public enum Group {
        /** Cables between surfaces, devices and pins, most with waypoints. */
        CABLE_FREE(false, true, false),
        /** One end or both on an old cable, the kit's own or another it may join. */
        CABLE_JOINED(false, true, true),
        /** The same, cables not resting on others ([cables] cableRests off). */
        CABLE_NO_RESTS(false, false, true),
        /** As the preview asks: with a placement's world cache, and a searcher in the first search's place. It is the router's
         *  one search, not the placement's own (PlacementPreview.search: it needs a player's plan). */
        CABLE_PREVIEW(false, true, true),
        /** Pipes between ports and points, most with waypoints. */
        PIPE_FREE(true, true, false),
        /** One end or both on an old pipe of any size. */
        PIPE_JOINED(true, true, true);

        final boolean pipe, rests, joined;

        Group(boolean pipe, boolean rests, boolean joined) {
            this.pipe = pipe;
            this.rests = rests;
            this.joined = joined;
        }
    }

    /** A little world: blocks 0..N on each axis with a floor of stone, nothing loaded outside. */
    static final class World implements RouteView {
        private final BlockState[] states = new BlockState[NX * NY * NZ];
        private final Map<BlockPos, List<VoxelPart>> parts = new HashMap<>();
        private final Map<BlockPos, Voxels> voxels = new HashMap<>();

        private static int at(BlockPos p) {
            boolean out = p.getX() < 0 || p.getY() < 0 || p.getZ() < 0 || p.getX() >= NX || p.getY() >= NY || p.getZ() >= NZ;
            return out ? -1 : (p.getX() * NY + p.getY()) * NZ + p.getZ();
        }

        private static BlockPos pos(int i) {
            return new BlockPos(i / NZ / NY, i / NZ % NY, i % NZ);
        }

        @Override
        public boolean loaded(BlockPos p) {
            return at(p) >= 0;
        }

        @Override
        public BlockState state(BlockPos p) {
            int i = at(p);
            return i < 0 ? Blocks.AIR.defaultBlockState() : states[i];
        }

        @Override
        public Voxels voxels(BlockPos p) {
            return voxels.get(p);
        }

        @Override
        public BlockGetter shapes() {
            return EmptyBlockGetter.INSTANCE;
        }

        @Override
        public List<VoxelPart> parts(BlockPos p) {
            return List.copyOf(parts.getOrDefault(p, List.of()));
        }

        /** Lays parts at the blocks at, as a lay does: a voxel block each, what was there (a slab) its host. */
        void lay(List<BlockPos> at, List<VoxelPart> laid) {
            if (Rests.enabled) Laying.restsFor(at, laid, OwnLegs.existing(this));
            for (int i = 0; i < laid.size(); i++) {
                BlockPos p = at.get(i);
                List<int[]> host = voxels.containsKey(p) ? voxels.get(p).hostBoxes()
                    : RouteView.kind(state(p)) == Kind.MIMIC ? Mimic.boxes(state(p), shapes(), p) : List.of();
                List<VoxelPart> all = parts.computeIfAbsent(p, k -> new ArrayList<>());
                all.add(laid.get(i));
                BitSet used = new BitSet(4096);
                List<int[]> wires = new ArrayList<>();
                for (int[] b : host) VoxelNode.fill(used, b);
                for (VoxelPart q : all) {
                    for (int[] b : q instanceof CablePart c ? c.taken() : q.boxes()) VoxelNode.fill(used, b);
                    if (q instanceof CablePart) wires.addAll(q.boxes());
                }
                voxels.put(p, new Voxels(used, List.of(), host, wires, List.copyOf(all)));
                states[at(p)] = ElnRegistry.VOXEL_NODE_BLOCK.get().defaultBlockState();
            }
        }
    }

    /** An end of a route, and the point on an old cable or pipe it joins (null: none). */
    private record Tip(CableRouter.End at, long[] join) {
    }

    /** A world, a kit and the route asked for. */
    private record Scene(World w, int tier, KitSpec spec, Tip start, List<CableRouter.End> wps, Tip end) {
        @Override
        public String toString() {
            return "tier " + tier + " " + spec + " " + start.at + " on " + Arrays.toString(start.join) + " via " + wps + " to " + end.at + " on " + Arrays.toString(end.join);
        }
    }

    /** What a scene's route came to, in words with every point of it; is there one; does the lay refuse it for crossing itself? */
    public record Found(String text, boolean routed, boolean crosses) {
    }

    /** The routes of group g's first n scenes (server thread: whether cables rest on supports is set for the time). */
    public static List<Found> routes(Group g, int n) {
        boolean rests = Rests.enabled;
        Rests.enabled = g.rests;
        try {
            Random r = new Random(7100 + g.ordinal());
            List<Found> out = new ArrayList<>();
            while (out.size() < n) {
                Scene s = scene(g, new Random(r.nextLong()));
                if (s != null) out.add(g.pipe ? pipe(s) : cable(s, g == Group.CABLE_PREVIEW));
            }
            return out;
        } finally {
            Rests.enabled = rests;
        }
    }

    private static Found pipe(Scene s) {
        var r = PipePlacer.ROUTE.route(s.w, s.tier, s.spec, s.start.at, s.start.join, s.wps, s.end.at, s.end.join, MS);
        return found(s, r, PipePlacer.ROUTE, RouteWorlds::points,
            raw -> PipePlacer.given(s.w, PipePlacer.pipe(s.spec, s.tier), s.start.at, s.start.join, s.wps, s.end.at, s.end.join, raw));
    }

    private static Found cable(Scene s, boolean preview) {
        CableSpec cs = (CableSpec) s.spec;
        CablePart.Tier t = CablePlacer.tierOf(s.tier, cs);
        RouteView view = s.w;
        CablePlacer.Searcher searcher = null;
        int[] asked = {0};
        if (preview) {
            RouteCache cache = new RouteCache();
            cache.observe(s.w);
            view = RouteView.cached(s.w, cache);
            searcher = (space, base, joins) -> {
                asked[0]++;
                return SurfaceRouter.route(space, RouteKind.cable("cable", t.width(), t.height()), s.start.at, s.wps, s.end.at, MS, null, null);
            };
        }
        var r = CablePlacer.route(view, s.tier, cs, s.start.at, s.start.join, s.wps, s.end.at, s.end.join, MS, searcher);
        Found f = found(s, r, CablePlacer.ROUTE, String::valueOf, raw -> CablePlacer.given(s.w, s.tier, cs, s.start.at, s.start.join, s.wps, s.end.at, s.end.join, raw));
        return preview ? new Found(f.text + "; the searcher asked " + asked[0], f.routed, f.crosses) : f;
    }

    /** A scene's route in words, with the gate's answer (gate) to it, and to it with a point left out. */
    private static <P> Found found(Scene s, RoutePlacer.Routed<List<P>> r, RoutePlacer.Spec<List<P>> k, Function<List<P>, String> points,
                                   Function<List<P>, RoutePlacer.Routed<List<P>>> gate) {
        String text = s + ": " + text(r, points);
        if (r.error() != null) return new Found(text, false, false);
        String no = k.layCheck(r, s.tier, s.spec), given = text(gate.apply(r.raw()), points);
        List<P> less = new ArrayList<>(r.raw());
        less.remove(less.size() / 2);
        return new Found(text + (no == null ? "" : ", but " + no) + "; the gate: " + (text.endsWith(given) ? "the same" : given) + "; less a point: " + text(gate.apply(less), points),
            true, no != null && no.startsWith("the route crosses itself"));
    }

    private static <P> String text(RoutePlacer.Routed<List<P>> r, Function<List<P>, String> points) {
        return r.error() != null ? r.error() + (r.sentence() ? " (a sentence)" : "") : r.length() + " " + points.apply(r.path()) + " joins " + Arrays.toString(r.startJoin()) + " "
            + Arrays.toString(r.endJoin()) + " raw " + points.apply(r.raw()) + " legs " + Arrays.toString(r.legs()) + " head " + r.head();
    }

    private static String points(List<long[]> pts) {
        return pts.stream().map(Arrays::toString).toList().toString();
    }

    // --- the scenes ---

    /** A random scene, or null (no place for an end, no old run to join). */
    private static Scene scene(Group g, Random r) {
        World w = world(r);
        int tier = g.pipe ? r.nextInt(3) : r.nextInt(CablePart.TIERS.length);
        KitSpec spec = g.pipe ? pipeSpec(r) : cableSpec(tier, r);
        for (int k = 1 + r.nextInt(4); k > 0; k--) old(w, r, tier, spec, g.pipe == r.nextInt(4) > 0);
        int joins = g.joined ? 1 + r.nextInt(3) : 0;   // (1 the start, 2 the end, 3 both)
        Tip a = (joins & 1) != 0 ? join(w, r, g.pipe, tier) : end(w, r, g.pipe, spec, tier, false);
        Tip b = (joins & 2) != 0 ? join(w, r, g.pipe, tier) : end(w, r, g.pipe, spec, tier, true);
        if (a == null || b == null || a.at.equals(b.at)) return null;
        List<CableRouter.End> wps = new ArrayList<>();
        for (int k = r.nextInt(6); k > 0; k--) {
            CableRouter.End p = click(w, r, g.pipe, spec, tier);
            if (p != null) wps.add(p);
        }
        return new Scene(w, tier, spec, a, wps, b);
    }

    private static World world(Random r) {
        World w = new World();
        int full = r.nextInt(3) == 0 ? 35 : 8 + r.nextInt(12);   // (percent stone: a third of the worlds are tight)
        for (int i = 0; i < w.states.length; i++) {
            int k = r.nextInt(100);
            w.states[i] = (World.pos(i).getY() == 0 || k < full ? Blocks.STONE : k < full + 4 ? Blocks.STONE_SLAB : k < full + 8 ? Blocks.CHEST : Blocks.AIR).defaultBlockState();
        }
        return w;
    }

    private static KitSpec pipeSpec(Random r) {
        return switch (r.nextInt(5)) {
            case 0 -> null;
            case 1 -> PipeSpec.LARGE_ALLOY;
            default -> new PipeSpec(PipeSpec.SIZES[r.nextInt(PipeSpec.SIZES.length)], r.nextBoolean(), r.nextBoolean());
        };
    }

    private static CableSpec cableSpec(int tier, Random r) {
        return !CableSpec.power(tier) || r.nextInt(3) == 0 ? null : new CableSpec(r.nextInt(CableSpec.MM2.length), CableSpec.preset(tier).colour());
    }

    /** An old cable or pipe between two clicked points, two of three of them like the kit's; none where there is no way. */
    private static void old(World w, Random r, int tier, KitSpec spec, boolean pipe) {
        boolean kits = r.nextInt(3) > 0 && (pipe ? spec instanceof PipeSpec : !(spec instanceof PipeSpec));
        int t = kits ? tier : r.nextInt(pipe ? 3 : CablePart.TIERS.length);
        KitSpec s = kits ? spec : pipe ? pipeSpec(r) : cableSpec(t, r);
        CableRouter.End a = click(w, r, pipe, s, t), b = click(w, r, pipe, s, t);
        if (a == null || b == null || a.equals(b)) return;
        List<BlockPos> at = new ArrayList<>();
        List<VoxelPart> parts = new ArrayList<>();
        if (pipe) {
            PipeSpec ps = PipePlacer.pipe(s, t);
            // (as pipes were laid when these worlds were recorded, a thin one not resting on the floor it lies along: the cables'
            // worlds stay the same when the pipes' routes change)
            RouteKind k = RouteKind.pipe("pipe", ps.grid());
            RouteKind then = new RouteKind(k.id(), k.placement(), k.width(), k.height(), k.lattice(), k.bend(), k.blockEntered(), k.clearance(), k.margin(), k.unsupported(),
                PipeRouter.REST, k.airTiers());
            PipeRouter.Result found = Router.free(RouteView.obstacles(w), then, PipePlacer.end(a), List.of(), PipePlacer.end(b), MS);
            if (found.error != null) return;
            PipePlacer.pieceParts(ps, PipeRouter.perBlock(found.points), at, parts);
        } else {
            CableSpec cs = (CableSpec) s;
            CablePart.Tier ti = CablePlacer.tierOf(t, cs);
            CableRouter.Result found = SurfaceRouter.route(CablePlacer.space(w), RouteKind.cable("cable", ti.width(), ti.height()), a, List.of(), b, MS, null, null);
            if (found.error != null) return;
            List<CablePart> cps = new ArrayList<>();
            CablePlacer.parts(t, cs, found.steps, at, cps);
            parts.addAll(cps);
        }
        if (Laying.checkAlone(at, parts) == null) w.lay(at, parts);
    }

    /** The point a click on a random block's face gives (CablePlacer.surface, PipePlacer.surfacePoint), or null. */
    private static CableRouter.End click(World w, Random r, boolean pipe, KitSpec spec, int tier) {
        for (int i = 0; i < 40; i++) {
            BlockPos p = new BlockPos(r.nextInt(NX), r.nextInt(NY), r.nextInt(NZ));
            Direction f = r.nextInt(3) > 0 ? Direction.UP : Direction.from3DDataValue(r.nextInt(6));
            double[] h = {r.nextInt(8) / 8.0 + 0.06, r.nextInt(8) / 8.0 + 0.06, r.nextInt(8) / 8.0 + 0.06};
            h[f.getAxis().ordinal()] = f.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
            BlockPos front = p.relative(f);
            if (RouteView.kind(w.state(p)) != RouteView.Kind.FULL || !w.loaded(front) || RouteView.kind(w.state(front)) != RouteView.Kind.FREE && w.voxels(front) == null) continue;
            if (!pipe) return CablePlacer.surface(p, f, h[0], h[1], h[2]);
            PipeRouter.End e = PipePlacer.surfacePoint(RouteView.obstacles(w), p, f, new Vec3(p.getX() + h[0], p.getY() + h[1], p.getZ() + h[2]), PipePlacer.pipe(spec, tier).grid());
            if (e != null) return PipePlacer.end(e);
        }
        return null;
    }

    /** An end on no old run: a click on a surface, or a device's port (a chest's side); last: maybe a fitting's pin. */
    private static Tip end(World w, Random r, boolean pipe, KitSpec spec, int tier, boolean last) {
        for (int i = r.nextBoolean() ? 40 : 0; i > 0; i--) {
            BlockPos p = new BlockPos(r.nextInt(NX), 1 + r.nextInt(NY - 1), r.nextInt(NZ));
            Direction f = Direction.from3DDataValue(2 + r.nextInt(4));
            BlockPos front = p.relative(f);
            if (RouteView.kind(w.state(p)) != RouteView.Kind.PARTIAL || !w.loaded(front) || RouteView.kind(w.state(front)) != RouteView.Kind.FREE) continue;
            long[] at = {p.getX() * 16L + 8, p.getY() * 16L, p.getZ() * 16L + 8};
            at[f.getAxis().ordinal()] += 8 * f.getAxisDirection().getStep();
            boolean pin = !pipe && last && r.nextInt(4) == 0;
            if (pin) at[1] += 6 + 2 * r.nextInt(3);
            else if (pipe) at[1] += r.nextBoolean() ? 4 : 5 + r.nextInt(8);   // (a flange, on the pipe lattice or off it)
            return new Tip(new CableRouter.End(at[0], at[1], at[2], pin || pipe ? -1 : 0, f.get3DDataValue(), pin), null);
        }
        CableRouter.End e = click(w, r, pipe, spec, tier);
        return e == null ? null : new Tip(e, null);
    }

    /** A random point on an old pipe, or an old cable a kit of tier may join, on the lattice inside a block; or null. */
    private static Tip join(World w, Random r, boolean pipe, int tier) {
        List<Tip> all = new ArrayList<>();
        for (int i = 0; i < w.states.length; i++) {
            BlockPos b = World.pos(i);
            for (VoxelPart p : w.parts(b)) {
                int[] pts = p instanceof PipePart q && pipe ? q.points : p instanceof CablePart c && !pipe && !c.isKnuckle() && CablePlacer.joins(c.tier, tier) ? c.points : new int[0];
                int face = p instanceof CablePart c ? c.face : -1, step = pipe ? PipeRouter.LATTICE : CableRouter.LATTICE;
                for (int k = 3; k < pts.length; k += 3) {
                    int n = 0;
                    for (int a = 0; a < 3; a++) n += Math.abs(pts[k + a] - pts[k - 3 + a]);
                    for (int s = 0; s <= n; s++) {
                        long[] j = {b.getX() * 16L, b.getY() * 16L, b.getZ() * 16L};
                        boolean on = true;
                        for (int a = 0; a < 3; a++) {
                            int v = pts[k - 3 + a] + s * Integer.signum(pts[k + a] - pts[k - 3 + a]);
                            j[a] += v;
                            on &= face >= 0 && a == CableRouter.axis(face) || v > 0 && v < 16 && v % step == 0;
                        }
                        if (on) all.add(new Tip(new CableRouter.End(j[0], j[1], j[2], face, -1), j));
                    }
                }
            }
        }
        return all.isEmpty() ? null : all.get(r.nextInt(all.size()));
    }
}
