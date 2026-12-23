package mods.eln.sim.mna;

/** A SubSystem's matrix A, factored (SubSystem.factoring makes them). */
interface Factors {
    /** x = A^-1 b. b is not changed, and must not be x. */
    void solve(double[] b, double[] x);

    /** x = A^-T b, that is b^T A^-1: with b = e_p, row p of the inverse. b is not changed, and must not be x. */
    void solveTransposed(double[] b, double[] x);
}
