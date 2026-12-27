package mods.eln.robotics.bogie;

import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.node.BuildRights;
import mods.eln.robotics.Robotics;
import mods.eln.robotics.rail.RailGraphData;
import mods.eln.robotics.rail.RobotRailBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.gameevent.GameEvent;

import java.util.List;

/** Puts a robot on the Robot Rail it is used on, facing away from the player. */
public class RobotBogieItem extends Item {
    public RobotBogieItem(Properties p) {
        super(p);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        BlockPos rail = ctx.getClickedPos();
        Player player = ctx.getPlayer();
        if (!(ctx.getLevel().getBlockState(rail).getBlock() instanceof RobotRailBlock)) {
            if (ctx.getLevel().isClientSide() && player != null) player.sendOverlayMessage(Component.literal(I18N.tr("A robot goes on a Robot Rail")));
            return InteractionResult.FAIL;
        }
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (!BuildRights.ask(player, level, rail, Direction.fromEnumFacing(ctx.getClickedFace()).getInverse(), ctx.getItemInHand())) return InteractionResult.FAIL;
        RobotBogie r = Robotics.ROBOT_BOGIE.get().create(level, EntitySpawnReason.SPAWN_ITEM_USE);
        if (r == null) return InteractionResult.FAIL;
        if (RailGraphData.get(level).blocker(level, r.getUUID(), List.of(rail)) != null) {
            if (player != null) player.sendOverlayMessage(Component.literal(I18N.tr("Another robot is there")));
            return InteractionResult.FAIL;
        }
        r.standOn(rail, ctx.getHorizontalDirection());
        r.setCustomName(ctx.getItemInHand().get(DataComponents.CUSTOM_NAME));
        if (player != null) r.setOwner(player.getUUID());
        level.addFreshEntity(r);
        level.gameEvent(player, GameEvent.ENTITY_PLACE, rail);
        ctx.getItemInHand().consume(1, player);
        return InteractionResult.SUCCESS;
    }
}
