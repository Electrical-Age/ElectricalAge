package mods.eln.compat.mixin;

import mods.eln.compat.nbt.ElnChunkPos;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;

/** Gives 1.21.1's ChunkPos the 1.21.5+ x() and z() of {@link ElnChunkPos} at run time. */
@Mixin(ChunkPos.class)
public abstract class ChunkPosMixin implements ElnChunkPos {
}
