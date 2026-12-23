package mods.eln.gametest.cases;

import mods.eln.bus.BusNet;
import mods.eln.bus.BusPort;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CableLinks;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.VoxelNode;

import java.util.List;

/**
 * The field bus (mods.eln.bus): Field Bus Cable laid across voxel blocks makes one bus, with no circuit links; a run
 * not touching it is another; breaking the middle splits it. Jade lists a bus cable's channels in use by number and name.
 */
public final class BusCases {
    private BusCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Across());
        cases.add(new KitOwnTier());
        cases.add(new NoBands());
        cases.add(new CountsDevices());
    }

    static final int BUS = CablePart.BUS, DOWN = 0, WEST = 4, EAST = 5;

    /** The bus of a voxel block's first bus port, or null. */
    static mods.eln.bus.Bus bus(VoxelNode v) {
        List<BusPort> ps = v.busPorts();
        return ps.isEmpty() ? null : ps.get(0).bus();
    }

    /**
     * A straight bus run across blocks, laid with joints frozen (as live): its ends join across each face, so no TOUCH
     * is recorded and no band drawn there (lashtear 2026-12-08: a Field Bus Cable riser had a band at every block, as
     * the connect never counted bus ends as joined). Runs laid before keep their bands until re-laid (Baughn: fine).
     */
    static final class NoBands implements TestCase {
        String touches = "", marks = "", err = "";

        public String id() {
            return "bus_cable_straight_no_bands";
        }

        public int ticks() {
            return 10;
        }

        public void build(TestContext c) {
            boolean was = VoxelNode.linksFrozen;
            try {
                VoxelNode.linksFrozen = true;
                for (int x = 1; x <= 3; x++) CableCases.voxel(c, c.at(x, 1, 1), CablePart.arms(BUS, DOWN, WEST, EAST));
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            } finally {
                VoxelNode.linksFrozen = was;
            }
        }

        public void measure(TestContext c) {
            List<net.minecraft.core.BlockPos> blocks = List.of(c.at(1, 1, 1), c.at(2, 1, 1), c.at(3, 1, 1));
            for (var b : blocks)
                for (var part : c.voxelAt(b).parts)
                    if (part instanceof CablePart cp)
                        for (int[] j : cp.joints) if (CableLinks.kind(j) == CableLinks.TOUCH) touches += b.getX() + ":" + java.util.Arrays.toString(j) + " ";
            marks = CableMarkCases.Row.marks(c, blocks);
            c.check(id() + ": laid", err.isEmpty(), err);
            c.check(id() + ": no touch recorded between pieces that continue end to end", touches.isEmpty(), touches);
            c.check(id() + ": no band drawn", !marks.contains("bridge"), marks);
        }
    }

    /**
     * Jade's Bus line counts the devices on the bus, not the cable's own ports, which grow with its length (Lashtear read
     * "19 ports" as ports the cable had made; Baughn chose the devices, todo #751). Rows along x, with Bus I/O Modules
     * (which have no address) at their ends: 1 block of cable and 4 with two modules, 4 with one, 2 with none.
     */
    static final class CountsDevices implements TestCase {
        static final int[] CABLES = {1, 4, 4, 2}, MODULES = {2, 2, 1, 0};
        static final String[] LINES = {"1 channel, 2 devices", "1 channel, 2 devices", "1 channel, 1 device", "No devices"};

        public String id() {
            return "bus_jade_counts_devices";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public int ticks() {
            return 10;
        }

        public void build(TestContext c) {
            for (int r = 0; r < CABLES.length; r++) {
                int z = 2 * r, end = CABLES[r] + 1;
                for (int x = 0; x <= end; x++) c.floor(c.at(x, 0, z));
                for (int x = 1; x < end; x++) BusModuleCases.across(c, c.at(x, 1, z), BUS);
                if (MODULES[r] > 0)
                    BusModuleCases.module(c, c.at(0, 1, z), mods.eln.misc.Direction.XP).setChannel(BusModuleCases.BACK_MIDDLE, BusModuleCases.RED);
                if (MODULES[r] > 1) BusModuleCases.module(c, c.at(end, 1, z), mods.eln.misc.Direction.XN);
            }
        }

        public void measure(TestContext c) {
            for (int r = 0; r < CABLES.length; r++) {
                VoxelNode v = c.voxelAt(c.at(1, 1, 2 * r));
                String got = v.getWaila(true).get("Bus");
                c.check(id() + ": " + CABLES[r] + " blocks of cable, " + MODULES[r] + " modules", LINES[r].equals(got), got);
            }
            // a device with an address counts as one without
            VoxelNode v = c.voxelAt(c.at(1, 1, 2));
            BusPort addressed = new BusPort();
            addressed.setAddress(30);
            BusNet.link(addressed, v.busPorts().get(0));
            BusNet.refresh();
            String got = v.getWaila(true).get("Bus");
            BusNet.detach(List.of(addressed));
            BusNet.refresh();
            c.check(id() + ": one with an address on the second as well", "1 channel, 3 devices".equals(got), got);
        }
    }

    /** Three blocks of bus cable in a row (x 1-3), a fourth apart (x 5). */
    static final class Across implements TestCase {
        public String id() {
            return "bus_cable_across_blocks";
        }

        public int ticks() {
            return 10;
        }

        public void build(TestContext c) {
            for (int x = 1; x <= 3; x++) CableCases.voxel(c, c.at(x, 1, 1), CablePart.arms(BUS, DOWN, WEST, EAST));
            CableCases.voxel(c, c.at(5, 1, 1), CablePart.arms(BUS, DOWN, WEST, EAST));
        }

        public void measure(TestContext c) {
            VoxelNode a = c.voxelAt(c.at(1, 1, 1)), b = c.voxelAt(c.at(2, 1, 1)), d = c.voxelAt(c.at(3, 1, 1)), far = c.voxelAt(c.at(5, 1, 1));
            c.check("bus: three blocks of bus cable are one bus", bus(a) != null && bus(a) == bus(b) && bus(b) == bus(d),
                bus(a) + " " + bus(b) + " " + bus(d));
            c.check("bus: a run apart is on no bus of theirs", bus(far) != bus(a), "" + bus(far));
            c.check("bus: no circuit links between bus cables", a.nodeConnectionList.isEmpty() && b.nodeConnectionList.isEmpty(),
                a.nodeConnectionList.size() + " " + b.nodeConnectionList.size());
            var w = b.getWaila(true);
            c.check("bus: Jade shows the bus", w.containsKey("Bus") && w.values().stream().noneMatch(s -> s.startsWith("Field Bus Cable")), w.toString());
            // a device's port on it claiming 3 light_blue: Jade lists that channel, by number and name, and no other
            BusPort dev = new BusPort();
            dev.claim(1 << 3);
            BusNet.link(dev, b.busPorts().get(0));
            BusNet.refresh();
            w = b.getWaila(true);
            c.check("bus: Jade lists a channel in use by number and name", w.containsKey("  3 Light Blue") && w.get("  3 Light Blue").contains("V"), w.toString());
            c.check("bus: and only the channels in use", w.keySet().stream().filter(k -> k.startsWith("  ")).count() == 1, w.toString());
            // devices by address (RS485): two ports at 30 and one at 17, the duplicate flagged
            BusPort d30 = new BusPort(), d17 = new BusPort();
            d30.setAddress(30);
            d17.setAddress(17);
            dev.setAddress(30);
            BusNet.link(d30, b.busPorts().get(0));
            BusNet.link(d17, b.busPorts().get(0));
            BusNet.refresh();
            w = b.getWaila(true);
            c.check("bus: Jade lists devices by address, duplicates flagged", "17, 30 (2x, DUPLICATE)".equals(w.get("Devices")), w.toString());
            BusNet.detach(List.of(d30, d17));
            BusNet.detach(List.of(dev));
            // the middle block gone: the ends are apart
            b.disconnect();
            BusNet.refresh();
            c.check("bus: the middle gone, the ends are apart", bus(a) == null || bus(a) != bus(d), bus(a) + " " + bus(d));
            b.connect();
            BusNet.refresh();
            c.check("bus: back again, one bus", bus(a) != null && bus(a) == bus(d), bus(a) + " " + bus(d));
        }
    }

    /** A bus kit clicked on a signal cable crossing a bus cable's block starts on the bus cable, not as a branch of the
     *  signal one (AdventurAgent: it began a separate bus there and said "Laid"). */
    static final class KitOwnTier implements TestCase {
        public String id() {
            return "bus_kit_starts_on_its_own_tier";
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext c) {
            CableCases.voxel(c, c.at(1, 1, 1), List.of(new CablePart(BUS, DOWN, new int[]{0, 0, 4, 16, 0, 4})),
                List.of(new CablePart(CablePart.tierOf("Signal Cable"), DOWN, new int[]{12, 0, 8, 12, 0, 16})));
        }

        public void measure(TestContext c) {
            var p = c.at(1, 1, 1);
            var hit = new net.minecraft.world.phys.Vec3(p.getX() + 12.5 / 16, p.getY() + 0.5 / 16, p.getZ() + 12 / 16.0);
            long[][] join = new long[1][];
            var e = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), p, net.minecraft.core.Direction.UP, hit, true, join, BUS);
            c.check("bus kit: starts on the bus cable, not the signal cable it was clicked on",
                e != null && e.z() == p.getZ() * 16L + 4 && join[0] != null, String.valueOf(e));
            var s = mods.eln.node.voxel.CablePlacer.endAtForTests(c.level(), p, net.minecraft.core.Direction.UP, hit, true, new long[1][],
                CablePart.tierOf("Signal Cable"));
            c.check("signal kit: still branches off the signal cable there", s != null && s.x() == p.getX() * 16L + 12, String.valueOf(s));
        }
    }
}
