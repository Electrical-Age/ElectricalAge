package mods.eln.quadbike;

import mods.eln.item.belt.BatteryBeltItem;
import mods.eln.registry.ElnRegistry;
import mods.eln.vehicle.BagPanel;
import mods.eln.vehicle.FuelTank;
import mods.eln.vehicle.InsideSlot;
import mods.eln.vehicle.RiddenVehicle;
import mods.eln.vehicle.VehicleTrunkMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import org.jspecify.annotations.Nullable;

/**
 * The quad bike's screen: on the left the fuel slot, the charger and the modules, in the middle the cargo over the
 * player's inventory, on the right one tab at a time: the crafting table, if that module is installed, or the insides of a
 * bag in the cargo (BagPanel). The crafting grid is this menu's, not the bike's: closing it gives back what lies in it.
 * What else the screen shows it reads off the bike (its entity data).
 */
public class QuadBikeMenu extends AbstractContainerMenu {
    /** Slot indices: the cargo and the inventory next to each other, for JEI's recipe transfer. */
    public static final int RESULT = 0, GRID = 1, GRID_END = GRID + 9, CARGO = GRID_END, CARGO_END = CARGO + QuadBike.CARGO_SLOTS,
        INV_END = CARGO_END + 36, FUEL = INV_END, CHARGER = FUEL + 1, MODULES = CHARGER + QuadBike.CHARGER_SLOTS, BAG = MODULES + QuadBike.MODULE_SLOTS;
    /** Where the slots are, from the middle panel's corner. */
    public static final int LEFT_W = 112, GAP = 4, LEFT_X = -LEFT_W - GAP, RIGHT_X = 176 + GAP, CARGO_Y = 18, INV_Y = 85,
        FUEL_X = LEFT_X + 9, FUEL_Y = 31, UNITS_X = LEFT_X + 20, CHARGER_Y = 85, MODULES_Y = 121, GRID_X = RIGHT_X + 30, TAB_Y = 26;
    /** Menu buttons of its own: the crafting tab, and from BUTTON_BAG a bag in that cargo slot (the bike's own from VehicleTrunkMenu.FIRST_ACTION). */
    public static final int BUTTON_CRAFTING = 1, BUTTON_BAG = 100;
    /** How many bags get a tab (with the crafting table's, the panel's width). */
    public static final int BAG_TABS = 8;

    /** The bike; null only on a client that doesn't know it (yet). */
    public final @Nullable QuadBike bike;
    final Player player;
    /** Server: the open bag. */
    final @Nullable BagPanel bag;
    final TransientCraftingContainer grid = new TransientCraftingContainer(this, 3, 3);
    final ResultContainer result = new ResultContainer();
    /** Is the crafting tab open (server)? */
    boolean crafting = true;
    /** The open tab (0 none, 1 crafting, 2 on: the bag in that cargo slot), how many slots the open bag has, and which cargo slots hold a bag (two words: a word syncs as 16 bits). */
    final ContainerData data;

