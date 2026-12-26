package mods.eln.node.voxel;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

import java.util.function.IntConsumer;

/**
 * What every route kit item (cable, pipe, track) does alike: one per slot, a length bar (KitItem.barWidth/barColor),
 * its name with the length, no vanilla repair (two kits would gain 5 %: kits merge by their own recipes), a stack clicked
 * onto it or it onto a stack (fill), and a click on a block that hands the server's click to its placer (place).
 * (Consolidation 2026-12-05: these were copied in each.)
 */
public abstract class KitItemBase extends Item implements PipeTool, KitItem {
    protected KitItemBase(Properties p) {
        super(p.stacksTo(1));
    }

    /** The click on a block, on the server: did the kit's placer take it? */
    protected abstract boolean place(ServerPlayer player, ServerLevel level, UseOnContext ctx);

    /** What the kit is made of (coils, plates, rails), or another kit, clicked onto it or it onto them
     *  (KitRecipes.clicked); take: the units used, off their stack. */
    protected abstract boolean fill(ItemStack kit, ItemStack units, IntConsumer take, Slot slot, ClickAction action, Player player);

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack self, ItemStack other, Slot slot, ClickAction action, Player player, SlotAccess carried) {
        return fill(self, other, other::shrink, slot, action, player);
    }

    @Override
    public boolean overrideStackedOnOther(ItemStack self, Slot slot, ClickAction action, Player player) {
        return fill(self, slot.getItem(), n -> slot.safeTake(n, n, player), slot, action, player);
    }

    @Override
    public boolean isCombineRepairable(ItemStack stack) {
        return false;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return KitItem.barWidth(stack);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return KitItem.barColor(stack);
    }

    @Override
    public Component getName(ItemStack stack) {
        return KitItem.nameWithLength(getDescriptionId(), stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (ctx.getLevel().isClientSide()) return InteractionResult.SUCCESS;
        if (ctx.getPlayer() instanceof ServerPlayer sp && ctx.getLevel() instanceof ServerLevel sl && place(sp, sl, ctx)) return InteractionResult.SUCCESS;
        return InteractionResult.PASS;
    }
}
