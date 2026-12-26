package mods.eln.vehicle;

import mods.eln.Eln;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server: the rider of this vehicle ran into something fast (RiddenVehicle.onCrash checks it). Its id is the bikes', who came first. */
public record VehicleCrash(int entityId) implements CustomPacketPayload {
    public static final Type<VehicleCrash> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Eln.MODID, "bike_crash"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VehicleCrash> CODEC =
        ByteBufCodecs.VAR_INT.<RegistryFriendlyByteBuf>cast().map(VehicleCrash::new, VehicleCrash::entityId);

    @Override
    public Type<VehicleCrash> type() {
        return TYPE;
    }
}
