package mods.eln.registry.batch;

import mods.eln.ElnContent;
import mods.eln.item.electricalitem.ElectricalArmor;
import mods.eln.registry.ElnRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.neoforged.neoforge.registries.DeferredItem;

import java.util.EnumMap;
import java.util.Map;

/**
 * Device batch Wp12d (26.x port, split from 1.12 Wp12Content): the E-Coal armour (energy instead of armour points, see
 * ElectricalArmor), 1.12 registry names kept (eln:e_coal_helmet ... eln:e_coal_boots); armour texture: equipment asset
 * eln:ecoal (client, P3). 1.12's copper tools and armour are dropped: vanilla has them (Baughn, 2026-10-11).
 */
public class Wp12dContent implements ElnContent {
    public static DeferredItem<ElectricalArmor> helmetECoal, plateECoal, legsECoal, bootsECoal;

    /**
     * 1.12 E-Coal: durability 10, enchantability 0 (ElectricalArmor.getItemEnchantability), not repairable; no armour
     * points (1.12 ISpecialArmor ignored them: protection is the energy ratio). 1.21.1: a registered armour material,
     * its texture textures/models/armor/ecoal_layer_1/2.png.
     */
    static final net.minecraft.core.Holder<ArmorMaterial> ECOAL = ElnRegistry.ARMOR_MATERIALS.register("ecoal", () -> {
        Map<ArmorItem.Type, Integer> defense = new EnumMap<>(ArmorItem.Type.class);
        for (ArmorItem.Type t : ArmorItem.Type.values()) defense.put(t, 0);
        return new ArmorMaterial(defense, 0, SoundEvents.ARMOR_EQUIP_GENERIC, () -> net.minecraft.world.item.crafting.Ingredient.EMPTY,
            java.util.List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath("eln", "ecoal"))), 0.0F, 0.0F);
    });

    @Override
    public void preInit() {
        registerArmor();
    }

    static DeferredItem<Item> item(String name, java.util.function.UnaryOperator<Item.Properties> props) {
        DeferredItem<Item> i = ElnRegistry.ITEMS.registerItem(name, Item::new, props);
        ElnRegistry.ALL_ITEMS.add(i);
        return i;
    }

    static DeferredItem<ElectricalArmor> eCoal(String name, ArmorItem.Type type, int armor, int armorMarge) {
        double energyPerDamage = 500;
        DeferredItem<ElectricalArmor> i = ElnRegistry.ITEMS.registerItem(name, p -> new ElectricalArmor(ECOAL, type, p,
            (armor + armorMarge) * energyPerDamage, 250.0, // energyStorage, chargePower
            armor / 20.0, armor * energyPerDamage, // ratioMax, ratioMaxEnergy
            energyPerDamage), p -> p.durability(type.getDurability(10)));
        ElnRegistry.ALL_ITEMS.add(i);
        return i;
    }

    public static void registerArmor() {
        // 1.7.10 E-Coal armour points {2, 6, 5, 2} (helmet, chest, legs, boots) became the energy ratios
        helmetECoal = eCoal("e_coal_helmet", ArmorItem.Type.HELMET, 2, 1);
        plateECoal = eCoal("e_coal_chestplate", ArmorItem.Type.CHESTPLATE, 6, 2);
        legsECoal = eCoal("e_coal_leggings", ArmorItem.Type.LEGGINGS, 5, 2);
        bootsECoal = eCoal("e_coal_boots", ArmorItem.Type.BOOTS, 2, 1);
    }
}
