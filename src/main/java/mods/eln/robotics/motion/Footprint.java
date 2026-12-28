package mods.eln.robotics.motion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The blocks a robot takes up, as offsets from its core while it faces north (x to its right, -z ahead), and the blocks
 * it passes through as it turns. It never tips, so y is always up.
 */
public final class Footprint {
    /** The core alone. */
    public static final Footprint CORE = new Footprint(Set.of(Vec3i.ZERO));
    /**
     * How deep into a block a turning robot may dip without being stopped by it (blocks): the corner of a module beside
     * the core swings 0.08 past the 3x3 square.
     */
    public static final double DIP = 0.1;
    /** A turn is followed in steps that move no part of it further than this (blocks). */
    private static final double STEP = 0.02;

    private final Set<Vec3i> cells;
    /** The offsets a quarter turn passes through, from facing north: clockwise (seen from above), and the other way; worked out when asked for. */
    private @Nullable Set<Vec3i> right, left;

    public Footprint(Collection<Vec3i> cells) {
        this.cells = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(cells));
    }

    public Set<Vec3i> cells() {
        return cells;
    }

    /** The blocks it takes up with its core here. */
    public Set<BlockPos> at(BlockPos core, Direction facing) {
        return place(cells, core, facing);
    }

    /** The blocks a quarter turn from facing passes through, its first and last included. */
    public Set<BlockPos> turning(BlockPos core, Direction facing, boolean clockwise) {
        if (clockwise) return place(right == null ? right = sweep(1) : right, core, facing);
        return place(left == null ? left = sweep(-1) : left, core, facing);
    }

    private static Set<BlockPos> place(Set<Vec3i> offsets, BlockPos core, Direction facing) {
        Set<BlockPos> out = new LinkedHashSet<>();
        for (Vec3i c : offsets) out.add(core.offset(turned(c, facing)));
        return out;
    }

    /** An offset of a robot facing north, as it lies when it faces this way. */
    public static Vec3i turned(Vec3i c, Direction facing) {
        return switch (facing) {
            case EAST -> new Vec3i(-c.getZ(), c.getY(), c.getX());
            case SOUTH -> new Vec3i(-c.getX(), c.getY(), -c.getZ());
            case WEST -> new Vec3i(c.getZ(), c.getY(), -c.getX());
            default -> c;
        };
    }

    /**
     * The offsets a quarter turn passes through deeper than DIP. The core's own column turns in place (its modules are
     * built to clear their neighbours), so it takes only itself.
     */
    private Set<Vec3i> sweep(int sign) {
        Set<Vec3i> out = new LinkedHashSet<>(cells);
        Map<Long, Set<Vec3i>> columns = new HashMap<>();   // (what a column passes doesn't depend on its height)
        for (Vec3i c : cells) {
            int cx = c.getX(), cz = c.getZ();
            if (cx == 0 && cz == 0) continue;
            for (Vec3i p : columns.computeIfAbsent((long) cx << 32 | cz & 0xFFFFFFFFL, k -> passed(cx, cz, sign))) out.add(new Vec3i(p.getX(), c.getY(), p.getZ()));
        }
        return java.util.Collections.unmodifiableSet(out);
    }

    /** The squares that the unit square at (cx, cz), turned a quarter about the origin, reaches deeper than DIP into. */
    private static Set<Vec3i> passed(int cx, int cz, int sign) {
        Set<Vec3i> out = new LinkedHashSet<>();
        int steps = (int) Math.ceil(Math.PI / 2 * (Math.hypot(cx, cz) + 0.71) / STEP);
        for (int i = 0; i <= steps; i++) {
            double th = sign * Math.PI / 2 * i / steps, cos = Math.cos(th), sin = Math.sin(th);
            // (x right, z back: a turn clockwise seen from above takes +x to +z)
            double mx = cx * cos - cz * sin, mz = cx * sin + cz * cos;
            int x0 = (int) Math.round(mx), z0 = (int) Math.round(mz);
            for (int x = x0 - 1; x <= x0 + 1; x++)
                for (int z = z0 - 1; z <= z0 + 1; z++)
                    if (overlap(mx - x, mz - z, cos, sin)) out.add(new Vec3i(x, 0, z));
        }
        return out;
    }

    /**
     * Do a unit square turned by (cos, sin), its middle (dx, dz) from an upright one's, and that one less DIP all round
     * overlap (by the separating axis test: apart along a side's direction of either)?
     */
    private static boolean overlap(double dx, double dz, double cos, double sin) {
        double a = Math.abs(cos), b = Math.abs(sin), turned = 0.5 * (a + b), core = 0.5 - DIP;
        if (Math.abs(dx) >= turned + core || Math.abs(dz) >= turned + core) return false;
        double u = Math.abs(dx * cos + dz * sin), v = Math.abs(-dx * sin + dz * cos), r = 0.5 + core * (a + b);
        return u < r && v < r;
    }
}
