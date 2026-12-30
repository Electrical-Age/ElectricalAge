package mods.eln.client;

import mods.eln.client.gui.EaGauge;
import mods.eln.quadbike.QuadBike;
import mods.eln.quadbike.QuadBikePhysics;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * The quad bike's dials while you ride one: the bikes' speedometer left of the hotbar, its fuel beside it, and over them
 * how long the fuel lasts at what the bike burns now; or why the engine won't run, or that it is fouled.
 */
public final class QuadBikeHud {
    private QuadBikeHud() {
    }

    static float shownSpeed;

    static void render(GuiGraphicsExtractor g, DeltaTracker dt) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getVehicle() instanceof QuadBike q)) {
            shownSpeed = 0;
            return;
        }
        double v = Math.hypot(q.getX() - q.xo, q.getZ() - q.zo) * 20;
        shownSpeed += (float) (v - shownSpeed) * 0.15f;
        int cx = VehicleHud.dialX(g), cy = VehicleHud.dialY(g), left = cx - VehicleHud.R - 12;
        VehicleHud.speedometer(g, mc.font, shownSpeed * 3.6, QuadBikePhysics.VMAX * 20 * 3.6);
        EaGauge.chargeBar(g, left, cy - 9, 8, 18, q.fuelFill(), true);
        long s = Math.round(q.secondsLeft());
        boolean fouled = q.fouling() > mods.eln.quad.Quadcopter.SPUTTER_FOUL;
        Component stopped = q.cantRun();
        Component line = stopped != null ? stopped
            : fouled && mc.player.tickCount / 40 % 2 == 0 ? Component.translatable("hud.eln.quadcopter.fouled")
            : Component.translatable("hud.eln.quadcopter.fuel", s / 60, String.format(java.util.Locale.ROOT, "%02d", s % 60));
        g.text(mc.font, line, cx + VehicleHud.R - mc.font.width(line), cy - VehicleHud.R - 12, stopped == null && !fouled ? 0xFFFFFFFF : 0xFFFFB030, true);
    }
}
