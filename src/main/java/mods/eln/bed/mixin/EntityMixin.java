package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import mods.eln.bed.SolidDecks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An entity's distance to a place in a plot is to where that is in the world (Sable corrects the same methods). */
@Mixin(Entity.class)
public abstract class EntityMixin {
    @Shadow
    public abstract Level level();

    @Shadow
    public abstract Vec3 position();

    /** Decks that stand are walked on (SolidDecks). */
    @WrapMethod(method = "collide")
    private Vec3 eln$decks(Vec3 movement, Operation<Vec3> collide) {
        return SolidDecks.collide((Entity) (Object) this, movement, collide::call);
    }

    @Inject(method = "distanceToSqr(DDD)D", at = @At("HEAD"), cancellable = true)
    private void eln$plot(double x, double y, double z, CallbackInfoReturnable<Double> cir) {
        if (PlotGrid.contains(x, z)) cir.setReturnValue(position().distanceToSqr(BedCompanion.place(level(), x, y, z)));
    }

    @Inject(method = "distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D", at = @At("HEAD"), cancellable = true)
    private void eln$plot(Vec3 p, CallbackInfoReturnable<Double> cir) {
        if (PlotGrid.contains(p.x, p.z)) cir.setReturnValue(position().distanceToSqr(BedCompanion.place(level(), p.x, p.y, p.z)));
    }
}
