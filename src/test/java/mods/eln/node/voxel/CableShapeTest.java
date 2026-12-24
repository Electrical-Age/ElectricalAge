package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CableShape over CableContinuityTest's random scenes (blocks, ledges, old cables and pipes, hops): the rings never
 * fold back, bend smoothly except at mitres, keep their frames, run the route's whole length in order; where the cable
 * lies on its supports the section stays inside the laid pieces' boxes, and over a hung span out of blocked voxels.
 * -Dcable.shape=FILE writes the report.
 */
public class CableShapeTest {
    static final int SCENES = Integer.getInteger("cable.shape.scenes", 60);
    static final boolean DEBUG = !System.getProperty("cable.shape.debug", "").isEmpty();

    @Test
    void shapesHoldTogether() throws Exception {
        List<String> found = new ArrayList<>();
        int routed = 0, rings = 0, spans = 0, hung = 0, knees = 0;
        List<String> unhung = new ArrayList<>(), cornered = new ArrayList<>();
        int[] seeds = CableContinuityTest.seeds(SCENES);
        for (int seed : seeds) {
            Object[] sc = CableContinuityTest.scene(seed);
            RestPreviewTest.World w = (RestPreviewTest.World) sc[0];
            int tier = (int) sc[1];
            boolean rests = (boolean) sc[4];
            CableSpec spec = CableContinuityTest.spec(sc);
            Object[] l = CableContinuityTest.laid(sc);
            // (the shape from the scene as it was before the lay: laying writes its rests into the scene's own blocks)
            w = (RestPreviewTest.World) CableContinuityTest.scene(seed)[0];
            if (l.length < 4) continue;
            routed++;
            @SuppressWarnings("unchecked") List<CableRouter.Step> steps = (List<CableRouter.Step>) l[2];
            @SuppressWarnings("unchecked") List<CablePart> cps = (List<CablePart>) l[3];
            CablePart.Tier t = CablePlacer.tierOf(tier, spec);
            RouteKind kind = RouteKind.cable(tier, spec);
            boolean was = Rests.enabled;
            Rests.enabled = rests;
            CableShape.Shape shape;
            List<CableHang.Hang> hangs;
            try {
                hangs = CableHang.hangs(w, kind, steps);
                // (free spans the solver found no curve for: drawn straight through the air)
                CableHang.Route r = CableHang.route(w, kind, steps);
                for (double[] sp : CableHang.spans(r)) {
                    if (CableHang.shortDrop(r, sp)) continue;
                    spans++;
                    boolean got = false, whole = false;
                    double[] in = CableHang.pastCorners(r, sp, kind.height(), kind.width());   // (a corner there drawn as routed)
                    for (CableHang.Hang h : hangs) got |= h.from() <= in[0] + 1e-6 && h.to() >= in[1] - 1e-6;
                    for (CableHang.Hang h : hangs) whole |= h.from() <= sp[0] + 1e-6 && h.to() >= sp[1] - 1e-6;
                    if (got && !whole) cornered.add("seed " + seed + " span " + sp[0] + ".." + sp[1]);
                    if (got) hung++;
                    else unhung.add("seed " + seed + " span " + sp[0] + ".." + sp[1]);
                }
                shape = CableShape.of(steps, kind, w);
                // (the same input, the same shape)
                List<CableShape.Ring> r1 = shape.rings(), r2 = CableShape.of(steps, kind, w).rings();
                boolean same = r1.size() == r2.size();
                for (int i = 0; same && i < r1.size(); i++) same = same(r1.get(i), r2.get(i));
                if (!same) found.add("seed " + seed + ": the shape differs on a second build");
            } finally {
                Rests.enabled = was;
            }
            rings += shape.rings().size();
            if (java.util.Arrays.asList(System.getProperty("cable.shape.debug", "").split(",")).contains(Integer.toString(seed))) {
                StringBuilder d = new StringBuilder("SHAPEDBG seed " + seed + "\n");
                for (CableRouter.Step st : steps) d.append("SHAPEDBG step ").append(st).append('\n');
                for (CableShape.Box b : shape.boxes()) d.append("SHAPEDBG box-shape s ").append(String.format("%.2f", b.s())).append(" ").append(p(b.lo())).append(" .. ").append(p(b.hi())).append('\n');
                for (CableShape.Ring r : shape.rings()) d.append("SHAPEDBG ring ").append(r.kind()).append(" s ").append(String.format("%.2f", r.s())).append(" c ").append(p(r.c())).append(" n ").append(p(r.n())).append(" b ").append(p(r.b())).append('\n');
                for (double[] b : boxes((RestPreviewTest.World) l[0], cps)) d.append("SHAPEDBG box ").append(java.util.Arrays.toString(b)).append('\n');
                for (CableHang.Hang h : hangs) d.append("SHAPEDBG hang ").append(h.from()).append("..").append(h.to()).append('\n');
                List<CableRouter.Piece> pcs = CableRouter.pieces(steps, (int) t.width(), (int) t.height());
                List<CableShape.Slice> sls = CableShape.slices(shape, pcs);
                for (int i = 0; i < pcs.size(); i++) {
                    CableRouter.Piece pc = pcs.get(i);
                    d.append("SHAPEDBG piece ").append(i).append(" block ").append(pc.bx()).append(',').append(pc.by()).append(',').append(pc.bz())
                        .append(" face ").append(pc.face()).append(" arcs ").append(pc.lo()).append("..").append(pc.hi()).append(" pts ").append(java.util.Arrays.toString(pc.points())).append(" slice");
                    for (List<CableShape.Ring> c : sls.get(i).chains()) d.append(' ').append(c.size()).append('[').append(String.format("%.2f", c.get(0).s())).append("..").append(String.format("%.2f", c.get(c.size() - 1).s())).append(']');
                    d.append(" boxes ").append(sls.get(i).boxes().size()).append('\n');
                    for (List<CableShape.Ring> c : sls.get(i).chains()) for (CableShape.Ring r : c)
                        d.append("SHAPEDBG   slice ring kind ").append(r.kind()).append(String.format(" s %.2f", r.s())).append(" c ").append(p(r.c())).append(" b ").append(p(r.b())).append('\n');
                    CableShape.Slice st = i < cps.size() ? CableShape.decode(cps.get(i).shape) : null;
                    if (st != null) for (List<CableShape.Ring> c : st.chains()) for (CableShape.Ring r : c)
                        d.append("SHAPEDBG   stored ring kind ").append(r.kind()).append(" c ").append(p(r.c())).append(" b ").append(p(r.b())).append('\n');
                }
                System.out.println(d);
            }
            String name = "seed " + seed + " (" + sc[5] + ")";
            for (String bad : check(shape, steps, hangs, boxes((RestPreviewTest.World) l[0], cps), w, rests)) found.add(name + ": " + bad);
            // the slices the pieces store, put back together, are the shape (and the stored units keep it sound)
            CableShape.Shape back = reassembled(shape, (RestPreviewTest.World) l[0], cps, found, name);
            if (back != null)
                for (String bad : check(back, steps, hangs, boxes((RestPreviewTest.World) l[0], cps), w, rests, true)) found.add(name + ": stored: " + bad);
            java.util.Random rnd = new java.util.Random(seed);
            for (CablePart c : cps) {
                found.addAll(cutKeepsShape(c, name, null));
                found.addAll(cutKeepsShape(c, name, rnd));
            }
            for (String bad : checked((RestPreviewTest.World) l[0], cps)) found.add(name + ": " + bad);
            knees += knees(shape, steps, hangs, name, found);
        }
        StringBuilder rep = new StringBuilder(String.format("%d scenes, %d routed, %d rings, %d findings; %d of %d free spans hung, %d of them from past a corner, %d round knees%n",
            seeds.length, routed, rings, found.size(), hung, spans, cornered.size(), knees));
        System.out.print("CableShapeTest: " + rep);
        for (String u : unhung) rep.append("(not hung: ").append(u).append(")\n");
        for (String u : cornered) rep.append("(hung from past a corner: ").append(u).append(")\n");
        for (String f : found) rep.append(f).append('\n');
        String out = System.getProperty("cable.shape");
        if (out != null) Files.writeString(Path.of(out), rep);
        org.junit.jupiter.api.Assertions.assertTrue(found.isEmpty(), rep.substring(0, Math.min(rep.length(), 4000)));
        // (a span no curve is found for is drawn straight, with a square corner in the air: 8 of 679 in 300 scenes and 2000
        // rooms, 2026-12-24; a check in CableHang too strict by a tenth of a voxel had made it 70, unseen)
        org.junit.jupiter.api.Assertions.assertTrue(unhung.size() <= 1 + spans / 70, unhung.size() + " of " + spans + " free spans drawn straight: " + unhung);
        // (and those hung only from past a corner, that corner drawn square in the air: 21 of the 679; 8 in the default
        // scenes, as FOUND has most of its rooms for such corners; 14 with the probe that was too strict)
        org.junit.jupiter.api.Assertions.assertTrue(cornered.size() <= 7 + spans / 35, cornered.size() + " of " + spans + " free spans hung from past a corner: " + cornered);
    }

