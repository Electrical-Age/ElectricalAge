package mods.eln.node.voxel;

/**
 * Which way a fitting placed on a pipe points, by the player (Baughn 2026-12-02): toward the player if that way is
 * free, else a way across the line to the player, pointing away only as a last resort. Ways are voxel directions
 * (0 down, 1 up, 2 north, 3 south, 4 west, 5 east; MC's 3D data value), as SignalFitting's.
 */
final class Facing {
    private Facing() {
    }

    /** One voxel along each way. */
    static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    /** How much way points at the player, -1..1: the cosine to toward (any length; zero length: 0). */
    static double toward(int way, double[] toward) {
        double len = Math.sqrt(toward[0] * toward[0] + toward[1] * toward[1] + toward[2] * toward[2]);
        if (len == 0) return 0;
        int[] s = STEP[way];
        return (s[0] * toward[0] + s[1] * toward[1] + s[2] * toward[2]) / len;
    }

    /**
     * The ways, best first for a player in direction toward (from the fitting's point to the eye): most toward first,
     * away last; equal ways keep their given order (the caller's preference, so nothing flickers). toward null (no
     * player: a GameTest, a fake player) or zero length: the ways as given.
     */
    static int[] byPlayer(int[] ways, double[] toward) {
        if (toward == null) return ways;
        Integer[] boxed = new Integer[ways.length];
        for (int i = 0; i < ways.length; i++) boxed[i] = ways[i];
        java.util.Arrays.sort(boxed, (a, b) -> Double.compare(toward(b, toward), toward(a, toward)));   // (stable)
        int[] out = new int[ways.length];
        for (int i = 0; i < ways.length; i++) out[i] = boxed[i];
        return out;
    }

    /** How a way stands to the player: 0 toward (within 60 degrees), 2 away (likewise), 1 across; 1 for no player. */
    static int tier(int way, double[] toward) {
        if (toward == null) return 1;
        double c = toward(way, toward);
        return c > 0.5 ? 0 : c < -0.5 ? 2 : 1;
    }

    /** From block voxel point (x, y, z) of the node at c to the eye (world), in voxels; null if no eye. */
    static double[] toEye(net.minecraft.world.phys.Vec3 eye, mods.eln.misc.Coordonate c, int x, int y, int z) {
        if (eye == null) return null;
        return new double[]{eye.x * 16 - (c.x * 16.0 + x), eye.y * 16 - (c.y * 16.0 + y), eye.z * 16 - (c.z * 16.0 + z)};
    }
}
