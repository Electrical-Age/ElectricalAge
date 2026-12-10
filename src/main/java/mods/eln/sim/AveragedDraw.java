package mods.eln.sim;

import mods.eln.sim.mna.component.Resistor;

/**
 * A motor's resistor for a power that moves every step (a pump or blower following its flow, which hunts under a
 * player's control loop): set to the window's mean power once a WINDOW_S, since every change updates the circuit's
 * matrix (low-rank, SubSystem.lowRank; /elnlab mnastats); at once when the draw starts or stops, or when the window's mean after a fifth of it is half
 * again off what it draws (a pump spinning up; a demand swinging wider each step stays at 5 rebuilds a second). A draw switched on and off every step still rebuilds every step.
 */
public final class AveragedDraw {
    public static final double WINDOW_S = 1;
    /** The resistor of a motor that draws nothing, ohm. */
    public static final double OFF_OHMS = 1e9;

    private final Resistor resistor;
    private double joules, time, setWatts;
    private boolean on;

    public AveragedDraw(Resistor resistor) {
        this.resistor = resistor;
        resistor.setR(OFF_OHMS);
    }

    /** One step's demand, W, at the terminal's volts, over dt s. */
    public void step(double watts, double volts, double dt) {
        if (!(dt > 0)) return;
        if (!(watts > 1 && volts > 1)) {
            if (on) resistor.setR(OFF_OHMS);
            on = false;
            joules = time = 0;
            return;
        }
        joules += watts * dt;
        time += dt;
        double mean = joules / time;
        if (!on || time >= WINDOW_S || time >= 0.2 * WINDOW_S && Math.abs(mean - setWatts) > 0.5 * setWatts) {
            resistor.setRWithin(volts * volts / mean, 0.02);
            setWatts = mean;
            on = true;
            joules = time = 0;
        }
    }
}
