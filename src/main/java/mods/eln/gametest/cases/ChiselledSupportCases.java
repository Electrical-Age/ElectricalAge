package mods.eln.gametest.cases;

import mods.eln.gametest.LabCommands;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Coordonate;
import mods.eln.node.six.SixNode;
import mods.eln.node.six.SixNodeElement;
import mods.eln.node.voxel.CableKitItem;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.ChiselItem;
import mods.eln.node.voxel.DevicePreview;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.sixnode.resistor.ResistorElement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Devices on chiselled blocks (Baughn: ground cables and breakers couldn't be placed on them, though chiselling after
 * placing worked). A click on such a block's outer face puts the device in front of it, as on the plain block, if some
 * of it is left behind the device; a click in a hollow goes into the block. What stands there stays when more is carved
 * behind it, and drops when the block goes. Each scene is clicked by a player looking at the point.
 */
public final class ChiselledSupportCases {
    private ChiselledSupportCases() {
    }

    static final int LV = VoxelDeviceCases.LV;
    /** A side, the top and the underside. */
    static final Direction[] FACES = {Direction.EAST, Direction.UP, Direction.DOWN};

    public static void addTo(List<TestCase> cases) {
        for (String d : new String[]{"Low Voltage Relay", "Ground Cable", "Electrical Breaker", "Low Voltage Switch"}) cases.add(new PlacedCase(d));
        cases.add(new PairCase());
        cases.add(new RefusedCase());
        cases.add(new HollowCase());
        cases.add(new HalfwayCase());
        cases.add(new SeenCase());
        cases.add(new ChannelCase());
        cases.add(new RightsCase());
        cases.add(new BuildLimitCase());
        cases.add(new ImitatedCase());
        cases.add(new StaysCase());
        cases.add(new ReshapedCase());
        cases.add(new MachineCase());
        cases.add(new CableCase());
        cases.add(new PinOverHoleCase());
    }

    /** Take away the size-voxel cube of the block at p that holds voxel (x, y, z), with the chisel. */
    static void carve(TestContext c, BlockPos p, int size, int x, int y, int z) {
        String err = ChiselItem.carve(c.player(), c.level(), p, Vec3.atLowerCornerOf(p).add((x + 0.5) / 16, (y + 0.5) / 16, (z + 0.5) / 16), Direction.UP, size, true);
        if (err != null) throw new IllegalStateException("carving " + p + " at " + x + "," + y + "," + z + ": " + err);
    }

    /** The voxel of a block u, v across the face d (along its two other axes in order) and `in` voxels under it. */
    static int[] under(Direction d, int u, int v, int in) {
        int n = d.getAxis().ordinal();
        int[] r = new int[3];
        r[n] = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 15 - in : in;
        r[n == 0 ? 1 : 0] = u;
        r[n == 2 ? 1 : 2] = v;
        return r;
    }

    static void carve(TestContext c, BlockPos p, int size, int[] at) {
        carve(c, p, size, at[0], at[1], at[2]);
    }

    /** The point (block-local, voxels) u, v across face d of the block at p, in the world. */
    static Vec3 on(BlockPos p, Direction d, double u, double v) {
        int n = d.getAxis().ordinal();
        double[] r = new double[3];
        r[n] = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 16 : 0;
        r[n == 0 ? 1 : 0] = u;
        r[n == 2 ? 1 : 2] = v;
        return Vec3.atLowerCornerOf(p).add(r[0] / 16, r[1] / 16, r[2] / 16);
    }

    /** What a click did: what the preview showed, what the ray met, whether the item took it. */
    record Clicked(String preview, BlockPos on, boolean took) {
    }

    /** The device used by a player whose eye is 0.9 blocks from at, straight in front of face d there. */
    static Clicked click(TestContext c, String device, Direction d, Vec3 at) {
        return click(c, VoxelDeviceCases.desc(device).newItemStack(), d, at);
    }

    static Clicked click(TestContext c, ItemStack held, Direction d, Vec3 at) {
        return c.inVoxelBlocks(() -> c.holding(held, p -> {
            Vec3 eye = at.add(d.getStepX() * 0.9, d.getStepY() * 0.9, d.getStepZ() * 0.9);
            float yaw = d.getAxis() == Direction.Axis.Y ? 0 : d.getOpposite().toYRot(), pitch = d == Direction.UP ? 90 : d == Direction.DOWN ? -90 : 0;
            return c.withPlayerAt(p, eye.subtract(0, p.getEyeHeight(), 0), yaw, pitch, () -> {
                String shown = DevicePreview.previewKeyForTests(p);
                DevicePreview.forget(p.getUUID());
                var bh = (BlockHitResult) mods.eln.node.voxel.SightLine.pick(p, p.blockInteractionRange());
                boolean took = c.useOn(p, bh.getBlockPos(), bh.getDirection(), bh.getLocation()).consumesAction();
                return new Clicked(shown, bh.getBlockPos(), took);
            });
        }));
    }

    /** The devices in the block at p, as "side ox,oy,oz front name; " ("-" for none). */
    static String devices(TestContext c, BlockPos p) {
        StringBuilder s = new StringBuilder();
        if (c.nodeAt(p) instanceof SixNode n)
            for (int i = 0; i < SixNode.SLOTS; i++) {
                SixNodeElement e = n.getElement(i);
                if (e != null) s.append(e.side).append(' ').append(e.ox).append(',').append(e.oy).append(',').append(e.oz).append(' ').append(e.front).append(' ')
                    .append(e.sixNodeElementDescriptor.name).append("; ");
            }
        return s.isEmpty() ? "-" : s.toString();
    }

    /** The one device at p as the preview's key says it, or "-". */
    static String asPreviewed(TestContext c, BlockPos p) {
        if (c.nodeAt(p) instanceof SixNode n)
            for (int i = 0; i < SixNode.SLOTS; i++) {
                SixNodeElement e = n.getElement(i);
                if (e != null) return p.toShortString() + e.side + e.ox + "," + e.oy + "," + e.oz + e.front + e.sixNodeElementDescriptor.parentItemDamage + true;
            }
        return "-";
    }

