package mods.eln.robotics.bogie;

import mods.eln.i18n.I18N;
import mods.eln.robotics.rail.RobotRailBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * The handheld controls (Baughn 2026-12-27): sneak-used on a robot it is that robot's; used, it opens the robot's screen from
 * as far as RobotMenu.PENDANT_RANGE; used on a rail, it names the station there. It keeps the robot's id, name and last place.
 */
public class RobotPendantItem extends Item {
    private static final String ROBOT = "robot", NAME = "name", PLACE = "place";

    public RobotPendantItem(Properties p) {
        super(p.stacksTo(1));
    }

    private static CompoundTag data(ItemStack s) {
        return s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    /** The robot it is bound to, or null. */
    public static @Nullable UUID robot(ItemStack s) {
        return s.getItem() instanceof RobotPendantItem ? data(s).read(ROBOT, UUIDUtil.CODEC).orElse(null) : null;
    }

    static void bind(ItemStack s, RobotBogie r) {
        CustomData.update(DataComponents.CUSTOM_DATA, s, t -> {
            t.store(ROBOT, UUIDUtil.CODEC, r.getUUID());
            t.putString(NAME, r.getDisplayName().getString());
            t.store(PLACE, BlockPos.CODEC, r.rail());
        });
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (!(ctx.getLevel().getBlockState(ctx.getClickedPos()).getBlock() instanceof RobotRailBlock)) return InteractionResult.PASS;
        if (ctx.getPlayer() instanceof ServerPlayer p) StationPayload.ask(p, ctx.getClickedPos());
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        ItemStack s = p.getItemInHand(hand);
        UUID id = robot(s);
        String no = null;
        if (id == null) no = I18N.tr("Sneak-right-click a robot to bind this to it");
        else if (!(p.level().getEntity(id) instanceof RobotBogie r)) no = I18N.tr("No signal: last at %1$", place(s));
        else if (p.distanceToSqr(r) >= RobotMenu.PENDANT_RANGE * RobotMenu.PENDANT_RANGE) no = I18N.tr("Out of range: at %1$", r.rail().toShortString());
        else {
            bind(s, r);   // (its name and place now)
            RobotMenu.open(p, r, true);
        }
        if (no != null) p.sendOverlayMessage(Component.literal(no));
        return no == null ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    private static String place(ItemStack s) {
        return data(s).read(PLACE, BlockPos.CODEC).map(BlockPos::toShortString).orElse("?");
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext context, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        out.accept(Component.literal(robot(s) == null ? I18N.tr("Not bound to a robot") : I18N.tr("%1$, last at %2$", data(s).getStringOr(NAME, ""), place(s)))
            .withStyle(ChatFormatting.GRAY));
        out.accept(mods.eln.client.ItemTooltips.hintLine(I18N.tr("Sneak-right-click a robot: bind | Right-click: its controls | Right-click a rail: name a station")));
    }
}
