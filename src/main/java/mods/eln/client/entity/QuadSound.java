package mods.eln.client.entity;

import mods.eln.quad.QuadPhysics;
import mods.eln.quad.Quadcopter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

/**
 * The quadcopter's engine: the Fuel Generator's engine sound, louder and higher with speed, dipping when a fouled
 * engine misses, while it runs. As BikeSound, it takes a sound source only while it's heard: started when the engine
 * runs, stopped after 1 s quiet or with the copter.
 */
public class QuadSound extends AbstractTickableSoundInstance {
    static final java.util.Map<Quadcopter, QuadSound> PLAYING = new java.util.WeakHashMap<>();
    final Quadcopter quad;
    int quiet;

    QuadSound(Quadcopter quad, net.minecraft.sounds.SoundEvent e) {
        super(e, SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
        this.quad = quad;
        looping = true;
        delay = 0;
        volume = 0;
        x = quad.getX();
        y = quad.getY();
        z = quad.getZ();
    }

    /** Each client tick of a copter (Quadcopter.clientSound): start its sound when the engine runs. */
    public static void tick(Quadcopter quad) {
        QuadSound playing = PLAYING.get(quad);
        if (playing != null && !playing.isStopped() || !quad.state().running()) return;
        var e = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.fromNamespaceAndPath("eln", "quadcopter_engine"));
        if (e == null) return;
        QuadSound s = new QuadSound(quad, e);
        PLAYING.put(quad, s);
        Minecraft.getInstance().getSoundManager().play(s);
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        if (quad.isRemoved()) {
            stop();
            return;
        }
        x = quad.getX();
        y = quad.getY();
        z = quad.getZ();
        boolean on = quad.state().running();
        double v = Math.min(1, Math.hypot(quad.getX() - quad.xo, quad.getZ() - quad.zo) * 20 / QuadPhysics.VMAX_SPORT);
        float p = quad.power();
        volume = on ? (float) ((0.35 + 0.25 * v) * (0.3 + 0.7 * p)) : 0;
        quiet = on ? 0 : quiet + 1;
        if (quiet > 20) stop();
        pitch = (float) Math.max(0.5, Math.min(2, (0.9 + 0.5 * v) * (0.6 + 0.4 * p)));
    }
}