    /** A block beside p comes and goes: p's node is told a neighbour changed. */
    static void poke(TestContext c, BlockPos p) {
        c.level().setBlockAndUpdate(p.south(), Blocks.STONE.defaultBlockState());
        c.level().setBlockAndUpdate(p.south(), Blocks.AIR.defaultBlockState());
    }

    /** A cable of the LV kit in the block at p, from (x0, y, z) to (x1, y, z) on face. */
    static void cable(TestContext c, BlockPos p, int face, int x0, int x1, int y, int z) {
        CableCases.voxel(c, p, List.of(new CablePart(LV, face, new int[]{x0, y, z, x1, y, z})));
    }

    /**
     * A device clicked onto a side, the top and the underside of: stone; stone carved elsewhere; stone partly carved
     * behind the device; stone partly carved, a cable in the block in front (a voxel block).
     * All as on the stone, where the preview shows it; they stay when a neighbour changes, after a reload too.
     */
    static final class PlacedCase implements TestCase {
        static final String[] HOSTS = {"stone", "carved elsewhere", "carved behind", "carved, a cable there"};
        final String device;
        final Clicked[][] clicks = new Clicked[FACES.length][HOSTS.length];
        final String[][] got = new String[FACES.length][HOSTS.length], inside = new String[FACES.length][HOSTS.length], shown = new String[FACES.length][HOSTS.length];

        PlacedCase(String device) {
            this.device = device;
        }

        public String name() {
            return "on a chiselled block: " + device;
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

        BlockPos host(TestContext c, int f, int h) {
            return c.at(1 + 3 * f, 3, 1 + 3 * h);
        }

        public void build(TestContext c) {
            for (int f = 0; f < FACES.length; f++)
                for (int h = 0; h < HOSTS.length; h++) {
                    BlockPos p = host(c, f, h), front = p.relative(FACES[f]);
                    c.floor(p);
                    if (h == 1) carve(c, p, 4, under(FACES[f], 0, 0, 15));
                    if (h >= 2) carve(c, p, 8, under(FACES[f], 0, 0, 0));
                    if (h == 3) {   // (a signal cable across the far side of the block in front)
                        int far = FACES[f].get3DDataValue();
                        int[] a = under(FACES[f], 0, 2, 0), b = under(FACES[f], 16, 2, 0);
                        int n = FACES[f].getAxis().ordinal();
                        a[n] = b[n] = far % 2 * 16;
                        CableCases.voxel(c, front, List.of(new CablePart(VoxelDeviceCases.SIGNAL, far, new int[]{a[0], a[1], a[2], b[0], b[1], b[2]})));
                    }
                    clicks[f][h] = click(c, device, FACES[f], on(p, FACES[f], 8.5, 8.5));
                    got[f][h] = devices(c, front);
                    shown[f][h] = asPreviewed(c, front);
                    inside[f][h] = devices(c, p);
                    poke(c, front);
                    if (c.nodeAt(front) != null) c.reload(front);
                    if (c.nodeAt(p) != null) c.reload(p);
                    poke(c, front);
                }
        }

        public void measure(TestContext c) {
            for (int f = 0; f < FACES.length; f++)
                for (int h = 0; h < HOSTS.length; h++) {
                    String what = device + " " + FACES[f] + " of " + HOSTS[h] + ": ", all = devices(c, host(c, f, h).relative(FACES[f]));
                    c.check(what + "in front, as on stone", clicks[f][h].took && got[f][h].contains(device) && got[f][h].equals(got[f][0]),
                        got[f][h] + " (stone: " + got[f][0] + "), in the block: " + inside[f][h]);
                    // (a device that takes the face shows no preview)
                    if (VoxelDeviceCases.desc(device).placeAnywhere())
                        c.check(what + "where the preview showed it", clicks[f][h].preview.equals(shown[f][h]), clicks[f][h].preview + " / " + shown[f][h]);
                    c.check(what + "stays after neighbour updates and a reload", got[f][h].contains(device) && all.contains(got[f][h]), all);
                }
        }
    }

    /** Two Ground Cables on one face of a partly carved block, a click each, as on stone: the second into the voxel block
     *  the first made. */
    static final class PairCase implements TestCase {
        final String[][] got = new String[FACES.length][2];

        public String name() {
            return "on a chiselled block: two devices on one face";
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
            for (int f = 0; f < FACES.length; f++)
                for (int k = 0; k < 2; k++) {
                    BlockPos p = c.at(1 + 3 * f, 2, 1 + 4 * k);
                    c.floor(p);
                    if (k == 1) carve(c, p, 8, under(FACES[f], 0, 0, 0));
                    click(c, "Ground Cable", FACES[f], on(p, FACES[f], 12.5, 4));
                    int fi = f, ki = k;
                    // (later: a click on the block just placed in is taken for the use key held, SixNodeItem.REPEAT_TICKS)
                    c.after(10, () -> {
                        click(c, "Ground Cable", FACES[fi], on(p, FACES[fi], 4, 12.5));
                        got[fi][ki] = devices(c, p.relative(FACES[fi]));
                    });
                }
        }

        public void measure(TestContext c) {
            for (int f = 0; f < FACES.length; f++)
                c.check(FACES[f] + ": both, as on stone", got[f][1].equals(got[f][0]) && got[f][1].split("Ground Cable").length == 3, got[f][1] + " / stone: " + got[f][0]);
        }
    }

    /** Nothing of the block left right behind the device: refused, in the preview too, and no block is left. The relay's
     *  body ends a voxel short of the face's edge, and a rim of one voxel is all that's left; a switch takes the middle. */
    static final class RefusedCase implements TestCase {
        static final String[] DEVICES = {"Low Voltage Relay", "Low Voltage Switch"};
        final StringBuilder plain = new StringBuilder(), carved = new StringBuilder(), previews = new StringBuilder();

