package mods.eln.sim.mna;

import mods.eln.misc.Profiler;
import mods.eln.misc.Utils;
import mods.eln.sim.mna.component.Component;
import mods.eln.sim.mna.component.Delay;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.mna.component.ResistorSwitch;
import mods.eln.sim.mna.component.VoltageSource;
import mods.eln.sim.mna.misc.IDestructor;
import mods.eln.sim.mna.misc.ISubSystemProcessFlush;
import mods.eln.sim.mna.misc.ISubSystemProcessI;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.mna.state.VoltageState;
import org.apache.commons.math3.linear.MatrixUtils;
import org.apache.commons.math3.linear.QRDecomposition;
import org.apache.commons.math3.linear.RealMatrix;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

public class SubSystem {
    public ArrayList<Component> component = new ArrayList<Component>();
    public List<State> states = new ArrayList<State>();
    public LinkedList<IDestructor> breakDestructor = new LinkedList<IDestructor>();
    public ArrayList<SubSystem> interSystemConnectivity = new ArrayList<SubSystem>();
    ArrayList<ISubSystemProcessI> processI = new ArrayList<ISubSystemProcessI>();
    State[] statesTab;

    RootSystem root;

    double dt;
    boolean matrixValid = false;
    /** Counts matrix rebuilds: inter-system Thevenin resistances depend only on the matrix (DelayInterSystem2). */
    public int matrixVersion = 0;
    /** Time spent rebuilding the matrix, ns, accumulated (/elnlab mnastats). */
    public long rebuildNanos;

    int stateCount;
    RealMatrix A;
    //RealMatrix I;
    boolean singularMatrix;

    double[][] AInvdata;
    /** A's LU factors with partial pivoting (L below the diagonal, unit; U on and above) and the row order: the step
     *  solves with them (backward stable). The inverse stays for one-state reads (solve(pin), Thevenin). */
    double[][] lu;
    int[] perm;
    double[] invDiag; // 1 / U's diagonal
    double[] Idata;

    double[] XtempData;

    /** Diode switches of this SubSystem (ResistorSwitch.isDiode), collected by generateMatrix. */
    ArrayList<ResistorSwitch> diodes = new ArrayList<ResistorSwitch>();
    /** Re-solves per step allowed for diode switching (one flip per diode is the normal case). */
    static final int DIODE_PASSES = 3;

    boolean breaked = false;

    ArrayList<ISubSystemProcessFlush> processF = new ArrayList<ISubSystemProcessFlush>();

    public RootSystem getRoot() {
        return root;
    }

    public SubSystem(RootSystem root, double dt) {
        this.dt = dt;
        this.root = root;
    }

    public void invalidate() {
        if (matrixValid && RootSystem.traceDirty) noteDirtyCause();
        matrixValid = false;
    }

    /** /elnlab mnastats: what made a valid matrix invalid, by the first three callers outside the MNA package. */
    java.util.Map<String, Integer> dirtyCauses;

    private void noteDirtyCause() {
        String cause = StackWalker.getInstance().walk(f -> f
            .filter(x -> !x.getClassName().startsWith("mods.eln.sim.mna."))
            .limit(3)
            .map(x -> x.getClassName().substring(x.getClassName().lastIndexOf('.') + 1) + "." + x.getMethodName() + ":" + x.getLineNumber())
            .collect(java.util.stream.Collectors.joining(" < ")));
        if (dirtyCauses == null) dirtyCauses = new java.util.HashMap<>();
        dirtyCauses.merge(cause, 1, Integer::sum);
    }

    public void addComponent(Component c) {
        component.add(c);
        c.addedTo(this);
        invalidate();
    }

    public void addState(State s) {
        states.add(s);
        s.addedTo(this);
        invalidate();
    }

    public void removeComponent(Component c) {
        component.remove(c);
        c.quitSubSystem();
        invalidate();
    }

    public void removeState(State s) {
        states.remove(s);
        s.quitSubSystem();
        invalidate();
    }

	/*public void removeAll() {
		for (Component c : component) {
			c.disconnectFromSubSystem();
		}
		for (State s : states) {
			s.disconnectFromSubSystem();
		}	
		invalidate();
	}*/

    public void removeProcess(ISubSystemProcessI p) {
        processI.remove(p);
        invalidate();
    }

    public void addComponent(Iterable<Component> i) {
        for (Component c : i) {
            addComponent(c);
        }
    }

