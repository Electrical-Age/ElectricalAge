package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The cross-section's frame along a hung curve (CableHang.frames): no twist about the curve, meeting its supports. */
public class HangFrameTest {
    /** A quarter arc in the x-y plane from (0,1,0) going +x, bending down to (1,0,0) going -y, in n links. */
    static List<double[]>[] arc(int n) {
        List<double[]> p = new ArrayList<>(), t = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            double a = Math.PI / 2 * i / n;
            p.add(new double[]{Math.sin(a), Math.cos(a), 0});
            t.add(new double[]{Math.cos(a), -Math.sin(a), 0});
        }
        @SuppressWarnings("unchecked") List<double[]>[] r = new List[]{p, t};
        return r;
    }

    @Test
    void aPinsLeadKeepsTheFaceItLandsOn() {
        // #754: a lead off a pin's tip (free start, its route's normal sideways) onto a support whose normal lies in
        // the arc's plane: every link stays in that plane, square to the curve
        var c = arc(12);
        var f = CableHang.frames(c[0], c[1], new double[]{0, 0, 1}, new double[]{1, 0, 0}, true, false);
        for (int i = 0; i < f.size(); i++) {
            assertEquals(0, f.get(i)[2], 1e-6, "link " + i + " turned out of the plane");
            assertEquals(0, VoxelGeometry.dot(f.get(i), c[1].get(i)), 1e-6);
        }
        assertArrayEquals(new double[]{1, 0, 0}, f.get(12), 1e-6);
    }
}
