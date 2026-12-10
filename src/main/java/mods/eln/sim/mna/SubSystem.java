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
    /** Counts changes of the matrix (rebuilds and low-rank updates): inter-system Thevenin resistances depend only on
     *  the matrix (DelayInterSystem2). */
    public int matrixVersion = 0;
    /** Counts full rebuilds (/elnlab mnastats). */
    public int rebuildCount = 0;

    /**
     * A plain resistor's moderate change is applied as a low-rank update of the factored matrix instead of a rebuild
     * (two O(n^3) factorisations): the step solves with the LU factors and a Woodbury correction, and the inverse's
     * reads (solve(pin), getTh, drivingPointOhms) take the same correction from the inverse as built. Resistor.setR
     * notes the change (noteConductance) and the next solve applies it (applyChanges); a change too large for that, a
     * structural one, or too many resistors changed since the build rebuild as before. (A pump, battery or Machine API
     * consumer following its line set its resistor every tick and rebuilt circuits of 100-150 states: ~4 ms a tick on
     * Incognito, 2026-12-10.) Off: every change rebuilds (tests compare the two).
     */
    public static boolean lowRank = true;
    /** At most this many resistors changed since the build are carried as a low-rank update. */
    static final int LOW_RANK_MAX = 8;
    /** A change is carried only while both the built and the present resistance are at most LOW_RANK_OHMS and within
     *  LOW_RANK_RATIO of each other (a switch opening to 1e9 ohm, or a short, rebuilds: the correction would swamp it). */
    static final double LOW_RANK_OHMS = 1e7, LOW_RANK_RATIO = 100;

    /** One resistor changed since the build: its pins' state ids (-1: ground), the conductance built in, and
     *  w = A0^-1 (e_a - e_b) by the LU factors. */
    static final class Changed {
        final Resistor r;
        final int a, b;
        final double g0;
        double[] w;

        Changed(Resistor r, int a, int b, double g0) {
            this.r = r;
            this.a = a;
            this.b = b;
            this.g0 = g0;
        }
    }

    /** The resistors changed since the build (noteConductance), in order. */
    final java.util.LinkedHashMap<Resistor, Changed> changed = new java.util.LinkedHashMap<>();
    /** A change noted but not yet applied (applyChanges before the next solve). */
    boolean changesPending;
    /** The low-rank update as applied: its columns, D (conductance changes), M = I + D U^T W LU-factored (mLu, mPerm),
     *  and Z = M^-1 D U^T A0^-1 (the inverse's correction rows, k x n). rank 0: none. */
    int rank;
    Changed[] cols = new Changed[0];
    double[] dg = new double[0];
    double[][] mLu, z;
    int[] mPerm;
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

    /**
     * Resistor r of this SubSystem changed from conductance g0 (its value since the build, if this is its first change
     * since): true if that is carried as a low-rank update (applied before the next solve), false if the caller must
     * invalidate. Only a built, regular matrix and pins of this SubSystem (or ground).
     */
    public boolean noteConductance(Resistor r, double g0) {
        if (!lowRank || !matrixValid || singularMatrix || statesTab == null) return false;
        int a = localId(r.aPin), b = localId(r.bPin);
        if (a == -2 || b == -2 || a == b) return false;
        changed.putIfAbsent(r, new Changed(r, a, b, g0));
        changesPending = true;
        return true;
    }

    /** s's id in this SubSystem's matrix, -1 for ground (null), -2 if it isn't one of its states. */
    private int localId(State s) {
        if (s == null) return -1;
        int i = s.getId();
        return i >= 0 && i < stateCount && statesTab[i] == s ? i : -2;
    }

    /** Applies the noted changes (noteConductance) as the low-rank update, or invalidates if they don't qualify. */
    void applyChanges() {
        changesPending = false;
        if (!matrixValid) return;
        List<Changed> live = new ArrayList<>();
        for (Changed c : changed.values()) {
            double g = c.r.getRInv(), r = 1 / g, r0 = 1 / c.g0;
            if (g == c.g0) continue;
            if (!(r <= LOW_RANK_OHMS && r0 <= LOW_RANK_OHMS && Math.max(r, r0) <= LOW_RANK_RATIO * Math.min(r, r0)) || r <= 0 || r0 <= 0) {
                fallback("large change");
                return;
            }
            live.add(c);
        }
        if (live.size() > LOW_RANK_MAX) {
            fallback("too many changed");
            return;
        }
        int k = live.size(), n = stateCount;
        double[] d = new double[k];
        Changed[] cs = live.toArray(new Changed[0]);
        for (int j = 0; j < k; j++) {
            Changed c = cs[j];
            d[j] = c.r.getRInv() - c.g0;
            if (c.w == null) {
                double[] u = new double[n];
                if (c.a >= 0) u[c.a] += 1;
                if (c.b >= 0) u[c.b] -= 1;
                c.w = new double[n];
                luSolve(u, c.w);
            }
        }
        // M = I + D U^T W, factored with partial pivoting; a near-zero pivot (the changed circuit near singular) rebuilds
        double[][] m = new double[k][k];
        for (int i = 0; i < k; i++)
            for (int j = 0; j < k; j++)
                m[i][j] = (i == j ? 1 : 0) + d[i] * (at(cs[j].w, cs[i].a) - at(cs[j].w, cs[i].b));
        int[] mp = new int[k];
        if (!factorSmall(m, mp)) {
            fallback("near singular");
            return;
        }
        // Z = M^-1 D U^T A0^-1, for the inverse's reads
        double[][] zz = new double[k][];
        for (int i = 0; i < k; i++) {
            double[] row = new double[n];
            Changed c = cs[i];
            for (int q = 0; q < n; q++) row[q] = d[i] * ((c.a >= 0 ? AInvdata[c.a][q] : 0) - (c.b >= 0 ? AInvdata[c.b][q] : 0));
            zz[i] = row;
        }
        double[] col = new double[k];
        for (int q = 0; q < n; q++) {
            for (int i = 0; i < k; i++) col[i] = zz[i][q];
            solveSmall(m, mp, col);
            for (int i = 0; i < k; i++) zz[i][q] = col[i];
        }
        rank = k;
        cols = cs;
        dg = d;
        mLu = m;
        mPerm = mp;
        z = zz;
        matrixVersion++;
        if (root != null) root.lowRankUpdates++;
    }

    private void fallback(String why) {
        if (root != null) root.lowRankFallbacks.merge(why, 1, Integer::sum);
        invalidate();
    }

    private static double at(double[] v, int i) {
        return i < 0 ? 0 : v[i];
    }

    /** LU-factors the small matrix m in place (partial pivoting, row order in p); false if a pivot is near zero. */
    static boolean factorSmall(double[][] m, int[] p) {
        int k = m.length;
        double scale = 0;
        for (double[] row : m) for (double v : row) scale = Math.max(scale, Math.abs(v));
        for (int i = 0; i < k; i++) p[i] = i;
        for (int c = 0; c < k; c++) {
            int best = c;
            for (int r = c + 1; r < k; r++) if (Math.abs(m[r][c]) > Math.abs(m[best][c])) best = r;
            if (best != c) {
                double[] t = m[c]; m[c] = m[best]; m[best] = t;
                int tp = p[c]; p[c] = p[best]; p[best] = tp;
            }
            if (!(Math.abs(m[c][c]) > 1e-9 * Math.max(1, scale))) return false;
            for (int r = c + 1; r < k; r++) {
                double f = m[r][c] / m[c][c];
                m[r][c] = f;
                for (int q = c + 1; q < k; q++) m[r][q] -= f * m[c][q];
            }
        }
        return true;
    }

    /** Solves (factorSmall's m, p) x = v in place. */
    static void solveSmall(double[][] m, int[] p, double[] v) {
        int k = m.length;
        double[] x = new double[k];
        for (int i = 0; i < k; i++) {
            double s = v[p[i]];
            for (int q = 0; q < i; q++) s -= m[i][q] * x[q];
            x[i] = s;
        }
        for (int i = k - 1; i >= 0; i--) {
            double s = x[i];
            for (int q = i + 1; q < k; q++) s -= m[i][q] * x[q];
            x[i] = s / m[i][i];
        }
        System.arraycopy(x, 0, v, 0, k);
    }

    /** The matrix ready to solve with: the noted changes applied, rebuilt if invalid. */
    private void ensureMatrix() {
        if (changesPending) applyChanges();
        if (!matrixValid) generateMatrix();
    }

    /** The present inverse's entry (p, q): the built inverse's, less the low-rank correction. */
    double inverseAt(int p, int q) {
        double v = AInvdata[p][q];
        for (int j = 0; j < rank; j++) v -= cols[j].w[p] * z[j][q];
        return v;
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

        // (every resistor as it is now is built in)
        changed.clear();
        changesPending = false;
        rank = 0;
        cols = new Changed[0];
        z = null;
        matrixValid = true;
        matrixVersion++;
        rebuildCount++;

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
        ensureMatrix();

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
                if (changesPending) applyChanges();   // (a flip within LOW_RANK_RATIO: carried; an on/off flip rebuilds)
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
        luSolve(Idata, XtempData);
        if (rank == 0) return;
        // Woodbury: x -= W M^-1 D U^T x
        double[] c = new double[rank];
        for (int i = 0; i < rank; i++) c[i] = dg[i] * (at(XtempData, cols[i].a) - at(XtempData, cols[i].b));
        solveSmall(mLu, mPerm, c);
        for (int j = 0; j < rank; j++) {
            double[] w = cols[j].w;
            double y = c[j];
            if (y != 0) for (int i = 0; i < stateCount; i++) XtempData[i] -= w[i] * y;
        }
    }

    /** x = A0^-1 rhs by the LU factors of the matrix as built (rhs is not changed). */
    private void luSolve(double[] rhs, double[] x) {
        int n = stateCount;
        for (int i = 0; i < n; i++) {
            double v = rhs[perm[i]];
            double[] row = lu[i];
            for (int k = 0; k < i; k++) v -= row[k] * x[k];
            x[i] = v;
        }
        for (int i = n - 1; i >= 0; i--) {
            double v = x[i];
            double[] row = lu[i];
            for (int k = i + 1; k < n; k++) v -= row[k] * x[k];
            x[i] = v * invDiag[i];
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
        ensureMatrix();

        if (!singularMatrix) {
            for (int y = 0; y < stateCount; y++) {
                Idata[y] = 0;
            }
            for (ISubSystemProcessI p : processI) {
                p.simProcessI(this);
            }

            int idx2 = pin.getId();
            double stack = 0;
            double[] row = AInvdata[idx2];
            for (int idx = 0; idx < stateCount; idx++) {
                stack += row[idx] * Idata[idx];
            }
            // (the low-rank correction: row p of W M^-1 D U^T A0^-1, times I)
            for (int j = 0; j < rank; j++) {
                double zi = 0, wp = cols[j].w[idx2];
                if (wp == 0) continue;
                double[] zr = z[j];
                for (int idx = 0; idx < stateCount; idx++) zi += zr[idx] * Idata[idx];
                stack -= wp * zi;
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
        if (changesPending) applyChanges();
        if (!matrixValid || singularMatrix || AInvdata == null) return Double.NaN;
        int i = s.getId();
        return i >= 0 && i < AInvdata.length ? inverseAt(i, i) : Double.NaN;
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
        double slope = singularMatrix ? 0 : inverseAt(cs.getId(), cs.getId());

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
