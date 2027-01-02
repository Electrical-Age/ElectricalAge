package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.voxel.PipeSensorPart;
import mods.eln.node.voxel.ValvePart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.oil.InlinePumpElement;
import mods.eln.oil.TankElement;
import mods.eln.sim.IProcess;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;
import net.minecraft.core.BlockPos;

import java.util.List;

import static mods.eln.gametest.cases.Wp11Cases.SOURCE;

/**
 * The shaft redo's plumbing (Baughn 2026-10-29): tanks, the inline pump, the pressure valve, the steam quality sensor.
 */
public final class PlumbingCases {
    private PlumbingCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new TankSeparates());
        cases.add(new PumpMovesWater(false));
        cases.add(new PumpMovesWater(true));
        cases.add(new PumpMovesWater(false, true));
        cases.add(new RebuildAskedMidStep(RebuildAskedMidStep.OWN_STEP));
        cases.add(new RebuildAskedMidStep(RebuildAskedMidStep.IN_STEP));
        cases.add(new RebuildAskedMidStep(RebuildAskedMidStep.AFTER_STEP));
        cases.add(new PressureValve(ValvePart.REDUCING));
        cases.add(new PressureValve(ValvePart.RELIEF));
        cases.add(new QualitySensor());
        cases.add(new TankBox());
        cases.add(new TankBoxSplits());
        cases.add(new TankBoxOverFullReloads());
        cases.add(new TankHealsOnLoad());
        cases.add(new PipeHealsOnLoad(false));
        cases.add(new PipeHealsOnLoad(true));
        cases.add(new PipeHealsAtLocalAmbient());
        cases.add(new TankBoxSettlesAfterBreak());
        cases.add(new TankBoxHitbox());
        cases.add(new TankBoxCornerPipeClick());
        cases.add(new TankFlanges());
        cases.add(new TankSightGlass());
        cases.add(new HotWaterIntoShortPipe());
        cases.add(new ValveMeters());
        cases.add(new LiquidStaysIncompressible());
        cases.add(new TankTakesOil());
        cases.add(new TankStandsWithoutFloor());
        cases.add(new SealedRiserDrains(false));
        cases.add(new SealedRiserDrains(true));
        cases.add(new PurgeValve(false));
        cases.add(new PurgeValve(true));
        for (Breather.Row r : Breather.Row.values()) cases.add(new Breather(r));
        // (the same on the stub a valve clicked on the tank builds: Baughn 2026-11-28)
        cases.add(new PurgeValve(false, true));
        cases.add(new PurgeValve(true, true));
        for (Breather.Row r : List.of(Breather.Row.FILLS, Breather.Row.KEEPS_LIQUID, Breather.Row.PULLS_AIR)) cases.add(new Breather(r, true));
        for (ValveOnTank.Row r : ValveOnTank.Row.values()) cases.add(new ValveOnTank(r));
        cases.add(new ValveDrawsAtItsPlace());
        cases.add(new HighFlangeTakesLiquid());
        for (TankOnTank.Row r : TankOnTank.Row.values()) cases.add(new TankOnTank(r));
    }

    /**
     * A tank in hand clicked on a tank places beside it as against any block (Lashtear 2026-11-28, todo #662: on a
     * tank's top it did nothing and took a helper block; the tank swallowed the click), and joins its box; what the tank
     * itself uses keeps working. Each through a player's whole right-click (TestContext.rightClick: the block's use, then
     * the item's; TestContext.useOn skips the block).
     * <ul>
     * <li>TOP, TOP_SNEAK: an Iron Tank on the top of an Iron Tank stands on it, one box 1 x 2 x 1, one tank used up
     * (sneaking skips the block's use, so that one worked before);</li>
     * <li>SIDE: on its east face, beside it, one box 2 x 1 x 1;</li>
     * <li>BUCKET: a water bucket empties into the tank and an empty bucket takes it back out; nothing is placed;</li>
     * <li>VALVE: a breather valve on its top builds its stub (ValveOnTank) and no tank or block is placed;</li>
     * <li>GUI: on a device with a screen (the Electrical Furnace) the screen opens and nothing is placed;</li>
     * <li>WRENCH: with the wrench key held, on a device that doesn't turn (a Small Passive Thermal Dissipator), nothing
     * is placed: a wrench click never places.</li>
     * </ul>
     */
    static final class TankOnTank implements TestCase {
        enum Row { TOP, TOP_SNEAK, SIDE, BUCKET, VALVE, GUI, WRENCH }

        final Row row;
        TankElement t;
        final List<String[]> checks = new java.util.ArrayList<>();

        TankOnTank(Row row) {
            this.row = row;
        }

        public String id() {
            return "tank_on_tank_" + row.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int ticks() {
            return 20;
        }

        void check(String what, boolean ok, String detail) {
            checks.add(new String[]{ok ? "1" : "0", "tank on tank (" + row + "): " + what, detail});
        }

        public void build(TestContext ctx) {
            BlockPos at = ctx.at(2, 1, 1), up = at.above(), east = at.east();
            if (row == Row.GUI) ctx.placeTransparent(Ids.transparent("Electrical Furnace"), at);
            else if (row == Row.WRENCH) ctx.placeTransparent(Ids.transparent("Small Passive Thermal Dissipator"), at);
            else t = (TankElement) ctx.placeTransparent(IRON_TANK, at);
            var p = ctx.listener();
            p.getInventory().clearContent();
            p.setShiftKeyDown(row == Row.TOP_SNEAK);
            net.minecraft.world.phys.Vec3 top = net.minecraft.world.phys.Vec3.atLowerCornerOf(at).add(0.3, 1, 0.6);
            try {
                switch (row) {
                    case TOP, TOP_SNEAK, SIDE -> {
                        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, mods.eln.Eln.transparentNodeItem.getDescriptor(IRON_TANK).newItemStack(2));
                        var r = row == Row.SIDE ? ctx.rightClick(p, at, net.minecraft.core.Direction.EAST, net.minecraft.world.phys.Vec3.atLowerCornerOf(at).add(1, 0.5, 0.5))
                            : ctx.rightClick(p, at, net.minecraft.core.Direction.UP, top);
                        BlockPos to = row == Row.SIDE ? east : up;
                        boolean placed = ctx.nodeAt(to) instanceof mods.eln.node.transparent.TransparentNode n && n.element instanceof TankElement;
                        check("the click places a tank " + (row == Row.SIDE ? "beside it" : "on it"), r.consumesAction() && placed,
                            r + ", " + ctx.level().getBlockState(to) + ", " + p.lastActionBar());
                        check("one tank of the two held is used", p.getMainHandItem().getCount() == 1, "" + p.getMainHandItem());
                    }
                    case BUCKET -> {
                        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WATER_BUCKET));
                        var r = ctx.rightClick(p, at, net.minecraft.core.Direction.UP, top);
                        check("a water bucket empties into it", r.consumesAction() && p.getMainHandItem().is(net.minecraft.world.item.Items.BUCKET),
                            r + ", " + p.getMainHandItem());
                        r = ctx.rightClick(p, at, net.minecraft.core.Direction.UP, top);
                        check("the empty bucket takes it back out", r.consumesAction() && p.getMainHandItem().is(net.minecraft.world.item.Items.WATER_BUCKET),
                            r + ", " + p.getMainHandItem());
                        check("nothing is placed over it", ctx.level().getBlockState(up).isAir(), "" + ctx.level().getBlockState(up));
                    }
                    case VALVE -> {
                        p.getInventory().setItem(9, mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 64));
                        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(ValveOnTank.item(ValveOnTank.BREATHER)));
                        var r = ctx.rightClick(p, at, net.minecraft.core.Direction.UP, top);
                        var v = ctx.voxelAt(up);
                        check("a breather valve on its top builds the stub with the valve on it", r.consumesAction() && ValveOnTank.valve(v) != null
                            && ValveOnTank.pipe(v) != null && p.getMainHandItem().isEmpty(), r + ", " + ctx.level().getBlockState(up) + ", " + p.lastActionBar());
                        check("no tank is placed", !(ctx.nodeAt(up) instanceof mods.eln.node.transparent.TransparentNode), "" + ctx.nodeAt(up));
                    }
                    case GUI, WRENCH -> {
                        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, mods.eln.Eln.transparentNodeItem.getDescriptor(IRON_TANK).newItemStack(2));
                        Object[] opened = {null};
                        if (row == Row.GUI) mods.eln.node.NodeMenus.openedHook = (pl, m) -> opened[0] = m;
                        else mods.eln.server.PlayerKeys.set(p, mods.eln.server.PlayerKeys.WRENCH, true);
                        net.minecraft.world.InteractionResult r;
                        try {
                            r = ctx.rightClick(p, at, net.minecraft.core.Direction.UP, top);
                        } finally {
                            mods.eln.node.NodeMenus.openedHook = null;
                            mods.eln.server.PlayerKeys.set(p, mods.eln.server.PlayerKeys.WRENCH, false);
                        }
                        if (row == Row.GUI) check("the furnace's screen opens", r.consumesAction() && opened[0] != null, r + ", " + opened[0]);
                        else check("the wrench click is taken", r.consumesAction(), "" + r);
                        check("nothing is placed over it, no tank used", ctx.level().getBlockState(up).isAir() && p.getMainHandItem().getCount() == 2,
                            ctx.level().getBlockState(up) + ", " + p.getMainHandItem());
                    }
                }
            } finally {
                p.setShiftKeyDown(false);
                p.getInventory().clearContent();
            }
        }

        public void measure(TestContext ctx) {
            for (String[] c : checks) ctx.check(c[1], "1".equals(c[0]), c[2]);
            if (row == Row.TOP || row == Row.TOP_SNEAK || row == Row.SIDE) {
                BlockPos other = row == Row.SIDE ? t.node.coordonate.pos().east() : t.node.coordonate.pos().above();
                TankElement o = ctx.nodeAt(other) instanceof mods.eln.node.transparent.TransparentNode n && n.element instanceof TankElement te ? te : null;
                var g = t.group;
                boolean one = o != null && g != null && o.group == g && g.members.size() == 2
                    && (row == Row.SIDE ? g.sx == 2 && g.sy == 1 : g.sx == 1 && g.sy == 2) && g.sz == 1;
                ctx.check("tank on tank (" + row + "): the two are one box, as if placed against a helper block", one,
                    g == null ? "no box" : g.sx + " x " + g.sy + " x " + g.sz + ", " + g.members.size() + " tanks");
            }
        }
    }

    /**
     * Baughn 2026-11-24 ("unrealistic plumbing"): a tank's high side flange draws at its own height. A short iron pipe
     * nine tenths full of water, level on the flange's height, runs into an empty tank's high flange: what stands over the
     * flange's centre runs in (about half; drawn at the flange's top edge, none did), and the tank's air comes back out
     * over it.
     */
    static final class HighFlangeTakesLiquid extends Big {
        TankElement t;
        double water0;

        public String id() {
            return "tank_high_flange_takes_liquid";
        }

        public int ticks() {
            return 100;
        }

        public void build(TestContext ctx) {
            t = tank(ctx, IRON_TANK, ctx.at(4, 1, 1), Direction.XP);   // (its back, west, faces the pipe)
            PipeCases.lay(ctx, ctx.at(3, 1, 1), 0, 4, 12, 8, 16, 12, 8);
            for (var part : ctx.voxelByEntity(ctx.at(3, 1, 1)).parts)
                if (part instanceof mods.eln.node.voxel.PipePart pp && pp.fluid != null) {
                    fill(pp.fluid, 0.9 * pp.fluid.volume * Water.RHO_L, Water.P_ATM, 293.15);
                    water0 += pp.fluid.mWater;
                }
        }

        public void measure(TestContext ctx) {
            ctx.line(String.format("high flange: %.4f kg of water in the pipe, %.4f kg in the tank now; %s", water0, t.vessel.mLiquid(), t.getWaila()));
            ctx.check("tank: water piped into its high flange runs in, down to the flange's centre (over 40 %)", t.vessel.mLiquid() > 0.4 * water0,
                String.format("%.4f of %.4f kg", t.vessel.mLiquid(), water0));
        }
    }

    /**
     * Baughn 2026-11-24 ("unrealistic plumbing"): a valve passes what stands at its own place in the run. An empty tank C
     * above (air) feeds an iron run down a block and along to a valve, then on into tank B's low flange; the run before
     * the valve holds a fifth of its volume of water. It drains through the open valve into B (a valve drew half way up
     * each piece before it, so this water stood in the run). Shut, the valve holds it.
     */
    static final class ValveDrawsAtItsPlace extends Big {
        final boolean[] open = {true, false};
        final TankElement[] b = new TankElement[2];
        final double[] water0 = new double[2];
        String err = "";

        public String id() {
            return "pipe_valve_passes_liquid_at_its_place";
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            for (int i = 0; i < 2; i++) {
                int z = 1 + 4 * i;
                tank(ctx, IRON_TANK, ctx.at(3, 3, z), Direction.XN);
                PipeCases.lay(ctx, ctx.at(3, 2, z), 0, 8, 16, 8, 8, 0, 8);
                PipeCases.lay(ctx, ctx.at(3, 1, z), 0, 8, 16, 8, 8, 4, 8, 16, 4, 8);
                String e = ctx.voxelByEntity(ctx.at(3, 1, z)).addValve(12, 4, 8, ValvePart.ON_OFF);
                if (e != null) err += e;
                b[i] = tank(ctx, IRON_TANK, ctx.at(4, 1, z), Direction.XP);
                for (var q : ctx.voxelByEntity(ctx.at(3, 1, z)).parts)
                    if (q instanceof ValvePart v) v.open = open[i];
                // a fifth of the run before the valve full of water (each of its pieces)
                for (BlockPos q : new BlockPos[]{ctx.at(3, 2, z), ctx.at(3, 1, z)})
                    for (var part : ctx.voxelByEntity(q).parts)
                        if (part instanceof mods.eln.node.voxel.PipePart pp && pp.fluid != null && pp.passes(8, 10, 8)) {   // (not the piece after the valve)
                            fill(pp.fluid, 0.2 * pp.fluid.volume * Water.RHO_L, Water.P_ATM, 293.15);
                            water0[i] += pp.fluid.mWater;
                        }
            }
        }

        public void measure(TestContext ctx) {
            ctx.line(String.format("valve at its place: water put in the runs %.4f / %.4f kg; tank B behind the open valve %.4f kg, behind the shut one %.4f kg",
                water0[0], water0[1], b[0].vessel.mLiquid(), b[1].vessel.mLiquid()));
            ctx.check("valve: it fits", err.isEmpty(), err);
            ctx.check("valve: open, the water along the bottom of the run goes through it (over 80 %)", b[0].vessel.mLiquid() > 0.8 * water0[0],
                String.format("%.4f of %.4f kg", b[0].vessel.mLiquid(), water0[0]));
            ctx.check("valve: shut, none does", b[1].vessel.mLiquid() < 0.02 * water0[1] + 1e-6, String.format("%.5f kg", b[1].vessel.mLiquid()));
        }
    }

    static final int IRON_TANK = 40 + (82 << 6), ALLOY_TANK = 44 + (82 << 6), PUMP = 48 + (82 << 6);

    /**
     * A tank takes any liquid a species is through its fluid capability (Baughn 2026-11-03: data-driven fluids):
     * gasoline goes in as gasoline, water put in after it settles under it (denser), the capability then shows the top
     * layer (gasoline) and gives it back out; lava (no species) is refused.
     */
    static final class TankTakesOil implements TestCase {
        BlockPos at;
        TankElement t;
        int putGas, putWater, lava, took = -1;
        String shownAfter = "";

        public String id() {
            return "tank_takes_oil";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 30;
        }

        net.neoforged.neoforge.transfer.ResourceHandler<net.neoforged.neoforge.transfer.fluid.FluidResource> cap(TestContext ctx) {
            return ctx.level().getCapability(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK, at, net.minecraft.core.Direction.UP);
        }

        public void build(TestContext ctx) {
            at = ctx.at(1, 1, 1);
            t = tank(ctx, IRON_TANK, at, Direction.XN);
            var cap = cap(ctx);
            if (cap == null) return;
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                putGas = cap.insert(net.neoforged.neoforge.transfer.fluid.FluidResource.of(mods.eln.oil.Oil.Cut.GASOLINE.source.get()), 2000, tx);
                lava = cap.insert(net.neoforged.neoforge.transfer.fluid.FluidResource.of(net.minecraft.world.level.material.Fluids.LAVA), 1000, tx);
                tx.commit();
            }
        }

        public void measure(TestContext ctx) {
            var cap = cap(ctx);
            ctx.check("tank: it has a fluid capability", cap != null, "");
            if (cap == null || t.vessel == null) return;
            int gas = mods.eln.sim.fluid.SpeciesRegistry.get().id("eln:gasoline");
            double inTank = t.vessel.mass(gas) / mods.eln.fluid.FluidSpecies.kgPerMb(gas, false);
            ctx.check("tank: 2000 mB of gasoline went in", putGas == 2000, putGas + " mB");
            ctx.check("tank: it is gasoline in the vessel", inTank > 1990 && inTank < 2001, inTank + " mB");
            ctx.check("tank: lava (no species) is refused", lava == 0, lava + " mB");
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                putWater = cap.insert(net.neoforged.neoforge.transfer.fluid.FluidResource.of(net.minecraft.world.level.material.Fluids.WATER), 1000, tx);
                tx.commit();
            }
            t.syncWater();
            t.vessel.update();
            ctx.check("tank: water goes in beside it", putWater == 1000, putWater + " mB");
            ctx.check("tank: the water settles under the gasoline", t.vessel.layerOf(mods.eln.sim.fluid.SpeciesRegistry.WATER) == 0 && t.vessel.layerOf(gas) == 1,
                "water layer " + t.vessel.layerOf(mods.eln.sim.fluid.SpeciesRegistry.WATER) + ", gasoline " + t.vessel.layerOf(gas));
            shownAfter = String.valueOf(cap.getResource(0).getFluid());
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                took = cap.extract(net.neoforged.neoforge.transfer.fluid.FluidResource.of(mods.eln.oil.Oil.Cut.GASOLINE.source.get()), 500, tx);
                tx.commit();
            }
            ctx.check("tank: it shows the top layer, gasoline, and gives it back", took == 500, took + " mB, shown " + shownAfter);
            var info = t.getWaila();
            ctx.check("tank: Jade lists the gasoline", String.valueOf(info.get("Contents")).contains("B gasoline"), "" + info.get("Contents"));
        }
    }

    /** A big test box (10 x 5 x 10, floored). */
    abstract static class Big implements TestCase {
        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public int floorDepth() {
            return 10;
        }
    }

    /**
     * A tank needs no floor (Baughn 2026-11-10): tank A stands on a stone block, the block is taken away (it used to
     * break the tank), and a pipe in its place runs from A's underside port down into tank B's top port. A stays, and
     * its water runs down into B (both are sealed, so B's air has to climb the same pipe: ~10 g/s with the counter-current
     * exchange on its two couplings across horizontal faces; with their plain edges alone, before it, 4.4 g/s, 44 g in its
     * 10 s, the air coming up only through the edges' two-way stream at rest).
     */
    static final class TankStandsWithoutFloor extends Big {
        TankElement a, b;
        BlockPos pa;
        double aWater0;

        public String id() {
            return "tank_stands_without_a_floor";
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            pa = ctx.at(2, 3, 1);
            BlockPos under = ctx.at(2, 2, 1);
            ctx.level().setBlock(under, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            a = tank(ctx, IRON_TANK, pa, Direction.XN);
            ctx.level().removeBlock(under, false);
            PipeCases.lay(ctx, under, 0, 8, 16, 8, 8, 0, 8);
            b = tank(ctx, IRON_TANK, ctx.at(2, 1, 1), Direction.XN);
            fill(a.vessel, 0.5 * a.vessel.volume * Water.RHO_L, Water.P_ATM, 300);
            aWater0 = a.vessel.mLiquid();
        }

        public void measure(TestContext ctx) {
            boolean stands = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pa, ctx.level()))
                instanceof mods.eln.node.transparent.TransparentNode n && n.element == a;
            ctx.line("tank without a floor: A " + a.getWaila() + "; B " + b.getWaila());
            ctx.check("tank: it stays when the block under it goes", stands, "");
            ctx.check("tank: its water runs out of its underside port into B below", b.vessel.mLiquid() > 0.05 * aWater0,
                String.format("%.3f of %.3f kg", b.vessel.mLiquid(), aWater0));
        }
    }

    /**
     * A sealed iron pipe standing three blocks up from an empty tank's top port, 60 % full of water (47 g), the tank's air
     * under it: the water runs down into the tank while the air comes up through the same port (the core's
     * counter-current exchange on a coupling across a horizontal face, FluidWorld.EXCHANGE_PER_K, ~2 g/s here, beside the
     * plain edge's two-way stream at rest), all of it in 13 s. With the plain edge alone it ran at 1.6 g/s and left a
     * puddle of 1.1 g standing in the pipe: 19 g were still up after 15 s. With an open valve in the riser's middle block
     * the water (21.6 g) starts above it and goes down through the valve's own exchange too (an upright valve's link):
     * gone in 12 s; without any exchange 11.4 g were still up at 16 s.
     */
    static final class SealedRiserDrains extends Big {
        final boolean valve;
        TankElement t;
        mods.eln.node.voxel.PipePart foot, top;
        IProcess clock;
        double water0, start = -1;
        int tick;
        String err;
        final StringBuilder trace = new StringBuilder();

        SealedRiserDrains(boolean valve) {
            this.valve = valve;
        }

        public String id() {
            return valve ? "pipe_sealed_riser_drains_through_a_valve" : "pipe_sealed_riser_drains_into_a_tank";
        }

        /** The water in the riser's runs (below and above the valve). */
        double inPipe() {
            var lo = mods.eln.fluid.FluidWorld.nodeFor(foot.fluid);
            var hi = mods.eln.fluid.FluidWorld.nodeFor(top.fluid);
            return lo.mLiquid() + (hi == lo ? 0 : hi.mLiquid());
        }

        double pipeWater() {
            var lo = mods.eln.fluid.FluidWorld.nodeFor(foot.fluid);
            var hi = mods.eln.fluid.FluidWorld.nodeFor(top.fluid);
            return lo.mWater + (hi == lo ? 0 : hi.mWater);
        }

        public int ticks() {
            return 320;
        }

        public void build(TestContext ctx) {
            t = tank(ctx, IRON_TANK, ctx.at(2, 1, 1), Direction.XN);
            PipeCases.lay(ctx, ctx.at(2, 2, 1), 0, 8, 0, 8, 8, 16, 8);
            PipeCases.lay(ctx, ctx.at(2, 3, 1), 0, 8, 0, 8, 8, 16, 8);
            PipeCases.lay(ctx, ctx.at(2, 4, 1), 0, 8, 0, 8, 8, 12, 8);   // (its top end inside the block: sealed)
            foot = (mods.eln.node.voxel.PipePart) ctx.voxelByEntity(ctx.at(2, 2, 1)).parts.get(0);
            top = (mods.eln.node.voxel.PipePart) ctx.voxelByEntity(ctx.at(2, 4, 1)).parts.get(0);
            if (valve) err = ctx.voxelByEntity(ctx.at(2, 3, 1)).addValve();
            Eln.simulator.addSlowProcess(clock = dt -> {
                if (t.vessel == null || mods.eln.fluid.FluidWorld.networkOf(foot.fluid) == null || mods.eln.fluid.FluidWorld.networkOf(top.fluid) == null) return;
                if (start < 0) {
                    // (the run the water starts in: the whole riser, or the part above the valve)
                    var run = mods.eln.fluid.FluidWorld.nodeFor(top.fluid);
                    fill(run, 0.6 * run.volume * Water.RHO_L, Water.P_ATM, 293.15);
                    start = run.mLiquid();
                    water0 = pipeWater() + t.vessel.mWater;
                    return;
                }
                tick++;
                if (tick % 60 == 0) trace.append(String.format(" %ds %.1f g;", tick / 20, inPipe() * 1000));
            });
        }

        public void measure(TestContext ctx) {
            Eln.simulator.removeSlowProcess(clock);
            double water = pipeWater() + t.vessel.mWater, left = inPipe();
            String id = valve ? "sealed riser through a valve" : "sealed riser";
            ctx.line(String.format("%s over a tank: %.1f g of water in the pipe at the start, %.1f g left, %.1f g in the tank; tank %.3f bar; in the pipe:%s",
                id, start * 1000, left * 1000, t.vessel.mLiquid() * 1000, t.vessel.P() / 1e5, trace));
            if (valve) ctx.check(id + ": the valve fits", err == null, "" + err);
            ctx.check(id + ": its water runs down into the tank in 15 s (under 5 % left in the pipe)", start > 0 && left < 0.05 * start,
                String.format("%.1f of %.1f g", left * 1000, start * 1000));
            ctx.check(id + ": no water made or lost (within 0.1 %)", Math.abs(water - water0) < 1e-3 * water0, String.format("%.4f -> %.4f kg", water0, water));
        }
    }

    /**
     * A purge valve (Baughn 2026-11-10: gas only, never liquid) on a pipe standing on a sealed tank's top port. Half full of
     * water under 3 bar of air, it bleeds the air down to its set pressure and keeps the water (the vapour in the air goes
     * with it). Brim full of water, it vents the pipe's air, then shuts as the water reaches it.
     */
    static final class PurgeValve extends Big {
        final boolean full, onTank;
        TankElement t;
        BlockPos pipeAt;
        String err;
        double water0;

        PurgeValve(boolean full) {
            this(full, false);
        }

        /** onTank: the valve clicked on the tank, on the stub that builds (ValveOnTank.click), not on a pipe laid by hand. */
        PurgeValve(boolean full, boolean onTank) {
            this.full = full;
            this.onTank = onTank;
        }

        public String id() {
            return (onTank ? "pipe_purge_valve_on_tank_" : "pipe_purge_valve_") + (full ? "keeps_the_liquid" : "bleeds_the_gas");
        }

        public int ticks() {
            return 300;
        }

        public void build(TestContext ctx) {
            t = tank(ctx, IRON_TANK, ctx.at(2, 1, 1), Direction.XN);
            pipeAt = ctx.at(2, 2, 1);
            if (onTank) err = ValveOnTank.click(ctx, ctx.at(2, 1, 1), mods.eln.node.voxel.SafetyValvePart.PURGE);
            else {
                PipeCases.lay(ctx, pipeAt, 0, 8, 0, 8, 8, 12, 8);
                err = ctx.voxelByEntity(pipeAt).addSafetyValveNear(0.5, 8 / 16.0, 0.5, true);
            }
            fill(t.vessel, (full ? 0.995 : 0.5) * t.vessel.volume * Water.RHO_L, 3e5, 300);
            water0 = t.vessel.mWater;
        }

        public void measure(TestContext ctx) {
            var run = mods.eln.fluid.FluidWorld.nodeFor(((mods.eln.node.voxel.PipePart) ctx.voxelByEntity(pipeAt).parts.get(0)).fluid);
            double water = t.vessel.mWater + run.mWater;
            ctx.line(String.format("purge valve (%s): tank %.3f bar, %.4f -> %.4f kg of water; %s", full ? "full" : "half", t.vessel.P() / 1e5, water0, water,
                ctx.voxelByEntity(pipeAt).getWaila(false)));
            ctx.check("purge valve: it fits on the pipe", err == null, "" + err);
            // (a client check: Jade's header read "Pipes and Cables" with the crosshair on the valve)
            var vn = ctx.voxelByEntity(pipeAt);
            String onValve = null, onPipe = vn.nameOf(vn.aimed(0.5, 1 / 16.0, 0.5));
            for (var part : vn.parts)
                if (part instanceof mods.eln.node.voxel.SafetyValvePart sv) {
                    int[] b = sv.boxes().get(0);   // (its body, beside the pipe)
                    onValve = vn.nameOf(vn.aimed((b[0] + b[3]) / 32.0, (b[1] + b[4]) / 32.0, (b[2] + b[5]) / 32.0));
                }
            ctx.check("purge valve: Jade names it, and the pipe under it", "Pipe Purge Valve".equals(onValve) && "Iron Pipe".equals(onPipe), onValve + " / " + onPipe);
            // (the vapour in the gas it lets out goes too, a few hundredths of a gram: "it'll let out steam")
            ctx.check("purge valve: no liquid goes, only the vapour in the gas (under 0.1 g)", water > water0 - 1e-4, String.format("%.6f kg lost", water0 - water));
            if (!full) ctx.check("purge valve: it bleeds the air down to its set pressure (under 1.3 bar)", t.vessel.P() < 1.3e5,
                String.format("%.3f bar", t.vessel.P() / 1e5));
        }
    }

    /**
     * The breather valve (refinery M2, Baughn 2026-11-24): a purge valve's float out and a vacuum breaker in, at the air's
     * pressure. Tank A (2,2,1) drains by gravity from its low east port down into receiver B's high west port (B at
     * (4,1,1), lower); each has a breather on a stub on its top port.
     * <ul>
     * <li>FILLS: B fills from A with neither tank building pressure or pulling a vacuum (within 2.5 kPa of the air's);</li>
     * <li>KEEPS_LIQUID: B over-filled until the water stands in its stub under the breather: no liquid leaves;</li>
     * <li>PULLS_AIR: B alone, half full of water at 0.5 bar (a still pot pulled under): air comes in to ~1 atm;</li>
     * <li>SAVES: a breather's part saves as a breather; safety and purge valves save and load as before (old tags too);
     * Jade names it by its item.</li>
     * </ul>
     */
    static final class Breather extends Big {
        enum Row { FILLS, KEEPS_LIQUID, PULLS_AIR, SAVES }

        final Row row;
        /** The breathers clicked on the tanks, on the stubs that builds (ValveOnTank.click), not on stubs laid by hand. */
        final boolean onTank;
        TankElement a, b;
        BlockPos aStub, bStub;
        String errA, errB;
        IProcess watch;
        int tick;
        double aLo = Double.MAX_VALUE, aHi = -Double.MAX_VALUE, bLo = Double.MAX_VALUE, bHi = -Double.MAX_VALUE, liquidOut, airIn, aWater0, bWater0, bP0;

        Breather(Row row) {
            this(row, false);
        }

        Breather(Row row, boolean onTank) {
            this.row = row;
            this.onTank = onTank;
        }

        public String id() {
            return (onTank ? "pipe_breather_valve_on_tank_" : "pipe_breather_valve_") + row.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int ticks() {
            return row == Row.KEEPS_LIQUID ? 600 : row == Row.FILLS ? 300 : 100;
        }

        /** A stub up out of a tank's top port, turning across the block above, with a breather on its top. */
        static String stub(TestContext ctx, BlockPos above) {
            PipeCases.lay(ctx, above, 0, 8, 0, 8, 8, 8, 8, 14, 8, 8);
            return ctx.voxelByEntity(above).addSafetyValveNear(12 / 16.0, 8 / 16.0, 8 / 16.0, mods.eln.node.voxel.SafetyValvePart.BREATHER);
        }

        public void build(TestContext ctx) {
            b = tank(ctx, IRON_TANK, ctx.at(4, 1, 1), Direction.XP);
            bStub = ctx.at(4, 2, 1);
            errB = onTank ? ValveOnTank.click(ctx, bStub.below(), mods.eln.node.voxel.SafetyValvePart.BREATHER) : stub(ctx, bStub);
            if (row == Row.PULLS_AIR || row == Row.SAVES) {
                fill(b.vessel, 0.5 * b.vessel.volume * Water.RHO_L, row == Row.PULLS_AIR ? 0.5e5 : Water.P_ATM, 293.15);
            } else {
                a = tank(ctx, IRON_TANK, ctx.at(2, 2, 1), Direction.XN);
                aStub = ctx.at(2, 3, 1);
                errA = onTank ? ValveOnTank.click(ctx, aStub.below(), mods.eln.node.voxel.SafetyValvePart.BREATHER) : stub(ctx, aStub);
                // (A's low east port, down a block, into B's high west port)
                PipeCases.lay(ctx, ctx.at(3, 2, 1), 0, 0, 4, 8, 8, 4, 8, 8, 0, 8);
                PipeCases.lay(ctx, ctx.at(3, 1, 1), 0, 8, 16, 8, 8, 12, 8, 16, 12, 8);
                fill(a.vessel, 0.9 * a.vessel.volume * Water.RHO_L, Water.P_ATM, 293.15);
                fill(b.vessel, row == Row.KEEPS_LIQUID ? 0.85 * b.vessel.volume * Water.RHO_L : 0, Water.P_ATM, 293.15);
                aWater0 = a.vessel.mLiquid();
            }
            bWater0 = b.vessel.mLiquid();
            VoxelNode an = aStub == null ? null : ctx.voxelByEntity(aStub), bn = ctx.voxelByEntity(bStub);
            bP0 = b.vessel.P();
            air0 = airOfB(ctx);
            Eln.simulator.addSlowProcess(watch = dt -> {
                tick++;
                for (VoxelNode n : an == null ? List.of(bn) : List.of(an, bn))
                    for (var v : n.fluidVents()) {
                        if (v.edge == null) continue;
                        if (v.inward) airIn += v.edge.fAir * dt;
                        else liquidOut += Math.max(0, v.edge.fLiquid) * dt;
                    }
                if (tick < 20) return;   // (pressures: past the first second, the empty line's first rush)
                bLo = Math.min(bLo, b.vessel.P());
                bHi = Math.max(bHi, b.vessel.P());
                if (a != null) {
                    aLo = Math.min(aLo, a.vessel.P());
                    aHi = Math.max(aHi, a.vessel.P());
                }
            });
        }

        public void measure(TestContext ctx) {
            Eln.simulator.removeSlowProcess(watch);
            ctx.line(String.format("breather (%s): B from %.4f bar, %.4f..%.4f bar, %s; A %.4f..%.4f bar, %s; liquid out %.6f kg, air in %.6f kg; %s", row, bP0 / 1e5,
                bLo / 1e5, bHi / 1e5, b.getWaila(), aLo / 1e5, aHi / 1e5, a == null ? "-" : a.getWaila(), liquidOut, airIn, ctx.voxelByEntity(bStub).getWaila(false)));
            ctx.check("breather: it fits on top of the stub", errB == null && errA == null, errB + " / " + errA);
            switch (row) {
                case FILLS -> {
                    mods.eln.node.voxel.SafetyValvePart sv = null;
                    for (var part : ctx.voxelByEntity(bStub).parts) if (part instanceof mods.eln.node.voxel.SafetyValvePart s) sv = s;
                    double airOut = sv == null || sv.ventedKg == null ? 0 : sv.ventedKg[mods.eln.sim.fluid.SpeciesRegistry.AIR];
                    ctx.check("breather: it keeps count of what it let out by species (B's displaced air, for a room's air)", airOut > 0.1 * aWater0 / Water.RHO_L * 1.2,
                        String.format("%.6f kg of air", airOut));
                    ctx.check("breather: B fills from A by gravity (over a third of A's water)", b.vessel.mLiquid() > aWater0 / 3,
                        String.format("%.3f of %.3f kg", b.vessel.mLiquid(), aWater0));
                    // (within 2.5 kPa: B's high flange takes the water at its centre since 2026-11-24, and the fill runs faster)
                    ctx.check("breather: B neither builds pressure nor pulls a vacuum (within 2.5 kPa of the air's)",
                        bLo > Water.P_ATM - 2500 && bHi < Water.P_ATM + 2500, String.format("%.0f..%.0f Pa", bLo, bHi));
                    ctx.check("breather: nor does A as it drains", aLo > Water.P_ATM - 2500 && aHi < Water.P_ATM + 2500, String.format("%.0f..%.0f Pa", aLo, aHi));
                }
                case KEEPS_LIQUID -> {
                    ctx.check("breather: B fills to the brim", b.vessel.liquidVolume() > 0.97 * b.vessel.volume,
                        String.format("%.1f %%", 100 * b.vessel.liquidVolume() / b.vessel.volume));
                    // (all the water: the tanks' and the pipe runs', each run once)
                    double water = a.vessel.mWater + b.vessel.mWater;
                    var runs = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<FluidNode, Boolean>());
                    for (BlockPos q : List.of(aStub, bStub, ctx.at(3, 2, 1), ctx.at(3, 1, 1)))
                        for (var part : ctx.voxelByEntity(q).parts)
                            if (part instanceof mods.eln.node.voxel.PipePart pipe && pipe.fluid != null) runs.add(mods.eln.fluid.FluidWorld.nodeFor(pipe.fluid));
                    for (FluidNode r : runs) water += r.mWater;
                    ctx.check("breather: no water leaves through it (all of it still in the tanks and pipes, to 0.1 g)", water > aWater0 + bWater0 - 1e-4,
                        String.format("%.5f -> %.5f kg", aWater0 + bWater0, water));
                    Object shown = ctx.voxelByEntity(bStub).getWaila(false).get("Breather valve");
                    ctx.check("breather: the water reached it, and Jade says so", "Shut by liquid".equals(shown), "" + shown);
                }
                case PULLS_AIR -> {
                    // (the air in: what B and its stub hold more now; read off the vents' edges in a slow process it came to
                    // nothing whenever a lookup beside rebuilt the networks first, their new edges with no flow yet)
                    airIn = airOfB(ctx) - air0;
                    ctx.check("breather: air comes in to the vessel at 0.5 bar (over 0.1 g)", bP0 < 0.6e5 && airIn > 1e-4, String.format("from %.0f Pa, %.6f kg", bP0, airIn));
                    ctx.check("breather: the vessel comes up to the air's pressure (within 1 kPa)", b.vessel.P() > Water.P_ATM - 1000,
                        String.format("%.0f Pa", b.vessel.P()));
                    ctx.check("breather: no water leaves", liquidOut < 1e-4, String.format("%.6f kg", liquidOut));
                    mods.eln.node.voxel.SafetyValvePart sv = null;
                    for (var part : ctx.voxelByEntity(bStub).parts) if (part instanceof mods.eln.node.voxel.SafetyValvePart s) sv = s;
                    ctx.check("breather: it keeps count of the air it took in (for a room's air)", sv != null && Math.abs(sv.airInKg - airIn) <= 0.05 * airIn + 1e-7,
                        sv == null ? "no valve" : String.format("%.6f kg counted, %.6f kg seen", sv.airInKg, airIn));
                }
                case SAVES -> saves(ctx);
            }
        }

        double air0;

        /** The air in B and the pipes of its stub's block (each lumped run once). */
        double airOfB(TestContext ctx) {
            var nodes = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<FluidNode, Boolean>());
            nodes.add(mods.eln.fluid.FluidWorld.nodeFor(b.vessel));
            for (var part : ctx.voxelByEntity(bStub).parts)
                if (part instanceof mods.eln.node.voxel.PipePart pipe && pipe.fluid != null) nodes.add(mods.eln.fluid.FluidWorld.nodeFor(pipe.fluid));
            double m = 0;
            for (FluidNode n : nodes) m += n.mAir;
            return m;
        }

        void saves(TestContext ctx) {
            var vn = ctx.voxelByEntity(bStub);
            mods.eln.node.voxel.SafetyValvePart sv = null;
            for (var part : vn.parts) if (part instanceof mods.eln.node.voxel.SafetyValvePart s) sv = s;
            ctx.check("breather: placed as a breather", sv != null && sv.breather && sv.mode == mods.eln.node.voxel.SafetyValvePart.BREATHER, "" + sv);
            if (sv == null) return;
            int[] box = sv.boxes().get(0);
            String name = vn.nameOf(vn.aimed((box[0] + box[3]) / 32.0, (box[1] + box[4]) / 32.0, (box[2] + box[5]) / 32.0));
            ctx.check("breather: Jade names it", "Pipe Breather Valve".equals(name), name);
            ctx.check("breather: it has two vents (gas out, air in)", vn.fluidVents().size() == 2, "" + vn.fluidVents().size());
            var t = new net.minecraft.nbt.CompoundTag();
            sv.write(t);
            t.putString("kind", mods.eln.node.voxel.SafetyValvePart.KIND);
            var back = (mods.eln.node.voxel.SafetyValvePart) mods.eln.node.voxel.VoxelPart.load(t);
            ctx.check("breather: its part saves and loads as a breather", back.breather && back.x == sv.x && back.outlet == sv.outlet, t.toString());
            // safety and purge valves write what they wrote before the breather, and old tags load as what they were
            var safety = new mods.eln.node.voxel.SafetyValvePart(8, 8, 8, 1, 2, 10e5);
            var purge = new mods.eln.node.voxel.SafetyValvePart(8, 8, 8, 1, 2, 1.1e5, true);
            var ts = new net.minecraft.nbt.CompoundTag();
            var tp = new net.minecraft.nbt.CompoundTag();
            safety.write(ts);
            purge.write(tp);
            ctx.check("breather: a safety valve's keys are as before", ts.keySet().equals(java.util.Set.of("at", "g", "set")), ts.toString());
            ctx.check("breather: a purge valve's keys are as before", tp.keySet().equals(java.util.Set.of("at", "g", "set", "purge")), tp.toString());
            var oldSafety = new net.minecraft.nbt.CompoundTag();
            oldSafety.putString("kind", mods.eln.node.voxel.SafetyValvePart.KIND);
            oldSafety.putIntArray("at", new int[]{8, 8, 8, 1, 2});
            oldSafety.putBoolean("g", true);
            oldSafety.putDouble("set", 12e5);
            var oldPurge = oldSafety.copy();
            oldPurge.putBoolean("purge", true);
            var ls = (mods.eln.node.voxel.SafetyValvePart) mods.eln.node.voxel.VoxelPart.load(oldSafety);
            var lp = (mods.eln.node.voxel.SafetyValvePart) mods.eln.node.voxel.VoxelPart.load(oldPurge);
            ctx.check("breather: an old safety valve loads as one", ls.mode == mods.eln.node.voxel.SafetyValvePart.SAFETY && ls.setPa == 12e5, ls.mode + " " + ls.setPa);
            // (a valve on a pipe's end, 2026-11-28, has one more key, "end"; an old valve on a level pipe loads where and
            // as it was, as no end valve, and writes the tag it was read from)
            var again = new net.minecraft.nbt.CompoundTag();
            ls.write(again);
            again.putString("kind", mods.eln.node.voxel.SafetyValvePart.KIND);
            ctx.check("breather: an old valve on a level pipe loads unchanged (place, outlet, bore, box, the same tag back; on the pipe's side, drawing at its top)",
                ls.x == 8 && ls.y == 8 && ls.z == 8 && ls.outlet == 1 && ls.bore == 2 && again.equals(oldSafety) && !ls.end && ls.draw() == 1
                    && java.util.Arrays.equals(ls.boxes().get(0), new int[]{6, 9, 6, 10, 13, 10}), again + " from " + oldSafety);
            var onEnd = new mods.eln.node.voxel.SafetyValvePart(8, 8, 8, 1, 2, 10e5, mods.eln.node.voxel.SafetyValvePart.SAFETY, true);
            var te = new net.minecraft.nbt.CompoundTag();
            onEnd.write(te);
            te.putString("kind", mods.eln.node.voxel.SafetyValvePart.KIND);
            var endBack = (mods.eln.node.voxel.SafetyValvePart) mods.eln.node.voxel.VoxelPart.load(te);
            ctx.check("breather: a valve on a pipe's end saves that in one more key, and loads as one",
                te.keySet().equals(java.util.Set.of("at", "g", "set", "end", "kind")) && endBack.end && endBack.outlet == 1
                    && java.util.Arrays.equals(endBack.boxes().get(0), new int[]{6, 9, 6, 10, 12, 10}), te.toString());
            ctx.check("breather: an old purge valve loads as one", lp.purge && !lp.breather, lp.mode + "");
        }
    }

    /**
     * A safety, purge or breather valve clicked on a tank's top builds its own stub (Baughn 2026-11-28; Lashtear
     * 2026-11-28: a breather fitted only on a pipe, and the stub over a tank took scaffolding to lay): half a block of
     * the tank's kind of pipe up out of its free top port, from a kit the player carries, and the valve on its end,
     * outlet up. Through the item, as a player holding it.
     * <ul>
     * <li>BREATHER, PURGE, SAFETY: a click on the tank's front (no flange there) builds nothing; without a kit
     * it is refused and nothing is placed; with one, the block above holds the stub and the valve on its end, the kit
     * is 8 voxels shorter and one valve of the three held is gone, Jade names the valve on all that is drawn of it and
     * the pipe under it, a second valve is refused (the port has its pipe); broken, valve then stub, both come back and
     * the port is free;</li>
     * <li>TOOLBAG: the pipe from a Toolbag's kits; a kit of exactly 8 voxels is used up (the bag's slot, the
     * inventory's); not from a bag whose menu is open;</li>
     * <li>TIERS: an Alloy Tank takes alloy pipe though iron is carried too, is refused with iron alone, and gets alloy
     * in creative (nothing taken); its safety valve is set to its 100 bar; an Iron Tank over the iron pipe's working
     * pressure is refused;</li>
     * <li>REFUSED: the top port piped already, a block over the tank, a valve in the block above already, something
     * where the valve would stand, a box's lower tank, a block that is neither pipe nor tank, the valve failing once
     * the stub stands (taken back), the build limit: each says why, and takes neither valve nor pipe;</li>
     * <li>PIPE_END: a stub laid by hand capped by clicking its upper end (no kit needed); a click lower down fits one on
     * its side as before; an end pointing sideways and one too near the block's top are refused;</li>
     * <li>RELIEVES: a safety valve on the stub of a tank at 3 bar, set to 2 bar, lets it down to its setting;</li>
     * <li>BOILING: a tank of boiling water at 8 bar, the valve set to 5: held at the setting, nothing bursts;</li>
     * <li>REOPENS: a breather whose stub stood full of water opens again when the tank is drawn down.</li>
     * </ul>
     */
    static final class ValveOnTank extends Big {
        enum Row { BREATHER, PURGE, SAFETY, TOOLBAG, TIERS, REFUSED, PIPE_END, RELIEVES, BOILING, REOPENS }

        static final int SAFETY = mods.eln.node.voxel.SafetyValvePart.SAFETY, PURGE = mods.eln.node.voxel.SafetyValvePart.PURGE,
            BREATHER = mods.eln.node.voxel.SafetyValvePart.BREATHER;
        final Row row;
        final List<String[]> checks = new java.util.ArrayList<>();
        TankElement t;
        double water0, pHi, airIn;
        boolean shutSeen;
        IProcess watch;

        ValveOnTank(Row row) {
            this.row = row;
        }

        public String id() {
            return "valve_on_tank_" + row.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int ticks() {
            return row == Row.RELIEVES || row == Row.BOILING || row == Row.REOPENS ? 300 : 20;
        }

        static net.minecraft.world.item.Item item(int mode) {
            return (mode == PURGE ? mods.eln.registry.ElnRegistry.PIPE_PURGE_VALVE : mode == BREATHER ? mods.eln.registry.ElnRegistry.PIPE_BREATHER_VALVE
                : mods.eln.registry.ElnRegistry.PIPE_SAFETY_VALVE).get();
        }

        /** p clicks the block at on, on face at hit, with the valve of mode it holds (given one if its hand is empty),
         *  through the item (TestContext.useOn). Null if it was fitted, else the action bar's refusal. */
        static String click(TestContext ctx, mods.eln.gametest.ListeningPlayer p, BlockPos on, net.minecraft.core.Direction face, net.minecraft.world.phys.Vec3 hit, int mode) {
            if (p.getMainHandItem().isEmpty()) p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(item(mode)));
            p.actionBar.clear();
            var r = ctx.useOn(p, on, face, hit);
            return r.consumesAction() ? null : r + ": " + p.lastActionBar();
        }

        /** ... the top of the tank at on. */
        static String top(TestContext ctx, mods.eln.gametest.ListeningPlayer p, BlockPos on, int mode) {
            return click(ctx, p, on, net.minecraft.core.Direction.UP, net.minecraft.world.phys.Vec3.atLowerCornerOf(on).add(0.3, 1, 0.6), mode);
        }

        /** ... a point of the voxel block at on (voxels). */
        static String voxel(TestContext ctx, mods.eln.gametest.ListeningPlayer p, BlockPos on, double x, double y, double z, int mode) {
            return click(ctx, p, on, net.minecraft.core.Direction.WEST, net.minecraft.world.phys.Vec3.atLowerCornerOf(on).add(x / 16, y / 16, z / 16), mode);
        }

        /** A player carrying a kit of the tank's kind of pipe clicks the top of the tank at on with a valve of mode (the other cases' stubs). */
        static String click(TestContext ctx, BlockPos on, int mode) {
            var p = ctx.listener();
            int tier = ctx.nodeAt(on) instanceof mods.eln.node.transparent.TransparentNode n && n.element instanceof TankElement te ? te.descriptor().pipeTier() : 0;
            p.getInventory().setItem(9, mods.eln.node.voxel.PipeKitItem.kitVoxels(tier, 64));
            return top(ctx, p, on, mode);
        }

        /** Voxels of pipe of a tier p carries: its kits and its Toolbags' kits. */
        static int carried(net.minecraft.world.entity.player.Player p, int tier) {
            int n = 0;
            var inv = p.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                var s = inv.getItem(i);
                if (s.getItem() instanceof mods.eln.node.voxel.PipeKitItem k && k.tier == tier) n += mods.eln.node.voxel.PipeKitItem.voxelsOf(s);
                if (s.getItem() instanceof mods.eln.node.voxel.ToolbagItem)
                    for (var e : mods.eln.node.voxel.ToolbagItem.kinds(s).entrySet())   // (stock: in voxels of the tier's pipe)
                        if (e.getKey().pipe() && e.getKey().tier() == tier) n += e.getValue() / mods.eln.node.voxel.PipeSpec.ofTier(tier).stockPerVoxel();
            }
            return n;
        }

        static mods.eln.node.voxel.SafetyValvePart valve(VoxelNode n) {
            if (n != null) for (var part : n.parts) if (part instanceof mods.eln.node.voxel.SafetyValvePart s) return s;
            return null;
        }

        static mods.eln.node.voxel.PipePart pipe(VoxelNode n) {
            if (n != null) for (var part : n.parts) if (part instanceof mods.eln.node.voxel.PipePart s) return s;
            return null;
        }

        static boolean topFree(TestContext ctx, BlockPos tank) {
            for (var q : mods.eln.fluid.FluidPlacement.portsAt(ctx.level(), tank))
                if (q.face() == 1) return !mods.eln.fluid.FluidPlacement.coupled(ctx.level(), q);
            return false;
        }

        void check(String what, boolean ok, String detail) {
            checks.add(new String[]{what, ok ? "y" : "", detail});
        }

        /** The stub and valve the click built over the tank at tp: one pipe from the port's spot up STUB, the valve on its end. */
        boolean built(TestContext ctx, BlockPos tp, int tier, int mode) {
            VoxelNode n = ctx.voxelByEntity(tp.above());
            var sv = valve(n);
            var pp = pipe(n);
            return n != null && n.parts.size() == 2 && sv != null && pp != null && pp.tier == tier
                && java.util.Arrays.equals(pp.points, new int[]{8, 0, 8, 8, 8, 8}) && sv.mode == mode && sv.x == 8 && sv.y == 8 && sv.z == 8 && sv.outlet == 1
                && sv.end && sv.draw() == 1 && !topFree(ctx, tp);
        }

        /** Nothing stands over the tank at tp and its top port is free. */
        boolean bare(TestContext ctx, BlockPos tp) {
            return ctx.level().getBlockState(tp.above()).isAir() && ctx.nodeAt(tp.above()) == null && topFree(ctx, tp);
        }

        public void build(TestContext ctx) {
            var level = ctx.level();
            var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            BlockPos tp = ctx.at(2, 1, 1), above = tp.above();
            switch (row) {
                case BREATHER, PURGE, SAFETY -> {
                    int mode = row == Row.BREATHER ? BREATHER : row == Row.PURGE ? PURGE : SAFETY;
                    String name = new net.minecraft.world.item.ItemStack(item(mode)).getHoverName().getString();
                    t = tank(ctx, IRON_TANK, tp, Direction.XN);
                    var p = ctx.listener();
                    p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(item(mode), 3));
                    p.getInventory().setItem(9, mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 100));   // (not the hand's slot)
                    String side = click(ctx, p, tp, net.minecraft.core.Direction.WEST, net.minecraft.world.phys.Vec3.atLowerCornerOf(tp).add(0, 0.5, 0.5), mode);
                    check("clicked on the tank's front, where it has no flange, it builds nothing, and says where it fits",
                        side != null && side.contains("valve: must fit on a pipe, or on a device's flange") && bare(ctx, tp) && carried(p, 0) == 100, "" + side);
                    p.getInventory().setItem(9, net.minecraft.world.item.ItemStack.EMPTY);
                    String none = top(ctx, p, tp, mode);
                    check("without a pipe kit it is refused, saying what it needs, and nothing is placed",
                        none != null && none.contains("needs half a block of iron pipe in a pipe kit or Toolbag you carry") && bare(ctx, tp)
                            && p.getMainHandItem().getCount() == 3, "" + none);
                    p.getInventory().setItem(9, mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 100));
                    String err = top(ctx, p, tp, mode);
                    VoxelNode n = ctx.voxelByEntity(above);
                    var sv = valve(n);
                    check("with one, the block above holds one pipe up out of the port and the valve on its end, outlet up",
                        err == null && built(ctx, tp, 0, mode), err + "; " + (n == null ? "no block" : n.parts.size() + " parts, " + n.getWaila(false)));
                    check("the kit lost the stub's 8 voxels, the hand one valve of its three", carried(p, 0) == 92 && p.getMainHandItem().getCount() == 2,
                        carried(p, 0) + " voxels, " + p.getMainHandItem());
                    if (n == null || sv == null) return;
                    double set = mode == PURGE ? mods.eln.node.voxel.SafetyValvePart.PURGE_PA : mode == BREATHER ? Water.P_ATM : 10e5;
                    boolean top = true;
                    for (var v : n.fluidVents()) top &= v.draw == 1;
                    check("it is set as one fitted on a pipe, and vents from the top of the stub", sv.setPa == set
                        && n.fluidVents().size() == (mode == BREATHER ? 2 : 1) && top, sv.setPa + " Pa, " + n.fluidVents().size() + " vents");
                    int[] b = sv.boxes().get(0);
                    check("its box stands on the pipe's box and is as tall as what is drawn (9 to 12 up, 4 across)", java.util.Arrays.equals(b, new int[]{6, 9, 6, 10, 12, 10}),
                        java.util.Arrays.toString(b));
                    // (what is drawn of it, from its model: nothing under the box's foot, nothing short of its top)
                    var model = mods.eln.node.voxel.VoxelGeometry.model(n.parts, null);
                    double[] drawn = model.bounds(x -> x.name != null && x.name.startsWith("safety valve") && !x.name.endsWith("hitbox"));
                    double[] collar = model.bounds(x -> "pipe end".equals(x.name));
                    check("the valve is drawn from its box's foot to its top, the pipe's collar under it up to there", Math.abs(drawn[1] - 9) < 1e-6 && Math.abs(drawn[4] - 12) < 1e-6
                        && Math.abs(collar[1] - 8) < 1e-6 && Math.abs(collar[4] - 9) < 1e-6, drawn[1] + ".." + drawn[4] + ", collar " + collar[1] + ".." + collar[4]);
                    String low = n.nameOf(n.aimed(0.5, 9.05 / 16, 0.5)), high = n.nameOf(n.aimed(0.5, 11.9 / 16, 0.5)), under = n.nameOf(n.aimed(0.5, 8.5 / 16, 0.5)),
                        onPipe = n.nameOf(n.aimed(0.5, 3 / 16.0, 0.5));
                    check("Jade names the valve on its lowest and highest drawn voxel, the pipe on the collar and below",
                        name.equals(low) && name.equals(high) && "Iron Pipe".equals(under) && "Iron Pipe".equals(onPipe), low + " / " + high + " / " + under + " / " + onPipe);
                    String second = top(ctx, p, tp, mode);
                    check("a second one is refused: the port has its pipe", second != null && second.contains("valve: port already connected") && n.parts.size() == 2
                        && carried(p, 0) == 92 && p.getMainHandItem().getCount() == 2, "" + second);
                    // broken: the valve, then the stub
                    boolean emptied = n.removePart(n.parts.indexOf(sv), true);
                    check("the valve broken, the stub stays", !emptied && n.parts.size() == 1 && pipe(n) != null, n.parts.size() + " parts");
                    if (n.removePart(0, true)) n.removeEmptyBlock();   // (as the block does when its last part is mined)
                    check("the stub broken, the block is air again and the tank's top port free", bare(ctx, tp), "" + level.getBlockState(above));
                }
                case TOOLBAG -> {
                    BlockPos a = tp, b = ctx.at(4, 1, 1), c = ctx.at(6, 1, 1), d = ctx.at(2, 1, 4);
                    tank(ctx, ALLOY_TANK, a, Direction.XN);
                    for (BlockPos q : List.of(b, c, d)) tank(ctx, IRON_TANK, q, Direction.XN);
                    var p = ctx.listener();
                    var bag = ToolbagCases.bag(mods.eln.node.voxel.PipeKitItem.kitVoxels(1, 8), mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 50));
                    p.getInventory().setItem(9, bag);
                    String err = top(ctx, p, a, BREATHER);
                    boolean slotEmpty = mods.eln.node.voxel.ToolbagItem.contents(bag).get(0).isEmpty();
                    check("from a Toolbag in the inventory: its alloy kit of exactly 8 voxels is used up, its slot empty", err == null && built(ctx, a, 1, BREATHER)
                        && carried(p, 1) == 0 && slotEmpty && carried(p, 0) == 50, err + "; alloy " + carried(p, 1) + ", iron " + carried(p, 0));
                    err = top(ctx, p, b, BREATHER);
                    check("an Iron Tank takes the bag's iron", err == null && built(ctx, b, 0, BREATHER) && carried(p, 0) == 42, err + "; iron " + carried(p, 0));
                    // a loose kit of exactly 8 voxels (in a slot before the bag's): gone
                    p.getInventory().setItem(5, mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 8));
                    err = top(ctx, p, c, BREATHER);
                    check("a kit of exactly 8 voxels is used up: its slot is empty", err == null && built(ctx, c, 0, BREATHER) && p.getInventory().getItem(5).isEmpty()
                        && carried(p, 0) == 42, err + "; slot " + p.getInventory().getItem(5) + ", iron " + carried(p, 0));
                    // the bag's menu open: the menu has its own copy of the slots and would write it back
                    p.containerMenu = mods.eln.node.voxel.ToolbagMenu.forTests(p.getInventory(), bag, 9);
                    err = top(ctx, p, d, BREATHER);
                    p.containerMenu = p.inventoryMenu;
                    check("not from a Toolbag whose menu is open", err != null && err.contains("needs half a block of iron pipe") && bare(ctx, d) && carried(p, 0) == 42,
                        err + "; iron " + carried(p, 0));
                    err = top(ctx, p, d, BREATHER);
                    check("its menu shut, it gives the pipe", err == null && built(ctx, d, 0, BREATHER) && carried(p, 0) == 34, err + "; iron " + carried(p, 0));
                }
                case TIERS -> {
                    BlockPos a = tp, b = ctx.at(4, 1, 1), c = ctx.at(6, 1, 1), d = ctx.at(2, 1, 4);
                    for (BlockPos q : List.of(a, b, c)) tank(ctx, ALLOY_TANK, q, Direction.XN);
                    var hot = tank(ctx, IRON_TANK, d, Direction.XN);
                    var p = ctx.listener();
                    p.getInventory().setItem(9, mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 100));
                    String err = top(ctx, p, b, SAFETY);
                    check("an Alloy Tank with only iron pipe carried is refused, naming alloy", err != null
                        && err.contains("needs half a block of alloy pipe in a pipe kit or Toolbag you carry") && bare(ctx, b) && carried(p, 0) == 100, "" + err);
                    p.getInventory().setItem(10, mods.eln.node.voxel.PipeKitItem.kitVoxels(1, 100));
                    err = top(ctx, p, a, SAFETY);
                    var sv = valve(ctx.voxelByEntity(a.above()));
                    check("an Alloy Tank with both carried gets an alloy stub; the iron is untouched", err == null && built(ctx, a, 1, SAFETY) && carried(p, 1) == 92
                        && carried(p, 0) == 100, err + "; alloy " + carried(p, 1) + ", iron " + carried(p, 0));
                    check("its safety valve is set to the tank's 100 bar, not an iron pipe's 10", sv != null && sv.setPa == 100e5, sv == null ? "-" : sv.setPa + " Pa");
                    // creative: the tank's kind of pipe still, nothing taken
                    var cr = ctx.listener();
                    cr.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    cr.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(item(BREATHER)));
                    err = top(ctx, cr, c, BREATHER);
                    check("in creative an Alloy Tank gets an alloy stub too, with no kit, and the valve stays in hand", cr.isCreative() && err == null
                        && built(ctx, c, 1, BREATHER) && cr.getMainHandItem().getCount() == 1, err + " " + cr.getMainHandItem());
                    cr.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                    cr.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                    // a tank over its pipe's working pressure now (an Iron Tank bursts at 40 bar, iron pipe works to 20)
                    fill(hot.vessel, 0.5 * hot.vessel.volume * Water.RHO_L, 22e5, 300);
                    err = top(ctx, p, d, SAFETY);
                    check("a tank over the pipe's working pressure is refused, saying so", err != null && err.contains("the tank is at 22.0 bar, over the iron pipe's 20 bar")
                        && bare(ctx, d) && carried(p, 0) == 100, "" + err);
                    fill(hot.vessel, 0, Water.P_ATM, 300);
                }
                case REFUSED -> {
                    int mode = BREATHER;
                    var p = ctx.listener();
                    p.getInventory().setItem(9, mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 100));
                    // the top port piped
                    tank(ctx, IRON_TANK, tp, Direction.XN);
                    PipeCases.lay(ctx, above, 0, 8, 0, 8, 8, 16, 8);
                    String err = top(ctx, p, tp, mode);
                    check("a top port that has a pipe", err != null && err.contains("Can't fit breather valve: port already connected")
                        && ctx.voxelByEntity(above).parts.size() == 1, "" + err);
                    // a block over the tank
                    BlockPos b = ctx.at(4, 1, 1);
                    tank(ctx, IRON_TANK, b, Direction.XN);
                    level.setBlock(b.above(), stone, 3);
                    err = top(ctx, p, b, mode);
                    check("a block over the tank, named", err != null && err.contains("the Stone over the tank is in the way") && level.getBlockState(b.above()) == stone, "" + err);
                    err = click(ctx, p, b.above(), net.minecraft.core.Direction.WEST, net.minecraft.world.phys.Vec3.atLowerCornerOf(b.above()).add(0, 0.5, 0.5), mode);
                    check("a block that is neither pipe nor tank", err != null && err.contains("must fit on a pipe, or on a device's flange"), "" + err);
                    // a valve in the block above already (a purge valve on a pipe along x, clear of the port)
                    BlockPos c = ctx.at(6, 1, 1);
                    tank(ctx, IRON_TANK, c, Direction.XN);
                    PipeCases.lay(ctx, c.above(), 0, 0, 12, 4, 16, 12, 4);
                    String fitted = ctx.voxelByEntity(c.above()).addSafetyValveNear(4 / 16.0, 12 / 16.0, 4 / 16.0, true);
                    err = top(ctx, p, c, mode);
                    check("a block above that has a valve already: one to a block", fitted == null && err != null && err.contains("block already has a purge valve")
                        && ctx.voxelByEntity(c.above()).parts.size() == 2, fitted + " / " + err);
                    // a pipe where the valve would stand: neither stub nor valve is placed
                    BlockPos d = ctx.at(2, 1, 4);
                    tank(ctx, IRON_TANK, d, Direction.XN);
                    PipeCases.lay(ctx, d.above(), 0, 0, 11, 8, 16, 11, 8);
                    err = top(ctx, p, d, mode);
                    check("something where the valve would stand: no stub is left either", err != null && err.contains("something is in the way")
                        && ctx.voxelByEntity(d.above()).parts.size() == 1 && topFree(ctx, d), "" + err);
                    // a box's lower tank has no top port
                    BlockPos e = ctx.at(4, 1, 4);
                    tank(ctx, IRON_TANK, e, Direction.XN);
                    tank(ctx, IRON_TANK, e.above(), Direction.XN);
                    err = top(ctx, p, e, mode);
                    check("a tank under another of its box", err != null && err.contains("this tank has no top port"), "" + err);
                    // the valve refusing once the stub stands: the stub is taken back
                    BlockPos f = ctx.at(6, 1, 4);
                    tank(ctx, IRON_TANK, f, Direction.XN);
                    mods.eln.node.voxel.SafetyValveItem.failValveForTests = true;
                    try {
                        err = top(ctx, p, f, mode);
                    } finally {
                        mods.eln.node.voxel.SafetyValveItem.failValveForTests = false;
                    }
                    check("the valve failing after the stub is placed: the stub is taken back, the block above as before", err != null && err.contains("refused for a test")
                        && bare(ctx, f), err + "; " + level.getBlockState(f.above()));
                    // at the build limit: no block over the tank to build in
                    BlockPos g = new BlockPos(tp.getX(), level.getMaxY(), tp.getZ());
                    tank(ctx, IRON_TANK, g, Direction.XN);
                    err = top(ctx, p, g, mode);
                    check("a tank at the build limit", err != null && err.contains("no room over the tank") && ctx.nodeAt(g.above()) == null && topFree(ctx, g), "" + err);
                    // a part put over the build limit by any item (an adapter clicked on a block there) is refused
                    // before a node is made: nothing is left there, and nothing drops (a node breaking drops its parts)
                    var box = new net.minecraft.world.phys.AABB(g).inflate(3);
                    int itemsBefore = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box).size();
                    String over = mods.eln.node.voxel.Laying.place(level, g.above(), new mods.eln.node.voxel.PipePart(0, new int[]{8, 0, 8, 8, 8, 8}), null);
                    check("a pipe put over the build limit is refused, leaving no node and dropping nothing", over != null && ctx.nodeAt(g.above()) == null
                        && level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box).size() == itemsBefore, "" + over);
                    if (ctx.nodeAt(g) != null) ctx.nodeAt(g).onBreakBlock();
                    level.removeBlock(g, false);
                    check("the refusals took no pipe and no valve", carried(p, 0) == 100 && p.getMainHandItem().getCount() == 1,
                        carried(p, 0) + " voxels, " + p.getMainHandItem());
                    err = top(ctx, p, e.above(), mode);
                    check("the box's top tank takes it", err == null && built(ctx, e.above(), 0, mode) && carried(p, 0) == 92, "" + err);
                }
                case PIPE_END -> {
                    int mode = BREATHER;
                    var p = ctx.listener();   // (no kit: capping a stub needs no pipe)
                    // a stub standing in the block, its upper end clicked
                    PipeCases.lay(ctx, tp, 0, 8, 0, 8, 8, 8, 8);
                    String err = voxel(ctx, p, tp, 8, 9, 8, mode);
                    var sv = valve(ctx.voxelByEntity(tp));
                    check("a stub's upper end clicked: the valve stands on the end", err == null && sv != null && sv.y == 8 && sv.outlet == 1
                        && sv.end && sv.draw() == 1 && p.getMainHandItem().isEmpty(), err + " " + (sv == null ? "" : sv.y + " outlet " + sv.outlet));
                    // lower down: on its side, as before
                    BlockPos b = ctx.at(4, 1, 1);
                    PipeCases.lay(ctx, b, 0, 8, 0, 8, 8, 8, 8);
                    err = voxel(ctx, p, b, 8, 3, 8, mode);
                    sv = valve(ctx.voxelByEntity(b));
                    check("clicked lower down: on its side, as before", err == null && sv != null && sv.y == 4 && sv.outlet >= 2 && !sv.end
                        && sv.draw() == 0.5, err + " " + (sv == null ? "" : sv.y + " outlet " + sv.outlet));
                    // an end pointing sideways
                    BlockPos c = ctx.at(6, 1, 1);
                    PipeCases.lay(ctx, c, 0, 0, 8, 8, 8, 8, 8);
                    err = voxel(ctx, p, c, 8, 8, 8, mode);
                    check("an end pointing sideways is refused", err != null && err.contains("only an end pointing up takes one") && ctx.voxelByEntity(c).parts.size() == 1, "" + err);
                    // an end too near the block's top: a large pipe's at 12 (its valve would stand 15 to 19); an iron pipe's fits (13 to 16)
                    BlockPos d = ctx.at(2, 1, 4);
                    PipeCases.lay(ctx, d, 2, 8, 0, 8, 8, 12, 8);
                    err = voxel(ctx, p, d, 8, 12.5, 8, mode);
                    check("an end too near the block's top is refused", err != null && err.contains("no room over the pipe's end") && ctx.voxelByEntity(d).parts.size() == 1, "" + err);
                    BlockPos f = ctx.at(6, 1, 4);
                    PipeCases.lay(ctx, f, 0, 8, 0, 8, 8, 12, 8);
                    err = voxel(ctx, p, f, 8, 12.5, 8, mode);
                    sv = valve(ctx.voxelByEntity(f));
                    check("an iron pipe's end at 12 has just the room (13 to 16)", err == null && sv != null && sv.end
                        && java.util.Arrays.equals(sv.boxes().get(0), new int[]{6, 13, 6, 10, 16, 10}), err + " " + (sv == null ? "" : java.util.Arrays.toString(sv.boxes().get(0))));
                    // the upper end of a pipe with a corner
                    BlockPos e = ctx.at(4, 1, 4);
                    PipeCases.lay(ctx, e, 0, 0, 4, 8, 8, 4, 8, 8, 8, 8);
                    err = voxel(ctx, p, e, 8, 8.5, 8, mode);
                    sv = valve(ctx.voxelByEntity(e));
                    check("the upper end of a pipe that turns up", err == null && sv != null && sv.y == 8 && sv.outlet == 1 && sv.end, "" + err);
                    // a second valve on the capped end's pipe
                    err = voxel(ctx, p, tp, 8, 3, 8, mode);
                    check("a second valve in the block is refused", err != null && err.contains("block already has a breather valve"), "" + err);
                }
                case RELIEVES, BOILING -> {
                    t = tank(ctx, IRON_TANK, tp, Direction.XN);
                    if (row == Row.BOILING) fill(t.vessel, 0.5 * t.vessel.volume * Water.RHO_L, 8e5, Water.tsat(8e5));
                    String err = click(ctx, tp, SAFETY);
                    var sv = valve(ctx.voxelByEntity(above));
                    check("it fits", err == null && sv != null, "" + err);
                    if (sv != null) sv.setPa = row == Row.BOILING ? 5e5 : 2e5;
                    if (row == Row.RELIEVES) fill(t.vessel, 0.5 * t.vessel.volume * Water.RHO_L, 3e5, 300);
                    water0 = t.vessel.mLiquid();
                    Eln.simulator.addSlowProcess(watch = dt -> pHi = Math.max(pHi, t.vessel.P()));
                }
                case REOPENS -> {
                    t = tank(ctx, IRON_TANK, tp, Direction.XN);
                    String err = click(ctx, tp, BREATHER);
                    VoxelNode n = ctx.voxelByEntity(above);
                    check("it fits", err == null && n != null, "" + err);
                    if (n == null) return;
                    // brim full, the water standing in the stub under the breather
                    fill(t.vessel, 0.999 * t.vessel.volume * Water.RHO_L, Water.P_ATM, 293.15);
                    var stub = pipe(n).fluid;
                    fill(stub, 0.999 * stub.volume * Water.RHO_L, Water.P_ATM, 293.15);
                    water0 = t.vessel.mLiquid();
                    var sv = valve(n);
                    int[] tick = {0};
                    Eln.simulator.addSlowProcess(watch = dt -> {
                        tick[0]++;
                        if (tick[0] < 40) shutSeen |= "Shut by liquid".equals(n.getWaila(false).get("Breather valve"));
                        // (drawn down: half its water gone, as a pump on its drain would leave it, the gas over it thin)
                        // (the air in as the valve books it in its afterFluidStep, not from the vent's edge here: a rebuild
                        // between the step and this process, which a test beside this one can cause every tick, makes
                        // new edges with no flow on them yet)
                        if (tick[0] == 40) {
                            fill(t.vessel, 0.5 * t.vessel.volume * Water.RHO_L, 0.9e5, 293.15);
                            airIn = -sv.airInKg;
                        }
                    });
                }
            }
        }

        public void measure(TestContext ctx) {
            if (watch != null) Eln.simulator.removeSlowProcess(watch);
            String name = "valve on tank (" + row + "): ";
            for (String[] c : checks) ctx.check(name + c[0], !c[1].isEmpty(), c[2]);
            var drops = ctx.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(ctx.at(2, 2, 1)).inflate(3));
            if (row == Row.BREATHER || row == Row.PURGE || row == Row.SAFETY) {
                int mode = row == Row.BREATHER ? BREATHER : row == Row.PURGE ? PURGE : SAFETY;
                int valves = 0, voxels = 0;
                for (var d : drops) {
                    if (d.getItem().is(item(mode))) valves += d.getItem().getCount();
                    voxels += mods.eln.node.voxel.PipeKitItem.voxelsOf(d.getItem());
                }
                ctx.check(name + "broken, the valve and the stub's 8 voxels of pipe come back", valves == 1 && voxels == 8, valves + " valves, " + voxels + " voxels");
            }
            for (var d : drops) d.discard();
            VoxelNode n = ctx.voxelByEntity(ctx.at(2, 2, 1));
            if (row == Row.RELIEVES || row == Row.BOILING || row == Row.REOPENS)
                ctx.line(String.format("valve on tank (%s): tank %.3f bar (highest %.3f), %.4f -> %.4f kg of liquid; %s", row, t.vessel.P() / 1e5, pHi / 1e5, water0, t.vessel.mLiquid(),
                    n == null ? "-" : n.getWaila(false)));
            if (row == Row.RELIEVES) {
                ctx.check(name + "the tank at 3 bar comes down to the valve's 2 bar and stays there (1.9 to 2.2 bar)", t.vessel.P() > 1.9e5 && t.vessel.P() < 2.2e5,
                    String.format("%.3f bar", t.vessel.P() / 1e5));
                ctx.check(name + "only gas went: the water stays (to 1 g)", t.vessel.mLiquid() > water0 - 1e-3, String.format("%.4f -> %.4f kg", water0, t.vessel.mLiquid()));
            }
            if (row == Row.BOILING) {
                var stub = pipe(n);
                // (no fire under it: let down to 5 bar it cools on by itself, a little under the setting by the end)
                ctx.check(name + "boiling at 8 bar, it is let down to the valve's 5 bar and no further by the valve (4 to 5.1 bar)",
                    t.vessel.P() > 4e5 && t.vessel.P() < 5.1e5, String.format("%.3f bar", t.vessel.P() / 1e5));
                ctx.check(name + "from the first step on it never stood over the setting (5.2 bar), and nothing burst", pHi < 5.2e5 && stub != null && !stub.burst
                    && Double.isFinite(t.vessel.T()), String.format("highest %.3f bar, stub %s", pHi / 1e5, stub == null ? "gone" : stub.burst ? "burst" : "whole"));
                ctx.check(name + "steam went, the water boiling off to feed it (some, not all)", t.vessel.mLiquid() < water0 && t.vessel.mLiquid() > 0.5 * water0,
                    String.format("%.4f -> %.4f kg", water0, t.vessel.mLiquid()));
            }
            if (row == Row.REOPENS && n != null) {
                Object shown = n.getWaila(false).get("Breather valve");
                if (valve(n) != null) airIn += valve(n).airInKg;
                ctx.check(name + "water standing in the stub shut it", shutSeen, "seen shut: " + shutSeen);
                ctx.check(name + "the tank drawn down, the stub drains, the breather opens and lets air in (the tenth its gas was short of, over 0.03 g) up to the air's pressure (within 1 kPa)",
                    !"Shut by liquid".equals(shown) && airIn > 3e-5 && t.vessel.P() > Water.P_ATM - 1000,
                    String.format("%s, %.6f kg of air in, %.0f Pa", shown, airIn, t.vessel.P()));
            }
        }
    }

    /** An Iron or Alloy Tank (damage: IRON_TANK, ALLOY_TANK) at p, turned to front (its sight glass there, low side ports on the other sides). */
    public static TankElement tank(TestContext ctx, int damage, BlockPos p, Direction front) {
        TankElement t = (TankElement) ctx.placeTransparent(damage, p);
        t.front = front;
        t.reconnect();
        return t;
    }

    /** Set a node's contents: liquid water (kg) at pressure p, temperature T, the rest steam/air as fill() makes it. */
    static void fill(FluidNode n, double liquidKg, double p, double T) {
        n.fill(liquidKg, p, T);
        n.update();
    }

    /**
     * A tank as a separator: tank A half full of water at 10 bar (saturated), its top port piped to an empty tank B.
     * Steam goes over off the top; A keeps its water (all but what flashes as its pressure falls).
     */
    static final class TankSeparates extends Big {
        TankElement a, b;
        double aWater0;

        public String id() {
            return "tank_top_port_gives_steam";
        }

        public int ticks() {
            return 300;
        }

        public void build(TestContext ctx) {
            BlockPos pa = ctx.at(2, 1, 1), pb = ctx.at(4, 1, 1);
            a = tank(ctx, ALLOY_TANK, pa, Direction.XN);
            b = tank(ctx, ALLOY_TANK, pb, Direction.XN);
            PipeCases.lay(ctx, pa.above(), 1, 8, 0, 8, 8, 8, 8, 16, 8, 8);
            PipeCases.lay(ctx, pa.above().east(), 1, 0, 8, 8, 16, 8, 8);
            PipeCases.lay(ctx, pb.above(), 1, 0, 8, 8, 8, 8, 8, 8, 0, 8);
            double T = Water.tsat(10e5);
            fill(a.vessel, 0.5 * a.vessel.volume * Water.RHO_L, 10e5, T);
            aWater0 = a.vessel.mLiquid();
        }

        public void measure(TestContext ctx) {
            ctx.line("tank separator: A " + a.getWaila() + "; B " + b.getWaila());
            ctx.check("tank: steam went over the top to B", b.vessel.mWater > 0.001, String.format("%.4f kg", b.vessel.mWater));
            ctx.check("tank: A kept its water (over 80%)", a.vessel.mLiquid() > 0.8 * aWater0, String.format("%.3f of %.3f kg", a.vessel.mLiquid(), aWater0));
            ctx.check("tank: B got far less water than A had", b.vessel.mWater < 0.2 * aWater0, String.format("%.4f kg", b.vessel.mWater));
        }
    }

    /**
     * A rebuild asked for while the networks step waits for the next tick (Incognito crashed 2026-11-28 14:38 on a
     * ConcurrentModificationException in FluidWorld.process: a device changed the topology after the step's rebuild,
     * and the heavy-network marks looked its ports up through nodeFor, which rebuilt the networks inside the loop over
     * them). A heavy tank and pipe step in the background, a light tank after them; a device after both asks for a
     * rebuild every tick: in its own beforeFluidStep (joins before the networks step), or, duringStep, whenever its
     * ports are read between its before and after (the heavy marks read every device's ports inside the loop over the
     * networks). The first row asks in its first ASK ticks, the second after them: both at once rebuilt every network
     * in the world twice a tick, and a breather test running beside them got no air.
     */
    static final class RebuildAskedMidStep extends Big {
        TankElement a;
        mods.eln.sim.fluid.FluidDevice asker;
        IProcess watch;
        int asked;
        String note;
        static final int ASK = 40;
        /** When the device asks for a rebuild: in its own beforeFluidStep, inside the step (its ports read by the
         *  heavy-network marks), or in its afterFluidStep, with a device after it reading its edges in the same loop. */
        static final int OWN_STEP = 0, IN_STEP = 1, AFTER_STEP = 2;
        final int mode;
        final boolean duringStep;
        boolean inStep, primed;
        int ticked;
        mods.eln.sim.fluid.FluidDevice reader;
        int sameEdges, otherEdges;
        List<mods.eln.sim.fluid.FluidEdge> before = List.of();

        RebuildAskedMidStep(int mode) {
            this.mode = mode;
            this.duringStep = mode == IN_STEP;
        }

        public String id() {
            return mode == IN_STEP ? "fluid_rebuild_asked_inside_the_step_waits" : mode == OWN_STEP ? "fluid_rebuild_asked_mid_step_waits"
                : "fluid_rebuild_asked_after_the_step_waits";
        }

        @Override
        public boolean checkStalls() {
            // (a heavy network rebuilt every tick: it falls behind by design)
            return false;
        }

        public int ticks() {
            return 2 * ASK;
        }

        public void build(TestContext ctx) {
            BlockPos pa = ctx.at(5, 1, 1);
            a = tank(ctx, IRON_TANK, pa, Direction.XN);
            PipeCases.lay(ctx, pa.south(), 0, 8, 4, 0, 8, 4, 16);
            fill(a.vessel, 0.5 * a.vessel.volume * Water.RHO_L, Water.P_ATM, Water.T_AMBIENT);
            // (a second, light network after the heavy one: a list rebuilt to one network ends its loop unnoticed)
            tank(ctx, IRON_TANK, ctx.at(1, 1, 7), Direction.XN);
            asker = new mods.eln.sim.fluid.FluidDevice() {
                public Object fluidLevel() {
                    return a.fluidLevel();
                }

                public List<FluidPort> fluidPorts() {
                    if (inStep) {
                        asked++;
                        mods.eln.fluid.FluidWorld.changed(this);
                    }
                    return List.of();
                }

                public void beforeFluidStep(double dt) {
                    boolean mine = ticked++ < ASK != duringStep;
                    if (!mine || mode == AFTER_STEP) return;
                    if (!primed) a.vessel.slowSteps = 2 * mods.eln.sim.fluid.CoreStep.HEAVY_AFTER;   // (heavy from its first asking tick)
                    primed = true;
                    if (duringStep) inStep = true;
                    else {
                        asked++;
                        mods.eln.fluid.FluidWorld.changed(this);
                    }
                }

                public void afterFluidStep(double dt) {
                    inStep = false;
                    if (mode == AFTER_STEP && ticked <= ASK) {
                        // (this step's edges, read just before asking: not in the reader's beforeFluidStep, after which
                        // another test's device asking in its own beforeFluidStep still rebuilt them before the step;
                        // queue #163 flaked on that, 1 tick of 40)
                        before = mods.eln.fluid.FluidWorld.edgesOf(a.vessel);
                        asked++;
                        mods.eln.fluid.FluidWorld.changed(this);
                    }
                }
            };
            mods.eln.fluid.FluidWorld.add(asker);
            if (mode == AFTER_STEP) {
                // (after the asker in the loop: the edges it reads in afterFluidStep are the ones the step just moved,
                // the same objects the asker read just before it asked, not a rebuild's new ones with no flow yet)
                reader = new mods.eln.sim.fluid.FluidDevice() {
                    public Object fluidLevel() {
                        return a.fluidLevel();
                    }

                    public List<FluidPort> fluidPorts() {
                        return List.of();
                    }

                    public void afterFluidStep(double dt) {
                        if (ticked > ASK) return;
                        var after = mods.eln.fluid.FluidWorld.edgesOf(a.vessel);
                        boolean same = after.size() == before.size() && !after.isEmpty();
                        for (int i = 0; same && i < after.size(); i++) same = after.get(i) == before.get(i);
                        if (same) sameEdges++;
                        else otherEdges++;
                    }
                };
                mods.eln.fluid.FluidWorld.add(reader);
            }
            Eln.simulator.addSlowProcess(watch = dt -> {
                String n = mods.eln.fluid.FluidWorld.heavyAt(a.node.coordonate.pos().asLong());
                if (n != null) note = n;
            });
        }

        public void measure(TestContext ctx) {
            Eln.simulator.removeSlowProcess(watch);
            mods.eln.fluid.FluidWorld.remove(asker);
            if (reader != null) mods.eln.fluid.FluidWorld.remove(reader);
            if (mode == AFTER_STEP) {
                ctx.check("rebuild after the step: the device asked for rebuilds in its afterFluidStep", asked >= ASK - 5, "asked " + asked);
                ctx.check("rebuild after the step: a device after it in the loop still read this step's edges, every tick", otherEdges == 0 && sameEdges >= ASK - 5,
                    sameEdges + " ticks the same edges, " + otherEdges + " new ones");
                return;
            }
            ctx.check("rebuild mid-step: the device asked for rebuilds " + (duringStep ? "inside the step" : "in its own step"), asked >= (duringStep ? 1 : ASK - 5), "asked " + asked);
            ctx.check("rebuild mid-step: the tank's network stepped in the background, and Jade marks it heavy (the marks looked up its ports)", note != null && note.contains("Heavy pipe network"), "" + note);
        }
    }

    /**
     * The inline pump on MVU: tank A's low port -> pipe -> pump -> pipe -> tank B's low port. With cold water in A it
     * moves it to B and draws power; with A full of water at its boiling point (1 atm, 100 C) its line flashes to steam,
     * and it moves that as it moves water (Baughn 2026-11-15: the pump works on gas as on liquid), steam and water both
     * reaching B. (Before, steam at its inlet was a vapour lock: it moved next to nothing and rattled.)
     */
    static final class PumpMovesWater extends Big {
        final boolean boiling;
        TankElement a, b;
        InlinePumpElement p;
        IProcess watch;
        double bWater0, maxW, rLast;
        int ticks, rChanges;
        boolean sawCavitate, sawSteamBound, sawSteamCavitating;
        String steamJade = "", airJade = "";

        /**
         * background: its network starts counted as heavy, so its first steps run on CoreStep's background worker
         * (as a plant too heavy for the server thread does), each held 3 ticks so that ticks pass while one runs, until,
         * each taking no time of its own, they bring it back. Water put into a tank while a step runs is kept; the pump
         * has moved water by the time it is back on the server thread; no water is made or lost.
         */
        final boolean background;
        double booksMoved, booksOff, booksLast, flowKg, flowPeak;
        long buildsSeen;
        boolean sawBackground, sawWaiting, injected, back;
        String note;
        int maxSpan;
        String dumped, dumpedToo;
        double water0, movedInBackground;
        static final double INJECTED = 0.01;

        PumpMovesWater(boolean boiling) {
            this(boiling, false);
        }

        PumpMovesWater(boolean boiling, boolean background) {
            this.boiling = boiling;
            this.background = background;
        }

        public String id() {
            return background ? "inline_pump_moves_water_in_the_background" : boiling ? "inline_pump_cavitates_on_boiling_water" : "inline_pump_moves_water";
        }

        @Override
        public boolean checkStalls() {
            // (its steps are held 3 ticks: it falls behind by design)
            return !background;
        }

        double water() {
            double m = 0;
            var net = mods.eln.fluid.FluidWorld.networkOf(a.vessel);
            if (net != null) for (var n : net.nodes) if (!n.fixed) m += n.mWater;
            return m;
        }

        public int ticks() {
            return 400;
        }

        public void build(TestContext ctx) {
            BlockPos pa = ctx.at(5, 1, 1), pp = ctx.at(5, 1, 3), pb = ctx.at(5, 1, 5);
            a = tank(ctx, IRON_TANK, pa, Direction.XN);   // (its right, +z, faces the pump)
            p = (InlinePumpElement) ctx.placeTransparent(PUMP, pp);
            p.front = Direction.XN;   // (its left, -z: in; its right, +z: out)
            p.reconnect();
            b = tank(ctx, IRON_TANK, pb, Direction.XN);   // (its left, -z, faces the pump)
            PipeCases.lay(ctx, pa.south(), 0, 8, 4, 0, 8, 4, 16);   // (low: the pump's line is low, so it stays flooded)
            PipeCases.lay(ctx, pp.south(), 0, 8, 4, 0, 8, 4, 16);
            BlockPos cable = pp.west(), src = cable.west();
            ctx.placeSix(Ids.six("Medium Voltage Cable"), cable);
            var s = (mods.eln.sixnode.electricalsource.ElectricalSourceElement) ctx.placeSix(SOURCE, src);
            ctx.setVolts(s, mods.eln.Eln.MVU);
            double T = boiling ? Water.TB : Water.T_AMBIENT;
            fill(a.vessel, 0.8 * a.vessel.volume * Water.RHO_L, Water.P_ATM, T);
            bWater0 = b.vessel.mLiquid();
            if (background) {
                a.vessel.slowSteps = 2 * mods.eln.sim.fluid.CoreStep.HEAVY_AFTER;
                water0 = water();
                mods.eln.sim.fluid.CoreStep.testHoldTicks = 3;
            }
            // (a line in service: its iron at the water's temperature; cold, it subcooled the boiling water)
            for (BlockPos q : new BlockPos[]{pa.south(), pp.south()}) PipeCases.warm(ctx, q, T);
            Eln.simulator.addSlowProcess(watch = dt -> {
                if (background) {
                    var net = mods.eln.fluid.FluidWorld.networkOf(a.vessel);
                    boolean bg = net != null && net.background();
                    sawBackground |= bg;
                    if (net != null) {   // (every tick, whatever thread its steps run on; a rebuilt network starts its books anew)
                        double[] books = net.books();
                        if (books[0] < booksLast) flowKg = books[1];   // (rebuilt)
                        else for (var e : net.edges) flowKg += Math.abs(e.flow) * dt;
                        booksLast = books[0];
                        booksMoved = Math.max(booksMoved, books[0]);
                        booksOff = Math.max(booksOff, Math.abs(flowKg - books[1]));
                        flowPeak = Math.max(flowPeak, flowKg);
                        buildsSeen = net.builds;
                    }
                    if (bg) {
                        maxSpan = Math.max(maxSpan, net.span());
                        String n = mods.eln.fluid.FluidWorld.heavyAt(a.node.coordonate.pos().asLong());
                        if (n != null) note = n;
                    }
                    if (net != null && net.pending()) {
                        sawWaiting = true;
                        if (dumped == null && net.dumpWanted == null) {   // (/elnlab fluiddump mid-step, and a bug report beside it)
                            net.dumpNowOrNext(t -> dumped = t);
                            net.dumpNowOrNext(t -> dumpedToo = t);
                        }
                        if (!injected) {   // (a device's write while a background step runs: a cup of cold water into B)
                            injected = true;
                            b.vessel.mWater += INJECTED;
                            b.vessel.energy += INJECTED * Water.hLiquid(Water.T_AMBIENT);
                            b.vessel.update();
                        }
                    }
                    if (sawBackground && !back && a.vessel.slowSteps < mods.eln.sim.fluid.CoreStep.HEAVY_AFTER) {
                        back = true;
                        movedInBackground = b.vessel.mLiquid() - bWater0 - INJECTED;
                    }
                }
                sawCavitate |= boiling ? p.cavitating : p.cavitating && !p.gasBound;
                maxW = Math.max(maxW, p.wantW);
                ticks++;
                if (p.resistor.getR() != rLast) rChanges++;
                rLast = p.resistor.getR();
                // (Jade: gas at its inlet reads as what it moves, steam or air; Baughn 2026-11-15: the pump works on gas as on water)
                if (p.gasBound && p.steamBound) {
                    sawSteamBound = true;
                    sawSteamCavitating |= p.cavitating;
                    steamJade = p.getWaila().get("Speed");
                }
                if (p.gasBound && !p.steamBound) airJade = p.getWaila().get("Speed");
            });
        }

        public void measure(TestContext ctx) {
            Eln.simulator.removeSlowProcess(watch);
            double moved = b.vessel.mLiquid() - bWater0;
            ctx.line("inline pump" + (boiling ? " (boiling feed)" : "") + ": " + p.getWaila() + "; A " + a.getWaila() + "; B " + b.getWaila());
            if (background) {
                var net = mods.eln.fluid.FluidWorld.networkOf(a.vessel);
                double w = water();
                mods.eln.sim.fluid.CoreStep.testHoldTicks = 0;
                moved -= INJECTED;
                ctx.check("background steps: its first steps ran in the background, ticks passing while one ran", sawBackground && sawWaiting, sawBackground + " " + sawWaiting);
                ctx.check("background steps: light again, it is back on the server thread", back && net != null && !net.background(), "slow steps " + a.vessel.slowSteps);
                // (each step as long as the ticks since the last began: fluid time keeps up with the devices')
                ctx.check("background steps: held 3 ticks, its steps stand for 3 or more", maxSpan >= 3, "span " + maxSpan);
                // (what its steps moved is handed out over their ticks: all of it, once)
                ctx.check("background steps: the flows its edges show, tick by tick, add up to what the core handed out", booksMoved > 1e-3 && flowPeak > 0.98 * booksMoved && flowPeak <= booksMoved * (1 + 1e-6) && booksOff <= 1e-6 * booksMoved,
                    String.format("moved %.6f kg, flows sum to %.9f kg, at most %.3g kg from the core's", booksMoved, flowPeak, booksOff) + ", core built " + buildsSeen + " times");
                ctx.check("background steps: a dump asked for mid-step is written as the next step starts", dumped != null && !dumped.isBlank(),
                    dumped == null ? "none" : dumped.length() + " chars");
                ctx.check("background steps: two who ask for a dump both get it", dumped != null && dumped.equals(dumpedToo), "second asker: " + (dumpedToo == null ? "none" : dumpedToo.length() + " characters"));
                ctx.check("background steps: Jade says it is a heavy network", note != null && note.contains("Heavy pipe network"), "" + note);
                ctx.check("background steps: the pump moved water while in the background", movedInBackground > 0.001, String.format("%.4f kg", movedInBackground));
                ctx.check("background steps: water put in while a step ran is kept, none made or lost", injected && Math.abs(w - water0 - INJECTED) < 1e-9 * water0,
                    String.format("%.9f + %.3f -> %.9f kg", water0, INJECTED, w));
            }
            if (!boiling) {
                // (both tanks are sealed: A's air thins and B's compresses until the pump's 0.5 bar head and the fall
                // balance them; with gas able to come back through a pipe's opening, ~0.04 kg reaches B, the rest fills
                // the lines. One stream per edge let 0.2 kg over against 1.1 bar, more than the pump can make.)
                ctx.check("pump: cold water goes from A to B", moved > 0.025, String.format("%.3f kg", moved));
                // (more than its idling: the pump puts its real hydraulic power into the water, over its efficiency, a few W
                // against these low heads; the old law charged the full shut-off head on whatever moved)
                ctx.check("pump: it draws power doing it", maxW > mods.eln.oil.InlinePumpDescriptor.IDLE_W + 1, String.format("%.0f W", maxW));
                // (every change rebuilds the circuit's matrix: its resistor follows the demand's 1 s mean, mods.eln.sim.AveragedDraw)
                ctx.check("pump: its resistor changes at most once a second", rChanges <= ticks / 20 + 2, rChanges + " changes in " + ticks + " ticks");
                ctx.check("pump: it primed itself (passed the line's air on) and then pumped water", p.totalKg > 0.05, String.format("%.3f kg", p.totalKg));
                ctx.check("pump: Jade says it is moving the air at its inlet", airJade.contains("(air)"), airJade);
            } else {
                ctx.check("pump: boiling feed doesn't vapour-lock it: it keeps moving it (over 0.05 kg reach B)", moved > 0.05, String.format("%.3f kg", moved));
                ctx.check("pump: steam at its inlet is not cavitation (no rattle)", !sawSteamCavitating, "");
                ctx.check("pump: Jade says it is moving the steam at its inlet, not cavitating", !sawSteamBound || steamJade.contains("(steam)") && !steamJade.contains("CAVITATING"),
                    sawSteamBound + ": " + steamJade);
            }
        }
    }

    /**
     * The pressure valve between two alloy tanks: A at 10 bar (steam over hot water), B air at 1 atm. Reducing at 3 bar:
     * B settles near 3 bar while A stays higher; relief at 9 bar: A falls to about 9 bar and stops there (B, as big
     * as A, would otherwise have taken it down to ~8.4).
     */
    static final class PressureValve extends Big {
        final int pmode;
        TankElement a, b;
        ValvePart v;

        PressureValve(int pmode) {
            this.pmode = pmode;
        }

        public String id() {
            return pmode == ValvePart.REDUCING ? "pressure_valve_reducing" : "pressure_valve_relief";
        }

        public int ticks() {
            return 600;
        }

        public void build(TestContext ctx) {
            BlockPos pa = ctx.at(2, 1, 1), pv = ctx.at(3, 1, 1), pb = ctx.at(4, 1, 1);
            a = tank(ctx, ALLOY_TANK, pa, Direction.XN);   // (its back, +x, faces the valve)
            b = tank(ctx, ALLOY_TANK, pb, Direction.XP);   // (its back, -x, faces the valve)
            PipeCases.lay(ctx, pv, 1, 0, 12, 8, 8, 12, 8, 16, 12, 8);   // (between the tanks' high, vapour ports)
            VoxelNode n = ctx.voxelByEntity(pv);
            String err = n == null ? "no pipe node" : n.addValve(8, 12, 8, ValvePart.PRESSURE);
            if (err != null) throw new IllegalStateException("valve: " + err);
            for (var part : n.parts) if (part instanceof ValvePart vp) v = vp;
            v.pmode = pmode;
            v.setPa = (pmode == ValvePart.REDUCING ? 3 : 9) * 1e5;
            v.flow = 1;   // (toward +x: A to B)
            double T = Water.tsat(10e5);
            fill(a.vessel, 0.3 * a.vessel.volume * Water.RHO_L, 10e5, T);
            // (a line in service: its iron at the steam's temperature; cold, it condensed A's steam and cooled A)
            PipeCases.warm(ctx, pv, T);
        }

        public void measure(TestContext ctx) {
            double pa = a.vessel.P() / 1e5, pb = b.vessel.P() / 1e5;
            ctx.line("pressure valve: A " + a.getWaila() + "; B " + b.getWaila() + "; pipe " + ctx.voxelByEntity(ctx.at(3, 1, 1)).getWaila(true));
            ctx.line(String.format("pressure valve (%s): A %.2f bar, B %.2f bar, %.0f%% open", pmode == ValvePart.REDUCING ? "reducing 3" : "relief 9", pa, pb, v.lift * 100));
            if (pmode == ValvePart.REDUCING) {
                ctx.check("reducing valve: B held near 3 bar (2.5-3.6)", pb > 2.5 && pb < 3.6, String.format("%.2f bar", pb));
                ctx.check("reducing valve: A stays well above it", pa > 5, String.format("%.2f bar", pa));
            } else {
                // (A, a one-block tank of hot water, cools as it stands: its saturated pressure falls below 9 on its own)
                ctx.check("relief valve: A let down to about 9 bar and held (7.8-9.6)", pa > 7.8 && pa < 9.6, String.format("%.2f bar", pa));
                ctx.check("relief valve: B took what A let go, and no more (1.2 bar to 3 under A's)", pb > 1.2 && pb < pa - 3, String.format("%.2f bar", pb));
            }
        }
    }

    /** A 2 x 2 x 3 box of iron tanks at (2..3, 1..3, 2..3), bottom layer first. */
    static java.util.List<TankElement> box(TestContext ctx) {
        java.util.List<TankElement> out = new java.util.ArrayList<>();
        for (int y = 1; y <= 3; y++)
            for (int x = 2; x <= 3; x++)
                for (int z = 2; z <= 3; z++) out.add((TankElement) ctx.placeTransparent(IRON_TANK, ctx.at(x, y, z)));
        return out;
    }

    static double water(java.util.List<TankElement> ts) {
        java.util.Set<FluidNode> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        double w = 0;
        for (TankElement t : ts) if (seen.add(t.vessel)) w += t.vessel.mLiquid();
        return w;
    }

    /**
     * Baughn 2026-10-29: tank blocks of a tier filling a box are one vessel. A 2 x 2 x 3 box of iron tanks: one node
     * holding 12 x 12 buckets; its ports on the box's outer faces (top: steam to a tank over a pipe; a low side port of
     * the bottom layer: water to another).
     */
    static final class TankBox extends Big {
        java.util.List<TankElement> ts;
        TankElement b, c;
        double cWater0;

        public String id() {
            return "tank_box_merges";
        }

        public int ticks() {
            return 300;
        }

        public void build(TestContext ctx) {
            ts = box(ctx);
            // a tank B west of it, its top piped to the box's top; a tank C east of it, piped to a low port of its bottom layer
            b = tank(ctx, ALLOY_TANK, ctx.at(0, 1, 2), Direction.XN);
            c = tank(ctx, ALLOY_TANK, ctx.at(5, 1, 3), Direction.XP);   // (its back, -x, faces the pipe)
            PipeCases.lay(ctx, ctx.at(2, 4, 2), 1, 8, 0, 8, 8, 8, 8, 0, 8, 8);
            PipeCases.lay(ctx, ctx.at(1, 4, 2), 1, 16, 8, 8, 0, 8, 8);
            PipeCases.lay(ctx, ctx.at(0, 4, 2), 1, 16, 8, 8, 8, 8, 8, 8, 0, 8);
            PipeCases.lay(ctx, ctx.at(0, 3, 2), 1, 8, 16, 8, 8, 0, 8);
            PipeCases.lay(ctx, ctx.at(0, 2, 2), 1, 8, 16, 8, 8, 0, 8);
            PipeCases.lay(ctx, ctx.at(4, 1, 3), 1, 0, 4, 8, 16, 4, 8);
            // half full of water at 10 bar, saturated
            var g = ts.get(0).group;
            if (g != null) fill(g.node, 0.5 * g.node.volume * Water.RHO_L, 10e5, Water.tsat(10e5));
            cWater0 = c.vessel.mLiquid();
        }



        public void measure(TestContext ctx) {
            var g = ts.get(0).group;
            boolean one = g != null;
            for (TankElement t : ts) one &= t.group == g && t.vessel == g.node;
            ctx.check("tank box: all 12 blocks are one vessel, 2 x 3 x 2", one && g.sx == 2 && g.sy == 3 && g.sz == 2,
                g == null ? "no group" : g.sx + " x " + g.sy + " x " + g.sz + ", " + g.members.size() + " blocks");
            if (g == null) return;
            double buckets = mods.eln.sim.fluid.EaUnits.mbOfM3(g.node.volume) / 1000;
            ctx.check("tank box: it holds 12 x 12 buckets", Math.abs(buckets - 144) < 0.5, String.format("%.1f buckets", buckets));
            ctx.line("tank box: " + ts.get(0).getWaila() + "; B " + b.getWaila() + "; C " + c.getWaila());
            ctx.check("tank box: its top port gives steam (B got some; far less than C's water)", b.vessel.mWater > 0.0003 && b.vessel.mWater < 0.2 * (c.vessel.mLiquid() - cWater0),
                String.format("%.4f kg", b.vessel.mWater));
            ctx.check("tank box: a low port of its bottom layer gives water (C got water)", c.vessel.mLiquid() > cWater0 + 0.01,
                String.format("%.3f kg", c.vessel.mLiquid() - cWater0));
            // (Baughn: a box draws a flange only where a pipe meets it)
            int withPipes = 0, top = 0, east = 0;
            for (TankElement t : ts) {
                if (t.coupled != 0) withPipes++;
                var cc = t.node.coordonate;
                if (cc.equals(new mods.eln.misc.Coordonate(ctx.at(2, 3, 2), ctx.level()))) top = t.coupled;
                if (cc.equals(new mods.eln.misc.Coordonate(ctx.at(3, 1, 3), ctx.level()))) east = t.coupled;
            }
            ctx.check("tank box: flanges only where pipes meet it (two blocks: the top one, the east low one)",
                withPipes == 2 && top == 1 << 12 && east == 1 << 10, String.format("%d blocks; top %x, east %x", withPipes, top, east));
        }
    }

    /**
     * Baughn 2026-11-03: a lone tank showed all seven flanges, and a flange's nozzle stopped short of the curved shell (one
     * could look into it). A tank draws a flange only where a pipe meets the port: lone tank A with no pipe has none;
     * tanks B and C piped low port to low port have one each, on the facing sides, as their renders read it. And every
     * side nozzle, in any box up to 3 x 3 x 3, reaches inside the shell all round its bore (unless its port is so near
     * the box's corner that the bore passes beside the shell).
     */
    static final class TankFlanges extends Big {
        TankElement a, b, c;

        public String id() {
            return "tank_flanges_where_piped";
        }

        public void build(TestContext ctx) {
            a = tank(ctx, IRON_TANK, ctx.at(1, 1, 6), Direction.XN);
            b = tank(ctx, ALLOY_TANK, ctx.at(2, 1, 1), Direction.XN);   // (its back, +x, faces the pipe)
            c = tank(ctx, ALLOY_TANK, ctx.at(4, 1, 1), Direction.XP);   // (its back, -x, faces the pipe)
            // non-default 0.5 iron pipe on alloy tanks: the alloy-tank fallback (0.75 alloy) would fail both radius and metal checks
            PipeCases.lay(ctx, ctx.at(3, 1, 1), new mods.eln.node.voxel.PipeSpec(0.5, false, false), 0, 4, 8, 16, 4, 8);
            // 2.0 alloy pipe on B's top port (radius 1.0 px, distinct from the alloy tank fallback 0.75 px)
            PipeCases.lay(ctx, ctx.at(2, 2, 1), new mods.eln.node.voxel.PipeSpec(2.0, true, false), 8, 0, 8, 8, 8, 8);
        }

        static mods.eln.oil.TankRender render(TankElement t) {
            var bos = new java.io.ByteArrayOutputStream();
            t.networkSerialize(new java.io.DataOutputStream(bos));
            var r = new mods.eln.oil.TankRender(null, t.getDescriptor());
            r.networkUnserialize(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bos.toByteArray())));
            return r;
        }

        /** Whether (u, v) (px, box coordinates across the box's floor) is inside the shell of a box sx x sz (its flats' ellipse). */
        static boolean inShell(double u, double v, int sx, int sz) {
            double r = mods.eln.oil.TankRender.SHELL_R * mods.eln.oil.TankRender.FLATS;
            double du = (u - sx * 8.0) / (r * sx), dv = (v - sz * 8.0) / (r * sz);
            return du * du + dv * dv < 1;
        }

        public void measure(TestContext ctx) {
            var ra = render(a);
            var rb = render(b);
            var rc = render(c);
            ctx.check("tank flanges: a lone tank with no pipe draws none", a.coupled == 0 && ra.coupled == 0, Integer.toHexString(ra.coupled));
            ctx.check("tank flanges: B draws its east low and top ports", rb.coupled == ((1 << 10) | (1 << 12)), Integer.toHexString(rb.coupled));
            ctx.check("tank flanges: C draws one, its west low port (the pipe's)", rc.coupled == 1 << 8, Integer.toHexString(rc.coupled));
            ctx.check("tank flanges: B publishes connected 0.5 iron pipe (0.25 px, not alloy fallback)",
                Math.abs(rb.portRadius(10) - 0.25f) < 1e-4 && !rb.portAlloy(10),
                String.format("r=%.3f alloy=%b", rb.portRadius(10), rb.portAlloy(10)));
            ctx.check("tank flanges: C publishes connected 0.5 iron pipe (0.25 px, not alloy fallback)",
                Math.abs(rc.portRadius(8) - 0.25f) < 1e-4 && !rc.portAlloy(8),
                String.format("r=%.3f alloy=%b", rc.portRadius(8), rc.portAlloy(8)));
            ctx.check("tank flanges: B publishes connected 2.0 alloy pipe on its top port (1.0 px)",
                Math.abs(rb.portRadius(12) - 1.0f) < 1e-4 && rb.portAlloy(12),
                String.format("r=%.3f alloy=%b", rb.portRadius(12), rb.portAlloy(12)));
            var sideNode = (VoxelNode) mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(ctx.at(3, 1, 1), ctx.level()));
            var topNode = (VoxelNode) mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(ctx.at(2, 2, 1), ctx.level()));
            var sidePipe = sideNode == null ? null : sideNode.parts.stream().filter(p -> p instanceof mods.eln.node.voxel.PipePart).map(p -> (mods.eln.node.voxel.PipePart) p).findFirst().orElse(null);
            var topPipe = topNode == null ? null : topNode.parts.stream().filter(p -> p instanceof mods.eln.node.voxel.PipePart).map(p -> (mods.eln.node.voxel.PipePart) p).findFirst().orElse(null);
            ctx.check("tank flanges: server marks pipe ends meeting drawn tank ports",
                sidePipe != null && sidePipe.tankEnds == 3 && topPipe != null && topPipe.tankEnds == 1,
                String.format("side=%s top=%s", sidePipe == null ? "null" : sidePipe.tankEnds, topPipe == null ? "null" : topPipe.tankEnds));
            // breaking tank C clears its end of tankEnds so that pipe end gets its flange back
            ctx.level().removeBlock(c.node.coordonate.pos(), false);
            if (sideNode != null) sideNode.refreshTankEnds();
            ctx.check("tank flanges: breaking tank C clears its tankEnds bit so the pipe flange comes back",
                sidePipe != null && sidePipe.tankEnds == 1,
                String.format("side=%s", sidePipe == null ? "null" : sidePipe.tankEnds));
            // swap B's top pipe in place for a 1.0 iron pipe while coupling stays unchanged: must republish new spec
            if (topNode != null) topNode.removePart(0, false);
            PipeCases.lay(ctx, ctx.at(2, 2, 1), mods.eln.node.voxel.PipeSpec.IRON, 8, 0, 8, 8, 8, 8);
            boolean republished = b.refreshCoupled();
            var rb2 = render(b);
            ctx.check("tank flanges: swapping the top pipe in place republishes its new size and metal",
                republished && rb2.coupled == rb.coupled && Math.abs(rb2.portRadius(12) - 0.5f) < 1e-4 && !rb2.portAlloy(12),
                String.format("republished=%b coupled=%x r=%.3f alloy=%b", republished, rb2.coupled, rb2.portRadius(12), rb2.portAlloy(12)));
            ctx.check("tank flanges: the ports still work (kits end at them): seven on a lone tank", b.fluidPorts().size() == 8 && a.getWaila().containsKey(mods.eln.i18n.I18N.tr("Pipes")),
                b.fluidPorts().size() + " ports");
            // every side port of a box up to 3 x 3 x 3, on every outer face and pipe radius: pipe and collar reach inside the shell
            var r = rb;
            String bad = "";
            int checked = 0, turned = 0;
            for (double rad : new double[]{0.25, 0.5, 0.75, mods.eln.oil.TankRender.NOZZLE_R})
                for (int sx = 1; sx <= 3; sx++)
                    for (int sz = 1; sz <= 3; sz++)
                        for (int ox = 0; ox < sx; ox++)
                            for (int oz = 0; oz < sz; oz++)
                                for (int face = 2; face <= 5; face++) {
                                    boolean alongX = face >= 4, high = face == 3 || face == 5;
                                    int o = alongX ? ox : oz, n = alongX ? sx : sz;
                                    if (o != (high ? n - 1 : 0)) continue;   // (an outer face only)
                                    r.sx = sx;
                                    r.sz = sz;
                                    r.ox = ox;
                                    r.oz = oz;
                                    int nAcross = alongX ? sz : sx, oAcross = alongX ? oz : ox;
                                    double across = oAcross * 16 + 8;
                                    float[] sp = r.sidePort(face, rad);
                                    double rf = mods.eln.node.voxel.PipeSpec.flangeRadius(rad);
                                    boolean ok = sp[2] > sp[1] && sp[0] > sp[2];
                                    if (sp[3] != 0) {
                                        // beside the shell (Baughn 2026-11-09, a corner port): turns toward the shell, pipe end is in it
                                        double th = Math.toRadians(sp[3]), sign = face == 2 || face == 5 ? -1 : 1;
                                        double du = high ? -Math.cos(th) : Math.cos(th), dv = sign * -Math.sin(th);
                                        double faceAt = high ? (o + 1) * 16 : o * 16;
                                        double eu = faceAt + du * sp[0], ev = across + dv * sp[0];
                                        ok &= sp[0] < 24;
                                        for (int k = -1; k <= 1; k += 2) {
                                            double wu = eu - k * dv * rad, wv = ev + k * du * rad;
                                            ok &= alongX ? inShell(wu, wv, sx, sz) : inShell(wv, wu, sx, sz);
                                        }
                                        if (!ok) bad += String.format(" r=%.2f %dx%d (%d,%d) face %d turned %.0f len %.1f;", rad, sx, sz, ox, oz, face, sp[3], sp[0]);
                                        turned++;
                                        continue;
                                    }
                                    double faceAt = high ? (o + 1) * 16 : o * 16, end = high ? faceAt - sp[0] : faceAt + sp[0];
                                    double colEnd = high ? faceAt - sp[2] : faceAt + sp[2];
                                    for (int k = 0; k < 24; k++) {
                                        double w = across + rad * Math.cos(2 * Math.PI * k / 24);
                                        double wc = across + rf * Math.cos(2 * Math.PI * k / 24);
                                        ok &= (alongX ? inShell(end, w, sx, sz) : inShell(w, end, sx, sz));
                                        ok &= (alongX ? inShell(colEnd, wc, sx, sz) : inShell(wc, colEnd, sx, sz));
                                        if (!ok) {
                                            bad += String.format(" r=%.2f %dx%d (%d,%d) face %d;", rad, sx, sz, ox, oz, face);
                                            break;
                                        }
                                    }
                                    checked++;
                                }
            ctx.check("tank flanges: every side port and collar reaches inside the shell all round its bore", bad.isEmpty() && checked > 80 && turned > 20, checked + " straight, " + turned + " turned;" + bad);
            r.sx = r.sz = 1;
            r.ox = r.oz = 0;
            float[] tp = r.topPort(0.5);
            ctx.check("tank flanges: a lone tank's top port reaches below its flat top (15 px)", 16 - tp[0] < 15 && tp[2] > tp[1], String.format("%.2f px, collar %.2f..%.2f", 16 - tp[0], tp[1], tp[2]));
        }
    }

    /**
     * Baughn 2026-11-03: a viewglass. What a tank's render reads for its sight glass: the water's share and whether its
     * gas is steam. A hot tank half full at 10 bar shows half and steam; a cold one a third full shows a third and air; a
     * box of two stacked tanks shows its one level from its lowest block, which draws it the box's height (the other
     * block draws none). A tank of diesel alone is drawn in diesel's colour (AdventurAgent 2026-12-26: blue as water).
     */
    static final class TankSightGlass extends Big {
        TankElement hot, cold, low, high, diesel;

        public String id() {
            return "tank_sight_glass";
        }

        public void build(TestContext ctx) {
            hot = tank(ctx, ALLOY_TANK, ctx.at(1, 1, 1), Direction.XN);
            cold = tank(ctx, IRON_TANK, ctx.at(3, 1, 1), Direction.XN);
            low = (TankElement) ctx.placeTransparent(IRON_TANK, ctx.at(5, 1, 1));
            high = (TankElement) ctx.placeTransparent(IRON_TANK, ctx.at(5, 2, 1));
            fill(hot.vessel, 0.5 * hot.vessel.volume * Water.RHO_L, 10e5, Water.tsat(10e5));
            fill(cold.vessel, cold.vessel.volume * Water.RHO_L / 3, Water.P_ATM, 293.15);
            if (low.group != null) fill(low.group.node, 0.75 * low.group.node.volume * Water.RHO_L, Water.P_ATM, 293.15);
            diesel = tank(ctx, IRON_TANK, ctx.at(7, 1, 1), Direction.XN);
            fill(diesel.vessel, 0, Water.P_ATM, 293.15);
            var oil = oil();
            mods.eln.sim.fluid.EaUnits.add(diesel.vessel, oil.id, 0.5 * diesel.vessel.volume * oil.rhoL, 293.15, false, false);
            diesel.vessel.energy = diesel.vessel.energyAt(293.15);
            diesel.vessel.update();
        }

        static mods.eln.sim.fluid.Species oil() {
            return mods.eln.sim.fluid.SpeciesRegistry.get().byId(StillPotCases.sp("diesel"));
        }

        /** What r draws: {vertices, those tinted colour (0xRRGGBB)}. */
        static int[] drawn(mods.eln.oil.TankRender r, int colour) {
            mods.eln.gl.GlFrame.beginRenderFrame();
            var f = mods.eln.gl.GlFrame.open();
            try {
                r.draw();
            } finally {
                mods.eln.gl.GlFrame.close();
            }
            int[] n = {0, 0};
            for (var b : f.batches().values())
                for (int i = 0; i < b.floats; i += mods.eln.gl.GlFrame.STRIDE) {
                    n[0]++;
                    if ((Float.floatToRawIntBits(b.data[i + 5]) & 0xFFFFFF) == colour) n[1]++;
                }
            return n;
        }

        /** The one liquid t's glass shows: {its top, the vertices it adds to the tank, those of them tinted colour}; null for other than one. */
        static double[] liquid(TankElement t, int colour) {
            var r = TankFlanges.render(t);
            if (r.glass.tops.length != 1) return null;
            double top = r.glass.tops[0];
            int[] with = drawn(r, colour);
            r.glass = mods.eln.oil.SightGlass.EMPTY;
            int[] without = drawn(r, colour);
            return new double[]{top, with[0] - without[0], with[1] - without[1]};
        }

        public void measure(TestContext ctx) {
            int orange = oil().colour;
            double[] d = liquid(diesel, orange), w = liquid(cold, orange), b = liquid(low, orange);
            ctx.check("sight glass: a tank half full of diesel alone draws half a glass, all of it diesel's colour",
                d != null && Math.abs(d[0] - 0.5) < 0.03 && d[1] > 0 && d[2] == d[1], java.util.Arrays.toString(d));
            ctx.check("sight glass: a third of water, and three quarters in the box, are drawn in the window's blue (no tint)",
                w != null && b != null && Math.abs(w[0] - 1 / 3.0) < 0.03 && Math.abs(b[0] - 0.75) < 0.03 && w[1] > 0 && b[1] > 0 && w[2] == 0 && b[2] == 0,
                java.util.Arrays.toString(w) + ", " + java.util.Arrays.toString(b));
            var rh = TankFlanges.render(hot);
            var rc = TankFlanges.render(cold);
            var rl = TankFlanges.render(low);
            var ru = TankFlanges.render(high);
            ctx.check("sight glass: a hot tank half full shows half, and steam over it", Math.abs(rh.fill - 0.5) < 0.05 && rh.steam,
                String.format("%.3f, steam %b", rh.fill, rh.steam));
            ctx.check("sight glass: a cold tank a third full shows a third, and air over it", Math.abs(rc.fill - 1 / 3f) < 0.03 && !rc.steam,
                String.format("%.3f, steam %b", rc.fill, rc.steam));
            ctx.check("sight glass: a box of two shows its level once, from its lowest block, two blocks high",
                low.group != null && rl.draws && !ru.draws && rl.sy == 2 && Math.abs(rl.fill - 0.75) < 0.03,
                String.format("group %s, draws %b/%b, sy %d, %.3f", low.group != null, rl.draws, ru.draws, rl.sy, rl.fill));
        }
    }

    /**
     * Incognito 2026-11-25: a 2 x 1 x 2 iron tank box pumped full (its liquid 1.000047 of its volume at nominal density,
     * compressed against the walls at about 6 bar) saved its blocks' shares with negative air and NaN energy; reloaded, the
     * box fell 1 K per update to -153 C. Filled as that box was and reloaded like a world load: its shares are finite and
     * not negative, and the box comes back with its water, air, energy and temperature.
     */
    static final class TankBoxOverFullReloads extends Big {
        final java.util.List<BlockPos> at = new java.util.ArrayList<>();
        String bad = "", line = "";

        public String id() {
            return "tank_box_over_full_reloads";
        }

        public int ticks() {
            return 4;
        }

        public void build(TestContext ctx) {
            for (int x = 2; x <= 3; x++)
                for (int z = 2; z <= 3; z++) {
                    ctx.placeTransparent(IRON_TANK, ctx.at(x, 1, z));
                    at.add(ctx.at(x, 1, z));
                }
            var g = ShaftArtCases.TankBoxReloads.at(ctx, at.get(0)).group;
            if (g == null || g.members.size() != 4) {
                bad = "not a box when built";
                return;
            }
            FluidNode n = g.node;
            n.mWater = 1.000047 * n.volume * Water.RHO_L;
            n.extra = null;
            n.mAir = 1.63e-3 * n.volume;   // (the live box's 5.5 mg)
            n.energy = n.energyAt(291.47);
            n.update();
        }

        public void measure(TestContext ctx) {
            if (bad.isEmpty()) check(ctx);
            ctx.line("tank box over full: " + line);
            ctx.check("tank box over full: its shares are sane and it reloads unchanged", bad.isEmpty(), bad);
        }

        void check(TestContext ctx) {
            var g = ShaftArtCases.TankBoxReloads.at(ctx, at.get(0)).group;
            if (g == null) {
                bad = "not a box before the reload";
                return;
            }
            FluidNode n = g.node;
            n.update();
            double w0 = n.mWater, a0 = n.mAir, u0 = n.energy, t0 = n.T();
            line = String.format("before: %.6f kg water, %.3g kg air, %.1f J, %.2f C, %.2f bar, liquid %.6f of its volume", w0, a0, u0, t0 - Water.T0, n.P() / 1e5,
                n.liquidVolume() / n.volume);
            if (n.liquidVolume() <= n.volume) bad += "not over full; ";
            try {
                var wb = mods.eln.oil.TankGroup.class.getDeclaredMethod("writeBack");
                wb.setAccessible(true);
                wb.invoke(g);
            } catch (ReflectiveOperationException e) {
                bad += e + "; ";
                return;
            }
            double su = 0, sw = 0, sa = 0;
            for (TankElement m : g.members) {
                if (!Double.isFinite(m.own.energy) || m.own.mWater < 0 || m.own.mAir < 0)
                    bad += String.format("share %.6f kg water, %.3g kg air, %s J; ", m.own.mWater, m.own.mAir, m.own.energy);
                su += m.own.energy;
                sw += m.own.mWater;
                sa += m.own.mAir;
            }
            if (Math.abs(su - u0) > 1e-6 * Math.abs(u0) || Math.abs(sw - w0) > 1e-9 * w0 || Math.abs(sa - a0) > 1e-9 * a0 + 1e-15)
                bad += String.format("shares sum to %.6f kg, %.3g kg, %.1f J; ", sw, sa, su);
            try {
                ShaftArtCases.reloadAll(ctx, at);
            } catch (ReflectiveOperationException e) {
                bad += e + "; ";
                return;
            }
            var g2 = ShaftArtCases.TankBoxReloads.at(ctx, at.get(0)).group;
            if (g2 == null) {
                bad += "not a box after the reload; ";
                return;
            }
            FluidNode r = g2.node;
            r.update();
            line += String.format("; after: %.6f kg water, %.3g kg air, %.1f J, %.2f C, %.2f bar", r.mWater, r.mAir, r.energy, r.T() - Water.T0, r.P() / 1e5);
            // (the saves are floats: 1e-6 relative)
            if (!Double.isFinite(r.energy) || Math.abs(r.energy - u0) > 1e-5 * Math.abs(u0) || Math.abs(r.mWater - w0) > 1e-6 * w0 || r.mAir < 0
                || Math.abs(r.T() - t0) > 0.05)
                bad += "the reloaded box differs; ";
        }
    }

    /**
     * A tank saved with NaN energy and negative air (as the over-full boxes of 2026-11-25 were) loads healed: its water
     * kept, no air below 0, its energy finite, at the local ambient temperature (it fell 1 K per update to -153 C).
     */
    static final class TankHealsOnLoad implements TestCase {
        String bad = "", line = "";

        public String id() {
            return "tank_heals_corrupt_save_on_load";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 10;
        }

        public void build(TestContext ctx) {
            BlockPos p = ctx.at(1, 1, 1);
            TankElement t = tank(ctx, IRON_TANK, p, Direction.XN);
            fill(t.own, 0.5 * t.own.volume * Water.RHO_L, Water.P_ATM, 330);
            double w = t.own.mWater;
            ctx.after(2, () -> reload(ctx, p, w));
        }

        void reload(TestContext ctx, BlockPos p, double w) {
            try {
                var r = mods.eln.gametest.Reload.node(ctx.level(), p, tag -> {
                    var el = OilCases.FuelBySpecies.holding(tag, "vesselW");
                    el.putDouble("vesselU", Double.NaN);
                    el.putDouble("vesselA", -0.16);
                    return tag;
                });
                var f = (TankElement) ((mods.eln.node.transparent.TransparentNode) r.fresh).element;
                double amb = mods.eln.sim.Ambient.kelvin(f.node.coordonate);
                line = String.format("loaded: %.4f kg water (saved %.4f), %.3g kg air, %.1f J, %.2f C (ambient %.2f C)", f.own.mWater, w, f.own.mAir, f.own.energy,
                    f.own.T() - Water.T0, amb - Water.T0);
                if (!Double.isFinite(f.own.energy) || f.own.mAir < 0 || Math.abs(f.own.mWater - w) > 1e-6 * w || Math.abs(f.own.T() - amb) > 1) bad = line;
            } catch (ReflectiveOperationException e) {
                bad = e.toString();
            }
        }

        public void measure(TestContext ctx) {
            ctx.line("tank heals on load: " + line);
            ctx.check("tank heals on load: NaN energy and negative air load as its water at the ambient", bad.isEmpty(), bad);
        }
    }

    /**
     * A pipe piece saved with heavy oil and water heals on load with its oil counted (Gemini's review, 2026-11-25: the
     * pipe healed its water and air, then took its other species on, so their energy was missing): saved with a NaN
     * energy, it loads with its oil, at 20 C; saved with a sound energy but a negative mass of oil, it loads with none,
     * at 20 C.
     */
    static final class PipeHealsOnLoad implements TestCase {
        final boolean negativeOil;
        String bad = "", line = "";

        PipeHealsOnLoad(boolean negativeOil) {
            this.negativeOil = negativeOil;
        }

        public String id() {
            return negativeOil ? "pipe_heals_negative_oil_on_load" : "pipe_heals_nan_energy_with_oil_on_load";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 10;
        }

        public void build(TestContext ctx) {
            BlockPos p = ctx.at(1, 1, 1);
            PipeCases.lay(ctx, p, 0, 0, 8, 8, 16, 8, 8);
            ctx.after(2, () -> reload(ctx, p));
        }

        void reload(TestContext ctx, BlockPos p) {
            try {
                var r = mods.eln.gametest.Reload.node(ctx.level(), p, tag -> {
                    var pt = OilCases.FuelBySpecies.holding(tag, "pts");
                    pt.putDouble("w", 0.01);
                    pt.putDouble("a", 1e-6);
                    pt.putDouble("u", negativeOil ? 800 : Double.NaN);
                    pt.putInt("fv", mods.eln.fluid.FluidSaves.FORMAT);
                    var sp = new net.minecraft.nbt.CompoundTag();
                    sp.putDouble("eln:heavy_oil", negativeOil ? -0.002 : 0.005);
                    pt.put("s", sp);
                    return tag;
                });
                var vn = (VoxelNode) r.fresh;
                int oil = mods.eln.sim.fluid.SpeciesRegistry.get().id("eln:heavy_oil");
                for (var part : vn.parts)
                    if (part instanceof mods.eln.node.voxel.PipePart pp && pp.fluid != null) {
                        FluidNode f = pp.fluid;
                        line = String.format("loaded: %.4f kg water, %.4f kg heavy oil, %.3g kg air, %.2f J, %.2f C", f.mWater, f.mass(oil), f.mAir, f.energy, f.T() - Water.T0);
                        double wantOil = negativeOil ? 0 : 0.005;
                        if (!Double.isFinite(f.energy) || Math.abs(f.mass(oil) - wantOil) > 1e-9 || Math.abs(f.mWater - 0.01) > 1e-9 || Math.abs(f.T() - Water.T_AMBIENT) > 0.5)
                            bad = line;
                    }
                if (line.isEmpty()) bad = "no pipe piece loaded";
            } catch (ReflectiveOperationException e) {
                bad = e.toString();
            }
        }

        public void measure(TestContext ctx) {
            ctx.line("pipe heals on load: " + line);
            ctx.check(negativeOil ? "pipe heals on load: negative oil goes, at 20 C" : "pipe heals on load: NaN energy, its oil kept and counted, at 20 C", bad.isEmpty(), bad);
        }
    }

    /**
     * Two crossing pipe pieces and their junction, saved with a NaN energy, heal on load at the ambient where they stand
     * (#608: at 20 C, whatever the biome): here 50 C, held by Ambient.fixedC. So this shows that they ask Ambient, not
     * that the biome's own value is found while a world loads (fixedC answers before any lookup).
     */
    static final class PipeHealsAtLocalAmbient implements TestCase {
        static final double AMBIENT_C = 50;
        String line = "";
        int seen, right;

        public String id() {
            return "pipe_heals_at_the_local_ambient";
        }

        public int width() {
            return 3;
        }

        public void build(TestContext ctx) {
            BlockPos p = ctx.at(1, 1, 1);
            PipeCases.lay(ctx, p, 0, 0, 8, 8, 16, 8, 8);
            String err = ctx.voxelAt(p).addJoined(new mods.eln.node.voxel.PipePart(0, new int[]{8, 8, 8, 8, 16, 8}), 8, 8, 8);
            ctx.check("pipe heals at the local ambient: the tee is built", err == null, String.valueOf(err));
            Double was = mods.eln.sim.Ambient.fixedC;
            mods.eln.sim.Ambient.fixedC = AMBIENT_C;
            try {
                var r = mods.eln.gametest.Reload.node(ctx.level(), p, tag -> {
                    var el = OilCases.FuelBySpecies.holding(tag, "parts");
                    for (int i = 0; i < el.getIntOr("parts", 0); i++) {
                        var pt = el.getCompoundOrEmpty("p" + i);
                        if (pt.contains("u")) pt.putDouble("u", Double.NaN);
                    }
                    return tag;
                });
                for (var part : ((VoxelNode) r.fresh).parts) {
                    FluidNode f = part instanceof mods.eln.node.voxel.PipePart pp ? pp.fluid : part instanceof mods.eln.node.voxel.JunctionPart j ? j.fluid : null;
                    if (f == null) continue;
                    seen++;
                    if (Math.abs(f.T() - Water.T0 - AMBIENT_C) < 0.5) right++;
                    line += String.format("%s %.2f C; ", part.kind(), f.T() - Water.T0);
                }
            } catch (ReflectiveOperationException e) {
                line = e.toString();
            } finally {
                mods.eln.sim.Ambient.fixedC = was;
            }
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe heals at the local ambient: three pieces and their junction, at 50 C", seen == 4 && right == seen, line);
        }
    }

    /** Breaking a block of a 2 x 2 x 3 box: what's left isn't a box, so 11 one-block tanks, each with its share by layer. */
    static final class TankBoxSplits extends Big {
        java.util.List<TankElement> ts;
        double before;

        public String id() {
            return "tank_box_splits_on_break";
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            ts = box(ctx);
            var g = ts.get(0).group;
            if (g != null) fill(g.node, 0.6 * g.node.volume * Water.RHO_L, Water.P_ATM, 293.15);
            before = water(ts);
            TankElement gone = ts.remove(ts.size() - 1);   // (the top layer's last corner)
            ctx.level().removeBlock(gone.node.coordonate.pos(), false);
        }

        public void measure(TestContext ctx) {
            boolean alone = true;
            for (TankElement t : ts) alone &= t.group == null && t.vessel == t.own;
            double after = water(ts);
            ctx.check("tank box split: 11 one-block tanks (not a box)", alone && ts.size() == 11, "");
            // (the liquid lies in the lower layers, so the top corner held only gas and vapour)
            ctx.check("tank box split: they keep the water (the broken top corner held none)", Math.abs(after - before) < 0.01 * before,
                String.format("%.3f of %.3f kg", after, before));
        }
    }

    /**
     * Baughn 2026-11-09: breaking a corner of a box tank set the oil in the rest oscillating. A 3 x 2 x 3 box 15 % full of
     * crude loses a bottom corner; after it has had 5 s to settle, a bottom tank's water stays put (within 1 % over the
     * last 5 s).
     */
    /**
     * A box's outline and collision are its shell's, cut to each block (Baughn 2026-11-09: a 2 x 2 x 3 box kept its lone
     * tanks' small cylinders): a block reaches the faces it shares with the rest of the box, the middle layer runs floor
     * to ceiling, the top stops at the shell's top, and the box's inside corner is solid to walk on.
     */
    static final class TankBoxHitbox extends Big {
        String bad = "", line = "";

        public String id() {
            return "tank_box_hitbox_from_its_shell";
        }

        public int ticks() {
            return 4;
        }

        public void build(TestContext ctx) {
            box(ctx);
        }

        public void measure(TestContext ctx) {
            var level = ctx.level();
            for (int y = 1; y <= 3; y++) {
                var pos = ctx.at(2, y, 2);
                var st = level.getBlockState(pos);
                var outline = st.getShape(level, pos);
                var coll = st.getCollisionShape(level, pos);
                if (outline.isEmpty() || coll.isEmpty()) {
                    bad += "layer " + y + " empty; ";
                    continue;
                }
                var b = outline.bounds();
                line += String.format("layer %d: x %.2f..%.2f y %.2f..%.2f z %.2f..%.2f (%d boxes); ", y, b.minX, b.maxX, b.minY, b.maxY, b.minZ, b.maxZ, outline.toAabbs().size());
                if (b.maxX < 0.999 || b.maxZ < 0.999) bad += "layer " + y + " short of the box's inside faces; ";
                if (b.minX < 0.01 || b.minZ < 0.01) bad += "layer " + y + " out to the box's outer faces; ";
                if (y < 3 && b.maxY < 0.999) bad += "layer " + y + " short of the next layer; ";
                if (y > 1 && b.minY > 0.001) bad += "layer " + y + " short of the layer below; ";
                if (y == 3 && (b.maxY > 0.99 || b.maxY < 0.75)) bad += "top layer's top at " + b.maxY + "; ";
                boolean corner = false;
                for (var a : coll.toAabbs()) corner |= a.contains(0.95, y == 3 ? 0.5 : 0.95, 0.95);
                if (!corner) bad += "layer " + y + " collision misses the inside corner; ";
            }
            ctx.line("tank box hitbox: " + line);
            ctx.check("a tank box's hitbox is its shell, cut to each block", bad.isEmpty(), bad);
        }
    }

    /**
     * A click on a box's shell at a corner block (Baughn 2026-11-09; AdventurAgent's pipes didn't seat): the shell's steps
     * face any way, so a click on one whose face has no port (the box's inside) takes the nearest side port; a click on
     * the block's own face with no port takes none, as before.
     */
    static final class TankBoxCornerPipeClick extends Big {
        java.util.List<BlockPos> at = new java.util.ArrayList<>();

        public String id() {
            return "tank_box_corner_click_finds_its_port";
        }

        public int ticks() {
            return 4;
        }

        public void build(TestContext ctx) {
            for (int y = 1; y <= 2; y++)
                for (int x = 2; x <= 3; x++)
                    for (int z = 2; z <= 3; z++) ctx.placeTransparent(IRON_TANK, ctx.at(x, y, z));
        }

        public void measure(TestContext ctx) {
            var pos = ctx.at(2, 1, 2);   // (the box's low corner: its outer faces are west and north)
            var level = ctx.level();
            var hit = new net.minecraft.world.phys.Vec3(pos.getX() + 0.7, pos.getY() + 0.3, pos.getZ() + 0.75);
            var e = mods.eln.node.voxel.PipePlacer.portAtForTests(level, pos, net.minecraft.core.Direction.EAST, hit);
            ctx.check("a click inside a corner block on an inner-facing step takes its nearest side port (west, low)",
                e != null && e.dir() == 4 && e.x() == pos.getX() * 16L && e.y() == pos.getY() * 16L + 4, String.valueOf(e));
            var hit2 = new net.minecraft.world.phys.Vec3(pos.getX() + 0.3, pos.getY() + 0.8, pos.getZ() + 0.6);
            var e2 = mods.eln.node.voxel.PipePlacer.portAtForTests(level, pos, net.minecraft.core.Direction.SOUTH, hit2);
            ctx.check("... and high up, its west high port", e2 != null && e2.dir() == 4 && e2.y() == pos.getY() * 16L + 12, String.valueOf(e2));
            var onFace = new net.minecraft.world.phys.Vec3(pos.getX() + 1, pos.getY() + 0.3, pos.getZ() + 0.5);
            ctx.check("a click on a block's own face with no port takes none",
                mods.eln.node.voxel.PipePlacer.portAtForTests(level, pos, net.minecraft.core.Direction.EAST, onFace) == null, "");
        }
    }

    static final class TankBoxSettlesAfterBreak extends Big {
        java.util.List<TankElement> ts;
        IProcess watch;
        int tick;
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        final java.util.List<Double> samples = new java.util.ArrayList<>();
        String trace = "";

        public String id() {
            return "tank_box_settles_after_break";
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            // (Baughn's: 3 x 2 x 3 iron tanks, x 2..4, y 1..2, z 2..4)
            ts = new java.util.ArrayList<>();
            for (int y = 1; y <= 2; y++)
                for (int x = 2; x <= 4; x++)
                    for (int z = 2; z <= 4; z++) ts.add((TankElement) ctx.placeTransparent(IRON_TANK, ctx.at(x, y, z)));
            var g = ts.get(0).group;
            // (crude, as Baughn's: 15 % of the box)
            int crude = mods.eln.sim.fluid.SpeciesRegistry.get().id("eln:crude_oil");
            if (g != null) {
                fill(g.node, 0, Water.P_ATM, 293.15);
                mods.eln.sim.fluid.EaUnits.add(g.node, crude, 0.15 * g.node.volume * 850, 293.15, false);
            }
            TankElement gone = ts.remove(0);   // (a bottom corner)
            ctx.level().removeBlock(gone.node.coordonate.pos(), false);
            TankElement watched = ts.get(1);
            Eln.simulator.addSlowProcess(watch = dt -> {
                tick++;
                double m = watched.vessel.liquidVolume();
                if (tick % 40 == 0) trace += String.format(" %.7f", m);
                samples.add(m);
            });
        }

        public void measure(TestContext ctx) {
            Eln.simulator.removeSlowProcess(watch);
            for (int i = samples.size() / 2; i < samples.size(); i++) {   // (the last half: 5 s)
                lo = Math.min(lo, samples.get(i));
                hi = Math.max(hi, samples.get(i));
            }
            ctx.line("tank box after a break: a bottom tank's crude (m3), 10 samples:" + trace);
            ctx.check("tank box after a break: the crude settles (within 1 % over the last 5 s)", hi - lo <= 0.01 * Math.max(hi, 1e-9),
                String.format("%.7f .. %.7f m3", lo, hi));
        }
    }

    /**
     * A physics bug (Baughn: fix when spotted): hot water at 10 bar from a big vessel through a one-block pipe into a
     * small tank rammed the pipe full in a step and on to 1446 bar, past its burst (the tank's inflow limit cut what the
     * pipe passed on after the pipe's own limit had been checked). Now the pipe never goes far past the pressures
     * around it, nothing bursts, and the water gets through.
     */
    static final class HotWaterIntoShortPipe extends Big {
        TankElement a, b;
        mods.eln.node.voxel.PipePart pipe;
        IProcess watch;
        double maxP, mass0;
        int tick;
        String trace = "";

        public String id() {
            return "pipe_hot_water_short_pipe_no_overfill";
        }

        public int ticks() {
            return 300;
        }

        public void build(TestContext ctx) {
            // the source: a 2 x 2 x 2 box of alloy tanks (x 1..2, z 1..2); the pipe from its east face's low port to a
            // lone iron tank B (a small vessel whose own inflow limit cut what the pipe passed on)
            for (int y = 1; y <= 2; y++)
                for (int x = 1; x <= 2; x++)
                    for (int z = 1; z <= 2; z++) {
                        TankElement t = (TankElement) ctx.placeTransparent(ALLOY_TANK, ctx.at(x, y, z));
                        if (x == 1 && y == 1 && z == 1) a = t;
                    }
            BlockPos pv = ctx.at(3, 1, 1), pb = ctx.at(4, 1, 1);
            b = tank(ctx, IRON_TANK, pb, Direction.XP);   // (its back, -x, faces the pipe)
            PipeCases.lay(ctx, pv, 1, 0, 4, 8, 16, 4, 8);   // (between their low, liquid ports)
            VoxelNode n = ctx.voxelByEntity(pv);
            for (var part : n.parts) if (part instanceof mods.eln.node.voxel.PipePart pp) pipe = pp;
            fill(a.vessel, 0.6 * a.vessel.volume * Water.RHO_L, 10e5, Water.tsat(10e5));
            mass0 = a.vessel.mWater + b.vessel.mWater + pipe.fluid.mWater;
            Eln.simulator.addSlowProcess(watch = dt -> {
                var run = mods.eln.fluid.FluidWorld.nodeFor(pipe.fluid);
                maxP = Math.max(maxP, run.P());
                if (++tick <= 6) trace += String.format(" t%d pipe %.1f bar %.4f kg; A %.2f; B %.2f |", tick, run.P() / 1e5, run.mWater, a.vessel.P() / 1e5, b.vessel.P() / 1e5);
            });
        }

        public void measure(TestContext ctx) {
            Eln.simulator.removeSlowProcess(watch);
            double mass = a.vessel.mWater + b.vessel.mWater + mods.eln.fluid.FluidWorld.nodeFor(pipe.fluid).mWater;
            ctx.line("hot water into a short pipe:" + trace + " max " + String.format("%.1f bar", maxP / 1e5) + "; A " + a.getWaila() + "; B " + b.getWaila());
            ctx.check("short pipe: never far past the 10 bar around it (under 20 bar)", maxP < 20e5, String.format("%.1f bar", maxP / 1e5));
            ctx.check("short pipe: it doesn't burst", !pipe.burst, "");
            ctx.check("short pipe: the water gets through to B", b.vessel.mLiquid() > 0.02, String.format("%.3f kg", b.vessel.mLiquid()));
            ctx.check("short pipe: no water lost", Math.abs(mass - mass0) < 1e-3 * mass0, String.format("%.4f of %.4f kg", mass, mass0));
        }
    }

    /** A big free vessel of water under an air cushion at pa (1 m^3, 70 % water). */
    static FluidNode reservoir(int y, double pa) {
        return new FluidNode(1.0, y, 1.0, false).fill(0.7 * Water.RHO_L, pa, 293.15);
    }

    /** Fixed-free test vessels behind ports: {pos, face, node}; returns the device (remove it at the end). */
    static mods.eln.sim.fluid.FluidDevice vessels(Object level, Object[]... ports) {
        java.util.List<mods.eln.sim.fluid.FluidDevice.FluidPort> list = new java.util.ArrayList<>();
        for (Object[] p : ports)
            list.add(new mods.eln.sim.fluid.FluidDevice.FluidPort((FluidNode) p[2], ((BlockPos) p[0]).asLong(), (Integer) p[1], 0.5,
                2 * mods.eln.node.voxel.PipeSpec.ALLOY.kPerBlock() * 16));
        var d = new mods.eln.sim.fluid.FluidDevice() {
            public Object fluidLevel() {
                return level;
            }

            public java.util.List<FluidPort> fluidPorts() {
                return list;
            }
        };
        mods.eln.fluid.FluidWorld.add(d);
        return d;
    }

    /**
     * A physics bug (Baughn: fix when spotted): a throttle valve 2 % open passed water as 2 % of a lossless pipe, ~10 kg/s
     * at 5 bar, so no feed could be metered. By the orifice law through an alloy seat it passes ~25 g/s.
     */
    static final class ValveMeters extends Big {
        mods.eln.sim.fluid.FluidDevice fx;
        FluidNode src, sink;
        double m0, flow;
        IProcess watch;
        int tick;

        public String id() {
            return "valve_meters_water_by_orifice_law";
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            BlockPos pv = ctx.at(4, 1, 4);
            PipeCases.lay(ctx, pv, 1, 0, 8, 8, 8, 8, 8, 16, 8, 8);
            VoxelNode n = ctx.voxelByEntity(pv);
            n.addValve(8, 8, 8, ValvePart.THROTTLE);
            for (var part : n.parts) if (part instanceof ValvePart v) v.setting = 0.02;
            src = reservoir(pv.getY(), 6e5);
            sink = new FluidNode(10.0, pv.getY(), 1.0, false).fill(0, Water.P_ATM, 293.15);
            fx = vessels(n.fluidLevel(), new Object[]{pv.west(), 5, src}, new Object[]{pv.east(), 4, sink});
            Eln.simulator.addSlowProcess(watch = dt -> {
                if (++tick == 100) m0 = sink.mWater;
                if (tick > 100) flow = (sink.mWater - m0) / ((tick - 100) * dt);
            });
        }

        public void measure(TestContext ctx) {
            Eln.simulator.removeSlowProcess(watch);
            mods.eln.fluid.FluidWorld.remove(fx);
            ctx.line(String.format("valve 2 %% open, water 6 bar -> 1 atm: %.1f g/s", flow * 1000));
            ctx.check("a throttle valve 2 % open meters water (10-60 g/s through an alloy seat at ~5 bar)", flow > 0.010 && flow < 0.060,
                String.format("%.1f g/s", flow * 1000));
        }
    }

    /**
     * A physics bug: water was soft (bulk modulus 2e7 Pa): a liquid-full vessel took 1.4 x its volume at ~95 bar. At water's
     * own ~2 GPa a full tank pushed by a 50 bar reservoir holds under 1 % more than it should.
     */
    static final class LiquidStaysIncompressible extends Big {
        TankElement t;
        mods.eln.sim.fluid.FluidDevice fx;

        public String id() {
            return "liquid_full_tank_incompressible";
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            BlockPos p = ctx.at(4, 1, 4);
            t = tank(ctx, ALLOY_TANK, p, Direction.XN);
            fill(t.vessel, 0.97 * t.vessel.volume * Water.RHO_L, Water.P_ATM, 293.15);
            fx = vessels(t.fluidLevel(), new Object[]{p.above(), 0, reservoir(p.getY() + 1, 50e5)});   // (on its top port)
        }

        public void measure(TestContext ctx) {
            mods.eln.fluid.FluidWorld.remove(fx);
            double full = t.vessel.mWater / (t.vessel.volume * Water.RHO_L);
            ctx.line(String.format("liquid-full tank on a 50 bar reservoir: %.4f of its volume, %.1f bar", full, t.vessel.P() / 1e5));
            ctx.check("liquid-full: under 1 % over its volume", full < 1.01, String.format("%.4f", full));
            ctx.check("liquid-full: at about the reservoir's pressure (40-60 bar)", t.vessel.P() > 40e5 && t.vessel.P() < 60e5, String.format("%.1f bar", t.vessel.P() / 1e5));
        }
    }

    /** The steam quality sensor reads a run's wetness: a third of its water liquid reads ~33 % wet; dry steam 0. */
    static final class QualitySensor implements TestCase {
        public String id() {
            return "pipe_steam_quality_sensor";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var s = new PipeSensorPart(8, 8, 8, 1, 4, PipeSensorPart.QUALITY, PipeSensorPart.DEFAULT_PCT);
            FluidNode wet = new FluidNode(0.001, 0, 1, false), dry = new FluidNode(0.001, 0, 1, false);
            double T = Water.tsat(5e5), mv = 5e5 * 0.001 / (Water.R_V * T);   // (saturated vapour filling 1 L)
            dry.mWater = mv;
            dry.energy = dry.energyAt(T);
            dry.update();
            wet.mWater = 1.5 * mv;   // (plus half as much again as liquid: a third of the water)
            wet.energy = dry.energyAt(T) + 0.5 * mv * Water.uLiquid(T);
            wet.update();
            s.read(wet);
            double w = s.reading;
            s.read(dry);
            double d = s.reading;
            ctx.check("quality sensor: a third of the water liquid reads about 33 % wet", Math.abs(w - 100.0 / 3) < 5, String.format("%.1f %%", w));
            ctx.check("quality sensor: dry steam reads ~0", d < 1, String.format("%.1f %%", d));
            ctx.check("quality sensor: its name and unit", s.name().equals("Steam quality sensor") && s.unit().equals("% wet"), s.name() + " " + s.unit());
        }
    }
}
