package mods.eln.bed.mixin;

import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reach to a block in a plot. */
@Mixin(Player.class)
public abstract class PlayerMixin {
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
