package mods.eln.node.voxel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Laying a routed cable or pipe with a kit (or a Toolbag's kits of one kind): one flow for both kinds (Baughn: cables
 * have the better UX, pipes move onto the cable flow). Right-click to start where the kind's spec finds an end (a
 * machine's connector or port, a point on an old cable or pipe for a branch, or a point on the surface clicked);
 * right-click more surfaces for waypoints; right-click a machine, a cable or pipe, or the last waypoint again to finish.
 * Sneak-click takes back the last waypoint (or cancels). The route lapses on another item in hand, a minute without a
 * click, the player too far from it, or another dimension (lapse). The plan and the clicks are here; where a click
 * ends, how a route is found and laid, and what the player reads are the kind's {@link Spec} (CablePlacer.ROUTE,
 * PipePlacer.ROUTE). The preview of the next click is KitPreview.
 */
public final class RoutePlacer {
    private RoutePlacer() {
    }

    /**
     * A click (or the aim) as a route end (Spec.endAt): the end, or null with why not (refusal; null: say nothing); the
     * point on an old cable or pipe it joins (world voxels, or null); whether a click there finishes the route (a
     * machine's connector or port; a join always finishes); whether the preview marks it as a machine's port (with no
     * end: a port is there, refused for refusal: Click.refused). name: the port's, for the player to read, where the end
     * went to one beside the point clicked (null: none). under: half the width (voxels) of the old pipe at the
     * join, for a marker to show outside it (0: none). last: this port takes the place of the last waypoint, clicked
     * again beside it (nearPort).
     */
    public record Click(CableRouter.End at, long[] join, boolean finish, boolean port, String refusal, String name, int under, boolean last) {
        public Click(CableRouter.End at, long[] join, boolean finish, boolean port, String refusal, String name, int under) {
            this(at, join, finish, port, refusal, name, under, false);
        }

        public Click(CableRouter.End at, long[] join, boolean finish, boolean port, String refusal) {
            this(at, join, finish, port, refusal, null, 0);
        }

        static Click none(String refusal) {
            return new Click(null, null, false, false, refusal);
        }

        /** A port there that this kind can't take now, and why (a pin whose cable runs on, a port already piped). */
        static Click refused(String refusal) {
            return new Click(null, null, false, true, refusal);
        }

        /** The click in text, the same for equal clicks. */
        public String key() {
            return at + java.util.Arrays.toString(join) + finish + port + refusal + name + under + last;
        }
    }

    /**
     * A route found, or why not (error); its length (voxels) and its path in the kind's own form P (cable steps, pipe
     * points); where it joins old runs at its start and end (world voxels, or null): the join clicked, or where the route
     * leaves the old run it ran inside near it (JoinRun). legs: null, or, for a cable route with waypoints while
     * cables rest on cables, where each leg but the last ends (voxels along path): a later leg may lie on an earlier one,
     * and the lay records that (OwnLegs.holders). head: the
     * voxels cut off raw's start.
     */
    record Routed<P>(String error, int length, P path, long[] startJoin, long[] endJoin, boolean sentence, P raw, double[] legs, long head) {
        Routed(String error, int length, P path) {
            this(error, length, path, null, null, false, path, null, 0);
        }

        Routed(String error, int length, P path, long[] startJoin, long[] endJoin) {
            this(error, length, path, startJoin, endJoin, false, path, null, 0);
        }

        /** No route, for a reason the player reads as it is (sentence), not after "Can't reach:". */
        static <P> Routed<P> said(String sentence) {
            return new Routed<>(sentence, 0, null, null, null, true, null, null, 0);
        }

        /** This route, its path as searched before any cut at its joins (raw: the server's gate replays it, Spec.validate). */
        Routed<P> withRaw(P r) {
            return new Routed<>(error, length, path, startJoin, endJoin, sentence, r, legs, head);
        }

        /** ... where its legs end (legs, or null) and what was cut off its start (head). */
        Routed<P> withLegs(double[] ends, long cut) {
            return new Routed<>(error, length, path, startJoin, endJoin, sentence, raw, ends, cut);
        }
    }

    /**
     * What differs between cables and pipes (P: the kind's route path). The ends are CableRouter.End for both kinds (a
     * pipe's: attach -1, dir as a face, 3D value), adapted to the kind's router inside its hooks; Router itself is shared.
     */
    abstract static class Spec<P> {
        /** "cable" or "pipe", in the player's messages. */
        final String noun;
        /** Where a route finishes, for the start message: "a device or cable", "a port or pipe". */
        final String finishAt;
        /** The route's particles (show): colour and size. */
        final int particle;
        final float particleSize;

        Spec(String noun, String finishAt, int particle, float particleSize) {
            this.noun = noun;
            this.finishAt = finishAt;
            this.particle = particle;
            this.particleSize = particleSize;
        }

        /** "Cable" or "Pipe". */
        String title() {
            return Character.toUpperCase(noun.charAt(0)) + noun.substring(1);
        }

