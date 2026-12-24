package mods.eln.gametest.cases;

import mods.eln.compat.jade.VoxelProbe;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.SightLine;
import mods.eln.node.voxel.ToolbagShears;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelNodeEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Consumer;

/**
 * Which voxel block the crosshair is on (SightLine, #661): a player looks west, level, along a row of blocks. The near one
 * has a pipe across the view, the far one a cable on its far wall, looked at squarely over the pipe: the ray brushes the
 * pipe's outline a voxel over its top and enters the cable.
 */
public final class SightLineCases {
    private SightLineCases() {
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable");
    /** A cable face: a block's west side. */
    static final int WEST = 4;

    public static void addTo(List<TestCase> cases) {
        cases.add(new Past("sight_past_a_brushed_outline", SightLineCases::past));
        cases.add(new Past("sight_stays_on_a_brushed_outline", SightLineCases::stays));
        cases.add(new Past("sight_client_and_server_agree", SightLineCases::agree));
    }

    /** The scene: the near block, the one between, the far one, and the wall behind it. */
    static final class Scene {
        final TestContext c;
        final BlockPos near, mid, far, wall;
        final net.neoforged.neoforge.common.util.FakePlayer player;
        /** Where the player's eye is, a voxel over the pipe's top. */
        Vec3 eye;

        Scene(TestContext c) {
            this.c = c;
            near = c.at(5, 2, 3);
            mid = c.at(4, 2, 3);
            far = c.at(3, 2, 3);
            wall = c.at(2, 2, 3);
            player = c.player();
            c.level().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            PipeCases.lay(c, near, 0, 8, 8, 0, 8, 8, 16);
            cable(far);
            int top = 0;
            for (int[] b : c.voxelByEntity(near).parts.get(0).boxes()) top = Math.max(top, b[4]);
            eye = new Vec3(near.getX() + 1.4, near.getY() + (top + 1) / 16.0, near.getZ() + 0.5);
        }

        /** A cable up the west side of the block at p, across the middle of the view. */
        void cable(BlockPos p) {
            CableCases.voxel(c, p, List.of(new CablePart(LV, WEST, new int[]{0, 0, 8, 0, 16, 8})));
        }

        /** r with the player's eye at from, looking west and pitch degrees down. */
        void look(Vec3 from, float pitch, Runnable r) {
            c.withPlayerAt(player, from.subtract(0, player.getEyeHeight(), 0), 90, pitch, r);
        }

        void look(Runnable r) {
            look(eye, 0, r);
        }

        HitResult game() {
            return player.pick(player.blockInteractionRange(), 1f, false);
        }

        /** What the client's crosshair is on: the game's result through the rule, as LocalPlayerMixin has it. */
        HitResult sight() {
            return SightLine.lookOn(player, 1f, player.blockInteractionRange(), game());
        }

        void on(String what, BlockPos want) {
            HitResult g = game(), s = sight();
            c.check(what, SightLineCases.on(g, near) && SightLineCases.on(s, want), "the game's ray on " + say(g) + ", the crosshair on " + say(s));
        }

        String say(HitResult h) {
            return h.getType() + " " + (h instanceof BlockHitResult b ? b.getBlockPos().equals(near) ? "near" : b.getBlockPos().equals(mid) ? "mid"
                : b.getBlockPos().equals(far) ? "far" : b.getBlockPos().toShortString() : "");
        }
    }

    static boolean on(HitResult h, BlockPos p) {
        return h instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK && b.getBlockPos().equals(p);
    }

    static final class Past implements TestCase {
        final String id;
        final Consumer<Scene> rows;
        Scene s;

        Past(String id, Consumer<Scene> rows) {
            this.id = id;
            this.rows = rows;
        }

        public String id() {
            return id;
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext c) {
            s = new Scene(c);
        }

        public void measure(TestContext c) {
            rows.accept(s);
        }
    }

    /** The cable behind is picked, and everything done there is done to it: middle-click, its tool, the Toolbag's shears,
     *  Jade, breaking. */
    static void past(Scene s) {
        TestContext c = s.c;
        var level = c.level();
        s.look(() -> {
            s.on("past: over the pipe onto the cable behind it: the cable's block", s.far);
            BlockHitResult hit = (BlockHitResult) s.sight();
            var e = (VoxelNodeEntity) level.getBlockEntity(s.far);
            VoxelNode v = c.voxelByEntity(s.far);
            var a = e.aimed(s.eye, hit.getLocation());
            c.check("past: and there the cable", a.part() == 0 && v.parts.get(0) instanceof CablePart, VoxelPickCases.say(v, a));
            c.check("past: the server's own traces have it so", on(SightLine.pick(s.player, s.player.blockInteractionRange()), s.far), "");
            var state = level.getBlockState(s.far);
            var clone = state.getCloneItemStack(s.far, level, true, s.player);
            c.check("past: middle-click gives the cable", clone.getItem() instanceof mods.eln.node.voxel.CableKitItem, clone.toString());
            c.holding(new ItemStack(Items.SHEARS), p -> {
                float got = state.getDestroyProgress(p, level, s.far), want = mods.eln.node.BreakTool.progress(state, p, level, s.far,
                    mods.eln.node.BreakTool.Kind.SHEARS), pick = mods.eln.node.BreakTool.progress(state, p, level, s.far, mods.eln.node.BreakTool.Kind.PICKAXE);
                c.check("past: shears cut it at a cable's speed", got == want && want > pick, got + ", shears " + want + ", pickaxe " + pick);
                return null;
            });
            var bag = ToolbagCases.bag();
            c.holding(bag, p -> {
                try {
                    ToolbagShears.leftClick(p, level, bag, s.near, null);   // (no hit: nothing)
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock(
                        p, s.far, Direction.EAST, net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock.Action.START));
                    String note = String.valueOf(mods.eln.node.voxel.KitPreview.lastNoteForTests(p.getUUID()));
                    // (an empty bag: it has found the cable to cut, and has no shears for it)
                    c.check("past: the Toolbag's shears find the cable", note.contains("No shears"), note);
                } finally {
                    ToolbagShears.forget(p.getUUID());
                    mods.eln.node.voxel.KitPreview.clearNoteForTests(p.getUUID());
                }
                return null;
            });
            // Jade traces for itself and stops at the pipe's outline
            var jade = VoxelProbe.sight(level, (BlockHitResult) s.game(), hit);
            c.check("past: Jade shows the block the crosshair is on", jade == hit && VoxelProbe.sight(level, hit, hit) == null
                && VoxelProbe.sight(level, (BlockHitResult) s.game(), s.game()) == null, "");
            c.inGameMode(s.player, net.minecraft.world.level.GameType.SURVIVAL, () -> {
                s.player.gameMode.destroyBlock(s.far);
            });
            c.check("past: breaking takes the cable and leaves the pipe", level.getBlockState(s.far).isAir() && c.voxelByEntity(s.near) != null
                && c.voxelByEntity(s.near).parts.get(0) instanceof PipePart, level.getBlockState(s.far) + ", near " + level.getBlockState(s.near));
            // a second pipe only brushed on the way to a cable in the block after it (the wall gives way to that block)
            PipeCases.lay(c, s.mid, 0, 8, 8, 0, 8, 8, 16);
            s.cable(s.far);
            s.on("past: over two pipes in a row onto the cable", s.far);
            // a device on that wall instead
            level.removeBlock(s.far, false);
            var hub = VoxelDeviceCases.put(c, VoxelDeviceCases.block(c, s.far), "Hub", mods.eln.misc.Direction.XN, 0, 2, 0, mods.eln.misc.Direction.YP);
            s.on("past: over two pipes in a row onto a device", s.far);
            var on = ((VoxelNodeEntity) level.getBlockEntity(s.far)).aimed(s.eye, s.sight().getLocation());
            c.check("past: and there the device", on.element() == hub.slot, "slot " + on.element());
        });
    }

