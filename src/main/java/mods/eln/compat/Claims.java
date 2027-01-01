package mods.eln.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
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
import java.util.UUID;

/** Open Parties and Claims, asked directly (it isn't on EA's compile path) about what it doesn't see where it counts: a click, a machine's fire. */
public final class Claims {
    private Claims() {
    }

    private record Api(MethodHandle get, MethodHandle protection, MethodHandle interaction) {
    }

    /** The claims, one's owner, its settings, and the two of them its rule for fire's spread reads. */
    private record FireApi(MethodHandle server, MethodHandle claims, MethodHandle at, MethodHandle owner, MethodHandle protection, MethodHandle config, MethodHandle setting,
                           Object guarded, Object spreads) {
    }

    private static boolean looked, lookedFire, fireSaid;
    private static @Nullable FireApi fire;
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

    private static @Nullable FireApi fireApi() {
        if (lookedFire) return fire;
        lookedFire = true;
        try {
            var lookup = MethodHandles.publicLookup();
            String config = "xaero.pac.common.server.player.config.api.v2.";
            Class<?> server = Class.forName("xaero.pac.common.server.api.OpenPACServerAPI"), claims = Class.forName("xaero.pac.common.server.claims.api.IServerClaimsManagerAPI"),
                claim = Class.forName("xaero.pac.common.claims.player.api.IPlayerChunkClaimAPI"), protection = Class.forName("xaero.pac.common.server.claims.protection.api.IChunkProtectionAPI"),
                settings = Class.forName(config + "IPlayerConfigAPI"), option = Class.forName(config + "IPlayerConfigOptionSpecAPI"), options = Class.forName(config + "PlayerConfigOptions");
            fire = new FireApi(lookup.findStatic(server, "get", MethodType.methodType(server, MinecraftServer.class)),
                lookup.findVirtual(server, "getServerClaimsManager", MethodType.methodType(claims)),
                lookup.findVirtual(claims, "get", MethodType.methodType(claim, Identifier.class, BlockPos.class)),
                lookup.findVirtual(claim, "getPlayerId", MethodType.methodType(UUID.class)),
                lookup.findVirtual(server, "getChunkProtection", MethodType.methodType(protection)),
                lookup.findVirtual(protection, "getConfig", MethodType.methodType(settings, claim, Identifier.class)),
                lookup.findVirtual(settings, "getEffective", MethodType.methodType(Object.class, option)),
                options.getField("PROTECT_CLAIMED_CHUNKS").get(null), options.getField("CLAIM_EXCEPTION_FIRE_SPREAD").get(null));
        } catch (ReflectiveOperationException e) {
            LogUtils.getLogger().error("Open Parties and Claims has changed: machines' accidents set no fire", e);
        }
        return fire;
    }

    /**
     * Does the claim at pos keep out a fire that a machine at from sets there? Not one in the same player's claim (Baughn
     * 2027-01-01: an accident burns in the claim the machine stands in); elsewhere, if that claim doesn't let fire spread.
     * (Not by FireBlock's odds, as FuelBlock asks: an oil fire stands on bare stone, where those are 0.) If the mod can't
     * be asked, yes.
     */
    public static boolean keepsFireOut(ServerLevel l, BlockPos pos, BlockPos from) {
        if (!ModList.get().isLoaded("openpartiesandclaims")) return false;
        FireApi a = fireApi();
        if (a == null) return true;
        if (sameClaim(l, pos, from)) return false;
        try {
            Object server = a.server.invoke(l.getServer());
            Identifier dim = l.dimension().identifier();
            Object settings = a.config.invoke(a.protection.invoke(server), a.at.invoke(a.claims.invoke(server), dim, pos), dim);
            return (Boolean) a.setting.invoke(settings, a.guarded) && !(Boolean) a.setting.invoke(settings, a.spreads);
        } catch (Throwable e) {
            fireFailed(e);
            return true;
        }
    }

    /** Are both in claims of one player's? */
    public static boolean sameClaim(ServerLevel l, BlockPos p, BlockPos q) {
        FireApi a = ModList.get().isLoaded("openpartiesandclaims") ? fireApi() : null;
        if (a == null) return false;
        try {
            Object claims = a.claims.invoke(a.server.invoke(l.getServer()));
            Identifier dim = l.dimension().identifier();
            Object one = a.at.invoke(claims, dim, p), other = a.at.invoke(claims, dim, q);
            return one != null && other != null && a.owner.invoke(one).equals(a.owner.invoke(other));
        } catch (Throwable e) {
            fireFailed(e);
            return false;
        }
    }

    /** (said once: a burning jet asks for every block of it) */
    private static void fireFailed(Throwable e) {
        if (!fireSaid) LogUtils.getLogger().error("Open Parties and Claims didn't answer about a fire", e);
        fireSaid = true;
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
