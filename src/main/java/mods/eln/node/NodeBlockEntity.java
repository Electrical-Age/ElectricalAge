package mods.eln.node;

import mods.eln.Eln;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Direction;
import mods.eln.misc.Dimensions;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;

import javax.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.function.Consumer;

/**
 * The in-world anchor of a node (1.12 NodeBlockEntity). Server: finds its node in NodeManager by position; the node
 * itself is saved by ElnWorldSaves, not here. Client: receives the node's publish bytes (EA protocol) and keeps what
 * the renderer needs. Removing the block removes the node (setRemoved, except on chunk unload, where nodes stay).
 */
public abstract class NodeBlockEntity extends BlockEntity implements INodeEntity {
    public static final String DESCRIPTION_KEY = "elnDescription";

    /** Client: every loaded node block entity, refreshed once per frame (1.12 clientList, FrameTime). */
    public static final java.util.Set<NodeBlockEntity> clientList = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private byte[] pendingDescription;

    boolean redstone = false;
    int lastLight = 0xFF;
    boolean firstUnserialize = true;
    private boolean chunkUnloading = false;

    Node node = null;

    protected NodeBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    // ---- client: publish bytes ----

    @Override
    public void serverPublishUnserialize(DataInputStream stream) {
        int light = 0;
        try {
            if (firstUnserialize) {
                firstUnserialize = false;
                Utils.notifyNeighbours(level, worldPosition);
            }
            byte b = stream.readByte();
            light = b & 0xF;
            boolean newRedstone = (b & 0x10) != 0;
            if (redstone != newRedstone) {
                redstone = newRedstone;
                Utils.notifyNeighbours(level, worldPosition);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        if (lastLight != light) {
            lastLight = light;
            if (level != null) NodeBlock.setLight(level, worldPosition, light);
            if (level != null) level.getLightEngine().checkBlock(worldPosition);
        }
    }

    @Override
    public void serverPacketUnserialize(DataInputStream stream) {
    }

    public abstract int isProvidingWeakPower(Direction side);

    public boolean canConnectRedstone(Direction side) {
        return redstone;
    }

    public boolean cameraDrawOptimisation() {
        return true;
    }

    /** Light the block emits: client from the last publish, server from the node. */
    public int getLightValue() {
        if (level == null) return 0;
        if (level.isClientSide()) return lastLight == 0xFF ? 0 : lastLight;
        Node n = getNode();
        return n == null ? 0 : n.getLightValue();
    }

    // ---- server: node lifecycle ----

    void onBlockPlacedBy(Direction front, LivingEntity entityLiving, int metadata) {
    }

    public void onBlockAdded() {
        if (level != null && !level.isClientSide() && getNode() == null) {
            level.removeBlock(worldPosition, false);
        }
    }

    public void onBreakBlock() {
        if (level != null && !level.isClientSide()) {
            Node n = getNode();
            if (n != null) n.onBreakBlock();
        }
    }

    @Override
    public void onChunkUnloaded() {
        chunkUnloading = true;
    }

    // ---- client: refresh and teardown (P3)

    /** Client, once per frame: animations and sounds (1.12 FrameTime). */
    public void clientRefresh(float deltaT) {
    }

    private static final java.util.Random SMOKE_RANDOM = new java.util.Random();

    /** A wisp of smoke from a burnt device now and then (1.12 BurntRender.smoke: about every 3 s at 60 fps). */
    protected void burntSmoke() {
        if (level == null || SMOKE_RANDOM.nextInt(180) != 0) return;
        level.addParticle(net.minecraft.core.particles.ParticleTypes.SMOKE, worldPosition.getX() + 0.3 + SMOKE_RANDOM.nextDouble() * 0.4,
            worldPosition.getY() + 0.5 + SMOKE_RANDOM.nextDouble() * 0.3, worldPosition.getZ() + 0.3 + SMOKE_RANDOM.nextDouble() * 0.4, 0, 0.03, 0);
    }

    /** Client: a neighbour block entity appeared (cables reconnect their drawing). */
    public void tileEntityNeighborSpawn() {
    }

    /** Client: the block entity goes away; renders free what they hold. */
    public void clientDestroy() {
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide()) {
            clientList.add(this);
            if (pendingDescription != null) {
                byte[] d = pendingDescription;
                pendingDescription = null;
                applyDescription(d);
            }
        }
    }

    @Override
    public void setRemoved() {
        if (level != null && level.isClientSide()) {
            NodeBlock.setLight(level, worldPosition, 0);
            clientList.remove(this);
            clientDestroy();
        }
        // The block is gone (broken, replaced, cleared by a GameTest...), not just unloaded: remove the node, so it
        // can't stay in the simulation and connect to whatever is built here next.
        // A node kept as saved data (an orphan this version could not load) goes with its block.
        if (!chunkUnloading && level != null && !level.isClientSide()) {
            Coordonate c = new Coordonate(worldPosition, level);
            NodeBase n = NodeManager.instance.getNodeFromCoordonate(c);
            if (n != null && !n.isDestructing()) n.onBreakBlock();
            NodeManager.instance.dropOrphans(c, "its block was removed");
        }
        super.setRemoved();
    }

    /** A right-click, to the node: true (a device swallows every click, used or not) unless the server has no node. */
    public boolean onBlockActivated(Player entityPlayer, Direction side, float vx, float vy, float vz) {
        if (level != null && !level.isClientSide() && getNode() == null) return false;
        used(entityPlayer, side, vx, vy, vz);
        return true;
    }

    /** A right-click, to the node: whether it used it. On the client true: the server's node decides. */
    public boolean used(Player entityPlayer, Direction side, float vx, float vy, float vz) {
        if (level == null || level.isClientSide()) return true;
        Node n = getNode();
        return n != null && n.onBlockActivated(entityPlayer, side, vx, vy, vz);
    }

    public void onNeighborBlockChange() {
        if (level != null && !level.isClientSide()) {
            Node n = getNode();
            if (n != null) n.onNeighborBlockChange();
        }
    }

    /** Selftest reload: drop the cached node so the next getNode() looks it up again. */
    public void forgetNode() {
        node = null;
    }

    @Nullable
    public Node getNode() {
        if (level == null || level.isClientSide()) return null;
        if (node == null || node.isDestructing()) {
            NodeBase n = NodeManager.instance.getNodeFromCoordonate(new Coordonate(worldPosition, level));
            node = n instanceof Node ? (Node) n : null;
        }
        return node;
    }

    // ---- client sync: the publish packet rides in the update tag (1.12: same) ----

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        if (level == null || level.isClientSide()) return tag;
        Node n = getNode();
        if (n != null) {
            ByteArrayOutputStream p = n.getPublishPacket();
            if (p != null) tag.putByteArray(DESCRIPTION_KEY, p.toByteArray());
        }
        return tag;
    }

