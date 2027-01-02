package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.oil.Oil;
import mods.eln.oil.Spill;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Fuel, its fire and spills against somebody else's claim, with Open Parties and Claims itself: its veto on fire's spread
 * is a mixin on vanilla's code, no event a test could stand in for. Registered only with that mod, which nothing here
 * brings: put its jar in run/mods and run {@code -PelnGameTests=claims_*} (AdventurAgent 2026-12-25: a pool's fire crossed).
 */
public final class ClaimsCases {
    private ClaimsCases() {
    }

    /** The first chunk border from x 10 on: claims begin there. */
    static int border(TestContext c) {
        return (c.at(10, 0, 0).getX() + 15) & ~15;
    }

    public static void addTo(List<TestCase> cases) {
        if (!net.neoforged.fml.ModList.get().isLoaded("openpartiesandclaims")) return;
        for (var l : PourCases.Liquid.values()) if (l.burns > 0) cases.add(new Border(l));
        cases.add(new OwnersAct());
        cases.add(new TrailerInClaim());
        cases.add(new MachineFire());
    }

    /** The chunk of p claimed for a player who isn't there. */
    static void claim(TestContext c, BlockPos p) {
        claim(c, p, new UUID(1, 2));
    }

    static void claim(TestContext c, BlockPos p, UUID who) {
        try {
            Class<?> api = Class.forName("xaero.pac.common.server.api.OpenPACServerAPI");
            Object claims = api.getMethod("getServerClaimsManager").invoke(api.getMethod("get", net.minecraft.server.MinecraftServer.class).invoke(null, c.level().getServer()));
            Class.forName("xaero.pac.common.server.claims.api.IServerClaimsManagerAPI")
                .getMethod("claim", net.minecraft.resources.Identifier.class, UUID.class, int.class, int.class, int.class, boolean.class)
                .invoke(claims, c.level().dimension().identifier(), who, -1, p.getX() >> 4, p.getZ() >> 4, false);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The blocks on a trailer that stands in somebody's claim: their own trailer's owner may use them, a stranger may not; outside, anyone. */
    static final class TrailerInClaim implements TestCase {
        mods.eln.trailer.Trailer in, out;
        BlockPos inside;

        public String id() {
            return "claims_trailer";
        }

        public int width() {
            return 58;
        }

        public int depth() {
            return 42;
        }

        public int floorDepth() {
            return 42;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext c) {
            int border = border(c);
            inside = new BlockPos(border + 8, c.at(0, 1, 0).getY(), c.at(0, 0, 8).getZ());
            claim(c, inside);
            in = TrailerBedCases.spawn(c, inside, 30);
            out = TrailerBedCases.spawn(c, inside.west(16), 30);
        }

        /** The player puts a stone on it, and breaks it again: whether each was let. */
        private static String uses(TestContext c, mods.eln.trailer.Trailer t) {
            var l = c.level();
            BlockPos deck = mods.eln.bed.PlotGrid.anchor(t.carried().bed().plot), on = deck.above();
            var p = c.player();
            return c.withPlayerAt(p, t.position().add(0, 0, 2), 180, 0, () -> {
                c.holding(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE),
                    q -> c.rightClick(q, deck, net.minecraft.core.Direction.UP, net.minecraft.world.phys.Vec3.atBottomCenterOf(on)));
                boolean put = l.getBlockState(on).is(Blocks.STONE);
                l.setBlockAndUpdate(on, Blocks.STONE.defaultBlockState());
                boolean broke = c.inGameMode(p, net.minecraft.world.level.GameType.CREATIVE, () -> {
                    p.gameMode.handleBlockBreakAction(on, net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                        net.minecraft.core.Direction.UP, l.getMaxY(), 0);
                    return l.getBlockState(on).isAir();
                });
                l.removeBlock(on, false);
                return "put " + put + ", broke " + broke;
            });
        }

        public void measure(TestContext c) {
            String s = uses(c, out);
            c.check("outside the claim: anyone's", s.equals("put true, broke true"), s);
            s = uses(c, in);
            c.check("in another's claim: not a stranger's", s.equals("put false, broke false"), s);
            in.carried().bed().ownedBy(c.player().getUUID());
            s = uses(c, in);
            c.check("... but its owner's", s.equals("put true, broke true"), s);
            in.discard();
            out.discard();
        }
    }

    /** What a machine does for a player (OwnerActs), who isn't there: in their own claim it may, in another's not; outside anybody's may. */
    static final class OwnersAct implements TestCase {
        static final UUID OWNER = new UUID(1, 2), STRANGER = new UUID(3, 4);

        public String id() {
            return "claims_owner_acts";
        }

        public int width() {
            return 58;
        }

        public int height() {
            return 4;
        }

        public int depth() {
            return 42;
        }

        public int floorDepth() {
            return 42;
        }

        public void build(TestContext c) {
        }

        private static boolean breaks(TestContext c, UUID who, BlockPos at) {
            c.level().setBlockAndUpdate(at, Blocks.OAK_LOG.defaultBlockState());
            var drops = mods.eln.node.OwnerActs.breakBlock(c.level(), who, at, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE));
            boolean gone = c.level().getBlockState(at).isAir();
            c.check("it drops its log, or stays", gone ? drops != null && drops.size() == 1 : drops == null, drops + "");
            return gone;
        }

        public void measure(TestContext c) {
            int border = border(c);
            BlockPos in = new BlockPos(border + 8, c.at(0, 1, 0).getY(), c.at(0, 0, 8).getZ()), out = in.west(12);
            claim(c, in);
            c.check("the owner's machine in the claim", breaks(c, OWNER, in), "");
            c.check("a stranger's isn't let", !breaks(c, STRANGER, in), "");
            c.check("outside both are", breaks(c, OWNER, out) && breaks(c, STRANGER, out), "");
        }
    }

    /** A machine's accident by a border of claims: its fire burns in the claim it stands in, and not in another's; from outside, only outside. */
    static final class MachineFire implements TestCase {
        public String id() {
            return "claims_machine_fire";
        }

        public int width() {
            return 58;
        }

        public int height() {
            return 4;
        }

        public int depth() {
            return 42;
        }

        public int floorDepth() {
            return 42;
        }

        public boolean fires() {
            return true;
        }

        public void build(TestContext c) {
        }

        /** Oil fire set round at by a machine there: flames west and east of x = border. */
        private static String burns(TestContext c, BlockPos at, int border) {
            mods.eln.sim.process.destruct.Failure.ignite(c.level(), at, at, true);
            int west = 0, east = 0;
            for (BlockPos p : BlockPos.betweenClosed(at.offset(-2, -1, -2), at.offset(2, 2, 2)))
                if (c.level().getBlockState(p).is(Blocks.FIRE)) {
                    if (p.getX() < border) west++;
                    else east++;
                    c.level().setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                }
            return (west > 0) + " " + (east > 0);
        }

        /** The chunks east of x for who, along the whole floor (it lies anywhere across chunk borders in z). */
        private static void row(TestContext c, int x, UUID who) {
            for (int z = 0; z <= 41; z++) claim(c, new BlockPos(x, 1, c.at(0, 0, z).getZ()), who);
        }

        /** Residue at p that a burst vessel at from spilled: does it light itself. */
        private static boolean spill(TestContext c, BlockPos p, BlockPos from) {
            var level = c.level();
            if (from.equals(p)) {
                var n = new mods.eln.sim.fluid.FluidNode(mods.eln.oil.TankDescriptor.bucketsVolume(10), 0, 1, false);
                SpillCases.load(n, 690, 1e5, "eln:residue", 9);
                Spill.Rests.anew(level);
                new Spill(List.of(n)).pour(level, List.of(p));
            } else {
                level.setBlock(p, Oil.Cut.RESIDUE.block.get().defaultBlockState(), 2);
                ((mods.eln.oil.FuelBlock) Oil.Cut.RESIDUE.block.get()).lightItself(level, p, from);
            }
            var round = BlockPos.betweenClosed(p.offset(-6, 0, -6), p.offset(6, 3, 6));
            boolean lit = false;   // (looked at before any is cleared: a flame goes with the fuel under it)
            for (BlockPos q : round) lit |= level.getBlockState(q).is(Blocks.FIRE);
            for (BlockPos q : round) level.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
            return lit;
        }

        public void measure(TestContext c) {
            int border = border(c), next = border + 16;
            BlockPos in = new BlockPos(border, c.at(0, 1, 0).getY(), c.at(0, 0, 8).getZ()), other = new BlockPos(next, in.getY(), in.getZ());
            row(c, border, new UUID(1, 2));
            row(c, next, new UUID(3, 4));
            String s = burns(c, in.west(), border);
            c.check("a machine outside: fire outside, none in the claim", s.equals("true false"), s);
            s = burns(c, in, border);
            c.check("a machine in the claim: fire there, and outside", s.equals("true true"), s);
            s = burns(c, other.west(), next);
            c.check("a machine in the claim: none in the next one, somebody else's", s.equals("true false"), s);
            row(c, next, new UUID(1, 2));
            s = burns(c, other.west(), next);
            c.check("... unless that is the same player's", s.equals("true true"), s);
            // hot residue from a burst vessel: its flames follow the same rule
            c.check("a hot spill in the claim its vessel stood in: alight", spill(c, in.offset(8, 0, 14), in.offset(8, 0, 14)), "");
            c.check("... from a vessel outside: not", !spill(c, in.offset(8, 0, 14), in.offset(-8, 0, 14)), "");
            c.check("outside any: alight", spill(c, in.offset(-8, 0, 14), in.offset(-8, 0, 14)), "");
        }
    }

    /** A pool across the border, lit outside: no flame inside, ever. Fuel beside lava inside doesn't catch at once. A tank burst against the
     *  border spills outside only. */
    static final class Border implements TestCase {
        final PourCases.Liquid l;
        int first = -1, border, spilled, crossed;
        boolean lit;

        Border(PourCases.Liquid l) {
            this.l = l;
        }

        public String id() {
            return "claims_stop_" + l.id();
        }

        public int width() {
            return 58;
        }

        public int depth() {
            return 42;
        }

        public int floorDepth() {
            return 42;
        }

        public boolean fires() {
            return true;
        }

        public int ticks() {
            return 6000;
        }

        /** Blocks in the claim's columns, or in those west of it. */
        int count(TestContext c, boolean inside, Predicate<BlockState> what) {
            int n = 0;
            for (BlockPos p : BlockPos.betweenClosed(new BlockPos(inside ? border : c.at(0, 0, 0).getX(), c.at(0, 0, 0).getY(), c.at(0, 0, 0).getZ()),
                new BlockPos(inside ? border + 15 : border - 1, c.at(0, 4, 0).getY(), c.at(0, 0, 41).getZ()))) if (what.test(c.level().getBlockState(p))) n++;
            return n;
        }

        public void build(TestContext c) {
            var level = c.level();
            border = border(c);
            int k = border - c.at(0, 0, 0).getX();
            for (int z = 0; z <= 41; z++) claim(c, new BlockPos(border, 1, c.at(0, 0, z).getZ()));
            // the spill first, looked at at once
            Spill.Rests.anew(level);
            new Spill(List.of(SpillCases.residue(30))).pour(level, List.of(c.at(k - 1, 1, 34)));
            spilled = count(c, false, s -> s.is(Oil.Cut.RESIDUE.block.get()));
            crossed = count(c, true, s -> s.is(Oil.Cut.RESIDUE.block.get()));
            for (BlockPos p : BlockPos.betweenClosed(c.at(0, 1, 26), c.at(57, 1, 41))) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            // a pool 8 x 3 across the border; one block with lava beside it, inside
            for (BlockPos p : BlockPos.betweenClosed(c.at(k - 5, 1, 8), c.at(k + 4, 1, 12))) level.setBlock(p, Blocks.STONE.defaultBlockState(), 2);
            for (BlockPos p : BlockPos.betweenClosed(c.at(k - 4, 1, 9), c.at(k + 3, 1, 11))) level.setBlock(p, l.source(), 2);
            level.setBlock(c.at(k - 3, 2, 10), Blocks.FIRE.defaultBlockState(), 3);
            for (BlockPos p : BlockPos.betweenClosed(c.at(k + 4, 1, 19), c.at(k + 7, 1, 21))) level.setBlock(p, Blocks.STONE.defaultBlockState(), 2);
            level.setBlock(c.at(k + 5, 1, 20), Blocks.LAVA.defaultBlockState(), 2);
            level.setBlock(c.at(k + 6, 1, 20), l.source(), 3);
            lit = count(c, true, s -> s.is(Blocks.FIRE)) > 0;
            // (gone again: vanilla's own lava lights what is beside it in a claim too, in time)
            level.setBlock(c.at(k + 5, 1, 20), Blocks.STONE.defaultBlockState(), 2);
            for (int t = 1; t < ticks(); t += 2) {
                int now = t;
                c.after(t, () -> {
                    if (first < 0 && count(c, true, s -> s.is(Blocks.FIRE)) > 0) first = now;
                });
            }
        }

        public void measure(TestContext c) {
            c.line(l + ": sources left outside " + count(c, false, s -> l.in(s.getFluidState()) && s.getFluidState().isSource()) + ", flames there " + count(c, false, s -> s.is(Blocks.FIRE)));
            c.check("no flame inside", first < 0, "tick " + first);
            c.check("nor beside lava there at once", !lit, "");
            c.check("the spill stays outside", spilled == 30 && crossed == 0, spilled + " outside, " + crossed + " inside");
        }
    }
}
