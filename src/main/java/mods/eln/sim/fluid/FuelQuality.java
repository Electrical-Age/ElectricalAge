package mods.eln.sim.fluid;

import mods.eln.misc.Utils;

/**
 * Fuel quality (refinery milestone M1, Baughn 2026-11-15): what an engine or burner makes of the liquid layer it burns.
 * One mechanism for the furnace burner's coking and the engines' derating and fouling:
 * <ul>
 * <li>the off-window share: the mass share of the layer that boils outside the engine's window (a species without a
 * boiling point, residue, is too heavy for any window). An engine loses DERATE_PER_SHARE (2) % of its power per % of
 * it: a 90 % cut gives 80 %, a 50 % one nothing.</li>
 * <li>the coking index: each species' `coking` by its share (residue 1, heavy oil 0.15, diesel 0.01, light cuts 0).
 * Over the device's balance it fouls (0..FOUL_MAX, that share of its power gone), under it it clears again; no
 * damage.</li>
 * <li>the choke (Baughn 2026-11-23): from its class's limit (TURBINE_CHOKE, PISTON_CHOKE) an engine's injectors choke. It takes no fuel and gives no power
 * until the fuel in it is better; no damage. The furnace burner never chokes: it is meant to burn dirty fuel.</li>
 * </ul>
 */
public final class FuelQuality {
    private FuelQuality() {
    }

    /** Power lost per share of the fuel outside the window. */
    public static final double DERATE_PER_SHARE = 2;
    /** The most a burner or engine fouls: it still gives a tenth. */
    public static final double FOUL_MAX = 0.9;
    /**
     * Fouling cleaned off with wool per carbon black it gives (Baughn 2026-12-04: one per 10 %, the furnace burner;
     * 2026-12-05: the fuel generator and gas turbines too). Fouling builds slowly, so it's a small bonus beside the
     * Carbon Black Burner.
     */
    public static final double CARBON_PER_FOUL = 0.1;

    /** Wool cleaned `foul` off a burner or engine: a carbon black per CARBON_PER_FOUL, whole ones, to the player (or at their feet). */
    public static void carbonFromCleaning(net.minecraft.world.entity.player.Player player, double foul) {
        int carbon = (int) Math.floor(foul / CARBON_PER_FOUL + 1e-9);
        if (carbon > 0) player.getInventory().placeItemBackInInventory(
            new net.minecraft.world.item.ItemStack(mods.eln.registry.ElnRegistry.CARBON_BLACK.get(), carbon), net.minecraft.util.Prediction.SERVER_ONLY);
    }
    /**
     * Wool in hand cleans a fouled (or coked) engine or burner: true if held is wool and there is more than a trace
     * (0.01) to clean. The wool is used (not in creative) and what came off gives carbon black; the caller then sets
     * its fouling to 0. One rule for every engine and burner (Baughn 2026-11-03, 2026-12-05).
     */
    public static boolean cleanWithWool(net.minecraft.world.entity.player.Player player, net.minecraft.world.item.ItemStack held, double foul) {
        if (player == null || held == null || foul <= 0.01 || !held.is(net.minecraft.tags.ItemTags.WOOL)) return false;
        carbonFromCleaning(player, foul);
        if (!player.isCreative()) held.shrink(1);
        return true;
    }

