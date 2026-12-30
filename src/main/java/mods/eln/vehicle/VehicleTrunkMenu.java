package mods.eln.vehicle;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * A ridden vehicle's trunk (the bike's first, Baughn 2026-10-28): the power slot (a battery, fuel), three slots for
 * anything, over the player's inventory; and, for a container item in one of the three, a panel of its insides beside the
 * trunk (BagPanel), opened by that slot's tab (menu buttons 1-3). Menu data: the power slot's gauge (per
 * mille), the open tab (0 none), and the open item's slot count.
 */
public class VehicleTrunkMenu extends AbstractContainerMenu {
    public static final int BATTERY_X = 26, ITEMS_X = 80, SLOT_Y = 20, INV_Y = 51;
    /** The panel: at most this many of an item's slots (a shulker box's 27), 9 to a row, right of the trunk. */
    public static final int PANEL = BagPanel.SLOTS, PANEL_X = 188, PANEL_Y = 14;   // (its window's top level with the trunk's: Baughn)
    /** Menu buttons from here on are the vehicle's own (RiddenVehicle.menuAction); 1-3 are the trunk's tabs. */
    public static final int FIRST_ACTION = 10;
    /** Slot index ranges: the trunk, the player's inventory, the panel. */
    public static final int INV_START = RiddenVehicle.TRUNK_SLOTS, INV_END = INV_START + 36, PANEL_START = INV_END, PANEL_END = PANEL_START + PANEL;
    final Container trunk;
    final ContainerData data;
    /** Server: the vehicle; client: null. */
    final RiddenVehicle vehicle;
    final Player player;
    /** Server: the open bag (a tab's: trunk slot 1-3); client: null. */
    final @Nullable BagPanel bag;

    /** Client side (MenuType factory). */
    public VehicleTrunkMenu(int id, Inventory inv) {
        this(id, inv, null, new SimpleContainer(RiddenVehicle.TRUNK_SLOTS), new SimpleContainerData(4 + RiddenVehicle.PANEL_WORDS));
    }

    public VehicleTrunkMenu(int id, Inventory inv, RiddenVehicle vehicle) {
        this(id, inv, vehicle, vehicle.trunk, null);
    }

