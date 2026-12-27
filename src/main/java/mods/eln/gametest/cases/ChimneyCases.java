package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.oil.ChimneyElement;
import mods.eln.oil.ChimneySectionBlock;
import mods.eln.oil.Oil;
import mods.eln.sim.IProcess;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.Water;
import mods.eln.transparentnode.FuelHeatFurnaceElement;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;

import java.util.List;

/** The Chimney (Baughn 2026-11-27, option C): stack draught by height and gas temperature, liquids kept, a furnace on it. */
public final class ChimneyCases {
    private ChimneyCases() {
    }

    public static final int BRICK = Ids.transparent("Brick Chimney"), STEEL = Ids.transparent("Steel Chimney");

    public static void addTo(List<TestCase> cases) {
        cases.add(new DraughtByHeight());
        cases.add(new Stacks());
        cases.add(new LiquidStays());
        cases.add(new OnAFurnace());
        cases.add(new BigFire());
    }

    /** A Brick Chimney with sections of its kind on it. */
    static ChimneyElement chimney(TestContext ctx, BlockPos p, int sections) {
        return chimney(ctx, p, BRICK, Oil.BRICK_CHIMNEY_SECTION.get(), sections);
    }

    static ChimneyElement chimney(TestContext ctx, BlockPos p, int kind, Block section, int sections) {
        var c = (ChimneyElement) ctx.placeTransparent(kind, p);
        c.front = Direction.XN;
        c.reconnect();
        for (int i = 1; i <= sections; i++) ctx.level().setBlockAndUpdate(p.above(i), section.defaultBlockState());
        return c;
    }

    abstract static class Tall implements TestCase {
        public int width() {
            return 11;
        }

        public int height() {
            return 18;
        }

        public int depth() {
            return 9;
        }

        public int floorDepth() {
            return 9;
        }

        IProcess clock;
        int tick;

        void watch(IProcess p) {
            mods.eln.Eln.simulator.addSlowProcess(clock = p);
        }

        void unwatch() {
            if (clock != null) mods.eln.Eln.simulator.removeSlowProcess(clock);
        }
    }

    /**
     * Hot air (600 K) put once in two chimneys, one block high and one with 7 sections on it (8 blocks): the draught is g H
     * (rho_air - rho_gas), far more in the tall one (the scan of its stack reads 8), which holds its vessel down at its pull;
     * ambient air in a third pulls nothing. (What
     * the pull does to a flue is chimney_on_a_furnace's.)
     */
    static final class DraughtByHeight extends Tall {
        ChimneyElement low, tall, cold;
        double dLow = Double.NaN, dTall = Double.NaN, dCold = Double.NaN, pTall = Double.NaN, outTall = Double.NaN, pLow30 = Double.POSITIVE_INFINITY;

        public String id() {
            return "chimney_draught_by_height";
        }

        public int ticks() {
            return 60;
        }

        public void build(TestContext ctx) {
            low = chimney(ctx, ctx.at(2, 1, 4), 0);
            tall = chimney(ctx, ctx.at(5, 1, 4), 7);
            cold = chimney(ctx, ctx.at(8, 1, 4), 3);
            watch(dt -> {
                tick++;
                for (var c : new ChimneyElement[]{low, tall})   // (hot gas once: its walls cool it over a minute or so)
                    if (c.vessel != null && tick == 2) c.vessel.fill(0, Water.P_ATM, 600);
                if (tick > 3 && tick <= 30) pLow30 = Math.min(pLow30, tall.pressure());
                if (tick == 30) {
                    dLow = low.draughtPa;
                    dTall = tall.draughtPa;
                    dCold = cold.draughtPa;
                    pTall = tall.pressure();
                    outTall = tall.outletPa;
                }
            });
        }

        public void measure(TestContext ctx) {
            unwatch();
            ctx.line("chimney draught: 1 block " + dLow + " Pa, 8 blocks " + dTall + " Pa, cold " + dCold + " Pa; tall vessel " + pTall + " Pa, outlet " + outTall);
            ctx.check("chimney: hot gas in a 1-block stack draws a little", dLow > 1 && dLow < 10, "" + dLow);
            ctx.check("chimney: its stack is the 8 blocks built", tall.height == 8, "" + tall.height);
            // (8 times the height, a little less than 8 times the pull: the gas in the taller one, drawn down further, has
            // cooled more by expanding and through its walls)
            ctx.check("chimney: 8 blocks draw far harder than one", dTall > 5 * dLow, dTall + " / " + dLow);
            ctx.check("chimney: air at the ambient pulls nothing", dCold < 0.5, "" + dCold);
            ctx.check("chimney: the tall stack holds its foot down at its pull", pTall < outTall + 10 && pTall < Water.P_ATM - 0.5 * dTall,
                pTall + " vs outlet " + outTall);
            ctx.check("chimney: air comes down it before its foot falls far under the pull", pLow30 > outTall - 40, pLow30 + " vs outlet " + outTall);
        }
    }