        /** A click (click) or the preview's aim at hit on face of pos, for a kit of tier; plan: the route on (null: none yet). eye: the
         *  player's (VoxelNode.eyeOf), by which the part or device meant is picked; null: by the point hit alone. */
        abstract Click endAt(Level level, BlockPos pos, Direction face, Vec3 hit, Vec3 eye, int tier, KitSpec spec, Plan plan, boolean click);

        /** The route from start over the waypoints to end, free round the joins (or null), over view, within budgetMs. */
        abstract Routed<P> route(RouteView view, int tier, KitSpec spec, CableRouter.End start, long[] startJoin, List<CableRouter.End> wps,
                                 CableRouter.End end, long[] endJoin, long budgetMs);

        /**
         * The server's gate in front of lay (G1): may this route be laid as it is, in the live world, by this player? The
         * route to lay (its length recomputed for the kit's charge), or why not (error). The kind's own checks
         * (CablePlacer.validated, PipePlacer.validated), with those of every kind (unready, mayNotBuild); by default none
         * (tracks: routed by the server).
         */
        Routed<P> validate(ServerLevel level, Player player, Plan plan, CableRouter.End end, long[] endJoin, Routed<P> r) {
            return r;
        }

        /** Lay a route found by route (all or nothing, joins included); null if laid, else why not. */
        abstract String lay(Level level, int tier, KitSpec spec, Routed<P> r, long[] startJoin, long[] endJoin, Player player);

        /** ... knowing the route's two ends (the cable kit gives an old fitting an end was aimed at its pin then:
         *  CableRouter.End.fit, CablePlacer.lay). */
        String lay(Level level, int tier, KitSpec spec, Routed<P> r, long[] startJoin, long[] endJoin, Player player, CableRouter.End start,
                   CableRouter.End end) {
            return lay(level, tier, spec, r, startJoin, endJoin, player);
        }

        /** What a lay would refuse of the route by itself, whatever the world (Laying.checkAlone: it crosses itself, a bad
         *  piece), or null: the preview asks, so a route it shows is one the click lays. By default nothing. */
        String layCheck(Routed<P> r, int tier, KitSpec spec) {
            return null;
        }

        /** The parts a route found by route would lay, as boxes in world voxels (the preview's outline). */
        abstract List<int[]> boxes(Routed<P> r, int tier, KitSpec spec);

        /** Half the size (voxels) of the cube the preview marks a start or a waypoint with (KitPreview.marker). By default the small one. */
        int half(int tier, KitSpec spec) {
            return 1;
        }

        /** The route's polyline for its particles: {x, y, z} in world voxels, then the offset (blocks) of the leg ending there. */
        abstract List<double[]> trace(Routed<P> r);

        /** What a click there would do, after the preview's length (KitPreview.suffix; the Track Kit says it its way). */
        String suffix(boolean again, boolean join, boolean finish) {
            return KitPreview.suffix(again, join, finish);
        }

        /** Is end b the same place as a (a click there again finishes): the same point and face; the Track Kit, any face. */
        boolean sameEnd(CableRouter.End a, CableRouter.End b) {
            return same(a, b);
        }

        /** Does a sneak-click put a stop (the Track Kit), not take back a waypoint? A sneak-click on the last point still does. */
        boolean sneakMarksStops() {
            return false;
        }

        /** The cell of the crosshair's hit on face for this kind: every hit in one cell is one surface end, so the aim is
         *  resolved once a cell (KitPreview.tick) and the client knows the server's answer by it (RouteSync.Aim). By default
         *  eighths of a block, rounded as a cable's surface end is (CablePlacer.snapHit). */
        net.minecraft.core.Vec3i cell(Vec3 hit, Direction face) {
            return new net.minecraft.core.Vec3i(near(hit.x), near(hit.y), near(hit.z));
        }

        static int near(double v) {
            return (int) (CablePlacer.snapHit(v) / CableRouter.LATTICE);
        }

        /** The click on hit during a route from the client's world alone, or null where only the server knows
         *  (RouteSync.clickAt). By default it never does. */
        Click localEnd(Level level, BlockPos pos, Direction face, Vec3 hit, Vec3 eye, int tier, KitSpec spec) {
            return null;
        }

        /** Do clients preview this kind's routes and send them with their clicks (RoutePreviewDriver)? By default no. */
        boolean clientRoutes() {
            return false;
        }

        /** The points a path runs through (world voxels), of the kinds clients route (clientRoutes). */
        List<long[]> points(P path) {
            return List.of();
        }

        /** Is a placement's search kept from aim to aim and grown between them for this kind (PlacementPreview)? By default
         *  no: each aim is routed by itself. Cables' alone so far: where it is asked (KitPreview.Job, RoutePreviewDriver)
         *  the search is CablePlacer.route's over a CableSpec; a second kind that grows makes that a hook. */
        boolean grows() {
            return false;
        }

        /** The most bytes a client's path of this kind takes (more is refused unread: RouteSync.receiveClick). */
        int maxPathBytes() {
            return 0;
        }

        /** A route's path on the wire (a client's route for a click, RouteSync): by default the kind has none (tracks: the
         *  server routes them). */
        void writePath(P path, java.io.DataOutputStream out) throws java.io.IOException {
            throw new UnsupportedOperationException(noun + " routes are found by the server");
        }

