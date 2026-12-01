package mods.eln.client;

import mods.eln.node.voxel.SpaceCheck;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * `/elnc spacecheck [r]` (router study G2): the cable router's view of the blocks within r of the player's feet, read
 * through the client's route view (what voxel blocks publish, never the server's node), written per block to
 * eln-dumps/spacecheck-client.csv under the game directory; then `/elnlab spacecheck` asks the server for its view of
 * the same blocks and says whether the two agree.
 */
final class SpaceCheckClient {
    private SpaceCheckClient() {
    }

    static int run(int r) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return 0;
        BlockPos at = mc.player.blockPosition();
        String msg;
        String hash = null;
        try {
            long t0 = System.nanoTime();
            hash = SpaceCheck.fingerprintAround(mc.level, at.getX(), at.getY(), at.getZ(), r, mc.gameDirectory.toPath().resolve("eln-dumps"),
                "spacecheck-client");
            msg = "client space " + hash + " round " + at.toShortString() + " r " + r + " (" + (System.nanoTime() - t0) / 1_000_000 + " ms)";
        } catch (java.io.IOException | RuntimeException e) {
            msg = "spacecheck failed: " + e;
        }
        mc.player.sendSystemMessage(Component.literal(msg));
        if (hash == null) return 1;
        // (the server's side is a lab command: op only)
        if (!mc.player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
            mc.player.sendSystemMessage(Component.literal("the server's side (/elnlab spacecheck) needs op here: not compared"));
            return 1;
        }
        mc.player.connection.sendCommand("elnlab spacecheck " + at.getX() + " " + at.getY() + " " + at.getZ() + " " + r + " " + hash);
        return 1;
    }
}
