package mods.eln.compat.jei;

import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.AbstractRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import mods.eln.compat.JeiPages.Bend;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * The pipe benders (Baughn 2026-12-06): plates into pipe kits. The pipe is set on the machine's screen, so the page
 * shows examples with what they take, as the wire drawers' page; clicking a pipe kit finds it (alloy kits come only
 * from here).
 */
public class PipeBendingCategory extends AbstractRecipeCategory<Bend> {
    public static final IRecipeType<Bend> TYPE = IRecipeType.create("eln", "pipe_bending", Bend.class);

    public PipeBendingCategory(IGuiHelper gui, ItemStack machine) {
        super(TYPE, Component.translatable("jei.eln.pipe_bending"), gui.createDrawableItemStack(machine), 170, 54);
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder b, Bend r, IFocusGroup focuses) {
        b.addInputSlot(1, 6).setStandardSlotBackground().add(r.plates());
        b.addOutputSlot(101, 6).setOutputSlotBackground().add(r.out());
    }

    @Override
    public void createRecipeExtras(IRecipeExtrasBuilder b, Bend r, IFocusGroup focuses) {
        b.addRecipeArrow().setPosition(64, 6);
        b.addText(Component.translatable(r.small() ? "jei.eln.pipe_bending.either" : "jei.eln.pipe_bending.big", String.format("%.0f", r.kJ())), 170, 10)
            .setPosition(0, 28);
        b.addText(Component.translatable("jei.eln.pipe_bending.how"), 170, 10).setPosition(0, 40);
    }
}
