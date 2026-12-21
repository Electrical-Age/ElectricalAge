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
    /** Counts changes of the matrix (rebuilds and low-rank updates). */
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
    double[] mInvDiag;
    /** Time spent rebuilding the matrix, ns, accumulated (/elnlab mnastats). */
    public long rebuildNanos;

    int stateCount;
    RealMatrix A;
    //RealMatrix I;
    boolean singularMatrix;
    /** The largest conductance at a node as built or changed since (at least 1 S): the scale of the inverse's rounding. */
    private double stiffest = 1;

    double[][] AInvdata;
    /** A's LU factors with partial pivoting (L below the diagonal, unit; U on and above) and the row order: the step
     *  solves with them (backward stable). The inverse stays for one-state reads (solve(pin), Thevenin). */
    double[][] lu;
    int[] perm;
    double[] invDiag; // 1 / U's diagonal
    double[] Idata;

    /**
     * solve(pin)'s right-hand side, kept between the Thevenin probes of one pre-step (#789: 274 pre-step processes ran
     * every simProcessI of their SubSystem for each probe, 50 times a tick: 4 ms a tick on Incognito). Valid while
     * iVersion == matrixVersion; RootSystem.step drops it before the pre-step and stepCalc (which reuses Idata) after.
     * Within the pre-step only sources change: VoltageSource.setU writes its own row (sourceSet), the sole contributor
     * there; anything else goes through the matrix. iNz: its nonzero rows, ascending
     * (the dot product skips only zero terms, so it sums the same terms in the same order as a full one).
     */
    private int iVersion = -1;
    private boolean iTracking;
    private boolean[] iMark;
    private int[] iNz = new int[8];
    private int iNzCount;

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
        if (a == -2 || b == -2) return false;
        if (a == b) return true;   // (no stamp: nothing changes)
        Changed c = changed.get(r);
        // (refused here, so the caller's invalidate names the caller to /elnlab mnastats)
        double built = 1 / (c != null ? c.g0 : g0), now = r.getR();
        if (!(now > 0 && built > 0 && now <= LOW_RANK_OHMS && built <= LOW_RANK_OHMS && Math.max(now, built) <= LOW_RANK_RATIO * Math.min(now, built)))
            return refused("large change");
        if (c == null) {
            if (changed.size() >= LOW_RANK_MAX) return refused("too many changed");
            changed.put(r, new Changed(r, a, b, g0));
        }
        changesPending = true;
        return true;
    }

    private boolean refused(String why) {
        if (root != null) root.lowRankFallbacks.merge(why, 1, Integer::sum);
        return false;
    }

    /** s's id in this SubSystem's matrix, -1 for ground (null), -2 if it isn't one of its states. */
    private int localId(State s) {
        if (s == null) return -1;
        int i = s.getId();
        return i >= 0 && i < stateCount && statesTab[i] == s ? i : -2;
    }

    /** Applies the noted changes (noteConductance) as the low-rank update, or invalidates if it is near singular. */
    void applyChanges() {
        changesPending = false;
        if (!matrixValid) return;
        List<Changed> live = new ArrayList<>();
        for (Changed c : changed.values()) if (c.r.getRInv() != c.g0) live.add(c);
        int k = live.size(), n = stateCount;
        if (k == 0 && rank == 0) return;   // (set and set back: nothing changed)
        double[] d = new double[k];
        Changed[] cs = live.toArray(new Changed[0]);
        for (int j = 0; j < k; j++) {
            Changed c = cs[j];
            d[j] = c.r.getRInv() - c.g0;
            stiffest = Math.max(stiffest, c.r.getRInv());
            if (c.w == null) {
                double[] u = new double[n];
                if (c.a >= 0) u[c.a] += 1;
                if (c.b >= 0) u[c.b] -= 1;
                c.w = new double[n];
                luSolve(lu, perm, invDiag, u, c.w);
            }
        }
        // M = I + D U^T W, factored with partial pivoting; a near-zero pivot (the changed circuit near singular) rebuilds
        double[][] m = new double[k][k];
        for (int i = 0; i < k; i++)
            for (int j = 0; j < k; j++)
                m[i][j] = (i == j ? 1 : 0) + d[i] * (at(cs[j].w, cs[i].a) - at(cs[j].w, cs[i].b));
        int[] mp = new int[k];
        double[] mInv = factor(m, mp, 1e-9);
        if (mInv == null) {
            if (root != null) root.lowRankFallbacks.merge("near singular", 1, Integer::sum);
            invalidate();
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
        double[] col = new double[k], rhs = new double[k];
        for (int q = 0; q < n; q++) {
            for (int i = 0; i < k; i++) rhs[i] = zz[i][q];
            luSolve(m, mp, mInv, rhs, col);
            for (int i = 0; i < k; i++) zz[i][q] = col[i];
        }
        rank = k;
        cols = cs;
        dg = d;
        mLu = m;
        mPerm = mp;
        mInvDiag = mInv;
        z = zz;
        matrixVersion++;
        if (root != null) root.lowRankUpdates++;
    }

    private static double at(double[] v, int i) {
        return i < 0 ? 0 : v[i];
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
        stiffest = 1;
        for (int i = 0; i < stateCount; i++) stiffest = Math.max(stiffest, Math.abs(A.getEntry(i, i)));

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
        int id = s.getId();
        Idata[id] += v;
        if (iTracking && !iMark[id]) {
            iMark[id] = true;
            if (iNzCount == iNz.length) iNz = java.util.Arrays.copyOf(iNz, iNzCount * 2);
            iNz[iNzCount++] = id;
        }
    }

    /** solve's right-hand side, from every simProcessI, unless the kept one is still valid. */
    private void ensureI() {
        if (iVersion == matrixVersion && iMark != null && iMark.length == stateCount) return;
        java.util.Arrays.fill(Idata, 0, stateCount, 0);
        if (iMark == null || iMark.length != stateCount) iMark = new boolean[stateCount];
        else java.util.Arrays.fill(iMark, false);
        iNzCount = 0;
        iTracking = true;
        try {
            for (ISubSystemProcessI p : processI) p.simProcessI(this);
        } finally {
            iTracking = false;
        }
        java.util.Arrays.sort(iNz, 0, iNzCount);
        iVersion = matrixVersion;
    }

    /** Forget the kept right-hand side (the next solve rebuilds it from every simProcessI): RootSystem.step, tests. */
    void dropKeptI() {
        iVersion = -1;
    }

    /** Tests: solve(pin) from a right-hand side rebuilt aside (the kept one, if any, stays as it is). */
    double solveRebuiltAside(State pin) {
        double[] keptI = Idata.clone();
        boolean[] keptMark = iMark == null ? null : iMark.clone();
        int[] keptNz = iNz.clone();
        int keptCount = iNzCount, keptVersion = iVersion;
        iVersion = -1;
        double v = solve(pin);
        if (Idata.length != keptI.length) return v;   // (the matrix was rebuilt: nothing kept to restore)
        System.arraycopy(keptI, 0, Idata, 0, keptI.length);
        iMark = keptMark;
        iNz = keptNz;
        iNzCount = keptCount;
        iVersion = keptVersion;
        return v;
    }

    /** A voltage source's new U, into the kept right-hand side (its current state's row is its own). */
    public void sourceSet(State currentState, double u) {
        if (iVersion != matrixVersion || iMark == null) return;
        int id = currentState.getId();
        if (id < 0 || id >= iMark.length) {
            iVersion = -1;
            return;
        }
        if (!iMark[id]) {   // (every source in processI marks its row when the side is built: not one of them)
            iVersion = -1;
            return;
        }
        Idata[id] = u;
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
        iVersion = -1;   // (Idata is the step's now, then the states move)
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
                if (changesPending) applyChanges();   // (a change noted during the step; a diode's on/off rebuilds)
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
        luSolve(lu, perm, invDiag, Idata, XtempData);
        if (rank == 0) return;
        // Woodbury: x -= W M^-1 D U^T x
        double[] rhs = new double[rank], c = new double[rank];
        for (int i = 0; i < rank; i++) rhs[i] = dg[i] * (at(XtempData, cols[i].a) - at(XtempData, cols[i].b));
        luSolve(mLu, mPerm, mInvDiag, rhs, c);
        for (int j = 0; j < rank; j++) {
            double[] w = cols[j].w;
            double y = c[j];
            if (y != 0) for (int i = 0; i < stateCount; i++) XtempData[i] -= w[i] * y;
        }
    }

    /** x = A^-1 rhs by A's LU factors (factor's lu, perm, invDiag); rhs is not changed (and must not be x). */
    static void luSolve(double[][] lu, int[] perm, double[] invDiag, double[] rhs, double[] x) {
        int n = lu.length;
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

    /** Factor A (copied) into lu, perm and invDiag. */
    private void factorLU(double[][] a) {
        perm = new int[a.length];
        invDiag = factor(a, perm, 0);
        if (invDiag == null) throw new IllegalStateException("singular");
        lu = a;
    }

    /**
     * LU-factors a in place (Doolittle, partial pivoting: L below the diagonal, unit; U on and above; the row order in
     * perm) and returns 1 / U's diagonal, or null if a pivot is at most tol times a's largest entry (tol 0: exactly 0);
     * a NaN pivot, or an infinite entry (a setR(0)), is singular too (before, those went on to NaN states).
     */
    static double[] factor(double[][] lu, int[] perm, double tol) {
        int n = lu.length;
        double scale = 0;
        for (double[] row : lu) for (double v : row) scale = Math.max(scale, Math.abs(v));
        for (int i = 0; i < n; i++) perm[i] = i;
        for (int c = 0; c < n; c++) {
            int p = c;
            for (int r = c + 1; r < n; r++) if (Math.abs(lu[r][c]) > Math.abs(lu[p][c])) p = r;
            if (p != c) {
                double[] t = lu[c]; lu[c] = lu[p]; lu[p] = t;
                int tp = perm[c]; perm[c] = perm[p]; perm[p] = tp;
            }
            double piv = lu[c][c];
            if (!(Math.abs(piv) > tol * scale)) return null;
            for (int r = c + 1; r < n; r++) {
                double f = lu[r][c] / piv;
                lu[r][c] = f;
                if (f == 0) continue;
                double[] rr = lu[r], rc = lu[c];
                for (int k = c + 1; k < n; k++) rr[k] -= f * rc[k];
            }
        }
        double[] inv = new double[n];
        for (int i = 0; i < n; i++) inv[i] = 1 / lu[i][i];
        return inv;
    }

    /** This step's solution for a state of this SubSystem (before stepFlush); ground (null) = 0. */
    private double predicted(State s) {
        return s == null ? 0 : XtempData[s.getId()];
    }

    public double solve(State pin) {
        //Profiler profiler = new Profiler();
        ensureMatrix();

        if (!singularMatrix) {
            ensureI();
            int idx2 = pin.getId();
            double stack = 0;
            double[] row = AInvdata[idx2];
            int[] nz = iNz;
            int nn = iNzCount;
            for (int k = 0; k < nn; k++) {
                int idx = nz[k];
                stack += row[idx] * Idata[idx];
            }
            // (the low-rank correction: row p of W M^-1 D U^T A0^-1, times I)
            for (int j = 0; j < rank; j++) {
                double zi = 0, wp = cols[j].w[idx2];
                if (wp == 0) continue;
                double[] zr = z[j];
                for (int k = 0; k < nn; k++) {
                    int idx = nz[k];
                    zi += zr[idx] * Idata[idx];
                }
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
     * matrix's diagonal), ohm, from the matrix as last built with the changes since (low-rank); NaN if it isn't built,
     * or is singular. No solve.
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
     * The Thevenin equivalent of the circuit at d, seen through voltageSource (from d to ground), with every source as it
     * is now; changes nothing. One solve: the source's current is linear in its voltage, with the slope A^-1's diagonal
     * entry at its current state, so Rth = -1 / that entry (1.12 solved twice, at 10 V and 5 V, for the slope: the same
     * number, less the cancellation in the difference; a solar array spent half its electrical step there).
     */
    public Th getTh(State d, VoltageSource voltageSource) {
        Th th = new Th();
        double u = voltageSource.getU();
        State cs = voltageSource.getCurrentState();
        double i0 = solve(cs);   // (builds the matrix if it has to)
        double slope = singularMatrix ? 0 : inverseAt(cs.getId(), cs.getId());

        th.R = -1 / slope;
        th.U = u + th.R * i0;
        if (th.R > OPEN_OHMS || th.R < 0) {   // (a zero slope: nothing connected; singular: as nothing)
            th.R = OPEN_OHMS;
            th.U = 0;
        } else if (!Double.isFinite(th.U) || Double.isNaN(th.R)) {   // (a singular system: as nothing connected)
            mods.eln.sim.NanGuard.report("SubSystem.getTh", Double.isNaN(th.R) ? th.R : th.U);
            th.R = OPEN_OHMS;
            th.U = Double.isFinite(d.state) ? d.state : 0;
        }
        return th;
    }

    /**
     * The Thevenin equivalent of the circuit between the nodes of a and b, two sources to ground that drive one port (the
     * current out of a comes back into b: a solar panel, a converter's side), with every other source as it is now:
     * {a's, b's}, whose U are the open circuit's voltages to ground and whose R add up to the port's, each the rise of its
     * node per ampere (b's the fall). Changes nothing.
     * <p>
     * Not getTh for each: that reads the other terminal as a stiff source, so on a circuit with little or no path to
     * ground each saw the other's last voltage, and a source of constant current swung between two answers for ever.
     */
    public static Th[] getTh(VoltageSource a, VoltageSource b) {
        SubSystem sa = a.getSubSystem(), sb = b.getSubSystem();
        // the currents out of a and b now, and as they rise with the two voltages: a conductance g between the nodes, and
        // ga, gb from each to ground
        double outA = -sa.solve(a.getCurrentState()), outB = -sb.solve(b.getCurrentState());   // (builds the matrices)
        int ia = a.getCurrentState().getId(), ib = b.getCurrentState().getId();
        double g = sa == sb && !sa.singularMatrix ? sa.inverseAt(ia, ib) : 0;
        double ga = sa.singularMatrix ? 0 : -sa.inverseAt(ia, ia) - g;
        double gb = sb.singularMatrix ? 0 : -sb.inverseAt(ib, ib) - g;
        if (g == 0) {   // (two circuits: a side without a path to ground has rounding of either sign, which must not cancel the other's)
            // (with a charged capacitor on it, a side's rounding divided by its rounding came to kilovolts)
            if (!(ga > ROUNDING * sa.stiffest)) ga = outA = 0;
            if (!(gb > ROUNDING * sb.stiffest)) gb = outB = 0;
        }
        double rounding = g == 0 ? 0 : 1e-13 * sa.stiffest;
        double ground = ga + gb, shareA = 0.5, common = 0;
        // a path to ground no larger than rounding is none: the port floats, and stays where it is. (ga and gb are differences
        // of the inverse's entries, whose rounding grows with the stiffest cable around, not with the port's own load; taken
        // for a path, it sent a floating panel on 1 milliohm cables to 135 kV above ground)
        if (ground > rounding) {
            shareA = gb / ground;
            common = -(outA + outB) / ground;
        } else ground = 0;
        double through = g + (ground > 0 ? ga * shareA : 0), r = through > (g == 0 ? 0 : ROUNDING * sa.stiffest) ? 1 / through : Double.POSITIVE_INFINITY;
        double open = r * ((1 - shareA) * outB - shareA * outA);   // the port's voltage moves this far to carry nothing
        if (r > OPEN_OHMS) {
            r = OPEN_OHMS;
            open = b.getU() - a.getU();
        }
        Th ta = new Th(), tb = new Th();
        ta.U = a.getU() + common + shareA * open;
        tb.U = b.getU() + common - (1 - shareA) * open;
        ta.R = r * shareA;
        tb.R = r * (1 - shareA);
        if (!Double.isFinite(ta.U + tb.U + r)) {   // (a singular system: as nothing connected)
            mods.eln.sim.NanGuard.report("SubSystem.getTh", Double.isNaN(r) ? r : ta.U + tb.U);
            ta.U = tb.U = 0;
            ta.R = tb.R = OPEN_OHMS / 2;
        }
        return new Th[]{ta, tb};
    }

    /**
     * An entry of the inverse no larger than this times the stiffest conductance is rounding: nothing connected. Up to 2e-16
     * was seen where nothing is. (Two resistors side by side make a joint of 2e-9 ohm, so a load over 2 Mohm beside one
     * counts as none; at 1e-13 a 30 kohm load did, and a converter gave it nothing.)
     */
    private static final double ROUNDING = 1e-15;

    /** getTh's resistance of a node nothing is connected to. */
    private static final double OPEN_OHMS = 1e19;
}
