package mods.eln.node.voxel;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * A kit: a length of cable or track (Baughn: a kit holds 1024 voxels, 64 blocks, of any tier) or pipe stock (PipeKitItem:
 * its own capacity, capacityOf), kept in the item's custom
 * data ("kitLen"), not as damage: other mods repair damaged items (an Occultism blacksmith familiar filled kits for free,
 * a player's report via Baughn). Kits from before keep their damage until they next change: length = MAX - damage.
 * The bar shows how full it is. Pipe kits and cable kits merge, split and top each other up alike (KitRecipes, onPickup).
 */
public interface KitItem extends Pourable {
    int MAX = 1024;
    /** A kit's length counts voxels: this many to a block. */
    int VOXELS_PER_BLOCK = 16;

    /** A kit of this item holding len voxels (empty if none). */
    ItemStack make(int len);

    /** A kit like this one (a cable kit: of its spec) holding len voxels. */
    default ItemStack make(ItemStack like, int len) {
        return make(len);
    }

    @Override
    default int held(ItemStack s) {
        return length(s);
    }

    @Override
    default int capacity() {
        return MAX;
    }

    @Override
    default void setHeld(ItemStack s, int n) {
        setLength(s, n);
    }

    @Override
    default boolean sameKind(ItemStack a, ItemStack b) {
        return same(a, b);
    }

    /** One kind of kit: the same item, and a cable kit the same spec (so they merge and top each other up). */
    static boolean same(ItemStack a, ItemStack b) {
        return a.getItem() == b.getItem() && java.util.Objects.equals(CableKitItem.specOf(a), CableKitItem.specOf(b));
    }

    String LEN_KEY = "kitLen";

    public static int lengthForTests(ItemStack s) {
        return length(s);
    }

    /** What one kit of this stack's item holds at most (MAX; a pipe kit its stock: PipeKitItem.CAPACITY). */
    static int capacityOf(ItemStack s) {
        return s.getItem() instanceof KitItem k ? k.capacity() : MAX;
    }

    static int length(ItemStack s) {
        if (!(s.getItem() instanceof KitItem)) return 0;
        int cap = capacityOf(s);
        var t = mods.eln.generic.ItemNbt.get(s);
        // (a pipe kit from before stock: its length in its own pipe's voxels, PipeKitItem.oldStock)
        if (t != null && t.contains(LEN_KEY)) return Math.max(0, Math.min(cap, PipeKitItem.oldStock(s, t, t.getIntOr(LEN_KEY, MAX))));
        Integer damage = s.get(net.minecraft.core.component.DataComponents.DAMAGE);   // (a kit from before: its damage)
        int len = damage == null ? MAX : Math.max(0, MAX - damage);
        return Math.max(0, Math.min(cap, PipeKitItem.oldStock(s, null, len)));
    }

    static void setLength(ItemStack s, int len) {
        int v = Math.max(0, Math.min(capacityOf(s), len));
        boolean pipe = s.getItem() instanceof PipeKitItem;
        mods.eln.generic.ItemNbt.edit(s, t -> {
            t.putInt(LEN_KEY, v);
            if (pipe) t.putBoolean(PipeKitItem.STOCK_KEY, true);
        });
        s.remove(net.minecraft.core.component.DataComponents.DAMAGE);
    }

    /** A kit's name with its length: "Copper Cable Kit (7.5 blocks)" (cable and track kits; a pipe kit adds what it lays). */
    static Component nameWithLength(String descriptionId, ItemStack s) {
        return nameWithLength(descriptionId, length(s), "");
    }

    /** A kit's name with voxels as blocks and what follows them: "Alloy Pipe Kit (2 blocks of 1.5 alloy)". */
    static Component nameWithLength(String descriptionId, int voxels, String after) {
        return Component.translatable(descriptionId).append(" (" + blocksText(voxels) + after + ")");
    }

    /** Voxels as blocks: "1 block", "7.5 blocks", "2.25 blocks". Every kit length a player reads goes through
     *  blocksNumber (this, blocksShort, the messages), so the same length reads the same everywhere.
     *  Messages take blocksText whole ("Laid %1$ of %2$"), so one block reads "1 block" there too. */
    public static String blocksText(int v) {
        return v == VOXELS_PER_BLOCK ? mods.eln.i18n.I18N.tr("1 block") : mods.eln.i18n.I18N.tr("%1$ blocks", blocksNumber(v));
    }

    /** A whole number of blocks for a message: "1 block", "12 blocks" (the integer twin of blocksText). */
    public static String blockCount(int n) {
        return n == 1 ? mods.eln.i18n.I18N.tr("1 block") : mods.eln.i18n.I18N.tr("%1$ blocks", n);
    }

    /** Voxels as a number of blocks: whole and half blocks exactly, else to two places ("1", "7.5", "2.25"; 1 voxel "0.06"). */
    static String blocksNumber(int v) {
        double blocks = v / (double) VOXELS_PER_BLOCK;
        return v % VOXELS_PER_BLOCK == 0 ? String.valueOf(v / VOXELS_PER_BLOCK)
            : String.format(java.util.Locale.ROOT, v % (VOXELS_PER_BLOCK / 2) == 0 ? "%.1f" : "%.2f", blocks);
    }

    /** The short form for the HUD and the radial: "2.25 bl". */
    static String blocksShort(int v) {
        return blocksNumber(v) + " " + mods.eln.i18n.I18N.tr("bl");
    }

    /** The bar: how full the kit is. */
    static int barWidth(ItemStack s) {
        return Math.round(13f * length(s) / capacityOf(s));
    }

    static int barColor(ItemStack s) {
        return net.minecraft.util.Mth.hsvToRgb(Math.max(0f, (float) length(s) / capacityOf(s)) / 3f, 1f, 1f);
    }

    /** May from pour into `into` at all: two single kits of one kind. */
    private static boolean pours(ItemStack from, ItemStack into) {
        return from != into && !from.isEmpty() && !into.isEmpty() && from.getCount() == 1 && into.getCount() == 1 && Pourable.same(from, into);
    }

    /** Would {@link #pour} move all of from into `into`? */
    public static boolean poursWhole(ItemStack from, ItemStack into) {
        return pours(from, into) && Pourable.room(into) >= Pourable.amount(from);
    }

    /**
     * Pour a kit into another of its kind, as much as fits (both changed in place; a kit poured out is left with
     * count 0). The voxels moved. Every place kits meet merges them through this (Baughn 2026-11-28: kits merge in all
     * circumstances; to split one for another player, throw the crafted kit).
     */
    static int pour(ItemStack from, ItemStack into) {
        if (!pours(from, into)) return 0;
        Pourable p = (Pourable) from.getItem();
        int n = Math.min(p.held(from), p.capacity() - p.held(into));
        if (n <= 0) return 0;
        p.setHeld(into, p.held(into) + n);
        p.setHeld(from, p.held(from) - n);
        if (p.held(from) <= 0) from.setCount(0);
        return n;
    }

    /**
     * Merge the kits of a container that owns its stacks (a player's inventory, the Toolbag's slots): each kit pours
     * into the kits of its kind before it, the one in slot `first` (the hand's; -1: none) before all. True if any moved.
     */
    public static boolean tidy(net.minecraft.world.Container c, int size, int first) {
        int[] order = new int[size];
        int n = 0;
        if (first >= 0 && first < size) order[n++] = first;
        for (int i = 0; i < size; i++) if (i != first) order[n++] = i;
        boolean moved = false;
        for (int a = 0; a < n; a++) {
            ItemStack into = c.getItem(order[a]);
            if (!(into.getItem() instanceof Pourable) || into.getCount() != 1) continue;
            for (int b = a + 1; b < n && Pourable.room(into) > 0; b++) {
                ItemStack from = c.getItem(order[b]);
                if (pour(from, into) <= 0) continue;
                moved = true;
                if (from.isEmpty()) c.setItem(order[b], ItemStack.EMPTY);
            }
        }
        if (moved) c.setChanged();
        return moved;
    }

    /** A player's kits merge once a second (server): however they reached the inventory. The held kit takes the others. */
    static void tick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post e) {
        var p = e.getEntity();
        if (p.level().isClientSide() || (p.tickCount + p.getId()) % 20 != 0) return;
        var inv = p.getInventory();
        // (the old large alloy pipe kit: an alloy kit set to XL light, so it merges with the alloy kits; Baughn 2026-12-05)
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.getItem() instanceof PipeKitItem k && k.tier >= 2) inv.setItem(i, PipeKitItem.convert(s));
        }
        tidy(inv, inv.getContainerSize(), inv.getSelectedItem().getItem() instanceof Pourable ? inv.getSelectedSlot() : -1);
    }

    /** Other mods' slots over real storage that isn't a Container (by class name: no dependency). The kits in them merge
     *  when their menu closes; their filter and ghost slots, the same classes' siblings, are not listed. */
    java.util.Set<String> STORAGE_SLOTS = java.util.Set.of("net.p3pp3rf1y.sophisticatedcore.common.gui.StorageInventorySlot");

    /**
     * The slot's container holds this very stack: plain storage, where a set stays (a chest, an inventory; not a
     * result, ghost or handler slot, which answer with copies or with nothing behind them). Not a crafting grid: a kit
     * grown in place there leaves the result shown as it was, and taking a result no recipe gives any more hands the
     * grid's stacks back doubled (ResultSlot.onTake's fallback; a kit one block short beside 64 cables, topped up in
     * the grid, gave 126 cables).
     */
    static boolean owned(net.minecraft.world.inventory.Slot slot) {
        ItemStack s = slot.getItem();
        int k = slot.getContainerSlot();
        return !(slot.container instanceof net.minecraft.world.inventory.CraftingContainer) && !s.isEmpty() && k >= 0 && k < slot.container.getContainerSize() && slot.container.getItem(k) == s && slot.getItem() == s;
    }

    /** A device's slot for one block of cable (a Hub's four sides): the kit piece in it is that side's cable, not kits
     *  stored, so nothing merges it with the next slot's or tops it up by itself (#872). */
    private static boolean piece(net.minecraft.world.inventory.Slot slot) {
        return slot instanceof mods.eln.gui.ElnSlot s && mods.eln.gui.SlotSpec.CABLE_PIECE.equals(s.spec.kind());
    }

    static boolean storage(net.minecraft.world.inventory.Slot slot) {
        for (Class<?> c = slot.getClass(); c != null; c = c.getSuperclass()) if (STORAGE_SLOTS.contains(c.getName())) return true;
        return false;
    }

    /**
     * Shift-click (AbstractContainerMenu.moveItemStackTo, KitMoveMixin): a kit that fits whole into the kits of its
     * kind among the target slots goes into them (true: all of it went). All or nothing: a caller that is told "not
     * moved" doesn't finish its take, so a part poured out of a crafting result would be a free one. Only into slots
     * whose container owns the stack ({@link #owned}), and not into a device's cable slot ({@link #piece}).
     */
    static boolean pourIntoSlots(ItemStack kit, java.util.List<net.minecraft.world.inventory.Slot> slots, int start, int end, boolean reverse) {
        if (!(kit.getItem() instanceof Pourable) || kit.getCount() != 1 || start < 0 || end > slots.size()) return false;
        int room = 0;
        for (int i = start; i < end; i++) {
            var slot = slots.get(i);
            ItemStack o = slot.getItem();
            if (o != kit && o.getCount() == 1 && Pourable.same(o, kit) && owned(slot) && !piece(slot) && slot.mayPlace(kit)) room += Pourable.room(o);
        }
        if (room < Pourable.amount(kit)) return false;
        for (int k = 0; k < end - start && !kit.isEmpty(); k++) {
            var slot = slots.get(reverse ? end - 1 - k : start + k);
            ItemStack o = slot.getItem();
            if (o == kit || o.getCount() != 1 || !Pourable.same(o, kit) || !owned(slot) || piece(slot) || !slot.mayPlace(kit)) continue;
            if (pour(kit, o) > 0) slot.setChanged();
        }
        return kit.isEmpty();
    }

    /** {@link #pourIntoSlots} for a menu's slots (KitMoveMixin). */
    public static boolean pourIntoSlotsOf(net.minecraft.world.inventory.AbstractContainerMenu menu, ItemStack kit, int start, int end, boolean reverse) {
        return pourIntoSlots(kit, menu.slots, start, end, reverse);
    }

    /**
     * A container closing (server): the kits in its own slots (a chest's, a backpack's; not the player's inventory,
     * which {@link #tick} keeps) merge. Only between slots of real storage: the container owns the stack
     * ({@link #owned}), or the slot's class is a known storage slot ({@link #STORAGE_SLOTS}), where each set is read
     * back and undone if it didn't hold. Not a device's cable slots ({@link #piece}).
     */
    static void onClose(net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Close e) {
        var p = e.getEntity();
        if (p.level().isClientSide() || p.isSpectator()) return;
        closing(p, e.getContainer().slots);
    }

    /** {@link #onClose}'s work (tests). */
    public static void closing(net.minecraft.world.entity.player.Player p, java.util.List<net.minecraft.world.inventory.Slot> slots) {
        for (int a = 0; a < slots.size(); a++) {
            var sa = slots.get(a);
            if (sa.container == p.getInventory() || piece(sa) || !(sa.getItem().getItem() instanceof Pourable)) continue;
            for (int b = a + 1; b < slots.size(); b++) {
                var sb = slots.get(b);
                ItemStack into = sa.getItem(), from = sb.getItem();
                if (sb.container == p.getInventory() || piece(sb) || from == into || into.getCount() != 1 || !(from.getItem() instanceof Pourable) || !Pourable.same(from, into)
                    || !sa.mayPlace(into) || !sb.mayPlace(from) || !sa.mayPickup(p) || !sb.mayPickup(p)) continue;
                if (owned(sa) && owned(sb)) {
                    if (pour(from, into) <= 0) continue;
                    if (from.isEmpty()) sb.set(ItemStack.EMPTY);
                    sa.setChanged();
                    sb.setChanged();
                    continue;
                }
                if (!storage(sa) || !storage(sb)) continue;
                ItemStack was = into.copy(), grown = into.copy(), rest = from.copy();
                if (pour(rest, grown) <= 0) continue;
                // (the giving slot first: if it doesn't take the set, nothing has been added anywhere)
                ItemStack gave = from.copy();
                sb.set(rest.isEmpty() ? ItemStack.EMPTY : rest);
                if (rest.isEmpty() ? !sb.getItem().isEmpty() : Pourable.amount(sb.getItem()) != Pourable.amount(rest)) {
                    sb.set(gave);
                    return;
                }
                sa.set(grown);
                if (sa.getItem().getCount() != 1 || Pourable.amount(sa.getItem()) != Pourable.amount(grown)) {
                    sa.set(was);
                    sb.set(gave);
                    return;
                }
            }
        }
    }

    /** A kit clicked onto a kit of its kind (either way round) pours into it (in a chest: the gesture one tries first). */
    static boolean clickedKit(ItemStack carried, ItemStack inSlot, net.minecraft.world.inventory.Slot slot, net.minecraft.world.inventory.ClickAction action,
                              net.minecraft.world.entity.player.Player player) {
        if (action != net.minecraft.world.inventory.ClickAction.PRIMARY || !slot.allowModification(player) || !owned(slot)) return false;
        if (pour(carried, inSlot) <= 0) return false;
        slot.setChanged();
        player.playSound(net.minecraft.sounds.SoundEvents.BUNDLE_INSERT, 0.8f, 0.8f + player.level().getRandom().nextFloat() * 0.4f);
        return true;
    }

    /**
     * Picking up a kit tops up the player's other kits of the same item first (a kit is a one-item stack holding up to
     * its capacity). What's left is picked up as usual.
     */
    static void onPickup(net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent.Pre e) {
        var ent = e.getItemEntity();
        ItemStack s = ent.getItem();
        if (!(s.getItem() instanceof Pourable) || e.getPlayer().level().isClientSide() || ent.hasPickUpDelay()) return;
        if (ent.getTarget() != null && !ent.getTarget().equals(e.getPlayer().getUUID())) return;   // (meant for someone else)
        int before = Pourable.amount(s);
        ItemStack rest = s.copy();
        var inv = e.getPlayer().getInventory();
        for (int i = 0; i < inv.getContainerSize() && !rest.isEmpty(); i++) pour(rest, inv.getItem(i));
        if (rest.isEmpty()) {
            e.getPlayer().take(ent, 1);
            ent.discard();
            e.setCanPickup(net.minecraft.util.TriState.FALSE);
        } else if (Pourable.amount(rest) != before) ((Pourable) s.getItem()).setHeld(s, Pourable.amount(rest));
    }
}
