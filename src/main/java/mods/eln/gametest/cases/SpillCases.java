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
        for (Waits.Row w : Waits.Row.values()) cases.add(new Waits(w));
        cases.add(new Unreadable());
        cases.add(new Lakes());
        cases.add(new OwnPool());
        cases.add(new Nether());
        for (Vessel v : List.of(Vessel.STILL_POT, Vessel.BOILER_COLD, Vessel.FURNACE)) cases.add(new Overheated(v));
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
        return box(c, p, sx, sy, sz, new ArrayList<>());
    }

    static TankElement box(TestContext c, BlockPos p, int sx, int sy, int sz, List<TankElement> all) {
        TankElement first = null;
        for (int y = 0; y < sy; y++)
            for (int x = 0; x < sx; x++)
                for (int z = 0; z < sz; z++) {
                    TankElement t = PlumbingCases.tank(c, PlumbingCases.IRON_TANK, p.offset(x, y, z), mods.eln.misc.Direction.XN);
                    if (first == null) first = t;
                    all.add(t);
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
        /** Every tank of the box. */
        final List<TankElement> tanks = new ArrayList<>();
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
                case BOX -> box(c, o, 2, 2, 2, tanks);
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
                Spill.Rests.anew(c.level());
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
            for (TankElement t : tanks) c.check("each tank of the box is", t.isBurnt() && t.vessel.liquidVolume() < 1e-9, t.vessel.liquidVolume() + " m3");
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
            Spill.Rests.anew(c.level());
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
        int hot, cold, floating;
        String floats;

        public String id() {
            return "spill_lights_itself_if_hot";
        }

        public int ticks() {
            return 1;
        }

        int flames(TestContext c, int x, double T, Object... what) {
            var t = box(c, c.at(x, 1, 10), 1, 1, 1);
            load(t.vessel, T, 1e5, what);
            floats = floats == null || what.length > 2 ? new Spill(List.of(t.vessel)).toString() : floats;
            Failure f = new Failure(t).pressureVessel(() -> 0);
            f.fail(FailureCause.OVERPRESSURE, 45e5);
            Spill.Rests.anew(c.level());
            f.destructImpl();
            return PourCases.count(c, 21, 4, 21, s -> s.is(Blocks.FIRE));
        }

        public void build(TestContext c) {
            cold = flames(c, 4, COLD, "eln:diesel", 9);
            // (the oil comes after the water it lies on)
            floating = flames(c, 10, 550, "eln:water", 7, "eln:diesel", 4);
            for (BlockPos p : BlockPos.betweenClosed(c.at(0, 1, 0), c.at(20, 3, 20))) if (at(c, p).is(Blocks.FIRE)) c.level().setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            hot = flames(c, 16, 550, "eln:diesel", 9);
        }

        public void measure(TestContext c) {
            c.check("the hot ones alight", cold == 0 && hot >= 1 && floating >= 1, cold + " cold, " + hot + " hot, " + floating + " over water: " + floats);
        }
    }

    /** The level's spills that aren't all out yet, written to disk and read back from there; the buckets still to come of each. */
    static List<Integer> reload(TestContext c) {
        var level = c.level();
        var storage = level.getDataStorage();
        var now = storage.computeIfAbsent(Spill.Rests.TYPE);
        storage.saveAndJoin();
        try {
            var folder = storage.getClass().getDeclaredField("dataFolder");
            folder.setAccessible(true);
            var read = new net.minecraft.world.level.storage.SavedDataStorage(level, (java.nio.file.Path) folder.get(storage), level.getServer().getFixerUpper(), level.registryAccess())
                .get(Spill.Rests.TYPE);
            if (read == null) return List.of();
            now.takeOver(read);
            return read.buckets();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static FluidNode residue(int buckets) {
        var n = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(buckets * 1.1), 0, 1, false);
        load(n, COLD, 1e5, "eln:residue", buckets);
        return n;
    }

    /** 1300 buckets from two bursts in one tick: they share its budget, the rest follows over a few ticks, none lost or
     *  doubled by a save and a load between them. */
    static final class Big implements TestCase {
        int first, after;
        List<Integer> left, end;

        public String id() {
            return "spill_big_over_ticks_through_a_save";
        }

        /** (in the fires' batch: no other test's burst takes of the same budget, nor waits for this one) */
        public boolean fires() {
            return true;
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
            c.floor(c.at(30, 1, 20));
            c.after(2, () -> {
                new Spill(List.of(residue(300))).pour(c.level(), List.of(c.at(20, 1, 20)));
                new Spill(List.of(residue(1000))).pour(c.level(), List.of(c.at(30, 1, 20)));
                first = sources(c);
                left = reload(c);
            });
            c.after(20, () -> {
                after = sources(c);
                end = reload(c);
            });
        }

        public void measure(TestContext c) {
            c.check("a tick's worth at once from both, the rest kept", first == 512 && left.contains(788), first + ", kept " + left);
            c.check("all of it out, none twice", after == 1300, after + " sources, kept " + end);
        }
    }

    /** The waiting spill of these buckets made older, through its saved form. */
    static void age(TestContext c, int buckets, long ticks) {
        var ops = c.level().registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        var now = c.level().getDataStorage().computeIfAbsent(Spill.Rests.TYPE);
        var tag = (net.minecraft.nbt.CompoundTag) Spill.Rests.CODEC.encodeStart(ops, now).getOrThrow();
        for (var t : tag.getListOrEmpty("spills")) {
            var spill = (net.minecraft.nbt.CompoundTag) t;
            if (spill.getIntOr("all", 0) == buckets) spill.putLong("since", spill.getLongOr("since", 0) - ticks);
        }
        now.takeOver(Spill.Rests.CODEC.parse(ops, tag).getOrThrow());
    }

    /** One spill of a save that can't be read (a fluid that is gone, one that isn't a liquid) doesn't take the others with it. */
    static final class Unreadable implements TestCase {
        public String id() {
            return "spill_unreadable_leaves_the_others";
        }

        public int ticks() {
            return 1;
        }

        static net.minecraft.nbt.CompoundTag spill(String fluid, int buckets) {
            try {
                return net.minecraft.nbt.TagParser.parseCompoundFully("{cells:[[I;0,0,0]],was:[\"minecraft:stone\"],all:" + buckets + ",since:0L,parts:[{fluid:\"" + fluid + "\",buckets:" + buckets + ",alight:0b}]}");
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                throw new IllegalStateException(e);
            }
        }

        public void build(TestContext c) {
            var list = new net.minecraft.nbt.ListTag();
            list.add(spill("eln:residue", 3));
            list.add(spill("eln:gone", 4));
            list.add(spill("minecraft:empty", 5));
            list.add(spill("eln:diesel", 6));
            var tag = new net.minecraft.nbt.CompoundTag();
            tag.put("spills", list);
            var read = Spill.Rests.CODEC.parse(c.level().registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE), tag).getOrThrow().buckets();
            c.check("the readable two are there", read.contains(3) && read.contains(6) && !read.contains(4) && !read.contains(5), read.toString());
        }

        public void measure(TestContext c) {
        }
    }

    /** Beside water: a tank of water on a shore leaves none on the lake; oil gets over a lake's surface and through kelp and
     *  seagrass to the floor beyond, and floats on water. */
    static final class Lakes extends Room {
        public String id() {
            return "spill_beside_and_over_water";
        }

        public int ticks() {
            return 1;
        }

        static int sources(TestContext c, int x0, int y, int z0, int x1, int z1, net.minecraft.world.level.block.Block b) {
            int n = 0;
            for (BlockPos p : BlockPos.betweenClosed(c.at(x0, y, z0), c.at(x1, y, z1))) if (at(c, p).is(b) && at(c, p).getFluidState().isSource()) n++;
            return n;
        }

        static void set(TestContext c, int x0, int z0, int x1, int z1, int y, BlockState s) {
            for (BlockPos p : BlockPos.betweenClosed(c.at(x0, y, z0), c.at(x1, y, z1))) c.level().setBlock(p, s, 2 | 16);
        }

        public void build(TestContext c) {
            var water = Blocks.WATER.defaultBlockState();
            var full = net.minecraft.world.level.block.state.properties.BlockStateProperties.LEVEL_FLOWING;
            PourCases.stone(c, 0, 1, 0, 20, 1, 20);
            // a lake 8 x 9 in the floor, the vessel on its shore
            set(c, 6, 0, 13, 8, 1, water);
            c.floor(c.at(5, 2, 4));
            var n = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(24), 0, 1, false);
            load(n, COLD, 1e5, "eln:water", 20);
            Spill.Rests.anew(c.level());
            int put = new Spill(List.of(n)).pour(c.level(), List.of(c.at(5, 2, 4)));
            int on = sources(c, 6, 2, 0, 13, 8, Blocks.WATER), beside = sources(c, 0, 2, 0, 20, 20, Blocks.WATER) - on;
            c.check("20 of water on the shore, none on the lake", put == 20 && on == 0 && beside == 20, put + ", " + on + " on it, " + beside + " beside");
            set(c, 0, 0, 20, 20, 2, Blocks.AIR.defaultBlockState());
            // a mixed tank on an island: the water runs into the lake, the oil lies on it
            set(c, 0, 0, 20, 20, 2, Blocks.STONE.defaultBlockState());
            set(c, 6, 0, 13, 8, 2, Blocks.AIR.defaultBlockState());
            c.floor(c.at(9, 1, 4));
            c.floor(c.at(9, 2, 4));
            var mixed = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(12), 0, 1, false);
            load(mixed, COLD, 1e5, "eln:water", 3, "eln:crude_oil", 4);
            Spill.Rests.anew(c.level());
            new Spill(List.of(mixed)).pour(c.level(), List.of(c.at(9, 2, 4)));
            int crude = sources(c, 6, 2, 0, 13, 8, Oil.CRUDE_BLOCK.get()), wet = sources(c, 6, 2, 0, 13, 8, Blocks.WATER);
            c.check("water and crude on an island: the crude on the lake", crude == 4 && wet == 0, crude + " crude, " + wet + " water");
            set(c, 0, 0, 20, 20, 2, Blocks.AIR.defaultBlockState());
            c.level().setBlock(c.at(9, 1, 4), water, 2 | 16);
            // nothing comes out through a machine that works
            var works = box(c, c.at(17, 2, 17), 1, 1, 1);
            Spill.Rests.anew(c.level());
            int through = new Spill(List.of(residue(3))).pour(c.level(), List.of(c.at(17, 2, 17)));
            c.check("none through a working machine", through == 0 && !works.isBurnt(), through + "");
            // oil on that lake lies on it
            Spill.Rests.anew(c.level());
            int oil = new Spill(List.of(residue(20))).pour(c.level(), List.of(c.at(5, 2, 4)));
            int over = sources(c, 6, 2, 0, 13, 8, Oil.Cut.RESIDUE.block.get());
            c.check("oil lies on the water too", oil == 20 && over > 0, oil + ", " + over + " on it");
            set(c, 0, 0, 20, 20, 2, Blocks.AIR.defaultBlockState());
            // a ring of each round a vessel at its level, floor beyond
            BlockState[] rings = {mods.eln.reservoir.ReservoirWater.BLOCK.get().defaultBlockState(), Oil.RESERVOIR_BLOCK.get().defaultBlockState(),
                Blocks.KELP.defaultBlockState(), Blocks.SEAGRASS.defaultBlockState()};
            for (int i = 0; i < rings.length; i++) {
                int x = 3 + 7 * (i % 2), z = 12 + 6 * (i / 2);
                set(c, 0, 9, 20, 20, 2, Blocks.AIR.defaultBlockState());
                set(c, x - 1, z - 1, x + 1, z + 1, 2, rings[i]);
                c.floor(c.at(x, 2, z));
                // (a lake's surface with its own liquid: no source goes into that)
                var six = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(8), 0, 1, false);
                load(six, COLD, 1e5, i == 0 ? "eln:water" : i == 1 ? "eln:crude_oil" : "eln:residue", 6);
                Spill.Rests.anew(c.level());
                int got = new Spill(List.of(six)).pour(c.level(), List.of(c.at(x, 2, z)));
                int ring = 0;
                for (BlockPos p : BlockPos.betweenClosed(c.at(x - 1, 2, z - 1), c.at(x + 1, 2, z + 1))) if (at(c, p).is(rings[i].getBlock())) ring++;
                c.check("over " + rings[i].getBlock() + " to the floor beyond", got == 6 && ring == 8, got + " placed, " + ring + " of the ring left");
            }
            set(c, 0, 1, 20, 20, 2, Blocks.AIR.defaultBlockState());
            set(c, 6, 0, 13, 8, 1, Blocks.STONE.defaultBlockState());
        }

        public void measure(TestContext c) {
        }
    }

    /** Overheated, a vessel burns out and isn't torn open: nothing spills, and what it held is still there after a save, in
     *  Jade's lines, and once it is repaired. Burst, its Jade lines ask for no part. */
    static final class Overheated extends Room {
        final Vessel v;

        Overheated(Vessel v) {
            this.v = v;
        }

        public String id() {
            return "overheated_keeps_its_liquid_" + v.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int ticks() {
            return 20;
        }

        static TransparentNodeElement at(TestContext c, BlockPos p) {
            return ((mods.eln.node.transparent.TransparentNode) c.nodeAt(p)).element;
        }

        static FluidNode vessel(TransparentNodeElement e) {
            return switch (e) {
                case mods.eln.oil.BoilerElement b -> b.vessel;
                case mods.eln.oil.StillPotElement p -> p.vessel;
                case mods.eln.transparentnode.FuelHeatFurnaceElement f -> f.getVessel();
                default -> throw new IllegalStateException();
            };
        }

        public void build(TestContext c) {
            BlockPos o = c.at(10, 1, 10);
            TransparentNodeElement e = switch (v) {
                case STILL_POT -> StillPotCases.pot(c, o);
                case BOILER_COLD -> (TransparentNodeElement) c.placeTransparent(8 + (82 << 6), o);
                default -> (TransparentNodeElement) c.placeTransparent(Wp10bCases.FUEL_HEAT_FURNACE, o);
            };
            load(vessel(e), COLD, 1e5, v == Vessel.BOILER_COLD ? "eln:water" : v == Vessel.STILL_POT ? "eln:crude_oil" : "eln:heavy_oil", v == Vessel.FURNACE ? 1.8 : 20);
            double m3 = vessel(e).liquidVolume();
            Failure f = new Failure(e).machine();
            f.fail(FailureCause.OVERHEAT, 900);
            f.destructImpl();
            c.after(5, () -> {
                BlockPos at = e.coordonate().pos();
                c.check("burnt out, not wrecked, nothing on the floor", e.isBurnt() && !e.isWrecked() && lies(c, 21, 20, 21).isEmpty(), lies(c, 21, 20, 21));
                c.reload(at);
                var again = at(c, at);
                c.check("it holds it still, saved and loaded", again != e && again.isBurnt() && Math.abs(vessel(again).liquidVolume() - m3) < 1e-6 * m3, vessel(again).liquidVolume() + " of " + m3 + " m3");
                var said = mods.eln.compat.jade.VoxelProbe.lines(again.getWaila(), again, 3);
                c.line(v + ": " + said);
                var trace = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(12), 0, 1, false);
                load(trace, COLD, 1e5, "eln:diesel", 0.04);
                var none = new FluidNode(1, 0, 1, false);
                none.fill(0, 1e5, COLD);
                String both = mods.eln.compat.jade.VoxelProbe.held(List.of(vessel(again), trace, none));
                c.check("all its vessels in one line, a trace too", both.startsWith(said.getOrDefault("Still holds", "?")) && both.contains(" + ") && both.contains("mB diesel")
                    && mods.eln.compat.jade.VoxelProbe.held(List.of(none)).isEmpty(), both);
                c.check("Jade says so", said.getOrDefault("Still holds", "").contains(v == Vessel.BOILER_COLD ? "water" : v == Vessel.STILL_POT ? "residue" : "heavy oil"), said.toString());
                again.repair();
                c.check("and repaired", !again.isBurnt() && Math.abs(vessel(again).liquidVolume() - m3) < 1e-6 * m3, vessel(again).liquidVolume() + " of " + m3 + " m3");
                Failure burst = new Failure(again).pressureVessel(() -> 0);
                burst.fail(FailureCause.OVERPRESSURE, 31e5);
                burst.destructImpl();
                said = mods.eln.compat.jade.VoxelProbe.lines(again.getWaila(), again, 3);
                c.line(v + " burst: " + said);
                c.check("burst: no part to repair it with", said.containsKey("Wrecked") && !said.containsKey("Repair with") && !said.containsKey("Still holds")
                    && said.values().stream().noneMatch(x -> x.contains("?")), said.toString());
            });
        }

        public void measure(TestContext c) {
        }
    }

    /** Water two deep in a pit, a save and a load in the middle of the second layer: the first is still its own, no lake. */
    static final class OwnPool implements TestCase {
        int first, all;

        public String id() {
            return "spill_own_pool_through_a_save";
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

        public boolean fires() {
            return true;
        }

        public int ticks() {
            return 20;
        }

        int water(TestContext c) {
            return PourCases.count(c, 58, 4, 42, s -> s.is(Blocks.WATER) && s.getFluidState().isSource());
        }

        public void build(TestContext c) {
            PourCases.stone(c, 0, 1, 0, 57, 3, 0);
            PourCases.stone(c, 0, 1, 41, 57, 3, 41);
            PourCases.stone(c, 0, 1, 0, 0, 3, 41);
            PourCases.stone(c, 57, 1, 0, 57, 3, 41);
            // 5 x 5, the vessel in its middle: 24 a layer
            PourCases.stone(c, 2, 1, 2, 8, 3, 8);
            for (BlockPos p : BlockPos.betweenClosed(c.at(3, 1, 3), c.at(7, 3, 7))) c.level().setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            for (int y = 1; y <= 2; y++) c.floor(c.at(5, y, 5));
            c.floor(c.at(30, 1, 20));
            c.after(10, () -> {
                var n = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(44), 0, 1, false);
                load(n, COLD, 1e5, "eln:water", 40);
                Spill.Rests.anew(c.level());
                // (leaves 30 of the tick's 512)
                new Spill(List.of(residue(482))).pour(c.level(), List.of(c.at(30, 1, 20)));
                new Spill(List.of(n)).pour(c.level(), List.of(c.at(5, 1, 5), c.at(5, 2, 5)));
                first = water(c);
                reload(c);
            });
            // (before it flows: two sources make a third)
            c.after(12, () -> all = water(c));
        }

        public void measure(TestContext c) {
            c.check("30 at once, 40 in the end", first == 30 && all == 40, first + ", then " + all);
        }
    }

    /** In the Nether water is gone at once; the oil on it isn't. */
    static final class Nether implements TestCase {
        public String id() {
            return "spill_water_in_the_nether";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext c) {
            var nether = c.level().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            if (nether == null) {
                c.check("there is a Nether", false, "");
                return;
            }
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) nether.getChunk(x, z);
            BlockPos p = new BlockPos(8, 60, 8);
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-4, -1, -4), p.offset(4, 1, 4)))
                nether.setBlock(q, (q.getY() == 60 && q.distChessboard(p) < 4 && !q.equals(p) ? Blocks.AIR : Blocks.STONE).defaultBlockState(), 2);
            var n = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(12), 0, 1, false);
            load(n, COLD, 1e5, "eln:water", 4, "eln:residue", 5);
            Spill.Rests.anew(nether);
            int put = new Spill(List.of(n)).pour(nether, List.of(p));
            int water = 0, oil = 0;
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-3, 0, -3), p.offset(3, 0, 3))) {
                if (nether.getFluidState(q).is(net.minecraft.tags.FluidTags.WATER)) water++;
                if (nether.getBlockState(q).is(Oil.Cut.RESIDUE.block.get())) oil++;
            }
            c.check("no water, the oil there", put == 5 && water == 0 && oil == 5, put + " placed, " + water + " water, " + oil + " oil");
        }

        public void measure(TestContext c) {
        }
    }

    /** What would go on into a chunk that isn't loaded waits for it: a cell high up at the edge of the loaded chunks. */
    static final class Waits implements TestCase {
        /** The chunk loads; it does two days later; something else stands where the vessel did. */
        enum Row { LOADS, TOO_LATE, BUILT_OVER }

        final Row row;
        /** (Setting a block tells those beside it, which loads their chunks.) */
        static final int QUIET = 2 | 16;
        BlockPos cell;
        int placed;
        List<Integer> left;

        Waits(Row row) {
            this.row = row;
        }

        public String id() {
            return "spill_waits_for_an_unloaded_chunk" + (row == Row.LOADS ? "" : "_" + row.name().toLowerCase(java.util.Locale.ROOT));
        }

        public int ticks() {
            return 30;
        }

        public void build(TestContext c) {
            var level = c.level();
            // (far from the other tests, whose chunks come and go: a forced chunk keeps two more loaded round it)
            BlockPos o = c.at(0, 0, 0).offset(-3000 - 200 * row.ordinal(), 0, 0), p = new BlockPos((o.getX() & ~15) + 47, 200, (o.getZ() & ~15) + 8);
            level.setChunkForced(o.getX() >> 4, o.getZ() >> 4, true);
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) level.getChunk((o.getX() >> 4) + x, (o.getZ() >> 4) + z);
            c.check("the edge of the loaded chunks", level.isLoaded(p) && !level.isLoaded(p.east()), "");
            cell = p;
            for (Direction d : Direction.values()) if (d != Direction.EAST) level.setBlock(p.relative(d), Blocks.STONE.defaultBlockState(), QUIET);
            level.setBlock(p, Blocks.STONE.defaultBlockState(), QUIET);
            placed = new Spill(List.of(residue(5 + row.ordinal()))).pour(level, List.of(p));
            left = reload(c);
            if (row == Row.TOO_LATE) age(c, 7 - 1, 48000);
            if (row == Row.BUILT_OVER) level.setBlock(p, Blocks.BRICKS.defaultBlockState(), QUIET);
            c.after(10, () -> {
                BlockPos e = cell.east();
                c.check(row == Row.LOADS ? "still waiting" : "given up", !level.isLoaded(e) && reload(c).contains(5 + row.ordinal()) == (row == Row.LOADS), level.isLoaded(e) + ", kept " + reload(c));
                level.setChunkForced(e.getX() >> 4, e.getZ() >> 4, true);
                level.getChunk(e);
                for (BlockPos q : BlockPos.betweenClosed(e.offset(0, -1, -1), e.offset(6, 1, 1))) level.setBlock(q, Blocks.STONE.defaultBlockState(), QUIET);
                for (int i = 0; i < 6; i++) level.setBlock(e.east(i), Blocks.AIR.defaultBlockState(), QUIET);
            });
        }

        public void measure(TestContext c) {
            int n = 0;
            for (int i = 1; i <= 6; i++) if (c.level().getFluidState(cell.east(i)).isSource()) n++;
            c.check("none placed, all kept", placed == 0 && left.contains(5 + row.ordinal()), placed + ", kept " + left);
            c.check(row == Row.LOADS ? "all 5 there once the chunk was" : "nothing comes out", n == (row == Row.LOADS ? 5 : 0) && !reload(c).contains(5 + row.ordinal()), n + " sources");
            for (BlockPos q : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(7, 1, 1))) c.level().setBlock(q, Blocks.AIR.defaultBlockState(), QUIET);
        }
    }
}
