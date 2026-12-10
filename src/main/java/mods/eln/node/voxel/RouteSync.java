package mods.eln.node.voxel;

import mods.eln.Eln;
import mods.eln.network.ElnNet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Routing on the client, the server deciding (router study G3). The server tells the client the player's route plan
 * after every change (packetRoutePlan: its id, kind, tier, spec, start and waypoints) and, for every aim, the end it
 * resolves there (packetRouteAim: the aimed cell, the end, its join, whether a click there finishes, a machine's port,
 * or why there is no end); the client resolves plain surfaces and branches itself until that answer comes
 * (CablePlacer.localEnd), which then replaces its own. A click sends the plan's id and the route the client found
 * (packetRouteClick, before the click itself: the server takes them in order); RoutePlacer.use replays it by the
 * router's rule (Spec.validate, G1) and lays it, or refuses with the reason. No route (pipes, tracks, a client that
 * found none, a stale plan): the server routes as before.
 */
public final class RouteSync {
    private RouteSync() {
    }

    /** The furthest a route's first point may be from the origin, world voxels (well past the world's border). */
    static final long MAX_COORD = 1L << 40;

    /** The most route steps a click may carry (CablePlacer.MAX_ROUTE_STEPS; more is refused unread). */
    static final int MAX_STEPS = CablePlacer.MAX_ROUTE_STEPS;

    /** The kinds on the wire. */
    static int kindId(RoutePlacer.Spec<?> k) {
        return k == CablePlacer.ROUTE ? 0 : k == PipePlacer.ROUTE ? 1 : 2;
    }

    static RoutePlacer.Spec<?> kindOf(int id) {
        return id == 0 ? CablePlacer.ROUTE : id == 1 ? PipePlacer.ROUTE : TrackPlacer.ROUTE;
    }

    // ---- ends ----

    static void writeEnd(DataOutputStream out, CableRouter.End e) throws IOException {
        out.writeLong(e.x());
        out.writeLong(e.y());
        out.writeLong(e.z());
        out.writeByte(e.attach());
        out.writeByte(e.dir());
        out.writeBoolean(e.pin());
        out.writeBoolean(e.fit() != null);
        if (e.fit() != null) {
            out.writeLong(e.fit().block());
            out.writeInt(e.fit().part());
            out.writeByte(e.fit().way());
        }
    }

    static CableRouter.End readEnd(DataInputStream in) throws IOException {
        long x = in.readLong(), y = in.readLong(), z = in.readLong();
        int attach = in.readByte(), dir = in.readByte();
        boolean pin = in.readBoolean();
        CableRouter.Fit fit = in.readBoolean() ? new CableRouter.Fit(in.readLong(), in.readInt(), in.readByte()) : null;
        return new CableRouter.End(x, y, z, attach, dir, pin, fit);
    }

    static void writePoint(DataOutputStream out, long[] p) throws IOException {
        out.writeBoolean(p != null);
        if (p != null) for (int k = 0; k < 3; k++) out.writeLong(p[k]);
    }

    static long[] readPoint(DataInputStream in) throws IOException {
        return in.readBoolean() ? new long[]{in.readLong(), in.readLong(), in.readLong()} : null;
    }

    // ---- the plan (S -> C) ----

    /** The plan as the client holds it (id 0: none). */
    /** clientPreview: the server leaves cable routes' preview to the client (KitPreview.CLIENT_PREVIEW, the server's
     *  setting: one side decides). */
    public record PlanState(int id, int revision, int kind, int tier, KitSpec spec, CableRouter.End start, long[] startJoin, List<CableRouter.End> waypoints,
                            boolean clientPreview) {
        public static final PlanState NONE = new PlanState(0, 0, 0, 0, null, null, null, List.of(), false);

        public boolean active() {
            return id != 0;
        }
    }

    static PlanState stateOf(RoutePlacer.Plan p) {
        return p == null ? PlanState.NONE : new PlanState(p.id, p.revision(), kindId(p.kind), p.tier, p.spec, p.start, p.startJoin, List.copyOf(p.waypoints),
            KitPreview.CLIENT_PREVIEW);
    }

