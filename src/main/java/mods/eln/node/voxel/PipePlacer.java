package mods.eln.node.voxel;

import mods.eln.node.transparent.TransparentNode;
import mods.eln.sim.fluid.FluidDevice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The pipe kit's side of RoutePlacer (Baughn 2026-11-11: one kit UX): where a click ends (a port: a device's flange or
 * a pipe sensor's port; a point on an old pipe, for a branch; a point in the block in front of a surface, the pipe
 * passing through it), how a pipe is routed through the middle of blocks, and laying it with a junction where it joins
 * an old pipe (ROUTE, the pipe spec; pipes of any tier join, the junction taking the lower). The route's state and
 * clicks are RoutePlacer's.
 */
public final class PipePlacer {
    private PipePlacer() {
    }

    /** The pipe kit in RoutePlacer's one flow (a route's path: the router's points). */
    static final RoutePlacer.Spec<List<long[]>> ROUTE = new RoutePlacer.Spec<>("pipe", "a port or pipe", 0x55C8FF, 0.8f) {
        @Override
        RoutePlacer.Click endAt(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye, int tier, KitSpec spec,
                                RoutePlacer.Plan plan, boolean click) {
            return RoutePlacer.nearPort(plan, snap -> PipePlacer.endAt(level, pos, face, hit, eye, tier, spec, plan, snap));
        }

        /** A port of the block clicked, never the one beside it that endAt goes to: the Toolbag asks every kind whether
         *  it has a port there. */
        @Override
        RoutePlacer.Click portStart(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye, int tier, KitSpec spec,
                                    boolean anyVoltage) {
            RoutePlacer.Click c = PipePlacer.endAt(level, pos, face, hit, eye, tier, spec, null, false);
            return c.port() ? c : null;
        }

        @Override
        int half(int tier, KitSpec spec) {
            return pipe(spec, tier).grid() / 2;
        }

        @Override
        RoutePlacer.Routed<List<long[]>> route(RouteView view, int tier, KitSpec kitSpec, CableRouter.End start, long[] startJoin, List<CableRouter.End> wps,
                                               CableRouter.End end, long[] endJoin, long budgetMs) {
            RoutePlacer.Routed<List<long[]>> burst = burstStart(view, start);
            if (burst != null) return burst;
            PipeSpec spec = pipe(kitSpec, tier);
            return new Joined(view, spec, startJoin, endJoin) {
                @Override
                PipeRouter.Result over(PipeRouter.Space s) {
                    return PipeRouter.route(s, spec.grid(), end(start), ends(wps), end(end), budgetMs, own);
                }
            }.search();
        }

        @Override
        RoutePlacer.Routed<List<long[]>> validate(ServerLevel level, net.minecraft.world.entity.player.Player player, RoutePlacer.Plan plan, CableRouter.End end,
                                                  long[] endJoin, RoutePlacer.Routed<List<long[]>> r) {
            return validated(level, player, pipe(plan.spec, plan.tier), plan.start, plan.startJoin, plan.waypoints, end, endJoin, r.raw());
        }

        @Override
        String lay(Level level, int tier, KitSpec spec, RoutePlacer.Routed<List<long[]>> r, long[] startJoin, long[] endJoin,
                   net.minecraft.world.entity.player.Player player) {
            return layJoined(level, pipe(spec, tier), r.path(), joins(r), player);
        }

        @Override
        String layCheck(RoutePlacer.Routed<List<long[]>> r, int tier, KitSpec spec) {
            return pieces(pipe(spec, tier), r.path(), joins(r)).alone();
        }

        @Override
        List<int[]> boxes(RoutePlacer.Routed<List<long[]>> r, int tier, KitSpec spec) {
            PipeSpec ps = pipe(spec, tier);
            List<int[]> bs = new ArrayList<>();
            for (var e : PipeRouter.perBlock(r.path()).entrySet()) {
                long bx = e.getKey().get(0), by = e.getKey().get(1), bz = e.getKey().get(2);
                for (int[] pts : e.getValue())
                    for (int[] b : new PipePart(ps, pts).boxes())
                        bs.add(new int[]{(int) bx * 16 + b[0], (int) by * 16 + b[1], (int) bz * 16 + b[2], (int) bx * 16 + b[3], (int) by * 16 + b[4], (int) bz * 16 + b[5]});
            }
            return bs;
        }

        @Override
        List<double[]> trace(RoutePlacer.Routed<List<long[]>> r) {
            List<double[]> out = new ArrayList<>();
            for (long[] q : r.path()) out.add(new double[]{q[0], q[1], q[2], 0, 0, 0});
            return out;
        }

        @Override
        net.minecraft.core.Vec3i cell(net.minecraft.world.phys.Vec3 hit, Direction face) {
            return PipePlacer.cell(hit, face);
        }

        @Override
        RoutePlacer.Click localEnd(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye, int tier, KitSpec spec) {
            return PipePlacer.localEnd(level, pos, face, hit, pipe(spec, tier).grid());
        }

        @Override
        boolean clientRoutes() {
            return true;
        }

        @Override
        List<long[]> points(List<long[]> path) {
            return path;
        }

        @Override
        int maxPathBytes() {
            return 16 * MAX_POINTS + 64;
        }

        @Override
        void writePath(List<long[]> path, java.io.DataOutputStream out) throws java.io.IOException {
            RouteSync.writePoints(path, out);
        }

        @Override
        List<long[]> readPath(java.io.DataInputStream in) throws java.io.IOException {
            return RouteSync.readPoints(in);
        }

        @Override
        boolean endsAt(List<long[]> path, CableRouter.End a, CableRouter.End b) {
            return !path.isEmpty() && Router.at(path.get(0), end(a)) && Router.at(path.get(path.size() - 1), end(b));
        }
    };

