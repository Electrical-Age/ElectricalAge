package mods.eln.item.electricalitem;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The face each player last started digging a block from (server): the Mining Drill's 3x3 lies across it
 * (ElectricalPickaxe.onBlockDestroyed), since by the time the block breaks it is gone and nothing says from where.
 */
public final class DrillFaces {
    private DrillFaces() {
    }

    private record Click(long pos, Direction face) {
    }

    private static final Map<UUID, Click> LAST = new ConcurrentHashMap<>();

    /** A left click starting to dig a block: remember its face. */
    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock e) {
        if (e.getLevel().isClientSide() || e.getFace() == null) return;
        if (e.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        LAST.put(e.getEntity().getUUID(), new Click(e.getPos().asLong(), e.getFace()));
    }

    /** GameTests: as a left click on pos from face. */
    public static void rememberForTests(Player p, BlockPos pos, Direction face) {
        LAST.put(p.getUUID(), new Click(pos.asLong(), face));
    }

    /** The axis the dig at pos went along: the face last clicked on pos, else the axis the player looks along most. */
    public static Direction.Axis axis(Player p, BlockPos pos) {
        Click c = LAST.get(p.getUUID());
        if (c != null && c.pos == pos.asLong()) return c.face.getAxis();
        return Direction.getApproximateNearest(p.getLookAngle()).getAxis();
    }

    /** Forget a player (logged out). */
    public static void forget(Player p) {
        LAST.remove(p.getUUID());
    }
}
