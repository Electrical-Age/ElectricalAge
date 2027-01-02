package mods.eln.vehicle;

import mods.eln.fluid.FluidSaves;
import mods.eln.fluid.FluidSpecies;
import mods.eln.misc.Utils;
import mods.eln.oil.TankContents;
import mods.eln.registry.ElnRegistry;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.FuelQuality;
import mods.eln.sim.fluid.Species;
import mods.eln.sim.fluid.SpeciesRegistry;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.function.DoubleSupplier;

/**
 * A vehicle's fuel tank and how fouled its engine is (the quadcopter's first): mB by species, rated as the Fuel
 * Generator's spark-ignition engine rates its fuel. Server side: a client of a dedicated server has no species data.
 */
public final class FuelTank {
    /** The species a draw is set by. */
    public static final String GASOLINE = "eln:gasoline";
    /** What a bucket holds, mB. */
    public static final double BUCKET_MB = 1000;
    /** Less than this of a species (mB) is none. */
    private static final double TRACE = 1e-6;

    private final DoubleSupplier capacity;
    /** mB by species key (a key, not an id: ids can move between data reloads). */
    private final LinkedHashMap<String, Double> mb = new LinkedHashMap<>();
    /** The engine's fouling, 0..1. */
    public double foul;

    public FuelTank(DoubleSupplier capacityMb) {
        capacity = capacityMb;
    }

    // ---------------------------------------------------------------- what is a fuel

    /** Heat in one mB of species key's liquid (J; 0 if it isn't a fuel): from the species (LabAgent: no constant here). */
    public static double joulesPerMb(String key) {
        int id = SpeciesRegistry.get().id(key);
        if (id < 2) return 0;
        Species sp = SpeciesRegistry.get().byId(id);
        return sp.heatingValue > 0 ? FluidSpecies.kgPerMb(id, false) * sp.heatingValue : 0;
    }

    /** The species key a fluid pours into a tank as, or null if it isn't a liquid fuel. */
    static String fuelKey(Fluid f) {
        var ph = FluidSpecies.of(f);
        if (ph == null || ph.vapour() || ph.id() < 2) return null;
        String key = SpeciesRegistry.get().byId(ph.id()).key;
        return joulesPerMb(key) > 0 ? key : null;
    }

    /** Whether this is a bucket of a liquid fuel. */
    public static boolean accepts(ItemStack s) {
        if (!(s.getItem() instanceof BucketItem b) || b.getContent() == null) return false;
        // (a client of a dedicated server has no species data: its trunk guesses any bucket of a fluid but water and
        // lava, and the server, which knows, has the last word)
        if (SpeciesRegistry.get().size() <= 2)
            return b.getContent() != Fluids.EMPTY && !b.getContent().isSame(Fluids.WATER) && !b.getContent().isSame(Fluids.LAVA);
        return fuelKey(b.getContent()) != null;
    }

    // ---------------------------------------------------------------- what it holds

    /** mB in the tank. */
    public double mb() {
        double sum = 0;
        for (double v : mb.values()) sum += v;
        return sum;
    }

    /** Heat left in the tank (J). */
    public double joules() {
        double j = 0;
        for (var e : mb.entrySet()) j += e.getValue() * joulesPerMb(e.getKey());
        return j;
    }

    /** How full it is, 0..1. */
    public float fill() {
        return (float) Math.min(1, mb() / capacity.getAsDouble());
    }

    /** Its mix by species id, for FuelQuality. */
    double[] mix() {
        double[] m = new double[SpeciesRegistry.get().size()];
        for (var e : mb.entrySet()) {
            int id = SpeciesRegistry.get().id(e.getKey());
            if (id >= 2 && id < m.length) m[id] += e.getValue();
        }
        return m;
    }

    /** The fuel as the Fuel Generator's engine rates it (gasoline and naphtha; heavier derates or chokes). */
    public FuelQuality.Rating rating() {
        return FuelQuality.rate(mix(), FuelQuality.GENERATOR_LO, FuelQuality.GENERATOR_HI);
    }

    // ---------------------------------------------------------------- in and out

    /** Pour a bucket in if it's a fuel and there's room for all of it; true if poured. */
    public boolean pour(ItemStack bucket) {
        if (!accepts(bucket) || mb() + BUCKET_MB > capacity.getAsDouble() + TRACE) return false;
        String key = fuelKey(((BucketItem) bucket.getItem()).getContent());
        if (key == null) return false;
        mb.merge(key, BUCKET_MB, Double::sum);
        return true;
    }

    /**
     * Pour what fits of a carried EA tank's liquid in (an item with TankContents, one of it); what stays in the tank is
     * written back, a tank left empty is a plain one again. Nothing if any of its liquid is no fuel: water in it isn't
     * filtered out for free. Its gas stays in it. How much went in, mB.
     */
    public double pourTank(ItemStack tank) {
        FluidNode n = node(tank);
        if (n == null || tank.getCount() != 1) return 0;
        SpeciesRegistry reg = SpeciesRegistry.get();
        java.util.Map<Integer, Double> liquid = pourable(n);
        double total = 0;
        for (double v : liquid.values()) total += v;
        double in = Math.min(total, capacity.getAsDouble() - mb());
        if (in < 0.5) return 0;
        double kelvin = n.T();
        for (var e : liquid.entrySet()) {
            double v = e.getValue() * in / total;
            mb.merge(reg.byId(e.getKey()).key, v, Double::sum);
            n.addMass(e.getKey(), -v * FluidSpecies.kgPerMb(e.getKey(), false));
        }
        n.energy = n.energyAt(kelvin);
        n.update();
        mods.eln.oil.TankDescriptor.putContents(tank, TankContents.empty(n) ? null : TankContents.of(n));
        return in;
    }