    /** A click as a pipe's end: a port of the block clicked, a point on the pipe clicked, with snap a free port of a machine
     *  beside a surface clicked (snapToPort), else a point on that surface (surfacePoint). In a voxel block a port is a pipe's own free
     *  end; one that is taken, or a burst pipe's, is a place on that pipe. No route starts on a burst pipe. */
    private static RoutePlacer.Click endAt(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye, int tier,
                                           KitSpec spec, RoutePlacer.Plan plan, boolean snap) {
        FluidDevice.FluidPort fp = portNear(level, pos, face, hit);
        // (a port coupled already, to a pipe's end or another device's flange, is one a new pipe couldn't join:
        // AdventurAgent saw a second route to a tank's piped port "give up" instead of saying so)
        boolean taken = fp != null && mods.eln.fluid.FluidPlacement.coupled(level, fp);
        // (an old pipe seen along its length at a block's border: the outline, wider than the pipe, shows its end's face there.
        // AdventurAgent: "Port already connected", one aim in seven on a plain pipe)
        boolean own = fp != null && level.getBlockEntity(pos) instanceof VoxelNodeEntity;
        if (taken && !own) return RoutePlacer.Click.refused(mods.eln.i18n.I18N.tr(PORT_TAKEN));
        PipeRouter.End port = fp == null ? null : endOf(pos, fp);
        boolean burst = own && burstAt(RouteView.live(level), pos, new long[]{port.x(), port.y(), port.z()});
        if (own && (taken || burst)) port = null;
        if (port == null && (port = devicePort(level, pos, hit, eye)) != null && portTaken(level, pos, hit, eye))
            return RoutePlacer.Click.refused(mods.eln.i18n.I18N.tr(PORT_TAKEN));
        if (port != null) return new RoutePlacer.Click(end(port), null, true, true, null);
        long[] join = joinPoint(level, pos, hit, eye);
        // (a route's finish on one is refused with the route, joinError, as every join is)
        if (join == null ? burst : plan == null && burstAt(RouteView.live(level), pos, join)) return RoutePlacer.Click.none(CANT_JOIN + VoxelNode.BURST_THERE);
        if (join == null && taken) return RoutePlacer.Click.refused(mods.eln.i18n.I18N.tr(PORT_TAKEN));   // (nowhere on it to join: too short)
        if (join != null) return new RoutePlacer.Click(new CableRouter.End(join[0], join[1], join[2], -1, -1), join, false, false, null, null, under(level, pos, join));
        int bore = pipe(spec, tier).grid();
        if (snap) {
            Snapped s = snapToPort(level, pos, face, hit, eye, bore, plan);
            if (s != null) return new RoutePlacer.Click(end(s.at), null, true, true, null, s.name, 0);
        }
        return surfaceClick(level, pos, face, hit, bore);
    }

    /** A click as a point on the surface clicked (surfacePoint). */
    private static RoutePlacer.Click surfaceClick(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit, int bore) {
        PipeRouter.End at = surfacePoint(RouteView.obstacles(level), pos, face, hit, bore);
        return at == null ? RoutePlacer.Click.none(mods.eln.i18n.I18N.tr("No room for a pipe there")) : new RoutePlacer.Click(end(at), null, false, false, null);
    }

    /**
     * endAt from the client's world alone (Spec.localEnd): on a plain block with no machine where endAt looks for one beside
     * it (snapToPort). Null on a voxel block, a machine, its ghost blocks or a station, where a port, an old pipe or a sensor
     * may take the click, and beside all but the first: the server knows.
     */
    private static RoutePlacer.Click localEnd(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit, int bore) {
        if (mayPort(level, pos)) return null;
        for (CablePlacer.Near near : CablePlacer.nearPorts(pos, face, hit.x - pos.getX(), hit.y - pos.getY(), hit.z - pos.getZ()))
            if (mayPort(level, near.at()) && !(level.getBlockState(near.at()).getBlock() instanceof VoxelNodeBlock)) return null;
        return surfaceClick(level, pos, face, hit, bore);
    }

    /** May the block have a port or a pipe (what FluidPlacement.portsAt finds on the server)? */
    private static boolean mayPort(Level level, BlockPos pos) {
        var b = level.getBlockState(pos).getBlock();
        return b instanceof mods.eln.node.NodeBlock || b instanceof mods.eln.ghost.GhostBlock
            || level.getBlockEntity(pos) instanceof mods.eln.fluid.FluidPlacement.PortBlockEntity;
    }

    /** Half the width of the pipe, or tee, at a join point in the block at pos (voxels). */
    private static int under(Level level, BlockPos pos, long[] join) {
        int h = 0;
        if (level.getBlockEntity(pos) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n) {
            int x = (int) (join[0] - pos.getX() * 16L), y = (int) (join[1] - pos.getY() * 16L), z = (int) (join[2] - pos.getZ() * 16L);
            for (VoxelPart p : n.parts) {
                if (p instanceof PipePart q && q.passes(x, y, z)) h = Math.max(h, q.bore() / 2);
                if (p instanceof JunctionPart q && q.x == x && q.y == y && q.z == z) h = Math.max(h, q.bore() / 2 + 1);
            }
        }
        return h;
    }

    /**
     * A pipe's cell of a hit on face (Spec.cell): two voxels wide across the face, cut where the nearest of a surface end's
     * points changes (surfacePoint: halfway between two, at 4 m + 2 voxels), which a cable's cells straddle. Along the face's
     * normal the nearest voxel, which surfacePoint goes by: a hit a hair either side of the face is one cell, and faces a
     * voxel apart are two.
     */
    static net.minecraft.core.Vec3i cell(net.minecraft.world.phys.Vec3 hit, Direction face) {
        int n = face.getAxis().ordinal();
        return new net.minecraft.core.Vec3i(n == 0 ? voxel(hit.x) : across(hit.x), n == 1 ? voxel(hit.y) : across(hit.y), n == 2 ? voxel(hit.z) : across(hit.z));
    }

