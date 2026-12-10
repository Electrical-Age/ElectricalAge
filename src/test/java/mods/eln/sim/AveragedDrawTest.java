package mods.eln.sim;

import mods.eln.sim.mna.component.Resistor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A motor's resistor following a hunting demand changes once a window, draws the window's mean, starts and stops at once. */
public class AveragedDrawTest {
    static final double DT = 0.05, U = 230;

    @Test
    public void huntingDemandChangesTheResistorOnceASecond() {
        Resistor r = new Resistor();
        AveragedDraw d = new AveragedDraw(r);
        int changes = 0;
        double last = r.getR(), drawnJ = 0, askedJ = 0;
        for (int i = 0; i < 400; i++) {
            double w = 1000 + 250 * Math.sin(i * 2 * Math.PI / 9);   // (a pump under a hunting control loop: +-25 %, 9 steps)
            d.step(w, U, DT);
            if (r.getR() != last) changes++;
            last = r.getR();
            drawnJ += U * U / r.getR() * DT;
            askedJ += w * DT;
        }
        assertTrue(changes <= 400 * DT / AveragedDraw.WINDOW_S + 1, changes + " changes");
        assertEquals(askedJ, drawnJ, 0.02 * askedJ);
    }

    @Test
    public void startsAndStopsAtOnce() {
        Resistor r = new Resistor();
        AveragedDraw d = new AveragedDraw(r);
        assertEquals(AveragedDraw.OFF_OHMS, r.getR());
        d.step(500, U, DT);
        assertEquals(U * U / 500, r.getR(), 1e-9);
        d.step(0, U, DT);
        assertEquals(AveragedDraw.OFF_OHMS, r.getR());
    }

    @Test
    public void aSpinUpIsFollowedWithinTheWindow() {
        Resistor r = new Resistor();
        AveragedDraw d = new AveragedDraw(r);
        d.step(40, U, DT);   // (its first step: idling, the flow not started)
        for (int i = 0; i < 4; i++) d.step(600, U, DT);
        assertTrue(U * U / r.getR() > 300, U * U / r.getR() + " W");
    }

    @Test
    public void aDemandSwingingWideEveryStepStaysUnderFiveChangesASecond() {
        Resistor r = new Resistor();
        AveragedDraw d = new AveragedDraw(r);
        int changes = 0;
        double last = r.getR();
        for (int i = 0; i < 200; i++) {
            d.step(i % 2 == 0 ? 100 : 400, U, DT);
            if (r.getR() != last) changes++;
            last = r.getR();
        }
        assertTrue(changes <= 200 * DT * 5 + 1, changes + " changes");
    }

    @Test
    public void noTimeIsIgnored() {
        Resistor r = new Resistor();
        new AveragedDraw(r).step(600, U, 0);
        assertEquals(AveragedDraw.OFF_OHMS, r.getR());
    }

    @Test
    public void setRWithinKeepsSmallMovesBothWays() {
        Resistor r = new Resistor().setR(100);
        r.setRWithin(101, 0.02);
        r.setRWithin(99, 0.02);
        assertEquals(100, r.getR());
        r.setRWithin(97, 0.02);
        assertEquals(97, r.getR());
        r.setRWithin(Double.POSITIVE_INFINITY, 0.02);
        assertEquals(Double.POSITIVE_INFINITY, r.getR());
    }
}
