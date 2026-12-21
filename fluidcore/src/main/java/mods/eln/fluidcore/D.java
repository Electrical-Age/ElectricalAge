package mods.eln.fluidcore;

/**
 * A value with its gradient against a fixed set of inputs (forward-mode differentiation, for MixFluid's exact slopes):
 * a node's (T, Vg, masses), or the one or two values of a lift's basis; the operands of an operation share them.
 * Immutable; every operation allocates.
 */
final class D {
    /**
     * Where every softplus in fluidcore turns into its asymptotes: x above it, e^x below minus it. At 37, e^-37 is
     * under half an ulp of 1, so neither cut moves the value by a bit (at 30 the upper cut dropped it by 26 ulps and the
     * lower by 347, so softplus fell where it should rise; spec FluidSpec.Flux.Impl.softCut).
     */
    static final double SOFT_CUT = 37;

    final double v;
    final double[] g;

    D(double v, double[] g) {
        this.v = v;
        this.g = g;
    }

    /** A constant (zero gradient) of n inputs. */
    static D c(double v, int n) {
        return new D(v, new double[n]);
    }

    /** Input i of n, at value v. */
    static D in(double v, int i, int n) {
        double[] g = new double[n];
        g[i] = 1;
        return new D(v, g);
    }

    int n() {
        return g.length;
    }

    D add(D o) {
        double[] r = new double[g.length];
        for (int i = 0; i < r.length; i++) r[i] = g[i] + o.g[i];
        return new D(v + o.v, r);
    }

    D sub(D o) {
        double[] r = new double[g.length];
        for (int i = 0; i < r.length; i++) r[i] = g[i] - o.g[i];
        return new D(v - o.v, r);
    }

    D mul(D o) {
        double[] r = new double[g.length];
        for (int i = 0; i < r.length; i++) r[i] = g[i] * o.v + v * o.g[i];
        return new D(v * o.v, r);
    }

    D div(D o) {
        double q = v / o.v;
        double[] r = new double[g.length];
        for (int i = 0; i < r.length; i++) r[i] = (g[i] - q * o.g[i]) / o.v;
        return new D(q, r);
    }

    D add(double c) {
        return new D(v + c, g);
    }

    D mul(double c) {
        double[] r = new double[g.length];
        for (int i = 0; i < r.length; i++) r[i] = g[i] * c;
        return new D(v * c, r);
    }

    D neg() {
        return mul(-1);
    }

    /** f(v) with f'(v) = d: the chain rule. */
    D map(double f, double d) {
        double[] r = new double[g.length];
        for (int i = 0; i < r.length; i++) r[i] = g[i] * d;
        return new D(f, r);
    }

    D exp() {
        double e = Math.exp(v);
        return map(e, e);
    }

    D log() {
        return map(Math.log(v), 1 / v);
    }

    /**
     * f(x) worked out on a basis of x alone, then put on x's inputs: the same value and, up to rounding, the same slopes
     * as f on x itself, with one pass over the gradient instead of one per operation f does.
     */
    static D lift(D x, java.util.function.UnaryOperator<D> f) {
        D r = f.apply(in(x.v, 0, 1));
        double dx = r.g[0];
        double[] g = new double[x.g.length];
        for (int i = 0; i < g.length; i++) g[i] = dx * x.g[i];
        return new D(r.v, g);
    }

    /** f(x, y) on a basis of x and y alone, then put on their inputs (lift). */
    static D lift(D x, D y, java.util.function.BinaryOperator<D> f) {
        D r = f.apply(in(x.v, 0, 2), in(y.v, 1, 2));
        double dx = r.g[0], dy = r.g[1];
        double[] g = new double[x.g.length];
        for (int i = 0; i < g.length; i++) g[i] = dx * x.g[i] + dy * y.g[i];
        return new D(r.v, g);
    }

    /** a + b x (for sums of terms). */
    static D lin(D a, double b, D x) {
        double[] r = new double[a.g.length];
        for (int i = 0; i < r.length; i++) r[i] = a.g[i] + b * x.g[i];
        return new D(a.v + b * x.v, r);
    }

    /** Smooth max(0, x) over width w: w softplus(x / w), with w itself an input. */
    static D softplus(D x, D w) {
        double t = x.v / w.v;
        double sp = t > SOFT_CUT ? t : t < -SOFT_CUT ? Math.exp(t) : Math.log1p(Math.exp(t));
        double sig = t > SOFT_CUT ? 1 : t < -SOFT_CUT ? Math.exp(t) : 1 / (1 + Math.exp(-t));
        double dw = sp - t * sig;
        double[] r = new double[x.g.length];
        for (int i = 0; i < r.length; i++) r[i] = sig * x.g[i] + dw * w.g[i];
        return new D(w.v * sp, r);
    }
}
