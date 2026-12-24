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
        cases.add(new BreatherAir());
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
     * A box of tanks trades heat through every block (2 W/K for two) with the mean of its blocks' ambients; formed anew it
     * knows them at once. An ambient asked for in a chunk that isn't loaded doesn't load it.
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
            // one block in a hot place, one in a cold one
            holding(50.0, () -> a.beforeFluidStep(0.05));
            holding(10.0, () -> b.beforeFluidStep(0.05));
            n.fill(0, 20e5, T0);
            for (int i = 0; i < 4000; i++) net.step(0.05);
            ctx.check("tank box ambient: blocks at 50 and 10 C settle at 30 C", Math.abs(n.T() - T0 - 10) < 0.05,
                String.format("%.3f C", n.T() - mods.eln.sim.fluid.Water.T0));
            mods.eln.oil.TankGroup.regroup(List.of(a, b), null);
            var m = a.vessel;
            var again = mods.eln.fluid.FluidWorld.networkOf(m);
            for (int i = 0; i < 400; i++) again.step(0.05);
            ctx.check("tank box ambient: formed anew, its blocks not yet stepped, it stays there", m != n && Math.abs(m.T() - T0 - 10) < 0.05,
                String.format("%.3f C", m.T() - mods.eln.sim.fluid.Water.T0));
            var far = ctx.at(0, 1, 0).offset(100_000, 0, 100_000);
            holding(null, () -> mods.eln.sim.Ambient.celsius(ctx.level(), far));
            ctx.check("ambient: asking in an unloaded chunk doesn't load it", !ctx.level().hasChunk(far.getX() >> 4, far.getZ() >> 4), far.toShortString());
        }
    }

    /** The air a network's vents draw in is at the ambient where they stand (it was at 20 C): a breather on a pipe, at 50 and at 20 C. */
    static final class BreatherAir implements TestCase {
        net.minecraft.core.BlockPos p;
        String err;

        public String id() {
            return "ambient_breather_air";
        }

        public void build(TestContext ctx) {
            p = ctx.at(1, 1, 1);
            err = PlumbingCases.Breather.stub(ctx, p);
        }

        double air(TestContext ctx, double c) {
            var v = ctx.voxelByEntity(p);
            double[] out = {Double.NaN};
            holding(c, () -> {
                mods.eln.fluid.FluidWorld.changed(v);   // (the networks are built anew at this ambient)
                for (var part : v.parts)
                    if (part instanceof mods.eln.node.voxel.PipePart pipe)
                        for (var n : mods.eln.fluid.FluidWorld.networkOf(pipe.fluid).nodes) if (n.fixed) out[0] = n.T();
            });
            return out[0];
        }

        public void measure(TestContext ctx) {
            ctx.check("breather air: the breather is on its pipe", err == null, "" + err);
            double hot = air(ctx, 50);
            double mild = air(ctx, 20);   // (last: every network of the test world is back at 20 C)
            ctx.check("breather air: at 50 C it draws air at 50 C", Math.abs(hot - mods.eln.sim.fluid.Water.T0 - 50) < 1e-6, hot + " K");
            ctx.check("breather air: at 20 C exactly as before", mild == mods.eln.sim.fluid.Water.T_AMBIENT, mild + " K");
        }
    }
}
