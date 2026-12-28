package mods.eln.robotics;

import mods.eln.Eln;
import mods.eln.ElnContent;
import mods.eln.i18n.I18N;
import mods.eln.registry.ElnRegistry;
import mods.eln.robotics.bogie.RobotBogie;
import mods.eln.robotics.bogie.RobotBogieItem;
import mods.eln.robotics.bogie.RobotMenu;
import mods.eln.robotics.bogie.RobotPendantItem;
import mods.eln.robotics.computer.ChipItem;
import mods.eln.robotics.computer.ComputerDescriptor;
import mods.eln.robotics.computer.ComputerStore;
import mods.eln.robotics.computer.FloppyItem;
import mods.eln.robotics.computer.ProgramDiskItem;
import mods.eln.robotics.computer.hw.ComputerPool;
import mods.eln.robotics.module.ModuleType;
import mods.eln.robotics.module.RobotModuleItem;
import mods.eln.robotics.rail.RailDockBlock;
import mods.eln.robotics.rail.RailDockEntity;
import mods.eln.robotics.rail.RailDockItem;
import mods.eln.robotics.rail.RailFeederDescriptor;
import mods.eln.robotics.rail.RailGraphData;
import mods.eln.robotics.rail.RailNet;
import mods.eln.robotics.rail.RobotRailBlock;
import mods.eln.robotics.rail.RobotRailItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Robotics: the computer (a transparent node, eln-ids.json id 5568) with its chips and floppies, and the robots with their
 * rails. Kept in one package with its own registers, so it can move to a subproject; its payload is in network.ElnNet. The
 * first servo layer (group 86, the Linear Servo Drive) was removed: docs/persistence.md.
 */
