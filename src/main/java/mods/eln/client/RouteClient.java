package mods.eln.client;

import mods.eln.node.voxel.RoutePlacer;
import mods.eln.node.voxel.RouteSync;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;

import java.io.DataInputStream;
import java.io.IOException;

/**
 * The client's side of routing (router study G3, node.voxel.RouteSync): the player's route plan as the server last sent
 * it, the server's end for the last aim, and the end for the aim now: the server's if it is for this aim's cell and
 * this plan, else the client's own where the kind has one (a cable's at a plain surface or a branch: RouteSync.clickAt),
 * else none yet.
 */
public final class RouteClient {
    private RouteClient() {
    }

    private static volatile RouteSync.PlanState plan = RouteSync.PlanState.NONE;
    private static volatile RouteSync.Aim aim;

    static void readPlan(DataInputStream in) throws IOException {
        RouteSync.PlanState was = plan;
        plan = RouteSync.readPlan(in);
        // (the route laid, cancelled or lapsed: the client's last outline goes now; the server's next one follows this)
        if (was.active() && !plan.active() && mods.eln.node.voxel.ClientRoutePreview.active())
            mods.eln.client.render.KitOutline.show(1, java.util.List.of());
    }

    static void readAim(DataInputStream in) throws IOException {
        aim = RouteSync.readAim(in);
    }

    /** Logged out: nothing of the old server's plan or aim is kept. */
    public static void reset() {
        plan = RouteSync.PlanState.NONE;
        aim = null;
    }

    public static RouteSync.PlanState plan() {
        return plan;
    }

    /** The click at the aim (its end, or why none; null: not known yet), and whether the server said it (else the client's
     *  own). */
    public record End(RoutePlacer.Click click, boolean server) {}

    /** The end for the aim hit (a block), for the plan: a click's. */
    public static End endFor(BlockHitResult hit) {
        return at(hit, false);
    }

    /** ... to preview (RouteSync.previewAt: maybe the aim of a moment ago). */
    static End previewFor(BlockHitResult hit) {
        return at(hit, true);
    }

    private static End at(BlockHitResult hit, boolean preview) {
        RouteSync.Aim a = aim;
        RouteSync.PlanState p = plan;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return new End(null, false);
        var eye = mc.player.getEyePosition();
        RoutePlacer.Click c = preview ? RouteSync.previewAt(a, p, mc.level, hit, eye) : RouteSync.clickAt(a, p, mc.level, hit, eye);
        return new End(c, a != null && c == a.click());
    }
}