        /** ... read back (bounded: a client's bytes); null: the kind takes no client routes. */
        P readPath(java.io.DataInputStream in) throws java.io.IOException {
            return null;
        }

        /** Does a client's path run from a to b (its first and last points theirs)? Else it was found for other ends
         *  than the server resolves (the client's guess, or its aim a moment before): the server routes instead. */
        boolean endsAt(P path, CableRouter.End a, CableRouter.End b) {
            return false;
        }

        /**
         * A start at a machine's or fitting's port there for a kit of tier and spec (the Toolbag's choice,
         * ToolbagItem.fitAt): the click (its end, port), a port refused (Click.refused), or null where this kind has no
         * port. By default endAt's port ends. anyVoltage: a power cable of another voltage than the device's too.
         */
        Click portStart(Level level, BlockPos pos, Direction face, Vec3 hit, Vec3 eye, int tier, KitSpec spec, boolean anyVoltage) {
            Click c = endAt(level, pos, face, hit, eye, tier, spec, null, false);
            return c.port() ? c : null;
        }

        /** A click with no route yet that this kind handles itself (cables: mending a burnt run); true if handled. */
        boolean repair(ServerPlayer player, ServerLevel level, BlockPos pos, Vec3 hit, Vec3 eye, KitSupply kit) {
            return false;
        }
    }

    /** The spec for what a supply lays. */
    static Spec<?> of(KitSupply kit) {
        return kit.track() ? TrackPlacer.ROUTE : kit.pipe() ? PipePlacer.ROUTE : CablePlacer.ROUTE;
    }

    /** A route being laid by a player. */
    static class Plan {
        /** This plan among all (RouteSync: a client's route names the plan it was found for). */
        final int id = NEXT_PLAN.incrementAndGet();
        final Spec<?> kind;
        final int tier;
        /** The kit's spec (a power cable's, a pipe's: KitSpec): a route is laid of one cable or pipe. Null for others. */
        KitSpec spec;
        final CableRouter.End start;
        /** Where it starts on an old cable or pipe (a branch: world voxels), or null. */
        final long[] startJoin;
        final Waypoints waypoints = new Waypoints();
        final net.minecraft.resources.ResourceKey<Level> dim;
        long touched;
        Plan(Spec<?> kind, int tier, KitSpec spec, CableRouter.End start, long[] startJoin, net.minecraft.resources.ResourceKey<Level> dim) {
            this.kind = kind;
            this.tier = tier;
            this.spec = spec;
            this.start = start;
            this.startJoin = startJoin;
            this.dim = dim;
        }

        /** Bumped by every change to the waypoints (an undo and a new waypoint too): a placement's search, a client's
         *  route and its copy of the plan name the waypoints they are of by it. */
        int revision() {
            return waypoints.revision();
        }

        CableRouter.End last() {
            return waypoints.isEmpty() ? start : waypoints.get(waypoints.size() - 1);
        }

        /** Does supply s lay this route (its kind, tier and spec)? */
        boolean laidBy(KitSupply s) {
            return s != null && of(s) == kind && s.tier() == tier && java.util.Objects.equals(s.spec(), spec);
        }
    }

    private static final java.util.concurrent.atomic.AtomicInteger NEXT_PLAN = new java.util.concurrent.atomic.AtomicInteger();

    /** A plan's waypoints, counting their changes (ArrayList's modCount: every add and remove). */
    static final class Waypoints extends ArrayList<CableRouter.End> {
        int revision() {
            return modCount;
        }
    }

    /** Per player: the route being laid (one, of either kind). */
    static final Map<UUID, Plan> PLANS = new java.util.concurrent.ConcurrentHashMap<>();

    /** The player's plan ends (laid, cancelled, lapsed, replaced, logout): it goes, and its placement's preview state
     *  (world cache, search) with it. The plan that ended, or null. */
    private static Plan end(UUID player) {
        Plan p = PLANS.remove(player);
        if (p != null) KitPreview.placementOver(player);
        return p;
    }

    /** A route left alone this long lapses (Baughn: waypoints must time out; a later cable started from an old attempt). */
    public static final long IDLE_TICKS = 20 * 60;

    static Plan plan(UUID player) {
        return PLANS.get(player);
    }

    /** Where a player's route starts on an old cable or pipe (world voxels), or null: no route, or no branch (GameTests). */
    public static long[] startJoinForTests(UUID player) {
        Plan p = PLANS.get(player);
        return p == null ? null : p.startJoin;
    }

    /** Forget a player's route (logout, death). */
    public static void forget(UUID player) {
        end(player);
    }

    /** Forget the player's route if it is of this kind. */
    static void forget(UUID player, Spec<?> kind) {
        Plan p = PLANS.get(player);
        if (p != null && p.kind == kind) end(player);
    }

    /** Forget every route (server stop). */
    public static void forgetAll() {
        for (UUID id : List.copyOf(PLANS.keySet())) end(id);
    }

    /** Is a route being laid by this player? */
    public static boolean active(UUID player) {
        return PLANS.containsKey(player);
    }