    /** The voxel plane a face hit at v (blocks) lies on. */
    private static int voxel(double v) {
        return (int) Math.round(v * 16);
    }

    private static int across(double v) {
        return (int) Math.floor(v * 16 / CELL);
    }

    private static final int CELL = PipeRouter.LATTICE / 2;

    /** The middle of a hit's cell (blocks). */
    private static net.minecraft.world.phys.Vec3 middle(net.minecraft.world.phys.Vec3 hit, Direction face) {
        net.minecraft.core.Vec3i c = cell(hit, face);
        int n = face.getAxis().ordinal();
        return new net.minecraft.world.phys.Vec3(n == 0 ? c.getX() / 16.0 : (c.getX() + 0.5) * CELL / 16, n == 1 ? c.getY() / 16.0 : (c.getY() + 0.5) * CELL / 16,
            n == 2 ? c.getZ() / 16.0 : (c.getZ() + 0.5) * CELL / 16);
    }

    /** The port a click beside it goes to, and its name (FluidPort.label; null: it has none). */
    private record Snapped(PipeRouter.End at, String name) {
    }

    /**
     * A click on a surface near a machine beside it: the machine's free port within CablePlacer.PORT_REACH of the point
     * clicked, the nearest, as a cable's click goes to a terminal (CablePlacer.snapToPort; the same neighbours: nearPorts).
     * Of the ports on each neighbour's face toward the click. Passed over, so that the click stays a point on the surface:
     * a port that is taken, one a pipe of this bore can't leave (PipeRouter.open: an old pipe in front of it), and every
     * port of the machine the route starts on (from a tank's high port down to the floor, it is not the low one that is
     * meant). Not a pipe's own end in a voxel block, and not for a click on a part or device of one. Null if there is none.
     */
    private static Snapped snapToPort(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye, int bore,
                                      RoutePlacer.Plan plan) {
        if (hit == null) return null;
        if (level.getBlockEntity(pos) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n) {
            VoxelNode.Aimed on = n.met(eye, hit).what();
            if (on.part() >= 0 || on.element() >= 0) return null;
        }
        // (measured from the hit's cell, as a surface end's point is: the preview and a click in one cell go to one port)
        var from = middle(hit, face);
        Object started = plan == null ? null : startMachine(level, plan);
        Snapped best = null;
        double bd = CablePlacer.PORT_REACH;
        for (CablePlacer.Near near : CablePlacer.nearPorts(pos, face, from.x - pos.getX(), from.y - pos.getY(), from.z - pos.getZ())) {
            FluidDevice device = mods.eln.fluid.FluidPlacement.deviceAt(level, near.at());
            if (device == null || device.machine() == started) continue;
            int toward = near.d().getOpposite().get3DDataValue();
            List<FluidDevice.FluidPort> ports = mods.eln.fluid.FluidPlacement.portsAt(level, near.at()).stream().filter(p -> p.face() == toward).toList();
            for (FluidDevice.FluidPort p : ports) {
                PipeRouter.End e = endOf(near.at(), p);
                double d = from.distanceTo(PortAt.pointOf(p));
                if (d > bd || best != null && d == bd || mods.eln.fluid.FluidPlacement.coupled(level, p) || !PipeRouter.open(RouteView.obstacles(level), bore, e)) continue;
                best = new Snapped(e, p.label());
                bd = d;
            }
        }
        return best;
    }

    /** The machine (FluidDevice.machine) whose port the route starts at, or null. */
    private static Object startMachine(Level level, RoutePlacer.Plan plan) {
        CableRouter.End s = plan.start;
        if (s.dir() < 0) return null;
        FluidDevice d = mods.eln.fluid.FluidPlacement.deviceAt(level, behind(s));
        return d == null ? null : d.machine();
    }

    /** The pipe a plan lays: its spec (a pipe kit's: KitSupply.spec), or the old tier's (callers without one). */
    static PipeSpec pipe(KitSpec spec, int tier) {
        return spec instanceof PipeSpec p ? p : PipeSpec.ofTier(tier);
    }

    /** The joins where the route meets old pipes (the cut moves one to where the route leaves the old pipe: joined). */
    static List<long[]> joins(RoutePlacer.Routed<?> r) {
        List<long[]> joins = new ArrayList<>();
        if (r.startJoin() != null) joins.add(r.startJoin());
        if (r.endJoin() != null) joins.add(r.endJoin());
        return joins;
    }

    /** The most points and the greatest length (voxels) of a route the gate looks at. Against a client that sends anything:
     *  no player's route comes near them (it goes as far as the search gets in its time, at most 64 waypoints). */
    static final int MAX_POINTS = 4096, MAX_LENGTH = 1024 * 16;

    /**
     * The server's gate for a pipe route (CablePlacer.validated is a cable's): the raw route (start to end through the
     * waypoints, as searched, before the cut at its joins) may be laid as it is, by this player, in the live world, now?
     * Checked: its size, every block it reaches loaded, the route replayed by the router's own rule (PipeRouter.replay)
     * from the plan's start, through its waypoints, to its end; the cut at its joins, and that it joins there and crosses
     * neither old pipe, as a search's route is (joined); the player allowed to build in each block it lays in. The route to
     * lay, its length recomputed from it (the kit's charge), or why not. Laying then checks each piece against what the
     * blocks use (Laying.lay).
     */
    static RoutePlacer.Routed<List<long[]>> validated(ServerLevel level, net.minecraft.world.entity.player.Player player, PipeSpec spec, CableRouter.End start,
                                                      long[] startJoin, List<CableRouter.End> wps, CableRouter.End end, long[] endJoin, List<long[]> raw) {
        String no = RoutePlacer.unready(level, raw, MAX_POINTS, MAX_LENGTH, mods.eln.i18n.I18N.tr("the route is too long"));
        if (no != null) return new RoutePlacer.Routed<>(no, 0, null);
        RoutePlacer.Routed<List<long[]>> r = given(RouteView.live(level), spec, start, startJoin, wps, end, endJoin, raw);
        if (r.error() != null) return r;
        List<BlockPos> at = new ArrayList<>();
        for (List<Long> b : PipeRouter.perBlock(r.path()).keySet()) at.add(new BlockPos(b.get(0).intValue(), b.get(1).intValue(), b.get(2).intValue()));
        no = RoutePlacer.mayNotBuild(level, player, at);
        return no == null ? r : new RoutePlacer.Routed<>(no, 0, null);
    }

