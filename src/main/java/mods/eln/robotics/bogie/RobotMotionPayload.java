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
 * it, and every few ticks while it moves: the motion, and what its clock says now (MotionFollower; there is no vanilla
 * position sync).
 */
public record RobotMotionPayload(int entityId, RobotMotion motion, long now) implements CustomPacketPayload {
    public static final Type<RobotMotionPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Eln.MODID, "robot_motion"));
    public static final StreamCodec<FriendlyByteBuf, RobotMotionPayload> CODEC = StreamCodec.ofMember(RobotMotionPayload::write, RobotMotionPayload::read);

    /** Robot entityId's, at tick now of its clock. */
    public static RobotMotionPayload of(int entityId, RobotMotion m, long now) {
        return new RobotMotionPayload(entityId, m, now);
    }

    void write(FriendlyByteBuf b) {
        Segment s = motion.segment();
        b.writeVarInt(entityId);
        b.writeBlockPos(motion.from());
        b.writeByte(motion.facing().get3DDataValue() | motion.way().get3DDataValue() << 4);
        b.writeByte(motion.kind().ordinal());
        b.writeByte(motion.quarters());
        b.writeByte(motion.mast());
        for (double d : new double[]{s.from(), s.v0(), s.to(), s.vmax(), s.accel()}) b.writeDouble(d);
        b.writeVarLong(s.startTick());
        b.writeVarLong(now);
    }

    static RobotMotionPayload read(FriendlyByteBuf b) {
        int id = b.readVarInt();
        var from = b.readBlockPos();
        int ways = b.readByte();
        var kind = RobotMotion.Kind.byId(b.readByte());
        int quarters = b.readByte(), mast = b.readByte();
        double from0 = b.readDouble(), v0 = b.readDouble(), to = b.readDouble(), vmax = b.readDouble(), accel = b.readDouble();
        Segment s = new Segment(b.readVarLong(), from0, v0, to, vmax, accel);
        return new RobotMotionPayload(id, new RobotMotion(from, Direction.from3DDataValue(ways & 7), kind, Direction.from3DDataValue(ways >> 4 & 7), quarters, s, mast), b.readVarLong());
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