    /** ... of this kind? */
    static boolean active(UUID player, Spec<?> kind) {
        Plan p = PLANS.get(player);
        return p != null && p.kind == kind;
    }

    /** The waypoints of the player's route (-1 if none). */
    public static int waypoints(UUID player) {
        Plan p = PLANS.get(player);
        return p == null ? -1 : p.waypoints.size();
    }

    /** Keep the player's route from lapsing as idle (the Toolbag's radial is open). */
    static void touch(UUID player, long now) {
        Plan p = PLANS.get(player);
        if (p != null) p.touched = now;
    }

    /** Drop the player's route; the plan dropped, or null. */
    static Plan drop(UUID player) {
        return end(player);
    }

    /** The kit the player's route is laid with (was, before) lays another pipe now (its radial): the route goes on in that
     *  one, from the same start through the same waypoints. False: no route, or another kit's (it lapses: checkLapse). */
    static boolean relay(UUID player, KitSupply was, KitSupply kit) {
        Plan old = PLANS.get(player);
        if (old == null || !old.laidBy(was)) return false;
        end(player);
        Plan p = new Plan(old.kind, kit.tier(), kit.spec(), old.start, old.startJoin, old.dim);
        p.waypoints.addAll(old.waypoints);
        p.touched = old.touched;
        PLANS.put(player, p);
        return true;
    }

    /** Add waypoints to the player's route (a Toolbag's new kind keeps them). */
    static void addWaypoints(UUID player, List<CableRouter.End> wps) {
        Plan p = PLANS.get(player);
        if (p != null) p.waypoints.addAll(wps);
    }

    /**
     * Why a route being laid lapses now, or null if it holds: another item in hand (Baughn's rule), a minute without a
     * click, the player further from its last point than a full kit reaches, another dimension.
     */
    static String lapse(Plan plan, long now, boolean holdingItsKit, boolean sameDim, Vec3 at) {
        if (!sameDim) return mods.eln.i18n.I18N.tr("changed dimension");
        if (!holdingItsKit) return mods.eln.i18n.I18N.tr("kit unequipped");
        if (now - plan.touched > IDLE_TICKS) return mods.eln.i18n.I18N.tr("timed out");
        CableRouter.End last = plan.last();
        double dx = at.x * 16 - last.x(), dy = at.y * 16 - last.y(), dz = at.z * 16 - last.z();
        if (dx * dx + dy * dy + dz * dz > (double) KitItem.MAX * KitItem.MAX) return mods.eln.i18n.I18N.tr("too far");
        return null;
    }

    /** Each player tick (KitPreview): drop a route that lapsed, and say why. */
    static void checkLapse(ServerPlayer p, long now) {
        Plan plan = PLANS.get(p.getUUID());
        if (plan == null) return;
        String why = lapse(plan, now, plan.laidBy(KitSupply.held(p)), plan.dim == p.level().dimension(), p.position());
        if (why == null) return;
        end(p.getUUID());
        KitPreview.tell(p, mods.eln.i18n.I18N.tr("%1$ route cancelled (%2$)", plan.kind.title(), why));
    }

    static boolean sameSpot(CableRouter.End a, CableRouter.End b) {
        return a != null && b != null && Router.sameSpot(a.x(), a.y(), a.z(), b.x(), b.y(), b.z());
    }

    /** The same point and face (a click on the last waypoint again). */
    static boolean same(CableRouter.End a, CableRouter.End b) {
        return a != null && b != null && a.x() == b.x() && a.y() == b.y() && a.z() == b.z() && a.attach() == b.attach();
    }

    /**
     * A kit used on a block face: start, extend or finish a route; sneak: take back a waypoint or cancel. Returns false
     * only for a sneak-click with no route (nothing to do).
     */
    public static boolean use(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, KitSupply kit, Vec3 hit, boolean sneak) {
        return use(player, level, pos, face, kit, hit, VoxelNode.eyeOf(player), sneak);
    }

    /** ... with the eye the click was traced from (the Toolbag replays a kept click later, when the player has moved:
     *  with the eye of now it started from another part of the block). */
    public static boolean use(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, KitSupply kit, Vec3 hit, Vec3 eye, boolean sneak) {
        return use(player, level, pos, face, kit, hit, eye, sneak, false);
    }

    /** ... reached: a click the player made within reach before (a route's start, laid again as another kind): it only starts
     *  a route, it mends nothing. */
    static boolean use(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, KitSupply kit, Vec3 hit, Vec3 eye, boolean sneak, boolean reached) {
        boolean r = use(of(kit), player, level, pos, face, kit, hit, eye, sneak, reached);
        KitPreview.spoke(player.getUUID());
        RouteSync.syncPlan(player);   // (the client's plan follows each click at once)
        return r;
    }

