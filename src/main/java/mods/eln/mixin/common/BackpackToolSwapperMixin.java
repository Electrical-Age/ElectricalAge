package mods.eln.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import mods.eln.node.BreakTool;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sophisticated Backpacks' Tool Swapper (optional) picks the tool for a block by its speed on the block's state, which
 * for EA's machines and cables is a bare hand's: their tool is BreakTool's (nero 2026-11-12). It is handed the block they
 * mine like instead, so it swaps in a pickaxe for a machine or pipe and shears for a cable, by its own rules.
 */
@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.upgrades.toolswapper.ToolSwapperUpgradeWrapper")
public abstract class BackpackToolSwapperMixin {
    @ModifyExpressionValue(method = "onBlockClick", remap = false,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState eln$minedAs(BlockState state, Player player, BlockPos pos) {
        return BreakTool.minedAs(state, player, player.level(), pos);
    }
}