    /**
     * Each kind counts its own sections alone, and only the top one is crowned: a Steel Chimney with 3 steel sections and a
     * brick one on them is 4 high; plain bricks on a Brick Chimney make no stack; taking a section out of the middle
     * crowns the one under it and shortens the stack.
     */
    static final class Stacks extends Tall {
        ChimneyElement steel, bricks, cut, clicked;
        int cutBefore, cutAfter;
        String gap = "";

        public String id() {
            return "chimney_stacks";
        }

        public int ticks() {
            return 100;
        }

        public void build(TestContext ctx) {
            steel = chimney(ctx, ctx.at(2, 1, 4), STEEL, Oil.STEEL_CHIMNEY_SECTION.get(), 3);
            ctx.level().setBlockAndUpdate(ctx.at(2, 5, 4), Oil.BRICK_CHIMNEY_SECTION.get().defaultBlockState());
            bricks = chimney(ctx, ctx.at(5, 1, 4), BRICK, net.minecraft.world.level.block.Blocks.BRICKS, 3);
            cut = chimney(ctx, ctx.at(8, 1, 4), 5);
            clicked = chimney(ctx, ctx.at(5, 1, 7), STEEL, Oil.STEEL_CHIMNEY_SECTION.get(), 0);
            watch(dt -> {
                if (++tick == 30) {
                    cutBefore = cut.height;
                    ctx.level().removeBlock(ctx.at(8, 4, 4), false);
                } else if (tick == 60) {
                    cutAfter = cut.height;
                    gap = crowns(ctx, 8, 2, 6);
                    BlockPos under = ctx.at(8, 3, 4);
                    ctx.holding(new net.minecraft.world.item.ItemStack(Oil.BRICK_CHIMNEY_SECTION_ITEM.get()),
                        p -> ctx.useOn(p, under, net.minecraft.core.Direction.UP, TestContext.top(under)));
                    BlockPos foot = ctx.at(5, 1, 7);   // (a plain right-click, which the device sees first)
                    ctx.holding(new net.minecraft.world.item.ItemStack(Oil.STEEL_CHIMNEY_SECTION_ITEM.get()),
                        p -> ctx.rightClick(p, foot, net.minecraft.core.Direction.UP, TestContext.top(foot)));
                }
            });
        }

        String crowns(TestContext ctx, int x, int from, int to) {
            var s = new StringBuilder();
            for (int y = from; y <= to; y++) {
                var b = ctx.level().getBlockState(ctx.at(x, y, 4));
                s.append(!b.hasProperty(ChimneySectionBlock.CROWN) ? '.' : b.getValue(ChimneySectionBlock.CROWN) ? 'C' : 's');
            }
            return s.toString();
        }

        public void measure(TestContext ctx) {
            unwatch();
            ctx.check("chimney stacks: steel counts its 3 steel sections, not the brick one", steel.height == 4, "" + steel.height);
            ctx.check("chimney stacks: the top steel section and the brick one are crowned", crowns(ctx, 2, 2, 5).equals("ssCC"), crowns(ctx, 2, 2, 5));
            ctx.check("chimney stacks: plain bricks make no stack", bricks.height == 1, "" + bricks.height);
            ctx.check("chimney stacks: a section taken out shortens it", cutBefore == 6 && cutAfter == 3, cutBefore + " -> " + cutAfter);
            ctx.check("chimney stacks: the section under the gap is crowned", gap.equals("sC.sC"), gap);
            ctx.check("chimney stacks: a section put back by hand joins both ways", crowns(ctx, 8, 2, 6).equals("ssssC"), crowns(ctx, 8, 2, 6));
            ctx.check("chimney stacks: a plain click on a foot puts the first section on it", clicked.height == 2, "" + clicked.height);
            ctx.check("chimney stacks: and the stack is whole again", cut.height == 6, "" + cut.height);
        }
    }

    /** Diesel nearly filling a chimney, under 2 bar of air: no liquid goes up it, and the float holds the gas in too. */
    static final class LiquidStays extends Tall {
        ChimneyElement c;
        double kg0 = Double.NaN, kg1 = Double.NaN, vented = Double.NaN;

        public String id() {
            return "chimney_liquid_stays";
        }

        public void build(TestContext ctx) {
            c = chimney(ctx, ctx.at(4, 1, 4), 2);
            watch(dt -> {
                tick++;
                if (tick == 3 && c.vessel != null) {
                    int id = mods.eln.fluid.FluidSpecies.of(Oil.Cut.DIESEL.source.get()).id();
                    c.vessel.fill(0, 2e5, 293.15);
                    EaUnits.add(c.vessel, id, 0.985 * c.vessel.volume * 840, 293.15, false);
                    kg0 = c.vessel.liquid(id);
                }
                if (tick == 35 && c.vessel != null) {
                    int id = mods.eln.fluid.FluidSpecies.of(Oil.Cut.DIESEL.source.get()).id();
                    kg1 = c.vessel.liquid(id);
                    vented = c.ventKgS;
                }
            });
        }

