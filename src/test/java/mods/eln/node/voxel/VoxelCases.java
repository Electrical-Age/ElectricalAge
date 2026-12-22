package mods.eln.node.voxel;

import java.util.ArrayList;
import java.util.List;

/**
 * Blocks of voxel parts for the geometry tests (board #44): every pipe tier x fitting x mode x orientation x route
 * shape, and cables of every tier and shape. Each case is what one block would hold.
 */
final class VoxelCases {
    private VoxelCases() {
    }

    record Case(String name, List<VoxelPart> parts) {
        @Override
        public String toString() {
            return name;
        }
    }

    static final String[] AXIS = {"x", "y", "z"};

    /** A point with axis a set to v, the others from c. */
    static int[] at(int[] c, int a, int v) {
        int[] p = c.clone();
        p[a] = v;
        return p;
    }

    static int[] cat(int[]... ps) {
        int n = 0;
        for (int[] p : ps) n += p.length;
        int[] out = new int[n];
        int i = 0;
        for (int[] p : ps) for (int v : p) out[i++] = v;
        return out;
    }

    /** Route shapes for a tier: straight, capped, bends, an S, off-centre. */
    static List<Case> routes(int tier) {
        String t = PipePart.TIER_NAME[tier];
        List<Case> out = new ArrayList<>();
        int[] c = {8, 8, 8};
        for (int a = 0; a < 3; a++) {
            out.add(new Case(t + " straight " + AXIS[a], List.of(new PipePart(tier, cat(at(c, a, 0), at(c, a, 16))))));
            out.add(new Case(t + " capped " + AXIS[a], List.of(new PipePart(tier, cat(at(c, a, 0), c)))));
            for (int b = 0; b < 3; b++)
                if (b != a)
                    out.add(new Case(t + " bend " + AXIS[a] + AXIS[b], List.of(new PipePart(tier, cat(at(c, a, 0), c, at(c, b, 16))))));
            int o = (a + 1) % 3;
            int[] p0 = at(c, a, 0), p1 = at(c, a, 6), p2 = at(p1, o, 12), p3 = at(p2, a, 16);
            out.add(new Case(t + " S " + AXIS[a] + AXIS[o], List.of(new PipePart(tier, cat(p0, p1, p2, p3)))));
            int[] off = at(at(c, o, 4), (a + 2) % 3, 12);
            out.add(new Case(t + " off-centre " + AXIS[a], List.of(new PipePart(tier, cat(at(off, a, 0), at(off, a, 16))))));
        }
        return out;
    }

    /** The outlets (3D values) across a pipe along axis a. */
    static int[] outlets(int a) {
        // 3D values: 0 down 1 up (y), 2 north 3 south (z), 4 west 5 east (x)
        return a == 0 ? new int[]{0, 1, 2, 3} : a == 1 ? new int[]{2, 3, 4, 5} : new int[]{0, 1, 4, 5};
    }

