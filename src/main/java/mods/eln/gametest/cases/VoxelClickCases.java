package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.LabCommands;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.six.SixNode;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.ValvePart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.server.PlayerKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * A plain right-click (not sneaking) on a voxel block with something in hand that isn't for it (AdventurAgent: a stone
 * or an incubator clicked on a chiselled block did nothing): it goes where the game puts it on any block, in front of
 * the face clicked, and the voxel block stays as it was; but a click the block uses never places anything too.
 */
public final class VoxelClickCases {
    private VoxelClickCases() {
    }

    enum Scene {
        /** Stone, a lower corner carved off: the top, east and south faces whole. */
        CHISELLED,
        /** Stone, a corner of the top and of the east face carved off, 4 voxels: not the middle. */
        NOTCHED,
        /** Stone, a quarter of the top carved off, up to the middle. */
        QUARTER,
        /** Only a cable along x on a stone's top; only an upright pipe; the pipe with an on/off valve. */
        CABLE, PIPE, VALVE,
        /** A chiselled block with only a cable in the block above, across its far side. */
        CABLE_ABOVE,
        /** A chiselled block, a device on it: clicked are the device and its block. */
        SWITCH, RELAY, GROUND
    }

    /** held clicked at face on the scene's block: what is placed in front ("air" for nothing), and whether the block (or
     *  the wrench key) takes the click. */
    record Row(Scene scene, String held, Direction face, String front, boolean used) {
        String name() {
            return held + " on " + scene + " " + face;
        }
    }

    static final String INCUBATOR = "48V Egg Incubator", TANK = "Iron Tank", KEY = "stone, wrench key";
    static final Direction UP = Direction.UP, EAST = Direction.EAST;

    static final Row[] PLACED = {
        new Row(Scene.CHISELLED, "stone", UP, "stone", false), new Row(Scene.CHISELLED, "stone", EAST, "stone", false),
        new Row(Scene.CHISELLED, "torch", UP, "torch", false), new Row(Scene.CHISELLED, "torch", EAST, "wall_torch", false),
        new Row(Scene.CHISELLED, INCUBATOR, UP, INCUBATOR, false), new Row(Scene.CHISELLED, TANK, UP, TANK, false),
        new Row(Scene.CHISELLED, TANK, EAST, TANK, false),
        // (the game's own rule: a standing torch needs the middle of the face, a wall torch all of it)
        new Row(Scene.NOTCHED, "torch", UP, "torch", false), new Row(Scene.NOTCHED, "torch", EAST, "air", false), new Row(Scene.NOTCHED, "stone", EAST, "stone", false),
        new Row(Scene.QUARTER, "torch", UP, "air", false), new Row(Scene.QUARTER, "stone", UP, "stone", false),
        // (beside a cable or pipe, as beside a rail; a torch has nothing to stand on)
        new Row(Scene.CABLE, "stone", UP, "stone", false), new Row(Scene.CABLE, "stone", EAST, "stone", false), new Row(Scene.CABLE, "torch", UP, "air", false),
        new Row(Scene.PIPE, "stone", EAST, "stone", false), new Row(Scene.VALVE, "stone", EAST, "stone", false),
        new Row(Scene.CABLE_ABOVE, "stone", UP, "voxel_node", false),
        // (a device with no use for the click)
        new Row(Scene.GROUND, "stone", UP, "stone", false),
    };
    static final Row[] USED = {
        new Row(Scene.SWITCH, "stone", UP, "air", true), new Row(Scene.RELAY, "stone", UP, "air", true),
        new Row(Scene.VALVE, "air", EAST, "air", true),
        new Row(Scene.CHISELLED, KEY, UP, "air", true), new Row(Scene.CABLE, KEY, UP, "air", true), new Row(Scene.GROUND, KEY, UP, "air", true),
        new Row(Scene.CABLE, "MultiMeter", UP, "air", true), new Row(Scene.PIPE, "MultiMeter", EAST, "air", true),
        new Row(Scene.CABLE, "Red Brush", UP, "air", true),
        // (nothing of the block's: the item's own use next, on the client too, or the other hand's)
        new Row(Scene.CHISELLED, "bread", UP, "air", false), new Row(Scene.CABLE, "shield", UP, "air", false),
        new Row(Scene.CHISELLED, "air", UP, "air", false), new Row(Scene.PIPE, "air", EAST, "air", false),
    };

