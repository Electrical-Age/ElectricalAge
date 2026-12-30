package mods.eln.quadbike;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * An item that can be installed on the quad bike (Baughn 2026-12-30: modules go in through an inventory slot, show on the
 * bike and don't compete for places). Another mod's item may be one (Stasis Delvers' mini tower); it draws itself with
 * a renderer registered for its item on the client. `data` is the module's own state on this bike: saved with the bike,
 * cleared when the module is taken out, never on an item. All of it runs on the server.
 */
public interface VehicleModule {
    /** Where on the bike a module goes: each place has its own slot. */
    enum Place { LIGHT, CRAFTING, SEAT, FRAME }

    Place place();

    /** The electric power it wants this tick, W. */
    default double watts(QuadBike bike, ItemStack self, CompoundTag data) {
        return 0;
    }

    /**
     * Each tick of the bike; powered: it got what watts() asked for (true if that was nothing). Whether it is working:
     * clients are told, for its renderer (QuadBike.working).
     */
    default boolean tick(QuadBike bike, ItemStack self, CompoundTag data, boolean powered) {
        return false;
    }

    /**
     * Taken out, or the bike is gone from its level (broken up, unloaded, through a portal): let go of what it holds in the
     * world. The bike no longer has it, or was saved already: changes to data are lost, and so may be anything put in the trunk.
     */
    default void removed(QuadBike bike, ItemStack self, CompoundTag data) {
    }

    /** Can the player switch it off on the bike's screen? The bike keeps the switch (QuadBike.switchedOn). */
    default boolean switchable() {
        return false;
    }

    /** Is it switched on when it is put in? */
    default boolean startsOn() {
        return true;
    }

    /** What it is doing, for the bike's screen, or null. */
    default @Nullable Component status(QuadBike bike, ItemStack self, CompoundTag data) {
        return null;
    }

    /** The module in a stack, or null. */
    static @Nullable VehicleModule of(ItemStack s) {
        return s.getItem() instanceof VehicleModule m ? m : null;
    }
}