    /** Fittings: safety valves and sensors on straight pipes (middle, and near the block's edge), valves, adapters. */
    static List<Case> fittings(int tier) {
        String t = PipePart.TIER_NAME[tier];
        int bore = PipeSpec.ofTier(tier).grid();
        List<Case> out = new ArrayList<>();
        for (int a = 0; a < 3; a++)
            for (int outlet : outlets(a))
                for (int pos : new int[]{4, 8, 12}) {
                    // the pipe along a, its centre line at pos on the outlet's axis (lattice points 4, 8, 12, as
                    // VoxelNode.addSafetyValveNear and addSensorNear place them; cut-off boxes are refused there too)
                    int[] c = {8, 8, 8};
                    int oa = outlet / 2 == 0 ? 1 : outlet / 2 == 1 ? 2 : 0;
                    c[oa] = pos;
                    PipePart pipe = new PipePart(tier, cat(at(c, a, 0), at(c, a, 16)));
                    String where = " on " + AXIS[a] + " outlet " + outlet + " at " + pos;
                    SafetyValvePart sv = new SafetyValvePart(c[0], c[1], c[2], outlet, bore, 10e5);
                    if (whole(sv.boxes().get(0), 4)) out.add(new Case(t + " safety valve" + where, List.of(pipe, sv)));
                    for (int s : new int[]{PipeSensorPart.PRESSURE, PipeSensorPart.TEMPERATURE, PipeSensorPart.QUALITY, PipeSensorPart.BUS}) {
                        PipeSensorPart ps = new PipeSensorPart(c[0], c[1], c[2], outlet, bore, s, 1);
                        ps.shown = 0.5;
                        if (whole(ps.boxes().get(0), 3)) out.add(new Case(t + " sensor " + s + where, List.of(pipe, ps)));
                        // with its signal pin (plan #653), where the pin fits in the block
                        PipeSensorPart pinned = new PipeSensorPart(c[0], c[1], c[2], outlet, bore, s, 1);
                        pinned.shown = 0.5;
                        pinned.pin = true;
                        if (whole(pinned.boxes().get(0), 3) && inBlock(pinned)) out.add(new Case(t + " sensor " + s + " pinned" + where, List.of(pipe, pinned)));
                        // reversed (PipeSensorPart.flip: the dial facing -across, the band at the can's other end)
                        if (PipeSensorPart.reversible(s) && whole(pinned.boxes().get(0), 3) && inBlock(pinned)) {
                            PipeSensorPart r = new PipeSensorPart(c[0], c[1], c[2], outlet, bore, s, 1);
                            r.shown = 0.5;
                            r.pin = true;
                            r.flip = true;
                            out.add(new Case(t + " sensor " + s + " pinned reversed" + where, List.of(pipe, r)));
                        }
                        // the gauge's needle at zero, half and full scale (turned: the checker sees it rotated), both ways round
                        if (s == PipeSensorPart.PRESSURE && whole(pinned.boxes().get(0), 3) && inBlock(pinned))
                            for (boolean flip : new boolean[]{false, true})
                                for (double shown : new double[]{0, 0.5, 1}) {
                                    PipeSensorPart g = new PipeSensorPart(c[0], c[1], c[2], outlet, bore, s, 1);
                                    g.pin = true;
                                    g.flip = flip;
                                    g.shown = shown;
                                    out.add(new Case(t + " gauge" + (flip ? " reversed" : "") + " at " + shown + where, List.of(pipe, g)));
                                }
                    }
                }
        // on the upper end of a stub standing in the block (VoxelNode.addSafetyValveOnEnd: the tank shortcut's stub, and one cut short)
        for (int end : new int[]{4, 8, 12})
            if (end + bore / 2 + SafetyValvePart.endHeight(bore) <= 16)
            out.add(new Case(t + " safety valve on a stub's end at " + end,
                List.of(new PipePart(tier, new int[]{8, 0, 8, 8, end, 8}), new SafetyValvePart(8, end, 8, 1, bore, 10e5, SafetyValvePart.SAFETY, true))));
        int[] c = {8, 8, 8};
        for (int a = 0; a < 3; a++)
            for (int mode : new int[]{ValvePart.ON_OFF, ValvePart.CONTROL, ValvePart.THROTTLE, ValvePart.PRESSURE})
                for (int variant = 0; variant < 2; variant++) {
                    ValvePart v = new ValvePart(8, 8, 8, a, bore, mode);
                    v.open = variant == 0;
                    v.setting = variant == 0 ? 1 : 0.3;
                    v.pmode = variant == 0 ? ValvePart.RELIEF : ValvePart.REDUCING;
                    v.flow = variant == 0 ? 1 : -1;
                    out.add(new Case(t + " valve mode " + mode + " " + variant + " on " + AXIS[a],
                        List.of(new PipePart(tier, cat(at(c, a, 0), c)), new PipePart(tier, cat(c, at(c, a, 16))), v)));
                }
        // every way the head may point (the wrench turns it, plan #653), a control or pressure valve with its pin
        for (int a = 0; a < 3; a++)
            for (int mode : new int[]{ValvePart.ON_OFF, ValvePart.CONTROL, ValvePart.THROTTLE, ValvePart.PRESSURE})
                for (int head : SignalFitting.round(a)) {
                    ValvePart v = new ValvePart(8, 8, 8, a, bore, mode);
                    v.head = head;
                    v.pin = v.hasSignal();
                    if (!inBlock(v)) continue;
                    out.add(new Case(t + " valve mode " + mode + " head " + head + (v.pin ? " pinned" : "") + " on " + AXIS[a],
                        List.of(new PipePart(tier, cat(at(c, a, 0), c)), new PipePart(tier, cat(c, at(c, a, 16))), v)));
                }
        for (int face = 0; face < 6; face++)
            out.add(new Case(t + " adapter " + face, List.of(new AdapterPart(face), new PipePart(tier, AdapterPart.stub(face)))));
        return out;
    }

