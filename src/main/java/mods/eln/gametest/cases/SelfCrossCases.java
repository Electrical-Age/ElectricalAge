package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CableKitItem;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.ClientRoutePreview;
import mods.eln.node.voxel.KitPreview;
import mods.eln.node.voxel.KitSupply;
import mods.eln.node.voxel.RoutePlacer;
import mods.eln.node.voxel.Rests;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Cable routes that come back over their own earlier part (OwnLegs, #687): clicked with a kit as a player does, the route
 * goes over or round it, and what the preview says is what the click lays and charges, routed by the server or sent by the
 * client. One with no way round is refused as before: "the route crosses itself".
 */
public final class SelfCrossCases {
    private SelfCrossCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), HV = CablePart.tierOf("High Voltage Cable"), SIG = CablePart.tierOf("Signal Cable");

    public static void addTo(List<TestCase> cases) {
        for (boolean client : new boolean[]{false, true}) {
            // (the floor, the top of a signal cable, its top further on, the floor: a cable wider than the signal cable has
            // no hold along its top, and one crossing it in the air can't turn there)
            cases.add(new Loop("hv_over_a_signal_cable", client, HV, true, true, new int[]{48, 0, 21}, new int[]{72, 3, 21}, new int[]{72, 3, 50}, new int[]{96, 0, 50}));
            cases.add(new Loop("over_its_first_leg", client, LV, true, false, new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 88}, new int[]{56, 0, 8}));
            cases.add(new Loop("round_its_first_leg", client, LV, false, false, new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 88}, new int[]{56, 0, 8}));
        }
        cases.add(new Loop("no_way_round", false, LV, true, false, new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 40}));
    }

    static final class Loop implements TestCase {
        final String row;
        /** The client's route sent with the last click (else the server routes it). */
        final boolean client;
        final int tier;
        final boolean rests, signal;
        final int[][] clicks;   // (voxels from block (1, 1, 1))
        String preview = "", sent = "", after = "", error = "";
        int charged;
        final List<String> fails = new ArrayList<>();

        Loop(String row, boolean client, int tier, boolean rests, boolean signal, int[]... clicks) {
            this.row = row;
            this.client = client;
            this.tier = tier;
            this.rests = rests;
            this.signal = signal;
            this.clicks = clicks;
        }

        public String id() {
            return "route_" + row + (client ? "_client" : "");
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public int floorDepth() {
            return 10;
        }

        void check(boolean ok, String what) {
            if (!ok) fails.add(what);
        }

        public void build(TestContext c) {
            var p = c.player();
            boolean was = Rests.enabled;
            Rests.enabled = rests;
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            RoutePlacer.forget(p.getUUID());
            KitPreview.forget(p.getUUID());
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, CableKitItem.kit(tier, 1024));
            var kit = KitSupply.of(p.getMainHandItem());
            try {
                if (signal) for (int z = 0; z <= 8; z++) RestCases.place(c, c.at(5, 1, z), new CablePart(SIG, null, 0, new int[]{8, 0, 0, 8, 0, 16}));
                for (int[] at : clicks) click(c, p, kit, at);
                int[] last = clicks[clicks.length - 1];
                Vec3 hit = hit(c, last);
                preview = String.valueOf(KitPreview.previewForTests(p, kit, on(c, last), Direction.UP, hit));
                if (client) {
                    KitPreview.Answer a = ClientRoutePreview.answerForTests(c.level(), p, on(c, last), Direction.UP, hit);
                    sent = a == null ? "none" : a.message();
                    if (a != null && a.raw() != null) RouteClientClickCases.PreviewCase.send(p, a);
                }
                int before = kit.length();
                KitPreview.clearNoteForTests(p.getUUID());
                click(c, p, kit, last);
                after = "active " + RoutePlacer.active(p.getUUID()) + ", " + KitPreview.lastNoteForTests(p.getUUID());
                charged = before - kit.length();
                if (row.equals("no_way_round")) check(charged == 0 && laid(c).isEmpty(), "nothing charged or laid");
                if (row.equals("over_its_first_leg")) overItself(c);
                if (row.equals("round_its_first_leg")) check(laid(c).stream().noneMatch(CablePart::resting), "no piece rests on another");
            } catch (RuntimeException | java.io.IOException e) {
                error = String.valueOf(e);
            } finally {
                Rests.enabled = was;
                RoutePlacer.forget(p.getUUID());
                KitPreview.forget(p.getUUID());
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }

        static Vec3 hit(TestContext c, int[] at) {
            return Vec3.atLowerCornerOf(c.at(1, 1, 1)).add(at[0] / 16.0, at[1] / 16.0, at[2] / 16.0);
        }

        static BlockPos on(TestContext c, int[] at) {
            return c.at(1 + at[0] / 16, at[1] == 0 ? 0 : 1, 1 + at[2] / 16);
        }

        static void click(TestContext c, net.minecraft.server.level.ServerPlayer p, KitSupply kit, int[] at) {
            c.kitClick(p, kit, on(c, at), Direction.UP, hit(c, at), false);
        }

        /** Every piece of the cable laid. */
        List<CablePart> laid(TestContext c) {
            List<BlockPos> all = new ArrayList<>();
            for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) for (int y = 1; y < 3; y++) all.add(c.at(x, y, z));
            return RestCases.pieces(c, tier, all.toArray(new BlockPos[0]));
        }

        /** Where the last leg crosses the first it lies on it, joined to it nowhere, and falls when it is taken away. */
        void overItself(TestContext c) {
            BlockPos b = c.at(4, 1, 3);
            List<CablePart> here = RestCases.pieces(c, tier, b);
            CablePart under = here.stream().filter(x -> x.onBlockFace() && x.points[0] == 0 && x.points[3] == 16).findFirst().orElse(null);
            List<CablePart> over = here.stream().filter(CablePart::resting).toList();
            check(under != null && !over.isEmpty(), "the first leg straight through the block, the last resting on it: "
                + here.stream().map(x -> java.util.Arrays.toString(x.points)).toList());
            if (under == null || over.isEmpty()) return;
            for (CablePart o : here) if (o != under) check(!RestCases.jointTo(o, under) && !RestCases.jointTo(under, o), "no joint between them: " + java.util.Arrays.toString(o.points));
            VoxelNode v = c.voxelByEntity(b);
            v.playerAskToBreakPart(c.player(), v.parts.indexOf((VoxelPart) under));
            check(RestCases.pieces(c, tier, b).stream().noneMatch(CablePart::resting), "what lay on it fell with it");
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", error.isEmpty(), error);
            if (row.equals("no_way_round")) {
                c.check(id() + ": the preview says the route crosses itself", preview.startsWith("Can't lay: the route crosses itself"), preview);
                c.check(id() + ": the click is refused the same way", after.startsWith("active true, Can't lay: the route crosses itself"), after);
                for (String f : fails) c.check(id() + ": " + f, false, f);
                return;
            }
            c.check(id() + ": the preview shows a route", preview.startsWith("Cable: "), preview);
            if (client) c.check(id() + ": the client's preview says the same", sent.equals(preview), sent + " / " + preview);
            c.check(id() + ": the click lays it", after.startsWith("active false"), after);
            String blocks = preview.replaceAll("Cable: ([0-9.]+) blocks.*", "$1");
            c.check(id() + ": charged the length the preview said", preview.startsWith("Cable: ") && Math.abs(Double.parseDouble(blocks) * 16 - charged) <= 0.8 + 1e-6, preview + ", charged " + charged);
            for (String f : fails) c.check(id() + ": " + f, false, f);
        }
    }
}
