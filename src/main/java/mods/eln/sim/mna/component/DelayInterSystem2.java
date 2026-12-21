package mods.eln.sim.mna.component;

import mods.eln.sim.mna.SubSystem;
import mods.eln.sim.mna.misc.IRootSystemPreStepProcess;

public class DelayInterSystem2 extends VoltageSource {

    /** The Thevenin equivalent of this side, as of the last pre-step pass (SubSystem.getTh). */
    public double Rth, Uth;

    public DelayInterSystem2() {
        super(null);
    }

    public static class ThevnaCalculator implements IRootSystemPreStepProcess {
        DelayInterSystem2 a, b;

        public ThevnaCalculator(DelayInterSystem2 a, DelayInterSystem2 b) {
            this.a = a;
            this.b = b;
        }

        @Override
        public void rootSystemPreStepProcess() {
            doJobFor(a);
            doJobFor(b);

            double U = (a.Uth - b.Uth) * b.Rth / (a.Rth + b.Rth) + b.Uth;
            if (Double.isNaN(U)) {
                U = 0;
            }
            a.setU(U);
            b.setU(U);
        }

        private static void doJobFor(DelayInterSystem2 d) {
            SubSystem.Th th = d.getSubSystem().getTh(d.aPin, d);
            d.Rth = th.R;
            d.Uth = th.U;
        }
    }
}
