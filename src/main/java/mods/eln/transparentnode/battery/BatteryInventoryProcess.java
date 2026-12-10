package mods.eln.transparentnode.battery;

import mods.eln.sim.BatteryProcess;
import mods.eln.sim.IProcess;

/**
 * The battery's protection chips (Baughn 2026-10-27, after a protected battery burnt: nearly empty, ~4 V, put on a 50 V
 * bus, its inrush heated it ~70 K inside one 0.05 s check of the old on/off chip). The slow part (this process, every
 * 0.05 s) keeps the flags with real hysteresis; {@link Step}, every electrical step, sets the cut switch:
 * <ul>
 * <li>Overheating protection: a charge limiter. It holds the charging current to the battery's rated current
 * ({@code electricalStdI}), less as it warms from {@link #TAPER_K} under the cut down to none {@link #TAPER_END_K} under
 * it, by the cut switch's resistance; and still cuts at {@link #CUT_K} under ⅔ of the warm limit (60 C for the stock
 * batteries), reconnecting {@link #RECONNECT_K} under it.</li>
 * <li>Overvoltage protection: no charging once full (BatteryProcess.ABSORPTION), and a low-voltage disconnect: below
 * {@link #LVD_OFF} of its energy (as its screen shows it) it stops discharging (charging still goes in) until it is
 * back over {@link #LVD_ON}.</li>
 * </ul>
 */
public class BatteryInventoryProcess implements IProcess {
    public static final double CUT_K = 4, RECONNECT_K = 15, TAPER_K = 8, TAPER_END_K = 1, LVD_OFF = 0.10, LVD_ON = 0.15;

    BatteryElement battery;

    boolean thermalCut = false, lowVoltage = false;
    /** The overvoltage chip found it full: no charging until it has run down to RECHARGE_AT (no chatter at the top). */
    boolean full;
    static final double RECHARGE_AT = 0.98;
    /** What the protection does now, for Jade: 0 nothing, 1 limiting charge, 2 cut (too hot), 3 cut (overvoltage),
     *  4 low-voltage disconnect (charge only). */
    int state;
    /** The charge current the limiter allows now (A). */
    double chargeLimit;
    /** The drain's conductance is averaged over this window (s): every change rebuilds the circuit's matrix. */
    static final double DRAIN_WINDOW_S = 1;
    private double drainG, drainTime;
    private boolean drained;

    public BatteryInventoryProcess(BatteryElement battery) {
        this.battery = battery;
    }

    /** The temperature (Tc scale) the overheating chip cuts at. */
    double cutT() {
        return battery.descriptor.thermalWarmLimit * 2 / 3 - CUT_K;
    }

    @Override
    public void process(double time) {
        if (!battery.descriptor.lifeEnable)
            battery.batteryProcess.life = 1.0;

        double t = battery.thermalLoad.Tc;
        if (battery.hasOverHeatingProtection()) {
            if (t > cutT()) thermalCut = true;
            if (t < cutT() + CUT_K - RECONNECT_K) thermalCut = false;
        } else {
            thermalCut = false;
        }
        if (battery.hasOverVoltageProtection()) {
            // (by energy, the share the battery's screen shows: Baughn read 5% there while the charge, which the
            // voltage curve makes run ahead of the energy, was still over 10%, and took the chip for broken)
            double q = battery.batteryProcess.getEnergy() / Math.max(1e-9, battery.batteryProcess.getEnergyMax());
            if (q < LVD_OFF) lowVoltage = true;
            if (q > LVD_ON) lowVoltage = false;
            if (battery.batteryProcess.getCharge() < RECHARGE_AT) full = false;
        } else {
            lowVoltage = false;
            full = false;
        }

        double U = battery.positiveLoad.getU() - battery.negativeLoad.getU();

        double currentDropPower = (U - battery.descriptor.currentDropVoltage) / battery.descriptor.electricalU * battery.descriptor.currentDropFactor;
        double g = 1 / battery.descriptor.electricalRp + (currentDropPower > 0.1 ? currentDropPower / (U * U) : 0);
        drained |= currentDropPower > 0.1;
        // the drain's conductance averaged over a second: it follows the terminal volts, which a charge controller keeps
        // moving, and every change rebuilds the circuit's matrix (a bank on a solar controller rebuilt it every step)
        drainG += g * time;
        drainTime += time;
        if (drainTime >= DRAIN_WINDOW_S) {
            if (drained) battery.dischargeResistor.setRWithin(drainTime / drainG, 0.05);
            else battery.dischargeResistor.setR(battery.descriptor.electricalRp);   // (exact when idle: self-discharge as rated)
            drainG = drainTime = 0;
            drained = false;
        }
    }

    /** Every electrical step: the cut switch's state and resistance from the flags and the terminal voltage. */
    public class Step implements IProcess {
        @Override
        public void process(double time) {
            BatteryDescriptor d = battery.descriptor;
            double emf = battery.batteryProcess.getU();
            double uExt = battery.cutLoad.getU() - battery.negativeLoad.getU();
            boolean charging = uExt > emf;
            boolean cut = false;
            int s = 0;
            if (thermalCut) {
                cut = true;
                s = 2;
            } else if (battery.hasOverVoltageProtection()) {
                if (charging && (full || emf >= 0.999 * BatteryProcess.ABSORPTION * battery.batteryProcess.uNominal)) {
                    full = true;
                    cut = true;
                    s = 3;
                } else if (!charging && (lowVoltage || emf < battery.batteryProcess.uNominal * 0.001)) {
                    cut = true;
                    s = 4;
                }
            }
            double rOn = d.electricalRs / 2, r = rOn;
            chargeLimit = Double.POSITIVE_INFINITY;
            if (!cut && battery.hasOverHeatingProtection()) {
                double taper = (cutT() - battery.thermalLoad.Tc - TAPER_END_K) / (TAPER_K - TAPER_END_K);
                chargeLimit = d.electricalStdI * Math.max(0, Math.min(1, taper));
                if (charging) {
                    // the resistance that lets chargeLimit through: the cut switch is all that lies between its terminal and its EMF,
                    // so each step scales it by the current over the limit (with "- 2 Rs" it left 13 A through on the steep knee of the
                    // lead-acid curve, 2026-11-22)
                    double need = chargeLimit <= 1e-6 ? Double.POSITIVE_INFINITY : (uExt - emf) / chargeLimit;
                    if (need > rOn) {
                        r = Math.min(need, 1e9);
                        s = 1;
                    }
                }
            }
            if (s == 0 && lowVoltage) s = 4;   // (charging in while it is low)
            state = s;
            if (battery.cutSwitch.getState() == cut) battery.cutSwitch.setState(!cut);
            double now = battery.cutSwitch.getBaseR();
            if (Math.abs(r - now) > 0.02 * Math.min(r, now)) battery.cutSwitch.setR(r);
        }
    }

    /** What the protection does now, for Jade; null when it does nothing. */
    public String describe() {
        return switch (state) {
            case 1 -> String.format("limiting charge to %.1f A", chargeLimit);
            case 2 -> "cut: too hot (" + mods.eln.misc.Utils.plotCelsius(battery.thermalLoad.Tc) + ")";
            case 3 -> "cut: full (overvoltage)";
            case 4 -> "low-voltage disconnect: charging only";
            default -> null;
        };
    }
}
