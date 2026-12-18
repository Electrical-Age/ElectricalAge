package mods.eln.gui;

import mods.eln.misc.Coordonate;
import mods.eln.misc.Direction;
import mods.eln.node.INodeContainer;
import mods.eln.node.NodeMenus;
import mods.eln.node.NodeBase;
import mods.eln.node.NodeManager;
import mods.eln.registry.ElnRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The menu of every EA device GUI (P4; 1.12: the device's Container from GuiHandler, or none). Device slots from the
 * descriptor's {@link MenuSpec}, then the player inventory (27 + 9) as 1.12 BasicContainer. GUI controls keep using EA
 * packets. The open-data buffer carries pos, slot (six-node: SixNodeElement.slot; transparent: side), node kind and descriptor id: the client rebuilds the same slots
 * from the descriptor (it has no nodes).
 * <p>
 * A part of a voxel block (PART: a fluid bus sensor's rows, Baughn 2026-12-17) opens the same menu, so its screen has the
 * element screens' widgets (rows, drop-downs, the bus channel swatch); the one-slider part screens (ThrottleValveScreen)
 * stay as they are. Its descriptor id is the part's id, and the open data carries the part's point and its {@link #partData}.
 */
public class ElnNodeMenu extends AbstractContainerMenu implements INodeContainer {
    public static final byte SIX = 0, TRANSPARENT = 1, PART = 2;
    /** PART: the part's point in its block (block voxels), by which the client finds it, and what its screen needs that
     *  the client has no other way to know (a fluid bus sensor: the species, {key, name}); empty otherwise. */
    public int[] partAt = new int[3];
    public List<String[]> partData = List.of();

    public final BlockPos pos;
    /** Six-node: the element's slot (0..5: centred on that face); transparent node: the side clicked. */
    public final int slot;
    public final byte kind;
    public final int descriptorId;
    public final MenuSpec spec;
    public final Container deviceInventory;
    /** Server only (null on the client). */
    private final @Nullable NodeBase node;
    /** Server only: the device the menu was opened on (NodeMenus.element); the menu is valid while it is still there. */
    private final @Nullable Object element;
    public final int deviceSlots;

    /** Server: the worn slots shown are the player's own (keys from {@link #wearables}). */
    public ElnNodeMenu(int containerId, Inventory playerInventory, Container deviceInventory, MenuSpec spec, @Nullable NodeBase node,
                       BlockPos pos, int slot, byte kind, int descriptorId) {
        this(containerId, playerInventory, deviceInventory, spec, node, pos, slot, kind, descriptorId,
            wearKeys(playerInventory.player, spec));
    }

    public ElnNodeMenu(int containerId, Inventory playerInventory, Container deviceInventory, MenuSpec spec, @Nullable NodeBase node,
                       BlockPos pos, int slot, byte kind, int descriptorId, List<String> wearKeys) {
        super(ElnRegistry.NODE_MENU.get(), containerId);
        this.pos = pos;
        this.slot = slot;
        this.kind = kind;
        this.descriptorId = descriptorId;
        this.spec = spec;
        this.deviceInventory = deviceInventory;
        this.node = node;
        this.element = node == null ? null : NodeMenus.element(node, slot, kind, descriptorId);
        for (SlotSpec s : spec.slots()) addSlot(new ElnSlot(deviceInventory, s, playerInventory.player.level()));
        deviceSlots = spec.slots().size();
        if (spec.playerInventory()) {
            int x0 = spec.inventoryX(), y0 = spec.inventoryY();
            for (int i = 0; i < 3; i++)
                for (int j = 0; j < 9; j++) addSlot(new Slot(playerInventory, j + i * 9 + 9, x0 + j * 18, y0 + i * 18));
            for (int i = 0; i < 9; i++) addSlot(new Slot(playerInventory, i, x0 + i * 18, y0 + 58));
        }
        inventoryEnd = slots.size();
        this.wearKeys = List.copyOf(wearKeys.subList(0, Math.min(wearKeys.size(), spec.wear().size())));
        for (int i = 0; i < this.wearKeys.size(); i++) {
            SlotSpec at = spec.wear().get(i);
            String key = this.wearKeys.get(i);
            addSlot(key.startsWith(ARMOR) ? armorSlot(playerInventory, key, at.x(), at.y()) : wearables.slot(playerInventory.player, key, at.x(), at.y()));
        }
    }

    /**
     * Client: show the device slot of inventory index `index` at (x, y), with these tooltip lines (a screen that
     * arranges its slots itself: the hub's follow the player's view). The slot keeps its place in the menu's list, so
     * clicks and sync are as before; vanilla slots can't be moved, so it is replaced by one built there.
     */
    public void moveDeviceSlot(int index, int x, int y, String... comment) {
        for (int i = 0; i < deviceSlots; i++) {
            if (!(slots.get(i) instanceof ElnSlot old) || old.getContainerSlot() != index) continue;
            SlotSpec s = old.spec;
            ElnSlot moved = new ElnSlot(old.container, new SlotSpec(s.kind(), s.index(), x, y, s.limit(), s.filter(), s.skin(), comment), old.level);
            moved.index = i;
            slots.set(i, moved);
            return;
        }
    }

    /** Client: device slot `index` moved to (x, y), keeping its tooltip lines (a screen whose layout changes size). */
    public void moveDeviceSlotTo(int index, int x, int y) {
        for (int i = 0; i < deviceSlots; i++)
            if (slots.get(i) instanceof ElnSlot old && old.getContainerSlot() == index) {
                if (old.x != x || old.y != y) moveDeviceSlot(index, x, y, old.spec.comment());
                return;
            }
    }

    /** Client: the player's inventory (27 + 9 slots) moved to (x0, y0), as the constructor lays it out. */
    public void movePlayerInventory(int x0, int y0) {
        if (!spec.playerInventory()) return;
        for (int k = 0; k < 36; k++) {
            int i = deviceSlots + k;
            Slot old = slots.get(i);
            int x = k < 27 ? x0 + (k % 9) * 18 : x0 + (k - 27) * 18, y = k < 27 ? y0 + (k / 9) * 18 : y0 + 58;
            if (old.x == x && old.y == y) continue;
            Slot moved = new Slot(old.container, old.getContainerSlot(), x, y);
            moved.index = i;
            slots.set(i, moved);
        }
    }

    /** Worn-slot keys of the player's armour ("armor#head"...): MenuSpec.withArmor. */
    static final String ARMOR = "armor#";
    static final net.minecraft.world.entity.EquipmentSlot[] ARMOR_SLOTS = {net.minecraft.world.entity.EquipmentSlot.HEAD,
        net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
    static final String[] ARMOR_ICONS = {"container/slot/helmet", "container/slot/chestplate", "container/slot/leggings", "container/slot/boots"};

    /** Server: the worn slots to show: the armour first if the spec asks for it, then the Curios slots (wearables). */
    static List<String> wearKeys(Player player, MenuSpec spec) {
        if (spec.wear().isEmpty()) return List.of();
        List<String> keys = new java.util.ArrayList<>();
        if (spec.armor()) for (var e : ARMOR_SLOTS) if (keys.size() < spec.wear().size()) keys.add(ARMOR + e.getName());
        keys.addAll(wearables.keys(player, spec.wear().size() - keys.size()));
        return keys;
    }

    /** A worn armour slot, as the player's inventory screen has it (vanilla ArmorSlot: what may go in, the equip sound). */
    static Slot armorSlot(Inventory inv, String key, int x, int y) {
        for (int i = 0; i < ARMOR_SLOTS.length; i++)
            if (key.equals(ARMOR + ARMOR_SLOTS[i].getName()))
                return new net.minecraft.world.inventory.ArmorSlot(inv, inv.player, ARMOR_SLOTS[i], 39 - i, x, y,
                    net.minecraft.resources.Identifier.withDefaultNamespace(ARMOR_ICONS[i]));
        return new NoSlot(x, y);
    }

    /** The end of the player inventory's slots: the worn slots follow, up to slots.size(). */
    public final int inventoryEnd;
    /** The worn accessory slots shown ("identifier#index"), in slot order; the open data carries them to the client. */
    public final List<String> wearKeys;

    /**
     * The player's worn accessory slots a menu can show: Curios' (CuriosCompat), none without it. A static hook so
     * GameTests can stand in for Curios, which their runtime lacks.
     */
    public interface Wearables {
        /** Keys ("identifier#index") of the slots to show, at most max. */
        List<String> keys(Player player, int max);

        /** The slot of that key at (x, y); an inert {@link NoSlot} if the player has no such slot (yet). */
        Slot slot(Player player, String key, int x, int y);
    }

    public static Wearables wearables = mods.eln.item.belt.CuriosCompat.WEARABLES;

    /** A worn slot the client doesn't have: holds nothing, takes nothing (keeps both sides' slot lists the same length). */
    public static final class NoSlot extends Slot {
        public NoSlot(int x, int y) {
            super(new SimpleContainer(1), 0, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }
    }

    /**
     * Client: slot and inventory positions from the device's screen layout (P4b; set by the client). The server keeps
     * MenuSpec's positions: it never uses them.
     */
    public static java.util.function.BiFunction<MenuSpec, Object, MenuSpec> clientLayout = (s, d) -> s;

    /** Client side: rebuilt from the open data; the device inventory is a stand-in the server keeps in sync. */
    public static ElnNodeMenu fromNetwork(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int slot = buf.readByte();
        byte kind = buf.readByte();
        int id = buf.readInt();
        int n = buf.readVarInt();
        List<String> wear = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) wear.add(buf.readUtf(256));
        int[] at = new int[3];
        List<String[]> data = new java.util.ArrayList<>();
        if (kind == PART) {
            for (int i = 0; i < 3; i++) at[i] = buf.readByte();
            int m = buf.readVarInt();
            for (int i = 0; i < m && i < 4096; i++) data.add(new String[]{buf.readUtf(256), buf.readUtf(256)});
        }
        MenuSpec spec = clientLayout.apply(NodeMenus.spec(kind, id), NodeMenus.descriptor(kind, id));
        var menu = new ElnNodeMenu(containerId, playerInventory, new SimpleContainer(Math.max(1, spec.inventorySize())), spec, null,
            pos, slot, kind, id, wear);
        menu.partAt = at;
        menu.partData = data;
        return menu;
    }

    public void writeOpenData(RegistryFriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeByte(slot);
        buf.writeByte(kind);
        buf.writeInt(descriptorId);
        buf.writeVarInt(wearKeys.size());
        for (String k : wearKeys) buf.writeUtf(k, 256);
        if (kind == PART) {
            for (int i = 0; i < 3; i++) buf.writeByte(partAt[i]);
            buf.writeVarInt(partData.size());
            for (String[] d : partData) {
                buf.writeUtf(d[0], 256);
                buf.writeUtf(d[1], 256);
            }
        }
    }

    /** The players with this node's screen open (on the server). */
    public static java.util.List<net.minecraft.server.level.ServerPlayer> viewers(NodeBase node) {
        java.util.List<net.minecraft.server.level.ServerPlayer> l = new java.util.ArrayList<>();
        var level = node.coordonate.world();
        var s = level == null ? null : level.getServer();
        if (s == null) return l;
        for (var p : s.getPlayerList().getPlayers())
            if (p.containerMenu instanceof ElnNodeMenu m && m.getNode() == node) l.add(p);
        return l;
    }

    @Override
    public NodeBase getNode() {
        return node;
    }

    @Override
    public int getRefreshRateDivider() {
        // INodeContainer: NodeServer publishes every (1 + divider) ticks; -1 (not a 1.12 node container): rarely
        return spec.refreshRateDivider() < 0 ? 1_000_000 : spec.refreshRateDivider();
    }

    @Override
    public boolean stillValid(Player player) {
        if (node != null) {
            if (node.isDestructing() || kind != PART && mods.eln.node.NodeMenus.burnt(node, slot)) return false;
            // (the device on that face went and the block stayed: its inventory is no one's, its items have dropped;
            // a part's screen: the part went)
            if (NodeMenus.element(node, slot, kind, descriptorId) != element) return false;
            NodeBase now = NodeManager.instance.getNodeFromCoordonate(new Coordonate(pos, player.level()));
            if (now != node) return false;
        }
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }

    /** Shift-click of a cable kit: a block of it into the first empty cable-piece slot that takes it. */
    boolean cablePiece(ItemStack stack) {
        for (int i = 0; i < deviceSlots; i++)
            if (slots.get(i) instanceof ElnSlot s && s.takesPiece(stack) && !s.hasItem() && s.mayPlace(stack)) {
                s.setByPlayer(mods.eln.node.voxel.CableItems.take(stack, 16));
                return true;
            }
        return false;
    }

    /**
     * Shift-click: device slot -> a worn slot, else the player inventory (from the end); worn slot -> the device slots,
     * else the inventory; player slot -> the device slots, then the worn slots, else between the main inventory and the
     * hotbar (1.12 BasicContainer.transferStackInSlot). So a worn battery belt goes into the charger and, charged, back
     * on. Returns EMPTY unless something moved: 26.x repeats the click while the result is non-empty.
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        if (index >= deviceSlots && stack.getItem() instanceof mods.eln.node.voxel.CableKitItem && cablePiece(stack)) {
            // a block of the kit went into a cable slot, the rest stays; EMPTY ends the shift-click loop (Baughn 2026-11-07)
            if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
            else slot.set(stack);
            return ItemStack.EMPTY;
        }
        ItemStack before = stack.copy();
        int total = slots.size();
        boolean moved;
        if (index < deviceSlots) {
            moved = inventoryEnd < total && moveItemStackTo(stack, inventoryEnd, total, false);
            if (!moved) moved = inventoryEnd > deviceSlots && moveItemStackTo(stack, deviceSlots, inventoryEnd, true);
        } else if (index >= inventoryEnd) {
            moved = deviceSlots > 0 && moveItemStackTo(stack, 0, deviceSlots, false);
            if (!moved) moved = inventoryEnd > deviceSlots && moveItemStackTo(stack, deviceSlots, inventoryEnd, false);
        } else {
            moved = deviceSlots > 0 && moveItemStackTo(stack, 0, deviceSlots, false);
            if (!moved && inventoryEnd < total) moved = moveItemStackTo(stack, inventoryEnd, total, false);
            if (!moved && spec.playerInventory()) {
                if (index < deviceSlots + 27) moved = moveItemStackTo(stack, deviceSlots + 27, inventoryEnd, false);
                else moved = moveItemStackTo(stack, deviceSlots, deviceSlots + 27, false);
            }
        }
        if (!moved) return ItemStack.EMPTY;
        // set, not setChanged: a worn slot's getItem is a copy (NeoForge's StackCopySlot)
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.set(stack);
        return before;
    }
}