    /** A carried tank's contents as a node, or null if the item has none. */
    private static @Nullable FluidNode node(ItemStack tank) {
        TankContents c = tank.get(ElnRegistry.TANK_CONTENTS.get());
        if (c == null) return null;
        FluidNode n = new FluidNode(c.volume(), 0, 1, false);
        FluidSaves.restore(n, c.saved());
        n.update();
        return n;
    }

    /** The liquid pourTank would find in a carried tank, mB by species id: none if some of it is no fuel. */
    public static java.util.Map<Integer, Double> pourable(ItemStack tank) {
        FluidNode n = node(tank);
        return n == null ? java.util.Map.of() : pourable(n);
    }

    private static java.util.Map<Integer, Double> pourable(FluidNode n) {
        SpeciesRegistry reg = SpeciesRegistry.get();
        LinkedHashMap<Integer, Double> liquid = new LinkedHashMap<>();
        for (int id = 0; id < reg.size(); id++) {
            if (id == 1) continue;   // (air)
            double v = n.liquid(id) / FluidSpecies.kgPerMb(id, false);
            if (v < 0.5) continue;
            if (id < 2 || joulesPerMb(reg.byId(id).key) <= 0) return java.util.Map.of();
            liquid.put(id, v);
        }
        return liquid;
    }

    /** At least this share of one fuel counts as that fuel, to be taken out by the bucket. */
    static final double PURE = 0.99;

    /**
     * A bucket of what it holds, taken out; EMPTY if it holds less than one, or a mix (a bucket of the most of it would
     * part the mix for free).
     */
    public ItemStack scoop() {
        double total = mb();
        if (total < BUCKET_MB) return ItemStack.EMPTY;
        for (var e : mb.entrySet()) {
            if (e.getValue() < PURE * total) continue;
            int id = SpeciesRegistry.get().id(e.getKey());   // (-1: a fuel a data pack no longer has)
            Fluid f = id < 0 ? null : FluidSpecies.fluid(id, false);
            if (f == null || !(f.getBucket() instanceof BucketItem)) return ItemStack.EMPTY;
            drain(BUCKET_MB);
            return new ItemStack(f.getBucket());
        }
        return ItemStack.EMPTY;
    }

    /** Pour it all away. */
    public void flush() {
        mb.clear();
    }

    /** What it holds, for its vehicle's item (mB by species key). */
    public java.util.Map<String, Double> contents() {
        return java.util.Map.copyOf(mb);
    }

    /** Fill it with contents (held to its capacity), and this fouling. */
    public void set(java.util.Map<String, Double> contents, double fouling) {
        foul = Utils.limit(Utils.finiteOr(fouling, 0), 0, 1);
        mb.clear();
        contents.forEach((k, v) -> {
            if (Utils.finiteOr(v, 0) > 0) mb.put(k, v);
        });
        double total = mb(), most = capacity.getAsDouble();
        if (total > most) keep(most / total);
    }

    /** Wool in hand cleans the stopped engine (FuelQuality.cleanWithWool); server. True if it did. */
    public boolean clean(net.minecraft.world.entity.player.Player player, ItemStack wool) {
        if (!FuelQuality.cleanWithWool(player, wool, foul)) return false;
        foul = 0;
        return true;
    }

    /** Burn j joules of heat, from every fuel in it by its share. */
    public void burn(double j) {
        double total = joules();
        if (total > 0) keep(1 - j / total);
    }

    /** Take out this many mB, from every fuel in it by its share. */
    public void drain(double amount) {
        double total = mb();
        if (total > 0) keep(1 - amount / total);
    }

    /** Keep this share of everything in it. */
    private void keep(double share) {
        double k = Math.max(0, share);
        mb.replaceAll((key, v) -> v * k);
        mb.values().removeIf(v -> v < TRACE);
    }

    // ---------------------------------------------------------------- saving (the quadcopter's keys)

    public void save(ValueOutput out) {
        out.putDouble("foul", foul);
        var list = out.childrenList("tank");
        for (var e : mb.entrySet()) {
            var c = list.addChild();
            c.putString("species", e.getKey());
            c.putDouble("mb", e.getValue());
        }
    }

    public void load(ValueInput in) {
        foul = Utils.limit(Utils.finiteOr(in.getDoubleOr("foul", 0), 0), 0, 1);
        mb.clear();
        for (var c : in.childrenListOrEmpty("tank")) c.getString("species").ifPresent(k -> {
            double v = Utils.finiteOr(c.getDoubleOr("mb", 0), 0);
            if (v > 0) mb.merge(k, Math.min(v, capacity.getAsDouble()), Double::sum);
        });
    }
}
