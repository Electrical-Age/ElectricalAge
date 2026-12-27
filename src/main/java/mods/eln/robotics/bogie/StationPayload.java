package mods.eln.robotics.bogie;

import mods.eln.Eln;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.network.ElnNet;
import mods.eln.node.BuildRights;
import mods.eln.robotics.rail.RailGraph;
import mods.eln.robotics.rail.RailGraphData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.function.Consumer;

/**
 * The name of the station on a rail (empty: it is none). Server -> client: its pendant was used on that rail, so ask the
 * player for the name; client -> server: what they entered.
 */
public record StationPayload(BlockPos rail, String name) implements CustomPacketPayload {
    public static final Type<StationPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Eln.MODID, "robot_station"));
    public static final StreamCodec<FriendlyByteBuf, StationPayload> CODEC = StreamCodec.ofMember(
        (p, b) -> b.writeBlockPos(p.rail).writeUtf(p.name, RailGraph.MAX_STATION), b -> new StationPayload(b.readBlockPos(), b.readUtf(RailGraph.MAX_STATION)));
    /** Client: ask the player (set by the client's setup). */
    public static Consumer<StationPayload> ask = p -> {
    };

    @Override
    public Type<StationPayload> type() {
        return TYPE;
    }

    /** Server: ask this player what the station on that rail is called. */
    static void ask(ServerPlayer p, BlockPos rail) {
        RailGraph.Cell c = RailGraphData.get(p.level()).look(p.level(), rail);
        if (c != null) ElnNet.sendToPlayer(p, new StationPayload(rail, c.station() == null ? "" : c.station()));
    }

    /** Server: name it, or not: the player must hold a pendant within reach of the rail, and may build there. */
    public static boolean name(ServerPlayer p, StationPayload s) {
        ItemStack held = null;
        for (InteractionHand h : InteractionHand.values()) if (p.getItemInHand(h).getItem() instanceof RobotPendantItem) held = p.getItemInHand(h);
        ServerLevel l = p.level();
        if (held == null || !l.isLoaded(s.rail) || !p.isWithinBlockInteractionRange(s.rail, 4)) return false;
        if (!s.name.isEmpty() && !RailGraph.validStation(s.name)) return false;
        if (!BuildRights.ask(p, l, s.rail, Direction.YN, held)) return false;
        RailGraphData data = RailGraphData.get(l);
        if (data.look(l, s.rail) == null) return false;
        if (data.setStation(s.rail, s.name.isEmpty() ? null : s.name))
            p.sendOverlayMessage(Component.literal(s.name.isEmpty() ? I18N.tr("No longer a station") : I18N.tr("Station: %1$", s.name)));
        return true;
    }
}