    /**
     * The pieces' stored slices (CablePart.shape) in world voxels, glued where one's last ring is exactly the next one's
     * first: each chain of shape must come back ring for ring (its SEAM rings aside, within the stored units), each box
     * once. Returns shape with the stored rings' values (its arcs kept), or null when it didn't come back.
     */
    static CableShape.Shape reassembled(CableShape.Shape shape, RestPreviewTest.World w, List<CablePart> cps, List<String> found, String name) {
        Set<Object> mine = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        mine.addAll(cps);
        List<List<CableShape.Ring>> subs = new ArrayList<>();
        List<CableShape.Box> boxes = new ArrayList<>();
        int missing = 0;
        for (Map.Entry<List<Long>, List<VoxelPart>> e : w.blocks.entrySet())
            for (VoxelPart vp : e.getValue()) {
                if (!mine.contains(vp)) continue;
                CablePart c = (CablePart) vp;
                if (c.shape == null) {
                    missing++;
                    continue;
                }
                CableShape.Slice sl = CableShape.decode(c.shape);
                if (sl == null) {
                    found.add(name + ": a stored slice doesn't decode");
                    return null;
                }
                double[] o = {e.getKey().get(0) * 16, e.getKey().get(1) * 16, e.getKey().get(2) * 16};
                for (List<CableShape.Ring> ch : sl.chains()) {
                    List<CableShape.Ring> moved = new ArrayList<>();
                    for (CableShape.Ring r : ch) moved.add(new CableShape.Ring(0, VoxelGeometry.add(r.c(), o), r.n(), r.b(), r.kind()));
                    subs.add(moved);
                }
                for (CableShape.Box b : sl.boxes()) boxes.add(new CableShape.Box(0, VoxelGeometry.add(b.lo(), o), VoxelGeometry.add(b.hi(), o), null, null));
            }
        // (glue: a stretch whose first ring is no other's last starts a chain)
        List<List<CableShape.Ring>> glued = new ArrayList<>();
        boolean[] used = new boolean[subs.size()];
        for (int i = 0; i < subs.size(); i++) {
            boolean follows = false;
            for (int j = 0; j < subs.size(); j++) follows |= j != i && same(last(subs.get(j)), subs.get(i).get(0));
            if (follows) continue;
            List<CableShape.Ring> g = new ArrayList<>(subs.get(i));
            used[i] = true;
            for (boolean more = true; more; ) {
                more = false;
                for (int j = 0; j < subs.size(); j++)
                    if (!used[j] && same(last(g), subs.get(j).get(0))) {
                        g.addAll(subs.get(j).subList(1, subs.get(j).size()));
                        used[j] = true;
                        more = true;
                        break;
                    }
            }
            glued.add(g);
        }
        for (int i = 0; i < used.length; i++)
            if (!used[i]) {
                found.add(name + ": a stored stretch joins no chain (a loop of seams?) at " + p(subs.get(i).get(0).c()));
                return null;
            }
        List<List<CableShape.Ring>> out = new ArrayList<>();
        boolean[] taken = new boolean[glued.size()];
        for (List<CableShape.Ring> ch : shape.chains()) {
            List<CableShape.Ring> q = null;
            String why = "";
            for (int g = 0; g < glued.size() && q == null; g++) {
                if (taken[g]) continue;
                List<CableShape.Ring> cand = new ArrayList<>();
                for (CableShape.Ring r : glued.get(g)) if (r.kind() != CableShape.SEAM) cand.add(r);
                if (cand.size() != ch.size()) {
                    why = "sizes " + cand.size() + " and " + ch.size();
                    continue;
                }
                boolean ok = true;
                for (int k = 0; k < ch.size() && ok; k++) {
                    ok = near(ch.get(k), cand.get(k));
                    if (!ok && DEBUG) for (int z = Math.max(0, k - 3); z <= Math.min(ch.size() - 1, k + 3); z++)
                        System.out.println("SHAPEDBG mismatch " + name + " " + z + " orig kind " + ch.get(z).kind() + " s " + ch.get(z).s() + " c " + p(ch.get(z).c()) + " b " + p(ch.get(z).b())
                            + " | stored kind " + cand.get(z).kind() + " c " + p(cand.get(z).c()) + " b " + p(cand.get(z).b()));
                    if (!ok) why = "ring " + k + " c " + p(ch.get(k).c()) + " n " + p(ch.get(k).n()) + " b " + p(ch.get(k).b()) + " stored c " + p(cand.get(k).c())
                        + " n " + p(cand.get(k).n()) + " b " + p(cand.get(k).b());
                }
                if (!ok) continue;
                taken[g] = true;
                q = new ArrayList<>();
                for (int k = 0; k < ch.size(); k++) q.add(new CableShape.Ring(ch.get(k).s(), cand.get(k).c(), cand.get(k).n(), cand.get(k).b(), ch.get(k).kind()));
            }
            if (q == null) {
                StringBuilder d = new StringBuilder();
                for (List<CableShape.Ring> g : glued) d.append(' ').append(g.size()).append('@').append(p(g.get(0).c()));
                found.add(name + ": a chain of " + ch.size() + " rings from " + p(ch.get(0).c()) + " doesn't come back from the slices (glued:" + d + "; "
                    + missing + " pieces without a slice; " + why + ")");
                return null;
            }
            out.add(q);
        }
        for (int g = 0; g < glued.size(); g++) if (!taken[g]) found.add(name + ": a stored stretch from " + p(glued.get(g).get(0).c()) + " is in no chain");
        for (CableShape.Box b : shape.boxes()) {
            int n = 0;
            for (CableShape.Box d : boxes) if (close(b.lo(), d.lo(), 0.5 / 64 + 1e-9) && close(b.hi(), d.hi(), 0.5 / 64 + 1e-9)) n++;
            if (n != 1) found.add(name + ": a corner box at " + p(b.lo()) + " is stored " + n + " times");
        }
        if (boxes.size() != shape.boxes().size()) found.add(name + ": " + boxes.size() + " boxes stored for " + shape.boxes().size());
        if (missing > 0) found.add(name + ": " + missing + " pieces cut from the route store no shape");
        return new CableShape.Shape(out, shape.boxes(), shape.width(), shape.height());
    }