    public void addState(Iterable<State> i) {
        for (State s : i) {
            addState(s);
        }
    }

    public void addProcess(ISubSystemProcessI p) {
        processI.add(p);
    }

    //double[][] getDataRef()

    public void generateMatrix() {
        long t0 = System.nanoTime();
        stateCount = states.size();

        Profiler p = new Profiler();
        p.add("Inversse with " + stateCount + " state : ");

        A = MatrixUtils.createRealMatrix(stateCount, stateCount);
        //Adata = ((Array2DRowRealMatrix) A).getDataRef();
        // X = MatrixUtils.createRealMatrix(stateCount, 1); Xdata =
        // ((Array2DRowRealMatrix)X).getDataRef();
        //I = MatrixUtils.createRealMatrix(stateCount, 1);
        //Idata = ((Array2DRowRealMatrix) I).getDataRef();
        Idata = new double[stateCount];
        XtempData = new double[stateCount];
        {
            int idx = 0;
            for (State s : states) {
                s.setId(idx++);
            }
        }

        ArrayList<ResistorSwitch> newDiodes = new ArrayList<ResistorSwitch>();
        for (Component c : component) {
            c.applyTo(this);
            if (c instanceof ResistorSwitch && ((ResistorSwitch) c).isDiode()) newDiodes.add((ResistorSwitch) c);
        }
        diodes = newDiodes;

        //	org.apache.commons.math3.linear.

        try {
            //FieldLUDecomposition QRDecomposition  LUDecomposition RRQRDecomposition
            RealMatrix Ainv = new QRDecomposition(A).getSolver().getInverse();
            AInvdata = Ainv.getData();
            factorLU(A.getData());
            singularMatrix = false;
        } catch (Exception e) {
            singularMatrix = true;
            if (stateCount > 1) {
                int idx = 0;
                idx++;
                Utils.println("//////////SingularMatrix////////////");
            }
        }

        statesTab = new State[stateCount];
        statesTab = states.toArray(statesTab);

        matrixValid = true;
        matrixVersion++;

        p.stop();
        Utils.println(p);
        long ns = System.nanoTime() - t0;
        rebuildNanos += ns;
        if (root != null) {
            root.rebuilds++;
            root.rebuildNanos += ns;
        }
    }

    public void addToA(State a, State b, double v) {
        if (a == null || b == null)
            return;
        A.addToEntry(a.getId(), b.getId(), v);
        //Adata[a.getId()][b.getId()] += v;
    }

    public void addToI(State s, double v) {
        if (s == null) return;
        // Right-hand-side injections superpose (KCL). 1.7.10 assigned here (`= v`), so of two components
        // injecting into one node only the last counted. Idata is zeroed before every stepCalc/solve.
        Idata[s.getId()] += v;
    }

	/*
	 * public void pushX(){
	 * 
	 * }
	 */
	/*
	 * public void popX(){
	 * 
	 * }
	 */

    public void step() {
        stepCalc();
        stepFlush();
    }

    public void stepCalc() {
        Profiler profiler = new Profiler();
        //	profiler.add("generateMatrix");
        if (!matrixValid) {
            generateMatrix();
        }

        if (!singularMatrix) {
            //profiler.add("generateMatrix");
            for (int y = 0; y < stateCount; y++) {
                Idata[y] = 0;
            }
            //profiler.add("generateMatrix");
            for (ISubSystemProcessI p : processI) {
                p.simProcessI(this);
            }
            //	profiler.add("generateMatrix");

            multiplyAInvI();
            //Xtemp = Ainv.multiply(I);

            // Ideal diodes: if this step's solution contradicts a diode's state (on and current < 0, or off and
            // forward voltage > 0), flip it and solve the same step again. The RHS (history terms) only depends
            // on the previous step's states, which are not flushed yet, so it stays valid; only A changes.
            for (int pass = 0; pass < DIODE_PASSES && !diodes.isEmpty(); pass++) {
                boolean flipped = false;
                for (ResistorSwitch d : diodes) {
                    double u = predicted(d.aPin) - predicted(d.bPin);
                    boolean on = d.getState() ? u >= 0 : u > 0;
                    if (on != d.getState()) {
                        d.setState(on);
                        flipped = true;
                    }
                }
                if (!flipped) break;
                if (!matrixValid) {
                    double[] rhs = Idata; // generateMatrix reallocates Idata; the RHS itself is unchanged
                    generateMatrix();
                    if (singularMatrix || rhs.length != Idata.length) break;
                    System.arraycopy(rhs, 0, Idata, 0, rhs.length);
                }
                multiplyAInvI();
            }
        }
        profiler.stop();
        //Utils.println(profiler);
    }

