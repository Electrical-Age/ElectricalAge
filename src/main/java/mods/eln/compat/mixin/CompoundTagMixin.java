package mods.eln.compat.mixin;

import mods.eln.compat.nbt.ElnCompoundTag;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;

/** Gives 1.21.1's CompoundTag the 1.21.5+ accessors of {@link ElnCompoundTag} at run time. */
@Mixin(CompoundTag.class)
public abstract class CompoundTagMixin implements ElnCompoundTag {
}