    /**
     * The coking index at which a device neither fouls nor clears. The furnace burner's: a plausible refinery's fuel
     * (Baughn 2026-11-11). An engine's is stricter (Baughn 2026-11-15: hard for a pot still without compromises, easy in
     * the endgame): diesel with over 7 % heavy oil or 1 % residue in it fouls an engine; a pot still's one-pass diesel
     * (78-88 % pure) does, its second pass or a tray column's (97-99 %) doesn't.
     */
    public static final double FURNACE_BALANCE = 0.05, ENGINE_BALANCE = 0.02;
    /**
     * The coking index from which an engine chokes (Baughn 2026-11-23: off-spec fuel loses power at once, fouls over a
     * threshold, and chokes the engine past a further one, set so that a halfway sensible distillery never triggers it
     * but a badly built or uncontrolled one can), by engine class (Baughn 2026-11-24: piston engines can't run heavy
     * oil at all; the turbine keeps it).
     * <ul>
     * <li>TURBINE_CHOKE (the Gas Turbine): between heavy oil (0.15), which it burns, fouling, and dead crude (0.216):
     * crude chokes it, and so does diesel with over 17 % residue in it.</li>
     * <li>PISTON_CHOKE (the Fuel Generator; a diesel motor later): from the Still Pot's GameTests, between a sensibly run
     * still's cuts (gasoline 0.000, diesel 0.022 with its 9 % heavy oil: still_pot_sensible_batch, StillSketchTest) and a
     * badly run one's products (overfired at 25 kW 0.10-0.17: still_pot_overfire, StillSketchTest). A 15 kW batch's
     * product (0.03, still_pot_overfired_batch) fouls a piston engine and doesn't choke it. Straight heavy oil (0.15) and
     * a heavy cut (0.09-0.13) choke one.</li>
     * </ul>
     */
    public static final double TURBINE_CHOKE = 0.18, PISTON_CHOKE = 0.05;
    /** Fouling per unit of index over the balance: dead crude (index 0.2159) fouls a furnace burner at rate 1. */
    public static final double FOUL_PER_INDEX = 1 / (0.2159 - FURNACE_BALANCE);
    /** At rate 1 and full power a device fouls completely in this long (s). */
    public static final double FOUL_SECONDS = 2 * 3600;
    /**
     * Engines foul (and clear) this many times slower than a furnace burner (Baughn 2026-11-15: "4x lower seems fine;
     * that allows players time to consider a fix"): heavy oil takes ~10 % of a gas turbine's power an hour, not 39 %.
     */
    public static final double ENGINE_SLOWER = 4;

    /** The gas turbine's boiling window (K): naphtha to heavy oil (it burns heavy oil today, and real ones do, fouling). */
    public static final double TURBINE_LO = 330, TURBINE_HI = 720;
    /** The Fuel Generator's (K): a spark-ignition engine, gasoline and naphtha (design-398); diesel and heavier derate it. */
    public static final double GENERATOR_LO = 330, GENERATOR_HI = 400;

    /** What a layer is to an engine with a window: its shares too light and too heavy (0..1), and its coking index. */
    public record Rating(double light, double heavy, double coking) {
        public static final Rating CLEAN = new Rating(0, 0, 0);

        /** The share outside the window. */
        public double off() {
            return light + heavy;
        }

        /** The share of its power an engine gets on it: 1 - 2 x the share outside the window, not under 0. */
        public double power() {
            return powerFactor(off());
        }

        /** Does it choke an engine whose class chokes from limit (TURBINE_CHOKE, PISTON_CHOKE): no fuel taken, no power. */
        public boolean choked(double limit) {
            return coking >= limit;
        }
    }

    public static double powerFactor(double off) {
        return Utils.limit(1 - DERATE_PER_SHARE * off, 0, 1);
    }

    /** Rate the liquid layer species id is in, for the window lo..hi (K, normal boiling points). */
    public static Rating rate(FluidNode n, int id, double lo, double hi) {
        double total = id < 0 ? 0 : EaUnits.layerLiquid(n, id);
        if (total <= 0) return Rating.CLEAN;
        return rate(EaUnits.layerKg(n, id), total, lo, hi);
    }

    /** Rate a mix of liquids, by species id (any amounts: only their shares count), for the window lo..hi (K). */
    public static Rating rate(double[] liquid, double lo, double hi) {
        double total = 0;
        for (int j = 2; j < liquid.length; j++) total += Math.max(0, liquid[j]);
        return total <= 0 ? Rating.CLEAN : rate(liquid, total, lo, hi);
    }

    /** The shares of liquid[j] (j from 2) in total, rated for the window lo..hi. */
    static Rating rate(double[] liquid, double total, double lo, double hi) {
        SpeciesRegistry reg = SpeciesRegistry.get();
        double light = 0, heavy = 0, coking = 0;
        for (int j = 2; j < liquid.length; j++) {
            if (liquid[j] <= 0) continue;
            Species sp = reg.byId(j);
            double share = liquid[j] / total;
            coking += share * sp.coking;
            if (sp.kind != Species.Kind.CURVE || sp.tb > hi) heavy += share;   // (no boiling point: it never boils, residue)
            else if (sp.tb < lo) light += share;
        }
        return new Rating(light, heavy, coking);
    }

    /** The coking index of the layer species id is in: its species' `coking` by their shares. */
    public static double layerCoking(FluidNode n, int id) {
        return rate(n, id, 0, Double.MAX_VALUE).coking();
    }

    /** Fouling per FOUL_SECONDS at full power on fuel of this coking index (under 0: it clears). */
    public static double foulRate(double coking, double balance) {
        return FOUL_PER_INDEX * (coking - balance);
    }

