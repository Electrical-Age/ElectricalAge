package mods.eln.sim.mna.component;

import mods.eln.sim.mna.SubSystem;
import mods.eln.sim.mna.misc.MnaConst;
import mods.eln.sim.mna.state.State;

public class Resistor extends Bipole {

    public Resistor() {
    }

    public Resistor(State aPin, State bPin) {
        super(aPin, bPin);
    }

    //public SubSystem interSystemA, interSystemB;

/*	public Line line = null;
    public boolean lineReversDir;
	public boolean isInLine() {
		
		return line != null;
	}*/

    private double r = MnaConst.highImpedance, rInv = 1 / MnaConst.highImpedance;

    //public boolean usedAsInterSystem = false;

    public double getRInv() {
        return rInv;
    }

    public double getR() {
        return r;
    }

    public double getI() {
        return getCurrent();
    }

    public double getP() {
        return getU() * getCurrent();
    }

    public double getU() {
        return (aPin == null ? 0 : aPin.state) - (bPin == null ? 0 : bPin.state);
    }

    public Resistor setR(double r) {
        // (a NaN here made the whole subsystem NaN: an open circuit instead. +infinity is a fine open circuit,
        // conductance 0: lamp supplies set 1 / 0 with no lamps)
        if (Double.isNaN(r) || r == Double.NEGATIVE_INFINITY) {
            mods.eln.sim.NanGuard.report("Resistor.setR", r);
            r = MnaConst.highImpedance;
        }
        if (this.r != r) {
            double g0 = rInv;
            this.r = r;
            this.rInv = 1 / r;
            if (!lowRank(g0)) dirty();
        }
        return this;
    }

    /** The kinds whose stamp is exactly the four +-rInv entries at their pins (applyTo below), so a change of r is a
     *  rank-1 change of the matrix (SubSystem.lowRank). Line and the inter-system kinds are left out. */
    private static final java.util.Set<Class<?>> PLAIN = java.util.Set.of(Resistor.class, ResistorSwitch.class, mods.eln.sim.nbt.NbtResistor.class);

    /** Is the change from conductance g0 carried as a low-rank update of the SubSystem's matrix (not a rebuild)? */
    private boolean lowRank(double g0) {
        return abstractedBy == null && subSystem != null && PLAIN.contains(getClass()) && subSystem.noteConductance(this, g0);
    }

    /**
     * setR(r) unless r lies within share of the present resistance, either way. Every change updates the SubSystem's
     * matrix (low-rank, SubSystem.lowRank; a large one rebuilds it), so a load that follows the line every step (U^2 / P
     * from the last step's volts) uses this to keep its value through small moves (/elnlab mnastats names who rebuilds).
     */
    public Resistor setRWithin(double r, double share) {
        if (!(Math.abs(r - this.r) <= share * Math.min(r, this.r))) setR(r);
        return this;
    }

    public void highImpedance() {
        setR(MnaConst.highImpedance);
    }

    public void ultraImpedance() {
        setR(MnaConst.ultraImpedance);
    }

    public Resistor pullDown() {
        setR(MnaConst.pullDown);
        return this;
    }
	
	/*@Override
	public void dirty() {
		if (line != null) {
			line.recalculateR();
		}
		if (usedAsInterSystem) {
			aPin.getSubSystem().breakSystem();
			if (aPin.getSubSystem() != bPin.getSubSystem()) {
				bPin.getSubSystem().breakSystem();
			}
		}
		
		super.dirty();
	}*/

    boolean canBridge() {
        return false;
    }

    @Override
    public void applyTo(SubSystem s) {
        s.addToA(aPin, aPin, rInv);
        s.addToA(aPin, bPin, -rInv);
        s.addToA(bPin, bPin, rInv);
        s.addToA(bPin, aPin, -rInv);
    }

    @Override
    public double getCurrent() {
        return getU() * rInv;
		/*if(line == null)
			return getU() * rInv;
		else if (lineReversDir)
			return -line.getCurrent();
		else
			return line.getCurrent();*/
    }
}
