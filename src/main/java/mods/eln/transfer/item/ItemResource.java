package mods.eln.transfer.item;

import mods.eln.transfer.Resource;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;

/** An item with its components, without a count (26.x's ItemResource). */
public final class ItemResource implements Resource {
    public static final ItemResource EMPTY = new ItemResource(ItemStack.EMPTY);

    /** One of the item; never handed out. */
    private final ItemStack prototype;

    private ItemResource(ItemStack prototype) {
        this.prototype = prototype;
    }

    public static ItemResource of(ItemStack stack) {
        return stack == null || stack.isEmpty() ? EMPTY : new ItemResource(stack.copyWithCount(1));
    }

    public static ItemResource of(ItemLike item) {
        ItemStack s = new ItemStack(item);
        return s.isEmpty() ? EMPTY : new ItemResource(s);
    }

    @Override
    public boolean isEmpty() {
        return prototype.isEmpty();
    }

    public Item getItem() {
        return prototype.getItem();
    }

    public DataComponentMap getComponents() {
        return prototype.getComponents();
    }

    public DataComponentPatch getComponentsPatch() {
        return prototype.getComponentsPatch();
    }

    public <T> T get(DataComponentType<? extends T> type) {
        return prototype.get(type);
    }

    public int getMaxStackSize() {
        return prototype.getMaxStackSize();
    }

    public boolean is(Item item) {
        return prototype.is(item);
    }

    public boolean is(TagKey<Item> tag) {
        return prototype.is(tag);
    }

    /** Same item and components as the stack (count ignored). */
    public boolean matches(ItemStack stack) {
        return !isEmpty() && ItemStack.isSameItemSameComponents(prototype, stack);
    }

    public ItemStack toStack(int count) {
        return isEmpty() || count <= 0 ? ItemStack.EMPTY : prototype.copyWithCount(count);
    }

    public ItemStack toStack() {
        return toStack(1);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ItemResource r)) return false;
        if (isEmpty() || r.isEmpty()) return isEmpty() && r.isEmpty();
        return ItemStack.isSameItemSameComponents(prototype, r.prototype);
    }

    @Override
    public int hashCode() {
        return isEmpty() ? 0 : ItemStack.hashItemAndComponents(prototype);
    }

    @Override
    public String toString() {
        return isEmpty() ? "ItemResource[empty]" : "ItemResource[" + prototype + "]";
    }
}
