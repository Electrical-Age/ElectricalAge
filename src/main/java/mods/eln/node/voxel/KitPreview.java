package mods.eln.node.voxel;

import mods.eln.Eln;
import mods.eln.network.ElnNet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the next click with a cable or pipe kit would do (RoutePlacer, through the kit's spec), shown as outlines (Baughn 2026-10-18: no preview of where it goes;
 * like the chisel's): before a route starts, the end it would start at; during one, the whole route to where the
 * player aims, worked out when the aim or the plan changes. A route its client can't see all of
 * (RouteSync.syncPlan): on the server's preview worker, sent as an EA packet (Eln.packetKitPreview: ok, then boxes in world
 * voxels) and drawn by client.render.KitOutline. A cable or pipe route being laid: the server resolves each aim's end for
 * the client (RouteSync) and the client previews it itself with the same job (build, ClientRoutePreview).
 */
public final class KitPreview {
    private KitPreview() {
    }

    /** Per player: what was last computed (key) and sent. */
    private record Last(String key, boolean sentEmpty) {}

    private static final Map<UUID, Last> LAST = new HashMap<>();

    /**
     * Per player: the block a route was just laid to, while the aim stays on it with no route started. The preview's
     * "no end here" line is not said there: aimed at a fitting's pin or a pipe just taken, it said "Not a place for a
     * cable" right after "Laid" (AdventurAgent, every lay at a pin; todo #665); the lay's line stays.
     */
    private static final Map<UUID, BlockPos> JUST_LAID = new java.util.concurrent.ConcurrentHashMap<>();

    /** A route was laid by the click at pos (RoutePlacer.use). */
    static void laidAt(ServerPlayer p, BlockPos pos) {
        JUST_LAID.put(p.getUUID(), pos.immutable());
    }

    /** Is a refusal aimed at pos unsaid (JUST_LAID: still on the block just laid to, no route started)? Aimed elsewhere
     *  or with a route, the mark goes. */
    static boolean quiet(UUID id, BlockPos aimed, boolean routing) {
        BlockPos b = JUST_LAID.get(id);
        if (b == null) return false;
        if (!routing && b.equals(aimed)) return true;
        JUST_LAID.remove(id);
        return false;
    }

    /** Per player: the placement (plan) its world cache is of. */
    private record Placement(RoutePlacer.Plan plan, RouteCache cache) {}

    private static final Map<UUID, Placement> CACHES = new java.util.concurrent.ConcurrentHashMap<>();

    /** The world cache of this placement: kept while the plan is the same, a new one for a new plan. */
    static RouteCache cacheFor(UUID player, RoutePlacer.Plan plan) {
        Placement pl = CACHES.get(player);
        if (pl == null || pl.plan != plan) CACHES.put(player, pl = new Placement(plan, new RouteCache()));
        return pl.cache;
    }

    /** A placement is over (its plan ended: RoutePlacer.end): its world cache and search go. */
    static void placementOver(UUID player) {
        CACHES.remove(player);
        PlacementPreview.forget(player);
        SNAPS.remove(player);
    }

    /** The preview starts afresh for the player (the next tick works it out again, nothing said kept): the shears'
     *  outline gave way, a GameTest's player is reused. The placement's cache and search stay (they go with its plan:
     *  placementOver), and what the client was sent (RouteSync). */
    public static void forget(UUID player) {
        JUST_LAID.remove(player);
        LAST.remove(player);
        GEN.remove(player);
        LAST_NOTE.remove(player);
        BAG_AIM.remove(player);
        SAID.remove(player);
    }

    /** The player logged out: everything of its previews goes, the placement's and what its client was sent too. */
    public static void loggedOut(UUID player) {
        forget(player);
        placementOver(player);
        SNAPS.remove(player);
        RouteSync.forget(player);
    }

