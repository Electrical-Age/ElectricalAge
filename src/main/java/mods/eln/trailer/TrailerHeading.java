package mods.eln.trailer;

import mods.eln.Eln;
import mods.eln.quadbike.QuadBike;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** Client -> server: the driver of a quad bike has steered its trailer to this heading (degrees); Trailer checks it against the bike's own moves. */
public record TrailerHeading(float yaw) implements CustomPacketPayload {
    public static final Type<TrailerHeading> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Eln.MODID, "trailer_heading"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TrailerHeading> CODEC = ByteBufCodecs.FLOAT.<RegistryFriendlyByteBuf>cast().map(TrailerHeading::new, TrailerHeading::yaw);

    @Override
    public Type<TrailerHeading> type() {
        return TYPE;
    }

    /** Only from who drives the bike. */
    public void handle(ServerPlayer p) {
        if (p.getVehicle() instanceof QuadBike q && q.getControllingPassenger() == p && q.trailer() instanceof Trailer t) t.headed(yaw);
    }
}
