package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.node.PortLabels;
import mods.eln.node.voxel.PortAt;
import mods.eln.sim.fluid.FluidDevice;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pointing at a port names it (Baughn 2026-12-13; node.voxel.PortAt, client.PortHud): every terminal, shaft end and
 * flange of every device, aimed at as a player would, resolves to a name; a flange to its own (every fluid port is
 * named, none is the generic "Pipe port"). Devices go nine to a case on a 3 x 3 grid (the 24 x 8 x 24 floor); the names found are listed.
 */
public final class PortLabelCases {
    private PortLabelCases() {
    }

    static final int PER_CASE = 9, STEP = 7;

    /** Devices that need a site of their own to be placed (water, room for the wheel, a wall): their ports go untested here. */
    static final java.util.Set<String> UNPLACEABLE = java.util.Set.of("Water Turbine", "48V Submersible Pump", "48V Power Socket");

    /** A name some port of the device must have: one row per way of naming (a battery's pole, a six-node's terminal, a
     *  chip's input, a Machine API pin, a valve fitting's helper, a raw flange). */
    static final Map<String, String> EXPECTED = Map.of("Cost Oriented Battery", "Positive (+)", "10A Diode", "Anode",
        "PID Regulator", "Setpoint (signal input)", "Linear Servo Drive", "Setpoint (signal input)", "Still Pot", "Relief",
        "Steam Cracker", "Gasoline inlet", "Low Voltage Relay", "Coil (signal input)");

    public static void addTo(List<TestCase> cases) {
        List<Integer> transparent = new ArrayList<>(), six = new ArrayList<>();
        java.util.Set<Class<?>> seen = new java.util.HashSet<>();   // (one per element class: its sizes share the code)
        for (var e : new TreeMap<>(Eln.transparentNodeItem.all()).entrySet())
            if (e.getValue().ElementClass != null && seen.add(e.getValue().ElementClass)) transparent.add(e.getKey());
        for (var e : new TreeMap<>(Eln.sixNodeItem.all()).entrySet())
            if (e.getValue().ElementClass != null && seen.add(e.getValue().ElementClass)) six.add(e.getKey());
        // (every EXPECTED row is a device this survey places: else it would stop being checked unseen)
        java.util.Set<String> chosen = new java.util.HashSet<>();
        for (int d : transparent) chosen.add(Eln.transparentNodeItem.getDescriptor(d).name);
        for (int d : six) chosen.add(Eln.sixNodeItem.getDescriptor(d).name);
        for (String want : EXPECTED.keySet())
            if (!chosen.contains(want) || UNPLACEABLE.contains(want)) throw new IllegalStateException("PortLabelCases.EXPECTED: " + want + " isn't placed by the survey");
        for (int i = 0; i < transparent.size(); i += PER_CASE)
            cases.add(new Batch("port_labels_machines_" + i / PER_CASE, transparent.subList(i, Math.min(i + PER_CASE, transparent.size())), false));
        for (int i = 0; i < six.size(); i += PER_CASE)
            cases.add(new Batch("port_labels_devices_" + i / PER_CASE, six.subList(i, Math.min(i + PER_CASE, six.size())), true));
    }

