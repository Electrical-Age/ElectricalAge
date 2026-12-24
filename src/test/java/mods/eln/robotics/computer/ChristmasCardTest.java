package mods.eln.robotics.computer;

import mods.eln.robotics.computer.screen.Form;
import mods.eln.robotics.computer.screen.Scene;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class ChristmasCardTest {
    static Scene scene(String window) {
        Scene s = new Scene();
        s.apply(Form.parse(window));
        return s;
    }

    @Test
    void onlyAtChristmasOnceADayAndNeverOverAMachinesOwnScreen() {
        Scene desk = scene("(window 1 2 3 40 12 \"Shell\" [:close])"), lift = scene("(window 2 0 1 80 24 \"main.janet\" [:borderless :full])");
        LocalDate eve = LocalDate.of(2026, 12, 24);
        assertTrue(ChristmasCard.due(desk, eve, null));
        assertFalse(ChristmasCard.due(desk, eve, eve), "once a day");
        assertTrue(ChristmasCard.due(desk, eve.plusDays(2), eve));
        assertTrue(ChristmasCard.due(desk, eve.plusYears(1), eve));
        for (LocalDate no : new LocalDate[]{eve.minusDays(1), eve.plusDays(3), LocalDate.of(2026, 11, 25)}) assertFalse(ChristmasCard.due(desk, no, null), "" + no);
        assertFalse(ChristmasCard.due(lift, eve, null));
        assertTrue(ChristmasCard.panel(lift) && !ChristmasCard.panel(desk));
        assertTrue(ChristmasCard.started(desk));
        assertFalse(ChristmasCard.started(scene("(window 0 0 0 80 24 \"Kernel\" [:close])")), "only its console: still booting");
    }

    @Test
    void thePictureIsWholeAndTheSnowStaysOnIt() {
        var p = ChristmasCard.picture();
        assertEquals(ChristmasCard.CW * ChristmasCard.DX, p.w());
        assertEquals(ChristmasCard.CH * ChristmasCard.DY, p.h());
        for (int c : p.argb()) assertEquals(0xFF, c >>> 24);
        ChristmasCard card = ChristmasCard.take(scene("(window 1 2 3 40 12 \"Shell\" [:close])"), LocalDate.of(2020, 12, 25));
        for (int i = 0; i < 100; i++) {
            card.fall();
            card.sprites((x, y, s, colour) -> assertTrue(x >= 0 && x < ChristmasCard.CW && y >= 0 && y < ChristmasCard.CH, x + ", " + y));
        }
    }
}
