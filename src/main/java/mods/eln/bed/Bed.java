package mods.eln.bed;

import dev.ryanhcode.sable.companion.ClientSubLevelAccess;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.function.Function;

/** One bed: its plot, and where that stands in the world. */
public final class Bed implements ClientSubLevelAccess {
    public final int plot;
    private final UUID id;
    private Pose3d pose, last;
    /** Whose it is: they may use it in anyone's claim. */
    @Nullable UUID owner;
    /** May its blocks be used and changed: only while it stands (server; not saved, its trailer says so each tick). */
    private boolean open = true;
    /** The screens opened on it since it was last closed (server), by player: they close when it does. */
    final java.util.Map<UUID, net.minecraft.world.inventory.AbstractContainerMenu> screens = new java.util.HashMap<>();
    /** The client's: its entity's pose at this part of a tick. */
    @Nullable Function<Float, Pose3d> drawn;

    Bed(int plot, UUID id, Pose3d pose) {
        this.plot = plot;
        this.id = id;
        this.pose = pose;
        this.last = pose;
    }

    /** The pose of a deck whose middle, on top of its floor, is here. */
    public static Pose3d pose(int plot, Vec3 at, float yaw, float pitch) {
        BlockPos a = PlotGrid.anchor(plot);
        return new Pose3d(new Vector3d(at.x, at.y, at.z), new Quaterniond().rotateY(Math.toRadians(-yaw)).rotateX(Math.toRadians(pitch)),
            new Vector3d(a.getX() + 0.5, a.getY() + 1, a.getZ() + (PlotGrid.MIN_Z + PlotGrid.MAX_Z + 1) / 2.0), new Vector3d(1));
    }

    /** Whose it is from now on (saved with the next change of the beds). */
    public void ownedBy(@Nullable UUID who) {
        owner = who;
    }

    public boolean isOpen() {
        return open;
    }

    /** Its trailer stands (or drives off: then the screens of its blocks close). */
    public void setOpen(net.minecraft.server.level.ServerLevel l, boolean to) {
        if (open && !to) {
            screens.forEach((u, menu) -> {
                if (l.getServer().getPlayerList().getPlayer(u) instanceof net.minecraft.server.level.ServerPlayer p && p.containerMenu == menu) p.closeContainer();
            });
            screens.clear();
        }
        open = to;
    }

    /** Whether it moved. */
    boolean moveTo(Pose3d to) {
        last = pose;
        pose = to;
        return !last.withinTolerance(to, 1e-4, 1e-4);
    }

    @Override
    public Pose3dc logicalPose() {
        return pose;
    }

    @Override
    public Pose3dc lastPose() {
        return last;
    }

    @Override
    public Pose3dc renderPose() {
        return renderPose(1);
    }

    @Override
    public Pose3dc renderPose(float partial) {
        return drawn == null ? pose : drawn.apply(partial);
    }

    @Override
    public BoundingBox3dc boundingBox() {
        double r = Math.hypot(PlotGrid.HALF_X + 1, PlotGrid.MAX_Z + 2), h = PlotGrid.HEIGHT + 1;
        var p = pose.position();
        return new BoundingBox3d(p.x - r - h, p.y - r, p.z - r - h, p.x + r + h, p.y + r + h, p.z + r + h);
    }

    @Override
    public UUID getUniqueId() {
        return id;
    }

    @Override
    public @Nullable String getName() {
        return null;
    }
}
