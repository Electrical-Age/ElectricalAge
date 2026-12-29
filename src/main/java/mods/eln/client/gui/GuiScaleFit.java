package mods.eln.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * Lowers the window's GUI scale while a screen is open whose panel doesn't fit at the player's own (Baughn 2026-11-18:
 * "the largest GUI scale (&lt;= the set one) which makes it fit"; every EA screen since 2026-12-29). Automatic GUI scale
 * leaves 240 GUI px of height at 720p and 1440p. The screen calls {@link #fit} first thing in init() and {@link #restore}
 * in removed(); it may call fit again when its size changes (VehicleTrunkScreen's bag panel).
 */
final class GuiScaleFit {
    /** The scale was lowered, and is put back when the screen closes. */
    private boolean scaled;

    /** The largest scale from {@code set} down to 1 at which the panel fits the window (both in pixels); 1 if none does. */
    static int largest(int set, int windowW, int windowH, int panelW, int panelH) {
        int k = set;
        while (k > 1 && (windowW / k < panelW || windowH / k < panelH)) k--;
        return k;
    }

    /**
     * Sets the window's GUI scale for a panel of this size, and takes the screen's size from it. Called from init(), so it
     * runs again on a window resize (Minecraft.resizeGui puts the player's scale back, then resizes the screen).
     */
    void fit(Screen screen, int panelW, int panelH) {
        var mc = Minecraft.getInstance();
        var window = mc.getWindow();
        int set = playerScale(mc), k = largest(set, window.getWidth(), window.getHeight(), panelW, panelH);
        if (k == window.getGuiScale()) return;
        window.setGuiScale(k);
        scaled = k != set;
        screen.width = window.getGuiScaledWidth();
        screen.height = window.getGuiScaledHeight();
        mc.mouseHandler.resyncMousePosition();
    }

    /** The player's own scale again, before the next screen (or the HUD alone) is laid out. */
    void restore() {
        if (!scaled) return;
        var mc = Minecraft.getInstance();
        mc.getWindow().setGuiScale(playerScale(mc));
        mc.mouseHandler.resyncMousePosition();
        scaled = false;
    }

    private static int playerScale(Minecraft mc) {
        return mc.getWindow().calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode());
    }
}
