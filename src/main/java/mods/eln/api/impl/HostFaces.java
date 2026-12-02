package mods.eln.api.impl;

import mods.eln.misc.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * A foreign block's front for RelativeFace: its facing property (named facing or horizontal_facing, with Direction
 * values: FACING, HORIZONTAL_FACING or a mod's own), or north without one. Faces then resolve as on an element
 * (Faces.resolve).
 */
public final class HostFaces {
    private HostFaces() {
    }

    /** The block's facing, or null when it has no facing property. */
    public static net.minecraft.core.Direction facing(BlockState state) {
        for (Property<?> p : state.getProperties())
            if ((p.getName().equals("facing") || p.getName().equals("horizontal_facing"))
                && p.getValueClass() == net.minecraft.core.Direction.class)
                return (net.minecraft.core.Direction) state.getValue(p);
        return null;
    }

    /** EA's front for a facing; null (no facing) is north. */
    public static Direction front(net.minecraft.core.Direction facing) {
        return facing == null ? Direction.ZN : Direction.fromEnumFacing(facing);
    }

    /** The front of a block in state. */
    public static Direction front(BlockState state) {
        return front(facing(state));
    }

    /**
     * Should the voxel cables beside a hosting block entity that went keep their joints to it (links freeze)? Yes when
     * its chunk unloaded (ChunkEvent.Unload this tick, or no longer loaded) or its level went, and when another block
     * entity stands in its place (swapped with its data: Carry On, a contraption): it is back, or its successor is.
     * No when it was broken or replaced by nothing hosted.
     */
    public static boolean unloading(net.minecraft.world.level.block.entity.BlockEntity be, net.minecraft.world.level.Level level) {
        if (testUnloading || be.getLevel() != level) return true;
        var pos = be.getBlockPos();
        if (!level.isLoaded(pos)) return true;
        java.util.Set<Long> gone = UNLOADED.get(level);
        if (gone != null && gone.contains(net.minecraft.world.level.ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4))) return true;
        // (swapped in place: a block entity of the same type there now, its data copied: Carry On, a contraption)
        var now = level.getChunkAt(pos).getBlockEntity(pos, net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.CHECK);
        return now != null && now != be && !now.isRemoved() && now.getType() == be.getType();
    }

    /**
     * A hosting block entity left for good (broken, or taken away by a contraption with its data): its position is
     * noted, so if a block entity comes back there with that data (hostedAt the same) it still counts as placed and
     * the cables at its faces record their links again. Not saved: after a restart such a return links nothing until
     * a cable is laid to it (or the block is placed anew).
     */
    public static void forgotten(net.minecraft.world.level.block.entity.BlockEntity be, net.minecraft.world.level.Level level) {
        FORGOTTEN.computeIfAbsent(level, l -> new java.util.HashSet<>()).add(be.getBlockPos().asLong());
    }

    private static final java.util.Map<net.minecraft.world.level.Level, java.util.Set<Long>> FORGOTTEN = new java.util.WeakHashMap<>();

    /** Test hook: block entities removed now count as unloaded with their chunk (a GameTest can't unload one). */
    public static volatile boolean testUnloading;

    /** Chunks unloaded since the last retirement pass, per level. */
    private static final java.util.Map<net.minecraft.world.level.Level, java.util.Set<Long>> UNLOADED = new java.util.WeakHashMap<>();

    static void chunkUnloaded(net.minecraft.world.level.Level level, long chunk) {
        UNLOADED.computeIfAbsent(level, l -> new java.util.HashSet<>()).add(chunk);
    }

    /** The retirement pass is done (HostedMachines.tick): the chunks it may have to know about are forgotten. */
    static void retired() {
        UNLOADED.clear();
    }

    /**
     * Was a block entity hosted at its position before (a chunk load, a swap in place), or is this a placement (new,
     * moved, or saved before the links freeze)? Marks it hosted here. The voxel cables at a placed one's faces record
     * their links to it; one back keeps those it had.
     */
    public static boolean placed(HostedAt mark, net.minecraft.world.level.block.entity.BlockEntity be) {
        long here = be.getBlockPos().asLong();
        java.util.Set<Long> forgotten = be.getLevel() == null ? null : FORGOTTEN.get(be.getLevel());
        // (| on purpose: the forgotten position is taken out whatever mark.at says, so it counts once)
        boolean placed = mark.at != here | (forgotten != null && forgotten.remove(here));
        if (placed) {
            mark.at = here;
            be.setChanged();
        }
        return placed;
    }

    /** The eln:hosted attachment: where a low-level circuit's block entity was last hosted (saved, "at"). */
    public static final class HostedAt {
        long at = Long.MIN_VALUE;

        static final net.neoforged.neoforge.attachment.IAttachmentSerializer<HostedAt> SERIALIZER = new net.neoforged.neoforge.attachment.IAttachmentSerializer<>() {
            @Override
            public HostedAt read(net.neoforged.neoforge.attachment.IAttachmentHolder holder, net.minecraft.world.level.storage.ValueInput input) {
                HostedAt h = new HostedAt();
                h.at = input.read("at", com.mojang.serialization.Codec.LONG).orElse(Long.MIN_VALUE);
                return h;
            }

            @Override
            public boolean write(HostedAt h, net.minecraft.world.level.storage.ValueOutput output) {
                if (h.at == Long.MIN_VALUE) return false;
                output.store("at", com.mojang.serialization.Codec.LONG, h.at);
                return true;
            }
        };
    }
}
