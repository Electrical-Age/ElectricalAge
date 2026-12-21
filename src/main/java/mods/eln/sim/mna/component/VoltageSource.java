package mods.eln.sim.mna.component;

import mods.eln.misc.INBTTReady;
import mods.eln.sim.mna.SubSystem;
import mods.eln.sim.mna.misc.ISubSystemProcessI;
import mods.eln.sim.mna.state.CurrentState;
import mods.eln.sim.mna.state.State;
import net.minecraft.nbt.CompoundTag;


public class VoltageSource extends Bipole implements ISubSystemProcessI, INBTTReady {

    String name;

    double u = 0;
    private CurrentState currentState = new CurrentState();

    public VoltageSource(String name) {
        this.name = name;
    }

    public VoltageSource(String name, State aPin, State bPin) {
        super(aPin, bPin);
        this.name = name;
    }

    /** The source's voltage. A NaN or an infinity (it would make the whole SubSystem NaN) is refused: the voltage stays. */
    public VoltageSource setU(double u) {
        if (!Double.isFinite(u)) {
            mods.eln.sim.NanGuard.report("VoltageSource.setU", u);
            return this;
        }
        this.u = u;
        if (subSystem != null) subSystem.sourceSet(getCurrentState(), u);
        return this;
    }

    public double getU() {
        return u;
    }

    @Override
    public void quitSubSystem() {
        subSystem.states.remove(getCurrentState());
        subSystem.removeProcess(this);
        super.quitSubSystem();
    }

    @Override
    public void addedTo(SubSystem s) {
        super.addedTo(s);
        s.addState(getCurrentState());
        s.addProcess(this);
    }

    @Override
    public void applyTo(SubSystem s) {
        s.addToA(aPin, getCurrentState(), 1.0);
        s.addToA(bPin, getCurrentState(), -1.0);
        s.addToA(getCurrentState(), aPin, 1.0);
        s.addToA(getCurrentState(), bPin, -1.0);
    }

    @Override
    public void simProcessI(SubSystem s) {
        s.addToI(getCurrentState(), u);
    }

    public double getI() {
        return -getCurrentState().state;
    }

    @Override
    public double getCurrent() {
        return -getCurrentState().state;
    }

    public CurrentState getCurrentState() {
        return currentState;
    }

    @Override
    public void readFromNBT(CompoundTag nbt, String str) {
        str += name;
        // a NaN in a save stays out of the network
        double u = nbt.getDoubleOr(str + "U", 0.0), i = nbt.getDoubleOr(str + "Istate", 0.0);
        setU(Double.isFinite(u) ? u : 0);
        currentState.state = Double.isFinite(i) ? i : 0;
    }

    @Override
    public void writeToNBT(CompoundTag nbt, String str) {
        str += name;
        nbt.putDouble(str + "U", u);
        nbt.putDouble(str + "Istate", currentState.state);
    }

    public double getP() {
        return getU() * getI();
    }
}
