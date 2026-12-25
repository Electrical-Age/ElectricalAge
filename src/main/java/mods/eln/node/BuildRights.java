package mods.eln.node;

import mods.eln.misc.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** May a device's item put it at a place: the one check for small devices, big machines and the preview. */
public final class BuildRights {
    private BuildRights() {
    }

    /**
     * Whether a device may take pos, held by its block's face `side`: in the build height and the world border, and the
     * player (null: nobody) may build there (spawn protection, adventure mode).
     */
    public static boolean may(Player player, Level world, BlockPos pos, Direction side, ItemStack stack) {
        if (world.isOutsideBuildHeight(pos) || !world.getWorldBorder().isWithinBounds(pos)) return false;
        return player == null || world.mayInteract(player, pos) && player.mayUseItemAt(pos, side.getInverse().toEnumFacing(), stack);   // (asks the block behind side)
    }

    /** may, telling the player on the action bar why not: past the build height as a block item does. */
    public static boolean ask(Player player, Level world, BlockPos pos, Direction side, ItemStack stack) {
        if (may(player, world, pos, side, stack)) return true;
        if (player != null) player.sendOverlayMessage(world.isOutsideBuildHeight(pos)
            ? net.minecraft.network.chat.Component.translatable("build.tooHigh", world.getMaxY())
            : net.minecraft.network.chat.Component.literal(mods.eln.i18n.I18N.tr("You may not build there")));
        return false;
    }
}
