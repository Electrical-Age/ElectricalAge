package mods.eln.oil;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import mods.eln.fluid.FluidSpecies;
import mods.eln.fluid.PortBridge;
import mods.eln.reservoir.mixin.FlowingFluidInvoker;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Species;
import mods.eln.sim.fluid.SpeciesRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * What a burst vessel spills (Baughn 2026-12-25): each whole bucket of liquid it held a source block beside it, less what
 * boils away as it opens; under a bucket in all, a puddle that dries up. The game's flow and fire do the rest. It is read
 * from the vessel before that is emptied and put into the world after the blast, in the same tick. What is over
 * PER_TICK blocks, or would go on into chunks that aren't loaded, is kept with the level (Rest) and follows.
 */
public final class Spill {
    /** Config failure.spilledBuckets: the most source blocks a burst spills; -1 all, 0 none. */
    public static volatile int limit = -1;

    /** One layer's liquid. alight: hot enough to catch fire by itself. */
    record Liquid(FlowingFluid fluid, double buckets, boolean alight) {
    }

    /** The bottom layer first. */
    private final List<Liquid> liquids = new ArrayList<>();

    /** What would spill of what the nodes hold now. */
    public Spill(Collection<FluidNode> nodes) {
        for (FluidNode n : nodes) {
            n.update();
            double[] left = unboiled(n);
            for (int layer = 0; layer < n.layers(); layer++) {
                List<Integer> ids = new ArrayList<>();
                for (int id = 0; id < left.length; id++) if (left[id] > 0 && n.layerOf(id) == layer) ids.add(id);
                int as = pours(ids, left);
                if (as < 0) continue;
                double kg = 0;
                for (int id : ids) kg += left[id];
                liquids.add(new Liquid(fluid(as), kg / FluidSpecies.kgPerMb(as, false) / 1000, ignites(n, layer)));
            }
        }
    }

    /**
     * The liquid (kg by species id) left of n's once it has opened to 1 atm: what is over its boiling point boils, the
     * lightest first, on the heat of all the liquid with it, until that is used up.
     */
    static double[] unboiled(FluidNode n) {
        SpeciesRegistry reg = SpeciesRegistry.get();
        double[] kg = new double[n.speciesBound()];
        for (int id = 0; id < kg.length; id++) kg[id] = reg.byId(id).gas() ? 0 : n.liquid(id);
        double T = n.T();
        while (true) {
            Species s = null;
            for (int id = 0; id < kg.length; id++) {
                Species o = reg.byId(id);
                if (kg[id] > 0 && o.condensable() && o.tb < T && (s == null || o.tb < s.tb)) s = o;
            }
            if (s == null) return kg;
            double heat = 0, need = kg[s.id] * s.latentTb;
            for (int id = 0; id < kg.length; id++) if (kg[id] > 0) heat += kg[id] * (reg.byId(id).uLiquid(T) - reg.byId(id).uLiquid(s.tb));
            if (heat < need) {
                kg[s.id] *= 1 - heat / need;
                return kg;
            }
            T -= (T - s.tb) * need / heat;
            kg[s.id] = 0;
        }
    }

    /**
     * The species a layer of these pours out as: a mixture's (crude) if it still looks like one, its main species'
     * if that is nearly all of it, else that of the heaviest that is a tenth of it: a blend never comes out as something
     * lighter and dearer. -1 if none of it has a block.
     */
    static int pours(List<Integer> ids, double[] kg) {
        SpeciesRegistry reg = SpeciesRegistry.get();
        double all = 0;
        for (int id : ids) all += kg[id];
        for (int a = 2; a < reg.size() && all > 0; a++) {
            double[][] mix = reg.mixture(a, true);
            if (mix == null || fluid(a) == null) continue;
            double same = 0;
            for (int i = 0; i < mix[0].length; i++) if (ids.contains((int) mix[0][i])) same += Math.min(kg[(int) mix[0][i]] / all, mix[1][i]);
            if (same >= PortBridge.ALIAS_OVERLAP) return a;
        }
        int best = -1;
        for (int id : ids) {
            if (fluid(id) == null || kg[id] < 0.1 * all) continue;
            if (kg[id] >= EaUnits.PURE_SHARE * all) return id;
            if (best < 0 || reg.byId(id).rhoL > reg.byId(best).rhoL) best = id;
        }
        return best;
    }

