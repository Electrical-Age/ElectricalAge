package mods.eln.bed;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Supplier;

/** A click on a bed's block is made as the bed sees the player: what is placed faces them on the deck, not in the world. */
public final class BedView {
    private BedView() {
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
        try {
            return click.get();
        } finally {
            p.setYRot(yaw);
            p.setXRot(pitch);
            p.setYHeadRot(head);
        }
    }
}
