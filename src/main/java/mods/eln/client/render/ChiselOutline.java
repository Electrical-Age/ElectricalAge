package mods.eln.client.render;

import mods.eln.node.voxel.ChiselItem;
import mods.eln.node.voxel.Mimic;
import mods.eln.node.voxel.VoxelNodeEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

/**
 * With a chisel in hand: the outline is the brush box (size and shape: cube, flat layer or tunnel through the block)
 * the next left-click would take away, from the same geometry as ChiselItem.carve (ChiselBrush.box).
 */
public final class ChiselOutline {
    private ChiselOutline() {
    }

    public static void onHighlight(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block e) {
        var player = Minecraft.getInstance().player;
        if (player == null || !(player.getMainHandItem().getItem() instanceof ChiselItem)) return;
        var level = Minecraft.getInstance().level;
        var hit = e.getTarget();
        var stack = player.getMainHandItem();
        BlockPos at = ChiselItem.target(hit.getLocation(), hit.getDirection(), true);
        var st = level.getBlockState(at);
        boolean carvable = Mimic.carvable(st) || level.getBlockEntity(at) instanceof VoxelNodeEntity ve && ve.host() != null;
        if (!carvable) return;
        int[] b = ChiselItem.brushBox(hit.getLocation(), hit.getDirection(), ChiselItem.size(stack), ChiselItem.shape(stack), true);
        var shape = Shapes.box(b[0] / 16.0, b[1] / 16.0, b[2] / 16.0, b[3] / 16.0, b[4] / 16.0, b[5] / 16.0);
        Vec3 cam = e.getCamera().getPosition();
        OutlineDraw.shape(e.getPoseStack(), e.getMultiBufferSource(), shape, at.getX() - cam.x, at.getY() - cam.y, at.getZ() - cam.z, 0xC0FF9020);
        e.setCanceled(true);
    }
}
