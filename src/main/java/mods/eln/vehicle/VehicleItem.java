package mods.eln.vehicle;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A ridden vehicle as an item: used on a block, the vehicle stands there facing the way you face, with the paint it
 * had when it was picked up, and you as its owner. Its tooltip is one grey line (the bike's "Not a motorcycle").
 */
public class VehicleItem extends Item {
    final Supplier<? extends EntityType<? extends RiddenVehicle>> type;
    final String tooltipKey;

    public VehicleItem(Item.Properties p, Supplier<? extends EntityType<? extends RiddenVehicle>> type, String tooltipKey) {
        super(p);
        this.type = type;
        this.tooltipKey = tooltipKey;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        BlockPos pos = ctx.getClickedPos();
        double y = ctx.getClickedFace() == Direction.UP ? ctx.getClickLocation().y : pos.relative(ctx.getClickedFace()).getY();
        BlockPos at = ctx.getClickedFace() == Direction.UP ? pos : pos.relative(ctx.getClickedFace());
        RiddenVehicle v = type.get().create(level, EntitySpawnReason.SPAWN_ITEM_USE);
        if (v == null) return InteractionResult.FAIL;
        float yaw = ctx.getPlayer() != null ? ctx.getPlayer().getYRot() : ctx.getHorizontalDirection().toYRot();
        v.snapTo(at.getX() + 0.5, y, at.getZ() + 0.5, yaw, 0);
        if (!level.noCollision(v, v.getBoundingBox())) return InteractionResult.FAIL;
        v.setCustomName(ctx.getItemInHand().get(net.minecraft.core.component.DataComponents.CUSTOM_NAME));
        v.setColors(RiddenVehicle.paintOf(ctx.getItemInHand()));   // (its paint, from when it was picked up)
        if (ctx.getPlayer() != null) v.setOwner(ctx.getPlayer().getUUID());
        level.addFreshEntity(v);
        level.gameEvent(ctx.getPlayer(), net.minecraft.world.level.gameevent.GameEvent.ENTITY_PLACE, at);
        if (ctx.getPlayer() == null || !ctx.getPlayer().getAbilities().instabuild) ctx.getItemInHand().shrink(1);
        return InteractionResult.SUCCESS;
    }

    /** Baughn: "Not a motorcycle" (the terrain bike: "Still not a motorcycle"). */
    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        out.accept(Component.translatable(tooltipKey).withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
