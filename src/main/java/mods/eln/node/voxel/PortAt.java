package mods.eln.node.voxel;

import mods.eln.misc.Coordonate;
import mods.eln.misc.LRDU;
import mods.eln.node.NodeBase;
import mods.eln.node.NodeManager;
import mods.eln.node.PortLabels;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.sim.fluid.FluidDevice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * What the port the player points at is for (Baughn 2026-12-13: pointing at a port, a flange, an electrical, bus or
 * signal terminal, names it on the HUD, in all cases; client.PortHud). The port is the one a kit clicked there would
 * take, found by the kit placers' own picks (PipePlacer.portNear, CablePlacer.endAt, deviceEnd, fittingEnd), of any
 * kind: of a fluid port and a cable's, the one nearer where the line of sight met the block, and only within REACH of
 * it. Its name is the device's (FluidPort.label, portLabel on the element or the fitting), else its kind
 * (PortLabels.generic).
 */
public final class PortAt {
    private PortAt() {
    }

    /** How far from a port's point (blocks) the aim may be and still name it: an edge's terminal from the face's
     *  centre (half a block), not from the far side of the face. */
    static final double REACH = 0.75;

    /** The name of the port aimed at: face and hit the block hit, eye the viewer's (VoxelNode.eyeOf); null if none. */
    public static String label(Level level, BlockPos pos, Direction face, Vec3 hit, Vec3 eye) {
        var n = NodeManager.instance.getNodeFromCoordonate(new Coordonate(pos, level));
        Named best = null;
        if (n instanceof VoxelNode v) {
            VoxelPick.Met met = v.met(eye, hit);
            Vec3 at = new Vec3(pos.getX() + met.x(), pos.getY() + met.y(), pos.getZ() + met.z());
            best = nearer(best, voxel(level, v, pos, met), at);
            return best == null ? null : best.label;
        }
        // (a device's flange, a vanilla block entity's, a multiblock's on its ghost cells; a pipe's own end in a voxel
        // block is no port to name)
        FluidDevice.FluidPort p = PipePlacer.portNear(level, pos, face, hit);
        if (p != null) {
            Vec3 at = pointOf(p);
            best = nearer(best, new Named(nameOf(p), at.x, at.y, at.z), hit);
        }
        if (n != null) {
            best = nearer(best, edge(level, n, pos, face, hit, eye), hit);
            best = nearer(best, shaft(n, pos, face), hit);
        }
        return best == null ? null : best.label;
    }

