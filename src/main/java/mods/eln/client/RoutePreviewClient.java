package mods.eln.client;

import mods.eln.network.ElnNet;
import mods.eln.node.voxel.ClientRoutePreview;
import mods.eln.node.voxel.RouteSync;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * The cable route preview drawn by the client (router study G4, node.voxel.ClientRoutePreview): each tick the aim and
 * its end (RouteClient) go to the preview; its answers are drawn here (KitOutline, the action bar); a right-click sends
 * the route previewed for the end clicked, just before the click itself (RouteSync). `/elnc routedebug` says, per
 * answer, how long it took from the aim.
 */
public final class RoutePreviewClient {
    private RoutePreviewClient() {
    }

    static boolean debug;
    /** The route (plan and revision) whose line is on the action bar, or null; since when (game time). */
    private static String said;
    private static long saidAt;

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        RouteSync.PlanState ps = RouteClient.plan();
        BlockHitResult bh = mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK ? b : null;
        // (the end only while a route of the kit in hand is being laid: not every tick for any aim)
        RouteClient.End end = bh == null || !ClientRoutePreview.owns(mc.player, ps) ? null : RouteClient.endFor(bh, ps.tier());
        if (end != null || ClientRoutePreview.active()) {   // (where the player looks, far: the search grows that way between aims)
            var far = mods.eln.node.voxel.SightLine.pick(mc.player, ClientRoutePreview.LEAN_REACH);
            // (nothing within reach: the point at reach along the look; the search's box bounds where it goes anyway)
            ClientRoutePreview.lean(far == null ? null : far.getLocation());
        }
        ClientRoutePreview.tick(mc.level, mc.player, bh, ps, end == null ? null : end.at(), end == null ? null : end.join(), end != null && end.finish(),
            end != null && end.port(), end == null ? null : end.refusal());
        mods.eln.node.voxel.RoutePreviewDriver.Shown s = ClientRoutePreview.latest();
        if (s == null) return;
        mods.eln.client.render.KitOutline.show(!s.ok() ? 0 : s.port() ? 2 : 1, s.boxes());
        // (aimed at nothing: the line of the aim before goes, unless a click has changed the route since and said so, or it has
        // gone by itself: KitPreview.say)
        String of = s.plan() + "|" + s.revision();
        long now = mc.level.getGameTime();
        if (s.message() != null || of.equals(said) && now - saidAt < mods.eln.node.voxel.KitPreview.LINE_TICKS)
            mc.player.sendOverlayMessage(Component.literal(s.message() == null ? "" : s.message()));
        said = s.message() == null ? null : of;
        saidAt = now;
        if (debug && s.aim() != null)
            mc.player.sendSystemMessage(Component.literal("[route debug] client preview " + (System.nanoTime() - s.aimedNanos()) / 1_000_000 + " ms after the aim (snapshot "
                + s.snapMs() + " ms, route " + s.routeMs() + " ms" + (s.raw() == null ? "" : ", " + s.raw().size() + " steps") + "); end " + at(s.aim()) + " ("
                + (end != null && end.server() ? "the server's" : "the client's") + "), start " + (ps.active() ? at(ps.start()) : "-")
                + (s.note() == null ? "" : "; " + s.note())));
    }

    private static String at(mods.eln.node.voxel.CableRouter.End e) {
        return e == null ? "-" : e.x() + "," + e.y() + "," + e.z() + "/" + e.attach();
    }

    /** A right-click about to go: the route previewed for the end clicked goes first, if there is one. */
    static void beforeUse() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !ClientRoutePreview.active()) return;
        if (!(mc.hitResult instanceof BlockHitResult bh) || bh.getType() != HitResult.Type.BLOCK || mc.player.isSecondaryUseActive()) return;
        RouteSync.PlanState ps = RouteClient.plan();
        byte[] b = ClientRoutePreview.clickBytes(ps, RouteClient.endFor(bh, ps.tier()).at(), mc.level.getGameTime());
        if (b != null) ElnNet.sendToServer(b);
        else if (debug) mc.player.sendSystemMessage(Component.literal("[route debug] no previewed route for this click (" + ClientRoutePreview.noSend()
            + "): the server routes it"));
    }
}
