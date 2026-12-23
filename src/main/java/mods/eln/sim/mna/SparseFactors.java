package mods.eln.sim.mna;

import mods.eln.fluidcore.Sparse;

import java.util.Arrays;

/**
 * Sparse LU factors of a SubSystem's matrix: P A Q = L U, L unit lower triangular. The order is chosen for few new
 * nonzeros (Markowitz) among pivots of at least THRESHOLD of the largest entry left in their row, so that no
 * entry grows by more than 1 + 1 / THRESHOLD = 11 times the largest in a step (partial pivoting: 2).
 * <p>
 * The matrix is fluidcore's Sparse, but not its SparseLU: that keeps to the diagonal, and a voltage source's row has a
 * zero there. Nor is the order kept between rebuilds, as SparseLU does: finding it anew costs 35 us at 158 states, and a
 * circuit's answer doesn't depend on what it was before.
 */
final class SparseFactors implements Factors {
    static final double THRESHOLD = 0.1;
    /** Rows looked at per pivot, the shortest first (Zlatev). */
    private static final int ROWS_TRIED = 4;

    final int n;
    /** The row and the column of A eliminated k-th. */
    final int[] rowOf, colOf;
    /** Row k of L (without its 1) and of U (without its diagonal), in elimination order: entries lStart[k] to lStart[k + 1]. */
    final int[] lStart, lCol, uStart, uCol;
    final double[] lVal, uVal;
    /** 1 / U's diagonal. */
    final double[] invDiag;
    private final double[] work;

    /** A's factors, or null if it is singular as computed: a row left with only zeros, or an entry not finite (a setR(0)). */
    static SparseFactors of(Sparse a) {
        Elimination e = new Elimination(a);
        return e.run() ? new SparseFactors(e) : null;
    }

    private SparseFactors(Elimination e) {
        n = e.n;
        rowOf = e.rowOf;
        colOf = e.colOf;
        invDiag = new double[n];
        for (int k = 0; k < n; k++) invDiag[k] = 1 / e.pivot[k];
        work = new double[n];
        lStart = new int[n + 1];
        uStart = new int[n + 1];
        for (int k = 0; k < n; k++) {
            lStart[k + 1] = lStart[k] + e.lLen[rowOf[k]];
            uStart[k + 1] = uStart[k] + e.len[rowOf[k]];
        }
        lCol = new int[lStart[n]];
        lVal = new double[lStart[n]];
        uCol = new int[uStart[n]];
        uVal = new double[uStart[n]];
        int[] stepOf = new int[n];
        for (int k = 0; k < n; k++) stepOf[colOf[k]] = k;
        for (int k = 0; k < n; k++) {
            int r = rowOf[k];
            System.arraycopy(e.lCols[r], 0, lCol, lStart[k], e.lLen[r]);
            System.arraycopy(e.lVals[r], 0, lVal, lStart[k], e.lLen[r]);
            System.arraycopy(e.vals[r], 0, uVal, uStart[k], e.len[r]);
            for (int t = 0; t < e.len[r]; t++) uCol[uStart[k] + t] = stepOf[e.cols[r][t]];
        }
    }

    @Override
    public void solve(double[] b, double[] x) {
        double[] y = work;
        for (int k = 0; k < n; k++) {
            double v = b[rowOf[k]];
            for (int t = lStart[k], end = lStart[k + 1]; t < end; t++) v -= lVal[t] * y[lCol[t]];
            y[k] = v;
        }
        for (int k = n - 1; k >= 0; k--) {
            double v = y[k];
            for (int t = uStart[k], end = uStart[k + 1]; t < end; t++) v -= uVal[t] * y[uCol[t]];
            y[k] = v * invDiag[k];
        }
        for (int k = 0; k < n; k++) x[colOf[k]] = y[k];
    }

    @Override
    public void solveTransposed(double[] b, double[] x) {
        double[] y = work;
        for (int k = 0; k < n; k++) y[k] = b[colOf[k]];
        for (int k = 0; k < n; k++) {
            if (y[k] == 0) continue;
            double v = y[k] *= invDiag[k];
            for (int t = uStart[k], end = uStart[k + 1]; t < end; t++) y[uCol[t]] -= uVal[t] * v;
        }
        for (int k = n - 1; k >= 0; k--) {
            double v = y[k];
            if (v != 0) for (int t = lStart[k], end = lStart[k + 1]; t < end; t++) y[lCol[t]] -= lVal[t] * v;
        }
        for (int k = 0; k < n; k++) x[rowOf[k]] = y[k];
    }

    /** The elimination: rows as A's, each shrinking to its row of U as its columns are eliminated into its row of L. */
    private static final class Elimination {
        final int n;
        final int[] rowOf, colOf;
        final double[] pivot;
        final int[][] cols, lCols;
        final double[][] vals, lVals;
        final int[] len, lLen;
        /** Per column, the rows not yet eliminated that hold it. */
        final int[][] rows;
        final int[] count;
        /** The rows not yet eliminated by length: a list per length (first, then next and prev; -1: none). */
        final int[] first, next, prev;
        /** Scratch, by column: its place in the row being changed, plus 1. */
        final int[] place;

