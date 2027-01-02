package mods.eln.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/** What the vehicles' HUDs share (BikeHud, QuadHud, QuadBikeHud): a round dial left of the hotbar, clear of the offhand slot, hearts and jump bar. */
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

    /** The needle sweeps 270 degrees, from bottom-left (0) clockwise to bottom-right (top speed). */
    static final float START = 225, SWEEP = 270;

    /** A round speedometer left of the hotbar: ticks every tenth of the top speed (km/h), a needle, and the speed in its open bottom. */
    static void speedometer(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, double kmh, double top) {
        int cx = dialX(g), cy = dialY(g);
        // face: a dark disc with a light rim
        disc(g, cx, cy, R + 1, mods.eln.client.gui.EaGauge.RIM);
        disc(g, cx, cy, R, mods.eln.client.gui.EaGauge.INSIDE);
        // ticks every tenth, longer every half
        for (int i = 0; i <= 10; i++) {
            float a = angle(i / 10f);
            int len = i % 5 == 0 ? 4 : 2;
            for (int k = 0; k < len; k++) dot(g, cx + Mth.cos(a) * (R - 1 - k), cy - Mth.sin(a) * (R - 1 - k), i == 10 ? 0xFFE05050 : 0xFFD8DCE0);
        }
        // needle
        float a = angle((float) Math.min(1.05, kmh / top));
        for (float r = 0; r < R - 3; r += 0.5f) dot(g, cx + Mth.cos(a) * r, cy - Mth.sin(a) * r, 0xFFFF7030);
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFB0B8C0);
        // readout, in the open bottom of the dial
        String s = String.valueOf(Math.round(kmh));
        g.text(font, s, cx - font.width(s) / 2, cy + 5, 0xFFFFFFFF, false);
    }

    /** About how long the fuel lasts. */
    static net.minecraft.network.chat.Component fuelLeft(double seconds) {
        long s = Math.round(seconds);
        return net.minecraft.network.chat.Component.translatable("hud.eln.quadcopter.fuel", s / 60, String.format(java.util.Locale.ROOT, "%02d", s % 60));
    }

    /** Dial angle (radians, maths convention) for a share of top speed. */
    static float angle(float share) {
        return (float) Math.toRadians(START - SWEEP * share);
    }

    static void dot(GuiGraphicsExtractor g, float x, float y, int color) {
        int ix = Math.round(x), iy = Math.round(y);
        g.fill(ix, iy, ix + 1, iy + 1, color);
    }
}
