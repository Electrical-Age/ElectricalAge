package mods.eln.bed;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import mods.eln.node.voxel.SightLine;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

/** A click on a bed's block is made as the bed sees the player: what is placed faces them on the deck, not in the world. */
public final class BedView {
    private BedView() {
    }

    /** What is under a crosshair: a bed's block, if that is within reach and nearer than `was`. */
    public static HitResult pick(Entity viewer, float partial, double reach, HitResult was) {
        Vec3 eye = viewer.getEyePosition(partial), look = viewer.getViewVector(partial), to = eye.add(look.scale(reach));
        double best = was.getType() == HitResult.Type.MISS ? reach * reach : Math.min(reach * reach, was.getLocation().distanceToSqr(eye));
        HitResult found = was;
        var box = new BoundingBox3d(Math.min(eye.x, to.x), Math.min(eye.y, to.y), Math.min(eye.z, to.z), Math.max(eye.x, to.x), Math.max(eye.y, to.y), Math.max(eye.z, to.z));
        for (var s : SableCompanion.INSTANCE.getAllIntersecting(viewer.level(), box)) {
            if (!(s instanceof Bed b)) continue;   // (Sable's own are its to pick)
            Pose3dc pose = b.renderPose(partial);
            Vec3 from = pose.transformPositionInverse(eye), way = pose.transformNormalInverse(look);
            BlockHitResult h = clip(viewer, from, way, reach);
            if (h.getType() == HitResult.Type.MISS || h.getLocation().distanceToSqr(from) >= best) continue;
            h = SightLine.lookOn(viewer, from, way, reach, h, ClipContext.Fluid.NONE);   // (a thin cable at the ray's side)
            best = h.getLocation().distanceToSqr(from);
            found = h;
        }
        return found;
    }

    private static BlockHitResult clip(Entity viewer, Vec3 from, Vec3 look, double reach) {
        return viewer.level().clip(new ClipContext(from, from.add(look.scale(reach)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, viewer));
    }

    /** What the player making a click on a deck looks at (they are turned as the deck has them: turned), or null: no such click. */
    public static @Nullable HitResult pickInClick(Entity viewer, double reach) {
        if (CLICKED.get() == null || !(viewer instanceof Player p)) return null;
        Vec3 from = eye(p), look = p.getViewVector(1);
        return SightLine.lookOn(p, from, look, reach, clip(p, from, look, reach), ClipContext.Fluid.NONE);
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