    private static <P> boolean use(Spec<P> k, ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, KitSupply kit, Vec3 hit,
                                   Vec3 eye, boolean sneak, boolean reached) {
        int tier = kit.tier();
        KitSpec spec = kit.spec();
        UUID id = player.getUUID();
        Plan plan = PLANS.get(id);
        long now = level.getGameTime();
        // (the other kind's route: the next tick's lapse check would drop it for another item in hand; this click starts
        // afresh)
        if (plan != null && plan.kind != k) {
            end(id);
            plan = null;
        }
        boolean other = plan != null && (plan.tier != tier || !java.util.Objects.equals(plan.spec, spec));
        boolean lapsed = plan != null && lapse(plan, now, true, plan.dim == level.dimension(), player.position()) != null;
        if (plan != null && (other || lapsed)) {
            end(id);
            if (other) player.sendOverlayMessage(Component.literal(mods.eln.i18n.I18N.tr("%1$ route cancelled", k.title())));
            plan = null;
        }
        if (plan != null) plan.touched = now;
        // (the route the client found for this click, if it sent one: replayed and laid as it is, G3)
        RouteSync.Pending sent = RouteSync.takePending(player, plan, now);
        P mine = RouteSync.read(k, player, sent);
        if (plan != null && mine == null && k.clientRoutes() && !sneak && RouteDebug.on(player))
            player.sendSystemMessage(Component.literal(sent != null && sent.refusal() != null ? "[route debug] the client's preview refused this click: \"" + sent.refusal() + "\""
                : "[route debug] no client route came with this click (" + RouteSync.LAST_DROP.getOrDefault(player.getUUID(), "none") + "): the server routes it"));
        if (sneak && k.sneakMarksStops() && plan != null) {   // (the Track Kit: a stop there, unless it is the last point)
            Click c = k.endAt(level, pos, face, hit, eye, tier, spec, plan, true);
            if (c.at() != null && !sameSpot(plan.last(), c.at())) {
                if (!CablePlacer.reachable(player, pos, hit)) {
                    KitPreview.note(player, mods.eln.i18n.I18N.tr("Out of reach"));
                    return true;
                }
                plan.waypoints.add(new CableRouter.End(c.at().x(), c.at().y(), c.at().z(), TrackPlacer.STOP, c.at().dir()));
                Routed<P> r = route(k, level, plan, null, null);
                if (r.error() != null) {
                    plan.waypoints.remove(plan.waypoints.size() - 1);
                    KitPreview.note(player, unrouted(r));
                } else {
                    long n = plan.waypoints.stream().filter(w -> w.attach() == TrackPlacer.STOP).count();
                    player.sendOverlayMessage(Component.literal(mods.eln.i18n.I18N.tr("Stop %1$ (%2$)", n, KitItem.blocksText(r.length()))));
                    show(player, level, k, r);
                }
                return true;
            }
        }
        if (sneak) return undo(player, level);
        if (!reached && !CablePlacer.reachable(player, pos, hit)) {
            KitPreview.note(player, mods.eln.i18n.I18N.tr("Out of reach"));
            return true;
        }
        if (plan == null && !reached && k.repair(player, level, pos, hit, eye, kit)) return true;
        Click c = k.endAt(level, pos, face, hit, eye, tier, spec, plan, true);
        if (c.at() == null) {
            if (c.refusal() != null) KitPreview.note(player, c.refusal());
            return true;
        }
        CableRouter.End at = c.at();
        if (plan == null) {
            Plan p = new Plan(k, tier, spec, at, c.join(), level.dimension());
            p.touched = now;
            PLANS.put(id, p);
            player.sendOverlayMessage(Component.literal(mods.eln.i18n.I18N.tr("%1$ route started", k.title())));
            return true;
        }
        // (what a sneak-click would take back: the last waypoint, or with none the route itself)
        String hint = ". " + (plan.waypoints.isEmpty() ? kit.cancelSentence() : kit.undoSentence());
        String from = plan.startJoin != null ? "from a " + k.noun + ", " : "";
        boolean again = again(plan, c);
        String refused = clickRefusal(plan, c, again, kit);
        if (refused != null) {
            KitPreview.note(player, refused);
            return true;
        }
        // (the client's preview showed this end refused: the click is refused so, as the player read it, not routed here
        // into something never shown)
        if (sent != null && sent.refusal() != null && same(sent.at(), at)) {
            KitPreview.note(player, sent.refusal() + (sent.refusal().endsWith(".") ? " " : ". ") + hint.substring(2));
            return true;
        }
        if (!c.finish() && c.join() == null && !again) {
            if (mine != null && !k.endsAt(mine, plan.start, at)) mine = otherEnd(player);   // (found for another end: routed here)
            if (mine != null) {   // (the client's route to the new waypoint: replayed, not searched)
                Routed<P> r = validateClient(k, level, player, plan, at, null, mine);
                if (r != null) {
                    if (r.error() != null && !INSIDE.equals(r.error())) {
                        KitPreview.note(player, (r.sentence() ? r.error() : mods.eln.i18n.I18N.tr("Can't add the waypoint: %1$", r.error())) + hint);
                        return true;
                    }
                    if (refusedAlone(k, player, plan, r, hint)) return true;
                    plan.waypoints.add(at);
                    player.sendOverlayMessage(Component.literal(mods.eln.i18n.I18N.tr("Waypoint %1$ (%2$)", plan.waypoints.size(), KitItem.blocksText(r.length()))));
                    show(player, level, k, r);
                    return true;
                }
            }
            plan.waypoints.add(at);
            long tRoute = System.nanoTime();
            Routed<P> r = route(k, level, plan, null, null);
            KitPreview.slow("waypoint route (server thread)", tRoute, from + Router.LAST_EXPANSIONS.get() + " expansions");
            if (r.error() != null && !INSIDE.equals(r.error())) {
                plan.waypoints.remove(plan.waypoints.size() - 1);
                KitPreview.note(player, unroutedClick(player, r, hint));
            } else if (refusedAlone(k, player, plan, r, hint)) plan.waypoints.remove(plan.waypoints.size() - 1);
            else {
                player.sendOverlayMessage(Component.literal(mods.eln.i18n.I18N.tr("Waypoint %1$ (%2$)", plan.waypoints.size(), KitItem.blocksText(r.length()))));
                show(player, level, k, r);
            }
            return true;
        }
        // finish: at a machine, a cable or pipe, or the last waypoint or the port beside it (the waypoint taken off for the
        // route, and put back unless the route is laid, however the click ends)
        CableRouter.End last = again || c.last() ? plan.waypoints.remove(plan.waypoints.size() - 1) : null;
        CableRouter.End end = again ? last : at;
        boolean putBack = last != null;
        try {
            Routed<P> r = null;
            if (mine != null && !k.endsAt(mine, plan.start, end)) mine = otherEnd(player);   // (found for another end: routed here)
            // (the client's route: the gate replays it, by the router's own rule in the live world, its ends the plan's,
            // loaded, not too long, the player allowed there; G1)
            if (mine != null) r = validateClient(k, level, player, plan, end, c.join(), mine);
            if (r == null) {
                long tRoute = System.nanoTime();
                r = route(k, level, plan, end, c.join());
                KitPreview.slow("click route (server thread)", tRoute, from + Router.LAST_EXPANSIONS.get() + " expansions");
                if (r.error() != null) {
                    KitPreview.note(player, unroutedClick(player, r, hint));
                    return true;
                }
                r = k.validate(level, player, plan, end, c.join(), r);   // (the server's own route through the same gate)
            }
            if (r.error() != null) {
                KitPreview.note(player, (r.sentence() ? r.error() : cantLay(r.error())) + hint);
                return true;
            }
            int len = r.length();
            boolean creative = player.isCreative();
            if (!creative && kit.length() < len) {
                KitPreview.note(player, KitPreview.shortage(len, k.noun, kit.holder(), kit.length()));
                show(player, level, k, r);
                return true;
            }
            String err = k.lay(level, plan.tier, plan.spec, r, plan.startJoin, c.join(), player, plan.start, end);
            if (err != null) {
                KitPreview.note(player, cantLay(err) + hint);
                return true;
            }
            putBack = false;
            end(id);
            KitPreview.laidAt(player, pos);   // (the preview aimed there next says no "Not a place" over the line below)
            if (!creative) kit.take(len);
            player.sendOverlayMessage(Component.literal(mods.eln.i18n.I18N.tr("Laid %1$ of %2$", KitItem.blocksText(len), k.noun)));
            return true;
        } finally {
            if (putBack) plan.waypoints.add(last);
        }
    }

