package mods.eln.registry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mods.eln.Eln;
import mods.eln.ghost.GhostBlock;
import mods.eln.node.six.SixNodeBlock;
import mods.eln.node.six.SixNodeDescriptor;
import mods.eln.node.six.SixNodeEntity;
import mods.eln.node.six.SixNodeItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * EA's 26.x registry entries. Device items come from the descriptor registries (Eln.sixNodeItem / transparentNodeItem,
 * filled by ElnDeviceRegistry with 1.12 ids); each gets its registry name from eln-ids.json ("eln:six_node@<id>").
 */
public final class ElnRegistry {
    private ElnRegistry() {
    }

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Eln.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Eln.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
        DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Eln.MODID);
    public static final DeferredRegister<net.minecraft.world.inventory.MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Eln.MODID);
    /** Every EA device GUI (P4): ElnNodeMenu, rebuilt on the client from its open data. */
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.world.inventory.MenuType<?>, net.minecraft.world.inventory.MenuType<mods.eln.gui.ElnNodeMenu>> NODE_MENU =
        MENUS.register("node", () -> net.neoforged.neoforge.common.extensions.IMenuTypeExtension.create(mods.eln.gui.ElnNodeMenu::fromNetwork));
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.world.inventory.MenuType<?>, net.minecraft.world.inventory.MenuType<mods.eln.item.belt.BeltMenu>> BELT_MENU =
        MENUS.register("battery_belt", () -> new net.minecraft.world.inventory.MenuType<>(mods.eln.item.belt.BeltMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.world.inventory.MenuType<?>, net.minecraft.world.inventory.MenuType<mods.eln.node.voxel.ToolbagMenu>> TOOLBAG_MENU =
        MENUS.register("toolbag", () -> new net.minecraft.world.inventory.MenuType<>(mods.eln.node.voxel.ToolbagMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.world.inventory.MenuType<?>, net.minecraft.world.inventory.MenuType<mods.eln.item.xray.XRayScannerMenu>> XRAY_MENU =
        MENUS.register("xray_scanner", () -> net.neoforged.neoforge.common.extensions.IMenuTypeExtension.create(mods.eln.item.xray.XRayScannerMenu::fromNetwork));
    /** The electric bike's trunk (Baughn 2026-10-28). */
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.world.inventory.MenuType<?>, net.minecraft.world.inventory.MenuType<mods.eln.vehicle.VehicleTrunkMenu>> VEHICLE_TRUNK_MENU =
        MENUS.register("electric_bike", () -> new net.minecraft.world.inventory.MenuType<>(mods.eln.vehicle.VehicleTrunkMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    /** The quad bike's screen: it names its bike, whose entity data the screen shows. */
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.world.inventory.MenuType<?>, net.minecraft.world.inventory.MenuType<mods.eln.quadbike.QuadBikeMenu>> QUAD_BIKE_MENU =
        MENUS.register("quad_bike", () -> net.neoforged.neoforge.common.extensions.IMenuTypeExtension.create(mods.eln.quadbike.QuadBikeMenu::new));
    public static final DeferredRegister<net.minecraft.core.component.DataComponentType<?>> DATA_COMPONENTS =
        DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, Eln.MODID);
    /** A broken tank's contents (oil/TankContents; Baughn 2026-11-25): saved with the stack and synced to clients. */
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.core.component.DataComponentType<?>, net.minecraft.core.component.DataComponentType<mods.eln.oil.TankContents>> TANK_CONTENTS =
        DATA_COMPONENTS.register("tank_contents", () -> net.minecraft.core.component.DataComponentType.<mods.eln.oil.TankContents>builder()
            .persistent(mods.eln.oil.TankContents.CODEC).networkSynchronized(mods.eln.oil.TankContents.STREAM_CODEC).build());
    /** A picked-up quad bike's fuel, fouling and modules (quadbike/QuadBikeLoad): saved with the stack and synced to clients. */
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.core.component.DataComponentType<?>, net.minecraft.core.component.DataComponentType<mods.eln.quadbike.QuadBikeLoad>> QUAD_BIKE_LOAD =
        DATA_COMPONENTS.register("quad_bike", () -> net.minecraft.core.component.DataComponentType.<mods.eln.quadbike.QuadBikeLoad>builder()
            .persistent(mods.eln.quadbike.QuadBikeLoad.CODEC).networkSynchronized(mods.eln.quadbike.QuadBikeLoad.STREAM_CODEC).build());
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Eln.MODID);

    /** Every EA item, in 1.12 id order (creative tab, tests). */
    public static final List<DeferredItem<? extends Item>> ALL_ITEMS = new ArrayList<>();
    /** Items kept registered (and in the data) but out of the tab: no longer made. */
    public static final java.util.Set<DeferredItem<? extends Item>> RETIRED_ITEMS = new java.util.HashSet<>();
    /** Items registered outside ALL_ITEMS, listed in the tab after it: the fuel buckets (Oil), the rubber tree and latex
     *  items, and the pressure tank cars when trainmod is loaded (compat/trainmod). */
    public static final java.util.List<java.util.function.Supplier<? extends Item>> TAB_EXTRAS = new java.util.ArrayList<>();

    public static final DeferredBlock<SixNodeBlock> SIX_NODE_BLOCK = BLOCKS.registerBlock("six_node", SixNodeBlock::new,
        p -> p.mapColor(MapColor.METAL).strength(1.0f, 1.0f).sound(SoundType.METAL).noOcclusion().dynamicShape());
    public static final DeferredBlock<GhostBlock> GHOST_BLOCK = BLOCKS.registerBlock("ghost_block", GhostBlock::new,
        p -> p.mapColor(MapColor.METAL).strength(0.5f).noOcclusion().noLootTable());

    /** Lamp/turret/teleporter light (1.12 LightBlock): level in META, no shape, no drops, replaceable. */
    public static final DeferredBlock<mods.eln.sixnode.lampsocket.LightBlock> LIGHT_BLOCK = BLOCKS.registerBlock("light_block",
        mods.eln.sixnode.lampsocket.LightBlock::new,
        p -> p.noCollision().replaceable().noLootTable().noOcclusion()
            .lightLevel(s -> s.getValue(mods.eln.compat.BlockMeta.META)));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<mods.eln.sixnode.lampsocket.LightBlockEntity>> LIGHT_ENTITY =
        BLOCK_ENTITIES.register("light_block", () -> new BlockEntityType<>(mods.eln.sixnode.lampsocket.LightBlockEntity::new, LIGHT_BLOCK.get()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SixNodeEntity>> SIX_NODE_ENTITY =
        BLOCK_ENTITIES.register("six_node", () -> new BlockEntityType<>(SixNodeEntity::new, SIX_NODE_BLOCK.get()));

    /** Voxel nodes (pipes phase 3, notes/pipes/DESIGN.md section 2): parts in a block's voxels; the pipe kits. */
    public static final DeferredBlock<mods.eln.node.voxel.VoxelNodeBlock> VOXEL_NODE_BLOCK = BLOCKS.registerBlock("voxel_node",
        mods.eln.node.voxel.VoxelNodeBlock::new,
        p -> p.mapColor(MapColor.METAL).strength(1.0f, 1.0f).sound(SoundType.METAL).noOcclusion().dynamicShape());
    /** Voxel blocks imitating fences and walls carry their tags (data/minecraft/tags), so neighbours join them (Mimic). */
    public static final DeferredBlock<mods.eln.node.voxel.VoxelNodeBlock> VOXEL_NODE_WOODEN_FENCE = BLOCKS.registerBlock("voxel_node_wooden_fence",
        mods.eln.node.voxel.VoxelNodeBlock::new,
        p -> p.mapColor(MapColor.WOOD).strength(1.0f, 1.0f).sound(SoundType.WOOD).noOcclusion().dynamicShape());
    public static final DeferredBlock<mods.eln.node.voxel.VoxelNodeBlock> VOXEL_NODE_FENCE = BLOCKS.registerBlock("voxel_node_fence",
        mods.eln.node.voxel.VoxelNodeBlock::new,
        p -> p.mapColor(MapColor.NETHER).strength(1.0f, 1.0f).sound(SoundType.NETHER_BRICKS).noOcclusion().dynamicShape());
    public static final DeferredBlock<mods.eln.node.voxel.VoxelNodeBlock> VOXEL_NODE_WALL = BLOCKS.registerBlock("voxel_node_wall",
        mods.eln.node.voxel.VoxelNodeBlock::new,
        p -> p.mapColor(MapColor.STONE).strength(1.0f, 1.0f).sound(SoundType.STONE).noOcclusion().dynamicShape());
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<mods.eln.node.voxel.VoxelNodeEntity>> VOXEL_NODE_ENTITY =
        BLOCK_ENTITIES.register("voxel_node", () -> new BlockEntityType<>(mods.eln.node.voxel.VoxelNodeEntity::new, VOXEL_NODE_BLOCK.get(),
            VOXEL_NODE_WOODEN_FENCE.get(), VOXEL_NODE_FENCE.get(), VOXEL_NODE_WALL.get()));
    public static final DeferredRegister<net.minecraft.world.item.crafting.RecipeSerializer<?>> RECIPE_SERIALIZERS =
        DeferredRegister.create(Registries.RECIPE_SERIALIZER, Eln.MODID);
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<mods.eln.node.voxel.PipeKitRecipes.FromPlates>> PIPE_KIT_FROM_PLATES =
        RECIPE_SERIALIZERS.register("pipe_kit_from_plates", () -> mods.eln.node.voxel.PipeKitRecipes.FromPlates.SERIALIZER);
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<mods.eln.node.voxel.PipeKitRecipes.Merge>> PIPE_KIT_MERGE =
        RECIPE_SERIALIZERS.register("pipe_kit_merge", () -> mods.eln.node.voxel.PipeKitRecipes.Merge.SERIALIZER);
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<mods.eln.node.voxel.PipeKitRecipes.ToPlates>> PIPE_KIT_TO_PLATES =
        RECIPE_SERIALIZERS.register("pipe_kit_to_plates", () -> mods.eln.node.voxel.PipeKitRecipes.ToPlates.SERIALIZER);
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<mods.eln.node.voxel.CableKitRecipes.FromCoils>> CABLE_KIT_FROM_COILS =
        RECIPE_SERIALIZERS.register("cable_kit_from_coils", () -> mods.eln.node.voxel.CableKitRecipes.FromCoils.SERIALIZER);
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<mods.eln.node.voxel.CableKitRecipes.ToCoil>> CABLE_KIT_TO_COIL =
        RECIPE_SERIALIZERS.register("cable_kit_to_coil", () -> mods.eln.node.voxel.CableKitRecipes.ToCoil.SERIALIZER);
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<mods.eln.item.electricalitem.BatteryPackRecipe>> BATTERY_PACK =
        RECIPE_SERIALIZERS.register("portable_battery_pack", () -> mods.eln.item.electricalitem.BatteryPackRecipe.SERIALIZER);
    /** A Ground Radar and Radar Goggles make a Ground Radar w/Goggles, keeping its batteries. */
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<mods.eln.transparentnode.groundradar.GogglesUpgradeRecipe>> RADAR_GOGGLES =
        RECIPE_SERIALIZERS.register("ground_radar_goggles", () -> mods.eln.transparentnode.groundradar.GogglesUpgradeRecipe.SERIALIZER);
    /** Windings wound by hand (Baughn 2026-11-08): Copper Cable and rubber or leather; windings combined. */
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<mods.eln.node.voxel.HandWindingRecipe>> HAND_WINDING =
        RECIPE_SERIALIZERS.register("hand_winding", () -> mods.eln.node.voxel.HandWindingRecipe.SERIALIZER);
    /** Field Bus Cable (mods.eln.bus): the coil its kits are made from; no six-node cable of its own. */
    public static final DeferredItem<Item> FIELD_BUS_CABLE = ITEMS.registerSimpleItem("field_bus_cable");
    /** Cable kits, one per CablePart tier: signal, low, medium, high, very high voltage, thermal, field bus. */
    public static final java.util.List<net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.CableKitItem>> CABLE_KITS = java.util.List.of(
        ITEMS.registerItem("cable_kit_signal", p -> new mods.eln.node.voxel.CableKitItem(0, p)),
        ITEMS.registerItem("cable_kit_lv", p -> new mods.eln.node.voxel.CableKitItem(1, p)),
        ITEMS.registerItem("cable_kit_mv", p -> new mods.eln.node.voxel.CableKitItem(2, p)),
        ITEMS.registerItem("cable_kit_hv", p -> new mods.eln.node.voxel.CableKitItem(3, p)),
        ITEMS.registerItem("cable_kit_vhv", p -> new mods.eln.node.voxel.CableKitItem(4, p)),
        ITEMS.registerItem("cable_kit_thermal", p -> new mods.eln.node.voxel.CableKitItem(5, p)),
        ITEMS.registerItem("cable_kit_bus", p -> new mods.eln.node.voxel.CableKitItem(6, p)),
        ITEMS.registerItem("cable_kit_1kv", p -> new mods.eln.node.voxel.CableKitItem(mods.eln.node.voxel.CablePart.KV, p)));   // (the 1 kV tier, index 7: list order is the tier)
    /** A transformer winding (Wires stage 4, Baughn 2026-11-06): N turns of a wire, made by a wire-drawing machine. */
    public static final DeferredItem<mods.eln.node.voxel.WindingItem> WINDING = ITEMS.registerItem("winding", mods.eln.node.voxel.WindingItem::new);
    /** Overhead cable (Baughn 2026-11-09): bare copper for utility pole spans, no rubber, from a wire-drawing machine. */
    public static final DeferredItem<mods.eln.gridnode.OverheadCableItem> OVERHEAD_CABLE = ITEMS.registerItem("overhead_cable", mods.eln.gridnode.OverheadCableItem::new);
    /** Utility pole equipment (Baughn 2026-11-08): a transformer from the wire machine, a streetlight, a stasis anchor. */
    public static final DeferredItem<mods.eln.gridnode.electricalpole.PoleTransformerItem> POLE_TRANSFORMER =
        ITEMS.registerItem("pole_transformer", mods.eln.gridnode.electricalpole.PoleTransformerItem::new);
    public static final DeferredItem<mods.eln.gridnode.electricalpole.PoleGearItem> STREETLIGHT = ITEMS.registerItem("pole_streetlight",
        p -> new mods.eln.gridnode.electricalpole.PoleGearItem(mods.eln.gridnode.electricalpole.PoleGearItem.Kind.STREETLIGHT, p));
    public static final DeferredItem<mods.eln.gridnode.electricalpole.PoleGearItem> POLE_ANCHOR = ITEMS.registerItem("pole_stasis_anchor",
        p -> new mods.eln.gridnode.electricalpole.PoleGearItem(mods.eln.gridnode.electricalpole.PoleGearItem.Kind.ANCHOR, p));
    /** Raw lead and tungsten: what their ores drop, like raw iron (Baughn 2026-10-19: they dropped the ore block, as in
     *  1.7); smelted or blasted to ingots, macerated to dust. */
    public static final DeferredItem<Item> RAW_LEAD = ITEMS.registerSimpleItem("raw_lead");
    public static final DeferredItem<Item> RAW_TUNGSTEN = ITEMS.registerSimpleItem("raw_tungsten");
    /** The rubber chain (Baughn 2026-11-07): sulfur dust from vanilla's sulfur blocks, soul dust from soul sand (the
     *  vulcanising activator), raw rubber smelted from resin, and the compound (raw rubber, sulfur, activator) that
     *  vulcanises in a furnace. */
    public static final DeferredItem<Item> SULFUR_DUST = ITEMS.registerSimpleItem("sulfur_dust");
    public static final DeferredItem<Item> SOUL_DUST = ITEMS.registerSimpleItem("soul_dust");
    public static final DeferredItem<Item> RAW_RUBBER = ITEMS.registerSimpleItem("raw_rubber");
    public static final DeferredItem<Item> RUBBER_COMPOUND = ITEMS.registerSimpleItem("rubber_compound");
    /** Carbon black (the rubber chain's oil route, 2026-11-07): soot from burning heavy oil or residue starved of air
     *  (the Carbon Black Burner); a black dye (tag c:dyes/black), and a filler: a compound with it vulcanises to more
     *  Rubber (Baughn: filler, option A). */
    public static final DeferredItem<Item> CARBON_BLACK = ITEMS.registerSimpleItem("carbon_black");
    public static final DeferredItem<Item> CARBON_BLACK_COMPOUND = ITEMS.registerSimpleItem("carbon_black_rubber_compound");
    /** A Capacitor Bank's can (Baughn 2026-10-28): six Dielectrics round a block of redstone; six make a bank. */
    public static final DeferredItem<Item> CAPACITOR_CELL = ITEMS.registerSimpleItem("capacitor_cell");
    /** What food turns into in an electrical oven above 280 °C (Baughn); four make a charcoal, and it burns a quarter as long. */
    public static final DeferredItem<Item> CHARCOAL_NUGGET = ITEMS.registerSimpleItem("charcoal_nugget",
        p -> p.component(net.minecraft.core.component.DataComponents.COOKING_FUEL, new net.minecraft.world.item.component.CookingFuel(
            new net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt.Constant(400),
            new net.minecraft.world.level.storage.loot.providers.number.floats.ResolvableFloat.Reference(
                net.minecraft.world.level.storage.loot.providers.number.floats.ContextFloatProviders.COOKING_DEFAULT_SPEED_MULTIPLIER))));
    /** The chisel (carving blocks voxel by voxel: a hole through a wall for a cable; art). */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.ChiselItem> CHISEL =
        ITEMS.registerItem("chisel", mods.eln.node.voxel.ChiselItem::new);
    /** The Electrical Engineer's Ledger, EA's handbook (Baughn 2026-10-27; mods.eln.handbook.Handbook). */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.handbook.HandbookItem> HANDBOOK =
        ITEMS.registerItem("handbook", mods.eln.handbook.HandbookItem::new);
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.PipeKitItem> PIPE_KIT_IRON =
        ITEMS.registerItem("pipe_kit_iron", p -> new mods.eln.node.voxel.PipeKitItem(0, p));
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.PipeKitItem> PIPE_KIT_ALLOY =
        ITEMS.registerItem("pipe_kit_alloy", p -> new mods.eln.node.voxel.PipeKitItem(1, p));
    /** Baughn 2026-10-29: the large alloy pipe, 6 voxels wide, for low-pressure steam (an LP turbine's crossover). */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.PipeKitItem> PIPE_KIT_LARGE_ALLOY =
        ITEMS.registerItem("pipe_kit_large_alloy", p -> new mods.eln.node.voxel.PipeKitItem(2, p));
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.ValveItem> PIPE_VALVE =
        ITEMS.registerItem("pipe_valve", mods.eln.node.voxel.ValveItem::new);
    /** Baughn 2026-10-26: a valve opened by a signal (a turbine's throttle), and one set by hand on a slider. */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.ValveItem> PIPE_CONTROL_VALVE =
        ITEMS.registerItem("pipe_control_valve", p -> new mods.eln.node.voxel.ValveItem(p, mods.eln.node.voxel.ValvePart.CONTROL));
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.ValveItem> PIPE_THROTTLE_VALVE =
        ITEMS.registerItem("pipe_throttle_valve", p -> new mods.eln.node.voxel.ValveItem(p, mods.eln.node.voxel.ValvePart.THROTTLE));
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.SafetyValveItem> PIPE_SAFETY_VALVE =
        ITEMS.registerItem("pipe_safety_valve", mods.eln.node.voxel.SafetyValveItem::new);
    /** Baughn 2026-11-10: a purge valve, gas only (beside a crude tank: its natural gas). */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.SafetyValveItem> PIPE_PURGE_VALVE =
        ITEMS.registerItem("pipe_purge_valve", p -> new mods.eln.node.voxel.SafetyValveItem(p, mods.eln.node.voxel.SafetyValvePart.PURGE));
    /** Refinery M2 (Baughn 2026-11-24): a breather, gas out and air in at the air's pressure (a still's receiver). */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.SafetyValveItem> PIPE_BREATHER_VALVE =
        ITEMS.registerItem("pipe_breather_valve", p -> new mods.eln.node.voxel.SafetyValveItem(p, mods.eln.node.voxel.SafetyValvePart.BREATHER));
    /** Baughn 2026-10-27: pipe sensors, a 0-5 V signal of a run's pressure or temperature. */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.PipeSensorItem> PIPE_PRESSURE_SENSOR =
        ITEMS.registerItem("pipe_pressure_sensor", p -> new mods.eln.node.voxel.PipeSensorItem(p, mods.eln.node.voxel.PipeSensorPart.PRESSURE));
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.PipeSensorItem> PIPE_TEMPERATURE_SENSOR =
        ITEMS.registerItem("pipe_temperature_sensor", p -> new mods.eln.node.voxel.PipeSensorItem(p, mods.eln.node.voxel.PipeSensorPart.TEMPERATURE));
    /** Baughn 2026-10-29 (shaft redo): a run's wetness, and the pressure valve (relief / reducing). */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.PipeSensorItem> PIPE_QUALITY_SENSOR =
        ITEMS.registerItem("pipe_quality_sensor", p -> new mods.eln.node.voxel.PipeSensorItem(p, mods.eln.node.voxel.PipeSensorPart.QUALITY));
    /** Baughn 2026-12-17: the fluid bus sensor, readings on field bus channels (PipeSensorPart.BUS). */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.PipeSensorItem> PIPE_BUS_SENSOR =
        ITEMS.registerItem("pipe_bus_sensor", p -> new mods.eln.node.voxel.PipeSensorItem(p, mods.eln.node.voxel.PipeSensorPart.BUS));
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.ValveItem> PIPE_PRESSURE_VALVE =
        ITEMS.registerItem("pipe_pressure_valve", p -> new mods.eln.node.voxel.ValveItem(p, mods.eln.node.voxel.ValvePart.PRESSURE));
    /** Baughn 2026-10-27: the battery belt (moved from Stasis Delvers, which keeps an alias for its old id). */
    /** Baughn 2026-11-18 (todos #510, #517): a bag of cable and pipe kits used in place of a kit. */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.ToolbagItem> TOOLBAG =
        ITEMS.registerItem("toolbag", mods.eln.node.voxel.ToolbagItem::new);
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.item.belt.BatteryBeltItem> BATTERY_BELT =
        ITEMS.registerItem("battery_belt", mods.eln.item.belt.BatteryBeltItem::new, p -> p.stacksTo(1));
    /** Baughn 2026-10-30: the headlamp, a flashlight on a band: the helmet slot (a leather cap's protection) or Curios' head slot. */
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.item.headlamp.HeadlampItem> HEADLAMP =
        ITEMS.registerItem("headlamp", mods.eln.item.headlamp.HeadlampItem::new,
            p -> p.stacksTo(1).humanoidArmor(net.minecraft.world.item.equipment.ArmorMaterials.LEATHER, net.minecraft.world.item.equipment.ArmorType.HELMET));
    public static final net.neoforged.neoforge.registries.DeferredItem<mods.eln.node.voxel.AdapterItem> PIPE_ADAPTER =
        ITEMS.registerItem("pipe_adapter", mods.eln.node.voxel.AdapterItem::new);

    /** One block per transparent-node device; the shared block-entity type covers them all. */
    public static final List<DeferredBlock<mods.eln.node.transparent.TransparentNodeBlock>> TRANSPARENT_BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<mods.eln.node.transparent.TransparentNodeEntity>> TRANSPARENT_NODE_ENTITY =
        BLOCK_ENTITIES.register("transparent_node", () -> new BlockEntityType<>(mods.eln.node.transparent.TransparentNodeEntity::new,
            TRANSPARENT_BLOCKS.stream().map(DeferredBlock::get).collect(java.util.stream.Collectors.toSet())));

    static {
        // the FE exporter's own block-entity type, from when it was a simple node: saved chunks name it
        BLOCK_ENTITIES.addAlias(net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, "energy_converter_eln_to_other_entity"),
            net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, "transparent_node"));
    }

    public static final DeferredRegister<net.minecraft.world.entity.EntityType<?>> ENTITY_TYPES =
        DeferredRegister.create(Registries.ENTITY_TYPE, Eln.MODID);

    /** The replicator (1.12 eln:replicator, size 0.3 x 0.7, tracked 80 blocks every 3 ticks). */
    public static final DeferredHolder<net.minecraft.world.entity.EntityType<?>, net.minecraft.world.entity.EntityType<mods.eln.entity.ReplicatorEntity>> REPLICATOR =
        ENTITY_TYPES.register("replicator", () -> net.minecraft.world.entity.EntityType.Builder
            .<mods.eln.entity.ReplicatorEntity>of(mods.eln.entity.ReplicatorEntity::new, net.minecraft.world.entity.MobCategory.MONSTER)
            .sized(0.3f, 0.7f).clientTrackingRange(5).updateInterval(3)
            .build(net.minecraft.resources.ResourceKey.create(Registries.ENTITY_TYPE, net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, "replicator"))));

    /** The electric bike (Baughn 2026-10-28: "Not a motorcycle"): 0.8 wide (it fits a one-block gap), 1 tall. */
    public static final DeferredHolder<net.minecraft.world.entity.EntityType<?>, net.minecraft.world.entity.EntityType<mods.eln.bike.ElectricBike>> ELECTRIC_BIKE_ENTITY =
        ENTITY_TYPES.register("electric_bike", () -> net.minecraft.world.entity.EntityType.Builder
            .<mods.eln.bike.ElectricBike>of(mods.eln.bike.ElectricBike::new, net.minecraft.world.entity.MobCategory.MISC)
            .noLootTable().sized(0.8f, 1.0f).clientTrackingRange(10)
            .build(net.minecraft.resources.ResourceKey.create(Registries.ENTITY_TYPE, net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, "electric_bike"))));
    public static final DeferredItem<mods.eln.vehicle.VehicleItem> ELECTRIC_BIKE =
        registerListed("electric_bike", p -> new mods.eln.vehicle.VehicleItem(p, () -> mods.eln.bike.BikeType.ELECTRIC.entityType(),
            mods.eln.bike.BikeType.ELECTRIC.tooltipKey()), p -> p.stacksTo(1));
    /** The terrain bike (Baughn 2026-10-29): the same entity class, another type (BikeType.TERRAIN). */
    public static final DeferredHolder<net.minecraft.world.entity.EntityType<?>, net.minecraft.world.entity.EntityType<mods.eln.bike.ElectricBike>> TERRAIN_BIKE_ENTITY =
        ENTITY_TYPES.register("terrain_bike", () -> net.minecraft.world.entity.EntityType.Builder
            .<mods.eln.bike.ElectricBike>of(mods.eln.bike.ElectricBike::new, net.minecraft.world.entity.MobCategory.MISC)
            .noLootTable().sized(0.8f, 1.0f).clientTrackingRange(10)
            .build(net.minecraft.resources.ResourceKey.create(Registries.ENTITY_TYPE, net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, "terrain_bike"))));
    public static final DeferredItem<mods.eln.vehicle.VehicleItem> TERRAIN_BIKE =
        registerListed("terrain_bike", p -> new mods.eln.vehicle.VehicleItem(p, () -> mods.eln.bike.BikeType.TERRAIN.entityType(),
            mods.eln.bike.BikeType.TERRAIN.tooltipKey()), p -> p.stacksTo(1));
    /**
     * The quadcopter (Baughn 2026-12-20): 2.4 wide; 1 tall on its skids, 3 tall running (the frame up, the swing and its
     * rider under it: Quadcopter.getDefaultDimensions).
     */
    public static final DeferredHolder<net.minecraft.world.entity.EntityType<?>, net.minecraft.world.entity.EntityType<mods.eln.quad.Quadcopter>> QUADCOPTER_ENTITY =
        ENTITY_TYPES.register("quadcopter", () -> net.minecraft.world.entity.EntityType.Builder
            .<mods.eln.quad.Quadcopter>of(mods.eln.quad.Quadcopter::new, net.minecraft.world.entity.MobCategory.MISC)
            .noLootTable().sized(mods.eln.quad.Quadcopter.WIDTH, mods.eln.quad.Quadcopter.LOW).clientTrackingRange(10)
            .build(net.minecraft.resources.ResourceKey.create(Registries.ENTITY_TYPE, net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, "quadcopter"))));
    public static final DeferredItem<mods.eln.vehicle.VehicleItem> QUADCOPTER =
        registerListed("quadcopter", p -> new mods.eln.vehicle.VehicleItem(p, QUADCOPTER_ENTITY, "item.eln.quadcopter.tooltip"), p -> p.stacksTo(1));

    /** The quad bike (Baughn 2026-12-30: "closer to a mobile base"), and EA's modules for it. */
    public static final DeferredHolder<net.minecraft.world.entity.EntityType<?>, net.minecraft.world.entity.EntityType<mods.eln.quadbike.QuadBike>> QUAD_BIKE_ENTITY =
        ENTITY_TYPES.register("quad_bike", () -> net.minecraft.world.entity.EntityType.Builder
            .<mods.eln.quadbike.QuadBike>of(mods.eln.quadbike.QuadBike::new, net.minecraft.world.entity.MobCategory.MISC)
            .noLootTable().sized(mods.eln.quadbike.QuadBike.WIDTH, mods.eln.quadbike.QuadBike.HEIGHT).clientTrackingRange(10)
            .build(net.minecraft.resources.ResourceKey.create(Registries.ENTITY_TYPE, net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, "quad_bike"))));
    public static final DeferredItem<mods.eln.quadbike.QuadBikeItem> QUAD_BIKE =
        registerListed("quad_bike", mods.eln.quadbike.QuadBikeItem::new, p -> p.stacksTo(1));
    /** The quad bike's trailer (Baughn 2026-12-31). */
    public static final DeferredHolder<net.minecraft.world.entity.EntityType<?>, net.minecraft.world.entity.EntityType<mods.eln.trailer.Trailer>> QUAD_BIKE_TRAILER_ENTITY =
        ENTITY_TYPES.register("quad_bike_trailer", () -> net.minecraft.world.entity.EntityType.Builder
            .<mods.eln.trailer.Trailer>of(mods.eln.trailer.Trailer::new, net.minecraft.world.entity.MobCategory.MISC)
            .noLootTable().fireImmune().sized(3, 2).clientTrackingRange(10)
            .build(net.minecraft.resources.ResourceKey.create(Registries.ENTITY_TYPE, net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, "quad_bike_trailer"))));
    public static final DeferredItem<mods.eln.vehicle.VehicleItem> QUAD_BIKE_TRAILER =
        registerListed("quad_bike_trailer", p -> new mods.eln.vehicle.VehicleItem(p, QUAD_BIKE_TRAILER_ENTITY, "item.eln.quad_bike_trailer.tooltip"), p -> p.stacksTo(1));
    public static final DeferredItem<mods.eln.quadbike.FloodlightItem> QUAD_BIKE_FLOODLIGHT =
        registerListed("quad_bike_floodlight", mods.eln.quadbike.FloodlightItem::new, p -> p);
    public static final DeferredItem<mods.eln.quadbike.ModuleItem> QUAD_BIKE_TABLE =
        registerListed("quad_bike_table", p -> new mods.eln.quadbike.ModuleItem(p, mods.eln.quadbike.VehicleModule.Place.CRAFTING), p -> p);
    public static final DeferredItem<mods.eln.quadbike.ModuleItem> QUAD_BIKE_SEAT =
        registerListed("quad_bike_seat", p -> new mods.eln.quadbike.ModuleItem(p, mods.eln.quadbike.VehicleModule.Place.SEAT), p -> p);

    /**
     * The Tank Minecarts (Baughn 2026-11-25, todo #611): one entity class (TankCart), a type per tank tier, a minecart's
     * size; their items are placed on rails as minecarts are.
     */
    public static final DeferredHolder<net.minecraft.world.entity.EntityType<?>, net.minecraft.world.entity.EntityType<mods.eln.oil.TankCart>> IRON_TANK_MINECART_ENTITY =
        tankCartType("iron_tank_minecart");
    public static final DeferredHolder<net.minecraft.world.entity.EntityType<?>, net.minecraft.world.entity.EntityType<mods.eln.oil.TankCart>> ALLOY_TANK_MINECART_ENTITY =
        tankCartType("alloy_tank_minecart");
    public static final DeferredItem<mods.eln.oil.TankCartItem> IRON_TANK_MINECART =
        registerListed("iron_tank_minecart", p -> new mods.eln.oil.TankCartItem(IRON_TANK_MINECART_ENTITY.get(), false, p), p -> p.stacksTo(1));
    public static final DeferredItem<mods.eln.oil.TankCartItem> ALLOY_TANK_MINECART =
        registerListed("alloy_tank_minecart", p -> new mods.eln.oil.TankCartItem(ALLOY_TANK_MINECART_ENTITY.get(), true, p), p -> p.stacksTo(1));
    /** What a Tank Minecart carries, as its display block (TankCartLoadBlock): no item, never placed. */
    public static final DeferredBlock<mods.eln.oil.TankCartLoadBlock> TANK_CART_LOAD = BLOCKS.registerBlock("tank_cart_load",
        mods.eln.oil.TankCartLoadBlock::new, p -> p.mapColor(MapColor.METAL).noOcclusion().noLootTable());
    /** The Tank Loading Station (TankStationBlock): a rail; its block entity couples a docked cart to its flanges. */
    public static final DeferredBlock<mods.eln.oil.TankStationBlock> TANK_STATION = BLOCKS.registerBlock("tank_loading_station",
        mods.eln.oil.TankStationBlock::new, p -> p.mapColor(MapColor.METAL).noCollision().strength(0.7f).sound(SoundType.METAL));
    public static final DeferredItem<mods.eln.oil.TankStationItem> TANK_STATION_ITEM = registerListed("tank_loading_station",
        p -> new mods.eln.oil.TankStationItem(TANK_STATION.get(), p), p -> p.useBlockDescriptionPrefix());
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<mods.eln.oil.TankStationEntity>> TANK_STATION_ENTITY =
        BLOCK_ENTITIES.register("tank_loading_station", () -> new BlockEntityType<>(mods.eln.oil.TankStationEntity::new, TANK_STATION.get()));

    private static DeferredHolder<net.minecraft.world.entity.EntityType<?>, net.minecraft.world.entity.EntityType<mods.eln.oil.TankCart>> tankCartType(String name) {
        return ENTITY_TYPES.register(name, () -> net.minecraft.world.entity.EntityType.Builder
            .<mods.eln.oil.TankCart>of(mods.eln.oil.TankCart::new, net.minecraft.world.entity.MobCategory.MISC)
            .noLootTable().sized(0.98f, 0.7f).passengerAttachments(0.1875f).clientTrackingRange(8)
            .build(net.minecraft.resources.ResourceKey.create(Registries.ENTITY_TYPE, net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, name))));
    }

    /** 1.12 dropped a vanilla spawn egg tagged eln:replicator; 26.x eggs are per entity type. */
    public static final DeferredItem<net.minecraft.world.item.SpawnEggItem> REPLICATOR_SPAWN_EGG =
        registerListed("replicator_spawn_egg", net.minecraft.world.item.SpawnEggItem::new, p -> p.spawnEgg(REPLICATOR.get()));

    private static <I extends Item> DeferredItem<I> registerListed(String name, java.util.function.Function<Item.Properties, I> f,
                                                                   java.util.function.UnaryOperator<Item.Properties> props) {
        DeferredItem<I> i = ITEMS.registerItem(name, f, props);
        ALL_ITEMS.add(i);
        return i;
    }


    static JsonObject ids;

    /** The 26.x registry name of a 1.12 item ("eln:six_node", damage), from eln-ids.json. */
    public static String nameOf(String legacyItem, int damage) {
        if (ids == null) {
            try (Reader r = new InputStreamReader(ElnRegistry.class.getResourceAsStream("/eln-ids.json"), StandardCharsets.UTF_8)) {
                ids = JsonParser.parseReader(r).getAsJsonObject();
            } catch (Exception e) {
                throw new IllegalStateException("eln-ids.json", e);
            }
        }
        JsonObject o = ids.getAsJsonObject(legacyItem + "@" + damage);
        if (o == null) throw new IllegalStateException("no registry name for " + legacyItem + "@" + damage + " in eln-ids.json");
        return o.get("name").getAsString();
    }

    private static boolean parentsSet;

    /** Server about to start: the descriptors' setParent hooks (1.12 ran them at addDescriptor), once. */
    public static void afterRegistration() {
        if (parentsSet) return;
        parentsSet = true;
        for (Map.Entry<Integer, SixNodeDescriptor> e : Eln.sixNodeItem.all().entrySet())
            e.getValue().setParent(e.getValue().parentItem, e.getKey());
        for (Map.Entry<Integer, mods.eln.node.transparent.TransparentNodeDescriptor> e : Eln.transparentNodeItem.all().entrySet())
            e.getValue().setParent(e.getValue().parentItem, e.getKey());
        for (var reg : List.of(Eln.sharedItem, Eln.sharedItemStackOne))
            for (Map.Entry<Integer, mods.eln.generic.GenericItemUsingDamageDescriptor> e : reg.all().entrySet())
                e.getValue().setParent(e.getValue().parentItem, e.getKey());
    }

    static void registerShared(mods.eln.node.DescriptorRegistry<mods.eln.generic.GenericItemUsingDamageDescriptor> reg, String legacy, int stack) {
        for (Map.Entry<Integer, mods.eln.generic.GenericItemUsingDamageDescriptor> e : reg.all().entrySet()) {
            int id = e.getKey();
            mods.eln.generic.GenericItemUsingDamageDescriptor d = e.getValue();
            ALL_ITEMS.add(ITEMS.registerItem(nameOf(legacy, id), p -> {
                mods.eln.generic.ElnItem item = new mods.eln.generic.ElnItem(p, d);
                d.parentItem = item;
                d.parentItemDamage = id;
                Eln.itemsByName.putIfAbsent(d.name, item); // first wins: "Signal Switch" is 6081 (gate source) as in 1.12
                return item;
            }, p -> p.stacksTo(stack)));
        }
    }

    public static void register(IEventBus modBus) {
        for (Map.Entry<Integer, SixNodeDescriptor> e : Eln.sixNodeItem.all().entrySet()) {
            int id = e.getKey();
            SixNodeDescriptor d = e.getValue();
            ALL_ITEMS.add(ITEMS.registerItem(nameOf("eln:six_node", id), p -> {
                SixNodeItem item = new SixNodeItem(p, d);
                // only the fields here: setParent overrides make ItemStacks (wiki entries...), which can't exist
                // during registration; they run in afterRegistration()
                d.parentItem = item;
                d.parentItemDamage = id;
                Eln.itemsByName.putIfAbsent(d.name, item); // first wins: "Signal Switch" is 6081 (gate source) as in 1.12
                return item;
            }));
        }
        for (Map.Entry<Integer, mods.eln.node.transparent.TransparentNodeDescriptor> e : Eln.transparentNodeItem.all().entrySet()) {
            int id = e.getKey();
            mods.eln.node.transparent.TransparentNodeDescriptor d = e.getValue();
            String name = nameOf("eln:transparent_node", id);
            // (a device may bring its own block class and properties: the FE exporter's baked model)
            DeferredBlock<mods.eln.node.transparent.TransparentNodeBlock> block = BLOCKS.registerBlock(name, d::newBlock, d::blockProperties);
            TRANSPARENT_BLOCKS.add(block);
            ALL_ITEMS.add(ITEMS.registerItem(name, p -> {
                mods.eln.node.transparent.TransparentNodeItem item = new mods.eln.node.transparent.TransparentNodeItem(p, d, block::get);
                d.parentItem = item;
                d.parentItemDamage = id;
                Eln.itemsByName.putIfAbsent(d.name, item); // first wins: "Signal Switch" is 6081 (gate source) as in 1.12
                return item;
            }));
        }
        for (Map.Entry<Integer, mods.eln.ore.OreDescriptor> e : mods.eln.registry.batch.Wp12cContent.ores.all().entrySet()) {
            int id = e.getKey();
            mods.eln.ore.OreDescriptor d = e.getValue();
            String name = nameOf("eln:ore", id);
            // 1.12 OreBlock: Material.ROCK, hardness 3, resistance 5 (pickaxe, any level: data tag mineable/pickaxe)
            DeferredBlock<mods.eln.ore.OreBlock> block = BLOCKS.registerBlock(name, p -> {
                mods.eln.ore.OreBlock b = new mods.eln.ore.OreBlock(p, d);
                d.block = b;
                return b;
            }, name.startsWith("deepslate_")   // (as vanilla's deepslate ores: darker, harder, deepslate sounds)
                ? p -> p.mapColor(MapColor.DEEPSLATE).strength(4.5f, 5.0f).requiresCorrectToolForDrops().sound(SoundType.DEEPSLATE)
                : p -> p.mapColor(MapColor.STONE).strength(3.0f, 5.0f).requiresCorrectToolForDrops().sound(SoundType.STONE));
            ALL_ITEMS.add(ITEMS.registerItem(name, p -> {
                mods.eln.ore.OreItem item = new mods.eln.ore.OreItem(block.get(), p);
                d.parentItem = item;
                d.parentItemDamage = id;
                Eln.itemsByName.putIfAbsent(d.name, item); // first wins: "Signal Switch" is 6081 (gate source) as in 1.12
                return item;
            }));
        }
        registerShared(Eln.sharedItem, "eln:shared_item", 64);
        registerShared(Eln.sharedItemStackOne, "eln:shared_item_stack_one", 1);
        // 1.12 itemCreativeTab: an item only to be the tab's icon (texture elncreativetab), not listed in the tab
        DeferredItem<Item> tabIcon = ITEMS.registerSimpleItem("item_creative_tab");
        ALL_ITEMS.add(tabIcon);
        ALL_ITEMS.add(PIPE_KIT_IRON);   // (pipes, 26.x)
        ALL_ITEMS.add(PIPE_KIT_ALLOY);
        ALL_ITEMS.add(PIPE_KIT_LARGE_ALLOY);
        RETIRED_ITEMS.add(PIPE_KIT_LARGE_ALLOY);   // (an alloy kit set to XL light since 2026-12-05; kept for old saves)
        ALL_ITEMS.add(PIPE_VALVE);
        ALL_ITEMS.add(PIPE_CONTROL_VALVE);
        ALL_ITEMS.add(PIPE_THROTTLE_VALVE);
        ALL_ITEMS.add(PIPE_ADAPTER);
        ALL_ITEMS.add(PIPE_SAFETY_VALVE);
        ALL_ITEMS.add(PIPE_PURGE_VALVE);
        ALL_ITEMS.add(PIPE_BREATHER_VALVE);
        ALL_ITEMS.add(PIPE_PRESSURE_SENSOR);
        ALL_ITEMS.add(PIPE_TEMPERATURE_SENSOR);
        ALL_ITEMS.add(PIPE_QUALITY_SENSOR);
        ALL_ITEMS.add(PIPE_BUS_SENSOR);
        ALL_ITEMS.add(PIPE_PRESSURE_VALVE);
        ALL_ITEMS.add(BATTERY_BELT);
        ALL_ITEMS.add(HEADLAMP);
        ALL_ITEMS.addAll(CABLE_KITS);   // (voxel cables, 26.x)
        ALL_ITEMS.add(TOOLBAG);
        ALL_ITEMS.add(CHISEL);
        ALL_ITEMS.add(HANDBOOK);
        ALL_ITEMS.add(FIELD_BUS_CABLE);
        ALL_ITEMS.add(WINDING);
        ALL_ITEMS.add(OVERHEAD_CABLE);
        ALL_ITEMS.add(POLE_TRANSFORMER);
        ALL_ITEMS.add(STREETLIGHT);
        ALL_ITEMS.add(POLE_ANCHOR);
        ALL_ITEMS.add(RAW_LEAD);
        ALL_ITEMS.add(RAW_TUNGSTEN);
        ALL_ITEMS.add(CHARCOAL_NUGGET);
        ALL_ITEMS.add(CAPACITOR_CELL);
        ALL_ITEMS.add(SULFUR_DUST);
        ALL_ITEMS.add(SOUL_DUST);
        ALL_ITEMS.add(RAW_RUBBER);
        ALL_ITEMS.add(RUBBER_COMPOUND);
        ALL_ITEMS.add(CARBON_BLACK);
        ALL_ITEMS.add(CARBON_BLACK_COMPOUND);
        TABS.register("eln", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.eln"))
            .icon(() -> new ItemStack(tabIcon.get()))
            .displayItems((params, out) -> {
                ALL_ITEMS.forEach(i -> {
                    if (i != tabIcon && !RETIRED_ITEMS.contains(i) && !mods.eln.node.DescriptorRegistry.isHiddenItem(i.get())) out.accept(i.get()); // 1.12 addWithoutRegistry
                });
                // JEI lists what the tabs list: TAB_EXTRAS too, so their information pages can be found (JeiPages)
                TAB_EXTRAS.forEach(i -> out.accept(i.get()));
            })
            .build());
        DATA_COMPONENTS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        RECIPE_SERIALIZERS.register(modBus);
        ENTITY_TYPES.register(modBus);
        MENUS.register(modBus);
        TABS.register(modBus);
    }
}
