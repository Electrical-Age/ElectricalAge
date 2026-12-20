package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.PipeSensorPart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.oil.TankElement;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.SpeciesRegistry;
import mods.eln.sim.fluid.FluidDevice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Pipe sensors on a device's flange (Baughn 2026-12-17: "short stub" when placed directly on a flange), and a safety valve
 * on one (ValveOnADevicesFlange): a pressure
 * sensor clicked on an Iron Tank's low back flange, a temperature sensor on its high one, a pressure sensor on its low
 * north flange (a face whose stub runs toward negative z), and a temperature sensor on a Florentine Flask's oil outlet (a
 * device with no pipe kind of its own: the first carried that holds). Each lays a short thin stub of iron pipe from the
 * kit carried (6 voxels, 0.5 bore each) out of the flange into the block in front, fits 4 voxels out along it, and reads
 * the device at that flange:
 * the pressure there with the liquid over it, the device's temperature. Without a kit it is refused and nothing is
 * placed; on a flange already piped it says so.
 */
public final class FlangeSensorCases {
    private FlangeSensorCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new OnATanksFlange());
        cases.add(new ValveOnADevicesFlange());
    }

    /** A sensor item clicked by p on port q of the device at d, at its flange; null if it fits, else why not. */
    static String clickFlange(TestContext ctx, mods.eln.gametest.ListeningPlayer p, net.minecraft.world.item.Item item, BlockPos d, FluidDevice.FluidPort q) {
        if (q == null) return "no such port";
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(item));
        p.actionBar.clear();
        Direction f = Direction.from3DDataValue(q.face());
        int[] pts = mods.eln.node.voxel.FlangeStub.points(d, q);
        var hit = Vec3.atLowerCornerOf(d.relative(f)).add(pts[0] / 16.0, pts[1] / 16.0, pts[2] / 16.0);
        var r = ctx.useOn(p, d, f, hit);
        return r.consumesAction() ? null : r + ": " + p.lastActionBar();
    }

    static final class OnATanksFlange implements TestCase {
        TankElement tank;
        mods.eln.oil.FlorentineFlaskElement flask;
        BlockPos tp, fp;
        final List<String[]> checks = new java.util.ArrayList<>();
        String noKit, low, high, again, north, oil;
        int keptAfterNoKit;
        mods.eln.gametest.ListeningPlayer player;

        public String id() {
            return "pipe_sensor_on_a_tanks_flange";
        }

        public int ticks() {
            return 60;
        }

        /** The device at d's port on face f, lowest (or highest) on it. */
        static FluidDevice.FluidPort port(net.minecraft.world.level.Level level, BlockPos d, Direction f, boolean highest) {
            FluidDevice.FluidPort best = null;
            for (var q : mods.eln.fluid.FluidPlacement.portsAt(level, d))
                if (q.face() == f.get3DDataValue() && (best == null || (highest ? q.draw() > best.draw() : q.draw() < best.draw()))) best = q;
            return best;
        }

        /** A sensor of a kind clicked on port q of the device at d, at its flange; null if it fits, else why not. */
        String click(TestContext ctx, int sensing, BlockPos d, FluidDevice.FluidPort q) {
            var item = sensing == PipeSensorPart.PRESSURE ? mods.eln.registry.ElnRegistry.PIPE_PRESSURE_SENSOR.get() : mods.eln.registry.ElnRegistry.PIPE_TEMPERATURE_SENSOR.get();
            return clickFlange(ctx, player, item, d, q);
        }

        public void build(TestContext ctx) {
            var level = ctx.level();
            tp = ctx.at(2, 1, 2);
            // (facing west: its side flanges on the north, south and east faces, east its back)
            tank = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, tp, mods.eln.misc.Direction.XN);
            var v = tank.vessel;
            double T = 330;
            EaUnits.add(v, SpeciesRegistry.WATER, 0.3 * v.volume * 958, T, false);
            EaUnits.add(v, StillPotCases.sp("gasoline"), 0.3 * v.volume * 740, T, false);
            fp = ctx.at(6, 1, 1);
            flask = FlorentineFlaskCases.flask(ctx, fp);
            player = ctx.listener();
            noKit = click(ctx, PipeSensorPart.PRESSURE, tp, port(level, tp, Direction.EAST, false));
            keptAfterNoKit = ctx.nodeAt(tp.east()) == null ? 0 : 1;
            player.getInventory().setItem(9, mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 100));
            low = click(ctx, PipeSensorPart.PRESSURE, tp, port(level, tp, Direction.EAST, false));
            again = click(ctx, PipeSensorPart.PRESSURE, tp, port(level, tp, Direction.EAST, false));
            high = click(ctx, PipeSensorPart.TEMPERATURE, tp, port(level, tp, Direction.EAST, true));
            north = click(ctx, PipeSensorPart.PRESSURE, tp, port(level, tp, Direction.NORTH, false));
            oil = click(ctx, PipeSensorPart.TEMPERATURE, fp, FlorentineFlaskCases.port(flask, "Oil outlet"));
        }

        void check(String what, boolean ok, String detail) {
            checks.add(new String[]{what, ok ? "y" : "", detail});
        }

        /** The sensors in the block at b, each on a short thin iron stub that flangeUnder finds (else a check fails). */
        List<PipeSensorPart> onStubs(TestContext ctx, BlockPos b, String where, int want) {
            VoxelNode n = ctx.voxelByEntity(b);
            List<PipeSensorPart> out = new java.util.ArrayList<>();
            int pipes = 0, flanged = 0;
            if (n != null)
                for (var part : n.parts) {
                    if (part instanceof PipePart pp && !pp.spec.alloy() && pp.spec.size() == mods.eln.node.voxel.FlangeStub.SENSOR_SIZE
                        && pp.length() == mods.eln.node.voxel.FlangeStub.SENSOR_LENGTH) {
                        pipes++;
                        if (n.flangeUnder(pp) != null) flanged++;
                    }
                    if (part instanceof PipeSensorPart s) out.add(s);
                }
            check(where + ": " + want + " short thin iron stub(s) off the flange, a sensor on each",
                pipes == want && flanged == want && out.size() == want, n == null ? "no voxel block" : pipes + " stubs, " + flanged + " on a flange, " + n.parts);
            return out;
        }

        /** Sensor s reads the device's port q (its node, at its flange). */
        void reads(String what, PipeSensorPart s, FluidDevice.FluidPort q, boolean head) {
            if (s == null || q == null) {
                check(what, false, "sensor " + s + ", port " + q);
                return;
            }
            var node = mods.eln.fluid.FluidWorld.nodeFor(q.node());
            double want = PipeSensorPart.reading(s.sensing, node, q.draw());
            boolean ok = Math.abs(s.reading - want) < 0.01 * Math.max(1, Math.abs(want));
            if (head) ok &= want > node.P() / 1e5;
            check(what, ok, String.format("%.4f, the flange %.4f, the node's gas %.4f bar", s.reading, want, node.P() / 1e5));
        }

        static PipeSensorPart of(List<PipeSensorPart> l, int sensing) {
            for (var s : l) if (s.sensing == sensing) return s;
            return null;
        }

        public void measure(TestContext ctx) {
            var level = ctx.level();
            check("without a pipe kit it is refused, saying what it needs, and nothing is placed",
                noKit != null && noKit.contains("needs a short stub of iron pipe in a pipe kit or Toolbag you carry") && keptAfterNoKit == 0, "" + noKit);
            check("with one, clicked on the low flange it lays a stub and fits", low == null, "" + low);
            check("on that flange again: already piped", again != null && again.contains("already connected"), "" + again);
            check("clicked on the high flange it lays a second stub and fits", high == null, "" + high);
            check("clicked on the north flange it fits", north == null, "" + north);
            check("clicked on the flask's oil outlet it fits", oil == null, "" + oil);
            var back = onStubs(ctx, tp.east(), "behind the tank", 2);
            var side = onStubs(ctx, tp.north(), "north of the tank", 1);
            var flasks = onStubs(ctx, fp.relative(Direction.from3DDataValue(FlorentineFlaskCases.port(flask, "Oil outlet").face())), "by the flask", 1);
            reads("the pressure sensor reads the tank at its low back flange, the liquid's head over it", of(back, PipeSensorPart.PRESSURE),
                port(level, tp, Direction.EAST, false), true);
            reads("the temperature sensor reads the tank's temperature", of(back, PipeSensorPart.TEMPERATURE), port(level, tp, Direction.EAST, true), false);
            reads("the north sensor reads the tank at its low north flange", of(side, PipeSensorPart.PRESSURE), port(level, tp, Direction.NORTH, false), true);
            reads("the flask's sensor reads the flask's body", of(flasks, PipeSensorPart.TEMPERATURE), FlorentineFlaskCases.port(flask, "Oil outlet"), false);
            int leftStock = mods.eln.node.voxel.PipeKitItem.length(player.getInventory().getItem(9));
            int wantStock = 100 * mods.eln.node.voxel.PipeSpec.IRON.stockPerVoxel()
                - 4 * mods.eln.node.voxel.FlangeStub.SENSOR_LENGTH * new mods.eln.node.voxel.PipeSpec(mods.eln.node.voxel.FlangeStub.SENSOR_SIZE, false, false).stockPerVoxel();
            check("the kit gave 4 thin 6-voxel stubs", leftStock == wantStock, leftStock + " stock left of " + (100 * mods.eln.node.voxel.PipeSpec.IRON.stockPerVoxel()));
            for (String[] c : checks) ctx.check("sensor on a flange: " + c[0], !c[1].isEmpty(), c[2]);
        }
    }

    /**
     * A safety valve clicked on a device's flange that is no tank's (Baughn 2026-12-20: "one flange rule, nothing
     * existing breaks"; it used to say "must fit on a pipe, or on a tank's top"): a lone heat exchanger's stream A
     * flange on its back (west) face. Without a kit it is refused and nothing is placed; with one it lays half a block of
     * iron pipe of the normal size out of the flange (8 voxels, the kit 8 shorter), the valve on the stub's side 4 voxels
     * out, its outlet across the stub, set as one fitted on iron pipe (10 bar); the port is coupled, and a second valve
     * is refused. Set to 2 bar with stream A's gas at 3 bar, it lets the exchanger down to its setting.
     */
    static final class ValveOnADevicesFlange implements TestCase {
        BlockPos hp;
        FluidDevice.FluidPort a, aFront;
        String noKit, fitted, again;
        int keptAfterNoKit, kitAfter;
        double set0, p0;
        mods.eln.gametest.ListeningPlayer player;
        final List<String[]> checks = new java.util.ArrayList<>();

        public String id() {
            return "safety_valve_on_a_devices_flange";
        }

        public int ticks() {
            return 300;
        }

        void check(String what, boolean ok, String detail) {
            checks.add(new String[]{what, ok ? "y" : "", detail});
        }

        public void build(TestContext ctx) {
            var level = ctx.level();
            hp = ctx.at(3, 1, 2);
            HeatExchangerCases.lone(ctx, hp);   // (front east: stream A in at its west face)
            a = OnATanksFlange.port(level, hp, Direction.WEST, false);
            aFront = OnATanksFlange.port(level, hp, Direction.EAST, false);
            var item = mods.eln.registry.ElnRegistry.PIPE_SAFETY_VALVE.get();
            player = ctx.listener();
            noKit = clickFlange(ctx, player, item, hp, a);
            keptAfterNoKit = ctx.nodeAt(hp.west()) == null ? 0 : 1;
            player.getInventory().setItem(9, mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 100));
            fitted = clickFlange(ctx, player, item, hp, a);
            kitAfter = mods.eln.node.voxel.PipeKitItem.voxelsOf(player.getInventory().getItem(9));
            again = clickFlange(ctx, player, item, hp, a);
            var sv = PlumbingCases.ValveOnTank.valve(ctx.voxelByEntity(hp.west()));
            if (sv == null || a == null || aFront == null) return;
            set0 = sv.setPa;
            sv.setPa = 2e5;
            // (stream A's two slices, its back and front ends, full of gas at 3 bar)
            for (var q : List.of(a, aFront)) PlumbingCases.fill(q.node(), 0, 3e5, 300);
            p0 = a.node().P();
        }

        public void measure(TestContext ctx) {
            var level = ctx.level();
            check("without a pipe kit it is refused, saying what it needs, and nothing is placed",
                noKit != null && noKit.contains("needs half a block of iron pipe in a pipe kit or Toolbag you carry") && keptAfterNoKit == 0, "" + noKit);
            check("with one, clicked on the exchanger's flange it fits", fitted == null, "" + fitted);
            VoxelNode n = ctx.voxelByEntity(hp.west());
            var sv = PlumbingCases.ValveOnTank.valve(n);
            PipePart stub = PlumbingCases.ValveOnTank.pipe(n);
            int[] want = a == null ? null : mods.eln.node.voxel.FlangeStub.points(hp, a);
            int[] at = a == null ? null : mods.eln.node.voxel.FlangeStub.sensorPoint(hp, a);
            check("the block in front holds half a block of iron pipe of the normal size out of the flange, and the valve",
                n != null && n.parts.size() == 2 && stub != null && stub.spec.equals(mods.eln.node.voxel.PipeSpec.IRON) && java.util.Arrays.equals(stub.points, want) && sv != null,
                n == null ? "no voxel block" : n.parts + (stub == null ? "" : " " + java.util.Arrays.toString(stub.points) + " want " + java.util.Arrays.toString(want)));
            check("the kit gave the stub's 8 voxels", kitAfter == 100 - mods.eln.node.voxel.FlangeStub.LENGTH, kitAfter + " voxels left");
            check("the valve sits on the stub's side 4 voxels out, its outlet across it, set as on iron pipe (10 bar)", sv != null && at != null && !sv.end
                && sv.x == at[0] && sv.y == at[1] && sv.z == at[2] && sv.outlet != 4 && sv.outlet != 5 && set0 == 10e5,
                sv == null ? "-" : sv.x + "," + sv.y + "," + sv.z + " outlet " + sv.outlet + ", " + set0 + " Pa");
            check("the exchanger's port is coupled to the stub", a != null && mods.eln.fluid.FluidPlacement.coupled(level, a), "" + a);
            check("a second valve there is refused: the port has its pipe", again != null && again.contains("port already connected"), "" + again);
            double pa = a == null ? Double.NaN : a.node().P();
            ctx.line(String.format("safety valve on a device's flange: stream A %.3f bar, from %.3f", pa / 1e5, p0 / 1e5));
            check("stream A at 3 bar comes down to the valve's 2 bar (1.9 to 2.2 bar)", p0 > 2.9e5 && pa > 1.9e5 && pa < 2.2e5,
                String.format("%.3f bar, from %.3f", pa / 1e5, p0 / 1e5));
            for (String[] c : checks) ctx.check("valve on a device's flange: " + c[0], !c[1].isEmpty(), c[2]);
        }
    }
}
