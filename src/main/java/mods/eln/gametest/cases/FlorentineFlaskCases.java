package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.oil.FlorentineFlaskElement;
import mods.eln.oil.TankElement;
import mods.eln.sim.IProcess;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.SpeciesRegistry;
import net.minecraft.core.BlockPos;

import java.util.List;

import static mods.eln.gametest.cases.StillPotCases.sp;

/**
 * The Florentine Flask (Baughn 2026-12-17): its ports, its float valve and the wrench; fed oil and water at its top it
 * splits them, oil out of its right flank into one receiver, water out of its left into another, for gasoline, diesel and
 * heavy oil, fed oil alone, and with its water outlet unpiped (it warns); and behind a sparged still. The flask stands at
 * o on a stone, placed facing west (right = south, +z; left = north).
 */
public final class FlorentineFlaskCases {
    private FlorentineFlaskCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Body());
        for (Split.Row r : Split.Row.values()) cases.add(new Split(r));
        cases.add(new SpargedStill());
    }

    static FlorentineFlaskElement flask(TestContext ctx, BlockPos p) {
        ctx.level().setBlockAndUpdate(p.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        return (FlorentineFlaskElement) ctx.placeByPlayer(Ids.transparent("Florentine Flask"), p, 270f);
    }

    /** Its port labelled label (null: none). */
    static FluidDevice.FluidPort port(FlorentineFlaskElement f, String label) {
        for (var p : f.fluidPorts()) if (label.equals(p.label())) return p;
        return null;
    }

    /**
     * The flask's outlets from a flask at f (placed facing west): oil out of its right flank, east into receiver O at
     * f+(1,0,1) (facing east: its back flange, low); water out of its left, north into receiver W at f+(0,0,-2) (facing
     * north: its back flange, low); a breather over each. Returns {O, W} (W null with water false: its outlet unpiped).
     */
    static TankElement[] receivers(TestContext ctx, BlockPos f) {
        return receivers(ctx, f, true);
    }

    static TankElement[] receivers(TestContext ctx, BlockPos f, boolean water) {
        PipeCases.lay(ctx, f.offset(0, 0, 1), 1, 8, 12, 0, 8, 12, 8, 8, 4, 8, 16, 4, 8);
        TankElement o = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, f.offset(1, 0, 1), Direction.XP);
        PlumbingCases.Breather.stub(ctx, f.offset(1, 1, 1));
        if (!water) return new TankElement[]{o, null};
        PipeCases.lay(ctx, f.offset(0, 0, -1), 1, 8, 4, 16, 8, 4, 0);
        TankElement w = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, f.offset(0, 0, -2), Direction.ZN);
        PlumbingCases.Breather.stub(ctx, f.offset(0, 1, -2));
        return new TankElement[]{o, w};
    }

    /** Ports, and the float: shut with no water or with oil alone, open once water stands past its set height. */
    static final class Body implements TestCase {
        FlorentineFlaskElement f;

        public String id() {
            return "florentine_flask_body";
        }

        public void build(TestContext ctx) {
            f = flask(ctx, ctx.at(3, 2, 1));
        }

        public void measure(TestContext ctx) {
            ctx.check("flask: placed", f != null, "");
            if (f == null) return;
            var in = port(f, "Condensate inlet");
            var oil = port(f, "Oil outlet");
            var water = port(f, "Water outlet");
            ctx.check("flask: three ports", in != null && oil != null && water != null, "" + f.fluidPorts());
            if (in == null || oil == null || water == null) return;
            ctx.check("flask: condensate in on top", in.face() == 1 && in.node() == f.body, "face " + in.face());
            ctx.check("flask: oil out on its right (south), from the body at the weir",
                oil.face() == 3 && oil.node() == f.body && oil.draw() == FlorentineFlaskElement.WEIR, oil.face() + " " + oil.draw());
            ctx.check("flask: water out on its left (north), from the float valve's stub", water.face() == 2 && water.node() == f.drain, "" + water.face());
            ctx.check("flask: empty, its float is shut", f.floatOpen() == 0, "" + f.floatOpen());
            double kelvin = 293.15, full = f.body.volume;
            int gas = sp("gasoline");
            f.body.fill(0, mods.eln.sim.fluid.Water.P_ATM, kelvin);
            EaUnits.add(f.body, gas, 0.8 * full * 740, kelvin, false, false);
            f.body.update();
            ctx.check("flask: with oil alone, its float stays shut", f.floatOpen() == 0 && f.waterTop() == 0, f.floatOpen() + " " + EaUnits.composition(f.body));
            f.body.fill(0.7 * full * mods.eln.sim.fluid.Water.RHO_L, mods.eln.sim.fluid.Water.P_ATM, kelvin);
            ctx.check("flask: with water past its set height, its float opens", f.floatOpen() > 0.9, f.floatOpen() + " at " + f.waterTop());
            var obj = mods.eln.Eln.obj.getObj("florentineflask");
            ctx.check("flask: its model's parts (steel, flask glass, panes, liquid)", obj != null && obj.getPart("main") != null
                && obj.getPart("flask") != null && obj.getPart("panes") != null && obj.getPart("level") != null, "" + obj);
            ctx.check("flask: Jade shows the float", String.valueOf(f.getWaila()).contains("Float valve"), "" + f.getWaila());
            ctx.check("flask: its water outlet unpiped, it says so and shows the float shut",
                f.warning() == FlorentineFlaskElement.WARN_UNPIPED && f.floatShown() == 0 && f.fluidLinks().isEmpty(), f.warning() + " " + f.floatShown());
            mods.eln.fluid.FluidPlacement.turn(f);
            var turned = port(f, "Water outlet");
            ctx.check("flask: the wrench turns it, its ports with it", f.front == mods.eln.misc.Direction.XN.right() && turned != null && turned.face() == 4,
                f.front + " " + (turned == null ? "-" : "" + turned.face()));
        }
    }

    /**
     * Lashtear's case (Baughn 2026-12-17): a still sparged with steam to bring gasoline over leaves water in the product.
     * A pot of gasoline, heated and sparged from a Boiler at 3 bar, its coil's front low outlet down into an empty flask:
     * the gasoline leaves the flask nearly dry, the water nearly clean.
     */
    static final class SpargedStill extends StillPotCases.StillBox {
        StillPotCases.Still s;
        mods.eln.oil.BoilerElement boiler;
        TankElement[] recv;
        IProcess heat;

        public String id() {
            return "florentine_flask_sparged_still";
        }

        public int ticks() {
            return 2400;
        }

        public void build(TestContext ctx) {
            BlockPos o = ctx.at(3, 2, 4);
            s = new StillPotCases.Still(ctx, o, false, true);
            if (s.flask == null) throw new IllegalStateException("the Florentine Flask could not be placed");
            recv = receivers(ctx, o.offset(2, -1, 0));
            double bucket = EaUnits.KG_PER_MB_WATER * 1000 / mods.eln.sim.fluid.Water.RHO_L;
            StillPotCases.charge(s.pot, 340, 350, sp("gasoline"), 4 * bucket * 740);
            boiler = StillPotCases.steam(ctx, o);
            double T = mods.eln.sim.fluid.Water.tsat(3e5);
            boiler.vessel.fill(0.5 * mods.eln.oil.BoilerElement.RATED_KG, 3e5, T);
            boiler.thermal.Tc = T + 20 - mods.eln.sim.PhysicalConstant.Tref;
            Eln.simulator.addSlowProcess(heat = dt -> {
                boiler.thermal.moveEnergyTo(3000 * dt);
                s.pot.thermal.moveEnergyTo(1500 * dt);
            });
        }

        public void measure(TestContext ctx) {
            Eln.simulator.removeSlowProcess(heat);
            s.remove();
            int gas = sp("gasoline"), water = SpeciesRegistry.WATER;
            FluidNode o = recv[0].vessel, w = recv[1].vessel;
            double oilO = o.liquid(gas), waterO = o.liquid(water), oilW = w.liquid(gas), waterW = w.liquid(water);
            double waterInOil = waterO / Math.max(1e-12, oilO + waterO), oilInWater = oilW / Math.max(1e-12, oilW + waterW);
            ctx.line(String.format("flask sparged still: pot %.0f K; oil receiver %s (water %.2f %%); water receiver %s (oil %.2f %%); flask %s; coil %s",
                s.pot.vessel.T(), EaUnits.composition(o), 100 * waterInOil, EaUnits.composition(w), 100 * oilInWater, s.flask.getWaila(), s.coil.getWaila()));
            ctx.check("flask sparged still: everything fits", s.err.isEmpty(), s.err);
            ctx.check("flask sparged still: gasoline reaches the oil receiver", o.liquid(gas) > 0.1 * EaUnits.KG_PER_MB_WATER * 1000, o.liquid(gas) + " kg");
            ctx.check("flask sparged still: water reaches the water receiver", waterW > 0.1 * EaUnits.KG_PER_MB_WATER * 1000, waterW + " kg");
            ctx.check("flask sparged still: under 1 % water in the gasoline", waterInOil < 0.01, 100 * waterInOil + " %");
            ctx.check("flask sparged still: under 1 % oil in the water", oilInWater < 0.01, 100 * oilInWater + " %");
        }
    }

    /**
     * Fed at RATE kg/s, the row's share of it oil, straight into its body each tick (as condensate falling in), from
     * empty: the oil leaves by its right flank into receiver O, the water by its left into receiver W. Any oil lighter
     * than water, heavy oil (950 kg/m^3 against water's 958) too; fed oil alone, no oil leaves by the water outlet.
     * WATER_UNPIPED: no receiver W; the water rises to the weir, leaves with the oil, and it warns that the outlet is
     * unpiped.
     */
    static final class Split extends PlumbingCases.Big {
        enum Row {
            GASOLINE("gasoline", 0.4, true), DIESEL("diesel", 0.4, true), HEAVY_OIL("heavy_oil", 0.4, true),
            GASOLINE_ALONE("gasoline", 1, true), WATER_UNPIPED("gasoline", 0.4, false);

            final String oil;
            final double share;
            /** Is its water outlet piped to receiver W (unpiped, the water rises to the weir and it warns)? */
            final boolean waterPiped;

            Row(String oil, double share, boolean waterPiped) {
                this.oil = oil;
                this.share = share;
                this.waterPiped = waterPiped;
            }
        }

        /** The feed (kg/s: about 22 mB/s, twice a sensibly fired still's gasoline cut). */
        static final double RATE = 0.0015;
        final Row row;
        FlorentineFlaskElement f;
        TankElement recvO, recvW;
        IProcess feed;
        double fedOil, fedWater;

        Split(Row row) {
            this.row = row;
        }

        public String id() {
            return "florentine_flask_splits_" + row.name().toLowerCase();
        }

        @Override
        public int floorDepth() {
            return 3;
        }

        public int ticks() {
            return 2400;
        }

        public void build(TestContext ctx) {
            BlockPos o = ctx.at(2, 1, 3);
            f = flask(ctx, o);
            if (f == null) throw new IllegalStateException("the Florentine Flask could not be placed");
            TankElement[] r = receivers(ctx, o, row.waterPiped);
            recvO = r[0];
            recvW = r[1];
            int oil = sp(row.oil), water = SpeciesRegistry.WATER;
            Eln.simulator.addSlowProcess(feed = dt -> {
                FluidNode b = f.body;
                double T = b.T(), mo = RATE * row.share * dt, mw = RATE * (1 - row.share) * dt;
                EaUnits.add(b, oil, mo, T, false);
                EaUnits.add(b, water, mw, T, false);
                fedOil += mo;
                fedWater += mw;
            });
        }

        public void measure(TestContext ctx) {
            Eln.simulator.removeSlowProcess(feed);
            int oil = sp(row.oil), water = SpeciesRegistry.WATER;
            String name = "flask " + row.name().toLowerCase();
            if (!row.waterPiped) {
                double ow = recvO.vessel.liquid(water);
                ctx.line(String.format("flask splits, water unpiped: receiver O %s; flask %s, interface %.2f",
                    EaUnits.composition(recvO.vessel), EaUnits.composition(f.body), f.waterTop()));
                ctx.check(name + ": it warns that the water outlet is unpiped", f.warning() == FlorentineFlaskElement.WARN_UNPIPED, f.warning() + " at " + f.waterTop());
                ctx.check(name + ": the water leaves with the oil", ow > 0.1 * fedWater, ow + " of " + fedWater + " kg");
                return;
            }
            FluidNode o = recvO.vessel, w = recvW.vessel;
            double oo = o.liquid(oil), ow = o.liquid(water), wo = w.liquid(oil), ww = w.liquid(water);
            double waterInOil = ow / Math.max(1e-12, oo + ow), oilInWater = wo / Math.max(1e-12, ww + wo);
            ctx.line(String.format("flask splits %s: fed %.1f g oil, %.1f g water; receiver O %s (water %.2f %%), receiver W %s (oil %.2f %%); flask %s, interface %.2f, liquid top %.2f",
                row.oil, fedOil * 1000, fedWater * 1000, EaUnits.composition(o), 100 * waterInOil, EaUnits.composition(w), 100 * oilInWater,
                EaUnits.composition(f.body), f.waterTop(), f.liquidTop()));
            ctx.check(name + ": oil reaches the oil receiver", oo > 0.3 * fedOil, oo + " of " + fedOil + " kg");
            ctx.check(name + ": under 1 % oil in the water", oilInWater < 0.01, 100 * oilInWater + " %");
            if (row.share < 1) {
                ctx.check(name + ": water reaches the water receiver", ww > 0.3 * fedWater, ww + " of " + fedWater + " kg");
                ctx.check(name + ": under 1 % water in the oil", waterInOil < 0.01, 100 * waterInOil + " %");
                ctx.check(name + ": the interface holds near the float's set height",
                    Math.abs(f.waterTop() - FlorentineFlaskElement.FLOAT_SET) < FlorentineFlaskElement.FLOAT_BAND, "" + f.waterTop());
            } else ctx.check(name + ": nothing leaves by the water outlet", wo + ww < 1e-6, (wo + ww) + " kg");
        }
    }
}