    /** Where nothing else is met squarely the brushed outline stays picked, as it was. */
    static void stays(Scene s) {
        TestContext c = s.c;
        var level = c.level();
        s.look(new Vec3(s.eye.x, s.near.getY() + 0.5, s.eye.z), 0, () -> s.on("stays: straight at the pipe: the pipe's block", s.near));
        s.look(() -> {
            HitResult g = s.game();
            c.check("stays: the cable out of reach", SightLine.lookOn(s.player, 1f, 3, g) == g, "");
            c.check("stays: a hit traced from another place (another mod's camera) is left alone", ((java.util.function.Supplier<Boolean>) () -> {
                var other = new BlockHitResult(g.getLocation().add(0, 0.01, 0), Direction.EAST, s.near, false);
                return SightLine.lookOn(s.player, 1f, 4.5, other) == other;
            }).get(), "");
            for (var b : new net.minecraft.world.level.block.Block[]{Blocks.STONE, Blocks.GLASS}) {
                level.setBlockAndUpdate(s.mid, b.defaultBlockState());
                s.on("stays: " + b.getName().getString() + " between", s.near);
            }
            level.removeBlock(s.mid, false);
            s.on("stays: (the block between gone: the cable again)", s.far);
            var stand = new net.minecraft.world.entity.decoration.ArmorStand(level, s.mid.getX() + 0.5, s.mid.getY() - 0.5, s.mid.getZ() + 0.5);
            level.addFreshEntity(stand);
            s.on("stays: an entity between", s.near);
            stand.discard();
            // the far block a slab's upper half with a cable under it: the slab is in the way of what is behind it
            level.removeBlock(s.far, false);
            level.setBlockAndUpdate(s.far, Blocks.STONE_SLAB.defaultBlockState().setValue(net.minecraft.world.level.block.SlabBlock.TYPE,
                net.minecraft.world.level.block.state.properties.SlabType.TOP));
            CableCases.voxel(c, s.far, List.of(new CablePart(LV, 0, new int[]{0, 0, 8, 16, 0, 8})));
            s.on("stays: an imitated block there", s.near);
            level.removeBlock(s.far, false);
            s.on("stays: only the wall behind", s.near);
            // a cable up the wall, looked past by a voxel: as easy to hit as ever
            level.removeBlock(s.near, false);
            s.cable(s.far);
        });
        s.look(s.eye.add(0, 0, 2.5 / 16), 0, () -> {
            var v = c.voxelByEntity(s.far);
            HitResult h = s.sight();
            c.check("stays: a cable on a wall, aimed at beside it", on(h, s.far)
                && v.aimed(s.eye.add(0, 0, 2.5 / 16), h.getLocation()).part() == 0, s.say(h));
        });
    }

