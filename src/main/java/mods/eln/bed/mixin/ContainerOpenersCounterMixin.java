package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ContainerOpenersCounter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

/** Who has a trailer's chest open is looked for at the trailer, or its lid would shut at once. */
@Mixin(ContainerOpenersCounter.class)
public abstract class ContainerOpenersCounterMixin {
    @WrapOperation(method = "getEntitiesWithContainerOpen", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<Entity> eln$plot(Level l, Entity except, AABB box, Predicate<? super Entity> who, Operation<List<Entity>> find) {
        Vec3 c = box.getCenter();
        return find.call(l, except, PlotGrid.contains(c.x, c.z) ? box.move(BedCompanion.place(l, c.x, c.y, c.z).subtract(c)) : box, who);
    }
}
