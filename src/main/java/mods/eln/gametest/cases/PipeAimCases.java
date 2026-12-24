package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CableKitItem;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.KitPreview;
import mods.eln.node.voxel.KitSupply;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipePlacer;
import mods.eln.node.voxel.PipeRouter;
import mods.eln.node.voxel.PipeSpec;
import mods.eln.node.voxel.RoutePlacer;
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
 * size, the port cube only at a port, and why where none can start.
 */
public final class PipeAimCases {
    private PipeAimCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Aim("markers"));
        cases.add(new Aim("no_room"));
    }

    static final Direction UP = Direction.UP;
    static final String NO_ROOM = "No room for a pipe there";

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
                    default -> noRoom(c);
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

        public void measure(TestContext c) {
            c.check(id() + ": ran", !rows.isEmpty(), "");
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].equals(r[2]), r[1] + " / " + r[2]);
        }
    }
}