    /** The crosshair swept over the scene: the block the client names is one the server finds the same part in, also with
     *  its eye a little off the client's. */
    static void agree(Scene s) {
        TestContext c = s.c;
        var level = c.level();
        int[] n = new int[6];
        String[] first = {""};
        long[] ns = new long[2];
        for (double dy = -12; dy <= 6; dy += 0.75)
            for (float pitch = -20; pitch <= 40; pitch += 0.5f) {
                Vec3 from = s.eye.add(0, dy / 16, 0);
                float at = pitch;
                HitResult[] client = new HitResult[1];
                String[] item = {""};
                s.look(from, at, () -> {
                    long t = System.nanoTime();
                    HitResult g = s.game();
                    long u = System.nanoTime();
                    client[0] = SightLine.lookOn(s.player, 1f, s.player.blockInteractionRange(), g);
                    ns[0] += u - t;
                    ns[1] += System.nanoTime() - u;
                    if (!(client[0] instanceof BlockHitResult b) || !(level.getBlockEntity(b.getBlockPos()) instanceof VoxelNodeEntity e)
                        || b.getType() != HitResult.Type.BLOCK) return;
                    n[0]++;
                    if (client[0] != g) n[1]++;
                    item[0] = kind(e, e.aimed(from, b.getLocation()));
                    String server = given(s, b.getBlockPos());
                    if (!server.equals(item[0])) {
                        n[2]++;
                        if (first[0].isEmpty()) first[0] = "eye " + from + " pitch " + at + ": client " + item[0] + ", server " + server;
                    }
                });
                if (item[0].isEmpty() || client[0] == null) continue;
                BlockPos named = ((BlockHitResult) client[0]).getBlockPos();
                for (double off : new double[]{-0.5, 0.5})   // (half a voxel up and down)
                    s.look(from.add(0, off / 16, 0), at, () -> {
                        n[3]++;
                        // (at the very edge of the named block's own outline the lagging ray misses it, as for any block)
                        Vec3 eye = s.player.getEyePosition(1f), to = eye.add(s.player.getViewVector(1f).scale(5.5));
                        if (level.getBlockState(named).getShape(level, named).clip(eye, to, named) == null) return;
                        n[4]++;
                        if (!given(s, named).equals(item[0])) n[5]++;
                    });
            }
        c.check("agree: the server finds the client's part in the block it names", n[0] > 200 && n[1] > 20 && n[2] == 0,
            n[0] + " aims on a voxel block, " + n[1] + " of them past a brushed one, " + n[2] + " taken otherwise; " + first[0]);
        c.check("agree: also with its eye half a voxel off", n[4] > 200 && n[5] == 0, n[3] + " aims, " + n[4] + " still on the block, " + n[5] + " taken otherwise");
        mods.eln.Eln.LOG.info("[sight] the game's trace takes {} ns, looking on along it {} ns more, on average", ns[0] / (121 * 25), ns[1] / (121 * 25));
    }

    /** What is aimed at in e: "cable", "pipe" or "nothing". */
    static String kind(VoxelNodeEntity e, VoxelNode.Aimed a) {
        return a.part() < 0 ? "nothing" : e.parts().get(a.part()) instanceof CablePart ? "cable" : "pipe";
    }

    /** What the server gives for a middle-click on the block at p, which it traces for itself. */
    static String given(Scene s, BlockPos p) {
        var item = s.c.level().getBlockState(p).getCloneItemStack(p, s.c.level(), true, s.player).getItem();
        return item instanceof mods.eln.node.voxel.CableKitItem ? "cable" : item instanceof mods.eln.node.voxel.PipeKitItem ? "pipe" : "nothing";
    }
}