    @Override
    public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void handleUpdateTag(ValueInput input) {
        input.read(DESCRIPTION_KEY, com.mojang.serialization.Codec.BYTE_BUFFER).ifPresent(b -> {
            byte[] a = new byte[b.remaining()];
            b.get(a);
            if (level == null) pendingDescription = a; // applied in onLoad
            else applyDescription(a);
        });
    }

    /** The publish packet in the update tag: packet id, x, y, z, dimension, node uuid, then the node's data. */
    void applyDescription(byte[] a) {
        if (level != null && level.isClientSide()) clientList.add(this); // in case onLoad didn't run on this side
        try {
            DataInputStream stream = new DataInputStream(new java.io.ByteArrayInputStream(a));
            if (stream.readByte() != Eln.packetNodeSingleSerialized) return;
            stream.readInt();
            stream.readInt();
            stream.readInt();
            stream.readInt();
            if (!getNodeUuid().equals(stream.readUTF())) return;
            serverPublishUnserialize(stream);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onDataPacket(Connection net, ValueInput input) {
        handleUpdateTag(input);
    }

    public void preparePacketForServer(DataOutputStream stream) {
        try {
            stream.writeByte(Eln.packetPublishForNode);
            stream.writeInt(worldPosition.getX());
            stream.writeInt(worldPosition.getY());
            stream.writeInt(worldPosition.getZ());
            stream.writeInt(Dimensions.id(level));
            stream.writeUTF(getNodeUuid());
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void sendPacketToServer(ByteArrayOutputStream bos) {
        if (level == null || !level.isClientSide()) return; // a test's stand-in client entity on the server
        mods.eln.network.ElnNet.sendToServer(bos);
    }

    /** Client: how a cable leaving this block at (side, lrdu) is drawn, or null (1.12). */
    public mods.eln.cable.CableRenderDescriptor getCableRender(Direction side, LRDU lrdu) {
        return null;
    }

    public int getCableDry(Direction side, LRDU lrdu) {
        return 0;
    }
}
