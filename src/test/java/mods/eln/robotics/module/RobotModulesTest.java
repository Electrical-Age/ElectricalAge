package mods.eln.robotics.module;

import mods.eln.robotics.module.RobotModules.Refusal;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static net.minecraft.core.Direction.*;
import static org.junit.jupiter.api.Assertions.*;

class RobotModulesTest {
    static final Vec3i CORE = Vec3i.ZERO;

    /** Put there if it can be; what refused it. */
    static Refusal put(RobotModules m, ModuleType t, Vec3i on, Direction side) {
        Refusal r = m.refuses(t, on, side);
        if (r == null) m.put(t, on, side);
        return r;
    }

    static Set<Vec3i> cells(Vec3i... v) {
        return Set.of(v);
    }

    @Test
    void directions() {
        for (Direction f : Direction.Plane.HORIZONTAL) for (Direction d : Direction.values()) {
            assertEquals(d, RobotModules.toRobot(RobotModules.toWorld(d, f), f));
            assertEquals(mods.eln.robotics.motion.Footprint.turned(d.getUnitVec3i(), f), RobotModules.toWorld(d, f).getUnitVec3i());
        }
    }

    @Test
    void theMast() {
        var m = new RobotModules();
        assertNull(put(m, ModuleType.MAST, CORE, DOWN));
        Vec3i mast = new Vec3i(0, -1, 0), end = new Vec3i(0, -2, 0);
        assertEquals(DOWN, m.mast().facing());
        assertEquals(Refusal.ONE_MAST, m.refuses(ModuleType.MAST, CORE, UP));
        assertEquals(cells(CORE, mast), m.footprint(0).cells());
        assertEquals(cells(CORE, mast, end, new Vec3i(0, -3, 0)), m.footprint(2).cells());
        double bare = m.mastForce(true);
        assertTrue(bare < 0 && m.mastForce(false) > 0, "it goes down by itself, not up");
        assertNull(put(m, ModuleType.SAW, mast, DOWN));
        assertEquals(end, m.tip().at);
        assertEquals(NORTH, m.tip().facing());
        assertEquals(cells(CORE, mast, end, new Vec3i(0, -3, 0), new Vec3i(0, -4, 0)), m.footprint(2).cells());
        assertEquals(cells(CORE, mast, end), m.footprint(0).cells());
        assertTrue(m.mastForce(true) < bare);
        assertEquals(Refusal.MAST_END, m.refuses(ModuleType.FRAME, end, EAST));
        assertEquals(Refusal.HOLDS, m.keeps(m.mast()));
        assertNull(m.keeps(m.tip()));
        assertEquals(List.of(UP), m.links(end));
        assertEquals(List.of(UP), m.links(mast), "the tubes hold the one on the end, not the case");
        assertNull(put(m, ModuleType.CRATE, mast, EAST));
        assertTrue(m.turn(m.tip()));
        assertEquals(EAST, m.tip().facing());
    }

    @Test
    void whatIsInTheWay() {
        var m = new RobotModules();
        assertNull(put(m, ModuleType.SAW, CORE, EAST));
        Vec3i saw = new Vec3i(1, 0, 0);
        assertEquals(EAST, m.get(saw).facing());
        assertEquals(Refusal.TAKEN, m.refuses(ModuleType.FRAME, CORE, EAST));
        assertEquals(Refusal.TAKEN, m.refuses(ModuleType.FRAME, saw, WEST));
        assertEquals(Refusal.TOO_FAR, m.refuses(ModuleType.FRAME, saw, EAST));
        m.turn(m.get(saw));
        assertEquals(SOUTH, m.get(saw).facing());
        assertEquals(Refusal.SAW_WAY, m.refuses(ModuleType.FRAME, saw, SOUTH));
        m.turn(m.get(saw));
        assertEquals(NORTH, m.get(saw).facing(), "past the core");
        // a mast along the robot's side, over the saw: what lies there can't be built in
        assertNull(put(m, ModuleType.FRAME, CORE, SOUTH));
        assertNull(put(m, ModuleType.FRAME, new Vec3i(0, 0, 1), UP));
        assertNull(put(m, ModuleType.MAST, new Vec3i(0, 1, 1), NORTH));
        assertEquals(Refusal.TAKEN, m.refuses(ModuleType.FRAME, CORE, UP), "the mast is there");
        assertNull(put(m, ModuleType.FRAME, saw, UP));
        assertNull(put(m, ModuleType.FRAME, new Vec3i(1, 1, 0), NORTH));
        assertEquals(Refusal.MAST_WAY, m.refuses(ModuleType.FRAME, new Vec3i(1, 1, -1), WEST), "only the mast's own end goes there");
        assertNull(m.keeps(m.get(new Vec3i(0, 0, 1))), "the one above it hangs on the mast's case");
    }

    /** Put on and taken off at random, everything keeps hanging on the core, and nothing is ever in the mast's or a saw's way. */
    @Test
    void anyOrder() {
        Random r = new Random(931);
        int[] refused = new int[Refusal.values().length];
        for (int run = 0; run < 3000; run++) {
            var m = new RobotModules();
            for (int i = 0; i < 40; i++) {
                var all = List.copyOf(m.all());
                RobotModule one = all.isEmpty() ? null : all.get(r.nextInt(all.size()));
                if (r.nextInt(5) == 0 && one != null) {
                    if (m.keeps(one) == null) m.take(one);
                } else if (r.nextInt(6) == 0 && one != null) m.turn(one);
                else {
                    Refusal no = put(m, ModuleType.values()[r.nextInt(4)], one == null || r.nextInt(4) == 0 ? CORE : one.at, Direction.getRandom(net.minecraft.util.RandomSource.create(r.nextLong())));
                    if (no != null) refused[no.ordinal()]++;
                }
                check(m);
            }
        }
        for (Refusal no : Refusal.values()) assertTrue(no == Refusal.HOLDS || refused[no.ordinal()] > 0, no + " never came up");
    }

    static void check(RobotModules m) {
        assertTrue(m.all().size() <= RobotModules.MAX);
        RobotModule tip = m.tip();
        Set<Vec3i> held = new HashSet<>(Set.of(CORE));
        while (held.addAll(m.all().stream().filter(x -> x != tip && java.util.Arrays.stream(Direction.values()).anyMatch(d -> held.contains(x.at.relative(d)))).map(x -> x.at).toList())) ;
        assertEquals(m.all().size() - (tip == null ? 0 : 1), held.size() - 1, "hangs in the air");
        for (int out : new int[]{0, 1, 5, RobotModules.MAST_REACH}) assertEquals(1 + m.all().size() + (m.mast() == null ? 0 : out), m.footprint(out).cells().size(), "two in one place, " + out + " out");
        for (RobotModule x : m.all()) {
            if (x.type == ModuleType.SAW) assertTrue(m.get(x.at.relative(x.facing())) == null && !x.at.relative(x.facing()).equals(CORE), "a saw into the robot");
            for (Direction d : m.links(x.at)) assertTrue(m.links(x.at.relative(d)).contains(d.getOpposite()) || x == tip, "a link from one side only");
        }
    }
}
