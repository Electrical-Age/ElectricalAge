package mods.eln.client.entity;

import mods.eln.vehicle.RiddenVehicle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.util.function.BiFunction;

/**
 * A ridden vehicle's motor, looping where the vehicle is. It takes a sound source only while it's heard: started when the
 * motor runs, stopped after a while quiet or with the vehicle.
 */
abstract class VehicleSound<V extends RiddenVehicle> extends AbstractTickableSoundInstance {
    /** What plays, by the sound's kind: entities are equal by their id alone, so a bike and a copter could be taken for each other. */
    private static final java.util.Map<String, java.util.Map<RiddenVehicle, VehicleSound<?>>> PLAYING = new java.util.HashMap<>();
    final V vehicle;
    /** Quiet for more ticks than this, it stops. */
    final int quietTicks;
    int quiet;

    VehicleSound(V vehicle, SoundEvent e, int quietTicks) {
        super(e, SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
        this.vehicle = vehicle;
        this.quietTicks = quietTicks;
        looping = true;
        delay = 0;
        volume = 0;
        follow();
    }

    abstract boolean running();

    /** Its volume while it runs, and its pitch (kept within 0.5 to 2). */
    abstract double loudness();

    abstract double tone();

    /** Each client tick of a vehicle: start its sound (made by make from EA's sound event) if its motor runs and none plays. */
    static <V extends RiddenVehicle> void start(V vehicle, boolean running, String event, BiFunction<V, SoundEvent, VehicleSound<V>> make) {
        var sounds = PLAYING.computeIfAbsent(event, k -> new java.util.WeakHashMap<>());
        VehicleSound<?> playing = sounds.get(vehicle);
        if (playing != null && !playing.isStopped() || !running) return;
        var e = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.fromNamespaceAndPath("eln", event));
        if (e == null) return;
        VehicleSound<V> s = make.apply(vehicle, e);
        sounds.put(vehicle, s);
        Minecraft.getInstance().getSoundManager().play(s);
    }

    private void follow() {
        x = vehicle.getX();
        y = vehicle.getY();
        z = vehicle.getZ();
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        if (vehicle.isRemoved()) {
            stop();
            return;
        }
        follow();
        boolean on = running();
        volume = on ? (float) loudness() : 0;
        quiet = on ? 0 : quiet + 1;
        if (quiet > quietTicks) stop();
        pitch = (float) Math.max(0.5, Math.min(2, tone()));
    }
}
