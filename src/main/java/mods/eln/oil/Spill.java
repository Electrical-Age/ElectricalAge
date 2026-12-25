package mods.eln.oil;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import mods.eln.Eln;
import mods.eln.fluid.FluidSpecies;
import mods.eln.fluid.PortBridge;
import mods.eln.misc.Coordonate;
import mods.eln.node.NodeManager;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.oil.mixin.FlowingFluidInvoker;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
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
    /** The most sources a level's spills place in a tick together, and the most blocks they look at for them (about 5 ms, measured). */
    static final int PER_TICK = 512, LOOKS_PER_TICK = 8192;
    /** The game time a spill that can't go on is kept for: a day. */
    static final int KEPT = 24000;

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
            out.stream().filter(l -> l.buckets >= LEAST).max(Comparator.comparingDouble(Liquid::buckets)).ifPresent(l -> puddle(level, new Flood(level, cells, null, 0, new HashSet<>()), l.fluid));
            return 0;
        }
        Set<Block> was = new HashSet<>();
        for (BlockPos c : cells) was.add(level.getBlockState(c).getBlock());
        Rest rest = new Rest(List.copyOf(cells), List.copyOf(was), parts, parts.stream().mapToInt(Part::buckets).sum(), level.getGameTime());
        Rests all = level.getDataStorage().computeIfAbsent(Rests.TYPE);
        int placed = rest.place(level, all);
        if (!rest.parts.isEmpty()) {
            all.list.add(rest);
            all.setDirty();
        }
        return placed;
    }

    /** Main thread, from OilReservoirs.tick: the next blocks of the spills that aren't all out yet, in turn. */
    static void tick(ServerLevel level) {
        Rests all = level.getDataStorage().get(Rests.TYPE);
        if (all == null || all.list.isEmpty()) return;
        if (all.list.removeIf(r -> level.getGameTime() - r.since > KEPT)) all.setDirty();
        for (Rest r : List.copyOf(all.list)) {
            if (all.spent(level)) return;
            if (!r.ready(level)) continue;
            all.list.remove(r);
            r.place(level, all);
            if (!r.parts.isEmpty()) all.list.add(r);
            all.setDirty();
        }
    }

    /** Sources of fluid still to place. */
    record Part(FlowingFluid fluid, int buckets, boolean alight) {
        static final Codec<Part> CODEC = RecordCodecBuilder.create(i -> i.group(
            BuiltInRegistries.FLUID.byNameCodec().comapFlatMap(f -> f instanceof FlowingFluid l ? DataResult.success(l) : DataResult.error(() -> "no liquid: " + f), f -> f)
                .fieldOf("fluid").forGetter(Part::fluid),
            Codec.INT.fieldOf("buckets").forGetter(Part::buckets),
            Codec.BOOL.fieldOf("alight").forGetter(Part::alight)
        ).apply(i, Part::new));
    }

    /** What is still to come of a spill of all buckets from the vessel at cells, which burst at game time since. was: what
     *  stood in the cells then (its wreck); where something else solid stands now, nothing comes out. */
    static final class Rest {
        static final Codec<Rest> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.listOf().fieldOf("cells").forGetter(r -> r.cells),
            BuiltInRegistries.BLOCK.byNameCodec().listOf().fieldOf("was").forGetter(r -> r.was),
            Part.CODEC.listOf().fieldOf("parts").forGetter(r -> List.copyOf(r.parts)),
            Codec.INT.fieldOf("all").forGetter(r -> r.all),
            Codec.LONG.fieldOf("since").forGetter(r -> r.since),
            BlockPos.CODEC.listOf().optionalFieldOf("own", List.of()).forGetter(r -> List.copyOf(r.own))
        ).apply(i, (cells, was, parts, all, since, own) -> {
            Rest r = new Rest(cells, was, parts, all, since);
            r.own.addAll(own);
            return r;
        }));

        final List<BlockPos> cells;
        final List<Block> was;
        final ArrayDeque<Part> parts;
        final int all;
        final long since;
        /** The water it placed: that is no lake. */
        final Set<BlockPos> own = new HashSet<>();
        /** Where it has got to; not saved: a new one goes on over what lies there. */
        private Flood flood;
        /** An unloaded block it could go on to: it waits for that. */
        private BlockPos waits;
        /** The sources placed that light themselves. */
        private final List<BlockPos> hot = new ArrayList<>();

        Rest(List<BlockPos> cells, List<Block> was, List<Part> parts, int all, long since) {
            this.cells = cells;
            this.was = was;
            this.parts = new ArrayDeque<>(parts);
            this.all = all;
            this.since = since;
        }

        boolean ready(ServerLevel level) {
            return level.isLoaded(waits != null ? waits : cells.getFirst());
        }

        /** Places what is left of the tick's budget; what finds no place at all is lost. Returns the sources placed. */
        int place(ServerLevel level, Rests budget) {
            if (budget.spent(level)) return 0;
            if (flood == null) flood = new Flood(level, cells, was, all, own);
            waits = null;
            Flood f = flood;
            f.looks = budget.looks;
            int placed = 0;
            while (!parts.isEmpty() && placed < budget.sources) {
                Part l = parts.poll();
                BlockPos p = f.place(l.fluid, 8);
                if (p == null) {
                    if (f.left <= 0) f.unloaded = null;   // (it has looked far enough)
                    boolean later = f.looks <= 0 && f.left > 0;
                    if (later || f.unloaded != null) parts.addFirst(l);
                    if (later) break;
                    flood = null;
                    waits = f.unloaded;
                    // (no place for this liquid: water runs into a lake, the oil that comes after it lies on that)
                    if (waits != null || parts.isEmpty()) break;
                    flood = f = f.anew(level, all);
                    continue;
                }
                if (l.alight) hot.add(p);
                placed++;
                if (l.buckets > 1) parts.addFirst(new Part(l.fluid, l.buckets - 1, l.alight));
                else flood = f = f.anew(level, all);   // (the next liquid may lie where this one didn't)
            }
            budget.sources -= placed;
            budget.looks = f.looks;
            // (its flames last: a fire on the floor would keep the rest from lying over it; one that has no room, under
            // more of it, goes to the next)
            if (parts.isEmpty() || waits != null) {
                int n = 0;
                for (BlockPos p : hot) if (n % FLAME_EVERY != 0 || level.getBlockState(p).getBlock() instanceof FuelBlock b && b.lightItself(level, p)) n++;
                hot.clear();
            }
            return placed;
        }
    }

    /** A level's spills that aren't all out yet, saved with it, and what they may still do in this tick together. */
    public static final class Rests extends SavedData {
        // (what can't be read is left out, the rest kept)
        public static final Codec<Rests> CODEC = Rest.CODEC.listOf().promotePartial(e -> Eln.LOG.warn("Spills: {}", e)).fieldOf("spills")
            .xmap(Rests::new, r -> List.copyOf(r.list)).codec();
        public static final SavedDataType<Rests> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath("eln", "spills"), () -> new Rests(List.of()), CODEC);
        final List<Rest> list;
        private int tick = -1, sources, looks;

        Rests(List<Rest> list) {
            this.list = new ArrayList<>(list);
        }

        /** Whether this tick's PER_TICK or LOOKS_PER_TICK is used up. */
        private boolean spent(ServerLevel level) {
            int now = level.getServer().getTickCount();
            if (now != tick) {
                tick = now;
                sources = PER_TICK;
                looks = LOOKS_PER_TICK;
            }
            return sources <= 0 || looks <= 0;
        }

        /** The buckets still to come of each. */
        public List<Integer> buckets() {
            return list.stream().map(r -> r.parts.stream().mapToInt(Part::buckets).sum()).toList();
        }

        /** (for tests that look at a spill at once) This tick's budget again: other tests share the level. */
        public static void anew(ServerLevel level) {
            level.getDataStorage().computeIfAbsent(TYPE).tick = -1;
        }

        /** (for tests) Goes on with other's. */
        public void takeOver(Rests other) {
            list.clear();
            list.addAll(other.list);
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
        /** What may stand in the cells; null: anything. */
        final Collection<Block> was;
        /** The water the spill placed. */
        final Set<BlockPos> own;
        int top = Integer.MIN_VALUE, left, looks = LOOKS_PER_TICK, order;
        BlockPos unloaded;

        Flood(ServerLevel level, Collection<BlockPos> cells, Collection<Block> was, int buckets, Set<BlockPos> own) {
            this.level = level;
            this.cells = cells;
            this.was = was;
            this.own = own;
            left = 4096 + 16 * buckets;
            for (BlockPos c : cells) top = Math.max(top, c.getY());
        }

        /** One from the start again, within the same tick's looks. */
        Flood anew(ServerLevel level, int buckets) {
            Flood f = new Flood(level, cells, was, buckets, own);
            f.looks = looks;
            return f;
        }

        /** The next place for fluid, filled with it (amount as Pour.place); null if there is none. */
        BlockPos place(FlowingFluid fluid, int amount) {
            if (seen.isEmpty())
                for (BlockPos c : cells) {
                    if (!level.isLoaded(c)) {
                        unloaded = c;
                        continue;
                    }
                    BlockState s = level.getBlockState(c);
                    if (Pour.takes(s, fluid)) add(c, 0);   // (a vehicle's own block)
                    else if (was == null || was.contains(s.getBlock()) && !works(c) || lies(s, c)) spread(fluid, c, -1);
                }
            while (left > 0 && looks > 0) {
                Cell c = edge.poll();
                if (c == null) return null;
                left--;
                looks--;
                BlockState s = level.getBlockState(c.pos);
                if (!Pour.takes(s, fluid)) {
                    if (lies(s, c.pos)) spread(fluid, c.pos, c.steps);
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
                if (fluid.isSame(Fluids.WATER)) {
                    // (over a lake or a sea it runs into that; no slab of it stays on top)
                    BlockState b = level.getBlockState(below);
                    if (!own.contains(below) && lies(b, below) && fluid.isSame(b.getFluidState().getType())) continue;
                    own.add(c.pos);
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
            if (lies(s, to)) s = Blocks.AIR.defaultBlockState();
            else if (!Pour.takes(s, fluid)) return false;
            return ((FlowingFluidInvoker) fluid).eln$canMaybePassThrough(level, from, Blocks.AIR.defaultBlockState(), d, to, s, Fluids.EMPTY.defaultFluidState());
        }

        /** A machine that isn't burnt stands there: not the wreck, though its block is the same. */
        private boolean works(BlockPos c) {
            return NodeManager.instance.getNodeFromCoordonate(new Coordonate(c, level)) instanceof TransparentNode t && t.element != null && !t.element.isBurnt();
        }

        /** A liquid that lies there: also a lake's surface, and kelp and seagrass in it; not a fence full of water, nor lava. */
        private boolean lies(BlockState s, BlockPos p) {
            FluidState f = s.getFluidState();
            return !f.isEmpty() && !f.is(FluidTags.LAVA) && s.getCollisionShape(level, p).isEmpty();
        }
    }
}
