package mods.eln.node.voxel;

import mods.eln.misc.Direction;
import mods.eln.registry.ElnRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Block entity of a voxel node. Server: everything goes through the VoxelNode. Client: the parts, from the publish
 * packet, for the shape and the renderer.
 */
public class VoxelNodeEntity extends mods.eln.node.six.SixNodeEntity {
    /** Model data: the parts, for the block model (client/render/VoxelModel, baked into the chunk mesh). */
    public static final net.neoforged.neoforge.model.data.ModelProperty<List<VoxelPart>> PARTS = new net.neoforged.neoforge.model.data.ModelProperty<>();

    @Override
    public net.neoforged.neoforge.model.data.ModelData getModelData() {
        var b = net.neoforged.neoforge.model.data.ModelData.builder().with(PARTS, clientParts).with(HOST, clientHost).with(LUGS, clientLugs);
        if (clientCarved != null && !clientCarved.isEmpty()) b.with(CARVED, hostBoxes());
        return b.build();
    }

    /**
     * Model data: the terminal plates beside the block (CableTerminals), the conductor height (px) per horizontal face
     * (index 3D value - 2; 0 = none). A floor cable ending at one draws a lug there, as six-node cables do (Baughn: the
     * steam turbine showed a bare cable end; the same code for every machine).
     */
    public static final net.neoforged.neoforge.model.data.ModelProperty<float[]> LUGS = new net.neoforged.neoforge.model.data.ModelProperty<>();

    /** Client: the terminal heights the mesh was built with; rechecked twice a second (a device's front can come later). */
    public volatile float[] clientLugs = new float[4];
    private float lugCheck;

