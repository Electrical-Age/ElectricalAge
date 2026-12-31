package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import mods.eln.bed.PlotGrid;
import mods.eln.bed.SolidDecks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** No block goes on a deck where somebody stands. */
@Mixin(BlockItem.class)
public abstract class BlockItemMixin {
    @ModifyReturnValue(method = "canPlace", at = @At("RETURN"))
    private boolean eln$deck(boolean can, BlockPlaceContext c, BlockState state) {
        return can && !(PlotGrid.contains(c.getClickedPos())
            && SolidDecks.occupied(c.getLevel(), c.getClickedPos(), state.getCollisionShape(c.getLevel(), c.getClickedPos(), CollisionContext.placementContext(c.getPlayer()))));
    }
}
