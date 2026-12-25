package mods.eln.node.voxel;

/**
 * A kit's route between two ends, each maybe on an old run of its kind (JoinRun): the searches made for it and which one is
 * the answer, the same for cables and pipes (CablePlacer.Joined, PipePlacer.Joined), and the server's gate's look at a given
 * route. P: the kind's path.
 * <p>
 * A search may run through the old runs near the joins (free). A route that came back onto or across an old run away from
 * its cut, as after a waypoint, was let by the freed voxels: searched again without them it goes round; through the free
 * cube round the join point it still can, and is refused, not laid over the old run. One with a piece the lay would refuse
 * there (overOld: a riser inside a wide cable beside its line) is searched again with only runs on the old run's own face
 * free to run inside it (onFace; a pipe lies on no face). Each fault is tried once: two searches more at most (three in all), a
 * pipe's one, and none for nearly every route.
 * <p>
 * One that crosses itself is searched again as its kind has it (Own: three times at most for a cable, once for a pipe).
 * If none goes round, the route that crosses itself is the answer, and the preview and the lay say so (Laying.checkAlone);
 * for a pipe, not if the search for a way round ran out of time: then the answer is that.
 * <p>
 * Each search has its own time and all share their job's (SurfaceRouter.within: a click's RoutePlacer.CLICK_BUDGET_MS); one
 * that runs out of it ends the tries.
 */
abstract class JoinLoop<P> {
    /** What to do about a route found: lay it (it doesn't cross itself), search again, or give up; UNKNOWN: give up too,
     *  but as the search ended before it could tell whether there is a way round, with its error for the answer. */
    enum Next { FINE, AGAIN, NONE, UNKNOWN }

    /** A route's own earlier legs (the stretches between two clicks) in the way of its later ones. */
    interface Own<P> {
        /** What to do about the route found; AGAIN: the next search reads its earlier legs from this. */
        Next next(RoutePlacer.Routed<P> r);

        /** ... about a search again that found none (error). */
        default Next none(String error) {
            return Next.NONE;
        }

        /** The world changed (the joins read otherwise): search the whole route again. */
        default void afresh() {
        }
    }

    private final Own<P> own;
    private final boolean faces;
    /** Why a route that crosses an old run it joins is refused. */
    final String crosses;

    /** noun: what it joins ("cable", "pipe"); faces: does it lie on faces, so that it can be kept to the old run's? */
    JoinLoop(String noun, boolean faces, Own<P> own) {
        this.own = own;
        this.faces = faces;
        crosses = "it crosses the " + noun + " it joins";
    }

    /** One try, cut where it leaves the old runs: the route or why not. again: a search was made before it. */
    abstract RoutePlacer.Routed<P> route(boolean free, boolean onFace, boolean again);

    /** Does a route found pass through the old run at either join away from its cut (JoinRun.crosses)? */
    abstract boolean crosses(RoutePlacer.Routed<P> r);

    /** Does it lie on an old run near its joins where the lay would refuse it? */
    boolean overOld(RoutePlacer.Routed<P> r) {
        return false;
    }

    /** A route clear of the old runs, or why it can't join them where it does. */
    RoutePlacer.Routed<P> joining(RoutePlacer.Routed<P> r) {
        return r;
    }

    /** The route to lay, with what the lay is to know of it. */
    RoutePlacer.Routed<P> found(RoutePlacer.Routed<P> r) {
        return r;
    }

    /** The route, or why there is none. */
    final RoutePlacer.Routed<P> search() {
        boolean free = true, onFace = !faces;
        RoutePlacer.Routed<P> crossed = null;   // (the first that crossed itself)
        for (boolean again = false; ; again = true) {
            RoutePlacer.Routed<P> r = route(free, onFace && faces, again);
            boolean crosses = r.error() == null && crosses(r);
            if (crosses || r.error() == null && overOld(r)) {
                if (crosses && free) free = false;
                else if (!onFace) onFace = true;
                else if (free) free = false;
                else return crossed != null ? crossed : new RoutePlacer.Routed<>(this.crosses, 0, null);
                own.afresh();
                continue;
            }
            if (r.error() == null) r = joining(r);
            if (r.error() != null && crossed == null) return r;
            Next next = r.error() != null ? own.none(r.error()) : own.next(r);
            if (next == Next.FINE) return found(r);
            if (next == Next.UNKNOWN) return r;
            if (crossed == null) crossed = r;
            if (next == Next.NONE) return crossed;
        }
    }

    /**
     * A given route (route gives it, or how it breaks the router's rule) looked at by the server's gate: with the old runs
     * freed or not, as a search may have found it either way. The route to lay, or why not: what was wrong with it first.
     * It isn't asked whether it crosses itself (the lay does), nor changed.
     */
    final RoutePlacer.Routed<P> given() {
        String why = null;
        for (boolean free : new boolean[]{true, false}) {
            RoutePlacer.Routed<P> r = route(free, false, false);
            if (r.error() == null) r = crosses(r) || overOld(r) ? new RoutePlacer.Routed<>(crosses, 0, null) : joining(r);
            if (r.error() == null || r.sentence()) return r;
            if (why == null) why = r.error();
        }
        return new RoutePlacer.Routed<>(RoutePlacer.doesntFit(why), 0, null);
    }
}
