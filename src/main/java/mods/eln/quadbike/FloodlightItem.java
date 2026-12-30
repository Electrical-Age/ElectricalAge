package mods.eln.quadbike;

import mods.eln.sixnode.lampsocket.LightBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/**
 * The quad bike's floodlight (Baughn 2026-12-30): parked, it lights the ground ahead of the bike, with light blocks along
 * its beam as far as nothing is in the way. Moving, it is off: light blocks lag behind (the headlights' beam doesn't).
 */
public class FloodlightItem extends ModuleItem {
    /** Its draw, W; its light; and where along its beam it stands (blocks). */
    public static volatile double WATTS = 50;
    public static final int LIGHT = 15;
    static final double[] AT = {1, 5, 9};
    /** Where its head is on the bike (blocks forward and up). */
    static final double FORWARD = 0.9, UP = 1.5;

    public FloodlightItem(Item.Properties p) {
        super(p, Place.LIGHT);
    }

    static boolean lit(QuadBike bike) {
        return bike.switchedOn(Place.LIGHT) && bike.parked();
    }

    /** The engine runs for it, by day too: it waits for its switch. */
    @Override
    public boolean startsOn() {
        return false;
    }

    @Override
    public boolean switchable() {
        return true;
    }

    @Override
    public double watts(QuadBike bike, ItemStack self, CompoundTag data) {
        return lit(bike) ? WATTS : 0;
    }

    @Override
    public boolean tick(QuadBike bike, ItemStack self, CompoundTag data, boolean powered) {
        if (!powered || !lit(bike)) return false;
        float yr = bike.getYRot() * Mth.DEG_TO_RAD;
        Vec3 ahead = new Vec3(-Mth.sin(yr), 0, Mth.cos(yr)), head = bike.position().add(ahead.scale(FORWARD)).add(0, UP, 0);
        double reach = AT[AT.length - 1] + 0.5;
        var hit = bike.level().clip(new ClipContext(head, head.add(ahead.scale(reach)), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, bike));
        double clear = hit.getLocation().distanceTo(head);
        for (double d : AT) {
            if (d > clear) break;
            BlockPos at = BlockPos.containing(head.add(ahead.scale(d)));
            LightBlockEntity.addLight(bike.level(), at.getX(), at.getY(), at.getZ(), LIGHT, 5);
        }
        return true;
    }

    @Override
    public Component status(QuadBike bike, ItemStack self, CompoundTag data) {
        Component stopped = bike.cantRun();
        if (stopped != null && lit(bike)) return stopped;
        return Component.translatable(!bike.switchedOn(Place.LIGHT) ? "gui.eln.quad_bike.off" : !bike.parked() ? "gui.eln.quad_bike.light.moving"
            : bike.working(Place.LIGHT) ? "gui.eln.quad_bike.on" : "gui.eln.quad_bike.off");
    }
}
