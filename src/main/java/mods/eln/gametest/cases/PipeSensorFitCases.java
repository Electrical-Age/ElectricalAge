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
        for (String row : new String[]{"sensors_and_safety_valve", "valve_half", "end_valve"}) cases.add(new PipeTakesItsFittings(row));
        cases.add(new OldDeviceItem());
        for (int tier : new int[]{0, 2})
            for (int up = 0; up <= 1; up++) cases.add(new DefaultHead(tier, up));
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

    /** The sensor item's click as player p, on face of the block at on, at hit (world), the line of sight from eye. */
    static net.minecraft.world.InteractionResult click(TestContext c, net.minecraft.world.entity.player.Player p, BlockPos on, net.minecraft.core.Direction face,
                                                       Vec3 hit, Vec3 eye) {
        var ctx = new net.minecraft.world.item.context.UseOnContext(p, net.minecraft.world.InteractionHand.MAIN_HAND,
            new net.minecraft.world.phys.BlockHitResult(hit, face, on, false));
        return ((PipeSensorItem) p.getMainHandItem().getItem()).useOnForTests(ctx, eye);
    }

    /** The sensor items lying round pos (within 3 blocks), taken away: how many. */
    static int pickUp(TestContext c, BlockPos pos, int sensing) {
        int n = 0;
        for (var ent : c.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(3)))
            if (ent.getItem().is(item(sensing).getItem())) {
                n += ent.getItem().getCount();
                ent.discard();
            }
        return n;
    }

    /**
     * A sensor of a kind through the item's click (PipeSensorItem.useOn with an eye: a line of sight from the north onto the
     * middle of a pipe in the floor-level block): on the pipe at the block's middle, its pin under its dial (down, at the
     * floor), the stack one smaller. Through the item's click with no eye (by the point) a second a quarter block along;
     * in creative a third, the stack unchanged. A click on the floor below a pipe it looks at fits one on that pipe
     * (ValveItem.lookedAt). One beside a valve and a safety valve on one pipe. Refused off a pipe, looking at nothing
     * ("must fit on a pipe, or on a device's flange") and on a valve ("a valve is already there"), in the "Can't fit sensor" frame. Broken by a
     * player it drops its item, once; the block broken whole drops one for each sensor left.
     */
    static final class FitsOnPipe extends FittingPinCases.Scene {
        final int sensing;
        String err = "", offPipe = "", onValve = "", beside = "";
        int head = -1, afterEye, afterPoint, afterCreative, count, dropped, droppedWhole, sensorsLeft, lookedAtSensors;
        int[] tip;
        boolean pinned;

        FitsOnPipe(int sensing) {
            this.sensing = sensing;
        }

        public String id() {
            return "pipe_sensor_fits_on_pipe_" + KIND[sensing];
        }

        public void build(TestContext c) {
            BlockPos a = c.at(2, 1, 3), v = c.at(5, 1, 3), floor = c.at(7, 0, 6), look = c.at(2, 2, 5), side = c.at(5, 1, 1);
            for (BlockPos q : new BlockPos[]{a, v, look, side}) PipeCases.lay(c, q, 0, 0, 8, 8, 16, 8, 8);
            String e = c.voxelByEntity(v).addValve(8, 8, 8, ValvePart.ON_OFF);
            if (e == null) e = c.voxelByEntity(side).addValve(8, 8, 8, ValvePart.ON_OFF);
            if (e == null) e = c.voxelByEntity(side).addSafetyValveNear(0.25, 0.5, 0.5);
            if (e != null) {
                err = "fittings: " + e;
                return;
            }
            var lp = c.listener();
            lp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            ItemStack stack = item(sensing);
            stack.setCount(5);
            lp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
            // (the listener stands far up, looking at the sky: its own look meets no voxel block, so lookedAt leaves the click alone)
            lp.snapTo(a.getX() + 0.5, a.getY() + 30, a.getZ() + 0.5, 0, -90);
            Vec3 mid = Vec3.atCenterOf(a), eye = mid.add(0.1, 0.4, -2.5);
            Vec3 h = hit(c, a, eye, mid);
            if (h == null) {
                err = "the line misses the block";
                return;
            }
            click(c, lp, a, net.minecraft.core.Direction.NORTH, h, eye);
            afterEye = lp.getMainHandItem().getCount();
            VoxelNode n = c.voxelByEntity(a);
            if (sensors(n).isEmpty()) {
                err = "no sensor after the click with an eye: " + lp.lastActionBar();
                return;
            }
            PipeSensorPart s = sensors(n).get(0);
            head = s.outlet;
            pinned = s.pin;
            tip = s.pin()[0];
            c.useOn(lp, a, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(a).add(0.25, 9 / 16.0, 0.5));
            afterPoint = lp.getMainHandItem().getCount();
            lp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            c.useOn(lp, a, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(a).add(0.75, 9 / 16.0, 0.5));
            afterCreative = lp.getMainHandItem().getCount();
            lp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            count = sensors(n).size();
            c.useOn(lp, floor, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(floor).add(0.5, 1, 0.5));
            offPipe = lp.lastActionBar();
            c.useOn(lp, v, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(v).add(0.5, 0.5, 0.5));
            onValve = lp.lastActionBar();
            var r = c.useOn(lp, side, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(side).add(0.75, 9 / 16.0, 0.5));
            beside = r.consumesAction() ? sensors(c.voxelByEntity(side)).size() + " sensor(s) beside " + c.voxelByEntity(side).parts.size() + " parts" : lp.lastActionBar();
            // a click on the floor under a pipe the player looks at fits it on that pipe
            Vec3 lookAt = Vec3.atCenterOf(look);
            lp.snapTo(lookAt.x, lookAt.y - 0.6 - lp.getEyeHeight(), lookAt.z - 2.5, 0, -13.5f);   // (yaw 0: south; looking up at the pipe)
            BlockPos under = look.below(2);
            c.useOn(lp, under, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(under).add(0.5, 1, 0.5));
            lookedAtSensors = sensors(c.voxelByEntity(look)).size();
            // broken by a player: its item, once; the block broken whole: one for each sensor left
            var breaker = c.player();
            breaker.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            pickUp(c, a, sensing);
            n.playerAskToBreakPart(breaker, n.parts.indexOf(s));
            dropped = pickUp(c, a, sensing);
            sensorsLeft = sensors(n).size();
            c.level().destroyBlock(a, false);
            droppedWhole = pickUp(c, a, sensing);
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            c.line(id() + ": head " + head + ", tip " + java.util.Arrays.toString(tip) + ", stack 5 -> " + afterEye + " -> " + afterPoint + " -> " + afterCreative + " (creative), "
                + count + " sensor(s); off a pipe \"" + offPipe + "\"; on a valve \"" + onValve + "\"; beside: " + beside + "; looked at: " + lookedAtSensors
                + "; broken " + dropped + ", block broken whole " + droppedWhole + " for " + sensorsLeft);
            // (the eye is north of the pipe: the dial turns toward it, Facing; Baughn 2026-12-02)
            c.check(id() + ": fitted through the click with an eye, its pin, the dial toward the player (north)", pinned && head == 2 && tip[2] == 2 && afterEye == 4,
                head + " " + java.util.Arrays.toString(tip) + " " + afterEye);
            c.check(id() + ": the click with no eye fits a second, the stack one smaller", afterPoint == 3, "" + afterPoint);
            c.check(id() + ": in creative a third, the stack unchanged", count == 3 && afterCreative == 3, count + " " + afterCreative);
            String frame = mods.eln.i18n.I18N.tr("Can't fit sensor: %1$", "");
            c.check(id() + ": refused off a pipe", offPipe.equals(frame + mods.eln.i18n.I18N.tr("must fit on a pipe, or on a device's flange")), offPipe);
            c.check(id() + ": refused on a valve", onValve.equals(frame + mods.eln.i18n.I18N.tr("a valve is already there")), onValve);
            c.check(id() + ": fits beside a valve and a safety valve on one pipe", beside.startsWith("1 sensor(s) beside"), beside);
            c.check(id() + ": a click on the floor under a pipe looked at fits it on the pipe", lookedAtSensors == 1, "" + lookedAtSensors);
            c.check(id() + ": broken by a player, it drops its item once", dropped == 1, "" + dropped);
            c.check(id() + ": the block broken whole drops one for each sensor left", sensorsLeft == 2 && droppedWhole == 2, sensorsLeft + " " + droppedWhole);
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
    /** The items lying round pos (within 3 blocks), taken away: "id x n" each, sorted. */
    static String drops(TestContext c, BlockPos pos) {
        java.util.Map<String, Integer> n = new java.util.TreeMap<>();
        for (var ent : c.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(3))) {
            n.merge(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(ent.getItem().getItem()).getPath(), ent.getItem().getCount(), Integer::sum);
            ent.discard();
        }
        return n.toString();
    }

    /**
     * Mining a pipe takes what is fitted on it (a client test: sensors left floating, reading nothing): rows: two pressure
     * sensors and a safety valve on one pipe (one item each, and the pipe's kit; nothing left); a control valve between
     * two halves, one half mined (the valve goes with it, its item dropped, the other half stays); a safety valve on a
     * pipe's upper end (it goes with the pipe).
     */
    static final class PipeTakesItsFittings extends FittingPinCases.Scene {
        final String row;
        String err = "", dropped = "", left = "";

        PipeTakesItsFittings(String row) {
            this.row = row;
        }

        public String id() {
            return "pipe_mined_takes_its_fittings_" + row;
        }

        public void build(TestContext c) {
            BlockPos a = c.at(3, 1, 3);
            var breaker = c.player();
            breaker.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            VoxelNode n;
            String e;
            switch (row) {
                case "sensors_and_safety_valve" -> {
                    PipeCases.lay(c, a, 0, 0, 8, 8, 16, 8, 8);
                    n = c.voxelByEntity(a);
                    e = n.addSafetyValveNear(0.5, 0.5, 0.5);
                    if (e == null) e = n.addSensorAimed(null, Vec3.atLowerCornerOf(a).add(0.25, 0.5, 0.5), PipeSensorPart.PRESSURE);
                    if (e == null) e = n.addSensorAimed(null, Vec3.atLowerCornerOf(a).add(0.75, 0.5, 0.5), PipeSensorPart.PRESSURE);
                }
                case "valve_half" -> {
                    PipeCases.lay(c, a, 0, 0, 8, 8, 16, 8, 8);
                    n = c.voxelByEntity(a);
                    e = n.addValve(8, 8, 8, ValvePart.CONTROL);
                }
                default -> {
                    PipeCases.lay(c, a, 0, 8, 0, 8, 8, 8, 8);
                    n = c.voxelByEntity(a);
                    e = n.addSafetyValveNear(0.5, 8 / 16.0, 0.5);
                }
            }
            if (e != null) {
                err = e;
                return;
            }
            drops(c, a);
            int pipe = -1;
            for (int k = 0; k < n.parts.size(); k++) if (n.parts.get(k) instanceof PipePart pp && (pipe < 0 || !row.equals("valve_half") || pp.points[0] == 0)) pipe = k;
            n.playerAskToBreakPart(breaker, pipe);
            dropped = drops(c, a);
            VoxelNode now = c.voxelByEntity(a);
            if (now != null) for (VoxelPart q : now.parts) left += q.kind() + " ";
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            c.line(id() + ": dropped " + dropped + "; left: " + left);
            switch (row) {
                case "sensors_and_safety_valve" -> c.check(id() + ": one item for each fitting and the pipe's kit, nothing left",
                    dropped.contains("pipe_pressure_sensor=2") && dropped.contains("safety_valve=1") && dropped.contains("kit") && left.isEmpty(), dropped + " / " + left);
                case "valve_half" -> c.check(id() + ": the valve goes with the half (its item), the other half stays", dropped.contains("control_valve=1") && left.trim().equals("pipe"),
                    dropped + " / " + left);
                default -> c.check(id() + ": the end valve goes with its pipe", dropped.contains("safety_valve=1") && left.isEmpty(), dropped + " / " + left);
            }
        }
    }

    /**
     * The retired devices' own items (eln:pipe_pressure_transmitter and its kin, in old inventories) fit a sensor on a
     * pipe as the pipe sensor items do (and on a device's flange, on a stub, FlangeSensorCases), and place no device on a
     * face: refused on the floor, "Can't fit sensor: must fit on a pipe, or on a device's flange".
     */
    static final class OldDeviceItem extends FittingPinCases.Scene {
        String err = "", onFloor = "";
        int fitted;
        boolean faceBlock;

        public String id() {
            return "pipe_sensor_old_device_item_fits_on_pipe";
        }

        public void build(TestContext c) {
            BlockPos a = c.at(3, 1, 3), floor = c.at(6, 0, 3);
            PipeCases.lay(c, a, 0, 0, 8, 8, 16, 8, 8);
            var lp = c.listener();
            lp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            lp.snapTo(a.getX() + 0.5, a.getY() + 30, a.getZ() + 0.5, 0, -90);   // (looking at the sky: no looked-at pipe)
            var d = PipeSensorItem.device(PipeSensorPart.PRESSURE);
            lp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(d.parentItem, 2));
            c.useOn(lp, a, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(a).add(0.5, 9 / 16.0, 0.5));
            fitted = sensors(c.voxelByEntity(a)).size();
            c.useOn(lp, floor, net.minecraft.core.Direction.UP, Vec3.atLowerCornerOf(floor).add(0.5, 1, 0.5));
            onFloor = lp.lastActionBar();
            faceBlock = !c.level().getBlockState(floor.above()).isAir();
        }

        public void measure(TestContext c) {
            c.line(id() + ": " + fitted + " sensor(s) on the pipe; on the floor \"" + onFloor + "\", a block placed there " + faceBlock);
            c.check(id() + ": the old item fits a sensor on the pipe", fitted == 1, "" + fitted);
            c.check(id() + ": and places nothing on a face", !faceBlock && onFloor.equals(mods.eln.i18n.I18N.tr("Can't fit sensor: %1$", mods.eln.i18n.I18N.tr("must fit on a pipe, or on a device's flange"))),
                faceBlock + " " + onFloor);
        }
    }
    /**
     * Where a fitted sensor's head points when every way stands alike to the player (as a new valve's: then down first,
     * toward a surface a cable can come from): on an iron and a large pipe, in the floor-level block and the block above,
     * clicked from a player off the pipe's end (along its axis: all four ways across, Facing.tier).
     */
    static final class DefaultHead extends FittingPinCases.Scene {
        final int tier, up;
        String got = "";
        int head = -1;

        DefaultHead(int tier, int up) {
            this.tier = tier;
            this.up = up;
        }

        public String id() {
            return "pipe_sensor_default_head_" + (tier == 0 ? "iron" : "large") + (up == 0 ? "_floor_level" : "_block_above");
        }

        public void build(TestContext c) {
            BlockPos a = c.at(3, 1 + up, 3);
            PipeCases.lay(c, a, tier, 0, 8, 8, 16, 8, 8);
            VoxelNode n = c.voxelByEntity(a);
            // (clicked from the west, nearly along the pipe: no way is toward or away from the player)
            Vec3 mid = Vec3.atCenterOf(a), eye = mid.add(-2.5, 0.1, 0.2);
            Vec3 h = hit(c, a, eye, mid);
            got = h == null ? "no hit" : String.valueOf(n.addSensorAimed(eye, h, PipeSensorPart.PRESSURE));
            if (!sensors(n).isEmpty()) head = sensors(n).get(0).outlet;
        }

        public void measure(TestContext c) {
            c.line(id() + ": " + got + ", head " + head);
            // (a large pipe at the middle of the floor-level block: down would put its pin's tip on the floor: a side)
            boolean down = !(tier == 2 && up == 0);
            c.check(id() + ": its head points " + (down ? "down" : "to a side"), down ? head == 0 : head >= 2, got + " " + head);
        }
    }
}