    /**
     * What a pipe kit's preview says the start would be, aimed at the walls beside the block in front of port p, at the spot
     * nearest p on each: p's name if one gives it, else what the last said ("nothing": no port): PipePlacer.snapToPort. Null
     * where p can't be gone to so: something in front of it, a pipe on it, the machine itself all round.
     */
    static String snapped(TestContext ctx, FluidDevice.FluidPort p) {
        var face = net.minecraft.core.Direction.from3DDataValue(p.face());
        BlockPos front = BlockPos.of(p.pos()).relative(face);
        if (!ctx.level().getBlockState(front).isAir() || mods.eln.fluid.FluidPlacement.coupled(ctx.level(), p)) return null;
        Vec3 port = PortAt.pointOf(p).add(face.getStepX() * 0.1, face.getStepY() * 0.1, face.getStepZ() * 0.1);
        var kit = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 256));
        String said = null;
        for (var d : net.minecraft.core.Direction.values()) {
            BlockPos wall = front.relative(d);
            if (d.getAxis() == face.getAxis() || mods.eln.fluid.FluidPlacement.deviceAt(ctx.level(), wall) != null) continue;
            Vec3 on = new net.minecraft.world.phys.AABB(wall).getCenter().add(d.getStepX() * -0.5, d.getStepY() * -0.5, d.getStepZ() * -0.5);
            on = switch (d.getAxis()) {
                case X -> new Vec3(on.x, port.y, port.z);
                case Y -> new Vec3(port.x, on.y, port.z);
                default -> new Vec3(port.x, port.y, on.z);
            };
            said = java.util.Objects.requireNonNullElse(ctx.previewAt(ctx.player(), kit, wall, d.getOpposite(), on), "nothing");
            if (said.equals(p.label())) return said;
        }
        return said;
    }

    static final class Batch implements TestCase {
        final String id;
        final List<Integer> damages;
        final boolean six;
        final Map<Integer, Object> placed = new TreeMap<>();
        final Map<Integer, String> failed = new TreeMap<>();

        Batch(String id, List<Integer> damages, boolean six) {
            this.id = id;
            this.damages = damages;
            this.six = six;
        }

        public String id() {
            return id;
        }

        public int width() {
            return 24;
        }

        public int depth() {
            return 24;
        }

        public int floorDepth() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int ticks() {
            return 4;
        }

        BlockPos cell(TestContext ctx, int i) {
            // (multiblocks reach 4 blocks from their core, the Experimental Transporter behind it: every cell keeps 4 clear
            // inside the 24-block floor, or a neighbouring test is in the way)
            return ctx.at(5 + i % 3 * STEP, 1, 5 + i / 3 * STEP);
        }

        public void build(TestContext ctx) {
            for (int i = 0; i < damages.size(); i++) {
                int d = damages.get(i);
                BlockPos at = cell(ctx, i);
                try {
                    placed.put(d, ctx.inVoxelBlocks(() -> six ? ctx.placeSix(d, at) : ctx.placeTransparent(d, at)));
                } catch (RuntimeException x) {
                    failed.put(d, x.getMessage());
                }
            }
        }

        public void measure(TestContext ctx) {
            for (var f : failed.entrySet()) {
                String name = six ? Eln.sixNodeItem.getDescriptor(f.getKey()).name : Eln.transparentNodeItem.getDescriptor(f.getKey()).name;
                ctx.check("ports: " + name + " placed (or listed as needing a site of its own)", UNPLACEABLE.contains(name), f.getValue());
            }
            for (var e : placed.entrySet()) {
                List<String> names = new ArrayList<>();
                if (e.getValue() instanceof mods.eln.node.transparent.TransparentNodeElement t) machine(ctx, t, names);
                else if (e.getValue() instanceof mods.eln.node.six.SixNodeElement s) device(ctx, s, names);
                String dev = name(e.getValue()), all = String.join(", ", names);
                ctx.line("ports: " + dev + ": " + (names.isEmpty() ? "none" : all));
                String want = EXPECTED.get(dev);
                if (want != null) ctx.check(dev + ": a port is named " + want, names.stream().anyMatch(n -> n.endsWith("=" + want)), all);
            }
        }

        static String name(Object o) {
            return o instanceof mods.eln.node.transparent.TransparentNodeElement t ? t.transparentNodeDescriptor.name
                : ((mods.eln.node.six.SixNodeElement) o).sixNodeElementDescriptor.name;
        }

        /** Aimed from 1.5 blocks out along the face's normal. */
        static String aim(TestContext ctx, BlockPos pos, net.minecraft.core.Direction face, Vec3 hit) {
            Vec3 eye = hit.add(face.getStepX() * 1.5, face.getStepY() * 1.5, face.getStepZ() * 1.5);
            return PortAt.label(ctx.level(), pos, face, hit, eye);
        }

        void machine(TestContext ctx, mods.eln.node.transparent.TransparentNodeElement t, List<String> names) {
            String dev = t.transparentNodeDescriptor.name;
            BlockPos pos = t.node.coordonate.pos();
            Vec3 c = Vec3.atCenterOf(pos);
            for (Direction side : Direction.values()) {
                var face = side.toEnumFacing();
                Vec3 onFace = c.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
                for (LRDU l : LRDU.values()) {
                    if (t.node.getSideConnectionMask(side, l) == 0) continue;
                    var edge = side.applyLRDU(l).toEnumFacing();
                    String got = aim(ctx, pos, face, onFace.add(edge.getStepX() * 0.35, edge.getStepY() * 0.35, edge.getStepZ() * 0.35));
                    ctx.check(dev + ": its terminal on " + side + " " + l + " has a name", got != null, "none");
                    names.add(side + "/" + l + "=" + got);
                }
                if (t instanceof mods.eln.mechanical.ShaftElement s && java.util.Arrays.asList(s.getShaftConnectivity()).contains(side)) {
                    String got = aim(ctx, pos, face, onFace);
                    ctx.check(dev + ": its shaft end on " + side + " has a name", got != null, "none");
                    names.add(side + " shaft=" + got);
                }
            }
            if (t instanceof FluidDevice fd)
                for (var p : fd.fluidPorts()) {
                    ctx.check(dev + ": its flange on face " + p.face() + " is named", p.label() != null && !p.label().equals(PortLabels.PIPE), "" + p.label());
                    var face = net.minecraft.core.Direction.from3DDataValue(p.face());
                    String got = aim(ctx, BlockPos.of(p.pos()), face, PortAt.pointOf(p));
                    ctx.check(dev + ": pointing at its flange " + p.label() + " names it", java.util.Objects.equals(got, p.label()), "" + got);
                    names.add("flange " + face + "=" + got);
                    String snap = snapped(ctx, p);
                    if (snap != null) ctx.check(dev + ": a pipe kit aimed at a wall beside its flange " + p.label() + " on " + face + " names it", snap.equals(p.label()), snap);
                }
        }

        void device(TestContext ctx, mods.eln.node.six.SixNodeElement s, List<String> names) {
            String dev = s.sixNodeElementDescriptor.name;
            BlockPos pos = s.sixNode.coordonate.pos();
            for (LRDU l : LRDU.values()) {
                if (s.getConnectionMask(l) == 0 && s.edgePins().stream().noneMatch(p -> p.lrdu() == l)) continue;
                var edge = s.side.applyLRDU(l).toEnumFacing();
                // (looking down at the device on its floor, a little toward the edge)
                Vec3 hit = new Vec3(pos.getX() + 0.5 + edge.getStepX() * 0.2, pos.getY() + 0.01, pos.getZ() + 0.5 + edge.getStepZ() * 0.2);
                Vec3 eye = hit.add(0, 1.5, 0);
                String got = PortAt.label(ctx.level(), pos, net.minecraft.core.Direction.UP, hit, eye);
                ctx.check(dev + ": its terminal toward " + l + " has a name", got != null, "none");
                names.add(l + "=" + got);
            }
        }
    }
}
