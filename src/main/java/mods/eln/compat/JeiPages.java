package mods.eln.compat;

import mods.eln.Eln;
import mods.eln.misc.RecipesList;
import mods.eln.node.voxel.CableKitItem;
import mods.eln.node.voxel.CableSpec;
import mods.eln.node.voxel.WindingItem;
import mods.eln.transparentnode.wiredrawing.WireDrawingDescriptor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * What EA's JEI plugin shows beyond the game's own recipes, without JEI's classes: the plugin (compat.jei) draws it,
 * and the GameTest jei_every_item_reachable checks from it that every EA item can be made by clicking through JEI
 * down to vanilla (Baughn 2026-11-06).
 */
public final class JeiPages {
    private JeiPages() {
    }

    /** The machines' recipe lists, by key (one category each). */
    public static final Map<String, Supplier<RecipesList>> MACHINES = new LinkedHashMap<>();

    static {
        MACHINES.put("macerator", () -> Eln.maceratorRecipes);
        MACHINES.put("compressor", () -> Eln.compressorRecipes);
        MACHINES.put("plate_machine", () -> Eln.plateMachineRecipes);
        MACHINES.put("magnetiser", () -> Eln.magnetiserRecipes);
        MACHINES.put("separator", () -> Eln.separatorRecipes);
    }

    /** The Tree Resin Collector on a log: tree resin. */
    public record Resin(ItemStack collector, ItemStack resin) {
    }

    /** Annealing in the Electrical Furnace. */
    public record Anneal(ItemStack in, ItemStack out, double minC, double maxC, double kJ) {
    }

    /** A wire-drawing example: what it takes (whole items), what comes out, and which machine makes it. */
    /** A wire-drawing example; extra is what else it takes (a pole transformer's core), or EMPTY. */
    public record Draw(ItemStack copper, ItemStack rubber, ItemStack out, double kJ, boolean small, ItemStack extra) {
        public Draw(ItemStack copper, ItemStack rubber, ItemStack out, double kJ, boolean small) {
            this(copper, rubber, out, kJ, small, ItemStack.EMPTY);
        }
    }

    /** A pipe bender's example: plates to a kit, its energy, and whether the 48 V machine bends it too. */
    public record Bend(ItemStack plates, ItemStack out, double kJ, boolean small) {
    }

    /** A fluid and an amount (mB), for the oil route's pages. */
    public record Fl(net.minecraft.world.level.material.Fluid fluid, long mb) {
    }

    /** One slot of a step: items or fluids (alternatives: any one of them). */
    public record Ing(List<ItemStack> items, List<Fl> fluids) {
        static Ing of(ItemStack... s) {
            return new Ing(List.of(s), List.of());
        }

        static Ing of(Fl... f) {
            return new Ing(List.of(), List.of(f));
        }
    }

    /**
     * A step of the oil route to rubber (Baughn 2026-11-09: JEI had nothing for it): a machine, what goes in and comes
     * out (pipes for the fluids), the energy it takes, and its note's lang key.
     */
    public record OilStep(ItemStack machine, List<Ing> in, List<Ing> out, double kJ, String key) {
    }