    /** The gate's look at a given route (raw) by itself, over view: by the router's rule, cut at its joins and joining there;
     *  the route to lay, or why not (validated). */
    static RoutePlacer.Routed<List<long[]>> given(RouteView view, PipeSpec spec, CableRouter.End start, long[] startJoin, List<CableRouter.End> wps, CableRouter.End end,
                                                  long[] endJoin, List<long[]> raw) {
        RoutePlacer.Routed<List<long[]>> burst = burstStart(view, start);
        if (burst != null) return burst;
        return new Joined(view, spec, startJoin, endJoin) {
            @Override
            PipeRouter.Result over(PipeRouter.Space s) {
                String why = PipeRouter.replay(s, spec.grid(), end(start), ends(wps), end(end), raw);
                return new PipeRouter.Result(why == null ? raw : null, why);
            }
        }.given();
    }

    /** validated for GameTests: why the raw route may not be laid, or what would be laid (text). */
    public static String validatedForTests(ServerLevel level, net.minecraft.world.entity.player.Player player, int tier, PipeRouter.End start, long[] startJoin,
                                           List<PipeRouter.End> wps, PipeRouter.End end, long[] endJoin, List<long[]> raw) {
        return text(validated(level, player, PipeSpec.ofTier(tier), end(start), startJoin, wps.stream().map(PipePlacer::end).toList(), end(end), endJoin, raw));
    }

    /** The search's own route in the live world for GameTests (text), its raw points put into raw. */
    public static String routedForTests(Level level, int tier, PipeRouter.End start, long[] startJoin, List<PipeRouter.End> wps, PipeRouter.End end,
                                        long[] endJoin, List<long[]> raw) {
        return routedForTests(RouteView.live(level), tier, start, startJoin, wps, end, endJoin, raw);
    }

    /** ... over view. */
    public static String routedForTests(RouteView view, int tier, PipeRouter.End start, long[] startJoin, List<PipeRouter.End> wps, PipeRouter.End end,
                                        long[] endJoin, List<long[]> raw) {
        var r = ROUTE.route(view, tier, null, end(start), startJoin, wps.stream().map(PipePlacer::end).toList(), end(end), endJoin,
            PipeRouter.TIME_BUDGET_MS);
        raw.clear();
        if (r.raw() != null) raw.addAll(r.raw());
        return text(r);
    }

    /** "ok", the length, the points laid and the joins; or why not. */
    private static String text(RoutePlacer.Routed<List<long[]>> r) {
        return r.error() != null ? r.error() : "ok " + r.length() + " " + r.path().stream().map(java.util.Arrays::toString).toList() + " joins "
            + java.util.Arrays.toString(r.startJoin()) + " " + java.util.Arrays.toString(r.endJoin());
    }

    /** What a join is refused with, before why (VoxelNode.joinError): at the route's finish, and a click to start one; at the
     *  start of a route already on. */
    private static final String CANT_JOIN = "Can't join there: ", CANT_JOIN_START = "Can't join at the start: ";

    /** Is a pipe at that point (world voxels) of the block at b burst? */
    private static boolean burstAt(RouteView view, BlockPos b, long[] p) {
        return VoxelNode.burstAt(view.parts(b), (int) (p[0] - b.getX() * 16L), (int) (p[1] - b.getY() * 16L), (int) (p[2] - b.getZ() * 16L));
    }

    /** Why no route goes on from start, or null: a pipe's free end that has burst since (a join there: joinError). */
    private static RoutePlacer.Routed<List<long[]>> burstStart(RouteView view, CableRouter.End start) {
        if (start.dir() < 0 || !burstAt(view, behind(start), new long[]{start.x(), start.y(), start.z()})) return null;
        return RoutePlacer.Routed.said(CANT_JOIN_START + VoxelNode.BURST_THERE);
    }

    /** The block a port is on: its point is on the block's face, a voxel back is in it. */
    private static BlockPos behind(CableRouter.End port) {
        int[] out = CableRouter.DV[port.dir()];
        return new BlockPos((int) Math.floorDiv(port.x() - out[0], 16), (int) Math.floorDiv(port.y() - out[1], 16), (int) Math.floorDiv(port.z() - out[2], 16));
    }

    /** A pipe route with its joins on old pipes (or none): what the tries (JoinLoop) ask of it. */
    private abstract static class Joined extends JoinLoop<List<long[]>> {
        private final RouteView view;
        private final PipeSpec spec;
        private final long[] startJoin, endJoin;
        private final JoinRun sj, ej;
        final PipeLegs own;

        Joined(RouteView view, PipeSpec spec, long[] startJoin, long[] endJoin) {
            this(view, spec, startJoin, endJoin, new PipeLegs(spec));
        }

        private Joined(RouteView view, PipeSpec spec, long[] startJoin, long[] endJoin, PipeLegs own) {
            super("pipe", false, own);
            this.own = own;
            this.view = view;
            this.spec = spec;
            this.startJoin = startJoin;
            this.endJoin = endJoin;
            sj = startJoin == null ? null : JoinRun.pipe(view, startJoin);
            ej = endJoin == null ? null : JoinRun.pipe(view, endJoin);
        }

