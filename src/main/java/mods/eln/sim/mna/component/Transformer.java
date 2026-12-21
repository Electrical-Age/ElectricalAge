package mods.eln.sim.mna.component;

import mods.eln.sim.mna.SubSystem;
import mods.eln.sim.mna.state.CurrentState;
import mods.eln.sim.mna.state.State;

public class Transformer extends Bipole {

    public Transformer() {
    }

    /** Current into the secondary (bPin). The primary's is -ratio times it, so it needs no state of its own. */
    private final CurrentState bCurrentState = new CurrentState();

    public Transformer(State aPin, State bPin) {
        super(aPin, bPin);
    }

    /** ratio: secondary over primary turns; stamped: the ratio in the matrix, so the one bCurrentState was solved with. */
    private double ratio = 1, stamped = 1;

    /** Secondary over primary turns, from the next step on. A NaN or an infinity is refused (the ratio stays). */
    public void setRatio(double ratio) {
        if (!Double.isFinite(ratio)) {
            mods.eln.sim.NanGuard.report("Transformer.setRatio", ratio);
            return;
        }
        if (this.ratio == ratio) return;
        this.ratio = ratio;
        dirty();
    }

    public double getRatio() {
        return ratio;
    }

    @Override
    public void quitSubSystem() {
        subSystem.states.remove(bCurrentState);
        super.quitSubSystem();
    }

    @Override
    public void addedTo(SubSystem s) {
        super.addedTo(s);
        s.addState(bCurrentState);
    }

    /** U_b = ratio U_a, and the currents ratio^-1 the other way: symmetric, and regular at any ratio (0 and -1 too). */
    @Override
    public void applyTo(SubSystem s) {
        stamped = ratio;
        s.addToA(bPin, bCurrentState, 1.0);
        s.addToA(bCurrentState, bPin, 1.0);
        s.addToA(aPin, bCurrentState, -ratio);
        s.addToA(bCurrentState, aPin, -ratio);
    }


    /** Primary winding current (into aPin; the windings' other ends are ground). 1.7.10 returned 0. */
    @Override
    public double getCurrent() {
        return -stamped * bCurrentState.state;
    }

    /** Each winding carries its own current. */
    @Override
    public double getCurrentInto(State pin) {
        if (pin == aPin) return getCurrent();
        if (pin == bPin) return bCurrentState.state;
        return 0;
    }
}
