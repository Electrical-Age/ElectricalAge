package mods.eln.datagen;

import mods.eln.Eln;
import mods.eln.misc.OreDictTags;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.data.ItemTagsProvider;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Item tags: EA's items in the tags of their 1.12 ore dictionary names (OreDictTags.EA_ENTRIES, recorded by the
 * addToOre calls of Wp12a/Wp12c), and each c:group/x tag in its c:group parent (convention tags).
 */
public class ElnItemTags extends ItemTagsProvider {
    public ElnItemTags(PackOutput output, CompletableFuture<HolderLookup.Provider> lookup) {
        super(output, lookup, Eln.MODID);
    }

    static Item itemOf(Object descriptor) {
        if (descriptor instanceof mods.eln.generic.GenericItemUsingDamageDescriptor d) return d.parentItem;
        if (descriptor instanceof mods.eln.generic.GenericItemBlockUsingDamageDescriptor d) return d.parentItem;
        throw new IllegalStateException("ElnItemTags: no item for " + descriptor);
    }

    @Override
    protected void addTags(HolderLookup.Provider registries) {
        for (Map.Entry<String, List<Object>> e : OreDictTags.EA_ENTRIES.entrySet()) {
            TagKey<Item> tag = OreDictTags.tag(e.getKey());
            var appender = tag(tag);
            for (Object d : e.getValue()) {
                Item item = itemOf(d);
                appender.add(ResourceKey.create(Registries.ITEM, BuiltInRegistries.ITEM.getKey(item)));
            }
            Identifier id = tag.location();
            int slash = id.getPath().indexOf('/');
            if (id.getNamespace().equals("c") && slash > 0) {
                TagKey<Item> parent = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", id.getPath().substring(0, slash)));
                tag(parent).addTag(tag);
            }
        }
        // what EA's recipes take for a plate (OreDictTags.recipeTag): its own plates; a modpack may add others
        for (Map.Entry<String, List<Object>> e : OreDictTags.EA_ENTRIES.entrySet()) {
            String id = OreDictTags.tagId(e.getKey());
            if (!id.startsWith("c:plates/")) continue;
            TagKey<Item> hq = OreDictTags.highQualityPlates(id.substring("c:plates/".length()));
            for (Object d : e.getValue()) tag(hq).add(ResourceKey.create(Registries.ITEM, BuiltInRegistries.ITEM.getKey(itemOf(d))));
            tag(itemTag("eln", "high_quality_plates")).addTag(hq);
        }
        // tungsten ore is also a convention ore (Baughn 2026-10-24), so other mods (and the X-ray scanner) see it; its
        // dust and ingot stay EA-private, as 1.12's dictionary.tungsten=false
        tag(itemTag("c", "ores/tungsten")).add(key(BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("eln", "tungsten_ore")).asItem()));
        tag(itemTag("c", "ores")).addTag(itemTag("c", "ores/tungsten"));
        // sulfur dust is a convention dust, so EA's rubber takes any mod's sulfur and other mods take EA's (Baughn 2026-12-03)
        tag(itemTag("c", "dusts/sulfur")).add(key(mods.eln.registry.ElnRegistry.SULFUR_DUST.get()));
        tag(itemTag("c", "dusts")).addTag(itemTag("c", "dusts/sulfur"));
        // the X-ray scanner's filters (XRayFilter): coal is what coal ore drops, but has no convention tag of its own
        tag(itemTag("eln", "ore_drops/coal")).add(key(net.minecraft.world.item.Items.COAL));
        // E-Coal armour takes armour enchantments (Baughn 2026-11-07): the per-slot enchantable tags, durability and
        // equippable ones (Unbreaking, Mending, curses), not the armour tags themselves (they'd make it trimmable too)
        armourEnchantable(net.minecraft.tags.ItemTags.HEAD_ARMOR_ENCHANTABLE, "e_coal_helmet");
        armourEnchantable(net.minecraft.tags.ItemTags.CHEST_ARMOR_ENCHANTABLE, "e_coal_chestplate");
        armourEnchantable(net.minecraft.tags.ItemTags.LEG_ARMOR_ENCHANTABLE, "e_coal_leggings");
        armourEnchantable(net.minecraft.tags.ItemTags.FOOT_ARMOR_ENCHANTABLE, "e_coal_boots");
        notOnTrailers();
    }

    /** What isn't used on a trailer's deck (BedRules): it would act on the plot the deck's blocks really stand in, or place an entity there. */
    private void notOnTrailers() {
        var t = tag(mods.eln.bed.BedRules.NOT_ON_TRAILERS);
        for (var in : List.of(net.minecraft.tags.ItemTags.BEDS, net.minecraft.tags.ItemTags.SAPLINGS, net.minecraft.tags.ItemTags.BOATS, net.minecraft.tags.ItemTags.CHEST_BOATS)) t.addTag(in);
        for (String id : ("dragon_egg scaffolding firework_rocket respawn_anchor lodestone end_crystal ender_eye end_portal_frame flint_and_steel fire_charge tnt piston sticky_piston water_bucket lava_bucket powder_snow_bucket "
            + "cod_bucket salmon_bucket tropical_fish_bucket pufferfish_bucket axolotl_bucket tadpole_bucket ice item_frame glow_item_frame painting armor_stand minecart chest_minecart "
            + "furnace_minecart hopper_minecart tnt_minecart command_block_minecart bamboo chorus_flower red_mushroom brown_mushroom lead").split(" ")) t.add(vanilla(id));
        for (String id : ("auto_miner ground_radar ground_radar_with_goggles utility_pole utility_pole_w_dc_dc_converter robot_rail rail_dock rail_feeder robot_bogie tank_loading_station "
            + "iron_tank_minecart alloy_tank_minecart electric_bike terrain_bike quad_bike quad_bike_trailer quadcopter vehicle_power_post "
            + "crude_oil_bucket heavyoil_bucket diesel_bucket gasoline_bucket residue_bucket latex_bucket").split(" ")) {
            var k = Identifier.fromNamespaceAndPath("eln", id);
            if (!BuiltInRegistries.ITEM.containsKey(k)) throw new IllegalStateException("not_on_trailers: no item " + k);
            t.add(ResourceKey.create(Registries.ITEM, k));
        }
        // (these two exist only with trainmod; one missing required entry would empty the whole tag)
        for (String id : List.of("iron_pressure_tank_car", "alloy_pressure_tank_car")) t.addOptional(ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("eln", id)));
        for (String id : ("stasis_tower stasis_tower_segment lance_core temporal_accelerator chronal_accelerator chronal_damper wild_resonator rift_quern field_wagon_dock stilled_water stilled_lava").split(" "))
            t.addOptional(ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("stasisdelvers", id)));
        for (String kind : List.of("waystones", "sharestones", "portstones")) t.addOptionalTag(itemTag("waystones", kind));
        t.addOptional(ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("waystones", "warp_plate")));
    }

    private static ResourceKey<Item> vanilla(String id) {
        return ResourceKey.create(Registries.ITEM, Identifier.withDefaultNamespace(id));
    }

    void armourEnchantable(TagKey<Item> slot, String path) {
        var k = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("eln", path));
        tag(slot).add(k);
        tag(net.minecraft.tags.ItemTags.DURABILITY_ENCHANTABLE).add(k);
        tag(net.minecraft.tags.ItemTags.EQUIPPABLE_ENCHANTABLE).add(k);
    }

    static TagKey<Item> itemTag(String ns, String path) {
        return TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(ns, path));
    }

    static ResourceKey<Item> key(Item item) {
        return ResourceKey.create(Registries.ITEM, BuiltInRegistries.ITEM.getKey(item));
    }
}
