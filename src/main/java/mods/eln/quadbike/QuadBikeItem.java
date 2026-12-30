package mods.eln.quadbike;

import mods.eln.registry.ElnRegistry;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.vehicle.VehicleItem;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/** The quad bike as an item: its tooltip also lists the fuel and the modules it was picked up with (QuadBikeLoad). */
public class QuadBikeItem extends VehicleItem {
    public QuadBikeItem(Item.Properties p) {
        super(p, ElnRegistry.QUAD_BIKE_ENTITY, "item.eln.quad_bike.tooltip");
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        super.appendHoverText(stack, context, display, out, flag);
        QuadBikeLoad load = stack.get(ElnRegistry.QUAD_BIKE_LOAD.get());
        if (load == null) return;
        if (load.fuelMb() > 0)
            out.accept(Component.translatable("item.eln.quad_bike.fuel", EaUnits.tank(load.fuelMb(), QuadBikePhysics.TANK_MB)).withStyle(ChatFormatting.GRAY));
        load.modules().itemCopies().filter(s -> !s.isEmpty())
            .forEach(s -> out.accept(Component.literal("+ ").append(s.getHoverName()).withStyle(ChatFormatting.GRAY)));
    }
}
