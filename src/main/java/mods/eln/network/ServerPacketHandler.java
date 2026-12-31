package mods.eln.network;

import mods.eln.Eln;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Utils;
import mods.eln.node.NodeBase;
import mods.eln.node.NodeManager;
import net.minecraft.server.level.ServerPlayer;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;

/**
 * Server side of EA's byte protocol, client -> server (1.12 PacketHandler): GUI actions for a node
 * (packetPublishForNode: x, y, z, dimension, node uuid, then the node's own bytes), the wrench key (packetPlayerKey) and
 * the held chisel's brush (packetChiselBrush). Runs on the server thread.
 * 26.x hardening: the player must be in the node's dimension and within 16 blocks (1.12 trusted any coordinates).
 * What a device does with the values is its own check (ClientValues); a handler that throws anyway costs one log line
 * naming the player, not a stack trace per packet.
 */
public final class ServerPacketHandler {
    private ServerPacketHandler() {
    }

    static final double MAX_DISTANCE_SQ = 16 * 16;

    public static void register() {
        // (on the server thread already, as payload handlers run: at once, in order with the game packets around it; a
        // client's route must come before the click it goes with, RouteSync)
        ElnNet.serverHandler = (bytes, player) -> {
            var server = player.level().getServer();
            if (server.isSameThread()) handle(bytes, player);
            else server.execute(() -> handle(bytes, player));
        };
    }

    public static void handle(byte[] bytes, ServerPlayer player) {
        DataInputStream stream = new DataInputStream(new ByteArrayInputStream(bytes));
        try {
            byte type = stream.readByte();
            if (type == Eln.packetPlayerKey) {
                mods.eln.server.PlayerKeys.set(player, stream.readByte(), stream.readBoolean());
                return;
            }
            if (type == Eln.packetChiselBrush) {
                if (stream.available() < 2) return;   // (short: ignored quietly)
                mods.eln.node.voxel.ChiselItem.applyBrush(player, stream.readByte(), stream.readByte());
                return;
            }
            if (type == Eln.packetRouteClick) {
                mods.eln.node.voxel.RouteSync.receiveClick(player, stream);
                return;
            }
            if (type == Eln.packetToolbagChoice) {
                mods.eln.node.voxel.ToolbagItem.choice(player, stream);
                return;
            }
            if (type != Eln.packetPublishForNode) return;
            Coordonate c = new Coordonate(stream.readInt(), stream.readInt(), stream.readInt(), stream.readInt());
            NodeBase node = NodeManager.instance.getNodeFromCoordonate(c);
            if (node == null || !node.getNodeUuid().equals(stream.readUTF())) {
                Utils.println("packetForNode: no node at " + c);
                return;
            }
            if (c.world() != player.level()
                || player.distanceToSqr(c.x + 0.5, c.y + 0.5, c.z + 0.5) > MAX_DISTANCE_SQ) return;
            if (mods.eln.bed.PlotGrid.contains(c.pos()) && mods.eln.bed.BedRules.refuses(player, c.pos(), net.minecraft.world.item.ItemStack.EMPTY,
                net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.core.Direction.UP, false) != null) return;
            node.networkUnserialize(stream, player);
        } catch (IOException e) {
            e.printStackTrace();
        } catch (RuntimeException e) {
            Eln.LOG.warn("Electrical Age: a GUI packet from {} was refused: {}", player.getName().getString(), e.toString());
        }
    }
}