        public String name() {
            return "on a chiselled block: nothing left behind the device";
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
            for (int i = 0; i < 2; i++)
                for (int k = 0; k < 2; k++) {
                    BlockPos p = c.at(1 + 3 * k, 1, 1 + 3 * i);
                    c.floor(p);
                    if (k == 1) for (int y = 1; y < 15; y++) for (int z = 1; z < 15; z++) carve(c, p, 1, 15, y, z);
                    Clicked r = click(c, DEVICES[i], Direction.EAST, on(p, Direction.EAST, 8.5, 15.5));
                    (k == 0 ? plain : carved).append(r.took).append(' ').append(c.level().getBlockState(p.east()).isAir() ? "air" : "block").append(' ')
                        .append(c.nodeAt(p.east()) == null ? "no node" : "node").append(", in it ").append(devices(c, p)).append("; ");
                    if (i == 0) previews.append(r.preview.endsWith("true") ? "fits " : r.preview.endsWith("false") ? "refused " : "none ");
                }
        }

        public void measure(TestContext c) {
            c.check("on stone the same clicks place them", plain.toString().equals("true block node, in it -; true block node, in it -; "), plain.toString());
            c.check("nothing behind: refused, nothing left there", carved.toString().equals("false air no node, in it -; false air no node, in it -; "), carved.toString());
            c.check("the preview says so", previews.toString().equals("fits refused "), previews.toString());
        }
    }

    /**
     * A stone block whose east half is carved away, on a floor: a click on the floor in the hollow puts a Ground Cable
     * into the block, on that floor, and one on a cable lying in the hollow likewise; a click on the hollow's inner wall
     * goes into the block too, where there's no room.
     */
    static final class HollowCase implements TestCase {
        final String[] in = new String[3], front = new String[3], previewed = new String[3], as = new String[3];

        public String name() {
            return "on a chiselled block: into its hollow";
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
            for (int i = 0; i < 3; i++) {
                BlockPos p = c.at(2, 2, 1 + 3 * i);
                c.floor(p);
                c.floor(p.below());
                for (int y : new int[]{0, 8}) for (int z : new int[]{0, 8}) carve(c, p, 8, 8, y, z);
                if (i == 1) CableCases.voxel(c, p, List.of(new CablePart(LV, 0, new int[]{12, 0, 0, 12, 0, 6})));
                Direction d = i == 2 ? Direction.EAST : Direction.UP;
                Vec3 at = i == 2 ? on(p, Direction.EAST, 8.5, 8.5).subtract(0.5, 0, 0) : on(p.below(), Direction.UP, 12, i == 1 ? 5 : 8);
                previewed[i] = click(c, "Ground Cable", d, i == 1 ? at.add(0, 2 / 16.0, 0) : at).preview;
                in[i] = devices(c, p);
                as[i] = asPreviewed(c, p);
                front[i] = devices(c, p.relative(d));
            }
        }

        public void measure(TestContext c) {
            c.check("the hollow's floor: into the block, on it", in[0].startsWith("YN ") && in[0].contains("Ground Cable") && front[0].equals("-"), in[0] + " / " + front[0]);
            c.check("a cable in the hollow: into the block, on its floor", in[1].startsWith("YN ") && in[1].contains("Ground Cable") && front[1].equals("-"), in[1] + " / " + front[1]);
            c.check("the hollow's inner wall: nowhere", in[2].equals("-") && front[2].equals("-"), in[2] + " / " + front[2]);
            c.check("the preview agrees", previewed[0].equals(as[0]) && previewed[1].equals(as[1]) && previewed[2].endsWith("false"), String.join(" ", previewed));
        }
    }

    /**
     * A device clicked onto stone halfway up the block, where there is nothing to hang on: as on a slab's top. The same
     * refusal, and the same red ghost in the block above, whatever is under the block or left beside the hollow.
     */
    static final class HalfwayCase implements TestCase {
        static final String[] SCENES = {"a slab", "half carved, on a block", "half carved, in the air", "a pocket 8 deep", "a ledge over a hollow", "an imitated slab with a cable",
            "half carved, a cable in the block above"};
        static final String[] DEVICES = {"Ground Cable", "Low Voltage Switch"};
        final String[][] got = new String[SCENES.length][DEVICES.length];

        public String name() {
            return "on a chiselled block: halfway up";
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
            for (int i = 0; i < SCENES.length; i++)
                for (int k = 0; k < DEVICES.length; k++) {
                    BlockPos p = c.at(1 + 3 * i, 3, 1 + 4 * k);
                    if (i != 2) c.floor(p.below());
                    if (i == 0 || i == 5) c.level().setBlockAndUpdate(p, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
                    else c.floor(p);
                    if (i == 5) cable(c, p, 0, 0, 16, 8, 2);
                    if (i == 6) CableCases.voxel(c, p.above(), List.of(new CablePart(VoxelDeviceCases.SIGNAL, 1, new int[]{0, 16, 2, 16, 16, 2})));
                    if (i == 1 || i == 2 || i == 4 || i == 6) for (int x : new int[]{0, 8}) for (int z : new int[]{0, 8}) carve(c, p, 8, x, 8, z);
                    if (i == 3) carve(c, p, 8, 8, 8, 8);
                    if (i == 4) for (int x = 0; x < 16; x += 4) for (int z = 0; z < 16; z += 4) carve(c, p, 4, x, 0, z);
                    ItemStack held = VoxelDeviceCases.desc(DEVICES[k]).newItemStack();
                    Vec3 at = Vec3.atLowerCornerOf(p).add(0.7, 0.5, 0.7);
                    var player = c.listener();
                    player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, held);
                    String was = at(c, p);
                    got[i][k] = c.inVoxelBlocks(() -> c.withPlayerAt(player, at.add(0, 0.9 - player.getEyeHeight(), 0), 0, 90, () -> {
                        String shown = DevicePreview.previewKeyForTests(player).replace(p.above().toShortString(), "above ");
                        var bh = (BlockHitResult) mods.eln.node.voxel.SightLine.pick(player, player.blockInteractionRange());
                        boolean took = c.rightClick(player, bh.getBlockPos(), bh.getDirection(), bh.getLocation()).consumesAction();
                        return shown + "; " + (bh.getBlockPos().equals(p) ? "" : "clicked " + bh.getBlockPos()) + (took ? "placed" : "refused") + ", " + player.lastActionBar();
                    })) + (at(c, p).equals(was) ? "" : ", in it " + at(c, p));
                }
        }

