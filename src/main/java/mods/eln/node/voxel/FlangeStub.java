package mods.eln.node.voxel;

import mods.eln.i18n.I18N;
import mods.eln.sim.fluid.FluidDevice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * A short stub of pipe stood on a device's free flange, with a fitting on it: the safety valves' (Baughn 2026-11-28,
 * after Lashtear: no face over a tank to fit one on; on any flange since 2026-12-20, Baughn: "one flange rule, nothing
 * existing breaks") and the pipe sensors' (Baughn 2026-12-17: "short stub" when placed directly on a flange). The stub is LENGTH voxels of pipe out of the flange into
 * the block in front of it. It is taken from a pipe kit the player carries, in the inventory or a Toolbag there (free
 * only in creative), and comes back when the stub is broken, as any pipe. All or nothing: the stub is taken back if the
 * fitting won't go on it.
 */
public final class FlangeStub {
    private FlangeStub() {
    }

    /** The stub's length (voxels; half a block of pipe, used for safety/purge/breather valves on a flange). */
    public static final int LENGTH = 8;

    /** Shorter stub length (voxels) for pipe sensors fitted directly on a device's flange (sensor sits at 4 px out). */
    public static final int SENSOR_LENGTH = 6;

    /** Thin pipe size (0.5, drawn diameter 0.5 px) used for pipe sensors on device flanges so the stub does not oversize the sensor. */
    public static final double SENSOR_SIZE = PipeSpec.SIZES[0];

    /** Iron then alloy thin sensor-stub specs (for non-tank devices with no pipe kind of their own). */
    public static final PipeSpec[] SENSOR_SPECS = {
        new PipeSpec(SENSOR_SIZE, false, false),
        new PipeSpec(SENSOR_SIZE, true, false)
    };

    /** Thin sensor-stub spec matching a tank's metal (iron for tier 0, alloy for tier >= 1). */
    public static PipeSpec[] sensorSpecsForTier(int tier) {
        return new PipeSpec[]{new PipeSpec(SENSOR_SIZE, tier > 0, false)};
    }

    /** What is fitted on the stub once it is laid: null if fitted, else why not. */
    public interface Fitting {
        String fit(VoxelNode node, PipePart stub);
    }

    /**
     * The stub's points in the block in front of port p of the device at device (block coordinates, voxels): from the
     * flange's spot on the face it meets, LENGTH voxels straight in.
     */
    public static int[] points(BlockPos device, FluidDevice.FluidPort p) {
        return points(device, p, LENGTH);
    }

    /** The stub's points, length voxels straight in from the flange's spot on the face it meets. */
    public static int[] points(BlockPos device, FluidDevice.FluidPort p, int length) {
        Direction f = Direction.from3DDataValue(p.face());
        BlockPos at = device.relative(f);
        // (the flange's spot as a routing end, in world voxels, PipePlacer.endOf; made local to the block in front)
        PipeRouter.End e = PipePlacer.endOf(device, p);
        int[] a = {(int) (e.x() - at.getX() * 16L), (int) (e.y() - at.getY() * 16L), (int) (e.z() - at.getZ() * 16L)};
        int axis = f.getAxis().ordinal();   // (x 0, y 1, z 2)
        int[] b = a.clone();
        b[axis] = f.getAxisDirection() == Direction.AxisDirection.POSITIVE ? length : 16 - length;
        return new int[]{a[0], a[1], a[2], b[0], b[1], b[2]};
    }

    /** The lattice point (4 voxels out along the flange's axis) where a sensor sits on a SENSOR_LENGTH stub. */
    public static int[] sensorPoint(BlockPos device, FluidDevice.FluidPort p) {
        int[] pt = points(device, p, 4);
        return new int[]{pt[3], pt[4], pt[5]};
    }

    /**
     * Lay a stub of pipe of one of tiers (the first a kit carried has, whose working pressure holds the flange's now) on
     * device port p of the block at device, and fit on it. extra: the fitting's part as it will stand, checked with the
     * stub before either is placed (null: the stub alone). Null if done, else why not: the port already coupled, what is
     * in the way, the pressure over every such pipe, no such pipe carried.
     */
    public static String lay(Level level, BlockPos device, FluidDevice.FluidPort p, int[] tiers, Player player, Words words,
                             java.util.function.Function<PipePart, VoxelPart> extra, Fitting fitting) {
        PipeSpec[] specs = new PipeSpec[tiers.length];
        for (int i = 0; i < tiers.length; i++) specs[i] = PipeSpec.ofTier(tiers[i]);
        return lay(level, device, p, specs, LENGTH, player, words, extra, fitting);
    }

    /** Lay a stub of length voxels using the first spec carried whose working pressure holds the flange's now, and fit on it. */
    public static String lay(Level level, BlockPos device, FluidDevice.FluidPort p, PipeSpec[] specs, int length, Player player, Words words,
                             java.util.function.Function<PipePart, VoxelPart> extra, Fitting fitting) {
        if (mods.eln.fluid.FluidPlacement.coupled(level, p)) return SafetyValveItem.portTaken();
        Direction f = Direction.from3DDataValue(p.face());
        BlockPos at = device.relative(f);
        if (level.isOutsideBuildHeight(at)) return I18N.tr("no room %1$", words.where());
        var state = level.getBlockState(at);
        VoxelNode old = level.getBlockEntity(at) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n ? n : null;
        if (old == null && !Mimic.allowed(state) && !(state.isAir() || state.canBeReplaced()))
            return I18N.tr("the %1$ %2$ is in the way", state.getBlock().getName().getString(), words.where());
        if (old != null && words.taken() != null && words.taken().apply(old) != null) return words.taken().apply(old);
        int[] pts = points(device, p, length);
        var node = p.node() == null ? null : mods.eln.fluid.FluidWorld.nodeFor(p.node());
        boolean free = player != null && player.isCreative();
        PipePart stub = null;
        KitSupply kit = null;
        String why = null;
        boolean needs = false;
        for (PipeSpec spec : specs) {
            PipePart s = new PipePart(spec, pts);
            String metal = PipePart.TIER_NAME[s.tier];
            // (the pressure at the flange, with the liquid over it)
            double pa = node == null ? 0 : node.pressureAt(p.draw());
            if (node != null && pa > s.workingPa(node.T())) {
                if (why == null) why = I18N.tr("%1$ is at %2$ bar, over the %3$ pipe's %4$ bar", words.what(), String.format("%.1f", pa / 1e5), metal,
                    String.format("%.0f", s.workingPa(node.T()) / 1e5));
                continue;
            }
            KitSupply k = free ? null : KitSupply.pipeCarried(player, s.spec, length);
            if (!free && k == null) {
                // (the smallest pipe that would hold it, not carried: say so, over a smaller pipe's pressure refusal; a
                // bigger one carried is still tried)
                if (!needs) why = I18N.tr("needs %1$ of %2$ pipe in a pipe kit or Toolbag you carry", words.pipeNeed(), metal);
                needs = true;
                continue;
            }
            stub = s;
            kit = k;
            break;
        }
        if (stub == null) return why != null ? why : I18N.tr("no pipe fits that flange");
        VoxelPart withIt = extra == null ? null : extra.apply(stub);
        String err = withIt == null ? Laying.check(level, java.util.List.of(at), java.util.List.of(stub))
            : Laying.check(level, java.util.List.of(at, at), java.util.List.of(stub, withIt));
        if (err == null) err = PipeKitItem.place(level, at, stub, player);
        if (err != null) return err;
        err = level.getBlockEntity(at) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n ? fitting.fit(n, stub) : PipeKitItem.noNode(level, at);
        if (err != null) {
            Laying.takeBack(level, at, stub);
            return err;
        }
        if (kit != null) kit.take(length);
        return null;
    }

    /**
     * How the refusals name things: what the flange belongs to ("the tank"), where the stub goes ("over the tank"),
     * how much pipe the refusal asks for ("half a block", "a short stub"), and what in the block there already rules a
     * fitting out (null: nothing; a function giving why, or null).
     */
    public record Words(String what, String where, String pipeNeed, java.util.function.Function<VoxelNode, String> taken) {
        /** A flange of any device (pipe sensors: short stub). */
        public static Words flange() {
            return new Words(I18N.tr("the flange"), I18N.tr("in front of the flange"), I18N.tr("a short stub"), null);
        }
    }

    /** Every pipe tier, smallest first (a device with no pipe of its own: the first one carried that holds its pressure). */
    public static final int[] ANY_TIER = {0, 1, 2};

    /** The tank at pos (oil/TankElement), or null: the one device with a pipe kind of its own. */
    public static mods.eln.oil.TankElement tankAt(Level level, BlockPos pos) {
        return mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level))
            instanceof mods.eln.node.transparent.TransparentNode t && t.element instanceof mods.eln.oil.TankElement tank ? tank : null;
    }

    /** The pipe tier a stub on the device at pos is laid in: a tank's own (TankDescriptor.pipeTier: iron pipe on an Alloy
     *  Tank at its pressure would burst), else -1 (no pipe of its own: the first carried that holds, ANY_TIER). */
    public static int tierFor(Level level, BlockPos pos) {
        var tank = tankAt(level, pos);
        return tank == null ? -1 : tank.descriptor().pipeTier();
    }
}
