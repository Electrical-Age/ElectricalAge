package mods.eln.robotics.bogie;

import io.netty.buffer.ByteBuf;
import mods.eln.Eln;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.bogie.Protocol.State;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

import java.util.List;

/**
 * Server -> client: what a robot's open screen (RobotMenu, by its container id) shows. free: an address nothing on its bus
 * has (0: none left, or no bus to ask); others: how many more devices there have the robot's own; refused: how the screen's
 * last order was turned down (OK: it wasn't); mast: how far out, -1: it has none; saw: it has one.
 */
public record RobotStatusPayload(int containerId, int address, int free, int others, boolean onBus, State state, Result fault, Result refused, int mast, boolean saw,
                                 BlockPos at, Direction facing, float supply, String here, List<String> stations) implements CustomPacketPayload {
    public static final Type<RobotStatusPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Eln.MODID, "robot_status"));
    private static final StreamCodec<ByteBuf, List<String>> NAMES = ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list());
    public static final StreamCodec<FriendlyByteBuf, RobotStatusPayload> CODEC = StreamCodec.ofMember(RobotStatusPayload::write, RobotStatusPayload::read);

    void write(FriendlyByteBuf b) {
        b.writeContainerId(containerId);
        b.writeByte(address);
        b.writeByte(free);
        b.writeVarInt(others);
        b.writeBoolean(onBus);
        b.writeEnum(state);
        b.writeEnum(fault);
        b.writeEnum(refused);
        b.writeByte(mast);
        b.writeBoolean(saw);
        b.writeBlockPos(at);
        b.writeEnum(facing);
        b.writeFloat(supply);
        b.writeUtf(here);
        NAMES.encode(b, stations);
    }

    static RobotStatusPayload read(FriendlyByteBuf b) {
        return new RobotStatusPayload(b.readContainerId(), b.readUnsignedByte(), b.readUnsignedByte(), b.readVarInt(), b.readBoolean(), b.readEnum(State.class),
            b.readEnum(Result.class), b.readEnum(Result.class), b.readByte(), b.readBoolean(), b.readBlockPos(), b.readEnum(Direction.class), b.readFloat(), b.readUtf(), NAMES.decode(b));
    }

    @Override
    public Type<RobotStatusPayload> type() {
        return TYPE;
    }

    /** On the client's thread. */
    public static void handle(RobotStatusPayload p, Player player) {
        if (player.containerMenu instanceof RobotMenu m && m.containerId == p.containerId) m.status = p;
    }
}
