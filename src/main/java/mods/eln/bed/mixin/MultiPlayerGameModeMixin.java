package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import mods.eln.bed.BedRules;
import mods.eln.bed.BedView;
import mods.eln.bed.PlotGrid;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @WrapMethod(method = "useItemOn")
    private InteractionResult eln$onBed(LocalPlayer player, InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> use) {
        // (the game goes on to use an item it couldn't place, and a bucket would be poured out behind the deck)
        if (PlotGrid.contains(hit.getBlockPos()) && player.getItemInHand(hand).is(BedRules.NOT_ON_TRAILERS)) {
            player.sendOverlayMessage(BedRules.no("not_here"));
            return InteractionResult.FAIL;
        }
        return BedView.turned(player, hit, () -> use.call(player, hand, hit));
    }
}
