package mods.eln.datagen;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import mods.eln.Eln;
import mods.eln.generic.GenericItemBlockUsingDamageDescriptor;
import mods.eln.generic.GenericItemUsingDamageDescriptor;
import mods.eln.generic.IDescriptorItem;
import mods.eln.registry.ElnRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.DataProvider;
import net.minecraft.data.PackOutput;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Client item definitions, item models, block states and block models (P3 R1). Items get the flat icon 1.12 showed
 * (the descriptor's 1.7.10 icon name, in textures/items or textures/blocks; both directories are stitched into the item
 * and block atlases by assets/minecraft/atlases/*.json, which extend the vanilla atlases). Node, ghost and light blocks are drawn by block-entity renderers or not at all:
 * a particle-only model. Ores are cubes; energy converters are the 1.12 cube (front fixed for now).
 */
public class ElnModels implements DataProvider {
    static final Set<String> HANDHELD = Set.of();

    final PackOutput output;
    final List<String> missing = new ArrayList<>();

    public ElnModels(PackOutput output) {
        this.output = output;
    }

    static boolean textureExists(String tex) {
        return Eln.class.getClassLoader().getResource("assets/eln/textures/" + tex + ".png") != null;
    }

    /** "items/x" or "blocks/x" for an icon name (with or without "eln:"), items first; null if neither exists. */
    static String iconTexture(String icon, boolean blockFirst) {
        if (icon == null) return null;
        String n = icon.startsWith("eln:") ? icon.substring(4) : icon;
        String[] order = blockFirst ? new String[]{"blocks/", "items/"} : new String[]{"items/", "blocks/"};
        for (String dir : order) if (textureExists(dir + n)) return dir + n;
        return null;
    }

    String itemTexture(String name, Item item) {
        // the redrawn icon set: textures/item/<registry id>.png (the schematic set overrides the same paths in a pack)
        if (textureExists("item/" + name)) return "item/" + name;
        if (name.endsWith("_transmitter") && name.startsWith("pipe_")) return itemTexture(name.replace("_transmitter", "_sensor"), item);   // (the pipe sensor devices: their items' icons)
        if (name.endsWith("_tank") && !name.contains("battery")) return itemTexture("small_passive_thermal_dissipator", item);   // (until their own icons)
        if (item instanceof IDescriptorItem di) {
            Object d = di.getEaDescriptor();
            if (d instanceof GenericItemUsingDamageDescriptor g) return iconTexture(g.getIconName(), false);
            if (d instanceof GenericItemBlockUsingDamageDescriptor b) return iconTexture(b.getIconName(), true);
        }
        String t = iconTexture(name, false);
        if (t == null) t = iconTexture(name.replace("e_coal_", "ecoal_"), false);
        if (t == null && name.equals("item_creative_tab")) t = iconTexture("elncreativetab", false);
        return t;
    }

    static JsonObject obj(Object... kv) {
        JsonObject o = new JsonObject();
        for (int i = 0; i < kv.length; i += 2) {
            Object v = kv[i + 1];
            if (v instanceof String s) o.addProperty((String) kv[i], s);
            else o.add((String) kv[i], (com.google.gson.JsonElement) v);
        }
        return o;
    }

    /** A direction after a block state's turns: about x by quarters (north goes down), then about y (north goes east). */
    static net.minecraft.core.Direction turned(net.minecraft.core.Direction d, int x, int y) {
        for (int i = 0; i < x; i++) d = switch (d) {
            case NORTH -> net.minecraft.core.Direction.DOWN;
            case DOWN -> net.minecraft.core.Direction.SOUTH;
            case SOUTH -> net.minecraft.core.Direction.UP;
            case UP -> net.minecraft.core.Direction.NORTH;
            default -> d;
        };
        for (int i = 0; i < y; i++) if (d.getAxis().isHorizontal()) d = d.getClockWise();
        return d;
    }

    /** The Robot Rail's part `name`, drawn on the floor with its arm north (NAME) or east (NAME_east), on mount toward arm. */
    static JsonObject railPart(String name, net.minecraft.core.Direction mount, net.minecraft.core.Direction arm) {
        for (var from : arm == null ? new net.minecraft.core.Direction[]{null} : new net.minecraft.core.Direction[]{net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.EAST})
            for (int x = 0; x < 4; x++)
                for (int y = 0; y < 4; y++) {
                    if (mount != null && turned(net.minecraft.core.Direction.DOWN, x, y) != mount) continue;
                    if (from != null && turned(from, x, y) != arm) continue;
                    if (from == net.minecraft.core.Direction.EAST && mount == null) continue;
                    JsonObject v = obj("model", "eln:block/robot_rail_" + name + (from == net.minecraft.core.Direction.EAST ? "_east" : ""));
                    if (x != 0) v.addProperty("x", 90 * x);
                    if (y != 0) v.addProperty("y", 90 * y);
                    return v;
                }
        throw new IllegalStateException(name + " can't be turned to " + mount + ", " + arm);
    }

    /** The Robot Rail (RobotRailBlock) from its parts (src/cadmodels RobotParts): a track on each mount, a cage off it. */
    static JsonObject robotRail() {
        JsonArray parts = new JsonArray();
        var all = net.minecraft.core.Direction.values();
        for (var m : all) {
            String on = m.getSerializedName();
            parts.add(obj("when", obj("mount", on), "apply", railPart("hub", m, null)));
            List<net.minecraft.core.Direction> level = new ArrayList<>();
            for (var d : all) if (d.getAxis() != m.getAxis()) level.add(d);
            JsonArray turns = new JsonArray();   // (where the turning plate goes: an end, a corner, a branch, a lone hub)
            for (var d : level) {
                String arm = d.getSerializedName(), back = d.getOpposite().getSerializedName();
                parts.add(obj("when", obj("mount", on, arm, "true"), "apply", railPart("arm", m, d)));
                parts.add(obj("when", obj("mount", on, arm, "false"), "apply", railPart("side", m, d)));
                turns.add(obj("mount", on, arm, "true", back, "false"));
                for (var e : level) if (e.getAxis() != d.getAxis() && d.getAxisDirection() == net.minecraft.core.Direction.AxisDirection.POSITIVE && d.getAxis().ordinal() < e.getAxis().ordinal())
                    for (var f : new net.minecraft.core.Direction[]{d, d.getOpposite()}) turns.add(obj("mount", on, f.getSerializedName(), "true", e.getSerializedName(), "true"));
            }
            JsonObject none = obj("mount", on);
            for (var d : level) none.addProperty(d.getSerializedName(), "false");
            turns.add(none);
            parts.add(obj("when", obj("OR", turns), "apply", railPart("plate", m, null)));
            for (var d : level) {
                if (d.getAxisDirection() != net.minecraft.core.Direction.AxisDirection.POSITIVE) continue;
                JsonObject straight = obj("mount", on);
                for (var e : level) straight.addProperty(e.getSerializedName(), e.getAxis() == d.getAxis() ? "true" : "false");
                parts.add(obj("when", straight, "apply", railPart("through", m, d)));
            }
        }
        parts.add(obj("when", obj("mount", "none"), "apply", obj("model", "eln:block/robot_rail_cage")));
        for (var d : all) {
            parts.add(obj("when", obj("mount", "none", d.getSerializedName(), "true"), "apply", railPart("cage_arm", null, d)));
            parts.add(obj("when", obj("mount", d.getOpposite().getSerializedName(), d.getSerializedName(), "true"), "apply", railPart("rise", null, d)));
        }
        return obj("multipart", parts);
    }

    @Override
    public CompletableFuture<?> run(CachedOutput cache) {
        Path assets = output.getOutputFolder(PackOutput.Target.RESOURCE_PACK).resolve(Eln.MODID);
        List<CompletableFuture<?>> out = new ArrayList<>();
        // blocks
        out.add(DataProvider.saveStable(cache, obj("textures", obj("particle", "minecraft:block/iron_block")),
            assets.resolve("models/block/particle_iron.json")));
        out.add(DataProvider.saveStable(cache, obj("textures", obj("particle", "minecraft:block/glass")),
            assets.resolve("models/block/particle_none.json")));
        for (Block b : BuiltInRegistries.BLOCK) {
            var id = BuiltInRegistries.BLOCK.getKey(b);
            if (!id.getNamespace().equals(Eln.MODID)) continue;
            String name = id.getPath();
            String model;
            if (b instanceof mods.eln.ore.OreBlock ore) {
                String tex = iconTexture(ore.descriptor.getIconName(), true);
                if (tex == null) missing.add("block " + name);
                model = "eln:block/" + name;
                out.add(DataProvider.saveStable(cache, obj("parent", "minecraft:block/cube_all", "textures",
                    obj("all", "eln:" + (tex == null ? "blocks/ore" : tex))), assets.resolve("models/block/" + name + ".json")));
            } else if (b instanceof mods.eln.transparentnode.energyconverter.EnergyConverterElnToOtherBlock) {
                // the synchronous-condenser models (AdventurAgent, mods.eln.cad.models.Converter; OBJ in src/main/resources),
                // turned so their EA face is the node's FRONT
                JsonObject variants = new JsonObject();
                for (int f = 0; f <= 6; f++) {
                    JsonObject v = obj("model", converterModel(name));
                    int[] r = CONVERTER_ROT[f];
                    if (r[0] != 0) v.addProperty("x", r[0]);
                    if (r[1] != 0) v.addProperty("y", r[1]);
                    variants.add("front=" + f, v);
                }
                out.add(DataProvider.saveStable(cache, obj("variants", variants), assets.resolve("blockstates/" + name + ".json")));
                continue;
            } else if (b instanceof mods.eln.oil.FuelBlock || id.getPath().equals("reservoir_oil") || id.getPath().equals("tar_sand") || id.getPath().equals("well_casing")) {
                continue;   // oil: hand-written in src/main/resources (fluids)
            } else if (id.getPath().startsWith("rubber_")) {
                continue;   // rubber trees: hand-written in src/main/resources
            } else if (b instanceof mods.eln.oil.TankStationBlock) {
                // the checked library's model (src/cadmodels TankCartParts), along north-south; its lamp lit while powered
                // (the cart released); slopes take the flat model
                JsonObject variants = new JsonObject();
                for (var shape : net.minecraft.world.level.block.PoweredRailBlock.SHAPE.getPossibleValues())
                    for (boolean on : new boolean[]{false, true}) {
                        JsonObject v = obj("model", "eln:block/" + name + (on ? "_on" : ""));
                        boolean alongX = shape == net.minecraft.world.level.block.state.properties.RailShape.EAST_WEST
                            || shape == net.minecraft.world.level.block.state.properties.RailShape.ASCENDING_EAST
                            || shape == net.minecraft.world.level.block.state.properties.RailShape.ASCENDING_WEST;
                        if (alongX) v.addProperty("y", 90);
                        variants.add("powered=" + on + ",shape=" + shape.getSerializedName(), v);
                    }
                out.add(DataProvider.saveStable(cache, obj("variants", variants), assets.resolve("blockstates/" + name + ".json")));
                continue;
            } else if (b instanceof mods.eln.oil.TankCartLoadBlock) {
                // a Tank Minecart's tank (its display block), the checked library's model per tier; modelled along x, turned
                // along z, since the minecart renderer turns its display block a quarter (the cart's length is its x)
                out.add(DataProvider.saveStable(cache, obj("variants", obj("alloy=false", obj("model", "eln:block/tank_cart_load_iron", "y", new com.google.gson.JsonPrimitive(90)),
                    "alloy=true", obj("model", "eln:block/tank_cart_load_alloy", "y", new com.google.gson.JsonPrimitive(90)))), assets.resolve("blockstates/" + name + ".json")));
                continue;
            } else if (b instanceof mods.eln.oil.ChimneySectionBlock) {
                // a chimney's stack: the checked library's models (src/cadmodels Chimney), its top one crowned
                out.add(DataProvider.saveStable(cache, obj("variants", obj("crown=false", obj("model", "eln:block/" + name),
                    "crown=true", obj("model", "eln:block/" + name + "_crown"))), assets.resolve("blockstates/" + name + ".json")));
                continue;
            } else if (b instanceof mods.eln.robotics.rail.RobotRailBlock) {
                out.add(DataProvider.saveStable(cache, robotRail(), assets.resolve("blockstates/" + name + ".json")));
                continue;
            } else if (b instanceof mods.eln.robotics.rail.RailDockBlock) {
                // (src/cadmodels RobotModules: drawn with its rail on top)
                JsonObject variants = new JsonObject();
                for (var f : net.minecraft.core.Direction.values()) {
                    JsonObject v = obj("model", "eln:block/" + name);
                    if (f != net.minecraft.core.Direction.UP) v.addProperty("x", f == net.minecraft.core.Direction.DOWN ? 180 : 90);
                    int y = NORTH_ROT[f.get3DDataValue()][1];
                    if (y != 0) v.addProperty("y", y);
                    variants.add("facing=" + f.getSerializedName(), v);
                }
                out.add(DataProvider.saveStable(cache, obj("variants", variants), assets.resolve("blockstates/" + name + ".json")));
                continue;
            } else if (b instanceof mods.eln.apitest.ApiTestMachineBlock) {
                // the GameTests' hidden fixture: a furnace's look (it is furnace-like: FACING and LIT), turned to FACING
                for (boolean lit : new boolean[]{false, true})
                    out.add(DataProvider.saveStable(cache, obj("parent", "minecraft:block/orientable", "textures",
                            obj("front", "minecraft:block/furnace_front" + (lit ? "_on" : ""), "side", "minecraft:block/furnace_side",
                                "top", "minecraft:block/furnace_top")),
                        assets.resolve("models/block/" + name + (lit ? "_on" : "") + ".json")));
                JsonObject variants = new JsonObject();
                for (var f : net.minecraft.core.Direction.values())
                    for (boolean lit : new boolean[]{false, true}) {
                        JsonObject v = obj("model", "eln:block/" + name + (lit ? "_on" : ""));
                        int[] r = NORTH_ROT[f.get3DDataValue()];
                        if (r[0] != 0) v.addProperty("x", r[0]);
                        if (r[1] != 0) v.addProperty("y", r[1]);
                        variants.add("facing=" + f.getSerializedName() + ",lit=" + lit, v);
                    }
                out.add(DataProvider.saveStable(cache, obj("variants", variants), assets.resolve("blockstates/" + name + ".json")));
                continue;
            } else if (b instanceof mods.eln.node.voxel.VoxelNodeBlock) {
                // baked from its parts (client/render/VoxelModel)
                out.add(DataProvider.saveStable(cache, obj("variants", obj("", obj("type", "eln:voxel_node"))), assets.resolve("blockstates/" + name + ".json")));
                continue;
            } else if (b instanceof mods.eln.sixnode.lampsocket.LightBlock) {
                model = "eln:block/particle_none";
            } else {
                model = "eln:block/particle_iron";
            }
            JsonArray parts = new JsonArray();
            parts.add(obj("apply", obj("model", model)));
            out.add(DataProvider.saveStable(cache, obj("multipart", parts), assets.resolve("blockstates/" + name + ".json")));
        }
        // items
        for (var h : ElnRegistry.ALL_ITEMS) {
            Item item = h.get();
            String name = BuiltInRegistries.ITEM.getKey(item).getPath();
            String model = "eln:item/" + name;
            if (item instanceof mods.eln.node.transparent.TransparentNodeItem ti && ti.descriptor instanceof mods.eln.transparentnode.energyconverter.EnergyConverterElnToOtherDescriptor) {
                model = converterModel(name);
            } else if (name.equals("headlamp")) {
                // (its model, models/item/headlamp, is the checked model library's: src/cadmodels Headlamp, built at compile time)
            } else if (name.equals("replicator_spawn_egg")) {
                out.add(DataProvider.saveStable(cache, obj("parent", "minecraft:item/generated", "textures",
                    obj("layer0", "minecraft:item/egg")), assets.resolve("models/item/" + name + ".json")));
            } else if (item instanceof net.minecraft.world.item.BlockItem bi && (bi.getBlock() instanceof mods.eln.ore.OreBlock || bi.getBlock() instanceof mods.eln.robotics.rail.RailDockBlock)) {
                model = "eln:block/" + name;
            } else {
                String tex = itemTexture(name, item);
                if (tex == null) {
                    missing.add("item " + name);
                    tex = "items/missing";
                }
                // the data-log print had an empty icon (1.12 drew the graph over it): vanilla paper in the GUI
                String layer = name.equals("data_logger_print") ? "minecraft:item/paper" : "eln:" + tex;
                out.add(DataProvider.saveStable(cache, obj("parent", HANDHELD.contains(name) ? "minecraft:item/handheld" : "minecraft:item/generated",
                    "textures", obj("layer0", layer)), assets.resolve("models/item/" + name + ".json")));
            }
            JsonObject flat = obj("type", "minecraft:model", "model", model);
            Object d = item instanceof mods.eln.generic.IDescriptorItem di ? di.getEaDescriptor() : null;
            if (d instanceof mods.eln.generic.GenericItemBlockUsingDamageDescriptor gd && gd.hasItemDraw()) {
                // R5: the flat icon in the GUI, the device's 3D draw everywhere else (eln:device, ElnItemRenderer);
                // the pose per context is the base model's display block (device_six / device_transparent)
                String base = "eln:item/" + name + "_3d";
                String parent = d instanceof mods.eln.node.six.SixNodeDescriptor ? "eln:item/device_six" : "eln:item/device_transparent";
                String particle = "eln:" + (itemTexture(name, item) == null ? "items/missing" : itemTexture(name, item));
                out.add(DataProvider.saveStable(cache, obj("parent", parent, "textures", obj("particle", particle)),
                    assets.resolve("models/item/" + name + "_3d.json")));
                JsonArray cases = new JsonArray();
                cases.add(obj("when", "gui", "model", flat));
                JsonArray entity = new JsonArray();
                for (String c : new String[]{"ground", "fixed", "head"}) entity.add(c);
                cases.add(obj("when", entity, "model", obj("type", "minecraft:special", "base", base,
                    "model", obj("type", "eln:device", "context", "entity"))));
                out.add(DataProvider.saveStable(cache, obj("model", obj("type", "minecraft:select", "property", "minecraft:display_context",
                    "cases", cases, "fallback", obj("type", "minecraft:special", "base", base,
                        "model", obj("type", "eln:device", "context", "hand")))), assets.resolve("items/" + name + ".json")));
                continue;
            }
            if (d instanceof mods.eln.generic.GenericItemUsingDamageDescriptor gi && gi.hasItemDraw()) {
                // R5: item descriptors with a live look (data-log print): drawn in the flat model's pose, GUI = icon;
                // model items (X-ray scanner) get a base model with their own pose
                String base = "eln:item/" + name;
                if (gi.itemDrawParent() != null) {
                    base = "eln:item/" + name + "_3d";
                    out.add(DataProvider.saveStable(cache, obj("parent", gi.itemDrawParent(), "textures",
                        obj("particle", "eln:" + (itemTexture(name, item) == null ? "items/missing" : itemTexture(name, item)))),
                        assets.resolve("models/item/" + name + "_3d.json")));
                }
                JsonArray cases = new JsonArray();
                cases.add(obj("when", "gui", "model", flat));
                JsonArray entity = new JsonArray();
                for (String c : new String[]{"ground", "fixed", "head"}) entity.add(c);
                cases.add(obj("when", entity, "model", obj("type", "minecraft:special", "base", base,
                    "model", obj("type", "eln:device", "context", "entity"))));
                out.add(DataProvider.saveStable(cache, obj("model", obj("type", "minecraft:select", "property", "minecraft:display_context",
                    "cases", cases, "fallback", obj("type", "minecraft:special", "base", base,
                        "model", obj("type", "eln:device", "context", "hand")))), assets.resolve("items/" + name + ".json")));
                continue;
            }
            if (d instanceof mods.eln.item.electricalitem.ElectricalLampItem lamp) {
                // R5: flashlights show their "on" icon while lit (client condition eln:lit)
                String onTex = textureExists("item/" + name + "_on") ? "item/" + name + "_on"
                    : iconTexture(lamp.getIconName().replaceAll("off$", "on"), false);
                if (onTex != null) {
                    out.add(DataProvider.saveStable(cache, obj("parent", "minecraft:item/generated", "textures", obj("layer0", "eln:" + onTex)),
                        assets.resolve("models/item/" + name + "_on.json")));
                    out.add(DataProvider.saveStable(cache, obj("model", obj("type", "minecraft:condition", "property", "eln:lit",
                        "on_true", obj("type", "minecraft:model", "model", "eln:item/" + name + "_on"), "on_false", flat)),
                        assets.resolve("items/" + name + ".json")));
                    continue;
                }
                missing.add("lit icon " + name);
            }
            out.add(DataProvider.saveStable(cache, obj("model", flat), assets.resolve("items/" + name + ".json")));
        }
        if (!missing.isEmpty()) Eln.LOG.warn("ElnModels: no texture for {} entries: {}", missing.size(), missing);
        return CompletableFuture.allOf(out.toArray(CompletableFuture[]::new));
    }

    @Override
    public String getName() {
        return "EA models";
    }

    /** Vanilla direction (3D data value: down, up, north, south, west, east) -> {x, y} turning a model that points north. */
    static final int[][] NORTH_ROT = {{90, 0}, {270, 0}, {0, 0}, {0, 180}, {0, 270}, {0, 90}};

    /** FRONT (vanilla direction index, 6 = unknown) -> {x, y} rotation of the north-facing converter model. */
    static final int[][] CONVERTER_ROT = {{90, 0}, {270, 0}, {0, 0}, {0, 180}, {0, 270}, {0, 90}, {0, 0}};

    /** eln:energy_converter_eln_to_other_lvublock -> eln:block/energy_converter_lvu. */
    static String converterModel(String name) {
        return "eln:block/energy_converter_" + name.replace("energy_converter_eln_to_other_", "").replace("block", "");
    }
}