    /**
     * A device cutting each straight stretch of 4 voxels or more of c at its middle (two voxels out of it, as
     * DevicePlacer.cut), or (rnd given) anywhere in it, any length out of it:
     * each half keeps its share of c's shape (CablePart.shapeUnder), checked against the geometry, not the clip's own
     * arcs. Each half has a shape (unless the cut lies in a hung span); its rings are c's rings, unchanged and each kept
     * once, except its END caps at the cut, whose centres lie on the cut's plane; and every ring of c clear of the cut
     * (more than a voxel along the stretch from its middle, or off the stretch) is kept. Findings, or nothing.
     */
    static List<String> cutKeepsShape(CablePart c, String name, java.util.Random rnd) {
        List<String> found = new ArrayList<>();
        CableShape.Slice whole = CableShape.decode(c.shape);
        if (whole == null || c.isKnuckle() || whole.chains().isEmpty()) return found;
        int[] p = c.points;
        double run = 0, reach = 2.5;   // (a centre lies at most half the thickest cable off its line)
        for (int k = 0; k + 5 < p.length; k += 3) {
            int a = p[k] != p[k + 3] ? 0 : p[k + 1] != p[k + 4] ? 1 : 2, d = Math.abs(p[k + 3 + a] - p[k + a]), dir = Integer.signum(p[k + 3 + a] - p[k + a]);
            // (cut out: half voxels either side of m, at least a voxel left at each end)
            int half = rnd == null || d < 4 ? 1 : 1 + rnd.nextInt((d - 2) / 2), mid = rnd == null || d < 4 ? d / 2 : 1 + half + rnd.nextInt(d - 1 - 2 * half);
            int m = p[k + a] + dir * mid;
            double cutArc = run + mid;
            run += d;
            if (d < 4) continue;
            boolean hung = false;
            for (CablePart.Drawn dr : c.drawn()) hung |= dr.s0() < cutArc + half && dr.s1() > cutArc - half;
            if (hung) continue;
            int[] first = java.util.Arrays.copyOf(p, k + 6), second = java.util.Arrays.copyOfRange(p, k, p.length);
            first[k + 3 + a] = m - dir * half;
            second[a] = m + dir * half;
            List<CableShape.Ring> kept = new ArrayList<>();
            int fallback = 0;
            for (int h = 0; h < 2; h++) {
                CableShape.Slice sl = CableShape.decode(c.shapeUnder(new CablePart(c.tier, c.spec, c.face, h == 0 ? first : second)));
                double plane = h == 0 ? m - dir * half : m + dir * half;
                if (sl == null) {   // (fine where c's rings don't cross the cut's plane: nothing of c's own lies there)
                    boolean crosses = false;
                    for (List<CableShape.Ring> wc : whole.chains())
                        for (int i = 1; i < wc.size(); i++) {
                            double u = wc.get(i - 1).c()[a] - plane, v = wc.get(i).c()[a] - plane;
                            crosses |= u * v < -1e-9 && onStretch(wc.get(i - 1), p, k, a, reach) && onStretch(wc.get(i), p, k, a, reach);
                        }
                    if (crosses) found.add(name + ": a cut half has no shape, though c's rings cross the cut there");
                    fallback++;
                    continue;
                }
                for (List<CableShape.Ring> ch : sl.chains())
                    for (CableShape.Ring r : ch) {
                        if (r.kind() == CableShape.END && Math.abs(r.c()[a] - plane) < 0.02) {   // (the cut's cap: square on the plane)
                            if (Math.abs(r.n()[a]) > 0.01 || Math.abs(r.b()[a]) > 0.01) found.add(name + ": a cut's cap lies askew, at " + p(r.c()));
                            continue;
                        }
                        CableShape.Ring o = null;
                        for (List<CableShape.Ring> wc : whole.chains()) for (CableShape.Ring w : wc) if (same(w, r) && w.kind() == r.kind()) o = w;
                        if (o == null) found.add(name + ": a cut half has a ring c hasn't, or a cap off the cut's plane, at " + p(r.c()));
                        else kept.add(o);
                    }
            }
            for (CableShape.Ring o : kept) if (kept.stream().filter(x -> x == o).count() > 1) {
                found.add(name + ": both cut halves keep a ring");
                break;
            }
            for (List<CableShape.Ring> wc : whole.chains())
                for (CableShape.Ring w : wc) {
                    boolean clear = !onStretch(w, p, k, a, reach) || Math.abs(w.c()[a] - m) > half + 1e-6;
                    if (clear && fallback == 0 && kept.stream().noneMatch(x -> x == w)) found.add(name + ": the cut halves lose a ring clear of the cut, at " + p(w.c()));
                }
        }
        return found;
    }

    /** The CAD checker over every block the lay went through, drawn whole: what it finds that isn't among the parts that
     *  were there before. */
    static List<String> checked(RestPreviewTest.World w, List<CablePart> cps) {
        Set<Object> mine = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        mine.addAll(cps);
        List<String> out = new ArrayList<>();
        for (Map.Entry<List<Long>, List<VoxelPart>> e : w.blocks.entrySet()) {
            if (e.getValue().stream().noneMatch(mine::contains)) continue;
            Set<String> old = new java.util.HashSet<>();
            for (org.erisia.cad.Checker.Issue is : org.erisia.cad.Checker.check(VoxelGeometry.model(e.getValue().stream().filter(q -> !mine.contains(q)).toList(), null)))
                old.add(is.rule());
            List<VoxelPart> parts = old.isEmpty() ? e.getValue() : e.getValue().stream().filter(mine::contains).toList();
            for (org.erisia.cad.Checker.Issue is : org.erisia.cad.Checker.check(VoxelGeometry.model(parts, null)))
                // (a short riser's foot lies in the corner box its neighbour draws, and its glue against that box: the
                // checker looks for what holds the glue within one piece)
                if (!is.rule().equals("connected") || !is.toString().contains("rest pad") || !gluedToRoute(parts, mine))
                    out.add("checker, block " + e.getKey() + ": " + is.toString().replaceAll("@[0-9a-f]+", ""));
        }
        return out;
    }

    /** Does every rest pad of the route in a block lie against something else of the route, whichever piece draws it? */
    private static boolean gluedToRoute(List<VoxelPart> parts, Set<Object> mine) {
        List<org.erisia.cad.Solid> route = VoxelGeometry.model(parts, null).solids.stream().filter(q -> mine.contains(q.body)).toList();
        for (org.erisia.cad.Solid q : route) q.body = mine;
        return route.stream().filter(q -> "rest pad".equals(q.name)).allMatch(pad -> route.stream().filter(q -> !"rest pad".equals(q.name)).anyMatch(q -> {
            org.erisia.cad.Model two = new org.erisia.cad.Model();
            two.solids.addAll(List.of(pad, q));
            return org.erisia.cad.Checker.check(two).stream().noneMatch(is -> is.rule().equals("connected"));
        }));
    }

