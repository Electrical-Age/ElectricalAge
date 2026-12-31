package mods.eln.trailer;

import mods.eln.Eln;
import mods.eln.bed.PlotGrid;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Direction;
import mods.eln.node.NodeManager;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeItem;
import mods.eln.quadbike.PowerPostElement;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

/**
 * The socket in a trailer's headboard: a Vehicle Power Post in the edge of its plot, before the middle of the deck's front row,
 * its back to that. It takes no place on the deck, and a cable or machine there connects to it. The bike in front feeds it
 * (QuadBike.feedPost). It is part of the trailer: nobody can take it or turn it (PowerPostElement.isSocket).
 */
public final class HeadboardSocket {
    private HeadboardSocket() {
    }

    public static BlockPos at(int plot) {
        return PlotGrid.anchor(plot).offset(0, 1, PlotGrid.MAX_Z + 1);
    }

    static @Nullable PowerPostElement of(ServerLevel l, int plot) {
        return NodeManager.instance.getTransparentNodeFromCoordinate(new Coordonate(at(plot), l)) instanceof PowerPostElement p ? p : null;
    }

    /** Put it in where it is missing (blown up, or the trailer is new); a burnt one only if afresh. */
    static void fit(ServerLevel l, int plot, boolean afresh) {
        ChunkPos c = PlotGrid.chunk(plot);
        if (l.getChunkSource().getChunkNow(c.x(), c.z()) == null) return;
        BlockPos at = at(plot);
        PowerPostElement had = of(l, plot);
        var item = (TransparentNodeItem) Eln.findItemStack("48V Vehicle Power Post").getItem();
        if (had != null && l.getBlockState(at).is(item.block()) && !(afresh && had.isBurnt())) return;
        takeOut(l, plot);
        item.set(l, at, Direction.ZP);
    }

    static void takeOut(ServerLevel l, int plot) {
        BlockPos at = at(plot);
        l.removeBlock(at, false);
        if (NodeManager.instance.getNodeFromCoordonate(new Coordonate(at, l)) instanceof TransparentNode n) n.onBreakBlock();   // (one whose block went without it)
    }
}
