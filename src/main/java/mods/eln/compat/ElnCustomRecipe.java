package mods.eln.compat;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.List;

/**
 * 1.21.1 backport: a custom crafting recipe with 26.x's assemble(input), and one example for the recipe book (26.x's
 * placementInfo/display): {@link #bookIngredients} and {@link #bookResult}, shown when the recipe isn't special.
 */
public abstract class ElnCustomRecipe extends CustomRecipe {
    protected ElnCustomRecipe() {
        super(CraftingBookCategory.MISC);
    }

    public abstract ItemStack assemble(CraftingInput input);

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        return assemble(input);
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 1;
    }

    /** The recipe book's example: its ingredients (empty: not in the book). */
    protected List<ItemStack> bookIngredients() {
        return List.of();
    }

    /** The recipe book's example: what it makes. */
    protected ItemStack bookResult() {
        return ItemStack.EMPTY;
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        NonNullList<Ingredient> l = NonNullList.create();
        for (ItemStack s : bookIngredients()) l.add(s.isEmpty() ? Ingredient.EMPTY : Ingredient.of(s));
        return l;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return bookResult();
    }
}