    /** Are a fitting's boxes, its pin's included, inside the block, not cut off (VoxelNode.headFits)? */
    static boolean inBlock(SignalFitting f) {
        for (int[] b : f.boxesToward(f.head(), f.pinned()))
            for (int a = 0; a < 3; a++) if (b[a] < 0 || b[a + 3] > 16) return false;
        return true;
    }

    /** Not cut off by the block's edge: at least n voxels on every axis (the placers' test). */
    static boolean whole(int[] b, int n) {
        return b[3] - b[0] >= n && b[4] - b[1] >= n && b[5] - b[2] >= n;
    }

    static List<Case> cables() {
        List<Case> out = new ArrayList<>();
        for (int tier = 0; tier < CablePart.TIERS.length; tier++) {
            String t = "cable " + CablePart.TIERS[tier].name();
            for (int face = 0; face < 6; face++) {
                int n = CablePart.normalAxis(face);
                int[] dirs = n == 1 ? new int[]{2, 3, 4, 5} : n == 2 ? new int[]{0, 1, 4, 5} : new int[]{0, 1, 2, 3};
                out.add(new Case(t + " straight on " + face, new ArrayList<>(CablePart.arms(tier, face, dirs[0], dirs[1]))));
                out.add(new Case(t + " bend on " + face, new ArrayList<>(CablePart.arms(tier, face, dirs[0], dirs[2]))));
                out.add(new Case(t + " tee on " + face, new ArrayList<>(CablePart.arms(tier, face, dirs[0], dirs[1], dirs[2]))));
                out.add(new Case(t + " cross on " + face, new ArrayList<>(CablePart.arms(tier, face, dirs))));
            }
            out.add(new Case(t + " knuckle", List.of(CablePart.knuckle(tier, 0, 0, 8))));
        }
        out.addAll(joints());
        return out;
    }

    /**
     * Cables with their joints drawn (CableMarks; Baughn 2026-12-02): on every tier and face, a spliced tee (a sleeve on
     * the run), a tee merely touching (the branch drawn short), three ends at a point (a sleeve), ferrules at an end
     * inside the block and on its face, a tap's clamp, a butt drawn short; on the floor and ceiling, a bridge's half
     * against the block face.
     */
    /** The end of an arm that is inside the block, and the one on its boundary. */
    static int[] inner(CablePart arm) {
        int[][] e = arm.ends();
        return CablePart.boundaryAxes(e[0][0], e[0][1], e[0][2]) <= CablePart.boundaryAxes(e[1][0], e[1][1], e[1][2]) ? e[0] : e[1];
    }

    static int[] outer(CablePart arm) {
        int[] in = inner(arm);
        int[][] e = arm.ends();
        return java.util.Arrays.equals(e[0], in) ? e[1] : e[0];
    }

