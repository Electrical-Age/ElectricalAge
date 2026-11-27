package mods.eln.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * A client smoke test for the 1.21.1 backport, only with -Deln.smoke (gradle runClient -PelnSmoke): in the quick-play
 * world it lays /elnlab gallery (every device) and /elnlab voxelgallery, takes screenshots of them from above
 * (screenshots/eln_smoke_*.png) and quits. Nothing happens without the property.
 */
final class SmokeTest {
    private SmokeTest() {
    }

    static void install() {
        if (System.getProperty("eln.smoke") == null) return;
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
    }

    static int ticks = -1;
    static BlockPos origin;

    static void command(String c) {
        var mc = Minecraft.getInstance();
        mods.eln.Eln.LOG.info("eln smoke: /{}", c);
        mc.player.connection.sendCommand(c);
    }

    static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, "eln_smoke_" + name + ".png", mc.getMainRenderTarget(),
            m -> mods.eln.Eln.LOG.info("eln smoke: {}", m.getString()));
    }

    static void tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null && ticks < 0) return;
        ticks++;
        BlockPos p = mc.player.blockPosition();
        switch (ticks) {
            case 20 -> {
                origin = new BlockPos(p.getX() + 4, p.getY(), p.getZ() + 4);
                mc.options.hideGui = true;
                // spectator: the camera stays where /tp puts it (a creative player that isn't flying falls)
                command("gamemode spectator");
                command("time set noon");
                command("weather clear");
                command("gamerule doDaylightCycle false");
                command("elnlab gallery " + origin.getX() + " " + origin.getY() + " " + origin.getZ());
            }
            // the six-node rows from above and in front (yaw 0 looks along +z)
            case 60 -> command("tp @s " + (origin.getX() + 12) + " " + (origin.getY() + 7) + " " + (origin.getZ() - 4) + " 0 40");
            case 160 -> shot("six");
            case 170 -> command("tp @s " + (origin.getX() + 20) + " " + (origin.getY() + 12) + " " + (origin.getZ() + 40) + " 0 40");
            case 270 -> shot("transparent");
            case 280 -> command("tp @s " + (origin.getX() + 60) + " " + (origin.getY() + 14) + " " + (origin.getZ() + 80) + " 0 40");
            case 380 -> shot("transparent2");
            case 400 -> mc.stop();
            default -> {
            }
        }
    }
}
