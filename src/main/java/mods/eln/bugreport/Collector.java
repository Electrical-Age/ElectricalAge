package mods.eln.bugreport;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.electronwill.nightconfig.core.UnmodifiableConfig;
import mods.eln.Eln;
import mods.eln.ElnConfig;
import mods.eln.fluid.FluidWorld;
import mods.eln.gametest.NetDump;
import mods.eln.introspect.Describe;
import mods.eln.introspect.Report;
import mods.eln.misc.Coordonate;
import mods.eln.network.BuildInfo;
import mods.eln.node.NodeBase;
import mods.eln.node.NodeManager;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.robotics.computer.ComputerElement;
import mods.eln.sim.fluid.FluidNetwork;
import mods.eln.sim.fluid.SpikeCapture;
import mods.eln.sim.fluid.SpikeRing;
import mods.eln.transparentnode.teleporter.TeleporterElement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Gathers one bug report on the server thread, a few milliseconds a tick: EA's devices within RADIUS blocks of a place
 * with their saved data (cleaned by Privacy), the whole fluid and electrical networks they are on, their heat, the
 * fluid solver's latest trouble there and EA's latest errors. A part that throws is noted and the rest goes on.
 */
final class Collector {
    static final int RADIUS = 16;
    /** The nearest devices only, in a very full area. */
    static final int MAX_NODES = 600;
    private static final int MAX_ENTITIES = 50, NAMED_AT_ONCE = 200;
    private static final long TICK_NANOS = 5_000_000;
    /** Parts that took longer are listed in the report. */
    private static final long SLOW_NANOS = 2_000_000;
    /** A network that is mid-step in the background is dumped as its next step starts; waited for this long. */
    private static final int WAIT_TICKS = 60;
    private static final long SPIKES_MS = 3_600_000;
    /** Records of trouble this near count even if their network has been rebuilt since. */
    private static final int SPIKE_RADIUS = 32;

    /** What is asked: the place, where the player stands, what they wrote, and the code of another mod's report this one
     *  goes with ("" if none). */
    record Request(ServerLevel level, BlockPos anchor, BlockPos from, String said, String with) {
    }

    private interface Part {
        void run() throws Exception;
    }

    private record Job(String name, Part part) {
    }

    private final Request q;
    private final MinecraftServer server;
    private final Privacy privacy;
    private final ArrayDeque<Job> jobs = new ArrayDeque<>();
    /** The finished texts; free text among them is scrubbed at the end, when all that is private is known. */
    private final Map<String, String> texts = new TreeMap<>();
    private final Map<String, String> free = new TreeMap<>();
    private final JsonObject report = new JsonObject();
    private final Map<String, Double> slow = new TreeMap<>();
    private final JsonArray notes = new JsonArray();
    private final ListTag nodes = new ListTag();
    private final JsonArray devices = new JsonArray();
    /** Networks whose dump is still to come; one that comes later is ignored. */
    private final Set<FluidNetwork> awaited = new HashSet<>();
    private NetDump.Dump electrical;
    private int waited;

    /** players: the names of all who have been on since the server started. */
    Collector(Request q, Collection<String> players) {
        this.q = q;
        server = q.level.getServer();
        privacy = new Privacy(Privacy::registered, (x, y, z) -> within(x, y, z, 2 * RADIUS));
        privacy.names(players);
        jobs.add(new Job("report", this::about));
        jobs.add(new Job("nodes", this::nodes));
        jobs.add(new Job("entities", this::entities));
        jobs.add(new Job("fluid", this::fluid));
        jobs.add(new Job("spikes", this::spikes));
        jobs.add(new Job("electrical", this::electrical));
        jobs.add(new Job("thermal", this::thermal));
        jobs.add(new Job("errors", () -> free.put("errors.txt", String.join("\n", ErrorLog.INSTANCE.lines()))));
    }

    private boolean within(int x, int y, int z, int r) {
        return Math.abs(x - q.anchor.getX()) <= r && Math.abs(y - q.anchor.getY()) <= r && Math.abs(z - q.anchor.getZ()) <= r;
    }

    /** Is there anything of EA's to report on? */
    boolean anything() {
        for (NodeBase n : NodeManager.instance.getNodes()) if (inArea(n)) return true;
        return !near().isEmpty();
    }

