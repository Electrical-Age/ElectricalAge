package mods.eln.node.voxel;

import mods.eln.misc.Coordonate;
import mods.eln.misc.LRDU;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A pipe sensor item (pressure, temperature, steam quality): right-click a straight stretch of pipe to fit a sensor
 * (PipeSensorPart) on it, at the lattice point where the line of sight meets the pipe, its pin on its dial turned as a
 * new valve's (plan #653, step 2; Baughn 2026-11-28: sensors back on the pipe, with real pins). Several may go in one
 * block. From 2026-11-02 until then it placed a pipe sensor device on a face (PipeTransmitterDescriptor, Baughn: fitted
 * on a pipe the sensor ended up in mid-air, where a cable couldn't reach it); those already placed keep working, and drop
 * this item when broken (Baughn 2026-11-29: option b, retired, not converted).
 */
public class PipeSensorItem extends Item implements PipeTool {
    public final int sensing;

    public PipeSensorItem(Properties p, int sensing) {
        super(p);
        this.sensing = sensing;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        return use(ctx, VoxelNode.eyeOf(ctx.getPlayer()));
    }

    /** The click with the eye the line of sight comes from (GameTests: a fake player has none, VoxelNode.eyeOf). */
    public InteractionResult useOnForTests(UseOnContext ctx, Vec3 eye) {
        return use(ctx, eye);
    }

    private InteractionResult use(UseOnContext ctx, Vec3 eye) {
        return fitByClick(ctx, eye, sensing);
    }

    /** A sensor of a kind fitted by a click (this item's, and the retired devices' own items', SixNodeItem.useOn). */
    public static InteractionResult fitByClick(UseOnContext ctx, Vec3 eye, int sensing) {
        return ValveItem.useOnPipe(ctx, eye, (n, e, hit) -> n.addSensorAimed(e, hit, sensing),
            (level, pos, face, hit, player) -> onFlange(level, pos, face, hit, eye, player, sensing), err -> mods.eln.i18n.I18N.tr("Can't fit sensor: %1$", err));
    }

    /**
     * A sensor clicked on a device's flange (Baughn 2026-12-17: "short stub" when placed directly on a flange): a short
     * thin stub of pipe (FlangeStub.SENSOR_LENGTH, size SENSOR_SIZE) out of the flange nearest the click (a tank's own
     * metal, else the first carried that holds the pressure there), the sensor fitted at 4 px out along the stub. On
     * the stub it reads the device's port behind it, not the stub (VoxelNode.flangeUnder). Null if done, else why not.
     */
    static String onFlange(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction face,
                           Vec3 hit, Vec3 eye, net.minecraft.world.entity.player.Player player, int sensing) {
        var p = PipePlacer.portNear(level, pos, face, hit);
        if (p == null) return mods.eln.i18n.I18N.tr("must fit on a pipe, or on a device's flange");
        PipeSpec[] specs = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level))
            instanceof mods.eln.node.transparent.TransparentNode t && t.element instanceof mods.eln.oil.TankElement tank
            ? FlangeStub.sensorSpecsForTier(tank.descriptor().pipeTier()) : FlangeStub.SENSOR_SPECS;
        int[] pt = FlangeStub.sensorPoint(pos, p);
        return FlangeStub.lay(level, pos, p, specs, FlangeStub.SENSOR_LENGTH, player, FlangeStub.Words.flange(), null,
            (n, stub) -> n.addSensorOn(stub, pt[0], pt[1], pt[2], sensing, eye));
    }

    /** The device descriptor of a kind of sensor. */
    public static mods.eln.node.six.SixNodeDescriptor device(int sensing) {
        return mods.eln.Eln.sixNodeItem.getDescriptor(mods.eln.sixnode.pipetransmitter.PipeTransmitterDescriptor.FIRST_ID + sensing);
    }

    /**
     * GameTests only (the devices are retired: Baughn 2026-11-29, option b; the item fits a sensor on a pipe now): place
     * the device of a kind for a click on face `clicked` of the block at `at` (hit in world coordinates): on the
     * face behind the click in the block in front of it, or in the voxel block clicked. Its centre goes on the pipe
     * routers' lattice (4, 8 or 12 voxels across the face), nearest the click where it fits, so a pipe kit can end at
     * its port; its signal pin faces the player if it fits that way. Null if placed, else why not.
     */
    public static String placeDeviceForTests(Level level, BlockPos at, net.minecraft.core.Direction clicked, Vec3 hit, int sensing, Player player) {
        mods.eln.node.six.SixNodeDescriptor d = device(sensing);
        if (d == null) return mods.eln.i18n.I18N.tr("Can't place that");
        BlockPos pos = at.relative(clicked);
        mods.eln.misc.Direction face = mods.eln.misc.Direction.fromIntMinecraftSide(clicked.get3DDataValue()).getInverse();
        VoxelNode v = null;
        if (level.getBlockEntity(at) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n) {
            VoxelNode.Aimed aimed = n.aimed(VoxelNode.eyeOf(player), hit);   // (by the player's line of sight: VoxelPick)
            int part = aimed.part();
            if (part >= 0 && !(n.parts.get(part) instanceof CablePart))
                return mods.eln.i18n.I18N.tr("Must be placed on a solid face");
            pos = at;
            face = n.placeFace(clicked, aimed);
            v = n;
        } else if (level.getBlockEntity(pos) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n) v = n;
        if (!mods.eln.node.six.SixNodeBlock.get().getIfOtherBlockIsSolid(level, pos, face)) return mods.eln.i18n.I18N.tr(mods.eln.node.six.SixNodeDescriptor.NO_SUPPORT);
        boolean fresh = v == null;
        if (fresh) {
            var old = level.getBlockState(pos);
            if (!(old.isAir() || old.canBeReplaced())) return mods.eln.i18n.I18N.tr(mods.eln.node.six.SixNodeDescriptor.IN_THE_WAY);
            v = new VoxelNode();
            v.onBlockPlacedBy(new Coordonate(pos, level), face, player, ItemStack.EMPTY);
        }
        String err = placeIn(v, d, face, new double[]{hit.x - pos.getX(), hit.y - pos.getY(), hit.z - pos.getZ()}, player);
        if (fresh) {
            if (err != null) v.onBreakBlock();
            else level.setBlock(pos, mods.eln.registry.ElnRegistry.VOXEL_NODE_BLOCK.get().stateFor(level, pos), 3);
        }
        return err;
    }

    /** Try the lattice centres on the face nearest the hit (block-local, 0..1) first, each front from the player's. */
    static String placeIn(VoxelNode v, mods.eln.node.six.SixNodeDescriptor d, mods.eln.misc.Direction face, double[] hit, Player player) {
        int n = CablePart.normalAxis(face.toEnumFacing().get3DDataValue());
        List<int[]> centres = new ArrayList<>();
        for (int a = 4; a <= 12; a += 4)
            for (int b = 4; b <= 12; b += 4) {
                int[] o = new int[3];
                int k = 0;
                for (int ax = 0; ax < 3; ax++) if (ax != n) o[ax] = (k++ == 0 ? a : b) - 8;
                centres.add(o);
            }
        centres.sort(Comparator.comparingDouble(o -> {
            double s = 0;
            for (int ax = 0; ax < 3; ax++) if (ax != n) s += Math.pow(hit[ax] * 16 - 8 - o[ax], 2);
            return s;
        }));
        LRDU first = player != null ? d.getFrontFromPlace(face, player) : LRDU.Up;
        ItemStack stack = new ItemStack(d.parentItem);
        String err = null;
        for (int[] o : centres) {
            LRDU f = first;
            for (int k = 0; k < 4; k++, f = f.getNextClockwise()) {
                String e = nearPipe(v, d, face, o, f) ? NEAR_PIPE : v.placeOffCentre(stack, face, o[0], o[1], o[2], f, player);
                if (e == null) return null;
                if (err == null) err = e;
            }
        }
        return err;
    }

    static final String NEAR_PIPE = mods.eln.i18n.I18N.tr("Too close to a pipe");

    /**
     * Would the device there, with its port, touch a pipe or fitting? Its body and the column up to just past its port,
     * grown by a voxel (a lab test: one clicked beside a floor pipe went in under it, its port inside the pipe). A pipe
     * comes to its port only by being laid there.
     */
    static boolean nearPipe(VoxelNode v, mods.eln.node.six.SixNodeDescriptor d, mods.eln.misc.Direction face, int[] o, LRDU front) {
        int f3 = face.toEnumFacing().get3DDataValue(), n = CablePart.normalAxis(f3);
        int[] k = VoxelNode.rawBodyBox(d, face, front, o[0], o[1], o[2]);
        int reach = mods.eln.sixnode.pipetransmitter.PipeTransmitterDescriptor.PORT_HEIGHT + 2;
        if (CablePart.plane(f3) == 0) k[n + 3] = Math.max(k[n + 3], reach);
        else k[n] = Math.min(k[n], 16 - reach);
        int[] g = {k[0] - 1, k[1] - 1, k[2] - 1, k[3] + 1, k[4] + 1, k[5] + 1};
        for (VoxelPart p : v.parts)
            if (!(p instanceof CablePart)) for (int[] b : p.boxes()) if (VoxelNode.overlaps(g, b)) return true;
        return false;
    }

    /** Its tooltip lines (client ItemTooltips). */
    public java.util.List<String> tooltip() {
        var list = new java.util.ArrayList<String>();
        if (sensing == PipeSensorPart.BUS) {
            list.add(mods.eln.i18n.I18N.tr("Puts up to six fluid readings on a field bus."));
            mods.eln.client.ItemTooltips.detail(list, mods.eln.i18n.I18N.tr("Reads pressure, temperature, or a fluid's share or amount, each on its own channel."),
                mods.eln.i18n.I18N.tr("Fits on a straight pipe; lay a field bus cable to its pin."),
                mods.eln.i18n.I18N.tr("Or click a device's flange to fit it on a stub there (a short stub of pipe from a kit or Toolbag); it then reads the device."),
                mods.eln.i18n.I18N.tr("Right-click to choose readings and channels."));
            return list;
        }
        list.add(mods.eln.i18n.I18N.tr(sensing == PipeSensorPart.PRESSURE ? "Reads pipe pressure (0–5 V signal)."
            : sensing == PipeSensorPart.TEMPERATURE ? "Reads pipe temperature (0–5 V signal)." : "Reads steam quality (0–5 V signal)."));
        mods.eln.client.ItemTooltips.detail(list, mods.eln.i18n.I18N.tr("Fits on a straight pipe; lay a signal cable to the pin on its dial."),
            mods.eln.i18n.I18N.tr("Or click a device's flange to fit it on a stub there (a short stub of pipe from a kit or Toolbag); it then reads the device."),
            mods.eln.i18n.I18N.tr("Right-click it to set its full scale."));
        return list;
    }
}
