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
    static final int SIGNAL = CablePart.tierOf("Signal Cable");
    /** A cable face: a block's west side. */
    static final int WEST = 4;

    public static void addTo(List<TestCase> cases) {
        cases.add(new Past("sight_past_a_brushed_outline", SightLineCases::past));
        cases.add(new Past("sight_stays_on_a_brushed_outline", SightLineCases::stays));
        cases.add(new Past("sight_client_and_server_agree", s -> agree(s, "pipe, cable")));
        cases.add(new Past("sight_client_and_server_agree_mixed", SightLineCases::mixed));
        cases.add(new Past("sight_imitated_blocks_stop_it", SightLineCases::imitated));
        cases.add(new Past("sight_device_pin_keeps_its_target", SightLineCases::pin));
        cases.add(new Past("sight_follows_the_reach", SightLineCases::reach));
        cases.add(new Past("sight_items_own_rays", SightLineCases::items));
        cases.add(new Past("sight_not_with_a_block_in_hand", SightLineCases::blockInHand));
        cases.add(new Past("sight_jade_after_a_sweep", SightLineCases::jade));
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
            var jade = VoxelProbe.sight(level, s.eye, (BlockHitResult) s.game(), hit);
            c.check("past: Jade shows the block the crosshair is on", jade == hit && VoxelProbe.sight(level, s.eye, hit, hit) == null
                && VoxelProbe.sight(level, s.eye, (BlockHitResult) s.game(), s.game()) == null, "");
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

    /** Puts state at p with parts in it: a voxel block that imitates it. */
    static void imitating(Scene s, BlockPos p, net.minecraft.world.level.block.state.BlockState state, mods.eln.node.voxel.VoxelPart... parts) {
        s.c.level().removeBlock(p, false);
        s.c.level().setBlockAndUpdate(p, state);
        for (var part : parts) {
            String err = mods.eln.node.voxel.Laying.place(s.c.level(), p, part, null);
            if (err != null) throw new IllegalStateException("at " + p + ": " + err);
        }
        if (((VoxelNodeEntity) s.c.level().getBlockEntity(p)).host() == null) throw new IllegalStateException("imitates nothing at " + p);
    }

    /** An imitated block hides what is behind it: in the near block, between, in the far one; also from a client that names
     *  the cable behind it all the same. */
    static void imitated(Scene s) {
        TestContext c = s.c;
        var level = c.level();
        var slab = Blocks.STONE_SLAB.defaultBlockState().setValue(net.minecraft.world.level.block.SlabBlock.TYPE,
            net.minecraft.world.level.block.state.properties.SlabType.TOP);
        // (its upper half on the east side, before a cable high on the west wall)
        var stairs = Blocks.STONE_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, Direction.EAST);
        var high = new CablePart(LV, WEST, new int[]{0, 8, 8, 0, 16, 8});
        java.util.function.Supplier<CablePart> low = () -> new CablePart(LV, 0, new int[]{0, 0, 8, 16, 0, 8});
        s.look(() -> {
            level.removeBlock(s.far, false);
            CableCases.voxel(c, s.far, List.of(high));
            s.on("imitated: (a cable high on the far wall, nothing before it)", s.far);
            c.check("imitated: (and breaking finds it there)", named(s, s.far) != null, "");
            imitating(s, s.far, stairs, new CablePart(LV, WEST, new int[]{0, 8, 8, 0, 16, 8}));
            s.on("imitated: stairs in the far block, before its cable", s.near);
            level.removeBlock(s.far, false);
            CableCases.voxel(c, s.far, List.of(new CablePart(LV, WEST, new int[]{0, 8, 8, 0, 16, 8})));
            imitating(s, s.mid, slab, low.get());
            s.on("imitated: a slab in the block between", s.near);
            c.check("imitated: and a client naming the cable behind it takes nothing", named(s, s.far) == null, "" + named(s, s.far));
            level.removeBlock(s.mid, false);
            c.check("imitated: (the slab gone: the cable)", named(s, s.far) != null, "");
            imitating(s, s.near, slab, low.get());
            s.on("imitated: a slab in the near block", s.near);
            c.check("imitated: nor past the near one", named(s, s.far) == null, "" + named(s, s.far));
            // a pipe in front of the imitated block, in the same voxel block
            imitating(s, s.near, stairs.setValue(net.minecraft.world.level.block.StairBlock.FACING, Direction.WEST),
                new PipePart(mods.eln.node.voxel.PipeSpec.ofTier(0), new int[]{12, 12, 0, 12, 12, 16}));
            var a = named(s, s.near);
            c.check("imitated: (a pipe before the near one's stairs)", a != null && a.part() == 0, "" + a);
            c.check("imitated: nor past a pipe and what is imitated behind it", named(s, s.far) == null, "" + named(s, s.far));
            level.removeBlock(s.near, false);
            c.check("imitated: (the near block gone: the cable)", named(s, s.far) != null, "");
        });
    }

    /** What breaking takes in the block at p when the client names it: the server's own ray there. */
    static VoxelNode.Aimed named(Scene s, BlockPos p) {
        return mods.eln.node.voxel.VoxelNodeBlock.aimedBy((VoxelNodeEntity) s.c.level().getBlockEntity(p), p, s.player);
    }

    /** A device's pin is aimed at a voxel round (PIN_AIM), also with a cable right behind it. */
    static void pin(Scene s) {
        TestContext c = s.c;
        var level = c.level();
        level.removeBlock(s.near, false);
        level.removeBlock(s.far, false);
        var v = VoxelDeviceCases.block(c, s.near);
        var device = VoxelDeviceCases.put(c, v, "Power Resistor", mods.eln.misc.Direction.YN, 0, 0, 0, mods.eln.misc.Direction.XP);
        int[] pin = null;   // (the southmost, beside the body as seen from the east)
        for (int[] b : v.elementBoxes(device.slot).stream().skip(1).toList()) if (pin == null || b[2] > pin[2]) pin = b;
        if (pin == null || pin[2] < v.elementBoxes(device.slot).get(0)[5]) throw new IllegalStateException("no pin beside the body");
        int z = (pin[2] + pin[5]) / 2;
        CableCases.voxel(c, s.far, List.of(new CablePart(LV, WEST, new int[]{0, 0, z, 0, 16, z})));
        String at = "pin " + java.util.Arrays.toString(pin);
        for (double over : new double[]{0.5, 0.9}) {
            Vec3 eye = new Vec3(s.eye.x, s.near.getY() + (pin[4] + over) / 16, s.near.getZ() + (pin[2] + pin[5]) / 32.0);
            s.look(eye, 0, () -> {
                s.on("pin: " + over + " voxels over the " + at, s.near);
                var a = s.sight() instanceof BlockHitResult h ? v.aimed(eye, h.getLocation()) : null;
                c.check("pin: and there the device", a != null && a.element() == device.slot, "" + a);
                c.check("pin: the server's preview too", on(SightLine.pick(s.player, s.player.blockInteractionRange()), s.near), "");
            });
        }
        Vec3 clear = new Vec3(s.eye.x, s.near.getY() + (pin[4] + 1.5) / 16, s.near.getZ() + (pin[2] + pin[5]) / 32.0);
        s.look(clear, 0, () -> c.check("pin: 1.5 voxels over it, clear of it: the cable", on(s.sight(), s.far), s.say(s.sight())));
    }

    /** As far as the player reaches, no farther: with the reach changed (an attribute), and in creative. */
    static void reach(Scene s) {
        TestContext c = s.c;
        var range = s.player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_INTERACTION_RANGE);
        double had = range.getBaseValue();
        double[] to = new double[1];
        s.look(() -> to[0] = s.eye.distanceTo(s.sight().getLocation()));
        try {
            range.setBaseValue(to[0] - 0.05);
            s.look(() -> s.on("reach: shorter than to the cable", s.near));
            range.setBaseValue(to[0] + 0.05);
            s.look(() -> s.on("reach: just as far as the cable", s.far));
            range.setBaseValue(8);
            Vec3 back = s.eye.add(1.5, 0, 0);
            s.look(back, 0, () -> {
                s.on("reach: 8 blocks, from 1.5 farther back", s.far);
                c.check("reach: and breaking finds the cable", named(s, s.far) != null && named(s, s.far).part() == 0, "" + named(s, s.far));
            });
        } finally {
            range.setBaseValue(had);
        }
        // between the two reaches, 4.5 and 5 blocks
        Vec3 back = s.eye.add(4.75 - to[0], 0, 0);
        s.look(back, 0, () -> {
            for (var mode : new net.minecraft.world.level.GameType[]{net.minecraft.world.level.GameType.SURVIVAL, net.minecraft.world.level.GameType.CREATIVE}) {
                boolean creative = mode == net.minecraft.world.level.GameType.CREATIVE;
                c.inGameMode(s.player, mode, () -> {
                    attributes(s.player);
                    c.check("reach: (" + mode.getName() + "'s)", s.player.blockInteractionRange() == (creative ? 5 : 4.5), "" + s.player.blockInteractionRange());
                    s.on("reach: a cable 4.75 blocks away, in " + mode.getName(), creative ? s.far : s.near);
                });
            }
        });
        attributes(s.player);
        c.check("reach: (put back)", s.player.blockInteractionRange() == 4.5, "" + s.player.blockInteractionRange());
    }

    /** The reach its game mode gives, as a player's tick sets it (a fake player has none). */
    static void attributes(net.minecraft.server.level.ServerPlayer p) {
        try {
            var m = net.minecraft.server.level.ServerPlayer.class.getDeclaredMethod("updatePlayerAttributes");
            m.setAccessible(true);
            m.invoke(p);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A bucket traces for itself (Item.getPlayerPOVHitResult): on the block the crosshair is on, or on fluid before it. */
    static void items(Scene s) {
        TestContext c = s.c;
        var level = c.level();
        var none = net.minecraft.world.level.ClipContext.Fluid.NONE;
        var source = net.minecraft.world.level.ClipContext.Fluid.SOURCE_ONLY;
        s.look(() -> {
            s.on("items: (the crosshair on the cable)", s.far);
            c.check("items: an item's own ray too", on(net.minecraft.world.item.Item.getPlayerPOVHitResult(level, s.player, none), s.far), "");
            c.holding(new ItemStack(Items.WATER_BUCKET), p -> {
                p.getMainHandItem().use(level, p, net.minecraft.world.InteractionHand.MAIN_HAND);
                c.check("items: water goes into the cable's block, not the pipe's", !level.getFluidState(s.far).isEmpty()
                    && level.getFluidState(s.near).isEmpty(), level.getBlockState(s.far) + ", " + level.getBlockState(s.near));
                return null;
            });
            level.setBlockAndUpdate(s.far, level.getBlockState(s.far).setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, false));
            level.setBlockAndUpdate(s.mid, Blocks.WATER.defaultBlockState());
            s.on("items: the crosshair looks through water", s.far);
            c.check("items: a ray that stops at water stops there", on(net.minecraft.world.item.Item.getPlayerPOVHitResult(level, s.player, source), s.mid), "");
            c.check("items: and one that doesn't, not", on(net.minecraft.world.item.Item.getPlayerPOVHitResult(level, s.player, none), s.far), "");
            c.holding(new ItemStack(Items.BUCKET), p -> {
                p.getMainHandItem().use(level, p, net.minecraft.world.InteractionHand.MAIN_HAND);
                c.check("items: a bucket takes that water", level.getBlockState(s.mid).isAir(), "" + level.getBlockState(s.mid));
                return null;
            });
            var pipe = level.getBlockState(s.near);
            level.setBlockAndUpdate(s.near, pipe.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true));
            c.check("items: a waterlogged pipe's own water first", on(net.minecraft.world.item.Item.getPlayerPOVHitResult(level, s.player, source), s.near)
                && on(net.minecraft.world.item.Item.getPlayerPOVHitResult(level, s.player, none), s.far), "");
            level.setBlockAndUpdate(s.near, pipe);
            level.removeBlock(s.mid, false);
            level.removeBlock(s.far, false);
            level.setBlockAndUpdate(s.mid, Blocks.WATER.defaultBlockState());
            c.check("items: water with no cable behind it: the pipe, as before",
                on(net.minecraft.world.item.Item.getPlayerPOVHitResult(level, s.player, source), s.near), "");
            level.removeBlock(s.mid, false);
        });
    }

    /** A block in the main hand goes against the pipe, as before: against a cable right behind there is no room for it. */
    static void blockInHand(Scene s) {
        TestContext c = s.c;
        var level = c.level();
        level.removeBlock(s.far, false);
        s.cable(s.mid);
        s.look(s.eye.add(1.2, 0, 0), 0, () -> {   // (clear of where the stone goes)
            s.on("in hand: nothing: the cable in the block right behind", s.mid);
            c.holding(VoxelDeviceCases.desc("Hub").newItemStack(), p -> {
                s.on("in hand: a six-node device: the cable", s.mid);
                return null;
            });
            c.holding(ToolbagCases.bag(), p -> {
                s.on("in hand: the Toolbag: the cable", s.mid);
                return null;
            });
            c.holding(mods.eln.Eln.transparentNodeItem.getDescriptor(Ids.transparent("Boiler")).newItemStack(), p -> {
                s.on("in hand: a machine: the pipe", s.near);
                return null;
            });
            c.holding(new ItemStack(Blocks.STONE), p -> {
                s.on("in hand: stone: the pipe", s.near);
                c.check("in hand: stone: the server's own trace too", on(SightLine.pick(p, p.blockInteractionRange()), s.near), "");
                c.check("in hand: stone: breaking finds what the client names, either way", named(s, s.near) != null && named(s, s.mid) != null, "");
                p.setShiftKeyDown(true);   // (without it the click is the voxel block's)
                net.minecraft.world.InteractionResult r;
                try {
                    r = p.gameMode.useItemOn(p, level, p.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND, (BlockHitResult) s.sight());
                } finally {
                    p.setShiftKeyDown(false);
                }
                c.check("in hand: stone is placed against the pipe", level.getBlockState(s.near.east()).is(Blocks.STONE), r + ", "
                    + level.getBlockState(s.near.east()) + ", clicked " + ((BlockHitResult) s.sight()).getDirection());
                return null;
            });
            level.removeBlock(s.near.east(), false);
        });
    }

    /** Jade's ray is this frame's, the game's hit may be the last tick's: used only where Jade's own ray would go on to it. */
    static void jade(Scene s) {
        TestContext c = s.c;
        var level = c.level();
        HitResult[] old = new HitResult[1];
        s.look(() -> {
            old[0] = s.sight();
            c.check("jade: on the cable, over the pipe", VoxelProbe.sight(level, s.eye, (BlockHitResult) s.game(), old[0]) == old[0], "");
            c.check("jade: no eye: its own", VoxelProbe.sight(level, null, (BlockHitResult) s.game(), old[0]) == null, "");
        });
        // swept down onto the pipe
        s.look(s.eye, 8, () -> {
            s.on("jade: (now on the pipe)", s.near);
            c.check("jade: swept onto the pipe: the pipe at once", VoxelProbe.sight(level, s.eye, (BlockHitResult) s.game(), old[0]) == null, "");
        });
        // swept aside along the pipe, still over it, past the cable
        c.withPlayerAt(s.player, s.eye.subtract(0, s.player.getEyeHeight(), 0), 80, 0, () -> {
            HitResult g = s.game();
            c.check("jade: swept past the cable along the pipe: the pipe at once", on(g, s.near)
                && VoxelProbe.sight(level, s.eye, (BlockHitResult) g, old[0]) == null, s.say(g) + " at " + g.getLocation().subtract(s.eye) + ", looking " + s.player.getViewVector(1f));
        });
    }

    /** Several cables, a pipe and devices in both blocks. */
    static void mixed(Scene s) {
        TestContext c = s.c;
        PipeCases.lay(c, s.near, 0, 12, 12, 0, 12, 12, 16);
        CableCases.voxel(c, s.near, List.of(new CablePart(LV, 0, new int[]{0, 0, 4, 16, 0, 4})),
            List.of(new CablePart(SIGNAL, WEST, new int[]{0, 0, 12, 0, 16, 12})));
        VoxelDeviceCases.put(c, c.voxelByEntity(s.near), "Hub", mods.eln.misc.Direction.YN, 3, 0, 4, mods.eln.misc.Direction.XP);
        CableCases.voxel(c, s.far, List.of(new CablePart(SIGNAL, WEST, new int[]{0, 0, 4, 0, 16, 4})),
            List.of(new CablePart(LV, 0, new int[]{0, 0, 2, 16, 0, 2})));
        VoxelDeviceCases.put(c, c.voxelByEntity(s.far), "Hub", mods.eln.misc.Direction.YN, 3, 0, 4, mods.eln.misc.Direction.XP);
        for (double dz : new double[]{-6, -4, -1, 0, 3}) {
            Vec3 had = s.eye;
            s.eye = had.add(0, 0, dz / 16);
            agree(s, "mixed, " + dz + " voxels aside");
            s.eye = had;
        }
    }

    /**
     * The crosshair swept over the scene: in the block the client names the server finds the very part or device the client
     * picked, and with its eye half a voxel off the client's still finds something there. Both sides run here on the
     * server's own block entities and player: it checks the two ways of finding the block (the crosshair's rule and the
     * server's search in a named block), not what the client was sent (VoxelPickCases reads a publish) nor the network.
     */
    static void agree(Scene s, String scene) {
        TestContext c = s.c;
        var level = c.level();
        int[] n = new int[6];
        String[] first = {"", ""};
        long[] ns = new long[3];
        var seen = new java.util.HashSet<String>();
        for (double dy = -12; dy <= 6; dy += 0.75)
            for (float pitch = -20; pitch <= 40; pitch += 0.5f) {
                Vec3 from = s.eye.add(0, dy / 16, 0);
                float at = pitch;
                BlockPos[] named = {null};
                s.look(from, at, () -> {
                    long t = System.nanoTime();
                    HitResult g = s.game();
                    long u = System.nanoTime();
                    HitResult client = SightLine.lookOn(s.player, 1f, s.player.blockInteractionRange(), g);
                    ns[0] += u - t;
                    ns[1] += System.nanoTime() - u;
                    ns[2]++;
                    if (!(client instanceof BlockHitResult b) || !(level.getBlockEntity(b.getBlockPos()) instanceof VoxelNodeEntity e)
                        || b.getType() != HitResult.Type.BLOCK) return;
                    named[0] = b.getBlockPos();
                    n[0]++;
                    if (client != g) n[1]++;
                    var want = e.aimed(from, b.getLocation());
                    seen.add(s.say(b) + want);
                    var server = named(s, b.getBlockPos());
                    if (!want.equals(server)) {
                        n[2]++;
                        if (first[0].isEmpty()) first[0] = "eye " + from + " pitch " + at + ": client " + want + ", server " + server;
                    }
                });
                if (named[0] == null) continue;
                for (double off : new double[]{-0.5, 0.5})   // (half a voxel up and down)
                    s.look(from.add(0, off / 16, 0), at, () -> {
                        n[3]++;
                        // (at the very edge of the named block's own outline the lagging ray misses it, as for any block)
                        Vec3 eye = s.player.getEyePosition(1f), to = eye.add(s.player.getViewVector(1f).scale(5.5));
                        if (level.getBlockState(named[0]).getShape(level, named[0]).clip(eye, to, named[0]) == null) return;
                        n[4]++;
                        var a = named(s, named[0]);
                        if (a == null || a.element() < 0 && a.part() < 0) {
                            n[5]++;
                            if (first[1].isEmpty()) first[1] = "eye " + eye + " pitch " + at + ": " + s.say(new BlockHitResult(eye, Direction.UP, named[0], false)) + " " + a;
                        }
                    });
            }
        c.check("agree (" + scene + "): the server finds the client's part in the block it names", n[0] > 200 && n[1] > 20 && n[2] == 0 && seen.size() > 1,
            n[0] + " aims on a voxel block, " + n[1] + " of them past a brushed one, " + n[2] + " taken otherwise; " + seen.size() + " things; " + first[0]);
        c.check("agree (" + scene + "): also with its eye half a voxel off", n[4] > 200 && n[5] == 0, n[3] + " aims, " + n[4] + " still on the block, "
            + n[5] + " finding nothing; " + first[1]);
        mods.eln.Eln.LOG.info("[sight] {}: {} aims, {} past a brushed one, {} things, {} with an eye off; the game's trace takes {} ns, looking on {} ns more",
            scene, n[0], n[1], seen, n[4], ns[0] / ns[2], ns[1] / ns[2]);
    }
}