        Elimination(Sparse a) {
            n = a.size();
            rowOf = new int[n];
            colOf = new int[n];
            pivot = new double[n];
            cols = new int[n][];
            vals = new double[n][];
            len = new int[n];
            lCols = new int[n][4];
            lVals = new double[n][4];
            lLen = new int[n];
            rows = new int[n][4];
            count = new int[n];
            first = new int[n + 1];
            next = new int[n];
            prev = new int[n];
            place = new int[n];
            Arrays.fill(first, -1);
            for (int r = 0; r < n; r++) {
                int[] c = cols[r] = a.rowCols(r);
                double[] v = vals[r] = a.rowVals(r);
                int m = 0;
                for (int t = 0; t < c.length; t++) {
                    if (v[t] == 0) continue;
                    c[m] = c[t];
                    v[m++] = v[t];
                    addRow(c[t], r);
                }
                len[r] = m;
                link(r);
            }
        }

        boolean run() {
            for (int r = 0; r < n; r++) for (int t = 0; t < len[r]; t++) if (!Double.isFinite(vals[r][t])) return false;
            for (int k = 0; k < n; k++) if (!step(k)) return false;
            return true;
        }

        private boolean step(int k) {
            int row = -1, at = -1, tried = 0;
            long best = Long.MAX_VALUE;
            double bestSize = 0;
            // (a row of length m has a cost of at least 0; a cost of 0 can't be beaten)
            for (int m = 0; m <= n && tried < ROWS_TRIED && best > 0; m++)
                for (int r = first[m]; r >= 0 && tried < ROWS_TRIED && best > 0; r = next[r]) {
                    tried++;
                    double largest = 0;
                    for (int t = 0; t < m; t++) largest = Math.max(largest, Math.abs(vals[r][t]));
                    if (!(largest > 0 && largest < Double.POSITIVE_INFINITY)) return false;
                    for (int t = 0; t < m; t++) {
                        double size = Math.abs(vals[r][t]);
                        if (size < THRESHOLD * largest || size == 0) continue;
                        long cost = (long) (m - 1) * (count[cols[r][t]] - 1);
                        if (cost < best || cost == best && size > bestSize) {
                            best = cost;
                            bestSize = size;
                            row = r;
                            at = t;
                        }
                    }
                }
            int[] pc = cols[row];
            double[] pv = vals[row];
            int col = pc[at];
            double p = pv[at];
            unlink(row);
            int m = --len[row];
            pc[at] = pc[m];
            pv[at] = pv[m];
            rowOf[k] = row;
            colOf[k] = col;
            pivot[k] = p;
            for (int t = 0; t < m; t++) dropRow(pc[t], row);
            for (int t = 0; t < count[col]; t++) {
                int r = rows[col][t];
                if (r != row) eliminate(r, k, col, p, pc, pv, m);
            }
            return true;
        }

        /** Row r less the multiple of the pivot row (pc, pv, m entries) that clears its column col. */
        private void eliminate(int r, int k, int col, double p, int[] pc, double[] pv, int m) {
            unlink(r);
            int[] c = cols[r];
            double[] v = vals[r];
            int l = len[r];
            int at = 0;
            while (c[at] != col) at++;
            double f = v[at] / p;
            c[at] = c[--l];
            v[at] = v[l];
            if (m > 0) {
                for (int t = 0; t < l; t++) place[c[t]] = t + 1;
                int kept = l;
                for (int t = 0; t < m; t++) {
                    int j = pc[t], q = place[j] - 1;
                    if (q >= 0) v[q] -= f * pv[t];
                    else {
                        if (l == c.length) {
                            c = cols[r] = Arrays.copyOf(c, 2 * l);
                            v = vals[r] = Arrays.copyOf(v, 2 * l);
                        }
                        c[l] = j;
                        v[l++] = -f * pv[t];
                        addRow(j, r);
                    }
                }
                for (int t = 0; t < kept; t++) place[c[t]] = 0;
            }
            len[r] = l;
            link(r);
            if (lLen[r] == lCols[r].length) {
                lCols[r] = Arrays.copyOf(lCols[r], 2 * lLen[r]);
                lVals[r] = Arrays.copyOf(lVals[r], 2 * lLen[r]);
            }
            lCols[r][lLen[r]] = k;
            lVals[r][lLen[r]++] = f;
        }

        private void addRow(int col, int r) {
            if (count[col] == rows[col].length) rows[col] = Arrays.copyOf(rows[col], 2 * count[col]);
            rows[col][count[col]++] = r;
        }

        private void dropRow(int col, int r) {
            int[] of = rows[col];
            int t = 0;
            while (of[t] != r) t++;
            of[t] = of[--count[col]];
        }

        private void link(int r) {
            int m = len[r], f = first[m];
            next[r] = f;
            prev[r] = -1;
            if (f >= 0) prev[f] = r;
            first[m] = r;
        }

        private void unlink(int r) {
            if (prev[r] >= 0) next[prev[r]] = next[r];
            else first[len[r]] = next[r];
            if (next[r] >= 0) prev[next[r]] = prev[r];
        }
    }
}