    /**
     * X = A^-1 I, by the LU factors (forward and back substitution, as cheap as multiplying by the inverse). The
     * explicit inverse loses digits on a badly conditioned matrix: nodes hanging off tens of kilohms next to a tenth of
     * an ohm came out ~2e-6 relative off (MnaPropertyTest.deadEndNodesMatchTheReference).
     */
    private void multiplyAInvI() {
        int n = stateCount;
        for (int i = 0; i < n; i++) {
            double v = Idata[perm[i]];
            double[] row = lu[i];
            for (int k = 0; k < i; k++) v -= row[k] * XtempData[k];
            XtempData[i] = v;
        }
        for (int i = n - 1; i >= 0; i--) {
            double v = XtempData[i];
            double[] row = lu[i];
            for (int k = i + 1; k < n; k++) v -= row[k] * XtempData[k];
            XtempData[i] = v * invDiag[i];
        }
    }

    /** Factor A (copied) into lu and perm (Doolittle, partial pivoting). */
    private void factorLU(double[][] a) {
        int n = a.length;
        lu = a;
        perm = new int[n];
        for (int i = 0; i < n; i++) perm[i] = i;
        for (int c = 0; c < n; c++) {
            int p = c;
            for (int r = c + 1; r < n; r++) if (Math.abs(lu[r][c]) > Math.abs(lu[p][c])) p = r;
            if (p != c) {
                double[] t = lu[c]; lu[c] = lu[p]; lu[p] = t;
                int tp = perm[c]; perm[c] = perm[p]; perm[p] = tp;
            }
            double piv = lu[c][c];
            if (piv == 0) throw new IllegalStateException("singular");
            for (int r = c + 1; r < n; r++) {
                double f = lu[r][c] / piv;
                lu[r][c] = f;
                if (f == 0) continue;
                double[] rr = lu[r], rc = lu[c];
                for (int k = c + 1; k < n; k++) rr[k] -= f * rc[k];
            }
        }
        invDiag = new double[n];
        for (int i = 0; i < n; i++) invDiag[i] = 1 / lu[i][i];
    }

    /** This step's solution for a state of this SubSystem (before stepFlush); ground (null) = 0. */
    private double predicted(State s) {
        return s == null ? 0 : XtempData[s.getId()];
    }

    public double solve(State pin) {
        //Profiler profiler = new Profiler();
        if (!matrixValid) {
            generateMatrix();
        }

        if (!singularMatrix) {
            for (int y = 0; y < stateCount; y++) {
                Idata[y] = 0;
            }
            for (ISubSystemProcessI p : processI) {
                p.simProcessI(this);
            }

            int idx2 = pin.getId();
            double stack = 0;
            for (int idx = 0; idx < stateCount; idx++) {
                stack += AInvdata[idx2][idx] * Idata[idx];
            }
            return stack;
        }
        return 0;
    }

    //RealMatrix Xtemp;
    public void stepFlush() {
        if (!singularMatrix) {
            for (int idx = 0; idx < stateCount; idx++) {
                //statesTab[idx].state = Xtemp.getEntry(idx, 0);
                statesTab[idx].state = XtempData[idx];

            }
        } else {
            for (int idx = 0; idx < stateCount; idx++) {
                statesTab[idx].state = 0;
            }
        }

        for (ISubSystemProcessFlush p : processF) {
            p.simProcessFlush();
        }
    }

