package mods.eln.compat;

import com.mojang.serialization.Codec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;

import java.util.function.Supplier;

/**
 * 1.21.1 backport of 26.x's SavedDataType: an id, a constructor and a codec. Data classes extend
 * {@link CodecSavedData}, which writes itself with the codec; {@link #get} and {@link #computeIfAbsent} stand in for
 * DimensionDataStorage's 26.x methods. File: data/eln_PATH.dat (the id's path, slashes as underscores).
 */
public record SavedDataType<T extends CodecSavedData>(ResourceLocation id, Supplier<T> constructor, Codec<T> codec) {
    public String fileName() {
        return id.getNamespace() + "_" + id.getPath().replace('/', '_');
    }

    public SavedData.Factory<T> factory() {
        return new SavedData.Factory<>(this::create, this::load, null);
    }

    private T create() {
        T t = constructor.get();
        t.bind(this);
        return t;
    }

    private T load(CompoundTag tag, HolderLookup.Provider registries) {
        Tag data = tag.contains(CodecSavedData.VALUE_KEY) ? tag.get(CodecSavedData.VALUE_KEY) : tag;
        T t = codec.parse(RegistryOps.create(NbtOps.INSTANCE, registries), data).resultOrPartial(
            e -> mods.eln.Eln.LOG.warn("eln: could not read saved data {}: {}", id, e)).orElseGet(constructor);
        t.bind(this);
        return t;
    }

    public T computeIfAbsent(DimensionDataStorage storage) {
        return storage.computeIfAbsent(factory(), fileName());
    }

    public T get(DimensionDataStorage storage) {
        return storage.get(factory(), fileName());
    }
}
