package mods.eln.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.jspecify.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Open Parties and Claims, asked directly (it isn't on EA's compile path) about a click it doesn't see where it counts. */
public final class Claims {
    private Claims() {
    }

    private record Api(MethodHandle get, MethodHandle protection, MethodHandle interaction) {
    }

    private static boolean looked;
    private static @Nullable Api api;

    private static @Nullable Api api() {
        if (looked) return api;
        looked = true;
        try {
            var lookup = MethodHandles.publicLookup();
            Class<?> server = Class.forName("xaero.pac.common.server.api.OpenPACServerAPI"), protection = Class.forName("xaero.pac.common.server.claims.protection.api.IChunkProtectionAPI");
            api = new Api(lookup.findStatic(server, "get", MethodType.methodType(server, MinecraftServer.class)),
                lookup.findVirtual(server, "getChunkProtection", MethodType.methodType(protection)),
                lookup.findVirtual(protection, "onBlockInteraction", MethodType.methodType(boolean.class, Entity.class, InteractionHand.class, ItemStack.class, ServerLevel.class,
                    BlockPos.class, Direction.class, boolean.class, boolean.class)));
        } catch (ReflectiveOperationException e) {
            LogUtils.getLogger().error("Open Parties and Claims has changed: only their owners may use trailers", e);
        }
        return api;
    }

    /** Does the claim at pos keep this player from using (or breaking) a block there? If the mod can't be asked, yes. */
    public static boolean forbids(ServerPlayer p, InteractionHand hand, ItemStack held, ServerLevel l, BlockPos pos, Direction side, boolean breaking) {
        if (!ModList.get().isLoaded("openpartiesandclaims")) return false;
        Api a = api();
        if (a == null) return true;
        try {
            return (boolean) a.interaction.invoke(a.protection.invoke(a.get.invoke(l.getServer())), (Entity) p, hand, held, l, pos, side, breaking, false);
        } catch (Throwable e) {
            LogUtils.getLogger().error("Open Parties and Claims didn't answer", e);
            return true;
        }
    }
}
