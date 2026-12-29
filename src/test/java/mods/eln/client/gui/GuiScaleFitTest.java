package mods.eln.client.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuiScaleFitTest {
    @Test
    void aPanelThatFitsKeepsThePlayersScale() {
        assertEquals(3, GuiScaleFit.largest(3, 1280, 720, 176, 240));
        assertEquals(2, GuiScaleFit.largest(2, 1280, 720, 176, 303));   // the player's own is already small enough
    }

    @Test
    void aTallOrWidePanelTakesTheLargestScaleThatFits() {
        assertEquals(2, GuiScaleFit.largest(3, 1280, 720, 176, 241));
        assertEquals(3, GuiScaleFit.largest(4, 1920, 1080, 176, 320));
        assertEquals(4, GuiScaleFit.largest(6, 2560, 1440, 176, 320));
        assertEquals(2, GuiScaleFit.largest(3, 1280, 720, 500, 100));
    }

    @Test
    void neverUnderOne() {
        assertEquals(1, GuiScaleFit.largest(3, 320, 240, 500, 500));
    }
}