    /**
     * Where the route turns over an edge with room for it, the cable goes round: a quarter turn of rings about the edge,
     * their centres half the height off it, evenly turned, their inner side on the edge. Room: each run is as
     * long as the cable is thick, or half as wide (a climb over a cable of its own size: Baughn 2026-12-03, the stripes
     * curve round the knee), no span hangs within twice the cable's size, and the turn is a bend alone. Returns how many there were.
     */
    static int knees(CableShape.Shape shape, List<CableRouter.Step> steps, List<CableHang.Hang> hangs, String name, List<String> found) {
        List<CableShape.Seg> segs = CableShape.segments(steps, shape.width(), shape.height());
        double room = 2 * Math.max(shape.width(), shape.height()), least = Math.max(shape.height(), shape.width() / 2);
        int n = 0;
        for (int i = 1; i < segs.size(); i++) {
            CableShape.Seg a = segs.get(i - 1), b = segs.get(i);
            double s = b.s0();
            if (!b.convexBefore() || a.s1() - a.s0() < least - 1e-9 || b.s1() - b.s0() < least - 1e-9) continue;
            if (Math.abs(VoxelGeometry.dot(a.t(), b.t())) > 0.5 || VoxelGeometry.dist(a.t(), b.n()) > 1e-6 || VoxelGeometry.dot(a.n(), b.t()) > -0.5) continue;
            if (hangs.stream().anyMatch(h -> h.from() < s + room && h.to() > s - room)) continue;
            List<CableShape.Ring> at = new ArrayList<>();
            for (List<CableShape.Ring> c : shape.chains()) for (CableShape.Ring r : c) if (Math.abs(r.s() - s) < 1e-9) at.add(r);
            // (the next corner's box, a roll's, holds this one too)
            if (at.isEmpty() && shape.boxes().stream().anyMatch(q -> Math.abs(q.s() - s) > 1e-9 && within(q, b.p0(), 1e-6))) continue;
            n++;
            if (at.size() < 5) {
                found.add(name + ": a knee of " + at.size() + " rings at s " + s);
                continue;
            }
            // (the edge: the corner's point, an odd width half a voxel to the high side)
            double[] edge = VoxelGeometry.add(b.p0(), CableShape.shift(a, shape.height()));
            for (int k = 0; k < at.size(); k++) {
                CableShape.Ring r = at.get(k);
                double ang = k == 0 ? 0 : Math.toDegrees(Math.acos(Math.min(1, VoxelGeometry.dot(at.get(k - 1).n(), r.n()))));
                double[] in = VoxelGeometry.sub(r.at(0, -shape.height() / 2), edge);
                if (len(in) > 0.02 || ang > 20) {
                    found.add(name + ": a knee not round its edge at s " + s + ", ring " + k + ": " + p(r.c()) + String.format(", inner side %.2f off it, turned %.0f°", len(in), ang));
                    break;
                }
            }
            if (VoxelGeometry.dist(at.get(0).n(), a.n()) > 1e-3 || VoxelGeometry.dist(at.get(at.size() - 1).n(), b.n()) > 1e-3) found.add(name + ": a knee short of a quarter turn at s " + s);
        }
        return n;
    }

    /** Ring w's centre lies by the stretch from point k along axis a (within reach of its line, between its ends). */
    static boolean onStretch(CableShape.Ring w, int[] p, int k, int a, double reach) {
        double off = 0;
        for (int x = 0; x < 3; x++) if (x != a) off = Math.max(off, Math.abs(w.c()[x] - p[k + x]));
        return off <= reach && w.c()[a] >= Math.min(p[k + a], p[k + 3 + a]) - 1e-6 && w.c()[a] <= Math.max(p[k + a], p[k + 3 + a]) + 1e-6;
    }

    static CableShape.Ring last(List<CableShape.Ring> c) {
        return c.get(c.size() - 1);
    }

    /** Exactly the same ring (a seam both pieces store). */
    static boolean same(CableShape.Ring a, CableShape.Ring b) {
        return java.util.Arrays.equals(a.c(), b.c()) && java.util.Arrays.equals(a.n(), b.n()) && java.util.Arrays.equals(a.b(), b.b());
    }

    /** Ring a as stored (b): within half a stored unit. */
    static boolean near(CableShape.Ring a, CableShape.Ring b) {
        return close(a.c(), b.c(), 0.5 / 64 + 1e-9) && close(a.n(), b.n(), 0.5 / 4096 + 1e-9) && close(a.b(), b.b(), 0.5 / 4096 + 1e-9);
    }

    static boolean close(double[] a, double[] b, double tol) {
        for (int k = 0; k < 3; k++) if (Math.abs(a[k] - b[k]) > tol) return false;
        return true;
    }

    /**
     * Outer corners inside a block whose corner lies on a block boundary (OuterCornerBoundaryTest's cases: the cable rolls
     * over the edge and goes on the same way, or leaves across it), widths 1..4: the shape holds together (a roll's corner
     * box has volume, the runs meet it over their whole section), every piece stores its slice, and they come back as
     * the shape.
     */
    @Test
    void outerCornersOnABlockBoundary() {
        List<String> found = new ArrayList<>(), known = new ArrayList<>();
        long y = OuterCornerBoundaryTest.Y, z = OuterCornerBoundaryTest.Z;
        java.util.Set<List<Integer>> sizes = new java.util.LinkedHashSet<>();
        for (int i = 0; i < CablePart.TIERS.length; i++) {
            CablePart.Tier t = CablePlacer.tierOf(i, null);
            sizes.add(List.of(t.width(), t.height()));
        }
        for (List<Integer> wh : sizes)
            for (int sign : new int[]{1, -1})
                for (int a = 0; a < 4; a++)
                    for (int b = 0; b < 4; b++) {
                        if (a / 2 == b / 2) continue;
                        int ax = a / 2 == 0 ? 1 : 2;
                        for (int leave = 0; leave < 3; leave++) {
                            long[] nx = {32 + 16 * sign, y, z};
                            if (leave > 0) {
                                nx = new long[]{32, y, z};
                                nx[ax] += leave == 1 ? 16 : -16;
                            }
                            List<CableRouter.Step> steps = List.of(new CableRouter.Step(32 - 16 * sign, y, z, a, false),
                                new CableRouter.Step(32, y, z, a, false), new CableRouter.Step(32, y, z, b, true),
                                new CableRouter.Step(nx[0], nx[1], nx[2], b, false));
                            int w = wh.get(0), h = wh.get(1);
                            String name = (sign > 0 ? "+x" : "-x") + " leave " + leave + " " + w + "x" + h + " faces " + a + " -> " + b;
                            // (what both runs rest on: the layer under each, as wide as its boxes)
                            CableRouter.Space supports = supports(steps, w);
                            CableShape.Shape shape = CableShape.of(steps, w, h, List.of(), supports);
                            List<CableRouter.Piece> pieces = CableRouter.pieces(steps, w, h);
                            List<CableShape.Slice> slices = CableShape.slices(shape, pieces);
                            RestPreviewTest.World pw = new RestPreviewTest.World();
                            List<CablePart> cps = new ArrayList<>();
                            for (int i = 0; i < pieces.size(); i++) {
                                CableRouter.Piece pc = pieces.get(i);
                                CablePart c = pc.face() < 0 ? CablePart.knuckle(0, null, pc.points()[0], pc.points()[1], pc.points()[2]) : new CablePart(0, null, pc.face(), pc.points());
                                c.shape = CableShape.encode(slices.get(i), pc.bx(), pc.by(), pc.bz());
                                pw.at(pc.bx(), pc.by(), pc.bz()).add(c);
                                cps.add(c);
                            }
                            List<String> bad = new ArrayList<>(check(shape, steps, List.of(), null, supports, false));
                            CableShape.Shape back = reassembled(shape, pw, cps, bad, name);
                            if (back != null) for (String f : check(back, steps, List.of(), null, supports, false, true)) bad.add("stored: " + f);
                            // known gaps, where the two sections touch corner to corner and no box over both can keep clear of
                            // the supports (the pieces' corner stubs fill the square beside both instead): a 1-wide roll
                            // between faces 1 and 3 meets along an edge, and a bend's box reaches into the next run's support
                            boolean roll = w == 1 && leave == 0 && (a == 1 && b == 3 || a == 3 && b == 1);
                            for (String f : bad)
                                (roll && f.contains(ROLL_EDGE) || leave > 0 && f.contains("corner box in a blocked voxel") ? known : found).add(name + ": " + f);
                        }
                    }
        if (!known.isEmpty()) System.out.println("CableShapeTest: known gaps, " + known.size() + " findings:\n" + String.join("\n", known));
        org.junit.jupiter.api.Assertions.assertTrue(found.isEmpty(), found.size() + " findings:\n" + String.join("\n", found.subList(0, Math.min(20, found.size()))));
    }