    static byte[] planBytes(PlanState s) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(Eln.packetRoutePlan);
            out.writeInt(s.id());
            if (s.active()) {
                out.writeInt(s.revision());
                out.writeByte(s.kind());
                out.writeInt(s.tier());
                writeSpec(out, s.spec());
                writeEnd(out, s.start());
                writePoint(out, s.startJoin());
                out.writeShort(s.waypoints().size());
                for (CableRouter.End w : s.waypoints()) writeEnd(out, w);
                out.writeBoolean(s.clientPreview());
            }
        } catch (IOException ignored) {
        }
        return bos.toByteArray();
    }

    /** A plan's kit spec on the wire: 0 none, 1 a cable's (mm2, colour), 2 a pipe's (size, alloy, light). */
    static void writeSpec(DataOutputStream out, KitSpec spec) throws IOException {
        switch (spec) {
            case null -> out.writeByte(0);
            case CableSpec c -> {
                out.writeByte(1);
                out.writeInt(c.mm2());
                out.writeInt(c.colour());
            }
            case PipeSpec p -> {
                out.writeByte(2);
                out.writeDouble(p.size());
                out.writeBoolean(p.alloy());
                out.writeBoolean(p.light());
            }
        }
    }

    static KitSpec readSpec(DataInputStream in) throws IOException {
        return switch (in.readByte()) {
            case 1 -> new CableSpec(in.readInt(), in.readInt());
            case 2 -> new PipeSpec(PipeSpec.saneSize(in.readDouble()), in.readBoolean(), in.readBoolean());
            default -> null;
        };
    }

    /** packetRoutePlan's body (after its type byte). */
    public static PlanState readPlan(DataInputStream in) throws IOException {
        int id = in.readInt();
        if (id == 0) return PlanState.NONE;
        int revision = in.readInt(), kind = in.readByte(), tier = in.readInt();
        KitSpec spec = readSpec(in);
        CableRouter.End start = readEnd(in);
        long[] sj = readPoint(in);
        int n = in.readShort();
        List<CableRouter.End> wps = new ArrayList<>(n);
        for (int i = 0; i < n; i++) wps.add(readEnd(in));
        return new PlanState(id, revision, kind, tier, spec, start, sj, List.copyOf(wps), in.readBoolean());
    }

    /** Per player: the plan last sent (its id and waypoints). */
    private static final Map<UUID, PlanState> SENT = new java.util.concurrent.ConcurrentHashMap<>();

    /** Send the player's plan if it changed since the last sent (every tick, and after each click: RoutePlacer.use). */
    static void syncPlan(ServerPlayer p) {
        PlanState now = stateOf(RoutePlacer.plan(p.getUUID()));
        PlanState was = SENT.get(p.getUUID());
        // (the first state goes whatever it is, none included: a client that reconnected mid-route drops its old plan)
        if (was != null && was.id() == now.id() && was.revision() == now.revision() && was.tier() == now.tier()
            && java.util.Objects.equals(was.spec(), now.spec()) && was.clientPreview() == now.clientPreview()) return;
        SENT.put(p.getUUID(), now);
        send(p, planBytes(now));
    }

    // ---- the aim (S -> C) ----

    /**
     * The server's end for an aim: the cell aimed at (block, face, the hit in eighths of a block), the plan it was
     * resolved for (0: none, a start), and the click there (RoutePlacer.Click: its end or why none).
     */
    public record Aim(BlockPos pos, int face, int cx, int cy, int cz, int plan, CableRouter.End at, long[] join, boolean finish, boolean port, String refusal) {
        /** Is this the answer for that aim (the same cell)? */
        public boolean of(BlockPos p, int f, net.minecraft.world.phys.Vec3 hit) {
            return pos.equals(p) && face == f && cx == cell(hit.x) && cy == cell(hit.y) && cz == cell(hit.z);
        }
    }

    /** The cell of a hit coordinate (blocks): eighths of a block, rounded as a surface end's lattice point is
     *  (CablePlacer.surface, snap: 2 voxels; one snapping for the click's hit and the aim's), so every hit in one cell
     *  resolves to the same surface end. */
    static int cell(double v) {
        return (int) (CablePlacer.snapHit(v) / CableRouter.LATTICE);
    }

    static byte[] aimBytes(Aim a) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(Eln.packetRouteAim);
            out.writeInt(a.pos().getX());
            out.writeInt(a.pos().getY());
            out.writeInt(a.pos().getZ());
            out.writeByte(a.face());
            out.writeInt(a.cx());
            out.writeInt(a.cy());
            out.writeInt(a.cz());
            out.writeInt(a.plan());
            out.writeBoolean(a.at() != null);
            if (a.at() != null) writeEnd(out, a.at());
            writePoint(out, a.join());
            out.writeBoolean(a.finish());
            out.writeBoolean(a.port());
            String r = a.refusal() == null ? "" : a.refusal();
            out.writeUTF(r.length() > 300 ? r.substring(0, 300) : r);
        } catch (IOException ignored) {
        }
        return bos.toByteArray();
    }

    /** packetRouteAim's body (after its type byte). */
    public static Aim readAim(DataInputStream in) throws IOException {
        BlockPos pos = new BlockPos(in.readInt(), in.readInt(), in.readInt());
        int face = in.readByte(), cx = in.readInt(), cy = in.readInt(), cz = in.readInt(), plan = in.readInt();
        CableRouter.End at = in.readBoolean() ? readEnd(in) : null;
        long[] join = readPoint(in);
        boolean finish = in.readBoolean(), port = in.readBoolean();
        String r = in.readUTF();
        return new Aim(pos, face, cx, cy, cz, plan, at, join, finish, port, r.isEmpty() ? null : r);
    }

    /** Tell the player the end its aim resolves to (KitPreview.tick, on every new aim). */
    static void sendAim(ServerPlayer p, BlockPos pos, net.minecraft.core.Direction face, net.minecraft.world.phys.Vec3 hit, RoutePlacer.Plan plan,
                        RoutePlacer.Click c) {
        send(p, aimBytes(new Aim(pos.immutable(), face.get3DDataValue(), cell(hit.x), cell(hit.y), cell(hit.z), plan == null ? 0 : plan.id, c.at(), c.join(),
            c.finish(), c.at() != null && c.port(), c.refusal())));   // (a refused port: a refusal like any to the client)
    }

    // ---- the click (C -> S) ----

    /** A route a client found for its plan's next click: the plan's id and revision then, the path's bytes. */
    /** ... or (path null) the refusal the client's preview showed for the end at: the click is refused so, not routed by
     *  the server into something the player never saw. */
    record Pending(int plan, int revision, byte[] path, long tick, CableRouter.End at, String refusal) {}

    /** The packetRouteClick bytes for a click the client's preview refused at the end at, saying why. */
    public static byte[] refusalBytes(int plan, int revision, CableRouter.End at, String why) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(Eln.packetRouteClick);
            out.writeInt(plan);
            out.writeInt(revision);
            out.writeByte(-1);
            writeEnd(out, at);
            out.writeUTF(why.length() > 300 ? why.substring(0, 300) : why);
        } catch (IOException ignored) {
        }
        return bos.toByteArray();
    }

    private static final Map<UUID, Pending> PENDING = new java.util.concurrent.ConcurrentHashMap<>();

    /** A pending route is for the click that follows it at once; older than this, it is dropped. */
    static final long PENDING_TICKS = 10;

    /** The packetRouteClick bytes for a route the client found (its path written by the kind: Spec.writePath). */
    public static <P> byte[] clickBytes(RoutePlacer.Spec<P> k, int plan, int revision, P path) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(Eln.packetRouteClick);
            out.writeInt(plan);
            out.writeInt(revision);
            out.writeByte(kindId(k));
            ByteArrayOutputStream pb = new ByteArrayOutputStream();
            k.writePath(path, new DataOutputStream(pb));
            out.writeInt(pb.size());
            pb.writeTo(out);
        } catch (IOException ignored) {
        }
        return bos.toByteArray();
    }

    /** The cable kind's packetRouteClick bytes (the client's preview). */
    public static byte[] cableClickBytes(int plan, int revision, List<CableRouter.Step> path) {
        return clickBytes(CablePlacer.ROUTE, plan, revision, path);
    }

    /** packetRouteClick from p's client (its body after the type byte): kept for p's next click. */
    public static void receiveClick(ServerPlayer p, DataInputStream in) throws IOException {
        int plan = in.readInt(), rev = in.readInt(), kind = in.readByte();
        RoutePlacer.Plan mine = RoutePlacer.plan(p.getUUID());
        if (kind == -1) {   // (the preview's refusal)
            CableRouter.End at = readEnd(in);
            String why = in.readUTF();
            if (why.length() > 300) why = why.substring(0, 300);   // (a client's words: as long as a note may be)
            if (mine == null || mine.id != plan || why.isEmpty()) PENDING.remove(p.getUUID());
            else PENDING.put(p.getUUID(), new Pending(plan, rev, null, p.level().getGameTime(), at, why));
            return;
        }
        int n = in.readInt();
        if (n < 0 || n > 16 * MAX_STEPS + 64 || mine == null || mine.id != plan || kindId(mine.kind) != kind) {
            PENDING.remove(p.getUUID());
            DROPPED.put(p.getUUID(), "dropped on arrival: " + (mine == null ? "no plan" : mine.id != plan ? "plan " + plan + ", now " + mine.id
                : kindId(mine.kind) != kind ? "another kind" : n + " bytes"));
            return;
        }
        byte[] b = new byte[n];
        in.readFully(b);
        PENDING.put(p.getUUID(), new Pending(plan, rev, b, p.level().getGameTime(), null, null));
    }

    /**
     * The route p's client sent for this click of plan, read by the kind (taken: it serves one click), or null: none,
     * another plan or another revision of its waypoints than now (the client's plan was stale: an undo, a waypoint), too old, unreadable.
     */
    static <P> P take(RoutePlacer.Spec<P> k, ServerPlayer p, RoutePlacer.Plan plan, long now) {
        return read(k, takePending(p, plan, now));
    }

    /** What p's client sent for this click of plan (taken), or null: none, stale, too old. */
    static Pending takePending(ServerPlayer p, RoutePlacer.Plan plan, long now) {
        Pending pd = PENDING.remove(p.getUUID());
        String why = pd == null ? DROPPED.remove(p.getUUID()) : plan == null ? "no plan" : pd.plan() != plan.id ? "plan " + pd.plan() + ", now " + plan.id
            : pd.revision() != plan.revision() ? "revision " + pd.revision() + ", now " + plan.revision()
            : now - pd.tick() > PENDING_TICKS ? (now - pd.tick()) + " ticks old" : null;
        if (pd == null && why == null) why = "none";
        DROPPED.remove(p.getUUID());
        if (why != null) {
            LAST_DROP.put(p.getUUID(), why);
            return null;
        }
        LAST_DROP.remove(p.getUUID());
        return pd;
    }

    /** Why a client's route was not taken for p's last click, for the route debug kit (DROPPED: at its arrival). */
    static final Map<UUID, String> LAST_DROP = new java.util.concurrent.ConcurrentHashMap<>(), DROPPED = new java.util.concurrent.ConcurrentHashMap<>();

    /** A pending route's path, read by the kind; null: none (a refusal), unreadable. */
    static <P> P read(RoutePlacer.Spec<P> k, Pending pd) {
        if (pd == null || pd.path() == null) return null;
        try {
            return k.readPath(new DataInputStream(new java.io.ByteArrayInputStream(pd.path())));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static void forget(UUID player) {
        PENDING.remove(player);
        SENT.remove(player);
        LAST_DROP.remove(player);
        DROPPED.remove(player);
    }

    // ---- cable steps on the wire ----

    /** A cable route's steps, compact: the count, the first point whole, then each step's move from the one before
     *  (zigzag varints) and its face (+1: -1 for none) and outer flag in a byte. */
    static void writeSteps(List<CableRouter.Step> steps, DataOutputStream out) throws IOException {
        out.writeShort(steps.size());
        long px = 0, py = 0, pz = 0;
        for (int i = 0; i < steps.size(); i++) {
            CableRouter.Step s = steps.get(i);
            if (i == 0) {
                out.writeLong(s.x());
                out.writeLong(s.y());
                out.writeLong(s.z());
            } else {
                varint(out, s.x() - px);
                varint(out, s.y() - py);
                varint(out, s.z() - pz);
            }
            out.writeByte((s.attach() + 1) & 7 | (s.outer() ? 8 : 0));
            px = s.x();
            py = s.y();
            pz = s.z();
        }
    }

    static List<CableRouter.Step> readSteps(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        if (n > MAX_STEPS) throw new IOException("route too long: " + n + " steps");
        List<CableRouter.Step> out = new ArrayList<>(n);
        long px = 0, py = 0, pz = 0;
        int lastAttach = -1;
        for (int i = 0; i < n; i++) {
            long dx = 0, dy = 0, dz = 0;
            if (i == 0) {
                px = in.readLong();
                py = in.readLong();
                pz = in.readLong();
                if (Math.abs(px) > MAX_COORD || Math.abs(py) > MAX_COORD || Math.abs(pz) > MAX_COORD) throw new IOException("a step out of the world");
            } else {
                dx = unvarint(in);
                dy = unvarint(in);
                dz = unvarint(in);
                // (a move along one axis at a time, no longer than a full kit: no sum can overflow)
                if (Math.abs(dx) > KitItem.MAX || Math.abs(dy) > KitItem.MAX || Math.abs(dz) > KitItem.MAX) throw new IOException("a step too long");
                if ((dx != 0 ? 1 : 0) + (dy != 0 ? 1 : 0) + (dz != 0 ? 1 : 0) > 1) throw new IOException("a step along two axes");
                px += dx;
                py += dy;
                pz += dz;
            }
            int b = in.readUnsignedByte();
            int attach = (b & 7) - 1;
            boolean outer = (b & 8) != 0, moved = dx != 0 || dy != 0 || dz != 0;
            if (b > 15 || attach < 0 || attach > 5) throw new IOException("bad step byte " + b);
            if (outer && moved) throw new IOException("an outer corner on a run");
            if (i > 0 && !moved && attach == lastAttach) throw new IOException("a repeated step");
            lastAttach = attach;
            out.add(new CableRouter.Step(px, py, pz, attach, outer));
        }
        return out;
    }

    private static void varint(DataOutputStream out, long v) throws IOException {
        long z = (v << 1) ^ (v >> 63);
        while ((z & ~0x7FL) != 0) {
            out.writeByte((int) (z & 0x7F) | 0x80);
            z >>>= 7;
        }
        out.writeByte((int) z);
    }

    private static long unvarint(DataInputStream in) throws IOException {
        long z = 0;
        for (int s = 0; s < 64; s += 7) {
            int b = in.readUnsignedByte();
            z |= (long) (b & 0x7F) << s;
            if ((b & 0x80) == 0) return (z >>> 1) ^ -(z & 1);
        }
        throw new IOException("bad varint");
    }

    private static void send(ServerPlayer p, byte[] bytes) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(bytes.length);
        bos.writeBytes(bytes);
        ElnNet.sendToPlayer(p, bos);
    }

    /** Round trips for the GameTests: a plan, an aim and steps through their bytes. */
    public static String roundTripForTests(List<CableRouter.Step> steps, CableRouter.End end, long[] join) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        writeSteps(steps, new DataOutputStream(bos));
        List<CableRouter.Step> back = readSteps(new DataInputStream(new java.io.ByteArrayInputStream(bos.toByteArray())));
        if (!back.equals(steps)) return "steps " + steps + " came back " + back;
        PlanState s = new PlanState(7, 5, 0, 3, new CableSpec(4, 2), end, join, List.of(end, end), true);
        byte[] pb = planBytes(s);
        PlanState sb = readPlan(new DataInputStream(new java.io.ByteArrayInputStream(pb, 1, pb.length - 1)));
        if (sb.id() != 7 || sb.revision() != 5 || !sb.clientPreview() || sb.tier() != 3 || !s.spec().equals(sb.spec()) || !end.equals(sb.start()) || !java.util.Arrays.equals(join, sb.startJoin())
            || !sb.waypoints().equals(s.waypoints())) return "plan " + s + " came back " + sb;
        // (each kind of spec on the wire: none, a cable's, a pipe's of a size the bender makes)
        for (KitSpec ks : new KitSpec[]{null, new CableSpec(4, 2), new PipeSpec(1.25, true, true)}) {
            byte[] qb = planBytes(new PlanState(7, 5, 1, 0, ks, end, join, List.of(), false));
            KitSpec back2 = readPlan(new DataInputStream(new java.io.ByteArrayInputStream(qb, 1, qb.length - 1))).spec();
            if (!java.util.Objects.equals(ks, back2)) return "spec " + ks + " came back " + back2;
        }
        Aim a = new Aim(new BlockPos(1, -2, 3), 4, 9, -17, 30, 7, end, join, true, false, "why");
        byte[] ab = aimBytes(a);
        Aim aa = readAim(new DataInputStream(new java.io.ByteArrayInputStream(ab, 1, ab.length - 1)));
        if (!aa.pos().equals(a.pos()) || aa.face() != 4 || aa.cx() != 9 || aa.cy() != -17 || aa.cz() != 30 || aa.plan() != 7 || !end.equals(aa.at())
            || !java.util.Arrays.equals(join, aa.join()) || !aa.finish() || aa.port() || !"why".equals(aa.refusal())) return "aim " + a + " came back " + aa;
        return "ok: " + bos.size() + " bytes for " + steps.size() + " steps";
    }

    /** As if p's client sent this route for its next click: for its plan now (planDelta 0), or another (GameTests). */
    public static void sendClickForTests(ServerPlayer p, List<CableRouter.Step> path, int planDelta) throws IOException {
        RoutePlacer.Plan plan = RoutePlacer.plan(p.getUUID());
        byte[] b = cableClickBytes(plan == null ? 0 : plan.id + planDelta, plan == null ? 0 : plan.revision(), path);
        receiveClick(p, new DataInputStream(new java.io.ByteArrayInputStream(b, 1, b.length - 1)));
    }

    /** The packetRouteClick bytes (without the type byte) a client would send now for this route (GameTests: sent later,
     *  receiveForTests, as a stale client's). */
    public static byte[] clickBytesForTests(ServerPlayer p, List<CableRouter.Step> path) {
        RoutePlacer.Plan plan = RoutePlacer.plan(p.getUUID());
        byte[] b = cableClickBytes(plan == null ? 0 : plan.id, plan == null ? 0 : plan.revision(), path);
        return java.util.Arrays.copyOfRange(b, 1, b.length);
    }

    public static void receiveForTests(ServerPlayer p, byte[] body) throws IOException {
        receiveClick(p, new DataInputStream(new java.io.ByteArrayInputStream(body)));
    }

    /** ... a route of these bytes (unreadable ones: GameTests). */
    public static void sendBytesForTests(ServerPlayer p, byte[] path) throws IOException {
        RoutePlacer.Plan plan = RoutePlacer.plan(p.getUUID());
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        out.writeInt(plan == null ? 0 : plan.id);
        out.writeInt(plan == null ? 0 : plan.revision());
        out.writeByte(0);
        out.writeInt(path.length);
        out.write(path);
        receiveClick(p, new DataInputStream(new java.io.ByteArrayInputStream(bos.toByteArray())));
    }

    /** As if p's client sent its preview's refusal of the end at for its next click (GameTests). */
    public static void sendRefusalForTests(ServerPlayer p, CableRouter.End at, String why) throws IOException {
        RoutePlacer.Plan plan = RoutePlacer.plan(p.getUUID());
        byte[] b = refusalBytes(plan == null ? 0 : plan.id, plan == null ? 0 : plan.revision(), at, why);
        receiveClick(p, new DataInputStream(new java.io.ByteArrayInputStream(b, 1, b.length - 1)));
    }

    /** The plan state the server would send p now (GameTests: a client's view of it). */
    public static PlanState stateForTests(java.util.UUID player) {
        return stateOf(RoutePlacer.plan(player));
    }

    /** Drop p's pending route (GameTests). */
    public static void dropForTests(ServerPlayer p) {
        PENDING.remove(p.getUUID());
    }
}
