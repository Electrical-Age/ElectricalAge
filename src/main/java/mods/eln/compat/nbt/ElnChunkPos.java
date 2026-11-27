package mods.eln.compat.nbt;

import net.minecraft.world.level.ChunkPos;

/** 1.21.5+ ChunkPos accessors on 1.21.1's ChunkPos (interface injection; {@code ChunkPosMixin} at run time). */
public interface ElnChunkPos {
    default int x() {
        return ((ChunkPos) (Object) this).x;
    }

    default int z() {
        return ((ChunkPos) (Object) this).z;
    }
}