    /** A hung span landing just before a corner the shape boxes (a 4 x 2 cable turning on the floor onto a run a voxel long, too short
     *  for its mitre): the box takes the landing; the chain doesn't run back to meet it. */
    @Test
    void aHangLandingJustBeforeABoxedCorner() {
        List<String> found = new ArrayList<>();
        for (double land : new double[]{19, 18.5, 18}) {
            List<CableRouter.Step> steps = List.of(new CableRouter.Step(0, 0, 0, 0, false), new CableRouter.Step(20, 0, 0, 0, false),
                new CableRouter.Step(20, 0, 1, 0, false));
            List<double[]> pts = new ArrayList<>(), nrm = new ArrayList<>(), tan = new ArrayList<>();
            for (double x = 10; x <= land + 1e-9; x += (land - 10) / 6) {
                pts.add(new double[]{x, 0, 0});
                nrm.add(new double[]{0, 1, 0});
                tan.add(new double[]{1, 0, 0});
            }
            CableHang.Hang h = new CableHang.Hang(10, land, pts, nrm, tan);
            CableShape.Shape shape = CableShape.of(steps, 4, 2, List.of(h), null);
            org.junit.jupiter.api.Assertions.assertFalse(shape.boxes().isEmpty(), "the turn is boxed");
            for (String f : check(shape, steps, List.of(h), null, new RestPreviewTest.World(), false)) found.add("landing at " + land + ": " + f);
        }
        org.junit.jupiter.api.Assertions.assertTrue(found.isEmpty(), String.join("\n", found));
    }

    /**
     * todo #709 (AdventurAgent, glue1204 791 281 1): a cable up beside a thin pipe that turns at the top, off the riser,
     * onto 2 voxels of air along the pipe. The turn is a bend and a quarter roll at once: hung, the stub was a sag twisted
     * a quarter turn in 2 voxels, with a jagged knee. It is drawn as routed: the riser straight to its top, a corner box,
     * the stub level.
     */
    @Test
    void aStubOffARisersTopBesideAThinPipe() {
        List<String> found = new ArrayList<>();
        for (int tier : new int[]{0, 1, 2, 3}) {
            RestPreviewTest.World w = new RestPreviewTest.World();
            RestPreviewTest.floor(w, -1, 4, -1, 2);
            for (int x = -1; x <= 4; x++) w.at(x, 0, 0).add(new PipePart(0, new int[]{0, 8, 8, 16, 8, 8}));
            Object[] l = RestPreviewTest.laid(w.copy(), tier, new long[]{18, 0, 28}, new long[]{16, 10, 10}, true);
            org.junit.jupiter.api.Assertions.assertEquals(4, l.length, "routed: " + l[1]);
            @SuppressWarnings("unchecked") List<CableRouter.Step> steps = (List<CableRouter.Step>) l[2];
            @SuppressWarnings("unchecked") List<CablePart> cps = (List<CablePart>) l[3];
            // (the lab's cell: the riser on face 2 from 2 0 10 up, the stub from its top at y 10 to the block's face)
            org.junit.jupiter.api.Assertions.assertTrue(cps.stream().anyMatch(c -> java.util.Arrays.equals(c.points, new int[]{2, 0, 10, 2, 11, 10}))
                && cps.stream().anyMatch(c -> java.util.Arrays.equals(c.points, new int[]{2, 10, 10, 0, 10, 10})), "the lab's riser and stub: " + steps);
            CablePart.Tier t = CablePlacer.tierOf(tier, null);
            RouteKind kind = RouteKind.cable("cable/" + t.name(), t.width(), t.height());
            boolean was = Rests.enabled;
            Rests.enabled = true;
            List<CableHang.Hang> hangs;
            CableShape.Shape shape;
            try {
                double[] air = CableHang.spans(CableHang.route(w, kind, steps)).stream().reduce((a, b) -> b).orElseThrow();
                org.junit.jupiter.api.Assertions.assertArrayEquals(new double[]{28, 30}, air, 1e-9, "the stub is in the air");
                hangs = CableHang.hangs(w, kind, steps);
                shape = CableShape.of(steps, kind, w);
            } finally {
                Rests.enabled = was;
            }
            String name = t.name();
            for (String bad : check(shape, steps, hangs, boxes((RestPreviewTest.World) l[0], cps), w, true)) found.add(name + ": " + bad);
            reassembled(shape, (RestPreviewTest.World) l[0], cps, found, name);
            for (CableShape.Ring r : shape.rings()) {
                double[] up = {0, 1, 0};
                if (r.s() > 28 + 1e-6 && (Math.abs(r.c()[1] - 10 - t.height() / 2.0) > 1e-6 || VoxelGeometry.dist(r.n(), up) > 1e-6))
                    found.add(name + ": the stub isn't level at s " + r.s() + ": c " + p(r.c()) + " n " + p(r.n()));
                if (r.s() > 24 + 1e-6 && r.s() < 28 - 1e-6 && VoxelGeometry.dist(r.n(), new double[]{0, 0, 1}) > 1e-6)
                    found.add(name + ": the riser isn't straight at s " + r.s() + ": n " + p(r.n()));
            }
        }
        org.junit.jupiter.api.Assertions.assertTrue(found.isEmpty(), String.join("\n", found));
    }

