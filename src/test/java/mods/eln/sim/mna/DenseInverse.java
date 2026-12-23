package mods.eln.sim.mna;

import mods.eln.fluidcore.Sparse;
import org.apache.commons.math3.linear.MatrixUtils;
import org.apache.commons.math3.linear.QRDecomposition;

/**
 * The solver before the sparse one (todo #863, until 2026-12-23), the reference SolverEquivalenceTest compares with: the
 * explicit inverse by QR for the rows, and dense LU factors with partial pivoting for the solves.
 */
final class DenseInverse implements Factors {
    final double[][] inverse, lu;
    final int[] perm;
    final double[] invDiag;

    private DenseInverse(double[][] inverse, double[][] lu, int[] perm, double[] invDiag) {
        this.inverse = inverse;
        this.lu = lu;
        this.perm = perm;
        this.invDiag = invDiag;
    }

    /** null: either of the two called the matrix singular. */
    static DenseInverse of(Sparse m) {
        double[][] a = m.dense(), inv;
        try {
            inv = new QRDecomposition(MatrixUtils.createRealMatrix(a)).getSolver().getInverse().getData();
        } catch (Exception e) {
            return null;
        }
        int[] perm = new int[m.size()];
        double[] d = SubSystem.factor(a, perm, 0);
        return d == null ? null : new DenseInverse(inv, a, perm, d);
    }

    @Override
    public void solve(double[] b, double[] x) {
        SubSystem.luSolve(lu, perm, invDiag, b, x);
    }

    @Override
    public void solveTransposed(double[] b, double[] x) {
        int n = b.length;
        java.util.Arrays.fill(x, 0);
        for (int p = 0; p < n; p++) {
            if (b[p] == 0) continue;
            for (int q = 0; q < n; q++) x[q] += b[p] * inverse[p][q];
        }
    }
}
