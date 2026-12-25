package mods.eln.server;

import net.minecraft.world.entity.player.Player;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which players hold EA's wrench key (1.12 PlayerManager interactEnable, sent as packetPlayerKey). With it, a click on
 * a switch, button or wireless switch opens its screen instead of toggling it. A press with a device that goes anywhere
 * in hand turns it before it is placed (DevicePreview.wrenchPressed).
 */
public final class PlayerKeys {
    private PlayerKeys() {
    }

    public static final int WRENCH = 1;
    /** The lights key (Baughn 2026-10-30): a press steps the worn headlamp and the flashlights in hand. */
    public static final int HEADLAMP = 2;
    /** The quadcopter's flight mode key (Baughn 2026-12-20: DJI's Normal, Sport, Cruise): a press steps to the next. */
    public static final int FLIGHT_MODE = 3;
    static final Set<UUID> WRENCH_DOWN = ConcurrentHashMap.newKeySet();
    /** The client's own wrench key, as last sent (ClientKeys): only the server knows other players'. */
    public static volatile boolean clientWrench;

    public static void set(Player p, int key, boolean down) {
        if (key == HEADLAMP) {
            if (down) mods.eln.item.headlamp.HeadlampItem.toggle(p);
            return;
        }
        if (key == FLIGHT_MODE) {
            if (down && p instanceof net.minecraft.server.level.ServerPlayer sp) mods.eln.quad.Quadcopter.onModeKey(sp);
            return;
        }
        if (key != WRENCH) return;
        if (down) {
            // a press (not the key held): turns a device in hand before it is placed (Baughn 2026-11-18, #513)
            if (WRENCH_DOWN.add(p.getUUID())) mods.eln.node.voxel.DevicePreview.wrenchPressed(p);
        } else WRENCH_DOWN.remove(p.getUUID());
    }

    /** 1.12 Utils.isPlayerUsingWrench: the wrench key, or an item called a wrench in hand. */
    public static boolean usingWrench(Player p) {
        if (p.level().isClientSide() ? clientWrench : WRENCH_DOWN.contains(p.getUUID())) return true;
        var stack = p.getMainHandItem();
        return !stack.isEmpty() && stack.getHoverName().getString().toLowerCase(java.util.Locale.ROOT).contains("wrench");
    }
}
