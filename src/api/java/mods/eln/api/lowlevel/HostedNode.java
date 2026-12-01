package mods.eln.api.lowlevel;

import mods.eln.api.RelativeFace;
import net.minecraft.core.BlockPos;

/**
 * The node a circuit is hosted at (Circuit.hostAt): EA's presence at the block entity's block, unsaved, for as long as
 * the block entity lasts. Its faces follow the block's facing (a property named facing or horizontal_facing; without
 * one the block counts as facing north), and turning the block reconnects them.
 */
public interface HostedNode {
    BlockPos blockPos();

    /** In the world now: joined (from the tick after hostAt) and not yet retired. */
    boolean hosted();

    /** Retired: the block entity went, and the circuit with it. */
    boolean retired();

    /** Is a cable or EA device linked at face? */
    boolean connected(RelativeFace face);

    /**
     * Tells EA the block was just placed, not loaded with its chunk: the EA cables already ending at its faces are wired
     * to it. EA wires a cable to what it touches only when something is laid or placed, and keeps those links while the
     * chunk comes and goes; hostAt can't tell a placement from a chunk load, so call this from your block's setPlacedBy
     * (on the server, after hostAt; before or after the node joins the world). Without it, a cable already at a face
     * links once a cable is laid to it. Breaking the block undoes the links; unloading it doesn't.
     */
    void placed();
}
