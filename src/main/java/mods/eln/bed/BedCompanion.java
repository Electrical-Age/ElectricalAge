package mods.eln.bed;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.impl.DefaultSableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import mods.eln.misc.Coordonate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/** Sable Companion's questions, answered for EA's beds: over the default (500), under Sable's own (1000). */
@SableCompanion.LoadPriority(900)
public final class BedCompanion extends DefaultSableCompanion {
    /** Where this place in a level really is: out of its plot, if it is in one. */
    public static Vec3 place(Level l, double x, double y, double z) {
        return SableCompanion.INSTANCE.projectOutOfSubLevel(l, new Vec3(x, y, z));
    }

    /** The block that this one really stands in. */
    public static BlockPos place(Level l, BlockPos p) {
        return SableCompanion.INSTANCE.isInPlotGrid(l, p.getX() >> 4, p.getZ() >> 4)
            ? BlockPos.containing(place(l, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5)) : p;
    }

    /** This device's place, or, if it is on a bed, the block it really stands in (for what it feels: weather, wind, warmth). */
    public static Coordonate place(Coordonate c) {
        if (!c.getWorldExist() || !SableCompanion.INSTANCE.isInPlotGrid(c.world(), c.x >> 4, c.z >> 4)) return c;
        BlockPos p = place(c.world(), c.pos());
        return new Coordonate(p.getX(), p.getY(), p.getZ(), c.dimention);
    }

    @Override
    public Iterable<SubLevelAccess> getAllIntersecting(Level level, BoundingBox3dc b) {
        List<SubLevelAccess> l = new ArrayList<>();
        for (Bed x : Beds.all(level)) if (x.boundingBox().intersects(b) && CarriedBed.carried(level, x)) l.add(x);   // (one whose trailer is gone or not loaded is nowhere)
        return l;
    }

    @Override
    public @Nullable SubLevelAccess getContaining(Level level, int cx, int cz) {
        return Beds.at(level, cx, cz);
    }

    @Override
    public boolean isInPlotGrid(Level level, int cx, int cz) {
        return PlotGrid.containsChunk(cx, cz);
    }

    @Override
    public Vector3d projectOutOfSubLevel(Level level, Vector3dc p, Vector3d dest) {
        dest.set(p);
        if (!PlotGrid.contains(p.x(), p.z())) return dest;
        SubLevelAccess b = getContaining(level, p);
        return b == null ? dest : b.logicalPose().transformPosition(dest);
    }

    @Override
    public Vec3 projectOutOfSubLevel(Level level, Vec3 p) {
        if (!PlotGrid.contains(p.x, p.z)) return p;
        Vector3d v = projectOutOfSubLevel(level, new Vector3d(p.x, p.y, p.z), new Vector3d());
        return new Vec3(v.x, v.y, v.z);
    }

    @Override
    public Vec3 projectOutOfSubLevel(Level level, Position p) {
        return projectOutOfSubLevel(level, p instanceof Vec3 v ? v : new Vec3(p.x(), p.y(), p.z()));
    }

    @Override
    public double distanceSquaredWithSubLevels(Level level, double aX, double aY, double aZ, double bX, double bY, double bZ) {
        return projectOutOfSubLevel(level, new Vec3(aX, aY, aZ)).distanceToSqr(projectOutOfSubLevel(level, new Vec3(bX, bY, bZ)));
    }

    @Override
    public double distanceSquaredWithSubLevels(Level level, Vector3dc a, Vector3dc b) {
        return distanceSquaredWithSubLevels(level, a.x(), a.y(), a.z(), b.x(), b.y(), b.z());
    }

    @Override
    public double distanceSquaredWithSubLevels(Level level, Vector3dc a, double bX, double bY, double bZ) {
        return distanceSquaredWithSubLevels(level, a.x(), a.y(), a.z(), bX, bY, bZ);
    }

    @Override
    public double distanceSquaredWithSubLevels(Level level, Position a, Position b) {
        return distanceSquaredWithSubLevels(level, a.x(), a.y(), a.z(), b.x(), b.y(), b.z());
    }

    @Override
    public double distanceSquaredWithSubLevels(Level level, Position a, double bX, double bY, double bZ) {
        return distanceSquaredWithSubLevels(level, a.x(), a.y(), a.z(), bX, bY, bZ);
    }
}
