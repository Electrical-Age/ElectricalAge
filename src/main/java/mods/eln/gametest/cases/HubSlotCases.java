package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.NodeMenus;
import mods.eln.node.six.SixNodeElement;
import mods.eln.sixnode.hub.HubSlots;
import mods.eln.sixnode.hub.HubSlots.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * The hub's screen against the world (AdventurAgent: on a floor, cables put in the left and right slots joined north
 * and south for a player facing south, and the top and bottom ones west and east). The screen shows the hub as the
 * player sees it (HubSlots), and these go the player's way: a fake player faces a way, the hub's menu is opened, and
 * a cable is clicked into the slot shown at a place. The side of the world that then has the pin is the one seen there.
 */
public final class HubSlotCases {
    private HubSlotCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new SeenCase());
        for (Object[] r : new Object[][]{{"lv", KitDeviceCases.LV}, {"hv", KitDeviceCases.HV}, {"signal", VoxelDeviceCases.SIGNAL}})
            for (int n = 2; n <= 4; n++) cases.add(new KitsCase((String) r[0], (int) r[1], n));
        cases.add(new KeepsCase());
    }

    /** The world sides the hub connects toward now, e.g. "ZP XP". */
    static String sides(SixNodeElement hub) {
        StringBuilder b = new StringBuilder();
        for (Direction d : Direction.values()) {
            var l = hub.side.getLRDUGoingTo(d);
            if (l != null && hub.getConnectionMask(l) != 0) b.append(b.length() == 0 ? "" : " ").append(d);
        }
        return b.toString();
    }

    /** As a player facing along `yaw` who opens the hub's screen and clicks `stack` into the slot shown at `place`. */
    static void click(Player player, float yaw, mods.eln.node.NodeBase node, SixNodeElement hub, Place place, ItemStack stack) {
        player.setYRot(yaw);
        var menu = NodeMenus.menu(1, player, node, hub.slot);
        if (menu == null) throw new IllegalStateException("no hub menu");
        int slot = HubSlots.slot(hub.side, Direction.fromEnumFacing(player.getDirection()), place);
        menu.setCarried(stack);
        menu.clicked(slot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        menu.setCarried(ItemStack.EMPTY);
    }

    static final float SOUTH = 0, WEST = 90, NORTH = 180, EAST = -90;

    static final class SeenCase implements TestCase {
        SixNodeElement floor, wall, ceiling;
        String floorTop = "", floorPins = "", floorSecond = "", floorAll = "", wallTop = "", wallLeft = "", ceilingTop = "", ceilingLeft = "";

        public String id() {
            return "hub_slots_as_seen";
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

        public void build(TestContext c) {
            for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) c.floor(c.at(x, 0, z));
            Player player = c.player();
            float yaw = player.getYRot();
            try {
                // a hub off centre on the floor of a voxel block, the player facing south: the top slot is the south side
                BlockPos ph = c.at(2, 1, 2);
                var vh = VoxelDeviceCases.block(c, ph);
                floor = VoxelDeviceCases.put(c, vh, "Hub", Direction.YN, 0, 0, 2, Direction.ZN);
                click(player, SOUTH, vh, floor, Place.TOP, Wp9aCases.lvCable());
                floorTop = sides(floor);
                StringBuilder pins = new StringBuilder();
                for (int[] t : vh.pinTips(floor.slot)) pins.append(floor.side.applyLRDU(mods.eln.misc.LRDU.fromInt(t[0]))).append(' ');
                floorPins = pins.toString().trim();
                // a cable from that pin south to a 50 V source: the hub is live (measure)
                VoxelDeviceCases.cableOut(c, vh, ph, floor, Direction.ZP, VoxelDeviceCases.LV, VoxelDeviceCases.FLOOR);
                c.source(Wp9aCases.SOURCE, c.at(2, 1, 3), 50);
                // a kit in the left slot: east; then facing west, the top slot is the west side and the right one north
                click(player, SOUTH, vh, floor, Place.LEFT, KitDeviceCases.kit(KitDeviceCases.LV, null, 4));
                floorSecond = sides(floor);
                click(player, WEST, vh, floor, Place.TOP, KitDeviceCases.kit(KitDeviceCases.LV, null, 4));
                click(player, WEST, vh, floor, Place.RIGHT, Wp9aCases.lvCable());
                floorAll = sides(floor);

                // on the west wall of a room (face XN; the player looks west at it, whatever way they are said to face):
                // top is up, left is south
                BlockPos pw = c.at(6, 2, 2);
                c.floor(pw.relative(net.minecraft.core.Direction.WEST));
                wall = c.placeSix(Wp9cCases.HUB, pw, Direction.XN);
                click(player, EAST, wall.sixNode, wall, Place.TOP, Wp9aCases.lvCable());
                wallTop = sides(wall);
                click(player, NORTH, wall.sixNode, wall, Place.LEFT, KitDeviceCases.kit(KitDeviceCases.LV, null, 4));
                wallLeft = sides(wall);

                // on a ceiling, the player facing south and looking up: the top of the view is behind them (north),
                // east is still on the left
                BlockPos pc = c.at(8, 2, 4);
                c.floor(pc.above());
                ceiling = c.placeSix(Wp9cCases.HUB, pc, Direction.YP);
                click(player, SOUTH, ceiling.sixNode, ceiling, Place.TOP, Wp9aCases.lvCable());
                ceilingTop = sides(ceiling);
                click(player, SOUTH, ceiling.sixNode, ceiling, Place.LEFT, KitDeviceCases.kit(KitDeviceCases.LV, null, 4));
                ceilingLeft = sides(ceiling);
            } finally {
                player.setYRot(yaw);
            }
        }

        public void measure(TestContext c) {
            c.check("hub screen: on a floor, facing south, a cable in the top slot connects the south side (the far one)",
                floorTop.equals("ZP") && floorPins.equals("ZP"), "sides " + floorTop + ", pins " + floorPins);
            double u = VoxelDeviceCases.u(floor, Direction.ZP);
            c.check("hub screen: ... and the cable laid from there to a 50 V source is joined", VoxelDeviceCases.linked(floor, Direction.ZP)
                && Math.abs(u - 50) < 1, "linked " + VoxelDeviceCases.linked(floor, Direction.ZP) + ", " + u + " V");
            c.check("hub screen: ... a kit in the left slot the east side", floorSecond.equals("XP ZP"), floorSecond);
            c.check("hub screen: facing west, the top slot is the west side and the right one north", floorAll.equals("XN XP ZN ZP"), floorAll);
            c.check("hub screen: on a wall the top slot is up", wallTop.equals("YP"), wallTop);
            c.check("hub screen: ... and the left one the player's left looking at the wall (west wall: south)", wallLeft.equals("YP ZP"), wallLeft);
            c.check("hub screen: on a ceiling, facing south, the top slot is north (behind, as seen looking up)", ceilingTop.equals("ZN"), ceilingTop);
            c.check("hub screen: ... and the left one east", ceilingLeft.equals("XP ZN"), ceilingLeft);
        }
    }

    /** As a player who puts a kit of `blocks` blocks of tier into the hub's slots 0..n-1 (one click each) and closes the
     *  screen, as ServerPlayer.doCloseContainer does. */
    static void fillAndClose(TestContext c, mods.eln.node.NodeBase node, SixNodeElement hub, int tier, int blocks, int from, int n) {
        Player player = c.player();
        var menu = NodeMenus.menu(1, player, node, hub.slot);
        if (menu == null) throw new IllegalStateException("no hub menu");
        for (int i = from; i < n; i++) {
            menu.setCarried(KitDeviceCases.kit(tier, null, blocks));
            menu.clicked(i, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
            menu.setCarried(ItemStack.EMPTY);
        }
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Close(player, menu));
    }

    /** What each slot holds, voxels: "16 16 0 0". */
    static String held(SixNodeElement hub) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 4; i++) b.append(i == 0 ? "" : " ").append(mods.eln.node.voxel.CableItems.voxels(hub.getInventory().getItem(i)));
        return b.toString();
    }

    static Direction toward(SixNodeElement hub, int slot) {
        return hub.side.applyLRDU(mods.eln.misc.LRDU.fromInt(slot));
    }

    /**
     * Kits of one kind in two, three or four of a hub's slots stay there when its screen closes (#872: closing it merged
     * them into the first slot as a chest's are, so only that side had a pin), also after a save and load. Then a cable
     * from every pin: 50 V in at slot 0 comes out at slot 1 (the straight link); with three, at slot 2 too (the corner
     * link switched on as the screen does); with four, 40 V in at slot 2 out at slot 3, the two crossing apart.
     */
    static final class KitsCase implements TestCase {
        final String kind;
        final int tier, n;
        String closed = "", reloaded = "", pins = "", sixPins = "", want = "";
        SixNodeElement hub;
        final mods.eln.sixnode.resistor.ResistorElement[] load = new mods.eln.sixnode.resistor.ResistorElement[4];

        KitsCase(String kind, int tier, int n) {
            this.kind = kind;
            this.tier = tier;
            this.n = n;
        }

        public String id() {
            return "hub_kits_" + kind + "_" + n;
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

        public void build(TestContext c) {
            for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) c.floor(c.at(x, 0, z));
            want = "16 16" + (n > 2 ? " 16" : " 0") + (n > 3 ? " 16" : " 0");
            BlockPos p = c.at(3, 1, 3);
            var v = VoxelDeviceCases.block(c, p);
            hub = VoxelDeviceCases.put(c, v, "Hub", Direction.YN, 0, 0, 0, Direction.ZN);
            fillAndClose(c, v, hub, tier, 4, 0, n);
            closed = held(hub);
            pins = String.valueOf(v.pinTips(hub.slot).size());
            int slot = hub.slot;
            c.reload(p);
            v = c.voxelByEntity(p);
            hub = v.getElement(slot);
            reloaded = held(hub) + ", " + v.pinTips(slot).size() + " pins";
            // a hub on its face's own slot (placed before #515, or in a plain block)
            var six = c.placeSix(Wp9cCases.HUB, c.at(8, 1, 8));
            fillAndClose(c, six.sixNode, six, tier, 4, 0, n);
            sixPins = sides(six).isEmpty() ? "0" : String.valueOf(sides(six).split(" ").length);
            if (tier == VoxelDeviceCases.SIGNAL || !closed.equals(want)) return;   // (a signal cable is no power line)
            if (n == 3) {
                var bytes = new java.io.ByteArrayOutputStream();
                bytes.write(mods.eln.sixnode.hub.HubElement.clientConnectionGridToggle);
                bytes.write(0);   // (Left and Down: slots 0 and 2)
                hub.networkUnserialize(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
            }
            for (int i = 0; i < n; i++) {
                Direction d = toward(hub, i);
                VoxelDeviceCases.cableOut(c, v, p, hub, d, tier, VoxelDeviceCases.FLOOR);
                BlockPos q = p.relative(d.toEnumFacing());
                if (i == 0 || i == 2 && n == 4) c.source(Wp9aCases.SOURCE, q, i == 0 ? 50 : 40);
                else {
                    load[i] = VoxelDeviceCases.resistor(c, q, d, 48);
                    c.placeSix(Wp9aCases.GROUND, q.relative(d.toEnumFacing()));
                }
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": closing the screen leaves each slot its block of kit", closed.equals(want), closed + ", should be " + want);
            c.check(id() + ": a pin for each", pins.equals("" + n), pins + " pins");
            c.check(id() + ": and after a save and load", reloaded.equals(want + ", " + n + " pins"), reloaded);
            c.check(id() + ": a hub on its face's slot connects on each too", sixPins.equals("" + n), sixPins + " sides");
            if (tier == VoxelDeviceCases.SIGNAL) return;
            for (int i = 1; i < n; i++) {
                if (i == 2 && n == 4) continue;
                if (load[i] == null) {
                    c.check(id() + ": current out at slot " + i, false, "no cable could be laid");
                    continue;
                }
                Direction d = toward(hub, i);
                double a = Math.abs(VoxelDeviceCases.u(load[i], d) - VoxelDeviceCases.u(load[i], d.getInverse())) / load[i].nominalRs;
                double should = (i == 3 ? 40 : 50) / load[i].nominalRs;
                c.check(id() + ": current out at slot " + i, Math.abs(a - should) < 0.05 * should, a + " A, should be about " + should);
            }
        }
    }

    /** What a hub in a world already holds stays: 1.12 cable items, and a kit that a closing screen had merged from two
     *  sides (two blocks in one slot); the side that lost its kit takes a new one, and both stay. */
    static final class KeepsCase implements TestCase {
        String items = "", merged = "", refilled = "", full = "";

        public String id() {
            return "hub_keeps_its_cables";
        }

        public void build(TestContext c) {
            var a = c.placeSix(Wp9cCases.HUB, c.at(1, 1, 1));
            for (int i = 0; i < 4; i++) a.getInventory().setItem(i, Wp9aCases.lvCable());
            a.getInventory().setChanged();
            fillAndClose(c, a.sixNode, a, KitDeviceCases.LV, 4, 0, 0);
            items = held(a) + ": " + sides(a);
            BlockPos p = c.at(4, 1, 1);
            var b = c.placeSix(Wp9cCases.HUB, p);
            b.getInventory().setItem(0, KitDeviceCases.kit(KitDeviceCases.LV, null, 2));
            b.getInventory().setChanged();
            b = ((mods.eln.node.six.SixNode) c.reload(p).fresh).getElement(b.slot);
            fillAndClose(c, b.sixNode, b, KitDeviceCases.LV, 4, 0, 0);
            merged = held(b);
            fillAndClose(c, b.sixNode, b, KitDeviceCases.LV, 4, 1, 4);
            refilled = held(b);
            // a kit shift-clicked at a full hub isn't swallowed by one of its slots
            Player player = c.player();
            var menu = NodeMenus.menu(1, player, b.sixNode, b.slot);
            int at = menu.deviceSlots;
            ItemStack had = menu.slots.get(at).getItem().copy();
            menu.slots.get(at).set(KitDeviceCases.kit(KitDeviceCases.LV, null, 4));
            menu.clicked(at, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, player);
            full = held(b);
            for (int i = at; i < menu.slots.size(); i++)
                if (mods.eln.node.voxel.CableItems.voxels(menu.slots.get(i).getItem()) == 64) menu.slots.get(i).set(ItemStack.EMPTY);
            menu.slots.get(at).set(had);
        }

        public void measure(TestContext c) {
            c.check("hub: 1.12 cable items stay in every slot", items.startsWith("16 16 16 16: ") && items.split(" ").length == 8, items);
            c.check("hub: a kit already merged into one slot stays whole", merged.equals("32 0 0 0"), merged);
            c.check("hub: ... and the empty slots take new ones that stay", refilled.equals("32 16 16 16"), refilled);
            c.check("hub: a kit shift-clicked at a full hub stays with the player", full.equals("32 16 16 16"), full);
        }
    }
}