    /**
     * The route: a Desulfuriser leaves sulfur from any cut it treats, a Steam Cracker makes gasoline and steam into
     * butadiene (and natural gas), a Polymeriser makes butadiene and Soul Dust into Raw Rubber, and a Carbon Black Burner
     * makes soot from heavy oil, residue or crude.
     */
    public static List<OilStep> oilSteps() {
        List<OilStep> l = new ArrayList<>();
        var cuts = mods.eln.oil.Oil.Cut.values();
        if (cuts[0].source == null || mods.eln.oil.Butadiene.SOURCE == null) return l;
        net.minecraft.world.level.material.Fluid gasoline = mods.eln.oil.Oil.Cut.GASOLINE.source.get(), diesel = mods.eln.oil.Oil.Cut.DIESEL.source.get(),
            heavy = mods.eln.oil.Oil.Cut.HEAVYOIL.source.get(), residue = mods.eln.oil.Oil.Cut.RESIDUE.source.get(), crude = mods.eln.oil.Oil.CRUDE.get(),
            steam = mods.eln.oil.Oil.STEAM.get(), butadiene = mods.eln.oil.Butadiene.SOURCE.get(), gas = mods.eln.oil.Oil.Cut.NATURALGAS.source.get();
        ItemStack ds = eln("desulfuriser"), sc = eln("steam_cracker"), po = eln("polymeriser"), cb = eln("carbon_black_burner");
        int s = mods.eln.transparentnode.desulfuriser.DesulfuriserDescriptor.MB_PER_SULFUR;
        if (!ds.isEmpty()) {
            Fl[] any = {new Fl(gasoline, s), new Fl(diesel, s), new Fl(heavy, s), new Fl(crude, s)};
            l.add(new OilStep(ds, List.of(Ing.of(any)), List.of(Ing.of(any), Ing.of(eln("sulfur_dust"))),
                s / mods.eln.transparentnode.desulfuriser.DesulfuriserDescriptor.TREAT_MB_PER_S, "jei.eln.oil.desulfuriser"));
        }
        if (!sc.isEmpty()) {
            double k = mods.eln.transparentnode.steamcracker.SteamCrackerDescriptor.STEAM_PER_100;
            l.add(new OilStep(sc, List.of(Ing.of(new Fl(gasoline, 100)), Ing.of(new Fl(steam, (long) k))),
                List.of(Ing.of(new Fl(butadiene, (long) mods.eln.transparentnode.steamcracker.SteamCrackerDescriptor.BUTADIENE_PER_100)),
                    Ing.of(new Fl(gas, (long) mods.eln.transparentnode.steamcracker.SteamCrackerDescriptor.GAS_PER_100))),
                40, "jei.eln.oil.steam_cracker"));
        }
        if (!po.isEmpty()) {
            int n = mods.eln.transparentnode.polymeriser.PolymeriserDescriptor.RUBBER_PER_SOUL_DUST;
            l.add(new OilStep(po, List.of(Ing.of(new Fl(butadiene, (long) (n * mods.eln.transparentnode.polymeriser.PolymeriserDescriptor.MB_PER_RUBBER))),
                Ing.of(eln("soul_dust"))), List.of(Ing.of(eln("raw_rubber").copyWithCount(n))),
                n * mods.eln.transparentnode.polymeriser.PolymeriserDescriptor.JOULES_PER_RUBBER / 1000, "jei.eln.oil.polymeriser"));
        }
        if (!cb.isEmpty()) {
            int m = mods.eln.transparentnode.carbonblack.CarbonBlackBurnerDescriptor.MB_PER_CARBON;
            l.add(new OilStep(cb, List.of(Ing.of(new Fl(heavy, m), new Fl(residue, m), new Fl(crude, m))), List.of(Ing.of(eln("carbon_black"))),
                0, "jei.eln.oil.carbon_black_burner"));
        }
        return l;
    }

    /** An information page: the items it is on, and its text's lang key. */
    public record Info(List<ItemStack> items, String key) {
    }

    public static ItemStack collector() {
        return Eln.findItemStack("Tree Resin Collector", 1);
    }

    public static ItemStack furnace() {
        return Eln.findItemStack("Electrical Furnace", 1);
    }

    /** The wire-drawing machines, small first. */
    public static List<ItemStack> drawers() {
        return registered("48V Wire Drawing Machine", "230V Wire Drawing Machine");
    }

    /** The pipe benders, small first. */
    public static List<ItemStack> benders() {
        return registered("48V Pipe Bender", "230V Pipe Bender");
    }

    /** The items of these names that are registered, in order. */
    static List<ItemStack> registered(String... names) {
        List<ItemStack> l = new ArrayList<>();
        for (String n : names) {
            ItemStack m = Eln.findItemStack(n, 1);
            if (!m.isEmpty()) l.add(m);
        }
        return l;
    }

    /** A pipe bender's kit of blocks of spec, with the whole plates it takes. */
    static Bend bend(mods.eln.node.voxel.PipeSpec spec, int blocks) {
        int plates = (int) Math.ceil(blocks * mods.eln.transparentnode.pipebender.PipeBenderDescriptor.platesPerBlock(spec) - 1e-9);
        ItemStack plate = eln(spec.alloy() ? "alloy_plate" : "iron_plate").copyWithCount(Math.max(1, plates));
        return new Bend(plate, mods.eln.node.voxel.PipeKitItem.forPipe(spec, 16 * blocks),
            blocks * mods.eln.transparentnode.pipebender.PipeBenderDescriptor.energyPerBlock(spec) / 1000, !spec.alloy() && spec.sizeIndex() <= mods.eln.transparentnode.pipebender.PipeBenderDescriptor.SMALL_MAX_INDEX);
    }

