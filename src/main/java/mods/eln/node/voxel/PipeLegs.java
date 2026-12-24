package mods.eln.node.voxel;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A pipe route's own earlier legs (the stretches between two clicks) in the way of its later ones: a route that crossed
 * itself, by the lay's own rule, is searched once more so, from the first leg that did on; the legs before stay as they are.
 * The pieces the legs before one lay are in its way, but for a cube of the pipe's own width round the waypoint it starts
 * at, where it goes on from them. Nothing rests on them, so this only takes space away: the server's gate replays such a
 * route in the world as it is.
 */
final class PipeLegs implements JoinLoop.Own<List<long[]>>, Router.Legs {
    private final PipeSpec spec;
    /** The route up to the start of each leg but the first, of the search on or last made. */
    private final List<List<long[]>> starts = new ArrayList<>();
    /** The first leg (0: the route's first) with those before it in its way; 0: none yet. */
    private int from;

    PipeLegs(PipeSpec spec) {
        this.spec = spec;
    }

    @Override
    public JoinLoop.Next next(RoutePlacer.Routed<List<long[]>> r) {
        PipePlacer.Pieces p = PipePlacer.pieces(spec, r.path(), PipePlacer.joins(r));
        if (p.error() != null || Laying.crossings(p.at(), p.parts()).isEmpty()) return JoinLoop.Next.FINE;
        if (from > 0 || starts.isEmpty()) return JoinLoop.Next.NONE;
        from = 1;
        while (from < starts.size() && !crosses(starts.get(from))) from++;
        starts.clear();
        return JoinLoop.Next.AGAIN;
    }

    @Override
    public void afresh() {
        if (from > 0) from = 1;
        starts.clear();
    }

    /** Does the route so far (uncut) cross itself? */
    private boolean crosses(List<long[]> route) {
        PipePlacer.Pieces p = PipePlacer.pieces(spec, PipeRouter.simplify(route), List.of());
        return !Laying.crossings(p.at(), p.parts()).isEmpty();
    }

    @Override
    public PipeRouter.Space of(PipeRouter.Space s, List<long[]> before) {
        starts.add(before);
        if (from == 0 || starts.size() < from) return s;
        PipePlacer.Pieces laid = PipePlacer.pieces(spec, PipeRouter.simplify(before), List.of());
        Map<BlockPos, List<long[]>> own = new HashMap<>();
        for (int i = 0; i < laid.parts().size(); i++) {
            BlockPos b = laid.at().get(i);
            long x = b.getX() * 16L, y = b.getY() * 16L, z = b.getZ() * 16L;
            for (int[] v : laid.parts().get(i).boxes()) own.computeIfAbsent(b, k -> new ArrayList<>()).add(new long[]{x + v[0], y + v[1], z + v[2], x + v[3], y + v[4], z + v[5]});
        }
        long[] p = before.get(before.size() - 1);
        int h = spec.grid() / 2;
        return new PipeRouter.Space() {
            @Override
            public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
                    for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                        for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++)
                            for (long[] o : own.getOrDefault(new BlockPos((int) bx, (int) by, (int) bz), List.of())) {
                                long ax = Math.max(x0, o[0]), ay = Math.max(y0, o[1]), az = Math.max(z0, o[2]);
                                long cx = Math.min(x1, o[3]), cy = Math.min(y1, o[4]), cz = Math.min(z1, o[5]);
                                if (ax >= cx || ay >= cy || az >= cz) continue;
                                boolean round = ax >= p[0] - h && ay >= p[1] - h && az >= p[2] - h && cx <= p[0] + h && cy <= p[1] + h && cz <= p[2] + h;
                                if (!round) return true;
                            }
                return s.blocked(x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean rests(long x0, long y0, long z0, long x1, long y1, long z1) {
                return s.rests(x0, y0, z0, x1, y1, z1);
            }
        };
    }
}
