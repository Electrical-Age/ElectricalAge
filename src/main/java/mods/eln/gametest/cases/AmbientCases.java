package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;

import java.util.List;

/** Ambient temperature by biome, height and depth (Baughn 2026-10-26; mods.eln.sim.Ambient). */
public final class AmbientCases {
    private AmbientCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new TestWorld());
        cases.add(new Curve());
        cases.add(new DesertAndSnow());
        cases.add(new Refresh());
        for (TankFollows.Row r : TankFollows.Row.values()) cases.add(new TankFollows(r));
        cases.add(new TankBoxFollows());
        cases.add(new TankFollowsLater());
        cases.add(new TankBoxAcross());
        cases.add(new TankBoxFrozen());
        cases.add(new BreatherAir());
        cases.add(new VentChoice());
        cases.add(new NewPipeAir());
        cases.add(new SealedAirWarmed());
    }

    /** The GameTests hold the ambient at 20 C (their world's biomes vary), so every other case keeps its numbers. */
    static final class TestWorld implements TestCase {
        public String id() {
            return "ambient_test_world";
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var pos = ctx.at(1, 1, 1);
            var level = ctx.level();
            var climate = level.getBiome(pos).value().getModifiedClimateSettings();
            int surface = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ());
            double c = mods.eln.sim.Ambient.celsius(level, pos);
            mods.eln.sim.Ambient.fixedC = null;
            double real = mods.eln.sim.Ambient.celsius(level, pos);
            mods.eln.sim.Ambient.fixedC = 20.0;
            ctx.line(String.format("ambient: %s (unfixed %s), biome %s t=%.2f, y %d, surface %d", c, real, level.getBiome(pos).getRegisteredName(), climate.temperature(), pos.getY(), surface));
            ctx.check("ambient: 20 C in the test world", Math.abs(c - 20) < 1e-9, c + " C");
        }
    }

    /** The mapping (Ambient): 25 C per unit of biome temperature, cooler above y 80, blending into the depth curve. */
    static final class Curve implements TestCase {
        public String id() {
            return "ambient_curve";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            ctx.checkValue("ambient: plains 0.8 at sea level [C]", mods.eln.sim.Ambient.surfaceC(0.8, 64), 20);
            ctx.checkValue("ambient: desert 2.0 [C]", mods.eln.sim.Ambient.surfaceC(2.0, 64), 50);
            ctx.checkValue("ambient: snowy plains 0.0 [C]", mods.eln.sim.Ambient.surfaceC(0.0, 64), 0);
            ctx.checkValue("ambient: jagged peaks -0.7 at y 80 [C]", mods.eln.sim.Ambient.surfaceC(-0.7, 80), -17.5);
            ctx.checkValue("ambient: plains 100 blocks above y 80 [C] (20 - 25 x 100 x 0.05/40)", mods.eln.sim.Ambient.surfaceC(0.8, 180), 20 - 3.125);
            ctx.checkValue("ambient: 3 blocks down, still the surface [C]", mods.eln.sim.Ambient.blend(50, 3), 50);
            ctx.checkValue("ambient: under a desert, 18 blocks down: halfway to the depth curve [C]", mods.eln.sim.Ambient.blend(50, 18),
                (50 + 15 + 1.8) / 2);
            ctx.checkValue("ambient: under snow, 40 blocks down: the depth curve [C] (15 + 4)", mods.eln.sim.Ambient.blend(0, 40), 19);
            ctx.checkValue("ambient: 100 blocks down [C] (15 + 10)", mods.eln.sim.Ambient.blend(50, 100), 25);
            var nether = ctx.level().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            mods.eln.sim.Ambient.fixedC = null;
            double n = nether == null ? Double.NaN : mods.eln.sim.Ambient.celsius(nether, new net.minecraft.core.BlockPos(0, 64, 0));
            mods.eln.sim.Ambient.fixedC = 20.0;
            ctx.checkValue("ambient: the Nether [C]", n, 90);
        }
    }

    /**
     * Devices cool towards the ambient where they stand: two passive dissipators (time constant 10 s) placed at 20 C,
     * one in a desert (50 C), one on snowy plains (0 C), relax towards +30 K and -20 K on the 20 C scale; their loads
     * carry the stamped ambient.
     */
    static final class DesertAndSnow implements TestCase {
        static final int DISSIPATOR_PASSIVE = 0 + (64 << 6);
        mods.eln.node.transparent.TransparentNodeElement hot, cold;
        long t0;

        public String id() {
            return "ambient_desert_and_snow";
        }

        public int width() {
            return 12;
        }

        public int ticks() {
            return 200;
        }

        static mods.eln.sim.ThermalLoad load(mods.eln.node.transparent.TransparentNodeElement e) {
            return e.thermalLoadList.get(0);
        }

        public void build(TestContext ctx) {
            var p1 = ctx.at(1, 1, 1);
            var p2 = ctx.at(10, 1, 1);
            // a block's biome is read from the 4-block cells within 2 blocks of it (BiomeManager's fuzzy zoom), so each box
            // reaches 2 blocks round its dissipator, out into the padding, whose chunks the harness keeps loaded (a box
            // reaching an unloaded chunk failed as a whole, silently, and the snowy one stayed desert); 9 blocks apart,
            // the two boxes' cells never meet
            fillBiome(ctx, p1.offset(-2, -2, -2), p1.offset(2, 2, 2), net.minecraft.world.level.biome.Biomes.DESERT);
            fillBiome(ctx, p2.offset(-2, -2, -2), p2.offset(2, 2, 2), net.minecraft.world.level.biome.Biomes.SNOWY_PLAINS);
            mods.eln.sim.Ambient.fixedC = null;
            try {
                hot = ctx.placeTransparent(DISSIPATOR_PASSIVE, p1);
                cold = ctx.placeTransparent(DISSIPATOR_PASSIVE, p2);
            } finally {
                mods.eln.sim.Ambient.fixedC = 20.0;
            }
            t0 = ctx.world().getGameTime();
        }

        /** /fillbiome between two corners; a failure (an unloaded chunk, say) is a failed check, not a silent no-op. */
        static void fillBiome(TestContext ctx, net.minecraft.core.BlockPos a, net.minecraft.core.BlockPos b,
                              net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome> biome) {
            var level = ctx.level();
            var r = net.minecraft.server.commands.FillBiomeCommand.fill(level,
                new net.minecraft.core.BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ())),
                new net.minecraft.core.BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ())),
                level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME).getOrThrow(biome));
            // (no change needed counts: the test world may already be desert there)
            boolean ok = r.left().isPresent() || r.right().get().getType() == net.minecraft.server.commands.FillBiomeCommand.ERROR_NO_BIOMES_SET;
            ctx.check("ambient: fillbiome " + biome.identifier().getPath(), ok,
                r.right().map(Object::toString).orElse(r.left().map(n -> n + " cells").orElse("?")));
        }

        public void measure(TestContext ctx) {
            double t = (ctx.world().getGameTime() - t0) / 20.0, f = 1 - Math.exp(-t / 10);
            var h = load(hot);
            var c = load(cold);
            ctx.line(String.format("ambient: desert %s / %.2f K, snow %s / %.2f K after %.2f s", h.ambient, h.Tc, c.ambient, c.Tc, t));
            ctx.check("ambient: stamped from the biome (desert +30 K, snowy plains -20 K on the 20 C scale)",
                Math.abs(h.ambient - 30) < 1e-6 && Math.abs(c.ambient + 20) < 1e-6, h.ambient + " / " + c.ambient);
            ctx.check("ambient: the desert dissipator warms towards 50 C", Math.abs(h.Tc - 30 * f) < 0.05 * 30 * f + 0.2,
                String.format("%.2f K, expected %.2f", h.Tc, 30 * f));
            ctx.check("ambient: the snowy one cools towards 0 C", Math.abs(c.Tc + 20 * f) < 0.05 * 20 * f + 0.2,
                String.format("%.2f K, expected %.2f", c.Tc, -20 * f));
        }
    }

    /**
     * Ambient keeps a loaded position's value for Ambient.REFRESH_TICKS (the fluid world asks every step): a biome
     * changed under a position reads the old value at once and the new one after the refresh.
     */
    static final class Refresh implements TestCase {
        double before, cached;

        public String id() {
            return "ambient_refresh";
        }

        public int ticks() {
            return (int) mods.eln.sim.Ambient.REFRESH_TICKS + 20;
        }

        public void build(TestContext ctx) {
            var p = ctx.at(1, 1, 1);
            DesertAndSnow.fillBiome(ctx, p.offset(-2, -2, -2), p.offset(2, 2, 2), net.minecraft.world.level.biome.Biomes.DESERT);
            mods.eln.sim.Ambient.fixedC = null;
            try {
                before = mods.eln.sim.Ambient.celsius(ctx.level(), p);
                DesertAndSnow.fillBiome(ctx, p.offset(-2, -2, -2), p.offset(2, 2, 2), net.minecraft.world.level.biome.Biomes.SNOWY_PLAINS);
                cached = mods.eln.sim.Ambient.celsius(ctx.level(), p);
            } finally {
                mods.eln.sim.Ambient.fixedC = 20.0;
            }
        }

        public void measure(TestContext ctx) {
            double after;
            mods.eln.sim.Ambient.fixedC = null;
            try {
                after = mods.eln.sim.Ambient.celsius(ctx.level(), ctx.at(1, 1, 1));
            } finally {
                mods.eln.sim.Ambient.fixedC = 20.0;
            }
            ctx.check("ambient: kept until the refresh", cached == before, before + " then " + cached + " C");
            ctx.check("ambient: desert, then snowy plains after the refresh", before > 40 && after < 10, before + " -> " + after + " C");
        }
    }

    /** body with the ambient held at c (null: the world's own, by biome), then back at the GameTests' 20 C, also on a throw. */
    static void holding(Double c, Runnable body) {
        mods.eln.sim.Ambient.fixedC = c;
        try {
            body.run();
        } finally {
            mods.eln.sim.Ambient.fixedC = 20.0;
        }
    }

    /** s seconds of tank t's own network, stepped here at the ambient c (as holding), its block's part of each step included. */
    static void run(mods.eln.oil.TankElement t, Double c, double s) {
        var net = mods.eln.fluid.FluidWorld.networkOf(t.vessel);
        holding(c, () -> {
            for (int i = 0; i < Math.round(s * 20); i++) {
                t.beforeFluidStep(0.05);
                net.step(0.05);
            }
        });
    }

    /**
     * A closed tank goes to the ambient where it stands, as pipe walls do (it went to 20 C everywhere): air at 20 bar and
     * 20 C in a desert (50 C: 22.0 bar) and on snowy plains (0 C), by the biome's own value, at the rate its 1 W/K gives;
     * at 20 C nothing changes: such a tank stays as it is to the last bit, and a warm one cools to 20 C.
     */
    static final class TankFollows implements TestCase {
        enum Row {
            DESERT(50), SNOW(0), MILD(20);
            final double c;

            Row(double c) {
                this.c = c;
            }
        }

        final Row row;
        mods.eln.oil.TankElement t;

        TankFollows(Row row) {
            this.row = row;
        }

        public String id() {
            return "ambient_tank_" + row.name().toLowerCase(java.util.Locale.ROOT);
        }

        public void build(TestContext ctx) {
            var p = ctx.at(1, 1, 1);
            if (row != Row.MILD) DesertAndSnow.fillBiome(ctx, p.offset(-2, -2, -2), p.offset(2, 2, 2),
                row == Row.DESERT ? net.minecraft.world.level.biome.Biomes.DESERT : net.minecraft.world.level.biome.Biomes.SNOWY_PLAINS);
            t = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, p, mods.eln.misc.Direction.XN);
        }

        public void measure(TestContext ctx) {
            var n = t.vessel;
            Double held = row == Row.MILD ? 20.0 : null;   // (the test world's own biome varies)
            double T0 = mods.eln.sim.fluid.Water.T_AMBIENT, T = row.c + mods.eln.sim.fluid.Water.T0;
            n.fill(0, 20e5, T0);
            double u0 = n.energy, p0 = n.P();
            if (row == Row.MILD) {
                run(t, held, 60);
                ctx.check("tank at 20 C: a settled one doesn't change at all", n.energy == u0 && n.P() == p0, (n.energy - u0) + " J, " + (n.P() - p0) + " Pa");
                n.fill(0, 20e5, T0 + 40);
            }
            double from = n.T(), tau = n.energyAt(from + 0.5) - n.energyAt(from - 0.5);   // (s: J/K over its 1 W/K)
            run(t, held, tau);
            double left = (n.T() - T) / (from - T);
            ctx.check("tank ambient: after one time constant 1/e of the difference is left", Math.abs(left - Math.exp(-1)) < 0.01,
                String.format("%.4f left after %.1f s, %.2f C", left, tau, n.T() - mods.eln.sim.fluid.Water.T0));
            run(t, held, 9 * tau);
            ctx.check("tank ambient: it settles at the ambient where it stands", Math.abs(n.T() - T) < 0.05,
                String.format("%.3f C, ambient %.0f C", n.T() - mods.eln.sim.fluid.Water.T0, row.c));
            if (row != Row.MILD) ctx.checkValue("tank ambient: its pressure there [bar]", n.P() / 1e5, 20 * T / T0);
            // a dry near vacuum (0.01 bar: a few mJ/K under 1 W/K) settles too, without swinging past
            n.fill(0, 1e3, T0 + 25);
            double lo = Math.min(T, T0 + 25), hi = Math.max(T, T0 + 25), out = 0;
            for (int i = 0; i < 40; i++) {
                run(t, held, 0.05);
                out = Math.max(out, Math.max(n.T() - hi, lo - n.T()));
            }
            ctx.check("tank ambient: a near vacuum settles without overshooting", out < 0.1 && Math.abs(n.T() - T) < 0.1,
                String.format("%.3f C, at most %.2f K outside", n.T() - mods.eln.sim.fluid.Water.T0, out));
        }
    }

    /**
     * A box of tanks trades heat through every block (2 W/K for two) with the ambient. An ambient asked for in a chunk that isn't loaded doesn't load it.
     */
    static final class TankBoxFollows implements TestCase {
        mods.eln.oil.TankElement a, b;

        public String id() {
            return "ambient_tank_box";
        }

        public void build(TestContext ctx) {
            a = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, ctx.at(1, 1, 1), mods.eln.misc.Direction.XN);
            b = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, ctx.at(2, 1, 1), mods.eln.misc.Direction.XN);
        }

        public void measure(TestContext ctx) {
            ctx.check("tank box ambient: two blocks are one vessel", a.group != null && a.vessel == b.vessel, "" + a.group);
            if (a.group == null) return;
            var n = a.vessel;
            double T0 = mods.eln.sim.fluid.Water.T_AMBIENT;
            n.fill(0.5 * n.volume * mods.eln.sim.fluid.Water.RHO_L, mods.eln.sim.fluid.Water.P_ATM, T0);
            double u0 = n.energy;
            var net = mods.eln.fluid.FluidWorld.networkOf(n);
            for (int i = 0; i < 400; i++) {
                holding(50.0, () -> {
                    a.beforeFluidStep(0.05);
                    b.beforeFluidStep(0.05);
                });
                net.step(0.05);
            }
            ctx.checkValue("tank box ambient: 20 s at 30 K under it, through two blocks' 2 W/K [J]", n.energy - u0, 2 * 30 * 20);
            var far = ctx.at(0, 1, 0).offset(100_000, 0, 100_000);
            holding(null, () -> mods.eln.sim.Ambient.celsius(ctx.level(), far));
            ctx.check("ambient: asking in an unloaded chunk doesn't load it", !ctx.level().hasChunk(far.getX() >> 4, far.getZ() >> 4), far.toShortString());
        }
    }

    /** A tank follows its ambient when that changes later (its chunk loads, a player changes the biome): 50 C, then 10 C. */
    static final class TankFollowsLater implements TestCase {
        mods.eln.oil.TankElement t;

        public String id() {
            return "ambient_tank_later_change";
        }

        public void build(TestContext ctx) {
            t = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, ctx.at(1, 1, 1), mods.eln.misc.Direction.XN);
        }

        public void measure(TestContext ctx) {
            var n = t.vessel;
            n.fill(0, 20e5, mods.eln.sim.fluid.Water.T_AMBIENT);
            double tau = n.energyAt(n.T() + 0.5) - n.energyAt(n.T() - 0.5);
            for (double c : new double[]{50, 10}) {
                run(t, c, 10 * tau);
                ctx.check("tank ambient: settled where the ambient is now " + c + " C", Math.abs(n.T() - mods.eln.sim.fluid.Water.T0 - c) < 0.05,
                    String.format("%.3f C", n.T() - mods.eln.sim.fluid.Water.T0));
            }
        }
    }

    /**
     * A box of ten tanks from a desert into snowy plains, all at 90 C before: its wall goes to the mean of its blocks' own
     * ambients, by the biomes; it settles there, formed anew it knows it at once, and Jade shows that mean at either end.
     * How many blocks are desert depends on where the suite puts the test (a biome's cells are 4 blocks): from 90 C, no
     * mean is where it started (four of ten made 20 C, the tests' own ambient).
     */
    static final class TankBoxAcross implements TestCase {
        final List<mods.eln.oil.TankElement> ts = new java.util.ArrayList<>();

        public String id() {
            return "ambient_tank_box_across_biomes";
        }

        public int width() {
            return 14;
        }

        public void build(TestContext ctx) {
            var p = ctx.at(2, 1, 1);
            DesertAndSnow.fillBiome(ctx, p.offset(-2, -2, -2), p.offset(4, 2, 2), net.minecraft.world.level.biome.Biomes.DESERT);
            DesertAndSnow.fillBiome(ctx, p.offset(5, -2, -2), p.offset(11, 2, 2), net.minecraft.world.level.biome.Biomes.SNOWY_PLAINS);
            for (int i = 0; i < 10; i++) ts.add(PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, p.offset(i, 0, 0), mods.eln.misc.Direction.XN));
        }

        public void measure(TestContext ctx) {
            var first = ts.get(0);
            ctx.check("tank box across: ten blocks are one vessel", first.group != null && first.group.members.size() == 10, "" + first.group);
            if (first.group == null) return;
            holding(90.0, () -> {
                for (var t : ts) t.beforeFluidStep(0.05);
            });
            ctx.check("tank box across: at 90 C everywhere its wall is at 90 C", Math.abs(first.vessel.wallT - mods.eln.sim.fluid.Water.T0 - 90) < 1e-9, first.vessel.wallT + " K");
            holding(null, () -> {
                double sum = 0, lo = 1e9, hi = -1e9;
                for (var t : ts) {
                    double c = mods.eln.sim.Ambient.celsius(ctx.level(), t.node.coordonate.pos());
                    sum += c;
                    lo = Math.min(lo, c);
                    hi = Math.max(hi, c);
                }
                double mean = sum / 10;
                ctx.check("tank box across: its ends stand at 50 and 0 C", hi == 50 && lo == 0, lo + " .. " + hi);
                var n = first.vessel;
                for (var t : ts) t.beforeFluidStep(0.05);
                ctx.check("tank box across: its wall is at its blocks' mean", Math.abs(n.wallT - mods.eln.sim.fluid.Water.T0 - mean) < 1e-9 && Math.abs(n.wallUA - 10) < 1e-9,
                    (n.wallT - mods.eln.sim.fluid.Water.T0) + " C, mean " + mean + "; " + n.wallUA + " W/K");
                n.fill(0, 20e5, 90 + mods.eln.sim.fluid.Water.T0);
                double tau = (n.energyAt(n.T() + 0.5) - n.energyAt(n.T() - 0.5)) / 10;
                var net = mods.eln.fluid.FluidWorld.networkOf(n);
                for (int i = 0; i < 10 * tau * 20; i++) net.step(0.05);
                ctx.check("tank box across: it settles at that mean", Math.abs(n.T() - mods.eln.sim.fluid.Water.T0 - mean) < 0.05, (n.T() - mods.eln.sim.fluid.Water.T0) + " C, mean " + mean);
                double shownHot = mods.eln.compat.jade.VoxelProbe.ambient(ctx.level(), ts.get(0).node.coordonate.pos()) + 20;
                double shownCold = mods.eln.compat.jade.VoxelProbe.ambient(ctx.level(), ts.get(9).node.coordonate.pos()) + 20;
                ctx.check("tank box across: Jade shows the mean at both ends", Math.abs(shownHot - mean) < 1e-6 && Math.abs(shownCold - mean) < 1e-6,
                    shownHot + " and " + shownCold + " C, mean " + mean);
                mods.eln.oil.TankGroup.regroup(ts, null);
                ctx.check("tank box across: formed anew, its blocks not yet stepped, it is at the mean",
                    first.vessel != n && Math.abs(first.vessel.wallT - mods.eln.sim.fluid.Water.T0 - mean) < 1e-9, first.vessel.wallT + " K");
            });
        }
    }

    /**
     * A box with any one of its blocks out of the simulation (frozen by Stasis: it stays in the box) still follows its
     * ambient, asked for once in each fluid step, by whichever block steps first.
     */
    static final class TankBoxFrozen implements TestCase {
        final List<mods.eln.oil.TankElement> ts = new java.util.ArrayList<>();

        public String id() {
            return "ambient_tank_box_frozen_block";
        }

        public void build(TestContext ctx) {
            for (int i = 0; i < 3; i++) ts.add(PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, ctx.at(i, 1, 1), mods.eln.misc.Direction.XN));
        }

        /** The box's blocks as a fluid step steps them (those in the simulation), at c, then its wall (C). */
        double step(double c) {
            holding(c, () -> {
                for (var d : mods.eln.fluid.FluidWorld.devices()) if (ts.contains(d)) d.beforeFluidStep(0.05);
            });
            return ts.get(0).vessel.wallT - mods.eln.sim.fluid.Water.T0;
        }

        public void measure(TestContext ctx) {
            var g = ts.get(0).group;
            ctx.check("tank box frozen: three blocks are one vessel", g != null && g.members.size() == 3, "" + g);
            if (g == null) return;
            for (var t : List.copyOf(g.members)) {
                String which = "block " + g.members.indexOf(t);
                t.node.disconnect();   // (as Stasis freezes it)
                try {
                    ctx.check("tank box frozen: " + which + " steps no more but stays in the box", !mods.eln.fluid.FluidWorld.devices().contains(t) && t.group == g, "" + t.group);
                    double hot = step(50), cold = step(10);
                    ctx.check("tank box frozen: without " + which + " it follows its ambient, 50 then 10 C", Math.abs(hot - 50) < 1e-9 && Math.abs(cold - 10) < 1e-9, hot + ", " + cold + " C");
                } finally {
                    t.node.connect();
                }
                g = ts.get(0).group;   // (formed anew as it joins again)
                ctx.check("tank box frozen: running again, one box", g != null && g.members.size() == 3, "" + g);
                if (g == null) return;
            }
            var ms = g.members;
            step(20);
            holding(50.0, () -> ms.get(1).beforeFluidStep(0.05));
            holding(10.0, () -> ms.get(0).beforeFluidStep(0.05));
            holding(10.0, () -> ms.get(2).beforeFluidStep(0.05));
            double once = ms.get(0).vessel.wallT - mods.eln.sim.fluid.Water.T0;
            ctx.check("tank box frozen: asked for once in a step, by the first block to step", Math.abs(once - 50) < 1e-9, once + " C");
        }
    }

    /** body with the ambient held at c, every network's outside air with it, then both back, also on a throw. */
    static void holdingAir(Double c, Runnable body) {
        try {
            holding(c, () -> {
                mods.eln.fluid.FluidWorld.refreshAir();
                body.run();
            });
        } finally {
            mods.eln.fluid.FluidWorld.refreshAir();
        }
    }

    /** The outside air of n's network (any of its openings': one temperature). */
    static mods.eln.sim.fluid.FluidNode outside(mods.eln.sim.fluid.FluidNode n) {
        for (var m : mods.eln.fluid.FluidWorld.networkOf(n).nodes) if (m.fixed) return m;
        throw new IllegalStateException("no outside air");
    }

    /**
     * The air a network's vents draw in is at the ambient where they stand (it was at 20 C), also once that changes with
     * no rebuild: a tank at half an atmosphere breathes in at 50, 0 and 20 C, and what comes in brings the enthalpy of air
     * at that temperature. A test that fails in between leaves no other network's air changed.
     */
    static final class BreatherAir implements TestCase {
        mods.eln.oil.TankElement t;
        net.minecraft.core.BlockPos p;
        String err;

        public String id() {
            return "ambient_breather_air";
        }

        public void build(TestContext ctx) {
            t = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, ctx.at(1, 1, 1), mods.eln.misc.Direction.XN);
            p = ctx.at(1, 2, 1);
            err = PlumbingCases.Breather.stub(ctx, p);
        }

        /** What a kilogram drawn in at c brings with it (J). */
        double drawn(TestContext ctx, double c) {
            var v = ctx.voxelByEntity(p);
            var net = mods.eln.fluid.FluidWorld.networkOf(t.vessel);
            double[] sum = {0, 0};
            holdingAir(c, () -> {
                t.vessel.fill(0, 0.5e5, mods.eln.sim.fluid.Water.T_AMBIENT);
                for (int i = 0; i < 20; i++) {
                    v.beforeFluidStep(0.05);
                    for (var vent : v.fluidVents()) vent.edge.open = vent.open;
                    net.step(0.05);
                    for (var vent : v.fluidVents()) if (vent.inward) {
                        sum[0] += vent.edge.fAir;
                        sum[1] += vent.edge.fEnthalpy;
                    }
                }
            });
            ctx.check("breather air: it draws air in at " + c + " C", sum[0] > 1e-6, sum[0] * 0.05 + " kg");
            return sum[1] / sum[0];
        }

        public void measure(TestContext ctx) {
            ctx.check("breather air: the breather is on its pipe", err == null, "" + err);
            var air = outside(t.vessel);
            double[] kg = {drawn(ctx, 50), drawn(ctx, 0), drawn(ctx, 20)};
            ctx.check("breather air: no rebuild in between", outside(t.vessel) == air, "" + air);
            double cp = mods.eln.sim.fluid.Water.CV_AIR + mods.eln.sim.fluid.Water.R_AIR;
            ctx.checkValue("breather air: at 50 C a kilogram brings 30 K more than at 20 C [J]", kg[0] - kg[2], 30 * cp);
            ctx.checkValue("breather air: at 0 C, 20 K less [J]", kg[1] - kg[2], -20 * cp);
            ctx.check("breather air: at 20 C exactly as before", air.T() == mods.eln.sim.fluid.Water.T_AMBIENT, air.T() + " K");
            double[] held = {0};
            try {
                holdingAir(50.0, () -> {
                    held[0] = air.T();
                    throw new IllegalStateException("on purpose");
                });
            } catch (IllegalStateException e) {
                // (expected)
            }
            ctx.check("breather air: a failure while it is held at 50 C puts the ambient and the air back",
                Math.abs(held[0] - mods.eln.sim.fluid.Water.T0 - 50) < 1e-6 && Double.valueOf(20).equals(mods.eln.sim.Ambient.fixedC) && air.T() == mods.eln.sim.fluid.Water.T_AMBIENT,
                held[0] + " K held, then " + mods.eln.sim.Ambient.fixedC + " C, " + air.T() + " K");
        }
    }

    /**
     * A network with a breather in a desert and one on snowy plains draws its air at its first vent's block (by x, then y, then z), the
     * desert's, whichever joined first (it was the first to join: after a restart, any).
     */
    static final class VentChoice implements TestCase {
        net.minecraft.core.BlockPos p, q;
        String errP, errQ;

        public String id() {
            return "ambient_breather_choice";
        }

        public int width() {
            return 14;
        }

        public void build(TestContext ctx) {
            p = ctx.at(2, 1, 1);
            q = p.offset(9, 0, 0);
            DesertAndSnow.fillBiome(ctx, p.offset(-2, -2, -2), p.offset(2, 2, 2), net.minecraft.world.level.biome.Biomes.DESERT);
            DesertAndSnow.fillBiome(ctx, q.offset(-2, -2, -2), q.offset(2, 2, 2), net.minecraft.world.level.biome.Biomes.SNOWY_PLAINS);
            for (int i = 0; i < 10; i++) PipeCases.lay(ctx, p.offset(i, 0, 0), 0, 0, 8, 8, 16, 8, 8);
            errQ = ctx.voxelByEntity(q).addSafetyValveNear(8 / 16.0, 8 / 16.0, 8 / 16.0, mods.eln.node.voxel.SafetyValvePart.BREATHER);
            errP = ctx.voxelByEntity(p).addSafetyValveNear(8 / 16.0, 8 / 16.0, 8 / 16.0, mods.eln.node.voxel.SafetyValvePart.BREATHER);
        }

        public void measure(TestContext ctx) {
            ctx.check("vent choice: both breathers are on the pipe", errP == null && errQ == null, errP + ", " + errQ);
            var a = ctx.voxelByEntity(p);
            var b = ctx.voxelByEntity(q);
            var pipe = (mods.eln.node.voxel.PipePart) a.parts.stream().filter(x -> x instanceof mods.eln.node.voxel.PipePart).findFirst().orElseThrow();
            for (var last : List.of(a, b)) {
                mods.eln.fluid.FluidWorld.remove(last);
                mods.eln.fluid.FluidWorld.add(last);   // (the other joined first now)
                double[] c = new double[2];
                holding(null, () -> c[0] = outside(pipe.fluid).T() - mods.eln.sim.fluid.Water.T0);   // (built here, at the biomes')
                var built = outside(pipe.fluid);
                mods.eln.fluid.FluidWorld.refreshAir();
                c[1] = built.T() - mods.eln.sim.fluid.Water.T0;
                ctx.check("vent choice: air at the desert's 50 C with the " + (last == a ? "desert" : "snowy") + " breather joined last", Math.abs(c[0] - 50) < 1e-6, c[0] + " C");
                ctx.check("vent choice: refreshed, back at 20 C", outside(pipe.fluid) == built && Math.abs(c[1] - 20) < 1e-9, c[1] + " C");
            }
            holdingAir(20.0, () -> {   // (every network of the test world, built at the biomes' above, back at 20 C)
            });
        }
    }

    /** A pipe from a save without contents holds new air at the ambient where it is; one with contents keeps them. */
    static final class NewPipeAir implements TestCase {
        net.minecraft.core.BlockPos p;

        public String id() {
            return "ambient_new_pipe_air";
        }

        public void build(TestContext ctx) {
            p = ctx.at(1, 1, 1);
            PipeCases.lay(ctx, p, 0, 0, 8, 8, 16, 8, 8);
        }

        static double load(mods.eln.node.voxel.VoxelNode from, net.minecraft.nbt.CompoundTag tag) {
            double[] T = {Double.NaN};
            mods.eln.fluid.FluidSaves.loading(() -> from.coordonate);   // (as NodeManager loads a node)
            try {
                holding(50.0, () -> {
                    var v = new mods.eln.node.voxel.VoxelNode();
                    v.readFromNBT(tag);
                    for (var part : v.parts) if (part instanceof mods.eln.node.voxel.PipePart pipe) {
                        pipe.fluid.update();
                        T[0] = pipe.fluid.T() - mods.eln.sim.fluid.Water.T0;
                    }
                });
            } finally {
                mods.eln.fluid.FluidSaves.loading(null);
            }
            return T[0];
        }

        public void measure(TestContext ctx) {
            var v = ctx.voxelByEntity(p);
            var tag = new net.minecraft.nbt.CompoundTag();
            v.writeToNBT(tag);
            double kept = load(v, tag.copy());
            for (int i = 0; i < v.parts.size(); i++) tag.getCompoundOrEmpty("p" + i).remove("w");
            double fresh = load(v, tag);
            ctx.check("new pipe air: saved contents keep their 20 C at an ambient of 50 C", Math.abs(kept - 20) < 0.01, kept + " C");
            ctx.check("new pipe air: without contents, air at the ambient's 50 C", Math.abs(fresh - 50) < 0.01, fresh + " C");
        }
    }

    /**
     * A tank sealed at 1 atm and 20 C still drops plain once a hot place has warmed it (1.10 atm at 50 C, 1.24 at the
     * Nether's 90 C); one that holds more than a fresh tank's air, steam, or air hotter than any ambient keeps it.
     */
    static final class SealedAirWarmed implements TestCase {
        public String id() {
            return "ambient_empty_tank_drops_plain";
        }

        public void build(TestContext ctx) {
        }

        static boolean plain(double pa20, double c, double steamPa) {
            var n = new mods.eln.sim.fluid.FluidNode(1, 0, 1, false);
            n.fill(0, pa20, mods.eln.sim.fluid.Water.T_AMBIENT);
            double T = c + mods.eln.sim.fluid.Water.T0;
            n.mWater = steamPa / (mods.eln.sim.fluid.Water.R_V * T) * n.volume;
            n.energy = n.energyAt(T);
            n.update();
            return mods.eln.oil.TankContents.empty(n);
        }

        public void measure(TestContext ctx) {
            double atm = mods.eln.sim.fluid.Water.P_ATM;
            for (double c : new double[]{0, 20, 50, 90}) ctx.check("sealed at 1 atm and 20 C, now at " + c + " C: plain", plain(atm, c, 0), "");
            for (double c : new double[]{20, 50, 90}) ctx.check("1.15 atm at 20 C, now at " + c + " C: keeps its gas", !plain(1.15 * atm, c, 0), "");
            ctx.check("1 atm of air at 20 C, heated to 200 C (1.6 atm): keeps it", !plain(atm, 200, 0), "");
            ctx.check("1.2 atm of steam at 120 C: keeps it", !plain(0, 120, 1.2 * atm), "");
            ctx.check("half an atmosphere of air, 0.65 of steam, at 90 C: keeps it", !plain(0.5 * atm, 90, 0.65 * atm), "");
        }
    }
}
