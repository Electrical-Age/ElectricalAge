package mods.eln.gametest.cases;

import mods.eln.bus.BusChannel;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.PipeSensorPart;
import mods.eln.node.voxel.PipeSensorPart.Row;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.oil.TankElement;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.SpeciesRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The fluid bus sensor (Baughn 2026-12-17): fitted on an Iron Tank's low and high back flanges (stubs, as the other
 * sensors), the tank 40% water under 40% gasoline, so the low flange is in the water and the high one in the gasoline.
 * The low one's rows are set through its screen's packets (the menu its empty-hand click opens): pressure on channel 0,
 * temperature on 1, gasoline's fraction on 2 and quantity on 3, water's fraction on none; bad packets change nothing. A
 * Field Bus kit lays a cable from the floor to its pin, and the bus carries each row's share of full scale; a signal kit
 * has no end at that pin. The high one reads gasoline's fraction there; the gas over the liquid is read at the tank's
 * top. Its rows survive a save and the client's copy.
 */
public final class FluidBusSensorCases {
    private FluidBusSensorCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new OnATank());
        cases.add(new SleeveRoom());
    }

    /**
     * Its sleeve is round the pipe (Baughn 2026-12-18), so it takes the pipe's other sides too: a fluid bus sensor fitted
     * mid-block on a straight large alloy pipe (half() 4) has the cube round its point among its boxes; a pressure
     * sensor at the next fitting point, 4 along, is refused (on the pipe's underside it would have fitted, but for the
     * sleeve), and so is a valve there.
     */
    static final class SleeveRoom implements TestCase {
        String err = "", second, valve;
        PipeSensorPart bus, other;
        int[] cube;

        public String id() {
            return "fluid_bus_sensor_sleeve_room";
        }

        public void build(TestContext c) {
            BlockPos p = c.at(2, 2, 2);
            String e = mods.eln.node.voxel.PipeKitItem.place(c.level(), p, new mods.eln.node.voxel.PipePart(2, new int[]{0, 8, 8, 16, 8, 8}), null);
            VoxelNode n = c.voxelByEntity(p);
            if (e == null && n == null) e = "no voxel block";
            if (e == null) e = n.addSensorNearForTests(0.5, 0.5, 0.5, PipeSensorPart.BUS);
            if (e != null) {
                err = e;
                return;
            }
            bus = (PipeSensorPart) n.parts.stream().filter(q -> q instanceof PipeSensorPart).findFirst().orElseThrow();
            int h = bus.half();
            cube = new int[]{bus.x - h, bus.y - h, bus.z - h, bus.x + h, bus.y + h, bus.z + h};
            second = n.addSensorNearForTests(2 / 16.0, 0.5, 0.5, PipeSensorPart.PRESSURE);   // (on the pipe past its cube: the nearest point is 4)
            other = (PipeSensorPart) n.parts.stream().filter(q -> q instanceof PipeSensorPart s && s != bus).findFirst().orElse(null);
            valve = n.addValve(4, 8, 8);
        }

        public void measure(TestContext c) {
            c.check(id() + ": fitted", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            c.check(id() + ": its boxes hold the cube round its point", bus.boxes().stream().anyMatch(b -> java.util.Arrays.equals(b, cube)),
                bus.boxes().stream().map(java.util.Arrays::toString).toList().toString());
            c.check(id() + ": a pressure sensor at the next point is refused", second != null && other == null,
                second + " " + (other == null ? "" : other.x + " " + other.outlet + " " + other.boxes().stream().map(java.util.Arrays::toString).toList()));
            c.check(id() + ": a valve there is refused", valve != null, valve == null ? "fitted" : valve);
        }
    }

    static final class OnATank implements TestCase {
        TankElement tank;
        BlockPos tp;
        final List<String[]> checks = new java.util.ArrayList<>();
        String low, high, laid;
        Object opened;
        boolean busKitEnds, signalKitEnds;
        PipeSensorPart lowS, highS;
        mods.eln.gametest.ListeningPlayer player;
        int gasoline;

        public String id() {
            return "fluid_bus_sensor_on_a_tank";
        }

        public int ticks() {
            return 60;
        }

        static FluidDevice.FluidPort port(net.minecraft.world.level.Level level, BlockPos d, boolean highest) {
            return FlangeSensorCases.OnATanksFlange.port(level, d, Direction.EAST, highest);
        }

        String click(TestContext ctx, FluidDevice.FluidPort q) {
            return FlangeSensorCases.clickFlange(ctx, player, mods.eln.registry.ElnRegistry.PIPE_BUS_SENSOR.get(), tp, q);
        }

        /** A row packet from the player's screen (VoxelNode.PART_ROW_PACKET). */
        void row(TestContext ctx, VoxelNode n, int id, int row, byte field, Object v) {
            n.networkUnserialize(ctx.stream(o -> {
                o.writeByte(VoxelNode.PART_ROW_PACKET);
                o.writeInt(id);
                o.writeByte(row);
                o.writeByte(field);
                if (v instanceof String s) o.writeUTF(s);
                else if (field == VoxelNode.ROW_SCALE) o.writeFloat(((Number) v).floatValue());
                else o.writeByte(((Number) v).intValue());
            }), player);
        }

        PipeSensorPart sensorAt(VoxelNode n, FluidDevice.FluidPort q) {
            if (n == null || q == null) return null;
            int[] pt = mods.eln.node.voxel.FlangeStub.sensorPoint(tp, q);
            for (var p : n.parts)
                if (p instanceof PipeSensorPart s && s.x == pt[0] && s.y == pt[1] && s.z == pt[2]) return s;
            return null;
        }

        public void build(TestContext ctx) {
            var level = ctx.level();
            tp = ctx.at(2, 1, 2);
            tank = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, tp, mods.eln.misc.Direction.XN);
            var v = tank.vessel;
            gasoline = StillPotCases.sp("gasoline");
            EaUnits.add(v, SpeciesRegistry.WATER, 0.4 * v.volume * 958, 330, false);
            EaUnits.add(v, gasoline, 0.4 * v.volume * 740, 330, false);
            player = ctx.listener();
            player.getInventory().setItem(9, mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 100));
            low = click(ctx, port(level, tp, false));
            high = click(ctx, port(level, tp, true));
            VoxelNode n = ctx.voxelByEntity(tp.east());
            lowS = sensorAt(n, port(level, tp, false));
            highS = sensorAt(n, port(level, tp, true));
            if (lowS == null || highS == null) return;
            // its screen: an empty-hand click on it opens the part's menu
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            mods.eln.node.NodeMenus.openedHook = (pl, m) -> opened = m;
            try {
                double[] h = FittingPinCases.headMiddle(lowS);
                ctx.rightClick(player, tp.east(), Direction.UP, Vec3.atLowerCornerOf(tp.east()).add(h[0] / 16, h[1] / 16, h[2] / 16));
            } finally {
                mods.eln.node.NodeMenus.openedHook = null;
            }
            int id = lowS.id;
            // (a packet from a player without its screen open changes nothing)
            row(ctx, n, id, 0, VoxelNode.ROW_CHANNEL, 0);
            int before = lowS.rows[0].channel;
            if (opened instanceof mods.eln.gui.ElnNodeMenu m) player.containerMenu = m;
            row(ctx, n, id, 0, VoxelNode.ROW_CHANNEL, 0);
            row(ctx, n, id, 1, VoxelNode.ROW_CHANNEL, 1);
            row(ctx, n, id, 2, VoxelNode.ROW_WHAT, Row.FRACTION);
            row(ctx, n, id, 2, VoxelNode.ROW_SPECIES, "eln:gasoline");
            row(ctx, n, id, 2, VoxelNode.ROW_CHANNEL, 2);
            row(ctx, n, id, 3, VoxelNode.ROW_WHAT, Row.QUANTITY);
            row(ctx, n, id, 3, VoxelNode.ROW_SPECIES, "eln:gasoline");
            row(ctx, n, id, 3, VoxelNode.ROW_SCALE, 50f);
            row(ctx, n, id, 3, VoxelNode.ROW_CHANNEL, 3);
            row(ctx, n, id, 4, VoxelNode.ROW_WHAT, Row.FRACTION);
            // bad ones: an unknown fluid, a scale that is no number, a row past the last, a kind past the last
            row(ctx, n, id, 4, VoxelNode.ROW_SPECIES, "eln:nonesuch");
            row(ctx, n, id, 3, VoxelNode.ROW_SCALE, Float.NaN);
            row(ctx, n, id, 3, VoxelNode.ROW_SCALE, 0f);
            row(ctx, n, id, 9, VoxelNode.ROW_WHAT, Row.PRESSURE);
            row(ctx, n, id, 5, VoxelNode.ROW_WHAT, 17);
            player.containerMenu = player.inventoryMenu;
            check("a packet without its screen open is ignored", before == BusChannel.UNUSED, "" + before);
            highS.rows[0].what = Row.FRACTION;
            highS.rows[0].species = "eln:gasoline";
            highS.rows[1].what = Row.OFF;
            // a Field Bus kit from the floor to the low sensor's pin; a signal kit has no end there
            int idx = n.parts.indexOf(lowS);
            signalKitEnds = mods.eln.node.voxel.CablePlacer.fittingEndForTests(n, tp.east(), idx, 0) != null;
            busKitEnds = mods.eln.node.voxel.CablePlacer.fittingEndForTests(n, tp.east(), idx, mods.eln.node.voxel.CablePart.BUS) != null;
            var p = ctx.player();
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
            var supply = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.CableKitItem.kit(mods.eln.node.voxel.CablePart.BUS, 16 * 16));
            BlockPos start = ctx.at(5, 0, 2);
            try {
                boolean a = ctx.kitClick(p, supply, start, Direction.UP, Vec3.atLowerCornerOf(start).add(0.5, 1, 0.5), false);
                double[] h = FittingPinCases.headMiddle(lowS);
                boolean b = ctx.kitClick(p, supply, tp.east(), Direction.UP, Vec3.atLowerCornerOf(tp.east()).add(h[0] / 16, h[1] / 16, h[2] / 16), false);
                laid = a + " " + b;
            } finally {
                mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
            }
        }

        void check(String what, boolean ok, String detail) {
            checks.add(new String[]{what, ok ? "y" : "", detail});
        }

        public void measure(TestContext ctx) {
            var level = ctx.level();
            check("fitted on the low and high flanges", low == null && high == null && lowS != null && highS != null, low + " / " + high);
            if (lowS == null || highS == null) {
                report(ctx);
                return;
            }
            check("an empty-hand click opens its screen (a part's menu)", opened instanceof mods.eln.gui.ElnNodeMenu m && m.kind == mods.eln.gui.ElnNodeMenu.PART
                && m.descriptorId == lowS.id && !m.partData.isEmpty(), "" + opened);
            Row[] r = lowS.rows;
            check("the screen's packets set its rows", r[0].channel == 0 && r[1].channel == 1 && r[2].what == Row.FRACTION && "eln:gasoline".equals(r[2].species)
                && r[3].what == Row.QUANTITY && r[3].scale == 50 && r[3].channel == 3 && r[4].what == Row.FRACTION, rows(r));
            check("bad packets change nothing (an unknown fluid, a scale no number or 0, row 9, kind 17)", "eln:water".equals(r[4].species)
                && r[3].scale == 50 && r[5].what == Row.OFF, rows(r));
            var node = mods.eln.fluid.FluidWorld.nodeFor(port(level, tp, false).node());
            double wantP = PipeSensorPart.reading(PipeSensorPart.PRESSURE, node, port(level, tp, false).draw());
            check("pressure at the low flange, the liquid over it", Math.abs(r[0].value - wantP) < 0.01 * wantP && wantP > node.P() / 1e5, r[0].value + " / " + wantP);
            check("the tank's temperature", Math.abs(r[1].value - (tank.vessel.T() - mods.eln.sim.fluid.Water.T0)) < 0.5, r[1].value + " C");
            check("the low flange is in the water: no gasoline, all water", r[2].value < 1 && r[4].value > 99, r[2].value + " % / " + r[4].value + " %");
            double b = tank.vessel.mass(gasoline) / mods.eln.fluid.FluidSpecies.kgPerMb(gasoline, false) / 1000;
            // (40% of its volume, in buckets as Jade shows a volume: as water's mB; within 10%, as the test filled it at
            // 740 kg/m3, the species' own liquid density differs a little)
            double want = 0.4 * tank.vessel.volume * mods.eln.sim.fluid.Water.RHO_L / EaUnits.KG_PER_MB_WATER / 1000;
            check("the tank's gasoline in buckets (40% of its volume)", Math.abs(r[3].value - b) < 0.01 * b && Math.abs(b - want) < 0.1 * want,
                String.format("%.4f B, the tank %.4f, want %.4f", r[3].value, b, want));
            check("the high flange is in the gasoline", highS.rows[0].value > 99, highS.rows[0].value + " %");
            double air = 100 * PipeSensorPart.fraction(tank.vessel, SpeciesRegistry.AIR, 0.99);
            check("over the liquid it reads the gas: mostly air", air > 50 && air <= 100, String.format("%.1f %% air", air));
            check("a signal kit has no end at its pin, a Field Bus kit has", !signalKitEnds && busKitEnds, signalKitEnds + " / " + busKitEnds);
            check("the Field Bus kit's route is laid to its pin", lowS.pin() != null && ctx.voxelByEntity(tp.east()).pinWired(lowS), laid);
            var bus = lowS.bus;
            boolean on = bus != null && bus.bus() != null;
            check("its pin is on the bus, claiming channels 0-3", on && bus.claims() == 0b1111, on ? Integer.toBinaryString(bus.claims()) : "no bus");
            if (on)
                check("the bus carries each row's share of full scale", Math.abs(bus.read(0) - r[0].level()) < 0.01 && Math.abs(bus.read(1) - r[1].level()) < 0.01
                    && bus.read(2) < 0.01 && Math.abs(bus.read(3) - r[3].level()) < 0.01 && r[3].level() > 0.001,
                    String.format("%.3f %.3f %.3f %.3f vs %.3f %.3f %.3f %.3f", bus.read(0), bus.read(1), bus.read(2), bus.read(3), r[0].level(), r[1].level(), r[2].level(), r[3].level()));
            // its rows in a save and in the client's copy
            var t = new net.minecraft.nbt.CompoundTag();
            lowS.write(t);
            t.putString("kind", lowS.kind());
            var back = mods.eln.node.voxel.VoxelPart.load(t);
            check("its rows survive a save", back instanceof PipeSensorPart s && rows(s.rows).equals(rows(r)) && s.bus != null && s.bus.claims() == 0b1111,
                back instanceof PipeSensorPart s ? rows(s.rows) : "" + back);
            try {
                var bos = new java.io.ByteArrayOutputStream();
                lowS.serialize(new java.io.DataOutputStream(bos));
                var c = mods.eln.node.voxel.VoxelPart.deserialize(lowS.kind(), new java.io.DataInputStream(new java.io.ByteArrayInputStream(bos.toByteArray())));
                check("the client's copy has its rows", c instanceof PipeSensorPart s && s.sensing == PipeSensorPart.BUS && rows(s.rows).equals(rows(r)),
                    c instanceof PipeSensorPart s ? rows(s.rows) : "" + c);
                // (its readings ride after the parts, not in their bytes: VoxelNode.publishReadings)
                var tb = new java.io.ByteArrayOutputStream();
                ctx.voxelByEntity(tp.east()).publishReadings(new java.io.DataOutputStream(tb));
                var in = new java.io.DataInputStream(new java.io.ByteArrayInputStream(tb.toByteArray()));
                int count = in.readShort(), at = in.readShort();
                float first = in.readFloat();
                check("its readings are published after the parts", count == 2 && at == ctx.voxelByEntity(tp.east()).parts.indexOf(lowS)
                    && Math.abs(first - r[0].value) < 1e-3 * r[0].value, count + " sensors, the first at " + at + ": " + first);
            } catch (java.io.IOException e) {
                check("the client's copy", false, e.toString());
            }
            double run = 100 * PipeSensorPart.fraction(tank.vessel, SpeciesRegistry.WATER, Double.NaN);
            check("read as a run (no height), all its liquid: half water", Math.abs(run - 50) < 5, String.format("%.1f %%", run));
            // Jade's line, then the sensor mined: its item drops, its port leaves the bus, its open screen closes
            VoxelNode n = ctx.voxelByEntity(tp.east());
            String jade = String.valueOf(n.getWaila(false, n.parts.indexOf(lowS)));
            check("Jade lists its rows and that it is on a bus", jade.contains("Fluid bus sensor") && jade.contains(PipeSensorPart.reading(Row.PRESSURE, r[0].value)) && jade.contains(".") && jade.contains("on a bus"), jade);
            var menu = opened instanceof mods.eln.gui.ElnNodeMenu m ? m : null;
            player.snapTo(tp.getX() + 1.5, tp.getY(), tp.getZ() + 0.5, 0, 0);   // (a menu is valid within 8 blocks)
            boolean openBefore = menu != null && menu.stillValid(player);
            check("its item is a Fluid Bus Sensor", mods.eln.node.voxel.VoxelNode.partItemForTests(lowS).is(mods.eln.registry.ElnRegistry.PIPE_BUS_SENSOR.get()), "");
            n.removePart(n.parts.indexOf(lowS), false);
            check("mined, its port leaves the bus, and its screen closes", bus != null && bus.linked().isEmpty() && openBefore && !menu.stillValid(player),
                (bus == null ? "no port" : bus.linked().size() + " links") + ", screen valid before " + openBefore);
            report(ctx);
        }

        static String rows(Row[] rs) {
            StringBuilder b = new StringBuilder();
            for (Row x : rs) b.append(x.what).append('/').append(x.species).append('/').append((float) x.scale).append('/').append(x.channel).append(' ');
            return b.toString();
        }

        void report(TestContext ctx) {
            for (String[] c : checks) ctx.check("fluid bus sensor: " + c[0], !c[1].isEmpty(), c[2]);
        }
    }
}
