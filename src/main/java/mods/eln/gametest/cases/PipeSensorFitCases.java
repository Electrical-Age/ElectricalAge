package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.PipeSensorItem;
import mods.eln.node.voxel.PipeSensorPart;
import mods.eln.node.voxel.ValvePart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Pipe sensors back on the pipe (plan #653, step 2; Baughn 2026-11-28/29): the three Pipe Sensor items fit a sensor on a
 * pipe where the line of sight meets it, with its pin on its dial turned toward a surface a cable can come from;
 * several to a block; the block-face sensor devices are retired (option b: the ones placed keep working, none are
 * placed any more).
 */
public final class PipeSensorFitCases {
    private PipeSensorFitCases() {
    }

    static final String[] KIND = {"pressure", "temperature", "quality"};

    public static void addTo(List<TestCase> cases) {
        for (int s = 0; s < 3; s++) cases.add(new FitsOnPipe(s));
        cases.add(new TwoInOneBlock());
        for (int s = 0; s < 3; s++) cases.add(new ReadsAsTheDevice(s));
    }

    static ItemStack item(int sensing) {
        return new ItemStack(sensing == PipeSensorPart.PRESSURE ? mods.eln.registry.ElnRegistry.PIPE_PRESSURE_SENSOR.get()
            : sensing == PipeSensorPart.TEMPERATURE ? mods.eln.registry.ElnRegistry.PIPE_TEMPERATURE_SENSOR.get() : mods.eln.registry.ElnRegistry.PIPE_QUALITY_SENSOR.get());
    }

    static List<PipeSensorPart> sensors(VoxelNode n) {
        List<PipeSensorPart> out = new ArrayList<>();
        for (VoxelPart q : n.parts) if (q instanceof PipeSensorPart s) out.add(s);
        return out;
    }

    /** Where a line of sight from eye (world) toward at (world) meets the block at pos's shape, or null. */
    static Vec3 hit(TestContext c, BlockPos pos, Vec3 eye, Vec3 at) {
        var r = c.level().getBlockState(pos).getShape(c.level(), pos).clip(eye, eye.add(at.subtract(eye).normalize().scale(8)), pos);
        return r == null ? null : r.getLocation();
    }

    /**
     * A sensor of a kind fitted through the item's own path with an eye (PipeSensorItem.fit, a line of sight from the
     * north onto the middle of a pipe in the floor-level block): on the pipe at the block's middle, its pin under its dial
     * (down, at the floor). Through the item's click (no eye: by the point) a second at the next lattice point, the stack
     * one smaller. Refused off a pipe ("must fit on a pipe") and on a valve ("a valve is already there") in the "Can't fit
     * sensor" frame. Broken, it drops its item.
     */
    static final class FitsOnPipe extends FittingPinCases.Scene {
        final int sensing;
        String err = "", offPipe = "", onValve = "";
        int head = -1, left, dropped;
        int[] tip;
        boolean pinned;
        int count;

        FitsOnPipe(int sensing) {
            this.sensing = sensing;
        }

        public String id() {
            return "pipe_sensor_fits_on_pipe_" + KIND[sensing];
        }

        public void build(TestContext c) {
            BlockPos a = c.at(2, 1, 3), v = c.at(5, 1, 3), floor = c.at(2, 0, 5);
            PipeCases.lay(c, a, 0, 0, 8, 8, 16, 8, 8);
            PipeCases.lay(c, v, 0, 0, 8, 8, 16, 8, 8);
            String e = c.voxelByEntity(v).addValve(8, 8, 8, ValvePart.ON_OFF);
            if (e != null) {
                err = "valve: " + e;
                return;
            }
            Vec3 mid = Vec3.atCenterOf(a), eye = mid.add(0.1, 0.4, -2.5);
            Vec3 h = hit(c, a, eye, mid);
            e = h == null ? "the line misses the block" : PipeSensorItem.fit(c.level(), a, h, eye, sensing);
            if (e != null) {
                err = "fit: " + e;
                return;
            }
            VoxelNode n = c.voxelByEntity(a);
            PipeSensorPart s = sensors(n).get(0);
            head = s.outlet;
            pinned = s.pin;
            tip = s.pin()[0];
            // through the item's click (no eye), a quarter block along the pipe
            var lp = c.listener();
            ItemStack stack = item(sensing);
            stack.setCount(3);
            lp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
            c.useOn(lp, a, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(a).add(0.25, 9 / 16.0, 0.5));
            left = lp.getMainHandItem().getCount();
            count = sensors(n).size();
            c.useOn(lp, floor, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(floor).add(0.5, 1, 0.5));
            offPipe = lp.lastActionBar();
            c.useOn(lp, v, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(v).add(0.5, 0.5, 0.5));
            onValve = lp.lastActionBar();
            // broken: its item drops
            n.removePart(n.parts.indexOf(s), true);
            for (var ent : c.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(a).inflate(2)))
                if (ent.getItem().is(item(sensing).getItem())) dropped += ent.getItem().getCount();
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            c.line(id() + ": head " + head + ", tip " + java.util.Arrays.toString(tip) + ", " + count + " sensor(s) after the click, " + left + " left; off a pipe \""
                + offPipe + "\"; on a valve \"" + onValve + "\"; " + dropped + " dropped");
            c.check(id() + ": fitted with its pin, the dial down toward the floor", pinned && head == 0 && tip[1] == 2, head + " " + java.util.Arrays.toString(tip));
            c.check(id() + ": the item's click fits a second in the block, the stack one smaller", count == 2 && left == 2, count + " " + left);
            String frame = mods.eln.i18n.I18N.tr("Can't fit sensor: %1$", "");
            c.check(id() + ": refused off a pipe", offPipe.equals(frame + mods.eln.i18n.I18N.tr("must fit on a pipe")), offPipe);
            c.check(id() + ": refused on a valve", onValve.equals(frame + mods.eln.i18n.I18N.tr("a valve is already there")), onValve);
            c.check(id() + ": broken, it drops its item", dropped >= 1, "" + dropped);
        }
    }

    /**
     * Two pressure sensors and a temperature sensor in one block of a run of steam: each reads the run, each has its own
     * pin, and the Jade lines keep apart ("Pressure sensor", "Pressure sensor 2"); the one aimed at has its own line first.
     */
    static final class TwoInOneBlock extends FittingPinCases.Scene {
        String err = "";
        BlockPos a;

        public String id() {
            return "pipe_sensors_several_in_one_block";
        }

        public int ticks() {
            return 60;
        }

        public void build(TestContext c) {
            a = c.at(2, 1, 3);
            PipeCases.lay(c, a, 0, 0, 8, 8, 16, 8, 8);
            VoxelNode n = c.voxelByEntity(a);
            for (double[] q : new double[][]{{0.25, PipeSensorPart.PRESSURE}, {0.5, PipeSensorPart.TEMPERATURE}, {0.75, PipeSensorPart.PRESSURE}}) {
                String e = n.addSensorAimed(null, Vec3.atLowerCornerOf(a).add(q[0], 0.5, 0.5), (int) q[1]);
                if (e != null) err += e + "; ";
            }
            PipeCases.steam(c, a);
        }

        public void measure(TestContext c) {
            c.check(id() + ": three fit", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            VoxelNode n = c.voxelByEntity(a);
            var ss = sensors(n);
            var run = mods.eln.fluid.FluidWorld.nodeFor(((PipePart) n.parts.stream().filter(q -> q instanceof PipePart).findFirst().orElseThrow()).fluid);
            java.util.Set<String> tips = new java.util.HashSet<>();
            boolean read = true;
            for (PipeSensorPart s : ss) {
                tips.add(java.util.Arrays.toString(s.pin()[0]));
                read &= Math.abs(s.reading - PipeSensorPart.reading(s.sensing, run)) < (s.sensing == PipeSensorPart.PRESSURE ? 0.05 : 1);
            }
            PipeSensorPart second = ss.stream().filter(s -> s.sensing == PipeSensorPart.PRESSURE).skip(1).findFirst().orElseThrow();
            var jade = n.getWaila(true, n.parts.indexOf(second));
            c.line(id() + ": tips " + tips + "; Jade aimed at the second pressure sensor " + jade);
            c.check(id() + ": each reads the run", ss.size() == 3 && read, "" + ss.size());
            c.check(id() + ": each has its own pin", tips.size() == 3, "" + tips);
            String p1 = PipeSensorPart.name(PipeSensorPart.PRESSURE);
            c.check(id() + ": Jade keeps them apart, the aimed one first", jade.containsKey(p1) && jade.containsKey(p1 + " 2")
                && jade.containsKey(PipeSensorPart.name(PipeSensorPart.TEMPERATURE)) && jade.keySet().iterator().next().equals(p1 + " 2"), "" + jade.keySet());
        }
    }

    /**
     * A sensor on a run reads what the retired block-face device reads at the same run's port (same kind, same full
     * scale): the device on the floor (the test-only placer) with a pipe routed from its port to the run, the run full of
     * steam, a sensor fitted on it; readings and output volts agree within a step.
     */
    static final class ReadsAsTheDevice extends FittingPinCases.Scene {
        final int sensing;
        String err = "";
        BlockPos a, b, c2;

        ReadsAsTheDevice(int sensing) {
            this.sensing = sensing;
        }

        public String id() {
            return "pipe_sensor_reads_as_the_device_" + KIND[sensing];
        }

        public int ticks() {
            return 100;
        }

        public void build(TestContext c) {
            a = c.at(1, 1, 1);
            b = c.at(2, 1, 1);
            c2 = c.at(3, 1, 1);
            PipeCases.lay(c, b, 0, 0, 4, 8, 16, 4, 8);
            PipeCases.lay(c, c2, 0, 0, 4, 8, 16, 4, 8);
            String e = PipeSensorItem.placeDeviceForTests(c.level(), a.below(), net.minecraft.core.Direction.UP, new Vec3(a.getX() + 0.5, a.getY(), a.getZ() + 0.5), sensing,
                c.player());
            if (e == null) {
                var t = PipeTransmitterCases.device(c, a);
                var port = mods.eln.node.voxel.PipePlacer.devicePortForTests(c.level(), a, new Vec3(a.getX() + (8 + t.ox) / 16.0, a.getY() + 1 / 16.0, a.getZ() + (8 + t.oz) / 16.0));
                var end = mods.eln.node.voxel.PipePlacer.portAtForTests(c.level(), b, net.minecraft.core.Direction.WEST);
                e = port == null || end == null ? "no port" : mods.eln.node.voxel.PipePlacer.routeForTests(c.level(), 0, port, end);
            }
            if (e == null) e = c.voxelByEntity(c2).addSensorAimed(null, Vec3.atLowerCornerOf(c2).add(0.5, 4 / 16.0, 0.5), sensing);
            if (e != null) {
                err = e;
                return;
            }
            PipeCases.steam(c, a, b, c2);
            if (sensing == PipeSensorPart.QUALITY)   // (wet steam: some of its water liquid, for a reading that isn't 0)
                for (BlockPos q : new BlockPos[]{b, c2})
                    for (VoxelPart part : c.voxelByEntity(q).parts)
                        if (part instanceof PipePart pipe) {
                            mods.eln.sim.fluid.EaUnits.addWater(pipe.fluid, 2e-4, 423.15, false);
                            mods.eln.fluid.FluidWorld.changed(c.voxelByEntity(q));
                        }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            var t = PipeTransmitterCases.device(c, a);
            PipeSensorPart s = sensors(c.voxelByEntity(c2)).get(0);
            double tol = sensing == PipeSensorPart.PRESSURE ? 0.05 : sensing == PipeSensorPart.TEMPERATURE ? 1 : 2;
            c.line(String.format("%s: device %.3f, sensor %.3f (%s); out %.3f / %.3f V; scale %.0f / %.0f", id(), t.reading, s.reading, s.unit(), t.outputGate.getU(),
                s.out.getU(), t.scale, s.scale));
            c.check(id() + ": the same full scale", t.scale == s.scale, t.scale + " " + s.scale);
            if (sensing == PipeSensorPart.QUALITY) c.check(id() + ": wet steam reads above 0", s.reading > 0.5, "" + s.reading);
            c.check(id() + ": the same reading, within a step", t.connected && Math.abs(t.reading - s.reading) < tol, t.reading + " " + s.reading);
            c.check(id() + ": the same output, within a step", Math.abs(t.outputGate.getU() - s.out.getU()) < 0.02 * mods.eln.Eln.SVU, t.outputGate.getU() + " " + s.out.getU());
        }
    }
}