public final class Robotics implements ElnContent {
    /** The computer's descriptor key (sub + (id << 6)): group 87. */
    public static final int COMPUTER_ID = 0 + (87 << 6);
    /** The Rail Feeder's. */
    public static final int RAIL_FEEDER_ID = 1 + (87 << 6);

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Eln.MODID);

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Eln.MODID);

    /** The robots' rails (robotics v2). */
    public static final DeferredBlock<RobotRailBlock> ROBOT_RAIL = BLOCKS.registerBlock("robot_rail", RobotRailBlock::new,
        p -> p.mapColor(MapColor.METAL).strength(1.5f, 6f).sound(SoundType.METAL).noOcclusion());
    public static final DeferredItem<RobotRailItem> ROBOT_RAIL_ITEM = ITEMS.registerItem("robot_rail", p -> new RobotRailItem(ROBOT_RAIL.get(), p.useBlockDescriptionPrefix()));

    /** Where robots load and unload. */
    public static final DeferredBlock<RailDockBlock> RAIL_DOCK = BLOCKS.registerBlock("rail_dock", RailDockBlock::new,
        p -> p.mapColor(MapColor.METAL).strength(3f, 6f).sound(SoundType.METAL).requiresCorrectToolForDrops());
    public static final DeferredItem<RailDockItem> RAIL_DOCK_ITEM = ITEMS.registerItem("rail_dock", p -> new RailDockItem(RAIL_DOCK.get(), p.useBlockDescriptionPrefix()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RailDockEntity>> RAIL_DOCK_ENTITY =
        ElnRegistry.BLOCK_ENTITIES.register("rail_dock", () -> new BlockEntityType<>(RailDockEntity::new, RAIL_DOCK.get()));

    /** A robot. Its motion is its own packet, so no vanilla position sync (no update interval, no deltas). */
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, Eln.MODID);
    public static final DeferredHolder<EntityType<?>, EntityType<RobotBogie>> ROBOT_BOGIE = ENTITY_TYPES.register("robot_bogie",
        () -> EntityType.Builder.<RobotBogie>of(RobotBogie::new, MobCategory.MISC)
            .sized(RobotBogie.SIZE, RobotBogie.SIZE).noLootTable().fireImmune()
            .clientTrackingRange(16).noUpdateInterval().dontTrackDeltas()
            .build(ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(Eln.MODID, "robot_bogie"))));
    public static final DeferredItem<RobotBogieItem> ROBOT_BOGIE_ITEM = ITEMS.registerItem("robot_bogie", RobotBogieItem::new);
    public static final DeferredItem<RobotPendantItem> ROBOT_PENDANT = ITEMS.registerItem("robot_pendant", RobotPendantItem::new);
    /** What bolts onto a robot. */
    public static final DeferredItem<RobotModuleItem> CHASSIS_FRAME = ITEMS.registerItem("chassis_frame", p -> new RobotModuleItem(ModuleType.FRAME, p));
    public static final DeferredItem<RobotModuleItem> CRATE_BAY = ITEMS.registerItem("crate_bay", p -> new RobotModuleItem(ModuleType.CRATE, p));
    public static final DeferredItem<RobotModuleItem> TELESCOPIC_MAST = ITEMS.registerItem("telescopic_mast", p -> new RobotModuleItem(ModuleType.MAST, p));
    public static final DeferredItem<RobotModuleItem> ROBOT_SAW = ITEMS.registerItem("robot_saw", p -> new RobotModuleItem(ModuleType.SAW, p));
    /** A robot's controls. */
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Eln.MODID);
    public static final DeferredHolder<MenuType<?>, MenuType<RobotMenu>> ROBOT_MENU = MENUS.register("robot", () -> new MenuType<>(RobotMenu::new, FeatureFlags.DEFAULT_FLAGS));

    /** The computer's chips and floppies. */
    public static final DeferredItem<ChipItem> RAM_CHIP = ITEMS.registerItem("ram_chip", p -> new ChipItem(ChipItem.Kind.RAM, p));
    public static final DeferredItem<ChipItem> JANET_ROM = ITEMS.registerItem("janet_rom_chip", p -> new ChipItem(ChipItem.Kind.JANET, p));
    public static final DeferredItem<ChipItem> BOOT_ROM = ITEMS.registerItem("boot_rom_chip", p -> new ChipItem(ChipItem.Kind.BOOT, p));
    public static final DeferredItem<FloppyItem> FLOPPY_DISK = ITEMS.registerItem("floppy_disk", FloppyItem::new);
    public static final DeferredItem<ProgramDiskItem> APPLICATIONS_DISK = ITEMS.registerItem("applications_disk",
        p -> new ProgramDiskItem("applications", "Includes a mouse tutorial, Calculator, BBS, Snake, and Gorillas.", p));

    /** Its descriptors, before EA registers its device items. */
    @Override
    public void preInit() {
        Eln.transparentNodeItem.addDescriptor(COMPUTER_ID, new ComputerDescriptor(I18N.TR_NAME(I18N.Type.NONE, "Computer"), "computer"));
        Eln.transparentNodeItem.addDescriptor(RAIL_FEEDER_ID, new RailFeederDescriptor(I18N.TR_NAME(I18N.Type.NONE, "Rail Feeder"), "railfeeder"));
    }

    /** Computers' threads stop and their files are written before the server is gone. */
    @Override
    public void serverStopped() {
        ComputerPool.shutdown();
        ComputerStore.serverStopped();
        RailNet.clear();
    }

    /** Its items; they join EA's tab. */
    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        ENTITY_TYPES.register(modBus);
        MENUS.register(modBus);
        RailGraphData.register();
        RailNet.register();
        modBus.addListener(net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent.class, e ->
            e.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.Item.BLOCK, RAIL_DOCK_ENTITY.get(), (dock, side) -> dock.items));
        ElnRegistry.ALL_ITEMS.add(ROBOT_RAIL_ITEM);
        ElnRegistry.ALL_ITEMS.add(RAIL_DOCK_ITEM);
        ElnRegistry.ALL_ITEMS.add(ROBOT_BOGIE_ITEM);
        ElnRegistry.ALL_ITEMS.add(ROBOT_PENDANT);
        ElnRegistry.ALL_ITEMS.add(CHASSIS_FRAME);
        ElnRegistry.ALL_ITEMS.add(CRATE_BAY);
        ElnRegistry.ALL_ITEMS.add(TELESCOPIC_MAST);
        ElnRegistry.ALL_ITEMS.add(ROBOT_SAW);
        ElnRegistry.ALL_ITEMS.add(RAM_CHIP);
        ElnRegistry.ALL_ITEMS.add(JANET_ROM);
        ElnRegistry.ALL_ITEMS.add(BOOT_ROM);
        ElnRegistry.ALL_ITEMS.add(FLOPPY_DISK);
        ElnRegistry.ALL_ITEMS.add(APPLICATIONS_DISK);
    }
}
