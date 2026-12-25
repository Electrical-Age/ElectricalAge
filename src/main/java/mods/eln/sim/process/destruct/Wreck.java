package mods.eln.sim.process.destruct;

import mods.eln.Eln;
import mods.eln.misc.Coordonate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * A machine wrecked by its own explosion (Baughn 2026-12-02): the blast is as before, but the machine's block and its
 * ghosts are spared and stay as a wreck, burnt and out of the simulation, drawn blown apart (GlFrame.wreck). A
 * right-click says what did it; broken, it gives scrap by the metal in its recipe, never the machine. A rebuild in place
 * with one of the same machine only if the config allows it (failure.wrecksRepairable, default off: exploding machines
 * dropped nothing before, so off takes nothing from players).
 */
public final class Wreck {
    private Wreck() {
    }

    /** failure.wrecksRepairable (ElnConfig). */
    public static boolean repairable = false;

    /**
     * The explosion of strength at the device's block, sparing the device's own block, its ghosts and what they stand
     * on (with its floor blown away the wreck lost its support and broke: a bank charged past its rating left air).
     */
    public static void explode(Level w, Coordonate c, float strength) {
        BlockPos own = c.pos();
        ExplosionDamageCalculator spare = new ExplosionDamageCalculator() {
            @Override
            public boolean shouldBlockExplode(Explosion explosion, BlockGetter level, BlockPos pos, BlockState state, float power) {
                return !ownBlock(w, c, own, pos) && !ownBlock(w, c, own, pos.above());
            }
        };
        w.explode(null, null, spare, c.x + .5, c.y + .5, c.z + .5, strength, false, Level.ExplosionInteraction.BLOCK);
    }

    /** The device's block at c, its ghosts and the blocks wrecked with it (a tank box). */
    static java.util.Set<BlockPos> cells(Level w, Coordonate c) {
        java.util.Set<BlockPos> cells = new java.util.LinkedHashSet<>(List.of(c.pos()));
        var next = new java.util.ArrayDeque<>(cells);
        while (!next.isEmpty()) {
            BlockPos p = next.poll();
            for (var d : net.minecraft.core.Direction.values()) {
                BlockPos q = p.relative(d);
                if (!cells.contains(q) && ownBlock(w, c, c.pos(), q)) {
                    cells.add(q);
                    next.add(q);
                }
            }
        }
        return cells;
    }

    /** Is pos the device at c's block, one of its ghosts, or a block wrecked with it (TransparentNodeElement.wreckedWith)? */
    static boolean ownBlock(Level w, Coordonate c, BlockPos own, BlockPos pos) {
        if (pos.equals(own)) return true;
        var at = new Coordonate(pos, w);
        if (Eln.ghostManager != null) {
            var g = Eln.ghostManager.getGhost(at);
            if (g != null && g.getObservatorCoordonate() != null && g.getObservatorCoordonate().equals(c)) return true;
        }
        var nodes = mods.eln.node.NodeManager.instance;
        return nodes != null && nodes.getNodeFromCoordonate(c) instanceof mods.eln.node.transparent.TransparentNode self && self.element != null
            && nodes.getNodeFromCoordonate(at) instanceof mods.eln.node.transparent.TransparentNode other && other.element != null
            && self.element.wreckedWith(other.element);
    }

    /** "Wrecked (burst at 31 bar)"-style words for the action bar and Jade. */
    public static String describe(IBurnable b) {
        String why = b.getBurnt().text;
        String at = valueText(b.getBurnt(), b.getBurntValue());
        String head = at.isEmpty() ? mods.eln.i18n.I18N.tr("Wrecked (%1$)", why) : mods.eln.i18n.I18N.tr("Wrecked (%1$ at %2$)", why, at);
        if (!repairable) return mods.eln.i18n.I18N.tr("%1$ — break it for scrap", head);
        return mods.eln.i18n.I18N.tr("%1$ — rebuild with 1 %2$", head, Repair.partName(b));
    }

    /** The failure value in its unit, or "" where it isn't kept or has no plain unit. */
    public static String valueText(FailureCause cause, double v) {
        if (Double.isNaN(v)) return "";
        return switch (cause) {
            case OVERPRESSURE -> v > 2e4 ? mods.eln.sim.fluid.EaUnits.bar(v) : "";
            case OVERVOLTAGE, REVERSE_VOLTAGE -> mods.eln.api.Meters.volts(Math.abs(v));
            default -> "";
        };
    }

    /**
     * The scrap a broken wreck gives: per metal ingredient of the crafting recipe that makes the machine, iron nuggets
     * (iron, steel, alloy, plates, casings, machine blocks) or copper nuggets (copper), 3 each, half of them lost;
     * at least one iron nugget.
     */
    public static List<ItemStack> scrap(ServerLevel level, ItemStack machine) {
        int iron = 0, copper = 0;
        for (Ingredient in : ingredients(level, machine)) {
            String id = in.items().findFirst().map(Holder::getRegisteredName).orElse("");
            if (id.contains("copper")) copper += 3;
            else if (id.contains("iron") || id.contains("steel") || id.contains("alloy") || id.contains("plate")
                || id.contains("casing") || id.contains("machine_block")) iron += 3;
        }
        iron = Math.max(1, iron / 2);
        copper /= 2;
        List<ItemStack> out = new ArrayList<>();
        add(out, Items.IRON_NUGGET, iron);
        add(out, Items.COPPER_NUGGET, copper);
        return out;
    }

    private static void add(List<ItemStack> out, Item item, int n) {
        while (n > 0) {
            int k = Math.min(n, item.getDefaultMaxStackSize());
            out.add(new ItemStack(item, k));
            n -= k;
        }
    }

    /**
     * The ingredients of the first of EA's crafting recipes whose result is machine (same item and components: a fresh
     * one, as the descriptor makes it); none if none.
     */
    static List<Ingredient> ingredients(ServerLevel level, ItemStack machine) {
        for (RecipeHolder<?> h : level.recipeAccess().getRecipes()) {
            if (!h.id().identifier().getNamespace().equals(Eln.MODID)) continue;
            var r = h.value();
            try {
                ItemStack res = r instanceof ShapedRecipe sr ? sr.assemble(CraftingInput.EMPTY)
                    : r instanceof ShapelessRecipe sl ? sl.assemble(CraftingInput.EMPTY) : ItemStack.EMPTY;
                if (!res.isEmpty() && ItemStack.isSameItemSameComponents(res, machine)) return r.placementInfo().ingredients();
            } catch (RuntimeException e) {
                // (a recipe that reads its input: not one of ours to scrap by)
            }
        }
        return List.of();
    }
}
