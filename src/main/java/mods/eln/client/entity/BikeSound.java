package mods.eln.client.entity;

import mods.eln.bike.BikePhysics;
import mods.eln.bike.ElectricBike;

/** The bike's motor (VehicleSound): EA's rotor tones, quiet, pitch with speed, while it runs on battery; stopped after 2 s quiet. */
public class BikeSound extends VehicleSound<ElectricBike> {
    BikeSound(ElectricBike bike, net.minecraft.sounds.SoundEvent e) {
        super(bike, e, 40);
    }

    /** Each client tick of a bike (ElectricBike.clientSound): start its sound when the motor runs. */
    public static void tick(ElectricBike bike) {
        start(bike, running(bike), "rotor_tone", BikeSound::new);
    }

    static double speed(ElectricBike bike) {
        return Math.hypot(bike.getX() - bike.xo, bike.getZ() - bike.zo) / BikePhysics.VMAX_POWERED;
    }

    static boolean running(ElectricBike bike) {
        return bike.powered() && bike.mode() == ElectricBike.Mode.RIDDEN && speed(bike) > 0.02;
    }

    @Override
    boolean running() {
        return running(vehicle);
    }

    @Override
    double loudness() {
        return 0.06 + 0.1 * Math.min(1, speed(vehicle));
    }

    @Override
    double tone() {
        return 0.7 + 1.0 * Math.min(1.2, speed(vehicle));
    }
}