    VehicleTrunkMenu(int id, Inventory inv, RiddenVehicle vehicle, Container trunk, @Nullable ContainerData clientData) {
        super(mods.eln.registry.ElnRegistry.VEHICLE_TRUNK_MENU.get(), id);
        this.vehicle = vehicle;
        this.trunk = trunk;
        this.player = inv.player;
        this.bag = vehicle == null ? null : new BagPanel(trunk, player);
        this.data = clientData != null ? clientData : new ContainerData() {
            public int get(int i) {
                return switch (i) {
                    case 0 -> Math.round(vehicle.gauge() * 1000);
                    case 1 -> bag.size() == 0 ? 0 : bag.open();
                    case 2 -> bag.size();
                    case 4, 5 -> vehicle.panel(i - 4);
                    default -> {   // which trunk slots get a tab: the server's handlers, as the contents may live server-side
                        int mask = 0;
                        for (int k = 1; k < RiddenVehicle.TRUNK_SLOTS; k++) if (bag.has(k)) mask |= 1 << k;
                        yield mask;
                    }
                };
            }

            public void set(int i, int v) {
            }

            public int getCount() {
                return 4 + RiddenVehicle.PANEL_WORDS;
            }
        };
        addSlot(new Slot(trunk, RiddenVehicle.POWER_SLOT, BATTERY_X, SLOT_Y) {
            @Override
            public boolean mayPlace(ItemStack s) {
                return acceptsPower(s);
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        });
        for (int k = 1; k < RiddenVehicle.TRUNK_SLOTS; k++) addSlot(new Slot(trunk, k, ITEMS_X + (k - 1) * 18, SLOT_Y));
        for (int r = 0; r < 3; r++)
            for (int c = 0; c < 9; c++) addSlot(new Slot(inv, 9 + r * 9 + c, 8 + c * 18, INV_Y + r * 18));
        for (int c = 0; c < 9; c++) addSlot(new Slot(inv, c, 8 + c * 18, INV_Y + 58));
        for (Slot slot : BagPanel.slots(bag, PANEL_X, PANEL_Y, () -> data.get(1) != 0 ? data.get(2) : 0)) addSlot(slot);
        addDataSlots(data);
    }

    /**
     * What the client predicts the power slot takes: any vehicle's power items (it doesn't know which vehicle this is;
     * the server, which does, decides).
     */
    static final java.util.List<java.util.function.Predicate<ItemStack>> POWER_ITEMS = java.util.List.of(mods.eln.bike.ElectricBike::acceptsBattery,
        FuelTank::accepts);

    /** Whether the power slot takes s: the vehicle's rule on the server, any vehicle's on the client. */
    boolean acceptsPower(ItemStack s) {
        if (vehicle != null) return vehicle.accepts(s);
        for (var p : POWER_ITEMS) if (p.test(s)) return true;
        return false;
    }

    /** The power slot's gauge (a battery's charge, a tank's fill), 0..1, as the server last sent it. */
    public float gauge() {
        return data.get(0) / 1000f;
    }

    /** The open tab (trunk slot 1-3, 0 none) and how many of the panel's slots it uses, as the server last sent them. */
    public int openTab() {
        return data.get(1);
    }

    /** The vehicle's own word i (RiddenVehicle.panel); 0 in word 0: no controls. */
    public int vehiclePanel(int i) {
        return data.get(4 + i);
    }

    public int panelSize() {
        return data.get(2);
    }

    /** Whether trunk slot k gets a tab: the server found a handler with slots for its item (client: from menu data). */
    public boolean hasTab(int k) {
        return (data.get(3) & 1 << k) != 0;
    }

    /** Server, each tick: bags whose storage is made on first opening (Sophisticated Backpacks) get it now, so they open. */
    @Override
    public void broadcastChanges() {
        if (bag != null) for (int k = 1; k < RiddenVehicle.TRUNK_SLOTS; k++) bag.prepare(k);
        super.broadcastChanges();
    }

    /** A tab clicked (1-3): open that slot's item, or close it if it's open. */
    @Override
    public boolean clickMenuButton(Player p, int id) {
        if (id >= FIRST_ACTION) return vehicle != null && vehicle.menuAction(p, id);
        if (id < 1 || id >= RiddenVehicle.TRUNK_SLOTS) return false;
        if (bag != null) bag.open(bag.open() == id ? -1 : id);
        return true;
    }

    @Override
    public boolean stillValid(Player p) {
        return vehicle == null || vehicle.isAlive() && p.distanceToSqr(vehicle) < 64;
    }

    /**
     * Shift-click: out of the trunk or the panel into the inventory; from the inventory into the open panel if it takes
     * it, else a battery to the battery slot and anything else to the trunk.
     */
    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        if (slot instanceof InsideSlot in) {
            in.panel.takeOut(in, t -> moveItemStackTo(t, INV_START, INV_END, true));
            return ItemStack.EMPTY;
        }
        if (index >= PANEL_START) return ItemStack.EMPTY;   // (the client's mirror: the server decides)
        ItemStack s = slot.getItem(), was = s.copy();
        int n = RiddenVehicle.TRUNK_SLOTS;
        if (index < n) {
            if (!moveItemStackTo(s, INV_START, INV_END, true)) return ItemStack.EMPTY;
        } else {
            int moved = bag == null ? 0 : bag.insert(s);
            if (moved > 0) {
                s.shrink(moved);
                slot.setChanged();
                return ItemStack.EMPTY;
            }
            if (acceptsPower(s) && !slots.get(0).hasItem()) {
                if (!moveItemStackTo(s, 0, 1, false)) return ItemStack.EMPTY;
            } else if (!moveItemStackTo(s, 1, n, false)) {
                return ItemStack.EMPTY;
            }
        }
        if (s.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return was;
    }
}
