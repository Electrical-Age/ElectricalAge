package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.oil.Oil;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;

/**
 * Oil lakes, todo #138 (Baughn 2026-10-30, Argon's a3): deeper lakes, a seepage tail, enhanced recovery by steam
 * injection, the heavy cuts burnable.
 */
public final class OilLakeCases {
    private OilLakeCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new HeavyCutsBurn());
        cases.add(new Recovery(Recovery.Mode.SEEPAGE));
        cases.add(new Recovery(Recovery.Mode.STEAM));
        cases.add(new Recovery(Recovery.Mode.WEAK_STEAM));
        cases.add(new Recovery(Recovery.Mode.TWO_PUMPS));
        cases.add(new FloodPiped(false));
        cases.add(new FloodPiped(true));
        cases.add(new Refill());
    }

    /**
     * The heavy cuts are fuel (Baughn: burn or crack them): the fuel heat furnace takes heavy oil and residue and gets
     * their heat from them; the gas turbine takes heavy oil but not residue (too tarry for an engine).
     */
    static final class HeavyCutsBurn implements TestCase {
        String bad = "";

        public String id() {
            return "oil_heavy_cuts_burn";
        }

        public int width() {
            return 5;
        }

        public void build(TestContext ctx) {
            var gt = (mods.eln.mechanical.GasTurbineElement) ctx.placeTransparent(GasPlantCases.GAS_TURBINE, ctx.at(3, 1, 1));
            int x = 0;
            for (Oil.Cut c : new Oil.Cut[]{Oil.Cut.HEAVYOIL, Oil.Cut.RESIDUE}) {
                // (each into its own furnace, through its fluid capability as a bucket; it burns by the species' heating value)
                var p = ctx.at(x, 1, 0);
                x += 2;
                var furnace = (mods.eln.transparentnode.FuelHeatFurnaceElement) ctx.placeTransparent(Wp10bCases.FUEL_HEAT_FURNACE, p);
                var cap = ctx.level().getCapability(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, p, net.minecraft.core.Direction.UP);
                int in;
                try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                    in = cap.insert(net.neoforged.neoforge.transfer.fluid.FluidResource.of(c.source.get()), 10, tx);
                    tx.commit();
                }
                furnace.putFuel(c.source.get(), 10);
                var reg = mods.eln.sim.fluid.SpeciesRegistry.get();
                int id = mods.eln.fluid.FluidSpecies.of(c.source.get()).id();
                double perKg = furnace.heatPerKgAtBurner(), want = reg.byId(id).heatingValue * mods.eln.ElnConfig.heatFurnaceFuelFactor;
                if (in != 10) bad += "the furnace refuses " + c + "; ";
                else if (Math.abs(perKg - want) > 1e-6 * want || want <= 0) bad += String.format("%s gives %.0f J/kg at its burner (want %.0f); ", c, perKg, want);
                boolean toGt = gt.fuelIn.takes(id);
                if (c == Oil.Cut.HEAVYOIL && !toGt) bad += "the gas turbine refuses heavy oil; ";
                if (c == Oil.Cut.RESIDUE && toGt) bad += "the gas turbine takes residue; ";
            }
        }

        public void measure(TestContext ctx) {
            ctx.check("heavy oil and residue fire the fuel heat furnace; residue isn't an engine's fuel", bad.isEmpty(), bad);
        }
    }

    /**
     * A pumped-out lake (empty: at most seepage, under 25 % full) under the test floor, a 230V oil pump (1 kW) on well casing down to it:
     * <ul>
     * <li>SEEPAGE: it never runs dry: it seeps 25 % of a 4 kW pump's nominal rate (OilRecovery.seepRate) into the lake,
     * which its pump drains, so the lake stays near empty; Jade says so;</li>
     * <li>TWO_PUMPS: two pumps on it share that one seepage (Baughn 2026-11-08: more pumps mustn't mean more oil);</li>
     * <li>STEAM: steam at 3 bar down a second casing through a wellhead (more than the well's head) raises the seepage to
     * a pump's full rate (Baughn 2026-11-11): the pump runs at its full rate again, Jade says boosted;</li>
     * <li>WEAK_STEAM: steam under the well's head doesn't go down: nothing injected, seepage as before.</li>
     * </ul>
     */
    static final class Recovery implements TestCase {
        enum Mode { SEEPAGE, STEAM, WEAK_STEAM, TWO_PUMPS }

        final Mode mode;
        mods.eln.oil.OilPumpElement pump, pump2;
        mods.eln.oil.SteamInjectionElement well;
        mods.eln.reservoir.Reservoir r;
        mods.eln.sim.fluid.FluidDevice fx;
        mods.eln.sim.IProcess watch;
        long amount0;
        int tick, tank0, tank20;
        double window, steam0;

        Recovery(Mode mode) {
            this.mode = mode;
        }

        public String id() {
            return "oil_lake_" + mode.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int width() {
            return 6;
        }

        public int ticks() {
            return 500;
        }

        public void build(TestContext ctx) {
            var level = ctx.level();
            net.minecraft.core.BlockPos under = ctx.at(0, 0, 0).below();
            // a lake 6 x 3 columns, 4 cells deep, under the test floor (cleared: the floor's barrier layer would be a dam)
            int[] floor = new int[18], mask = new int[18];
            for (int x = 0; x < 6; x++)
                for (int z = 0; z < 3; z++) {
                    for (int y = 0; y < 4; y++) level.setBlock(under.offset(x, -y, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                    floor[x * 3 + z] = under.getY() - 3;
                    mask[x * 3 + z] = 0b1111;
                }
            r = mods.eln.oil.OilReservoirs.create(level, null, under.getX(), under.getZ(), 6, 3, floor, mask, Long.MAX_VALUE);
            mods.eln.reservoir.Reservoirs.setAmount(level, r, 0);
            mods.eln.reservoir.Reservoirs.sweep(level, r, under.getX() >> 4, under.getZ() >> 4);
            amount0 = r.amount();
            for (int x : new int[]{1, 4}) level.setBlock(ctx.at(x, 0, 1), mods.eln.oil.OilWorldgen.WELL_CASING.get().defaultBlockState(), 3);
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            // (the 230V pump: 1 kW, the rate a seeping lake's 25 % of a 4 kW pump matches; the 48V one is 500 W since 2026-12-08.
            // Two pumps sharing the seepage: the 400V ones, each well over it so both are throttled to a share; a 1 kW pump sits
            // right at the seepage, and which of two takes it all then depends on the order they run in)
            boolean two = mode == Mode.TWO_PUMPS;
            String name = two ? "400V Oil Pump" : "230V Oil Pump", cable = two ? "High Voltage Cable" : "Medium Voltage Cable";
            double volts = two ? mods.eln.Eln.HVU : mods.eln.Eln.MVU;
            pump = (mods.eln.oil.OilPumpElement) l.device(Ids.transparent(name), 1, 1);
            l.feed(ctx.at(1, 1, 1), pump.front.left(), Ids.six(cable), volts);
            if (two) {
                pump2 = (mods.eln.oil.OilPumpElement) l.device(Ids.transparent(name), 4, 1);
                l.feed(ctx.at(4, 1, 1), pump2.front.left(), Ids.six(cable), volts);
            } else if (mode != Mode.SEEPAGE) {
                well = (mods.eln.oil.SteamInjectionElement) ctx.placeTransparent(16 + (81 << 6), ctx.at(4, 1, 1));
                net.minecraft.core.BlockPos above = ctx.at(4, 2, 1);
                fx = GasPlantCases.fixtures(well.fluidLevel(), new Object[]{above, 0, GasPlantCases.steam(above.getY(), mode == Mode.STEAM ? 3e5 : 0.9e5)});
            }
            mods.eln.Eln.simulator.addSlowProcess(watch = dt -> {
                if (++tick == 200) {
                    tank0 = (int) pump.producedMb;
                    tank20 = pump2 == null ? 0 : (int) pump2.producedMb;
                    steam0 = well == null ? 0 : field(well, "totalKg");
                }
                if (tick > 200) window += dt;
            });
        }

        static double field(Object o, String name) {
            try {
                var f = o.getClass().getDeclaredField(name);
                f.setAccessible(true);
                return f.getDouble(o);
            } catch (ReflectiveOperationException e) {
                return Double.NaN;
            }
        }

        public void measure(TestContext ctx) {
            mods.eln.Eln.simulator.removeSlowProcess(watch);
            if (fx != null) mods.eln.fluid.FluidWorld.remove(fx);
            int got = (int) pump.producedMb - tank0;
            int got2 = pump2 == null ? 0 : (int) pump2.producedMb - tank20;
            double rate = got / window, nominal = pump.nominalW() / mods.eln.oil.OilPumpDescriptor.energyPerMb(false, 1);
            double steam = well == null ? 0 : field(well, "totalKg") - steam0;
            var info = pump.getWaila();
            ctx.line(String.format("%s: pump %.2f mB/s (nominal %.2f, %.0f%%); lake %d -> %d mB of %d; steam %.4f kg; pump %s%s", mode, rate, nominal,
                100 * rate / nominal, amount0, r.amount(), r.capacity(), steam, info, well == null ? "" : "; wellhead " + well.getWaila()));
            if (mode == Mode.STEAM)   // (steam raises the seepage to a 4 kW (400V) pump's rate, 4x what this 230V pump takes)
                ctx.check("steam: the lake fills with what its pump doesn't take", r.amount() > 200, r.amount() + " mB");
            else ctx.check(mode + ": the lake stays near empty (its pumps drain what seeps in)", r.amount() < 2 * mods.eln.oil.OilRecovery.seepRate() + 50,
                r.amount() + " mB");
            String lake = String.valueOf(info.get("Lake"));
            if (mode == Mode.STEAM) {
                // (Baughn 2026-12-21: it wore the 48V oil pump's model, terminals and all; its own has the steam inlet on top)
                var obj = mods.eln.Eln.obj.getObj("steaminjection");
                ctx.check("steam: the wellhead draws its own model", obj != null && obj.getPart("main") != null
                    && TestContext.<Object>field(well.transparentNodeDescriptor, "obj") == obj, String.valueOf(obj));
                // (it lifts the steam's water with the crude now: its nominal is the crude it gets with that water)
                double flooded = pump.nominalW() / (mods.eln.oil.OilPumpDescriptor.energyPerMb(false, 1)
                    + mods.eln.oil.OilRecovery.waterPerCrude() * mods.eln.oil.OilPumpDescriptor.energyPerMb(true, 1));
                ctx.check("steam: the pump runs at its full rate again, with the water (over 80 % of nominal)", rate > 0.8 * flooded,
                    String.format("%.2f of %.2f mB/s (%.2f without water)", rate, flooded, nominal));
                ctx.check("steam: Jade says boosted", lake.contains("boosted"), lake);
                ctx.check("steam: steam went down the well", steam > 0, String.format("%.4f kg", steam));
                // (the steam's water and heat come back up with the crude: Baughn 2026-12-21)
                var v = pump.discharge.vessel;
                double waterKg = v.liquid(mods.eln.sim.fluid.SpeciesRegistry.WATER);
                double amb = mods.eln.sim.Ambient.kelvin(pump.node.coordonate);
                var rec = mods.eln.oil.OilRecovery.get(ctx.level());
                ctx.check("steam flood: water comes up with the crude", waterKg > 0, String.format("%.6f kg water in the pump's vessel; lake water owed %.0f mB", waterKg, rec.water(r)));
                ctx.check("steam flood: what comes up is warm (over ambient + 10 K, at most 90 C)", v.T() > amb + 10 && v.T() < mods.eln.oil.OilRecovery.MAX_PRODUCED_K + 1,
                    String.format("vessel %.1f C, ambient %.1f C; heat banked %.0f J", v.T() - 273.15, amb - 273.15, rec.heat(ctx.level(), r)));
                ctx.check("steam flood: Jade shows the banked heat", lake.contains("steam heat"), lake);
            } else {
                // (one budget for the lake, shared by its pumps: Baughn 2026-10-30)
                double seep = mods.eln.oil.OilRecovery.seepRate(), total = (got + got2) / window;
                ctx.check(mode + ": it seeps: its pumps get the lake's seepage between them (+-20 %)", Math.abs(total - seep) < 0.2 * seep,
                    String.format("%.2f + %.2f vs %.2f mB/s", rate, got2 / window, seep));
                if (mode == Mode.TWO_PUMPS) ctx.check("two pumps: each gets some", got > 0 && got2 > 0, got + " / " + got2 + " mB");
                ctx.check(mode + ": Jade says seeping", lake.contains("seeping"), lake);
                if (mode == Mode.WEAK_STEAM) ctx.check("weak steam: under the well's head nothing goes down", steam == 0, String.format("%.4f kg", steam));
            }
            mods.eln.reservoir.ReservoirData.get(ctx.level()).remove(r);
        }
    }

    /**
     * A lake long under steam (its heat and water banks as full as the wellhead makes them), its 230V pump piped into a
     * tank with a purge valve for 65 s: the crude comes up at the cap (MAX_PRODUCED_K) with its water, and the hot crude's
     * vapour doesn't stall the pump at its head: it keeps the rate its power gives with the water to lift. And the same
     * without steam, for comparison (no water, ambient).
     */
    static final class FloodPiped implements TestCase {
        final boolean steam;
        mods.eln.oil.OilPumpElement pump;
        mods.eln.oil.TankElement tank;
        mods.eln.reservoir.Reservoir r;
        mods.eln.sim.IProcess watch;
        String err;
        int tick, made0, stalled;
        double window, pMax, water0;

        FloodPiped(boolean steam) {
            this.steam = steam;
        }

        public String id() {
            return steam ? "oil_flood_piped_hot" : "oil_flood_piped_cold";
        }

        public int width() {
            return 6;
        }

        public int ticks() {
            return 1300;
        }

        public void build(TestContext ctx) {
            var level = ctx.level();
            net.minecraft.core.BlockPos p = ctx.at(2, 1, 1), casing = p.below();
            level.setBlock(casing, mods.eln.oil.OilWorldgen.WELL_CASING.get().defaultBlockState(), 3);
            r = OilCases.lakeUnder(ctx, casing.below());
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            pump = (mods.eln.oil.OilPumpElement) ctx.placeTransparent(Ids.transparent("230V Oil Pump"), p);
            for (var f : new mods.eln.misc.Direction[]{mods.eln.misc.Direction.XN, mods.eln.misc.Direction.ZN, mods.eln.misc.Direction.XP, mods.eln.misc.Direction.ZP})
                if (f.right() == mods.eln.misc.Direction.XP) pump.front = f;
            pump.reconnect();
            l.feed(p, mods.eln.misc.Direction.XN, Ids.six("Medium Voltage Cable"), mods.eln.Eln.MVU);
            tank = (mods.eln.oil.TankElement) ctx.placeTransparent(PlumbingCases.IRON_TANK, ctx.at(4, 1, 1));
            tank.front = mods.eln.misc.Direction.XP;
            tank.reconnect();
            PipeCases.lay(ctx, ctx.at(4, 2, 1), 0, 8, 0, 8, 8, 12, 8);
            err = ctx.voxelByEntity(ctx.at(4, 2, 1)).addSafetyValveNear(0.5, 8 / 16.0, 0.5, true);
            var a = mods.eln.node.voxel.PipePlacer.portAtForTests(level, p, net.minecraft.core.Direction.EAST);
            var b = mods.eln.node.voxel.PipePlacer.portAtForTests(level, ctx.at(4, 1, 1), net.minecraft.core.Direction.WEST);
            if (a == null || b == null) err = "ports not found: " + a + " " + b;
            else {
                var route = mods.eln.node.voxel.PipeRouter.route(mods.eln.node.voxel.RouteView.obstacles(level), 4, a, java.util.List.of(), b);
                String e = route.error != null ? route.error : mods.eln.node.voxel.PipePlacer.lay(level, 0, route.points, null);
                if (err == null) err = e;
            }
            var rec = mods.eln.oil.OilRecovery.get(level);
            if (steam) rec.inject(level, r, 100, 440, mods.eln.sim.Ambient.kelvin(pump.node.coordonate));   // (up to its cap)
            water0 = rec.water(r);
            mods.eln.Eln.simulator.addSlowProcess(watch = dt -> {
                if (++tick == 400) made0 = (int) pump.producedMb;
                if (tick <= 400) return;
                window += dt;
                var v = pump.discharge.vessel;
                pMax = Math.max(pMax, v.P());
                if (!pump.discharge.room(1)) stalled++;
            });
        }

        public void measure(TestContext ctx) {
            mods.eln.Eln.simulator.removeSlowProcess(watch);
            var rec = mods.eln.oil.OilRecovery.get(ctx.level());
            double rate = ((int) pump.producedMb - made0) / window;
            double want = pump.nominalW() / (mods.eln.oil.OilPumpDescriptor.energyPerMb(false, 1)
                + (steam ? mods.eln.oil.OilRecovery.waterPerCrude() * mods.eln.oil.OilPumpDescriptor.energyPerMb(true, 1) : 0));
            ctx.line(String.format("%s: %.2f of %.2f mB/s; vessel at most %.2f bar, stalled %d ticks; heat %.0f J, water %.0f -> %.0f mB; pump %s; tank %s",
                id(), rate, want, pMax / 1e5, stalled, rec.heat(ctx.level(), r), water0, rec.water(r), pump.getWaila(), tank.getWaila()));
            ctx.check("flood piped: laid", err == null, "" + err);
            ctx.check("flood piped: the pump keeps its rate (over 85 % of its power's)", rate > 0.85 * want, String.format("%.2f of %.2f mB/s, stalled %d ticks", rate, want, stalled));
            if (steam) {
                // (in the tank it fills, which loses heat to the air: the pump's own vessel is drawn empty, near vacuum, and
                // the trace of vapour left in it says nothing)
                double t = tank.vessel.T() - 273.15;
                ctx.check("flood piped: the tank fills hot (over 55 C, under the 90 C cap)", t > 55 && t < 91, String.format("%.1f C", t));
                double back = water0 - rec.water(r), owed = pump.producedMb * mods.eln.oil.OilRecovery.waterPerCrude();
                ctx.check("flood piped: the lake gave its water with the crude", Math.abs(back - owed) < 0.02 * owed, String.format("%.0f vs %.0f mB", back, owed));
            }
            mods.eln.reservoir.ReservoirData.get(ctx.level()).remove(r);
        }
    }

    /**
     * Seepage refills the lake (Baughn 2026-11-08), lerped by fill (2026-11-11): an empty lake left alone for 100 s gains
     * its seepage, caught up when next looked at (seepRate x 100 s while under 25 % full); left for weeks it is nearly
     * full; at 62.5 % full it seeps half its most; a surface pond (key "oil-pond:") doesn't refill at all.
     */
    static final class Refill implements TestCase {
        public String id() {
            return "oil_lake_refills_by_fill";
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var level = ctx.level();
            var at = ctx.at(0, 0, 0).below(20);
            int[] floor = {at.getY(), at.getY(), at.getY(), at.getY()}, mask = {0b11, 0b11, 0b11, 0b11};
            var lake = mods.eln.oil.OilReservoirs.create(level, null, at.getX(), at.getZ(), 2, 2, floor, mask, 0);
            var pond = mods.eln.reservoir.ReservoirData.get(level).create(level, "oil-pond:test" + at.asLong(), mods.eln.oil.OilReservoirs.KIND,
                mods.eln.reservoir.ArrayBasin.TYPE, mods.eln.reservoir.ArrayBasin.spec(at.getX() + 4, at.getZ(), 2, 2, floor, new int[]{2, 2, 2, 2}),
                mods.eln.reservoir.ArrayBasin.area(floor, new int[]{2, 2, 2, 2})[0][0], mods.eln.reservoir.ArrayBasin.area(floor, new int[]{2, 2, 2, 2})[1], 0);
            var rec = mods.eln.oil.OilRecovery.get(level);
            try {
                long now = level.getGameTime();
                rec.seepTimeForTests(lake, now - 100 * 20);
                rec.seepTimeForTests(pond, now - 100 * 20);
                long got = rec.seep(level, lake);
                double want = mods.eln.oil.OilRecovery.gain(0, lake.capacity(), mods.eln.oil.OilRecovery.seepRate(), 100);
                ctx.check("oil: an empty lake left 100 s gains its seepage", Math.abs(lake.amount() - want) <= 1 && want > 0, lake.amount() + " vs " + want);
                rec.seepTimeForTests(lake, now - 100000000L);
                rec.seep(level, lake);
                ctx.check("oil: left for weeks, it is nearly full", lake.amount() >= 0.99 * lake.capacity() && lake.amount() <= lake.capacity(),
                    lake.amount() + " of " + lake.capacity());
                mods.eln.reservoir.Reservoirs.setAmount(level, lake, (long) (0.625 * lake.capacity()));
                double half = mods.eln.oil.OilRecovery.seepRate(lake) / mods.eln.oil.OilRecovery.seepRate();
                ctx.check("oil: at 62.5 % full it seeps half its most", Math.abs(half - 0.5) < 0.02, String.format("%.3f", half));
                ctx.check("oil: a surface pond doesn't refill", rec.seep(level, pond) == 0 && pond.amount() == 0
                    && !mods.eln.oil.OilRecovery.recovers(level, pond) && mods.eln.oil.OilRecovery.recovers(level, lake), pond.amount() + " mB");
            } finally {
                mods.eln.reservoir.ReservoirData.get(level).remove(lake);
                mods.eln.reservoir.ReservoirData.get(level).remove(pond);
            }
        }
    }
}