        /** What stands in the block at p and the ones above and under it. */
        static String at(TestContext c, BlockPos p) {
            return devices(c, p) + devices(c, p.above()) + devices(c, p.below());
        }

        public void measure(TestContext c) {
            for (int k = 0; k < DEVICES.length; k++) {
                c.check(DEVICES[k] + " on a slab: refused", got[0][k].endsWith("; refused, " + mods.eln.node.six.SixNodeDescriptor.NO_SUPPORT)
                    && got[0][k].startsWith(k == 0 ? "above YN" : "; "), got[0][k]);
                for (int i = 1; i < SCENES.length; i++) c.check(DEVICES[k] + " on " + SCENES[i] + ": as on a slab", got[i][k].equals(got[0][k]), got[i][k] + " / " + got[0][k]);
            }
        }
    }

    /**
     * What a click means, by the point hit alone and seen straight on and at an angle: stone with a hollow in its lower
     * south-east, open to the east, a cable on the hollow's floor coming out there. Stone on the outer faces, above and
     * beside the hollow: in front of the block; the cable's end, and through the opening the hollow's back wall: in it.
     */
    static final class SeenCase implements TestCase {
        /** The voxel point hit, on this face; whether that is the outside; the EA side the device goes on. */
        record Row(String what, double x, double y, double z, Direction face, boolean outside, String side) {
        }

        static final Row[] ROWS = {new Row("stone beside the hollow", 16, 12, 3, Direction.EAST, true, "XN"), new Row("stone above it", 16, 11, 12, Direction.EAST, true, "XN"),
            new Row("the top", 12, 16, 12, Direction.UP, true, "YN"), new Row("the cable's end", 16, 1, 12, Direction.EAST, false, "YN"),
            new Row("the hollow's back wall", 8, 6, 14, Direction.EAST, false, "XN")};
        final String[][] got = new String[ROWS.length][3];

        public String name() {
            return "a click on a chiselled block, by what is seen";
        }

        public void build(TestContext c) {
            BlockPos p = c.at(2, 1, 1);
            c.floor(p);
            carve(c, p, 8, 8, 0, 8);
            cable(c, p, 0, 8, 16, 0, 12);
            for (int i = 0; i < ROWS.length; i++) {
                Row r = ROWS[i];
                Vec3 hit = Vec3.atLowerCornerOf(p).add(r.x / 16, r.y / 16, r.z / 16);
                got[i] = seen(c, p, r.face, hit);
            }
        }

        /** What a click at hit on face of the block at p means ("in it" or "in front", and the side), by the point alone,
         *  seen straight on and at an angle (from a little up and south: it still looks in at the opening). */
        static String[] seen(TestContext c, BlockPos p, Direction face, Vec3 hit) {
            Vec3 out = Vec3.atLowerCornerOf(BlockPos.ZERO.relative(face)).scale(1.5);
            Vec3[] eyes = {null, hit.add(out), hit.add(out).add(face == Direction.UP ? 1 : 0, 0.1, 0.1)};
            String[] got = new String[3];
            for (int k = 0; k < 3; k++) {
                var to = mods.eln.node.voxel.DeviceTarget.of(c.level(), p, face, hit, eyes[k]);
                got[k] = (to.pos().equals(p) ? "in it" : to.pos().equals(p.relative(face)) ? "in front" : to.pos().toShortString()) + " " + to.side();
            }
            return got;
        }

        public void measure(TestContext c) {
            for (int i = 0; i < ROWS.length; i++) {
                String want = (ROWS[i].outside ? "in front " : "in it ") + ROWS[i].side;
                c.check(ROWS[i].what + ": " + want, got[i][0].equals(want) && got[i][1].equals(want) && got[i][2].equals(want), String.join(", ", got[i]));
            }
        }
    }

    /**
     * The chisel's commonest use: a 4-voxel tunnel through a block with a cable in it. The stone right beside the cable's
     * mouth is the outside of the block, though the cable's outline reaches over it: a breaker clicked there goes in
     * front, as on stone. The cable's end, and its outline over the open tunnel, are the cable. The same beside a device
     * standing in a hollow at the block's edge.
     */
    static final class ChannelCase implements TestCase {
        record Row(String what, double y, double z, boolean outside) {
        }

        static final Row[] ROWS = {new Row("stone 1 voxel beside the cable", 1, 12.5, true), new Row("stone 1 voxel beside it, the other side", 1, 7.5, true),
            new Row("the cable's end", 1, 10, false), new Row("its outline over the tunnel", 2.5, 10, false)};
        static final String[] DEVICES = {"Electrical Breaker", "Low Voltage Switch"};
        final String[][] got = new String[ROWS.length][], clicked = new String[DEVICES.length][2], shown = new String[DEVICES.length][2];
        String[] besideDevice;
        String inHollow;

        public String name() {
            return "on a chiselled block: beside the cable that comes out of it";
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
            for (int i = 0; i < DEVICES.length; i++)
                for (int k = 0; k < 2; k++) {
                    BlockPos p = c.at(1 + 4 * k, 1, 1 + 4 * i);
                    c.floor(p);
                    if (k == 1) {
                        for (int x = 0; x < 16; x += 4) carve(c, p, 4, x, 0, 8);
                        cable(c, p, 0, 0, 16, 0, 10);
                        if (i == 0) for (int j = 0; j < ROWS.length; j++) got[j] = SeenCase.seen(c, p, Direction.EAST, on(p, Direction.EAST, ROWS[j].y, ROWS[j].z));
                    }
                    String preview = click(c, DEVICES[i], Direction.EAST, on(p, Direction.EAST, 1, 12.5)).preview;
                    clicked[i][k] = devices(c, p.east());
                    shown[i][k] = VoxelDeviceCases.desc(DEVICES[i]).placeAnywhere() ? preview + " / " + asPreviewed(c, p.east()) : "";
                }
            BlockPos p = c.at(8, 2, 1);
            c.floor(p);
            c.floor(p.below());
            carve(c, p, 8, 8, 0, 8);
            // (on the floor under the hollow, as seen through its open side: from click's eye the stone over it is in the way)
            c.inVoxelBlocks(() -> c.holding(VoxelDeviceCases.desc("Ground Cable").newItemStack(),
                player -> c.useOn(player, p.below(), Direction.UP, on(p.below(), Direction.UP, 12, 12))));
            inHollow = devices(c, p);
            besideDevice = SeenCase.seen(c, p, Direction.EAST, on(p, Direction.EAST, 1, 7.5));
        }

