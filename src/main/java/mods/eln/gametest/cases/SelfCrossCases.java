package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CableKitItem;
import mods.eln.node.voxel.CableLinks;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CableShape;
import mods.eln.node.voxel.ClientRoutePreview;
import mods.eln.node.voxel.KitPreview;
import mods.eln.node.voxel.KitSupply;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.PipePlacer;
import mods.eln.node.voxel.RoutePlacer;
import mods.eln.node.voxel.RouteSync;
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
 * goes over or round it, joined only along itself (not to an earlier part it touches), and what the preview says is what the click lays and charges, routed by the server or sent by the
 * client. One with no way round is refused as before: "the route crosses itself".
 * And pipe routes that do (PipeLegs), clicked too: over or round their first leg, or refused where there is no way
 * (PipeLoop).
 */
public final class SelfCrossCases {
    private SelfCrossCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), HV = CablePart.tierOf("High Voltage Cable"), VHV = CablePart.tierOf("Very High Voltage Cable"), SIG = CablePart.tierOf("Signal Cable");

    static final int SOUTH = Direction.SOUTH.get3DDataValue();

    public static void addTo(List<TestCase> cases) {
        cases.add(new ManyWaypoints());
        cases.add(new CableRing());
        for (int tier : new int[]{SIG, LV, HV}) for (boolean over : new boolean[]{false, true}) cases.add(new GivesBack(tier, over));
        for (boolean client : new boolean[]{false, true}) {
            // (the floor, the top of a signal cable, its top further on, the floor: a cable wider than the signal cable has
            // no hold along its top, and one crossing it in the air can't turn there)
            cases.add(new Loop("hv_over_a_signal_cable", client, HV, true, true, new int[]{48, 0, 21}, new int[]{72, 3, 21}, new int[]{72, 3, 50}, new int[]{96, 0, 50}));
            cases.add(new Loop("over_its_first_leg", client, LV, true, false, new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 88}, new int[]{56, 0, 8}));
            cases.add(new Loop("over_its_first_leg_signal", client, SIG, true, false, new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 88}, new int[]{56, 0, 8}));
            cases.add(new Loop("round_its_first_leg", client, LV, false, false, new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 88}, new int[]{56, 0, 8}));
            cases.add(new Loop("no_way_round", client, LV, true, false, new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 40}));
            // (a one-voxel cable comes down flat against its first leg; and an end near a block's edge)
            cases.add(new Loop("no_way_round_signal", client, SIG, true, false, new int[]{8, 0, 40}, new int[]{72, 0, 40}, new int[]{72, 0, 72}, new int[]{40, 0, 72}, new int[]{40, 0, 40}));
            cases.add(new Loop("no_way_round_edge", client, HV, true, false, new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{50, 0, 88}, new int[]{50, 0, 40}));
        }
        for (boolean client : new boolean[]{false, true}) {
            cases.add(new PipeLoop(client, "over_its_first_leg", "Pipe: ", new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 88}, new int[]{56, 0, 8}));
            cases.add(new PipeLoop(client, "over_its_first_leg_and_on", "Pipe: ", new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 88}, new int[]{56, 0, 8},
                new int[]{120, 0, 8}));
            cases.add(new PipeLoop(client, "over_its_first_leg_xl", "Pipe: ", 2, new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 88}, new int[]{56, 0, 8}));
            // (from an oil pump's flange, half a step off the lattice: an extra-large pipe hops over its stub there with no gap between)
            cases.add(new PipeLoop(client, "over_its_port_xl", "Pipe: ", 2, new int[]{16, 6, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{20, 0, 88}, new int[]{20, 0, 8}));
            // (a click a quarter block back, in the block of the last: it would turn round there and end on itself, all one piece)
            for (int tier : new int[]{0, 2})
                cases.add(new PipeLoop(client, "back_in_its_block" + (tier == 2 ? "_xl" : ""), "Can't lay: the route crosses itself at ", tier, new int[]{8, 0, 40}, new int[]{72, 0, 40}, new int[]{68, 0, 40}));
            // (... in the block of the old pipe it starts on: along the floor it comes back over that pipe)
            cases.add(new PipeLoop(client, "back_in_its_joins_block", "Can't reach: it crosses the pipe it joins", new int[]{72, 5, 40}, new int[]{72, 0, 44}, new int[]{76, 0, 44}, new int[]{72, 0, 44}));
            // (a waypoint a quarter block on, then back: beside that step, not over it)
            for (int tier : new int[]{0, 2})
                cases.add(new PipeLoop(client, "back_past_a_step" + (tier == 2 ? "_xl" : ""), "Pipe: ", tier, new int[]{8, 0, 40}, new int[]{72, 0, 40}, new int[]{72, 0, 44}, new int[]{72, 0, 8}));
            cases.add(new PipeLoop(client, "onto_its_first_leg", "Can't lay: the route crosses itself at ", new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 40}));
            cases.add(new PipeLoop(client, "beside_its_first_leg", "Pipe: ", new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 56}, new int[]{8, 0, 56}));
        }
        // (the last leg straight across a trench whose wall, right under the edge, the first runs along: it could cross the
        // air there without it, but lies on it)
        for (boolean client : new boolean[]{false, true})
            cases.add(new Loop("over_its_leg_in_a_trench", client, VHV, true, false, new int[]{8, 14, 32, SOUTH}, new int[]{104, 14, 32, SOUTH}, new int[]{104, 16, 24},
                new int[]{56, 16, 24}, new int[]{56, 16, 60}));
        // (the last leg flat against the first across a block face, z 48: the two bodies touch there, the route joins nothing)
        for (String when : new String[]{"", "_frozen", "_frozen_there", "_then_edited"})
            cases.add(new Loop("beside_its_first_leg" + when, false, VHV, false, false, new int[]{8, 0, 46}, new int[]{104, 0, 46}, new int[]{104, 0, 88},
                new int[]{72, 0, 88}, new int[]{72, 0, 50}, new int[]{8, 0, 50}));
    }

    /** A cable route takes a waypoint for every block of a full kit and no more; the click past that says so. */
    static final class ManyWaypoints implements TestCase {
        int got;
        String note = "", preview = "", client = "", again = "";

        public String id() {
            return "route_waypoints_at_most";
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

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.SURVIVAL, () -> clicks(c));
        }

        void clicks(TestContext c) {
            var p = c.player();
            RoutePlacer.forget(p.getUUID());
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, CableKitItem.kit(SIG, 1024));
            var kit = KitSupply.of(p.getMainHandItem());
            try {
                // (up and down the floor, 8 voxels a click)
                for (int i = 0; i < 68; i++) {
                    int line = i / 14, x = 8 + 8 * (line % 2 == 0 ? i % 14 : 13 - i % 14);
                    KitPreview.clearNoteForTests(p.getUUID());
                    Loop.click(c, p, kit, new int[]{x, 0, 8 + 16 * line});
                }
                got = RoutePlacer.waypoints(p.getUUID());
                note = String.valueOf(KitPreview.lastNoteForTests(p.getUUID()));
                int[] at = {80, 0, 72}, last = {72, 0, 72};   // (a new spot; the 64th waypoint's)
                preview = String.valueOf(KitPreview.previewForTests(p, kit, Loop.on(c, at), Direction.UP, Loop.hit(c, at)));
                KitPreview.Answer a = ClientRoutePreview.answerForTests(c.level(), p, Loop.on(c, at), Direction.UP, Loop.hit(c, at));
                client = a == null ? "none" : a.ok() + " " + a.message();
                again = String.valueOf(KitPreview.previewForTests(p, kit, Loop.on(c, last), Direction.UP, Loop.hit(c, last)));
            } finally {
                RoutePlacer.forget(p.getUUID());
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": 64 waypoints taken", got == 64, got + ", " + note);
            c.check(id() + ": the next is refused, saying why", note.contains("at most 64 waypoints"), note);
            c.check(id() + ": the preview says the same, the client's too", preview.equals(note) && client.equals("false " + note), "preview: " + preview + "; client's: " + client);
            c.check(id() + ": the route can still be ended at the last one", again.endsWith("open end"), again);
        }
    }

    /** Every piece of a route broken in survival: the kits dropped hold what it cost, one that climbs over its own first leg too. */
    static final class GivesBack implements TestCase {
        final int tier;
        final boolean over;
        int charged, back;
        String note = "";

        GivesBack(int tier, boolean over) {
            this.tier = tier;
            this.over = over;
        }

        public String id() {
            return "route_gives_back" + (over ? "_over_itself_" : "_") + (tier == SIG ? "signal" : tier == LV ? "lv" : "hv");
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

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.SURVIVAL, () -> clicks(c));
        }

        void clicks(TestContext c) {
            var p = c.player();
            boolean was = Rests.enabled;
            Rests.enabled = true;
            RoutePlacer.forget(p.getUUID());
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, CableKitItem.kit(tier, 1024));
            var kit = KitSupply.of(p.getMainHandItem());
            try {
                List<int[]> clicks = new ArrayList<>(List.of(new int[]{8, 0, 40}, new int[]{104, 0, 40}, new int[]{104, 0, 88}, new int[]{56, 0, 88}));
                clicks.add(over ? new int[]{56, 0, 12} : new int[]{56, 0, 56});
                clicks.add(clicks.get(clicks.size() - 1));
                for (int[] at : clicks) Loop.click(c, p, kit, at);
                charged = 1024 - kit.length();
                // (the block where it crosses first, its lowest piece first: what lies on it falls)
                List<BlockPos> all = Loop.blocks(c);
                all.remove(c.at(4, 1, 3));
                all.add(0, c.at(4, 1, 3));
                for (BlockPos b : all)
                    while (c.voxelByEntity(b) != null && !c.voxelByEntity(b).parts.isEmpty()) {
                        VoxelNode v = c.voxelByEntity(b);
                        CablePart k = (CablePart) v.parts.get(0);
                        int before = dropped(c);
                        boolean empty = v.playerAskToBreakPart(p, 0);
                        note += b.subtract(c.at(0, 0, 0)).toShortString() + " " + k.length() + ": " + (dropped(c) - before) + "; ";
                        if (empty) {
                            c.level().removeBlock(b, false);
                            break;
                        }
                    }
                back = dropped(c);
            } finally {
                Rests.enabled = was;
                RoutePlacer.forget(p.getUUID());
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }

        private static int dropped(TestContext c) {
            int n = 0;
            for (var e : c.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(c.at(0, 0, 0)).expandTowards(10, 5, 10)))
                n += KitSupply.of(e.getItem()).length() * e.getItem().getCount();
            return n;
        }

        public void measure(TestContext c) {
            c.check(id() + ": laid", charged > 0, "charged " + charged);
            c.check(id() + ": all of it comes back", back == charged, "charged " + charged + ", back " + back + ": " + note);
        }
    }

    /**
     * A pipe route led over its own first leg goes round it: its last point is a waypoint, the route goes on from it, and
     * what the preview says is what is laid. One that ends on its first leg has no way, and is refused at that point already:
     * by the preview, and by the click in the same words, which takes no waypoint there, so the route can still be ended.
     */
    static final class PipeLoop implements TestCase {
        final String row;
        /** What the preview says, ahead of the block it names. */
        final String says;
        /** The last clicks come with what the client's preview says there: its route, or its refusal (else the server routes them). */
        final boolean client;
        final int tier;
        final int[][] clicks;   // (voxels from block (1, 1, 1), on the floor)
        String aim = "", first = "", again = "", after = "", error = "";
        int taken, charged, blocks;
        /** Over a port: the two legs there, and whether they are one run, before and after the route is cut between them. */
        String legs = "", over = "";
        boolean flat, whole, cut;

        PipeLoop(boolean client, String row, String says, int[]... clicks) {
            this(client, row, says, 0, clicks);
        }

        PipeLoop(boolean client, String row, String says, int tier, int[]... clicks) {
            this.client = client;
            this.tier = tier;
            this.row = row;
            this.says = says;
            this.clicks = clicks;
        }

        public String id() {
            return "pipe_route_" + row + (client ? "_client" : "");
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

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.SURVIVAL, () -> clicks(c));
        }

        void clicks(TestContext c) {
            var p = c.player();
            c.forgetRoutes(p);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, PipeKitItem.kitVoxels(tier, 1024));
            var kit = KitSupply.of(p.getMainHandItem());
            try {
                int[] last = clicks[clicks.length - 1];
                if (port()) {
                    // (against a wall: it would go round behind the pump, along the floor)
                    for (int z = 0; z < 10; z++) for (int y = 1; y < 4; y++) c.level().setBlockAndUpdate(c.at(0, y, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                    OilCases.pumpFacingEast(c, 0 + (81 << 6), pump(c));
                    c.kitClick(p, kit, pump(c), Direction.EAST, Loop.hit(c, clicks[0]), false);
                }
                if (row.equals("back_in_its_joins_block")) {
                    BlockPos b = c.at(1, 1, 1);
                    long x = b.getX() * 16L, y = b.getY() * 16L + 4, z = b.getZ() * 16L + 40;
                    String err = PipePlacer.lay(c.level(), tier, List.of(new long[]{x + 40, y, z}, new long[]{x + 104, y, z}), null);
                    if (err != null) throw new IllegalStateException(err);
                }
                for (int i = port() ? 1 : 0; i + 1 < clicks.length; i++) Loop.click(c, p, kit, clicks[i]);
                aim = preview(c, kit, last);
                send(c, last, aim);
                KitPreview.clearNoteForTests(p.getUUID());
                int before = kit.length();
                int had = RoutePlacer.waypoints(p.getUUID());
                Loop.click(c, p, kit, last);
                first = String.valueOf(KitPreview.lastNoteForTests(p.getUUID()));
                taken = RoutePlacer.waypoints(p.getUUID()) - had;
                // (the finish: there again, or, that point refused, at the last one taken)
                int[] end = taken > 0 ? last : clicks[clicks.length - 2];
                again = preview(c, kit, end);
                send(c, end, again);
                Loop.click(c, p, kit, end);
                after = "active " + RoutePlacer.active(p.getUUID()) + ", " + KitPreview.lastNoteForTests(p.getUUID());
                charged = before - kit.length();
                blocks = Loop.blocks(c).size();
                for (BlockPos b : Loop.blocks(c)) for (VoxelPart q : c.voxelByEntity(b).parts) if (q instanceof PipePart k && doublesBack(k.points)) over += java.util.Arrays.toString(k.points);
                if (port()) overPort(c);
                if (client && RouteSync.lastDropForTests(p.getUUID()) != null) error = "the last click without the client's route: " + RouteSync.lastDropForTests(p.getUUID());
            } catch (java.io.IOException | RuntimeException e) {
                error = String.valueOf(e);
            } finally {
                c.forgetRoutes(p);
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }

        /** The client's preview there, which says what the server's (line) does, sent for the next click. */
        void send(TestContext c, int[] at, String line) throws java.io.IOException {
            if (!client) return;
            String mine = RouteClientPipeCases.clientSends(c, Loop.on(c, at), Direction.UP, Loop.hit(c, at));
            if (!line.equals(mine)) throw new IllegalStateException("the client's preview says " + mine + ", the server's " + line);
        }

        /** Does a piece turn straight back at one of its points? */
        static boolean doublesBack(int[] p) {
            for (int i = 6; i < p.length; i += 3) {
                int dot = 0;
                for (int a = 0; a < 3; a++) dot += (p[i + a] - p[i + a - 3]) * (p[i + a - 3] - p[i + a - 6]);
                if (dot < 0) return true;
            }
            return false;
        }

        static BlockPos pump(TestContext c) {
            return c.at(1, 1, 3);
        }

        boolean port() {
            return row.startsWith("over_its_port");
        }

        /** The stub at the port and the leg over it: flat against each other, and one run only by way of the route. */
        void overPort(TestContext c) {
            List<PipePart> here = new ArrayList<>();
            for (VoxelPart q : c.voxelByEntity(pump(c).east()).parts) if (q instanceof PipePart k) here.add(k);
            legs = here.stream().map(k -> java.util.Arrays.toString(k.points)).toList().toString();
            PipePart stub = here.stream().filter(k -> k.points[0] == 0 && k.points[1] == 6).findFirst().orElse(null), over = here.stream().filter(k -> k != stub).findFirst().orElse(null);
            if (here.size() != 2 || stub == null) return;
            for (int[] a : stub.boxes()) for (int[] b : over.boxes()) flat |= a[4] == b[1] && a[0] < b[3] && b[0] < a[3] && a[2] < b[5] && b[2] < a[5];
            whole = mods.eln.fluid.FluidWorld.nodeFor(stub.fluid) == mods.eln.fluid.FluidWorld.nodeFor(over.fluid);
            VoxelNode far = c.voxelByEntity(c.at(7, 1, 5));
            far.playerAskToBreakPart(c.player(), 0);
            var under = mods.eln.fluid.FluidWorld.nodeFor(stub.fluid);
            var top = mods.eln.fluid.FluidWorld.nodeFor(over.fluid);
            cut = under != top && mods.eln.fluid.FluidWorld.edgesOf(under).stream().noneMatch(e -> e.a == top || e.b == top);
        }

        static String preview(TestContext c, KitSupply kit, int[] at) {
            return String.valueOf(c.previewAt(c.player(), kit, Loop.on(c, at), Direction.UP, Loop.hit(c, at)));
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", error.isEmpty(), error);
            c.check(id() + ": the preview at the last point", aim.startsWith(says), aim);
            if (says.startsWith("Can't")) {
                c.check(id() + ": the click there is refused in the same words", first.startsWith(aim + ". "), first + " / " + aim);
                c.check(id() + ": and is no waypoint", taken == 0, taken + " taken");
            } else c.check(id() + ": the click there is a waypoint", first.equals("null") && taken == 1, first + ", " + taken + " taken");
            c.check(id() + ": the route can be ended at its last point", again.startsWith("Pipe: ") && again.endsWith("open end"), again);
            c.check(id() + ": and lays", after.startsWith("active false") && charged > 0 && blocks > 0, after + ", " + charged + " voxels, " + blocks + " blocks");
            c.check(id() + ": no piece runs back over itself", over.isEmpty(), over);
            if (port()) {
                c.line(id() + ": preview " + again + "; at the port " + legs);
                c.check(id() + ": the last leg lies flat on the stub at the port", flat, legs);
                c.check(id() + ": and is joined to it by the route alone", whole && cut, "one run " + whole + ", two once the route is cut " + cut);
            }
            c.check(id() + ": as long as the preview said", again.startsWith("Pipe: " + (charged % 16 == 0 ? "" + charged / 16 : "" + Math.round(charged * 6.25) / 100.0) + " blocks"), again + ", " + charged + " voxels");
        }
    }

    static final class Loop implements TestCase {
        final String row;
        /** The client's route sent with the last click (else the server routes it). */
        final boolean client;
        final int tier;
        final boolean rests, signal;
        final int[][] clicks;   // (voxels from block (1, 1, 1), and the face clicked if not a top)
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
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.SURVIVAL, () -> clicks(c));
        }

        void clicks(TestContext c) {
            var p = c.player();
            boolean was = Rests.enabled;
            var veto = mods.eln.node.NodeBase.simulationVeto;
            Rests.enabled = rests;
            c.forgetRoutes(p);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, CableKitItem.kit(tier, 1024));
            var kit = KitSupply.of(p.getMainHandItem());
            try {
                if (signal) for (int z = 0; z <= 8; z++) c.place(c.at(5, 1, z), new CablePart(SIG, null, 0, new int[]{8, 0, 0, 8, 0, 16}));
                if (row.endsWith("_trench"))
                    for (int x = 0; x < 10; x++) for (int z : new int[]{1, 2, 4, 5}) c.level().setBlockAndUpdate(c.at(x, 1, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                for (int[] at : clicks) click(c, p, kit, at);
                int waypoints = RoutePlacer.waypoints(p.getUUID());
                int[] last = clicks[clicks.length - 1];
                Vec3 hit = hit(c, last);
                preview = String.valueOf(KitPreview.previewForTests(p, kit, on(c, last), Direction.UP, hit));
                if (client) {
                    KitPreview.Answer a = ClientRoutePreview.answerForTests(c.level(), p, on(c, last), Direction.UP, hit);
                    sent = a == null ? "none" : a.message();
                    if (a != null && a.raw() != null) RouteClientClickCases.PreviewCase.send(p, a);
                }
                // (frozen: laid in land out of the simulation, all of it or the blocks of the last leg, saved, loaded, thawed)
                if (row.endsWith("_frozen")) mods.eln.node.NodeBase.simulationVeto = n -> true;
                if (row.endsWith("_there")) mods.eln.node.NodeBase.simulationVeto = n -> n.coordonate.z == c.at(0, 0, 4).getZ();
                int before = kit.length();
                KitPreview.clearNoteForTests(p.getUUID());
                click(c, p, kit, last);
                after = "active " + RoutePlacer.active(p.getUUID()) + ", " + KitPreview.lastNoteForTests(p.getUUID());
                charged = before - kit.length();
                if (row.contains("_frozen")) {
                    List<BlockPos> laid = blocks(c);
                    for (BlockPos b : laid) c.reload(b);
                    mods.eln.node.NodeBase.simulationVeto = veto;
                    for (BlockPos b : laid) c.voxelByEntity(b).reconnect();   // (the thaw)
                }
                if (row.endsWith("_then_edited")) {
                    // (a branch laid onto the first leg, where the last lies against it: an edit to that cable reads what it touches)
                    int[] on = {40, 2, 46}, off = {40, 0, 24};
                    click(c, p, kit, off);
                    click(c, p, kit, on);
                    check(!RoutePlacer.active(p.getUUID()), "the branch is laid");
                    int branch = jointPath(c, clicks[0], off);
                    check(branch >= 40 && branch <= 80, "the branch is joined to the first leg where it was laid onto it: its far end is " + branch + " voxels from the start");
                }
                if (!row.startsWith("no_way_round")) {
                    int s = jointPath(c, clicks[0], last);
                    check(s >= 0.9 * charged || row.endsWith("_then_edited") && s >= 0.9 * 288, "joined only along itself: from its start to its end over joints " + s + " voxels, charged " + charged);
                }
                if (row.startsWith("no_way_round")) check(charged == 0 && laid(c).isEmpty(), "nothing charged or laid");
                if (row.startsWith("no_way_round")) check(waypoints == clicks.length - 2, "no waypoint taken where the route would cross itself: " + waypoints);
                if (row.startsWith("over_its_first_leg")) overItself(c);
                if (row.endsWith("_trench")) {
                    BlockPos b = c.at(4, 1, 3), top = b.above();
                    List<CablePart> under = RestCases.pieces(c, tier, b), over = RestCases.pieces(c, tier, top);
                    check(under.size() == 1 && over.size() == 1 && over.get(0).resting(), "the last leg over the trench rests on the first: " + under.size() + ", "
                        + over.stream().map(x -> java.util.Arrays.toString(x.points) + java.util.Arrays.toString(x.rests)).toList());
                    VoxelNode v = c.voxelByEntity(b);
                    if (!under.isEmpty()) v.playerAskToBreakPart(p, v.parts.indexOf((VoxelPart) under.get(0)));
                    check(RestCases.pieces(c, tier, top).isEmpty(), "and falls with it");
                }
                if (row.equals("round_its_first_leg")) check(laid(c).stream().noneMatch(CablePart::resting), "no piece rests on another");
            } catch (RuntimeException | java.io.IOException e) {
                error = String.valueOf(e);
            } finally {
                Rests.enabled = was;
                mods.eln.node.NodeBase.simulationVeto = veto;
                c.forgetRoutes(p);
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }

        static Vec3 hit(TestContext c, int[] at) {
            return Vec3.atLowerCornerOf(c.at(1, 1, 1)).add(at[0] / 16.0, at[1] / 16.0, at[2] / 16.0);
        }

        static BlockPos on(TestContext c, int[] at) {
            return c.at(1 + at[0] / 16, at[1] == 0 ? 0 : 1, 1 + (face(at) == Direction.SOUTH ? at[2] - 1 : at[2]) / 16);
        }

        static Direction face(int[] at) {
            return at.length > 3 ? Direction.from3DDataValue(at[3]) : Direction.UP;
        }

        static void click(TestContext c, net.minecraft.server.level.ServerPlayer p, KitSupply kit, int[] at) {
            c.kitClick(p, kit, on(c, at), face(at), hit(c, at), false);
        }

        /** Every piece of the cable laid. */
        List<CablePart> laid(TestContext c) {
            return RestCases.pieces(c, tier, blocks(c).toArray(new BlockPos[0]));
        }

        /** The scene's voxel blocks. */
        static List<BlockPos> blocks(TestContext c) {
            List<BlockPos> all = new ArrayList<>();
            for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) for (int y = 1; y < 3; y++) if (c.voxelByEntity(c.at(x, y, z)) != null) all.add(c.at(x, y, z));
            return all;
        }

        /** The shortest way over cable joints from the piece at a to the one at b (clicks): the voxels of the pieces on it,
         *  -1 if none. */
        static int jointPath(TestContext c, int[] a, int[] b) {
            record At(BlockPos block, int id) {
            }
            java.util.Map<At, CablePart> pieces = new java.util.HashMap<>();
            java.util.Map<At, java.util.Set<At>> to = new java.util.HashMap<>();
            At from = null, end = null;
            int[] far = {99, 99};   // (a click is moved to a lattice point clear of the block's edge: the piece nearest to it)
            for (BlockPos p : blocks(c))
                for (VoxelPart q : c.voxelByEntity(p).parts) {
                    if (!(q instanceof CablePart k)) continue;
                    At me = new At(p, k.id);
                    pieces.put(me, k);
                    for (int[] at : new int[][]{a, b}) {
                        BlockPos o = c.at(1, 1, 1);
                        int x = at[0] - 16 * (p.getX() - o.getX()), y = at[1] - 16 * (p.getY() - o.getY()), z = at[2] - 16 * (p.getZ() - o.getZ());
                        for (int dx = -2; dx <= 2; dx++)
                            for (int dz = -2; dz <= 2; dz++) {
                                int off = Math.abs(dx) + Math.abs(dz), i = at == a ? 0 : 1;
                                if (off >= far[i] || !k.passes(x + dx, y, z + dz)) continue;
                                far[i] = off;
                                if (i == 0) from = me;
                                else end = me;
                            }
                    }
                    for (int[] j : k.joints)
                        if (CableLinks.kind(j) == CableLinks.CONT || CableLinks.kind(j) == CableLinks.SPLICE || CableLinks.kind(j) == CableLinks.TOUCH) {
                            At o = new At(p.offset(j[2], j[3], j[4]), j[5]);
                            to.computeIfAbsent(me, x -> new java.util.HashSet<>()).add(o);
                            to.computeIfAbsent(o, x -> new java.util.HashSet<>()).add(me);   // (a splice is the branch's only)
                        }
                }
            if (from == null || end == null) return -1;
            java.util.Map<At, Integer> best = new java.util.HashMap<>(java.util.Map.of(from, pieces.get(from).length()));
            java.util.ArrayDeque<At> open = new java.util.ArrayDeque<>(List.of(from));
            while (!open.isEmpty()) {
                At x = open.poll();
                for (At y : to.getOrDefault(x, java.util.Set.of())) {
                    if (!pieces.containsKey(y)) continue;
                    int d = best.get(x) + pieces.get(y).length();
                    if (d < best.getOrDefault(y, Integer.MAX_VALUE)) {
                        best.put(y, d);
                        open.add(y);
                    }
                }
            }
            return best.getOrDefault(end, -1);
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
            if (row.startsWith("no_way_round")) {
                c.check(id() + ": the preview says the route crosses itself", preview.startsWith("Can't lay: the route crosses itself"), preview);
                c.check(id() + ": the click is refused the same way", after.startsWith("active true, Can't lay: the route crosses itself"), after);
                if (client) c.check(id() + ": the client's preview says the same", sent.equals(preview), sent + " / " + preview);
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

    /**
     * A cable laid round in a ring, its finish on its own start: its two ends are joined there (they weren't: the ring was open
     * at that point), and drawn as one corner where it turns there, no outside missing. From a corner, from the middle of a side,
     * and from a block's edge there (the two ends in two blocks).
     */
    static final class CableRing implements TestCase {
        final List<String[]> rows = new ArrayList<>();

        public String id() {
            return "cable_ring_in_one_route";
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

        public void build(TestContext c) {
            // (the last stays: what the client draws of it is checked later)
            for (String cable : new String[]{"Signal Cable", "Low Voltage Cable", "Very High Voltage Cable", "High Voltage Cable"}) {
                int tier = CablePart.tierOf(cable);
                ring(c, tier, cable + ", from a side's middle", 56, 24);
                ring(c, tier, cable + ", from a block's edge", 64, 24);
                ring(c, tier, cable + ", from a corner", 24, 24);
            }
        }

        private void ring(TestContext c, int tier, String what, int x, int z) {
            for (int bx = 0; bx < width(); bx++)
                for (int y = 1; y < height(); y++)
                    for (int bz = 0; bz < depth(); bz++) if (c.voxelByEntity(c.at(bx, y, bz)) != null) c.level().removeBlock(c.at(bx, y, bz), false);
            var p = c.player();
            c.inGameMode(p, net.minecraft.world.level.GameType.CREATIVE, () -> {
                RoutePlacer.forget(p.getUUID());
                KitPreview.clearNoteForTests(p.getUUID());
                var kit = KitSupply.of(CableKitItem.kit(tier, 16 * 60));
                for (int[] q : new int[][]{{x, z}, {88, 24}, {88, 88}, {24, 88}, {24, 24}, {x, z}, {x, z}}) {
                    if (laid(c) && !RoutePlacer.active(p.getUUID())) break;
                    BlockPos on = c.at(q[0] / 16, 0, q[1] / 16);
                    c.kitClick(p, kit, on, Direction.UP, Vec3.atLowerCornerOf(c.at(0, 0, 0)).add(q[0] / 16.0, 1, q[1] / 16.0), false);
                }
                boolean active = RoutePlacer.active(p.getUUID());
                String note = String.valueOf(KitPreview.lastNoteForTests(p.getUUID()));
                RoutePlacer.forget(p.getUUID());
                rows.add(new String[]{what, active ? note : ends(c), "joined"});
            });
        }

        private boolean laid(TestContext c) {
            return c.voxelByEntity(c.at(5, 1, 3)) != null;
        }

        /** Every piece's two ends joined, and at a point inside a block the two ends drawn alike there; else what isn't. */
        private String ends(TestContext c) {
            int pieces = 0;
            for (int bx = 0; bx < width(); bx++)
                for (int bz = 0; bz < depth(); bz++) {
                    VoxelNode n = c.voxelByEntity(c.at(bx, 1, bz));
                    if (n == null) continue;
                    List<double[]> corner = new ArrayList<>();
                    for (VoxelPart q : n.parts) {
                        if (!(q instanceof CablePart k)) continue;
                        pieces++;
                        for (int e = 0; e < 2; e++) {
                            int end = e;
                            if (k.joints.stream().noneMatch(j -> CableLinks.kind(j) == CableLinks.CONT && j[1] == end)) return "end " + e + " of " + java.util.Arrays.toString(k.points) + " open";
                        }
                        if (n.parts.size() < 2) continue;
                        var chains = CableShape.decode(k.shape).chains();
                        for (var r : List.of(chains.getFirst().getFirst(), chains.getLast().getLast()))
                            if (r.c()[0] > 0.1 && r.c()[0] < 15.9 && r.c()[2] > 0.1 && r.c()[2] < 15.9) corner.add(new double[]{r.c()[0], r.c()[2], Math.abs(r.b()[0]), Math.abs(r.b()[2])});
                    }
                    boolean turns = n.parts.size() == 2 && bx == 1 && bz == 1;
                    if (turns && (corner.size() != 2 || !java.util.Arrays.equals(corner.get(0), corner.get(1)) || corner.get(0)[2] < 0.99 || corner.get(0)[3] < 0.99))
                        return "its corner: " + corner.stream().map(java.util.Arrays::toString).toList();
                }
            return pieces < 16 ? "only " + pieces + " pieces" : "joined";
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].equals(r[2]), r[1]);
            var parts = c.voxelByEntity(c.at(1, 1, 1)).parts;
            for (VoxelPart q : parts) {
                CablePart k = (CablePart) q;
                var drawn = CableShape.encode(mods.eln.node.voxel.VoxelGeometry.drawnSlice(k, parts), 0, 0, 0);
                c.check(id() + ": drawn to its corner, not short of it: " + java.util.Arrays.toString(k.points), k.endsJoined == 3 && java.util.Arrays.equals(drawn, k.shape),
                    "ends joined " + k.endsJoined + ", " + java.util.Arrays.toString(drawn));
            }
        }
    }
}
