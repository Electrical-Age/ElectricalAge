package mods.eln.client;

import mods.eln.bike.BikePhysics;
import mods.eln.bike.ElectricBike;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The electric bike's speedometer (Baughn 2026-10-28: tell players it needs a battery): while you ride one, a round dial
 * left of the hotbar (clear of the offhand slot, hearts and jump bar) with its needle from 0 to the powered top speed in
 * km/h, a digital readout, and the battery beside it; with no battery, or a flat one, the battery turns into a red
 * empty-battery symbol that blinks slowly. Drawn with fills, so it stays crisp at any GUI scale.
 */
public final class BikeHud {
    private BikeHud() {
    }

    static final int R = VehicleHud.R;
    static float shownSpeed;

    static void render(GuiGraphicsExtractor g, DeltaTracker dt) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getVehicle() instanceof ElectricBike bike)) {
            shownSpeed = 0;
            return;
        }
        // the bike's horizontal speed, smoothed (b/s)
        double v = Math.hypot(bike.getX() - bike.xo, bike.getZ() - bike.zo) * 20;
        shownSpeed += (float) (v - shownSpeed) * 0.15f;
        double top = BikePhysics.VMAX_POWERED * 20 * 3.6;   // km/h
        double kmh = shownSpeed * 3.6;
        int cx = VehicleHud.dialX(g), cy = VehicleHud.dialY(g);
        VehicleHud.speedometer(g, mc.font, kmh, top);
        // the battery, left of the dial
        battery(g, cx - R - 12, cy - 9, bike.syncedCharge(), mc.player.tickCount);
    }

    /** An upright battery 8 x 18 at (x, y): a charge bar (EaGauge.chargeBar) with a terminal; with none or flat, a red outline with a slash. */
    static void battery(GuiGraphicsExtractor g, int x, int y, float charge, int ticks) {
        boolean empty = charge <= 0.001f;
        int bw = 8, bh = 18;
        if (empty) {
            if ((ticks / 10) % 3 == 2) return;   // (blinks: on 1 s, off 0.5 s)
            int red = 0xFFE03030;
            g.fill(x + 2, y - 2, x + bw - 2, y, red);
            g.fill(x, y, x + bw, y + bh, red);
            g.fill(x + 1, y + 1, x + bw - 1, y + bh - 1, 0xFF15181C);
            for (int i = 0; i < bh - 2; i++) VehicleHud.dot(g, x + 1 + (bw - 3) * (1 - i / (float) (bh - 3)), y + 1 + i, red);
            return;
        }
        g.fill(x + 2, y - 2, x + bw - 2, y, mods.eln.client.gui.EaGauge.RIM);
        mods.eln.client.gui.EaGauge.chargeBar(g, x, y, bw, bh, charge, true);
    }
}
