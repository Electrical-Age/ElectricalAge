package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.oil.Oil;
import mods.eln.oil.Spill;
import mods.eln.oil.TankCart;
import mods.eln.oil.TankElement;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.SpeciesRegistry;
import mods.eln.sim.fluid.Water;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.destruct.FailureCause;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayList;
import java.util.List;

/** Burst vessels: how strong the blast is, and what they spill (oil/Spill; Baughn 2026-12-25). */
public final class SpillCases {
    private SpillCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Blast());
        cases.add(new Rules());
        for (Vessel v : Vessel.values()) cases.add(new Spills(v));
        for (PourCases.Liquid l : PourCases.Liquid.values()) cases.add(new Puddle(l));
        cases.add(new Puddle(null));
        cases.add(new Where());
        cases.add(new Fires());
        cases.add(new Big());
        cases.add(new Waits());
    }

    static final double COLD = Water.T_AMBIENT, OVER_IRON = 45e5;

    /** Species key to buckets, as pairs. */
    static void load(FluidNode n, double T, double pa, Object... what) {
        n.fill(0, Water.P_ATM, T);
        for (int i = 0; i < what.length; i += 2) {
            int id = SpeciesRegistry.get().id((String) what[i]);
            double[][] mix = SpeciesRegistry.get().mixture(id, true);
            double kg = ((Number) what[i + 1]).doubleValue() * 1000 * mods.eln.fluid.FluidSpecies.kgPerMb(id, false);
            if (mix == null) EaUnits.add(n, id, kg, T, false);
            else for (int j = 0; j < mix[0].length; j++) EaUnits.add(n, (int) mix[0][j], kg * mix[1][j], T, false);
        }
        n.update();
        // air on top until it is over pa
        for (int i = 0; i < 200 && n.P() < pa; i++) {
            double m = Math.max(1e-6, (pa * 1.02 - n.P()) * Math.max(1e-6, n.volume - n.liquidVolume()) / (Water.R_AIR * T));
            n.mAir += m;
            n.energy += m * Water.CV_AIR * (T - Water.T0);
            n.update();
        }
    }

    /** An iron tank box with its lowest corner at p. */
    static TankElement box(TestContext c, BlockPos p, int sx, int sy, int sz) {
        TankElement first = null;
        for (int y = 0; y < sy; y++)
            for (int x = 0; x < sx; x++)
                for (int z = 0; z < sz; z++) {
                    TankElement t = PlumbingCases.tank(c, PlumbingCases.IRON_TANK, p.offset(x, y, z), mods.eln.misc.Direction.XN);
                    if (first == null) first = t;
                }
        return first;
    }

    /**
     * The blast of a bursting tank goes by what its contents set free, flashing to 1 atm: nothing for cold liquid, however
     * much of it (a cold 3 x 3 x 3 of gasoline went off like TNT: its heat over 0 C was counted), and for hot oil what is
     * over its boiling point.
     */
    static final class Blast extends Room {
        static final Object[][] ROWS = {
            // liquid, buckets a tank, C, blocks along each side, least and most strength
            {"eln:gasoline", 11, 20, 1, 1.0, 1.0}, {"eln:gasoline", 11, 20, 2, 1.0, 1.0}, {"eln:gasoline", 11, 20, 3, 1.0, 1.0},
            {"eln:residue", 11, 20, 3, 1.0, 1.0}, {"eln:residue", 11, 300, 2, 1.0, 1.0}, {"eln:water", 11, 20, 3, 1.0, 1.0},
            {"eln:gasoline", 8, 200, 2, 3.0, 4.0}, {"eln:water", 8, 240, 1, 2.0, 4.0}, {"eln:crude_oil", 9, 260, 2, 2.0, 4.0}};
        final List<Float> radii = new ArrayList<>();
        final List<String> said = new ArrayList<>();
        TankElement burst;
        BlockPos at;
        java.util.function.Consumer<net.neoforged.neoforge.event.level.ExplosionEvent.Start> hear;

        public String id() {
            return "burst_blast_goes_by_what_flashes";
        }

        public int ticks() {
            return 30;
        }

        static float strength(Object[] row) {
            int side = (Integer) row[3], blocks = side * side * side;
            var n = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(12) * blocks, 0, side, false);
            load(n, Water.T0 + (Integer) row[2], OVER_IRON, row[0], (Integer) row[1] * blocks);
            return mods.eln.sim.process.destruct.Failure.explosionStrength(TankElement.flashEnergy(n));
        }

        public void build(TestContext c) {
            for (Object[] row : ROWS) {
                float s = strength(row);
                String what = String.format("%s %d C, %d x %d x %d: %.2f", row[0], row[2], row[3], row[3], row[3], s);
                c.line("blast: " + what);
                if (s < (Double) row[4] - 1e-3 || s > (Double) row[5] + 1e-3) said.add(what);
            }
            // and one in the world
            at = c.at(9, 1, 9);
            burst = box(c, at, 2, 2, 2);
            load(burst.vessel, COLD, OVER_IRON, "eln:gasoline", 80);
            hear = e -> {
                if (BlockPos.containing(e.getExplosion().center()).closerThan(at, 4)) radii.add(e.getExplosion().radius());
            };
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.level.ExplosionEvent.Start.class, hear);
        }

        public void measure(TestContext c) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(hear);
            c.check("strengths by the contents", said.isEmpty(), said.toString());
            c.check("a cold 2 x 2 x 2 of gasoline bursts, weakly", burst.isBurnt() && radii.size() == 1 && radii.get(0) < 1.05f, burst.isBurnt() + " " + radii);
        }
    }

    static BlockState at(TestContext c, BlockPos p) {
        return c.level().getBlockState(p);
    }

    abstract static class Room implements TestCase {
        public int width() {
            return 21;
        }

        public int height() {
            return 20;
        }

        public int depth() {
            return 21;
        }

        public int floorDepth() {
            return 21;
        }
    }

    /** The liquids of the room: "fluid xN" for sources and "fluid ~N" for flowing blocks, by name. */
    static String lies(TestContext c, int w, int h, int d) {
        var n = new java.util.TreeMap<String, Integer>();
        for (BlockPos p : BlockPos.betweenClosed(c.at(-6, -7, -6), c.at(w + 5, h - 1, d + 5))) {
            FluidState f = c.level().getFluidState(p);
            if (!f.isEmpty()) n.merge(BuiltInRegistries.BLOCK.getKey(at(c, p).getBlock()).getPath() + (f.isSource() ? " x" : " ~"), 1, Integer::sum);
        }
        StringBuilder s = new StringBuilder();
        n.forEach((k, v) -> s.append(s.isEmpty() ? "" : ", ").append(k).append(k.endsWith("~") ? "" : v));
        return s.toString();
    }

    /** What contents would spill, bottom first: by layers, whether hot, less what boils away. */
    static final class Rules implements TestCase {
        static final Object[][] ROWS = {
            {"gasoline 11.0", COLD, "eln:gasoline", 11}, {"diesel 0.5", COLD, "eln:diesel", 0.5}, {"latex 3.0", COLD, "eln:latex", 3},
            {"water 3.0, crude_oil 4.0", COLD, "eln:water", 3, "eln:crude_oil", 4},
            {"residue 5.1", COLD, "eln:gasoline", 3, "eln:residue", 3}, {"gasoline 10.3", COLD, "eln:gasoline", 9.3, "eln:residue", 0.7},
            {"water 5.8", 523.0, "eln:water", 8}, {"", 640.0, "eln:water", 1}, {"residue 5.0", 640.0, "eln:residue", 5}, {"residue 5.0 hot", 690.0, "eln:residue", 5},
            {"crude_oil 5.3", 390.0, "eln:crude_oil", 6}, {"residue 3.8 hot", 535.0, "eln:crude_oil", 6}, {"", 530.0, "eln:gasoline", 5}, {"", COLD, "eln:natural_gas", 0}};

        public String id() {
            return "spill_what_comes_out";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext c) {
            for (Object[] row : ROWS) {
                var n = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(12), 0, 1, false);
                load(n, (Double) row[1], 30e5, java.util.Arrays.copyOfRange(row, 2, row.length));
                String got = new Spill(List.of(n)).toString();
                c.check(String.format("%s at %.0f C", java.util.Arrays.toString(java.util.Arrays.copyOfRange(row, 2, row.length)), (Double) row[1] - Water.T0),
                    got.equals(row[0]), got + ", not " + row[0]);
            }
        }

        public void measure(TestContext c) {
        }
    }

    enum Vessel { TANK, BOX, WATER_AND_OIL, BOILER_COLD, BOILER_HOT, STILL_POT, FURNACE, CART, GAS, TRACE, LIMITED, OFF }

    /** Each vessel burst in the world: every whole bucket a source, none over the vessel's top, the vessel empty after. */
    static final class Spills extends Room {
        final Vessel v;
        String lay = "";
        int high;
        FluidNode n;
        TankElement tank;
        BlockPos o;

        Spills(Vessel v) {
            this.v = v;
        }

        public String id() {
            return "spill_from_" + v.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int ticks() {
            return 10;
        }

        public void build(TestContext c) {
            o = c.at(10, 1, 10);
            TransparentNodeElement e = switch (v) {
                case CART, OFF, LIMITED, TANK, GAS, TRACE, WATER_AND_OIL -> v == Vessel.CART ? null : box(c, o, 1, 1, 1);
                case BOX -> box(c, o, 2, 2, 2);
                case BOILER_COLD, BOILER_HOT -> (TransparentNodeElement) c.placeTransparent(8 + (82 << 6), o);
                case STILL_POT -> StillPotCases.pot(c, o);
                case FURNACE -> (TransparentNodeElement) c.placeTransparent(Wp10bCases.FUEL_HEAT_FURNACE, o);
            };
            TankCart cart = null;
            if (v == Vessel.CART) {
                c.level().setBlock(o, Blocks.RAIL.defaultBlockState(), 3);
                cart = TankCartCases.cart(c, o, false);
                n = cart.node();
            } else n = switch (e) {
                case TankElement t -> (tank = t).vessel;
                case mods.eln.oil.BoilerElement b -> b.vessel;
                case mods.eln.oil.StillPotElement p -> p.vessel;
                case mods.eln.transparentnode.FuelHeatFurnaceElement f -> f.getVessel();
                default -> throw new IllegalStateException();
            };
            switch (v) {
                case TANK, CART, LIMITED, OFF -> load(n, COLD, 1e5, "eln:gasoline", 11.4);
                case BOX -> load(n, COLD, 1e5, "eln:residue", 80);
                case WATER_AND_OIL -> load(n, COLD, 1e5, "eln:water", 4, "eln:diesel", 5);
                case BOILER_COLD -> load(n, COLD, 1e5, "eln:water", 20);
                case BOILER_HOT -> load(n, Water.TC + 5, 1e5, "eln:water", 20);
                case STILL_POT -> load(n, COLD, 1e5, "eln:crude_oil", 30);
                case FURNACE -> load(n, COLD, 1e5, "eln:heavy_oil", 1.8);
                case TRACE -> load(n, COLD, 1e5, "eln:water", 0.03);
                case GAS -> n.fill(0, 30e5, COLD);
            }
            // (its burst, run at once: what it spills is looked at before it flows)
            Failure f = cart != null ? cart.queueBurst() : new Failure(e).pressureVessel(() -> 0);
            f.fail(FailureCause.OVERPRESSURE, 45e5);
            int was = Spill.limit;
            Spill.limit = v == Vessel.LIMITED ? 4 : v == Vessel.OFF ? 0 : -1;
            try {
                f.destructImpl();
            } finally {
                Spill.limit = was;
            }
            lay = lies(c, 21, 20, 21);
            for (BlockPos p : BlockPos.betweenClosed(c.at(0, 0, 0), c.at(20, 19, 20))) if (!c.level().getFluidState(p).isEmpty()) high = Math.max(high, p.getY() - o.getY());
            c.line("spill: " + v + ": " + lay);
        }

        public void measure(TestContext c) {
            String want = switch (v) {
                case TANK, CART -> "gasoline x11";
                case BOX -> "residue x80";
                case WATER_AND_OIL -> "diesel x5, water x4";
                case BOILER_COLD -> "water x20";
                case BOILER_HOT, GAS, TRACE, OFF -> "";
                case STILL_POT -> "crude_oil x30";
                case FURNACE -> "heavyoil x1";
                case LIMITED -> "gasoline x4";
            };
            c.check("what it held lies there", lay.equals(want), lay + ", not " + want);
            c.check("on the floor, not over it", high == 0, "" + high);
            if (tank != null) n = tank.vessel;
            c.check("the vessel is empty", n.liquidVolume() < 1e-9, n.liquidVolume() + " m3");
        }
    }

    /** Half a bucket: seen, and gone by itself. */
    static final class Puddle extends Room {
        final PourCases.Liquid l;
        int blocks, gone = -1;

        Puddle(PourCases.Liquid l) {
            this.l = l;
        }

        public String id() {
            return "spill_puddle_of_" + (l == null ? "water" : l.id());
        }

        public int ticks() {
            return 300;
        }

        public void build(TestContext c) {
            var t = box(c, c.at(10, 1, 10), 1, 1, 1);
            String key = l == null ? "eln:water" : l == PourCases.Liquid.CRUDE ? "eln:crude_oil" : l == PourCases.Liquid.HEAVYOIL ? "eln:heavy_oil" : "eln:" + l.id();
            load(t.vessel, COLD, 1e5, key, 0.5);
            Failure f = new Failure(t).pressureVessel(() -> 0);
            f.fail(FailureCause.OVERPRESSURE, 45e5);
            f.destructImpl();
            blocks = PourCases.count(c, 21, 4, 21, s -> !s.getFluidState().isEmpty() && !s.getFluidState().isSource());
            for (int i = 1; i < 300; i++) {
                int now = i;
                c.after(i, () -> {
                    if (gone < 0 && PourCases.count(c, 21, 4, 21, s -> !s.getFluidState().isEmpty()) == 0) gone = now;
                });
            }
        }

        public void measure(TestContext c) {
            c.line("puddle of " + (l == null ? "water" : l.id()) + ": " + blocks + " blocks, gone after " + gone + " ticks");
            c.check("a few flowing blocks, seen for a second at least and gone within ten", blocks >= 2 && blocks <= 5 && gone >= 20 && gone <= 200, blocks + " blocks, " + gone + " ticks");
        }
    }

    /** Where 11 buckets come to lie: down a shaft; in a sealed cell, no more than fit; over a pool of the same; not over fire
     *  or lava, nor through a fence full of water; grass goes and drops. */
    static final class Where extends Room {
        public String id() {
            return "spill_where_it_lies";
        }

        public int ticks() {
            return 1;
        }

        String pour(TestContext c, BlockPos p, int buckets) {
            var n = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(12), 0, 1, false);
            load(n, COLD, 1e5, "eln:residue", buckets);
            c.floor(p);
            int placed = new Spill(List.of(n)).pour(c.level(), List.of(p));
            return placed + "";
        }

        int in(TestContext c, int x0, int y0, int z0, int x1, int y1, int z1) {
            int k = 0;
            for (BlockPos p : BlockPos.betweenClosed(c.at(x0, y0, z0), c.at(x1, y1, z1)))
                if (at(c, p).is(Oil.Cut.RESIDUE.block.get()) && c.level().getFluidState(p).isSource()) k++;
            return k;
        }

        public void build(TestContext c) {
            // everything solid up to y 6 but what is dug out
            PourCases.stone(c, 0, 1, 0, 20, 6, 20);
            var air = Blocks.AIR.defaultBlockState();
            // a cell of 3 x 3 with the vessel in its middle, a shaft 4 deep beside it: the shaft first, then the floor
            for (int x = 2; x <= 4; x++) for (int z = 2; z <= 4; z++) c.level().setBlock(c.at(x, 5, z), air, 2);
            for (int y = 1; y <= 4; y++) c.level().setBlock(c.at(4, y, 3), air, 2);
            String shaft = pour(c, c.at(3, 5, 3), 7);
            c.check("the shaft fills first, the rest lies on the floor", shaft.equals("7") && in(c, 4, 1, 3, 4, 4, 3) == 4 && in(c, 2, 5, 2, 4, 5, 4) == 3,
                shaft + ": " + in(c, 4, 1, 3, 4, 4, 3) + " + " + in(c, 2, 5, 2, 4, 5, 4));
            // sealed, two high: 8 fit beside it, none over it
            for (int x = 8; x <= 10; x++) for (int z = 2; z <= 4; z++) for (int y = 4; y <= 5; y++) c.level().setBlock(c.at(x, y, z), air, 2);
            String cell = pour(c, c.at(9, 4, 3), 11);
            c.check("in a sealed cell 8 fit, none over the vessel", cell.equals("8") && in(c, 8, 5, 2, 10, 5, 4) == 0, cell);
            // a pool of it round the vessel, 3 x 3, in a floor of 7 x 7: the rest goes beyond it
            for (int x = 13; x <= 19; x++) for (int z = 2; z <= 8; z++) for (int y = 5; y <= 6; y++) c.level().setBlock(c.at(x, y, z), air, 2);
            for (int x = 15; x <= 17; x++) for (int z = 4; z <= 6; z++) c.level().setBlock(c.at(x, 5, z), Oil.Cut.RESIDUE.source.get().defaultFluidState().createLegacyBlock(), 2);
            String pool = pour(c, c.at(16, 5, 5), 11);
            c.check("round a pool of it", pool.equals("11") && in(c, 13, 5, 2, 19, 5, 8) == 19 && in(c, 13, 6, 2, 19, 6, 8) == 0, pool + ", " + in(c, 13, 5, 2, 19, 5, 8));
            // a corridor each way: short grass, fire, lava, a fence full of water
            for (int i = 0; i < 4; i++) for (int k = 1; k <= 3; k++) {
                var d = Direction.from2DDataValue(i);
                c.level().setBlock(c.at(5, 5, 14).relative(d, k), air, 2);
            }
            BlockPos o = c.at(5, 5, 14);
            c.level().setBlock(o.relative(Direction.from2DDataValue(0)).below(), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            c.level().setBlock(o.relative(Direction.from2DDataValue(0)), Blocks.SHORT_GRASS.defaultBlockState(), 2);
            c.level().setBlock(o.relative(Direction.from2DDataValue(1)), Blocks.FIRE.defaultBlockState(), 2);
            c.level().setBlock(o.relative(Direction.from2DDataValue(2)), Blocks.LAVA.defaultBlockState(), 2);
            c.level().setBlock(o.relative(Direction.from2DDataValue(3)), Blocks.OAK_FENCE.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true), 2);
            String arms = pour(c, o, 11);
            c.check("only down the arm with grass", arms.equals("3") && in(c, 2, 5, 11, 8, 5, 17) == 3 && at(c, o.relative(Direction.from2DDataValue(1))).is(Blocks.FIRE)
                && at(c, o.relative(Direction.from2DDataValue(2))).is(Blocks.LAVA), arms);
        }

        public void measure(TestContext c) {
        }
    }

    /** A box of diesel burst at 270 C burns by itself, a cold one doesn't. */
    static final class Fires extends Room {
        int hot, cold;

        public String id() {
            return "spill_lights_itself_if_hot";
        }

        public int ticks() {
            return 1;
        }

        int flames(TestContext c, int x, double T) {
            var t = box(c, c.at(x, 1, 10), 1, 1, 1);
            load(t.vessel, T, 1e5, "eln:diesel", 9);
            Failure f = new Failure(t).pressureVessel(() -> 0);
            f.fail(FailureCause.OVERPRESSURE, 45e5);
            f.destructImpl();
            return PourCases.count(c, 21, 4, 21, s -> s.is(Blocks.FIRE));
        }

        public void build(TestContext c) {
            cold = flames(c, 4, COLD);
            hot = flames(c, 16, 550);
        }

        public void measure(TestContext c) {
            c.check("the hot one alight", cold == 0 && hot >= 1, cold + " cold, " + hot + " hot");
        }
    }

    static FluidNode residue(int buckets) {
        var n = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(buckets * 1.1), 0, 1, false);
        load(n, COLD, 1e5, "eln:residue", buckets);
        return n;
    }

    /** 1300 buckets come out over a few ticks, none lost or doubled by a save and a load between them. */
    static final class Big implements TestCase {
        int first, after;
        List<Integer> left, end;

        public String id() {
            return "spill_big_over_ticks_through_a_save";
        }

        public int width() {
            return 58;
        }

        public int depth() {
            return 42;
        }

        public int floorDepth() {
            return 42;
        }

        public int ticks() {
            return 30;
        }

        int sources(TestContext c) {
            return PourCases.count(c, 58, 4, 42, s -> s.is(Oil.Cut.RESIDUE.block.get()) && s.getFluidState().isSource());
        }

        public void build(TestContext c) {
            PourCases.stone(c, 0, 1, 0, 57, 3, 0);
            PourCases.stone(c, 0, 1, 41, 57, 3, 41);
            PourCases.stone(c, 0, 1, 0, 0, 3, 41);
            PourCases.stone(c, 57, 1, 0, 57, 3, 41);
            c.floor(c.at(20, 1, 20));
            c.after(2, () -> {
                new Spill(List.of(residue(1300))).pour(c.level(), List.of(c.at(20, 1, 20)));
                first = sources(c);
                left = Spill.reload(c.level());
            });
            c.after(20, () -> {
                after = sources(c);
                end = Spill.reload(c.level());
            });
        }

        public void measure(TestContext c) {
            c.check("a part at once, the rest kept", first > 0 && first < 1300 && left.contains(1300 - first), first + ", kept " + left);
            c.check("all of it out, none twice", after == 1300, after + " sources, kept " + end);
        }
    }

    /** What would go on into a chunk that isn't loaded waits for it: a cell high up at the edge of the loaded chunks. */
    static final class Waits implements TestCase {
        /** (Setting a block tells those beside it, which loads their chunks.) */
        static final int QUIET = 2 | 16;
        BlockPos cell;
        int placed;
        List<Integer> left;

        public String id() {
            return "spill_waits_for_an_unloaded_chunk";
        }

        public int ticks() {
            return 30;
        }

        public void build(TestContext c) {
            var level = c.level();
            // (far from the other tests, whose chunks come and go: a forced chunk keeps two more loaded round it)
            BlockPos o = c.at(0, 0, 0).offset(-3000, 0, 0), p = new BlockPos((o.getX() & ~15) + 47, 200, (o.getZ() & ~15) + 8);
            level.setChunkForced(o.getX() >> 4, o.getZ() >> 4, true);
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) level.getChunk((o.getX() >> 4) + x, (o.getZ() >> 4) + z);
            c.check("the edge of the loaded chunks", level.isLoaded(p) && !level.isLoaded(p.east()), "");
            cell = p;
            for (Direction d : Direction.values()) if (d != Direction.EAST) level.setBlock(p.relative(d), Blocks.STONE.defaultBlockState(), QUIET);
            level.setBlock(p, Blocks.STONE.defaultBlockState(), QUIET);
            placed = new Spill(List.of(residue(5))).pour(level, List.of(p));
            left = Spill.reload(level);
            c.after(10, () -> {
                BlockPos e = cell.east();
                c.check("still waiting", !level.isLoaded(e) && Spill.reload(level).contains(5), level.isLoaded(e) + ", kept " + Spill.reload(level));
                level.setChunkForced(e.getX() >> 4, e.getZ() >> 4, true);
                level.getChunk(e);
                for (BlockPos q : BlockPos.betweenClosed(e.offset(0, -1, -1), e.offset(6, 1, 1))) level.setBlock(q, Blocks.STONE.defaultBlockState(), QUIET);
                for (int i = 0; i < 6; i++) level.setBlock(e.east(i), Blocks.AIR.defaultBlockState(), QUIET);
            });
        }

        public void measure(TestContext c) {
            int n = 0;
            for (int i = 1; i <= 6; i++) if (c.level().getFluidState(cell.east(i)).isSource()) n++;
            c.check("none placed, all kept", placed == 0 && left.contains(5), placed + ", kept " + left);
            c.check("all 5 there once the chunk was", n == 5 && !Spill.reload(c.level()).contains(5), n + " sources");
            for (BlockPos q : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(7, 1, 1))) c.level().setBlock(q, Blocks.AIR.defaultBlockState(), QUIET);
        }
    }
}
