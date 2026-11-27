package mods.eln.client.render;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.21.1 backport: the client extensions of EA's items, in one registration per item (NeoForge allows only one):
 * the 3D draw (ElnItemRenderer) for items with one, and the drill's steady first-person hold (DrillSpin).
 */
public final class ElnItemExtensions {
    private ElnItemExtensions() {
    }

    /** Set by DrillSpin: is this item a drill, and its hand transform. */
    public interface Hold {
        boolean isDrill(Item item);

        boolean transform(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.world.entity.HumanoidArm arm,
                          net.minecraft.world.item.ItemStack stack, float partial, float equip);
    }

    public static Hold hold;

    public static void register(RegisterClientExtensionsEvent e) {
        List<Item> drawn = new ArrayList<>(), drills = new ArrayList<>();
        for (var h : mods.eln.registry.ElnRegistry.ALL_ITEMS) {
            Item item = h.get();
            if (hold != null && hold.isDrill(item)) drills.add(item);
            else if (ElnItemRenderer.drawn(item) != null) drawn.add(item);
        }
        if (!drawn.isEmpty()) e.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return ElnItemRenderer.get();
            }
        }, drawn.toArray(new Item[0]));
        if (!drills.isEmpty()) e.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return ElnItemRenderer.get();
            }

            @Override
            public boolean applyForgeHandTransform(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.player.LocalPlayer player,
                                                   net.minecraft.world.entity.HumanoidArm arm, net.minecraft.world.item.ItemStack stack,
                                                   float partial, float equip, float swing) {
                return hold.transform(pose, arm, stack, partial, equip);
            }
        }, drills.toArray(new Item[0]));
    }
}