        public void measure(TestContext c) {
            for (int i = 0; i < ROWS.length; i++) {
                String want = ROWS[i].outside ? "in front XN" : "in it YN";
                c.check(ROWS[i].what + ": " + want, java.util.Arrays.stream(got[i]).allMatch(want::equals), String.join(", ", got[i]));
            }
            for (int i = 0; i < DEVICES.length; i++) {
                c.check(DEVICES[i] + ": in front, as on stone", clicked[i][1].contains(DEVICES[i]) && clicked[i][1].equals(clicked[i][0]), clicked[i][1] + " / stone: " + clicked[i][0]);
                if (!shown[i][1].isEmpty()) c.check(DEVICES[i] + ": where the preview showed it", shown[i][1].split(" / ")[0].equals(shown[i][1].split(" / ")[1]), shown[i][1]);
            }
            c.check("stone beside a device in a hollow: in front", inHollow.contains("Ground Cable") && java.util.Arrays.stream(besideDevice).allMatch("in front XN"::equals),
                String.join(", ", besideDevice) + "; in it " + inHollow);
        }
    }

    /** A player who may not build where the device would go: refused, in the preview too, on stone, on a chiselled block and
     *  into a voxel block; the same place takes it from one who may. */
    static final class RightsCase implements TestCase {
        static final String[] WHERE = {"stone", "a chiselled block", "a voxel block"}, DEVICES = {"Low Voltage Relay", "Low Voltage Switch"};
        final StringBuilder may = new StringBuilder(), mayNot = new StringBuilder(), previews = new StringBuilder(), old = new StringBuilder(), canPlaceOn = new StringBuilder();

        public String name() {
            return "a device where the player may not build";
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
            ServerPlayer p = c.player();
            for (int d = 0; d < DEVICES.length; d++)
                for (int k = 0; k < WHERE.length; k++) {
                    BlockPos b = c.at(1 + 3 * k, 1, 2 + 4 * d), front = b.above();
                    c.floor(b);
                    if (k == 1) carve(c, b, 4, 0, 0, 0);
                    if (k == 2) c.inVoxelBlocks(() -> VoxelDeviceCases.block(c, front));
                    ItemStack held = VoxelDeviceCases.desc(DEVICES[d]).newItemStack();
                    boolean one = c.inVoxelBlocks(() -> c.inGameMode(p, GameType.ADVENTURE, () -> {
                        // (straight to the item: vanilla's own ItemStack.useOn stops an adventure player first, and not spawn protection's)
                        if (VoxelDeviceCases.desc(DEVICES[0]).newItemStack().is(held.getItem())) previews.append(click(c, held, Direction.UP, on(b, Direction.UP, 8.5, 8.5)).preview.endsWith("false") ? "refused " : "fits ");
                        return place(c, held, front);
                    }));
                    mayNot.append(one).append(' ').append(devices(c, front)).append("; ");
                    boolean two = c.inVoxelBlocks(() -> place(c, held, front));
                    may.append(two).append("; ");
                }
            // (the six-node block of a server without voxel cables)
            BlockPos b = c.at(9, 1, 8);
            c.floor(b);
            ItemStack held = VoxelDeviceCases.desc(DEVICES[0]).newItemStack();
            boolean one = c.inGameMode(p, GameType.ADVENTURE, () -> place(c, held, b.above()));
            old.append(one).append(' ').append(c.level().getBlockState(b.above()).isAir()).append(' ')
                .append(place(c, held, b.above()));
            // (an adventure map's item that may be placed on stone: judged by the block clicked)
            for (Block on : new Block[]{Blocks.STONE, Blocks.DIRT}) {
                BlockPos at = c.at(on == Blocks.STONE ? 4 : 7, 1, 8);
                c.level().setBlockAndUpdate(at, on.defaultBlockState());
                ItemStack s = VoxelDeviceCases.desc(DEVICES[0]).newItemStack();
                s.set(net.minecraft.core.component.DataComponents.CAN_PLACE_ON, new net.minecraft.world.item.AdventureModePredicate(List.of(
                    net.minecraft.advancements.predicates.BlockPredicate.Builder.block().of(c.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK), Blocks.STONE).build())));
                boolean took = c.inVoxelBlocks(() -> c.inGameMode(p, GameType.ADVENTURE, () -> c.holding(s, q -> c.useOn(q, at, Direction.UP, on(at, Direction.UP, 8.5, 8.5)).consumesAction())));
                canPlaceOn.append(took).append(' ').append(devices(c, at.above()).contains("Relay")).append("; ");
            }
        }

        static boolean place(TestContext c, ItemStack held, BlockPos at) {
            return c.holding(held, p -> ((mods.eln.node.six.SixNodeItem) held.getItem()).placeAt(held, p, c.level(), at, mods.eln.misc.Direction.YN, new double[]{8.5 / 16, 0, 8.5 / 16}));
        }

        public void measure(TestContext c) {
            c.check("may not: refused, nothing there", mayNot.toString().equals("false -; ".repeat(6)), mayNot.toString());
            c.check("the preview says so", previews.toString().equals("refused refused refused "), previews.toString());
            c.check("may: placed", may.toString().equals("true; ".repeat(6)), may.toString());
            c.check("adventure mode, may be placed on stone: on stone, not on dirt", canPlaceOn.toString().equals("true true; false false; "), canPlaceOn.toString());
            c.check("a six-node block: refused, air, then placed", old.toString().equals("false true true"), old.toString());
        }
    }

