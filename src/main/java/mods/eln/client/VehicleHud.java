package mods.eln.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** What the vehicles' HUDs share (BikeHud, QuadHud): a round dial left of the hotbar, clear of the offhand slot, hearts and jump bar. */
final class VehicleHud {
    private VehicleHud() {
    }

    /** The dial's radius (px); its rim is EaGauge.RIM. */
    static final int R = 17;

    /** The dial's centre. */
    static int dialX(GuiGraphicsExtractor g) {
        return g.guiWidth() / 2 - 91 - 29 - 6 - R;
    }

    static int dialY(GuiGraphicsExtractor g) {
        return g.guiHeight() - R - 4;
    }

    static void disc(GuiGraphicsExtractor g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int dx = (int) Math.floor(Math.sqrt(r * r - dy * dy + 0.5));
            g.fill(cx - dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
        }
    }
}
