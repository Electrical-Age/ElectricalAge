package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import mods.eln.bed.BedRules;
import mods.eln.bed.BedView;
import mods.eln.bed.PlotGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Clicks on a trailer's blocks: whether they may be made (BedRules), and as the deck sees the player. */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerGameModeMixin {
    @Shadow
    @Final
    protected ServerPlayer player;
    @Shadow
    private boolean isDestroyingBlock;
    @Shadow
    private BlockPos destroyPos;

    @WrapMethod(method = "useItemOn")
    private InteractionResult eln$onBed(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> use) {
        if (PlotGrid.contains(hit.getBlockPos())) {
            Component no = BedRules.refuses(player, hit.getBlockPos(), stack, hand, hit.getDirection(), false);
            if (no != null) {
                player.sendOverlayMessage(no);
                return InteractionResult.FAIL;
            }
        }
        var had = player.containerMenu;
        InteractionResult done = BedView.turned(player, hit, () -> use.call(player, level, stack, hand, hit));
        if (player.containerMenu != had) BedRules.opened(player, hit.getBlockPos());
        return done;
    }

    @WrapMethod(method = "handleBlockBreakAction")
    private void eln$onBed(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction side, int maxY, int sequence, Operation<Void> hit) {
        // (out of reach the game refuses it itself, without loading the place)
        if (PlotGrid.contains(pos) && player.isWithinBlockInteractionRange(pos, 1) && (action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK || action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK)) {
            Component no = BedRules.refuses(player, pos, player.getMainHandItem(), InteractionHand.MAIN_HAND, side, true);
            if (no != null) {
                player.sendOverlayMessage(no);
                player.connection.send(new ClientboundBlockUpdatePacket(pos, player.level().getBlockState(pos)));
                if (isDestroyingBlock && pos.equals(destroyPos)) hit.call(pos, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, side, maxY, sequence);
                return;
            }
        }
        hit.call(pos, action, side, maxY, sequence);
    }
}