    /** What a click says of a route the lay refuses, for why; the preview too. */
    static String cantLay(String why) {
        return mods.eln.i18n.I18N.tr("Can't lay: %1$", why);
    }

    /** Would the lay refuse the route to a new waypoint for what it is (Spec.layCheck: it crosses itself)? Then no route on
     *  from there could be laid either: the waypoint isn't taken, and the player is told as by the preview. */
    private static <P> boolean refusedAlone(Spec<P> k, ServerPlayer player, Plan plan, Routed<P> r, String hint) {
        String why = r.path() == null ? null : k.layCheck(r, plan.tier, plan.spec);
        if (why != null) KitPreview.note(player, cantLay(why) + hint);
        return why != null;
    }

    /**
     * The gate for a route the client sent (Spec.validate): the route to lay or why not; null if checking it failed
     * (an exception: logged, and the server routes the click itself).
     */
    private static <P> Routed<P> validateClient(Spec<P> k, ServerLevel level, ServerPlayer player, Plan plan, CableRouter.End end, long[] endJoin, P mine) {
        try {
            return k.validate(level, player, plan, end, endJoin, new Routed<>(null, 0, mine));
        } catch (RuntimeException ex) {
            mods.eln.Eln.LOG.warn("Electrical Age: checking {}'s route failed; routing the click on the server", player.getName().getString(), ex);
            return null;
        }
    }

    /** A client's route found for other ends than the click resolves to: not taken (null; the route debug kit says so). */
    private static <P> P otherEnd(ServerPlayer player) {
        RouteSync.LAST_DROP.put(player.getUUID(), "another end");
        if (RouteDebug.on(player))
            player.sendSystemMessage(Component.literal("[route debug] the client's route was for another end: the server routes this click"));
        return null;
    }