    public static void addTo(List<TestCase> cases) {
        cases.add(new ClickCase("ordinary items on voxel blocks", PLACED));
        cases.add(new ClickCase("clicks a voxel block uses", USED));
        cases.add(new HandsCase());
        cases.add(new BucketCase());
        cases.add(new KeptCase());
        cases.add(new FlowCase());
        cases.add(new WaterCase());
    }

    static ItemStack stack(String held) {
        if (held.equals(INCUBATOR) || held.equals(TANK)) return Eln.transparentNodeItem.getDescriptor(LabCommands.transparentId(held)).newItemStack(2);
        if (held.equals("MultiMeter") || held.endsWith("Brush")) return Eln.findItemStack(held, 1);
        var i = switch (held) {
            case "stone", KEY -> Items.STONE;
            case "torch" -> Items.TORCH;
            case "bread" -> Items.BREAD;
            case "shield" -> Items.SHIELD;
            default -> Items.AIR;
        };
        return i == Items.AIR ? ItemStack.EMPTY : new ItemStack(i, i == Items.SHIELD ? 1 : 2);
    }

    /** Build the scene; the block clicked is p, or for a device the one above it. */
    static BlockPos build(TestContext c, Scene s, BlockPos p) {
        switch (s) {
            case CABLE -> {
                c.floor(p.below());
                ChiselledSupportCases.cable(c, p, 0, 0, 16, 0, 8);
                return p;
            }
            case PIPE, VALVE -> {
                PipeCases.lay(c, p, 0, 8, 0, 8, 8, 16, 8);
                if (s == Scene.VALVE) {
                    String err = c.voxelByEntity(p).addValve(8, 8, 8, ValvePart.ON_OFF);
                    if (err != null) throw new IllegalStateException(err);
                }
                return p;
            }
            default -> {
            }
        }
        c.floor(p);
        switch (s) {
            case NOTCHED -> {
                ChiselledSupportCases.carve(c, p, 4, 0, 15, 0);
                ChiselledSupportCases.carve(c, p, 4, 15, 0, 0);
            }
            case QUARTER -> ChiselledSupportCases.carve(c, p, 8, 0, 15, 0);
            default -> ChiselledSupportCases.carve(c, p, 8, 0, 0, 0);
        }
        String device = s == Scene.SWITCH ? "Low Voltage Switch" : s == Scene.RELAY ? "Low Voltage Relay" : s == Scene.GROUND ? "Ground Cable" : null;
        if (s == Scene.CABLE_ABOVE) CableCases.voxel(c, p.above(), List.of(new CablePart(VoxelDeviceCases.SIGNAL, 1, new int[]{0, 16, 2, 16, 16, 2})));
        if (device == null) return p;
        ChiselledSupportCases.click(c, device, UP, ChiselledSupportCases.on(p, UP, 8.5, 8.5));
        return p.above();
    }

    /** What stands at p: a machine's name, else the block's. */
    static String at(TestContext c, BlockPos p) {
        if (c.nodeAt(p) instanceof mods.eln.node.transparent.TransparentNode n && n.element != null) return n.element.transparentNodeDescriptor.name;
        return BuiltInRegistries.BLOCK.getKey(c.level().getBlockState(p).getBlock()).getPath();
    }

    /** The voxel block at p as it is: its state, parts and devices, and what is left of the block it imitates. */
    static String kept(TestContext c, BlockPos p) {
        if (!(c.nodeAt(p) instanceof VoxelNode v)) return at(c, p) + " " + c.level().getBlockState(p);
        return c.level().getBlockState(p) + " " + v.parts.size() + " " + ChiselledSupportCases.devices(c, p) + v.host + " " + v.hostBoxes().size();
    }

