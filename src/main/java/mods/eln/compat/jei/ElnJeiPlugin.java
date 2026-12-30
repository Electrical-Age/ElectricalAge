package mods.eln.compat.jei;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mods.eln.Eln;
import mods.eln.compat.JeiPages;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import net.minecraft.resources.Identifier;

/**
 * JEI (loaded only when JEI is installed): the cable-kit recipes, which are custom recipes JEI can't list itself, as
 * examples in the crafting category (Baughn: they weren't in JEI); and the
 * Tree Resin Collector as a machine making tree resin (ResinCategory). What it shows beyond the game's recipes is in
 * JeiPages, which the GameTest jei_every_item_reachable checks.
 */
@JeiPlugin
public class ElnJeiPlugin implements IModPlugin {
    @Override
    public Identifier getPluginUid() {
        return Identifier.fromNamespaceAndPath("eln", "jei");
    }

    /** A recipe type per machine list (JeiPages.MACHINES; MachineCategory). */
    static final java.util.Map<String, mezz.jei.api.recipe.types.IRecipeType<mods.eln.misc.Recipe>> TYPES = new java.util.LinkedHashMap<>();

    static {
        for (String k : JeiPages.MACHINES.keySet()) TYPES.put(k, mezz.jei.api.recipe.types.IRecipeType.create("eln", k, mods.eln.misc.Recipe.class));
    }

    /**
     * The machines' recipe lists are filled when a server starts (ElnMachineRecipes, after the registries are bound), so a
     * client on a dedicated server had none, and no machine list either: JEI showed no EA machine recipes (Baughn, on
     * Incognito; it worked in single player). JEI runs once the client has joined and its registries are bound: fill them
     * here if they're empty.
     */
    static void ensureRecipes() {
        mods.eln.registry.ElnRegistry.afterRegistration();
        if (Eln.maceratorRecipes.getRecipes().isEmpty()) mods.eln.registry.ElnMachineRecipes.registerAll();
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        ensureRecipes();
        for (var e : JeiPages.MACHINES.entrySet()) {
            var list = e.getValue().get();
            if (list.getMachines().isEmpty() || list.getRecipes().isEmpty()) continue;
            registration.addRecipeCategories(new MachineCategory(registration.getJeiHelpers().getGuiHelper(), TYPES.get(e.getKey()), e.getKey(),
                list.getMachines().get(0)));
        }
        var gui = registration.getJeiHelpers().getGuiHelper();
        if (!JeiPages.resins().isEmpty()) registration.addRecipeCategories(new ResinCategory(gui, JeiPages.collector()));
        if (!JeiPages.anneals().isEmpty()) registration.addRecipeCategories(new AnnealCategory(gui, JeiPages.furnace()));
        if (!JeiPages.draws().isEmpty()) registration.addRecipeCategories(new WireDrawingCategory(gui, JeiPages.drawers().getLast()));
        if (!JeiPages.bends().isEmpty()) registration.addRecipeCategories(new PipeBendingCategory(gui, JeiPages.benders().getLast()));
        if (!JeiPages.oilSteps().isEmpty()) registration.addRecipeCategories(new OilRubberCategory(gui, JeiPages.oilSteps().get(0).machine()));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        ensureRecipes();
        registration.addRecipes(RecipeTypes.CRAFTING, mods.eln.node.voxel.CableKitRecipes.examples());
        registration.addRecipes(RecipeTypes.CRAFTING, mods.eln.node.voxel.PipeKitRecipes.examples());
        for (var e : JeiPages.MACHINES.entrySet()) {
            var list = e.getValue().get();
            if (!list.getMachines().isEmpty() && !list.getRecipes().isEmpty()) registration.addRecipes(TYPES.get(e.getKey()), list.getRecipes());
        }
        registration.addRecipes(ResinCategory.TYPE, JeiPages.resins());
        registration.addRecipes(AnnealCategory.TYPE, JeiPages.anneals());
        registration.addRecipes(WireDrawingCategory.TYPE, JeiPages.draws());
        registration.addRecipes(PipeBendingCategory.TYPE, JeiPages.bends());
        registration.addRecipes(OilRubberCategory.TYPE, JeiPages.oilSteps());
        // what no recipe makes (ores, oil, fuel cuts, a blown fuse, a print, creative-only items): an information page
        for (JeiPages.Info i : JeiPages.infos()) registration.addItemStackInfo(i.items(), net.minecraft.network.chat.Component.translatable(i.key()));
    }

