package mods.eln.client;

import mods.eln.quad.Quadcopter;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The quadcopter's flight HUD (Baughn 2026-12-20: the take-off UI turns into a flight simulator style HUD when you're
 * seated), in HUD green while you ride one: a heading tape at the top; left of the crosshair the ground speed, right of
 * it the height above the ground and the climb rate; left of the hotbar an attitude ball (sky and ground, rolled and
 * pitched with the frame); right of the hotbar the fuel with about how long it lasts, the flight mode and its key, and
 * a warning when the engine is fouled. (No warning for running dry: it stops, and the rider falls off the swing.) Drawn with fills and text, so it stays crisp at any GUI scale.
 */
public final class QuadHud {
    private QuadHud() {
    }

    static final int GREEN = 0xFF50FF70, DIM = 0xFF2E9A44, SHADE = 0x80000000, AMBER = 0xFFFFB030, RED = 0xFFFF4040;
    static final int SKY = 0xFF3A78C8, GROUND = 0xFF8A5A2C, R = VehicleHud.R;
    /** The heading tape: its half-width (px) and scale (px per degree). */
    static final int TAPE = 60;
    static final float TAPE_SCALE = 1.5f;
    static float shownSpeed, shownClimb;

    static void render(GuiGraphicsExtractor g, DeltaTracker dt) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getVehicle() instanceof Quadcopter q)) {
            shownSpeed = shownClimb = 0;
            return;
        }
        float a = dt.getGameTimeDeltaPartialTick(false);
        double v = Math.hypot(q.getX() - q.xo, q.getZ() - q.zo) * 20, climb = (q.getY() - q.yo) * 20;
        shownSpeed += (float) (v - shownSpeed) * 0.15f;
        shownClimb += (float) (climb - shownClimb) * 0.15f;
        int w = g.guiWidth(), h = g.guiHeight(), cx = w / 2, cy = h / 2;
        var font = mc.font;

        heading(g, font, cx, 4, Mth.wrapDegrees(q.getYRot(a)));

        // ground speed left of the crosshair, height and climb right of it
        String spd = Math.round(shownSpeed * 3.6) + " km/h";
        boxed(g, font, cx - 50 - font.width(spd), cy - 4, spd, GREEN);
        int ground = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(q.getX()), Mth.floor(q.getZ()));
        String alt = Math.max(0, Math.round(q.getY() - ground)) + " m";
        boxed(g, font, cx + 50, cy - 4, alt, GREEN);
        String vs = (shownClimb >= 0.05 ? "↑ " : shownClimb <= -0.05 ? "↓ " : "") + String.format(java.util.Locale.ROOT, "%.1f m/s", Math.abs(shownClimb));
        g.text(font, vs, cx + 52, cy + 8, DIM, true);

        // the attitude ball left of the hotbar (where the bike's speedometer is)
        attitude(g, VehicleHud.dialX(g), VehicleHud.dialY(g), Mth.lerp(a, q.pitchO, q.pitch), Mth.lerp(a, q.rollO, q.roll));

        // right of the hotbar: fuel and time left, mode, warnings
        int x = cx + 91 + 8, y = h - 44;
        float fuel = q.fuelFill();
        g.fill(x, y, x + 50, y + 5, SHADE);
        g.fill(x, y, x + Math.round(50 * fuel), y + 5, fuel < 0.1f ? RED : GREEN);
        long s = Math.round(q.secondsLeft(shownSpeed));
        g.text(font, Component.translatable("hud.eln.quadcopter.fuel", s / 60, String.format(java.util.Locale.ROOT, "%02d", s % 60)), x, y + 8, GREEN, true);
        Component key = ClientKeys.FLIGHT_MODE.getTranslatedKeyMessage();
        g.text(font, Component.translatable("hud.eln.quadcopter.mode." + q.mode().name().toLowerCase(java.util.Locale.ROOT)).append(" [").append(key).append("]"),
            x, y + 18, GREEN, true);
        if (q.mode() == mods.eln.quad.QuadPhysics.Mode.CRUISE) {   // (AdventurAgent: Cruise didn't show what it holds)
            double[] hold = q.cruiseHold();
            g.text(font, Component.translatable("hud.eln.quadcopter.hold", Math.round(Math.hypot(hold[0], hold[1]) * 3.6),
                String.format(java.util.Locale.ROOT, "%+.1f", hold[2])), x, y + 28, GREEN, true);
        }
        boolean blink = (mc.player.tickCount / 8) % 2 == 0;
        if (q.fouling() > Quadcopter.SPUTTER_FOUL && blink) {
            center(g, font, cx, 20, Component.translatable("hud.eln.quadcopter.fouled"), AMBER);
        }
    }

    /** A tape of compass headings centred on yaw (Minecraft's: 0 south, 90 west), the heading in a box under it. */
    static void heading(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, int cx, int y, float yaw) {
        // as a compass: 0 north, clockwise
        float hdg = ((yaw + 180) % 360 + 360) % 360;
        g.fill(cx - TAPE, y, cx + TAPE, y + 18, SHADE);
        for (int d = (int) Math.floor(hdg - TAPE / TAPE_SCALE); d <= hdg + TAPE / TAPE_SCALE; d++) {
            if (Math.floorMod(d, 10) != 0) continue;
            int x = Math.round(cx + (d - hdg) * TAPE_SCALE);
            if (x <= cx - TAPE || x >= cx + TAPE - 1) continue;
            int m = Math.floorMod(d, 360);
            g.fill(x, y, x + 1, y + (m % 30 == 0 ? 5 : 3), GREEN);
            if (m % 30 == 0) {
                String label = switch (m) {
                    case 0 -> "N";
                    case 90 -> "E";
                    case 180 -> "S";
                    case 270 -> "W";
                    default -> String.valueOf(m / 10);
                };
                g.text(font, label, x - font.width(label) / 2 + 1, y + 7, GREEN, false);
            }
        }
        // the caret, and the heading in degrees beneath
        g.fill(cx, y, cx + 1, y + 7, 0xFFFFFFFF);
        String s = String.format(java.util.Locale.ROOT, "%03d", Math.round(hdg) % 360);
        boxed(g, font, cx - font.width(s) / 2, y + 21, s, GREEN);
    }

    /** An attitude ball: sky over ground, the horizon rolled by roll and moved up by pitch (nose down: more ground, as a real one). */
    static void attitude(GuiGraphicsExtractor g, int cx, int cy, float pitch, float roll) {
        float rr = roll * Mth.DEG_TO_RAD, sn = Mth.sin(rr), cs = Mth.cos(rr);
        // (QuadPhysics tilts at most 45 degrees, in Sport: the horizon then sits 0.8 R off the middle)
        float off = Mth.clamp(-pitch / 45f * 0.8f * R, -R, R);
        VehicleHud.disc(g, cx, cy, R + 1, mods.eln.client.gui.EaGauge.RIM);
        for (int dy = -R; dy <= R; dy++) {
            int dx = (int) Math.floor(Math.sqrt(R * R - dy * dy + 0.5));
            for (int px = -dx; px <= dx; px++) {
                // the point in the horizon's frame: above the (rolled, shifted) line is sky
                float up = -(px * sn + dy * cs) + off;
                g.fill(cx + px, cy + dy, cx + px + 1, cy + dy + 1, up > 0 ? SKY : GROUND);
            }
        }
        // the frame's symbol, fixed: wings and a dot
        g.fill(cx - 9, cy, cx - 3, cy + 1, 0xFFFFD040);
        g.fill(cx + 3, cy, cx + 9, cy + 1, 0xFFFFD040);
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFD040);
    }

    static void boxed(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, int x, int y, String s, int color) {
        g.fill(x - 2, y - 2, x + font.width(s) + 1, y + 9, SHADE);
        g.text(font, s, x, y, color, false);
    }

    static void center(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, int cx, int y, Component c, int color) {
        g.text(font, c, cx - font.width(c) / 2, y, color, true);
    }
}
