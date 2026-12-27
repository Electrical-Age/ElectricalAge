package mods.eln.robotics.bogie;

import mods.eln.Eln;
import mods.eln.robotics.motion.RobotMotion;
import mods.eln.robotics.motion.Segment;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server -> client: how a robot moves. Sent to everyone tracking it when that changes, and to a player who starts tracking
 * it. The motion starts at tick 0 here, with the ticks of it already gone: the client counts on from there by its own
 * clock (there is no vanilla position sync).
 */
public record RobotMotionPayload(int entityId, RobotMotion motion, long elapsed) implements CustomPacketPayload {
    public static final Type<RobotMotionPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Eln.MODID, "robot_motion"));
    public static final StreamCodec<FriendlyByteBuf, RobotMotionPayload> CODEC = StreamCodec.ofMember(RobotMotionPayload::write, RobotMotionPayload::read);

    /** Robot entityId's, at tick now of its clock. */
    public static RobotMotionPayload of(int entityId, RobotMotion m, long now) {
        Segment s = m.segment();
        return new RobotMotionPayload(entityId, m.with(new Segment(0, s.from(), s.v0(), s.to(), s.vmax(), s.accel())), Math.max(0, now - s.startTick()));
    }

    void write(FriendlyByteBuf b) {
        Segment s = motion.segment();
        b.writeVarInt(entityId);
        b.writeBlockPos(motion.from());
        b.writeByte(motion.facing().get3DDataValue() | motion.way().get3DDataValue() << 4);
        b.writeByte(motion.kind().ordinal());
        b.writeByte(motion.quarters());
        for (double d : new double[]{s.from(), s.v0(), s.to(), s.vmax(), s.accel()}) b.writeDouble(d);
        b.writeVarLong(elapsed);
    }

    static RobotMotionPayload read(FriendlyByteBuf b) {
        int id = b.readVarInt();
        var from = b.readBlockPos();
        int ways = b.readByte();
        var kind = RobotMotion.Kind.values()[Math.floorMod(b.readByte(), 3)];
        int quarters = b.readByte();
        Segment s = new Segment(0, b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble());
        return new RobotMotionPayload(id, new RobotMotion(from, Direction.from3DDataValue(ways & 7), kind, Direction.from3DDataValue(ways >> 4 & 7), quarters, s), b.readVarLong());
    }

    @Override
    public Type<RobotMotionPayload> type() {
        return TYPE;
    }

    /** On the client's thread. */
    public static void handle(RobotMotionPayload p, net.minecraft.world.level.Level level) {
        if (level.getEntity(p.entityId) instanceof RobotBogie r) r.follow(p);
    }
}
