package mods.eln.oil;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/**
 * A Tank Minecart as an item: placed on a rail as any minecart is (MinecartItem). Its tooltip is a tank vehicle's
 * (TankDescriptor.vehicleTooltip); only a command gives it contents: a broken cart drops a minecart and its tank.
 */
public class TankCartItem extends MinecartItem {
    final boolean alloy;

    public TankCartItem(EntityType<? extends AbstractMinecart> type, boolean alloy, Item.Properties p) {
        super(type, p);
        this.alloy = alloy;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        TankDescriptor t = TankDescriptor.tier(alloy);
        t.vehicleTooltip(stack.get(mods.eln.registry.ElnRegistry.TANK_CONTENTS.get()), t.volume, out);
    }
}
