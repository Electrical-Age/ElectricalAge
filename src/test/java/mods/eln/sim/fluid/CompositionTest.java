package mods.eln.sim.fluid;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The one-line contents of a fluid container for players (Baughn 2026-11-04: every share over 1% of the volume). */
public class CompositionTest {
    @Test
    void steamOverWaterShowsBoth() {
        // a 2 L pipe holding 1 L of water at 150 °C: a little steam, which made Jade say only "steam"
        FluidNode n = new FluidNode(0.002, 0, 1, false).fill(1.0 * Water.RHO_L / 1000, Water.psat(423), 423);
        String c = EaUnits.composition(n);
        assertTrue(c.matches("[0-9.]+ g steam, 14\\.[0-9] B water"), c);   // (1 L is 14193 mB at 958 kg/m³: 14.2 B)
    }

    @Test
    void aTraceStaysOut() {
        // a full pipe of water: the bubble of vapour over it is far under 1%
        FluidNode n = new FluidNode(0.002, 0, 1, false).fill(0.002 * Water.RHO_L, Water.P_ATM, 300);
        assertEquals(String.format("%.1f B water", 0.002 * Water.RHO_L / EaUnits.KG_PER_MB_WATER / 1000), EaUnits.composition(n));
    }

    @Test
    void underABucketInMillibuckets() {
        // 500 mB of water in a 2 L pipe (1.7 % of it): under a bucket, in mB
        double kg = 500 * EaUnits.KG_PER_MB_WATER;
        FluidNode n = new FluidNode(0.002, 0, 1, false).fill(kg, Water.P_ATM, 300);
        assertTrue(EaUnits.composition(n).matches("[0-9.]+ g air, ([0-9.]+ g steam, )?500 mB water"), EaUnits.composition(n));
    }

    @Test
    void aTankNamesItsTraces() {
        // 25 mB of water left in a 12 B tank: under 1%, so Contents named only the air while Liquid read 25 mB
        double V = 12000 * EaUnits.KG_PER_MB_WATER / Water.RHO_L;
        FluidNode n = new FluidNode(V, 0, 1, false).fill(25 * EaUnits.KG_PER_MB_WATER, Water.P_ATM, 300);
        assertTrue(EaUnits.composition(n).matches("[0-9.]+ g air(, [0-9.]+ g steam)?"), EaUnits.composition(n));
        assertTrue(EaUnits.composition(n, EaUnits.TRACE_MB).matches("[0-9.]+ g air, ([0-9.]+ g steam, )?2[0-9](\\.[0-9]+)? mB water"), EaUnits.composition(n, EaUnits.TRACE_MB));
    }

    @Test
    void aTankNamesAnOilTrace() {
        // the reported case: a little oil left in an iron tank of air (diesel standing in for heavy oil)
        TestSpecies.defineAll();
        int oil = TestSpecies.id("diesel");
        double V = 12000 * EaUnits.KG_PER_MB_WATER / Water.RHO_L, mb = 24;
        FluidNode n = TestSpecies.node(V, 0, 1, 300, Water.P_ATM, oil, mb * EaUnits.KG_PER_MB_WATER / Water.RHO_L * SpeciesRegistry.get().byId(oil).rhoL);
        assertTrue(EaUnits.composition(n).matches("[0-9.]+ g air"), EaUnits.composition(n));
        assertTrue(EaUnits.composition(n, EaUnits.TRACE_MB).matches("[0-9.]+ g air, 2[34](\\.[0-9]+)? mB diesel"), EaUnits.composition(n, EaUnits.TRACE_MB));
    }

    @Test
    void aFilmReadsAsATrace() {
        // Baughn's tank 2026-12-25: 0.014 mB of residue, which never boils, in hot air
        TestSpecies.defineAll();
        int residue = TestSpecies.id("residue");
        double V = 12000 * EaUnits.KG_PER_MB_WATER / Water.RHO_L, kgPerMb = EaUnits.KG_PER_MB_WATER / Water.RHO_L * SpeciesRegistry.get().byId(residue).rhoL;
        assertEquals("trace of residue", EaUnits.liquidLine(TestSpecies.node(V, 0, 1, 440, 1.5e5, residue, 0.014 * kgPerMb)));
        String some = EaUnits.liquidLine(TestSpecies.node(V, 0, 1, 440, 1.5e5, residue, 24 * kgPerMb));
        assertTrue(some.matches("2[34](\\.[0-9]+)? mB, .*%"), some);
        String none = EaUnits.liquidLine(new FluidNode(V, 0, 1, false).fill(0, 1.5e5, 440));
        assertTrue(none.startsWith("0.000 mB, 0"), none);
    }

    @Test
    void otherSpeciesAlphabetically() {
        TestSpecies.defineAll();
        int oil = TestSpecies.id("diesel");
        double V = 0.01;
        FluidNode n = TestSpecies.node(V, 0, 1, 300, Water.P_ATM, SpeciesRegistry.WATER, 0.4 * V * Water.RHO_L, oil, 0.3 * V * 840);
        String c = EaUnits.composition(n);
        assertTrue(c.matches("[0-9.]+ g air, 42\\.[0-9] B diesel, [0-9.]+ g steam, 56\\.[0-9] B water"), c);
    }

    /** Tank readouts: both sides as volume, the fill's buckets rounded down so it doesn't read full early. */
    @Test
    void tankReadsAsVolumes() {
        assertEquals("350 mB / 500 mB", EaUnits.tank(350, 500));
        assertEquals("700 mB / 4.0 B", EaUnits.tank(700, 4000));
        assertEquals("2.3 B / 4.0 B", EaUnits.tank(2351, 4000));
        assertEquals("3.9 B / 4.0 B", EaUnits.tank(3999, 4000));
        assertEquals("4.0 B / 4.0 B", EaUnits.tank(4001, 4000));
        assertEquals("0 mB / 4.0 B", EaUnits.tank(0, 4000));
        assertEquals("4.0 B / 4.0 B", EaUnits.tank(3999.99999, 4000));   // (a full tank's mass/rho rounding)
        assertEquals("499 mB / 500 mB", EaUnits.tank(499.6, 500));
    }
}