    /** What each player was last told (PortHud), and where the aim was then (block, face, voxel of the hit, second). */
    private static final java.util.Map<java.util.UUID, String> SENT = new java.util.concurrent.ConcurrentHashMap<>(),
        AIM = new java.util.concurrent.ConcurrentHashMap<>();
    /** The lookup failures logged (one line per kind, not one per tick). */
    private static final java.util.Set<String> FAILED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Every other tick: a new aim (or the same one a second on, as the device may have changed) is looked up, and the
     *  player told when its name changes. */
    public static void tick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post ev) {
        if (!(ev.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) || (p.tickCount & 1) != 0) return;
        var h = SightLine.pick(p, p.blockInteractionRange());
        String label = null;
        if (h instanceof net.minecraft.world.phys.BlockHitResult bh && h.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            Vec3 l = bh.getLocation();
            String key = bh.getBlockPos().asLong() + " " + bh.getDirection().ordinal() + " " + (int) Math.floor(l.x * 16) + " "
                + (int) Math.floor(l.y * 16) + " " + (int) Math.floor(l.z * 16) + " " + p.tickCount / 20;
            if (key.equals(AIM.put(p.getUUID(), key))) return;
            try {
                label = label(p.level(), bh.getBlockPos(), bh.getDirection(), l, VoxelNode.eyeOf(p));
            } catch (RuntimeException x) {
                var top = x.getStackTrace();
                if (FAILED.add(x.getClass().getName() + " at " + (top.length > 0 ? top[0] : "?")))
                    mods.eln.Eln.LOG.warn("[eln] port label lookup failed at {}", bh.getBlockPos(), x);
            }
        } else AIM.remove(p.getUUID());
        String now = label == null ? "" : label;
        if (now.equals(SENT.getOrDefault(p.getUUID(), ""))) return;
        SENT.put(p.getUUID(), now);
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(bos)) {
            out.writeByte(mods.eln.Eln.packetPortLabel);
            out.writeUTF(now.length() > 200 ? now.substring(0, 200) : now);
        } catch (java.io.IOException ignored) {
        }
        mods.eln.network.ElnNet.sendToPlayer(p, bos);
    }

    public static void forget(java.util.UUID player) {
        SENT.remove(player);
        AIM.remove(player);
    }

    /** What the player was last told (GameTests). */
    public static String sentForTests(java.util.UUID player) {
        return SENT.getOrDefault(player, "");
    }

    /** A fluid port's name: the device's, else its kind. */
    static String nameOf(FluidDevice.FluidPort p) {
        return p.label() != null ? p.label() : PortLabels.PIPE;
    }

    /** A fluid port's point on its face (world, blocks). */
    public static Vec3 pointOf(FluidDevice.FluidPort p) {
        PipeRouter.End e = PipePlacer.endOf(BlockPos.of(p.pos()), p);
        return new Vec3(e.x() / 16.0, e.y() / 16.0, e.z() / 16.0);
    }

    /** A port's name and its point (world, blocks). */
    record Named(String label, double x, double y, double z) {
        double d2(Vec3 h) {
            return (x - h.x) * (x - h.x) + (y - h.y) * (y - h.y) + (z - h.z) * (z - h.z);
        }
    }

    static Named nearer(Named a, Named b, Vec3 at) {
        if (b == null || b.label == null || b.d2(at) > REACH * REACH) return a;
        return a == null || b.d2(at) < a.d2(at) ? b : a;
    }

    /** A machine's terminal on the face aimed at (the edge a kit would take: CablePlacer.endAt), named. */
    static Named edge(Level level, NodeBase n, BlockPos pos, Direction face, Vec3 hit, Vec3 eye) {
        CableRouter.End e = CablePlacer.endAt(level, pos, face, hit, eye, true, true, null, new long[1][], -1);
        if (e == null || e.attach() < 0 || e.attach() == face.get3DDataValue() || e.attach() == (face.get3DDataValue() ^ 1)) return null;
        var side = mods.eln.misc.Direction.fromEnumFacing(face);
        LRDU lrdu = side.getLRDUGoingTo(mods.eln.misc.Direction.fromEnumFacing(Direction.from3DDataValue(e.attach())));
        int mask = n.getSideConnectionMask(side, lrdu);
        mods.eln.sim.ElectricalLoad load = null;
        int leftward = 0;
        if (n instanceof mods.eln.node.FacePins fp) {
            // (an edge with several pins: the one at the end's point)
            int fa = CableRouter.axis(face.get3DDataValue()), w = 3 - fa - CableRouter.axis(e.attach());
            long along = (w == 0 ? e.x() : w == 1 ? e.y() : e.z()) - (w == 0 ? pos.getX() : w == 1 ? pos.getY() : pos.getZ()) * 16L;
            for (var pin : fp.facePins(side)) {
                if (pin.lrdu() != lrdu || CablePlacer.facePinAt(face, w, pin.leftward()) != along) continue;
                mask = pin.mask();
                load = pin.load();
                leftward = pin.leftward();
                break;
            }
        }
        String label = null;
        if (n instanceof TransparentNode t && t.element != null) {
            if (load == null && leftward == 0) load = t.element.getElectricalLoad(side, lrdu);
            label = t.element.portLabel(side, lrdu, leftward);
        }
        if (label == null) label = PortLabels.generic(mask, load);
        return new Named(label, e.x() / 16.0, e.y() / 16.0, e.z() / 16.0);
    }

    /** A shaft's end on the face aimed at (its centre), named. */
    static Named shaft(NodeBase n, BlockPos pos, Direction face) {
        if (!(n instanceof TransparentNode t) || !(t.element instanceof mods.eln.mechanical.ShaftElement s)) return null;
        var side = mods.eln.misc.Direction.fromEnumFacing(face);
        boolean has = false;
        for (var d : s.getShaftConnectivity()) has |= d == side;
        if (!has) return null;
        String label = t.element.portLabel(side, null, 0);
        Vec3 c = Vec3.atCenterOf(pos).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        return new Named(label != null ? label : PortLabels.SHAFT, c.x, c.y, c.z);
    }

    /** In a voxel block: a hosted device's terminal (deviceEnd) or a fitting's signal pin (fittingEnd), named. */
    static Named voxel(Level level, VoxelNode v, BlockPos pos, VoxelPick.Met met) {
        int el = met.what().element(), idx = met.what().part();
        if (el < 0 && idx >= 0 && v.parts.get(idx) instanceof SignalFitting f && f.hasSignal()) {
            CableRouter.End e = CablePlacer.fittingEnd(v, pos, idx, true, -1);
            // (a fitting whose pin's cable runs on: no end, yet it is still the fitting's pin; name it at the fitting)
            double[] c = e != null ? new double[]{e.x() / 16.0, e.y() / 16.0, e.z() / 16.0}
                : new double[]{pos.getX() + f.x() / 16.0, pos.getY() + f.y() / 16.0, pos.getZ() + f.z() / 16.0};
            return new Named(f.portLabel(), c[0], c[1], c[2]);
        }
        if (el < 0) return null;
        var e = v.getElement(el);
        if (e == null) return null;
        CableRouter.End end = CablePlacer.deviceEnd(v, pos, el, new double[]{met.x(), met.y(), met.z()}, true, -1);
        if (end == null) return null;
        int[] q = {(int) (end.x() - pos.getX() * 16L), (int) (end.y() - pos.getY() * 16L), (int) (end.z() - pos.getZ() * 16L)};
        LRDU lrdu = null;
        int mask = 0, offset = 0;
        mods.eln.sim.ElectricalLoad load = null;
        if (el >= 6) {
            for (VoxelNode.Pin pin : VoxelNode.pins(e))
                if (java.util.Arrays.equals(pin.tip(), q)) {
                    lrdu = pin.lrdu();
                    mask = pin.mask();
                    load = pin.load();
                    break;
                }
        } else {
            for (VoxelNode.End t : v.ends())
                if (t.elSide() == el && t.at(q)) {
                    lrdu = t.lrdu();
                    mask = t.mask();
                    load = t.load();
                    offset = t.pin();
                    break;
                }
        }
        if (lrdu == null) return null;
        // (off centre, a device with several pins on an edge shows one pin per edge: which of them isn't known, so its kind)
        String label = el >= 6 && !e.edgePins().isEmpty() ? null : e.portLabel(lrdu, offset);
        return new Named(label != null ? label : PortLabels.generic(mask, load), end.x() / 16.0, end.y() / 16.0, end.z() / 16.0);
    }
}
