package mods.eln.client.entity;

import mods.eln.quadbike.QuadBike;
import mods.eln.quadbike.QuadBikePhysics;

/** The quad bike's engine (VehicleSound): the Fuel Generator's engine sound, idling low and rising with speed. */
public class QuadBikeSound extends VehicleSound<QuadBike> {
    QuadBikeSound(QuadBike bike, net.minecraft.sounds.SoundEvent e) {
        super(bike, e, 20);
    }

    /** Each client tick of a quad bike (QuadBike.clientSound): start its sound when the engine runs. */
    public static void tick(QuadBike bike) {
        start(bike, bike.engineRunning(), "quad_bike_engine", QuadBikeSound::new);
    }

    /** Its ground speed, as a share of its top speed (1 at most). */
    double speed() {
        return Math.min(1, Math.hypot(vehicle.getX() - vehicle.xo, vehicle.getZ() - vehicle.zo) / QuadBikePhysics.VMAX);
    }

    @Override
    boolean running() {
        return vehicle.engineRunning();
    }

    @Override
    double loudness() {
        return 0.2 + 0.25 * speed();
    }

    @Override
    double tone() {
        return 0.65 + 0.45 * speed();
    }
}
