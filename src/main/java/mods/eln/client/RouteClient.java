package mods.eln.client;

import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.RouteSync;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;

import java.io.DataInputStream;
import java.io.IOException;

/**
 * The client's side of routing (router study G3, node.voxel.RouteSync): the player's route plan as the server last sent
 * it, the server's end for the last aim, and the end for the aim now: the server's if it is for this aim's cell and
 * this plan, else the client's own for a plain surface or a branch (CablePlacer.localEnd), else none yet.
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

    /** An end for the aim: where, the join (or null), whether a click there finishes, a machine's port, why none, and
     *  whether the server said it (else the client's own guess, or nothing known: at null, refusal null). */
    public record End(CableRouter.End at, long[] join, boolean finish, boolean port, String refusal, boolean server) {}

    /** The end for the aim hit (a block), for a kit of tier. */
    public static End endFor(BlockHitResult hit, int tier) {
        RouteSync.Aim a = aim;
        RouteSync.PlanState p = plan;
        // (aimed where the start was clicked: the start itself, so the preview says "That's the start" whatever the
        // aim's own end resolves to there now: the server's eye at the click, a pick by the eye, a snap)
        if (p.active() && p.atStart(hit.getBlockPos(), hit.getDirection().get3DDataValue(), hit.getLocation()))
            return new End(p.start(), p.startJoin(), false, false, null, true);
        if (a != null && a.plan() == p.id() && a.of(hit.getBlockPos(), hit.getDirection().get3DDataValue(), hit.getLocation()))
            return new End(a.at(), a.join(), a.finish(), a.port(), a.refusal(), true);
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return new End(null, null, false, false, null, false);
        long[][] join = new long[1][];
        CableRouter.End at = CablePlacer.localEnd(mc.level, hit.getBlockPos(), hit.getDirection(), hit.getLocation(), mc.player.getEyePosition(),
            !p.active(), join, tier);
        return new End(at, join[0], at != null && at.dir() >= 0, false, null, false);
    }
}