    private List<Entity> near() {
        return q.level.getEntities((Entity) null, new AABB(q.anchor).inflate(RADIUS),
            e -> BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace().equals(Eln.MODID));
    }

    private boolean inArea(NodeBase n) {
        Coordonate c = n.coordonate;
        return c != null && c.dimention == dimension() && within(c.x, c.y, c.z, RADIUS);
    }

    private int dimension() {
        return new Coordonate(q.anchor, q.level).dimention;
    }

    String said() {
        return q.said;
    }

    /** Gather for a few milliseconds. True when everything is in. */
    boolean tick() {
        long until = System.nanoTime() + TICK_NANOS;
        while (!jobs.isEmpty()) {
            Job j = jobs.poll();
            long from = System.nanoTime();
            try {
                j.part.run();
            } catch (VirtualMachineError e) {
                throw e;
            } catch (Throwable e) {
                Eln.LOG.warn("bug report: {} failed", j.name, e);
                notes.add(j.name + " failed: " + e);
            }
            long took = System.nanoTime() - from;
            if (took > SLOW_NANOS) slow.merge(j.name, took / 1e6, Math::max);
            if (System.nanoTime() > until) return false;
        }
        if (awaited.isEmpty()) return true;
        if (++waited < WAIT_TICKS) return false;
        notes.add(awaited.size() + " fluid networks were stepping in the background and could not be dumped");
        awaited.clear();
        return true;
    }

