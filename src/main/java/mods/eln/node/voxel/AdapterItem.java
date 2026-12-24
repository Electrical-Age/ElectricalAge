package mods.eln.node.voxel;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * A pipe adapter: right-click the face of another mod's pipe or tank (or any block but a burst pipe): it goes in the block in front,
 * its flange against that face, with a stub of pipe (iron, half a block from a pipe kit the player carries) to the block's
 * middle, where routes can join it.
 */
public class AdapterItem extends Item implements PipeTool {
    public AdapterItem(Properties p) {
        super(p);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        var level = ctx.getLevel();
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        var face = ctx.getClickedFace();
        var pos = ctx.getClickedPos().relative(face);
        int toward = face.getOpposite().get3DDataValue();   // (the flange faces the block clicked)
        var player = ctx.getPlayer();
        // (the stub is real pipe, and drops as pipe when broken: it is taken from a kit the player carries, as a valve's
        // stub on a flange is (FlangeStub.lay). Baughn 2026-12-17: a free stub, mined and the adapter broken and
        // placed again, made pipe from nothing)
        PipePart stub = new PipePart(0, AdapterPart.stub(toward));
        boolean free = player != null && player.isCreative();
        KitSupply kit = free ? null : KitSupply.pipeCarried(player, stub.spec, stub.length());
        // (not onto a burst pipe, clicked or in the way of its stub, as no fitting goes on one: VoxelNode.BURST_THERE)
        boolean burst = level.getBlockEntity(ctx.getClickedPos()) instanceof VoxelNodeEntity c && c.getNode() instanceof VoxelNode on
            && on.burstOn(VoxelNode.eyeOf(player), ctx.getClickLocation(), face.get3DDataValue())
            || level.getBlockEntity(pos) instanceof VoxelNodeEntity c2 && c2.getNode() instanceof VoxelNode in && VoxelNode.burstAt(in.parts, 8, 8, 8);
        String err = burst ? mods.eln.i18n.I18N.tr(VoxelNode.BURST_THERE) : !free && kit == null
            ? mods.eln.i18n.I18N.tr("needs half a block of %1$ pipe in a pipe kit or Toolbag you carry", PipePart.TIER_NAME[0])
            : Laying.place(level, pos, stub, player);
        if (err == null && level.getBlockEntity(pos) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n) {
            err = n.addPart(new AdapterPart(toward));
            if (err != null) Laying.takeBack(level, pos, stub);
        }
        if (err != null) {
            if (player != null) player.sendOverlayMessage(Component.literal(mods.eln.i18n.I18N.tr("Can't fit adapter: %1$", err)));
            return InteractionResult.FAIL;
        }
        if (kit != null) kit.take(stub.length());
        if (!free) ctx.getItemInHand().shrink(1);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
                                java.util.function.Consumer<Component> out, net.minecraft.world.item.TooltipFlag flag) {
        out.accept(Component.literal(mods.eln.i18n.I18N.tr("Connects pipes to other mods' tanks and pipes")).withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