    public static void main(String[] args) {
//		SubSystem s = new SubSystem(null, 0.1);
//		VoltageState n1, n2;
//		VoltageSource u1;
//		Resistor r1, r2;
//
//		s.addState(n1 = new VoltageState());
//		s.addState(n2 = new VoltageState());
//
//		//s.addComponent((u1 = new VoltageSource()).setU(1).connectTo(n1, null));
//
//		s.addComponent((r1 = new Resistor()).setR(10).connectTo(n1, n2));
//		s.addComponent((r2 = new Resistor()).setR(20).connectTo(n2, null));
//
//		s.step();
//		s.step();

        SubSystem s = new SubSystem(null, 0.1);
        VoltageState n1, n2, n3, n4, n5;
        VoltageSource u1;
        Resistor r1, r2, r3;
        Delay d1, d2;

        s.addState(n1 = new VoltageState());
        s.addState(n2 = new VoltageState());
        s.addState(n3 = new VoltageState());
        //	s.addState(n4 = new VoltageState());
        //	s.addState(n5 = new VoltageState());

        s.addComponent((u1 = new VoltageSource("")).setU(1).connectTo(n1, null));

        s.addComponent((r1 = new Resistor()).setR(10).connectTo(n1, n2));
        s.addComponent((d1 = new Delay()).set(1).connectTo(n2, n3));
        s.addComponent((r2 = new Resistor()).setR(10).connectTo(n3, null));
        //s.addComponent((d2 = new Delay()).set(10).connectTo(n4, n5));
        //s.addComponent((r2 = new Resistor()).setR(10).connectTo(n5, null));

        for (int idx = 0; idx < 100; idx++) {
            s.step();
        }

        System.out.println("END");

        s.step();
        s.step();
        s.step();
    }

    public boolean containe(State state) {
        return states.contains(state);
    }

    public void setX(State s, double value) {
        s.state = value;
    }

    public double getX(State s) {
        return s.state;
    }

    public double getXSafe(State bPin) {
        return bPin == null ? 0 : getX(bPin);
    }

    public boolean breakSystem() {
        if (breaked) return false;
        while (!breakDestructor.isEmpty()) {
            breakDestructor.pop().destruct();
        }

        for (Component c : component) {
            c.quitSubSystem();
        }
        for (State s : states) {
            s.quitSubSystem();
        }

        if (root != null) {
            for (Component c : component) {
                c.returnToRootSystem(root);
            }
            for (State s : states) {
                s.returnToRootSystem(root);
            }
        }
        root.systems.remove(this);

        invalidate();

        breaked = true;
        return true;
    }

    public void addProcess(ISubSystemProcessFlush p) {
        processF.add(p);
    }

    public void removeProcess(ISubSystemProcessFlush p) {
        processF.remove(p);
    }

    public double getDt() {
        return dt;
    }

    /**
     * The resistance the circuit presents at s, everything in it included (the driving-point resistance: the inverse
     * matrix's diagonal), ohm, from the matrix as last built; NaN if it isn't built, or is singular. No solve.
     */
    public double drivingPointOhms(State s) {
        if (!matrixValid || singularMatrix || AInvdata == null) return Double.NaN;
        int i = s.getId();
        return i >= 0 && i < AInvdata.length ? AInvdata[i][i] : Double.NaN;
    }

    static public class Th {
        public double R, U;

        public boolean isHighImpedance() {
            return R > 1e8;
        }
    }

    /**
     * The Thevenin equivalent of the circuit at d, seen through voltageSource (from d to ground), with every other source
     * as it is now; leaves the source at d's voltage. One solve: the source's current is linear in its voltage, with the
     * slope A^-1's diagonal entry at its current state, so Rth = -1 / that entry (1.12 solved twice, at 10 V and 5 V,
     * for the slope: the same number, less the cancellation in the difference; a solar array spent half its electrical
     * step there).
     */
    public Th getTh(State d, VoltageSource voltageSource) {
        Th th = new Th();
        double originalU = d.state;

        voltageSource.setU(originalU);
        State cs = voltageSource.getCurrentState();
        double i0 = solve(cs);   // (builds the matrix if it has to)
        double slope = singularMatrix ? 0 : AInvdata[cs.getId()][cs.getId()];

        double Rth = -1 / slope;
        double Uth;
        if (Rth > 10000000000000000000.0 || Rth < 0) {   // (a zero slope: nothing connected; singular: as nothing)
            Uth = 0;
            Rth = 10000000000000000000.0;
        } else {
            Uth = originalU + Rth * i0;
        }
        voltageSource.setU(originalU);
        if (!Double.isFinite(Uth) || Double.isNaN(Rth)) {   // (a singular system: as nothing connected)
            mods.eln.sim.NanGuard.report("SubSystem.getTh", Double.isFinite(Uth) ? Rth : Uth);
            Uth = originalU;
            Rth = 10000000000000000000.0;
        }

        th.R = Rth;
        th.U = Uth;
        return th;
    }
}