    @Override
    public void clientRefresh(float deltaT) {
        super.clientRefresh(deltaT);
        lugCheck -= deltaT;
        if (lugCheck > 0) return;
        lugCheck = 0.5f;
        float[] k = lugHeights();
        if (java.util.Arrays.equals(k, clientLugs)) return;
        clientLugs = k;
        requestModelDataUpdate();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_IMMEDIATE);
    }

    /** The terminal heights beside the faces a floor cable here ends on (0 elsewhere). */
    float[] lugHeights() {
        float[] k = new float[4];
        if (level == null) return k;
        for (VoxelPart p : clientParts)
            if (p instanceof CablePart c && !c.isKnuckle() && c.face == 0)
                for (CablePart.Port port : c.cablePorts()) {
                    int f = port.face();
                    if (f < 2 || k[f - 2] > 0) continue;
                    var d = net.minecraft.core.Direction.from3DDataValue(f);
                    var be = level.getBlockEntity(worldPosition.relative(d));
                    k[f - 2] = mods.eln.cable.CableTerminals.heightAt(be, Direction.fromEnumFacing(d.getOpposite()));
                }
        return k;
    }

    /** Model data: what's left of a carved block (boxes), drawn in its textures instead of its model. */
    public static final net.neoforged.neoforge.model.data.ModelProperty<List<int[]>> CARVED = new net.neoforged.neoforge.model.data.ModelProperty<>();

    /** Model data: the imitated block (Mimic), drawn with the parts. */
    public static final net.neoforged.neoforge.model.data.ModelProperty<BlockState> HOST = new net.neoforged.neoforge.model.data.ModelProperty<>();

    /** Has the chisel taken anything from the imitated block? */
    public boolean isCarved() {
        if (level != null && !level.isClientSide()) return getNode() instanceof VoxelNode v && v.carved != null && !v.carved.isEmpty();
        return clientCarved != null && !clientCarved.isEmpty();
    }

    /** Client: the carved-away voxels as last published, or null. */
    public volatile java.util.BitSet clientCarved;

    /**
     * The block's shapes and what's left of the host, kept until the parts, host or carving change (Baughn: holding the
     * chisel lagged everyone nearby; every collision and outline query, from every entity each tick, rebuilt them box by
     * box from the carved voxels, slower with each carve).
     */
    public record Shapes(int stamp, BlockState host, int sideMask, int devices, List<int[]> hostBoxes, net.minecraft.world.phys.shapes.VoxelShape outline,
                         net.minecraft.world.phys.shapes.VoxelShape collision, net.minecraft.world.phys.shapes.VoxelShape carvedHost,
                         net.minecraft.world.phys.shapes.VoxelShape outlineCarved, net.minecraft.world.phys.shapes.VoxelShape collisionCarved) {
    }

    private volatile Shapes shapes;

    public Shapes shapes() {
        boolean server = level != null && !level.isClientSide();
        VoxelNode v = server && getNode() instanceof VoxelNode n ? n : null;
        int stamp = server ? (v == null ? -1 : v.stamp) : partsHash;
        BlockState h = host();
        int mask = getSideMask();
        int devices = deviceKey();
        Shapes c = shapes;
        if (c != null && c.stamp() == stamp && c.host() == h && c.sideMask() == mask && c.devices() == devices) return c;
        List<VoxelPart> ps = parts();
        List<int[]> hb = server ? (v == null ? List.of() : v.hostBoxes()) : clientHostBoxes();
        // (each Shapes.or optimises its result again: AdventurAgent measured 2-3 us per box per query when only the parts
        // were kept; so the whole outline and collision of a carved block are kept too)
        var outline = VoxelNodeBlock.outlineOf(ps, aimBoxes());
        var collision = VoxelNodeBlock.shapeOf(ps, 0);
        var carvedHost = VoxelNodeBlock.union(hb, 0);
        c = new Shapes(stamp, h, mask, devices, List.copyOf(hb), outline, collision, carvedHost,
            net.minecraft.world.phys.shapes.Shapes.or(outline, carvedHost), net.minecraft.world.phys.shapes.Shapes.or(collision, carvedHost));
        shapes = c;
        return c;
    }

    /** How far a pin's box is grown in the block's outline (voxels): the target for a cable kit's click (Baughn
     *  2026-11-18, #515: slightly larger than the pin is drawn). */
    public static final int PIN_AIM = 1;

    /** The devices' boxes as they are aimed at (the block's outline): every slot's boxes, each pin of a device off centre grown
     *  by PIN_AIM (not past the block). Server and client alike, so the kit's preview and its click agree. */
    public List<int[]> aimBoxes() {
        List<int[]> out = new ArrayList<>();
        for (int f = 0; f < mods.eln.node.six.SixNode.SLOTS; f++) {
            out.addAll(aimBoxes(f, slotBoxes(f)));
        }
        return out;
    }

    /** One slot's boxes as they are aimed at: the body as it is, then its pins, grown for a device off centre. */
    static List<int[]> aimBoxes(int slot, List<int[]> boxes) {
        if (slot < 6 || boxes.size() < 2) return boxes;
        List<int[]> out = new ArrayList<>(boxes);
        for (int i = 1; i < out.size(); i++) out.set(i, grown(out.get(i), PIN_AIM));
        return out;
    }

    static int[] grown(int[] b, int g) {
        return new int[]{Math.max(0, b[0] - g), Math.max(0, b[1] - g), Math.max(0, b[2] - g), Math.min(16, b[3] + g), Math.min(16, b[4] + g),
            Math.min(16, b[5] + g)};
    }

    /** Client: the kept face slots as last published (bit f). */
    public volatile int clientKept;
    /** Client: the devices as last published for the route view: {slot, id, face, front, ox, oy, oz, pins} each
     *  (VoxelNode.writeRouteSlots). */
    public volatile int[][] clientSlots = new int[0][];

    /**
     * Client: what the router sees of this block (router study G2), as the server's node has it (VoxelNode.fillUsed,
     * wireBoxes): used voxels from the parts, each face slot holding a device or kept (its plate, as the server uses, not
     * the device's footprint), the devices placed off centre (body and pins) and what is left of the imitated block; the
     * wires: every cable piece, every fitting's pin contact and every device pin's contact.
     */
    public RouteView.Voxels clientVoxels() {
        return clientVoxels(clientParts, clientKept, clientSlots, clientHostBoxes());
    }

    /** clientVoxels from the published data (a GameTest reads a node's publish into these: VoxelNode.writeRouteSlots). */
    static RouteView.Voxels clientVoxels(List<VoxelPart> parts, int kept, int[][] slots, List<int[]> hostBoxes) {
        java.util.BitSet used = new java.util.BitSet(4096);
        List<int[]> wires = new ArrayList<>();
        for (VoxelPart p : parts) {
            for (int[] b : p.taken()) VoxelNode.fill(used, b);
            if (p instanceof CablePart) wires.addAll(p.boxes());
            if (p instanceof SignalFitting f) {
                int[][] pin = f.pin();
                if (pin != null) wires.add(pin[2]);
            }
        }
        boolean[] faceHeld = new boolean[6];
        for (int[] s : slots) if (s[0] < 6) faceHeld[s[0]] = true;
        for (int f = 0; f < 6; f++)
            if (faceHeld[f] || (kept & 1 << f) != 0) {
                VoxelNode.fill(used, VoxelNode.plate(f));
            }
        for (int[] s : slots) {
            var d = mods.eln.Eln.sixNodeItem.getDescriptor(s[1]);
            Direction side = Direction.fromInt(s[2]);
            if (d == null || side == null) continue;
            mods.eln.misc.LRDU front = mods.eln.misc.LRDU.fromInt(s[3]);
            if (s[0] >= 6)
                for (int[] b : VoxelNode.deviceBoxes(d, side, front, s[4], s[5], s[6], s[7])) {
                    VoxelNode.fill(used, b);
                }
            for (mods.eln.misc.LRDU l : mods.eln.misc.LRDU.values())
                if ((s[7] & 1 << l.toInt()) != 0) wires.add(VoxelNode.pinGeometry(d, side, front, s[4], s[5], s[6], l)[2]);
        }
        for (int[] b : hostBoxes) VoxelNode.fill(used, b);
        return new RouteView.Voxels(used, List.of(), List.copyOf(hostBoxes), wires, List.copyOf(parts));
    }

    /**
     * Test hook (router study G2): the client's route view of the voxel block at pos against the server's. The node's
     * publish is read into a fresh entity, as a client reads it, and its clientVoxels compared with what the server's
     * route view takes (RouteView.voxelsOf): used voxels, host boxes, wire boxes; and its parts, by what each publishes (a
     * pipe's points, spec and whether it is burst: its joins are searched by them). Null if they agree, else what differs.
     */
    public static String clientViewCheckForTests(net.minecraft.server.level.ServerLevel level, BlockPos pos) throws IOException {
        if (!(level.getBlockEntity(pos) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode)) return "no voxel node at " + pos;
        VoxelNodeEntity c = asClientReads(level, pos);
        RouteView.Voxels cv = clientVoxels(c.clientParts, c.clientKept, c.clientSlots, hostBoxesOf(c.clientHost, c.clientCarved, level, pos));
        RouteView.Voxels sv = RouteView.voxelsOf(e);
        StringBuilder out = new StringBuilder();
        if (!cv.used().equals(sv.used())) {
            java.util.BitSet x = (java.util.BitSet) cv.used().clone();
            x.xor(sv.used());
            int i = x.nextSetBit(0);
            out.append("used differs at ").append(x.cardinality()).append(" voxels (first ").append(i >> 8).append(',').append(i >> 4 & 15).append(',')
                .append(i & 15).append(cv.used().get(i) ? " client only" : " server only").append("); ");
        }
        if (!java.util.Objects.equals(cv.bare(), sv.bare())) out.append("bare voxels differ; ");
        if (!java.util.Objects.equals(cv.ground(), sv.ground())) out.append("ground differs; ");
        if (!boxSet(cv.hostBoxes()).equals(boxSet(sv.hostBoxes()))) out.append("host boxes ").append(boxSet(cv.hostBoxes())).append(" vs ").append(boxSet(sv.hostBoxes())).append("; ");
        if (!boxSet(cv.wireBoxes()).equals(boxSet(sv.wireBoxes()))) out.append("wire boxes ").append(boxSet(cv.wireBoxes())).append(" vs ").append(boxSet(sv.wireBoxes())).append("; ");
        List<VoxelPart> sp = e.parts();
        if (sp.size() != c.clientParts.size()) out.append(c.clientParts.size()).append(" parts vs ").append(sp.size()).append("; ");
        else for (int i = 0; i < sp.size(); i++) {
            byte[] a = published(c.clientParts.get(i)), b = published(sp.get(i));
            if (!java.util.Arrays.equals(a, b)) out.append("part ").append(i).append(' ').append(java.util.Arrays.toString(a)).append(" vs ").append(java.util.Arrays.toString(b)).append("; ");
        }
        return out.isEmpty() ? null : out.toString();
    }

    private static byte[] published(VoxelPart p) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        p.serialize(new java.io.DataOutputStream(b));
        return b.toByteArray();
    }

    /** A fresh entity that has read the node's publish at pos as a client reads it (no level: nothing of the server's). */
    private static VoxelNodeEntity asClientReads(net.minecraft.server.level.ServerLevel level, BlockPos pos) throws IOException {
        var e = (VoxelNodeEntity) level.getBlockEntity(pos);
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        ((VoxelNode) e.getNode()).publishBeforeElements(new java.io.DataOutputStream(bytes));
        VoxelNodeEntity c = new VoxelNodeEntity(pos, e.getBlockState());
        c.readBeforeElements(new DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
        return c;
    }

    /**
     * Test hook (router study G2): the cable router's Space over the box of blocks [x0, x1] etc. read through a client's
     * route view (every voxel block's data from its publish, as a client reads it) against the server's snapshot, voxel
     * by voxel (SpaceCheck.compare). Null if they agree.
     */
    public static String clientSpaceCheckForTests(net.minecraft.server.level.ServerLevel level, int x0, int y0, int z0, int x1, int y1, int z1)
        throws IOException {
        return SpaceCheck.compare(CablePlacer.space(clientRouteViewForTests(level, x0 - 1, y0 - 1, z0 - 1, x1 + 1, y1 + 1, z1 + 1)),
            CablePlacer.space(RouteView.snapshot(level, x0 - 1, y0 - 1, z0 - 1, x1 + 1, y1 + 1, z1 + 1)), x0, y0, z0, x1, y1, z1);
    }

    /** Test hook: the box of blocks [x0, x1] etc. as a client's route view has it: every voxel block's data from its
     *  publish, as a client reads it. */
    public static RouteView clientRouteViewForTests(net.minecraft.server.level.ServerLevel level, int x0, int y0, int z0, int x1, int y1, int z1)
        throws IOException {
        RouteView snap = RouteView.snapshot(level, x0, y0, z0, x1, y1, z1);
        java.util.Map<BlockPos, RouteView.Voxels> voxels = new java.util.HashMap<>();
        java.util.Map<BlockPos, List<VoxelPart>> parts = new java.util.HashMap<>();
        for (BlockPos p : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1))
            if (level.getBlockEntity(p) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode) {
                VoxelNodeEntity c = asClientReads(level, p);
                voxels.put(p.immutable(), clientVoxels(c.clientParts, c.clientKept, c.clientSlots, hostBoxesOf(c.clientHost, c.clientCarved, level, p)));
                parts.put(p.immutable(), c.clientParts);
            }
        return new RouteView() {
            public boolean loaded(BlockPos p) {
                return snap.loaded(p);
            }

            public BlockState state(BlockPos p) {
                return snap.state(p);
            }

            public RouteView.Voxels voxels(BlockPos p) {
                return voxels.get(p);
            }

            public net.minecraft.world.level.BlockGetter shapes() {
                return snap.shapes();
            }

            public List<VoxelPart> parts(BlockPos p) {
                return parts.getOrDefault(p, List.of());
            }
        };
    }

    private static java.util.Set<String> boxSet(List<int[]> boxes) {
        java.util.Set<String> s = new java.util.TreeSet<>();
        for (int[] b : boxes) s.add(java.util.Arrays.toString(b));
        return s;
    }

    /** Is there a device in the slot (server: the node's; client: as last published)? */
    public boolean hasElementAt(int slot) {
        if (level != null && !level.isClientSide()) return getNode() instanceof VoxelNode v && v.sideElementList[slot] != null;
        for (int[] s : clientSlots) if (s[0] == slot) return true;
        return false;
    }

    /** The boxes of the device in a slot (none if empty). */
    public List<int[]> slotBoxes(int f) {
        boolean server = level != null && !level.isClientSide();
        if (server) return getNode() instanceof VoxelNode v && v.sideElementList[f] != null ? v.elementBoxes(f) : List.of();
        if (elementRenderIdList[f] == 0) return List.of();
        var d = mods.eln.Eln.sixNodeItem.getDescriptor(elementRenderIdList[f]);
        var er = elementRenderList[f];
        if (f < 6) return List.of(d == null ? VoxelNode.plate(f) : d.footprintBox(f));
        if (d == null || er == null) return List.of();
        return VoxelNode.deviceBoxes(d, er.side, er.front, er.ox, er.oy, er.oz, er.pinMask);
    }

    /** What the pick sees here (VoxelPick.Scene): server from the node, client from the last publish. */
    public VoxelPick.Scene scene() {
        if (level != null && !level.isClientSide()) return getNode() instanceof VoxelNode v ? v.scene() : VoxelPick.Scene.of(List.of());
        int slots = mods.eln.node.six.SixNode.SLOTS;
        List<List<int[]>> devices = new ArrayList<>(slots), sensors = new ArrayList<>(slots);
        for (int f = 0; f < slots; f++) {
            List<int[]> bs = slotBoxes(f);
            devices.add(bs);
            var er = elementRenderList[f];
            sensors.add(!bs.isEmpty() && er != null
                && mods.eln.Eln.sixNodeItem.getDescriptor(elementRenderIdList[f]) instanceof mods.eln.sixnode.pipetransmitter.PipeTransmitterDescriptor
                ? mods.eln.sixnode.pipetransmitter.PipeTransmitterDescriptor.aimBoxes(er.side, er.ox, er.oy, er.oz, bs.get(0)) : List.of());
        }
        return new VoxelPick.Scene(clientParts, devices, sensors, hostBoxes());
    }

    /**
     * What a crosshair is on, its ray traced from eye and stopped at hit (in the world): the one call for the outline,
     * Jade's tooltip, breaking and middle-click, so they name the same thing (Baughn 2026-11-28). eye: as it was when
     * the ray was traced (VoxelPick.pick).
     */
    public VoxelNode.Aimed aimed(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit) {
        return VoxelPick.pick(scene(), worldPosition, eye, hit);
    }

    /** Does the ray from eye that stopped at hit enter anything here, or only brush the outline (SightLine)? */
    VoxelPick.Touch touch(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit) {
        return VoxelPick.touch(scene(), worldPosition, eye, hit);
    }

    /** Does the line from eye to to meet the block imitated here (SightLine)? */
    boolean hostBetween(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 to) {
        return host() != null && VoxelPick.hostBetween(scene(), worldPosition, eye, to);
    }

    /** Is the block at far behind this one on the ray from eye that stopped here at hit, and nothing here entered: could
     *  the crosshair on this ray be on far (Jade's ray, and the game's hit)? */
    public boolean seenPast(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit, BlockPos far) {
        if (level == null || touch(eye, hit) != VoxelPick.Touch.BRUSHED) return false;
        var to = eye.add(hit.subtract(eye).normalize().scale(Math.sqrt(far.distToCenterSqr(eye)) + 1));
        var h = level.getBlockState(far).getShape(level, far).clip(eye, to, far);
        return h != null && eye.distanceToSqr(h.getLocation()) > eye.distanceToSqr(hit);
    }

    /** The boxes outlined for what is aimed at: a part's, fattened as the block's outline is; a device's own. None: null. */
    public List<int[]> outline(VoxelNode.Aimed a) {
        if (a.element() >= 0) return slotBoxes(a.element());
        List<VoxelPart> ps = parts();
        if (a.part() < 0 || a.part() >= ps.size()) return null;
        List<int[]> out = new ArrayList<>();
        for (int[] b : ps.get(a.part()).boxes()) out.add(grown(b, 2));
        return out;
    }

    /** Client: what the devices' boxes depend on (ids and, past the faces, place), for the shape cache. */
    private int deviceKey() {
        int h = java.util.Arrays.hashCode(elementRenderIdList);
        for (int i = 6; i < elementRenderList.length; i++) {
            var er = elementRenderList[i];
            if (er != null) h = (h * 31 + er.side.getInt() * 4096 + (er.ox & 15) * 256 + (er.oy & 15) * 16 + (er.oz & 15)) * 31
                + (er.front == null ? 0 : er.front.toInt() + 1) * 16 + er.pinMask;   // (a turned or reconnected device: its body and pins move)
        }
        return h;
    }

    /** What's left of the imitated block, as boxes: server from the node, client from the last publish. */
    public List<int[]> hostBoxes() {
        return shapes().hostBoxes();
    }

    private List<int[]> clientHostBoxes() {
        return hostBoxesOf(clientHost, clientCarved, level, worldPosition);
    }

    static List<int[]> hostBoxesOf(BlockState h, java.util.BitSet c, net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        if (h == null || level == null) return List.of();
        List<int[]> boxes = Mimic.boxes(h, level, pos);
        if (c == null || c.isEmpty()) return boxes;
        java.util.BitSet s = Mimic.voxels(boxes);
        s.andNot(c);
        return Mimic.boxes(s);
    }

    /** Client: the imitated block as last published, or null. */
    public volatile BlockState clientHost;

    /** The imitated block: server from the node, client from the last publish. */
    public BlockState host() {
        if (level != null && !level.isClientSide()) return getNode() instanceof VoxelNode v ? v.host : null;
        return clientHost;
    }

    /** Client: the glow faces of shaped pieces by part index (VoxelGeometry.shapeGlow), for the parts with hash
     *  glowFacesHash: a glow step changes far more often than the parts. */
    private final java.util.Map<Integer, java.util.Optional<List<double[]>>> glowFaces = new java.util.HashMap<>();
    private int glowFacesHash;

    /** Client: the glow polygons of hot thermal cables (Incandescence.drawCableGlow). */
    public volatile List<float[]> clientGlow = List.of();

    /** Client: when a cable here was last seen to burn (game time), or MIN_VALUE. */
    public volatile long clientBurnt = Long.MIN_VALUE;

    /** Client: the parts as last published. */
    public volatile List<VoxelPart> clientParts = List.of();

    public VoxelNodeEntity(BlockPos pos, BlockState state) {
        super(ElnRegistry.VOXEL_NODE_ENTITY.get(), pos, state);
    }

    @Override
    public String getNodeUuid() {
        return VoxelNode.UUID;
    }

    /** The parts: server from the node, client from the last publish. */
    public List<VoxelPart> parts() {
        if (level != null && !level.isClientSide()) return getNode() instanceof VoxelNode v ? v.parts : List.of();
        return clientParts;
    }

    @Override
    public void serverPublishUnserialize(DataInputStream stream) {
        super.serverPublishUnserialize(stream);
        // re-mesh the chunk section if the parts changed (elements publish often: meters, lamps)
        if (!partsChanged) return;
        partsChanged = false;
        requestModelDataUpdate();
        if (level != null && level.isClientSide())
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_IMMEDIATE);
    }

    @Override
    protected void readBeforeElements(DataInputStream stream) throws IOException {
        {
            int hostId = stream.readInt();
            byte[] cv = new byte[stream.readShort()];
            stream.readFully(cv);
            clientCarved = cv.length == 0 ? null : java.util.BitSet.valueOf(cv);
            int n = stream.readShort();
            int hash = n * 7919 + hostId + 31 * java.util.Arrays.hashCode(cv);
            clientHost = hostId == 0 ? null : net.minecraft.world.level.block.Block.stateById(hostId);
            List<VoxelPart> ps = new ArrayList<>(n);
            VoxelPart[] read = new VoxelPart[n];
            for (int i = 0; i < n; i++) {
                String kind = stream.readUTF();
                byte[] b = new byte[stream.readShort()];
                stream.readFully(b);
                hash = hash * 31 + kind.hashCode() * 17 + java.util.Arrays.hashCode(b);
                VoxelPart p = VoxelPart.deserialize(kind, new DataInputStream(new java.io.ByteArrayInputStream(b)));
                read[i] = p;
                if (p != null) ps.add(p);
            }
            // the thermal cables' glow: a step per part (VoxelNode.publishBeforeElements), drawn by SixNodeRender
            byte[] steps = new byte[n];
            stream.readFully(steps);
            List<float[]> glow = new ArrayList<>(), shaped = new ArrayList<>();
            if (hash != glowFacesHash) {   // (a shaped piece's glow faces depend on the parts only: kept while they stay)
                glowFacesHash = hash;
                glowFaces.clear();
            }
            for (int i = 0; i < n; i++) {
                int st = steps[i] & 255;
                if (st == 0 || read[i] == null) continue;
                float c = (float) mods.eln.misc.Incandescence.stepCelsius(st);
                List<double[]> faces = null;
                if (read[i] instanceof CablePart cp) {
                    int at = i;
                    faces = glowFaces.computeIfAbsent(at, k -> java.util.Optional.ofNullable(VoxelGeometry.shapeGlow(cp, ps))).orElse(null);
                }
                if (faces != null)   // (drawn from its shape: it glows along it)
                    for (double[] q : faces) {
                        float[] f = new float[q.length + 1];
                        f[0] = c;
                        for (int k = 0; k < q.length; k++) f[k + 1] = (float) q[k];
                        shaped.add(f);
                    }
                else for (int[] b : read[i].boxes()) glow.add(new float[]{c, b[0], b[1], b[2], b[3], b[4], b[5]});
            }
            if (!glow.isEmpty()) shaped.addAll(mods.eln.misc.Incandescence.stripPolygons(mods.eln.misc.Incandescence.cableSurface(glow)));
            clientGlow = shaped.isEmpty() ? List.of() : List.copyOf(shaped);
            clientKept = stream.readUnsignedByte();
            int[][] slots = new int[stream.readUnsignedByte()][];
            for (int k = 0; k < slots.length; k++)
                slots[k] = new int[]{stream.readUnsignedByte(), stream.readShort(), stream.readByte(), stream.readByte(), stream.readByte(),
                    stream.readByte(), stream.readByte(), stream.readByte()};
            clientSlots = slots;
            // (a cable that burnt while we watched smoulders for a while: VoxelNodeBlock.animateTick)
            int burntNow = 0, burntBefore = 0;
            for (VoxelPart p : ps) if (p instanceof CablePart c && c.burnt != null) burntNow++;
            for (VoxelPart p : clientParts) if (p instanceof CablePart c && c.burnt != null) burntBefore++;
            if (burntNow > burntBefore && !clientParts.isEmpty() && level != null) clientBurnt = level.getGameTime();
            if (hash != partsHash || clientParts.size() != ps.size()) {
                partsHash = hash;
                partsChanged = true;
                clientParts = List.copyOf(ps);
            }
            readReadings(stream, read);
        }
    }

    /**
     * The fluid bus sensors' readings (VoxelNode.publishReadings), onto the parts kept: by part index, the read parts
     * counted to the kept list's place (an unknown kind is left out of both).
     */
    void readReadings(DataInputStream stream, VoxelPart[] read) throws IOException {
        int n = stream.readShort();
        for (int k = 0; k < n; k++) {
            int i = stream.readShort();
            float[] v = new float[PipeSensorPart.ROWS];
            for (int j = 0; j < v.length; j++) v[j] = stream.readFloat();
            if (i < 0 || i >= read.length || read[i] == null) continue;
            int at = 0;
            for (int q = 0; q < i; q++) if (read[q] != null) at++;
            if (at < clientParts.size() && clientParts.get(at) instanceof PipeSensorPart s)
                for (int j = 0; j < s.rows.length && j < v.length; j++) s.rows[j].value = v[j];
        }
    }

    /** An element's stub toward a voxel cable here (CableRender asks): the cable at EA's (side, edge) slot. */
    @Override
    public mods.eln.cable.CableRenderDescriptor getCableRender(Direction side, mods.eln.misc.LRDU lrdu) {
        var r = super.getCableRender(side, lrdu);
        if (r != null) return r;
        CablePart c = cableAt(side, lrdu);
        if (c == null) return null;
        return CablePart.TIERS[c.tier].render();
    }

    private CablePart cableAt(Direction side, mods.eln.misc.LRDU lrdu) {
        int f = side.toEnumFacing().get3DDataValue(), a = side.applyLRDU(lrdu).toEnumFacing().get3DDataValue();
        for (VoxelPart p : parts())
            if (p instanceof CablePart c && !c.isKnuckle() && c.face == a)
                for (CablePart.Port port : c.cablePorts()) if (port.face() == f) return c;
        return null;
    }

    private int partsHash;
    private boolean partsChanged;
}
