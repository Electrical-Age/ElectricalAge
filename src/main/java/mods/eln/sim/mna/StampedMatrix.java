package mods.eln.sim.mna;

import java.util.Arrays;

/** A SubSystem's square matrix while its components stamp it: per row, the columns stamped (in stamping order) and their sums. */
final class StampedMatrix {
    final int n;
    final int[][] cols;
    final double[][] vals;
    final int[] len;

    StampedMatrix(int n) {
        this.n = n;
        cols = new int[n][4];
        vals = new double[n][4];
        len = new int[n];
    }

    void add(int r, int c, double v) {
        int[] cr = cols[r];
        int m = len[r];
        for (int t = 0; t < m; t++)
            if (cr[t] == c) {
                vals[r][t] += v;
                return;
            }
        if (m == cr.length) {
            cr = cols[r] = Arrays.copyOf(cr, 2 * m);
            vals[r] = Arrays.copyOf(vals[r], 2 * m);
        }
        cr[m] = c;
        vals[r][m] = v;
        len[r] = m + 1;
    }

    double get(int r, int c) {
        for (int t = 0; t < len[r]; t++) if (cols[r][t] == c) return vals[r][t];
        return 0;
    }

    double[][] toDense() {
        double[][] a = new double[n][n];
        for (int r = 0; r < n; r++) for (int t = 0; t < len[r]; t++) a[r][cols[r][t]] = vals[r][t];
        return a;
    }
}
