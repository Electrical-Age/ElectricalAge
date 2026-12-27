package mods.eln.oil;

import mods.eln.Eln;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Oil (26.x, design: notes/oil/DESIGN-v2.md, Baughn-approved). Crude oil as an ordinary NeoForge fluid (bucket, source,
 * flowing), and reservoir oil: the still, level 1-8 fluid underground lakes are made of, a view of a reservoir's pooled
 * volume (mods.eln.reservoir, OilReservoirs) so the whole surface moves together.
 */
public final class Oil {
    private Oil() {
    }

    static final DeferredRegister<FluidType> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, Eln.MODID);
    static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, Eln.MODID);
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Eln.MODID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Eln.MODID);
    /** Loot functions: eln:oil_survey_map (todo #470). */
    static final DeferredRegister<com.mojang.serialization.MapCodec<? extends net.minecraft.world.level.storage.loot.functions.LootItemFunction>> LOOT_FUNCTIONS =
        DeferredRegister.create(Registries.LOOT_FUNCTION_TYPE, Eln.MODID);

    public static final DeferredHolder<FluidType, FluidType> CRUDE_TYPE = TYPES.register("crude_oil", () -> new Pour.Type(Pour.CRUDE,
        FluidType.Properties.create().descriptionId("block.eln.crude_oil").density(850).viscosity(6000).temperature(290)));

    public static DeferredHolder<Fluid, FlowingFluid> CRUDE;
    public static DeferredHolder<Fluid, FlowingFluid> CRUDE_FLOWING;
    public static DeferredBlock<FuelBlock> CRUDE_BLOCK;
    public static DeferredItem<Item> CRUDE_BUCKET;
    public static DeferredHolder<Fluid, ReservoirOilFluid> RESERVOIR_OIL;
    /** Steam (FuelRegistry: "steam", 2.257 J/mB), for EA's steam turbine; made by the boiler. No block, no bucket. */
    public static final DeferredHolder<FluidType, FluidType> STEAM_TYPE = TYPES.register("steam", () -> new FluidType(
        FluidType.Properties.create().descriptionId("fluid.eln.steam").density(-500).viscosity(200).temperature(373)));
    public static DeferredHolder<Fluid, FlowingFluid> STEAM;
    public static DeferredHolder<Fluid, FlowingFluid> STEAM_FLOWING;
    public static DeferredBlock<ReservoirOilBlock> RESERVOIR_BLOCK;
    /** What the Brick and the Steel Chimney's stacks are built of (Baughn 2026-12-27). */
    public static final DeferredBlock<ChimneySectionBlock> BRICK_CHIMNEY_SECTION = BLOCKS.registerBlock("brick_chimney_section",
        p -> new ChimneySectionBlock(6.3, 7.4, 13.5, p), p -> p.mapColor(MapColor.COLOR_RED).strength(2f, 6f).noOcclusion());
    public static final DeferredBlock<ChimneySectionBlock> STEEL_CHIMNEY_SECTION = BLOCKS.registerBlock("steel_chimney_section",
        p -> new ChimneySectionBlock(5.6, 6.4, 13.8, p),
        p -> p.mapColor(MapColor.METAL).strength(2f, 6f).sound(net.minecraft.world.level.block.SoundType.METAL).noOcclusion());
    public static final DeferredItem<net.minecraft.world.item.BlockItem> BRICK_CHIMNEY_SECTION_ITEM = ITEMS.registerSimpleBlockItem(BRICK_CHIMNEY_SECTION),
        STEEL_CHIMNEY_SECTION_ITEM = ITEMS.registerSimpleBlockItem(STEEL_CHIMNEY_SECTION);

    /**
     * The fractionating column's cuts (FuelRegistry names, so EA's generators, gas turbine and fuel furnace burn them;
     * residue is no fuel). Ordinary NeoForge fluids; all but the gas come in buckets and can be poured out (Pour).
     */
    public enum Cut {
        NATURALGAS("naturalgas", "Natural Gas", -300, 10, null, null, 0xFFD8E4F0),
        GASOLINE("gasoline", "Gasoline", 740, 600, Pour.GASOLINE, MapColor.COLOR_YELLOW, 0xFFF4E27A),
        DIESEL("diesel", "Diesel", 840, 3000, Pour.DIESEL, MapColor.COLOR_ORANGE, 0xFFC8862A),
        HEAVYOIL("heavyoil", "Heavy Oil", 950, 20000, Pour.HEAVY_OIL, MapColor.COLOR_BROWN, 0xFF6B3A1C),
        RESIDUE("residue", "Residue", 1050, 100000, Pour.RESIDUE, MapColor.COLOR_BLACK, 0xFF2A2826);

        public final String id, display;
        final int density, viscosity;
        public final boolean bucket;
        /** How it flows, burns and is swum in, poured out; null for the gas. */
        public final Pour pour;
        private final MapColor map;
        /** ARGB, for the fluid's texture tint (bucket, pipes). */
        public final int color;
        public DeferredHolder<FluidType, FluidType> type;
        public DeferredHolder<Fluid, FlowingFluid> source, flowing;
        public DeferredItem<Item> bucketItem;
        /** Its liquid in the world; null for the gas. */
        public DeferredBlock<FuelBlock> block;

        Cut(String id, String display, int density, int viscosity, Pour pour, MapColor map, int color) {
            this.id = id;
            this.display = display;
            this.density = density;
            this.viscosity = viscosity;
            this.bucket = pour != null;
            this.pour = pour;
            this.map = map;
            this.color = color;
        }

        BaseFlowingFluid.Properties props() {
            var p = new BaseFlowingFluid.Properties(type, source, flowing);
            return bucket ? pour.flow(p.bucket(bucketItem).block(block)) : p;
        }

        void register() {
            type = TYPES.register(id, () -> {
                var p = FluidType.Properties.create().descriptionId("fluid.eln." + id).density(density).viscosity(viscosity);
                return bucket ? new Pour.Type(pour, p) : new FluidType(p);
            });
            source = FLUIDS.register(id, () -> bucket ? new Pour.Source(props()) : new BaseFlowingFluid.Source(props()));
            flowing = FLUIDS.register("flowing_" + id, () -> bucket ? new Pour.Flowing(props()) : new BaseFlowingFluid.Flowing(props()));
            if (bucket) {
                block = BLOCKS.registerBlock(id, p -> new FuelBlock(source.get(), pour, p), p -> Pour.block(p, map));
                bucketItem = ITEMS.registerItem(id + "_bucket", p -> new BucketItem(source.get(), p.craftRemainder(Items.BUCKET).stacksTo(1)));
                mods.eln.registry.ElnRegistry.TAB_EXTRAS.add(bucketItem);
            }
        }
    }

    private static BaseFlowingFluid.Properties crudeProps() {
        return Pour.CRUDE.flow(new BaseFlowingFluid.Properties(CRUDE_TYPE, CRUDE, CRUDE_FLOWING).bucket(CRUDE_BUCKET).block(CRUDE_BLOCK));
    }

    public static void register(IEventBus modBus) {
        CRUDE = FLUIDS.register("crude_oil", () -> new Pour.Source(crudeProps()));
        CRUDE_FLOWING = FLUIDS.register("flowing_crude_oil", () -> new Pour.Flowing(crudeProps()));
        CRUDE_BLOCK = BLOCKS.registerBlock("crude_oil", p -> new FuelBlock(CRUDE.get(), Pour.CRUDE, p), p -> Pour.block(p, MapColor.COLOR_BLACK));
        CRUDE_BUCKET = ITEMS.registerItem("crude_oil_bucket", p -> new BucketItem(CRUDE.get(), p.craftRemainder(Items.BUCKET).stacksTo(1)));
        mods.eln.registry.ElnRegistry.TAB_EXTRAS.add(CRUDE_BUCKET);
        RESERVOIR_OIL = FLUIDS.register("reservoir_oil", ReservoirOilFluid::new);
        STEAM = FLUIDS.register("steam", () -> new BaseFlowingFluid.Source(new BaseFlowingFluid.Properties(STEAM_TYPE, STEAM, STEAM_FLOWING)));
        STEAM_FLOWING = FLUIDS.register("flowing_steam", () -> new BaseFlowingFluid.Flowing(new BaseFlowingFluid.Properties(STEAM_TYPE, STEAM, STEAM_FLOWING)));
        for (Cut c : Cut.values()) c.register();
        Latex.register();   // (the rubber chain, 2026-11-07: not a cut)
        Butadiene.register();
        RESERVOIR_BLOCK = BLOCKS.registerBlock("reservoir_oil", ReservoirOilBlock::new, p -> Pour.block(p, MapColor.COLOR_BLACK));
        OilWorldgen.register(modBus);
        mods.eln.registry.ElnRegistry.ALL_ITEMS.add(BRICK_CHIMNEY_SECTION_ITEM);
        mods.eln.registry.ElnRegistry.ALL_ITEMS.add(STEEL_CHIMNEY_SECTION_ITEM);
        TYPES.register(modBus);
        FLUIDS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        LOOT_FUNCTIONS.register("oil_survey_map", () -> OilSurveyMapFunction.MAP_CODEC);
        LOOT_FUNCTIONS.register(modBus);
        mods.eln.reservoir.Reservoirs.register(modBus);
        OilReservoirs.register();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, OilReservoirs::tick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock.class, FuelBlock::onUse);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem.class, FuelBlock::onUse);
    }
}