    /** Take back the route's last waypoint, or cancel it if it has none; false if there is no route. */
    public static boolean undo(ServerPlayer player, ServerLevel level) {
        Plan plan = PLANS.get(player.getUUID());
        if (plan == null) return false;
        if (plan.waypoints.isEmpty()) {
            end(player.getUUID());
            KitPreview.note(player, mods.eln.i18n.I18N.tr("%1$ route cancelled", plan.kind.title()));
        } else {
            plan.waypoints.remove(plan.waypoints.size() - 1);
            KitPreview.note(player, mods.eln.i18n.I18N.tr("Waypoint undone (%1$ left)", plan.waypoints.size()));
            redraw(plan.kind, player, level, plan);
        }
        RouteSync.syncPlan(player);
        return true;
    }

    /** Draw the plan's route to its last waypoint as particles, if there is one. */
    private static <P> void redraw(Spec<P> k, ServerPlayer player, ServerLevel level, Plan plan) {
        Routed<P> r = route(k, level, plan, null, null);
        if (r.error() == null) show(player, level, k, r);
    }

    /**
     * A click's end by endAt (given whether a surface goes to a machine's port near it, snapToPort). A start goes there.
     * With a route on, a click on a surface is a waypoint however near a port (Dysnomia couldn't lead a cable out from
     * between two devices; Baughn 1586140601773068341), and that waypoint clicked again goes to the port, so a route still
     * can't end beside one and only look connected. The port then takes the waypoint's place (Click.last): over a waypoint
     * just past the port the route would come back across itself. Not to the port the route starts at: the end is open there.
     */
    static Click nearPort(Plan plan, java.util.function.Function<Boolean, Click> endAt) {
        Click c = endAt.apply(plan == null);
        if (plan == null || !again(plan, c)) return c;
        Click port = endAt.apply(true);
        return port.finish() && !sameSpot(plan.start, port.at())
            ? new Click(port.at(), port.join(), true, port.port(), port.refusal(), port.name(), port.under(), true) : c;
    }

    /** Is the aim c at the plan's last waypoint again (a plain surface click there: the route ends there)? */
    static boolean again(Plan plan, Click c) {
        return !c.finish() && c.join() == null && !plan.waypoints.isEmpty() && plan.kind.sameEnd(plan.waypoints.get(plan.waypoints.size() - 1), c.at());
    }

    /**
     * Why a click at c is refused before any routing, or null: a waypoint too many (MAX_WAYPOINTS), or back at the start
     * spot (no waypoints yet: as the first waypoint, or as the finish; AdventurAgent: a socket clicked twice laid a loop
     * from its pin back to the same pin). The click and the preview both ask.
     */
    static String clickRefusal(Plan plan, Click c, boolean again, KitSupply kit) {
        if (!again && !c.finish() && c.join() == null && plan.waypoints.size() >= MAX_WAYPOINTS && !plan.kind.sneakMarksStops())
            return mods.eln.i18n.I18N.tr("A route takes at most %1$ waypoints", MAX_WAYPOINTS) + ". " + kit.undoSentence();
        if (again || !plan.waypoints.isEmpty() || !atStart(plan, c)) return null;
        return c.finish() || c.join() != null ? "That's the start. Finish elsewhere, or " + kit.cancelClause() + "."
            : "That's the start. Click elsewhere, or " + kit.cancelClause() + ".";
    }

    /**
     * Is the click c at the plan's start: the same spot (within a voxel)? Any other point is an end, a stub of a voxel or
     * two included (Baughn 2026-12-01: players must be able to place any valid cable, a stub to a probe too). A click
     * and an aim at one spot resolve to one point (a surface end snapped from the hit as the aim's cell is:
     * CablePlacer.surface, Spec.cell), so the start's spot says "That's the start" without more.
     */
    static boolean atStart(Plan plan, Click c) {
        return sameSpot(plan.start, c.at());
    }

    // --- the server's gate (Spec.validate): what it checks of every kind's route ---

    /**
     * Why a route (the points it was searched as) can't be looked at any further, or null: there is none, it has more than
     * maxPoints points or maxLength voxels (tooLong), a point out of the world, or a move along two axes; or a block within
     * a block of it, all a replay asks about, isn't loaded (none is loaded to check it; past the world's top and bottom
     * nothing ever is, and nothing is asked). In this order: a client may send anything, and only a route that passed the
     * rest is short enough to walk block by block.
     */
    static String unready(Level level, List<long[]> pts, int maxPoints, long maxLength, String tooLong) {
        if (pts == null || pts.isEmpty()) return TR_NO_ROUTE;
        if (pts.size() > maxPoints) return tooLong;
        for (long[] p : pts) for (long v : p) if (v > RouteSync.MAX_COORD || v < -RouteSync.MAX_COORD) return TR_NOT_LOADED;
        long length = 0;
        for (int i = 1; i < pts.size(); i++) {
            int axes = 0;
            for (int a = 0; a < 3; a++) {
                long d = Math.abs(pts.get(i)[a] - pts.get(i - 1)[a]);
                length += d;
                if (d != 0) axes++;
            }
            if (axes > 1) return doesntFit("a gap between steps");
        }
        if (length > maxLength) return tooLong;
        for (int i = 0; i < pts.size(); i++) {
            long[] p = pts.get(i), q = pts.get(i == 0 ? 0 : i - 1), lo = new long[3], hi = new long[3];
            for (int a = 0; a < 3; a++) {
                lo[a] = Math.floorDiv(Math.min(p[a], q[a]), 16) - 1;
                hi[a] = Math.floorDiv(Math.max(p[a], q[a]), 16) + 1;
            }
            for (long x = lo[0]; x <= hi[0]; x++)
                for (long y = lo[1]; y <= hi[1]; y++)
                    for (long z = lo[2]; z <= hi[2]; z++) {
                        BlockPos b = new BlockPos((int) x, (int) y, (int) z);
                        if (!level.isLoaded(level.isOutsideBuildHeight(b) ? b.atY(level.getMinY()) : b)) return TR_NOT_LOADED;
                    }
        }
        return null;
    }