    static List<Case> joints() {
        List<Case> out = new ArrayList<>();
        for (int tier = 0; tier < CablePart.TIERS.length; tier++) {
            String t = "cable " + CablePart.TIERS[tier].name();
            for (int face = 0; face < 6; face++) {
                int n = CablePart.normalAxis(face);
                int[] dirs = n == 1 ? new int[]{2, 3, 4, 5} : n == 2 ? new int[]{0, 1, 4, 5} : new int[]{0, 1, 2, 3};
                // (an arm: from the middle out to an edge)
                int[] mid = inner(CablePart.arms(tier, face, dirs[0]).get(0)), edge0 = outer(CablePart.arms(tier, face, dirs[0]).get(0)),
                    edge1 = outer(CablePart.arms(tier, face, dirs[1]).get(0));
                CablePart trunk = new CablePart(tier, face, cat(edge0, edge1));
                CablePart branch = CablePart.arms(tier, face, dirs[2]).get(0);
                trunk.marks = CableMarks.of(new int[]{CableMarks.SLEEVE, 0, mid[0], mid[1], mid[2]});
                out.add(new Case(t + " spliced tee on " + face, List.of(trunk, branch)));
                CablePart trunk2 = new CablePart(tier, face, trunk.points), branch2 = CablePart.arms(tier, face, dirs[2]).get(0);
                branch2.endsJoined = 2;
                out.add(new Case(t + " touching tee on " + face, List.of(trunk2, branch2)));
                List<CablePart> three = CablePart.arms(tier, face, dirs[0], dirs[1], dirs[2]);
                three.get(0).marks = CableMarks.of(new int[]{CableMarks.SLEEVE, 0, mid[0], mid[1], mid[2]});
                out.add(new Case(t + " three ends spliced on " + face, new ArrayList<>(three)));
                CablePart arm = new CablePart(tier, face, cat(mid, edge0));
                arm.marks = CableMarks.of(new int[]{CableMarks.FERRULE, 0, mid[0], mid[1], mid[2]}, new int[]{CableMarks.FERRULE, 1, edge0[0], edge0[1], edge0[2]});
                out.add(new Case(t + " ferrules on " + face, List.of(arm)));
                CablePart tap = new CablePart(tier, face, trunk.points);
                int[] q = trunk.ends()[0].clone();
                int along = q[0] != mid[0] ? 0 : q[1] != mid[1] ? 1 : 2;
                q[along] = (q[along] + mid[along]) / 2;
                tap.marks = CableMarks.of(new int[]{CableMarks.SLEEVE, 0, q[0], q[1], q[2]});
                out.add(new Case(t + " tapped on " + face, List.of(tap)));
                CablePart half = new CablePart(tier, face, cat(mid, edge0));
                half.marks = CableMarks.of(new int[]{CableMarks.SLEEVE, CableMarks.BUTT_HALF, edge0[0], edge0[1], edge0[2]});
                out.add(new Case(t + " butt sleeve half on " + face, List.of(half)));
                CablePart butt = new CablePart(tier, face, trunk.points);
                butt.endsJoined = 0;
                out.add(new Case(t + " butted on " + face, List.of(butt)));
            }
            for (int face = 0; face < 2; face++) {
                CablePart probe = new CablePart(tier, face, new int[]{8, face == 0 ? 0 : 16, 0, 8, face == 0 ? 0 : 16, 16});
                int hi = probe.tierInfo().width() - probe.tierInfo().width() / 2, x = 16 - hi, y = face == 0 ? 0 : 16;
                CablePart side = new CablePart(tier, face, new int[]{x, y, 0, x, y, 16});
                side.marks = CableMarks.of(new int[]{CableMarks.BRIDGE, 5, x, y, 8});
                out.add(new Case(t + " bridge on " + face, List.of(side)));
                // (a bent piece: the touching stretch is its second segment)
                CablePart bent = new CablePart(tier, face, new int[]{0, y, 4, x, y, 4, x, y, 16});
                bent.marks = CableMarks.of(new int[]{CableMarks.BRIDGE, 5, x, y, 10});
                out.add(new Case(t + " bridge on a bent piece on " + face, List.of(bent)));
                // (a pin where two pieces of a run meet: one sleeve at their shared end)
                CablePart r0 = new CablePart(tier, face, new int[]{0, y, 8, 8, y, 8}), r1 = new CablePart(tier, face, new int[]{8, y, 8, 16, y, 8});
                r0.marks = CableMarks.of(new int[]{CableMarks.SLEEVE, 0, 8, y, 8});
                out.add(new Case(t + " tap at a shared end on " + face, List.of(r0, r1)));
            }
        }
        return out;
    }

    static List<Case> all() {
        List<Case> out = new ArrayList<>();
        for (int tier = 0; tier < PipePart.TIER_NAME.length; tier++) {
            out.addAll(routes(tier));
            out.addAll(fittings(tier));
        }
        out.addAll(cables());
        return out;
    }
}