    /** Client side (MenuType factory). */
    public QuadBikeMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        this(id, inv, inv.player.level().getEntity(buf.readVarInt()) instanceof QuadBike b ? b : null, new SimpleContainer(QuadBike.SLOTS), false);
    }

    public QuadBikeMenu(int id, Inventory inv, QuadBike bike) {
        this(id, inv, bike, bike.trunk, true);
    }

    QuadBikeMenu(int id, Inventory inv, @Nullable QuadBike bike, Container trunk, boolean server) {
        super(ElnRegistry.QUAD_BIKE_MENU.get(), id);
        this.bike = bike;
        player = inv.player;
        bag = server ? new BagPanel(trunk, player) : null;
        data = !server ? new SimpleContainerData(4) : new ContainerData() {
            @Override
            public int get(int i) {
                return switch (i) {
                    case 0 -> (crafting || bag.size() == 0) && craftingInstalled() ? 1 : bag.size() > 0 ? 2 + bag.open() - QuadBike.CARGO : 0;
                    case 1 -> bag.size();
                    default -> {
                        int mask = 0;
                        for (int b = 0; b < 14 && (i - 2) * 14 + b < QuadBike.CARGO_SLOTS; b++) if (bag.has(QuadBike.CARGO + (i - 2) * 14 + b)) mask |= 1 << b;
                        yield mask;
                    }
                };
            }

            @Override
            public void set(int i, int v) {
            }

            @Override
            public int getCount() {
                return 4;
            }
        };
        addSlot(new ResultSlot(player, grid, result, 0, GRID_X + 94, TAB_Y + 18) {
            @Override
            public boolean isActive() {
                return craftingOpen();
            }
        });
        for (int i = 0; i < 9; i++) addSlot(new Slot(grid, i, GRID_X + i % 3 * 18, TAB_Y + i / 3 * 18) {
            @Override
            public boolean mayPlace(ItemStack s) {
                return craftingInstalled();
            }

            @Override
            public boolean isActive() {
                return craftingOpen();
            }
        });
        for (int i = 0; i < QuadBike.CARGO_SLOTS; i++) addSlot(new Slot(trunk, QuadBike.CARGO + i, 8 + i % 9 * 18, CARGO_Y + i / 9 * 18));
        for (int i = 0; i < 27; i++) addSlot(new Slot(inv, 9 + i, 8 + i % 9 * 18, INV_Y + i / 9 * 18));
        for (int c = 0; c < 9; c++) addSlot(new Slot(inv, c, 8 + c * 18, INV_Y + 58));
        addSlot(new UnitSlot(trunk, RiddenVehicle.POWER_SLOT, FUEL_X, FUEL_Y) {
            @Override
            public boolean mayPlace(ItemStack s) {
                return bike != null && bike.accepts(s);
            }
        });
        for (int i = 0; i < QuadBike.CHARGER_SLOTS; i++) addSlot(new UnitSlot(trunk, QuadBike.CHARGER + i, UNITS_X + i * 18, CHARGER_Y));
        for (int i = 0; i < QuadBike.MODULE_SLOTS; i++) addSlot(new UnitSlot(trunk, QuadBike.MODULES + i, UNITS_X + i * 18, MODULES_Y));
        for (Slot s : BagPanel.slots(bag, RIGHT_X + 8, TAB_Y, () -> openBag() < 0 ? 0 : bagSize())) addSlot(s);
        addDataSlots(data);
    }

    /** One of the bike's working slots: one item, of the kind the slot is for. */
    static class UnitSlot extends Slot {
        UnitSlot(Container c, int slot, int x, int y) {
            super(c, slot, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack s) {
            return QuadBike.fits(getContainerSlot(), s);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    // ---------------------------------------------------------------- tabs

    public boolean craftingInstalled() {
        return bike != null && bike.has(VehicleModule.Place.CRAFTING);
    }

    public boolean craftingOpen() {
        return data.get(0) == 1;
    }

    /** The cargo slot (0-26) whose bag is open, or -1. */
    public int openBag() {
        return data.get(0) - 2 < 0 ? -1 : data.get(0) - 2;
    }

    public int bagSize() {
        return data.get(1);
    }

    /** The cargo slots (0-26) holding a bag that get a tab: the first BAG_TABS. */
    public java.util.List<Integer> bags() {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (int i = 0; i < QuadBike.CARGO_SLOTS && out.size() < BAG_TABS; i++) if ((data.get(2 + i / 14) & 1 << i % 14) != 0) out.add(i);
        return out;
    }

    @Override
    public boolean clickMenuButton(Player p, int id) {
        if (bag == null) return id == BUTTON_CRAFTING || id >= VehicleTrunkMenu.FIRST_ACTION;
        if (id == BUTTON_CRAFTING) {
            crafting = craftingInstalled();
            return crafting;
        }
        if (id >= BUTTON_BAG && id < BUTTON_BAG + QuadBike.CARGO_SLOTS) {
            bag.open(QuadBike.CARGO + id - BUTTON_BAG);
            crafting = bag.open() < 0;
            return true;
        }
        return bike != null && bike.action(p, id);
    }

    /** Server, each tick: bags whose storage is made on first opening get it; a crafting table taken off gives back what lay on it. */
    @Override
    public void broadcastChanges() {
        if (bag != null) {
            for (int k = QuadBike.CARGO; k < QuadBike.CHARGER; k++) bag.prepare(k);
            if (!craftingInstalled() && !grid.isEmpty()) {
                clearContainer(player, grid);
                slotsChanged(grid);
            }
            if (bag.open() >= 0 && bag.size() == 0) {   // (gone: another put in its place later doesn't open by itself)
                bag.open(-1);
                crafting = true;
            }
        }
        super.broadcastChanges();
    }

    // ---------------------------------------------------------------- crafting

    @Override
    public void slotsChanged(Container c) {
        if (c != grid || !(player.level() instanceof ServerLevel level)) return;
        var input = grid.asCraftInput();
        ItemStack out = ItemStack.EMPTY;
        var found = level.getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        if (found.isPresent() && (!(player instanceof ServerPlayer sp) || result.setRecipeUsed(sp, found.get()))) {
            ItemStack made = found.get().value().assemble(input);
            if (made.isItemEnabled(level.enabledFeatures())) out = made;
        }
        result.setItem(0, out);
    }

    /** (As a crafting table: double-clicking gathers no crafted results; nor anything from a closed tab.) */
    @Override
    public boolean canTakeItemForPickAll(ItemStack carried, Slot target) {
        return target.container != result && (target.container != grid || craftingOpen()) && (target.index < BAG || openBag() >= 0) && super.canTakeItemForPickAll(carried, target);
    }

    @Override
    public void removed(Player p) {
        super.removed(p);
        if (bag != null) clearContainer(p, grid);
    }

    @Override
    public boolean stillValid(Player p) {
        return bike == null || bike.isAlive() && p.distanceToSqr(bike) < 64;
    }

    // ---------------------------------------------------------------- shift-click

    /**
     * From the inventory: fuel to the fuel slot, a module to its place, something that isn't fully charged to the charger,
     * the rest into the open bag, else the cargo. From anywhere else: to the inventory, then the cargo.
     */
    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        if (slot instanceof InsideSlot in) {
            bag.takeOut(in, t -> stow(t, true));
            return ItemStack.EMPTY;
        }
        if (index >= BAG) return ItemStack.EMPTY;   // (the client's mirror: the server decides)
        ItemStack s = slot.getItem(), was = s.copy();
        if (index == RESULT) {
            s.getItem().onCraftedBy(s, p);
            if (!stow(s, true)) return ItemStack.EMPTY;
            slot.onQuickCraft(s, was);
        } else if (index >= CARGO_END && index < INV_END) {
            if (!unit(s)) {
                int moved = bag == null || craftingOpen() ? 0 : bag.insert(s);
                if (moved > 0) s.shrink(moved);
                else if (!moveItemStackTo(s, CARGO, CARGO_END, false)) return ItemStack.EMPTY;
            }
        } else if (!moveItemStackTo(s, CARGO_END, INV_END, true) && (index >= CARGO && index < CARGO_END || !moveItemStackTo(s, CARGO, CARGO_END, false))) {
            return ItemStack.EMPTY;
        }
        if (s.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        if (s.getCount() == was.getCount()) return ItemStack.EMPTY;
        slot.onTake(p, s);
        if (index == RESULT) p.drop(s, false, net.minecraft.util.Prediction.PREDICTED);
        return was;
    }

    /** Into the inventory, then the cargo; whether any of it went. */
    private boolean stow(ItemStack s, boolean fromEnd) {
        boolean a = moveItemStackTo(s, CARGO_END, INV_END, fromEnd);
        return !s.isEmpty() && moveItemStackTo(s, CARGO, CARGO_END, false) || a;
    }

    /** Into the bike's slot for this kind of item, if there's one free. */
    private boolean unit(ItemStack s) {
        if (bike == null) return false;
        if (bike.accepts(s)) {
            // (the last bucket's empty, or a tank with nothing left to pour, is in the way: the next one takes its place; the server
            // looks into the tank, a client has no species to read it by)
            Slot fuel = slots.get(FUEL);
            if (fuel.hasItem() && !FuelTank.accepts(fuel.getItem()) && (bag == null ? !bike.accepts(fuel.getItem()) : FuelTank.pourable(fuel.getItem()).isEmpty())) {
                moveItemStackTo(fuel.getItem(), CARGO_END, INV_END, true);
                fuel.setChanged();
            }
            return moveItemStackTo(s, FUEL, FUEL + 1, false);
        }
        if (VehicleModule.of(s) != null) return moveItemStackTo(s, MODULES, BAG, false);
        var b = BatteryBeltItem.battery(s);
        return b != null && b.getEnergy(s) < b.getEnergyMax(s) && moveItemStackTo(s, CHARGER, MODULES, false);
    }
}
