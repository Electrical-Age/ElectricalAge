package mods.eln.node;

import mods.eln.Eln;
import mods.eln.gui.ElnNodeMenu;
import mods.eln.gui.MenuSpec;
import mods.eln.gui.MenuSpecs;
import mods.eln.misc.Direction;
import mods.eln.node.six.SixNode;
import mods.eln.node.six.SixNodeElement;
import mods.eln.node.transparent.TransparentNode;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * Opening a node's GUI (P4). 1.12: player.openGui(Eln, GuiHandler.nodeBaseOpen + side, ...) with GuiHandler building
 * the Container/GuiScreen. 26.x: one menu type, {@link ElnNodeMenu}, whose device slots come from the descriptor's
 * {@link MenuSpecs} entry.
 */
public final class NodeMenus {
    private NodeMenus() {
    }

    /** The device descriptor for open data, or null. */
    public static Object descriptor(byte kind, int descriptorId) {
        return switch (kind) {
            case ElnNodeMenu.SIX -> Eln.sixNodeItem.getDescriptor(descriptorId);
            case ElnNodeMenu.TRANSPARENT -> Eln.transparentNodeItem.getDescriptor(descriptorId);
            case ElnNodeMenu.PART -> mods.eln.node.voxel.PipeSensorPart.BusMenu.INSTANCE;
            default -> null;
        };
    }

    /** A part's screen (PART): no slots, published to the player every 5 ticks while open (its readings). */
    public static final MenuSpec PART_SPEC = new MenuSpec(java.util.List.of(), false, 4, 8, 0, 176, 40, java.util.List.of(), false);

    /** The menu spec for open data (both sides: no node needed). */
    public static MenuSpec spec(byte kind, int descriptorId) {
        if (kind == ElnNodeMenu.PART) return PART_SPEC;
        Object d = switch (kind) {
            case ElnNodeMenu.SIX -> Eln.sixNodeItem.getDescriptor(descriptorId);
            case ElnNodeMenu.TRANSPARENT -> Eln.transparentNodeItem.getDescriptor(descriptorId);
            default -> null;
        };
        return d == null ? MenuSpec.SCREEN_ONLY : MenuSpecs.of(d);
    }

    /** The server-side menu of a node's GUI at a side, or null if there is none. */
    public static @Nullable ElnNodeMenu menu(int containerId, Player player, NodeBase node, Direction side) {
        return menu(containerId, player, node, side.getInt());
    }

    /** The same by slot (a six-node element's slot; a transparent node's side). */
    public static @Nullable ElnNodeMenu menu(int containerId, Player player, NodeBase node, int slot) {
        byte kind;
        int id = 0;
        Object descriptor;
        Container inventory;
        if (node instanceof SixNode six) {
            SixNodeElement e = six.getElement(slot);
            if (e == null || e.isBurnt()) return null;   // (Baughn: a burnt device's screen doesn't open)
            kind = ElnNodeMenu.SIX;
            descriptor = e.sixNodeElementDescriptor;
            id = e.sixNodeElementDescriptor.parentItemDamage;
            inventory = e.getInventory();
        } else if (node instanceof TransparentNode t) {
            if (t.element == null || t.element.isBurnt()) return null;
            kind = ElnNodeMenu.TRANSPARENT;
            descriptor = t.element.transparentNodeDescriptor;
            id = t.element.transparentNodeDescriptor.parentItemDamage;
            inventory = t.element.getInventory();
        } else {
            return null;
        }
        MenuSpec spec = descriptor == null ? MenuSpec.SCREEN_ONLY : MenuSpecs.of(descriptor);
        if (inventory == null || inventory.getContainerSize() < spec.inventorySize())
            inventory = new SimpleContainer(Math.max(1, spec.inventorySize())); // a spec slot past the element inventory: 1.12 would crash
        return new ElnNodeMenu(containerId, player.getInventory(), inventory, spec, node, node.coordonate.pos(), slot, kind, id);
    }

    /** The thing behind a menu: its element (element(node, slot)), or for a part's menu (PART) the part with that id. */
    public static @Nullable Object element(NodeBase node, int slot, byte kind, int descriptorId) {
        if (kind == ElnNodeMenu.PART) return node instanceof mods.eln.node.voxel.VoxelNode v ? v.partById(descriptorId) : null;
        return element(node, slot);
    }

    /**
     * Open a fluid bus sensor's screen (its rows) on the player's client: a PART menu with the part's id, its point, and
     * the species it may read (the client has no species registry of its own).
     */
    public static void openPart(mods.eln.node.voxel.VoxelNode node, ServerPlayer player, mods.eln.node.voxel.PipeSensorPart part) {
        java.util.function.IntFunction<ElnNodeMenu> make = id -> {
            var m = new ElnNodeMenu(id, player.getInventory(), new SimpleContainer(1), PART_SPEC, node, node.coordonate.pos(), 0,
                ElnNodeMenu.PART, part.id);
            m.partAt = new int[]{part.x, part.y, part.z};
            m.partData = mods.eln.node.voxel.PipeSensorPart.speciesList();
            return m;
        };
        ElnNodeMenu probe = make.apply(0);
        if (openedHook != null) openedHook.accept(player, probe);
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> make.apply(id), Component.literal(mods.eln.i18n.I18N.tr("Fluid Bus Sensor"))),
            probe::writeOpenData);
    }

    /** The element behind a node's menu at slot (a six-node's element there, a transparent node's element), or null. */
    public static @Nullable Object element(NodeBase node, int slot) {
        if (node instanceof SixNode six) return six.getElement(slot);
        return node instanceof TransparentNode t ? t.element : null;
    }

    /** Is the element behind a node's menu at slot burnt out? Its open screen closes (ElnNodeMenu.stillValid). */
    public static boolean burnt(NodeBase node, int slot) {
        if (node instanceof SixNode six) {
            SixNodeElement e = six.getElement(slot);
            return e != null && e.isBurnt();
        }
        return node instanceof TransparentNode t && t.element != null && t.element.isBurnt();
    }

    /** GameTests: told of every menu opened (a FakePlayer's openMenu does nothing). */
    public static java.util.function.BiConsumer<Player, ElnNodeMenu> openedHook;

    public static boolean open(NodeBase node, Player player, Direction side) {
        return open(node, player, side.getInt());
    }

    public static boolean open(NodeBase node, Player player, int slot) {
        if (!(player instanceof ServerPlayer sp)) return true; // the client waits for the server's open packet
        ElnNodeMenu probe = menu(0, player, node, slot);
        if (probe == null) return false;
        if (openedHook != null) openedHook.accept(player, probe);
        sp.openMenu(new SimpleMenuProvider((id, inv, p) -> menu(id, p, node, slot), Component.literal(node.getNodeUuid())),
            probe::writeOpenData);
        return true;
    }
}
