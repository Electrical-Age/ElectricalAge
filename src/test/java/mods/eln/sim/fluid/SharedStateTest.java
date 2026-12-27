package mods.eln.sim.fluid;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * States taken instead of solved again (board #118): a run's piece takes its run's (FluidNode.takeShareOf), a stepped node
 * its network's core's (takeSolved). Both read as the node solved from the same contents does, and cost no solve.
 */
public class SharedStateTest {
    /** The same contents, volume and height as n, solved on their own. */
    static FluidNode solvedAlone(FluidNode n) {
        FluidNode o = new FluidNode(n.volume, n.z, n.height, false);
        o.setShareOf(n, 1);
        o.update();
        return o;
    }

    static void near(double want, double got, double rel, double abs, String what) {
        assertEquals(want, got, rel * Math.abs(want) + abs, what);
    }

    static void assertReadsAs(FluidNode want, FluidNode got, String what) {
        near(want.T(), got.T(), 1e-6, 0, what + ": T");
        near(want.P(), got.P(), 1e-5, 0, what + ": P");
        near(want.pVapour(), got.pVapour(), 1e-5, 1e-3, what + ": vapour pressure");
        near(want.mLiquid(), got.mLiquid(), 1e-6, 1e-9 * want.mass(), what + ": liquid water");
        near(want.mVapour(), got.mVapour(), 1e-5, 1e-9 * want.mass(), what + ": water vapour");
        near(want.liquidVolume(), got.liquidVolume(), 1e-6, 1e-9 * want.volume, what + ": liquid volume");
        for (int id = 0; id < Math.max(want.speciesBound(), got.speciesBound()); id++) {
            near(want.liquid(id), got.liquid(id), 1e-5, 1e-9 * want.mass(), what + ": liquid " + id);
            near(want.vapour(id), got.vapour(id), 1e-5, 1e-9 * want.mass(), what + ": vapour " + id);
            // (a liquid under a billionth of the contents is the split's smoothing: it may round to none in one of the two,
            // and its layer with it)
            if (want.liquid(id) > 1e-9 * want.mass()) near(top(want, id), top(got, id), 1e-6, 1e-9, what + ": top of the layer of " + id);
        }
        near(want.level(), got.level(), 1e-5, 1e-9, what + ": level");
        for (double f : new double[]{0, 0.1, 0.5, 1}) {
            near(want.pressureAt(f), got.pressureAt(f), 1e-5, 0, what + ": pressure at " + f);
            near(want.pressureOver(f, 0.3), got.pressureOver(f, 0.3), 1e-5, 0, what + ": pressure over " + f);
        }
    }

    static double top(FluidNode n, int id) {
        return n.layerTop(n.layerOf(id));
    }

    static List<FluidNode> runs() {
        int diesel = TestSpecies.id("diesel"), gasoline = TestSpecies.id("gasoline"), gas = TestSpecies.id("natural_gas"), residue = TestSpecies.id("residue");
        double V = 0.05;
        return List.of(
            FluidNode.air(V, 2, 3),
            new FluidNode(V, 2, 3, false).fill(0.3 * V * Water.RHO_L, 3e5, 390),
            new FluidNode(V, 2, 3, false).fill(0.999 * V * Water.RHO_L, 5e5, 300),
            TestSpecies.node(V, 2, 3, 420, 0, SpeciesRegistry.WATER, 0.05),
            TestSpecies.node(V, 2, 3, 300, Water.P_ATM, gas, 0.02),
            TestSpecies.node(V, 2, 3, 310, Water.P_ATM, SpeciesRegistry.WATER, 0.3 * V * Water.RHO_L, diesel, 0.3 * V * 840),
            TestSpecies.node(V, 2, 3, 350, Water.P_ATM, gasoline, 5, diesel, 8, gas, 0.01),
            TestSpecies.node(V, 2, 3, 600, Water.P_ATM, residue, 1e-9, SpeciesRegistry.WATER, 0.02));
    }

    @Test
    void aPieceReadsAsItsOwnContentsSolvedAndSolvesNothing() {
        int k = 0;
        for (FluidNode run : runs()) {
            String what = "run " + k++;
            FluidNode piece = new FluidNode(run.volume * 0.13, 2.5, 0.8, false);   // (lower than its run: its own head)
            long before = FluidNode.SOLVES;
            piece.takeShareOf(run, 0.13);
            assertEquals(run.T(), piece.T(), 0.0, what);
            assertEquals(run.P(), piece.P(), 0.0, what);
            assertEquals(0, FluidNode.SOLVES - before, what + ": taken and read with no solve");
            assertReadsAs(solvedAlone(piece), piece, what);
            assertEquals(run.energy * 0.13, piece.energy, 0.0, what + ": energy");
        }
    }

    /** Something is written into the run and not solved: its pieces take the state of what it holds now. */
    @Test
    void aWriteIntoTheRunIsSolvedBeforeItIsShared() {
        FluidNode run = new FluidNode(0.05, 0, 1, false).fill(5, 3e5, 390), piece = new FluidNode(0.01, 0, 1, false);
        run.mAir += 0.1;
        run.energy += 5e4;
        piece.takeShareOf(run, 0.2);
        assertReadsAs(solvedAlone(piece), piece, "after a write of air and heat");
        run.addMass(TestSpecies.id("diesel"), 0.5);
        piece.takeShareOf(run, 0.2);
        assertReadsAs(solvedAlone(piece), piece, "after a write of a new species");
        // and into the piece, once it has its share
        piece.mWater += 0.3;
        piece.energy += 1e5;
        piece.update();
        assertReadsAs(solvedAlone(piece), piece, "a piece written into");
    }

    /** Water, steam, diesel and gas through three vessels, some without some of the species. */
    static FluidNetwork plant(boolean fuel) {
        FluidNetwork net = new FluidNetwork();
        FluidNode a = net.add(new FluidNode(0.02, 0, 0.5, false).fill(6, 3e5, 400));
        FluidNode b = net.add(new FluidNode(0.03, 0, 0.5, false).fill(2, 1e5, 300));
        FluidNode c = net.add(new FluidNode(0.01, 0.5, 0.5, false).fill(0, 1e5, 300));
        if (fuel) {
            b.addMass(TestSpecies.id("diesel"), 4);
            b.energy = b.energyAt(300);
            b.update();
        }
        net.connect(a, 0.9, b, 0.9, 1e-7);
        net.connect(b, 0.9, c, 0, 1e-7);
        return net;
    }

    @Test
    void aSteppedNodeReadsAsItsContentsSolvedAndSolvesNothing() {
        for (boolean fuel : new boolean[]{false, true}) {
            FluidNetwork net = plant(fuel);
            for (int tick = 0; tick < 100; tick++) {
                net.nodes.get(0).heat += 2000;
                long before = FluidNode.SOLVES;
                net.step(0.05);
                assertEquals(0, FluidNode.SOLVES - before, "tick " + tick + (fuel ? ", fuel" : "") + ": solves of its own");
                if (tick % 10 != 0) continue;
                for (int i = 0; i < 3; i++)
                    assertReadsAs(solvedAlone(net.nodes.get(i)), net.nodes.get(i), "tick " + tick + " node " + i + (fuel ? ", fuel" : ""));
            }
            assertTrue(net.nodes.get(0).mWater < 5.95, "something flowed: " + net.nodes.get(0).mWater);
            // (a device writes into it between steps: solved again, then stepped from there)
            FluidNode c = net.nodes.get(2);
            c.mWater += 0.5;
            c.energy += 0.5 * 4186 * 60;
            c.update();
            assertReadsAs(solvedAlone(c), c, "written into");
            net.step(0.05);
            assertReadsAs(solvedAlone(c), c, "and stepped");
        }
    }

    /** A device writes into a node while its network's background step runs: the result and the write, solved together. */
    @Test
    void aWriteDuringABackgroundStepIsSolvedWithItsResult() throws Exception {
        long budget = CoreStep.budgetNanos;
        try {
            FluidNetwork net = plant(true);
            net.step(0.05);
            CoreStep.budgetNanos = 1_000_000_000L;
            for (FluidNode n : net.nodes) n.slowSteps = CoreStep.HEAVY_AFTER * 2;
            assertTrue(!net.begin(0.05) && net.pending(), "a background step runs");
            FluidNode b = net.nodes.get(1), c = net.nodes.get(2);
            c.mWater += 0.5;
            c.energy += 0.5 * 4186 * 60;
            c.update();
            double held = c.mWater;
            for (int i = 0; i < 1000 && !net.core.jobDone(); i++) Thread.sleep(5);
            net.nodes.get(0).heat += 5e5;   // (for the step after: this one began without it)
            long before = FluidNode.SOLVES;
            net.begin(0.05);
            assertEquals(1, FluidNode.SOLVES - before, "only the node written into is solved");
            assertTrue(c.mWater >= held - 0.05, "the write is kept: " + c.mWater + " of " + held);
            assertReadsAs(solvedAlone(c), c, "written into");
            assertReadsAs(solvedAlone(b), b, "not written into");
            // (still heavy, begin started the next step too: it changes nothing these nodes show until it is applied)
            assertTrue(net.pending(), "the next background step runs");
            FluidNode a = net.nodes.get(0);
            double T = a.T(), P = a.pressureAt(0.2);
            for (int i = 0; i < 1000 && !net.core.jobDone(); i++) Thread.sleep(5);
            assertEquals(T, a.T(), 0.0, "T while the next step runs");
            assertEquals(P, a.pressureAt(0.2), 0.0, "port pressure while the next step runs");
            net.begin(0.05);
            assertTrue(a.T() > T + 0.5, "and its result, once applied: " + T + " K to " + a.T());
            net.abandon();
        } finally {
            CoreStep.budgetNanos = budget;
        }
    }
}
