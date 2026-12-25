package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.oil.TankElement;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.SpeciesRegistry;
import mods.eln.sim.fluid.Water;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/** Burst vessels: how strong the blast is, and what they spill (oil/Spill; Baughn 2026-12-25). */
public final class SpillCases {
    private SpillCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Blast());
    }

    static final double COLD = Water.T_AMBIENT, OVER_IRON = 45e5;

    /** Species key to buckets, as pairs. */
    static void load(FluidNode n, double T, double pa, Object... what) {
        n.fill(0, Water.P_ATM, T);
        for (int i = 0; i < what.length; i += 2) {
            int id = SpeciesRegistry.get().id((String) what[i]);
            double[][] mix = SpeciesRegistry.get().mixture(id, true);
            double kg = ((Number) what[i + 1]).doubleValue() * 1000 * mods.eln.fluid.FluidSpecies.kgPerMb(id, false);
            if (mix == null) EaUnits.add(n, id, kg, T, false);
            else for (int j = 0; j < mix[0].length; j++) EaUnits.add(n, (int) mix[0][j], kg * mix[1][j], T, false);
        }
        n.update();
        // air on top until it is over pa
        for (int i = 0; i < 200 && n.P() < pa; i++) {
            double m = Math.max(1e-6, (pa * 1.02 - n.P()) * Math.max(1e-6, n.volume - n.liquidVolume()) / (Water.R_AIR * T));
            n.mAir += m;
            n.energy += m * Water.CV_AIR * (T - Water.T0);
            n.update();
        }
    }

    /** An iron tank box with its lowest corner at p. */
    static TankElement box(TestContext c, BlockPos p, int sx, int sy, int sz) {
        TankElement first = null;
        for (int y = 0; y < sy; y++)
            for (int x = 0; x < sx; x++)
                for (int z = 0; z < sz; z++) {
                    TankElement t = PlumbingCases.tank(c, PlumbingCases.IRON_TANK, p.offset(x, y, z), mods.eln.misc.Direction.XN);
                    if (first == null) first = t;
                }
        return first;
    }

    /**
     * The blast of a bursting tank goes by what its contents set free, flashing to 1 atm: nothing for cold liquid, however
     * much of it (a cold 3 x 3 x 3 of gasoline went off like TNT: its heat over 0 C was counted), and for hot oil what is
     * over its boiling point.
     */
    static final class Blast implements TestCase {
        static final Object[][] ROWS = {
            // liquid, buckets a tank, C, blocks along each side, least and most strength
            {"eln:gasoline", 11, 20, 1, 1.0, 1.0}, {"eln:gasoline", 11, 20, 2, 1.0, 1.0}, {"eln:gasoline", 11, 20, 3, 1.0, 1.0},
            {"eln:residue", 11, 20, 3, 1.0, 1.0}, {"eln:residue", 11, 300, 2, 1.0, 1.0}, {"eln:water", 11, 20, 3, 1.0, 1.0},
            {"eln:gasoline", 8, 200, 2, 3.0, 4.0}, {"eln:water", 8, 240, 1, 2.0, 4.0}, {"eln:crude_oil", 9, 260, 2, 2.0, 4.0}};
        final List<Float> radii = new ArrayList<>();
        final List<String> said = new ArrayList<>();
        TankElement burst;
        BlockPos at;
        java.util.function.Consumer<net.neoforged.neoforge.event.level.ExplosionEvent.Start> hear;

        public String id() {
            return "burst_blast_goes_by_what_flashes";
        }

        public int width() {
            return 21;
        }

        public int height() {
            return 20;
        }

        public int depth() {
            return 21;
        }

        public int floorDepth() {
            return 21;
        }

        public int ticks() {
            return 30;
        }

        static float strength(Object[] row) {
            int side = (Integer) row[3], blocks = side * side * side;
            var n = new FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(12) * blocks, 0, side, false);
            load(n, Water.T0 + (Integer) row[2], OVER_IRON, row[0], (Integer) row[1] * blocks);
            return mods.eln.sim.process.destruct.Failure.explosionStrength(TankElement.flashEnergy(n));
        }

        public void build(TestContext c) {
            for (Object[] row : ROWS) {
                float s = strength(row);
                String what = String.format("%s %d C, %d x %d x %d: %.2f", row[0], row[2], row[3], row[3], row[3], s);
                c.line("blast: " + what);
                if (s < (Double) row[4] - 1e-3 || s > (Double) row[5] + 1e-3) said.add(what);
            }
            // and one in the world
            at = c.at(9, 1, 9);
            burst = box(c, at, 2, 2, 2);
            load(burst.vessel, COLD, OVER_IRON, "eln:gasoline", 80);
            hear = e -> {
                if (BlockPos.containing(e.getExplosion().center()).closerThan(at, 4)) radii.add(e.getExplosion().radius());
            };
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.level.ExplosionEvent.Start.class, hear);
        }

        public void measure(TestContext c) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(hear);
            c.check("strengths by the contents", said.isEmpty(), said.toString());
            c.check("a cold 2 x 2 x 2 of gasoline bursts, weakly", burst.isBurnt() && radii.size() == 1 && radii.get(0) < 1.05f, burst.isBurnt() + " " + radii);
        }
    }
}
