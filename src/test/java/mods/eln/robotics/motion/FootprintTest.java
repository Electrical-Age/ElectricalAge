package mods.eln.robotics.motion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What a turning robot sweeps, against points of each module's square followed round the turn. */
class FootprintTest {
    static Set<BlockPos> sweep(int x, int z, boolean clockwise) {
        return new Footprint(List.of(new Vec3i(x, 0, z))).turning(BlockPos.ZERO, Direction.NORTH, clockwise);
    }

    static BlockPos b(int x, int z) {
        return new BlockPos(x, 0, z);
    }

    /**
     * Every module place in the 3x3 round the core, both ways: a block reached deeper than the tolerance is in the sweep,
     * and every block in the sweep is reached nearly that deep. The point's depth in a block is found on its own here: by
     * points on the module's rim and a turn in steps of a tenth of a degree.
     */
    @Test
    void sweepMatchesPointsFollowedRound() {
        double slack = 0.02;
        for (int cx = -1; cx <= 1; cx++)
            for (int cz = -1; cz <= 1; cz++) {
                if (cx == 0 && cz == 0) continue;
                for (int sign : new int[]{1, -1}) {
                    double[][] deepest = new double[7][7];
                    for (int i = 0; i <= 900; i++) {
                        double th = sign * Math.toRadians(i / 10.0);
                        for (int k = 0; k < 200; k++) {
                            double e = (k % 50) / 50.0 - 0.5, x = cx, z = cz;
                            switch (k / 50) {
                                case 0 -> { x += e; z -= 0.5; }
                                case 1 -> { x += 0.5; z += e; }
                                case 2 -> { x -= e; z += 0.5; }
                                default -> { x -= 0.5; z -= e; }
                            }
                            double wx = x * Math.cos(th) - z * Math.sin(th), wz = x * Math.sin(th) + z * Math.cos(th);
                            int bx = (int) Math.floor(wx + 0.5), bz = (int) Math.floor(wz + 0.5);
                            double depth = 0.5 - Math.max(Math.abs(wx - bx), Math.abs(wz - bz));
                            deepest[bx + 3][bz + 3] = Math.max(deepest[bx + 3][bz + 3], depth);
                        }
                    }
                    Set<BlockPos> s = sweep(cx, cz, sign > 0);
                    for (int x = -3; x <= 3; x++)
                        for (int z = -3; z <= 3; z++) {
                            double d = deepest[x + 3][z + 3];
                            String where = "module (" + cx + ", " + cz + "), block (" + x + ", " + z + "), " + d + " deep";
                            if (d > Footprint.DIP + slack) assertTrue(s.contains(b(x, z)), where);
                            if (d < Footprint.DIP - slack) assertFalse(s.contains(b(x, z)), where);
                        }
                }
            }
    }

    @Test
    void theSpecsCases() {
        // (halfway round, a module's inner side cuts the corner of the core's own block)
        assertEquals(Set.of(b(0, 0), b(0, -1), b(1, -1), b(1, 0)), sweep(0, -1, true), "ahead to the right side, by the corner");
        assertEquals(Set.of(b(0, 0), b(0, -1), b(-1, -1), b(-1, 0)), sweep(0, -1, false));
        Set<BlockPos> corner = sweep(1, -1, true);   // ahead right to back right
        assertTrue(corner.containsAll(Set.of(b(1, -1), b(1, 0), b(1, 1), b(2, 0), b(2, -1), b(2, 1))), corner.toString());
        assertEquals(6, corner.size(), corner.toString());
        assertEquals(Set.of(BlockPos.ZERO), Footprint.CORE.turning(BlockPos.ZERO, Direction.EAST, true), "the core turns in place");
    }

    /** A mast 16 out ahead swings through a quarter disc: every block the far end's middle passes is in it, in good time. */
    @Test
    void aLongMastAhead() {
        List<Vec3i> l = new java.util.ArrayList<>(List.of(Vec3i.ZERO));
        for (int i = 1; i <= 18; i++) l.add(new Vec3i(0, 0, -i));
        long t0 = System.nanoTime();
        Set<BlockPos> s = new Footprint(l).turning(BlockPos.ZERO, Direction.NORTH, true);
        double ms = (System.nanoTime() - t0) / 1e6;
        for (int i = 0; i <= 9000; i++) {
            double th = Math.toRadians(i / 100.0);
            for (int r = 0; r <= 18; r++) {
                BlockPos p = b((int) Math.round(r * Math.sin(th)), (int) -Math.round(r * Math.cos(th)));
                assertTrue(s.contains(p), "at " + r + ", " + i / 100.0 + " degrees: " + p);
            }
        }
        for (BlockPos p : s) assertTrue(Math.hypot(p.getX(), p.getZ()) < 18.5 + 0.8 && p.getX() >= -1 && p.getZ() <= 1, "in reach: " + p);
        System.out.printf("a mast 18 ahead: %d blocks, %.1f ms%n", s.size(), ms);
        assertTrue(ms < 100, ms + " ms");
    }

    @Test
    void facingTurnsIt() {
        Footprint f = new Footprint(List.of(Vec3i.ZERO, new Vec3i(1, 2, -1)));   // right, up, ahead
        BlockPos at = new BlockPos(10, 64, 10);
        assertEquals(Set.of(at, at.offset(1, 2, -1)), f.at(at, Direction.NORTH));
        assertEquals(Set.of(at, at.offset(1, 2, 1)), f.at(at, Direction.EAST));
        assertEquals(Set.of(at, at.offset(-1, 2, 1)), f.at(at, Direction.SOUTH));
        assertEquals(Set.of(at, at.offset(-1, 2, -1)), f.at(at, Direction.WEST));
        for (Direction d : Direction.Plane.HORIZONTAL) {
            assertTrue(f.turning(at, d, true).containsAll(f.at(at, d)));
            assertTrue(f.turning(at, d, true).containsAll(f.at(at, d.getClockWise())));
            assertTrue(f.turning(at, d, false).containsAll(f.at(at, d.getCounterClockWise())));
        }
    }
}