    /** The fouling (0..FOUL_MAX) after dt s at this share of full power on fuel of this coking index. */
    public static double foul(double foul, double coking, double balance, double load, double dt) {
        return Math.max(0, Math.min(FOUL_MAX, foul + foulRate(coking, balance) * load * dt / FOUL_SECONDS));
    }

    /** An engine's fouling after dt s: the same law over ENGINE_BALANCE, ENGINE_SLOWER times slower. */
    public static double foulEngine(double foul, double coking, double load, double dt) {
        return foul(foul, coking, ENGINE_BALANCE, load, dt / ENGINE_SLOWER);
    }

    /** An engine's fouling per hour at full power on fuel of this coking index (under 0: it clears). */
    public static double engineFoulPerHour(double coking) {
        return foulRate(coking, ENGINE_BALANCE) * 3600 / (FOUL_SECONDS * ENGINE_SLOWER);
    }

    /** From this fouling a readout says so without sneaking; under the trace, not at all. */
    private static final double FOUL_LOUD = 0.25, FOUL_TRACE = 0.01;

    /** An engine's Fouling line in Jade ("12 % fouled (88 % power)"): see the general form. */
    public static void putFouling(mods.eln.compat.jade.ProbeLines info, double foul, boolean loud) {
        putFouling(info, mods.eln.i18n.I18N.tr("Fouling"), mods.eln.i18n.I18N.tr("%.0f %% fouled (%.0f %% power)"), foul, loud);
    }

    /**
     * A fouling line under key, format taking the percent fouled and the percent left: a headline if it is past
     * FOUL_LOUD, else a detail. Called twice, with loud where the headline goes and without where the detail goes.
     */
    public static void putFouling(mods.eln.compat.jade.ProbeLines info, String key, String format, double foul, boolean loud) {
        if (!(foul > FOUL_TRACE) || foul > FOUL_LOUD != loud) return;
        String line = String.format(format, foul * 100, (1 - foul) * 100);
        if (loud) info.headline(key, line);
        else info.detail(key, line);
    }

    /**
     * An engine's Fuel quality line in Jade: how the liquid layer species id is in suits the window lo..hi, how fast it
     * fouls (not if it chokes the engine, which then burns none of it) and its viscosity. gasOnly: say of a choking
     * liquid that the engine runs on the gas beside it.
     */
    public static String qualityLine(FluidNode v, int id, double lo, double hi, double choke, boolean gasOnly) {
        Rating q = rate(v, id, lo, hi);
        String visc = EaUnits.viscosityText(layerViscosity(v, id));
        if (q.choked(choke)) return describe(q, choke) + (gasOnly ? " " + mods.eln.i18n.I18N.tr("(burning gas only)") : "") + "; " + visc;
        double perHour = engineFoulPerHour(q.coking());
        return String.format("%s; %s; %s", describe(q, choke),
            perHour > 0 ? String.format(mods.eln.i18n.I18N.tr("fouls ~%.0f %%/h"), perHour * 100) : mods.eln.i18n.I18N.tr("burns clean"), visc);
    }

    /** The viscosity (Pa s) of the liquid layer species id is in at the node's temperature: a log mix by mass (Arrhenius). */
    public static double layerViscosity(FluidNode n, int id) {
        double total = id < 0 ? 0 : EaUnits.layerLiquid(n, id);
        if (total <= 0) return 0;
        int layer = n.layerOf(id);
        SpeciesRegistry reg = SpeciesRegistry.get();
        double ln = 0, T = n.T();
        for (int j = 2; j < n.speciesBound(); j++)
            if (n.liquid(j) > 0 && n.layerOf(j) == layer) ln += n.liquid(j) / total * Math.log(Math.max(1e-9, reg.byId(j).muLiquid(T)));
        return Math.exp(ln);
    }

    /**
     * "87 % in range, 13 % too heavy: 74 % power" for a readout; for fuel that chokes an engine, that instead (its power
     * would mislead: it gives none).
     */
    public static String describe(Rating r, double limit) {
        if (r.choked(limit)) return String.format(mods.eln.i18n.I18N.tr("chokes engine; coking %.3f, limit %.2f"), r.coking, limit);
        StringBuilder s = new StringBuilder(String.format("%.0f %% in range", (1 - r.off()) * 100));
        if (r.light > 0.0005) s.append(String.format(", %.0f %% too light", r.light * 100));
        if (r.heavy > 0.0005) s.append(String.format(", %.0f %% too heavy", r.heavy * 100));
        return s.append(String.format(": %.0f %% power", r.power() * 100)).toString();
    }
}
