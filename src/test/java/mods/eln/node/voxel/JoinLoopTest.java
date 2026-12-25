package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tries for a route with joins (JoinLoop), by what each try gives: which come after which, and which is the answer. */
class JoinLoopTest {
    /**
     * A kind whose tries give these in turn: "x" crosses the old run, "o" lies over it where the lay refuses it, "s" crosses
     * itself, "n" is no route, "!" a refusal the player reads as it is, "j" can't join there; anything else is a good route.
     * again: how often it goes on after crossing itself. The tries it was asked for are in tries: f freed, F on its face.
     */
    private static final class Script extends JoinLoop<String> {
        final List<String> tries = new ArrayList<>();
        private final String[] gives;
        /** How often its own legs were told that the world changed. */
        private final int[] afresh;

        Script(boolean faces, int again, String... gives) {
            this(faces, again, new int[1], gives);
        }

        private Script(boolean faces, int again, int[] afresh, String... gives) {
            super("run", faces, new Own<>() {
                private int left = again;

                @Override
                public void afresh() {
                    afresh[0]++;
                }

                @Override
                public Next next(RoutePlacer.Routed<String> r) {
                    return !r.path().startsWith("s") ? Next.FINE : left-- > 0 ? Next.AGAIN : Next.NONE;
                }

                @Override
                public Next none(String error) {
                    return error.equals("no time") ? Next.UNKNOWN : Next.NONE;
                }
            });
            this.gives = gives;
            this.afresh = afresh;
        }

        @Override
        RoutePlacer.Routed<String> route(boolean free, boolean onFace, boolean again) {
            assertEquals(!asGate && !tries.isEmpty(), again);
            String g = gives[tries.size()];
            tries.add((free ? "f" : "-") + (onFace ? "F" : "-"));
            return g.startsWith("n") ? new RoutePlacer.Routed<>(g, 0, null) : g.startsWith("!") ? RoutePlacer.Routed.said(g) : new RoutePlacer.Routed<>(null, 1, g);
        }

        private boolean asGate;

        @Override
        boolean crosses(RoutePlacer.Routed<String> r) {
            return r.path().startsWith("x");
        }

        @Override
        boolean overOld(RoutePlacer.Routed<String> r) {
            return r.path().startsWith("o");
        }

        @Override
        RoutePlacer.Routed<String> joining(RoutePlacer.Routed<String> r) {
            return r.path().startsWith("j") ? RoutePlacer.Routed.said("can't join") : r;
        }

        String answer(boolean gate) {
            asGate = gate;
            RoutePlacer.Routed<String> r = gate ? given() : search();
            assertEquals(gives.length, tries.size(), "each answer asked for once: " + tries);
            int faults = 0;   // (each but one that ends the tries: another follows it)
            for (int i = 0; i + 1 < gives.length; i++) if (gives[i].startsWith("x") || gives[i].startsWith("o")) faults++;
            assertEquals(gate ? 0 : faults, afresh[0]);
            return (r.error() != null ? r.error() : r.path()) + " " + tries;
        }
    }

    private static String cable(String... gives) {
        return new Script(true, 1, gives).answer(false);
    }

    private static String pipe(String... gives) {
        return new Script(false, 1, gives).answer(false);
    }

    @Test
    void eachFaultAtAJoinIsTriedOnce() {
        assertEquals("a [f-]", cable("a"));
        assertEquals("a [f-, --]", cable("x", "a"));
        assertEquals("a [f-, --, -F]", cable("x", "x", "a"));
        assertEquals("a [f-, fF]", cable("o", "a"));
        assertEquals("a [f-, fF, -F]", cable("o", "o", "a"));
        assertEquals("a [f-, fF, -F]", cable("o", "x", "a"));
        assertEquals("it crosses the run it joins [f-, --, -F]", cable("x", "o", "o"));
        assertEquals("a [f-, --]", pipe("x", "a"));   // (it lies on no face)
        assertEquals("it crosses the run it joins [f-, --]", pipe("x", "x"));
    }

    @Test
    void aSearchThatFindsNothingEndsThem() {
        assertEquals("none [f-]", cable("none"));
        assertEquals("none [f-, --]", pipe("x", "none"));
        assertEquals("can't join [f-]", pipe("j"));
        assertEquals("can't join [f-, --]", pipe("x", "j"));
    }

    @Test
    void theRouteThatCrossesItselfIsTheAnswerIfNoneGoesRound() {
        assertEquals("a [f-, f-]", pipe("s", "a"));
        assertEquals("s1 [f-, f-]", pipe("s1", "s2"));
        assertEquals("s1 [f-, f-]", pipe("s1", "none"));
        assertEquals("s1 [f-, f-]", pipe("s1", "j"));
        assertEquals("no time [f-, f-]", pipe("s1", "no time"));
        assertEquals("s1 [f-, f-, --]", pipe("s1", "x", "x"));
        assertEquals("a [f-, f-, --]", pipe("s1", "x", "a"));
        assertEquals("s1 [f-, f-, --, -F]", cable("s1", "x", "o", "o"));
    }

    /** A given route that breaks the rule with the joined runs freed is tried without them freed too (it may have been found
     *  so: a port's jog goes by what is free), and refused for the first reason. */
    @Test
    void aGivenRouteIsTriedWithTheJoinsFreedAndNot() {
        for (boolean faces : new boolean[]{false, true}) {
            assertEquals("a [f-]", new Script(faces, 1, "a").answer(true));
            assertEquals("a [f-, --]", new Script(faces, 1, "n1", "a").answer(true));
            assertEquals("a [f-, --]", new Script(faces, 1, "x", "a").answer(true));
            assertEquals(RoutePlacer.doesntFit("n1") + " [f-, --]", new Script(faces, 1, "n1", "n2").answer(true));
            assertEquals(RoutePlacer.doesntFit("it crosses the run it joins") + " [f-, --]", new Script(faces, 1, "o", "n2").answer(true));
            assertEquals("!inside [f-]", new Script(faces, 1, "!inside").answer(true));
            assertEquals("can't join [f-]", new Script(faces, 1, "j").answer(true));
            assertEquals("s [f-]", new Script(faces, 1, "s").answer(true));   // (the lay says that)
        }
        assertTrue(RoutePlacer.doesntFit("n1").contains("n1"));
    }
}
