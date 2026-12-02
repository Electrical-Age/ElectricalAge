package mods.eln.node.voxel;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;

/**
 * The route lab's cases (SurfaceRouterLabTest: the dumped rooms' pairs, device and pin chains, named traces, synthetic
 * scenes), each both ways, routed by the router as it is: uncapped (cost, length, a hash of the steps) and as a click
 * (200 ms) and a preview (1500 ms), timed. Writes out/route-compare-LABEL.csv (LABEL from ROUTELAB_LABEL), to compare
 * two builds case by case (a rule change's routes and times). ROUTELAB_RESTS=1: with cables resting on supports
 * (Rests.enabled; a version 3 dump's ground). Runs only with ROUTELAB_DIR, as the other lab tests.
 */
public class RouteCompareLabTest {
    @Test
    void writeRoutes() throws IOException {
        SurfaceRouterLabTest.load();
        Assumptions.assumeTrue(!SurfaceRouterLabTest.CASES.isEmpty());
        String label = System.getenv().getOrDefault("ROUTELAB_LABEL", "run");
        RouteKind lv = RouteLab.LV;
        boolean was = Rests.enabled;
        Rests.enabled = "1".equals(System.getenv("ROUTELAB_RESTS"));
        try {
            write(label, lv);
        } finally {
            Rests.enabled = was;
        }
    }

    private static void write(String label, RouteKind lv) throws IOException {
        for (SurfaceRouterLabTest.Case c : SurfaceRouterLabTest.CASES) SurfaceRouterLabTest.click(c, lv, 200);   // (warm-up)
        try (Writer w = Files.newBufferedWriter(SurfaceRouterLabTest.out.resolve("route-compare-" + label + ".csv"))) {
            w.write("id,group,err,cost,len,steps_hash,ms_uncapped,click_err,click_ms,preview_err,preview_ms\n");
            for (SurfaceRouterLabTest.Case c0 : SurfaceRouterLabTest.CASES)
                for (SurfaceRouterLabTest.Case c : List.of(c0, c0.reversed())) {
                    SurfaceRouterLabTest.Res u = SurfaceRouterLabTest.neu(c, lv, 600_000);
                    SurfaceRouterLabTest.Res k = SurfaceRouterLabTest.timed(() -> SurfaceRouterLabTest.click(c, lv, 200), 3);
                    SurfaceRouterLabTest.Res p = SurfaceRouterLabTest.timed(() -> SurfaceRouterLabTest.neu(c, lv, 1500), 3);
                    w.write(String.format(Locale.ROOT, "%s,%s,%s,%d,%d,%d,%.2f,%s,%.2f,%s,%.2f%n", c.id(), c.group(), SurfaceRouterLabTest.e(u.error()), u.cost(),
                        u.len(), u.steps() == null ? 0 : u.steps().hashCode(), u.ms(), SurfaceRouterLabTest.e(k.error()), k.ms(), SurfaceRouterLabTest.e(p.error()), p.ms()));
                }
        }
    }
}
