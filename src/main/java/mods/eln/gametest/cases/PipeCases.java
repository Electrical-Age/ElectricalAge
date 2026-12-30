package mods.eln.gametest.cases;

import mods.eln.node.voxel.PipeSpec;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.Laying;
import mods.eln.node.voxel.AdapterPart;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Pipes phase 3 (notes/pipes/DESIGN.md): voxel nodes holding pipe parts, coupled into fluid networks. */
public final class PipeCases {
    private PipeCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new BoilerPipeTurbine());
        cases.add(new HighQualityPlates());
        cases.add(new Sensors());
        cases.add(new DeviceGoneMidStep());
        cases.add(new JadeAimedPipe());
        cases.add(new BoilerBucket());
        cases.add(new BoilerFeed());
        cases.add(new BoilerPhase());
        cases.add(new PumpFeedsBoiler());
        cases.add(new PumpWaterAndSignal());
        cases.add(new PumpUnderBoiler());
        cases.add(new PumpDeadHeaded());
        cases.add(new GuideAdvancements());
        cases.add(new TwoPipesOneBlock());
        cases.add(new RoutedOverAWall());
        cases.add(new JoinMidRun());
        cases.add(new JoinClickOnBody());
        cases.add(new JoinRefusedLaysNothing());
        cases.add(new LayingAllOrNothing());
        cases.add(new KitStartsAnywhereAndCaps());
        cases.add(new KitLaysItsSpec());
        cases.add(new KitBranchesPipeToPipe());
        cases.add(new KitPreviewSaysWhatTheClickDoes());
        cases.add(new KitRefusesATakenPort());
        cases.add(new KitCrafting());
        cases.add(new ThrottleAndControlValves());
        cases.add(new Burst());
        cases.add(new BurstFoot());
        cases.add(new ValveRefitAndOneCable(false));
        cases.add(new ValveRefitAndOneCable(true));
        cases.add(new Valve());
        cases.add(new Adapter());
        cases.add(new AdapterOil());
        cases.add(new AdapterCostsPipe());
        cases.add(new SealedRunDrains());
        cases.add(new LeakFire(0));
        cases.add(new LeakFire(1));
        cases.add(new LeakFire(2));
        cases.add(new VentFireNeedsAFlow());
        cases.add(new JadeViscosity());
        cases.add(new ValveByPlayer());
        cases.add(new KitPickupMerges());
        cases.add(new PipeRoutePreview());
        cases.add(new OnSlabs());
        cases.add(new KitLengthNotDamage());
        cases.add(new LiquidStaysIncompressible());
        cases.add(new FlowSourceSurvivesRebuild());
        cases.add(new VoxelGallery());
    }

    /** Fill every pipe (and junction) in these blocks with steam at about 6 bar and 150 C. */
    static void steam(TestContext c, BlockPos... blocks) {
        for (BlockPos p : blocks)
            for (mods.eln.node.voxel.VoxelPart q : c.voxelByEntity(p).parts)
                if (q instanceof PipePart || q instanceof mods.eln.node.voxel.JunctionPart) {
                    // (a junction too: a cold fitting on a line of hot steam condenses it all, as cold iron would)
                    var f = q instanceof PipePart pipe ? pipe.fluid : ((mods.eln.node.voxel.JunctionPart) q).fluid;
                    f.fill(0, 1, 423.15);
                    mods.eln.sim.fluid.EaUnits.addWater(f, 6e5 * f.volume / (461.5 * 423.15), 423.15, true);
                    mods.eln.fluid.FluidWorld.changed(c.voxelByEntity(p));
                }
    }

    /** The walls of every pipe at p at T (K): a line that has been in service. */
    static void warm(TestContext ctx, BlockPos p, double T) {
        VoxelNode n = ctx.voxelByEntity(p);
        if (n != null) for (var part : n.parts) if (part instanceof PipePart pipe) pipe.wallTemp = T;
    }

    /** A pipe adapter used by a creative player on that face of the block at clicked (its stub's pipe is free in
     *  creative only: AdapterCostsPipe); the result. */
    static net.minecraft.world.InteractionResult placeAdapter(TestContext ctx, BlockPos clicked, net.minecraft.core.Direction face) {
        var p = ctx.player();
        return ctx.inGameMode(p, net.minecraft.world.level.GameType.CREATIVE, () -> {
            var item = new ItemStack(mods.eln.registry.ElnRegistry.PIPE_ADAPTER.get());
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(clicked), face, clicked, false);
            return item.useOn(new net.minecraft.world.item.context.UseOnContext(ctx.level(), p, net.minecraft.world.InteractionHand.MAIN_HAND, item, hit));
        });
    }

    static void lay(TestContext ctx, BlockPos p, int tier, int... pts) {
        lay(ctx, p, mods.eln.node.voxel.PipeSpec.ofTier(tier), pts);
    }

    static void lay(TestContext ctx, BlockPos p, mods.eln.node.voxel.PipeSpec spec, int... pts) {
        String err = Laying.place(ctx.level(), p, new PipePart(spec, pts), null);
        if (err != null) throw new IllegalStateException("pipe at " + p + ": " + err);
    }

    /**
     * Boiler and turbine side by side, an iron pipe from the boiler's top port up, across three blocks and down into the
     * turbine's inlet: the turbine runs off the boiler's steam (as the stacked plant, a little behind for the pipe).
     */
    /**
     * The feedwater flange on the boiler's right flank (Baughn: a water input): water under pressure in a pipe there
     * goes into a cold, empty boiler; a hot boiler's pressure doesn't push water back out into an empty feed pipe (the
     * check valve); a full boiler takes none (its feed float valve, Baughn 2026-11-04: it shouldn't overfill).
     */
    static final class BoilerFeed implements TestCase {
        mods.eln.oil.BoilerElement cold, hot, full;
        PipePart coldPipe, hotPipe, fullPipe;
        mods.eln.sim.IProcess fire;
        double m0;

        public String id() {
            return "boiler_feedwater_flange";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            cold = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 1, 1);
            hot = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 3, 1);
            full = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 5, 1);
            for (var b : new mods.eln.oil.BoilerElement[]{cold, hot, full}) {
                b.front = mods.eln.misc.Direction.XN;   // (its right: ZP, south)
                b.reconnect();
            }
            cold.fromTanks(0, 0);
            hot.fromTanks(4000, 0);
            full.fromTanks(mods.eln.oil.BoilerTanks.WATER_MB, 0);
            hot.thermal.Tc = 170;
            mods.eln.Eln.simulator.addSlowProcess(fire = t -> hot.thermal.moveEnergyTo(3000 * t));
            lay(ctx, ctx.at(1, 1, 2), 0, 8, 8, 0, 8, 8, 8);
            lay(ctx, ctx.at(3, 1, 2), 0, 8, 8, 0, 8, 8, 8);
            coldPipe = (PipePart) ctx.voxelByEntity(ctx.at(1, 1, 2)).parts.get(0);
            hotPipe = (PipePart) ctx.voxelByEntity(ctx.at(3, 1, 2)).parts.get(0);
            lay(ctx, ctx.at(5, 1, 2), 0, 8, 8, 0, 8, 8, 8);
            fullPipe = (PipePart) ctx.voxelByEntity(ctx.at(5, 1, 2)).parts.get(0);
            // the cold boiler's pipe: full of water at 10 bar (a feed pump's pressure)
            m0 = coldPipe.fluid.volume * mods.eln.sim.fluid.Water.RHO_L * 0.9;
            coldPipe.fluid.fill(m0, 10e5, mods.eln.sim.fluid.Water.T_AMBIENT);
            fullPipe.fluid.fill(m0, 10e5, mods.eln.sim.fluid.Water.T_AMBIENT);
        }

        public void measure(TestContext ctx) {
            mods.eln.Eln.simulator.removeSlowProcess(fire);
            cold.syncTanks();
            cold.showTanks();
            double back = hotPipe.fluid.mLiquid() / mods.eln.sim.fluid.EaUnits.KG_PER_MB_WATER;
            ctx.line("feed: cold " + cold.getWaila() + ", hot " + hot.getWaila() + String.format(", hot's pipe %.1f mB water, %.2f bar", back, hotPipe.fluid.P() / 1e5));
            ctx.check("feed: the pipe's water went into the cold boiler", cold.vessel.mLiquid() > 0.1 * m0
                && mods.eln.fluid.FluidWorld.networkOf(cold.vessel) == mods.eln.fluid.FluidWorld.networkOf(coldPipe.fluid), String.format("%.4f kg", cold.vessel.mLiquid()));
            ctx.check("feed: the hot boiler is under pressure", hot.vessel.P() > 1.5e5, String.format("%.2f bar", hot.vessel.P() / 1e5));
            ctx.check("feed: nothing came back out through the check valve", back < 1, String.format("%.1f mB", back));
            // (the pipe's run is lumped with the boiler's feed stub: the run holds its water)
            double run = mods.eln.fluid.FluidWorld.nodeFor(fullPipe.fluid).mLiquid();
            ctx.check("feed: a full boiler takes no more (its float valve)", full.fill() < 1.01 && run > 0.9 * m0,
                String.format("%.3f full, its feed run %.4f of %.4f kg", full.fill(), run, m0));
        }
    }

    /**
     * The level signal on the boiler's front, under its gauges (Baughn 2026-11-01: analog): the gauge glass's reading as
     * a share of the signal range, so 3/4 full reads 3/4 and a quarter a quarter; a signal can connect on the front,
     * heat only on the other faces. Its heating surface uncovers below WET_FILL: an eighth full passes about half the heat.
     */
    static final class BoilerPhase implements TestCase {
        mods.eln.oil.BoilerElement full, low, lower;

        public String id() {
            return "boiler_phase_signal";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            full = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 1, 1);
            low = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 3, 1);
            full.fromTanks(6000, 0);
            low.fromTanks(2000, 0);
            lower = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 5, 1);
            lower.fromTanks(1000, 0);
        }

        public void measure(TestContext ctx) {
            double uFull = full.phaseOut.getU(), uLow = low.phaseOut.getU();
            var front = full.front;
            ctx.check("level: 3/4 full reads 3/4 of the signal range", Math.abs(uFull - 0.75 * mods.eln.Eln.SVU) < 0.02 * mods.eln.Eln.SVU, String.format("%.2f V", uFull));
            ctx.check("level: 1/4 full reads 1/4", Math.abs(uLow - 0.25 * mods.eln.Eln.SVU) < 0.02 * mods.eln.Eln.SVU, String.format("%.2f V", uLow));
            ctx.check("level: a logic input still reads high above half, low below", uFull > 0.5 * mods.eln.Eln.SVU && uLow < 0.5 * mods.eln.Eln.SVU, "");
            ctx.check("heating surface: covered at a quarter and up, half uncovered at an eighth", full.heatingShare() > 0.995 && low.heatingShare() > 0.995
                && Math.abs(lower.heatingShare() - (mods.eln.oil.BoilerElement.DRY_SHARE + 0.5 * (1 - mods.eln.oil.BoilerElement.DRY_SHARE))) < 0.02,
                String.format("%.3f / %.3f / %.3f", full.heatingShare(), low.heatingShare(), lower.heatingShare()));
            ctx.check("phase: the front takes a signal, not heat; the back takes heat", full.getConnectionMask(front, mods.eln.misc.LRDU.Down) == mods.eln.node.NodeBase.maskElectricalOutputGate
                && full.getThermalLoad(front, mods.eln.misc.LRDU.Down) == null
                && full.getConnectionMask(front.back(), mods.eln.misc.LRDU.Down) == mods.eln.node.NodeBase.maskThermal, "");
        }
    }

    static mods.eln.oil.SubmersiblePumpElement pumpInWater(TestContext ctx, Wp10aCases.Layout l, int dx, int dz) {
        BlockPos p = ctx.at(dx, 1, dz);
        ctx.level().setBlock(p, net.minecraft.world.level.block.Blocks.WATER.defaultBlockState(), 2);
        var pump = (mods.eln.oil.SubmersiblePumpElement) l.device(8 + (81 << 6), dx, dz);
        pump.front = mods.eln.misc.Direction.XN;   // (signal on the west, power north and south)
        pump.reconnect();
        return pump;
    }

    /**
     * A 50V submersible pump (Baughn: a small waterlogged feed pump) standing in water, powered, piped from its top
     * flange up, over and down into a cold empty boiler's feedwater flange: it fills the boiler.
     */
    static final class PumpFeedsBoiler implements TestCase {
        mods.eln.oil.BoilerElement boiler;
        mods.eln.oil.SubmersiblePumpElement pump;

        public String id() {
            return "submersible_pump_feeds_a_boiler";
        }

        public int width() {
            return 5;
        }

        public int ticks() {
            return 1200;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            boiler = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 1, 1);
            boiler.front = mods.eln.misc.Direction.XN;   // (feed flange south)
            boiler.reconnect();
            boiler.fromTanks(0, 0);
            lay(ctx, ctx.at(2, 2, 2), 0, 8, 0, 8, 8, 8, 8, 0, 8, 8);    // up out of the pump, then west
            lay(ctx, ctx.at(1, 2, 2), 0, 16, 8, 8, 8, 8, 8, 8, 0, 8);   // east in, then down
            lay(ctx, ctx.at(1, 1, 2), 0, 8, 16, 8, 8, 8, 8, 8, 8, 0);   // down in, then north into the flange
            l.used.add(ctx.at(1, 1, 2));
            ctx.level().setBlockAndUpdate(ctx.at(3, 1, 2), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            pump = pumpInWater(ctx, l, 2, 2);
            l.feed(ctx.at(2, 1, 2), pump.front.left());
        }

        public void measure(TestContext ctx) {
            boiler.syncTanks();
            boiler.showTanks();
            ctx.line("pump: " + pump.getWaila() + ", boiler " + boiler.getWaila());
            ctx.check("pump: in water, running", pump.submerged && pump.speed == 1 && pump.motor.getP() > 50, pump.getWaila().toString());
            // (57 mB/s for a minute, less what the pipe run holds)
            ctx.check("pump: the boiler filled through its feed flange", boiler.tanks.water() > 1000, boiler.tanks.water() + " mB");
        }
    }

    /**
     * Dysnomiaw's rig: the pump under the pipe block that turns into the boiler's feed flange, the boiler one block
     * up and over (a single pipe block, in from below, out north). The riser's top port must spill once it is full: it
     * drew only gas, and the pump pushed it to 9 bar with the boiler dry.
     */
    static final class PumpUnderBoiler implements TestCase {
        mods.eln.oil.BoilerElement boiler;
        mods.eln.oil.SubmersiblePumpElement pump;
        PipePart pipe;

        public String id() {
            return "submersible_pump_under_a_boiler";
        }

        public int width() {
            return 5;
        }

        public int height() {
            return 7;
        }

        public int ticks() {
            return 1600;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            ctx.level().setBlockAndUpdate(ctx.at(2, 1, 1), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            boiler = (mods.eln.oil.BoilerElement) ctx.placeTransparent(8 + (82 << 6), ctx.at(2, 2, 1));
            boiler.front = mods.eln.misc.Direction.XN;   // (feed flange south)
            boiler.reconnect();
            boiler.fromTanks(0, 0);
            lay(ctx, ctx.at(2, 2, 2), 0, 8, 0, 8, 8, 8, 8, 8, 8, 0);   // up from the pump, then north into the flange
            pipe = (PipePart) ctx.voxelByEntity(ctx.at(2, 2, 2)).parts.get(0);
            pump = pumpInWater(ctx, l, 2, 2);
            pump.front = mods.eln.misc.Direction.ZP;   // (power on the flanks: east and west)
            pump.reconnect();
            l.feed(ctx.at(2, 1, 2), mods.eln.misc.Direction.XN);
        }

        public void measure(TestContext ctx) {
            boiler.syncTanks();
            boiler.showTanks();
            var net = mods.eln.fluid.FluidWorld.networkOf(boiler.vessel);
            ctx.line("pump under boiler: pump " + pump.getWaila() + ", boiler " + boiler.getWaila() + String.format(", pipe %.2f bar, feed %.2f bar, one network %s",
                pipe.fluid.P() / 1e5, boiler.feed.P() / 1e5, net != null && net == mods.eln.fluid.FluidWorld.networkOf(pipe.fluid)));
            ctx.check("pump under boiler: the boiler fills", boiler.tanks.water() > 200, boiler.tanks.water() + " mB");
        }
    }

    /** A pump with nowhere to push: its outlet rises to the shutoff pressure (3 bar) and no further, and the flow stops
     *  (the pump is a stamped edge with that head, Baughn: not water injected per tick). */
    static final class PumpDeadHeaded implements TestCase {
        mods.eln.oil.SubmersiblePumpElement pump;

        public String id() {
            return "submersible_pump_dead_headed";
        }

        public int width() {
            return 5;
        }

        public int ticks() {
            return 400;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            pump = pumpInWater(ctx, l, 2, 1);
            l.feed(ctx.at(2, 1, 1), pump.front.left());
        }

        public void measure(TestContext ctx) {
            double p = pump.outlet.P();
            ctx.check("pump dead-headed: its outlet stops at the shutoff pressure", p > 0.9 * ((mods.eln.oil.SubmersiblePumpDescriptor) pump.transparentNodeDescriptor).shutoffPa && p < 1.02 * ((mods.eln.oil.SubmersiblePumpDescriptor) pump.transparentNodeDescriptor).shutoffPa, String.format("%.3f bar, %s", p / 1e5, pump.getWaila()));
            ctx.check("pump dead-headed: no flow", pump.rate < 2, String.format("%.1f mB/s", pump.rate));
        }
    }

    /** Out of water a pump doesn't run; a signal on its front sets its speed (0 V: stopped, half: half power). */
    static final class PumpWaterAndSignal implements TestCase {
        mods.eln.oil.SubmersiblePumpElement dry, stopped, half;

        public String id() {
            return "submersible_pump_water_and_signal";
        }

        public int width() {
            return 10;
        }

        public int ticks() {
            return 100;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            dry = pumpInWater(ctx, l, 1, 1);
            stopped = pumpInWater(ctx, l, 4, 1);
            half = pumpInWater(ctx, l, 7, 1);
            // (the signals first: the power sources are then put where they don't touch them)
            signal(ctx, l, stopped, 0);
            signal(ctx, l, half, (float) (mods.eln.Eln.SVU / 2));
            for (var p : new mods.eln.oil.SubmersiblePumpElement[]{dry, stopped, half}) {
                l.feed(p.node.coordonate.pos(), p.front.left());
            }
            // the dry one: its water gone (as if drained)
            BlockPos d = dry.node.coordonate.pos();
            ctx.level().setBlock(d, ctx.level().getBlockState(d).setValue(mods.eln.node.transparent.TransparentNodeBlock.WATERLOGGED, false), 2);
        }

        static void signal(TestContext ctx, Wp10aCases.Layout l, mods.eln.oil.SubmersiblePumpElement p, float u) {
            BlockPos cp = p.node.coordonate.pos().west();
            var s = (mods.eln.sixnode.electricalsource.ElectricalSourceElement) l.six(Wp10bCases.SIGNAL_SOURCE, cp);
            ctx.setVolts(s, u);
        }

        public void measure(TestContext ctx) {
            ctx.line("pumps: dry " + dry.getWaila() + "; stopped " + stopped.getWaila() + "; half " + half.getWaila());
            ctx.check("pump: out of water it doesn't run", !dry.submerged && dry.outlet.mLiquid() == 0 && dry.motor.getP() < 1, dry.getWaila().toString());
            ctx.check("pump: a 0 V signal stops it", stopped.outlet.mLiquid() == 0 && stopped.motor.getP() < 1, stopped.getWaila().toString());
            ctx.check("pump: half the signal, half the power, and it pumps", Math.abs(half.speed - 0.5) < 0.05
                && Math.abs(half.motor.getP() - 50) < 10 && half.outlet.mLiquid() > 0, half.getWaila().toString());
        }
    }

    /** A water bucket fills a boiler by hand (Baughn: buckets work, pipes only automate it); the bucket comes back empty. */
    static final class BoilerBucket implements TestCase {
        int before, after;
        boolean took, emptied;

        public String id() {
            return "boiler_takes_a_bucket";
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            var boiler = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 1, 1);
            boiler.fromTanks(2000, 0);
            boiler.showTanks();
            var fp = ctx.player();
            fp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            fp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WATER_BUCKET));
            before = boiler.tanks.water();
            took = boiler.onBlockActivated(fp, mods.eln.misc.Direction.XP, 0.5f, 0.5f, 0.5f);
            after = boiler.tanks.water();
            emptied = fp.getMainHandItem().is(net.minecraft.world.item.Items.BUCKET);
            fp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        }

        public void measure(TestContext ctx) {
            ctx.check("boiler bucket: taken, 1000 mB more water", took && after - before == 1000, before + " -> " + after);
            ctx.check("boiler bucket: the bucket comes back empty", emptied, "");
        }
    }

    /**
     * Two pipes in one block, 5 bar in one and 2 in the other (Baughn 2026-10-28: Jade showed one of them, not the one
     * looked at): each part's Jade lines are its own run's.
     */
    static final class JadeAimedPipe implements TestCase {
        BlockPos b;

        public String id() {
            return "pipe_jade_shows_the_aimed_pipe";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext ctx) {
            b = ctx.at(1, 1, 1);
            lay(ctx, b, 0, 0, 4, 8, 16, 4, 8);
            lay(ctx, b, 0, 8, 12, 0, 8, 12, 16);
            var n = ctx.voxelByEntity(b);
            ((PipePart) n.parts.get(0)).fluid.fill(0, 5e5, 293.15);
            ((PipePart) n.parts.get(1)).fluid.fill(0, 2e5, 293.15);
            mods.eln.fluid.FluidWorld.changed(n);
        }

        public void measure(TestContext ctx) {
            var n = ctx.voxelByEntity(b);
            String a = String.valueOf(n.getWaila(false, 0).get("Pressure")), c = String.valueOf(n.getWaila(false, 1).get("Pressure"));
            ctx.line("jade aimed pipe: part 0 " + a + "; part 1 " + c);
            ctx.check("Jade on each of two pipes in a block shows that pipe's run", a.startsWith("5.0") && c.startsWith("2.0"), a + " / " + c);
            // the meters read the part clicked, too (they read the block's first)
            String m0 = n.multiMeterString(0), m1 = n.multiMeterString(1);
            ctx.check("the multimeter on each pipe reads that pipe's run", m0.startsWith("5.0") && m1.startsWith("2.0"), m0 + " / " + m1);
            var a0 = n.aimed(0.5, 4.5 / 16, 8.5 / 16);
            ctx.check("aimed: the crosshair on the low pipe is part 0", a0.part() == 0 && a0.element() < 0, "" + a0);
            // two cables in a block, one signal, one LV (not touching): each shows only its own
            var cb = ctx.at(1, 1, 0);
            Laying.place(ctx.level(), cb, new mods.eln.node.voxel.CablePart(0, 0, new int[]{0, 0, 3, 16, 0, 3}), null);
            Laying.place(ctx.level(), cb, new mods.eln.node.voxel.CablePart(1, 0, new int[]{0, 0, 12, 16, 0, 12}), null);
            var cn = ctx.voxelByEntity(cb);
            var w0 = cn.getWaila(false, 0);
            var w1 = cn.getWaila(false, 1);
            ctx.line("jade aimed cable: part 0 " + w0 + "; part 1 " + w1 + "; none " + cn.getWaila(false, -1));
            ctx.check("the multimeter on each cable reads that cable", !cn.multiMeterString(0).equals(cn.multiMeterString(1)), cn.multiMeterString(0) + " / " + cn.multiMeterString(1));
            ctx.check("Jade on each of two cables in a block shows only that cable", w0.size() == 2 && w1.size() == 2
                && w0.containsKey("Voltage") && w0.containsKey("Current") && !w0.containsKey("Cable")
                && w1.containsKey("Voltage") && w1.containsKey("Current") && !w1.containsKey("Cable")
                && cn.getWaila(false, -1).size() == 2, w0 + " / " + w1);
        }
    }

    /**
     * A device that takes another out of the fluid world during its step (a steam turbine's casing burst and its
     * explosion broke a neighbour: the lab server crashed on a ConcurrentModificationException in FluidWorld.process):
     * the step carries on, and the one taken out isn't stepped after it.
     */
    static final class DeviceGoneMidStep implements TestCase {
        final int[] stepped = new int[2];
        mods.eln.sim.fluid.FluidDevice a, b;
        boolean crashed;
        mods.eln.sim.IProcess guard;

        public String id() {
            return "fluid_device_gone_mid_step";
        }

        public int ticks() {
            return 20;
        }

        mods.eln.sim.fluid.FluidDevice device(int i, java.util.function.Supplier<mods.eln.sim.fluid.FluidDevice> other) {
            return new mods.eln.sim.fluid.FluidDevice() {
                public Object fluidLevel() {
                    return "test";
                }

                public java.util.List<FluidPort> fluidPorts() {
                    return java.util.List.of();
                }

                public void beforeFluidStep(double dt) {
                    stepped[i]++;
                    if (i == 0 && other.get() != null) {
                        mods.eln.fluid.FluidWorld.remove(other.get());   // (as an explosion breaking the neighbour would)
                        mods.eln.fluid.FluidWorld.remove(this);
                    }
                }

                public void afterFluidStep(double dt) {
                }
            };
        }

        public void build(TestContext ctx) {
            a = device(0, () -> b);
            b = device(1, () -> null);
            mods.eln.fluid.FluidWorld.add(a);
            mods.eln.fluid.FluidWorld.add(b);
        }

        public void measure(TestContext ctx) {
            mods.eln.fluid.FluidWorld.remove(a);
            mods.eln.fluid.FluidWorld.remove(b);
            ctx.check("fluid world: a device taken out mid-step doesn't crash the step, and isn't stepped after",
                stepped[0] == 1 && stepped[1] == 0, stepped[0] + " / " + stepped[1]);
        }
    }

    /**
     * Pipe sensors (Baughn 2026-10-27): a run of three blocks holding hot steam, a pressure sensor on the first block and a
     * temperature sensor on the last, each with a signal cable in its block; a second sensor in a block is refused. Their signals are the reading over full scale (25 bar, 200 C), and an
     * empty-hand right-click steps the full scale.
     */
    static final class Sensors implements TestCase {
        BlockPos a, b, c;
        String errP, errT, second;

        public String id() {
            return "pipe_pressure_and_temperature_sensors";
        }

        public int width() {
            return 5;
        }

        public int ticks() {
            return 100;
        }

        static mods.eln.node.voxel.PipeSensorPart sensor(TestContext ctx, BlockPos p, int sensing) {
            for (VoxelPart q : ctx.voxelByEntity(p).parts) if (q instanceof mods.eln.node.voxel.PipeSensorPart s && s.sensing == sensing) return s;   // (the first of its kind)
            return null;
        }

        public void build(TestContext ctx) {
            a = ctx.at(1, 1, 1);
            b = ctx.at(2, 1, 1);
            c = ctx.at(3, 1, 1);
            for (BlockPos p : new BlockPos[]{a, b, c}) lay(ctx, p, 0, 0, 8, 8, 16, 8, 8);
            errP = ctx.voxelByEntity(a).addSensorNearForTests(0.5, 0.5, 0.5, mods.eln.node.voxel.PipeSensorPart.PRESSURE);
            errT = ctx.voxelByEntity(c).addSensorNearForTests(0.5, 0.5, 0.5, mods.eln.node.voxel.PipeSensorPart.TEMPERATURE);
            // (a second sensor in the block, as the item fits one now: with its pin, off the old floor cable)
            second = ctx.voxelByEntity(a).addSensorAimed(null, net.minecraft.world.phys.Vec3.atLowerCornerOf(a).add(0.25, 0.5, 0.5),
                mods.eln.node.voxel.PipeSensorPart.TEMPERATURE);
            // a signal cable along the floor of each block: the sensor's output joins it
            for (BlockPos p : new BlockPos[]{a, c}) {
                String ce = Laying.place(ctx.level(), p, new mods.eln.node.voxel.CablePart(0, 0, new int[]{0, 0, 3, 16, 0, 3}), null);
                if (ce != null) errP = "cable: " + ce;
            }
            steam(ctx, a, b, c);
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe sensors fit on a straight pipe", errP == null && errT == null, errP + " / " + errT);
            if (errP != null || errT != null) return;
            ctx.check("a second sensor in a block fits (several to a block since plan #653 step 2)", second == null, "" + second);
            var ps = sensor(ctx, a, mods.eln.node.voxel.PipeSensorPart.PRESSURE);
            var ts = sensor(ctx, c, mods.eln.node.voxel.PipeSensorPart.TEMPERATURE);
            var n = mods.eln.fluid.FluidWorld.nodeFor(((PipePart) ctx.voxelByEntity(b).parts.get(0)).fluid);
            ctx.line(String.format("pipe sensors: run %.2f bar %.0f C; pressure sensor %.2f bar -> %.2f V; temperature sensor %.0f C -> %.2f V; %s",
                n.P() / 1e5, n.T() - 273.15, ps.reading, ps.out.getU(), ts.reading, ts.out.getU(), ctx.voxelByEntity(a).getWaila(false)));
            ctx.check("pressure sensor reads the run (absolute)", Math.abs(ps.reading - n.P() / 1e5) < 0.05 && ps.reading > 2, String.format("%.2f", ps.reading));
            ctx.check("pressure sensor: its signal is the reading over 25 bar", Math.abs(ps.out.getU() - ps.reading / 25 * mods.eln.Eln.SVU) < 0.01 * mods.eln.Eln.SVU, String.format("%.2f V", ps.out.getU()));
            ctx.check("temperature sensor reads the run", Math.abs(ts.reading - (n.T() - 273.15)) < 1 && ts.reading > 50, String.format("%.0f", ts.reading));
            ctx.check("temperature sensor: its signal is the reading over 200 C (SVU over it)", Math.abs(ts.out.getU() - Math.min(1, ts.reading / 200) * mods.eln.Eln.SVU) < 0.01 * mods.eln.Eln.SVU, String.format("%.2f V", ts.out.getU()));
            // a cable kit clicked on the sensor (fitted before the pins: pinless) ends where its pin will be, its head
            // turned down to the floor (plan #653: the click gives it its pin); a kit that isn't a signal kit, on the floor
            // under it as before (AdventurAgent: "not a place for a cable")
            int[] db = ps.boxes().get(0);
            var dial = new net.minecraft.world.phys.Vec3(a.getX() + (db[0] + db[3]) / 32.0, a.getY() + (db[1] + db[4]) / 32.0, a.getZ() + (db[2] + db[5]) / 32.0);
            var end = mods.eln.node.voxel.CablePlacer.endAtForTests(ctx.level(), a, net.minecraft.core.Direction.UP, dial, true, new long[1][]);
            ctx.check("a signal kit aimed at an old pipe sensor ends where its pin will be (down)", !ps.pin && end != null && end.y() == a.getY() * 16L + 2 && end.dir() == 0, "" + end);
            var lvEnd = mods.eln.node.voxel.CablePlacer.endAtForTests(ctx.level(), a, net.minecraft.core.Direction.UP, dial, true, new long[1][],
                mods.eln.node.voxel.CablePart.tierOf("Low Voltage Cable"));
            ctx.check("another kit aimed at an old pipe sensor ends on the floor under it", lvEnd != null && lvEnd.y() == a.getY() * 16L && lvEnd.attach() == 0, "" + lvEnd);
            double before = ps.scale;
            var player = ctx.player();
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);   // (the shared fake player: an empty hand steps it)
            int idx = ctx.voxelByEntity(a).parts.indexOf(ps);
            int[] bx = ps.boxes().get(0);
            ctx.voxelByEntity(a).onBlockActivated(player, mods.eln.misc.Direction.YP, (bx[0] + bx[3]) / 32f, (bx[1] + bx[4]) / 32f, (bx[2] + bx[5]) / 32f);
            ctx.check("a right-click steps the full scale (25 -> 50 bar)", before == 25 && ps.scale == 50, ps.scale + " (part " + idx + ")");
        }
    }

    /**
     * EA's recipes take plates by eln:high_quality_plates/<metal> (Baughn 2026-10-27: hammered plates don't fit; a tag so
     * a modpack can add some): EA's plates are in it, the casing recipe takes it, an iron ingot isn't a plate, and pipe kits
     * are made of what the tag holds.
     */
    static final class HighQualityPlates implements TestCase {
        public String id() {
            return "recipes_take_high_quality_plates";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var iron = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse("eln:iron_plate")));
            ctx.check("plates: EA's iron plate is a high-quality iron plate", iron.is(mods.eln.misc.OreDictTags.highQualityPlates("iron")), "");
            ItemStack[] grid = new ItemStack[9];
            java.util.Arrays.fill(grid, iron.copy());
            grid[4] = ItemStack.EMPTY;
            var casing = KitCrafting.craft(ctx, 3, 3, grid);
            ctx.line("plates: a ring of 8 EA iron plates makes " + casing);
            ctx.check("plates: a recipe that takes the tag accepts EA's plates", !casing.isEmpty(), "" + casing);
            var level = ctx.level();
            var recipe = level.getServer().getRecipeManager().byKey(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,
                net.minecraft.resources.Identifier.parse("eln:casing")));
            ctx.check("plates: the casing recipe exists", recipe.isPresent(), "");
            ctx.check("plates: pipe kits take what the tag holds", mods.eln.node.voxel.PipeKitRecipes.plateTier(iron) == 0
                && mods.eln.node.voxel.PipeKitRecipes.plateTier(new ItemStack(net.minecraft.world.item.Items.IRON_INGOT)) == -1, "");
        }
    }

    /** The guide advancements (Baughn's hints) all load, under the rubber root. */
    static final class GuideAdvancements implements TestCase {
        public String id() {
            return "guide_advancements_load";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var adv = ctx.level().getServer().getAdvancements();
            String[] keys = {"root", "copper_cable", "heat_furnace", "boiler", "safety_valve", "steam_turbine", "big_iron", "machine_block",
                "macerator", "electrical_furnace", "auto_miner", "cable_kit", "chisel", "lead", "battery", "solar", "multimeter", "converter",
                "fuse", "lamp", "quad_bike"};
            java.util.List<String> missing = new java.util.ArrayList<>();
            for (String k : keys)
                if (adv.get(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "guide/" + k)) == null) missing.add(k);
            ctx.check("guide advancements: all " + keys.length + " load", missing.isEmpty(), missing.toString());
            var root = adv.get(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "guide/copper_cable"));
            ctx.check("guide advancements: under the rubber root", root != null && root.value().parent().map(Object::toString).orElse("").equals("eln:guide/root"),
                root == null ? "-" : String.valueOf(root.value().parent()));
        }
    }

    static final class BoilerPipeTurbine implements TestCase {
        mods.eln.oil.BoilerElement boiler;
        mods.eln.oil.SteamGeneratorElement turbine;
        mods.eln.oil.ElectricHeaterElement load;
        mods.eln.sim.IProcess fire;
        BlockPos first;

        public String id() {
            return "pipe_boiler_to_turbine";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 1600;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            boiler = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 1, 1);
            turbine = (mods.eln.oil.SteamGeneratorElement) l.device(12 + (82 << 6), 4, 1);
            load = (mods.eln.oil.ElectricHeaterElement) l.device(0 + (82 << 6), 5, 1);
            turbine.front = mods.eln.misc.Direction.XN;
            turbine.reconnect();
            load.front = mods.eln.misc.Direction.ZN;
            load.reconnect();
            boiler.thermal.Tc = 99 - (mods.eln.sim.PhysicalConstant.Tref - mods.eln.sim.PhysicalConstant.TCelsius);
            boiler.fromTanks(8000, 0);
            boiler.showTanks();
            first = ctx.at(1, 2, 1);
            lay(ctx, first, 0, 8, 0, 8, 8, 8, 8, 16, 8, 8);           // up out of the boiler, then east
            lay(ctx, ctx.at(2, 2, 1), 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, ctx.at(3, 2, 1), 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, ctx.at(4, 2, 1), 0, 0, 8, 8, 8, 8, 8, 8, 0, 8);   // east in, then down into the turbine
            mods.eln.Eln.simulator.addSlowProcess(fire = t -> boiler.thermal.moveEnergyTo(9600 * t));
        }

        public void measure(TestContext ctx) {
            mods.eln.Eln.simulator.removeSlowProcess(fire);
            double p = turbine.source.getEffectiveP();
            VoxelNode n = ctx.voxelByEntity(first);
            var net = mods.eln.fluid.FluidWorld.networkOf(boiler.vessel);
            ctx.line("pipe: boiler " + boiler.getWaila() + ", turbine " + turbine.getWaila() + ", network " + (net == null ? 0 : net.nodes.size()) + " nodes");
            // (the 4 pipe blocks are one run: one lumped node; with the boiler, its feed inlet and the turbine's inlet: 4
            // nodes; the turbine's nozzle joins its exhaust, which vents to the air: 6)
            ctx.check("pipe: boiler, the pipe run and turbine are one network", net != null && n != null && net == mods.eln.fluid.FluidWorld.networkOf(turbine.inlet)
                && net == mods.eln.fluid.FluidWorld.networkOf(((PipePart) n.parts.get(0)).fluid) && net.nodes.size() == 6, net == null ? "none" : net.nodes.size() + " nodes");
            ctx.check("pipe: the turbine runs off the piped steam", p > 500 && p <= 1050, String.format("%.0f W", p));
            ctx.check("pipe: steam is in the pipe", n != null && ((PipePart) n.parts.get(0)).fluid.mVapour() > 0, "");
        }
    }

    /**
     * The router: boiler and turbine with a stone wall between them; a route from the boiler's top port to the
     * turbine's inlet finds its way over the wall and is laid; the turbine runs.
     */
    static final class RoutedOverAWall implements TestCase {
        mods.eln.oil.BoilerElement boiler;
        mods.eln.oil.SteamGeneratorElement turbine;
        mods.eln.sim.IProcess fire;
        String err;
        int length;

        public String id() {
            return "pipe_routed_over_a_wall";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 1600;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            boiler = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 1, 1);
            turbine = (mods.eln.oil.SteamGeneratorElement) l.device(12 + (82 << 6), 4, 1);
            var load = (mods.eln.oil.ElectricHeaterElement) l.device(0 + (82 << 6), 5, 1);
            turbine.front = mods.eln.misc.Direction.XN;
            turbine.reconnect();
            load.front = mods.eln.misc.Direction.ZN;
            load.reconnect();
            for (int y = 1; y <= 2; y++) for (int z = 0; z <= 2; z++) ctx.level().setBlock(ctx.at(2, y, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            boiler.thermal.Tc = 99 - (mods.eln.sim.PhysicalConstant.Tref - mods.eln.sim.PhysicalConstant.TCelsius);
            boiler.fromTanks(8000, 0);
            boiler.showTanks();
            var level = ctx.level();
            var a = mods.eln.node.voxel.PipePlacer.portAtForTests(level, ctx.at(1, 1, 1), net.minecraft.core.Direction.UP);
            var b = mods.eln.node.voxel.PipePlacer.portAtForTests(level, ctx.at(4, 1, 1), net.minecraft.core.Direction.UP);
            if (a == null || b == null) {
                err = "ports not found: " + a + " " + b;
                return;
            }
            var r = mods.eln.node.voxel.PipeRouter.route(mods.eln.node.voxel.RouteView.obstacles(level), 4, a, List.of(), b);
            if (r.error != null) {
                err = r.error;
                return;
            }
            length = r.length();
            err = mods.eln.node.voxel.PipePlacer.lay(level, 0, r.points, null);
            mods.eln.Eln.simulator.addSlowProcess(fire = t -> boiler.thermal.moveEnergyTo(9600 * t));
        }

        public void measure(TestContext ctx) {
            if (fire != null) mods.eln.Eln.simulator.removeSlowProcess(fire);
            double p = turbine.source.getEffectiveP();
            ctx.line("pipe: routed " + length / 16.0 + " blocks; boiler " + boiler.getWaila() + ", turbine " + turbine.getWaila());
            ctx.check("pipe: a route over the wall is found and laid", err == null, "" + err);
            ctx.check("pipe: it goes over the wall (longer than straight across)", length > 3 * 16, length + " voxels");
            ctx.check("pipe: the turbine runs off the routed pipe", p > 400 && p <= 1050, String.format("%.0f W", p));
        }
    }

    /**
     * Joining a run mid-way (Baughn): a straight run lies across the turbine's top (into its inlet from above, through
     * a pipe that then turns along x); a route from the boiler's top port joins that run in the middle of a block. The
     * run is cut there into two pieces, the three meet in a junction, and boiler, run and turbine are one network.
     */
    static final class JoinMidRun implements TestCase {
        mods.eln.oil.BoilerElement boiler;
        mods.eln.oil.SteamGeneratorElement turbine;
        String err;
        BlockPos joinBlock;
        int partsAtJoin;

        public String id() {
            return "pipe_join_mid_run";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 40;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            boiler = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 1, 1);
            turbine = (mods.eln.oil.SteamGeneratorElement) l.device(12 + (82 << 6), 5, 1);
            // the run: down into the turbine at x 5, coming along x from x 3 (open end inside block 3)
            lay(ctx, ctx.at(5, 2, 1), 0, 0, 8, 8, 8, 8, 8, 8, 0, 8);
            lay(ctx, ctx.at(4, 2, 1), 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, ctx.at(3, 2, 1), 0, 4, 8, 8, 16, 8, 8);
            joinBlock = ctx.at(4, 2, 1);
            var level = ctx.level();
            var a = mods.eln.node.voxel.PipePlacer.portAtForTests(level, ctx.at(1, 1, 1), net.minecraft.core.Direction.UP);
            long[] join = {joinBlock.getX() * 16L + 8, joinBlock.getY() * 16L + 8, joinBlock.getZ() * 16L + 8};
            err = mods.eln.node.voxel.PipePlacer.routeAndJoinForTests(level, 0, a, join);
            VoxelNode n = ctx.voxelByEntity(joinBlock);
            partsAtJoin = n == null ? 0 : (int) n.parts.stream().filter(q -> q instanceof mods.eln.node.voxel.PipePart).count();
            junction = n != null && n.parts.stream().anyMatch(q -> q instanceof mods.eln.node.voxel.JunctionPart);
            if (n != null)
                for (var q : n.parts) if (q instanceof mods.eln.node.voxel.PipePart pp) runs.add(pp);
        }

        boolean junction;
        final java.util.List<mods.eln.node.voxel.PipePart> runs = new java.util.ArrayList<>();

        public void measure(TestContext ctx) {
            var net = mods.eln.fluid.FluidWorld.networkOf(boiler.vessel);
            ctx.check("pipe: the route joins the run", err == null, "" + err);
            ctx.check("pipe: the run is cut in two at the junction, plus the new pipe: 3 pieces", partsAtJoin == 3, partsAtJoin + " pieces");
            ctx.check("pipe: a junction fitting sits where they meet", junction, "");
            // (Baughn 2026-11-11, LabAgent: each branch its own run through the junction's node, not one lump for the tree)
            java.util.Set<Object> lumps = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (var pp : runs) lumps.add(mods.eln.fluid.FluidWorld.nodeFor(pp.fluid));
            ctx.check("pipe: the three arms are three runs (not lumped through the junction)", lumps.size() == 3, lumps.size() + " runs");
            ctx.check("pipe: boiler, run and turbine are one network", net != null && net == mods.eln.fluid.FluidWorld.networkOf(turbine.inlet), "");
        }
    }

    /** A click on the top of a horizontal through-run's body is a join point, not the run's end port on a side face (that
     *  end already couples to the next block; the device fallback for tank shells took it). */
    static final class JoinClickOnBody implements TestCase {
        boolean portNull, joinFound;

        public String id() {
            return "pipe_join_click_on_body";
        }

        public int width() {
            return 5;
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext ctx) {
            lay(ctx, ctx.at(1, 1, 1), 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, ctx.at(2, 1, 1), 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, ctx.at(3, 1, 1), 0, 0, 8, 8, 16, 8, 8);
            BlockPos b = ctx.at(2, 1, 1);
            var hit = new net.minecraft.world.phys.Vec3(b.getX() + 0.5, b.getY() + 9.0 / 16, b.getZ() + 0.5);   // (top of the pipe)
            portNull = mods.eln.node.voxel.PipePlacer.portAtForTests(ctx.level(), b, net.minecraft.core.Direction.UP, hit) == null;
            joinFound = mods.eln.node.voxel.PipePlacer.joinPointForTests(ctx.level(), b, hit) != null;
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe: a click on a through-run's body isn't taken as its end port", portNull, "");
            ctx.check("pipe: it is a join point", joinFound, "");
        }
    }

    /** A join the junction refuses (a valve sits at the point) lays none of the route: before, the other blocks were laid
     *  and the kit not charged (free pipe); and a third pipe at a valve uncoupled all three. */
    static final class JoinRefusedLaysNothing implements TestCase {
        String err, valveErr;
        int before, after;

        public String id() {
            return "pipe_join_refused_lays_nothing";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 2;
        }

        static int pieces(TestContext ctx, int w) {
            int n = 0;
            for (int x = 0; x < w; x++)
                for (int y = 0; y < 4; y++)
                    for (int z = 0; z < w; z++) {
                        VoxelNode v = ctx.voxelByEntity(ctx.at(x, y, z));
                        if (v != null) n += v.parts.size();
                    }
            return n;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            l.device(8 + (82 << 6), 1, 1);   // (a boiler to start from)
            lay(ctx, ctx.at(5, 2, 1), 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, ctx.at(4, 2, 1), 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, ctx.at(3, 2, 1), 0, 4, 8, 8, 16, 8, 8);
            BlockPos jb = ctx.at(4, 2, 1);
            VoxelNode n = ctx.voxelByEntity(jb);
            valveErr = n == null ? "no node" : n.addValve(8, 8, 8);
            before = pieces(ctx, width());
            var a = mods.eln.node.voxel.PipePlacer.portAtForTests(ctx.level(), ctx.at(1, 1, 1), net.minecraft.core.Direction.UP);
            long[] join = {jb.getX() * 16L + 8, jb.getY() * 16L + 8, jb.getZ() * 16L + 8};
            err = mods.eln.node.voxel.PipePlacer.routeAndJoinForTests(ctx.level(), 0, a, join);
            after = pieces(ctx, width());
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe: the valve went on", valveErr == null, "" + valveErr);
            ctx.check("pipe: a join at the valve's point is refused", err != null, "joined");
            ctx.check("pipe: nothing of the route was laid", before == after, before + " parts before, " + after + " after");
        }
    }

    /** Laying is all or nothing (routing phase 1): a route whose last piece fails to place leaves none of it laid (new
     *  blocks gone, a top slab it went under a slab again, an old pipe block as it was), and a route crossing itself
     *  in a block is refused before anything is laid. */
    static final class LayingAllOrNothing implements TestCase {
        String err, crossErr;
        int partsBefore, partsAfter;
        boolean airAgain, stairAgain;

        public String id() {
            return "pipe_laying_all_or_nothing";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext ctx) {
            // an old pipe across block 1; the new route runs through blocks 1..5 under it, a top slab in block 3
            lay(ctx, ctx.at(1, 1, 1), 0, 8, 12, 0, 8, 12, 16);
            ctx.level().setBlock(ctx.at(3, 1, 1), net.minecraft.world.level.block.Blocks.OAK_SLAB.defaultBlockState()
                .setValue(net.minecraft.world.level.block.SlabBlock.TYPE, net.minecraft.world.level.block.state.properties.SlabType.TOP), 3);
            VoxelNode old = ctx.voxelByEntity(ctx.at(1, 1, 1));
            partsBefore = old == null ? -1 : old.parts.size();
            BlockPos o = ctx.at(0, 0, 0);
            long y = o.getY() * 16L + 16 + 4, z = o.getZ() * 16L + 16 + 12;
            java.util.List<long[]> pts = java.util.List.of(new long[]{o.getX() * 16L + 16 + 4, y, z}, new long[]{o.getX() * 16L + 5 * 16 + 12, y, z});
            err = mods.eln.node.voxel.PipePlacer.layFailingForTests(ctx.level(), 0, pts, -1);
            VoxelNode after = ctx.voxelByEntity(ctx.at(1, 1, 1));
            partsAfter = after == null ? -1 : after.parts.size();
            airAgain = ctx.level().getBlockState(ctx.at(2, 1, 1)).isAir() && ctx.level().getBlockState(ctx.at(4, 1, 1)).isAir();
            stairAgain = ctx.level().getBlockState(ctx.at(3, 1, 1)).getBlock() == net.minecraft.world.level.block.Blocks.OAK_SLAB;
            crossErr = mods.eln.node.voxel.PipePlacer.checkTwoForTests(ctx.level(), ctx.at(5, 2, 1), 0, new int[]{0, 8, 8, 16, 8, 8}, new int[]{8, 0, 8, 8, 16, 8});
        }

        public void measure(TestContext ctx) {
            ctx.check("laying: everything but the last piece was placed, then the forced failure", "forced".equals(err), "" + err);
            ctx.check("laying: the old pipe block keeps just its own pipe", partsAfter == partsBefore, partsBefore + " parts before, " + partsAfter + " after");
            ctx.check("laying: new blocks are air again", airAgain, "");
            ctx.check("laying: the top slab is a slab again", stairAgain, "" + ctx.level().getBlockState(ctx.at(3, 1, 1)));
            ctx.check("laying: a route crossing itself in a block is refused", crossErr != null && crossErr.contains("crosses itself"), "" + crossErr);
        }
    }

    /** The pipe kit as the cable kit (Baughn 2026-11-11): a route starts on a plain floor; the start spot clicked again
     *  is refused as a waypoint (the cable kit's rule); a waypoint further along, the same spot clicked again ends it
     *  capped there; it lies low along the floor, and the kit pays its length. */
    static final class KitStartsAnywhereAndCaps implements TestCase {
        boolean started, waypoint, finished, startRefused;
        String startSpot = "";
        int blocks, lowest = 99, kitBefore, kitAfter;
        boolean validStarts = true;
        String bad = "";

        public String id() {
            return "pipe_kit_starts_anywhere_and_caps";
        }

        public int width() {
            return 8;
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext ctx) {
            var p = ctx.player();
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            ItemStack kit = PipeKitItem.kitVoxels(0, 16 * 16);
            kitBefore = PipeKitItem.voxelsOf(kit);
            BlockPos a = ctx.at(1, 0, 1), b = ctx.at(5, 0, 1);
            var up = net.minecraft.core.Direction.UP;
            started = ctx.kitClick(p, kit, a, up, TestContext.top(a));
            boolean handled = ctx.kitClick(p, kit, a, up, TestContext.top(a));
            int wps = mods.eln.node.voxel.RoutePlacer.waypoints(p.getUUID());
            boolean on = mods.eln.node.voxel.PipePlacer.active(p.getUUID());
            startRefused = handled && wps == 0 && on;
            startSpot = "handled " + handled + ", waypoints " + wps + ", route on " + on;
            waypoint = ctx.kitClick(p, kit, b, up, TestContext.top(b));
            finished = ctx.kitClick(p, kit, b, up, TestContext.top(b));
            kitAfter = PipeKitItem.voxelsOf(kit);
            for (int x = 0; x < width(); x++) {
                VoxelNode n = ctx.voxelByEntity(ctx.at(x, 1, 1));
                if (n == null) continue;
                blocks++;
                for (VoxelPart part : n.parts)
                    if (part instanceof PipePart pp) for (int i = 1; i < pp.points.length; i += 3) lowest = Math.min(lowest, pp.points[i]);
            }
            // every face of a floor block gives a start the router accepts: on the lattice, not in a face plane
            for (var f : net.minecraft.core.Direction.values()) {
                BlockPos at = ctx.at(3, 0, 2);
                var hit = net.minecraft.world.phys.Vec3.atCenterOf(at).add(f.getStepX() * 0.5, f.getStepY() * 0.5, f.getStepZ() * 0.5);
                var e = mods.eln.node.voxel.PipePlacer.surfacePointForTests(ctx.level(), at, f, hit, PipeSpec.IRON.grid());
                if (e == null) continue;   // (below the floor: stone)
                long[] q = {e.x(), e.y(), e.z()};
                for (long v : q)
                    if (Math.floorMod(v, mods.eln.node.voxel.PipeRouter.LATTICE) != 0 || Math.floorMod(v, 16) == 0) {
                        validStarts = false;
                        bad += f + " ";
                    }
            }
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe kit: a route starts on a plain floor", started && waypoint && finished, started + " " + waypoint + " " + finished);
            ctx.check("pipe kit: the start spot is no waypoint, the route stays on", startRefused, startSpot);
            ctx.check("pipe kit: clicking the last waypoint again lays it, ended there", blocks >= 5, blocks + " blocks");
            ctx.check("pipe kit: it lies low along the floor", lowest == 4, "lowest point y " + lowest);
            ctx.check("pipe kit: the kit pays its length", kitBefore - kitAfter >= 4 * 16, (kitBefore - kitAfter) + " voxels");
            ctx.check("pipe kit: surface starts are on the lattice, never in a face plane", validStarts, bad);
        }
    }

    /** A route along slabs lies on them from end to end: its ends as low as its run, no stubs up into the block above. */
    static final class OnSlabs implements TestCase {
        final Rows rows = new Rows();

        public String id() {
            return "pipe_kit_on_slabs";
        }

        public int width() {
            return 10;
        }

        public int depth() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public void build(TestContext ctx) {
            var up = net.minecraft.core.Direction.UP;
            var slab = net.minecraft.world.level.block.Blocks.STONE_SLAB.defaultBlockState();
            for (int size = 0; size < 2; size++) {
                int z = 1 + 3 * size;
                for (int x = 0; x < 9; x++) {
                    ctx.floor(ctx.at(x, 0, z));
                    ctx.level().setBlockAndUpdate(ctx.at(x, 1, z), slab);
                }
                var kit = PipeKitItem.kitVoxels(0, 16 * 400);
                if (size == 1) PipeKitItem.setSpec(kit, new PipeSpec(PipeSpec.XL, false, false));
                mods.eln.node.voxel.PipePlacer.forget(ctx.player().getUUID());
                for (int x : new int[]{1, 5, 5}) ctx.kitClick(ctx.player(), kit, ctx.at(x, 1, z), up, net.minecraft.world.phys.Vec3.atLowerCornerOf(ctx.at(x, 1, z)).add(0.5, 0.5, 0.5));
                java.util.Set<Integer> heights = new java.util.TreeSet<>();
                int above = 0;
                for (int x = 0; x < 9; x++) {
                    if (ctx.voxelByEntity(ctx.at(x, 2, z)) != null) above++;
                    VoxelNode n = ctx.voxelByEntity(ctx.at(x, 1, z));
                    if (n != null) for (VoxelPart part : n.parts) if (part instanceof PipePart pp) for (int i = 1; i < pp.points.length; i += 3) heights.add(pp.points[i]);
                }
                rows.add(size == 0 ? "iron" : "XL", "heights " + heights + ", blocks above " + above, "heights [12], blocks above 0");
            }
            // (where a click's point lies off the face: a slab, one under the ceiling, a stair's step, a carpet, a chest, a full block)
            BlockPos at = ctx.at(4, 3, 3);
            var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            var chest = net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState();
            var stair = net.minecraft.world.level.block.Blocks.STONE_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.EAST);
            var top = slab.setValue(net.minecraft.world.level.block.SlabBlock.TYPE, net.minecraft.world.level.block.state.properties.SlabType.TOP);
            point(ctx, at, "a slab", slab, up, 0.5, 0.5, "[8, 12, 8]", "[8, 12, 8]");
            point(ctx, at, "under a top slab", top, net.minecraft.core.Direction.DOWN, 0.5, 0.5, "[8, 4, 8]", "[8, 4, 8]");
            point(ctx, at, "a stair's upright", stair, net.minecraft.core.Direction.WEST, 0.5, 0.75, "[4, 12, 8]", "[4, 12, 8]");
            point(ctx, at, "a chest", chest, up, 0.875, 0.5, "[8, 20, 8]", "[8, 20, 8]");
            point(ctx, at, "a block", stone, up, 1, 0.5, "[8, 20, 8]", "[8, 20, 8]");
            point(ctx, at, "a block's side", stone, net.minecraft.core.Direction.WEST, 0, 0.5, "[-4, 8, 8]", "[-4, 8, 8]");
            ctx.level().setBlockAndUpdate(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        }

        /** The ends a click on the face gives an iron and an XL pipe, from the block's corner; plane: how far up or across it lies,
         *  y: the height of a click on a side. */
        void point(TestContext ctx, BlockPos at, String what, net.minecraft.world.level.block.state.BlockState s, net.minecraft.core.Direction f, double plane, double y, String... want) {
            ctx.level().setBlockAndUpdate(at, s);
            boolean side = f.getAxis().isHorizontal();
            var hit = net.minecraft.world.phys.Vec3.atLowerCornerOf(at).add(side ? plane : 0.5, side ? y : plane, 0.5);
            for (int k = 0; k < 2; k++) {
                var e = mods.eln.node.voxel.PipePlacer.surfacePointForTests(ctx.level(), at, f, hit, k == 0 ? 2 : 6);
                rows.add(what + (k == 0 ? "" : ", XL"), e == null ? "none" : java.util.Arrays.toString(new long[]{e.x() - at.getX() * 16L, e.y() - at.getY() * 16L, e.z() - at.getZ() * 16L}), want[k]);
            }
        }

        public void measure(TestContext ctx) {
            rows.check(ctx, id());
        }
    }

    /**
     * A pipe kit lays the pipe its supply names (KitSupply.spec: a size and wall, not just one of the old three tiers):
     * a supply of size-2 iron lays size-2 iron, and a kit of another size takes the route over as a new one.
     */
    static final class KitLaysItsSpec implements TestCase {
        static final mods.eln.node.voxel.PipeSpec WIDE = new mods.eln.node.voxel.PipeSpec(2, false, false);
        boolean laid, restarted;
        String specs = "";

        public String id() {
            return "pipe_kit_lays_its_spec";
        }

        public int width() {
            return 8;
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext ctx) {
            ctx.inGameMode(ctx.player(), net.minecraft.world.level.GameType.CREATIVE, () -> clicks(ctx));
        }

        void clicks(TestContext ctx) {
            var p = ctx.player();
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            ItemStack stack = PipeKitItem.kitVoxels(0, 16 * 16);
            var plain = mods.eln.node.voxel.KitSupply.of(stack);
            var wide = new mods.eln.node.voxel.KitSupply() {
                public boolean pipe() {
                    return true;
                }

                public int tier() {
                    return 0;
                }

                public mods.eln.node.voxel.KitSpec spec() {
                    return WIDE;
                }

                public int length() {
                    return plain.length();
                }

                public void take(int len) {
                    plain.take(len);
                }
            };
            BlockPos a = ctx.at(1, 0, 1), b = ctx.at(5, 0, 1);
            var up = net.minecraft.core.Direction.UP;
            ctx.kitClick(p, wide, a, up, TestContext.top(a), false);
            var first = mods.eln.node.voxel.RouteSync.stateForTests(p.getUUID());
            // (the plain kit clicked now: another spec, so a new route from here, not this one's waypoint)
            ctx.kitClick(p, plain, b, up, TestContext.top(b), false);
            var second = mods.eln.node.voxel.RouteSync.stateForTests(p.getUUID());
            restarted = first.active() && WIDE.equals(first.spec()) && second.active() && second.id() != first.id()
                && mods.eln.node.voxel.PipeSpec.IRON.equals(second.spec()) && second.waypoints().isEmpty();
            specs = "first " + first.spec() + ", then " + second.spec() + "; ";
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            ctx.kitClick(p, wide, a, up, TestContext.top(a), false);
            ctx.kitClick(p, wide, b, up, TestContext.top(b), false);
            ctx.kitClick(p, wide, b, up, TestContext.top(b), false);
            int pipes = 0, wideOnes = 0;
            for (int x = 0; x < width(); x++) {
                VoxelNode n = ctx.voxelByEntity(ctx.at(x, 1, 1));
                if (n == null) continue;
                for (VoxelPart part : n.parts)
                    if (part instanceof PipePart pp) {
                        pipes++;
                        if (pp.spec.equals(WIDE)) wideOnes++;
                        else specs += pp.spec + " ";
                    }
            }
            laid = pipes >= 4 && wideOnes == pipes;   // (5 blocks of route: at least 4 pieces however the ends fall)
            specs += pipes + " pieces, " + wideOnes + " of size 2";
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe kit: a supply of size-2 iron lays size-2 iron pipe", laid, specs);
            ctx.check("pipe kit: a kit of another size starts a new route, of its own spec", restarted, specs);
        }
    }

    /** A route started on one pipe's body and finished on another's (a branch at each end) joins all three into one
     *  network: the cable kit's start-on-a-cable, for pipes. */
    static final class KitBranchesPipeToPipe implements TestCase {
        boolean started, finished;
        int partsA, partsB, junctions;
        Object netA, netB;

        public String id() {
            return "pipe_kit_branches_pipe_to_pipe";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            ctx.inGameMode(ctx.player(), net.minecraft.world.level.GameType.CREATIVE, () -> clicks(ctx));
        }

        void clicks(TestContext ctx) {
            // two runs along x, at z 0 and z 2, both one block up
            for (int x = 1; x < 6; x++) {
                lay(ctx, ctx.at(x, 1, 0), 0, 0, 8, 8, 16, 8, 8);
                lay(ctx, ctx.at(x, 1, 2), 0, 0, 8, 8, 16, 8, 8);
            }
            var p = ctx.player();
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            ItemStack kit = PipeKitItem.kitVoxels(0, 16 * 16);
            BlockPos a = ctx.at(3, 1, 0), b = ctx.at(3, 1, 2);
            var up = net.minecraft.core.Direction.UP;
            started = ctx.kitClick(p, kit, a, up, net.minecraft.world.phys.Vec3.atLowerCornerOf(a).add(0.5, 9.0 / 16, 0.5));
            finished = ctx.kitClick(p, kit, b, up, net.minecraft.world.phys.Vec3.atLowerCornerOf(b).add(0.5, 9.0 / 16, 0.5));
            VoxelNode na = ctx.voxelByEntity(a), nb = ctx.voxelByEntity(b);
            partsA = na == null ? 0 : (int) na.parts.stream().filter(q -> q instanceof mods.eln.node.voxel.PipePart).count();
            partsB = nb == null ? 0 : (int) nb.parts.stream().filter(q -> q instanceof mods.eln.node.voxel.PipePart).count();
            junctions = (na != null && na.parts.stream().anyMatch(q -> q instanceof mods.eln.node.voxel.JunctionPart) ? 1 : 0)
                + (nb != null && nb.parts.stream().anyMatch(q -> q instanceof mods.eln.node.voxel.JunctionPart) ? 1 : 0);
        }

        public void measure(TestContext ctx) {
            VoxelNode na = ctx.voxelByEntity(ctx.at(1, 1, 0)), nb = ctx.voxelByEntity(ctx.at(5, 1, 2));
            Object fa = na == null ? null : ((PipePart) na.parts.get(0)).fluid, fb = nb == null ? null : ((PipePart) nb.parts.get(0)).fluid;
            var netA = fa == null ? null : mods.eln.fluid.FluidWorld.networkOf((mods.eln.sim.fluid.FluidNode) fa);
            var netB = fb == null ? null : mods.eln.fluid.FluidWorld.networkOf((mods.eln.sim.fluid.FluidNode) fb);
            ctx.check("pipe kit: a route starts on a pipe's body and finishes on another's", started && finished, started + " " + finished);
            ctx.check("pipe kit: each run is cut at its junction, plus the new pipe: 3 pieces each", partsA == 3 && partsB == 3, partsA + " / " + partsB);
            ctx.check("pipe kit: a junction fitting at each", junctions == 2, junctions + "");
            ctx.check("pipe kit: both runs and the branch are one network", netA != null && netA == netB, netA + " / " + netB);
        }
    }

    /**
     * The preview's line says what the next click would do, for cables and pipes alike (the pipes' suffix, Baughn: one
     * kit UX): a route started on the floor and aimed at more floor adds a waypoint; aimed at an old cable or pipe of
     * the kind, it joins it; aimed back at the start, the click's refusal.
     */
    static final class KitPreviewSaysWhatTheClickDoes implements TestCase {
        String cableFloor, cableJoin, pipeFloor, pipeJoin, cableStart, pipeStart;

        public String id() {
            return "kit_preview_says_what_the_click_does";
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public void build(TestContext ctx) {
            ctx.inGameMode(ctx.player(), net.minecraft.world.level.GameType.CREATIVE, () -> clicks(ctx));
        }

        void clicks(TestContext ctx) {
            var level = ctx.level();
            for (int x = 0; x < 9; x++) for (int z = 0; z < 7; z++) ctx.floor(ctx.at(x, 0, z));
            int lv = mods.eln.node.voxel.CablePart.tierOf("Low Voltage Cable");
            // an LV cable along the floor at z 5, a pipe one block up at z 3
            BlockPos c0 = ctx.at(1, 0, 5), c1 = ctx.at(5, 0, 5);
            mods.eln.node.voxel.CablePlacer.routeAndLayForTests(level, lv,
                new mods.eln.node.voxel.CableRouter.End(c0.getX() * 16L + 8, (c0.getY() + 1) * 16L, c0.getZ() * 16L + 8, 0, -1),
                new mods.eln.node.voxel.CableRouter.End(c1.getX() * 16L + 8, (c1.getY() + 1) * 16L, c1.getZ() * 16L + 8, 0, -1));
            for (int x = 1; x < 6; x++) lay(ctx, ctx.at(x, 1, 3), 0, 0, 8, 8, 16, 8, 8);
            var p = ctx.player();
            var up = net.minecraft.core.Direction.UP;
            BlockPos start = ctx.at(1, 0, 1), floor = ctx.at(4, 0, 1);
            var startHit = TestContext.top(start);
            var floorHit = TestContext.top(floor);
            double x = p.getX(), y = p.getY(), z = p.getZ();
            p.snapTo(startHit.x, startHit.y + 0.5, startHit.z, 0, 90);
            try {
                ctx.forgetRoutes(p);
                ItemStack cable = mods.eln.node.voxel.CableKitItem.kit(lv, 16 * 16);
                var cs = mods.eln.node.voxel.KitSupply.of(cable);
                mods.eln.node.voxel.CablePlacer.use(p, level, start, up, cs, startHit, false);
                cableFloor = mods.eln.node.voxel.KitPreview.previewForTests(p, cs, floor, up, floorHit);
                cableStart = mods.eln.node.voxel.KitPreview.previewForTests(p, cs, start, up, startHit);
                BlockPos onCable = ctx.at(4, 1, 5);
                cableJoin = mods.eln.node.voxel.KitPreview.previewForTests(p, cs, onCable, up,
                    net.minecraft.world.phys.Vec3.atLowerCornerOf(onCable).add(0.5, 0.5 / 16, 0.5));
                mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
                ItemStack pipe = PipeKitItem.kitVoxels(0, 16 * 16);
                var ps = mods.eln.node.voxel.KitSupply.of(pipe);
                mods.eln.node.voxel.PipePlacer.use(p, level, start, up, ps, startHit, false);
                pipeFloor = mods.eln.node.voxel.KitPreview.previewForTests(p, ps, floor, up, floorHit);
                pipeStart = mods.eln.node.voxel.KitPreview.previewForTests(p, ps, start, up, startHit);
                BlockPos onPipe = ctx.at(4, 1, 3);
                pipeJoin = mods.eln.node.voxel.KitPreview.previewForTests(p, ps, onPipe, up,
                    net.minecraft.world.phys.Vec3.atLowerCornerOf(onPipe).add(0.5, 9.0 / 16, 0.5));
            } finally {
                mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
                p.snapTo(x, y, z, 0, 0);
            }
        }

        public void measure(TestContext ctx) {
            ctx.check("kit preview: a cable route aimed at the floor adds a waypoint", cableFloor != null && cableFloor.endsWith(" \u2014 waypoint"), cableFloor);
            ctx.check("kit preview: a cable route aimed at a cable joins it", cableJoin != null && cableJoin.endsWith(" \u2014 joins"), cableJoin);
            ctx.check("kit preview: a pipe route aimed at the floor adds a waypoint", pipeFloor != null && pipeFloor.endsWith(" \u2014 waypoint"), pipeFloor);
            ctx.check("kit preview: aimed back at the start, the click's refusal (cable, pipe)",
                cableStart != null && cableStart.startsWith("That's the start.") && pipeStart != null && pipeStart.startsWith("That's the start."),
                cableStart + " / " + pipeStart);
            ctx.check("kit preview: a pipe route aimed at a pipe joins it", pipeJoin != null && pipeJoin.endsWith(" \u2014 joins"), pipeJoin);
        }
    }

    /**
     * A machine's port that already has a pipe is refused, in the preview and on the click, with the pipe sensor's words
     * (AdventurAgent: a second route to a tank's piped port said "gave up: too far or too tangled"); while free, the same
     * port takes a route.
     */
    static final class KitRefusesATakenPort implements TestCase {
        String first, preview, second;
        boolean laid, refused;

        public String id() {
            return "pipe_kit_refuses_a_taken_port";
        }

        public void build(TestContext ctx) {
            ctx.inGameMode(ctx.player(), net.minecraft.world.level.GameType.CREATIVE, () -> clicks(ctx));
        }

        void clicks(TestContext ctx) {
            var level = ctx.level();
            BlockPos tp = ctx.at(4, 1, 1);
            var tank = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, tp, mods.eln.misc.Direction.XP);   // (its back, with a low side port, to the west)
            var p = ctx.player();
            var up = net.minecraft.core.Direction.UP;
            var west = net.minecraft.core.Direction.WEST;
            var portHit = net.minecraft.world.phys.Vec3.atLowerCornerOf(tp).add(0, 0.3, 0.5);
            double x = p.getX(), y = p.getY(), z = p.getZ();
            p.snapTo(tp.getX() - 1.5, tp.getY(), tp.getZ() + 0.5, 0, 0);
            try {
                mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
                ItemStack kit = PipeKitItem.kitVoxels(0, 16 * 16);
                var ks = mods.eln.node.voxel.KitSupply.of(kit);
                // a route from the floor to the free port: laid
                BlockPos s1 = ctx.at(1, 0, 0);
                mods.eln.node.voxel.PipePlacer.use(p, level, s1, up, ks, TestContext.top(s1), false);
                mods.eln.node.voxel.PipePlacer.use(p, level, tp, west, ks, portHit, false);
                laid = !mods.eln.node.voxel.PipePlacer.active(p.getUUID()) && ctx.voxelByEntity(ctx.at(3, 1, 1)) != null;
                first = "route laid " + laid;
                // a second route to it: refused, the route still on, nothing laid
                BlockPos s2 = ctx.at(1, 0, 2);
                mods.eln.node.voxel.PipePlacer.use(p, level, s2, up, ks, TestContext.top(s2), false);
                preview = mods.eln.node.voxel.KitPreview.previewForTests(p, ks, tp, west, portHit);
                var v = ctx.voxelByEntity(ctx.at(3, 1, 1));
                int before = v == null ? -1 : v.parts.size();
                mods.eln.node.voxel.PipePlacer.use(p, level, tp, west, ks, portHit, false);
                v = ctx.voxelByEntity(ctx.at(3, 1, 1));
                int after = v == null ? -1 : v.parts.size();
                refused = mods.eln.node.voxel.PipePlacer.active(p.getUUID()) && before == after;
                second = "route on " + mods.eln.node.voxel.PipePlacer.active(p.getUUID()) + ", parts by the port " + before + " -> " + after;
            } finally {
                mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
                p.snapTo(x, y, z, 0, 0);
            }
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe kit: a free tank port takes a route", laid, first);
            ctx.check("pipe kit: the preview at the piped port says it's taken", preview != null && preview.startsWith("Port already connected"), "" + preview);
            ctx.check("pipe kit: a second route to the piped port is refused", refused, second);
        }
    }

    /** Picking up a dropped kit tops up the kit already in the inventory (Baughn: stacking, reimplemented). */
    static final class KitPickupMerges implements TestCase {
        int held, inv;
        boolean gone;

        public String id() {
            return "pipe_kit_pickup_merges";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext ctx) {
            var p = ctx.player();
            p.getInventory().clearContent();
            p.getInventory().add(PipeKitItem.kitVoxels(0, 16));
            var ent = new net.minecraft.world.entity.item.ItemEntity(ctx.level(), p.getX(), p.getY(), p.getZ(), PipeKitItem.kitVoxels(0, 40));
            ent.setNoPickUpDelay();
            ctx.level().addFreshEntity(ent);
            ent.playerTouch(p);
            gone = ent.isRemoved();
            int kits = 0;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                var s = p.getInventory().getItem(i);
                if (s.getItem() instanceof PipeKitItem) {
                    kits++;
                    held = PipeKitItem.voxelsOf(s);
                }
            }
            inv = kits;
            p.getInventory().clearContent();
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe: the dropped kit merged into the one held (16 + 40)", gone && inv == 1 && held == 56, "gone " + gone + ", kits " + inv + ", length " + held);
        }
    }

    /** A player fits a valve the real way (the server's use-item-on-block path, through the pipe block's use). */
    static final class ValveByPlayer implements TestCase {
        BlockPos at;
        String result;

        public String id() {
            return "pipe_valve_by_player";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext ctx) {
            at = ctx.at(1, 1, 1);
            lay(ctx, at, 0, 0, 8, 8, 16, 8, 8);
            var p = ctx.player();
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            var stack = new ItemStack(mods.eln.registry.ElnRegistry.PIPE_VALVE.get());
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
            var r = ctx.rightClick(p, at, net.minecraft.core.Direction.SOUTH, new net.minecraft.world.phys.Vec3(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.62));
            result = r.toString();
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }

        public void measure(TestContext ctx) {
            VoxelNode n = ctx.voxelByEntity(at);
            boolean valve = false;
            if (n != null) for (VoxelPart q : n.parts) if (q instanceof mods.eln.node.voxel.ValvePart) valve = true;
            ctx.check("pipe: a player's right-click with a valve fits it", valve, result);
        }
    }

    /** A pipe adapter's stub is half a block of iron pipe from a kit the player carries, and none without one (Baughn
     *  2026-12-17: the stub was free, and dropped as pipe when mined: pipe from nothing, adapter after adapter). */
    static final class AdapterCostsPipe implements TestCase {
        net.minecraft.world.InteractionResult bare;
        String paid, said;
        int kitLeft = -1, adaptersLeft = -1;
        boolean bareBlock;
        BlockPos at;

        public String id() {
            return "pipe_adapter_costs_pipe";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext ctx) {
            var p = ctx.listener();
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            {
                ctx.level().setBlock(ctx.at(1, 1, 1), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                at = ctx.at(2, 1, 1);
                var adapters = new ItemStack(mods.eln.registry.ElnRegistry.PIPE_ADAPTER.get(), 2);
                bare = use(ctx, p, adapters, ctx.at(1, 1, 1));
                bareBlock = ctx.voxelByEntity(at) != null;
                p.getInventory().setItem(9, PipeKitItem.kitVoxels(0, 16));
                paid = use(ctx, p, adapters, ctx.at(1, 1, 1)).toString();
                adaptersLeft = adapters.getCount();
                for (int i = 0; i < p.getInventory().getContainerSize(); i++)
                    if (p.getInventory().getItem(i).getItem() instanceof PipeKitItem) kitLeft = PipeKitItem.voxelsOf(p.getInventory().getItem(i));
                if (kitLeft < 0) kitLeft = 0;
                said = p.lastActionBar();
            }
        }

        static net.minecraft.world.InteractionResult use(TestContext ctx, net.minecraft.world.entity.player.Player p, ItemStack item, BlockPos clicked) {
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(clicked), net.minecraft.core.Direction.EAST, clicked, false);
            return item.useOn(new net.minecraft.world.item.context.UseOnContext(ctx.level(), p, net.minecraft.world.InteractionHand.MAIN_HAND, item, hit));
        }

        public void measure(TestContext ctx) {
            ctx.check("adapter: refused with no pipe kit carried, nothing placed", !bareBlock && bare == net.minecraft.world.InteractionResult.FAIL, bare + ", block " + bareBlock);
            var n = ctx.voxelByEntity(at);
            boolean stub = false;
            if (n != null) for (var q : n.parts) if (q instanceof PipePart) stub = true;
            ctx.check("adapter: placed from a carried kit, which gives its half block (16 -> 8 voxels)", stub && kitLeft == 8 && adaptersLeft == 1,
                paid + " (" + said + "), stub " + stub + ", kit " + kitLeft + ", adapters " + adaptersLeft);
            if (n == null) return;
            // (the reported loop: the stub mined, then the adapter: what comes back is what was paid, no more)
            ctx.drops(at, 3);
            var p = ctx.listener();
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            for (int k = 0; k < 2 && !n.parts.isEmpty(); k++) {
                int i = 0;
                for (int j = 0; j < n.parts.size(); j++) if (n.parts.get(j) instanceof PipePart) i = j;
                n.playerAskToBreakPart(p, i);
            }
            int pipe = 0, adapter = 0;
            for (var d : ctx.drops(at, 3)) {
                if (d.getItem() instanceof PipeKitItem) pipe += PipeKitItem.voxelsOf(d);
                if (d.is(mods.eln.registry.ElnRegistry.PIPE_ADAPTER.get())) adapter += d.getCount();
            }
            ctx.check("adapter: mined stub and adapter give back what was paid (8 voxels, 1 adapter)", pipe == 8 && adapter == 1, pipe + " voxels, " + adapter + " adapter(s)");
        }
    }

    /** A pipe adapter: water put in through the fluid capability on its face goes into the run behind it, and comes
     *  back out the same way. */
    static final class Adapter implements TestCase {
        BlockPos at;
        int put, took;
        double inRunAfterPut = -1;

        public String id() {
            return "pipe_adapter_capability";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            at = ctx.at(2, 1, 1);
            ctx.level().setBlock(ctx.at(1, 1, 1), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            placeAdapter(ctx, ctx.at(1, 1, 1), net.minecraft.core.Direction.EAST);
            var cap = ctx.level().getCapability(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, at, net.minecraft.core.Direction.WEST);
            if (cap == null) return;
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                put = cap.insert(net.neoforged.neoforge.transfer.fluid.FluidResource.of(net.minecraft.world.level.material.Fluids.WATER), 150, tx);
                tx.commit();
            }
        }

        public void measure(TestContext ctx) {
            VoxelNode n = ctx.voxelByEntity(at);
            ctx.check("pipe: an adapter goes on the stone's face, with its stub", n != null && n.adapterOn(net.minecraft.core.Direction.WEST.get3DDataValue()) != null, "");
            if (n == null) return;
            PipePart stub = null;
            for (VoxelPart p : n.parts) if (p instanceof PipePart pp) stub = pp;
            double run = stub == null ? 0 : mods.eln.fluid.FluidWorld.nodeFor(stub.fluid).mWater / mods.eln.sim.fluid.EaUnits.KG_PER_MB_WATER;
            ctx.check("pipe: 150 mB of water went in through the capability (the stub holds ~190)", put == 150, put + " mB");
            ctx.check("pipe: it is in the run (some evaporates into its air)", run > 145 && run < 155, run + " mB");
            var cap = ctx.level().getCapability(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, at, net.minecraft.core.Direction.WEST);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                took = cap.extract(net.neoforged.neoforge.transfer.fluid.FluidResource.of(net.minecraft.world.level.material.Fluids.WATER), 100, tx);
                tx.commit();
            }
            ctx.check("pipe: water comes back out through it", took == 100, took + " mB");
            var other = ctx.level().getCapability(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, at, net.minecraft.core.Direction.UP);
            ctx.check("pipe: only on the adapter's face", other == null, "" + other);

            // a cache held by another mod's pipe sees the adapter go and come back on the same block
            int west = net.minecraft.core.Direction.WEST.get3DDataValue();
            var cache = net.neoforged.neoforge.capabilities.BlockCapabilityCache.create(
                net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, ctx.level(), at, net.minecraft.core.Direction.WEST);
            boolean held = cache.getCapability() != null;
            int i = n.parts.indexOf(n.adapterOn(west));
            n.removePart(i, false);
            boolean gone = cache.getCapability() == null;
            String err = n.addPart(new AdapterPart(west));
            boolean back = cache.getCapability() != null;
            ctx.check("pipe: a held capability cache follows the adapter out and back in", held && gone && back && err == null,
                "held " + held + ", gone " + gone + ", back " + back + (err == null ? "" : ", " + err));
        }
    }

    /**
     * A pipe adapter takes any fluid a species is (Baughn 2026-11-03: data-driven fluids): crude oil put in goes into the
     * run as crude, comes back out as crude, and a fluid no species is (lava) is refused.
     */
    static final class AdapterOil implements TestCase {
        BlockPos at;
        int put, lava;
        double crudeAfterPut = -1;

        public String id() {
            return "pipe_adapter_oil";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            at = ctx.at(2, 1, 1);
            ctx.level().setBlock(ctx.at(1, 1, 1), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            placeAdapter(ctx, ctx.at(1, 1, 1), net.minecraft.core.Direction.EAST);
            var cap = ctx.level().getCapability(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, at, net.minecraft.core.Direction.WEST);
            if (cap == null) return;
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                put = cap.insert(net.neoforged.neoforge.transfer.fluid.FluidResource.of(mods.eln.oil.Oil.CRUDE.get()), 120, tx);
                lava = cap.insert(net.neoforged.neoforge.transfer.fluid.FluidResource.of(net.minecraft.world.level.material.Fluids.LAVA), 100, tx);
                tx.commit();
            }
        }

        public void measure(TestContext ctx) {
            VoxelNode n = ctx.voxelByEntity(at);
            if (n == null) {
                ctx.check("pipe: an oil adapter goes on the stone's face", false, "");
                return;
            }
            PipePart stub = null;
            for (VoxelPart p : n.parts) if (p instanceof PipePart pp) stub = pp;
            int crude = mods.eln.sim.fluid.SpeciesRegistry.get().id("eln:crude_oil");
            var run = stub == null ? null : mods.eln.fluid.FluidWorld.nodeFor(stub.fluid);
            // (crude is a mixture alias, Baughn 2026-11-10: its cuts and its gas, as crude's mB)
            double inRun = run == null || crude < 0 ? 0 : OilCases.crudeMb(run);
            ctx.check("pipe: 120 mB of crude oil went in through the adapter", put == 120, put + " mB");
            ctx.check("pipe: it is crude oil in the run", inRun > 119 && inRun < 121, inRun + " mB, water " + (run == null ? 0 : run.mWater));
            ctx.check("pipe: lava (no species) is refused", lava == 0, lava + " mB");
            var cap = ctx.level().getCapability(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, at, net.minecraft.core.Direction.WEST);
            int took;
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                // (crude only goes in; its mix, 37 % heavy oil at most, is too mixed to count as any one cut: a liquid is its
                // main species only at 90 % of it, Baughn 2026-11-10)
                took = cap.extract(net.neoforged.neoforge.transfer.fluid.FluidResource.of(mods.eln.oil.Oil.Cut.HEAVYOIL.source.get()), 50, tx);
                tx.commit();
            }
            ctx.check("pipe: the crude's mix is too mixed to take back out as one cut", took == 0, took + " mB");
        }
    }

    /**
     * A horizontal pipe a third full of water, capped at one end, its open end sealed onto an empty two-block tank's low
     * side port at the same height: the water runs out under the opening while the tank's air comes back over it (Baughn
     * 2026-11-03: counter-flow; with one stream per edge it stopped after a few pascals, 0.3 of 8 g).
     */
    static final class SealedRunDrains implements TestCase {
        BlockPos at;
        mods.eln.oil.TankElement tank;
        double before;

        public String id() {
            return "pipe_sealed_run_drains";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 100;
        }

        PipePart pipe(TestContext ctx) {
            for (VoxelPart p : ctx.voxelByEntity(at).parts) if (p instanceof PipePart pp) return pp;
            return null;
        }

        public void build(TestContext ctx) {
            at = ctx.at(2, 1, 1);
            lay(ctx, at, 0, 2, 4, 8, 16, 4, 8);   // (a capped inner end at x 2, open at the east face, 4 px up)
            // (a two-block tank box: its side ports draw at their own height, 4 px up the lower block's side, in its gas;
            // a lone tank's low port draws off its floor, a dip tube)
            tank = (mods.eln.oil.TankElement) ctx.placeTransparent(PlumbingCases.IRON_TANK, ctx.at(3, 1, 1));
            var upper = (mods.eln.oil.TankElement) ctx.placeTransparent(PlumbingCases.IRON_TANK, ctx.at(3, 2, 1));
            tank.front = mods.eln.misc.Direction.XP;
            upper.front = mods.eln.misc.Direction.XP;
            tank.reconnect();
            upper.reconnect();
            tank.reconnect();
            PipePart pipe = pipe(ctx);
            pipe.fluid.fill(0.33 * pipe.fluid.volume * mods.eln.sim.fluid.Water.RHO_L, mods.eln.sim.fluid.Water.P_ATM, 293);
            before = pipe.fluid.mWater;
        }

        public void measure(TestContext ctx) {
            double inTank = tank.vessel == null ? 0 : tank.vessel.mWater;
            var run = mods.eln.fluid.FluidWorld.nodeFor(pipe(ctx).fluid);
            StringBuilder es = new StringBuilder();
            for (var e : mods.eln.fluid.FluidWorld.edgesOf(pipe(ctx).fluid))
                es.append(String.format(" [%s %s spanA %.2f spanB %.2f flow %.6f liquid %.6f air %.6f]", e.kind, e.a == run ? "out" : "in", e.spanA, e.spanB, e.flow, e.fLiquid, e.fAir));
            ctx.line(String.format("sealed run: P %.1f level %.3f water %.5f | tank P %.1f water %.5f |%s", run.P(), run.level(), run.mWater, tank.vessel.P(), inTank, es));
            ctx.check("pipe: a sealed third-full run drains into the tank under its opening", inTank > 0.5 * before,
                String.format("%.4f of %.4f kg went over", inTank, before));
            // (since 2026-11-09 a box tank's bottom low ports draw from its floor, as a lone tank's always did (Baughn: a box
            // 9 % full gave nothing at them): the water now covers the port and holds the tank's air back, a little
            // compressed by what came in; before, at 4 px up, the air came back over it to within 60 Pa)
            ctx.check("pipe: the tank's air is barely compressed by the water that came in (under 3 kPa)", Math.abs(run.P() - tank.vessel.P()) < 3000,
                String.format("run %.0f Pa, tank %.0f Pa", run.P(), tank.vessel.P()));
        }
    }

    /** A valve between a pressurised run and an empty one: shut, it holds; open, the pressures even out. */
    static final class Valve implements TestCase {
        BlockPos a, b, c;
        String err;
        double heldHigh, heldLow;

        public String id() {
            return "pipe_valve";
        }

        public int width() {
            return 5;
        }

        public int ticks() {
            return 300;
        }

        public void build(TestContext ctx) {
            a = ctx.at(1, 1, 1);
            b = ctx.at(2, 1, 1);
            c = ctx.at(3, 1, 1);
            for (BlockPos p : new BlockPos[]{a, b, c}) lay(ctx, p, 0, 0, 8, 8, 16, 8, 8);
            err = ctx.voxelByEntity(b).addValve();
            if (err != null) return;
            for (VoxelPart p : ctx.voxelByEntity(b).parts) if (p instanceof mods.eln.node.voxel.ValvePart v) v.open = false;
            ((PipePart) ctx.voxelByEntity(a).parts.get(0)).fluid.fill(0, 5e5, 293.15);
            mods.eln.fluid.FluidWorld.changed(ctx.voxelByEntity(a));
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe: a valve fits in a straight pipe", err == null, "" + err);
            if (err != null) return;
            double pa = ((PipePart) ctx.voxelByEntity(a).parts.get(0)).fluid.P(), pc = ((PipePart) ctx.voxelByEntity(c).parts.get(0)).fluid.P();
            ctx.check("pipe: shut, it holds (5 bar on one side, 1 on the other)", pa > 3e5 && pc < 1.5e5, String.format("%.2f / %.2f bar", pa / 1e5, pc / 1e5));
            var parts = ctx.voxelByEntity(b).parts;
            ctx.check("pipe: the pipe was cut in two around the valve", parts.size() == 3, parts.size() + " parts");
        }
    }

    /**
     * The two valves Baughn asked for (2026-10-26): three runs of three blocks, 5 bar on one end, a valve in the middle.
     * A throttle valve set to 0 holds; one set to 100% by its screen's packet (VoxelNode.PART_PACKET) passes; a control
     * valve with SVU on its signal passes, and one with none holds.
     */
    static final class ThrottleAndControlValves implements TestCase {
        BlockPos[][] runs = new BlockPos[4][];
        String err = "";
        mods.eln.sim.mna.component.VoltageSource source;
        mods.eln.node.voxel.ValvePart control;

        public String id() {
            return "pipe_throttle_and_control_valves";
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public int ticks() {
            return 300;
        }

        static mods.eln.node.voxel.ValvePart valve(TestContext ctx, BlockPos p) {
            for (VoxelPart q : ctx.voxelByEntity(p).parts) if (q instanceof mods.eln.node.voxel.ValvePart v) return v;
            return null;
        }

        public void build(TestContext ctx) {
            int[] modes = {mods.eln.node.voxel.ValvePart.THROTTLE, mods.eln.node.voxel.ValvePart.THROTTLE,
                mods.eln.node.voxel.ValvePart.CONTROL, mods.eln.node.voxel.ValvePart.CONTROL};
            for (int r = 0; r < 4; r++) {
                runs[r] = new BlockPos[]{ctx.at(1, 1, r), ctx.at(2, 1, r), ctx.at(3, 1, r)};
                for (BlockPos p : runs[r]) lay(ctx, p, 0, 0, 8, 8, 16, 8, 8);
                String e = ctx.voxelByEntity(runs[r][1]).addValve(8, 8, 8, modes[r]);
                if (e != null) err += "run " + r + ": " + e + "; ";
            }
            if (!err.isEmpty()) return;
            valve(ctx, runs[0][1]).setting = 0;
            // run 1: set open from its screen (the packet a client's slider sends)
            try {
                var bos = new java.io.ByteArrayOutputStream();
                var out = new java.io.DataOutputStream(bos);
                out.writeByte(mods.eln.node.voxel.VoxelNode.PART_PACKET);
                int idx = ctx.voxelByEntity(runs[1][1]).parts.indexOf(valve(ctx, runs[1][1]));
                valve(ctx, runs[1][1]).setting = 0;
                out.writeByte(idx);
                out.writeFloat(1f);
                ctx.voxelByEntity(runs[1][1]).networkUnserialize(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bos.toByteArray())),
                    null);
            } catch (java.io.IOException e) {
                err += e;
            }
            // run 2: SVU on the control valve's signal
            control = valve(ctx, runs[2][1]);
            source = TestContext.hold(control.signal, mods.eln.Eln.SVU);
            for (int r = 0; r < 4; r++) {
                ((PipePart) ctx.voxelByEntity(runs[r][0]).parts.get(0)).fluid.fill(0, 5e5, 293.15);
                mods.eln.fluid.FluidWorld.changed(ctx.voxelByEntity(runs[r][0]));
            }
        }

        double[] p(TestContext ctx, int r) {
            return new double[]{((PipePart) ctx.voxelByEntity(runs[r][0]).parts.get(0)).fluid.P(), ((PipePart) ctx.voxelByEntity(runs[r][2]).parts.get(0)).fluid.P()};
        }

        public void measure(TestContext ctx) {
            if (source != null) mods.eln.Eln.simulator.removeElectricalComponent(source);
            ctx.check("pipe: throttle and control valves fit", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            double[] a = p(ctx, 0), b = p(ctx, 1), c = p(ctx, 2), d = p(ctx, 3);
            ctx.line(String.format("valves: throttle 0%% %.2f/%.2f, throttle 100%% %.2f/%.2f, control SVU %.2f/%.2f (%.0f%%), control 0 V %.2f/%.2f bar",
                a[0] / 1e5, a[1] / 1e5, b[0] / 1e5, b[1] / 1e5, c[0] / 1e5, c[1] / 1e5, control.opening() * 100, d[0] / 1e5, d[1] / 1e5));
            ctx.check("pipe: a throttle valve at 0% holds", a[0] > 3e5 && a[1] < 1.5e5, "");
            ctx.check("pipe: a throttle valve set to 100% by its screen passes", valve(ctx, runs[1][1]).setting == 1 && Math.abs(b[0] - b[1]) < 0.3e5, "");
            ctx.check("pipe: a control valve on SVU is open and passes", control.opening() > 0.95 && Math.abs(c[0] - c[1]) < 0.3e5, "");
            ctx.check("pipe: a control valve without a signal holds", d[0] > 3e5 && d[1] < 1.5e5, "");
            // a cable kit clicked on a control valve ends at its pin (AdventurAgent: "not a place for a cable"; plan #653:
            // the pin's tip, its head turned down to the floor, Baughn 2026-11-29 Q2)
            var pos = runs[3][1];
            var cv = valve(ctx, pos);
            int[] act = cv.boxes().get(2), tip = cv.pin()[0];
            var e = mods.eln.node.voxel.CablePlacer.endAtForTests(ctx.level(), pos, net.minecraft.core.Direction.UP,
                new net.minecraft.world.phys.Vec3(pos.getX() + (act[0] + act[3]) / 32.0, pos.getY() + (act[1] + act[4]) / 32.0, pos.getZ() + (act[2] + act[5]) / 32.0),
                true, new long[1][]);
            ctx.check("pipe: a cable starts at a control valve's pin, left straight down", cv.head == 0 && e != null && e.x() == pos.getX() * 16L + tip[0]
                && e.y() == pos.getY() * 16L + tip[1] && e.z() == pos.getZ() * 16L + tip[2] && e.dir() == 0, cv.head + " " + e);
        }
    }

    /**
     * Lashtear's two valve reports (2026-11-28). A valve taken out leaves one pipe holding what the halves held, and a
     * valve fits there again. A control valve reads one signal cable, not every signal cable in its block: since the pins
     * (plan #653) the cable at its pin; of a floor cable and that one, the floor cable at 5 V leaves the valve and the pin's
     * cable shut and at 0 V, and the pin's cable at 5 V opens it. Old (a valve saved before the pins, loaded pinless: the
     * nearest-cable rule): of two cables through the block, the far one at 5 V leaves the valve shut and the near one at
     * 0 V, and the one under it drives it.
     */
    static final class ValveRefitAndOneCable implements TestCase {
        final boolean old;

        ValveRefitAndOneCable(boolean old) {
            this.old = old;
        }

        BlockPos a, b;
        String err = "", onValve;
        double before, after;
        int pipesAfter;
        int[] pointsAfter;
        /** Per signal block (0: the far cable driven, 1: the one under the valve): source, the cable under, the valve. */
        mods.eln.sim.mna.component.VoltageSource[] source = new mods.eln.sim.mna.component.VoltageSource[2];
        mods.eln.sim.ElectricalLoad[] near = new mods.eln.sim.ElectricalLoad[2];
        mods.eln.node.voxel.ValvePart[] control = new mods.eln.node.voxel.ValvePart[2];

        public String id() {
            return "pipe_valve_refit_and_one_cable" + (old ? "_old_save" : "");
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        static double mass(VoxelNode n) {
            double m = 0;
            for (VoxelPart q : n.parts) if (q instanceof PipePart pipe) m += pipe.fluid.mass();
            return m;
        }

        public void build(TestContext ctx) {
            a = ctx.at(1, 1, 1);
            lay(ctx, a, 0, 0, 8, 8, 16, 8, 8);
            VoxelNode n = ctx.voxelByEntity(a);
            ((PipePart) n.parts.get(0)).fluid.fill(0, 5e5, 293.15);
            String e = n.addValve(8, 8, 8, mods.eln.node.voxel.ValvePart.ON_OFF);
            if (e != null) err += "first fit: " + e + "; ";
            before = mass(n);
            for (int i = 0; i < n.parts.size(); i++)
                if (n.parts.get(i) instanceof mods.eln.node.voxel.ValvePart) {
                    n.removePart(i, false);
                    break;
                }
            after = mass(n);
            for (VoxelPart q : n.parts)
                if (q instanceof PipePart pipe) {
                    pipesAfter++;
                    pointsAfter = pipe.points;
                }
            e = n.addValve(8, 8, 8, mods.eln.node.voxel.ValvePart.ON_OFF);
            if (e != null) err += "refit: " + e + "; ";
            // a fitting clicked onto the valve is told what is there (AdventurAgent: "must fit on a pipe")
            onValve = n.addSafetyValveNear(0.5, 0.5, 0.5, mods.eln.node.voxel.SafetyValvePart.PURGE) + " / " + n.addValveNear(0.5, 0.5, 0.5, mods.eln.node.voxel.ValvePart.CONTROL)
                + " / " + n.addSensorNearForTests(0.5, 0.5, 0.5, 0);

            for (int r = 0; r < 2; r++) {
                b = ctx.at(1, 1, 3 + 2 * r);
                lay(ctx, b, 0, 0, 8, 8, 16, 8, 8);
                VoxelNode m = ctx.voxelByEntity(b);
                e = m.addValve(8, 8, 8, mods.eln.node.voxel.ValvePart.CONTROL);
                if (e != null) err += "control: " + e + "; ";
                // (old: the near cable under the valve, the far one older, a voxel of air between, both there when the old
                // save loads (an old valve keeps the cable it first has); pins: a floor cable clear of the route up to the
                // pin, and that route)
                var under = new mods.eln.node.voxel.CablePart(0, 0, new int[]{0, 0, 8, 16, 0, 8});
                var far = new mods.eln.node.voxel.CablePart(0, 0, new int[]{0, 0, old ? 6 : 4, 16, 0, old ? 6 : 4});
                for (var c : old ? List.of(far, under) : List.of(far)) {
                    e = Laying.place(ctx.level(), b, c, null);
                    if (e != null) err += "cable: " + e + "; ";
                }
                if (old) m = FittingPinCases.oldSave(ctx, b);
                control[r] = ThrottleAndControlValves.valve(ctx, b);
                if (old) FittingPinCases.wireOld(m, control[r], 8);   // (as its save held it: on the cable under it)
                if (!old) {
                    e = FittingPinCases.layToPin(ctx, b, control[r], b.getY() * 16L);
                    if (e != null) err += "route to the pin: " + e + "; ";
                }
                if (!err.isEmpty()) return;
                near[r] = old ? (mods.eln.sim.ElectricalLoad) m.cableAt(8, 0, 8)[0] : FittingPinCases.atPin(m, control[r]);
                var farLoad = (mods.eln.sim.ElectricalLoad) m.cableAt(8, 0, old ? 6 : 4)[0];
                if (near[r] == null || farLoad == null || near[r] == farLoad) {
                    err += "the two cables are not two conductors; ";
                    return;
                }
                source[r] = TestContext.hold(r == 0 ? farLoad : near[r], mods.eln.Eln.SVU);
            }
        }

        public void measure(TestContext ctx) {
            for (var src : source) if (src != null) mods.eln.Eln.simulator.removeElectricalComponent(src);
            ctx.check("valve refit: valves and cables fit", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            ctx.line(String.format("valve refit: %d pipe after removal, points %s, mass %.6f -> %.6f kg; far cable at SVU: valve %.0f%% open, near cable %.2f V",
                pipesAfter, java.util.Arrays.toString(pointsAfter), before, after, control[0].opening() * 100, near[0].getU()));
            ctx.check("valve refit: a removed valve leaves one straight pipe", pipesAfter == 1 && java.util.Arrays.equals(pointsAfter, new int[]{0, 8, 8, 16, 8, 8}),
                pipesAfter + " " + java.util.Arrays.toString(pointsAfter));
            ctx.check("valve refit: a safety valve, a valve or a sensor clicked onto the valve is told a valve is there",
                onValve.equals("a valve is already there / a valve is already there / a valve is already there"), onValve);
            ctx.check("valve refit: the pipe holds what the halves held", before > 0 && Math.abs(after - before) < 1e-9 * before, before + " " + after);
            String which = old ? "the cable under it" : "the cable at its pin";
            ctx.check("valve signal: a cable elsewhere in the block doesn't drive the valve or " + which,
                control[0].opening() < 0.05 && Math.abs(near[0].getU()) < 0.25, control[0].opening() + " " + near[0].getU());
            ctx.check("valve signal: " + which + " drives it" + (old ? " (an old valve, pinless, by the link its save holds)" : ""), control[1].opening() > 0.95 && control[1].pin != old,
                control[1].opening() + " pin " + control[1].pin);
        }
    }

    /** An iron run pressed past its burst rating (25 bar) bursts: the weak piece goes, scorched, and the run vents to
     *  the air (Baughn: a burst vents; a player's break seals). Breaking the burst piece drops nothing. */
    static final class Burst implements TestCase {
        BlockPos a, b;

        public String id() {
            return "pipe_burst_vents";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            a = ctx.at(1, 1, 1);
            b = ctx.at(2, 1, 1);
            lay(ctx, a, 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, b, 0, 0, 8, 8, 16, 8, 8);
            for (BlockPos p : new BlockPos[]{a, b}) {
                VoxelNode n = ctx.voxelByEntity(p);
                ((PipePart) n.parts.get(0)).fluid.fill(0, 50e5, 293.15);
                mods.eln.fluid.FluidWorld.changed(n);
            }
        }

        public void measure(TestContext ctx) {
            PipePart pa = (PipePart) ctx.voxelByEntity(a).parts.get(0), pb = (PipePart) ctx.voxelByEntity(b).parts.get(0);
            ctx.check("pipe: one piece of the run burst", pa.burst ^ pb.burst, pa.burst + " " + pb.burst);
            ctx.check("pipe: the run vented to the air", pa.fluid.P() < 2e5, String.format("%.2f bar", pa.fluid.P() / 1e5));
            VoxelNode n = ctx.voxelByEntity(pa.burst ? a : b);
            n.removePart(0, true);
            var items = ctx.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(a).inflate(3));
            ctx.check("pipe: a burst piece drops nothing", items.isEmpty(), items.size() + " items");
        }
    }

    /** A riser full of water, burst at its foot, with a breather on its top, drains out of the hole (#878: it kept all of it). */
    static final class BurstFoot implements TestCase {
        BlockPos foot;
        String err;
        double before;

        public String id() {
            return "pipe_burst_foot_drains";
        }

        public int width() {
            return 3;
        }

        public int height() {
            return 6;
        }

        public int ticks() {
            return 400;
        }

        public void build(TestContext ctx) {
            foot = ctx.at(1, 1, 1);
            for (int y = 1; y <= 4; y++) {
                PipePart p = new PipePart(0, new int[]{8, 0, 8, 8, 16, 8});
                p.burst = y == 1;
                err = Laying.place(ctx.level(), ctx.at(1, y, 1), p, null);
                if (err != null) throw new IllegalStateException(err);
            }
            err = PlumbingCases.Breather.stub(ctx, ctx.at(1, 5, 1));
            var run = mods.eln.fluid.FluidWorld.nodeFor(pipe(ctx).fluid);
            run.fill(before = 0.9 * run.volume * mods.eln.sim.fluid.Water.RHO_L, mods.eln.sim.fluid.Water.P_ATM, 293.15);
        }

        PipePart pipe(TestContext ctx) {
            return (PipePart) ctx.voxelByEntity(foot).parts.get(0);
        }

        public void measure(TestContext ctx) {
            double left = mods.eln.fluid.FluidWorld.nodeFor(pipe(ctx).fluid).mWater;
            ctx.check("burst foot: the breather is on the riser", err == null, "" + err);
            ctx.check("burst foot: the foot is the burst piece", pipe(ctx).burst, "");
            ctx.check("burst foot: the riser drained", left < 0.3 * before, before + " kg, then " + left);
        }
    }

    /**
     * Fire from a hot flammable leak (Baughn 2026-11-03): an iron run of heavy oil at 430 C (over its autoignition,
     * 530 K as real heavy fuel oil's: Baughn 2026-11-10) under air past its burst rating bursts, and its jet catches;
     * the same run of diesel at 20 C (under its flash point) only sprays; gasoline at 20 C (over its flash point, under its autoignition) catches from torches beside it.
     */
    static final class LeakFire implements TestCase {
        /** 0 hot heavy oil, 1 cold diesel, 2 gasoline beside torches. */
        final int mode;
        final boolean hot;
        BlockPos a, b;

        LeakFire(int mode) {
            this.mode = mode;
            this.hot = mode != 1;
        }

        public String id() {
            return mode == 0 ? "pipe_hot_oil_leak_catches_fire" : mode == 1 ? "pipe_cold_diesel_leak_no_fire" : "pipe_gasoline_leak_catches_from_a_torch";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 120;
        }

        public void build(TestContext ctx) {
            a = ctx.at(1, 1, 1);
            b = ctx.at(2, 1, 1);
            lay(ctx, a, 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, b, 0, 0, 8, 8, 16, 8, 8);
            var reg = mods.eln.sim.fluid.SpeciesRegistry.get();
            int id = reg.id(mode == 0 ? "eln:heavy_oil" : mode == 1 ? "eln:diesel" : "eln:gasoline");
            double T = mode == 0 ? 703 : 293.15;
            if (mode == 2)   // (torches round the run: whichever way it bursts, its jet passes within reach of one)
                for (BlockPos p : new BlockPos[]{ctx.at(1, 1, 0), ctx.at(2, 1, 2), ctx.at(0, 1, 1), ctx.at(3, 1, 1)})
                    ctx.level().setBlock(p, net.minecraft.world.level.block.Blocks.TORCH.defaultBlockState(), 3);
            for (BlockPos p : new BlockPos[]{a, b}) {
                VoxelNode n = ctx.voxelByEntity(p);
                var f = ((PipePart) n.parts.get(0)).fluid;
                f.fill(0, 45e5, T);
                f.addMass(id, 0.6 * f.volume * reg.byId(id).rhoL);
                f.energy = f.energyAt(T);
                f.update();
                mods.eln.fluid.FluidWorld.changed(n);
            }
        }

        public void measure(TestContext ctx) {
            PipePart pa = (PipePart) ctx.voxelByEntity(a).parts.get(0), pb = (PipePart) ctx.voxelByEntity(b).parts.get(0);
            ctx.check("leak fire: the run burst", pa.burst || pb.burst, pa.burst + " " + pb.burst);
            var run = mods.eln.fluid.FluidWorld.nodeFor(pa.fluid);
            ctx.line(String.format("leak fire: the run at %.1f K, %.2f bar, %.3f kg", run.T(), run.P() / 1e5, run.mass()));
            int fires = 0;
            for (BlockPos p : BlockPos.betweenClosed(ctx.at(0, 0, 0), ctx.at(3, 3, 2)))
                if (ctx.level().getBlockState(p).getBlock() instanceof net.minecraft.world.level.block.BaseFireBlock) fires++;
            if (mode == 0) ctx.check("leak fire: hot heavy oil over its autoignition catches", fires > 0, fires + " fire blocks");
            else if (mode == 2) ctx.check("leak fire: gasoline over its flash point catches from a torch", fires > 0, fires + " fire blocks");
            else ctx.check("leak fire: cold diesel under its flash point only sprays", fires == 0, fires + " fire blocks");
            // (out, for the next test and the round trip)
            for (BlockPos p : BlockPos.betweenClosed(ctx.at(0, 0, 0), ctx.at(3, 3, 2)))
                if (ctx.level().getBlockState(p).getBlock() instanceof net.minecraft.world.level.block.BaseFireBlock)
                    ctx.level().setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        }
    }

    /**
     * A vent's fire needs a flow (Baughn 2026-12-12, option A: an unheated still pot of crude by a torch caught as it
     * was filled and burned on for good). Gasoline vapour at 50 C straight up off a stone block, a torch diagonally a
     * block down from the jet's base (as at lashtear's pot). Fed tick by tick as SteamJet.tick feeds it:
     * breathing (1e-6 kg/s, a minute) doesn't catch; a real flow (1e-3 kg/s, a second) does; back to breathing for 20 s
     * with the torch gone, a fire beside it doesn't relight the spot put out; and a real flow, then ten seconds of nothing
     * (a valve reseated), then a breath doesn't catch from the torch on the old flow's average.
     */
    static final class VentFireNeedsAFlow implements TestCase {
        long now = 1;

        public String id() {
            return "vent_fire_needs_a_flow";
        }

        public int width() {
            return 5;
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext ctx) {
        }

        /** kgPerS of gasoline out of e for seconds, fed every tick. */
        void flow(mods.eln.sim.fluid.FluidEdge e, double kgPerS, double seconds) {
            e.fSpecies[e.fSpecies.length - 1] = kgPerS;
            for (int i = 0; i < seconds * 20; i++) mods.eln.node.voxel.SteamJet.feed(e, now++);
        }

        static java.util.List<BlockPos> fires(TestContext ctx) {
            java.util.List<BlockPos> out = new java.util.ArrayList<>();
            for (BlockPos p : BlockPos.betweenClosed(ctx.at(0, 0, 0), ctx.at(4, 3, 2)))
                if (ctx.level().getBlockState(p).getBlock() instanceof net.minecraft.world.level.block.BaseFireBlock) out.add(p.immutable());
            return out;
        }

        static void put(TestContext ctx, BlockPos p, net.minecraft.world.level.block.Block b) {
            ctx.level().setBlock(p, b.defaultBlockState(), 3);
        }

        public void measure(TestContext ctx) {
            var level = ctx.level();
            var reg = mods.eln.sim.fluid.SpeciesRegistry.get();
            var a = new mods.eln.sim.fluid.FluidNode(1, 0, 1, true).fill(0, 1.013e5, 323.15);
            a.energy = a.energyAt(323.15);
            a.update();
            var e = new mods.eln.sim.fluid.FluidEdge(a, 0, new mods.eln.sim.fluid.FluidNode(1, 0, 1, true), 0, 1e-12);
            e.fSpecies = new double[reg.id("eln:gasoline") + 1];
            BlockPos stone = ctx.at(2, 1, 1), torch = ctx.at(3, 1, 2);
            put(ctx, stone, net.minecraft.world.level.block.Blocks.STONE);
            put(ctx, torch, net.minecraft.world.level.block.Blocks.TORCH);
            var top = new net.minecraft.world.phys.Vec3(stone.getX() + 0.5, stone.getY() + 1.0, stone.getZ() + 0.5);
            var up = new net.minecraft.world.phys.Vec3(0, 1, 0);
            ctx.line(String.format("vent fire: the vent at %.1f C", a.T() - 273.15));
            flow(e, 1e-6, 60);
            mods.eln.node.voxel.SteamJet.burn(level, top, up, 1, e);
            ctx.check("vent fire: gasoline vapour breathing out by a torch doesn't catch", fires(ctx).isEmpty(), fires(ctx).size() + " fire blocks");
            flow(e, 1e-3, 1);
            mods.eln.node.voxel.SteamJet.burn(level, top, up, 1, e);
            var caught = fires(ctx);
            ctx.check("vent fire: a real flow of it by a torch catches", !caught.isEmpty(), caught.size() + " fire blocks");
            // the torch gone, its fire put out where it caught, but a fire of its own still burning beside it (on a
            // stone a block over): back to breathing, the trickle doesn't relight the spot from it
            put(ctx, torch, net.minecraft.world.level.block.Blocks.AIR);
            BlockPos out = caught.isEmpty() ? null : caught.get(0);
            if (out != null) put(ctx, out, net.minecraft.world.level.block.Blocks.AIR);
            put(ctx, ctx.at(1, 1, 1), net.minecraft.world.level.block.Blocks.STONE);
            put(ctx, ctx.at(1, 2, 1), net.minecraft.world.level.block.Blocks.FIRE);
            boolean flame = mods.eln.node.voxel.SteamJet.flameNear(level, top, up, 1);
            flow(e, 1e-6, 20);
            mods.eln.node.voxel.SteamJet.burn(level, top, up, 1, e);
            boolean relit = out != null && level.getBlockState(out).getBlock() instanceof net.minecraft.world.level.block.BaseFireBlock;
            ctx.check("vent fire: back to breathing, its own fire beside it doesn't relight it", out != null && flame && !relit,
                out + " relit " + relit + ", a flame in reach " + flame);
            // a real flow, then ten seconds unfed (a valve reseated), then one breath by the torch
            for (BlockPos p : fires(ctx)) put(ctx, p, net.minecraft.world.level.block.Blocks.AIR);
            put(ctx, ctx.at(1, 1, 1), net.minecraft.world.level.block.Blocks.AIR);
            put(ctx, torch, net.minecraft.world.level.block.Blocks.TORCH);
            flow(e, 1e-3, 1);
            now += 200;
            flow(e, 1e-6, 0.05);
            mods.eln.node.voxel.SteamJet.burn(level, top, up, 1, e);
            ctx.check("vent fire: an old flow's average doesn't light a later trickle", fires(ctx).isEmpty(),
                fires(ctx).size() + " fire blocks; average " + e.burnKgS + " kg/s");
            for (BlockPos p : fires(ctx)) put(ctx, p, net.minecraft.world.level.block.Blocks.AIR);
            put(ctx, torch, net.minecraft.world.level.block.Blocks.AIR);
        }
    }

    /**
     * Viscosity in Jade (design-398 6 A, thick liquid crawling through a pipe read as a bug): three separate runs, cold
     * heavy oil (thick: the line fourth, in the headline, with the fix), diesel (thin: after the liquid) and steam (no
     * line: gas); an iron tank of cold heavy oil (fourth too, after its liquid line); a pipe sensor on a wall, piped to a
     * run of diesel (under its three lines).
     */
    static final class JadeViscosity implements TestCase {
        BlockPos oil, diesel, steam, tankAt, sensorAt, sensorRun;
        mods.eln.oil.TankElement tank;
        String sensorErr;

        public String id() {
            return "pipe_jade_viscosity";
        }

        public int width() {
            return 6;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            oil = ctx.at(1, 1, 1);
            diesel = ctx.at(3, 1, 1);
            steam = ctx.at(5, 1, 1);
            var reg = mods.eln.sim.fluid.SpeciesRegistry.get();
            for (BlockPos p : new BlockPos[]{oil, diesel, steam}) lay(ctx, p, 0, 0, 8, 8, 16, 8, 8);
            for (BlockPos p : new BlockPos[]{oil, diesel}) {
                VoxelNode n = ctx.voxelByEntity(p);
                var f = ((PipePart) n.parts.get(0)).fluid;
                int id = reg.id(p == oil ? "eln:heavy_oil" : "eln:diesel");
                f.fill(0, 1e5, 293.15);
                f.addMass(id, 0.6 * f.volume * reg.byId(id).rhoL);
                f.energy = f.energyAt(293.15);
                f.update();
                mods.eln.fluid.FluidWorld.changed(n);
            }
            steam(ctx, steam);
            tankAt = ctx.at(1, 1, 4);
            tank = (mods.eln.oil.TankElement) ctx.placeTransparent(PlumbingCases.IRON_TANK, tankAt);
            ctx.after(2, () -> {
                var v = tank.vessel;
                mods.eln.sim.fluid.EaUnits.add(v, reg.id("eln:heavy_oil"), 0.3 * v.volume * reg.byId(reg.id("eln:heavy_oil")).rhoL, 293.15, false);
                v.update();
            });
            // (a pipe sensor on a wall, as pipe_transmitter_wall_temperature, its run full of diesel)
            sensorAt = ctx.at(4, 1, 4);
            sensorRun = ctx.at(5, 1, 4);
            ctx.floor(sensorAt.north());
            sensorErr = mods.eln.node.voxel.PipeSensorItem.placeDeviceForTests(ctx.level(), sensorAt.north(), net.minecraft.core.Direction.SOUTH,
                new net.minecraft.world.phys.Vec3(sensorAt.getX() + 0.5, sensorAt.getY() + 0.5, sensorAt.getZ()), mods.eln.node.voxel.PipeSensorPart.TEMPERATURE, ctx.player());
            if (sensorErr != null) return;
            int[] port = PipeTransmitterCases.device(ctx, sensorAt).port();
            sensorErr = ctx.voxelByEntity(sensorAt).addPart(new PipePart(0, new int[]{port[0], port[1], port[2], 16, port[1], port[2]}));
            lay(ctx, sensorRun, 0, 0, port[1], port[2], 16, port[1], port[2]);
            for (BlockPos p : new BlockPos[]{sensorAt, sensorRun}) {
                VoxelNode n = ctx.voxelByEntity(p);
                for (var part : n.parts)
                    if (part instanceof PipePart pp) {
                        var f = pp.fluid;
                        int id = reg.id("eln:diesel");
                        f.fill(0, 1e5, 293.15);
                        f.addMass(id, 0.6 * f.volume * reg.byId(id).rhoL);
                        f.energy = f.energyAt(293.15);
                        f.update();
                    }
                mods.eln.fluid.FluidWorld.changed(n);
            }
        }

        public void measure(TestContext ctx) {
            var t = tank.getWaila();
            var tk = new java.util.ArrayList<>(t.keySet());
            String visc = mods.eln.i18n.I18N.tr("Viscosity");
            ctx.check("tank viscosity: cold heavy oil is thick, fourth in its Jade headline after Liquid", tk.indexOf(mods.eln.i18n.I18N.tr("Liquid")) == 2
                && tk.indexOf(visc) == 3 && t.get(visc).startsWith("thick heavy oil, "), "" + t);
            ctx.check("pipe sensor viscosity: placed, piped to a run", sensorErr == null, "" + sensorErr);
            if (sensorErr == null) {
                var w = PipeTransmitterCases.device(ctx, sensorAt).getWaila();
                var wk = new java.util.ArrayList<>(w.keySet());
                ctx.check("pipe sensor viscosity: its run's diesel, under its three lines", wk.indexOf(visc) == 3
                    && w.get(visc).startsWith("thin diesel, "), "" + w);
            }
            var o = ctx.voxelByEntity(oil).getWaila(false, 0);
            var d = ctx.voxelByEntity(diesel).getWaila(true, 0);
            var s = ctx.voxelByEntity(steam).getWaila(false, 0);
            ctx.line("pipe viscosity: heavy oil " + o + "; diesel " + d + "; steam " + s);
            var ok = new java.util.ArrayList<>(o.keySet());
            var dk = new java.util.ArrayList<>(d.keySet());
            ctx.check("pipe viscosity: cold heavy oil is thick, fourth in Jade (its headline), with the fix", ok.indexOf(visc) == 3
                && o.get(visc).startsWith("thick heavy oil, ") && o.get(visc).endsWith("heat or dilute"), "" + o);
            ctx.check("pipe viscosity: diesel is thin, in details after the liquid", dk.indexOf(visc) == dk.indexOf(mods.eln.i18n.I18N.tr("Liquid")) + 1
                && d.get(visc).startsWith("thin diesel, ") && d.get(visc).contains(" mPa s, "), "" + d);
            ctx.check("pipe viscosity: none for steam", !s.containsKey(visc), "" + s);
            // (how full: a tank's Liquid line, without the details key; Baughn 2026-12-27)
            String liquid = mods.eln.i18n.I18N.tr("Liquid");
            double share = mods.eln.fluid.FluidWorld.nodeFor(((PipePart) ctx.voxelByEntity(oil).parts.get(0)).fluid).liquidVolume()
                / mods.eln.fluid.FluidWorld.nodeFor(((PipePart) ctx.voxelByEntity(oil).parts.get(0)).fluid).volume;
            ctx.check("pipe fill: 60 % of heavy oil reads so, third in Jade's headline", ok.indexOf(liquid) == 2 && Math.abs(share - 0.6) < 0.02
                && o.get(liquid).endsWith(" mB, " + mods.eln.misc.Utils.plotPercent(share)), share + " " + o);
            ctx.check("pipe fill: no line for steam, but in its details", !s.containsKey(liquid)
                && ctx.voxelByEntity(steam).getWaila(true, 0).containsKey(liquid), "" + s);
        }
    }

    /** Pipe kits in the crafting grid: plates make a block of pipe; kits merge; a kit splits in halves. */
    static final class KitCrafting implements TestCase {
        public String id() {
            return "pipe_kit_crafting";
        }

        public int width() {
            return 2;
        }

        public int ticks() {
            return 1;
        }

        static ItemStack craft(TestContext ctx, int w, int h, ItemStack... items) {
            var in = net.minecraft.world.item.crafting.CraftingInput.of(w, h, java.util.Arrays.asList(items));
            var level = ctx.level();
            var r = level.getServer().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, in, level);
            return r.map(x -> x.value().assemble(in)).orElse(ItemStack.EMPTY);
        }

        static java.util.List<ItemStack> remaining(TestContext ctx, int w, int h, ItemStack... items) {
            var in = net.minecraft.world.item.crafting.CraftingInput.of(w, h, java.util.Arrays.asList(items));
            var level = ctx.level();
            var r = level.getServer().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, in, level);
            return r.map(x -> (java.util.List<ItemStack>) x.value().getRemainingItems(in)).orElse(java.util.List.of());
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            // (a full iron kit: since stock (2026-12-05, the pipe bender) 16384 voxels of iron pipe, not 1024)
            final int C = PipeKitItem.CAPACITY / mods.eln.node.voxel.PipeSpec.IRON.stockPerVoxel();
            ItemStack plate = mods.eln.Eln.findItemStack("Iron Plate");
            ItemStack k = craft(ctx, 2, 1, plate.copy(), plate.copy());
            ctx.check("pipe: 2 iron plates make an iron kit of one block (16 voxels)", k.getItem() == mods.eln.registry.ElnRegistry.PIPE_KIT_IRON.get()
                && PipeKitItem.voxelsOf(k) == 16, k + " " + PipeKitItem.voxelsOf(k));
            ItemStack alloy = mods.eln.Eln.findItemStack("Alloy Plate");
            // alloy pipe comes only from the 230V Pipe Bender (Baughn 2026-12-06): no hand recipe, no plates clicked into a kit
            ItemStack k3 = craft(ctx, 3, 1, alloy.copy(), alloy.copy(), alloy.copy());
            ItemStack k4 = craft(ctx, 2, 1, PipeKitItem.kitVoxels(1, 16), alloy.copy());
            ctx.check("pipe: alloy plates make no alloy kit by hand, alone or with an alloy kit", !(k3.getItem() instanceof PipeKitItem)
                && !(k4.getItem() instanceof PipeKitItem) && mods.eln.node.voxel.PipeKitRecipes.FromPlates.use(List.of(alloy.copy())) == null, k3 + " / " + k4);
            ItemStack akit = PipeKitItem.kitVoxels(1, 16), aplates = alloy.copyWithCount(4);
            var abox = new net.minecraft.world.SimpleContainer(1);
            abox.setItem(0, akit);
            boolean clicked = akit.getItem().overrideOtherStackedOnMe(akit, aplates, new net.minecraft.world.inventory.Slot(abox, 0, 0, 0),
                net.minecraft.world.inventory.ClickAction.PRIMARY, ctx.player(), null);
            ctx.check("pipe: alloy plates clicked onto an alloy kit don't go in", !clicked && aplates.getCount() == 4 && PipeKitItem.voxelsOf(akit) == 16,
                clicked + " " + aplates.getCount() + " " + PipeKitItem.voxelsOf(akit));
            ItemStack m = craft(ctx, 2, 1, PipeKitItem.kitVoxels(0, 16), PipeKitItem.kitVoxels(0, 40));
            ctx.check("pipe: two iron kits merge (16 + 40)", PipeKitItem.voxelsOf(m) == 56, "" + PipeKitItem.voxelsOf(m));
            ItemStack mix = craft(ctx, 2, 1, PipeKitItem.kitVoxels(0, 16), PipeKitItem.kitVoxels(1, 16));
            ctx.check("pipe: iron and alloy kits don't merge", mix.isEmpty() || !(mix.getItem() instanceof PipeKitItem), "" + mix);
            // a lone kit gives a plate back, as a cable kit gives a coil (Baughn: not halves), for what a plate puts in on a
            // pipe bender: the most any route puts in, so plates bent and unrolled never come back more
            ItemStack back = craft(ctx, 1, 1, PipeKitItem.kitVoxels(1, 33));
            var rest = remaining(ctx, 1, 1, PipeKitItem.kitVoxels(1, 33));
            ctx.check("pipe: an alloy kit gives an alloy plate back and keeps the rest (33 voxels less 24: 9 stay)", mods.eln.node.voxel.PipeKitRecipes.plateTier(back) == 1 && back.getCount() == 1
                && rest.size() == 1 && PipeKitItem.voxelsOf(rest.get(0)) == 9, back + " / " + rest);
            for (int t = 0; t < 2; t++) {
                var left = mods.eln.node.voxel.PipeKitRecipes.ToPlates.INSTANCE.getRemainingItems(net.minecraft.world.item.crafting.CraftingInput.of(1, 1,
                    List.of(PipeKitItem.kit(t, 10000)))).get(0);
                ctx.check("pipe: unrolling takes the stock a plate puts in on a pipe bender (tier " + t + ")",
                    PipeKitItem.length(left) == 10000 - mods.eln.node.voxel.PipeKitRecipes.BENDER_STOCK_PER_PLATE[t], "" + PipeKitItem.length(left));
            }
            ItemStack back16 = craft(ctx, 3, 3, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, PipeKitItem.kitVoxels(0, 16),
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
            var rest16 = remaining(ctx, 3, 3, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, PipeKitItem.kitVoxels(0, 16),
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
            ctx.check("pipe: a one-block iron kit gives a plate and keeps 4 voxels (in a 3x3 grid)", mods.eln.node.voxel.PipeKitRecipes.plateTier(back16) == 0 && back16.getCount() == 1
                && rest16.stream().mapToInt(PipeKitItem::voxelsOf).sum() == 4, back16 + " / " + rest16);
            ItemStack short8 = craft(ctx, 1, 1, PipeKitItem.kitVoxels(0, 8));
            ctx.check("pipe: a kit under a plate's stock gives nothing back", short8.isEmpty() || !(mods.eln.node.voxel.PipeKitRecipes.plateTier(short8) >= 0), "" + short8);
            // kits top up (Baughn: pipe kits as cable kits, by the same code): 63 + 2 blocks give a full kit, 1 block stays
            ItemStack full = craft(ctx, 2, 1, PipeKitItem.kitVoxels(0, C - 16), PipeKitItem.kitVoxels(0, 32));
            var left = remaining(ctx, 2, 1, PipeKitItem.kitVoxels(0, C - 16), PipeKitItem.kitVoxels(0, 32));
            ctx.check("pipe: a block short of full + 2 blocks top up to a full kit, 1 block stays", PipeKitItem.voxelsOf(full) == C
                && left.size() == 2 && left.get(0).isEmpty() && PipeKitItem.voxelsOf(left.get(1)) == 16, PipeKitItem.voxelsOf(full) + " / " + left);
            ItemStack cfull = craft(ctx, 2, 1, mods.eln.node.voxel.CableKitItem.kit(0, 1000), mods.eln.node.voxel.CableKitItem.kit(0, 100));
            var cleft = remaining(ctx, 2, 1, mods.eln.node.voxel.CableKitItem.kit(0, 1000), mods.eln.node.voxel.CableKitItem.kit(0, 100));
            ctx.check("cable: 1000 + 100 voxels top up to a full kit, 76 stay", mods.eln.node.voxel.KitItem.length(cfull) == 1024
                && cfull.getItem() instanceof mods.eln.node.voxel.CableKitItem && cleft.size() == 2 && mods.eln.node.voxel.KitItem.length(cleft.get(1)) == 76,
                cfull + " / " + cleft);
            ItemStack none = craft(ctx, 2, 1, PipeKitItem.kitVoxels(0, C), PipeKitItem.kitVoxels(0, 32));
            ctx.check("pipe: a full kit and another don't merge (nothing to top up)", none.isEmpty() || !(none.getItem() instanceof PipeKitItem), "" + none);
            // shift-click in a crafting table: the full kit (the rest stays: its plates are another item, so the loop stops)
            var shift = shiftCraft(ctx, PipeKitItem.kitVoxels(0, C - 16), PipeKitItem.kitVoxels(0, 32));
            ctx.check("pipe: shift-click a block short of full + 2 blocks: a full kit, the block left over stays in the grid", shift.equals("kits [" + C + "] plates 0 grid [16]"), shift);
            // plates to kits by shift-click, the path the dup took (Lashtear 2026-11-28): every craft takes a plate a slot
            // and its kit pours into the one before, so 2 x 10 iron plates are one 10-block kit and nothing more (alloy plates
            // were the case until they stopped making kits by hand, 2026-12-06)
            ItemStack i10 = plate.copyWithCount(10);
            var bulk = shiftCraft(ctx, i10.copy(), i10.copy());
            ctx.check("pipe: shift-click 2 slots of 10 iron plates: one 10-block kit, no plate left", bulk.equals("kits [160] plates 0 grid []"), bulk);
            var single = shiftCraft(ctx, plate.copyWithCount(32), plate.copyWithCount(64));
            ctx.check("pipe: shift-click 32 and 64 plates: 32 blocks in one kit (the rest can't make a block alone)", single.equals("kits [512] plates 0 grid []"), single);
            // kits in a chest merge as it closes; a result slot's kit is no storage and stays
            var chest = new net.minecraft.world.inventory.ChestMenu(net.minecraft.world.inventory.MenuType.GENERIC_9x1, 9, ctx.player().getInventory(),
                new net.minecraft.world.SimpleContainer(9), 1);
            chest.getSlot(1).set(PipeKitItem.kitVoxels(0, 100));
            chest.getSlot(5).set(PipeKitItem.kitVoxels(1, 60));
            chest.getSlot(7).set(PipeKitItem.kitVoxels(0, C - 24));
            mods.eln.node.voxel.KitItem.closing(ctx.player(), chest.slots);
            ctx.check("kits merge: a chest's kits of a kind are one as it closes (the rest stays; other metals apart)",
                PipeKitItem.voxelsOf(chest.getSlot(1).getItem()) == C && PipeKitItem.voxelsOf(chest.getSlot(7).getItem()) == 76 && PipeKitItem.voxelsOf(chest.getSlot(5).getItem()) == 60,
                PipeKitItem.voxelsOf(chest.getSlot(1).getItem()) + " " + PipeKitItem.voxelsOf(chest.getSlot(7).getItem()));
            var table = new net.minecraft.world.inventory.CraftingMenu(9, ctx.player().getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.create(ctx.level(), BlockPos.ZERO));
            table.getSlot(1).set(PipeKitItem.kitVoxels(0, 16));
            table.getSlot(2).set(PipeKitItem.kitVoxels(0, 16));
            table.slotsChanged(table.getSlot(1).container);
            mods.eln.node.voxel.KitItem.closing(ctx.player(), table.slots);
            ctx.check("kits merge: a crafting table's result and grid are left alone",
                PipeKitItem.voxelsOf(table.getSlot(0).getItem()) == 32 && PipeKitItem.voxelsOf(table.getSlot(1).getItem()) == 16 && PipeKitItem.voxelsOf(table.getSlot(2).getItem()) == 16,
                PipeKitItem.voxelsOf(table.getSlot(0).getItem()) + " " + PipeKitItem.voxelsOf(table.getSlot(1).getItem()) + " " + PipeKitItem.voxelsOf(table.getSlot(2).getItem()));
            // a kit in a crafting grid isn't topped up in place: by a stack clicked on it, a kit clicked on it, or a kit
            // shift-clicked toward it. The result shown would stay, and taking it doubled the stacks beside it
            var fp2 = net.neoforged.neoforge.common.util.FakePlayerFactory.get(ctx.level(),
                new com.mojang.authlib.GameProfile(java.util.UUID.fromString("e1a0c0de-0000-4000-8000-00000000c0df"), "eln_kit_grid"));
            fp2.getInventory().clearContent();
            var grid = new net.minecraft.world.inventory.CraftingMenu(10, fp2.getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.create(ctx.level(), BlockPos.ZERO));
            grid.getSlot(1).set(PipeKitItem.kitVoxels(0, 1008));
            grid.getSlot(2).set(plate.copyWithCount(64));
            grid.getSlot(3).set(plate.copyWithCount(64));
            grid.slotsChanged(grid.getSlot(1).container);
            ItemStack inGrid = grid.getSlot(1).getItem(), loose = plate.copyWithCount(5), other = PipeKitItem.kitVoxels(0, 16);
            var noCarry = net.minecraft.world.entity.SlotAccess.of(() -> ItemStack.EMPTY, x -> { });
            boolean c1 = inGrid.getItem().overrideOtherStackedOnMe(inGrid, loose, grid.getSlot(1), net.minecraft.world.inventory.ClickAction.PRIMARY, fp2, noCarry);
            boolean c2 = inGrid.getItem().overrideOtherStackedOnMe(inGrid, other, grid.getSlot(1), net.minecraft.world.inventory.ClickAction.PRIMARY, fp2, noCarry);
            boolean c3 = mods.eln.node.voxel.KitItem.pourIntoSlotsOf(grid, other, 1, 10, false);
            grid.clicked(0, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, fp2);
            ctx.check("kits merge: a kit in a crafting grid is not topped up in place, and taking the result leaves 63 plates",
                !c1 && !c2 && !c3 && PipeKitItem.voxelsOf(other) == 16 && loose.getCount() == 5 && PipeKitItem.voxelsOf(grid.getCarried()) == 1024
                    && grid.getSlot(2).getItem().getCount() == 63,
                c1 + " " + c2 + " " + c3 + " carried " + PipeKitItem.voxelsOf(grid.getCarried()) + " plates " + grid.getSlot(2).getItem().getCount());
            grid.setCarried(ItemStack.EMPTY);
            fp2.getInventory().clearContent();
            // kit clicked on kit in a chest pours
            ItemStack held = PipeKitItem.kitVoxels(0, 20);
            boolean c4 = held.getItem().overrideStackedOnOther(held, chest.getSlot(7), net.minecraft.world.inventory.ClickAction.PRIMARY, ctx.player());
            ctx.check("kits merge: a kit clicked onto a kit in a chest pours into it", c4 && held.isEmpty() && PipeKitItem.voxelsOf(chest.getSlot(7).getItem()) == 96,
                c4 + " " + held + " " + PipeKitItem.voxelsOf(chest.getSlot(7).getItem()));
            // the Toolbag holds one kit of a kind
            ItemStack bag = new ItemStack(mods.eln.registry.ElnRegistry.TOOLBAG.get());
            var bm = mods.eln.node.voxel.ToolbagMenu.forTests(ctx.player().getInventory(), bag, 0);
            bm.getSlot(0).set(PipeKitItem.kitVoxels(0, 48));
            bm.getSlot(3).set(PipeKitItem.kitVoxels(0, 32));
            ctx.check("kits merge: two kits of a kind put in the Toolbag are one", PipeKitItem.voxelsOf(bm.getSlot(0).getItem()) == 80 && bm.getSlot(3).getItem().isEmpty()
                && PipeKitItem.voxelsOf(mods.eln.node.voxel.ToolbagItem.contents(bag).get(0)) == 80, PipeKitItem.voxelsOf(bm.getSlot(0).getItem()) + " " + bm.getSlot(3).getItem());
            var unroll = shiftCraft(ctx, PipeKitItem.kitVoxels(0, 40));
            ctx.check("pipe: shift-click a 2.5-block kit: 3 plates (960 stock each), a quarter block stays", unroll.equals("kits [] plates 3 grid [4]"), unroll);
        }

        /** Shift-click the result of a crafting table holding items (from slot 1): "kits [lengths] plates n grid [kit lengths]". */
        static String shiftCraft(TestContext ctx, ItemStack... items) {
            var fp = net.neoforged.neoforge.common.util.FakePlayerFactory.get(ctx.level(),
                new com.mojang.authlib.GameProfile(java.util.UUID.fromString("e1a0c0de-0000-4000-8000-00000000c0de"), "eln_kit_shift"));
            fp.getInventory().clearContent();
            var cm = new net.minecraft.world.inventory.CraftingMenu(8, fp.getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.create(ctx.level(), BlockPos.ZERO));
            for (int i = 0; i < items.length; i++) cm.getSlot(1 + i).set(items[i]);
            cm.slotsChanged(cm.getSlot(1).container);
            cm.clicked(0, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, fp);
            var inv = new java.util.ArrayList<Integer>();
            int plates = 0;
            for (int i = 0; i < fp.getInventory().getContainerSize(); i++) {
                var s = fp.getInventory().getItem(i);
                if (s.getItem() instanceof PipeKitItem) inv.add(PipeKitItem.voxelsOf(s));
                else if (s.getItem() instanceof mods.eln.node.voxel.KitItem) inv.add(mods.eln.node.voxel.KitItem.length(s));
                else if (mods.eln.node.voxel.PipeKitRecipes.plateTier(s) >= 0) plates += s.getCount();
            }
            var grid = new java.util.ArrayList<Integer>();
            for (int i = 1; i <= 9; i++)
                if (cm.getSlot(i).getItem().getItem() instanceof PipeKitItem) grid.add(PipeKitItem.voxelsOf(cm.getSlot(i).getItem()));
                else if (cm.getSlot(i).getItem().getItem() instanceof mods.eln.node.voxel.KitItem) grid.add(mods.eln.node.voxel.KitItem.length(cm.getSlot(i).getItem()));
            fp.getInventory().clearContent();
            return "kits " + inv + " plates " + plates + " grid " + grid;
        }
    }

    /** Two pipes crossing one block at different heights; a third that would cut through one is refused; taking one out
     *  leaves the other and drops its length as a kit. */
    static final class TwoPipesOneBlock implements TestCase {
        BlockPos at;
        String refused;
        boolean emptyAfterFirst, emptyAfterSecond;
        int partsLeft, dropped;

        public String id() {
            return "pipe_two_in_one_block";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext ctx) {
            at = ctx.at(1, 1, 1);
            lay(ctx, at, 0, 0, 4, 8, 16, 4, 8);                       // along x, low
            lay(ctx, at, 1, 8, 12, 0, 8, 12, 16);                     // along z, high (alloy)
            refused = Laying.place(ctx.level(), at, new PipePart(0, new int[]{8, 4, 0, 8, 4, 16}), null);
            VoxelNode n = ctx.voxelByEntity(at);
            int low = n.partAt(0.5, 4 / 16.0, 0.5);
            emptyAfterFirst = n.removePart(low, true);
            partsLeft = n.parts.size();
        }

        public void measure(TestContext ctx) {
            var items = ctx.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(2));
            for (var it : items) dropped += PipeKitItem.voxelsOf(it.getItem());
            ctx.check("pipe: a crossing pipe at another height fits; one through the first is refused", refused != null, "" + refused);
            ctx.check("pipe: taking the low pipe out leaves the high one", !emptyAfterFirst && partsLeft == 1, partsLeft + " left");
            ctx.check("pipe: it drops as a kit of its length (16 voxels)", dropped == 16, dropped + " voxels dropped");
            for (var it : items) it.discard();
        }
    }

    /**
     * The live route preview of a pipe kit (Baughn: pipes didn't show while picking waypoints; AdventurAgent saw none
     * drawn): from the top of an upright pipe to an air cell three blocks on, the preview has the pipe's boxes.
     */
    static final class PipeRoutePreview implements TestCase {
        String result = "not run";
        boolean ok;

        public String name() {
            return "pipe kit: the live route preview has the pipe";
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext ctx) {
            var level = ctx.level();
            String err = mods.eln.node.voxel.Laying.place(level, ctx.at(1, 1, 1), new mods.eln.node.voxel.PipePart(0, new int[]{8, 0, 8, 8, 16, 8}), null);
            var a = mods.eln.node.voxel.PipePlacer.portAtForTests(level, ctx.at(1, 1, 1), net.minecraft.core.Direction.UP);
            if (err != null || a == null) {
                result = "setup: " + err + " port " + a;
                return;
            }
            BlockPos at = ctx.at(4, 2, 1);
            var end = new mods.eln.node.voxel.PipeRouter.End(at.getX() * 16L + 8, at.getY() * 16L + 8, at.getZ() * 16L + 8, -1);
            try {
                var ans = mods.eln.node.voxel.KitPreview.pipeAnswerForTests(level, 0, a, end);
                result = ans.ok() + " " + ans.boxes().size() + " boxes: " + ans.message();
                ok = ans.ok() && ans.boxes().size() >= 2;
            } catch (RuntimeException e) {
                result = "threw " + e;
            }
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe preview: a route with boxes", ok, result);
        }
    }

    /**
     * A kit's length isn't damage (a player's report via Baughn: an Occultism blacksmith familiar repaired cable kits
     * full): kits can't be damaged or repaired, a kit from before (its length as damage) still reads right, and changing
     * it moves the length into the kit's data.
     */
    static final class KitLengthNotDamage implements TestCase {
        String result = "";
        boolean ok;

        public String name() {
            return "kits keep their length in data, not damage";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
            ItemStack pipe = PipeKitItem.kitVoxels(0, 100);
            ItemStack cable = mods.eln.node.voxel.CableKitItem.kit(1, 40);
            // a kit saved before: damage 1000 of 1024 = 24 voxels
            ItemStack old = new ItemStack(mods.eln.registry.ElnRegistry.CABLE_KITS.get(1).get());
            old.set(net.minecraft.core.component.DataComponents.DAMAGE, 1000);
            int oldLen = mods.eln.node.voxel.KitItem.length(old);
            mods.eln.node.voxel.KitItem.setLength(old, oldLen + 16);
            result = "pipe " + PipeKitItem.voxelsOf(pipe) + " damageable " + pipe.isDamageableItem() + ", cable " + mods.eln.node.voxel.KitItem.length(cable)
                + " damageable " + cable.isDamageableItem() + ", old " + oldLen + " -> " + mods.eln.node.voxel.KitItem.length(old)
                + " damage left " + old.has(net.minecraft.core.component.DataComponents.DAMAGE);
            ok = PipeKitItem.voxelsOf(pipe) == 100 && !pipe.isDamageableItem() && mods.eln.node.voxel.KitItem.length(cable) == 40 && !cable.isDamageableItem()
                && oldLen == 24 && mods.eln.node.voxel.KitItem.length(old) == 40 && !old.has(net.minecraft.core.component.DataComponents.DAMAGE);
        }

        public void measure(TestContext ctx) {
            ctx.check("kits: length in data, not damage; old kits read right", ok, result);
        }
    }

    /**
     * A physics bug: water was soft (bulk modulus 2e7 Pa): a liquid-full pipe took 1.4 x its volume at ~95 bar. At water's
     * own ~2 GPa a full pipe pushed by a 50 bar reservoir holds under 1 % more than it should.
     */
    static final class LiquidStaysIncompressible implements TestCase {
        mods.eln.sim.fluid.FluidDevice fx;
        mods.eln.sim.fluid.FluidNode pipe;

        public String id() {
            return "liquid_full_pipe_incompressible";
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            BlockPos p = ctx.at(4, 1, 1);
            lay(ctx, p, 1, 0, 8, 8, 16, 8, 8);   // (one alloy block, its east end shut)
            VoxelNode n = ctx.voxelByEntity(p);
            for (VoxelPart part : n.parts) if (part instanceof PipePart q) pipe = q.fluid;
            pipe.fill(0.97 * pipe.volume * mods.eln.sim.fluid.Water.RHO_L, mods.eln.sim.fluid.Water.P_ATM, 293.15);
            var src = new mods.eln.sim.fluid.FluidNode(1.0, p.getY(), 1.0, false).fill(0.7 * mods.eln.sim.fluid.Water.RHO_L, 50e5, 293.15);
            List<mods.eln.sim.fluid.FluidDevice.FluidPort> ports = List.of(
                new mods.eln.sim.fluid.FluidDevice.FluidPort(src, p.west().asLong(), 5, 0.5, 2 * PipeSpec.ALLOY.kPerBlock() * 16));
            Object level = n.fluidLevel();
            fx = new mods.eln.sim.fluid.FluidDevice() {
                public Object fluidLevel() {
                    return level;
                }

                public List<FluidPort> fluidPorts() {
                    return ports;
                }
            };
            mods.eln.fluid.FluidWorld.add(fx);
        }

        public void measure(TestContext ctx) {
            mods.eln.fluid.FluidWorld.remove(fx);
            double full = pipe.mWater / (pipe.volume * mods.eln.sim.fluid.Water.RHO_L);
            ctx.line(String.format("liquid-full pipe on a 50 bar reservoir: %.4f of its volume, %.1f bar", full, pipe.P() / 1e5));
            ctx.check("liquid-full: under 1 % over its volume", full < 1.01, String.format("%.4f", full));
            ctx.check("liquid-full: at about the reservoir's pressure (40-60 bar)", pipe.P() > 40e5 && pipe.P() < 60e5, String.format("%.1f bar", pipe.P() / 1e5));
        }
    }

    /**
     * A prescribed flow (FluidDevice.Flow, inside the fluid step): a test device's air source at 400 K into the middle of a
     * sealed three-block run of iron pipe. The run gains exactly what the flow delivered, rate x the time stepped, also
     * across a forced rebuild of the networks halfway (a lump written by hand between steps was lost at one); the flow is
     * no edge of the run's (FluidWorld.edgesOf: the run reads as unpiped) but is in flowsOf.
     */
    static final class FlowSourceSurvivesRebuild implements TestCase {
        BlockPos a, b, c;
        mods.eln.sim.fluid.FluidDevice dev;
        mods.eln.sim.fluid.FluidDevice.Flow flow;
        double m0, rate, sent, sentJ, time;
        int steps, edgesSeen = -1, flowsSeen = -1;

        public String id() {
            return "pipe_flow_source_survives_rebuild";
        }

        public int width() {
            return 5;
        }

        public int ticks() {
            return 100;
        }

        double mass(TestContext ctx) {
            double m = 0;
            for (BlockPos p : new BlockPos[]{a, b, c})
                for (VoxelPart part : ctx.voxelByEntity(p).parts) if (part instanceof PipePart q) m += q.fluid.mWater + q.fluid.mAir;
            return m;
        }

        public void build(TestContext ctx) {
            a = ctx.at(1, 1, 1);
            b = ctx.at(2, 1, 1);
            c = ctx.at(3, 1, 1);
            lay(ctx, a, 0, 4, 8, 8, 16, 8, 8);   // (capped at x 4 and at the far block's x 12)
            lay(ctx, b, 0, 0, 8, 8, 16, 8, 8);
            lay(ctx, c, 0, 0, 8, 8, 12, 8, 8);
            mods.eln.sim.fluid.FluidNode mid = null;
            for (BlockPos p : new BlockPos[]{a, b, c})
                for (VoxelPart part : ctx.voxelByEntity(p).parts)
                    if (part instanceof PipePart q) {
                        q.fluid.fill(0, mods.eln.sim.fluid.Water.P_ATM, 293.15);
                        if (p == b) mid = q.fluid;
                    }
            m0 = mass(ctx);
            // (half the run's air again over the test: about 1.6 bar at the end, well under any burst)
            rate = 0.5 * m0 / (ticks() * 0.05);
            flow = mods.eln.sim.fluid.FluidDevice.Flow.source(mid, 0.5, mods.eln.sim.fluid.SpeciesRegistry.AIR, 400);
            flow.rate = rate;
            var flows = List.of(flow);
            Object level = ctx.voxelByEntity(b).fluidLevel();
            dev = new mods.eln.sim.fluid.FluidDevice() {
                public Object fluidLevel() {
                    return level;
                }

                public List<FluidPort> fluidPorts() {
                    return List.of();
                }

                public List<Flow> fluidFlows() {
                    return flows;
                }

                public void afterFluidStep(double dt) {
                    steps++;
                    time += dt;
                    sent += flow.delivered * dt;
                    sentJ += flow.deliveredW * dt;
                    if (steps == ticks() / 2) {
                        edgesSeen = mods.eln.fluid.FluidWorld.edgesOf(flow.node).size();
                        flowsSeen = mods.eln.fluid.FluidWorld.flowsOf(flow.node).size();
                        mods.eln.fluid.FluidWorld.changed(this);   // (a forced rebuild before the next step)
                    }
                }
            };
            mods.eln.fluid.FluidWorld.add(dev);
        }

        public void measure(TestContext ctx) {
            mods.eln.fluid.FluidWorld.remove(dev);
            double gained = mass(ctx) - m0, h = mods.eln.sim.fluid.Water.hAir(400);
            ctx.line(String.format("flow source: %d steps, %.6g s; asked %.6g kg, delivered %.6g kg, the run gained %.6g kg (%.3g relative); %.6g J/kg carried (hAir %.6g); run at %.3f bar",
                steps, time, rate * time, sent, gained, (gained - sent) / sent, sentJ / sent, h, mods.eln.fluid.FluidWorld.nodeFor(flow.node).P() / 1e5));
            ctx.check("flow source: it ran every step", steps >= ticks() - 2, steps + " steps");
            ctx.check("flow source: the run gained what it delivered (to 1e-9), across a rebuild", Math.abs(gained - sent) < 1e-9 * sent,
                String.format("%.9g vs %.9g kg", gained, sent));
            ctx.check("flow source: it delivered its rate x the time stepped (to 1e-9)", Math.abs(sent - rate * time) < 1e-9 * sent,
                String.format("%.9g vs %.9g kg", sent, rate * time));
            ctx.check("flow source: each kg carried air's enthalpy at 400 K", Math.abs(sentJ / sent - h) < 1e-6 * h, String.format("%.6g J/kg", sentJ / sent));
            ctx.check("flow source: no edge of the run's (edgesOf), one flow (flowsOf)", edgesSeen == 0 && flowsSeen == 1, edgesSeen + " / " + flowsSeen);
        }
    }
}
