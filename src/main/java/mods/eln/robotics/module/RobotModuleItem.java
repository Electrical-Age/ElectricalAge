package mods.eln.robotics.module;

import mods.eln.i18n.I18N;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;

import java.util.function.Consumer;

/** A module in hand. Used on a robot, that puts it on (RobotBogie.use). */
public class RobotModuleItem extends Item {
    public final ModuleType type;

    public RobotModuleItem(ModuleType type, Properties p) {
        super(p);
        this.type = type;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (ctx.getLevel().isClientSide() && ctx.getPlayer() != null) ctx.getPlayer().sendOverlayMessage(Component.literal(I18N.tr("Place on a robot")));
        return InteractionResult.FAIL;
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext context, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        out.accept(Component.literal(switch (type) {
            case FRAME -> I18N.tr("Bolts onto a robot to mount other modules");
            case CRATE -> I18N.tr("Bolts onto a robot and carries 27 stacks");
            case MAST -> I18N.tr("Bolts onto a robot and extends one module up to 16 blocks");
            case SAW -> I18N.tr("Bolts onto a robot and fells trees");
        }).withStyle(ChatFormatting.GRAY));
    }
}
