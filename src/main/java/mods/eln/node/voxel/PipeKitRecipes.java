package mods.eln.node.voxel;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Pipe kits in the crafting grid (Baughn, notes/pipes/DESIGN.md 6a): kits of one tier put together merge (their lengths
 * add; over a full kit the rest stays in the grid); a lone kit gives a plate back and keeps the rest (Baughn: as cable
 * kits, not halves; ToPlates).
 */
public final class PipeKitRecipes {
    private PipeKitRecipes() {
    }

    /** The plate a tier's pipe is made of, and how many made one block of it by hand: 2 iron plates (the old recipe),
     *  1 alloy plate (no longer by hand since 2026-12-06: HAND_TIERS). */
    static final String[] PLATE = {"eln:iron_plate", "eln:alloy_plate", "eln:alloy_plate"};
    /** (The old large alloy pipe's 8 plates a block: its kit is an alloy kit set to XL light since 2026-12-05.) */
    static final int[] PER_BLOCK = {2, 1, 8};

    /** The stock a plate of a tier puts in a kit on a pipe bender (Baughn 2026-12-06: a third less metal than by hand, so
     *  an iron plate 12 voxels of size-1 pipe, by hand 8; an alloy plate 54, the old hand rate 36). */
    public static final int[] BENDER_STOCK_PER_PLATE = {12 * PipeSpec.UNITS, 54 * PipeSpec.UNITS};

    /** The stock PER_BLOCK plates of a tier put in its kit: a block of the tier's old pipe (iron 16, alloy 36; Baughn
     *  2026-12-05: the stock a voxel of pipe takes goes as its size squared). */
    static int stockPerBlock(int tier) {
        return 16 * PipeSpec.ofTier(tier).stockPerVoxel();
    }

    /** A pipe kit's metal tier (the old large alloy kit: alloy), else -1. */
    static int kitMetal(ItemStack s) {
        return s.getItem() instanceof PipeKitItem k ? k.metalTier() : -1;
    }

