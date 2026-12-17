package mods.eln.node.voxel;

import mods.eln.i18n.I18N;
import mods.eln.sim.fluid.FluidDevice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * A short stub of pipe stood on a device's free flange, with a fitting on it: the safety valves' on a tank's top
 * (Baughn 2026-11-28, after Lashtear: no face over a tank to fit one on) and the pipe sensors' on any flange (Baughn
 * 2026-12-17: "short stub" when placed directly on a flange). The stub is LENGTH voxels of pipe out of the flange into
 * the block in front of it. It is taken from a pipe kit the player carries, in the inventory or a Toolbag there (free
 * only in creative), and comes back when the stub is broken, as any pipe. All or nothing: the stub is taken back if the
 * fitting won't go on it.
 */
public final class FlangeStub {
    private FlangeStub() {
    }

    /** The stub's length (voxels; half a block of pipe). */
    public static final int LENGTH = 8;

    /** What is fitted on the stub once it is laid: null if fitted, else why not. */
    public interface Fitting {
        String fit(VoxelNode node, PipePart stub);
    }

    /**
     * The stub's points in the block in front of port p of the device at device (block coordinates, voxels): from the
     * flange's spot on the face it meets, LENGTH voxels straight in.
     */
    public static int[] points(BlockPos device, FluidDevice.FluidPort p) {
        Direction f = Direction.from3DDataValue(p.face());
        BlockPos at = device.relative(f);
        // (the flange's spot as a routing end, in world voxels, PipePlacer.endOf; made local to the block in front)
        PipeRouter.End e = PipePlacer.endOf(device, p);
        int[] a = {(int) (e.x() - at.getX() * 16L), (int) (e.y() - at.getY() * 16L), (int) (e.z() - at.getZ() * 16L)};
        int axis = f.getAxis().ordinal();   // (x 0, y 1, z 2)
        int[] b = a.clone();
        b[axis] = f.getAxisDirection() == Direction.AxisDirection.POSITIVE ? LENGTH : 16 - LENGTH;
        return new int[]{a[0], a[1], a[2], b[0], b[1], b[2]};
    }

    /**
     * Lay a stub of pipe of one of tiers (the first a kit carried has, whose working pressure holds the flange's now) on
     * device port p of the block at device, and fit on it. extra: the fitting's part as it will stand, checked with the
     * stub before either is placed (null: the stub alone). Null if done, else why not: the port already coupled, what is
     * in the way, the pressure over every such pipe, no such pipe carried.
     */
    public static String lay(Level level, BlockPos device, FluidDevice.FluidPort p, int[] tiers, Player player, Words words,
                             java.util.function.Function<PipePart, VoxelPart> extra, Fitting fitting) {
        if (!mods.eln.fluid.FluidPlacement.partners(level, p).isEmpty()) return SafetyValveItem.portTaken();
        Direction f = Direction.from3DDataValue(p.face());
        BlockPos at = device.relative(f);
        if (level.isOutsideBuildHeight(at)) return I18N.tr("no room %1$", words.where());
        var state = level.getBlockState(at);
        VoxelNode old = level.getBlockEntity(at) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n ? n : null;
        if (old == null && !Mimic.allowed(state) && !(state.isAir() || state.canBeReplaced()))
            return I18N.tr("the %1$ %2$ is in the way", state.getBlock().getName().getString(), words.where());
        if (old != null && words.taken() != null && words.taken().apply(old) != null) return words.taken().apply(old);
        int[] pts = points(device, p);
        var node = p.node() == null ? null : mods.eln.fluid.FluidWorld.nodeFor(p.node());
        boolean free = player != null && player.isCreative();
        PipePart stub = null;
        KitSupply kit = null;
        String why = null;
        boolean needs = false;
        for (int tier : tiers) {
            PipePart s = new PipePart(tier, pts);
            // (the pressure at the flange, with the liquid over it)
            double pa = node == null ? 0 : node.pressureAt(p.draw());
            if (node != null && pa > s.workingPa(node.T())) {
                if (why == null) why = I18N.tr("%1$ is at %2$ bar, over the %3$ pipe's %4$ bar", words.what(), String.format("%.1f", pa / 1e5), PipePart.TIER_NAME[tier],
                    String.format("%.0f", s.workingPa(node.T()) / 1e5));
                continue;
            }
            KitSupply k = free ? null : KitSupply.pipeCarried(player, s.spec, LENGTH);
            if (!free && k == null) {
                // (the smallest pipe that would hold it, not carried: say so, over a smaller pipe's pressure refusal; a
                // bigger one carried is still tried)
                if (!needs) why = I18N.tr("needs half a block of %1$ pipe from a pipe kit in your inventory", PipePart.TIER_NAME[tier]);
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
        err = level.getBlockEntity(at) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n ? fitting.fit(n, stub) : "no node here";
        if (err != null) {
            Laying.takeBack(level, at, stub);
            return err;
        }
        if (kit != null) kit.take(LENGTH);
        return null;
    }

    /**
     * How the refusals name things: what the flange belongs to ("the tank"), where the stub goes ("over the tank"), and
     * what in the block there already rules a fitting out (null: nothing; a function giving why, or null).
     */
    public record Words(String what, String where, java.util.function.Function<VoxelNode, String> taken) {
        /** A flange of any device. */
        public static Words flange() {
            return new Words(I18N.tr("the flange"), I18N.tr("in front of the flange"), null);
        }
    }

    /** Every pipe tier, smallest first (a device with no pipe of its own: the first one carried that holds its pressure). */
    public static final int[] ANY_TIER = {0, 1, 2};
}