    /** What JeiPages.hidden() names is kept out of the list. */
    @Override
    public void onRuntimeAvailable(mezz.jei.api.runtime.IJeiRuntime runtime) {
        List<ItemStack> hidden = new java.util.ArrayList<>();
        for (net.minecraft.world.item.Item i : JeiPages.hidden()) hidden.add(new ItemStack(i));
        if (!hidden.isEmpty()) runtime.getIngredientManager().removeIngredientsAtRuntime(mezz.jei.api.constants.VanillaTypes.ITEM_STACK, hidden);
    }

    /** The bike trunk's panel lies right of the trunk's rectangle: JEI keeps its ingredient list off it (AdventurAgent). */
    @Override
    public void registerGuiHandlers(mezz.jei.api.registration.IGuiHandlerRegistration registration) {
        registration.addGuiContainerHandler(mods.eln.client.gui.VehicleTrunkScreen.class,
            new mezz.jei.api.gui.handlers.IGuiContainerHandler<mods.eln.client.gui.VehicleTrunkScreen>() {
                @Override
                public List<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas(mods.eln.client.gui.VehicleTrunkScreen screen) {
                    return screen.extraAreas();
                }
            });
        registration.addGuiContainerHandler(mods.eln.client.gui.QuadBikeScreen.class,
            new mezz.jei.api.gui.handlers.IGuiContainerHandler<mods.eln.client.gui.QuadBikeScreen>() {
                @Override
                public List<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas(mods.eln.client.gui.QuadBikeScreen screen) {
                    return screen.extraAreas();
                }
            });
    }

    /** Crafting at the quad bike's folding table: from the cargo and the inventory, which are next to each other in its menu. */
    @Override
    public void registerRecipeTransferHandlers(mezz.jei.api.registration.IRecipeTransferRegistration registration) {
        registration.addRecipeTransferHandler(new mezz.jei.api.recipe.transfer.IRecipeTransferInfo<mods.eln.quadbike.QuadBikeMenu,
            net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe>>() {
            @Override
            public Class<? extends mods.eln.quadbike.QuadBikeMenu> getContainerClass() {
                return mods.eln.quadbike.QuadBikeMenu.class;
            }

            @Override
            public java.util.Optional<net.minecraft.world.inventory.MenuType<mods.eln.quadbike.QuadBikeMenu>> getMenuType() {
                return java.util.Optional.of(mods.eln.registry.ElnRegistry.QUAD_BIKE_MENU.get());
            }

            @Override
            public mezz.jei.api.recipe.types.IRecipeType<net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe>> getRecipeType() {
                return mezz.jei.api.constants.RecipeTypes.CRAFTING;
            }

            @Override
            public boolean canHandle(mods.eln.quadbike.QuadBikeMenu menu, net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe> recipe) {
                return menu.craftingOpen();
            }

            @Override
            public List<net.minecraft.world.inventory.Slot> getRecipeSlots(mods.eln.quadbike.QuadBikeMenu menu, net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe> recipe) {
                return menu.slots.subList(mods.eln.quadbike.QuadBikeMenu.GRID, mods.eln.quadbike.QuadBikeMenu.GRID_END);
            }

            @Override
            public List<net.minecraft.world.inventory.Slot> getInventorySlots(mods.eln.quadbike.QuadBikeMenu menu, net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe> recipe) {
                return menu.slots.subList(mods.eln.quadbike.QuadBikeMenu.CARGO, mods.eln.quadbike.QuadBikeMenu.INV_END);
            }
        });
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        for (var e : JeiPages.MACHINES.entrySet()) {
            var list = e.getValue().get();
            if (list.getRecipes().isEmpty()) continue;
            for (ItemStack m : list.getMachines()) registration.addCraftingStation(TYPES.get(e.getKey()), m);
        }
        if (!JeiPages.resins().isEmpty()) registration.addCraftingStation(ResinCategory.TYPE, JeiPages.collector());
        if (!JeiPages.anneals().isEmpty()) registration.addCraftingStation(AnnealCategory.TYPE, JeiPages.furnace());
        for (ItemStack m : JeiPages.drawers()) registration.addCraftingStation(WireDrawingCategory.TYPE, m);
        for (ItemStack m : JeiPages.benders()) registration.addCraftingStation(PipeBendingCategory.TYPE, m);
        for (var st : JeiPages.oilSteps()) registration.addCraftingStation(OilRubberCategory.TYPE, st.machine());
    }
}