        /** The route over the world s as it may use it: a search's, or a given one if it keeps the router's rule. */
        abstract PipeRouter.Result over(PipeRouter.Space s);

        @Override
        final RoutePlacer.Routed<List<long[]>> route(boolean free, boolean onFace, boolean again) {
            PipeRouter.Result r = over(space(free));
            if (r.error != null) return new RoutePlacer.Routed<>(r.error, 0, null);
            List<long[]> pts = r.points;
            if (sj != null && pts != null) pts = sj.trimHead(pts);
            if (ej != null && pts != null) pts = ej.trimTail(pts);
            if (pts == null) return RoutePlacer.Routed.said(RoutePlacer.INSIDE);
            long[] from = startJoin == null ? null : joinAt(pts.get(0)), to = endJoin == null ? null : joinAt(pts.get(pts.size() - 1));
            return new RoutePlacer.Routed<>(null, new PipeRouter.Result(pts, null).length(), pts, from, to).withRaw(r.points);
        }

        /** The world as such a route reads it: free through the old pipe near the joins (free) or not, and round the joins. */
        private PipeRouter.Space space(boolean free) {
            RouteView v = view;
            if (free && sj != null) v = sj.freeing(v);
            if (free && ej != null) v = ej.freeing(v);
            // (the two cubes are freed in either order alike: obstacles are boxes, so a box is blocked by what it overlaps
            // outside both)
            PipeRouter.Space sp = RouteView.obstacles(v);
            if (startJoin != null) sp = RouteView.freeAround(sp, startJoin, PipePart.JOIN_CLEAR);
            if (endJoin != null) sp = RouteView.freeAround(sp, endJoin, PipePart.JOIN_CLEAR);
            if (sj == null && ej == null) return sp;
            // (and it doesn't rest against the old pipe it joins, near the join: the soft support drew it along beside it)
            RouteView rv = view;
            if (sj != null) rv = sj.unresting(rv);
            if (ej != null) rv = ej.unresting(rv);
            PipeRouter.Space blocked = sp, rest = RouteView.obstacles(rv);
            return new PipeRouter.Space() {
                @Override
                public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                    return blocked.blocked(x0, y0, z0, x1, y1, z1);
                }

                @Override
                public boolean rests(long x0, long y0, long z0, long x1, long y1, long z1) {
                    return rest.blocked(x0, y0, z0, x1, y1, z1);
                }
            };
        }

        @Override
        final boolean crosses(RoutePlacer.Routed<List<long[]>> r) {
            int h = spec.grid() / 2;   // (a pipe's box: its centre line grown by half its bore)
            boolean s = sj != null, e = ej != null;
            return s && sj.crosses(r.path(), null, s, e, h, h, 0) || e && ej.crosses(r.path(), null, s, e, h, h, 0);
        }