    /** On the top of a block at the build limit: refused, in the preview too, the item kept and no node made. */
    static final class BuildLimitCase implements TestCase {
        static final String[] DEVICES = {"Ground Cable", "Low Voltage Switch"};
        final StringBuilder got = new StringBuilder(), previews = new StringBuilder();

        public String name() {
            return "a device past the build limit";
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
            for (int d = 0; d < DEVICES.length; d++)
                for (int k = 0; k < 3; k++) {   // (on stone; on a chiselled block; as a six-node block)
                    BlockPos q = c.at(1 + 3 * k, 1, 1 + 3 * d), top = new BlockPos(q.getX(), c.level().getMaxY(), q.getZ());
                    c.level().setBlockAndUpdate(top, Blocks.STONE.defaultBlockState());
                    if (k == 1) carve(c, top, 4, 0, 0, 0);
                    ItemStack held = VoxelDeviceCases.desc(DEVICES[d]).newItemStack();
                    if (k < 2) {
                        Clicked r = click(c, held, Direction.UP, on(top, Direction.UP, 8.5, 8.5));
                        got.append(r.took);
                        if (d == 0) previews.append(r.preview.endsWith("false") ? "refused " : "fits ");
                    } else {
                        boolean took = c.holding(held, p -> c.useOn(p, top, Direction.UP, on(top, Direction.UP, 8.5, 8.5)).consumesAction());
                        got.append(took);
                    }
                    got.append(' ').append(held.getCount()).append(c.nodeAt(top.above()) == null ? "; " : " a node; ");
                    if (c.nodeAt(top.above()) != null) c.nodeAt(top.above()).removeUnplaced();
                    if (c.voxelAt(top) != null) c.voxelAt(top).onBreakBlock();
                    c.level().setBlockAndUpdate(top, Blocks.AIR.defaultBlockState());
                }
        }

        public void measure(TestContext c) {
            c.check("refused, the item kept, no node", got.toString().equals("false 1; ".repeat(6)), got.toString());
            c.check("the preview says so", previews.toString().equals("refused refused "), previews.toString());
        }
    }

    /** A stair, a slab and a fence hold a device where they do without a cable in them; one placed stays when the cable
     *  goes and the block is the plain stair again. */
    static final class ImitatedCase implements TestCase {
        record Row(String what, BlockState host, Direction face, double u, double v, boolean holds) {
        }

        static final BlockState STAIR = Blocks.STONE_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
            .setValue(BlockStateProperties.HALF, net.minecraft.world.level.block.state.properties.Half.TOP),
            SLAB = Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, net.minecraft.world.level.block.state.properties.SlabType.TOP),
            FENCE = Blocks.OAK_FENCE.defaultBlockState();
        static final Row[] ROWS = {new Row("a stair's back", STAIR, Direction.EAST, 8, 8, true), new Row("a stair's top", STAIR, Direction.UP, 8, 8, true),
            new Row("a stair's step side", STAIR, Direction.WEST, 12, 8, false), new Row("a slab's top", SLAB, Direction.UP, 8, 8, true),
            new Row("a slab's side", SLAB, Direction.EAST, 12, 8, false), new Row("a fence's top", FENCE, Direction.UP, 8, 8, false)};
        final String[] plain = new String[ROWS.length], with = new String[ROWS.length], in = new String[ROWS.length], after = new String[ROWS.length];
        final StringBuilder hosts = new StringBuilder(), back = new StringBuilder();

        public String name() {
            return "on a stair, slab or fence with a cable in it";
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
            for (int i = 0; i < ROWS.length; i++) {
                Row r = ROWS[i];
                for (int k = 0; k < 2; k++) {
                    BlockPos p = c.at(1 + 4 * k, 2, 1 + 3 * i), front = p.relative(r.face);
                    c.floor(p.below());
                    c.level().setBlockAndUpdate(p, r.host);
                    if (k == 1) {
                        cable(c, p, 0, 0, 4, 0, 8);
                        hosts.append(c.voxelAt(p) != null && c.voxelAt(p).host == r.host ? "" : r.what + " isn't imitated; ");
                    }
                    click(c, "Ground Cable", r.face, on(p, r.face, r.u, r.v));
                    (k == 0 ? plain : with)[i] = devices(c, front);
                    if (k == 0) continue;
                    in[i] = devices(c, p);
                    VoxelNode v = c.voxelAt(p);
                    v.removePart(0, false);
                    v.lastPartGone();
                    back.append(c.level().getBlockState(p) == r.host ? "" : r.what + " isn't plain again; ");
                    poke(c, front);
                    after[i] = devices(c, front);
                }
            }
        }