    /** Iron pipe as by hand, a small and a big size, the old alloy pipe and the old large alloy pipe (alloy only from
     *  the 230 V machine: Baughn 2026-12-06). */
    public static List<Bend> bends() {
        if (benders().isEmpty()) return List.of();
        List<Bend> l = new ArrayList<>();
        l.add(bend(mods.eln.node.voxel.PipeSpec.IRON, 16));
        l.add(bend(new mods.eln.node.voxel.PipeSpec(0.5, false, true), 64));
        l.add(bend(new mods.eln.node.voxel.PipeSpec(2, false, false), 16));
        l.add(bend(mods.eln.node.voxel.PipeSpec.ALLOY, 16));
        l.add(bend(mods.eln.node.voxel.PipeSpec.LARGE_ALLOY, 8));
        return l;
    }

    public static List<Resin> resins() {
        ItemStack c = collector(), r = Eln.findItemStack("Tree Resin", 1);
        return c.isEmpty() || r.isEmpty() ? List.of() : List.of(new Resin(c, r));
    }

    /** The Electrical Furnace's heat treatments (annealing, vulcanising). */
    public static List<Anneal> anneals() {
        if (furnace().isEmpty()) return List.of();
        List<Anneal> l = new ArrayList<>();
        for (var h : mods.eln.transparentnode.electricalfurnace.ElectricalFurnaceProcess.TREATMENTS) {
            ItemStack in = h.in().get(), out = h.out().get();
            if (!in.isEmpty() && !out.isEmpty()) l.add(new Anneal(in, out, h.minC(), h.maxC(), h.energy() / 1000));
        }
        return l;
    }

    /** An example of blocks of wire of a spec: a kit (turns 0) or a winding of turns. */
    static Draw draw(int tier, CableSpec spec, int blocks, int turns) {
        double len = turns > 0 ? turns * WindingItem.BLOCKS_PER_TURN : blocks;
        int cu = (int) Math.ceil(len * WireDrawingDescriptor.copperPerBlock(spec.mm2()) - 1e-9);
        int ru = (int) Math.ceil(len * WireDrawingDescriptor.rubberPerBlock(tier, spec.mm2()) - 1e-9);
        ItemStack out = turns > 0 ? WindingItem.make(tier, spec, turns) : CableKitItem.kit(tier, spec, blocks * 16);
        return new Draw(new ItemStack(Items.COPPER_INGOT, Math.max(1, cu)), new ItemStack(Eln.itemsByName.get("Rubber"), Math.max(1, ru)), out,
            len * WireDrawingDescriptor.energyPerBlock(spec.mm2()) / 1000, CableSpec.rank(tier) <= 1 && spec.mm2() <= 6);
    }

    /** Each machine's presets, a 48 -> 230 V converter's winding, an 11 kV one, bare wire. */
    public static List<Draw> draws() {
        if (drawers().isEmpty()) return List.of();
        List<Draw> l = new ArrayList<>();
        for (int tier : CableSpec.POWER_TIERS) l.add(draw(tier, CableSpec.preset(tier), 16, 0));   // (the 1 kV kit too: only the 230 V machine makes it)
        l.add(draw(1, new CableSpec(6, CableSpec.BROWN), 16, 0));
        l.add(draw(2, CableSpec.preset(2), 0, 58));    // a 48 -> 230 V converter's secondary on a cheap core
        l.add(draw(4, CableSpec.preset(4), 0, 688));   // 400 V -> 11 kV on an optimal core
        // a pole transformer, line to 400 V, 16 mm², on a cheap core (the 230 V machine; Baughn 2026-11-08)
        {
            int m = 8, mode = mods.eln.transparentnode.wiredrawing.WireDrawingElement.POLE;
            double len = WireDrawingDescriptor.length(mode, 1);
            ItemStack core = Eln.findItemStack("Cheap Ferromagnetic Core", 1);
            l.add(new Draw(new ItemStack(Items.COPPER_INGOT, (int) Math.ceil(len * WireDrawingDescriptor.copperPerBlock(mode, m))),
                new ItemStack(Eln.itemsByName.get("Rubber"), (int) Math.ceil(len * WireDrawingDescriptor.rubberPerBlock(mode, 3, m))),
                mods.eln.gridnode.electricalpole.PoleTransformerItem.make(3, m, 0), len * WireDrawingDescriptor.energyPerBlock(mode, m) / 1000, false, core));
        }
        // overhead cable for pole spans: 100 blocks of 0.5 mm², no rubber, either machine (Baughn 2026-11-09)
        {
            int m = 0, mode = mods.eln.transparentnode.wiredrawing.WireDrawingElement.OVERHEAD;
            l.add(new Draw(new ItemStack(Items.COPPER_INGOT, (int) Math.ceil(100 * WireDrawingDescriptor.copperPerBlock(mode, m) - 1e-9)), ItemStack.EMPTY,
                mods.eln.gridnode.OverheadCableItem.make(m, 100), 100 * WireDrawingDescriptor.energyPerBlock(mode, m) / 1000, true));
        }
        // bare wire: 2 ingots, 3 Copper Cable (no rubber)
        l.add(new Draw(new ItemStack(Items.COPPER_INGOT, 2), ItemStack.EMPTY, Eln.findItemStack("Copper Cable", 3),
            3 * WireDrawingDescriptor.JOULES_PER_BLOCK / 1000, true));
        return l;
    }

