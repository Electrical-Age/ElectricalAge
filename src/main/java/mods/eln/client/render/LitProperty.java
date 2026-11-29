package mods.eln.client.render;

import mods.eln.generic.ElnItem;
import mods.eln.item.electricalitem.ElectricalLampItem;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/**
 * R5: item property `eln:lit` (1 for a flashlight that is on; 1.12 ElectricalLampItem drew its "on" icon). 1.21.1:
 * an item property its models test in their overrides.
 */
public final class LitProperty {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("eln", "lit");

    private LitProperty() {
    }

    /** Client setup (enqueued): the property on every EA flashlight. */
    public static void register() {
        for (var h : mods.eln.registry.ElnRegistry.ALL_ITEMS) {
            Item item = h.get();
            if (item instanceof ElnItem i && i.descriptor instanceof ElectricalLampItem)
                ItemProperties.register(item, ID, (stack, level, owner, seed) ->
                    stack.getItem() instanceof ElnItem e && e.descriptor instanceof ElectricalLampItem lamp && lamp.isLit(stack) ? 1 : 0);
        }
    }
}
