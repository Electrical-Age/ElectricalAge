package mods.eln.robotics.rail;

import mods.eln.client.ItemTooltips;
import mods.eln.i18n.I18N;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.block.Block;

import java.util.function.Consumer;

/** The Rail Dock in hand: what it does, and how to set it. */
public class RailDockItem extends BlockItem {
    public RailDockItem(Block block, Properties p) {
        super(block, p);
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext context, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        out.accept(Component.literal(I18N.tr("Loads or unloads robots parked on the Robot Rail it faces.")).withStyle(ChatFormatting.GRAY));
        out.accept(Component.literal(I18N.tr("Connects to chests, hoppers, or machines on its other sides.")).withStyle(ChatFormatting.GRAY));
        out.accept(ItemTooltips.hintLine(I18N.tr("Empty hand: switch mode | Wrench: turn")));
    }
}
