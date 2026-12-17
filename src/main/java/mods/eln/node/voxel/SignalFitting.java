package mods.eln.node.voxel;

import java.util.List;

/**
 * A pipe fitting with a signal: a control or pressure valve's input, a pipe sensor's output (plan #653, Baughn
 * 2026-11-28). Its head (a valve's stem and actuator, a sensor's stem and dial) turns about the pipe and carries one
 * signal pin pointing out along it (Baughn 2026-11-29, Q1: P2): a 2 x 2 stub from the head's end to a tip on the cable
 * lattice, its contact box the voxel just past the tip, as a device's pin (VoxelNode.Pin). A tip on the block's face (a
 * large pipe's fitting at the block's middle) takes a cable in the next block, as a device's pin at a block's edge. A signal cable whose box takes
 * the contact is joined to it (VoxelNode.connectFittings; Q4: every cable touching it). A fitting from a save before
 * the pins is pinless and keeps the old rule (the nearest signal cable in its block, VoxelNode.fittingCable) until a
 * wrench turn or a signal route laid to it gives it its pin (plan option B; Q5).
 */
public interface SignalFitting {
    /** Its point in the block (block voxels, on the pipe's lattice). */
    int x();

    int y();

    int z();

    /** The way its head points (net.minecraft.core.Direction 3D value), across the pipe. */
    int head();

    void head(int dir);

    /** Does it carry a signal (a control or pressure valve, a pipe sensor; not a handwheel valve)? */
    boolean hasSignal();

    /**
     * Is its pin a field bus pin (a fluid bus sensor's): it takes a Field Bus cable, not a signal cable (both sides: the
     * placer and the drawing go by it)?
     */
    default boolean busPin() {
        return false;
    }

    /** Its bus pin's port (server; null: a signal pin, or the client). */
    default mods.eln.bus.BusPort busPort() {
        return null;
    }

    /** The connection mask of the cables its pin takes (NodeBase.compareConnectionMask): a bus cable's or a signal cable's. */
    default int pinMask() {
        return busPin() ? mods.eln.node.NodeBase.maskRs485 : mods.eln.node.NodeBase.maskElectricalGate;
    }

    /** What its pin is for, as the player reads it pointing at it (PortAt; translated). */
    default String portLabel() {
        return mods.eln.node.PortLabels.SIGNAL;
    }

    /** Has it its pin (false: an old fitting on the nearest-cable rule)? Only fittings with a signal have one. */
    boolean pinned();

    void pinned(boolean pin);

    /** An old pinless fitting's cable: the id of a piece of the signal cable the nearest-cable rule chose for it, kept
     *  (and saved; since 2026-12-02 no rule chooses one: kept for older versions, handed on with its stored joint); -1: none. */
    int wire();

    void wire(int piece);

    /** How far its head reaches from its point (voxels): where the pin starts. */
    int headEnd();

    /** Its boxes with the head toward dir, and its pin if pinned, not clamped to the block (to test that they fit). */
    List<int[]> boxesToward(int dir, boolean pin);

    /** Its pin: {tip x, y, z}, the pin's box and its contact box (block voxels), or null if it has none. */
    default int[][] pin() {
        return hasSignal() && pinned() ? pinToward(head()) : null;
    }

    /** The pin it would have with its head toward dir. */
    default int[][] pinToward(int dir) {
        return pinAt(x(), y(), z(), dir, headEnd());
    }

    /** Is a pin's contact past the block's face (its tip on the face toward dir: a large pipe's fitting at the middle),
     *  so the cable it takes is in the neighbouring block? */
    static boolean across(int[][] pin) {
        int[] c = pin[2];
        for (int a = 0; a < 3; a++) if (c[a] < 0 || c[a + 3] > 16) return true;
        return false;
    }

    /** Voxels from a fitting's point to its pin's tip for a head reaching headEnd: past the head, on the 2-voxel cable
     *  lattice (the point is on the pipe's 4-voxel lattice, so the tip is a lattice point). */
    static int tipDistance(int headEnd) {
        int t = headEnd + 1;
        return t + (t & 1);
    }

    /** The pin of a head reaching headEnd from (x, y, z) toward dir: {tip}, its box (2 x 2 across, from the head's end to
     *  the tip) and its contact (2 x 2, one voxel past the tip). */
    static int[][] pinAt(int x, int y, int z, int dir, int headEnd) {
        int a = CableRouter.axis(dir), sg = dir % 2 == 1 ? 1 : -1, d = tipDistance(headEnd);
        int[] c = {x, y, z};
        int[] tip = c.clone();
        tip[a] += sg * d;
        int[] box = new int[6], contact = new int[6];
        for (int i = 0; i < 3; i++) {
            if (i == a) continue;
            box[i] = contact[i] = c[i] - 1;
            box[i + 3] = contact[i + 3] = c[i] + 1;
        }
        box[a] = sg > 0 ? c[a] + headEnd : tip[a];
        box[a + 3] = sg > 0 ? tip[a] : c[a] - headEnd;
        contact[a] = sg > 0 ? tip[a] : tip[a] - 1;
        contact[a + 3] = contact[a] + 1;
        return new int[][]{tip, box, contact};
    }

    /** The four ways a head may point across a pipe along axis, a quarter turn apart in order (the wrench's order). */
    static int[] round(int axis) {
        return switch (axis) {
            case 0 -> new int[]{1, 3, 0, 2};   // (along x: up, south, down, north)
            case 1 -> new int[]{5, 3, 4, 2};   // (upright: east, south, west, north)
            default -> new int[]{1, 5, 0, 4};  // (along z: up, east, down, west)
        };
    }

    /** The order a head's way is chosen in when it is fitted (Baughn 2026-11-29, Q2: toward a surface a cable can come
     *  from, down first): down, the two sides, up; on an upright pipe the four sides, east first (the old head's way). */
    static int[] preference(int axis) {
        return switch (axis) {
            case 0 -> new int[]{0, 2, 3, 1};
            case 1 -> new int[]{5, 4, 3, 2};
            default -> new int[]{0, 4, 5, 1};
        };
    }
}