        public void measure(TestContext ctx) {
            unwatch();
            ctx.line("chimney liquid: diesel " + kg0 + " -> " + kg1 + " kg, vented " + vented + " kg/s");
            ctx.check("chimney: no liquid goes up it", Math.abs(kg1 - kg0) < 1e-6 * Math.max(1, kg0), kg0 + " -> " + kg1);
            ctx.check("chimney: its float shut, nothing vents", vented < 1e-5, "" + vented);
        }
    }

    /**
     * A natural-draught Fuel Heat Furnace with a Chimney set straight on its flue: with 9 sections on it (10 blocks) the
     * furnace draws more air than with the chimney's own block alone, its flue held under the air's pressure.
     */
    static final class OnAFurnace extends Tall {
        FuelHeatFurnaceElement fLow, fTall, fOpen;
        ChimneyElement cLow, cTall;
        double airLow, airTall, airOpen, nLow, nTall, draught = Double.NaN, pLow, pTall;

        public String id() {
            return "chimney_on_a_furnace";
        }

        public int ticks() {
            return 260;
        }

        public void build(TestContext ctx) {
            fLow = CombustionCases.furnace(ctx, ctx.at(2, 1, 4), Direction.XN, Oil.Cut.DIESEL, 1500, true);
            fTall = CombustionCases.furnace(ctx, ctx.at(7, 1, 4), Direction.XN, Oil.Cut.DIESEL, 1500, true);
            cLow = chimney(ctx, ctx.at(2, 2, 4), 0);
            cTall = chimney(ctx, ctx.at(7, 2, 4), 9);
            fOpen = CombustionCases.furnace(ctx, ctx.at(5, 1, 7), Direction.XN, Oil.Cut.DIESEL, 1500, true);   // (its own open stack)
            watch(dt -> {
                tick++;
                if (tick > 150) {
                    airLow += fLow.getDraughtKgS();
                    airTall += fTall.getDraughtKgS();
                    airOpen += fOpen.getDraughtKgS();
                    pLow += fLow.getFlue().node.P();
                    pTall += fTall.getFlue().node.P();
                    nLow++;
                    nTall++;
                }
                if (tick == 240) draught = cTall.draughtPa;
            });
        }

        public void measure(TestContext ctx) {
            unwatch();
            double a = airLow / Math.max(1, nLow), b = airTall / Math.max(1, nTall), o = airOpen / Math.max(1, nLow);
            ctx.line("chimney on a furnace: draught air " + a + " kg/s (1 block) vs " + b + " kg/s (10 blocks), open stack " + o
                + ", stack draught " + draught + " Pa");
            ctx.check("chimney: one block of chimney chokes the fire no more than its own open stack", a > 0.9 * o, a + " vs " + o);
            ctx.check("chimney: the tall stack draws hot flue gas", draught > 20, "" + draught);
            double fl = pLow / Math.max(1, nLow), ft = pTall / Math.max(1, nTall);
            ctx.line("chimney on a furnace: firebox " + fl + " Pa (1 block) vs " + ft + " Pa (10 blocks)");
            ctx.check("chimney: the tall stack pulls the furnace's firebox lower", ft < fl - 0.3 * draught, fl + " vs " + ft);
            ctx.check("chimney: the furnace burns as well under it as under its own stack", b > 0.98 * o, b + " vs " + o);
            ctx.check("chimney: under 10 blocks it draws more air than under one", b > 1.05 * a, a + " vs " + b);
        }
    }

    /** The smoke of a Big burner's forced fire (15 g/s at 1100 K) up a 10-block stack: most of the draught is left at its foot. */
    static final class BigFire extends Tall {
        ChimneyElement c;
        double under, draught;
        int n;

        public String id() {
            return "chimney_big_fire";
        }

        public int ticks() {
            return 160;
        }

        public void build(TestContext ctx) {
            c = chimney(ctx, ctx.at(4, 1, 4), 9);
            int smoke = mods.eln.sim.fluid.SpeciesRegistry.get().id("eln:flue_gas");
            watch(dt -> {
                tick++;
                if (c.vessel == null) return;
                if (tick > 100) {
                    under += Water.P_ATM - c.pressure();
                    draught += c.draughtPa;
                    n++;
                }
                EaUnits.add(c.vessel, smoke, 0.015 * dt, 1100, true);
            });
        }

        public void measure(TestContext ctx) {
            unwatch();
            double u = under / Math.max(1, n), d = draught / Math.max(1, n);
            ctx.line("chimney big fire: draught " + d + " Pa, its foot " + u + " Pa under the air (" + n + " ticks)");
            ctx.check("chimney: hot smoke draws", d > 60, "" + d);
            ctx.check("chimney: a big fire's smoke leaves most of the draught at the foot", u > 0.6 * d, u + " of " + d);
        }
    }
}
