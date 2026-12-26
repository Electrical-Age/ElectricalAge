package mods.eln.client.entity;

import mods.eln.quad.QuadPhysics;
import mods.eln.quad.Quadcopter;

/**
 * The quadcopter's engine (VehicleSound): the Fuel Generator's engine sound, louder and higher with speed, dipping when a
 * fouled engine misses, while it runs; stopped after 1 s quiet.
 */
public class QuadSound extends VehicleSound<Quadcopter> {
    QuadSound(Quadcopter quad, net.minecraft.sounds.SoundEvent e) {
        super(quad, e, 20);
    }

    /** Each client tick of a copter (Quadcopter.clientSound): start its sound when the engine runs. */
    public static void tick(Quadcopter quad) {
        start(quad, quad.state().running(), "quadcopter_engine", QuadSound::new);
    }

    /** Its ground speed, as a share of its top speed (1 at most). */
    double speed() {
        return Math.min(1, Math.hypot(vehicle.getX() - vehicle.xo, vehicle.getZ() - vehicle.zo) * 20 / QuadPhysics.VMAX_SPORT);
    }

    @Override
    boolean running() {
        return vehicle.state().running();
    }

    @Override
    double loudness() {
        return (0.35 + 0.25 * speed()) * (0.3 + 0.7 * vehicle.power());
    }

    @Override
    double tone() {
        return (0.9 + 0.5 * speed()) * (0.6 + 0.4 * vehicle.power());
    }
}