    static ItemStack eln(String path) {
        Item i = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("eln", path));
        return i == null || i == Items.AIR ? ItemStack.EMPTY : new ItemStack(i);
    }

    static void info(List<Info> l, String key, String... paths) {
        List<ItemStack> items = new ArrayList<>();
        for (String p : paths) {
            ItemStack s = eln(p);
            if (!s.isEmpty()) items.add(s);
        }
        if (!items.isEmpty()) l.add(new Info(items, "jei.eln.info." + key));
    }

    /**
     * What no recipe makes: got from the world (ores, oil), from a device at work (fuel cuts, a blown fuse, a print),
     * or only in creative.
     */
    public static List<Info> infos() {
        List<Info> l = new ArrayList<>();
        info(l, "lead_ore", "lead_ore", "deepslate_lead_ore");
        info(l, "tungsten_ore", "tungsten_ore");
        info(l, "tar_sand", "tar_sand");
        info(l, "sulfur_dust", "sulfur_dust");
        info(l, "soul_dust", "soul_dust");
        info(l, "rubber", "rubber", "raw_rubber", "rubber_compound");
        info(l, "latex", "latex_bucket");
        info(l, "carbon_black", "carbon_black");
        info(l, "industrial_resin_collector", "industrial_resin_collector");
        info(l, "steam_cracker", "steam_cracker");
        info(l, "polymeriser", "polymeriser");
        info(l, "rubber_sapling", "rubber_sapling", "rubber_log", "rubber_wood", "rubber_leaves", "rubber_aerial_root");
        info(l, "crude_oil", "crude_oil_bucket");
        info(l, "fraction", "gasoline_bucket", "diesel_bucket", "heavyoil_bucket", "residue_bucket");
        info(l, "blown_fuse", "blown_lead_fuse");
        info(l, "data_logger_print", "data_logger_print");
        info(l, "creative", "electrical_source", "signal_source", "tutorial_sign");
        return l;
    }

    /**
     * Kept out of JEI's list: the retired pipe sensor devices' own items (a broken one drops the pipe sensor item, so each name shows
     * once); the fuses for the other tiers (one Lead Fuse is rated in its holder, Baughn 2026-11-06); and items nothing makes or uses: Ferrite Ingot (no
     * recipe in 1.12 either), cinnabar ore, its dust and mercury (cinnabar doesn't generate, as in 1.12), and the old six-node
     * power cables (kits lay cable).
     */
    public static Set<Item> hidden() {
        Set<Item> h = new LinkedHashSet<>();
        for (int s = 0; s < 3; s++) {
            var d = mods.eln.node.voxel.PipeSensorItem.device(s);
            if (d != null && d.parentItem != null) h.add(d.parentItem);
        }
        for (String p : new String[]{"lead_fuse_for_medium_voltage_cables", "lead_fuse_for_high_voltage_cables", "lead_fuse_for_very_high_voltage_cables",
            "ferrite_ingot", "cinnabar_ore", "cinnabar_dust", "mercury",
            // the old six-node power cables: nothing makes or takes them, cable is laid from kits (AdventurAgent, the
            // handbook play-through: "Low Voltage Cable" was a dead end in JEI)
            "low_voltage_cable", "medium_voltage_cable", "high_voltage_cable", "very_high_voltage_cable", "1kv_cable"}) {
            ItemStack f = eln(p);
            if (!f.isEmpty()) h.add(f.getItem());
        }
        // the old large alloy pipe kit: an alloy kit set to XL light since 2026-12-05 (Baughn, the pipe bender); kept for old saves
        h.add(mods.eln.registry.ElnRegistry.PIPE_KIT_LARGE_ALLOY.get());
        // the pole stasis anchor's recipe comes from Stasis Delvers (it owns the rift crystal); without it, nothing makes one
        if (!net.neoforged.fml.ModList.get().isLoaded("stasisdelvers")) h.add(mods.eln.registry.ElnRegistry.POLE_ANCHOR.get());
        return h;
    }
}
