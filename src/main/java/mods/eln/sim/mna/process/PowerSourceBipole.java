package mods.eln.sim.mna.process;

import mods.eln.misc.INBTTReady;
import mods.eln.sim.mna.SubSystem;
import mods.eln.sim.mna.component.VoltageSource;
import mods.eln.sim.mna.misc.DroopLaw;
import mods.eln.sim.mna.misc.IRootSystemPreStepProcess;
import net.minecraft.nbt.CompoundTag;

public class PowerSourceBipole implements IRootSystemPreStepProcess, INBTTReady {

    private VoltageSource aSrc;
    private VoltageSource bSrc;

    double P, Umax, Imax;

    public PowerSourceBipole(VoltageSource aSrc, VoltageSource bSrc) {
        this.aSrc = aSrc;
        this.bSrc = bSrc;
    }

    public void setP(double P) {
        this.P = P;
    }

    void setMax(double Umax, double Imax) {
        this.Umax = Umax;
        this.Imax = Imax;
    }

    public void setImax(double imax) {
        Imax = imax;
    }

    public void setUmax(double umax) {
        Umax = umax;
    }

    public double getP() {
        return P;
    }

    @Override
    public void rootSystemPreStepProcess() {
        SubSystem.Th[] th = SubSystem.getTh(aSrc, bSrc);
        SubSystem.Th a = th[0], b = th[1];

        double Uth = a.U - b.U;
        double Rth = a.R + b.R;
        double rise = DroopLaw.constantPowerU(Uth, Rth, P, Umax, Imax) - Uth;
        // (each side takes its share of the rise; none when the source floats)
        aSrc.setU(rise > 0 ? a.U + rise * (a.R / Rth) : a.U);
        bSrc.setU(rise > 0 ? b.U - rise * (b.R / Rth) : b.U);
    }

    @Override
    public void readFromNBT(CompoundTag nbt, String str) {
        setP(nbt.getDoubleOr(str + "P", 0.0));
        setUmax(nbt.getDoubleOr(str + "Umax", 0.0));
        setImax(nbt.getDoubleOr(str + "Imax", 0.0));
    }

    @Override
    public void writeToNBT(CompoundTag nbt, String str) {
        nbt.putDouble(str + "P", getP());
        nbt.putDouble(str + "Umax", Umax);
        nbt.putDouble(str + "Imax", Imax);
    }
}
