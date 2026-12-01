package mods.eln.node.voxel;

import mods.eln.node.NodeBase;
import mods.eln.node.NodeManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Lab: what a links freeze would change. For every voxel block in the node manager (every dimension, whole chunks at a
 * time, a few hundred blocks a tick), each cable piece's joints as read from the save (VoxelNode.savedJoints) against
 * the joints the rules gave in this server's connects (CableLinks.GIVEN): a rule link with no stored joint (a freeze
 * without migration loses it), a stored joint no rule gives (a freeze would link it), each by the rule that makes that
 * kind of joint. Rows in eln-linksaudit.csv, totals in eln-linksaudit.txt, both in the world's directory.
 */
public final class LinksAudit {
    private LinksAudit() {
    }

    private static Job job;
    private static boolean listening;

    /** /elnlab linksaudit [perTick]: start the scan (one at a time). */
    public static int start(CommandSourceStack src, int perTick, boolean thaw) {
        if (job != null) {
            src.sendFailure(Component.literal("links audit already running: " + job.done + " of " + job.total + " blocks"));
            return 0;
        }
        Map<String, List<VoxelNode>> byChunk = new TreeMap<>();
        int six = 0;
        for (NodeBase n : new ArrayList<>(NodeManager.instance.getNodes())) {
            if (n instanceof VoxelNode v) {
                String key = n.coordonate.dimention + ":" + (n.coordonate.x >> 4) + ":" + (n.coordonate.z >> 4);
                byChunk.computeIfAbsent(key, k -> new ArrayList<>()).add(v);
            } else if (n instanceof mods.eln.node.six.SixNode) six++;
        }
        Path dir = src.getServer().getWorldPath(LevelResource.ROOT);
        Job j = new Job(src, perTick, dir, new ArrayDeque<>(byChunk.values()));
        if (thaw) j.toThaw = new ArrayDeque<>(byChunk.values());
        j.sixNodes = six;
        for (var l : byChunk.values()) j.total += l.size();
        try {
            j.csv = Files.newBufferedWriter(dir.resolve("eln-linksaudit.csv"));
            j.csv.write("dim,x,y,z,category,rule,provenance,piece,joint,detail\n");
        } catch (IOException e) {
            src.sendFailure(Component.literal("can't write the CSV: " + e));
            return 0;
        }
        job = j;
        if (!listening) {
            listening = true;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, e -> {
                if (job != null) job.tick();
            });
        }
        src.sendSuccess(() -> Component.literal("links audit: " + j.total + " voxel blocks in " + byChunk.size() + " chunks, "
            + perTick + " blocks a tick"), true);
        return j.total;
    }

    private static final class Job {
        final CommandSourceStack src;
        final int perTick;
        final Path dir;
        final ArrayDeque<List<VoxelNode>> chunks;
        Writer csv;
        /** Chunks whose never-connected blocks are first connected with the simulation veto (Stasis) lifted. */
        ArrayDeque<List<VoxelNode>> toThaw;
        int total, done, sixNodes, thawed;
        long nanos;
        final long started = System.currentTimeMillis();
        /** Totals by "category rule provenance". */
        final Map<String, Integer> counts = new TreeMap<>();
        final Map<String, Integer> blocks = new TreeMap<>();
        final Map<String, List<String>> examples = new TreeMap<>();

        Job(CommandSourceStack src, int perTick, Path dir, ArrayDeque<List<VoxelNode>> chunks) {
            this.src = src;
            this.perTick = perTick;
            this.dir = dir;
            this.chunks = chunks;
        }

        void tick() {
            long t0 = System.nanoTime();
            int n = 0;
            if (toThaw != null) {
                var veto = NodeBase.simulationVeto;
                try {
                    NodeBase.simulationVeto = null;
                    while (n < perTick && !toThaw.isEmpty())
                        for (VoxelNode v : toThaw.poll()) {
                            n++;
                            if (v.connectedSession || v.isDestructing()) continue;
                            v.connect();
                            thawed++;
                        }
                } finally {
                    NodeBase.simulationVeto = veto;
                }
                nanos += System.nanoTime() - t0;
                if (toThaw.isEmpty()) toThaw = null;
                return;
            }
            try {
                while (n < perTick && !chunks.isEmpty()) {
                    for (VoxelNode v : chunks.poll()) {
                        audit(v);
                        n++;
                        done++;
                    }
                }
            } catch (Exception e) {
                mods.eln.Eln.LOG.error("[eln links audit] failed", e);
                chunks.clear();
            }
            nanos += System.nanoTime() - t0;
            if (chunks.isEmpty()) finish();
        }

        void count(String key) {
            counts.merge(key, 1, Integer::sum);
        }

        void row(VoxelNode v, String category, String rule, String prov, int piece, int[] j, String detail) throws IOException {
            String key = category + " " + rule + " " + prov;
            count(key);
            var c = v.coordonate;
            String at = c.dimention + "," + c.x + "," + c.y + "," + c.z;
            csv.write(at + "," + category + "," + rule + "," + prov + "," + piece + ",\"" + (j == null ? "" : CableLinks.describe(j)) + "\"," + detail + "\n");
            var ex = examples.computeIfAbsent(key, k -> new ArrayList<>());
            if (ex.size() < 4) ex.add(c.x + " " + c.y + " " + c.z + (detail.isEmpty() ? "" : " (" + detail + ")"));
        }

        final List<VoxelNode> seen = new ArrayList<>();

        void audit(VoxelNode v) throws IOException {
            if (v.isDestructing()) return;
            seen.add(v);
            List<CablePart> pieces = new ArrayList<>();
            for (VoxelPart p : v.parts) if (p instanceof CablePart c) pieces.add(c);
            for (VoxelPart p : v.parts)
                if (p instanceof SignalFitting f && f.hasSignal()) {
                    blocks.merge(f.pinned() ? "fittings pinned" : f.wire() >= 0 ? "fittings old, cable noted" : "fittings old, none noted", 1, Integer::sum);
                    if (!f.pinned()) row(v, "old_fitting", f.wire() >= 0 ? "noted" : "unnoted", "-", -1, null, "at " + f.x() + " " + f.y() + " " + f.z());
                }
            blocks.merge("blocks", 1, Integer::sum);
            if (pieces.isEmpty()) {
                blocks.merge("blocks without cable", 1, Integer::sum);
                return;
            }
            blocks.merge("blocks with cable", 1, Integer::sum);
            blocks.merge("pieces", pieces.size(), Integer::sum);
            if (!v.savedLinksRecorded) {
                blocks.merge("blocks saved never connected under stored links (no lk)", 1, Integer::sum);
                row(v, "unrecorded_block", "-", "-", -1, null, pieces.size() + " pieces");
            }
            if (v.savedJoints == null) {
                blocks.merge("blocks made since load", 1, Integer::sum);
                return;
            }
            if (!v.isAdded()) blocks.merge("blocks out of the simulation now", 1, Integer::sum);
            if (!v.connectedSession) {
                int js = 0;
                for (var l : v.savedJoints.values()) js += l.size();
                blocks.merge("blocks never connected this session (frozen): not compared", 1, Integer::sum);
                blocks.merge("joints saved on frozen blocks", js, Integer::sum);
                row(v, "frozen_block", "-", "-", -1, null, pieces.size() + " pieces " + js + " saved joints");
                return;
            }
            boolean any = false;
            for (CablePart c : pieces) {
                List<int[]> saved = v.savedJoints.get(c.id);
                if (saved == null) {
                    blocks.merge("pieces made since load", 1, Integer::sum);
                    continue;
                }
                if (c.burnt != null) blocks.merge("burnt pieces", 1, Integer::sum);
                Map<String, int[]> given = new HashMap<>(), stored = new HashMap<>();
                Set<String> editor = new HashSet<>();
                for (int[] j : c.joints) {
                    if (CableLinks.GIVEN.contains(j)) given.put(key(j), j);
                    else if (!CableLinks.implied(j)) editor.add(key(j));   // (an editor's joint no rule gave)
                }
                for (int[] j : saved) stored.put(key(j), j);
                for (var e : given.entrySet()) {
                    int[] j = e.getValue();
                    if (stored.containsKey(e.getKey())) {
                        String r = rule(v, c, j), prov = CableLinks.implied(stored.get(e.getKey())) ? "implied" : "editor";
                        if (CONTACT.contains(r)) row(v, "match", r, prov, c.id, j, r.equals("touch_across") ? touchDetail(v, c, j) : "");
                        else count("match " + r + " " + prov);
                        continue;
                    }
                    any = true;
                    row(v, "rule_without_joint", rule(v, c, j), "-", c.id, j, "");
                }
                for (var e : stored.entrySet()) {
                    if (given.containsKey(e.getKey())) continue;
                    int[] j = e.getValue();
                    any = true;
                    row(v, "joint_without_rule", rule(v, c, j), CableLinks.implied(j) ? "implied" : "editor", c.id, j, why(v, c, j));
                }
            }
            if (any) blocks.merge("blocks with a difference", 1, Integer::sum);
            if (any && groupsDiffer(v, pieces)) {
                blocks.merge("blocks whose conductors differ (saved vs rules)", 1, Integer::sum);
                row(v, "conductors_differ", "-", "-", -1, null, "");
            }
        }

        /** Each TOUCH joint: are its two pieces joined anyway, by CONT and SPLICE joints alone (the run's own joints,
         *  in the block and across faces)? If not, the touch is the only thing joining them: the inner corner on a block
         *  boundary it was made for, or two runs that merely lie against each other. */
        void touches() {
            Map<String, String> root = new HashMap<>();
            java.util.function.Function<String, String> find = new java.util.function.Function<>() {
                public String apply(String k) {
                    String r = root.getOrDefault(k, k);
                    while (!r.equals(root.getOrDefault(r, r))) r = root.getOrDefault(r, r);
                    return r;
                }
            };
            List<String[]> touch = new ArrayList<>();
            for (VoxelNode v : seen)
                for (VoxelPart p : v.parts) {
                    if (!(p instanceof CablePart c)) continue;
                    String me = name(v, 0, 0, 0, c.id);
                    for (int[] j : c.joints) {
                        int kind = CableLinks.kind(j);
                        if (kind != CableLinks.CONT && kind != CableLinks.SPLICE && kind != CableLinks.TOUCH) continue;
                        String other = name(v, j[2], j[3], j[4], j[5]);
                        if (kind == CableLinks.TOUCH) {
                            touch.add(new String[]{me, other, v.coordonate.x + " " + v.coordonate.y + " " + v.coordonate.z});
                            continue;
                        }
                        String a = find.apply(me), b = find.apply(other);
                        if (!a.equals(b)) root.put(a, b);
                    }
                }
            for (String[] t : touch)
                blocks.merge(find.apply(t[0]).equals(find.apply(t[1])) ? "touch joints (each side) between pieces joined anyway"
                    : "touch joints (each side) that are the only join between their runs", 1, Integer::sum);
        }

        static String name(VoxelNode v, int dx, int dy, int dz, int id) {
            var c = v.coordonate;
            return c.dimention + ":" + (c.x + dx) + ":" + (c.y + dy) + ":" + (c.z + dz) + "#" + id;
        }

        void finish() {
            Runtime rt = Runtime.getRuntime();
            StringBuilder b = new StringBuilder();
            b.append("links audit: ").append(done).append(" voxel blocks (").append(sixNodes).append(" six-node blocks besides) in ")
                .append(System.currentTimeMillis() - started).append(" ms wall, ").append(nanos / 1_000_000).append(" ms in ticks; ").append(thawed).append(" blocks thawed first; heap ")
                .append((rt.totalMemory() - rt.freeMemory()) >> 20).append(" of ").append(rt.maxMemory() >> 20).append(" MB\n\n");
            touches();
            for (var e : blocks.entrySet()) b.append(e.getKey()).append(": ").append(e.getValue()).append('\n');
            b.append("\ncategory rule provenance: count (examples)\n");
            for (var e : counts.entrySet()) {
                b.append(e.getKey()).append(": ").append(e.getValue());
                var ex = examples.get(e.getKey());
                if (ex != null) b.append("  [").append(String.join("; ", ex)).append(']');
                b.append('\n');
            }
            try {
                csv.close();
                Files.writeString(dir.resolve("eln-linksaudit.txt"), b.toString());
            } catch (IOException e) {
                mods.eln.Eln.LOG.error("[eln links audit] report not written", e);
            }
            mods.eln.Eln.LOG.info("[eln links audit]\n{}", b);
            String head = b.substring(0, b.indexOf("\n"));
            src.sendSuccess(() -> Component.literal(head + " (eln-linksaudit.txt)"), true);
            job = null;
        }
    }

    /** The rules that join by contact (what a cable resting on another, or on a pipe, would set off). */
    static final Set<String> CONTACT = Set.of("touch_across", "device_pin", "device_pin_across", "element_edge", "element_edge_across",
        "fitting_pin", "fitting_pin_across", "old_fitting", "legacy_edge", "bus_peer", "face_pin", "pairing");

    /** A TOUCH joint's pieces: same cable (tier and spec) or not, and their faces. */
    static String touchDetail(VoxelNode v, CablePart c, int[] j) {
        VoxelNode at = v.at(j[2], j[3], j[4]);
        if (at == null || !(at.partById(j[5]) instanceof CablePart t)) return "other gone";
        return (t.sameCable(c) ? "same cable" : "tiers " + c.tier + "/" + t.tier) + " faces " + c.face + "/" + t.face;
    }

    /** A joint without its flags, as text (to match the saved and the given). */
    static String key(int[] j) {
        int[] k = j.clone();
        k[0] = CableLinks.kind(j);
        return java.util.Arrays.toString(k);
    }

    /** The rule that makes this kind of joint (VoxelNode.connectFromJoints' record pass). */
    static String rule(VoxelNode v, CablePart c, int[] j) {
        int kind = CableLinks.kind(j);
        int[] o = CableLinks.offset(j);
        boolean here = o != null && o[0] == 0 && o[1] == 0 && o[2] == 0;
        switch (kind) {
            case CableLinks.CONT, CableLinks.SPLICE -> {
                if (!here) return kind == CableLinks.CONT ? "ends_across" : "splice_across";
                if (v.partById(j[5]) instanceof CablePart t && !t.isKnuckle() && !c.isKnuckle() && t.sameCable(c) && t.face == c.face)
                    return "union";
                return "pairing";
            }
            case CableLinks.TERM_ELEMENT -> {
                boolean pin = j[5] >= 6;
                return (pin ? "device_pin" : "element_edge") + (here ? "" : "_across");
            }
            case CableLinks.TERM_FITTING -> {
                if (j.length >= 8) return "fitting_pin_across";
                for (VoxelPart p : v.parts)
                    if (p instanceof SignalFitting f && f.x() == j[2] && f.y() == j[3] && f.z() == j[4]) return f.pinned() ? "fitting_pin" : "old_fitting";
                return "fitting_gone";
            }
            case CableLinks.TOUCH -> {
                return "touch_across";
            }
            case CableLinks.TERM_NEIGHBOUR -> {
                return switch (j.length > 4 ? j[4] : -1) {
                    case CableLinks.TERM_EDGE -> "legacy_edge";
                    case CableLinks.TERM_BUS -> "bus_peer";
                    case CableLinks.TERM_PIN -> "face_pin";
                    default -> "neighbour?";
                };
            }
            default -> {
                return "kind" + kind;
            }
        }
    }

    /** Why a stored joint isn't given now, as far as can be told. */
    static String why(VoxelNode v, CablePart c, int[] j) {
        if (c.burnt != null) return "burnt piece";
        int kind = CableLinks.kind(j);
        if (kind == CableLinks.TERM_NEIGHBOUR) {
            var other = v.getNeighbor(mods.eln.misc.Direction.fromInt(j[2]));
            if (other == null) return "no neighbour node";
            if (!other.isAdded()) return "neighbour out of the simulation";
            if (other instanceof VoxelNode) return "neighbour is a voxel block now";
            return "neighbour " + other.getClass().getSimpleName();
        }
        int[] o = CableLinks.offset(j);
        VoxelNode at = v;
        if (o != null && (o[0] != 0 || o[1] != 0 || o[2] != 0)) {
            at = v.at(o[0], o[1], o[2]);
            if (at == null) return "no voxel block there";
            if (!at.isAdded()) return "block there out of the simulation";
        }
        int t = CableLinks.target(j);
        if (t >= 0) {
            VoxelPart p = at.partById(t);
            if (p == null) return "target piece gone";
            if (p instanceof CablePart tc && tc.burnt != null) return "target burnt";
        }
        if (kind == CableLinks.TERM_ELEMENT) {
            int slot = j[5];
            if (slot < 0 || slot >= mods.eln.node.six.SixNode.SLOTS || at.sideElementList[slot] == null) return "device gone";
        }
        return "";
    }

    /** Do the same-block conductors (pieces joined by same-block CONT/SPLICE, same cable and face) differ between the
     *  saved joints and the rules' ones? */
    static boolean groupsDiffer(VoxelNode v, List<CablePart> pieces) {
        return !partition(v, pieces, c -> v.savedJoints.getOrDefault(c.id, List.of())).equals(
            partition(v, pieces, c -> c.joints.stream().filter(CableLinks.GIVEN::contains).toList()));
    }

    private static Set<Set<Integer>> partition(VoxelNode v, List<CablePart> pieces, java.util.function.Function<CablePart, List<int[]>> joints) {
        Map<Integer, Integer> root = new HashMap<>();
        for (CablePart c : pieces) root.put(c.id, c.id);
        for (CablePart c : pieces)
            for (int[] j : joints.apply(c)) {
                int kind = CableLinks.kind(j);
                if ((kind != CableLinks.CONT && kind != CableLinks.SPLICE) || j[2] != 0 || j[3] != 0 || j[4] != 0) continue;
                if (!(v.partById(j[5]) instanceof CablePart t) || !root.containsKey(t.id) || t.isKnuckle() || c.isKnuckle()
                    || !t.sameCable(c) || t.face != c.face) continue;
                int a = find(root, c.id), b = find(root, t.id);
                if (a != b) root.put(a, b);
            }
        Map<Integer, Set<Integer>> groups = new HashMap<>();
        for (CablePart c : pieces) groups.computeIfAbsent(find(root, c.id), k -> new HashSet<>()).add(c.id);
        return new HashSet<>(groups.values());
    }

    private static int find(Map<Integer, Integer> root, int i) {
        while (root.get(i) != i) i = root.get(i);
        return i;
    }
}
