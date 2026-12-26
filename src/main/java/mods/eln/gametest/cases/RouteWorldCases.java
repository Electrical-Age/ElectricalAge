package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.RouteWorlds;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.BitSet;
import java.util.HexFormat;
import java.util.List;

/**
 * The routes both kits find in random little worlds (RouteWorlds), each point, join and refusal, and what the server's gate
 * says to each, against a digest: a change to the placers that means to change no route changes none here. The pipe routes
 * whose first search crosses itself have a digest of their own (crossing: which scenes, a set of bits). After a change that
 * means to change routes: read the texts it wrote (run/route-worlds/) against the old ones, then take the new digests.
 */
public final class RouteWorldCases {
    private RouteWorldCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Routes(RouteWorlds.Group.CABLE_FREE, "", "30 routed, 2 across themselves, b20c99c3bdfa267e"));
        cases.add(new Routes(RouteWorlds.Group.CABLE_JOINED, "", "31 routed, 1 across themselves, 937676ed796274cc"));
        cases.add(new Routes(RouteWorlds.Group.CABLE_NO_RESTS, "", "24 routed, 2 across themselves, 03a0bc5105a745a9"));
        cases.add(new Routes(RouteWorlds.Group.CABLE_PREVIEW, "", "27 routed, 3 across themselves, 50f21230a9ab4939"));
        cases.add(new Routes(RouteWorlds.Group.PIPE_FREE, "d4ee3231a81fb3b37710bbc9452bb1f885570d",
            "139 routed, 21 across themselves, d1e087752f8a689c and bac4e098907746ce"));
        cases.add(new Routes(RouteWorlds.Group.PIPE_JOINED, "041b000484800210021040052080044008084449388024002d34014100040452a100aa000186182501954d12",
            "180 routed, 21 across themselves, e7c15027d2569fc6 and e3bb305ee919c625"));
    }

    private record Routes(RouteWorlds.Group group, String crossing, String golden) implements TestCase {
        /** Its scenes: a cable's search takes some ten times a pipe's, and few pipes find a way only past the old pipe's own
         *  voxels (three of these 350). */
        private int scenes() {
            return switch (group) {
                case PIPE_FREE -> 150;
                case PIPE_JOINED -> 350;
                default -> 40;
            };
        }

        @Override
        public String id() {
            return "route_worlds_" + group.name().toLowerCase(java.util.Locale.ROOT);
        }

        @Override
        public int ticks() {
            return 2;
        }

        @Override
        public void build(TestContext ctx) {
        }

        @Override
        public void measure(TestContext ctx) {
            long t0 = System.nanoTime();
            List<RouteWorlds.Found> found = RouteWorlds.routes(group, scenes());
            BitSet listed = BitSet.valueOf(HexFormat.of().parseHex(crossing)), crosses = new BitSet();
            StringBuilder rest = new StringBuilder(), those = new StringBuilder(), all = new StringBuilder();
            int routed = 0, lost = 0;
            for (int i = 0; i < found.size(); i++) {
                RouteWorlds.Found f = found.get(i);
                String line = i + " " + f.text() + "\n";
                (listed.get(i) ? those : rest).append(line);
                all.append(line);
                if (f.crosses()) crosses.set(i);
                if (f.routed()) routed++;
                else if (listed.get(i)) lost++;   // (one that crosses itself is shown and refused as such, not for want of a way round)
            }
            String is = routed + " routed, " + crosses.cardinality() + " across themselves, " + digest(rest) + (crossing.isEmpty() ? "" : " and " + digest(those));
            boolean same = is.equals(golden);
            Path to = Path.of("route-worlds", group + ".txt");
            if (!same) {
                try {
                    Files.createDirectories(to.getParent());
                    Files.writeString(to, all);
                } catch (java.io.IOException e) {
                    is += " (not written: " + e + ")";
                }
                is += "; across themselves: " + HexFormat.of().formatHex(crosses.toByteArray());
            }
            ctx.check("the routes of " + group, same, is + ", in " + (System.nanoTime() - t0) / 1_000_000 + " ms" + (same ? "" : "; was " + golden + "; each route in " + to));
            ctx.check("a route is told as crossing itself, not as none", lost == 0, lost + " of " + listed.cardinality() + " lost");
        }

        private static String digest(CharSequence s) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.toString().getBytes(StandardCharsets.UTF_8)), 0, 8);
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
