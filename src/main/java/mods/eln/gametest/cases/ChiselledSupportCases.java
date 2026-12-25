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
        cases.add(new SeenCase());
        cases.add(new ImitatedCase());
        cases.add(new StaysCase());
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
        return c.inVoxelBlocks(() -> c.holding(VoxelDeviceCases.desc(device).newItemStack(), p -> {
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
                Vec3 out = Vec3.atLowerCornerOf(BlockPos.ZERO.relative(r.face)).scale(1.5);
                // (at an angle: from a little up and south, so it still looks in at the opening)
                Vec3[] eyes = {null, hit.add(out), hit.add(out).add(r.face == Direction.UP ? 1 : 0, 0.1, 0.1)};
                for (int k = 0; k < 3; k++) {
                    var to = mods.eln.node.voxel.DeviceTarget.of(c.level(), p, r.face, hit, eyes[k]);
                    got[i][k] = (to.pos().equals(p) ? "in it" : to.pos().equals(p.relative(r.face)) ? "in front" : to.pos().toShortString()) + " " + to.side();
                }
            }
        }

        public void measure(TestContext c) {
            for (int i = 0; i < ROWS.length; i++) {
                String want = (ROWS[i].outside ? "in front " : "in it ") + ROWS[i].side;
                c.check(ROWS[i].what + ": " + want, got[i][0].equals(want) && got[i][1].equals(want) && got[i][2].equals(want), String.join(", ", got[i]));
            }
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
     * A resistor on a block's top with a hole (its edge, or its middle) under the pin a cable kit goes to: the kit gives
     * the same answer whether the block was carved before the device was placed or after.
     */
    static final class PinOverHoleCase implements TestCase {
        static final String[] HOLES = {"the hole's edge under the pin", "the pin over the hole"};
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
                c.check(HOLES[h] + ": the kit answers the same", err[h][0].equals(err[h][1]), String.join(" / ", err[h]));
            }
        }
    }
}
