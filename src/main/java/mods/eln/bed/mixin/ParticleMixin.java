package mods.eln.bed.mixin;

import mods.eln.bed.BedCompanion;
import mods.eln.bed.BedParticle;
import mods.eln.bed.PlotGrid;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Particle.class)
public abstract class ParticleMixin implements BedParticle {
    @Shadow
    @Final
    protected ClientLevel level;
    @Shadow
    protected double x, y, z, xo, yo, zo;

    @Shadow
    public abstract void setPos(double x, double y, double z);

    @Override
    public void eln$bringOut() {
        if (!PlotGrid.contains(x, z)) return;
        Vec3 at = BedCompanion.place(level, x, y, z);
        setPos(at.x, at.y, at.z);
        xo = x;
        yo = y;
        zo = z;
    }
}
