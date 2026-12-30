package mods.eln.vehicle;

import mods.eln.fluid.FluidSpecies;
import mods.eln.misc.Utils;
import mods.eln.sim.fluid.FuelQuality;
import mods.eln.sim.fluid.Species;
import mods.eln.sim.fluid.SpeciesRegistry;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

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
