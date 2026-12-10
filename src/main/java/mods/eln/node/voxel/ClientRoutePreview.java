package mods.eln.node.voxel;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

import java.util.UUID;

/**
 * The cable route preview on the client (router study G4): one RoutePreviewDriver on the client's own worker thread,
 * under the client's key. No client classes (client.RoutePreviewClient draws).
 */
public final class ClientRoutePreview {
    private ClientRoutePreview() {
    }

    /** The key the client's placement search and world cache are kept under (PlacementPreview: in a single-player game
     *  the integrated server's players share those maps). */
    static final UUID KEY = new UUID(0x456c6563L, 0x436c69656e74L);

    private static final java.util.concurrent.ThreadPoolExecutor POOL = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0,
        java.util.concurrent.TimeUnit.MILLISECONDS, new java.util.concurrent.LinkedBlockingQueue<>(), r -> {
        Thread t = new Thread(r, "Electrical Age route preview (client)");
        t.setDaemon(true);
        return t;
    });

    static final RoutePreviewDriver CLIENT = new RoutePreviewDriver(KEY, new RoutePreviewDriver.Worker() {
        public void execute(Runnable job) {
            POOL.execute(job);
        }

        public boolean idle() {
            return POOL.getQueue().isEmpty();
        }
    });

    public static final double LEAN_REACH = RoutePreviewDriver.LEAN_REACH;

    public static RoutePreviewDriver.Shown latest() {
        return CLIENT.latest();
    }

    public static void release() {
        CLIENT.release();
    }

    static RoutePlacer.Plan current() {
        return CLIENT.current();
    }

    public static boolean owns(Player player, RouteSync.PlanState ps) {
        return RoutePreviewDriver.owns(player, ps);
    }

    public static boolean active() {
        return CLIENT.active();
    }

    public static void tick(Level level, Player player, BlockHitResult hit, RouteSync.PlanState ps, CableRouter.End at, long[] join, boolean finish,
                            boolean port, String refusal) {
        CLIENT.tick(level, player, hit, ps, at, join, finish, port, refusal);
    }

    public static byte[] clickBytes(RouteSync.PlanState ps, CableRouter.End at, long gameTime) {
        return CLIENT.clickBytes(ps, at, gameTime);
    }

    /** Why the last click went without the preview's route (the route debug kit). */
    public static String noSend() {
        return CLIENT.noSend;
    }

    public static void lean(net.minecraft.world.phys.Vec3 at) {
        CLIENT.lean(at);
    }

    /** The route debug kit on or off (the answers carry the search's figures). */
    public static void debug(boolean on) {
        CLIENT.debug = on;
    }

    public static void reset() {
        CLIENT.reset();
    }

    public static boolean seesChangeForTests(Level level, Player player, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction face,
                                             net.minecraft.world.phys.Vec3 hit, Runnable change) {
        return CLIENT.seesChangeForTests(level, player, pos, face, hit, change);
    }

    public static KitPreview.Answer answerForTests(Level level, Player player, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction face,
                                                   net.minecraft.world.phys.Vec3 hit) {
        return CLIENT.answerForTests(level, player, pos, face, hit);
    }
}
