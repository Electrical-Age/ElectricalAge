package mods.eln.oil;

import com.mojang.serialization.Codec;
import mods.eln.reservoir.Reservoir;
import mods.eln.reservoir.Reservoirs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.Map;

/**
 * How an oil lake gives up its last oil (todo #138; Baughn 2026-10-30, after Argon's a3; reworked 2026-11-08):
 * <ul>
 * <li>primary: a pump takes oil from the lake at its full rate, all of it if it can;</li>
 * <li>seepage: the lake refills from fractures at a rate lerped by its fill (Baughn 2026-11-11, "so it's easier to
 * tell what's going on"): none when full, SEEP_SHARE of a 4 kW (400V) oil pump's nominal rate at FULL_AT of its capacity and
 * below. The seepage goes into the lake, not to the pumps (Baughn 2026-11-08: more pumps mustn't mean more oil), so the
 * lake's pumps share it by draining what came in. It is caught up lazily, by the game time since the lake was last
 * looked at, so a lake left alone refills (ever more slowly as it nears full);</li>
 * <li>boosted: steam pumped down a second well (SteamInjectionElement; water with it by its heat) pays for oil at STEAM_KG_PER_BUCKET, which raises
 * the seepage, by the same lerp, to STEAM_SHARE of a 4 kW pump's rate (100 %: a 4 kW pump's full rate at FULL_AT and below).</li>
 * </ul>
 * Surface ponds (OilPonds, keys "oil-pond:") don't recover at all: they run dry (Baughn 2026-11-08: only the lake below
 * regenerates). Water lakes (Watershed) aren't touched either (Baughn: no infinite water). The steam's credit and each
 * lake's last seepage time are kept per lake (SavedData eln:oil_recovery).
 * <p>
 * The steam stays in the lake (Baughn 2026-12-21, not a fully physical process): its heat above the ambient goes into a
 * heat bank that falls to 1/e in HEAT_TAU_S, tick by tick, into what the lake's pumps take (lost to the rock while none do; takeHeat), and its
 * water, less the crude it paid for, into a water bank the pumps bring up with the crude (produced()).
 */
public final class OilRecovery extends SavedData {
    /** Config (ElnConfig oil.*): the fill (share of capacity) at and below which seepage is at its most; that most
     *  without steam and with it (shares of a pump's nominal rate); the steam injected per bucket of crude (kg). */
    public static volatile double fullAt = 0.25, seepShare = 0.25, steamShare = 1.0, steamKgPerBucket = 0.2;
    /** The most crude (mB) steam may have paid for ahead: one oil pump's tank. */
    public static final double BOOST_CAP_MB = OilPumpDescriptor.TANK_MB;

    public enum Regime { PRIMARY, SEEPAGE, BOOSTED }

    final Map<String, Double> boost;
    /** Per lake: the steam's heat banked (J above ambient), the water owed (mB), the hottest steam injected (K). */
    final Map<String, Double> heat, water, steamK;
    /** Per lake: the game time its heat bank was last brought up to. */
    final Map<String, Long> heatTime;
    /** The heat bank's time constant (s): it falls to 1/e in this time, to pumps or the rock. */
    public static final double HEAT_TAU_S = 600;
    /** The hottest the lake's fluids come up (K), and never above the steam's: 90 C, under the boil at the flange. */
    public static final double MAX_PRODUCED_K = 363.15;
    /** Crude's specific heat (J/kg/K). */
    static final double CRUDE_CP = 2000;
    /** Per lake: the game time its seepage was last caught up to, and the fraction of a mB not given yet. */
    final Map<String, Long> seepTime;
    final Map<Integer, Double> seepCarry = new HashMap<>();

    /** A 4 kW oil pump's (the 400V's) nominal rate from 40 blocks down (its tooltip's), mB/s: the seepage's yardstick. (The 230V pump's
     *  until it went to 1 kW on 2026-12-07; the yardstick kept its 4 kW, so lakes seep as before.) */
    static double pumpRate() {
        return 4000 / OilPumpDescriptor.energyPerMb(false, 40);
    }

    /** A lake's most seepage (mB/s), at FULL_AT of its capacity and below: SEEP_SHARE of a pump's nominal rate. */
    public static double seepRate() {
        return seepShare * pumpRate();
    }

    /** The lerp by fill: 0 when full, 1 at FULL_AT of its capacity and below. */
    public static double fillFactor(Reservoir r) {
        double c = Math.max(1, r.capacity()), span = c * (1 - fullAt);
        return span <= 0 ? (r.amount() < c ? 1 : 0) : Math.max(0, Math.min(1, (c - r.amount()) / span));
    }

    /** The lake's seepage now (mB/s), without steam. */
    public static double seepRate(Reservoir r) {
        return seepRate() * fillFactor(r);
    }