    /** The point on the outline of the block at p that a player looking straight at its face meets, in the middle or low down. */
    static Vec3 hit(TestContext c, BlockPos p, Direction face, boolean low) {
        Vec3 from = ChiselledSupportCases.on(p, face, low ? 1 : 8.5, 8.5), in = Vec3.atLowerCornerOf(BlockPos.ZERO.relative(face));
        var h = c.level().getBlockState(p).getShape(c.level(), p).clip(from.add(in), from.subtract(in.scale(0.999)), p);
        if (h == null || h.getDirection() != face) throw new IllegalStateException("no outline at " + from + ": " + h);
        return h.getLocation();
    }

    /** Each row clicked by a survival player without sneaking, the block's turn first and then the item's, as the game does. */
    static final class ClickCase implements TestCase {
        static final int ACROSS = 6;
        final String name;
        final Row[] rows;
        final String[] front, before, after, left, result;
        /** What the client says first, from the same rule (VoxelNode.mayUse). */
        final boolean[] mayUse;

        ClickCase(String name, Row[] rows) {
            this.name = name;
            this.rows = rows;
            front = new String[rows.length];
            before = new String[rows.length];
            after = new String[rows.length];
            left = new String[rows.length];
            result = new String[rows.length];
            mayUse = new boolean[rows.length];
        }

        public String name() {
            return name;
        }

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        public void build(TestContext c) {
            for (int i = 0; i < rows.length; i++) {
                Row r = rows[i];
                BlockPos p = VoxelClickCases.build(c, r.scene, c.at(1 + 4 * (i % ACROSS), 3, 1 + 4 * (i / ACROSS)));
                var player = c.listener();
                Vec3 hit = VoxelClickCases.hit(c, p, r.face, r.scene == Scene.CABLE && r.face != UP);
                before[i] = kept(c, p);
                ItemStack held = stack(r.held);
                int had = held.getCount();
                player.setItemInHand(InteractionHand.MAIN_HAND, held);
                if (r.held.equals(KEY)) PlayerKeys.set(player, PlayerKeys.WRENCH, true);
                try {
                    if (c.nodeAt(p) instanceof VoxelNode v) mayUse[i] = VoxelNode.mayUse(v.aimed(null, hit), v.parts, player);
                    result[i] = c.inVoxelBlocks(() -> c.inGameMode(player, GameType.SURVIVAL, () -> c.withPlayerAt(player, hit.add(0.3, 0.5, 0.3), 90, 45,
                        () -> c.rightClick(player, p, r.face, hit)))).consumesAction() ? "taken" : "passed";
                } finally {
                    PlayerKeys.set(player, PlayerKeys.WRENCH, false);
                }
                front[i] = at(c, p.relative(r.face));
                after[i] = kept(c, p);
                left[i] = "" + (had - player.getMainHandItem().getCount());
            }
        }

        public void measure(TestContext c) {
            for (int i = 0; i < rows.length; i++) {
                Row r = rows[i];
                boolean places = !r.front.equals("air") && !r.front.equals("voxel_node");
                c.check(r.name() + ": " + r.front + " in front", front[i].equals(r.front) && left[i].equals(places ? "1" : "0"), front[i] + ", used up " + left[i]);
                c.check(r.name() + ": " + (r.used || places ? "taken" : "not taken"), result[i].equals(r.used || places ? "taken" : "passed"), result[i]);
                // (a device's or a valve's own uses are the server's to know)
                boolean asks = r.used || r.scene == Scene.GROUND || r.scene == Scene.VALVE;
                c.check(r.name() + ": the client " + (asks ? "waits for the server" : "goes on to the item"), mayUse[i] == asks, "" + mayUse[i]);
                if (!r.used) c.check(r.name() + ": the voxel block as it was", after[i].equals(before[i]), before[i] + " -> " + after[i]);
            }
        }
    }

    /** A torch in the other hand, the main hand empty: placed on a chiselled block, not by a click the block uses. */
    static final class HandsCase implements TestCase {
        String off, offUsed;

