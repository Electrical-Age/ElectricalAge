package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import mods.eln.bed.SolidDecks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reach to a block in a plot; and sneaking on a deck, which is no edge. */
@Mixin(Player.class)
public abstract class PlayerMixin {
    @WrapMethod(method = "canFallAtLeast")
    private boolean eln$deck(double dx, double dz, double down, Operation<Boolean> falls) {
        if (!falls.call(dx, dz, down)) return false;
        Player p = (Player) (Object) this;
        AABB b = p.getBoundingBox();
        return !SolidDecks.touches(p, p.level(), new AABB(b.minX + 1e-7 + dx, b.minY - down - 1e-7, b.minZ + 1e-7 + dz, b.maxX - 1e-7 + dx, b.minY, b.maxZ - 1e-7 + dz));
    }

    @Inject(method = "isWithinBlockInteractionRange", at = @At("HEAD"), cancellable = true)
    private void eln$plot(BlockPos pos, double buffer, CallbackInfoReturnable<Boolean> cir) {
        if (!PlotGrid.contains(pos)) return;
        Player p = (Player) (Object) this;
        // (from the middle of the block, which half its diagonal reaches past at any angle)
        double r = p.blockInteractionRange() + buffer + 0.87;
        Vec3 c = BedCompanion.place(p.level(), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        cir.setReturnValue(c.distanceToSqr(p.getEyePosition()) < r * r);
    }
}
