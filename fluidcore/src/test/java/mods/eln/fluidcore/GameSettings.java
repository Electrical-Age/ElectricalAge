package mods.eln.fluidcore;

/**
 * The solver as the game sets it (the mod's CoreStep: sub-steps to 1/256 of a step, cut short at the floor) for the length
 * of a try block: {@code try (var _ = new GameSettings()) { ... }}. Whatever the block sets of the switches below, those
 * two too, is back as it was at its end.
 */
final class GameSettings implements AutoCloseable {
    private final int depth = Network.MAX_DEPTH, iters = Network.MAX_ITERS, watch = Network.WATCH_ITS;
    private final boolean cut = Network.CUT_SHORT, chord = Network.CHORD_PREDICT, ahead = Network.HOLD_AHEAD;
    private final double guard = Network.CHORD_GUARD, stall = Network.STALL_OK, crawl = Network.CRAWL_OK, share = Network.BUBBLE_SHARE;
    private final boolean count = MixFluid.COUNT, shrink = MixFluid.SHRINK_STEP, floor = MixFluid.STEP_FLOOR;

    GameSettings() {
        Network.MAX_DEPTH = 8;
        Network.CUT_SHORT = true;
    }

    @Override
    public void close() {
        Network.MAX_DEPTH = depth;
        Network.MAX_ITERS = iters;
        Network.WATCH_ITS = watch;
        Network.CUT_SHORT = cut;
        Network.CHORD_PREDICT = chord;
        Network.HOLD_AHEAD = ahead;
        Network.CHORD_GUARD = guard;
        Network.STALL_OK = stall;
        Network.CRAWL_OK = crawl;
        Network.BUBBLE_SHARE = share;
        MixFluid.COUNT = count;
        MixFluid.SHRINK_STEP = shrink;
        MixFluid.STEP_FLOOR = floor;
    }
}