    private static FlowingFluid fluid(int id) {
        return FluidSpecies.fluid(id, false) instanceof FlowingFluid f && !f.defaultFluidState().createLegacyBlock().isAir() ? f : null;
    }

    /** Its liquids, bottom first: "water 3.0, crude_oil 4.0 hot" (buckets). */
    @Override
    public String toString() {
        return liquids.stream().map(l -> String.format(java.util.Locale.ROOT, "%s %.1f%s", BuiltInRegistries.FLUID.getKey(l.fluid).getPath(),
            l.buckets, l.alight ? " hot" : "")).collect(java.util.stream.Collectors.joining(", "));
    }

    /** A leak's rule (SteamJet.burn): a tenth of it or more is over its autoignition temperature. */
    private static boolean ignites(FluidNode n, int layer) {
        SpeciesRegistry reg = SpeciesRegistry.get();
        double all = 0;
        for (int id = 0; id < n.speciesBound(); id++) if (n.layerOf(id) == layer) all += n.liquid(id);
        for (int id = 0; id < n.speciesBound(); id++)
            if (n.layerOf(id) == layer && reg.byId(id).flammable() && n.T() >= reg.byId(id).autoignition && n.liquid(id) >= 0.1 * all) return true;
        return false;
    }

    /** A flame on every so many sources of a spill that ignites by itself. */
    static final int FLAME_EVERY = 8;
    /** The most sources a spill places in a tick, and the most blocks it looks at for them (about 5 ms, measured). */
    static final int PER_TICK = 512, LOOKS_PER_TICK = 8192;

    /** Less than this many buckets leaves no puddle (the water in a turbine's steam). */
    static final double LEAST = 0.05;

