package mods.eln.fluidcore;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Replays networks the game wrote out when one of their steps failed (NetworkDump; the game's fluidcore-fail/): the
 * cases kept under test resources, and with FLUIDCORE_REPLAY a directory of dumps, each stepped once as the game did
 * and once with the library's own sub-step depth, the counts printed.
 */
class ReplayTest {
    /**
     * Networks whose step failed in the game (GameTests on the core's first adapter), kept as cases: each must now step
     * without a failed sub-step with the game's settings (sub-steps to 1/256 of a tick, cut short at the floor), and
     * cover the whole step (Baughn 2026-11-10: a network making no progress for long is not workable, whatever its
     * devices do). The last two stalled a closed plant's turbine network for seconds: its condensate pump had pumped the
     * condenser's vapour out to a hard vacuum, and steam then expanded into the empty vessel. The last: the condenser's
     * unpiped makeup node drained into that vacuum to under the EOS's 120 K floor. And boiling water flooding a warm, dry
     * pump line: a 0.1 ms transient at ~1 us steps (Network.adaptive).
     */
    @Test
    void gameNetworksThatOnceFailedStep() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            for (String name : new String[]{"air-pipe-first-steam", "steam-into-air-stub", "steam-into-air-stub-2", "fill-near-full-from-50-bar", "flood-pipe-from-6-bar", "boiler-flash-into-stub",
                "condenser-pumped-to-vacuum", "steam-into-evacuated-condenser", "makeup-drained-below-the-eos-floor",
                "boiling-water-floods-a-warm-dry-line"}) {
                String text;
                try (var in = ReplayTest.class.getResourceAsStream("/replay/" + name + ".txt")) {
                    text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
                double[] dt = new double[1];
                Network net = NetworkDump.read(text, dt);
                net.step(dt[0]);
                System.out.printf("%s: substeps %d, iterations %d%n", name, net.stats.substeps, net.stats.iterations);
                assertEquals(0, net.stats.failures, name + ": failed sub-steps");
                assertEquals(dt[0], net.done, 1e-12, name + ": the whole step covered");
            }
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
        }
    }

    /**
     * Baughn's workshop plant (2026-11-15; /elnlab fluiddump of a 48-node network: boiler, turbine, condenser, an 8-slice
     * counterflow exchanger full of water at 11 bar, a flare): it cost 22-43 ms a step on the server, never asleep. Every
     * linear solve fell back to the dense one: the sparse LU's pivot test took the energy row of a liquid-full node
     * (dP/dm ~1e12 J/kg beside its diagonal of 1) for a vanishing pivot; on that path the whole step also stalled and
     * sub-stepped about half the time (the dense, unscaled elimination's directions, presumably). Weighed by the unknowns' scales, no solve falls back and a step takes
     * a handful of iterations; the states agree with the old path's to the solve's precision.
     */
    @Test
    void workshopPlantSolvesSparse() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            String text;
            try (var in = ReplayTest.class.getResourceAsStream("/replay/baughn-workshop-stuck.txt")) {
                text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            double[] dt = new double[1];
            Network net = NetworkDump.read(text, dt);
            long fallbacks = Sparse.FALLBACKS;
            int steps = 40;
            for (int i = 0; i < steps; i++) {
                net.step(dt[0]);
                assertEquals(dt[0], net.done, 1e-12, "step " + i + " covered");
            }
            System.out.printf("workshop: %d steps, iterations %d, solves %d, substeps %d, dense fallbacks %d%n", steps, net.stats.iterations,
                net.stats.solves, net.stats.substeps, Sparse.FALLBACKS - fallbacks);
            assertEquals(0, net.stats.failures, "failed sub-steps");
            assertEquals(0, Sparse.FALLBACKS - fallbacks, "solves that fell back to the dense solve");
            // (before: 11-13 iterations, ~75 solves and 1-2 sub-steps a step)
            org.junit.jupiter.api.Assertions.assertTrue(net.stats.iterations <= 8 * steps, "iterations: " + net.stats.iterations);
            org.junit.jupiter.api.Assertions.assertTrue(net.stats.substeps <= steps / 8, "sub-steps: " + net.stats.substeps);
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
        }
    }

    /**
     * Baughn's workshop network with his counterflow exchanger back in (2026-11-16, clone of the live server; /elnlab
     * fluiddump of its 35 nodes: boiler, turbine, condenser, a lone exchanger block of two slices a side, its feed water at
     * 12.4 bar, the furnaces' flue gas on the other side). It cost 16-20 ms a step on the server, 15 iterations and ~0.4
     * sub-steps, never settling. Newton reached its tolerance's neighbourhood in a few iterations and then crawled or
     * stalled on the flash's own noise (MixFluid's polish tolerances: 1e-9 J in a 14 mg flue pipe, 1e-13 of a liquid-full
     * pipe's volume): 12 iterations, 24 solves and 0.4 sub-steps a step in this replay; 6, 12 and none with the tighter
     * polish. The end state is a tight solve's (stall and crawl acceptances 100 times stricter, 200 iterations).
     */
    @Test
    void workshopExchangerSettlesInAFewIterations() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT;
        double keepStall = Network.STALL_OK, keepCrawl = Network.CRAWL_OK;
        int keepIters = Network.MAX_ITERS;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            String text;
            try (var in = ReplayTest.class.getResourceAsStream("/replay/baughn-workshop-hx.txt")) {
                text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            double[] dt = new double[1];
            int steps = 40;
            Network net = NetworkDump.read(text, dt);
            if (System.getenv("HX_OLD") != null) MixFluid.OLD_TOL = true;
            for (int i = 0; i < steps; i++) {
                net.step(dt[0]);
                assertEquals(dt[0], net.done, 1e-12, "step " + i + " covered");
            }
            MixFluid.OLD_TOL = false;
            System.out.printf("workshop exchanger: %d steps, iterations %d, solves %d, substeps %d%n", steps, net.stats.iterations, net.stats.solves,
                net.stats.substeps);
            boolean old = System.getenv("HX_OLD") != null;
            if (!old) {
                assertEquals(0, net.stats.failures, "failed sub-steps");
                assertEquals(0, net.stats.substeps, "sub-steps");
                // (before: 12 iterations a step)
                org.junit.jupiter.api.Assertions.assertTrue(net.stats.iterations <= 8 * steps, "iterations: " + net.stats.iterations);
            }
            Network.STALL_OK = keepStall / 100;
            Network.CRAWL_OK = keepCrawl / 100;
            Network.MAX_ITERS = 200;
            Network tight = NetworkDump.read(text, dt);
            for (int i = 0; i < steps; i++) tight.step(dt[0]);
            // (a node with a gas space; the liquid-full feed pipe only printed: 1.5e10 Pa/kg there, so the residual a step ends
            // on is a pressure, ~20 Pa against the old polish's 80, and noisy; the old polish was also 0.009 K and 1.2 Pa off
            // elsewhere. HX_OLD=1: the old polish's numbers, unchecked)
            double worstT = 0, worstP = 0, worstFull = 0;
            for (int i = 0; i < net.nodes.size(); i++) {
                Network.Node a = net.nodes.get(i), b = tight.nodes.get(i);
                if (a.fixed || a.mass() < 1e-6) continue;
                worstT = Math.max(worstT, Math.abs(a.T() - b.T()));
                if (a.level() > 0.999) worstFull = Math.max(worstFull, Math.abs(a.P() - b.P()));
                else worstP = Math.max(worstP, Math.abs(a.P() - b.P()));
            }
            System.out.printf("  against a tight solve: worst %.3g K, %.3g Pa (liquid-full: %.3g Pa)%n", worstT, worstP, worstFull);
            if (!old) {
                org.junit.jupiter.api.Assertions.assertTrue(worstT < 1e-4, "temperature off a tight solve by " + worstT);
                org.junit.jupiter.api.Assertions.assertTrue(worstP < 0.5, "pressure off a tight solve by " + worstP);
            }
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.STALL_OK = keepStall;
            Network.CRAWL_OK = keepCrawl;
            Network.MAX_ITERS = keepIters;
        }
    }

    /**
     * A player's plant (2026-11-17 18:15, the game's slow-step dump): boiler, turbine and condenser, two furnace flues
     * through an exchanger on its makeup line and out of a gas-only check to the air; the makeup's pump unpowered, so the
     * line stood under vacuum, boiling. The check passes a dozen times its small node's gas a step, and the Jacobian left
     * out the gas draw's composition slopes: that node's energy row was 1.3 % off an entry that nearly cancels its mass
     * column's, and Newton halved every iteration: 2441 iterations and 179 sub-steps on the first step, ~100 a step after.
     * With the slopes: 10 and none, then a handful.
     */
    @Test
    void flueChimneyCheckConverges() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            String text;
            try (var in = ReplayTest.class.getResourceAsStream("/replay/flue-chimney-dry-hotwell.txt")) {
                text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            double[] dt = new double[1];
            Network net = NetworkDump.read(text, dt);
            int steps = 100;
            for (int i = 0; i < steps; i++) {
                net.step(dt[0]);
                assertEquals(dt[0], net.done, 1e-12, "step " + i + " covered");
            }
            System.out.printf("flue chimney: %d steps, iterations %d, substeps %d%n", steps, net.stats.iterations, net.stats.substeps);
            assertEquals(0, net.stats.failures, "failed sub-steps");
            assertEquals(0, net.stats.substeps, "sub-steps");
            // (before: 11,566 iterations and 937 sub-steps over these steps; now ~320 and none)
            org.junit.jupiter.api.Assertions.assertTrue(net.stats.iterations <= 6 * steps, "iterations: " + net.stats.iterations);
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
        }
    }

    /**
     * The same network at 20:20, its feed at 4.1 bar: three liquid-full feed pipes with almost no gas (bubbles of 1e-9
     * to 1e-6 of their volume). Their vapour's mass was the difference of two numbers 1e8 times its size, and the noise
     * kept the flash's polish off its tolerance: every update fell back to the bracketed solve, 43 a step, 78 % of the
     * flash's evaluations, 18 ms a step and 7.4 iterations. Now none, 4-5 iterations, and the end state is a tight
     * solve's, the liquid-full pipes' pressures included.
     */
    @Test
    void workshopLiquidFullFeedNeverBrackets() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT, count = MixFluid.COUNT;
        double keepStall = Network.STALL_OK, keepCrawl = Network.CRAWL_OK;
        int keepIters = Network.MAX_ITERS;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            String text;
            try (var in = ReplayTest.class.getResourceAsStream("/replay/baughn-workshop-hx-4bar.txt")) {
                text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            double[] dt = new double[1];
            int steps = 40;
            Network net = NetworkDump.read(text, dt);
            MixFluid.COUNT = true;
            long b0 = MixFluid.BRACKETS;
            for (int i = 0; i < steps; i++) net.step(dt[0]);
            long brackets = MixFluid.BRACKETS - b0;
            MixFluid.COUNT = count;
            System.out.printf("workshop at 4 bar: %d steps, iterations %d, substeps %d, bracketed flashes %d%n", steps, net.stats.iterations,
                net.stats.substeps, brackets);
            assertEquals(0, net.stats.substeps, "sub-steps");
            org.junit.jupiter.api.Assertions.assertTrue(brackets <= steps / 10, "bracketed flashes: " + brackets + " (43 a step before)");
            org.junit.jupiter.api.Assertions.assertTrue(net.stats.iterations <= 6 * steps, "iterations: " + net.stats.iterations);
            Network.STALL_OK = keepStall / 100;
            Network.CRAWL_OK = keepCrawl / 100;
            Network.MAX_ITERS = 200;
            Network tight = NetworkDump.read(text, dt);
            for (int i = 0; i < steps; i++) tight.step(dt[0]);
            double worstT = 0, worstP = 0;
            for (int i = 0; i < net.nodes.size(); i++) {
                Network.Node a = net.nodes.get(i), b = tight.nodes.get(i);
                if (a.fixed || a.mass() < 1e-6) continue;
                worstT = Math.max(worstT, Math.abs(a.T() - b.T()));
                worstP = Math.max(worstP, Math.abs(a.P() - b.P()));
            }
            System.out.printf("  against a tight solve: worst %.3g K, %.3g Pa (liquid-full pipes included)%n", worstT, worstP);
            org.junit.jupiter.api.Assertions.assertTrue(worstT < 1e-4, "temperature off a tight solve by " + worstT);
            org.junit.jupiter.api.Assertions.assertTrue(worstP < 1, "pressure off a tight solve by " + worstP);
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            MixFluid.COUNT = count;
            Network.STALL_OK = keepStall;
            Network.CRAWL_OK = keepCrawl;
            Network.MAX_ITERS = keepIters;
        }
    }

    /**
     * A player's turbine plant on Incognito (2026-11-21, the game's slow-step dump; 36 nodes): the server crash-looped
     * on its step. A 0.1 L pump suction between two stopped pumps had been drawn down to 4 ug of air at 3e-5 bar, its
     * only live link a wall of 3 W/K. The water/air solve accepted an energy within 1e-9 J, 4e-4 K in that pocket, and
     * Newton's correction to its energy (the wall heat's residual over the wall's slope, ~1e-9 J) fell inside it: the
     * state never moved, and its energy row stalled at 0.1 of the node, falling only with the step, down to 6e-6 s. With
     * these settings each step hit the 256 sub-step cap in ~1200-1450 iterations, covering 0.038 s of the first tick and
     * 0.0003 s of the next. With WaterAir.energyTol: a couple of sub-steps over these 40 steps, ~20 iterations a step.
     */
    @Test
    void vacuumPocketBehindAWallSteps() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            String text;
            try (var in = ReplayTest.class.getResourceAsStream("/replay/turbine-plant-vacuum-pocket-behind-a-wall.txt")) {
                text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            double[] dt = new double[1];
            Network net = NetworkDump.read(text, dt);
            int steps = 40;
            for (int i = 0; i < steps; i++) {
                net.step(dt[0]);
                assertEquals(dt[0], net.done, 1e-12, "step " + i + " covered");
            }
            System.out.printf("vacuum pocket: %d steps, iterations %d, substeps %d%n", steps, net.stats.iterations, net.stats.substeps);
            assertEquals(0, net.stats.failures, "failed sub-steps");
            // (a few sub-steps are fine: before, every step hit the cap of 256 and covered a fraction of its time)
            org.junit.jupiter.api.Assertions.assertTrue(net.stats.substeps <= steps / 4, "sub-steps: " + net.stats.substeps);
            // (before: the sub-step cap and ~1200-1450 iterations on each step; now ~850 over these steps)
            org.junit.jupiter.api.Assertions.assertTrue(net.stats.iterations <= 30 * steps, "iterations: " + net.stats.iterations);
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
        }
    }

    /**
     * An oil pump's outlet vessel (refinery on Incognito, 2026-12-20): no air, near vacuum, and each batch of crude's
     * cuts brings gasoline and natural gas that its floor pump would draw dozens of times over in one step. Damped in
     * place by stepLimit, each step took 8 to 10 sub-steps; with the overdrawn components pinned and the rest solved
     * again (Network.OVERSHOOT) none. The second dump stalled at full step length when clamped in place.
     */
    @Test
    void oilPumpOutletDrawnToVacuumTakesNoSubsteps() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            for (String name : new String[]{"oil-pump-outlet-drawn-to-vacuum", "oil-pump-outlet-drawn-to-vacuum-2"}) {
                double[] dt = new double[1];
                Network net = NetworkDump.read(resource(name), dt);
                int steps = 20;
                for (int i = 0; i < steps; i++) {
                    net.step(dt[0]);
                    assertEquals(dt[0], net.done, 1e-12, name + " step " + i + " covered");
                }
                System.out.printf("%s: %d steps, iterations %d, substeps %d%n", name, steps, net.stats.iterations, net.stats.substeps);
                assertEquals(0, net.stats.failures, name + ": failed sub-steps");
                assertEquals(0, net.stats.substeps, name + ": sub-steps");
                // (before: 42 and 54 iterations on the first step alone)
                assertTrue(net.stats.iterations <= 3 * steps, name + ": iterations " + net.stats.iterations);
            }
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
        }
    }

    @Test
    void replayDumps() throws Exception {
        String dir = System.getenv("FLUIDCORE_REPLAY");
        if (dir == null) return;
        List<Path> files;
        try (Stream<Path> s = Files.list(Path.of(dir))) {
            files = s.filter(p -> p.toString().endsWith(".txt")).sorted().toList();
        }
        int depth = Network.MAX_DEPTH;
        for (Path f : files) {
            String text = Files.readString(f);
            double[] dt = new double[1];
            for (int d : new int[]{5, depth}) {
                Network.MAX_DEPTH = d;
                Network net = NetworkDump.read(text, dt);
                double mass = 0;
                for (Network.Node n : net.nodes) if (!n.fixed) mass += n.mass();
                long t0 = System.nanoTime();
                net.step(dt[0]);
                double after = 0;
                for (Network.Node n : net.nodes) if (!n.fixed) after += n.mass();
                System.out.printf("%s depth %d: %d nodes %d edges, dt %.3f: substeps %d failures %d iterations %d, %.1f ms; free mass %.6g -> %.6g%n",
                    f.getFileName(), d, net.nodes.size(), net.edges.size(), dt[0], net.stats.substeps, net.stats.failures, net.stats.iterations,
                    (System.nanoTime() - t0) / 1e6, mass, after);
            }
        }
        Network.MAX_DEPTH = depth;
        assertEquals(depth, Network.MAX_DEPTH);
    }

    /**
     * The last film of water in a small pipe beside a dry one, drying up (two players' steam plants, 2026-11-21: a
     * 36-node line with water in it, and a 110-node plant whose small pipes flash off their hot walls). The pipes' joint
     * passes many times their contents a step, and the line search cut every whole step off its valley of equal pressures
     * to 1/2000: 1239 iterations and 81 sub-steps for the line's one step here, 9 and none with Network.WATCH_ITS; 49 a
     * step against 10 for the plant. The step ends where sixteen of a sixteenth do, as near as one step can.
     */
    @Test
    void aSmallPipesLastFilmDriesInAFewIterations() throws Exception {
        int depth = Network.MAX_DEPTH, its = Network.WATCH_ITS;
        boolean cut = Network.CUT_SHORT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            double[] dt = new double[1];
            Network net = NetworkDump.read(resource("last-film-in-a-steam-line"), dt), fine = NetworkDump.read(resource("last-film-in-a-steam-line"), dt);
            net.step(dt[0]);
            System.out.printf("last film: %d iterations, %d sub-steps, %d watched%n", net.stats.iterations, net.stats.substeps, net.stats.watched);
            assertEquals(dt[0], net.done, 1e-12);
            assertEquals(0, net.stats.substeps);
            assertTrue(net.stats.watched > 0, "the watchdog's whole steps stood");
            assertTrue(net.stats.iterations <= 20, "iterations: " + net.stats.iterations);
            for (int i = 0; i < 16; i++) fine.step(dt[0] / 16);
            for (int i = 0; i < net.nodes.size(); i++) {
                Network.Node a = net.nodes.get(i), b = fine.nodes.get(i);
                if (a.fixed || a.mass() < 1e-7 || a.level() > 0.999) continue;
                assertEquals(b.P(), a.P(), 1e-3 * b.P(), "node " + i + "'s pressure");
                assertEquals(b.T(), a.T(), 3, "node " + i + "'s temperature");
            }

            net = NetworkDump.read(resource("small-pipes-flash-dry"), dt);
            int steps = 60;
            for (int i = 0; i < steps; i++) {
                net.step(dt[0]);
                assertEquals(dt[0], net.done, 1e-12, "step " + i + " covered");
            }
            System.out.printf("flash dry: %.1f iterations a step, %d sub-steps, %d watched%n", net.stats.iterations / (double) steps, net.stats.substeps, net.stats.watched);
            assertEquals(0, net.stats.failures);
            assertTrue(net.stats.iterations <= 20 * steps, "iterations: " + net.stats.iterations);

            // (a violent flash, where whole steps lead nowhere and are given up: 202 iterations without them, 233 with)
            net = NetworkDump.read(resource("boiling-water-floods-a-warm-dry-line"), dt);
            net.step(dt[0]);
            assertEquals(dt[0], net.done, 1e-12);
            assertTrue(net.stats.iterations <= 280, "iterations: " + net.stats.iterations);

            // (a running plant whose line search never cuts that far: the same, bit for bit)
            Network on = NetworkDump.read(resource("plant69"), dt), off = NetworkDump.read(resource("plant69"), dt);
            for (int i = 0; i < 20; i++) {
                Network.WATCH_ITS = its;
                on.step(dt[0]);
                Network.WATCH_ITS = 0;
                off.step(dt[0]);
            }
            assertEquals(0, on.stats.watched);
            for (int i = 0; i < on.nodes.size(); i++) {
                org.junit.jupiter.api.Assertions.assertArrayEquals(off.nodes.get(i).m, on.nodes.get(i).m, 0, "node " + i);
                assertEquals(off.nodes.get(i).U, on.nodes.get(i).U, 0, "node " + i);
            }
        } finally {
            Network.WATCH_ITS = its;
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
        }
    }

    /**
     * A still's condensate line (LabAgent's still, sensible batch, steady boiling; 2026-11-24): 17 mL running full of
     * gasoline, its bubble squeezed to 1e-12 of the node. The flash's polish crawled one e-fold of the bubble a step
     * towards it (dT scaled with it, until the energy ran away), fell to the bracket 0.8 times a network step, and then
     * crawled on rounding; a third of the still's flash work. Now a shrinking bubble's step is taken in 1/Vg, an
     * overshoot past what the liquid can be squeezed backs off, and a step below resolution is accepted.
     */
    @Test
    void aStillsFullCondensateLineSolvesWithoutTheBracket() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT, count = MixFluid.COUNT, keepChord = Network.CHORD_PREDICT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            MixFluid.COUNT = true;
            String text;
            try (var in = ReplayTest.class.getResourceAsStream("/replay/still-sensible-1200.txt")) {
                text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            double[] dt = new double[1];
            Network net = NetworkDump.read(text, dt);
            long b0 = MixFluid.BRACKETS;
            int steps = 20;
            for (int i = 0; i < steps; i++) {
                net.step(dt[0]);
                assertEquals(dt[0], net.done, 1e-12, "step " + i + " covered");
            }
            double brackets = (MixFluid.BRACKETS - b0) / (double) steps;
            System.out.printf("still condensate line: %.2f brackets a step, %.1f iterations a step%n", brackets, net.stats.iterations / (double) steps);
            org.junit.jupiter.api.Assertions.assertTrue(brackets <= 0.3, "brackets a step: " + brackets);
            assertEquals(0, net.stats.failures);
            // (the old polish on the same steps, with the old Euler predictor: it does fall to the bracket here, and the
            // new one ends where it does. With CHORD_PREDICT on, even the old polish drops to 0.25 brackets/step.)
            MixFluid.SHRINK_STEP = false;
            MixFluid.STEP_FLOOR = false;
            Network.CHORD_PREDICT = false;
            Network old = NetworkDump.read(text, dt);
            long b1 = MixFluid.BRACKETS;
            for (int i = 0; i < steps; i++) old.step(dt[0]);
            Network.CHORD_PREDICT = keepChord;
            double oldBrackets = (MixFluid.BRACKETS - b1) / (double) steps;
            double worstT = 0, worstP = 0;
            for (int i = 0; i < net.nodes.size(); i++) {
                Network.Node a = net.nodes.get(i), b = old.nodes.get(i);
                if (a.fixed || a.mass() < 1e-6) continue;
                worstT = Math.max(worstT, Math.abs(a.T() - b.T()));
                if (a.level() <= 0.999) worstP = Math.max(worstP, Math.abs(a.P() - b.P()));
            }
            System.out.printf("  old polish: %.2f brackets a step; worst %.3g K, %.3g Pa apart%n", oldBrackets, worstT, worstP);
            // (0.7 a step before split's lam started at most 1; since, the old polish falls to the bracket 0.3 a step)
            org.junit.jupiter.api.Assertions.assertTrue(oldBrackets >= 0.2, "the old polish's brackets a step: " + oldBrackets);
            org.junit.jupiter.api.Assertions.assertTrue(worstT < 1e-3, "temperature off the old polish by " + worstT);
            org.junit.jupiter.api.Assertions.assertTrue(worstP < 1, "pressure off the old polish by " + worstP);
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.CHORD_PREDICT = keepChord;
            MixFluid.COUNT = count;
            MixFluid.SHRINK_STEP = true;
            MixFluid.STEP_FLOOR = true;
        }
    }

    /**
     * A player's boiler feed (2026-12-19, Incognito's SOLVER FAILED dump): a 0.19 L pipe piece 93 % full of 39 C water
     * with a 7 mg air bubble at 0.58 bar, joined above and below its water line to a boiling heat exchanger's inlet piece.
     * The top port's flow rests near zero, and 0.1 % of the bubble's air moves its pressure 50 Pa, so the flow there
     * flipped between carrying steam and air across many 10 Pa bands: ~257 sub-steps, and the step cut short at 5 %.
     * The pipes at the bubble take a bubble band (Network.bubbleBand); 40 such steps then run in ~4 sub-steps each, uncut,
     * and SPLIT_DP stays 10 Pa everywhere else (Baughn: rather than a wider SPLIT_DP everywhere).
     */
    @Test
    void feedBubbleBesideABoilingExchanger() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT;
        double share = Network.BUBBLE_SHARE;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            String text = resource("feed-bubble-beside-boiling-exchanger");
            double[] dt = new double[1];
            Network.BUBBLE_SHARE = 0;
            Network before = NetworkDump.read(text, dt);
            before.step(dt[0]);
            Network.BUBBLE_SHARE = share;
            Network net = NetworkDump.read(text, dt);
            int steps = 40;
            for (int i = 0; i < steps; i++) {
                net.step(dt[0]);
                assertEquals(dt[0], net.done, 1e-12, "step " + i + " covered");
            }
            System.out.printf("feed bubble: without the band %d sub-steps, %.3f of %.1f s; with it %d sub-steps, %d iterations, %d banded edge-steps over %d steps%n",
                before.stats.substeps, before.done, dt[0], net.stats.substeps, net.stats.iterations, net.stats.bubbleBands, steps);
            assertTrue(before.done < dt[0] / 2 || before.stats.substeps > 100, "the dump still stalls without the band");
            assertEquals(0, net.stats.failures, "failed sub-steps");
            assertEquals(0, net.stats.cut, "steps cut short");
            assertTrue(net.stats.substeps <= 250, "sub-steps: " + net.stats.substeps);
            assertTrue(net.stats.bubbleBands >= steps && net.stats.bubbleBands <= 2 * steps, "the pipes at the bubble: " + net.stats.bubbleBands);
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.BUBBLE_SHARE = share;
        }
    }

    /** The bubble band leaves the other plants' dumps as they solved: 40 steps each, with and without it. */
    @Test
    void bubbleBandLeavesOtherPlantsAlone() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT;
        double share = Network.BUBBLE_SHARE;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            for (String name : new String[]{"plant193", "plant69", "fill-near-full-from-50-bar", "baughn-workshop-hx", "baughn-workshop-stuck", "flue-chimney-dry-hotwell",
                "turbine-plant-vacuum-pocket-behind-a-wall", "baughn-boiler-riser"}) {
                String text = resource(name);
                long[][] r = new long[2][];
                for (int on = 0; on < 2; on++) {
                    Network.BUBBLE_SHARE = on == 0 ? 0 : share;
                    double[] dt = new double[1];
                    Network net = NetworkDump.read(text, dt);
                    for (int i = 0; i < 40; i++) net.step(dt[0]);
                    r[on] = new long[]{net.stats.iterations, net.stats.substeps, net.stats.failures, net.stats.bubbleBands};
                }
                System.out.printf("%s: without the band %d iterations, %d sub-steps; with it %d, %d (%d banded edge-steps)%n", name, r[0][0], r[0][1],
                    r[1][0], r[1][1], r[1][3]);
                assertEquals(r[0][2], r[1][2], name + ": failed sub-steps");
                assertTrue(r[1][1] <= r[0][1] + 1, name + ": sub-steps " + r[1][1] + " against " + r[0][1]);
                assertTrue(r[1][0] <= r[0][0] * 11 / 10 + 4, name + ": iterations " + r[1][0] + " against " + r[0][0]);
            }
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
            Network.BUBBLE_SHARE = share;
        }
    }

    static String resource(String name) throws Exception {
        try (var in = ReplayTest.class.getResourceAsStream("/replay/" + name + ".txt")) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    /**
     * Baughn's Large Boiler and its steam riser (2026-12-08, /elnlab fluiddump at the boiler): a 9-block alloy riser (0.61
     * L) up from the boiler's top port to an HP turbine's top inlet, 21 bar, the riser 62 % full of its walls' condensate.
     * The boiler's top port and the riser's foot were one plain edge: the steam rising through it
     * takes ~0.2 bar, which holds the condensate up until its head beats that. The game now gives a coupling across a
     * horizontal face the core's counter-current exchange (FluidWorld.EXCHANGE_PER_K x its conductance k, the upper side
     * as a): here k = 1 / (half the run's resistance + 1 / the port's k), 1.2e-11 at the boiler (alloy 6.75e-11 a block,
     * the boiler's port 6e-11), 1.49e-11 at the HP turbine's inlet (its port 2.16e-9), 4.5e-11 where the 3-block exhaust
     * run comes down onto the LP turbine (its port 6.9e-8); the dump's stream conductances (rho k / mu, steam at 1.3e-5
     * Pa s) agree within 2 %. Replayed as dumped: every stream conductance, the turbines' and pumps' settings, the boiler's
     * wall (800 W/K at 219 C, its fire) and the riser wall's temperature stay as they were, so this is the next minute
     * with the plant's inputs held, not a whole plant settling. Run on for ten minutes (not here): as dumped the riser fills
     * to 95 % and spills into the turbine's inlet at ~9 min; with the exchange it is down to 5 g (0.8 %) at ~8 min and stays.
     */
    @Test
    void boilerRiserDrainsThroughTheExchange() throws Exception {
        int depth = Network.MAX_DEPTH;
        boolean cut = Network.CUT_SHORT;
        try {
            Network.MAX_DEPTH = 8;
            Network.CUT_SHORT = true;
            String text;
            try (var in = ReplayTest.class.getResourceAsStream("/replay/baughn-boiler-riser.txt")) {
                text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            // (the mod's FluidWorld.EXCHANGE_PER_K: fluidcore compiles without the mod, so it can't name it. Water, so the
            // step's viscosity scale is 1)
            double ex = EXCHANGE_PER_K;
            String boiler = upperFirst(text, 14, 1, ex * 1.2e-11);
            String game = upperFirst(upperFirst(boiler, 4, 1, ex * 1.49e-11), 16, 12, ex * 4.5e-11);
            String[] names = {"as dumped", "exchange at the boiler", "as the game builds it"};
            String[] texts = {text, boiler, game};
            double[] end = new double[3];
            int steps = 1200;
            var out = new StringBuilder();
            for (int v = 0; v < 3; v++) {
                double[] dt = new double[1];
                Network net = NetworkDump.read(texts[v], dt);
                Network.Node riser = net.nodes.get(1), hp = net.nodes.get(4), hpOut = net.nodes.get(5);
                double w0 = 0;
                for (Network.Node n : net.nodes) if (!n.fixed) w0 += n.mw();
                out.append(String.format("%s:%n", names[v]));
                long t0 = System.nanoTime();
                for (int s = 0; s <= steps; s++) {
                    if (s % 100 == 0)
                        out.append(String.format("  %4.0f s: riser %.1f g liquid (level %.1f %%), %.2f bar; HP inlet %.2f g liquid, exhaust %.1f g%n", s * dt[0],
                            riser.liquidMass(0) * 1000, riser.level() * 100, riser.P() / 1e5, hp.liquidMass(0) * 1000, hpOut.liquidMass(0) * 1000));
                    if (s < steps) net.step(dt[0]);
                }
                out.append(String.format("  %.3f ms a step, %.1f iterations, %.1f solves, %.2f sub-steps a step; exchange edge-steps run %d, left out %d%n",
                    (System.nanoTime() - t0) / 1e6 / steps, net.stats.iterations / (double) steps, net.stats.solves / (double) steps,
                    net.stats.substeps / (double) steps, net.stats.exchangeSteps, net.stats.exchangeSkips));
                end[v] = riser.liquidMass(0);
                assertEquals(0, net.stats.failures, names[v] + ": failed sub-steps");
            }
            System.out.print(out);
            Files.writeString(TestOut.path("boiler-riser-replay.txt"), out);
            // (as dumped the riser fills on at its walls' 0.37 g/s; with the exchange it drains 0.7 g/s net. The HP turbine's
            // wet reading in the game was its exhaust's water, backed up from the LP side: its inlet stays dry in all three)
            org.junit.jupiter.api.Assertions.assertTrue(end[1] < end[0] - 0.02, "the exchange drains the riser: " + end[1] + " against " + end[0] + " kg");
            org.junit.jupiter.api.Assertions.assertTrue(end[2] < end[0] - 0.02, "as the game builds it, too: " + end[2] + " against " + end[0] + " kg");
        } finally {
            Network.MAX_DEPTH = depth;
            Network.CUT_SHORT = cut;
        }
    }

    /** FluidWorld.EXCHANGE_PER_K, the exchange per unit of a coupling's conductance; keep the two the same. */
    static final double EXCHANGE_PER_K = 10;

    /** The dump with its edge "a b" turned round (the upper side, b, first: its ports and stream conductances swapped) and given the exchange. */
    static String upperFirst(String text, int a, int b, double exchange) {
        var sb = new StringBuilder();
        boolean found = false;
        for (String line : text.split("\n")) {
            String[] w = line.trim().split(" ");
            if (w[0].equals("edge") && w[1].equals(String.valueOf(a)) && w[2].equals(String.valueOf(b)) && w[6].equals("PIPE")) {
                found = true;
                String t = w[1]; w[1] = w[2]; w[2] = t;
                t = w[3]; w[3] = w[4]; w[4] = t;
                t = w[5]; w[5] = w[10]; w[10] = t;
                w[8] = Double.toHexString(exchange);
                line = String.join(" ", w);
            }
            sb.append(line).append('\n');
        }
        if (!found) throw new IllegalArgumentException("no edge " + a + " " + b);
        return sb.toString();
    }
}