    /** Why the player (null: nobody asks) may not lay a route's pieces in these blocks (spawn protection, claims,
     *  adventure mode), or null. */
    static String mayNotBuild(ServerLevel level, Player player, Iterable<BlockPos> blocks) {
        if (player == null) return null;
        for (BlockPos p : blocks)
            if (!player.mayBuild() || !level.mayInteract(player, p)) return mods.eln.i18n.I18N.tr("you may not build at %1$", p.toShortString());
        return null;
    }

    /** What a route that fails its replay is refused with, for the replay's reason. */
    static String doesntFit(String why) {
        return mods.eln.i18n.I18N.tr("the route doesn't fit there now (%1$)", why);
    }

    static final String TR_NO_ROUTE = mods.eln.i18n.I18N.tr("no route");
    static final String TR_NOT_LOADED = mods.eln.i18n.I18N.tr("part of the route isn't loaded");

    /** Why a route lays nothing because it runs only inside the old cable or pipe it joins (wording: Neon, 2026-11-22). */
    static final String INSIDE = "That path is already laid";

    /** What the player reads for a route that failed: "Can't reach: ..." (the router's reasons), or a sentence of its
     *  own as it is (Routed.said: INSIDE, whose ends are plainly reachable; a junction refused). */
    static String unrouted(Routed<?> r) {
        return r.sentence() ? r.error() : "Can't reach: " + r.error();
    }

    /** ... at a click the server routed itself, and what to do then (hint, the undo). The player's client looks longer
     *  (KitPreview.PREVIEW_BUDGET_MS over PipeRouter.TIME_BUDGET_MS) and may be at it still: one that ran out of time here
     *  isn't out of reach yet, and is told so instead (short, without a cable's "max gap": the note is one line). */
    private static String unroutedClick(ServerPlayer player, Routed<?> r, String hint) {
        if (r.error().startsWith(Router.GAVE_UP) && RouteSync.clientDraws(player.getUUID()))
            return "Can't reach: " + Router.GAVE_UP + ". " + mods.eln.i18n.I18N.tr("If previewed, click again.");
        return unrouted(r) + hint;
    }

    /** The most waypoints of a cable or pipe route: one a block over a full kit's length. Each adds to what checking the
     *  route takes on the server's thread. */
    static final int MAX_WAYPOINTS = KitItem.MAX / 16;

    /** What the searches for one click may take together on the server's thread (one: PipeRouter.TIME_BUDGET_MS). */
    static final long CLICK_BUDGET_MS = 400;

    /** The plan's route to end (null: to its last waypoint), free round its start join and endJoin (or null), on the live world. */
    static <P> Routed<P> route(Spec<P> k, Level level, Plan plan, CableRouter.End end, long[] endJoin) {
        List<CableRouter.End> wps = new ArrayList<>(plan.waypoints);
        CableRouter.End last = end;
        if (last == null) {
            if (wps.isEmpty()) return new Routed<>(null, 0, null);
            last = wps.remove(wps.size() - 1);
        }
        // (each search has its time, and all a route takes together at most CLICK_BUDGET_MS of the server's thread)
        CableRouter.End to = last;
        return SurfaceRouter.within(CLICK_BUDGET_MS, null, () -> k.route(RouteView.live(level), plan.tier, plan.spec, plan.start, plan.startJoin, wps, to,
            endJoin, PipeRouter.TIME_BUDGET_MS));
    }

    /** The route as particles, for this player only. */
    static <P> void show(ServerPlayer player, ServerLevel level, Spec<P> k, Routed<P> r) {
        if (r.path() == null) return;
        var dust = new net.minecraft.core.particles.DustParticleOptions(k.particle, k.particleSize);
        List<double[]> pts = k.trace(r);
        for (int i = 1; i < pts.size(); i++) {
            double[] a = pts.get(i - 1), b = pts.get(i);
            int n = (int) Math.max(1, (long) (Math.abs(b[0] - a[0]) + Math.abs(b[1] - a[1]) + Math.abs(b[2] - a[2])) / 4);
            for (int s = 0; s <= n; s++) {
                double t = s / (double) n;
                level.sendParticles(player, dust, true, false, (a[0] + (b[0] - a[0]) * t) / 16.0 + b[3], (a[1] + (b[1] - a[1]) * t) / 16.0 + b[4],
                    (a[2] + (b[2] - a[2]) * t) / 16.0 + b[5], 1, 0, 0, 0, 0);
            }
        }
    }
}
