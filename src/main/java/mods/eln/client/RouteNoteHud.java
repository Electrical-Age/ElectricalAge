package mods.eln.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.io.DataInputStream;
import java.io.IOException;

/**
 * Why a kit's route click failed (Eln.packetRouteNote, node.voxel.KitPreview.note), on a line of its own just above the
 * action bar for a few seconds (Baughn 2026-11-18, #521: the route preview's length line replaced it on the action bar
 * at once). It fades out over its last half second; a newer note replaces it.
 */
public final class RouteNoteHud {
    private RouteNoteHud() {
    }

    private static final int LINE = 10;
    static final long SHOW_MS = 3000, FADE_MS = 500;
    static String text;
    static long until;

    public static void read(DataInputStream stream) throws IOException {
        text = stream.readUTF();
        until = System.currentTimeMillis() + SHOW_MS;
        var player = Minecraft.getInstance().player;
        if (RoutePreviewClient.debug && player != null)   // (what a click said, in the log with the previews: the line itself is gone in seconds)
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[route debug] note: " + text));
        mods.eln.node.voxel.ClientRoutePreview.release();   // (a refused click: the preview goes on at once)
    }

    /** The note showing now in lines as wide as the screen takes, or none. */
    private static java.util.List<net.minecraft.util.FormattedCharSequence> lines(GuiGraphicsExtractor g) {
        return text == null || until <= System.currentTimeMillis() ? java.util.List.of()
            : Minecraft.getInstance().font.split(net.minecraft.network.chat.Component.literal(text), g.guiWidth() - 16);
    }

    /** How far the lines above the note move up for one of several lines (ToolbagHud). */
    static int raised(GuiGraphicsExtractor g) {
        return LINE * Math.max(0, lines(g).size() - 1);
    }

    static void render(GuiGraphicsExtractor g, DeltaTracker dt) {
        var mc = Minecraft.getInstance();
        long left = until - System.currentTimeMillis();
        if (text == null || left <= 0 || mc.player == null) return;
        int alpha = (int) (255 * Math.min(1.0, left / (double) FADE_MS));
        if (alpha < 8) return;   // (near 0 the font draws it opaque)
        // (the action bar's line is centred 68 px above the bottom; this one a line above it, one too wide for the screen in
        // as many lines as it takes, upward)
        int y = g.guiHeight() - 68 - 4 - 12 - raised(g);
        for (var line : lines(g)) {
            g.text(mc.font, line, (g.guiWidth() - mc.font.width(line)) / 2, y, (alpha << 24) | 0xFF9090, true);
            y += LINE;
        }
    }
}
