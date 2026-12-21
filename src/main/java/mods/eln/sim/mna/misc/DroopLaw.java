package mods.eln.sim.mna.misc;

import mods.eln.sim.mna.SubSystem;

/**
 * Terminal voltage of a machine (shaft generator; the removed heat turbines did the same) modelled as a source to ground whose delivered power
 * droops linearly with voltage: P = k * (E - U), E = no-load (EMF) voltage, k = W per V of droop. The source faces
 * the Thevenin equivalent th of the rest of its SubSystem, so P = U * (U - th.U) / th.R; equating gives
 * U^2 + (k R - th.U) U - k E R = 0, of which the positive root is taken.
 *
 * The same law holds for E < th.U (the machine absorbs power, i.e. a generator motoring): the product of the
 * roots is -k E R < 0, so there is exactly one positive root, and it lies between E and th.U.
 */
public final class DroopLaw {
    private DroopLaw() {
    }

    /** The positive root of U^2 + b U + c = 0 for c <= 0, without cancellation when |c| is much less than b^2. */
    public static double positiveRoot(double b, double c) {
        double disc = b * b - 4 * c;
        if (disc < 0) return 0;
        double s = Math.sqrt(disc);
        if (b <= 0) return (-b + s) / 2;
        return -2 * c / (b + s);
    }

    /**
     * Terminal voltage of a source delivering p watts into th, at most uMax volts and iMax amps, that never takes current:
     * it floats at th.U when p <= 0, on a stiff bus, or when th.U is over uMax. The rising root of U (U - th.U) / th.R = p.
     */
    public static double constantPowerU(double uTh, double rTh, double p, double uMax, double iMax) {
        if (!(p > 0) || !(rTh > 0) || uTh >= uMax) return uTh;
        double u = Math.min(Math.min(positiveRoot(-uTh, -p * rTh), uMax), uTh + rTh * iMax);
        return u > uTh ? u : uTh;
    }

    /** Voltage to set on the source. */
    public static double terminalU(SubSystem.Th th, double E, double k) {
        if (th.isHighImpedance()) return E;
        if (!(th.R > 0)) return th.U;   // (a stiff bus holds its own voltage)
        return positiveRoot(k * th.R - th.U, -k * E * th.R);
    }
}

