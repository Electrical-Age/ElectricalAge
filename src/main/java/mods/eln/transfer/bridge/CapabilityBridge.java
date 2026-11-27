package mods.eln.transfer.bridge;

import mods.eln.transfer.Capabilities;
import mods.eln.transfer.access.ItemAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.function.Predicate;

/**
 * Joins EA's capabilities ({@link Capabilities}) and NeoForge 21.1's. EA blocks and items (namespace "eln") offer
 * theirs to other mods as IFluidHandler / IItemHandler / IEnergyStorage; every other block and item answers EA's
 * capabilities from those, so EA code finds other mods' tanks, chests and energy storage with its usual lookups.
 * The two sets don't overlap, so a lookup never comes back to where it started.
 */
public final class CapabilityBridge {
    private static final String NS = "eln";
    private static final net.neoforged.neoforge.capabilities.BlockCapability<IFluidHandler, net.minecraft.core.Direction> NF_FLUID =
        net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK;
    private static final net.neoforged.neoforge.capabilities.BlockCapability<IItemHandler, net.minecraft.core.Direction> NF_ITEM =
        net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK;
    private static final net.neoforged.neoforge.capabilities.BlockCapability<IEnergyStorage, net.minecraft.core.Direction> NF_ENERGY =
        net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK;

    private CapabilityBridge() {
    }

    private static Block[] blocks(Predicate<String> namespace) {
        return BuiltInRegistries.BLOCK.entrySet().stream().filter(e -> namespace.test(e.getKey().location().getNamespace()))
            .map(java.util.Map.Entry::getValue).toArray(Block[]::new);
    }

    private static Item[] items(Predicate<String> namespace) {
        return BuiltInRegistries.ITEM.entrySet().stream().filter(e -> namespace.test(e.getKey().location().getNamespace()))
            .map(java.util.Map.Entry::getValue).toArray(Item[]::new);
    }

    /** Call last in EA's RegisterCapabilitiesEvent listener. */
    public static void register(RegisterCapabilitiesEvent e) {
        Block[] ea = blocks(NS::equals), others = blocks(ns -> !NS.equals(ns));
        Item[] eaItems = items(NS::equals), otherItems = items(ns -> !NS.equals(ns));

        // EA blocks -> other mods
        e.registerBlock(NF_FLUID, (level, pos, state, be, side) -> {
            var h = level.getCapability(Capabilities.Fluid.BLOCK, pos, state, be, side);
            return h == null ? null : h instanceof ForeignFluidHandler f ? f.handler() : new ExposedFluidHandler(h);
        }, ea);
        e.registerBlock(NF_ITEM, (level, pos, state, be, side) -> {
            var h = level.getCapability(Capabilities.Item.BLOCK, pos, state, be, side);
            return h == null ? null : h instanceof ForeignItemHandler f ? f.handler() : new ExposedItemHandler(h);
        }, ea);
        e.registerBlock(NF_ENERGY, (level, pos, state, be, side) -> {
            var h = level.getCapability(Capabilities.Energy.BLOCK, pos, state, be, side);
            return h == null ? null : h instanceof ForeignEnergyHandler f ? f.storage() : new ExposedEnergyStorage(h);
        }, ea);

        // other blocks -> EA
        e.registerBlock(Capabilities.Fluid.BLOCK, (level, pos, state, be, side) -> {
            var h = level.getCapability(NF_FLUID, pos, state, be, side);
            return h == null ? null : h instanceof ExposedFluidHandler x ? x.handler() : new ForeignFluidHandler(h);
        }, others);
        e.registerBlock(Capabilities.Item.BLOCK, (level, pos, state, be, side) -> {
            var h = level.getCapability(NF_ITEM, pos, state, be, side);
            return h == null ? null : h instanceof ExposedItemHandler x ? x.handler() : new ForeignItemHandler(h);
        }, others);
        e.registerBlock(Capabilities.Energy.BLOCK, (level, pos, state, be, side) -> {
            var h = level.getCapability(NF_ENERGY, pos, state, be, side);
            return h == null ? null : h instanceof ExposedEnergyStorage x ? x.handler() : new ForeignEnergyHandler(h);
        }, others);

        // EA items -> other mods (the handlers change the stack they are asked about, as 21.1 item handlers do)
        e.registerItem(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM, (stack, v) -> {
            var h = ItemAccess.forStack(stack).getCapability(Capabilities.Energy.ITEM);
            return h == null ? null : new ExposedEnergyStorage(h);
        }, eaItems);
        e.registerItem(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.ITEM, (stack, v) -> {
            var h = ItemAccess.forStack(stack).getCapability(Capabilities.Item.ITEM);
            return h == null ? null : new ExposedItemHandler(h);
        }, eaItems);

        // other items -> EA (on the access's capability stack: the live stack where there is one)
        e.registerItem(Capabilities.Energy.ITEM, (stack, access) -> {
            var h = stack.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM);
            return h == null ? null : new ForeignEnergyHandler(h);
        }, otherItems);
        e.registerItem(Capabilities.Item.ITEM, (stack, access) -> {
            var h = stack.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.ITEM);
            return h == null ? null : new ForeignItemHandler(h);
        }, otherItems);
    }
}