    /**
     * Two hung spans meeting exactly at a corner (#770): the joint is mitred between the way the first lands and the way
     * the second leaves, not from the run before the corner. The first lands along the run after the corner (+z); the
     * second goes on the same way (the joint square across it), or leaves as the run before came (+x).
     */
    @Test
    void hangsAdjoiningAtACorner() {
        List<CableRouter.Step> steps = List.of(new CableRouter.Step(-20, 0, 0, 0, false), new CableRouter.Step(0, 0, 0, 0, false), new CableRouter.Step(0, 0, 20, 0, false));
        double[] x = {1, 0, 0}, z = {0, 0, 1}, up = {0, 1, 0};
        for (double[] leaves : new double[][]{z, x}) {
            // (a quarter turn of radius 6 from +x to +z, ending at the corner)
            List<double[]> p1 = new ArrayList<>(), n1 = new ArrayList<>(), t1 = new ArrayList<>();
            for (int i = 0; i <= 12; i++) {
                double a = Math.PI / 2 * i / 12;
                p1.add(new double[]{6 * Math.sin(a) - 6, 0, -6 * Math.cos(a)});
                n1.add(up);
                t1.add(new double[]{Math.cos(a), 0, Math.sin(a)});
            }
            List<double[]> p2 = new ArrayList<>(), n2 = new ArrayList<>(), t2 = new ArrayList<>();
            for (int i = 0; i <= 6; i++) {
                p2.add(VoxelGeometry.scale(leaves, i));
                n2.add(up);
                t2.add(leaves);
            }
            CableShape.Shape shape = CableShape.of(steps, 2, 1, List.of(new CableHang.Hang(8, 20, p1, n1, t1), new CableHang.Hang(20, 26, p2, n2, t2)), null);
            List<CableShape.Ring> at = shape.rings().stream().filter(r -> Math.abs(r.s() - 20) < 1e-9).toList();
            org.junit.jupiter.api.Assertions.assertEquals(1, at.size(), "one ring at the joint");
            double[] mid = VoxelGeometry.unit(VoxelGeometry.add(z, leaves));
            org.junit.jupiter.api.Assertions.assertEquals(0, VoxelGeometry.dot(at.get(0).b(), mid), 1e-9, "the joint on the bisector of the two spans: b " + p(at.get(0).b()));
            org.junit.jupiter.api.Assertions.assertEquals(leaves == z ? 1 : Math.sqrt(2), len(at.get(0).b()), 1e-9, "stretched to meet both");
        }
    }

    /**
     * Spans that land just round a corner, on little to land on, and hang on from there: a drop onto a strip of floor 2 to
     * 6 voxels long, with a gap after it, and a bridge up against a wall as short. Judged by the route's normals, not the
     * drawn ones (#709's cause), a curve was let through that bent onto the strip tighter than the cable is thick: its
     * inner side folded.
     */
    @Test
    void spansLandingRoundACornerDontFold() {
        List<String> found = new ArrayList<>();
        int hung = 0;
        for (int tier : new int[]{0, 1, 2, 3, 5})
            for (int land = 2; land <= 6; land += 2)
                for (int gap : new int[]{8, 16})
                    for (boolean drop : new boolean[]{true, false}) {
                        CablePart.Tier t = CablePlacer.tierOf(tier, null);
                        RouteKind kind = RouteKind.cable("cable/" + t.name(), t.width(), t.height());
                        int far = land + gap + 20;
                        // (the corner at x 0, y 0: down the wall x < 0 and off its foot onto the strip along +x; or along
                        // +x off a floor's edge onto the wall x > 0 and up it)
                        CableRouter.Space sp = drop
                            ? solid(new long[]{0, -8, 0, land, 0, 16}, new long[]{-8, gap, 0, 0, gap + 40, 16}, new long[]{land + gap, -8, 0, land + gap + 40, 0, 16})
                            : solid(new long[]{0, -8, 0, 8, land, 16}, new long[]{-gap - 40, -8, 0, -gap, 0, 16}, new long[]{0, land + gap, 0, 8, land + gap + 40, 16});
                        List<CableRouter.Step> steps = drop
                            ? List.of(new CableRouter.Step(0, gap + 20, 8, 4, false), new CableRouter.Step(0, 0, 8, 4, false), new CableRouter.Step(0, 0, 8, 0, false),
                                new CableRouter.Step(far, 0, 8, 0, false))
                            : List.of(new CableRouter.Step(-gap - 20, 0, 8, 0, false), new CableRouter.Step(0, 0, 8, 0, false), new CableRouter.Step(0, 0, 8, 5, false),
                                new CableRouter.Step(0, far, 8, 5, false));
                        String name = t.name() + (drop ? " dropping" : " bridging") + " onto " + land + " voxels, gaps " + gap;
                        CableRouter.Step s0 = steps.get(0), s1 = steps.get(3);
                        SurfaceRouter.Replay rp = SurfaceRouter.replay(sp, kind, new CableRouter.End(s0.x(), s0.y(), s0.z(), s0.attach(), -1), List.of(),
                            new CableRouter.End(s1.x(), s1.y(), s1.z(), s1.attach(), -1), steps);
                        if (!rp.ok()) {   // (a thermal cable needs more floor than 2 voxels to turn onto)
                            org.junit.jupiter.api.Assertions.assertTrue(land < t.height(), name + ": no route the router would take: " + rp);
                            continue;
                        }
                        List<CableHang.Hang> hangs = CableHang.hangs(sp, kind, steps);
                        hung += hangs.size();
                        for (String bad : check(CableShape.of(steps, kind, sp), steps, hangs, null, sp, false)) found.add(name + ": " + bad);
                    }
        org.junit.jupiter.api.Assertions.assertTrue(hung > 60, "spans hung: " + hung);
        org.junit.jupiter.api.Assertions.assertTrue(found.isEmpty(), found.size() + " findings:\n" + String.join("\n", found.subList(0, Math.min(20, found.size()))));
    }

