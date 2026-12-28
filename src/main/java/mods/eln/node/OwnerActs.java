package mods.eln.node;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * What a machine does to the world for somebody (its owner, or who told it to): asked for as that player's own act, by a
 * stand-in with their id, so claims and spawn protection answer as they would to them, there or not.
 */
public final class OwnerActs {
    private OwnerActs() {
    }

    private static FakePlayer standIn(ServerLevel l, UUID who, BlockPos at, ItemStack tool) {
        ServerPlayer real = l.getServer().getPlayerList().getPlayer(who);
        FakePlayer p = FakePlayerFactory.get(l, new GameProfile(who, real == null ? "machine" : real.getGameProfile().name()));
        p.setPos(Vec3.atBottomCenterOf(at));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        return p;
    }

    /** Break this block for them, with this tool; what it drops is the caller's. Null: they may not. */
    public static @Nullable List<ItemStack> breakBlock(ServerLevel l, UUID who, BlockPos pos, ItemStack tool) {
        BlockState s = l.getBlockState(pos);
        FakePlayer p = standIn(l, who, pos, tool);
        try {
            if (!l.mayInteract(p, pos) || CommonHooks.fireBlockBreak(l, GameType.SURVIVAL, p, pos, s).isCanceled()) return null;
            List<ItemStack> drops = Block.getDrops(s, l, pos, l.getBlockEntity(pos), p, tool);
            return l.destroyBlock(pos, false, p) ? drops : List.of();
        } finally {
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
    }
}