    /**
     * What a lake holding a of capacity c gains in dt seconds at most rate R (mB/s), lerped by fill: R up to FULL_AT,
     * then an exponential approach to full (the rate falls linearly with the room left).
     */
    public static double gain(double a, double c, double R, double dt) {
        if (R <= 0 || dt <= 0 || a >= c) return 0;
        double cf = fullAt * c, g = 0;
        if (a < cf) {
            if (R * dt <= cf - a) return R * dt;
            dt -= (cf - a) / R;
            g = cf - a;
            a = cf;
        }
        double span = c - cf;
        if (span <= 0) return g;
        return g + (c - a) * (1 - Math.exp(-dt * R / span));
    }

    OilRecovery(Map<String, Double> boost, Map<String, Long> seepTime, Map<String, Double> heat, Map<String, Double> water,
                Map<String, Double> steamK, Map<String, Long> heatTime) {
        this.boost = new HashMap<>(boost);
        this.seepTime = new HashMap<>(seepTime);
        this.heat = new HashMap<>(heat);
        this.water = new HashMap<>(water);
        this.steamK = new HashMap<>(steamK);
        this.heatTime = new HashMap<>(heatTime);
    }

    static final Codec<OilRecovery> CODEC = com.mojang.serialization.codecs.RecordCodecBuilder.create(i -> i.group(
        Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).fieldOf("boost").forGetter(r -> r.boost),
        // (saves before 2026-11-08 have none: lakes start seeping from when they're next looked at)
        Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("seep_time", Map.of()).forGetter(r -> r.seepTime),
        // (saves before 2026-12-21 have none: no banked heat or water)
        Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).optionalFieldOf("heat", Map.of()).forGetter(r -> r.heat),
        Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).optionalFieldOf("water", Map.of()).forGetter(r -> r.water),
        Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).optionalFieldOf("steam_k", Map.of()).forGetter(r -> r.steamK),
        Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("heat_time", Map.of()).forGetter(r -> r.heatTime)
    ).apply(i, OilRecovery::new));

    static final SavedDataType<OilRecovery> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath("eln", "oil_recovery"),
        () -> new OilRecovery(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of()), CODEC);

    public static OilRecovery get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Is it an oil lake or pond (not a water one)? */
    public static boolean oil(Reservoir r) {
        return r != null && r.kind().equals(OilReservoirs.KIND);
    }

    /** Reservoirs found to be surface ponds, by id (not saved: a pond's key never changes). */
    final Map<Integer, Boolean> pond = new HashMap<>();

    /** Does it recover (seepage, steam)? Oil lakes do; surface ponds don't (Baughn 2026-11-08). */
    public static boolean recovers(ServerLevel level, Reservoir r) {
        if (!oil(r)) return false;
        return !get(level).pond.computeIfAbsent(r.id(), id -> {
            String k = mods.eln.reservoir.ReservoirData.get(level).keyOf(id);
            return k != null && k.startsWith(OilPonds.POND);
        });
    }

    /** The amount (mB) at and below which an oil lake seeps at its most: FULL_AT of its capacity. */
    public static long tail(Reservoir r) {
        return (long) Math.floor(fullAt * r.capacity());
    }

    /** Crude (mB) the steam injected into the lake has paid for and pumps haven't taken yet. */
    public double boost(Reservoir r) {
        return boost.getOrDefault(Integer.toString(r.id()), 0.0);
    }

    public Regime regime(Reservoir r) {
        if (r.amount() > tail(r)) return Regime.PRIMARY;
        return boost(r) >= 1 ? Regime.BOOSTED : Regime.SEEPAGE;
    }

    /**
     * Catches the lake's seepage up to now, for the game time since it was last done: the lerped seepage, plus what the
     * steam paid for raises it towards STEAM_SHARE (that extra taken from the steam's credit). Returns the mB given.
     */
    public long seep(ServerLevel level, Reservoir r) {
        if (!recovers(level, r)) return 0;
        String k = Integer.toString(r.id());
        long now = level.getGameTime();
        Long last = seepTime.put(k, now);
        setDirty();
        if (last == null || now <= last) return 0;
        long room = r.capacity() - r.amount();
        if (room <= 0) {
            seepCarry.remove(r.id());
            return 0;
        }
        double dt = (now - last) / 20.0, a = r.amount(), c = r.capacity();
        double base = gain(a, c, seepRate(), dt), extra = 0, b = boost(r);
        if (b >= 1 && steamShare > seepShare) {
            extra = Math.min(b, gain(a, c, steamShare * pumpRate(), dt) - base);
            boost.put(k, b - extra);
        }
        double mb = base + extra + seepCarry.getOrDefault(r.id(), 0.0);
        long whole = (long) Math.min(Math.floor(mb), room);
        seepCarry.put(r.id(), whole < room ? mb - whole : 0.0);
        return whole > 0 ? Reservoirs.give(level, r, whole, false) : 0;
    }

    /** GameTests: pretend the lake's seepage was last caught up at this game time. */
    public void seepTimeForTests(Reservoir r, long time) {
        seepTime.put(Integer.toString(r.id()), time);
    }

    /** The steam (kg) the lake's credit has room for (BOOST_CAP_MB). */
    public double roomKg(Reservoir r) {
        return Math.max(0, BOOST_CAP_MB - boost(r)) / 1000 * steamKgPerBucket;
    }

    /**
     * Steam and the water that comes down with it (kg, at steamKelvin) into the lake: crude paid for (mB), and their heat
     * above ambientK and the water that much crude's steam brings (waterPerCrude) banked. Steam pays at steamKgPerBucket, water by its heat against
     * steam's (Baughn 1586878584771977440: about a quarter at 171 C, nothing at the ambient, so flooding with cold water
     * still gains no oil). Returns what it took (kg): of what pays, none past BOOST_CAP_MB.
     */
    public double inject(ServerLevel level, Reservoir r, double steamKg, double waterKg, double steamKelvin, double ambientK) {
        if (!recovers(level, r) || steamKg + waterKg <= 0) return 0;
        double cold = mods.eln.sim.fluid.Water.hLiquid(ambientK);
        double steamJ = Math.max(1, mods.eln.sim.fluid.Water.hVapour(steamKelvin) - cold), waterJ = Math.max(0, mods.eln.sim.fluid.Water.hLiquid(steamKelvin) - cold);
        double asSteam = steamKg + waterKg * waterJ / steamJ, share = asSteam > 0 ? Math.min(1, roomKg(r) / asSteam) : 1;
        if (share <= 0) return 0;
        String k = Integer.toString(r.id());
        double mb = asSteam * share / steamKgPerBucket * 1000, kg = (steamKg + waterKg) * share;
        catchUpHeat(level, k);
        boost.merge(k, mb, Double::sum);
        heat.merge(k, asSteam * share * steamJ, Double::sum);
        // (steam's own water; the rest of what came down as water stays in the rock, or cold water would load the lake's
        // pumps with water to lift for as long as it was let run)
        water.merge(k, mb * waterPerCrude(), Double::sum);
        steamK.merge(k, steamKelvin, Math::max);
        setDirty();
        return kg;
    }

    /** Water (mB) the steam left in the lake for each mB of crude it paid for: its water, less the crude. */
    public static double waterPerCrude() {
        return Math.max(0, steamKgPerBucket / 1000 / mods.eln.sim.fluid.EaUnits.KG_PER_MB_WATER - 1);
    }

    /** The heat banked in the lake now (J; decayed to now, read only: reading spends nothing) and the water owed (mB). */
    public double heat(ServerLevel level, Reservoir r) {
        String k = Integer.toString(r.id());
        double h = heat.getOrDefault(k, 0.0);
        Long last = heatTime.get(k);
        long now = level.getGameTime();
        return last == null || now <= last ? h : h * Math.exp(-(now - last) / 20.0 / HEAT_TAU_S);
    }

    public double water(Reservoir r) {
        return water.getOrDefault(Integer.toString(r.id()), 0.0);
    }

    /** One game tick (s): the bank gives out its heat by the tick. */
    static final double TICK_S = 0.05;

    /**
     * Brings lake k's heat bank to now, once a tick whoever asks: of what it gave out since it was last brought up, the
     * last tick's is this tick's pool, which the lake's pumps share (takeHeat); the rest, and a pool no pump took,
     * went into the rock. Returns the bank (J).
     */
    double catchUpHeat(ServerLevel level, String k) {
        long now = level.getGameTime();
        Long last = heatTime.put(k, now);
        double h = heat.getOrDefault(k, 0.0);
        if (last != null && now <= last) return h;
        setDirty();
        if (last == null || h <= 0) {
            pool.remove(k);
            return h;
        }
        double before = h * Math.exp(-(now - last - 1) * TICK_S / HEAT_TAU_S);   // (the bank a tick ago: the rest is lost)
        double give = before * (1 - Math.exp(-TICK_S / HEAT_TAU_S));
        h = before - give;
        pool.put(k, give);
        if (h < 1) heat.remove(k);
        else heat.put(k, h);
        return h;
    }

    /** Per lake: the heat the bank gave out this tick (J) that no pump has taken yet. Not saved. */
    final Map<String, Double> pool = new HashMap<>();

    /**
     * A pump drawing crudeMb (and its water) from lake r this tick takes of the heat the bank gives out this tick (J)
     * what warms that to its cap (producedK's), and leaves the rest to the lake's other pumps.
     */
    public double takeHeat(ServerLevel level, Reservoir r, double crudeMb, double ambientK) {
        if (!recovers(level, r) || crudeMb <= 0) return 0;
        String k = Integer.toString(r.id());
        catchUpHeat(level, k);
        Double j = pool.get(k);
        if (j == null || j <= 0) return 0;
        double w = Math.min(water.getOrDefault(k, 0.0), crudeMb * waterPerCrude());   // (as produced() gives it)
        double want = Math.max(0, topK(k) - ambientK) * mcp(crudeMb, w);
        double t = Math.min(j, want);
        pool.put(k, j - t);
        return t;
    }

    /** The heat capacity (J/K) of crudeMb of crude and waterMb of water. */
    static double mcp(double crudeMb, double waterMb) {
        return crudeMb * OilPumpDescriptor.CRUDE_KG_PER_L * OilPumpDescriptor.LITRES_PER_MB * CRUDE_CP
            + waterMb * mods.eln.sim.fluid.EaUnits.KG_PER_MB_WATER * mods.eln.sim.fluid.Water.CP_L;
    }

    /** The hottest lake k's fluids come up (K): MAX_PRODUCED_K, and never above its steam's. */
    double topK(String k) {
        return Math.min(MAX_PRODUCED_K, steamK.getOrDefault(k, MAX_PRODUCED_K));
    }

    /**
     * A pump on lake r took crudeMb, holding heatJ the lake gave it since its last lot (takeHeat): the water (mB) that
     * comes up with it (waterPerCrude of it while the bank lasts) and the temperature (K) both come up at: the ambient,
     * plus that heat in them, at most MAX_PRODUCED_K and the steam's temperature (heat over that went into the rock).
     * Returns {water mB, kelvin}.
     */
    public double[] produced(ServerLevel level, Reservoir r, double crudeMb, double heatJ, double ambientK) {
        if (!recovers(level, r) || crudeMb <= 0) return new double[]{0, ambientK};
        String k = Integer.toString(r.id());
        double w = Math.min(water.getOrDefault(k, 0.0), crudeMb * waterPerCrude());
        if (w > 0) {
            double left = water.get(k) - w;
            if (left < 1e-6) water.remove(k);
            else water.put(k, left);
            setDirty();
        }
        if (heatJ <= 0) return new double[]{w, ambientK};
        return new double[]{w, ambientK + Math.min(heatJ / mcp(crudeMb, w), Math.max(0, topK(k) - ambientK))};
    }

    /**
     * A pump takes up to `want` mB: the lake's seepage (and what steam paid for) caught up first, then from the lake.
     * Returns {mB taken, regime ordinal}.
     */
    public long[] take(ServerLevel level, Reservoir r, long want) {
        seep(level, r);
        Regime before = regime(r);
        long got = Reservoirs.take(level, r, want, false);
        return new long[]{got, before.ordinal()};
    }

    /** For Jade: the lake's state in a few words. */
    public static String describe(ServerLevel level, Reservoir r) {
        if (!recovers(level, r)) return String.format("Pond #%d (%s)", r.id(), mods.eln.misc.Utils.plotPercent((double) r.amount() / Math.max(1, r.capacity())));
        get(level).seep(level, r);
        long cap = Math.max(1, r.capacity());
        String pct = mods.eln.misc.Utils.plotPercent((double) r.amount() / cap);
        return banked(level, r, switch (get(level).regime(r)) {
            case PRIMARY -> r.amount() >= cap ? String.format("Lake #%d (full)", r.id())
                : String.format("Lake #%d (%s, seeping %.1f mB/s)", r.id(), pct, seepRate(r));
            case SEEPAGE -> String.format("Lake #%d (%s, seeping %.1f mB/s)", r.id(), pct, seepRate(r));
            case BOOSTED -> String.format("Lake #%d (%s, seeping %.1f mB/s, steam-boosted %.1f B)", r.id(),
                pct, steamShare * pumpRate() * fillFactor(r), get(level).boost(r) / 1000);
        });
    }

    /** s with the lake's banked steam heat and water, if any: "..., steam heat 1.2 MJ, water 4.0 B)". */
    static String banked(ServerLevel level, Reservoir r, String s) {
        OilRecovery rec = get(level);
        double h = rec.heat(level, r), w = rec.water(r);
        if (h < 1 && w < 1) return s;
        String extra = (h >= 1 ? ", steam heat " + mods.eln.api.Meters.joules(h) : "")
            + (w >= 1 ? ", water " + mods.eln.sim.fluid.EaUnits.volume(w) : "");
        return s.endsWith(")") ? s.substring(0, s.length() - 1) + extra + ")" : s + extra;
    }
}
