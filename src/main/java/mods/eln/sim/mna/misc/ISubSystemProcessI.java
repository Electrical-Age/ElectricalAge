package mods.eln.sim.mna.misc;

import mods.eln.sim.mna.SubSystem;

/**
 * A contribution to a SubSystem's right-hand side (addToI). simProcessI must give the same contribution however often
 * it runs for the same states: solve(pin) keeps the side within a pre-step and rebuilds it at will. Within the pre-step
 * a contribution may change only through VoltageSource.setU or the matrix (dirty()).
 */
public interface ISubSystemProcessI {
    public void simProcessI(SubSystem s);
}
