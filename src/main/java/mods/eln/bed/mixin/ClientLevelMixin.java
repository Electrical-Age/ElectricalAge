package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/** Sounds and particles of a trailer's blocks are where the trailer is. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @WrapMethod(method = "playSound")
    private void eln$plot(double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch, boolean delay, long seed, Operation<Void> play) {
        Vec3 at = PlotGrid.contains(x, z) ? BedCompanion.place((ClientLevel) (Object) this, x, y, z) : new Vec3(x, y, z);
        play.call(at.x, at.y, at.z, sound, source, volume, pitch, delay, seed);
    }

    @WrapMethod(method = "doAddParticle")
    private void eln$plot(ParticleOptions particle, boolean far, boolean always, double x, double y, double z, double xd, double yd, double zd, Operation<Void> add) {
        Vec3 at = PlotGrid.contains(x, z) ? BedCompanion.place((ClientLevel) (Object) this, x, y, z) : new Vec3(x, y, z);
        add.call(particle, far, always, at.x, at.y, at.z, xd, yd, zd);
    }
}