    public static void tick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !(p.level() instanceof ServerLevel level)) return;
        RoutePlacer.checkLapse(p, level.getGameTime());   // (every tick: Baughn found the outline slow at 4 ticks)
        if (RoutePlacer.plan(p.getUUID()) == null && CACHES.containsKey(p.getUUID())) placementOver(p.getUUID());   // (however it ended)
        RouteSync.syncPlan(p);   // (the client's copy of the plan: started, waypoints, laid, lapsed, the Toolbag's changes)
        if (ToolbagShears.tick(p, level)) return;   // (the Toolbag's shears outline the run to cut instead)
        Last last = LAST.get(p.getUUID());
        KitSupply kit = KitSupply.held(p);
        ItemStack hand = p.getMainHandItem();
        boolean bag = hand.getItem() instanceof ToolbagItem;
        HitResult h = kit != null || bag ? SightLine.pick(p, p.blockInteractionRange()) : null;
        // (the bag with no route on: the kind a click there would start from, whatever was chosen last, or the click's
        // refusal, said as the click says it; ToolbagItem.fitAt. Sneaking too: that click's radial starts there as well,
        // with any kind held, so the port stays marked and nothing is refused; Baughn 2026-12-25)
        boolean sneak = p.isSecondaryUseActive(), sneakStart = sneak && bag && !RoutePlacer.active(p.getUUID());
        if (bag && !RoutePlacer.active(p.getUUID()) && h instanceof BlockHitResult bh0 && h.getType() == HitResult.Type.BLOCK) {
            ToolbagItem.Fit fit = bagFit(p, level, hand, bh0, sneak);
            if (fit.kind() != null) kit = ToolbagItem.supply(hand, fit.kind());
            else if (fit.refusal() != null && !sneak) {
                String key = "bag|" + fit.refusal() + "|" + bh0.getBlockPos().toShortString();
                if (last == null || !last.key.equals(key)) {
                    LAST.put(p.getUUID(), new Last(key, false));
                    send(p, false, List.of());
                    say(p, quiet(p.getUUID(), bh0.getBlockPos(), false) ? null : fit.refusal());
                }
                return;
            }
        }
        if (kit == null) {
            if (last != null && !last.sentEmpty) {
                GEN.merge(p.getUUID(), 1L, Long::sum);   // (a route still being worked out isn't shown any more)
                send(p, true, List.of());
                say(p, null);
                LAST.put(p.getUUID(), new Last("", true));
            }
            return;
        }
        RoutePlacer.Spec k = RoutePlacer.of(kit);
        RoutePlacer.Plan plan = RoutePlacer.plan(p.getUUID());
        // (a route of another kit is no route here; the lapse check above has dropped it already)
        if (plan != null && (plan.kind != k || plan.tier != kit.tier() || !java.util.Objects.equals(plan.spec, kit.spec()) || plan.dim != level.dimension())) plan = null;
        // (a route the client previews itself, G4, as it was told with the plan: the server still resolves each aim's end)
        boolean clientDraws = plan != null && RouteSync.clientDraws(p.getUUID());
        String key = h instanceof BlockHitResult bh && h.getType() == HitResult.Type.BLOCK
            ? bh.getBlockPos().toShortString() + bh.getDirection() + k.cell(bh.getLocation(), bh.getDirection())
            // (and what the line of sight is on there: it changes with the eye while the crosshair stays in one cell)
            + (level.getBlockEntity(bh.getBlockPos()) instanceof VoxelNodeEntity ve ? ve.aimed(VoxelNode.eyeOf(p, bh.getLocation()), bh.getLocation()).toString() : "") : "none";
        key = k.noun + "|" + key + "|" + kit.tier() + "|" + kit.spec() + "|" + kit.length() + "|"
            + (plan == null ? "-" : plan.start + "" + plan.revision() + "," + plan.touched) + "|" + sneak + "|" + clientDraws;
        if (last != null && last.key.equals(key)) return;
        LAST.put(p.getUUID(), new Last(key, false));
        long gen = GEN.merge(p.getUUID(), 1L, Long::sum);
        long tAim = System.nanoTime();
        boolean debug = RouteDebug.on(p);
        List<int[]> boxes = new ArrayList<>();
        boolean onBlock = h instanceof BlockHitResult && h.getType() == HitResult.Type.BLOCK;
        boolean quiet = quiet(p.getUUID(), onBlock ? ((BlockHitResult) h).getBlockPos() : null, plan != null);
        if (!(h instanceof BlockHitResult bh) || !onBlock || sneak && !sneakStart) {
            if (!clientDraws) {
                send(p, true, boxes);
                say(p, null);
            }
            return;
        }
        RoutePlacer.Click c = k.endAt(level, bh.getBlockPos(), bh.getDirection(), bh.getLocation(), VoxelNode.eyeOf(p, bh.getLocation()), kit.tier(), kit.spec(), plan, false);
        // (the client's end for this aim, when it previews the route itself: G3, G4)
        if (clientDraws) {
            RouteSync.sendAim(p, bh, plan, c);
            return;
        }
        if (c.at() == null) {
            send(p, false, boxes);
            say(p, quiet || sneak ? null : c.refusal());
            return;
        }
        if (plan == null) {   // (where it would start: at once)
            boxes.add(startMarker(k, c, kit.tier(), kit.spec()));
            send(p, true, boxes, c.port());
            say(p, quiet ? null : c.name());
            return;
        }
        // the route: on the preview thread, over a snapshot of the blocks round its ends (Baughn: the router on the server
        // thread made the preview slow); the latest aim wins
        long tSnap = System.nanoTime();
        Job job = job(p, level, kit, plan, c, gen);
        long snapMs = (System.nanoTime() - tSnap) / 1_000_000;
        String from = plan.startJoin != null ? "from a " + k.noun : "";
        slow("preview snapshot (server thread)", tSnap, from);
        long tQueued = System.nanoTime();
        UUID id = p.getUUID();
        WORKER.execute(() -> {
            if (GEN.getOrDefault(id, 0L) != gen) return;   // (aimed elsewhere since)
            long tRoute = System.nanoTime();
            Answer a;
            try {
                a = job.answer();
            } catch (RuntimeException ex) {
                Eln.LOG.warn(k.title() + " route preview failed", ex);
                return;
            }
            int exp = Router.LAST_EXPANSIONS.get();
            long waitMs = (tRoute - tQueued) / 1_000_000, routeMs = (System.nanoTime() - tRoute) / 1_000_000;
            slow("preview route (worker)", tRoute, (from.isEmpty() ? "" : from + ", ") + exp + " expansions");
            // sent from here, not handed back to the server thread: that waited for the next tick, 40-90 ms of every
            // update (the route debug kit found it; Baughn's slow start). The connection's send is thread-safe
            if (GEN.getOrDefault(id, 0L) != gen) return;
            if (p.hasDisconnected()) return;
            send(p, a.ok, a.boxes, c.port() && a.ok, debug);
            if (debug)
                RouteDebug.report(p, (System.nanoTime() - tAim) / 1_000_000, snapMs, waitMs, routeMs, exp, job.startJoin() != null ? k.noun : null,
                    RouteDebug.token(k, job.tier(), job.start(), job.startJoin(), job.wps(), job.to(), job.endJoin()));
            // (always a line: a "can't reach" left over from a moment ago read as if the route drawn now were wrong)
            say(p, a.message);
            growLater(id);
        });
    }

    /** Per player: when (game time) the preview put its own line on the action bar, while that is what stands there. */
    private static final Map<UUID, Long> SAID = new java.util.concurrent.ConcurrentHashMap<>();
    /** How long the game shows an action-bar line (ticks). */
    public static final int LINE_TICKS = 60;

    /**
     * The action-bar line of the aim (null: none; then the line of the aim before goes, which else stays 3 s and reads as
     * this one's: AdventurAgent). Only the preview's own line goes, not a click's (spoke), and only while it still shows:
     * what stands there later is another's.
     */
    private static void say(ServerPlayer p, String text) {
        long now = p.level().getGameTime();
        Long said = SAID.remove(p.getUUID());
        if (text == null && (said == null || now - said >= LINE_TICKS)) return;
        if (text != null) SAID.put(p.getUUID(), now);
        p.sendOverlayMessage(net.minecraft.network.chat.Component.literal(text == null ? "" : text));
    }

    /** What a click did, or how a route ended, is on the player's action bar: not the preview's to take back. */
    static void spoke(UUID player) {
        SAID.remove(player);
    }

    /** ... text goes there now. */
    static void tell(ServerPlayer p, String text) {
        spoke(p.getUUID());
        p.sendOverlayMessage(net.minecraft.network.chat.Component.literal(text));
    }

    /** Per player: the bag's aim (block, face, cell, part, contents, chosen kind, second) and what fitAt gave for it. */
    private static final Map<UUID, Object[]> BAG_AIM = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The bag's choice for the aim bh (ToolbagItem.fitAt), worked out again only when the aim or the bag changes, or a
     * second on. The key holds no world state: a device placed, turned or piped, or a pin's cable laid, under a steady
     * crosshair shows the old answer for up to a second. The click itself always asks fitAt afresh.
     */
    private static ToolbagItem.Fit bagFit(ServerPlayer p, ServerLevel level, ItemStack bag, BlockHitResult bh, boolean sneak) {
        Vec3 eye = VoxelNode.eyeOf(p, bh.getLocation());
        String key = bh.getBlockPos().toShortString() + bh.getDirection() + CablePlacer.ROUTE.cell(bh.getLocation(), bh.getDirection())
            + (level.getBlockEntity(bh.getBlockPos()) instanceof VoxelNodeEntity ve ? ve.aimed(eye, bh.getLocation()).toString() : "")
            + "|" + ToolbagItem.kinds(bag) + "|" + ToolbagItem.selected(bag) + "|" + level.getGameTime() / 20 + "|" + sneak;
        Object[] last = BAG_AIM.get(p.getUUID());
        if (last != null && last[0].equals(key)) return (ToolbagItem.Fit) last[1];
        ToolbagItem.Fit f = ToolbagItem.fitAt(level, bag, bh.getBlockPos(), bh.getDirection(), bh.getLocation(), eye, sneak);
        BAG_AIM.put(p.getUUID(), new Object[]{key, f});
        return f;
    }

    /** While the worker has nothing else to do, grow the player's placement search a slice at a time. */
    private static void growLater(UUID id) {
        if (!WORKER.getQueue().isEmpty()) return;
        WORKER.execute(() -> {
            if (!WORKER.getQueue().isEmpty()) return;
            try {
                RoutePlacer.Plan live = RoutePlacer.plan(id);
                if (live != null && PlacementPreview.grow(id, live, live.revision())) growLater(id);
            } catch (RuntimeException ex) {
                Eln.LOG.warn("cable placement search growth failed", ex);
            }
        });
    }

    /** A route preview to work out on the preview thread: the plan's route to the aim (to), over a snapshot round it. */
    record Job(RoutePlacer.Spec<?> k, RouteView view, RouteView snap, int tier, KitSpec spec, CableRouter.End start, long[] startJoin, List<CableRouter.End> wps,
               CableRouter.End to, long[] endJoin, int have, String holder, RoutePlacer.Click c, boolean again, String refused, UUID player, RoutePlacer.Plan plan,
               int revision, java.util.function.BooleanSupplier cancel) {
        /**
         * The answer: the click's refusal if it would be refused (RoutePlacer.clickRefusal), else the route; one that
         * works says what the click would do there: connect to a machine, join the cable or pipe aimed at, end at the
         * last waypoint (an open end), or add a waypoint (Baughn: the pipes' suffix, for both kinds; wording Neon's:
         * "Cable: 7.5 blocks \u2014 joins").
         */
        Answer answer() {
            if (refused != null) return new Answer(false, new ArrayList<>(List.of(marker(k, c, tier, spec))), refused, null, START);
            // (one budget and one cancel for the whole job, however many searches it takes: SurfaceRouter.within)
            return SurfaceRouter.within(PREVIEW_BUDGET_MS, cancel, this::answerWithin);
        }

        private Answer answerWithin() {
            // (the placement's world cache catches up with this job's snapshot: what changed since the last is forgotten)
            if (view.cache() != null) view.cache().observe(snap);
            Answer a = null;
            // (a cable route with no joins, not ending at the last waypoint: the placement's search answers, kept from aim
            // to aim and grown while the worker is idle; Baughn 2026-12-01)
            // (a start on a cable too: the route frees and cuts round its join as ever, CablePlacer.route, the placement's
            // search over the freed world in the router's place)
            if (k.grows() && player != null && view.cache() != null && endJoin == null && !again && !c.last()) {
                RouteCache cache = view.cache();
                CableSpec cs = (CableSpec) spec;
                RoutePlacer.Routed<List<CableRouter.Step>> r = CablePlacer.route(view, tier, cs, start, startJoin, wps, to, null, PREVIEW_BUDGET_MS,
                    (s, base, joins) -> PlacementPreview.search(player, plan, revision, s, base, joins.isEmpty() ? null : joins, cache, tier, cs, start, wps, to,
                        PREVIEW_BUDGET_MS, cancel));
                a = answerOf(CablePlacer.ROUTE, r, tier, spec, to, have, holder);
            }
            if (a == null) a = KitPreview.answer(k, view, tier, spec, start, startJoin, wps, to, endJoin, have, holder);
            // (a waypoint still on the old run the route starts on: nothing laid yet, but the click takes it)
            if (!a.ok && RoutePlacer.INSIDE.equals(a.message) && !c.finish() && c.join() == null && !again)
                return new Answer(true, new ArrayList<>(List.of(marker(k, c, tier, spec))), mods.eln.i18n.I18N.tr("%1$: %2$", k.title(), KitItem.blocksText(0)) + suffix(false, false, false));
            if (!a.ok) return a;
            List<int[]> bs = a.boxes;
            if (c.port()) {
                bs = new ArrayList<>(bs);
                bs.add(port(k, to, tier, spec));
            }
            return new Answer(true, bs, a.message + suffix(again, c.join() != null, c.finish()) + (c.name() == null ? "" : ": " + c.name()), a.raw);
        }
    }

    /** The preview's route for the player's plan to the aim c (its snapshot taken now, on the server thread). */
    /** ... for the preview's worker: with the placement's search, stopped when the player aims elsewhere (gen). */
    static Job job(ServerPlayer p, ServerLevel level, KitSupply kit, RoutePlacer.Plan plan, RoutePlacer.Click c, long gen) {
        UUID id = p.getUUID();
        return build(plan, plan.revision(), c, kit, p.isCreative(), ends -> snapshotAround(p, level, ends), plan.kind.grows() ? cacheFor(id, plan) : null, id,
            () -> GEN.getOrDefault(id, 0L) != gen);
    }

    /** ... cached: with the placement's world cache (the preview's worker only: the cache is not thread-safe). */
    static Job job(ServerPlayer p, ServerLevel level, KitSupply kit, RoutePlacer.Plan plan, RoutePlacer.Click c, boolean cached) {
        return build(plan, plan.revision(), c, kit, p.isCreative(), ends -> snapshotAround(p, level, ends), cached && plan.kind.grows() ? cacheFor(p.getUUID(), plan) : null,
            null, null);
    }

    /**
     * The one job builder (the server's and the client's preview, GameTests): the plan's route to the aim c, ended at
     * the last waypoint if aimed there again, or the click's refusal; over the snapshot snapper takes round the ends
     * (only if not refused), with the placement's world cache (null: none); key: whose placement search (null: none);
     * the plan's revision now, for it.
     */
    static Job build(RoutePlacer.Plan plan, int revision, RoutePlacer.Click c, KitSupply kit, boolean creative,
                     java.util.function.Function<List<long[]>, RouteView> snapper, RouteCache cache, UUID key, java.util.function.BooleanSupplier cancel) {
        List<CableRouter.End> wps = new ArrayList<>(plan.waypoints);
        CableRouter.End to = c.at();
        // (aimed at the last waypoint: the route ends there, as the click would)
        boolean again = RoutePlacer.again(plan, c);
        if (again) to = wps.remove(wps.size() - 1);
        else if (c.last() && !wps.isEmpty()) wps.remove(wps.size() - 1);   // (its port in its place)
        String refused = RoutePlacer.clickRefusal(plan, c, again, kit);
        RouteView view = null, snap = null;
        if (refused == null) {
            view = snap = snapper.apply(endsOf(plan, to));
            // (cables: one world cache for the whole placement, until it is laid or cancelled; Baughn 2026-11-30)
            if (cache != null) view = RouteView.cached(snap, cache);
        }
        int have = creative ? Integer.MAX_VALUE : kit.length();
        return new Job(plan.kind, view, snap, plan.tier, plan.spec, plan.start, plan.startJoin, List.copyOf(wps), to, c.join(), have, kit.holder(), c, again, refused,
            cache == null ? null : key, plan, revision, cancel);
    }

    /** A route's ends for its snapshot (world voxels): the plan's waypoints, its start, and to (null: none yet). */
    static List<long[]> endsOf(RoutePlacer.Plan plan, CableRouter.End to) {
        List<long[]> ends = new ArrayList<>();
        for (CableRouter.End w : plan.waypoints) ends.add(new long[]{w.x(), w.y(), w.z()});
        ends.add(new long[]{plan.start.x(), plan.start.y(), plan.start.z()});
        if (to != null) ends.add(new long[]{to.x(), to.y(), to.z()});
        return ends;
    }

    /** What the click would do, after the preview's length: " \u2014 open end", " \u2014 joins", " \u2014 connects" or " \u2014 waypoint". */
    static String suffix(boolean again, boolean join, boolean finish) {
        return again ? " \u2014 " + mods.eln.i18n.I18N.tr("open end")
            : join ? " \u2014 " + mods.eln.i18n.I18N.tr("joins")
            : finish ? " \u2014 " + mods.eln.i18n.I18N.tr("connects")
            : " \u2014 " + mods.eln.i18n.I18N.tr("waypoint");
    }

    /**
     * The preview's action-bar line for the player aiming at hit on face of pos with kit, worked out at once (GameTests):
     * why there is no end there, the route's line, or, with no route started, the port a start beside it goes to or null.
     */
    public static String previewForTests(ServerPlayer p, KitSupply kit, BlockPos pos, net.minecraft.core.Direction face, net.minecraft.world.phys.Vec3 hit) {
        ServerLevel level = (ServerLevel) p.level();
        RoutePlacer.Plan plan = RoutePlacer.plan(p.getUUID());
        if (plan != null && plan.kind != RoutePlacer.of(kit)) plan = null;
        boolean quiet = quiet(p.getUUID(), pos, plan != null);
        RoutePlacer.Click c = RoutePlacer.of(kit).endAt(level, pos, face, hit, VoxelNode.eyeOf(p, hit), kit.tier(), kit.spec(), plan, false);
        if (c.at() == null) return quiet ? null : c.refusal();
        return plan == null ? quiet ? null : c.name() : job(p, level, kit, plan, c, false).answer().message;
    }

    /** ... and the boxes it outlines (previewForTests' aim): where a click would start, or the route's; none where there is no end. */
    public static List<int[]> previewBoxesForTests(ServerPlayer p, KitSupply kit, BlockPos pos, net.minecraft.core.Direction face, net.minecraft.world.phys.Vec3 hit) {
        ServerLevel level = (ServerLevel) p.level();
        RoutePlacer.Plan plan = RoutePlacer.plan(p.getUUID());
        RoutePlacer.Spec<?> k = RoutePlacer.of(kit);
        RoutePlacer.Click c = k.endAt(level, pos, face, hit, VoxelNode.eyeOf(p, hit), kit.tier(), kit.spec(), plan, false);
        if (c.at() == null) return List.of();
        return plan == null ? List.of(startMarker(k, c, kit.tier(), kit.spec())) : job(p, level, kit, plan, c, false).answer().boxes;
    }

    /** What the bag's preview aimed at hit says with no route on (tick's bag branch): fitAt's refusal, else the
     *  preview of the kind it picks (previewForTests), else null. GameTests: the preview and the click agree. */
    public static String bagPreviewForTests(ServerPlayer p, ItemStack bag, BlockPos pos, net.minecraft.core.Direction face, Vec3 hit) {
        ToolbagItem.Fit fit = ToolbagItem.fitAt(p.level(), bag, pos, face, hit, VoxelNode.eyeOf(p, hit), false);
        if (fit.kind() == null) return fit.refusal();
        return previewForTests(p, ToolbagItem.supply(bag, fit.kind()), pos, face, hit);
    }

    /** The kind whose start the bag's preview marks there with no route on (sneaking or not), or null. GameTests. */
    public static ToolbagItem.Kind bagStartForTests(ServerPlayer p, ItemStack bag, BlockPos pos, net.minecraft.core.Direction face, Vec3 hit, boolean sneak) {
        return ToolbagItem.fitAt(p.level(), bag, pos, face, hit, VoxelNode.eyeOf(p, hit), sneak).kind();
    }

    /** Why a kit can't lay or mend a run: it is short. "Need 12 blocks of cable (this kit has 5 blocks)", the one
     *  wording for the preview, the lay and the mend. */
    static String shortage(int need, String noun, String holder, int have) {
        return mods.eln.i18n.I18N.tr("Need %1$ of %2$ (%3$ has %4$)", KitItem.blocksText(need), noun, holder, KitItem.blocksText(have));
    }

    /**
     * Why a route click failed, on its own line above the action bar for a few seconds (Baughn 2026-11-18, #521: the
     * preview's next line, the route's length, replaced it on the action bar at once; client.RouteNoteHud).
     */
    public static void note(ServerPlayer p, String message) {
        LAST_NOTE.put(p.getUUID(), message);
        // (the route debug kit: in chat too, where nothing on the HUD can cover it)
        if (RouteDebug.on(p)) p.sendSystemMessage(net.minecraft.network.chat.Component.literal("[route debug] note: " + message));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(Eln.packetRouteNote);
            out.writeUTF(message.length() > 300 ? message.substring(0, 300) : message);
        } catch (IOException ignored) {
        }
        ElnNet.sendToPlayer(p, bos);
    }

    /** Log a step that took long (Baughn 2026-11-12: routes from a cable were slow to start; where does the time go?). */
    static void slow(String what, long t0, String detail) {
        long ms = (System.nanoTime() - t0) / 1_000_000;
        if (ms >= SLOW_MS) mods.eln.Eln.LOG.info("[eln route timing] {}: {} ms {}", what, ms, detail);
    }

    static final long SLOW_MS = 30;

    /** The last note sent to each player (GameTests read what a click said). */
    private static final Map<UUID, String> LAST_NOTE = new java.util.concurrent.ConcurrentHashMap<>();

    public static String lastNoteForTests(UUID player) {
        return LAST_NOTE.get(player);
    }

    public static void clearNoteForTests(UUID player) {
        LAST_NOTE.remove(player);
    }

    /** What the preview shows for a route: ok or not, its boxes (or a marker at the end), the action-bar line, and the
     *  route as searched (raw: the kind's path, before any cut at its joins; what a client sends with its click,
     *  RouteSync; null if none). */
    public record Answer(boolean ok, List<int[]> boxes, String message, Object raw, int why) {
        public Answer(boolean ok, List<int[]> boxes, String message) {
            this(ok, boxes, message, null, ok ? FINE : ROUTE);
        }

        public Answer(boolean ok, List<int[]> boxes, String message, Object raw) {
            this(ok, boxes, message, raw, ok ? FINE : ROUTE);
        }
    }

    /** Why an answer refuses (Answer.why): FINE it doesn't; START the click is at the start, or a waypoint too many; LAY the lay would refuse
     *  the route by itself; KIT the kit is short; ROUTE no route found (within the budget, over the snapshot: the server
     *  may find one, so a client doesn't refuse a click for it). */
    public static final int FINE = 0, START = 1, LAY = 2, KIT = 3, ROUTE = 4;

    /** A cable route to {@code at}, over a view of the world (GameTests: the snapshot gives the live route). */
    public static Answer answer(RouteView view, int tier, CableRouter.End start, long[] startJoin, List<CableRouter.End> wps, CableRouter.End at,
                                long[] endJoin, int have) {
        return answer(CablePlacer.ROUTE, view, tier, null, start, startJoin, wps, at, endJoin, have);
    }

    /** The kind's route to end over a view of the world (the preview thread): its outline and length, or why not. */
    static <P> Answer answer(RoutePlacer.Spec<P> k, RouteView view, int tier, KitSpec spec, CableRouter.End start, long[] startJoin,
                             List<CableRouter.End> wps, CableRouter.End end, long[] endJoin, int have) {
        return answer(k, view, tier, spec, start, startJoin, wps, end, endJoin, have, "this kit");
    }

    /** ... with have held by holder (KitSupply.holder: "this kit", "the Toolbag"). */
    static <P> Answer answer(RoutePlacer.Spec<P> k, RouteView view, int tier, KitSpec spec, CableRouter.End start, long[] startJoin,
                             List<CableRouter.End> wps, CableRouter.End end, long[] endJoin, int have, String holder) {
        return answerOf(k, k.route(view, tier, spec, start, startJoin, wps, end, endJoin, PREVIEW_BUDGET_MS), tier, spec, end, have, holder);
    }

    /** A routed preview's outline and line: why not, or the length (and whether the kit has it). */
    static <P> Answer answerOf(RoutePlacer.Spec<P> k, RoutePlacer.Routed<P> r, int tier, KitSpec spec, CableRouter.End end, int have, String holder) {
        if (r.error() != null) return new Answer(false, new ArrayList<>(List.of(marker(end))), RoutePlacer.unrouted(r));
        List<int[]> boxes = k.boxes(r, tier, spec);
        // (what the lay would refuse of the route by itself: shown as the click would say it, never as a route to take)
        String alone = k.layCheck(r, tier, spec);
        if (alone != null) return new Answer(false, boxes, RoutePlacer.cantLay(alone), null, LAY);
        int len = r.length();
        if (have < len)
            return new Answer(false, boxes, shortage(len, k.noun, holder, have), r.raw(), KIT);
        return new Answer(true, boxes, mods.eln.i18n.I18N.tr("%1$: %2$", k.title(), KitItem.blocksText(len)), r.raw());
    }

    /** Cable and pipe routes being laid are previewed by the client (G4: ClientRoutePreview), not here; off: all here. The
     *  server's setting (-Deln.serverCablePreview=true on the server turns it off, pipes too); the client follows what the
     *  plan packet says (RouteSync.PlanState.clientPreview). */
    public static volatile boolean CLIENT_PREVIEW = !Boolean.getBoolean("eln.serverCablePreview");

    /** The preview thread's time for one route (more than the click's: it doesn't hold up the server). */
    static final long PREVIEW_BUDGET_MS = 1500;

    /** Per player: the generation of the latest preview asked for (a newer one makes older answers stale). */
    private static final Map<UUID, Long> GEN = new java.util.concurrent.ConcurrentHashMap<>();

    /** One thread: previews queue behind each other, and stale ones are skipped. */
    private static final java.util.concurrent.ThreadPoolExecutor WORKER = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0, java.util.concurrent.TimeUnit.MILLISECONDS,
        new java.util.concurrent.LinkedBlockingQueue<>(), r -> {
        Thread t = new Thread(r, "Electrical Age route preview");
        t.setDaemon(true);
        return t;
    });

    /** Wait for the previews asked for so far (GameTests). */
    public static void awaitForTests() {
        try {
            WORKER.submit(() -> {}).get();
        } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Per player: its snapshots round its route's ends (RouteView.Around), each reused for a second. */
    private static final Map<UUID, RouteView.Around> SNAPS = new java.util.concurrent.ConcurrentHashMap<>();

    /** A snapshot of the blocks round these route ends (world voxels), reused while the aim stays inside it. */
    static RouteView snapshotAround(ServerPlayer p, ServerLevel level, List<long[]> ends) {
        return snapshotAround(p, level, ends, false);
    }

    /** ... fresh: always a new snapshot (RouteDebug's replay times one). */
    static RouteView snapshotAround(ServerPlayer p, ServerLevel level, List<long[]> ends, boolean fresh) {
        return SNAPS.computeIfAbsent(p.getUUID(), k -> new RouteView.Around(20)).take(level, ends, fresh);
    }

    /** A small cube round an end point (world voxels). */
    static int[] marker(CableRouter.End at) {
        return cube(at, 1);
    }

    /** A cube round it, half voxels either way. */
    private static int[] cube(CableRouter.End at, int half) {
        return new int[]{(int) at.x() - half, (int) at.y() - half, (int) at.z() - half, (int) at.x() + half, (int) at.y() + half, (int) at.z() + half};
    }

    /** A machine's port: a cube centred on where the cable or pipe meets it, a voxel bigger every way than the kind's start
     *  marker (a thick pipe would hide a small one). */
    static int[] port(RoutePlacer.Spec<?> k, CableRouter.End at, int tier, KitSpec spec) {
        return cube(at, k.half(tier, spec) + 1);
    }

    /** Where a click would start or put a waypoint: a cube of the kind's size (Spec.half: a pipe's, its bore), on an old
     *  pipe one that shows outside it. */
    private static int[] marker(RoutePlacer.Spec<?> k, RoutePlacer.Click c, int tier, KitSpec spec) {
        return cube(c.at(), Math.max(k.half(tier, spec), c.under() + 1));
    }

    /** Before a start, where a click would start: at a machine's port the port cube, else its marker. */
    static int[] startMarker(RoutePlacer.Spec<?> k, RoutePlacer.Click c, int tier, KitSpec spec) {
        return c.port() ? port(k, c.at(), tier, spec) : marker(k, c, tier, spec);
    }

    static void send(ServerPlayer p, boolean ok, List<int[]> boxes) {
        send(p, ok, boxes, false);
    }

    /** state: 0 won't work, 1 works, 2 works and connects to a machine (KitOutline's colours). */
    static void send(ServerPlayer p, boolean ok, List<int[]> boxes, boolean device) {
        send(p, ok, boxes, device, false);
    }

    /** ... debug: the client says when it first drew this outline (RouteDebug; a trailing byte, read if there). */
    static void send(ServerPlayer p, boolean ok, List<int[]> boxes, boolean device, boolean debug) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(Eln.packetKitPreview);
            out.writeByte(!ok ? 0 : device ? 2 : 1);
            int n = Math.min(boxes.size(), 2000);
            out.writeShort(n);
            for (int i = 0; i < n; i++) for (int v : boxes.get(i)) out.writeInt(v);
            out.writeByte(debug ? 1 : 0);
        } catch (IOException ignored) {
        }
        ElnNet.sendToPlayer(p, bos);
    }

    /** A pipe route's preview from start to end with no waypoints, on a snapshot round them (GameTests). */
    public static Answer pipeAnswerForTests(ServerLevel level, int tier, PipeRouter.End start, PipeRouter.End end) {
        int m = PipeRouter.MARGIN / 16 + 2;
        int x0 = (int) Math.floorDiv(Math.min(start.x(), end.x()), 16) - m, y0 = (int) Math.floorDiv(Math.min(start.y(), end.y()), 16) - m;
        int z0 = (int) Math.floorDiv(Math.min(start.z(), end.z()), 16) - m, x1 = (int) Math.floorDiv(Math.max(start.x(), end.x()), 16) + m;
        int y1 = (int) Math.floorDiv(Math.max(start.y(), end.y()), 16) + m, z1 = (int) Math.floorDiv(Math.max(start.z(), end.z()), 16) + m;
        return answer(PipePlacer.ROUTE, RouteView.snapshot(level, x0, y0, z0, x1, y1, z1), tier, null, PipePlacer.end(start), null, List.of(),
            PipePlacer.end(end), null, Integer.MAX_VALUE);
    }
}