        public String name() {
            return "an off-hand torch on a chiselled block";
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

        /** The two hands' turns as the client gives them: the second only if the first did nothing. */
        static String clicks(TestContext c, BlockPos p, Direction face) {
            var player = c.listener();
            Vec3 hit = hit(c, p, face, false);
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TORCH, 2));
            InteractionResult r = c.rightClick(player, p, face, hit);
            if (!r.consumesAction())
                player.gameMode.useItemOn(player, c.level(), player.getOffhandItem(), InteractionHand.OFF_HAND, new BlockHitResult(hit, face, p, false));
            return at(c, p.relative(face));
        }

        public void build(TestContext c) {
            off = clicks(c, VoxelClickCases.build(c, Scene.CHISELLED, c.at(1, 1, 1)), UP);
            offUsed = clicks(c, VoxelClickCases.build(c, Scene.SWITCH, c.at(5, 1, 1)), UP);
        }

        public void measure(TestContext c) {
            c.check("placed", off.equals("torch"), off);
            c.check("not where the click turned a switch", offUsed.equals("air"), offUsed);
        }
    }

    /** Buckets on a chiselled block and on a cable: as the game has it for a block that holds water (a stair), into the
     *  block clicked and out of it again; lava goes in front. */
    static final class BucketCase implements TestCase {
        static final Scene[] SCENES = {Scene.CHISELLED, Scene.CABLE};
        final StringBuilder got = new StringBuilder();

        public String name() {
            return "buckets on voxel blocks";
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

        /** A click as the client gives it: the block's turn, then the item's own use by the player's line of sight. */
        static String click(TestContext c, net.minecraft.world.item.Item item, BlockPos p) {
            var player = c.listener();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
            Vec3 hit = hit(c, p, UP, false);
            return c.inGameMode(player, GameType.SURVIVAL, () -> c.withPlayerAt(player, hit.add(0, 1 - player.getEyeHeight(), 0), 0, 90, () -> {
                if (c.rightClick(player, p, UP, hit).consumesAction()) return "taken ";
                player.gameMode.useItem(player, c.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
                return player.getMainHandItem().getItem() + (c.level().getFluidState(p).isEmpty() ? " dry" : " wet") + (c.level().getFluidState(p.above()).isEmpty() ? "; " : ", fluid above; ");
            }));
        }

        public void build(TestContext c) {
            for (int i = 0; i < SCENES.length; i++) {
                BlockPos p = VoxelClickCases.build(c, SCENES[i], c.at(2 + 5 * i, 2, 2));
                for (var item : new net.minecraft.world.item.Item[]{Items.WATER_BUCKET, Items.BUCKET, Items.LAVA_BUCKET}) got.append(click(c, item, p));
                c.level().setBlockAndUpdate(p.above(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
        }

        public void measure(TestContext c) {
            String want = "minecraft:bucket wet; minecraft:water_bucket dry; minecraft:bucket dry, fluid above; ";
            c.check("water into the block and out of it, lava in front", got.toString().equals(want + want), got.toString());
        }
    }

    /** A bucket emptied into a cell that holds one of EA's blocks: refused, the block as it was (vanilla lets a fluid
     *  replace any block that isn't solid); water goes into a node's block. */
    static final class KeptCase implements TestCase {
        static final String[] CELLS = {"a cable", "a chiselled block", "a device", "an old six-node block", "a tank", "a ghost floor", "a ghost ladder", "a ghost cube"};
        static final int NODES = 5;
        final StringBuilder[] got = new StringBuilder[CELLS.length];
        String clicked;

        public String name() {
            return "a bucket never replaces a node block";
        }

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        static List<net.minecraft.world.item.Item> buckets() {
            return List.of(Items.LAVA_BUCKET, mods.eln.oil.Oil.CRUDE_BUCKET.get(), mods.eln.oil.Latex.BUCKET.get(), Items.WATER_BUCKET);
        }

        static BlockPos cell(TestContext c, int i) {
            BlockPos p = c.at(1 + 3 * (i % 4), 2, 1 + 4 * (i / 4));
            switch (i) {
                case 0 -> VoxelClickCases.build(c, Scene.CABLE, p);
                case 1 -> VoxelClickCases.build(c, Scene.CHISELLED, p);
                case 2 -> VoxelClickCases.build(c, Scene.GROUND, p.below());
                case 3 -> {
                    c.floor(p.below());
                    c.placeSix(LabCommands.sixId("Ground Cable"), p);
                }
                case 4 -> {
                    c.floor(p.below());
                    c.placeTransparent(LabCommands.transparentId(TANK), p);
                }
                default -> Eln.ghostManager.createGhost(new mods.eln.misc.Coordonate(p, c.level()), new mods.eln.misc.Coordonate(p, c.level()), 1, Eln.ghostBlock,
                    i == 5 ? mods.eln.ghost.GhostBlock.tFloor : i == 6 ? mods.eln.ghost.GhostBlock.tLadder : mods.eln.ghost.GhostBlock.tCube);
            }
            return p;
        }

        public void build(TestContext c) {
            for (int i = 0; i < CELLS.length; i++) {
                got[i] = new StringBuilder();
                for (var item : buckets()) {
                    // (once more for each: the one before may have destroyed it)
                    if (c.level().getBlockState(c.at(1 + 3 * (i % 4), 2, 1 + 4 * (i / 4))).isAir() || got[i].isEmpty()) cell(c, i);
                    BlockPos p = c.at(1 + 3 * (i % 4), 2, 1 + 4 * (i / 4));
                    String was = kept(c, p);
                    boolean emptied = ((net.minecraft.world.item.BucketItem) item).emptyContents(null, c.level(), p, null, null);
                    boolean wet = c.level().getFluidState(p).is(net.minecraft.world.level.material.Fluids.WATER);
                    got[i].append(emptied ? "emptied" : "full").append(kept(c, p).equals(was) ? ", kept; " : wet && c.nodeAt(p) != null ? ", wet; " : ", " + at(c, p) + "; ");
                }
                if (i >= NODES) Eln.ghostManager.removeGhostAndBlock(new mods.eln.misc.Coordonate(c.at(1 + 3 * (i % 4), 2, 1 + 4 * (i / 4)), c.level()));
            }
            // the click itself, on a chiselled block with a cable in the block in front
            BlockPos p = VoxelClickCases.build(c, Scene.CABLE_ABOVE, c.at(1, 2, 12));
            String was = kept(c, p) + kept(c, p.above());
            clicked = "";
            for (var item : buckets().subList(0, 3)) clicked += BucketCase.click(c, item, p).split(" ")[0].equals(BuiltInRegistries.ITEM.getKey(item).toString()) ? "full " : "emptied ";
            clicked += (kept(c, p) + kept(c, p.above())).equals(was) ? "kept" : at(c, p) + " under " + at(c, p.above());
        }

        public void measure(TestContext c) {
            for (int i = 0; i < CELLS.length; i++) {
                String want = "full, kept; full, kept; full, kept; " + (i < NODES ? "emptied, wet; " : "full, kept; ");
                c.check("into " + CELLS[i] + ": lava, oil, latex, water", got[i].toString().equals(want), got[i].toString());
            }
            c.check("clicked on the block behind a cable: lava, oil, latex", clicked.equals("full full full kept"), clicked);
        }
    }

    /** Water and lava flowing beside a cable, a chiselled block and a ghost floor: they stay, and flowing water doesn't
     *  fill them. */
    static final class FlowCase implements TestCase {
        final BlockPos[][] cell = new BlockPos[2][3];
        final String[][] was = new String[2][3];

        public String name() {
            return "fluids flow past node blocks";
        }

        public int ticks() {
            return 80;
        }

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        public void build(TestContext c) {
            for (int f = 0; f < 2; f++)
                for (int i = 0; i < 3; i++) {
                    // (a basin 4 long: the source, a cell it flows into, the block, a cell behind it)
                    BlockPos o = c.at(1 + 7 * i, 2, 2 + 5 * f);
                    for (int x = -1; x <= 4; x++)
                        for (int z = -1; z <= 1; z++) {
                            c.floor(o.offset(x, -1, z));
                            if (x == -1 || x == 4 || z != 0) c.floor(o.offset(x, 0, z));
                        }
                    BlockPos p = cell[f][i] = o.offset(2, 0, 0);
                    if (i == 2) Eln.ghostManager.createGhost(new mods.eln.misc.Coordonate(p, c.level()), new mods.eln.misc.Coordonate(p, c.level()), 1, Eln.ghostBlock, mods.eln.ghost.GhostBlock.tFloor);
                    else VoxelClickCases.build(c, i == 0 ? Scene.CABLE : Scene.CHISELLED, p);
                    was[f][i] = kept(c, p);
                    c.level().setBlockAndUpdate(o, (f == 0 ? net.minecraft.world.level.block.Blocks.WATER : net.minecraft.world.level.block.Blocks.LAVA).defaultBlockState());
                }
        }

        public void measure(TestContext c) {
            for (int f = 0; f < 2; f++)
                for (int i = 0; i < 3; i++) {
                    BlockPos p = cell[f][i];
                    String what = (f == 0 ? "water" : "lava") + " beside " + (i == 0 ? "a cable" : i == 1 ? "a chiselled block" : "a ghost floor");
                    c.check(what + ": it got there", !c.level().getFluidState(p.west()).isEmpty(), "" + c.level().getFluidState(p.west()));
                    c.check(what + ": as it was", kept(c, p).equals(was[f][i]), was[f][i] + " -> " + kept(c, p));
                    if (i == 2) Eln.ghostManager.removeGhostAndBlock(new mods.eln.misc.Coordonate(p, c.level()));
                }
        }
    }

    /** A stair with a cable in it, or carved, whose water changed meanwhile: the plain stair that comes back is as wet as
     *  the block was, not as when it was taken over. */
    static final class WaterCase implements TestCase {
        static final String[] HOW = {"its cable broken by a player", "its cable taken out", "carved and put back"};
        final String[][] got = new String[HOW.length][4];

        public String name() {
            return "a stair keeps its water when it is plain again";
        }

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        public void build(TestContext c) {
            var wet = net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
            for (int h = 0; h < HOW.length; h++)
                for (int k = 0; k < 4; k++) {
                    BlockPos p = c.at(2 + 5 * k, 2, 2 + 5 * h);
                    c.floor(p.below());
                    // (upside down: its open half is to the west, low)
                    c.level().setBlockAndUpdate(p, ChiselledSupportCases.ImitatedCase.STAIR.setValue(wet, k / 2 == 1));
                    if (h == 2) ChiselledSupportCases.carve(c, p, 4, 13, 13, 1);
                    else ChiselledSupportCases.cable(c, p, 0, 0, 4, 0, 8);
                    var st = c.level().getBlockState(p);
                    String was = at(c, p);
                    c.level().setBlockAndUpdate(p, st.setValue(wet, k % 2 == 1));
                    if (h == 0) {
                        var player = c.listener();
                        Vec3 eye = Vec3.atLowerCornerOf(p).add(-1, 1 / 16.0, 0.5);
                        c.inGameMode(player, GameType.CREATIVE, () -> c.withPlayerAt(player, eye.subtract(0, player.getEyeHeight(), 0), -90, 0, () -> player.gameMode.destroyBlock(p)));
                    } else if (h == 1) {
                        VoxelNode v = c.voxelAt(p);
                        if (v.removePart(0, false)) v.lastPartGone();
                    } else {
                        String err = mods.eln.node.voxel.ChiselItem.carve(c.player(), c.level(), p, Vec3.atLowerCornerOf(p).add(13.5 / 16, 12 / 16.0, 1.5 / 16), UP, 4, false);
                        if (err != null) throw new IllegalStateException(err);
                    }
                    st = c.level().getBlockState(p);
                    got[h][k] = was + " to " + at(c, p) + " " + st.getOptionalValue(wet).map(w -> w ? "wet" : "dry").orElse("-");
                }
        }

        public void measure(TestContext c) {
            for (int h = 0; h < HOW.length; h++)
                for (int k = 0; k < 4; k++)
                    c.check((k / 2 == 1 ? "wet" : "dry") + ", then " + (k % 2 == 1 ? "wet" : "dry") + ", " + HOW[h],
                        got[h][k].equals("voxel_node to stone_stairs " + (k % 2 == 1 ? "wet" : "dry")), got[h][k]);
        }
    }
}
