package mods.eln.node.voxel;

import mods.eln.sim.fluid.FluidDevice;
import net.minecraft.nbt.CompoundTag;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * One thing inside a voxel node's block (notes/pipes/DESIGN.md section 2): it occupies some of the block's 16x16x16
 * voxels (its boxes), saves itself, and tells the client how to draw it. Kinds by name: "pipe" now; the six-node
 * devices are to become parts too (Baughn's endgame), so nothing here assumes pipes.
 */
public abstract class VoxelPart {
    /**
     * Its id in its block (routing phase 3: stored links name the part they lead to), unique there and never reused
     * (VoxelNode.nextPartId); -1 until the node gives it one (VoxelNode.ensureIds). Saved by the node beside the part's
     * own data (key "id").
     */
    public int id = -1;

    public abstract String kind();

    /** Its own boxes (x0 y0 z0 x1 y1 z1, 0..16): what it is, as the links, the meters and its look read it. */
    public abstract List<int[]> boxes();

    /** Its boxes in world voxels, for the block at pos, into out (a kit's preview, a cut's outline: KitPreview.send). */
    final void worldBoxes(net.minecraft.core.BlockPos pos, List<int[]> out) {
        int x = pos.getX() * 16, y = pos.getY() * 16, z = pos.getZ() * 16;
        for (int[] b : boxes()) out.add(new int[]{x + b[0], y + b[1], z + b[2], x + b[3], y + b[4], z + b[5]});
    }

    /** The voxels it takes of the block (one part per voxel: used voxels, room for others, the pick, the shape): its
     *  boxes, and a resting cable's pads (CablePart.rests). */
    public List<int[]> taken() {
        return boxes();
    }

    /** Its fluid ports, for the block at pos (none by default). */
    public List<FluidDevice.FluidPort> ports(long pos) {
        return List.of();
    }

    public abstract void write(CompoundTag t);

    /** Client data (its own bytes; the node length-prefixes them). */
    public abstract void serialize(DataOutputStream out) throws IOException;

    /** Read a part saved by write (server), in the block at blockY; null for an unknown kind. */
    /** A part from its saved tag, as a block at y 0 loads it (GameTests: fittings saved by older versions). */
    public static VoxelPart load(CompoundTag t) {
        return read(t, 0);
    }

    static VoxelPart read(CompoundTag t, int blockY) {
        return switch (t.getStringOr("kind", "")) {
            case PipePart.KIND -> PipePart.read(t, blockY);
            case JunctionPart.KIND -> JunctionPart.read(t, blockY);
            case ValvePart.KIND -> ValvePart.read(t);
            case AdapterPart.KIND -> AdapterPart.read(t);
            case SafetyValvePart.KIND -> SafetyValvePart.read(t);
            case PipeSensorPart.KIND -> PipeSensorPart.read(t);
            case CablePart.KIND -> CablePart.read(t);
            default -> null;
        };
    }

    /** Read a part's client data (what serialize wrote); null for an unknown kind. */
    public static VoxelPart deserialize(String kind, DataInputStream in) throws IOException {
        return switch (kind) {
            case PipePart.KIND -> PipePart.deserialize(in);
            case JunctionPart.KIND -> JunctionPart.deserialize(in);
            case ValvePart.KIND -> ValvePart.deserialize(in);
            case AdapterPart.KIND -> AdapterPart.deserialize(in);
            case SafetyValvePart.KIND -> SafetyValvePart.deserialize(in);
            case PipeSensorPart.KIND -> PipeSensorPart.deserialize(in);
            case CablePart.KIND -> CablePart.deserialize(in);
            default -> null;
        };
    }

    /** Does the box (voxels, 0..16) hold the point (block-local, 0..1), give or take eps? */
    public static boolean contains(int[] b, double x, double y, double z, double eps) {
        return x * 16 >= b[0] - eps && x * 16 <= b[3] + eps && y * 16 >= b[1] - eps && y * 16 <= b[4] + eps
            && z * 16 >= b[2] - eps && z * 16 <= b[5] + eps;
    }
}
