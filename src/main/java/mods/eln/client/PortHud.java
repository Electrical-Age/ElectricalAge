package mods.eln.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.io.DataInputStream;
import java.io.IOException;

/**
 * What the port the player points at is for (Eln.packetPortLabel, node.voxel.PortAt; Baughn 2026-12-13: a flange, an
 * electrical, bus or signal terminal names itself on the HUD, in all cases), small, just under the crosshair. It shows
 * while the server says the aim is on a port, and goes when the aim leaves it.
 */
public final class PortHud {
    private PortHud() {
    }

    static String text = "";

    public static void read(DataInputStream stream) throws IOException {
        text = stream.readUTF();
    }

    static void render(GuiGraphicsExtractor g, DeltaTracker dt) {
        var mc = Minecraft.getInstance();
        if (text.isEmpty() || mc.player == null || mc.gui.screen() != null) return;
        int w = mc.font.width(text);
        // (under the crosshair, clear of it and of the attack indicator drawn just below it)
        g.text(mc.font, text, (g.guiWidth() - w) / 2, g.guiHeight() / 2 + 16, 0xE0E8E8E8, true);
    }

    /** On leaving a server: nothing is aimed at (the server forgets what it sent). */
    public static void clear() {
        text = "";
    }
}
