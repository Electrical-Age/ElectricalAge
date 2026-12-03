package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

import java.util.ArrayList;
import java.util.List;

/**
 * EA's crafting recipes take a dust by its convention tag (c:dusts/x), never as EA's own item, so any mod's properly
 * tagged dust works, e.g. an Occultism crusher's iron dust in the Nanocrystalline Core Blank (Baughn 2026-12-03). A
 * slot that names an EA item in some c:dusts/x tag by itself, or through an EA-private tag, fails.
 */
public final class DustTagCases {
    private DustTagCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new TestCase() {
            public String id() {
                return "recipes_take_dusts_by_tag";
            }

            public int ticks() {
                return 1;
            }

            public void build(TestContext ctx) {
            }

            public void measure(TestContext ctx) {
                var c = SlotDisplayContext.fromLevel(ctx.level());
                List<String> bad = new ArrayList<>();
                int dustSlots = 0;
                for (RecipeHolder<?> h : ctx.level().recipeAccess().getRecipes()) {
                    String id = h.id().identifier().toString();
                    if (!id.startsWith("eln:") || !(h.value() instanceof ShapedRecipe) && !(h.value() instanceof ShapelessRecipe)) continue;
                    for (RecipeDisplay d : h.value().display()) {
                        List<SlotDisplay> slots = d instanceof ShapedCraftingRecipeDisplay s ? s.ingredients()
                            : d instanceof ShapelessCraftingRecipeDisplay s ? s.ingredients() : List.of();
                        for (SlotDisplay x : slots) {
                            // (26.x shows every plain ingredient as a TagSlotDisplay; a real tag is a named holder set)
                            boolean tagged = x instanceof SlotDisplay.TagSlotDisplay t && t.tag().unwrapKey()
                                .filter(k -> k.location().getNamespace().equals("c")).isPresent(); // not eln:dusts/tungsten
                            for (ItemStack st : x.resolveForStacks(c)) {
                                if (!isDust(st)) continue;
                                if (tagged) dustSlots++;
                                else bad.add(id + ": " + st.getItem());
                                break;
                            }
                        }
                    }
                }
                for (String b : bad) ctx.line("INFO dust by item: " + b);
                ctx.check("EA's crafting recipes take dusts by their c:dusts tags", bad.isEmpty() && dustSlots > 0,
                    bad.size() + " slots name a dust item, " + dustSlots + " take a dust tag");
            }
        });
    }

    /** One of EA's own items in a c:dusts/x tag (vanilla's redstone and glowstone are the only ones of their kind). */
    static boolean isDust(ItemStack st) {
        return st.getItem().builtInRegistryHolder().is(k -> k.identifier().getNamespace().equals("eln")) && st.getItem().builtInRegistryHolder().tags()
            .anyMatch(t -> t.location().getNamespace().equals("c") && t.location().getPath().startsWith("dusts/"));
    }
}
