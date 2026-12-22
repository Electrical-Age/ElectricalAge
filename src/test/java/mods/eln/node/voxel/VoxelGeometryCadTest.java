package mods.eln.node.voxel;

import org.erisia.cad.Checker;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * VoxelGeometry on the checked model library (board #44): every pipe tier x fitting x mode x orientation x route shape
 * and every cable passes the checker, and draws exactly what it drew before (LegacyVoxelGeometry) except the parts
 * that were fixed ({@link #changed}).
 */
public class VoxelGeometryCadTest {
    @Test
    void everyCasePassesTheChecker() {
        List<String> bad = new ArrayList<>();
        int n = 0;
        for (VoxelCases.Case c : VoxelCases.all()) {
            n++;
            org.erisia.cad.Model model;
            try {
                model = VoxelGeometry.model(c.parts(), null);
            } catch (RuntimeException e) {
                throw new IllegalStateException(c.name() + ": " + c.parts().stream().map(q -> q instanceof CablePart cp ? java.util.Arrays.toString(cp.points) : q.kind()).toList(), e);
            }
            for (Checker.Issue is : Checker.check(model)) bad.add(c.name() + ": " + is);
        }
        // a floor cable ending in lugs at terminal plates
        for (Checker.Issue is : Checker.check(VoxelGeometry.model(List.of(new CablePart(0, 0, new int[]{0, 0, 8, 16, 0, 8})), new float[]{0, 0, 3, 3})))
            bad.add("lugs: " + is);
        System.out.println(n + " blocks checked");
        assertTrue(bad.isEmpty(), bad.size() + " issues, e.g.\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))));
    }

    /** A quad as text, its corners rotated to start at the smallest (the same quad wound the same way compares equal). */
    static String key(String sprite, int argb, float[] xyz, float[] uv, int face) {
        String[] corner = new String[4];
        for (int i = 0; i < 4; i++)
            corner[i] = String.format("(%.4f %.4f %.4f|%.4f %.4f)", xyz[3 * i], xyz[3 * i + 1], xyz[3 * i + 2], uv[2 * i], uv[2 * i + 1]).replace("-0.0000", "0.0000");
        int start = 0;
        for (int i = 1; i < 4; i++) if (corner[i].compareTo(corner[start]) < 0) start = i;
        // (a jacket's rimmed sprite is its tier's sprite with the rim painted on: the same mapping; Baughn 2026-12-02)
        sprite = sprite.replaceAll("block/cable/rim/(\\w+?)_[1-4]$", "block/cable/$1");
        StringBuilder b = new StringBuilder(sprite + " " + Integer.toHexString(argb) + " " + face);
        for (int i = 0; i < 4; i++) b.append(' ').append(corner[(start + i) % 4]);
        return b.toString();
    }

    /**
     * The blocks whose drawing was fixed: the safety valve and sensor (resized), adapters (no pipe flange or cap under
     * the adapter's), valves whose head is turned or that have a signal pin (new), the control valve's actuator and the
     * sensors' own models (plan #653 step 3), cable bends and branches (boxes trimmed where they overlapped), the large pipe's S (its second
     * fitting ring a layer out). The Field Bus Cable is new since, drawn violet.
     */
    static boolean changed(VoxelCases.Case c) {
        return c.parts().stream().anyMatch(p -> p instanceof SafetyValvePart || p instanceof PipeSensorPart || p instanceof AdapterPart)
            || c.name().startsWith("cable") && c.name().matches(".* (bend|tee|cross) on .*") || c.name().startsWith("large alloy S ")
            || c.name().contains("Field Bus")
            // the pressure valve's flow arrow on its dome (2026-11-15: its nub alone showed no direction)
            || c.parts().stream().anyMatch(p -> p instanceof ValvePart v && v.mode == ValvePart.PRESSURE)
            // a valve's head turned from up (or east), and the signal pin of a control valve (plan #653, 2026-11-29)
            || c.parts().stream().anyMatch(p -> p instanceof ValvePart v && (v.pin || v.head != ValvePart.defaultHead(v.axis)))
            // the control valve's diaphragm actuator on a yoke (plan #653 step 3; sensors are exempt above)
            || c.parts().stream().anyMatch(p -> p instanceof ValvePart v && v.mode == ValvePart.CONTROL)
            // power cables draw their spec's cross-section and insulation colour (Baughn 2026-11-06, Wires stage 3)
            || c.parts().stream().anyMatch(p -> p instanceof CablePart cp && cp.spec != null)
            // joints drawn from their marks, unjoined ends drawn short (Baughn 2026-12-02)
            || c.parts().stream().anyMatch(p -> p instanceof CablePart cp && (cp.marks.length > 0 || cp.endsJoined != 3))
            || c.name().contains(" tee on ") || c.name().contains("spliced")
            // a knuckle's strip runs across the cable, round the corner (Baughn 2026-12-03: it ran along the edge)
            || c.parts().stream().anyMatch(p -> p instanceof CablePart cp && cp.isKnuckle());
    }

    @Test
    void drawsAsBeforeExceptTheFixedParts() {
        int compared = 0;
        for (VoxelCases.Case c : VoxelCases.all()) {
            if (changed(c)) continue;
            // flanges and bend rings on pipes narrower than XL were resized proportionally: omit only those solids on both sides so every iron/alloy tube, valve, and junction stays compared
            boolean narrowPipe = c.parts().stream().anyMatch(p -> p instanceof PipePart pp && pp.drawn() < PipeSpec.XL);
            List<String> was = new ArrayList<>(), now = new ArrayList<>();
            for (var q : LegacyVoxelGeometry.of(c.parts(), null, narrowPipe)) was.add(key(q.sprite().toString(), q.argb(), q.xyz(), q.uv(), q.face()));
            if (narrowPipe) {
                var m = VoxelGeometry.model(c.parts(), null);
                m.solids.removeIf(s -> s.body instanceof PipePart pp && pp.drawn() < PipeSpec.XL
                    && ("pipe flange".equals(s.name) || "pipe fitting".equals(s.name)));
                m.emit(f -> {
                    var q = VoxelGeometry.quad(f);
                    now.add(key(q.sprite().toString(), q.argb(), q.xyz(), q.uv(), q.face()));
                });
            } else {
                for (var q : VoxelGeometry.of(c.parts())) now.add(key(q.sprite().toString(), q.argb(), q.xyz(), q.uv(), q.face()));
            }
            was.sort(null);
            now.sort(null);
            assertEquals(was, now, c.name());
            compared++;
        }
        assertTrue(compared >= 100, "expected >= 100 unchanged cases compared, got " + compared);
        // lugs too
        CablePart cable = new CablePart(0, 0, new int[]{0, 0, 8, 16, 0, 8});
        // (drawn where its ends' joints are a machine's terminals: CableMarks)
        cable.marks = CableMarks.of(new int[]{CableMarks.LUG, 0, 0, 0, 8}, new int[]{CableMarks.LUG, 1, 16, 0, 8});
        float[] lugs = {0, 0, 3, 3};
        List<String> was = new ArrayList<>(), now = new ArrayList<>();
        for (var q : LegacyVoxelGeometry.of(List.of(cable), lugs)) was.add(key(q.sprite().toString(), q.argb(), q.xyz(), q.uv(), q.face()));
        for (var q : VoxelGeometry.of(List.of(cable), lugs)) now.add(key(q.sprite().toString(), q.argb(), q.xyz(), q.uv(), q.face()));
        was.sort(null);
        now.sort(null);
        assertTrue(was.size() > 18, "the lugs drew");
        assertEquals(was.size(), now.size(), "lugs (their risers' feet now 0.1 px off the floor)");
        System.out.println(compared + " blocks draw as before");
    }

    @Test
    void fittingsAreSizedToTheDrawnPipe() {
        // the safety valve's cap: at most twice the drawn pipe's radius (it was 4 px across on the 1 px iron pipe)
        for (int tier = 0; tier < PipePart.TIER_NAME.length; tier++) {
            double rp = PipeSpec.ofTier(tier).drawn() / 2;
            PipePart pipe = new PipePart(tier, new int[]{0, 8, 8, 16, 8, 8});
            var m = VoxelGeometry.model(List.of(pipe, new SafetyValvePart(8, 8, 8, 1, PipeSpec.ofTier(tier).grid(), 10e5)), null);
            double[] cap = m.bounds(s -> s.name.equals("safety valve cap"));
            assertTrue((cap[3] - cap[0]) / 2 <= 2 * rp + 1e-6, PipePart.TIER_NAME[tier] + ": cap radius " + (cap[3] - cap[0]) / 2);
            double[] body = m.bounds(s -> s.name.equals("safety valve body"));
            assertEquals(8, body[1], 1e-9, "the body stands on the pipe (from its axis)");
        }
    }

    @Test
    void aReversedGaugeFacesTheOtherWayAndStillReadsClockwise() {
        // Baughn 2026-12-09: the sensor reversible. On a pipe along x with the head up the dial faces south (+z), or north
        // reversed; seen from the dial, zero is at half past seven (down and to the left) and full scale at half past four
        // either way: west of the dial's centre at zero seen from the south, east of it seen from the north
        PipePart pipe = new PipePart(0, new int[]{0, 8, 8, 16, 8, 8});
        for (boolean flip : new boolean[]{false, true}) {
            String way = flip ? "reversed" : "as fitted";
            for (double f : new double[]{0, 1}) {
                PipeSensorPart g = new PipeSensorPart(8, 8, 8, 1, PipeSpec.IRON.grid(), PipeSensorPart.PRESSURE, 1);
                g.pin = true;
                g.flip = flip;
                g.shown = f;
                var m = VoxelGeometry.model(List.of(pipe, g), null);
                double[] dial = m.bounds(s -> s.name.equals("gauge dial")), needle = m.bounds(s -> s.name.equals("gauge needle"));
                double dialZ = (dial[2] + dial[5]) / 2, nx = (needle[0] + needle[3]) / 2 - 8, ny = (needle[1] + needle[4]) / 2 - (dial[1] + dial[4]) / 2;
                assertTrue(flip ? dialZ < 8 : dialZ > 8, way + ": the dial faces " + (flip ? "north" : "south") + " (z " + dialZ + ")");
                boolean west = (f == 0) != flip;
                assertTrue(west ? nx < -0.1 : nx > 0.1, way + " at " + f + ": the needle " + (west ? "west" : "east") + " of the centre (" + nx + ")");
                assertTrue(ny < -0.1, way + " at " + f + ": below the centre (" + ny + ")");
            }
        }
        // the drawn pin doesn't move (its box, the outline's and the pick's, is the same either way round)
        PipeSensorPart a = new PipeSensorPart(8, 8, 8, 1, PipeSpec.IRON.grid(), PipeSensorPart.QUALITY, 1), b = new PipeSensorPart(8, 8, 8, 1, PipeSpec.IRON.grid(), PipeSensorPart.QUALITY, 1);
        a.pin = b.pin = true;
        b.flip = true;
        for (int k : new int[]{PipeSensorPart.PRESSURE, PipeSensorPart.QUALITY, PipeSensorPart.BUS}) {
            PipeSensorPart u = new PipeSensorPart(8, 8, 8, 1, PipeSpec.IRON.grid(), k, 1), r = new PipeSensorPart(8, 8, 8, 1, PipeSpec.IRON.grid(), k, 1);
            u.pin = r.pin = true;
            r.flip = true;
            // (the bus sensor's pin is the "bus pin")
            double[] pu = VoxelGeometry.model(List.of(pipe, u), null).bounds(s -> s.name.endsWith(" pin")),
                pr = VoxelGeometry.model(List.of(pipe, r), null).bounds(s -> s.name.endsWith(" pin"));
            assertTrue(pu != null && java.util.Arrays.equals(pu, pr), k + ": the drawn pin as unreversed: " + java.util.Arrays.toString(pu) + " / " + java.util.Arrays.toString(pr));
        }
        // the calorimeter's band at the can's other end
        double[] ba = VoxelGeometry.model(List.of(pipe, a), null).bounds(s -> s.name.equals("calorimeter band")),
            bb = VoxelGeometry.model(List.of(pipe, b), null).bounds(s -> s.name.equals("calorimeter band"));
        assertEquals(16 - ba[5], bb[2], 1e-9, "the band mirrored across the pipe");
    }

    @Test
    void aSensorsPublishedByteKeepsItsReversal() throws java.io.IOException {
        // the outlet byte carries outlet, reversal (0x08), kind and pin together: each comes back as it went
        for (int outlet = 0; outlet < 6; outlet++)
            for (int k : new int[]{PipeSensorPart.PRESSURE, PipeSensorPart.TEMPERATURE, PipeSensorPart.QUALITY, PipeSensorPart.BUS})
                for (boolean pin : new boolean[]{false, true})
                    for (boolean flip : new boolean[]{false, true}) {
                        PipeSensorPart s = new PipeSensorPart(4, 8, 12, outlet, 4, k, 25);
                        s.pin = pin;
                        s.flip = flip;
                        var bytes = new java.io.ByteArrayOutputStream();
                        s.serialize(new java.io.DataOutputStream(bytes));
                        PipeSensorPart t = PipeSensorPart.deserialize(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
                        String what = "outlet " + outlet + " kind " + k + " pin " + pin + " flip " + flip;
                        assertEquals(outlet, t.outlet, what);
                        assertEquals(k, t.sensing, what);
                        assertEquals(pin, t.pin, what);
                        assertEquals(flip, t.flip, what);
                    }
    }

    @Test
    void closeBendsShareOneSleeve() {
        // the large pipe's S (bends 4 voxels apart): one sleeve along the piece between the bends, not two rings crossed
        // at right angles (each one's end poked out through the other's side: AdventurAgent 2026-10-30)
        var m = VoxelGeometry.model(List.of(new PipePart(2, new int[]{0, 8, 8, 6, 8, 8, 6, 12, 8, 16, 12, 8})), null);
        assertEquals(1, m.solids.stream().filter(x -> "pipe fitting".equals(x.name)).count());
        double[] b = m.bounds(x -> "pipe fitting".equals(x.name));
        assertTrue(b[1] < 8 - 3 && b[4] > 12 + 3, "it covers both bends: y " + b[1] + ".." + b[4]);
        // bends far apart keep a ring each
        var far = VoxelGeometry.model(List.of(new PipePart(0, new int[]{0, 8, 8, 6, 8, 8, 6, 12, 8, 16, 12, 8})), null);
        assertEquals(2, far.solids.stream().filter(x -> "pipe fitting".equals(x.name)).count());
    }

    @Test
    void pipeTankEndsSuppressFlangeAndRoundTrip() throws java.io.IOException {
        for (int mask = 0; mask < 4; mask++) {
            PipePart p = new PipePart(PipeSpec.IRON, new int[]{0, 4, 8, 16, 4, 8});
            p.tankEnds = mask;
            p.burst = (mask & 1) != 0;
            var bos = new java.io.ByteArrayOutputStream();
            p.serialize(new java.io.DataOutputStream(bos));
            PipePart q = PipePart.deserialize(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bos.toByteArray())));
            assertEquals(mask, q.tankEnds, "tankEnds mask " + mask);
            assertEquals(p.burst, q.burst, "burst preserved with tankEnds " + mask);
            assertEquals(p.spec, q.spec, "spec preserved with tankEnds " + mask);

            var m = VoxelGeometry.model(List.of(q), null);
            assertTrue(Checker.check(m).isEmpty(), "mask " + mask + ": " + Checker.check(m));
            long flanges = m.solids.stream().filter(x -> "pipe flange".equals(x.name)).count();
            assertEquals(2 - Integer.bitCount(mask), flanges, "flange count for mask " + mask);
        }
    }

    @Test
    void thinFlangeStubsPassChecker() {
        List<String> bad = new ArrayList<>();
        for (PipeSpec spec : FlangeStub.SENSOR_SPECS)
            for (int kind : new int[]{PipeSensorPart.PRESSURE, PipeSensorPart.TEMPERATURE, PipeSensorPart.QUALITY, PipeSensorPart.BUS})
                for (int tankEnds : new int[]{0, 1}) {
                    PipePart stub = new PipePart(spec, new int[]{0, 4, 8, FlangeStub.SENSOR_LENGTH, 4, 8});
                    stub.tankEnds = tankEnds;
                    PipeSensorPart s = new PipeSensorPart(4, 4, 8, 1, stub.bore(), kind, 25);
                    s.pin = true;
                    s.shown = 0.5;
                    var m = VoxelGeometry.model(List.of(stub, s), null);
                    for (Checker.Issue is : Checker.check(m))
                        bad.add(spec + " kind=" + kind + " tankEnds=" + tankEnds + ": " + is);
                }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    @Test
    void pipeFlangesScaleProportionallyAcrossAllSizes() {
        List<String> bad = new ArrayList<>();
        double[] sizes = new double[PipeSpec.SIZES.length + 1];
        System.arraycopy(PipeSpec.SIZES, 0, sizes, 0, PipeSpec.SIZES.length);
        sizes[PipeSpec.SIZES.length] = PipeSpec.XL;
        double flat = Math.cos(Math.PI / VoxelGeometry.SIDES);
        int[] c = {8, 8, 8};
        for (double sz : sizes) {
            PipeSpec spec = new PipeSpec(sz, sz > 1.5, false);
            double r = sz / 2.0;
            // all VoxelCases.routes shapes (straight, capped, bends, S, off-centre) + close-bend S + bend-near-face
            List<int[]> shapes = new ArrayList<>();
            for (int a = 0; a < 3; a++) {
                shapes.add(VoxelCases.cat(VoxelCases.at(c, a, 0), VoxelCases.at(c, a, 16)));
                shapes.add(VoxelCases.cat(VoxelCases.at(c, a, 0), c));
                for (int b = 0; b < 3; b++)
                    if (b != a) shapes.add(VoxelCases.cat(VoxelCases.at(c, a, 0), c, VoxelCases.at(c, b, 16)));
                int o = (a + 1) % 3;
                int[] p0 = VoxelCases.at(c, a, 0), p1 = VoxelCases.at(c, a, 6), p2 = VoxelCases.at(p1, o, 12), p3 = VoxelCases.at(p2, a, 16);
                shapes.add(VoxelCases.cat(p0, p1, p2, p3));
                int[] off = VoxelCases.at(VoxelCases.at(c, o, 4), (a + 2) % 3, 12);
                shapes.add(VoxelCases.cat(VoxelCases.at(off, a, 0), VoxelCases.at(off, a, 16)));
            }
            // close bends 2 voxels apart (tests proportional ring merge threshold)
            shapes.add(new int[]{0, 8, 8, 6, 8, 8, 6, 10, 8, 16, 10, 8});
            // bend near block face on grid-2 pipes (verifies flange and bend ring stay disjoint)
            if (spec.grid() <= 2) shapes.add(new int[]{0, 8, 8, 2, 8, 8, 2, 16, 8});
            for (int[] pts : shapes) {
                var m = VoxelGeometry.model(List.of(new PipePart(spec, pts)), null);
                for (Checker.Issue is : Checker.check(m))
                    bad.add(spec + " " + java.util.Arrays.toString(pts) + ": " + is);
            }
            // exact flange radius and length on capped x-axis pipe (single flange at x = 0..fl)
            var capped = VoxelGeometry.model(List.of(new PipePart(spec, new int[]{0, 8, 8, 8, 8, 8})), null);
            double[] fb = capped.bounds(s -> "pipe flange".equals(s.name));
            assertEquals(PipeSpec.flangeRadius(r) * flat, (fb[4] - fb[1]) / 2.0, 1e-4, spec + " flange radius");
            assertEquals(PipeSpec.flangeLength(r), fb[3] - fb[0], 1e-4, spec + " flange length");
            // exact bend ring radius and reach on 90-degree bend
            var bent = VoxelGeometry.model(List.of(new PipePart(spec, new int[]{0, 8, 8, 8, 8, 8, 8, 16, 8})), null);
            double[] rb = bent.bounds(s -> "pipe fitting".equals(s.name));
            double br = (rb[5] - rb[2]) / 2.0;
            assertTrue(br > r * flat && br < PipeSpec.flangeRadius(r) * flat,
                spec + " bend ring " + br + " must lie between r and flange");
            assertEquals(r + PipeSpec.bendPad(r) * (0.3 / 0.35), (rb[3] - rb[0]) / 2.0, 1e-4, spec + " bend ring reach");
        }
        // close-bend merge threshold scales with size: gap 2 merges on 2.0 (2 < 2*(1+0.22)), stays separate on 0.5 (2 > 2*(0.25+0.10))
        var merged2 = VoxelGeometry.model(List.of(new PipePart(new PipeSpec(2.0, true, false), new int[]{0, 8, 8, 6, 8, 8, 6, 10, 8, 16, 10, 8})), null);
        assertEquals(1, merged2.solids.stream().filter(x -> "pipe fitting".equals(x.name)).count(), "2.0 close bends share one sleeve");
        var split05 = VoxelGeometry.model(List.of(new PipePart(new PipeSpec(0.5, false, false), new int[]{0, 8, 8, 6, 8, 8, 6, 10, 8, 16, 10, 8})), null);
        assertEquals(2, split05.solids.stream().filter(x -> "pipe fitting".equals(x.name)).count(), "0.5 bends 2 px apart keep separate rings");
        assertTrue(bad.isEmpty(), bad.size() + " issues, e.g.\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))));
    }
}