    private void about() {
        report.addProperty("format", "eln-bugreport 1");
        report.addProperty("time", Instant.now().toString());
        report.addProperty("said", q.said);
        if (!q.with.isEmpty()) report.addProperty("with", q.with);
        report.addProperty("version", BugReports.version());
        report.addProperty("commit", BuildInfo.COMMIT);
        report.addProperty("dimension", q.level.dimension().identifier().toString());
        report.addProperty("anchor", q.anchor.toShortString());
        report.addProperty("player", q.from.toShortString());
        report.addProperty("radius", RADIUS);
        report.addProperty("biome", q.level.getBiome(q.anchor).unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
        report.addProperty("ambientC", mods.eln.sim.Ambient.relative(q.level, q.anchor) + mods.eln.sim.PhysicalConstant.Tref - 273.15);
        report.addProperty("gameTime", q.level.getGameTime());
        report.addProperty("dedicated", server.isDedicatedServer());
        report.addProperty("players", server.getPlayerCount());
        report.addProperty("java", System.getProperty("java.version"));
        report.addProperty("processors", Runtime.getRuntime().availableProcessors());
        report.addProperty("memoryMb", Runtime.getRuntime().maxMemory() >> 20);
        JsonArray ticks = new JsonArray();
        for (long t : server.getTickTimesNanos()) ticks.add(Math.round(t / 1e4) / 100.0);
        report.add("tickMs", ticks);
        JsonObject mods = new JsonObject();
        ModList.get().getMods().forEach(m -> mods.addProperty(m.getModId(), m.getVersion().toString()));
        report.add("mods", mods);
        JsonObject flags = new JsonObject();
        for (String k : System.getProperties().stringPropertyNames())
            if (k.startsWith("eln.") && !k.toLowerCase(java.util.Locale.ROOT).contains("dir")) flags.addProperty(k, paths(System.getProperty(k)));
        report.add("flags", flags);
        report.add("config", config("", ElnConfig.SPEC.getValues(), new JsonObject()));
        if (Eln.simulator.mna != null) {
            JsonArray a = new JsonArray();
            for (int i : Eln.simulator.mna.stats()) a.add(i);
            report.add("mnaStats", a);
        }
    }

    private static JsonObject config(String at, UnmodifiableConfig c, JsonObject out) {
        for (var e : c.entrySet()) {
            Object v = e.getValue();
            if (v instanceof UnmodifiableConfig sub) config(at + e.getKey() + ".", sub, out);
            else if (e.getKey().equals("url")) continue;   // (where reports go may be private)
            else if (v instanceof net.neoforged.neoforge.common.ModConfigSpec.ConfigValue<?> x) out.addProperty(at + e.getKey(), String.valueOf(x.get()));
        }
        return out;
    }

    /** One job per device, so a full area is spread over ticks. */
    private void nodes() {
        List<NodeBase> in = new ArrayList<>();
        for (NodeBase n : NodeManager.instance.getNodes()) if (inArea(n)) in.add(n);
        in.sort(Comparator.comparingDouble(n -> n.coordonate.pos().distSqr(q.anchor)));
        report.addProperty("nodes", in.size());
        if (in.size() > MAX_NODES) {
            notes.add("only the " + MAX_NODES + " nearest of " + in.size() + " devices");
            in = in.subList(0, MAX_NODES);
        }
        for (NodeBase n : in.reversed()) jobs.addFirst(new Job(n.getClass().getSimpleName() + " at " + n.coordonate.pos().toShortString(), () -> node(n)));
    }

    private void node(NodeBase n) {
        BlockPos pos = n.coordonate.pos();
        if (NodeManager.instance.getNodeFromCoordonate(n.coordonate) != n) return;   // (gone since)
        CompoundTag t = new CompoundTag();
        t.putString("tag", n.getNodeUuid());
        if (n instanceof TransparentNode tn && tn.element instanceof ComputerElement) {
            // (saving a computer stops its machine and writes its memory and disks; they are its owner's besides)
            n.coordonate.writeToNBT(t, "c");
            t.putString("kind", "computer, not saved here");
            nodes.add(t);
        } else {
            n.writeToNBT(t);
            nodes.add(privacy.clean(t));
        }
        if (!q.level.isLoaded(pos)) return;   // (looking at the block would load its chunk)
        JsonObject o = new JsonObject();
        o.addProperty("pos", pos.toShortString());
        o.addProperty("block", q.level.getBlockState(pos).toString());
        JsonObject around = new JsonObject();
        for (Direction d : Direction.values()) {
            BlockPos p = pos.relative(d);
            var s = q.level.isLoaded(p) ? q.level.getBlockState(p) : null;
            if (s == null || !s.isAir()) around.addProperty(d.getName(), s == null ? "not loaded" : s.toString());
        }
        o.add("around", around);
        JsonArray reports = new JsonArray();
        for (Report r : Describe.at(q.level, pos)) {
            JsonObject j = r.toJson();
            // (a voxel part's saved data as one text: nodes.nbt has it, cleaned)
            if (j.get("legacy") instanceof JsonObject l) l.remove("nbt");
            // (a teleporter's readout names the booth at its other end, or its coordinates; its ghost blocks give it too)
            if (j.get("id") instanceof JsonObject id && id.toString().contains("\"" + TeleporterElement.class.getSimpleName() + "\"")) j.remove("legacy");
            reports.add(j);
        }
        o.add("reports", reports);
        devices.add(o);
    }

    private void entities() {
        List<Entity> in = near();
        for (Entity e : in.subList(0, Math.min(MAX_ENTITIES, in.size()))) {
            if (e.getCustomName() != null) privacy.names(List.of(e.getCustomName().getString()));
            devices.add(Describe.entity(e).toJson());
        }
    }

    private List<FluidNetwork> networks() {
        return FluidWorld.networksAt(dimension(), p -> within(BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p), RADIUS));
    }

    private void fluid() {
        List<FluidNetwork> ns = networks();
        free.put("fluid/stats.txt", String.join("\n", FluidWorld.stats(ns)));
        for (int i = ns.size() - 1; i >= 0; i--) {
            FluidNetwork n = ns.get(i);
            String file = "fluid/" + i;
            jobs.addFirst(new Job(file, () -> network(n, file)));
        }
    }

    private void network(FluidNetwork n, String file) {
        if (!networks().contains(n)) {   // (its names would be the new one's, and a step may still run on it)
            notes.add(file + ": rebuilt meanwhile");
            return;
        }
        StringBuilder map = new StringBuilder("topo=" + Long.toHexString(n.topoHash()) + " background=" + n.background() + "\n" + n.stats() + "\n");
        List<String> names = FluidWorld.nodeNames(n);
        for (int k = 0; k < names.size(); k++) map.append("node ").append(k).append(": ").append(names.get(k)).append('\n');
        texts.put(file + ".map.txt", map.toString());
        String dump = n.dump(0.05);
        if (dump != null) texts.put(file + ".txt", dump);
        else if (n.pending()) {
            awaited.add(n);
            var other = n.dumpWanted;   // (/elnlab fluiddump's)
            n.dumpWanted = t -> {
                if (other != null) other.accept(t);
                if (awaited.remove(n)) texts.put(file + ".txt", t);
            };
        } else notes.add(file + ": not stepped yet");
    }