    /** A space of solid boxes {x0 y0 z0 x1 y1 z1}. */
    static CableRouter.Space solid(long[]... boxes) {
        return new CableRouter.Space() {
            public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                for (long[] q : boxes) if (x0 < q[3] && q[0] < x1 && y0 < q[4] && q[1] < y1 && z0 < q[5] && q[2] < z1) return true;
                return false;
            }

            public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
                for (long[] q : boxes) if (x0 >= q[0] && x1 <= q[3] && y0 >= q[1] && y1 <= q[4] && z0 >= q[2] && z1 <= q[5]) return true;
                return false;
            }
        };
    }

    /** A space whose blocked voxels are the layer each run of steps (corners skipped) rests on (one voxel behind its face, as wide as its
     *  boxes: an odd width half a voxel more on the high side). */
    static CableRouter.Space supports(List<CableRouter.Step> steps, int width) {
        List<long[]> layers = new ArrayList<>();
        for (int i = 1; i < steps.size(); i++) {
            CableRouter.Step a = steps.get(i - 1), b = steps.get(i);
            int d = CableRouter.dirOf(a, b);
            if (d < 0) continue;
            int[] n = CableRouter.DV[CableRouter.reverse(b.attach())];
            int na = n[0] != 0 ? 0 : n[1] != 0 ? 1 : 2, ta = CableRouter.DV[d][0] != 0 ? 0 : CableRouter.DV[d][1] != 0 ? 1 : 2, ca = 3 - na - ta;
            long[] pa = {a.x(), a.y(), a.z()}, pb = {b.x(), b.y(), b.z()};
            long[] box = new long[6];
            box[ta] = Math.min(pa[ta], pb[ta]);
            box[3 + ta] = Math.max(pa[ta], pb[ta]);
            box[ca] = pa[ca] - width / 2;
            box[3 + ca] = pa[ca] + width - width / 2;
            int sgn = n[na];
            box[na] = sgn > 0 ? pa[na] - 1 : pa[na];
            box[3 + na] = box[na] + 1;
            layers.add(box);
        }
        return new CableRouter.Space() {
            public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                for (long[] q : layers)
                    if (x0 < q[3] && q[0] < x1 && y0 < q[4] && q[1] < y1 && z0 < q[5] && q[2] < z1) return true;
                return false;
            }

            public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
                return blocked(x0, y0, z0, x1, y1, z1);
            }
        };
    }

    /** The laid pieces' boxes in world voxels {x0 y0 z0 x1 y1 z1}. */
    static List<double[]> boxes(RestPreviewTest.World w, List<CablePart> cps) {
        Set<Object> mine = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        mine.addAll(cps);
        List<double[]> out = new ArrayList<>();
        for (Map.Entry<List<Long>, List<VoxelPart>> e : w.blocks.entrySet())
            for (VoxelPart p : e.getValue())
                if (mine.contains(p))
                    for (int[] b : ((CablePart) p).boxes())
                        out.add(new double[]{e.getKey().get(0) * 16 + b[0], e.getKey().get(1) * 16 + b[1], e.getKey().get(2) * 16 + b[2],
                            e.getKey().get(0) * 16 + b[3], e.getKey().get(1) * 16 + b[4], e.getKey().get(2) * 16 + b[5]});
        return out;
    }

    /** What is wrong with the shape (the first few of each kind), or nothing. */
    static List<String> check(CableShape.Shape shape, List<CableRouter.Step> steps, List<CableHang.Hang> hangs, List<double[]> boxes,
                              CableRouter.Space space, boolean rests) {
        return check(shape, steps, hangs, boxes, space, rests, false);
    }

    /** ... stored: as the pieces store it, rounded (frames to 1/4096, centres to 1/64 voxel): frames unit and square
     *  within 1e-3, corners going back or off a box's face by up to 0.02 voxel (a knee's inner side, of no width, comes
     *  out a hair either way). */
    static List<String> check(CableShape.Shape shape, List<CableRouter.Step> steps, List<CableHang.Hang> hangs, List<double[]> boxes,
                              CableRouter.Space space, boolean rests, boolean stored) {
        double tol = stored ? 1e-3 : 1e-6, give = stored ? 0.02 : 1e-6;
        List<String> bad = new ArrayList<>();
        double total = 0;
        for (int i = 1; i < steps.size(); i++) {
            CableRouter.Step a = steps.get(i - 1), b = steps.get(i);
            total += Math.abs(b.x() - a.x()) + Math.abs(b.y() - a.y()) + Math.abs(b.z() - a.z());
        }
        // (from end to end: a chain's end ring, or a corner box holding the route's end; one box may hold two corners and
        // the short run between them)
        double first = Double.MAX_VALUE, last = -Double.MAX_VALUE;
        CableRouter.Step e0 = steps.get(0), e1 = steps.get(steps.size() - 1);
        for (List<CableShape.Ring> c : shape.chains()) {
            first = Math.min(first, c.get(0).s());
            last = Math.max(last, c.get(c.size() - 1).s());
        }
        for (CableShape.Box b : shape.boxes()) {
            if (within(b, new double[]{e0.x(), e0.y(), e0.z()}, 1e-6)) first = 0;
            if (within(b, new double[]{e1.x(), e1.y(), e1.z()}, 1e-6)) last = total;
        }
        if (first > 1e-6 || last < total - 1e-6) bad.add(String.format("covers s %.2f..%.2f of 0..%.2f", first, last, total));
        int folds = 0, kinks = 0, frames = 0, outside = 0, blocked = 0, order = 0, shortChain = 0, butts = 0;
        for (List<CableShape.Ring> rs : shape.chains()) {
            if (rs.size() < 2 && shortChain++ < 2) bad.add("a chain of one ring at " + p(rs.get(0).c()));
            for (int i = 0; i < rs.size(); i++) {
                CableShape.Ring r = rs.get(i);
                if (i > 0 && r.s() < rs.get(i - 1).s() - 1e-6 && order++ < 2) bad.add(String.format("s goes back at ring %d: %.2f after %.2f", i, r.s(), rs.get(i - 1).s()));
                if (r.kind() == CableShape.SMOOTH || r.kind() == CableShape.END || r.kind() == CableShape.BUTT) {
                    double ln = len(r.n()), lb = len(r.b()), nb = VoxelGeometry.dot(r.n(), r.b());
                    if ((Math.abs(ln - 1) > tol || Math.abs(lb - 1) > tol || Math.abs(nb) > tol) && frames++ < 2)
                        bad.add(String.format("frame not square/unit at ring %d at %s (|n| %.3f |b| %.3f n.b %.3f)", i, p(r.c()), ln, lb, nb));
                } else if ((len(r.n()) > CableShape.MAX_STRETCH + 1e-6 || len(r.b()) > CableShape.MAX_STRETCH + 1e-6) && frames++ < 2)
                    bad.add("mitre stretched past the cap at ring " + i);
                if (r.kind() == CableShape.BUTT) {
                    // (flush on a corner box: its centre on one of the box's faces, and its whole section on that face, so
                    // the two meet over an area, not along an edge)
                    boolean on = false, held = false;
                    for (CableShape.Box b : shape.boxes())
                        if (onFace(b, r.c())) {
                            on = true;
                            boolean all = true;
                            for (double[] q : shape.corners(r)) all &= within(b, q, give + 1e-6);
                            held |= all;
                        }
                    if (!on && butts++ < 2) bad.add("a chain ends on no corner box at " + p(r.c()));
                    else if (!held && butts++ < 2) bad.add("a chain's end reaches past the face of its corner box at " + p(r.c()));
                }
                if (r.kind() == CableShape.SMOOTH && i > 0 && i + 1 < rs.size()) {
                    double[] d0 = VoxelGeometry.sub(r.c(), rs.get(i - 1).c()), d1 = VoxelGeometry.sub(rs.get(i + 1).c(), r.c());
                    if (len(d0) > 1e-6 && len(d1) > 1e-6) {
                        double ang = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, VoxelGeometry.dot(d0, d1) / len(d0) / len(d1)))));
                        if (ang > 35 && kinks++ < 3) bad.add(String.format("kink %.0f° at smooth ring %d at %s", ang, i, p(r.c())));
                    }
                }
            }
            for (int i = 0; i + 1 < rs.size(); i++) {
                double[][] a = shape.corners(rs.get(i)), b = shape.corners(rs.get(i + 1));
                double[] d = VoxelGeometry.sub(rs.get(i + 1).c(), rs.get(i).c());
                if (len(d) > 1e-6)
                    for (int k = 0; k < 4; k++)
                        if (VoxelGeometry.dot(VoxelGeometry.sub(b[k], a[k]), d) < -give * len(d) && folds++ < 3) {
                            bad.add(String.format("folds back between rings %d and %d at %s", i, i + 1, p(rs.get(i).c())));
                            break;
                        }
                boolean hung = false;
                double sm = (rs.get(i).s() + rs.get(i + 1).s()) / 2;
                for (CableHang.Hang h : hangs) hung |= sm > h.from() + 1e-6 && sm < h.to() - 1e-6;
                for (double u : new double[]{0.05, 0.5, 0.95})
                    for (int k = 0; k < 5; k++) {
                        // (the corners pulled in a little, and the centre)
                        // (over a hung span the top corners as they are, not given: that put them up to 0.15 voxel above a thin cable)
                        double[] q = new double[3], mid = VoxelGeometry.lerp(rs.get(i).c(), rs.get(i + 1).c(), u);
                        for (int c = 0; c < 3; c++) {
                            double ctr = rs.get(i).c()[c] * (1 - u) + rs.get(i + 1).c()[c] * u;
                            double cor = k == 4 ? ctr : a[k][c] * (1 - u) + b[k][c] * u;
                            q[c] = ctr + (cor - ctr) * 0.9;
                        }
                        if (!hung) {
                            if (boxes != null && !inside(boxes, q) && outside++ < 3) bad.add(String.format("outside the laid boxes between rings %d and %d at %s", i, i + 1, p(q)));
                        } else if (inBlocked(space, rests, q, VoxelGeometry.dot(VoxelGeometry.sub(q, mid), rs.get(i).n()) > 1e-6 ? null : rs.get(i).n()) && blocked++ < 3)
                            bad.add(String.format("hung span in a blocked voxel between rings %d and %d at %s", i, i + 1, p(q)));
                    }
            }
        }
        for (CableShape.Box b : shape.boxes()) {
            int flat = -1;
            for (int c = 0; c < 3; c++) if (b.hi()[c] - b.lo()[c] < 1e-6) flat = c;
            if (flat < 0) {
                for (int c = 0; c < 3; c++)
                    if (b.hi()[c] - b.lo()[c] < 0.5) {
                        bad.add("a corner box thinner than half a voxel at " + p(b.lo()) + " .. " + p(b.hi()));
                        break;
                    }
                continue;
            }
            // (flat: a roll over an edge with no clear side to reach into; the runs' ends on it must share an area)
            List<double[][]> ends = new ArrayList<>();
            for (List<CableShape.Ring> c : shape.chains())
                for (CableShape.Ring r : List.of(c.get(0), c.get(c.size() - 1)))
                    if (r.kind() == CableShape.BUTT && onFace(b, r.c())) ends.add(rect(shape.corners(r)));
            double area = ends.size() == 2 ? overlap(ends.get(0), ends.get(1), flat) : 0;
            if (area < 0.25) bad.add(String.format(ROLL_EDGE + " at %s (%d ends, %.2f voxels² shared)", p(b.lo()), ends.size(), area));
        }
        for (CableShape.Box b : shape.boxes())
            for (int k = 0; k < 9 && Math.min(b.hi()[0] - b.lo()[0], Math.min(b.hi()[1] - b.lo()[1], b.hi()[2] - b.lo()[2])) > 1e-6; k++) {
                // (a flat one isn't drawn)
                double[] q = new double[3];
                for (int c = 0; c < 3; c++) {
                    double mid = (b.lo()[c] + b.hi()[c]) / 2, cor = k == 8 ? mid : ((k >> c & 1) == 0 ? b.lo()[c] : b.hi()[c]);
                    q[c] = mid + (cor - mid) * 0.98;
                }
                // (a box may fill a corner the pieces' boxes leave notched, as a cable turning there would: but not into
                // anything else)
                if (inBlocked(space, rests, q, null) && blocked++ < 3) bad.add("corner box in a blocked voxel at " + p(q));
            }
        return bad;
    }

    /** A flat corner box's finding where the runs meet along an edge only (a known gap: OuterCornerBoundaryTest's
     *  width-1 rolls whose sections touch corner to corner, where neither way along the edge is clear). */
    static final String ROLL_EDGE = "a flat corner box whose runs meet along an edge only";

    /** The bounds {lo, hi} of points. */
    static double[][] rect(double[][] pts) {
        double[][] r = {{Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE}, {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE}};
        for (double[] q : pts)
            for (int c = 0; c < 3; c++) {
                r[0][c] = Math.min(r[0][c], q[c]);
                r[1][c] = Math.max(r[1][c], q[c]);
            }
        return r;
    }

    /** The area two bounds share across the plane normal to axis flat. */
    static double overlap(double[][] a, double[][] b, int flat) {
        double area = 1;
        for (int c = 0; c < 3; c++)
            if (c != flat) area *= Math.max(0, Math.min(a[1][c], b[1][c]) - Math.max(a[0][c], b[0][c]));
        return area;
    }

    /** Is q in box b, give allowed? */
    static boolean within(CableShape.Box b, double[] q, double give) {
        for (int c = 0; c < 3; c++) if (q[c] < b.lo()[c] - give || q[c] > b.hi()[c] + give) return false;
        return true;
    }

    /** Is q on a face of box b (and within it)? */
    static boolean onFace(CableShape.Box b, double[] q) {
        boolean within = true, face = false;
        for (int c = 0; c < 3; c++) {
            within &= q[c] >= b.lo()[c] - 1e-6 && q[c] <= b.hi()[c] + 1e-6;
            face |= Math.abs(q[c] - b.lo()[c]) < 1e-6 || Math.abs(q[c] - b.hi()[c]) < 1e-6;
        }
        return within && face;
    }

    /** Is q in a blocked voxel, and still when given a fifth of a voxel toward the body (normal n, or none if null: a hung
     *  span may sink that little into a landing it meets level)? */
    static boolean inBlocked(CableRouter.Space space, boolean rests, double[] q, double[] n) {
        boolean was = Rests.enabled;
        Rests.enabled = rests;
        try {
            // (itself too: given, a point just before a wall the cable ends against was in the wall)
            if (!space.blocked((long) Math.floor(q[0]), (long) Math.floor(q[1]), (long) Math.floor(q[2]), (long) Math.floor(q[0]) + 1, (long) Math.floor(q[1]) + 1, (long) Math.floor(q[2]) + 1)) return false;
            double[] nn = n == null ? new double[3] : VoxelGeometry.scale(n, 0.2 / len(n));
            long vx = (long) Math.floor(q[0] + nn[0]), vy = (long) Math.floor(q[1] + nn[1]), vz = (long) Math.floor(q[2] + nn[2]);
            return space.blocked(vx, vy, vz, vx + 1, vy + 1, vz + 1);
        } finally {
            Rests.enabled = was;
        }
    }

    static boolean inside(List<double[]> boxes, double[] q) {
        for (double[] b : boxes)
            if (q[0] >= b[0] - 1e-3 && q[0] <= b[3] + 1e-3 && q[1] >= b[1] - 1e-3 && q[1] <= b[4] + 1e-3 && q[2] >= b[2] - 1e-3 && q[2] <= b[5] + 1e-3)
                return true;
        return false;
    }

    static double len(double[] v) {
        return Math.sqrt(VoxelGeometry.dot(v, v));
    }

    static String p(double[] q) {
        return String.format("%.2f %.2f %.2f", q[0], q[1], q[2]);
    }
}
