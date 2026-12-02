package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What shows where runs are joined (Baughn: visible = connected). Cable joints are drawn from the marks the server
 * derives from their joints (CableMarks), never from where pieces touch (Baughn 2026-12-02: touching but unjoined must
 * look unjoined); pipes still show an old save's junction where three ends meet.
 */
public class FittingsTest {
    static long named(List<VoxelPart> parts, String name) {
        return VoxelGeometry.model(parts, null).solids.stream().filter(s -> name.equals(s.name)).count();
    }

    @Test
    void aSplicedBranchGetsASleeveAndATouchingOneNone() {
        var trunk = new CablePart(1, 0, new int[]{8, 0, 0, 8, 0, 16});
        var branch = new CablePart(1, 0, new int[]{8, 0, 8, 16, 0, 8});
        assertEquals(0, named(List.of(trunk, branch), "cable joint"), "an end merely on a line: no sleeve");
        trunk.marks = CableMarks.of(new int[]{CableMarks.SLEEVE, 0, 8, 0, 8});
        assertEquals(1, named(List.of(trunk, branch), "cable joint"));
        assertEquals(1, named(List.of(trunk, branch), "cable joint ring"));
    }

    @Test
    void theSleeveIsHalfAsProudAsBefore() {
        var trunk = new CablePart(1, 0, new int[]{8, 0, 0, 8, 0, 16});
        trunk.marks = CableMarks.of(new int[]{CableMarks.SLEEVE, 0, 8, 0, 8});
        double[] cable = VoxelGeometry.model(List.of(trunk), null).bounds(s -> s.name.startsWith("cable box"));
        double[] sleeve = VoxelGeometry.model(List.of(trunk), null).bounds(s -> s.name.equals("cable joint"));
        assertEquals(0.225, sleeve[4] - cable[4], 1e-9, "on top");
        assertEquals(0.225, cable[0] - sleeve[0], 1e-9, "across");
        assertEquals(3.5, sleeve[5] - sleeve[2], 1e-9, "along: the width and a voxel and a half");
    }

    @Test
    void ferruleBridgeAndLugAtTheirPlaces() {
        // a ferrule on end 1 (x 12, inside the block), from just past the end back 1.5 voxels
        var c = new CablePart(1, 0, new int[]{0, 0, 8, 12, 0, 8});
        c.marks = CableMarks.of(new int[]{CableMarks.FERRULE, 1, 12, 0, 8});
        double[] f = VoxelGeometry.model(List.of(c), null).bounds(s -> s.name.equals("cable joint"));
        assertEquals(10.5, f[0], 1e-9);
        assertEquals(12.05, f[3], 1e-9);
        // a bridge's half reaches the block face toward +x exactly, its face there left out (the other half's is back to back)
        var b = new CablePart(1, 0, new int[]{15, 0, 0, 15, 0, 16});
        b.marks = CableMarks.of(new int[]{CableMarks.BRIDGE, 5, 15, 0, 8});
        double[] br = VoxelGeometry.model(List.of(b), null).bounds(s -> s.name.equals("cable joint"));
        assertEquals(16, br[3], 1e-9);
        assertEquals(14 - 0.225, br[0], 1e-9);
        assertEquals(5, VoxelGeometry.model(List.of(b), null).faces().stream().filter(fc -> "cable joint".equals(fc.solid.name)).count());
        // on a bent piece, round the segment the mark is on (the one along the face), not the first
        var bent = new CablePart(1, 0, new int[]{0, 0, 4, 15, 0, 4, 15, 0, 16});
        bent.marks = CableMarks.of(new int[]{CableMarks.BRIDGE, 5, 15, 0, 10});
        double[] bb = VoxelGeometry.model(List.of(bent), null).bounds(s -> s.name.equals("cable joint"));
        assertEquals(10 - 1.75, bb[2], 1e-9, "along z, round its middle");
        assertEquals(16, bb[3], 1e-9);
        // a lug where a plate is beside the end; a ferrule where none is
        var l = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        l.marks = CableMarks.of(new int[]{CableMarks.LUG, 1, 16, 0, 8});
        assertEquals(1, VoxelGeometry.model(List.of(l), new float[]{0, 0, 0, 3}).solids.stream().filter(s -> "lug barrel".equals(s.name)).count());
        assertEquals(1, named(List.of(l), "cable joint"), "no plate: a ferrule");
        l.marks = CableMarks.NONE;
        assertEquals(0, VoxelGeometry.model(List.of(l), new float[]{0, 0, 0, 3}).solids.stream().filter(s -> "lug barrel".equals(s.name)).count(),
            "no joint to the machine: no lug, whatever is beside");
    }

    @Test
    void unjoinedEndsAreDrawnShort() {
        // a butt on the block face: half a voxel short of it
        var a = new CablePart(1, 0, new int[]{2, 0, 8, 16, 0, 8});
        a.endsJoined = 1;
        double[] box = VoxelGeometry.model(List.of(a), null).bounds(s -> s.name.startsWith("cable box"));
        assertEquals(15.5, box[3], 1e-9);
        assertEquals(2, box[0], 1e-9, "the end with a joint stays");
        // a branch end on a run: a voxel short of the run's side
        var trunk = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        var branch = new CablePart(1, 0, new int[]{8, 0, 8, 8, 0, 16});
        branch.endsJoined = 2;
        var m = VoxelGeometry.model(List.of(trunk, branch), null);
        double[] bb = m.bounds(s -> s.name.startsWith("cable box") && s.body == branch);
        assertEquals(10, bb[2], 1e-9);
        assertEquals(16, bb[5], 1e-9);
        branch.endsJoined = 3;
        assertEquals(9, VoxelGeometry.model(List.of(trunk, branch), null).bounds(s -> s.name.startsWith("cable box") && s.body == branch)[2], 1e-9,
            "joined: to the run's side, as before");
    }

    @Test
    void jacketsHaveTheirWidthsRim() {
        var lv = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        assertEquals("eln:block/cable/rim/cable_2", VoxelGeometry.jacket(lv).toString());
        var thermal = new CablePart(5, 0, new int[]{0, 0, 8, 16, 0, 8});
        assertEquals("eln:block/cable/rim/thermal_4", VoxelGeometry.jacket(thermal).toString());
    }

    @Test
    void oldPipeBranchesShowAJunction() {
        var a = new PipePart(0, new int[]{0, 8, 8, 8, 8, 8});
        var b = new PipePart(0, new int[]{8, 8, 8, 16, 8, 8});
        var c = new PipePart(0, new int[]{8, 8, 8, 8, 16, 8});
        assertEquals(1, named(List.of(a, b, c), "pipe junction (old)"));
        assertEquals(0, named(List.of(a, b, c, new JunctionPart(8, 8, 8, 0)), "pipe junction (old)"), "a junction part draws itself");
        assertEquals(1, named(List.of(a, b, c, new JunctionPart(8, 8, 8, 0)), "pipe junction"));
        assertEquals(0, named(List.of(a, b), "pipe junction (old)"), "two ends: a straight run, no junction");
    }
}
