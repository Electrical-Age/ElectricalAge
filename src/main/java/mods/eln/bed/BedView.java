package mods.eln.bed;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Supplier;

/** A click on a bed's block is made as the bed sees the player: what is placed faces them on the deck, not in the world. */
public final class BedView {
    private BedView() {
    }

    /** The bed of the click being made, or null (a level's clicks are made on its one thread; a client's are its own). */
    private static final ThreadLocal<Bed> CLICKED = new ThreadLocal<>();

    /** A point in the world as the place `of` sees it: in its plot's own coordinates, if `of` is on a bed. */
    public static Vec3 near(net.minecraft.world.level.Level l, Vec3 of, Vec3 point) {
        if (!PlotGrid.contains(of.x, of.z)) return point;
        Bed b = Beds.at(l, (int) Math.floor(of.x) >> 4, (int) Math.floor(of.z) >> 4);
        return b == null ? point : b.logicalPose().transformPositionInverse(point);
    }

    /** The player's eye, for the click being made. */
    public static Vec3 eye(Player p) {
        Bed b = CLICKED.get();
        return b == null ? p.getEyePosition() : b.logicalPose().transformPositionInverse(p.getEyePosition());
    }

    public static <T> T turned(Player p, BlockHitResult hit, Supplier<T> click) {
        var at = hit.getBlockPos();
        Bed b = Beds.at(p.level(), at.getX() >> 4, at.getZ() >> 4);
        if (b == null) return click.get();
        Vec3 look = b.logicalPose().transformNormalInverse(p.getLookAngle());
        float yaw = p.getYRot(), pitch = p.getXRot(), head = p.getYHeadRot();
        p.setYRot((float) Math.toDegrees(Math.atan2(-look.x, look.z)));
        p.setXRot((float) -Math.toDegrees(Math.asin(Math.clamp(look.y, -1, 1))));
        p.setYHeadRot(p.getYRot());
        CLICKED.set(b);
        try {
            return click.get();
        } finally {
            CLICKED.remove();
            p.setYRot(yaw);
            p.setXRot(pitch);
            p.setYHeadRot(head);
        }
    }
}