    /** Put it into the world round the vessel's blocks cells. Returns the source blocks placed at once. */
    public int pour(ServerLevel level, Collection<BlockPos> cells) {
        if (limit == 0 || cells.isEmpty()) return 0;
        List<Liquid> out = new ArrayList<>();
        BlockPos first = cells.iterator().next();
        for (Liquid l : liquids) {
            if (l.fluid.isSame(Fluids.WATER) && level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, first)) {
                level.playSound(null, first, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5f, 2.6f);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, first.getX() + 0.5, first.getY() + 1, first.getZ() + 0.5, 8, 0.5, 0.5, 0.5, 0);
            } else out.add(l);
        }
        List<Part> parts = new ArrayList<>();
        int room = limit < 0 ? Integer.MAX_VALUE : limit;
        for (Liquid l : out) {
            int n = Math.min(whole(l), room);
            if (n > 0) parts.add(new Part(l.fluid, n, l.alight));
            room -= n;
        }
        if (parts.isEmpty()) {
            out.stream().filter(l -> l.buckets >= LEAST).max(Comparator.comparingDouble(Liquid::buckets)).ifPresent(l -> puddle(level, new Flood(level, cells, 0), l.fluid));
            return 0;
        }
        Rest rest = new Rest(List.copyOf(cells), parts, parts.stream().mapToInt(Part::buckets).sum());
        int placed = rest.place(level);
        if (!rest.parts.isEmpty()) {
            Rests all = level.getDataStorage().computeIfAbsent(Rests.TYPE);
            all.list.add(rest);
            all.setDirty();
        }
        return placed;
    }

    /** Main thread, from OilReservoirs.tick: the next blocks of the spills that aren't all out yet. */
    static void tick(ServerLevel level) {
        Rests all = level.getDataStorage().get(Rests.TYPE);
        if (all == null || all.list.isEmpty()) return;
        // (one a tick, in turn: big bursts at once don't add up)
        for (Rest r : all.list) {
            if (!r.ready(level)) continue;
            all.list.remove(r);
            r.place(level);
            if (!r.parts.isEmpty()) all.list.add(r);
            all.setDirty();
            return;
        }
    }

    /** Sources of fluid still to place. */
    record Part(FlowingFluid fluid, int buckets, boolean alight) {
        static final Codec<Part> CODEC = RecordCodecBuilder.create(i -> i.group(
            BuiltInRegistries.FLUID.byNameCodec().fieldOf("fluid").forGetter(Part::fluid),
            Codec.INT.fieldOf("buckets").forGetter(Part::buckets),
            Codec.BOOL.fieldOf("alight").forGetter(Part::alight)
        ).apply(i, (f, n, a) -> new Part((FlowingFluid) f, n, a)));
    }

    /** What is still to come of a spill of all buckets from the vessel at cells. */
    static final class Rest {
        static final Codec<Rest> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.listOf().fieldOf("cells").forGetter(r -> r.cells),
            Part.CODEC.listOf().fieldOf("parts").forGetter(r -> List.copyOf(r.parts)),
            Codec.INT.fieldOf("all").forGetter(r -> r.all)
        ).apply(i, Rest::new));

        final List<BlockPos> cells;
        final ArrayDeque<Part> parts;
        final int all;
        /** Where it has got to; not saved: a new one goes on over what lies there. */
        private Flood flood;
        /** An unloaded block it could go on to: it waits for that. */
        private BlockPos waits;
        private final List<BlockPos> hot = new ArrayList<>();

        Rest(List<BlockPos> cells, List<Part> parts, int all) {
            this.cells = cells;
            this.parts = new ArrayDeque<>(parts);
            this.all = all;
        }

        boolean ready(ServerLevel level) {
            return level.isLoaded(waits != null ? waits : cells.getFirst());
        }

        /** Places what a tick allows; what finds no place at all is lost. Returns the sources placed. */
        int place(ServerLevel level) {
            if (flood == null) flood = new Flood(level, cells, all);
            waits = null;
            flood.looks = LOOKS_PER_TICK;
            int placed = 0;
            while (!parts.isEmpty() && placed < PER_TICK) {
                Part l = parts.poll();
                BlockPos p = flood.place(l.fluid, 8);
                if (p == null) {
                    if (flood.left <= 0) flood.unloaded = null;   // (it has looked far enough)
                    boolean later = flood.looks <= 0 && flood.left > 0;
                    if (later || flood.unloaded != null) parts.addFirst(l);
                    if (!later) {
                        if (flood.unloaded == null) parts.clear();
                        waits = flood.unloaded;
                        flood = null;
                    }
                    break;
                }
                if (l.alight && placed % FLAME_EVERY == 0) hot.add(p);
                placed++;
                if (l.buckets > 1) parts.addFirst(new Part(l.fluid, l.buckets - 1, l.alight));
            }
            // (its flames last: a fire on the floor would keep the rest from lying over it)
            if (parts.isEmpty() || waits != null) {
                for (BlockPos p : hot) if (level.getBlockState(p).getBlock() instanceof FuelBlock f) f.light(level, p, null);
                hot.clear();
            }
            return placed;
        }
    }

    /** For tests: the level's spills that aren't all out yet, saved and read back; the buckets still to come of each. */
    public static List<Integer> reload(ServerLevel level) {
        Rests all = level.getDataStorage().computeIfAbsent(Rests.TYPE);
        var saved = Rests.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, all).getOrThrow();
        all.list.clear();
        all.list.addAll(Rests.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, saved).getOrThrow().list);
        return all.list.stream().map(r -> r.parts.stream().mapToInt(Part::buckets).sum()).toList();
    }

    /** A level's spills that aren't all out yet, saved with it. */
    static final class Rests extends SavedData {
        static final Codec<Rests> CODEC = Rest.CODEC.listOf().fieldOf("spills").xmap(Rests::new, r -> List.copyOf(r.list)).codec();
        static final SavedDataType<Rests> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath("eln", "spills"), () -> new Rests(List.of()), CODEC);
        final List<Rest> list;

        Rests(List<Rest> list) {
            this.list = new ArrayList<>(list);
        }
    }

    /** (A bucket put in is a little less: some of it is vapour in the vessel's air.) */
    private static int whole(Liquid l) {
        return (int) Math.floor(l.buckets + 0.05);
    }

    /** Less than a bucket: a flowing block and what flows from it beside it, gone after a few flow ticks. */
    private static void puddle(ServerLevel level, Flood flood, FlowingFluid fluid) {
        BlockPos p = flood.place(fluid, 7);
        if (p == null) return;
        int edge = 7 - (level.getBlockState(p).getBlock() instanceof FuelBlock f ? f.pour.drop() : 1);
        for (Direction d : Direction.Plane.HORIZONTAL)
            if (flood.reaches(fluid, p, p.relative(d), d)) Pour.place(level, p.relative(d), fluid, edge);
    }

    /**
     * Where a liquid from the vessel comes to lie: it falls where it can, fills what it fell into, and spreads over the
     * floor from there, the nearest free block first, up to the vessel's top. It goes on over what lies there already (its
     * own and other liquids, not lava), and only where the game lets the fluid flow, which is where claims mods stop it.
     * Never into a chunk that isn't loaded (unloaded: one it would have gone on into), nor out of the world. It looks at no more blocks than 16 a bucket and 4096, so
     * that a tank in a sea ends; every source lies within reach of that.
     */
    private static final class Flood {
        private record Cell(BlockPos pos, int steps, int order) {
        }

        final ServerLevel level;
        final PriorityQueue<Cell> edge = new PriorityQueue<>(Comparator.<Cell>comparingInt(c -> c.pos.getY()).thenComparingInt(Cell::steps).thenComparingInt(Cell::order));
        final Set<BlockPos> seen = new HashSet<>();
        final Collection<BlockPos> cells;
        int top = Integer.MIN_VALUE, left, looks = LOOKS_PER_TICK, order;
        BlockPos unloaded;

        Flood(ServerLevel level, Collection<BlockPos> cells, int buckets) {
            this.level = level;
            this.cells = cells;
            left = 4096 + 16 * buckets;
            for (BlockPos c : cells) top = Math.max(top, c.getY());
        }

        /** The next place for fluid, filled with it (amount as Pour.place); null if there is none. */
        BlockPos place(FlowingFluid fluid, int amount) {
            if (seen.isEmpty())
                for (BlockPos c : cells) {
                    if (!level.isLoaded(c)) unloaded = c;
                    else if (Pour.takes(level.getBlockState(c), fluid)) add(c, 0);   // (a vehicle's own block)
                    else spread(fluid, c, -1);
                }
            while (left > 0 && looks > 0) {
                Cell c = edge.poll();
                if (c == null) return null;
                left--;
                looks--;
                BlockState s = level.getBlockState(c.pos);
                if (!Pour.takes(s, fluid)) {
                    if (lies(s)) spread(fluid, c.pos, c.steps);
                    continue;
                }
                BlockPos below = c.pos.below();
                if (level.isOutsideBuildHeight(below)) continue;   // (over the void)
                if (Pour.takes(level.getBlockState(below), fluid)) {
                    // (it falls: this block is looked at again once those under it are full)
                    if (!seen.contains(below) && reaches(fluid, c.pos, below, Direction.DOWN)) {
                        add(below, c.steps);
                        edge.add(c);
                    }
                    continue;
                }
                if (!Pour.place(level, c.pos, fluid, amount)) continue;
                spread(fluid, c.pos, c.steps);
                return c.pos;
            }
            return null;
        }

        private void add(BlockPos p, int steps) {
            if (seen.add(p.immutable())) edge.add(new Cell(p.immutable(), steps, order++));
        }

        private void spread(FlowingFluid fluid, BlockPos p, int steps) {
            for (Direction d : Direction.values()) {
                BlockPos to = p.relative(d);
                if ((d != Direction.DOWN || steps < 0) && to.getY() <= top && !seen.contains(to) && reaches(fluid, p, to, d)) add(to, steps + 1);
            }
        }

        /** Whether fluid gets from one block into the next, as if the first were air (the vessel's own blocks are solid). */
        boolean reaches(FlowingFluid fluid, BlockPos from, BlockPos to, Direction d) {
            if (!level.isInWorldBounds(to)) return false;
            // (nor beside one: setting a block loads the chunks of those next to it)
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos q = to.relative(side);
                if (level.isLoaded(q)) continue;
                if (unloaded == null) unloaded = q.immutable();
                return false;
            }
            BlockState s = level.getBlockState(to);
            if (lies(s)) s = Blocks.AIR.defaultBlockState();
            else if (!Pour.takes(s, fluid)) return false;
            return ((FlowingFluidInvoker) fluid).eln$canMaybePassThrough(level, from, Blocks.AIR.defaultBlockState(), d, to, s, Fluids.EMPTY.defaultFluidState());
        }

        /** A liquid that lies there. */
        private static boolean lies(BlockState s) {
            return s.getBlock() instanceof LiquidBlock && !s.getFluidState().is(FluidTags.LAVA);
        }
    }
}
