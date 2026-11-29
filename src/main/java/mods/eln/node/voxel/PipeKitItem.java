package mods.eln.node.voxel;

import mods.eln.misc.Coordonate;
import mods.eln.registry.ElnRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A pipe kit (Baughn, notes/pipes/DESIGN.md 6a): a length of pipe of one tier, kept as the item's damage (stack size
 * is too low for pipes): length = MAX - damage voxels (16 voxels = one block). Right-click to route a pipe as a cable
 * kit routes a cable (RoutePlacer with PipePlacer's spec: a start, waypoints, then a port, a pipe or the last waypoint
 * again to finish).
 */
public class PipeKitItem extends Item implements PipeTool, KitItem {
    public final int tier;

    public PipeKitItem(int tier, Properties p) {
        super(p.stacksTo(1));
        this.tier = tier;
    }

    public static int length(ItemStack s) {
        return s.getItem() instanceof PipeKitItem ? KitItem.length(s) : 0;
    }

    /** A kit holding len voxels of a tier's pipe (empty if none). */
    public static ItemStack kit(int tier, int len) {
        if (len <= 0) return ItemStack.EMPTY;
        ItemStack s = new ItemStack(tier == 0 ? ElnRegistry.PIPE_KIT_IRON.get() : tier == 1 ? ElnRegistry.PIPE_KIT_ALLOY.get()
            : ElnRegistry.PIPE_KIT_LARGE_ALLOY.get());
        KitItem.setLength(s, len);
        return s;
    }

    @Override
    public ItemStack make(int len) {
        return kit(tier, len);
    }

    /** Not by vanilla's repair (two kits would gain 5%): kits merge by their own recipe (PipeKitRecipes). */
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
    public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
                                java.util.function.Consumer<Component> out, net.minecraft.world.item.TooltipFlag flag) {
        String flow = tier == 0 ? "1x" : tier == 1 ? "2.25x" : "72x";
        out.accept(Component.literal(mods.eln.sim.fluid.EaUnits.ratedLine(PipePart.WORKING_PA[tier], PipePart.BURST_PA[tier]) + ", "
            + mods.eln.i18n.I18N.tr("%1$ flow", flow)).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    /**
     * Plates of this tier into the kit, like filling a bundle (as cable kits): click a stack onto the kit, or the kit
     * onto them. As many blocks as fit go in, PipeKitRecipes.PER_BLOCK plates each.
     */
    @Override
    public boolean overrideOtherStackedOnMe(ItemStack self, ItemStack other, net.minecraft.world.inventory.Slot slot,
                                            net.minecraft.world.inventory.ClickAction action, net.minecraft.world.entity.player.Player player,
                                            net.minecraft.world.entity.SlotAccess carried) {
        return KitRecipes.clicked(self, tier, other, PipeKitRecipes.plateTier(other), PipeKitRecipes.PER_BLOCK[tier], other::shrink, slot, action, player);
    }

    @Override
    public boolean overrideStackedOnOther(ItemStack self, net.minecraft.world.inventory.Slot slot, net.minecraft.world.inventory.ClickAction action,
                                          net.minecraft.world.entity.player.Player player) {
        ItemStack plates = slot.getItem();
        return KitRecipes.clicked(self, tier, plates, PipeKitRecipes.plateTier(plates), PipeKitRecipes.PER_BLOCK[tier], n -> slot.safeTake(n, n, player), slot, action, player);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        ItemStack stack = ctx.getItemInHand();
        Player player = ctx.getPlayer();
        var face = ctx.getClickedFace();
        // a route, laid as a cable kit lays one (RoutePlacer; Baughn 2026-11-11: the one-straight-block click is gone)
        if (player instanceof net.minecraft.server.level.ServerPlayer sp && level instanceof net.minecraft.server.level.ServerLevel sl
            && PipePlacer.use(sp, sl, ctx.getClickedPos(), face, stack, ctx.getClickLocation())) return InteractionResult.SUCCESS;
        return InteractionResult.PASS;
    }

    /** Put a part into the block at pos: a new voxel node in air (or anything replaceable), or into one already there. */
    public static String place(Level level, BlockPos pos, VoxelPart part, Player player) {
        if (level.isOutsideBuildHeight(pos)) return "outside the world's height";
        BlockState old = level.getBlockState(pos);
        VoxelNodeBlock block = ElnRegistry.VOXEL_NODE_BLOCK.get();
        if (old.getBlock() instanceof VoxelNodeBlock) {
            if (!(level.getBlockEntity(pos) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode node)) return "no node here";
            return node.addPart(part);
        }
        boolean mimic = Mimic.allowed(old);   // (a stair, fence, slab...: the voxel block takes its place and imitates it)
        if (!mimic && !(old.isAir() || old.canBeReplaced())) return "the block is solid";
        VoxelNode node = new VoxelNode();
        node.onBlockPlacedBy(new Coordonate(pos, level), mods.eln.misc.Direction.YN, player, ItemStack.EMPTY);
        if (mimic) {
            node.host = old;
            node.elementsChanged();
        }
        String err = node.addPart(part);
        if (err != null) {
            node.host = null;
            node.onBreakBlock();
            return err;
        }
        // (refused by the world, by another mod say. The node must not stay without its block, its pipe's port coupled
        // to the tank or pipe beside it. The part comes out first, without drops: nobody has paid for it yet, and a
        // node breaking drops its parts)
        if (!level.setBlock(pos, mimic ? VoxelNodeBlock.forHost(old) : block.stateFor(level, pos), 3)) {
            node.removePart(node.parts.indexOf(part), false);
            node.host = null;
            node.onBreakBlock();
            return "the block can't be placed here";
        }
        return null;
    }
}