        public void measure(TestContext c) {
            c.check("the blocks imitate them, and are plain again without the cable", hosts.isEmpty() && back.isEmpty(), hosts + " " + back);
            for (int i = 0; i < ROWS.length; i++) {
                c.check(ROWS[i].what + (ROWS[i].holds ? " holds" : " doesn't hold") + " without a cable", plain[i].contains("Ground Cable") == ROWS[i].holds, plain[i]);
                c.check(ROWS[i].what + ": the same with a cable in it", with[i].equals(plain[i]) && in[i].equals("-"), with[i] + " / " + plain[i] + ", in it: " + in[i]);
                c.check(ROWS[i].what + ": the same after the cable goes", after[i].equals(with[i]), after[i] + " / " + with[i]);
            }
        }
    }

    /** A relay on a stone block's side: it stays while the block is carved away behind it, whatever changes beside it,
     *  and drops with the last of the block (mined, or carved), also where a cable keeps the voxel block. */
    static final class StaysCase implements TestCase {
        static final String[] ENDS = {"mined", "mined, a cable left", "carved away, a cable left"};
        final String[] behind = new String[3], reloaded = new String[3], end = new String[3], host = new String[3];

        public String name() {
            return "a device stays while some of its block is left";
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
            for (int i = 0; i < 3; i++) {
                BlockPos p = c.at(2, 1, 1 + 3 * i), front = p.east();
                c.floor(p);
                click(c, "Low Voltage Relay", Direction.EAST, on(p, Direction.EAST, 8, 8));
                for (int y : new int[]{0, 8}) for (int z : new int[]{0, 8}) carve(c, p, 8, 8, y, z);
                poke(c, front);
                behind[i] = devices(c, front);
                if (c.nodeAt(front) != null) c.reload(front);
                c.reload(p);
                poke(c, front);
                reloaded[i] = devices(c, front);
                if (i > 0) cable(c, p, 0, 8, 14, 0, 8);
                if (i < 2) c.voxelAt(p).clearHost(null);
                else for (int y : new int[]{0, 8}) for (int z : new int[]{0, 8}) carve(c, p, 8, 0, y, z);
                host[i] = c.level().getBlockState(p).isAir() ? "air" : c.voxelAt(p) == null ? "?" : c.voxelAt(p).parts.size() + " part, left " + c.voxelAt(p).hostBoxes().size();
                end[i] = devices(c, front) + (c.level().getBlockState(front).isAir() ? " air" : " block");
            }
        }

        public void measure(TestContext c) {
            for (int i = 0; i < 3; i++) {
                c.check(ENDS[i] + ": first carved behind, it stays", behind[i].contains("Low Voltage Relay"), behind[i]);
                c.check(ENDS[i] + ": and after a reload", reloaded[i].contains("Low Voltage Relay"), reloaded[i]);
                c.check(ENDS[i] + ": nothing of the block is left", host[i].equals(i == 0 ? "air" : "1 part, left 0"), host[i]);
                c.check(ENDS[i] + ": the relay is gone", end[i].equals("- air"), end[i]);
            }
        }
    }

    /** An inner corner stair becomes a straight one when the stair in front of it goes: a device on the side that was full
     *  drops at once with a cable in the stair (without one, at the next change beside it: vanilla tells nobody). */
    static final class ReshapedCase implements TestCase {
        final String[] before = new String[2], after = new String[2];
        final StringBuilder shapes = new StringBuilder();

        public String name() {
            return "a stair with a cable in it changes shape";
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
            for (int k = 0; k < 2; k++) {
                BlockPos s = c.at(4, 2, 2 + 4 * k), corner = s.west();
                c.floor(s.below());
                c.level().setBlockAndUpdate(corner, ImitatedCase.STAIR.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
                c.level().setBlockAndUpdate(s, net.minecraft.world.level.block.Block.updateFromNeighbourShapes(ImitatedCase.STAIR, c.level(), s));
                Direction side = c.level().getBlockState(s).isFaceSturdy(c.level(), s, Direction.NORTH, net.minecraft.world.level.block.SupportType.FULL) ? Direction.NORTH : Direction.SOUTH;
                BlockState was = c.level().getBlockState(s);
                if (k == 1) cable(c, s, 0, 0, 4, 0, side == Direction.NORTH ? 12 : 4);
                click(c, "Ground Cable", side, on(s, side, 8, 8));
                before[k] = devices(c, s.relative(side));
                c.level().setBlockAndUpdate(corner, Blocks.AIR.defaultBlockState());
                BlockState now = k == 0 ? c.level().getBlockState(s) : c.voxelAt(s) == null ? null : c.voxelAt(s).host;
                shapes.append(was.getValue(BlockStateProperties.STAIRS_SHAPE)).append(' ').append(now == null ? "?" : now.getValue(BlockStateProperties.STAIRS_SHAPE)).append("; ");
                if (k == 0) c.level().updateNeighborsAt(s, Blocks.STONE_STAIRS);
                after[k] = devices(c, s.relative(side));
            }
        }

        public void measure(TestContext c) {
            c.check("the corner stairs become straight", shapes.toString().equals("inner_left straight; inner_left straight; "), shapes.toString());
            c.check("a plain stair: the device drops at the next change", before[0].contains("Ground Cable") && after[0].equals("-"), before[0] + " / " + after[0]);
            c.check("with a cable in it: the device drops at once", before[1].contains("Ground Cable") && after[1].equals("-"), before[1] + " / " + after[1]);
        }
    }

    /** Big machines ask the same: an incubator on a chiselled block's top, an antenna's wall. */
    static final class MachineCase implements TestCase {
        String floor = "", wall = "", placed, carved, gone;

        public String name() {
            return "a machine on a chiselled block";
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
            var incubator = mods.eln.Eln.transparentNodeItem.getDescriptor(LabCommands.transparentId("48V Egg Incubator"));
            var antenna = mods.eln.Eln.transparentNodeItem.all().values().stream().filter(d -> d.mustHaveWallFrontInverse()).findFirst().orElseThrow();
            // stone, a quarter of the face carved, all of it carved
            for (int k = 0; k < 3; k++) {
                BlockPos p = c.at(1 + 2 * k, 1, 1), q = c.at(1 + 3 * k, 1, 4);
                c.floor(p);
                c.floor(q);
                for (int u : new int[]{0, 8}) for (int v : new int[]{0, 8})
                    if (k == 2 || k == 1 && u + v == 0) {
                        carve(c, p, 8, under(Direction.UP, u, v, 0));
                        carve(c, q, 8, under(Direction.EAST, u, v, 0));
                    }
                floor += incubator.checkCanPlace(new Coordonate(p.above(), c.level()), mods.eln.misc.Direction.XN) == null ? "yes " : "no ";
                wall += antenna.checkCanPlace(new Coordonate(q.east(), c.level()), mods.eln.misc.Direction.XP) == null ? "yes " : "no ";
            }
            BlockPos p = c.at(1, 1, 7), top = p.above();
            c.floor(p);
            carve(c, p, 8, 0, 8, 0);
            if (floor.startsWith("yes yes")) c.placeTransparent(LabCommands.transparentId("48V Egg Incubator"), top);
            poke(c, top);
            placed = state(c, top);
            for (int[] at : new int[][]{{8, 0}, {0, 8}, {8, 8}}) carve(c, p, 8, at[0], 8, at[1]);
            poke(c, top);
            carved = state(c, top);
            c.voxelAt(p).clearHost(null);
            gone = state(c, top);
        }

        static String state(TestContext c, BlockPos p) {
            return c.level().getBlockState(p).isAir() ? "air" : c.nodeAt(p) == null ? "no node" : "machine";
        }

        public void measure(TestContext c) {
            c.check("floor: stone, partly carved, wholly carved", floor.equals("yes yes no "), floor);
            c.check("wall: stone, partly carved, wholly carved", wall.equals("yes yes no "), wall);
            c.check("it stays on a neighbour update", "machine".equals(placed), String.valueOf(placed));
            c.check("carved away under it: it stays", "machine".equals(carved), carved);
            c.check("the block mined: it goes", "air".equals(gone), gone);
        }
    }

    /**
     * A 50 V source clicked onto a block's east side, a resistor onto the top of the block beside it, and a cable kit from
     * the source's pin along the side and round the top edge to the resistor's: on stone and on blocks partly carved
     * behind them, the same.
     */
    static final class CableCase implements TestCase {
        static final String[] ROWS = {"stone", "carved behind the source", "carved between", "carved behind the resistor", "carved elsewhere"};
        final String[] err = new String[ROWS.length];
        final ResistorElement[] r = new ResistorElement[ROWS.length];

        public String name() {
            return "cable to devices on chiselled blocks";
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
            for (int k = 0; k < ROWS.length; k++) {
                BlockPos p = c.at(1 + 4 * k, 2, 1), q = p.south(2);
                for (BlockPos b : new BlockPos[]{p, p.south(), q}) c.floor(b);
                if (k == 1) carve(c, p, 8, 8, 0, 0);
                if (k == 2) carve(c, p.south(), 8, 8, 0, 0);
                if (k == 3) carve(c, q, 8, 0, 8, 0);   // (not under the pin the cable goes to: none lies over a hole)
                if (k == 4) for (BlockPos b : new BlockPos[]{p, p.south(), q}) carve(c, b, 4, 0, 0, 0);
                click(c, "Electrical Source", Direction.EAST, on(p, Direction.EAST, 8.5, 8.5));
                click(c, "Power Resistor", Direction.UP, on(q, Direction.UP, 8.5, 8.5));
                SixNodeElement s = c.voxelAt(p.east()) == null ? null : VoxelDeviceCases.TapCase.placed(c.voxelAt(p.east()));
                r[k] = c.voxelAt(q.above()) == null ? null : (ResistorElement) VoxelDeviceCases.TapCase.placed(c.voxelAt(q.above()));
                if (s == null || r[k] == null) {
                    err[k] = "not placed";
                    continue;
                }
                c.setVolts(s, 50);
                err[k] = lay(c, p.east(), on(p, Direction.EAST, 8, 12).add(1 / 16.0, 0, 0), Direction.EAST, q.above(), on(q, Direction.UP, 12, 8).add(0, 1 / 16.0, 0), Direction.UP);
            }
        }

        /** The LV kit from a point on one block to one on another, clicked by a player; null if laid. */
        static String lay(TestContext c, BlockPos a, Vec3 ha, Direction fa, BlockPos b, Vec3 hb, Direction fb) {
            ServerPlayer p = c.player();
            var kit = mods.eln.node.voxel.KitSupply.of(CableKitItem.kit(LV, 1024));
            try {
                if (!c.kitClick(p, kit, a, fa, ha, false)) return "the start did nothing";
                String says = c.previewAt(p, kit, b, fb, hb);
                if (!c.kitClick(p, kit, b, fb, hb, false)) return "the end did nothing";
                return mods.eln.node.voxel.RoutePlacer.active(p.getUUID()) ? "still open: " + says : null;
            } finally {
                mods.eln.node.voxel.CablePlacer.forget(p.getUUID());
            }
        }

        public void measure(TestContext c) {
            for (int k = 0; k < ROWS.length; k++) {
                double u = r[k] == null ? 0 : Math.max(r[k].getElectricalLoad(r[k].front.left()).getU(), r[k].getElectricalLoad(r[k].front.right()).getU());
                String what = ROWS[k] + ": ";
                c.check(what + "the cable is laid", err[k] == null, String.valueOf(err[k]));
                c.check(what + "round the corner it feeds the resistor", Math.abs(u - 50) < 2, u + " V");
            }
        }
    }

    /**
     * A resistor on a block's top with a hole (its edge, or its middle) under the pin a cable kit goes to: over the hole's
     * edge the kit is refused, over the hole it is laid, whether the block was carved before the device was placed or after.
     */
    static final class PinOverHoleCase implements TestCase {
        static final String[] HOLES = {"the hole's edge under the pin", "the pin over the hole"},
            ANSWERS = {"still open: Can't reach: something blocks the line to the pin", "null"};
        final String[][] err = new String[2][2], where = new String[2][2];

        public String name() {
            return "cable to a pin over a chiselled hole";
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
            for (int h = 0; h < 2; h++)
                for (int after = 0; after < 2; after++) {
                    BlockPos q = c.at(2 + 8 * h, 2, 4 + 10 * after), start = q.south(3);
                    for (int z = 0; z <= 3; z++) c.floor(q.south(z));
                    for (int step = 0; step < 2; step++) {
                        if (step == after) {
                            if (h == 0) carve(c, q, 8, 0, 8, 8);
                            else for (int x : new int[]{4, 8}) for (int z : new int[]{8, 12}) carve(c, q, 4, x, 12, z);
                        } else click(c, "Power Resistor", Direction.UP, on(q, Direction.UP, 8.5, 6.5));
                    }
                    where[h][after] = devices(c, q.above());
                    err[h][after] = String.valueOf(CableCase.lay(c, start, on(start, Direction.UP, 8, 8), Direction.UP, q.above(), on(q, Direction.UP, 8, 12).add(0, 1 / 16.0, 0), Direction.UP));
                }
        }

        public void measure(TestContext c) {
            for (int h = 0; h < 2; h++) {
                c.check(HOLES[h] + ": the resistor stands there, carved before or after", where[h][0].contains("Power Resistor") && where[h][0].equals(where[h][1]), String.join(" / ", where[h]));
                c.check(HOLES[h] + ": the kit answers \"" + ANSWERS[h] + "\", carved before or after", err[h][0].equals(ANSWERS[h]) && err[h][1].equals(ANSWERS[h]), String.join(" / ", err[h]));
            }
        }
    }
}