    private void spikes() {
        SpikeRing ring = SpikeCapture.SHARED.ring();
        if (ring == null) {
            notes.add("the fluid solver's recorder is off");
            return;
        }
        Set<Long> topo = new HashSet<>();
        for (FluidNetwork n : networks()) if (n.topoHash() != 0) topo.add(n.topoHash());
        Object level = dimension();
        StringBuilder s = new StringBuilder();
        for (SpikeRing.Entry e : ring.since(System.currentTimeMillis() - SPIKES_MS, e -> e.place().near(level, p ->
            within(BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p), SPIKE_RADIUS)) || e.place() == SpikeRing.Place.NOWHERE && topo.contains(e.topo())))
            s.append("# at ").append(Instant.ofEpochMilli(e.at())).append('\n').append(e.text()).append(e.text().endsWith("\n") ? "" : "\n").append("# end\n");
        if (!s.isEmpty()) texts.put(ReportZip.SPIKES, s.toString());
    }

    private void electrical() {
        if (Eln.simulator.mna == null) return;
        // (every device on the server is named first, some at a time: the circuits here can reach any of them)
        NetDump.Named named = new NetDump.Named();
        List<NodeBase> all = new ArrayList<>(NodeManager.instance.getNodes());
        jobs.addFirst(new Job("circuits", () -> circuits(named)));
        for (int i = 0; i < all.size(); i += NAMED_AT_ONCE) {
            List<NodeBase> some = all.subList(i, Math.min(all.size(), i + NAMED_AT_ONCE));
            jobs.addFirst(new Job("names", () -> some.forEach(named::add)));
        }
    }

    private void circuits(NetDump.Named named) {
        for (NodeBase n : NodeManager.instance.getNodes()) if (inArea(n)) named.add(n);   // (what changed here since)
        electrical = NetDump.capture(Instant.now(), this::inArea, false, named);
        texts.put("electrical.txt", electrical.report());
        texts.put("electrical.falstad.txt", electrical.falstad());
    }

    private void thermal() {
        var names = NetDump.thermalNames(this::inArea);
        texts.put("thermal.txt", String.join("\n", Eln.simulator.thermalDump(names::get)));
    }

    /** The report's files (off the server thread: all is copied by now). */
    Map<String, byte[]> files() throws IOException {
        var json = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeSpecialFloatingPointValues().create();
        Map<String, byte[]> out = new LinkedHashMap<>();
        JsonArray clean = new JsonArray();
        for (JsonElement n : notes) clean.add(paths(privacy.scrub(n.getAsString())));
        report.add("notes", clean);
        report.add("slowPartsMs", json.toJsonTree(slow));
        out.put("report.json", bytes(json.toJson(report)));
        for (var e : free.entrySet()) out.put(e.getKey(), bytes(paths(privacy.scrub(e.getValue()))));
        for (var e : texts.entrySet()) out.put(e.getKey(), bytes(e.getValue()));
        if (electrical != null) out.put("electrical.json", bytes(electrical.jsonText()));
        out.put("devices.json", bytes(json.toJson(privacy.scrub(devices))));
        CompoundTag all = new CompoundTag();
        all.put("nodes", nodes);
        ByteArrayOutputStream nbt = new ByteArrayOutputStream();
        NbtIo.writeCompressed(all, nbt);
        out.put("nodes.nbt", nbt.toByteArray());
        return out;
    }

    /** Paths can hold the name of the server's or the player's account. */
    private String paths(String s) {
        for (String p : new String[]{server.getServerDirectory().toAbsolutePath().normalize().toString(), System.getProperty("user.dir"), System.getProperty("user.home")})
            if (p != null && p.length() > 3) s = s.replace(p, "(folder)");
        return s;
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
