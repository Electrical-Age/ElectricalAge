package mods.eln.gametest.cases;

import mods.eln.fluid.FluidPlacement;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CableKitItem;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.KitPreview;
import mods.eln.node.voxel.KitSupply;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipePlacer;
import mods.eln.node.voxel.PipeRouter;
import mods.eln.node.voxel.PipeSpec;
import mods.eln.node.voxel.PortAt;
import mods.eln.node.voxel.RoutePlacer;
import mods.eln.node.voxel.ToolbagItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * What a pipe kit does where it is aimed, as the cable kit (Baughn 2026-12-05): before a start a marker of the pipe's
 * size, the port cube only at a port, and why where none can start; a start near a machine's free port is that port, and so
 * is a route's last waypoint there clicked again (with the port cube and its name; a cable goes to a terminal so too), but not one near a taken or blocked port, on a pipe, fitting
 * or device, too far, or by the machine the route starts on; and the Toolbag starts from the
 * ports of the block clicked only.
 */
public final class PipeAimCases {
    private PipeAimCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Aim("markers"));
        cases.add(new Aim("no_room"));
        cases.add(new Aim("near_port"));
        cases.add(new Aim("near_port_cable"));
        cases.add(new Aim("cable_reach"));
        cases.add(new Aim("near_start_port"));
        cases.add(new Aim("from_high_port"));
        cases.add(new Aim("from_multiblock"));
        cases.add(new Aim("condenser"));
        cases.add(new Aim("blocked_port"));
        cases.add(new Aim("near_taken_port"));
        cases.add(new Aim("just_laid"));
        cases.add(new Aim("on_pipe_near_port"));
        cases.add(new Aim("on_old_pipe"));
        cases.add(new Aim("on_device_near_port"));
        cases.add(new Aim("line_goes"));
        cases.add(new LineLate());
        cases.add(new Aim("toolbag"));
    }

    static final Direction UP = Direction.UP;
    static final String NO_ROOM = "No room for a pipe there", CONNECTS = " \u2014 connects", LOW = CONNECTS + ": Low side port", WAYPOINT = " \u2014 waypoint";

    /** The preview takes back its line only while it can still be the one on the action bar: later another's stands there. */
    static final class LineLate implements TestCase {
        private mods.eln.gametest.ListeningPlayer p;
        private String said, then;

        public String id() {
            return "pipe_aim_line_late";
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

        public int ticks() {
            return KitPreview.LINE_TICKS + 1;
        }

        public void build(TestContext c) {
            for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) c.floor(c.at(x, 0, z));
            c.level().setBlockAndUpdate(c.at(2, 1, 2), Blocks.CHEST.defaultBlockState());
            p = new mods.eln.gametest.ListeningPlayer(c.level(), "line_late");
            said = Aim.aim(c, p, PipeKitItem.kitVoxels(0, 256), Aim.on(c, 2, 2, 0.03, 0.5));
        }

        public void measure(TestContext c) {
            then = Aim.aim(c, p, PipeKitItem.kitVoxels(0, 256), Aim.on(c, 2, 6, 0.5, 0.5));
            KitPreview.forget(p.getUUID());
            c.check(id() + ": a line", said.equals(NO_ROOM), said);
            c.check(id() + ": gone by itself, nothing is sent to clear it", then.equals("nothing"), then);
        }
    }

    static final class Aim implements TestCase {
        final String what;
        /** {what, got, expected}. */
        final List<String[]> rows = new ArrayList<>();

        Aim(String what) {
            this.what = what;
        }

        public String id() {
            return "pipe_aim_" + what;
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

        public void build(TestContext c) {
            c.inGameMode(c.player(), GameType.CREATIVE, () -> run(c));
        }

        void run(TestContext c) {
            for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) c.floor(c.at(x, 0, z));
            forget(c);
            try {
                switch (what) {
                    case "markers" -> markers(c);
                    case "no_room" -> noRoom(c);
                    case "near_port" -> nearPort(c);
                    case "near_port_cable" -> nearPortCable(c);
                    case "cable_reach" -> cableReach(c);
                    case "near_start_port" -> nearStartPort(c);
                    case "from_high_port" -> fromHighPort(c);
                    case "from_multiblock" -> fromMultiblock(c);
                    case "condenser" -> condenser(c);
                    case "blocked_port" -> blockedPort(c);
                    case "near_taken_port" -> nearTakenPort(c);
                    case "just_laid" -> justLaid(c);
                    case "on_pipe_near_port" -> onPipe(c);
                    case "on_old_pipe" -> onOldPipe(c);
                    case "on_device_near_port" -> onDeviceNearPort(c);
                    case "line_goes" -> lineGoes(c);
                    default -> c.withPlayerAt(c.player(), Vec3.atBottomCenterOf(c.at(2, 1, 3)), 0, 0, () -> toolbag(c));
                }
            } finally {
                forget(c);
                c.player().setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            }
        }

        static void forget(TestContext c) {
            RoutePlacer.forget(c.player().getUUID());
            KitPreview.forget(c.player().getUUID());
        }

        void row(String what, Object got, Object expected) {
            rows.add(new String[]{what, String.valueOf(got), String.valueOf(expected)});
        }

        static KitSupply iron() {
            return KitSupply.of(PipeKitItem.kitVoxels(0, 16 * 64));
        }

        /** A point on the top of floor block (x, 0, z), dx and dz (blocks) from its corner. */
        static Vec3 on(TestContext c, int x, int z, double dx, double dz) {
            return Vec3.atLowerCornerOf(c.at(x, 0, z)).add(dx, 1, dz);
        }

        static String preview(TestContext c, KitSupply kit, int x, int z, double dx, double dz) {
            return String.valueOf(c.previewAt(c.player(), kit, c.at(x, 0, z), UP, on(c, x, z, dx, dz)));
        }

        static List<int[]> boxes(TestContext c, KitSupply kit, BlockPos on, Direction face, Vec3 hit) {
            return KitPreview.previewBoxesForTests(c.player(), kit, on, face, hit);
        }

        static void click(TestContext c, KitSupply kit, int x, int z, double dx, double dz) {
            c.kitClick(c.player(), kit, c.at(x, 0, z), UP, on(c, x, z, dx, dz), false);
        }

        /** The cube of half voxels either way round a point. */
        static String cube(PipeRouter.End e, int half) {
            return "[" + (e.x() - half) + ", " + (e.y() - half) + ", " + (e.z() - half) + ", " + (e.x() + half) + ", " + (e.y() + half) + ", " + (e.z() + half) + "]";
        }

        static String text(List<int[]> boxes) {
            return boxes.stream().map(java.util.Arrays::toString).toList().toString();
        }

        /** An iron tank in block (5, 1, 3) with its glass to the east: low ports on its other sides. Its low west port. */
        static PipeRouter.End tank(TestContext c) {
            BlockPos p = c.at(5, 1, 3);
            PlumbingCases.tank(c, PlumbingCases.IRON_TANK, p, mods.eln.misc.Direction.XP);
            return PipePlacer.portAtForTests(c.level(), p, Direction.WEST, Vec3.atLowerCornerOf(p).add(0, 0.3, 0.5));
        }

        static boolean piped(TestContext c, Direction side) {
            BlockPos p = c.at(5, 1, 3);
            var n = (mods.eln.sim.fluid.FluidDevice) ((mods.eln.node.transparent.TransparentNode) mods.eln.node.NodeManager.instance.getNodeFromCoordonate(
                new mods.eln.misc.Coordonate(p, c.level()))).element;
            return n.fluidPorts().stream().anyMatch(q -> q.face() == side.get3DDataValue() && FluidPlacement.coupled(c.level(), q));
        }

        void markers(TestContext c) {
            PipeRouter.End port = tank(c);
            BlockPos floor = c.at(1, 0, 1), tp = c.at(5, 1, 3);
            var spot = new PipeRouter.End(floor.getX() * 16L + 8, floor.getY() * 16L + 20, floor.getZ() * 16L + 8, -1);
            Vec3 hit = on(c, 1, 1, 0.5, 0.5), portHit = Vec3.atLowerCornerOf(tp).add(0, 0.3, 0.5);
            for (int tier : new int[]{0, 2}) {
                KitSupply kit = KitSupply.of(PipeKitItem.kitVoxels(tier, 16 * 16));
                int half = PipeSpec.ofTier(tier).grid() / 2;
                String name = half * 2 + " voxels wide: ";
                row(name + "a start on the floor is marked at the pipe's size", text(boxes(c, kit, floor, UP, hit)), "[" + cube(spot, half) + "]");
                row(name + "a start at a port by the port cube, a voxel bigger", text(boxes(c, kit, tp, Direction.WEST, portHit)), "[" + cube(port, half + 1) + "]");
                c.kitClick(c.player(), kit, floor, UP, hit, false);
                List<int[]> route = boxes(c, kit, tp, Direction.WEST, portHit);
                row(name + "a route to the port: its pipe, and the port cube", route.size() > 1 && text(route).contains(cube(port, half + 1)), true);
                forget(c);
            }
            // (a thin kit on a wide old pipe, 6 voxels: its marker shows outside it; aimed at the start again too)
            BlockPos old = c.at(2, 1, 6);
            PipeCases.lay(c, old, 2, 8, 8, 0, 8, 8, 16);
            KitSupply thin = iron();
            Vec3 onOld = Vec3.atLowerCornerOf(old).add(0.5, 11 / 16.0, 0.5);
            String round = "[" + cube(new PipeRouter.End(old.getX() * 16L + 8, old.getY() * 16L + 8, old.getZ() * 16L + 8, -1), 4) + "]";
            row("a start on a wide old pipe is marked outside it", text(boxes(c, thin, old, UP, onOld)), round);
            c.kitClick(c.player(), thin, old, UP, onOld, false);
            row("and aimed at again, as the start", text(boxes(c, thin, old, UP, onOld)), round);
            forget(c);
            KitSupply wide = KitSupply.of(PipeKitItem.kitVoxels(2, 16 * 16));
            c.kitClick(c.player(), wide, floor, UP, hit, false);
            row("a wide kit's start aimed at again is marked at the pipe's size", text(boxes(c, wide, floor, UP, hit)), "[" + cube(spot, 3) + "]");
            forget(c);
            KitSupply cable = KitSupply.of(CableKitItem.kit(CablePart.tierOf("Low Voltage Cable"), 256));
            List<int[]> small = boxes(c, cable, floor, UP, hit);
            row("a cable's start is marked as ever", small.size() + " " + (small.get(0)[3] - small.get(0)[0]), "1 2");
        }

        void noRoom(TestContext c) {
            KitSupply kit = iron();
            c.level().setBlockAndUpdate(c.at(2, 1, 2), Blocks.STONE.defaultBlockState());
            row("the preview, no route started: why no pipe can start there", preview(c, kit, 2, 2, 0.5, 0.5), NO_ROOM);
            row("and outlines nothing", text(boxes(c, kit, c.at(2, 0, 2), UP, on(c, 2, 2, 0.5, 0.5))), "[]");
            click(c, kit, 2, 2, 0.5, 0.5);
            row("a click there starts nothing", PipePlacer.active(c.player().getUUID()), false);
            row("where one can, the preview says nothing", preview(c, kit, 4, 2, 0.5, 0.5), "null");
            // (right after a lay, still aimed at the block it finished at, nothing is said: the cables' rule)
            click(c, kit, 4, 2, 0.5, 0.5);
            click(c, kit, 6, 2, 0.5, 0.5);
            click(c, kit, 6, 2, 0.5, 0.5);
            row("the route laid", PipePlacer.active(c.player().getUUID()), false);
            c.level().setBlockAndUpdate(c.at(6, 1, 2), Blocks.STONE.defaultBlockState());
            row("aimed at the block just laid to, nothing", preview(c, kit, 6, 2, 0.5, 0.5), "null");
            preview(c, kit, 4, 4, 0.5, 0.5);
            row("aimed away and back, why", preview(c, kit, 6, 2, 0.5, 0.5), NO_ROOM);
        }

        void nearPort(TestContext c) {
            PipeRouter.End port = tank(c);
            KitSupply kit = iron();
            BlockPos beside = c.at(4, 0, 3);
            String cube = cube(port, 2);
            row("a start on the floor beside the port is the port", text(boxes(c, kit, beside, UP, on(c, 4, 3, 0.5, 0.5))), "[" + cube + "]");
            // (0.8 blocks from it, 0.7 from the machine)
            row("and the preview names it", preview(c, kit, 4, 3, 0.5, 0.5), "Low side port");
            row("one further off isn't", text(boxes(c, kit, beside, UP, on(c, 4, 3, 0.3, 0.8))).equals("[" + cube + "]"), false);
            click(c, kit, 1, 3, 0.5, 0.5);
            ends("a route aimed further off adds a waypoint", preview(c, kit, 4, 3, 0.3, 0.8), WAYPOINT);
            ends("beside the port too", preview(c, kit, 4, 3, 0.5, 0.5), WAYPOINT);
            click(c, kit, 4, 3, 0.5, 0.5);
            row("the click adds it", RoutePlacer.waypoints(c.player().getUUID()), 1);
            ends("there again it connects, and says to which of the face's two", preview(c, kit, 4, 3, 0.5, 0.5), LOW);
            row("and has the port cube", text(boxes(c, kit, beside, UP, on(c, 4, 3, 0.5, 0.5))).contains(cube), true);
            click(c, kit, 4, 3, 0.5, 0.5);
            row("the second click finishes it there", PipePlacer.active(c.player().getUUID()) + ", piped " + piped(c, Direction.WEST), "false, piped true");
            // from a click beside another port, to the floor
            click(c, kit, 5, 2, 0.5, 0.6);
            click(c, kit, 1, 1, 0.5, 0.5);
            click(c, kit, 1, 1, 0.5, 0.5);
            row("a route started beside a port starts at it", PipePlacer.active(c.player().getUUID()) + ", piped " + piped(c, Direction.NORTH), "false, piped true");
        }

        /**
         * A cable led on over waypoints right beside the terminals of two sources (Dysnomia: none could be set there), then
         * finished by its last waypoint clicked again, wherever beside the terminal that is: laid to it, over the others.
         */
        void nearPortCable(TestContext c) {
            var p = c.player();
            for (int x : new int[]{1, 5}) c.inVoxelBlocks(() -> c.source(Wp9aCases.SOURCE, c.at(x, 1, 7), 50));
            KitSupply kit = KitSupply.of(CableKitItem.kit(CablePart.tierOf("Low Voltage Cable"), 16 * 64));
            // (in front of the second's terminal; past it, either way; and right up to it)
            for (double[] w : new double[][]{{0.5, 0.5}, {0.5, 0.9}, {0.5, 0.1}, {0.9, 0.9}, {0.9, 0.5}}) {
                String at = w[0] + "," + w[1] + ": ";
                c.kitClick(p, kit, c.at(1, 1, 7), UP, Vec3.atLowerCornerOf(c.at(1, 1, 7)).add(0.65, 0.1, 0.5), false);
                click(c, kit, 2, 7, 0.5, 0.5);
                row(at + "a waypoint beside the terminal it starts at", RoutePlacer.waypoints(p.getUUID()), 1);
                click(c, kit, 2, 4, 0.5, 0.5);
                ends(at + "beside the other's: a waypoint", preview(c, kit, 4, 7, w[0], w[1]), WAYPOINT);
                click(c, kit, 4, 7, w[0], w[1]);
                row(at + "set", RoutePlacer.waypoints(p.getUUID()), 3);
                ends(at + "there again: the terminal", preview(c, kit, 4, 7, w[0], w[1]), CONNECTS);
                click(c, kit, 4, 7, w[0], w[1]);
                BlockPos end = c.at(4, 1, 7), way = c.at(2, 1, 4);
                row(at + "laid over the waypoint to the terminal", RoutePlacer.active(p.getUUID()) + ", " + cableAt(c, way, -1) + ", " + cableAt(c, end, 5), "false, true, true");
                forget(c);
                for (BlockPos b : BlockPos.betweenClosed(c.at(2, 1, 1), c.at(4, 1, 9)))
                    if (c.level().getBlockEntity(b) instanceof mods.eln.node.voxel.VoxelNodeEntity) c.level().setBlockAndUpdate(b, Blocks.AIR.defaultBlockState());
            }
            // the start's own terminal isn't an end: the cable ends open beside it
            c.kitClick(p, kit, c.at(1, 1, 7), UP, Vec3.atLowerCornerOf(c.at(1, 1, 7)).add(0.65, 0.1, 0.5), false);
            click(c, kit, 2, 7, 0.5, 0.5);
            ends("beside the start's terminal again: an open end", preview(c, kit, 2, 7, 0.5, 0.5), " \u2014 open end");
        }

        /** A cable's reach to a terminal is by the cell aimed at, not the point in it: a waypoint clicked again elsewhere in its
         *  cell does what the preview said. And with the start's own terminal the nearer, it goes to the other. */
        void cableReach(TestContext c) {
            var p = c.player();
            KitSupply kit = KitSupply.of(CableKitItem.kit(CablePart.tierOf("Low Voltage Cable"), 16 * 64));
            for (int x : new int[]{5, 7}) c.inVoxelBlocks(() -> c.source(Wp9aCases.SOURCE, c.at(x, 1, 7), 50));
            // (the terminal is at x = 5; the cell round 0.25 is the last in reach)
            for (double[] w : new double[][]{{0.2, 0.3, 1}, {0.3, 0.2, 1}, {0.1, 0.15, 0}}) {
                click(c, kit, 1, 7, 0.5, 0.5);
                click(c, kit, 4, 7, w[0], 0.5);
                String said = preview(c, kit, 4, 7, w[0], 0.5);
                ends("a waypoint " + w[0] + " into the block, aimed at again", said, w[2] > 0 ? CONNECTS : " \u2014 open end");
                click(c, kit, 4, 7, w[1], 0.5);
                row("... clicked at " + w[1] + ": laid to the terminal", RoutePlacer.active(p.getUUID()) + ", " + cableAt(c, c.at(4, 1, 7), 5), "false, " + (w[2] > 0));
                forget(c);
                for (BlockPos b : BlockPos.betweenClosed(c.at(1, 1, 7), c.at(4, 1, 7)))
                    if (c.level().getBlockEntity(b) instanceof mods.eln.node.voxel.VoxelNodeEntity) c.level().setBlockAndUpdate(b, Blocks.AIR.defaultBlockState());
            }
            c.kitClick(p, kit, c.at(5, 1, 7), UP, Vec3.atLowerCornerOf(c.at(5, 1, 7)).add(0.65, 0.1, 0.5), false);
            click(c, kit, 6, 7, 0.4, 0.5);
            ends("between two devices, nearer the one it starts at: to the other", preview(c, kit, 6, 7, 0.4, 0.5), CONNECTS);
            click(c, kit, 6, 7, 0.4, 0.5);
            row("laid from one to the other", RoutePlacer.active(p.getUUID()) + ", " + cableAt(c, c.at(6, 1, 7), 4) + ", " + cableAt(c, c.at(6, 1, 7), 5), "false, true, true");
        }

        /** Is there a cable in block b, with an end at the middle of its side face (-1: any)? */
        static boolean cableAt(TestContext c, BlockPos b, int face) {
            return c.level().getBlockEntity(b) instanceof mods.eln.node.voxel.VoxelNodeEntity e && e.getNode() instanceof mods.eln.node.voxel.VoxelNode n
                && n.parts.stream().anyMatch(q -> q instanceof CablePart cp && (face < 0 || cp.cablePorts().stream().anyMatch(o -> o.face() == face && o.z() == 8)));
        }

        /** A route started at a port, aimed at and clicked on the floor beside that port: a waypoint. */
        void nearStartPort(TestContext c) {
            tank(c);
            c.inVoxelBlocks(() -> c.source(Wp9aCases.SOURCE, c.at(1, 1, 7), 50));
            startThere(c, "pipe", iron(), c.at(5, 1, 3), Direction.WEST, new Vec3(0, 0.3, 0.5), 4, 3);
            startThere(c, "cable", KitSupply.of(CableKitItem.kit(CablePart.tierOf("Low Voltage Cable"), 256)), c.at(1, 1, 7), UP, new Vec3(0.65, 0.1, 0.5), 2, 7);
        }

        void startThere(TestContext c, String kind, KitSupply kit, BlockPos device, Direction face, Vec3 in, int x, int z) {
            var p = c.player();
            c.kitClick(p, kit, device, face, Vec3.atLowerCornerOf(device).add(in), false);
            row(kind + ": started at the port", RoutePlacer.active(p.getUUID()), true);
            ends(kind + ": aimed at the floor beside it", preview(c, kit, x, z, 0.5, 0.5), WAYPOINT);
            click(c, kit, x, z, 0.5, 0.5);
            row(kind + ": the route is on, waypoints after a click there", RoutePlacer.active(p.getUUID()) + " " + RoutePlacer.waypoints(p.getUUID()), "true 1");
            forget(c);
        }

        void ends(String what, String said, String end) {
            row(what, said.endsWith(end) ? end : said, end);
        }

        /** Started at port p of the machine at m, on face side, clicked: then aimed at and clicked on the floor before m's
         *  block low there, twice: the route ends on the floor, at none of the machine's ports. */
        void downFrom(TestContext c, String what, BlockPos upper, BlockPos low, Direction side, double y) {
            var p = c.player();
            KitSupply kit = iron();
            Vec3 port = Vec3.atCenterOf(upper).add(side.getStepX() * 0.5, y - 0.5, side.getStepZ() * 0.5);
            var from = PipePlacer.portAtForTests(c.level(), upper, side, port);
            row(what + ": it has a port there", from != null && Math.abs(from.y() - (upper.getY() + y) * 16) < 1, true);
            c.kitClick(p, kit, upper, side, port, false);
            BlockPos floor = low.relative(side).below();
            Vec3 hit = Vec3.atLowerCornerOf(floor).add(0.5, 1, 0.5);
            ends(what + ": aimed at the floor before it, a waypoint", String.valueOf(c.previewAt(p, kit, floor, UP, hit)), WAYPOINT);
            for (int k = 0; k < 2; k++) c.kitClick(p, kit, floor, UP, hit, false);
            var ports = FluidPlacement.portsAt(c.level(), low).stream().filter(q -> q.face() == side.get3DDataValue()).toList();
            row(what + ": laid, from the port clicked alone", RoutePlacer.active(p.getUUID()) + ", low ports piped "
                + ports.stream().filter(q -> Math.abs(PortAt.pointOf(q).y - upper.getY() - y) > 0.01 && FluidPlacement.coupled(c.level(), q)).count() + " of " + (ports.size() > 0)
                + ", upper " + FluidPlacement.portsAt(c.level(), upper).stream().anyMatch(q -> q.face() == side.get3DDataValue() && FluidPlacement.coupled(c.level(), q)),
                "false, low ports piped 0 of true, upper true");
            forget(c);
        }

        void fromHighPort(TestContext c) {
            tank(c);
            BlockPos t = c.at(5, 1, 3);
            downFrom(c, "a tank's high port", t, t, Direction.WEST, 0.75);
            // (the tank itself still takes one from elsewhere)
            KitSupply kit = iron();
            click(c, kit, 5, 0, 0.5, 0.5);
            click(c, kit, 5, 2, 0.5, 0.5);
            ends("from the floor to its north side", preview(c, kit, 5, 2, 0.5, 0.5), LOW);
        }

        void fromMultiblock(TestContext c) {
            BlockPos t = c.at(2, 1, 2);
            PlumbingCases.tank(c, PlumbingCases.IRON_TANK, t, mods.eln.misc.Direction.XP);
            PlumbingCases.tank(c, PlumbingCases.IRON_TANK, t.above(), mods.eln.misc.Direction.XP);
            downFrom(c, "a tank box's upper block", t.above(), t, Direction.WEST, 0.25);
            var coil = StillPotCases.coil(c, c.at(6, 1, 2));
            BlockPos cp = coil.node.coordonate.pos();
            named(c, "a tank box's lower block", t, 5);
            named(c, "a tank box's upper block", t.above(), 6);
            named(c, "a condenser coil's lower cell", cp, 1);
            named(c, "a condenser coil's upper cell", cp.above(), 2);
            downFrom(c, "a condenser coil's gas outlet, on its ghost cell", cp.above(), cp, coil.front.toEnumFacing(), 0.75);
            BlockPos b = c.at(5, 1, 7);
            var base = c.placeTransparent(Ids.transparent("Fractionating Column Base"), b);
            var seg = c.placeTransparent(Ids.transparent("Fractionating Column Segment"), b.above());
            row("a column's segment is part of its base's machine", ((mods.eln.sim.fluid.FluidDevice) seg).machine() == base, true);
            // (a stack is two by two across its axis)
            var low = HeatExchangerCases.lone(c, c.at(1, 1, 7));
            HeatExchangerCases.lone(c, c.at(1, 1, 8));
            HeatExchangerCases.lone(c, c.at(1, 2, 7));
            var high = HeatExchangerCases.lone(c, c.at(1, 2, 8));
            row("a stack of exchangers is one machine", low.group != null && low.machine() == high.machine(), true);
        }

        /** Aimed at a wall beside each open port of the block at cell, at least that many: the preview names it. */
        void named(TestContext c, String what, BlockPos cell, int atLeast) {
            int n = 0;
            for (var q : FluidPlacement.portsAt(c.level(), cell)) {
                String got = PortLabelCases.snapped(c, q);
                if (got == null) continue;
                n++;
                row(what + ": beside its port " + q.label() + " on " + Direction.from3DDataValue(q.face()), got, q.label());
            }
            row(what + ": open ports looked at, " + atLeast + " or more", n >= atLeast ? atLeast : n, atLeast);
        }

        void condenser(TestContext c) {
            var e = c.placeTransparent(ShaftArtCases.PLANT_CONDENSER, c.at(5, 1, 4));
            e.front = mods.eln.misc.Direction.ZN;
            e.reconnect();
            BlockPos at = e.node.coordonate.pos();
            Direction left = e.front.left().toEnumFacing(), front = e.front.toEnumFacing();
            KitSupply kit = iron();
            BlockPos before = at.relative(left).below(), beforeFront = at.relative(front).below();
            click(c, kit, 1, 1, 0.5, 0.5);
            c.kitClick(c.player(), kit, before, UP, Vec3.atLowerCornerOf(before).add(0.5, 1, 0.5), false);
            ends("a line along the floor to its left side, clicked again, says it goes to the cooling water",
                String.valueOf(c.previewAt(c.player(), kit, before, UP, Vec3.atLowerCornerOf(before).add(0.5, 1, 0.5))), CONNECTS + ": Cooling water inlet");
            c.kitClick(c.player(), kit, beforeFront, UP, Vec3.atLowerCornerOf(beforeFront).add(0.5, 1, 0.5), false);
            ends("at its front, one port, by name too", String.valueOf(c.previewAt(c.player(), kit, beforeFront, UP, Vec3.atLowerCornerOf(beforeFront).add(0.5, 1, 0.5))), CONNECTS + ": Condensate outlet");
            forget(c);
            downFrom(c, "the makeup inlet", at, at, left, 0.75);
        }

        void blockedPort(TestContext c) {
            PipeRouter.End port = tank(c);
            BlockPos a = c.at(4, 1, 3);
            KitSupply thin = iron(), wide = KitSupply.of(PipeKitItem.kitVoxels(2, 16 * 16));
            BlockPos beside = c.at(4, 0, 3);
            Vec3 hit = on(c, 4, 3, 0.5, 0.5);
            row("free, a wide pipe goes to the port", text(boxes(c, wide, beside, UP, hit)), "[" + cube(port, 4) + "]");
            // a wide old pipe up past the port: beside a thin pipe's way out of it, in a wide one's
            PipeCases.lay(c, a, 2, 12, 0, 12, 12, 16, 12);
            row("an old pipe in a wide one's way: not to the port", text(boxes(c, wide, beside, UP, hit)).contains(cube(port, 4)), false);
            row("a thin one still goes there", text(boxes(c, thin, beside, UP, hit)), "[" + cube(port, 2) + "]");
            var v = c.voxelByEntity(a);
            v.removePart(0, false);
            if (v.parts.isEmpty()) v.removeEmptyBlock();
            // a thin one along the floor right before it
            PipeCases.lay(c, a, 0, 12, 4, 0, 12, 4, 16);
            click(c, thin, 1, 3, 0.5, 0.5);
            ends("an old pipe right before the port: a waypoint", preview(c, thin, 4, 3, 0.5, 0.5), WAYPOINT);
            click(c, thin, 4, 3, 0.5, 0.5);
            row("and the click adds it", RoutePlacer.waypoints(c.player().getUUID()), 1);
        }

        void nearTakenPort(TestContext c) {
            tank(c);
            KitSupply kit = iron();
            click(c, kit, 1, 3, 0.5, 0.5);
            c.kitClick(c.player(), kit, c.at(5, 1, 3), Direction.WEST, Vec3.atLowerCornerOf(c.at(5, 1, 3)).add(0, 0.3, 0.5), false);
            row("the port is taken", piped(c, Direction.WEST), true);
            var p = c.player();
            String start = text(boxes(c, kit, c.at(4, 0, 3), UP, on(c, 4, 3, 0.5, 0.85)));
            BlockPos cell = c.at(4, 1, 3);
            row("a start beside it is a point on the floor", start, "[" + cube(new PipeRouter.End(cell.getX() * 16L + 8, cell.getY() * 16L + 4, cell.getZ() * 16L + 12, -1), 1) + "]");
            click(c, kit, 1, 5, 0.5, 0.5);
            String at = preview(c, kit, 4, 3, 0.5, 0.85);
            row("a route aimed beside it adds a waypoint", at.endsWith(WAYPOINT) ? WAYPOINT : at, WAYPOINT);
            click(c, kit, 4, 3, 0.5, 0.85);
            row("and the click does", RoutePlacer.waypoints(p.getUUID()), 1);
            click(c, kit, 4, 3, 0.5, 0.85);
            row("and it can be ended there", PipePlacer.active(p.getUUID()), false);
            // clicked up on a wall beside the machine, nearer the low port, the high one in reach
            BlockPos wall = c.at(4, 1, 4);
            c.level().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            Vec3 up = Vec3.atLowerCornerOf(wall).add(0.75, 0.4, 0);
            click(c, kit, 1, 1, 0.5, 0.5);
            c.kitClick(p, kit, wall, Direction.NORTH, up, false);
            ends("clicked again, the other port of that face, free and in reach, is taken instead", String.valueOf(c.previewAt(p, kit, wall, Direction.NORTH, up)), CONNECTS + ": High side port");
        }

        /** Laid by a waypoint clicked again beside the machine: the next port in reach there isn't named over the "Laid" line. */
        void justLaid(TestContext c) {
            tank(c);
            KitSupply kit = iron();
            BlockPos wall = c.at(4, 1, 4);
            c.level().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            Vec3 up = Vec3.atLowerCornerOf(wall).add(0.75, 0.4, 0);
            click(c, kit, 1, 1, 0.5, 0.5);
            for (int k = 0; k < 2; k++) c.kitClick(c.player(), kit, wall, Direction.NORTH, up, false);
            row("laid to the port", piped(c, Direction.WEST) + ", " + PipePlacer.active(c.player().getUUID()), "true, false");
            row("still aimed there: nothing said", c.previewAt(c.player(), kit, wall, Direction.NORTH, up), null);
            preview(c, kit, 1, 7, 0.5, 0.5);
            row("aimed there again: the other port, by name", c.previewAt(c.player(), kit, wall, Direction.NORTH, up), "High side port");
        }

        void onPipe(TestContext c) {
            tank(c);
            KitSupply kit = iron();
            // the block under the one before the north port: solid, then with a pipe and a cable in it, both in reach of the port
            BlockPos n = c.at(5, 0, 2);
            Vec3 corner = Vec3.atLowerCornerOf(n), onPipe = corner.add(8 / 16.0, 13 / 16.0, 12 / 16.0), onCable = corner.add(15 / 16.0, 15 / 16.0, 12 / 16.0);
            String port = cube(PipePlacer.portAtForTests(c.level(), c.at(5, 1, 3), Direction.NORTH, Vec3.atLowerCornerOf(c.at(5, 1, 3)).add(0.5, 0.3, 0)), 2);
            for (Vec3 hit : List.of(onPipe, onCable)) row("a start on the solid block there is the port", text(boxes(c, kit, n, UP, hit)), "[" + port + "]");
            c.level().setBlockAndUpdate(n, Blocks.AIR.defaultBlockState());
            PipeCases.lay(c, n, 0, 8, 12, 0, 8, 12, 16);
            row("a cable goes on the wall beside the pipe", mods.eln.node.voxel.Laying.place(c.level(), n,
                new CablePart(CablePart.tierOf("Low Voltage Cable"), CableCases.EAST, new int[]{16, 14, 0, 16, 14, 16}), null), null);
            row("a start aimed at the pipe is on the pipe", text(boxes(c, kit, n, UP, onPipe)),
                "[" + cube(new PipeRouter.End(n.getX() * 16L + 8, n.getY() * 16L + 12, n.getZ() * 16L + 12, -1), 2) + "]");
            row("one aimed at the cable isn't the port", text(boxes(c, kit, n, UP, onCable)).contains(port), false);
            click(c, kit, 2, 2, 0.5, 0.5);
            String join = String.valueOf(c.previewAt(c.player(), kit, n, UP, onPipe));
            row("a route aimed at the pipe joins it", join.endsWith(" \u2014 joins") ? "joins" : join, "joins");
        }

        /**
         * An old pipe along the floor, a branch up from it, looked at from beside it and at a slant every few centimetres:
         * wherever the crosshair is on it a route starts, and one started elsewhere joins, also where it meets the outline's
         * face at a block's border (AdventurAgent: "Port already connected" there). Its free end is a port, a tank's taken
         * one refused.
         */
        void onOldPipe(TestContext c) {
            for (int z = 2; z <= 6; z++) PipeCases.lay(c, c.at(4, 1, z), 0, 8, 4, 0, 8, 4, 16);
            String branch = c.voxelByEntity(c.at(4, 1, 4)).addJoined(new mods.eln.node.voxel.PipePart(0, new int[]{8, 4, 8, 8, 16, 8}), 8, 4, 8);
            row("a branch up from it", branch, null);
            KitSupply kit = iron();
            var p = c.player();
            var spots = new java.util.TreeMap<String, Integer>();
            List<net.minecraft.world.phys.BlockHitResult> borders = new ArrayList<>();
            // (from 1.5 blocks west of it and from 3 east, looking along it)
            for (double x : new double[]{3, 7.5})
                for (double z = 2.05; z < 7; z += 0.05) {
                    Vec3 feet = Vec3.atLowerCornerOf(c.at(0, 1, 0)).add(x, 0, 1), to = Vec3.atLowerCornerOf(c.at(4, 1, 0)).add(0.5, 0.25, z);
                    Vec3 d = to.subtract(feet.add(0, p.getEyeHeight(), 0));
                    float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z)), pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
                    c.withPlayerAt(p, feet, yaw, pitch, () -> {
                        if (!(mods.eln.node.voxel.SightLine.pick(p, 8) instanceof net.minecraft.world.phys.BlockHitResult bh)
                            || !(c.level().getBlockEntity(bh.getBlockPos()) instanceof mods.eln.node.voxel.VoxelNodeEntity)) return;
                        if (bh.getDirection() == Direction.NORTH && bh.getBlockPos().getZ() > c.at(4, 1, 2).getZ()) borders.add(bh);
                        spots.merge(String.valueOf(KitPreview.previewForTests(p, kit, bh.getBlockPos(), bh.getDirection(), bh.getLocation())), 1, Integer::sum);
                    });
                }
            row("aimed along it, a start is refused nowhere", spots.keySet(), "[null]");
            row("some of those aims are on a face at a border", borders.size() > 5, true);
            click(c, kit, 7, 8, 0.5, 0.5);
            var ends = new java.util.TreeSet<String>();
            for (var bh : borders) {
                String s = String.valueOf(c.previewAt(p, kit, bh.getBlockPos(), Direction.NORTH, bh.getLocation()));
                ends.add(s.endsWith(" \u2014 joins") ? "joins" : s);
            }
            row("and there a route from elsewhere joins", ends, "[joins]");
            forget(c);
            var bh = borders.get(0);
            c.kitClick(p, kit, bh.getBlockPos(), Direction.NORTH, bh.getLocation(), false);
            row("a click there starts one", PipePlacer.active(p.getUUID()), true);
            for (int k = 0; k < 2; k++) click(c, kit, 7, 8, 0.5, 0.5);
            row("which joins the pipe it was clicked on", PipePlacer.active(p.getUUID()) + " " + c.voxelByEntity(bh.getBlockPos()).parts.stream()
                .filter(q -> q instanceof mods.eln.node.voxel.JunctionPart).count(), "false " + (bh.getBlockPos().equals(c.at(4, 1, 4)) ? 2 : 1));
            // its two ends: free, a port with its cube
            BlockPos end = c.at(4, 1, 2);
            Vec3 onEnd = Vec3.atLowerCornerOf(end).add(0.5, 0.25, 0);
            row("its free end is a port", text(boxes(c, kit, end, Direction.NORTH, onEnd)), "[" + cube(new PipeRouter.End(end.getX() * 16L + 8, end.getY() * 16L + 4, end.getZ() * 16L, 2), 2) + "]");
            // a tank on that end: its own port there is taken, refused as ever
            BlockPos t = c.at(4, 1, 1);
            PlumbingCases.tank(c, PlumbingCases.IRON_TANK, t, mods.eln.misc.Direction.XP);
            row("a tank's port with this pipe on it stays refused", String.valueOf(c.previewAt(p, kit, t, Direction.SOUTH, Vec3.atLowerCornerOf(t).add(0.5, 0.25, 1))), "Port already connected");
        }

        /** What a fitting or a device in a voxel block beside a port is aimed at for: not the port. The same spot on a solid
         *  block goes to it. */
        void onDeviceNearPort(TestContext c) {
            tank(c);
            KitSupply kit = iron();
            BlockPos n = c.at(5, 0, 2);
            String port = cube(PipePlacer.portAtForTests(c.level(), c.at(5, 1, 3), Direction.NORTH, Vec3.atLowerCornerOf(c.at(5, 1, 3)).add(0.5, 0.3, 0)), 2);
            // (a ball valve on a pipe along the block's top, clear of the way out of the port)
            Vec3 onValve = Vec3.atLowerCornerOf(n).add(8 / 16.0, 13 / 16.0, 12 / 16.0), onChip = Vec3.atLowerCornerOf(n).add(8 / 16.0, 13 / 16.0, 15 / 16.0);
            for (Vec3 hit : List.of(onValve, onChip)) row("the solid block there: the port", text(boxes(c, kit, n, UP, hit)), "[" + port + "]");
            c.level().setBlockAndUpdate(n, Blocks.AIR.defaultBlockState());
            PipeCases.lay(c, n, 0, 0, 8, 12, 16, 8, 12);
            var v = c.voxelByEntity(n);
            row("a valve on a pipe there", v.addValve(8, 8, 12), null);
            var at = v.aimed(null, onValve);
            row("the aim is on the valve", at.part() >= 0 && v.parts.get(at.part()) instanceof mods.eln.node.voxel.ValvePart, true);
            row("a start aimed at the valve isn't the port", text(boxes(c, kit, n, UP, onValve)).contains(port), false);
            while (!v.parts.isEmpty()) v.removePart(0, false);
            v.removeEmptyBlock();
            c.level().setBlockAndUpdate(n, Blocks.AIR.defaultBlockState());
            PipeCases.lay(c, n, 0, 0, 4, 4, 16, 4, 4);   // (a voxel block, its pipe out of the way)
            var w = c.voxelByEntity(n);
            row("a chip on the wall there", w.placeAnywhere(mods.eln.Eln.sixNodeItem.getDescriptor(Wp9cCases.NOT).newItemStack(), mods.eln.misc.Direction.ZP, 0.5, 0.7, 1, c.player()), null);
            row("the aim is on the chip", w.aimed(null, onChip).element() >= 0, true);
            row("a start aimed at the chip isn't the port", text(boxes(c, kit, n, UP, onChip)).contains(port), false);
        }

        /**
         * The preview's line goes from the action bar when the aim leaves what it was about (AdventurAgent: "No room for a
         * pipe there" stood 3 s over good floor), for a pipe and a cable, onto another block, nothing, or with the kit put
         * away; what a click said stays, and how a route ended with the kit put away or used up.
         */
        void lineGoes(TestContext c) {
            var p = c.listener();
            p.setGameMode(GameType.CREATIVE);
            c.level().setBlockAndUpdate(c.at(2, 1, 2), Blocks.CHEST.defaultBlockState());
            BlockPos t = c.at(6, 1, 2);
            PlumbingCases.tank(c, PlumbingCases.IRON_TANK, t, mods.eln.misc.Direction.XP);
            Vec3 bad = on(c, 2, 2, 0.03, 0.5), good = on(c, 2, 6, 0.5, 0.5), onTank = Vec3.atLowerCornerOf(t).add(0.5, 1, 0.5);
            ItemStack pipe = PipeKitItem.kitVoxels(0, 16 * 16), cable = CableKitItem.kit(CablePart.tierOf("Low Voltage Cable"), 256);
            row("a pipe kit by a chest", aim(c, p, pipe, bad), NO_ROOM);
            row("then on good floor: the line goes", aim(c, p, pipe, good), "");
            row("and nothing more is sent", aim(c, p, pipe, on(c, 3, 6, 0.5, 0.5)), "nothing");
            aim(c, p, pipe, bad);
            row("put away: the line goes", aim(c, p, ItemStack.EMPTY, bad), "");
            String why = aim(c, p, cable, onTank);
            row("a cable kit on a tank says why not", why.length() > 5, true);
            row("then on good floor: the line goes too", aim(c, p, cable, good), "");
            aim(c, p, pipe, bad);
            c.kitClick(p, KitSupply.of(pipe), c.at(2, 0, 6), UP, good, false);
            row("a click", p.lastActionBar(), "Pipe route started");
            row("what it said stays, the aim gone to the sky", aim(c, p, pipe, null), "nothing");
            row("a route on, by the chest again", aim(c, p, pipe, bad), NO_ROOM);
            row("the kit put away: the route's end stays", aim(c, p, ItemStack.EMPTY, bad), "Pipe route cancelled (kit unequipped)");
            // (a kit of just the route's length: the finishing click uses it up)
            p.setGameMode(GameType.SURVIVAL);
            ItemStack last = PipeKitItem.kitVoxels(0, 32);
            aim(c, p, last, good);
            Vec3 to = on(c, 4, 6, 0.5, 0.5);
            c.kitClick(p, KitSupply.held(p), c.at(2, 0, 6), UP, good, false);
            c.kitClick(p, KitSupply.held(p), c.at(4, 0, 6), UP, to, false);
            row("a route of the whole kit on, by the chest", aim(c, p, p.getMainHandItem(), bad), NO_ROOM);
            c.kitClick(p, KitSupply.held(p), c.at(4, 0, 6), UP, to, false);
            row("the click that finishes it", p.lastActionBar(), "Laid 2 blocks of pipe");
            row("uses it up", KitSupply.held(p), null);
            row("what it said stays", aim(c, p, p.getMainHandItem(), to), "nothing");
            RoutePlacer.forget(p.getUUID());
            KitPreview.forget(p.getUUID());
        }

        /** What the preview's next tick puts on p's action bar with that in hand, looking down at a point (null: up at the
         *  sky); "nothing" if no line. */
        static String aim(TestContext c, mods.eln.gametest.ListeningPlayer p, ItemStack hand, Vec3 at) {
            int n = p.actionBar.size();
            p.setItemInHand(InteractionHand.MAIN_HAND, hand);
            Vec3 feet = at == null ? on(c, 8, 8, 0.5, 0.5).add(0, 10, 0) : at.add(0, 0.5, 0);   // (over the plot's barrier ceiling)
            c.withPlayerAt(p, feet, 0, at == null ? -90 : 90, () -> KitPreview.tick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p)));
            return p.actionBar.size() == n ? "nothing" : p.lastActionBar();
        }

        void toolbag(TestContext c) {
            tank(c);
            var p = c.player();
            var level = c.level();
            // a barrel sunk in the floor beside the tank: a block that may have ports, with none
            level.setBlockAndUpdate(c.at(4, 0, 3), Blocks.BARREL.defaultBlockState());
            int signal = CablePart.tierOf("Signal Cable");
            var pipe = ToolbagItem.Kind.pipe(PipeSpec.ofTier(0));
            ItemStack bag = ToolbagCases.bag(CableKitItem.kit(signal, 300), PipeKitItem.kitVoxels(0, 600));
            p.setItemInHand(InteractionHand.MAIN_HAND, bag);
            ToolbagItem.click(p, level, bag, c.at(4, 0, 3), UP, on(c, 4, 3, 0.5, 0.5), false);
            var offered = ToolbagItem.radialForTests(p.getUUID());
            row("a click on a block without a port beside the tank's asks which kit of all, not a pipe's",
                ToolbagItem.pendingForTests(p.getUUID()) + ", signal cable offered " + (offered != null && offered.stream().anyMatch(k -> k != null && !k.pipe())), "true, signal cable offered true");
            level.setBlockAndUpdate(c.at(4, 0, 3), Blocks.STONE.defaultBlockState());
            ToolbagItem.click(p, level, bag, c.at(4, 0, 3), UP, on(c, 4, 3, 0.5, 0.5), false);
            ToolbagItem.choice(p, ToolbagItem.CHOOSE, pipe);
            row("a click on the floor there, iron pipe chosen: a route is on", PipePlacer.active(p.getUUID()), true);
            for (int k = 0; k < 2; k++) ToolbagItem.click(p, level, bag, c.at(1, 0, 3), UP, on(c, 1, 3, 0.5, 0.5), false);
            row("from the port", PipePlacer.active(p.getUUID()) + ", piped " + piped(c, Direction.WEST), "false, piped true");
        }

        public void measure(TestContext c) {
            c.check(id() + ": ran", !rows.isEmpty(), "");
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].equals(r[2]), r[1] + " / " + r[2]);
        }
    }
}