        /** The junctions where the route meets the old pipes, checked now (the cut moves them off the click), so the preview
         *  and the click refuse alike, with the reason. */
        @Override
        final RoutePlacer.Routed<List<long[]>> joining(RoutePlacer.Routed<List<long[]>> r) {
            for (long[] j : new long[][]{r.startJoin(), r.endJoin()}) {
                // (the route passes through the joined pipe's block again, over or under the old pipe: it crosses it,
                // as a cable route coming back across its cable; AdventurAgent read "doesn't end in the pipe's block")
                if (j != null && piecesIn(r.path(), j) > 1) return new RoutePlacer.Routed<>(crosses, 0, null);
                String err = j == null ? null : joinError(view, spec, r.path(), j);
                if (err != null) return RoutePlacer.Routed.said((j == r.startJoin() ? CANT_JOIN_START : CANT_JOIN) + err);
            }
            return r;
        }
    }

    /** How many pieces of the route lie in join j's block. */
    static int piecesIn(List<long[]> pts, long[] j) {
        List<int[]> mine = PipeRouter.perBlock(pts).get(List.of(Math.floorDiv(j[0], 16), Math.floorDiv(j[1], 16), Math.floorDiv(j[2], 16)));
        return mine == null ? 0 : mine.size();
    }

    /** Why the route's piece in join j's block can't join the old pipe at j (VoxelNode.joinError, on the view), or null. */
    static String joinError(RouteView view, PipeSpec spec, List<long[]> pts, long[] j) {
        BlockPos b = new BlockPos((int) Math.floorDiv(j[0], 16), (int) Math.floorDiv(j[1], 16), (int) Math.floorDiv(j[2], 16));
        List<int[]> mine = PipeRouter.perBlock(pts).get(List.of((long) b.getX(), (long) b.getY(), (long) b.getZ()));
        if (mine == null || mine.size() != 1) return "the route doesn't end in the pipe's block";   // (more than one: crosses, joined)
        RouteView.Voxels vx = view.voxels(b);
        return VoxelNode.joinError(view.parts(b), vx == null ? null : vx.used(), new PipePart(spec, mine.get(0)), (int) (j[0] - b.getX() * 16L),
            (int) (j[1] - b.getY() * 16L), (int) (j[2] - b.getZ() * 16L));
    }

    /**
     * A route end on an old pipe as a join: the point, or null on a block's face plane (the route cut there, at the old
     * pipe's end on the face: the two ends meet across the face as ports, no junction).
     */
    // (a cut at the old pipe's end inside a block is a join at its end, as clicking that end was: a junction with two
    // arms, not a plain straight continuation; that would mean lengthening the old piece, its fluid node and id, instead
    // of adding one)
    static long[] joinAt(long[] p) {
        for (int a = 0; a < 3; a++) if (Math.floorMod(p[a], 16) == 0) return null;
        return p;
    }

    /** A pipe end as RoutePlacer's (attach -1, dir as a face), and back. */
    static CableRouter.End end(PipeRouter.End e) {
        return new CableRouter.End(e.x(), e.y(), e.z(), -1, e.dir());
    }

    static PipeRouter.End end(CableRouter.End e) {
        return new PipeRouter.End(e.x(), e.y(), e.z(), e.dir());
    }

    static List<PipeRouter.End> ends(List<CableRouter.End> es) {
        List<PipeRouter.End> out = new ArrayList<>(es.size());
        for (CableRouter.End e : es) out.add(end(e));
        return out;
    }

    /**
     * The point a pipe of this bore would start, pass or end at for a click on a block's face: on the pipe lattice, as near
     * the face as the lattice allows (it lies along the floor or wall clicked: in the block in front, or on a slab, a stair's
     * step in the block itself, where a run along it lies too) and nearest the clicked point across it; never in a face
     * plane. Null if a pipe there would hit something.
     */
    static PipeRouter.End surfacePoint(PipeRouter.Space space, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit, int bore) {
        BlockPos at = pos.relative(face);
        long[] base = {at.getX() * 16L, at.getY() * 16L, at.getZ() * 16L};
        double[] h = {hit.x * 16, hit.y * 16, hit.z * 16};
        int n = face.getAxis().ordinal(), out = face.getAxisDirection().getStep();   // (X 0, Y 1, Z 2)
        long[] p = new long[3];
        int lattice = PipeRouter.LATTICE;
        for (int a = 0; a < 3; a++) {
            if (a == n) p[a] = base[a] + (out > 0 ? lattice : 16 - lattice);
            else {
                long v = Math.round((h[a] - base[a]) / lattice) * lattice;
                p[a] = base[a] + Math.max(lattice, Math.min(16 - lattice, v));
            }
        }
        long r = bore / 2, inFront = p[n];
        // (the first lattice point off the face itself where the pipe is clear of it, if there is room: not in a chest's block)
        p[n] = out * Math.ceilDiv(out * (long) voxel(h[n] / 16) + r, (long) lattice) * lattice;
        if (Math.floorMod(p[n], 16) == 0 || out * (inFront - p[n]) < 0 || space.blocked(p[0] - r, p[1] - r, p[2] - r, p[0] + r, p[1] + r, p[2] + r)) p[n] = inFront;
        if (space.blocked(p[0] - r, p[1] - r, p[2] - r, p[0] + r, p[1] + r, p[2] + r)) return null;
        return new PipeRouter.End(p[0], p[1], p[2], -1);
    }

    public static PipeRouter.End surfacePointForTests(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit, int bore) {
        return surfacePoint(RouteView.obstacles(level), pos, face, hit, bore);
    }

    /** Drop the player's route if it is a pipe's (tests: mock players share one UUID). */
    public static void forget(UUID player) {
        RoutePlacer.forget(player, ROUTE);
    }

    /** The port on this block's face, if any (a device's flange, or a pipe's end on that face), as a routing end
     *  leaving the face. */
    static PipeRouter.End portAt(Level level, BlockPos pos, Direction face) {
        return portAt(level, pos, face, null);
    }

    /**
     * The device port on that face of the block; of several on one face (the 230V compressor's IN and OUT flanges,
     * 2026-11-07), the one nearest the clicked point hit (world coordinates; null: the first).
     */
    static PipeRouter.End portAt(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit) {
        FluidDevice.FluidPort p = portNear(level, pos, face, hit);
        return p == null ? null : endOf(pos, p);
    }

    /** The port portAt picks on that face of the block (nearest hit), or null. */
    static FluidDevice.FluidPort portNear(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit) {
        List<FluidDevice.FluidPort> ports = mods.eln.fluid.FluidPlacement.portsAt(level, pos);
        boolean voxel = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level)) instanceof VoxelNode;
        // (none on the face clicked, the click on the model inside the block rather than on its face: the side port
        // nearest the click, of any side. Baughn 2026-11-09: a tank box's blocks are its round shell, so a corner
        // block's side faces are empty air, and a click on the shell there hit a face of a step of it)
        boolean inside = hit != null && switch (face) {
            case EAST -> hit.x < pos.getX() + 1 - 1e-4;
            case WEST -> hit.x > pos.getX() + 1e-4;
            case SOUTH -> hit.z < pos.getZ() + 1 - 1e-4;
            case NORTH -> hit.z > pos.getZ() + 1e-4;
            case UP -> hit.y < pos.getY() + 1 - 1e-4;
            case DOWN -> hit.y > pos.getY() + 1e-4;
        };
        boolean onFace = false;
        for (FluidDevice.FluidPort p : ports) onFace |= p.face() == face.get3DDataValue();
        // (only for devices: inside a voxel block a click on a pipe's body is a join or a waypoint, never its end on
        // another face, which already couples to the next block)
        boolean anySide = !onFace && inside && !voxel;
        FluidDevice.FluidPort best = null;
        double bestD = Double.MAX_VALUE;
        for (FluidDevice.FluidPort p : ports) {
            if (anySide ? p.face() < 2 || p.face() > 5 : p.face() != face.get3DDataValue()) continue;
            if (hit == null) return p;
            PipeRouter.End e = endOf(pos, p);
            double d = Math.pow(e.x() / 16.0 - hit.x, 2) + Math.pow(e.y() / 16.0 - hit.y, 2) + Math.pow(e.z() / 16.0 - hit.z, 2);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    /** Port p of the block at pos as a routing end leaving its face (world voxels). */
    static PipeRouter.End endOf(BlockPos pos, FluidDevice.FluidPort p) {
        Direction pf = Direction.from3DDataValue(p.face());
        int u = p.at() / 17, w = p.at() % 17;
        long bx = pos.getX() * 16L, by = pos.getY() * 16L, bz = pos.getZ() * 16L;
        long x, y, z;
        switch (pf.getAxis()) {
            case Y -> { x = bx + u; z = bz + w; y = by + (pf == Direction.UP ? 16 : 0); }
            case Z -> { x = bx + u; y = by + w; z = bz + (pf == Direction.SOUTH ? 16 : 0); }
            default -> { y = by + u; z = bz + w; x = bx + (pf == Direction.EAST ? 16 : 0); }
        }
        return new PipeRouter.End(x, y, z, dirOf(pf));
    }

    /**
     * The port of a pipe sensor device under the crosshair (PipeTransmitterElement.port: inside the block, over the
     * device), as a routing end any way round (Baughn 2026-11-02: pipe is laid from the sensor to the pipe to measure),
     * or null. A route ends there capped, as at any inner end.
     */
    static PipeRouter.End devicePort(Level level, BlockPos pos, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye) {
        var t = deviceAt(level, pos, hit, eye);
        if (t == null) return null;
        int[] p = t.port();
        return new PipeRouter.End(pos.getX() * 16L + p[0], pos.getY() * 16L + p[1], pos.getZ() * 16L + p[2], -1);
    }

    /** The pipe sensor device under the crosshair (VoxelPick, by the line of sight from eye; null: the point hit), or null. */
    static mods.eln.sixnode.pipetransmitter.PipeTransmitterElement deviceAt(Level level, BlockPos pos, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye) {
        if (hit == null || !(level.getBlockEntity(pos) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode n)) return null;
        int el = n.aimed(eye, hit).element();
        return el >= 0 && n.getElement(el) instanceof mods.eln.sixnode.pipetransmitter.PipeTransmitterElement t ? t : null;
    }

    /** A port that already has a pipe (a machine's flange coupled to a pipe end, a pipe sensor's port with its pipe): no
     *  second route starts or ends there (a lab test: clicking the device twice laid a second pipe beside the first). */
    static final String PORT_TAKEN = "Port already connected";

    static boolean portTaken(Level level, BlockPos pos, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye) {
        var t = deviceAt(level, pos, hit, eye);
        return t != null && t.pipe() != null;
    }

    /** Route from start to end (ports, or a device's port) and lay it (GameTests). Null if done, else why not. */
    public static String routeForTests(Level level, int tier, PipeRouter.End start, PipeRouter.End end) {
        var r = PipeRouter.route(RouteView.obstacles(level), PipeSpec.ofTier(tier).grid(), start, List.of(), end);
        return r.error != null ? r.error : lay(level, tier, r.points, null);
    }

    public static PipeRouter.End devicePortForTests(Level level, BlockPos pos, net.minecraft.world.phys.Vec3 hit) {
        return devicePort(level, pos, hit, null);
    }

    /** Route from a port to join a pipe at join (world voxels) and lay it (GameTests). Null if done, else why not. */
    public static String routeAndJoinForTests(Level level, int tier, PipeRouter.End start, long[] join) {
        var r = PipeRouter.route(RouteView.freeAround(RouteView.obstacles(level), join, PipePart.JOIN_CLEAR), PipeSpec.ofTier(tier).grid(), start, List.of(),
            new PipeRouter.End(join[0], join[1], join[2], -1));
        if (r.error != null) return r.error;
        return layJoined(level, tier, r.points, join, null);
    }

    /** Lay a route's pieces with placing forced to fail at piece failAt (GameTests: nothing may stay laid). */
    public static String layFailingForTests(Level level, int tier, List<long[]> points, int failAt) {
        List<BlockPos> at = new ArrayList<>();
        List<VoxelPart> parts = new ArrayList<>();
        pieceParts(PipeSpec.ofTier(tier), PipeRouter.perBlock(points), at, parts);
        return Laying.layFailingAtForTests(level, at, parts, failAt < 0 ? parts.size() + failAt : failAt);
    }

    /** Check two pipe pieces in one block as one route (GameTests: a route may not cross itself). */
    public static String checkTwoForTests(Level level, BlockPos pos, int tier, int[] a, int[] b) {
        return Laying.check(level, List.of(pos, pos), List.of(new PipePart(tier, a), new PipePart(tier, b)));
    }

    public static long[] joinPointForTests(Level level, BlockPos pos, net.minecraft.world.phys.Vec3 hit) {
        return joinPoint(level, pos, hit, null);
    }

    /** ... as a real player's click, traced from eye. */
    public static long[] joinPointForTests(Level level, BlockPos pos, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye) {
        return joinPoint(level, pos, hit, eye);
    }

    public static PipeRouter.End portAtForTests(Level level, BlockPos pos, Direction face) {
        return portAt(level, pos, face);
    }

    /** (for tests) the port nearest a point on the face (world coordinates). */
    public static PipeRouter.End portAtForTests(Level level, BlockPos pos, Direction face, net.minecraft.world.phys.Vec3 hit) {
        return portAt(level, pos, face, hit);
    }

    /** A face's router direction: its 3D value (pipes and cables index directions alike, CableRouter.DV). */
    static int dirOf(Direction f) {
        return f.get3DDataValue();
    }

    /** A kit used on a block face: start, extend or finish a route (RoutePlacer). Returns false only for a sneak-click with no route. */
    public static boolean use(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, ItemStack kit, net.minecraft.world.phys.Vec3 hit) {
        return use(player, level, pos, face, KitSupply.of(kit), hit, player.isSecondaryUseActive());
    }

    /** The same, laid from a supply (a kit, or several taken as one); sneak: the click takes back a waypoint or cancels. */
    public static boolean use(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, KitSupply kit, net.minecraft.world.phys.Vec3 hit,
                              boolean sneak) {
        return RoutePlacer.use(player, level, pos, face, kit, hit, sneak);
    }

    /** Is a pipe route being laid by this player? */
    public static boolean active(UUID player) {
        return RoutePlacer.active(player, ROUTE);
    }

    /** The point on the pipe under the crosshair where a route could join it (world voxels: a lattice point on its
     *  centre line, inside the block), or null. */
    static long[] joinPoint(Level level, BlockPos pos, net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye) {
        if (hit == null || !(level.getBlockEntity(pos) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode n)) return null;
        VoxelPick.Met met = n.met(eye, hit);   // (the pipe by the line of sight, and where that line met it)
        double hx = met.x() * 16, hy = met.y() * 16, hz = met.z() * 16;
        int idx = met.what().part();
        if (idx < 0 || !(n.parts.get(idx) instanceof PipePart pipe)) return null;
        long[] best = null;
        double bd = Double.MAX_VALUE;
        for (int x = 4; x <= 12; x += 4)
            for (int y = 4; y <= 12; y += 4)
                for (int z = 4; z <= 12; z += 4) {
                    if (!pipe.passes(x, y, z) || n.fittingAt(x, y, z)) continue;
                    double d = (x - hx) * (x - hx) + (y - hy) * (y - hy) + (z - hz) * (z - hz);
                    if (d < bd) {
                        bd = d;
                        best = new long[]{pos.getX() * 16L + x, pos.getY() * 16L + y, pos.getZ() * 16L + z};
                    }
                }
        return best;
    }

    /** Lay a route that ends joining a pipe at join (world voxels): the last block's piece goes in as a junction. */
    public static String layJoined(Level level, int tier, List<long[]> points, long[] join, net.minecraft.world.entity.player.Player player) {
        return layJoined(level, PipeSpec.ofTier(tier), points, join == null ? List.of() : List.of(join), player);
    }

    /**
     * Lay a route whose ends may join old pipes (world voxel points: a start on a pipe, a finish on one): each join
     * block's piece goes in as a junction, in the same all-or-nothing lay as the other pieces (Laying: every junction
     * and every other piece is checked before anything is laid).
     */
    public static String layJoined(Level level, PipeSpec spec, List<long[]> points, List<long[]> joins, net.minecraft.world.entity.player.Player player) {
        Pieces p = pieces(spec, points, joins);
        String no = p.alone();
        return no != null ? no : Laying.lay(level, p.at(), p.parts(), p.joins(), player);   // (all or nothing, the junctions too)
    }

    /** A route cut into what is laid: a junction with its piece in each join's block, and the other pieces (parts, each in
     *  the block at the same index of at); or why it can't be (error). */
    record Pieces(String error, List<Laying.Join> joins, List<BlockPos> at, List<VoxelPart> parts) {
        /** Where they first cross each other or themselves, as the lay says it, or null; a join's piece too (the only one of
         *  the route in its block). */
        String crossing() {
            String why = Laying.checkAlone(at, parts);
            for (Laying.Join j : joins) if (why == null && Laying.loop(j.part()) != null) why = Laying.crossesAt(j.pos());
            return why;
        }

        /** What a lay refuses of them by themselves, whatever the world (Laying.checkAlone), or null. */
        String alone() {
            return error != null ? error : crossing();
        }
    }

    static Pieces pieces(PipeSpec spec, List<long[]> points, List<long[]> joins) {
        var pieces = PipeRouter.perBlock(points);
        List<Laying.Join> js = new ArrayList<>();
        List<BlockPos> jbs = new ArrayList<>(), at = new ArrayList<>();
        List<VoxelPart> parts = new ArrayList<>();
        for (long[] join : joins) {
            BlockPos jb = new BlockPos((int) Math.floorDiv(join[0], 16), (int) Math.floorDiv(join[1], 16), (int) Math.floorDiv(join[2], 16));
            if (jbs.contains(jb)) return new Pieces("it starts and ends on the same pipe block", js, at, parts);
            List<int[]> mine = pieces.remove(List.of((long) jb.getX(), (long) jb.getY(), (long) jb.getZ()));
            if (mine == null || mine.size() != 1) return new Pieces("the route doesn't end in the pipe's block", js, at, parts);   // (more than one: crosses, joined)
            jbs.add(jb);
            js.add(new Laying.Join(jb, new PipePart(spec, mine.get(0)), (int) (join[0] - jb.getX() * 16L), (int) (join[1] - jb.getY() * 16L),
                (int) (join[2] - jb.getZ() * 16L)));
        }
        pieceParts(spec, pieces, at, parts);
        return new Pieces(null, js, at, parts);
    }

    /** Lay the route: one pipe part per block piece; all or nothing. */
    public static String lay(Level level, int tier, List<long[]> points, net.minecraft.world.entity.player.Player player) {
        return lay(level, PipeSpec.ofTier(tier), PipeRouter.perBlock(points), player);
    }

    static String lay(Level level, PipeSpec spec, java.util.Map<List<Long>, List<int[]>> pieces, net.minecraft.world.entity.player.Player player) {
        List<BlockPos> at = new ArrayList<>();
        List<VoxelPart> parts = new ArrayList<>();
        pieceParts(spec, pieces, at, parts);
        return Laying.lay(level, at, parts, player);   // (all or nothing)
    }

    /** One pipe part per block piece, into at and parts (in the same order). */
    static void pieceParts(PipeSpec spec, java.util.Map<List<Long>, List<int[]>> pieces, List<BlockPos> at, List<VoxelPart> parts) {
        for (var e : pieces.entrySet())
            for (int[] pts : e.getValue()) {
                at.add(new BlockPos(e.getKey().get(0).intValue(), e.getKey().get(1).intValue(), e.getKey().get(2).intValue()));
                parts.add(new PipePart(spec, pts));
            }
    }
}