    static net.minecraft.world.item.Item plate(int tier) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(PLATE[tier]));
    }

    /** The pipe tier a stack of plates makes, or -1: any plate in the tier's eln:high_quality_plates tag (Baughn
     *  2026-10-27: EA's own, and what a modpack adds; a lone kit gives back EA's). */
    public static int plateTier(ItemStack s) {
        if (s.isEmpty()) return -1;
        for (int t = 0; t < PLATE_TIERS; t++) if (s.is(mods.eln.misc.OreDictTags.highQualityPlates(METAL[t]))) return t;
        return -1;
    }

    /** The tier hand-made kits take plates of, else -1: iron only (Baughn 2026-12-06: alloy pipe comes only from the
     *  230V Pipe Bender; iron's hand recipe stays for bootstrapping). Unrolling still gives either metal back. */
    public static int handPlateTier(ItemStack s) {
        int t = plateTier(s);
        return t < HAND_TIERS ? t : -1;
    }

    /** The tiers plates make kits of by hand (iron). */
    static final int HAND_TIERS = 1;

    static final String[] METAL = {"iron", "alloy", "alloy"};
    /** The tiers plates make (iron, alloy; index 2, the old large alloy pipe, is kept for its item only). */
    static final int PLATE_TIERS = 2;

    /**
     * Pipe kits from plates (Baughn: pipe kits didn't stack up or craft many at a time; cable kits had been fixed):
     * iron plates (handPlateTier), with or without a kit of that tier, make a kit a block longer per PER_BLOCK plates, one plate
     * from every slot (KitRecipes.use). As CableKitRecipes.FromCoils.
     */
    public static final class FromPlates extends CustomRecipe {
        public static final FromPlates INSTANCE = new FromPlates(-1);
        public static final MapCodec<FromPlates> MAP_CODEC = CableKitRecipes.tierCodec(FromPlates::new, r -> r.tier);
        public static final StreamCodec<RegistryFriendlyByteBuf, FromPlates> STREAM_CODEC = CableKitRecipes.tierStream(FromPlates::new, r -> r.tier);
        public static final RecipeSerializer<FromPlates> SERIALIZER = new RecipeSerializer<>(MAP_CODEC, STREAM_CODEC);

        public final int tier;

        public FromPlates(int tier) {
            this.tier = tier;
        }

        /** Plates taken from each slot (in order), then tier, length and plates used; or null. */
        public static int[] use(List<ItemStack> items) {
            return KitRecipes.use(items, PipeKitRecipes::kitMetal, PipeKitRecipes::handPlateTier, t -> PER_BLOCK[t], PipeKitRecipes::stockPerBlock, PipeKitItem.CAPACITY);
        }

        static int[] total(CraftingInput in) {
            List<ItemStack> items = new java.util.ArrayList<>();
            for (int i = 0; i < in.size(); i++) items.add(in.getItem(i));
            int[] u = use(items);
            return u == null ? null : new int[]{u[u.length - 3], u[u.length - 2]};
        }

        /** Plates of this tier (and at most one kit) that make whole blocks the kit has room for (KitRecipes.use); not
         *  when another recipe takes the grid (the own, cheap test first: otherRecipe walks every crafting recipe). */
        @Override
        public boolean matches(CraftingInput input, Level level) {
            int[] t = total(input);
            return t != null && (tier < 0 || t[0] == tier) && !otherRecipe(input, level);
        }

        @Override
        public ItemStack assemble(CraftingInput input) {
            int[] t = total(input);
            if (t == null || tier >= 0 && t[0] != tier) return ItemStack.EMPTY;
            for (int i = 0; i < input.size(); i++)   // (a kit topped up keeps the pipe it lays)
                if (input.getItem(i).getItem() instanceof PipeKitItem k) return k.make(input.getItem(i), t[1]);
            return PipeKitItem.kit(t[0], t[1]);
        }

        /** Nothing stays behind: the plates are used up (an EA plate's crafting remainder is the plate itself, so the
         *  default put one back each craft: AdventurAgent's alloy kits left a plate). */
        @Override
        public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
            return NonNullList.withSize(input.size(), ItemStack.EMPTY);
        }

        @Override
        public RecipeSerializer<FromPlates> getSerializer() {
            return SERIALIZER;
        }

        /** In the recipe book: PER_BLOCK plates to a one-block kit, per tier. */
        @Override
        public boolean isSpecial() {
            return tier < 0;
        }

        @Override
        public net.minecraft.world.item.crafting.PlacementInfo placementInfo() {
            if (tier < 0) return net.minecraft.world.item.crafting.PlacementInfo.NOT_PLACEABLE;
            List<net.minecraft.world.item.crafting.Ingredient> ings = new java.util.ArrayList<>();
            for (int i = 0; i < PER_BLOCK[tier]; i++) ings.add(net.minecraft.world.item.crafting.Ingredient.of(plate(tier)));
            return net.minecraft.world.item.crafting.PlacementInfo.create(ings);
        }

        @Override
        public List<net.minecraft.world.item.crafting.display.RecipeDisplay> display() {
            if (tier < 0) return List.of();
            List<net.minecraft.world.item.crafting.display.SlotDisplay> in = new java.util.ArrayList<>();
            for (int i = 0; i < PER_BLOCK[tier]; i++) in.add(CableKitRecipes.slot(new ItemStack(plate(tier))));
            return List.of(new net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay(in,
                CableKitRecipes.slot(PipeKitItem.kit(tier, stockPerBlock(tier))), CableKitRecipes.table()));
        }
    }

    /**
     * Does another crafting recipe take this grid (server; the client can't tell)? Kits match any grid of their
     * items, so they step aside for those: EA's casing is 8 iron plates in a ring.
     */
    static boolean otherRecipe(CraftingInput input, Level level) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl)) return false;
        for (var h : sl.recipeAccess().recipeMap().byType(net.minecraft.world.item.crafting.RecipeType.CRAFTING)) {
            var r = h.value();
            if (r instanceof FromPlates || r instanceof CableKitRecipes.FromCoils || r instanceof Merge || r instanceof KitRecipes.Unroll) continue;
            if (r.matches(input, level)) return true;
        }
        return false;
    }

    /** JEI examples: per tier made by hand (iron), a grid of plates (as many slots as make whole blocks) to a kit (kit to plates JEI lists itself, from display(): AdventurAgent saw it twice). */
    public static List<net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe>> examples() {
        List<net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe>> out = new java.util.ArrayList<>();
        var info = new net.minecraft.world.item.crafting.Recipe.CommonInfo(false);
        var book = new net.minecraft.world.item.crafting.CraftingRecipe.CraftingBookInfo(net.minecraft.world.item.crafting.CraftingBookCategory.MISC, "eln_pipe_kit");
        for (int t = 0; t < HAND_TIERS; t++) {
            var ing = net.minecraft.world.item.crafting.Ingredient.of(plate(t));
            for (int n : new int[]{9 - 9 % PER_BLOCK[t]}) {   // (whole blocks; the one-block recipe JEI lists itself, from display())
                List<net.minecraft.world.item.crafting.Ingredient> ings = new java.util.ArrayList<>();
                for (int i = 0; i < n; i++) ings.add(ing);
                out.add(new net.minecraft.world.item.crafting.RecipeHolder<>(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "jei/pipe_kit_from_plates_" + t + "_" + n)),
                    new net.minecraft.world.item.crafting.ShapelessRecipe(info, book,
                        net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(PipeKitItem.kit(t, stockPerBlock(t) * (n / PER_BLOCK[t]))), ings)));
            }
        }
        return out;
    }

    public static final class Merge extends CustomRecipe {
        public static final Merge INSTANCE = new Merge();
        public static final MapCodec<Merge> MAP_CODEC = MapCodec.unit(INSTANCE);
        public static final StreamCodec<RegistryFriendlyByteBuf, Merge> STREAM_CODEC = StreamCodec.unit(INSTANCE);
        public static final RecipeSerializer<Merge> SERIALIZER = new RecipeSerializer<>(MAP_CODEC, STREAM_CODEC);

        /**
         * One of 2+ kits of one item (each a single item, none full) and their total length, or null. Over a full kit
         * the result is a full kit and the rest stays in the grid (Baughn: kits top up the same way, pipe and cable;
         * 63 + 2 blocks gave nothing).
         */
        static Object[] total(CraftingInput in) {
            ItemStack kit = null;
            int len = 0, n = 0;
            for (int i = 0; i < in.size(); i++) {
                ItemStack s = in.getItem(i);
                if (s.isEmpty()) continue;
                if (!(s.getItem() instanceof KitItem) || s.getCount() != 1 || (kit != null && !KitItem.same(s, kit))) return null;
                if (KitItem.length(s) >= KitItem.capacityOf(s)) return null;
                kit = s;
                len += KitItem.length(s);
                n++;
            }
            return n >= 2 ? new Object[]{kit, len} : null;
        }

        @Override
        public boolean matches(CraftingInput input, Level level) {
            return total(input) != null;
        }

        @Override
        public ItemStack assemble(CraftingInput input) {
            Object[] t = total(input);
            return t == null ? ItemStack.EMPTY : ((KitItem) ((ItemStack) t[0]).getItem()).make((ItemStack) t[0], Math.min(KitItem.capacityOf((ItemStack) t[0]), (Integer) t[1]));
        }

        /** What's over a full kit stays in the grid, as one kit in the last kit's slot. */
        @Override
        public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
            NonNullList<ItemStack> out = NonNullList.withSize(input.size(), ItemStack.EMPTY);
            Object[] t = total(input);
            int cap = t == null ? 0 : KitItem.capacityOf((ItemStack) t[0]);
            if (t == null || (Integer) t[1] <= cap) return out;
            for (int i = input.size() - 1; i >= 0; i--)
                if (!input.getItem(i).isEmpty()) {
                    out.set(i, ((KitItem) ((ItemStack) t[0]).getItem()).make((ItemStack) t[0], (Integer) t[1] - cap));
                    break;
                }
            return out;
        }

        @Override
        public RecipeSerializer<Merge> getSerializer() {
            return SERIALIZER;
        }
    }

    /** A lone kit gives a plate back for the stock a plate puts in on a pipe bender, the most any route puts in, and
     *  keeps the rest (KitRecipes.Unroll, as cable kits). At the hand rate a bent kit unrolled gave half as many plates
     *  again as went in. */
    public static final class ToPlates extends KitRecipes.Unroll {
        public static final ToPlates INSTANCE = new ToPlates(-1);
        public static final MapCodec<ToPlates> MAP_CODEC = CableKitRecipes.tierCodec(ToPlates::new, r -> r.tier);
        public static final StreamCodec<RegistryFriendlyByteBuf, ToPlates> STREAM_CODEC = CableKitRecipes.tierStream(ToPlates::new, r -> r.tier);
        public static final RecipeSerializer<ToPlates> SERIALIZER = new RecipeSerializer<>(MAP_CODEC, STREAM_CODEC);

        public ToPlates(int tier) {
            super(tier);
        }

        @Override
        protected int kitTier(ItemStack s) {
            return kitMetal(s);
        }

        @Override
        protected int blockHeld(int tier) {
            return BENDER_STOCK_PER_PLATE[tier];
        }

        @Override
        protected ItemStack unit(int tier) {
            return new ItemStack(plate(tier));
        }

        @Override
        protected ItemStack kit(int tier, int len) {
            return PipeKitItem.kit(tier, len);
        }

        @Override
        public RecipeSerializer<ToPlates> getSerializer() {
            return SERIALIZER;
        }
    }
}
