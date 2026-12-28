package mods.eln.robotics.module;

import mods.eln.Eln;
import mods.eln.robotics.bogie.RobotBogie;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> client: what is on a robot, to everyone tracking it when that changes and to a player who starts tracking it.
 * With each module goes the id of its part on the server, which a click on it names.
 */
public record RobotModulesPayload(int entityId, List<Entry> modules) implements CustomPacketPayload {
    public record Entry(Vec3i at, ModuleType type, Direction facing, int partId) {
    }

    public static final Type<RobotModulesPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Eln.MODID, "robot_modules"));
    public static final StreamCodec<FriendlyByteBuf, RobotModulesPayload> CODEC = StreamCodec.ofMember(RobotModulesPayload::write, RobotModulesPayload::read);

    void write(FriendlyByteBuf b) {
        b.writeVarInt(entityId);
        b.writeByte(modules.size());
        for (Entry e : modules) {
            b.writeByte(e.at.getX());
            b.writeByte(e.at.getY());
            b.writeByte(e.at.getZ());
            b.writeByte(e.type.ordinal());
            b.writeByte(e.facing.get3DDataValue());
            b.writeVarInt(e.partId);
        }
    }

    static RobotModulesPayload read(FriendlyByteBuf b) {
        int id = b.readVarInt(), n = b.readByte();
        List<Entry> l = new ArrayList<>();
        for (int i = 0; i < n; i++)
            l.add(new Entry(new Vec3i(b.readByte(), b.readByte(), b.readByte()), ModuleType.byId(b.readByte()), Direction.from3DDataValue(b.readByte()), b.readVarInt()));
        return new RobotModulesPayload(id, l);
    }

    @Override
    public Type<RobotModulesPayload> type() {
        return TYPE;
    }

    /** On the client's thread. */
    public static void handle(RobotModulesPayload p, net.minecraft.world.level.Level level) {
        if (level.getEntity(p.entityId) instanceof RobotBogie r) r.follow(p);
    }

    /** The robot's modules as they are told. */
    public static RobotModules modules(RobotModulesPayload p) {
        RobotModules out = new RobotModules();
        for (Entry e : p.modules) out.add(new RobotModule(e.at, e.type, e.facing));
        return out;
    }
}
