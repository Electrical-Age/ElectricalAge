package mods.eln.transfer;

import mods.eln.transfer.access.ItemAccess;
import mods.eln.transfer.energy.EnergyHandler;
import mods.eln.transfer.fluid.FluidResource;
import mods.eln.transfer.item.ItemResource;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.ItemCapability;
import org.jetbrains.annotations.Nullable;

/**
 * EA's capabilities over its transfer API, named as 26.x's Capabilities.Fluid/Energy/Item. EA blocks and items
 * provide them; {@link mods.eln.transfer.bridge.CapabilityBridge} offers them to other mods as 21.1's
 * IFluidHandler/IItemHandler/IEnergyStorage and answers them for other mods' blocks and items from those.
 */
public final class Capabilities {
    private Capabilities() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("eln", path);
    }

    @SuppressWarnings("unchecked")
    private static <T> Class<T> cls(Class<?> c) {
        return (Class<T>) c;
    }

    public static final class Fluid {
        public static final BlockCapability<ResourceHandler<FluidResource>, @Nullable Direction> BLOCK =
            BlockCapability.createSided(id("fluid_handler"), cls(ResourceHandler.class));
        public static final ItemCapability<ResourceHandler<FluidResource>, ItemAccess> ITEM =
            ItemCapability.create(id("fluid_handler"), cls(ResourceHandler.class), ItemAccess.class);

        private Fluid() {
        }
    }

    public static final class Energy {
        public static final BlockCapability<EnergyHandler, @Nullable Direction> BLOCK =
            BlockCapability.createSided(id("energy_handler"), EnergyHandler.class);
        public static final ItemCapability<EnergyHandler, ItemAccess> ITEM =
            ItemCapability.create(id("energy_handler"), EnergyHandler.class, ItemAccess.class);

        private Energy() {
        }
    }

    public static final class Item {
        public static final BlockCapability<ResourceHandler<ItemResource>, @Nullable Direction> BLOCK =
            BlockCapability.createSided(id("item_handler"), cls(ResourceHandler.class));
        public static final ItemCapability<ResourceHandler<ItemResource>, ItemAccess> ITEM =
            ItemCapability.create(id("item_handler"), cls(ResourceHandler.class), ItemAccess.class);

        private Item() {
        }
    }
}
