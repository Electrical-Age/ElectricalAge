package mods.eln.compat;

import com.mojang.serialization.Codec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.saveddata.SavedData;

/** 1.21.1 backport: saved data written by the codec of its {@link SavedDataType} (as 26.x saved data is). */
public abstract class CodecSavedData extends SavedData {
    static final String VALUE_KEY = "eln_value";
    private SavedDataType<?> type;

    void bind(SavedDataType<?> type) {
        this.type = type;
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (type == null) return tag;
        ((Codec) type.codec()).encodeStart(RegistryOps.create(NbtOps.INSTANCE, registries), this).resultOrPartial(
            e -> mods.eln.Eln.LOG.warn("eln: could not write saved data {}: {}", type.id(), e)).ifPresent(t -> {
            if (t instanceof CompoundTag c) tag.merge(c);
            else tag.put(VALUE_KEY, (net.minecraft.nbt.Tag) t);
        });
        return tag;
    }
}
