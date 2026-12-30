package mods.eln.quadbike;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/** A quad bike module that only has to be there (the crafting table, the second seat): its tooltip says what it adds. */
public class ModuleItem extends Item implements VehicleModule {
    private final Place place;

    public ModuleItem(Item.Properties p, Place place) {
        super(p);
        this.place = place;
    }

    @Override
    public Place place() {
        return place;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        out.accept(Component.translatable("item.eln.quad_bike_module.tooltip").withStyle(ChatFormatting.GRAY));
        out.accept(Component.translatable(getDescriptionId() + ".tooltip").withStyle(ChatFormatting.GRAY));
    }
}
