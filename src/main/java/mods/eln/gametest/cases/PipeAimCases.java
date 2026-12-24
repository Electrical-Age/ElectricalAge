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
 * size, the port cube only at a port, and why where none can start; a point near a machine's free port is that port (it
 * starts or finishes there, with the port cube), but not one near a taken port, on a pipe, or too far; and the Toolbag
 * starts from the ports of the block clicked only.
 */
public final class PipeAimCases {
    private PipeAimCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Aim("markers"));
        cases.add(new Aim("no_room"));
        cases.add(new Aim("near_port"));
        cases.add(new Aim("near_start_port"));
        cases.add(new Aim("near_taken_port"));
        cases.add(new Aim("on_pipe_near_port"));
        cases.add(new Aim("toolbag"));
    }

    static final Direction UP = Direction.UP;
    static final String NO_ROOM = "No room for a pipe there", CONNECTS = " \u2014 connects", WAYPOINT = " \u2014 waypoint";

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
                    case "near_start_port" -> nearStartPort(c);
                    case "near_taken_port" -> nearTakenPort(c);
                    case "on_pipe_near_port" -> onPipe(c);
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
            row("one further off isn't", text(boxes(c, kit, beside, UP, on(c, 4, 3, 0.3, 0.8))).equals("[" + cube + "]"), false);
            click(c, kit, 1, 3, 0.5, 0.5);
            String far = preview(c, kit, 4, 3, 0.3, 0.8), near = preview(c, kit, 4, 3, 0.5, 0.5);
            row("a route aimed further off adds a waypoint", far.endsWith(WAYPOINT) ? WAYPOINT : far, WAYPOINT);
            row("beside the port it connects", near.endsWith(CONNECTS) ? CONNECTS : near, CONNECTS);
            row("and has the port cube", text(boxes(c, kit, beside, UP, on(c, 4, 3, 0.5, 0.5))).contains(cube), true);
            click(c, kit, 4, 3, 0.5, 0.5);
            row("the click finishes it there", PipePlacer.active(c.player().getUUID()) + ", piped " + piped(c, Direction.WEST), "false, piped true");
            // from a click beside another port, to the floor
            click(c, kit, 5, 2, 0.5, 0.6);
            click(c, kit, 1, 1, 0.5, 0.5);
            click(c, kit, 1, 1, 0.5, 0.5);
            row("a route started beside a port starts at it", PipePlacer.active(c.player().getUUID()) + ", piped " + piped(c, Direction.NORTH), "false, piped true");
        }

        /** A route started at a port, aimed at and clicked on the floor beside that port: it is the start, for a pipe as
         *  for a cable. */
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
            row(kind + ": the floor beside it is the start", preview(c, kit, x, z, 0.5, 0.5), "That's the start. Finish elsewhere, or sneak-click to cancel.");
            click(c, kit, x, z, 0.5, 0.5);
            row(kind + ": a click there adds no waypoint, the route stays on", RoutePlacer.active(p.getUUID()) + " " + RoutePlacer.waypoints(p.getUUID()), "true 0");
            forget(c);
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
                "[" + cube(new PipeRouter.End(n.getX() * 16L + 8, n.getY() * 16L + 12, n.getZ() * 16L + 12, -1), 1) + "]");
            row("one aimed at the cable isn't the port", text(boxes(c, kit, n, UP, onCable)).contains(port), false);
            click(c, kit, 2, 2, 0.5, 0.5);
            String join = String.valueOf(c.previewAt(c.player(), kit, n, UP, onPipe));
            row("a route aimed at the pipe joins it", join.endsWith(" \u2014 joins") ? "joins" : join, "joins");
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
