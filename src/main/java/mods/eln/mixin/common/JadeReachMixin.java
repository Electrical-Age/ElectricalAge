package mods.eln.mixin.common;

import mods.eln.bed.BedCompanion;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Jade (optional) tells a player nothing of a block it thinks out of their reach: one on a trailer is where the trailer is. */
@Pseudo
@Mixin(targets = "snownee.jade.Jade")
public abstract class JadeReachMixin {
    @ModifyVariable(method = "isOutOfReach", at = @At("HEAD"), argsOnly = true, remap = false)
    private static BlockPos eln$onDeck(BlockPos pos, ServerPlayer player) {
        return BedCompanion.place(player.level(), pos);
    }
}
