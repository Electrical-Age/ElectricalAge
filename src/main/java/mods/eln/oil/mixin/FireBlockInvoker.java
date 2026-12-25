package mods.eln.oil.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What vanilla's fire asks before it spreads to a block (oil/FuelBlock): claims mods put their veto there. */
@Mixin(FireBlock.class)
public interface FireBlockInvoker {
    @Invoker("getIgniteOdds")
    int eln$getIgniteOdds(LevelReader level, BlockPos pos);
}
