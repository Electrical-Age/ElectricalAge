package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import mods.eln.bed.BedView;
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
        return BedView.turned(player, hit, () -> use.call(player, hand, hit));
    }
}
