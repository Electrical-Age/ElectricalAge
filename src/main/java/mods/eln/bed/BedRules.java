package mods.eln.bed;

import mods.eln.Eln;
import mods.eln.compat.Claims;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Who may use the blocks on a trailer, when, and what may be put there. Asked on the server, before a click on one does anything. */
public final class BedRules {
    private BedRules() {
    }

    /** What isn't used on a trailer: what would act on the far-off plot instead of the place where the trailer stands. */
    public static final TagKey<Item> NOT_ON_TRAILERS = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(Eln.MODID, "not_on_trailers"));

    public static Component no(String why) {
        return Component.translatable("message.eln.trailer." + why);
    }

    /** Why this player may not use a trailer that stands here, or null: they may. Its owner may anywhere. */
    public static @Nullable Component keepsOut(ServerPlayer p, java.util.@Nullable UUID owner, BlockPos at, ItemStack held, InteractionHand hand, Direction side, boolean breaking) {
        if (p.getUUID().equals(owner)) return null;
        ServerLevel l = p.level();
        return l.getServer().isUnderSpawnProtection(l, at, p) || !l.mayInteract(p, at) || Claims.forbids(p, hand, held, l, at, side, breaking) ? no("claimed") : null;
    }

    /** This player's click on this block of a plot has opened a screen: it closes with the deck. */
    public static void opened(ServerPlayer p, BlockPos pos) {
        Bed b = Beds.at(p.level(), pos.getX() >> 4, pos.getZ() >> 4);
        if (b != null) b.screens.put(p.getUUID(), p.containerMenu);
    }

    /** May this side of a plot's block be clicked at all: the load's, the top of the floor under it, the socket's but its far one? (A block put beyond is out of sight for good.) */
    private static boolean clickable(BlockPos pos, Direction side) {
        BlockPos o = pos.subtract(PlotGrid.anchor(PlotGrid.plotOf(pos.getX() >> 4, pos.getZ() >> 4)));
        return PlotGrid.inRoom(pos) || o.getY() == 0 && PlotGrid.inFloor(o) && side != Direction.DOWN
            || pos.equals(mods.eln.trailer.HeadboardSocket.at(PlotGrid.plotOf(pos.getX() >> 4, pos.getZ() >> 4))) && side != Direction.SOUTH;
    }

    /** Why this player may not click this block of a plot, or null: they may (with this in hand; breaking it, or using it). */
    public static @Nullable Component refuses(ServerPlayer p, BlockPos pos, ItemStack held, InteractionHand hand, Direction side, boolean breaking) {
        ServerLevel l = p.level();
        Bed b = Beds.at(l, pos.getX() >> 4, pos.getZ() >> 4);
        if (b == null) return no("gone");
        if (!b.isOpen()) return no(l.getEntity(b.getUniqueId()) instanceof BedCarrier c ? c.shut() : "gone");
        if (breaking ? !PlotGrid.inRoom(pos) : !clickable(pos, side)) return no("part");
        // as if the block stood where the trailer does
        Component out = keepsOut(p, b.owner, BedCompanion.place(l, pos), held, hand, side, breaking);
        if (out != null) return out;
        if (!breaking && held.is(NOT_ON_TRAILERS)) return no("not_here");
        return null;
    }
}
