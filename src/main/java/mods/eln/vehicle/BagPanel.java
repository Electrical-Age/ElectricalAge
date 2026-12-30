package mods.eln.vehicle;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.VanillaContainerWrapper;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jspecify.annotations.Nullable;

import java.util.function.IntSupplier;

/**
 * Server: the insides of a container item in a vehicle's trunk (anything with NeoForge's item capability: shulker boxes,
 * bundles), shown in a panel of the trunk's screen (VehicleTrunkMenu, the quad bike's). Its slots (InsideSlot) edit the
 * item itself through its handler, found again from the trunk slot on every access (never cached), so the panel goes
 * inert the moment the item leaves the slot, and two players at one trunk see one item.
 */
public final class BagPanel {
    /** At most this many of an item's slots (a shulker box's 27), 9 to a row. */
    public static final int SLOTS = 27;

    final Container trunk;
    final Player player;
    /** The trunk slot whose item is open, or -1. */
    int open = -1;

    public BagPanel(Container trunk, Player player) {
        this.trunk = trunk;
        this.player = player;
    }

    /** The panel's slots from (x, y): the open item's own here; for a client's menu a mirror the server fills, of size slots shown. */
    public static Slot[] slots(@Nullable BagPanel server, int x, int y, IntSupplier shown) {
        Slot[] out = new Slot[SLOTS];
        SimpleContainer mirror = new SimpleContainer(SLOTS);
        for (int i = 0; i < SLOTS; i++) {
            int sx = x + (i % 9) * 18, sy = y + (i / 9) * 18;
            final int idx = i;
            out[i] = server != null ? new InsideSlot(server, i, sx, sy) : new Slot(mirror, i, sx, sy) {
                @Override
                public boolean isActive() {
                    return idx < shown.getAsInt();
                }
            };
        }
        return out;
    }

    /** Whether an item shows its insides here (server): it has NeoForge's item capability with at least one slot. */
    public static boolean opens(ItemStack s) {
        if (s.getCount() != 1) return false;
        var h = ItemAccess.forStack(s.copy()).getCapability(Capabilities.Item.ITEM);
        return h != null && h.size() > 0;
    }

    public int open() {
        return open;
    }

    /** Open trunk slot k's item (-1: none); one with nothing to show leaves the panel closed. */
    public void open(int k) {
        open = handler(k) == null ? -1 : k;
    }

    /** The open item's handler, through the trunk slot (its edits replace the slot's stack); null if none. */
    @Nullable ResourceHandler<ItemResource> handler() {
        return handler(open);
    }

    /** Trunk slot k's item's handler, if it has slots; null if none (a bag with no storage yet has none). */
    @Nullable ResourceHandler<ItemResource> handler(int k) {
        if (k < 0 || k >= trunk.getContainerSize() || trunk.getItem(k).getCount() != 1) return null;   // (one item, not a stack)
        var h = ItemAccess.forHandlerIndexStrict(VanillaContainerWrapper.of(trunk), k).getCapability(Capabilities.Item.ITEM);
        return h != null && h.size() > 0 ? h : null;
    }

    public boolean has(int k) {
        return handler(k) != null;
    }

    /** How many of the panel's slots the open item uses. */
    public int size() {
        var h = handler();
        return h == null ? 0 : Math.min(SLOTS, h.size());
    }

    /** Each tick for a trunk slot that may hold a bag: one whose storage is made on first opening gets it now, so it opens. */
    public void prepare(int k) {
        BagStorage.prepare(trunk, k);
    }

    /** Put as much of s as it takes into the open item (shift-click); how many went in. */
    public int insert(ItemStack s) {
        var h = handler();
        if (h == null || !InsideSlot.fits(s)) return 0;
        try (var tx = Transaction.openRoot()) {
            int moved = h.insert(ItemResource.of(s), s.getCount(), tx);
            tx.commit();
            return moved;
        }
    }

    /** What the panel couldn't take after all (a race, a handler that changed its mind): back to the player, never lost. */
    public void giveBack(ItemStack s) {
        if (!s.isEmpty()) player.getInventory().placeItemBackInInventory(s, net.minecraft.util.Prediction.SERVER_ONLY);
    }

    /** Shift-click on a panel slot: out of the item first, then place finds it a home; what it leaves goes back in (or to the player). */
    public void takeOut(InsideSlot in, java.util.function.Consumer<ItemStack> place) {
        ItemStack t = in.remove(in.getItem().getCount());
        place.accept(t);
        if (!t.isEmpty()) giveBack(in.insert(t));
    }
}
