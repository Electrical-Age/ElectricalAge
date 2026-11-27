package mods.eln.compat.nbt;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.Set;

/**
 * The 1.21.5+ CompoundTag accessors the 26.x code uses, on 1.21.1's CompoundTag (interface injection at compile time,
 * {@code CompoundTagMixin} at run time). Each returns the default when the key is missing or holds another type.
 */
public interface ElnCompoundTag {
    private CompoundTag self() {
        return (CompoundTag) (Object) this;
    }

    default int getIntOr(String key, int fallback) {
        return self().contains(key, Tag.TAG_ANY_NUMERIC) ? self().getInt(key) : fallback;
    }

    default long getLongOr(String key, long fallback) {
        return self().contains(key, Tag.TAG_ANY_NUMERIC) ? self().getLong(key) : fallback;
    }

    default short getShortOr(String key, short fallback) {
        return self().contains(key, Tag.TAG_ANY_NUMERIC) ? self().getShort(key) : fallback;
    }

    default byte getByteOr(String key, byte fallback) {
        return self().contains(key, Tag.TAG_ANY_NUMERIC) ? self().getByte(key) : fallback;
    }

    default float getFloatOr(String key, float fallback) {
        return self().contains(key, Tag.TAG_ANY_NUMERIC) ? self().getFloat(key) : fallback;
    }

    default double getDoubleOr(String key, double fallback) {
        return self().contains(key, Tag.TAG_ANY_NUMERIC) ? self().getDouble(key) : fallback;
    }

    default boolean getBooleanOr(String key, boolean fallback) {
        return self().contains(key, Tag.TAG_ANY_NUMERIC) ? self().getBoolean(key) : fallback;
    }

    default String getStringOr(String key, String fallback) {
        return self().contains(key, Tag.TAG_STRING) ? self().getString(key) : fallback;
    }

    /** A copy-free view: the stored compound, or a new empty one (not attached) when absent. */
    default CompoundTag getCompoundOrEmpty(String key) {
        return self().getCompound(key);
    }

    /** The stored list of any element type, or a new empty one (not attached) when absent. */
    default ListTag getListOrEmpty(String key) {
        return self().get(key) instanceof ListTag l ? l : new ListTag();
    }

    // 1.21.5+ getters that return Optional (renamed *Opt here: 1.21.1 has the same names returning plain values)

    default java.util.Optional<int[]> getIntArrayOpt(String key) {
        return self().contains(key, Tag.TAG_INT_ARRAY) ? java.util.Optional.of(self().getIntArray(key)) : java.util.Optional.empty();
    }

    default java.util.Optional<byte[]> getByteArrayOpt(String key) {
        return self().contains(key, Tag.TAG_BYTE_ARRAY) ? java.util.Optional.of(self().getByteArray(key)) : java.util.Optional.empty();
    }

    default java.util.Optional<long[]> getLongArrayOpt(String key) {
        return self().contains(key, Tag.TAG_LONG_ARRAY) ? java.util.Optional.of(self().getLongArray(key)) : java.util.Optional.empty();
    }

    default java.util.Optional<CompoundTag> getCompoundOpt(String key) {
        return self().contains(key, Tag.TAG_COMPOUND) ? java.util.Optional.of(self().getCompound(key)) : java.util.Optional.empty();
    }

    default java.util.Optional<String> getStringOpt(String key) {
        return self().contains(key, Tag.TAG_STRING) ? java.util.Optional.of(self().getString(key)) : java.util.Optional.empty();
    }

    default java.util.Optional<ListTag> getListOpt(String key) {
        return self().get(key) instanceof ListTag l ? java.util.Optional.of(l) : java.util.Optional.empty();
    }

    default java.util.Optional<Integer> getIntOpt(String key) {
        return self().contains(key, Tag.TAG_ANY_NUMERIC) ? java.util.Optional.of(self().getInt(key)) : java.util.Optional.empty();
    }

    default java.util.Optional<Double> getDoubleOpt(String key) {
        return self().contains(key, Tag.TAG_ANY_NUMERIC) ? java.util.Optional.of(self().getDouble(key)) : java.util.Optional.empty();
    }

    default Set<String> keySet() {
        return self().getAllKeys();
    }
}
