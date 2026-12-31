package mods.eln.client.render;

import mods.eln.node.voxel.KitItem;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** With a cable or pipe kit in hand: the preview of the next click (node.voxel.KitPreview), green if it would work. */
public final class KitOutline {
    private KitOutline() {
    }

    private static volatile List<int[]> boxes = List.of();
    private static volatile int state = 1;

    public static void read(DataInputStream in) throws IOException {
        int k = in.readByte();   // (0 won't work, 1 works, 2 connects to a machine: KitPreview.send)
        int n = in.readShort();
        List<int[]> l = new ArrayList<>(n);
        for (int i = 0; i < n; i++) l.add(new int[]{in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt()});
        // (a cable or pipe route being laid is previewed by the client itself, G4: a server outline still on its way is old;
        // decided by the plan and kit now, not the preview's last tick: after a lay the server's outline is current)
        var p = Minecraft.getInstance().player;
        if (p != null && mods.eln.node.voxel.ClientRoutePreview.owns(p, mods.eln.client.RouteClient.plan())) return;
        state = k;
        boxes = l;
        // (the route debug kit: say when this outline is first drawn; RouteDebug)
        if (in.available() > 0 && in.readByte() == 1) debugArrived = System.nanoTime();
    }

    private static volatile long debugArrived;

    /** The client's own preview (RoutePreviewClient): state as read(), boxes in world voxels. */
    public static void show(int k, List<int[]> bs) {
        state = k;
        boxes = List.copyOf(bs);
    }

    public static void onExtract(ExtractBlockOutlineRenderStateEvent e) {
        var player = Minecraft.getInstance().player;
        List<int[]> bs = boxes;
        if (player == null || bs.isEmpty() || !(player.getMainHandItem().getItem() instanceof KitItem
            || player.getMainHandItem().getItem() instanceof mods.eln.node.voxel.ToolbagItem)) return;   // (cable and pipe kits, the Toolbag)
        int st = state;
        int color = st == 2 ? 0xE040D8FF : st == 1 ? 0xC040FF60 : 0xC0FF4040;   // (cyan: into a machine's port)
        long arrived = debugArrived;
        if (arrived != 0) {
            debugArrived = 0;
            long ms = (System.nanoTime() - arrived) / 1_000_000;
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[route debug] outline drawn " + ms + " ms after its packet came"));
        }
        int[] first = bs.get(0);
        var on = dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(player.level(), first[0] >> 8, first[2] >> 8);
        var deck = on instanceof dev.ryanhcode.sable.companion.ClientSubLevelAccess c ? c.renderPose(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true)) : null;
        e.addCustomRenderer((state, collector, pose, lrs) -> {
            Vec3 cam = lrs.cameraRenderState.pos;
            for (int[] b : bs) {
                pose.pushPose();
                if (deck == null) pose.translate(b[0] / 16.0 - cam.x, b[1] / 16.0 - cam.y, b[2] / 16.0 - cam.z);
                else {
                    // (on a trailer: where its deck is drawn)
                    var at = deck.position();
                    var about = deck.rotationPoint();
                    pose.translate(at.x() - cam.x, at.y() - cam.y, at.z() - cam.z);
                    pose.rotate(new org.joml.Quaternionf(deck.orientation()));
                    pose.translate(b[0] / 16.0 - about.x(), b[1] / 16.0 - about.y(), b[2] / 16.0 - about.z());
                }
                collector.submitShapeOutline(pose, Shapes.box(0, 0, 0, (b[3] - b[0]) / 16.0, (b[4] - b[1]) / 16.0, (b[5] - b[2]) / 16.0),
                    VoxelOutline.lines(), color, 2.5f, false);
                pose.popPose();
            }
            return false;   // (and the block's own outline)
        });
    }
}
