package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.oil.FuelBlock;
import mods.eln.oil.Latex;
import mods.eln.oil.Oil;
import mods.eln.oil.Pour;
import mods.eln.reservoir.Reservoir;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Crude, the column's liquid cuts and latex poured into the world (oil/Pour, FuelBlock; Baughn 2026-12-25): their buckets,
 * how far and fast they flow, what stops them, that they burn and end, and who gets out of them. The ones that need
 * fire to burn run apart (TestCase.fires).
 */
public final class PourCases {
    private PourCases() {
    }

    /** What each is expected to do: its flow (blocks, ticks a block) and vanilla's odds to catch and to burn away. */
    enum Liquid {
        CRUDE(3, 30, 60, 40), GASOLINE(7, 5, 100, 100), DIESEL(3, 10, 5, 20), HEAVYOIL(2, 40, 0, 10), RESIDUE(1, 60, 0, 5), LATEX(3, 30, 0, 0);

        final int reach, ticks, catches, burns;

        Liquid(int reach, int ticks, int catches, int burns) {
            this.reach = reach;
            this.ticks = ticks;
            this.catches = catches;
            this.burns = burns;
        }

        FlowingFluid fluid() {
            return this == CRUDE ? Oil.CRUDE.get() : this == LATEX ? Latex.SOURCE.get() : Oil.Cut.valueOf(name()).source.get();
        }

        Item bucket() {
            return fluid().getBucket();
        }

        BlockState source() {
            return fluid().defaultFluidState().createLegacyBlock();
        }

        boolean in(FluidState f) {
            return !f.isEmpty() && f.getType().isSame(fluid());
        }

        String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Buckets());
        for (Liquid l : Liquid.values()) cases.add(new Flow(l));
        cases.add(new Stops());
        cases.add(new Placed());
        cases.add(new Lakes());
        cases.add(new Odds());
        cases.add(new Upstream());
        cases.add(new Strike());
        cases.add(new Dispensed());
        for (Liquid l : Liquid.values()) cases.add(new Swim(l));
        for (Liquid l : Liquid.values()) {
            cases.add(new Burn(l, false));
            if (l != Liquid.LATEX) cases.add(new Burn(l, true));
        }
        cases.add(new Lava());
        for (Liquid l : Liquid.values()) if (l.burns > 0) for (int deep = 1; deep <= 2; deep++) cases.add(new BurnsOn(l, deep));
        cases.add(new Refilled());
        cases.add(new OldFlame());
        cases.add(new Ledge());
        cases.add(new Under());
        cases.add(new Refused());
        cases.add(new Rain());
        cases.add(new Unlit());
    }

    static BlockState at(TestContext c, BlockPos p) {
        return c.level().getBlockState(p);
    }

    static boolean fire(TestContext c, BlockPos p) {
        return at(c, p).is(net.minecraft.tags.BlockTags.FIRE);
    }

    /** Stone from (x0, y0, z0) to (x1, y1, z1), of the structure. */
    static void stone(TestContext c, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (BlockPos p : BlockPos.betweenClosed(c.at(x0, y0, z0), c.at(x1, y1, z1))) c.floor(p.immutable());
    }

    static int count(TestContext c, int w, int h, int d, java.util.function.Predicate<BlockState> what) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(c.at(0, 0, 0), c.at(w - 1, h - 1, d - 1))) if (what.test(at(c, p))) n++;
        return n;
    }

    abstract static class Room implements TestCase {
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
    }

    /** Each bucket emptied into air, tall grass and water, in pits a block wide, and filled again from there; and drained and
     *  filled through its fluid handler, as another mod's tank does. */
    static final class Buckets extends Room {
        static final String[] INTO = {"air", "grass", "water"};
        final StringBuilder wrong = new StringBuilder();

        public String id() {
            return "poured_fuel_buckets";
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 12, 1, 6);
            for (Liquid l : Liquid.values()) {
                String tank = roundTrip((BucketItem) l.bucket()), id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(l.bucket()).toString();
                if (!tank.equals("drained 1000: 1 minecraft:bucket, filled 1000: 1 " + id)) wrong.append(l).append(" with a tank: ").append(tank).append("; ");
                for (int i = 0; i < 3; i++) {
                    BlockPos p = c.at(1 + 2 * l.ordinal(), 1, 1 + 2 * i);
                    if (i == 1) c.level().setBlock(p.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                    c.level().setBlock(p, (i == 0 ? Blocks.AIR : i == 1 ? Blocks.SHORT_GRASS : Blocks.WATER).defaultBlockState(), 3);
                    String what = l + " into " + INTO[i] + ": ";
                    BucketItem b = (BucketItem) l.bucket();
                    if (!b.emptyContents(null, c.level(), p, null, null)) wrong.append(what).append("stayed full; ");
                    if (!at(c, p).equals(l.source()) || at(c, p).isAir()) wrong.append(what).append(at(c, p)).append("; ");
                    ItemStack got = at(c, p).getBlock() instanceof net.minecraft.world.level.block.BucketPickup from
                        ? from.pickupBlock(null, c.level(), p, at(c, p)) : ItemStack.EMPTY;
                    if (!got.is(b)) wrong.append(what).append("filled with ").append(got).append("; ");
                    if (!at(c, p).isAir()) wrong.append(what).append("left ").append(at(c, p)).append("; ");
                }
            }
        }

        /** What moved and what is in the slot after each: 1000 mB drained from the bucket, then filled again with them. */
        static String roundTrip(BucketItem item) {
            var slot = new net.minecraft.world.SimpleContainer(new ItemStack(item));
            var fluid = net.neoforged.neoforge.transfer.fluid.FluidResource.of(item.getContent());
            String did = "";
            for (boolean drain : new boolean[]{true, false}) {
                var h = net.neoforged.neoforge.transfer.access.ItemAccess.forHandlerIndexStrict(net.neoforged.neoforge.transfer.item.VanillaContainerWrapper.of(slot), 0)
                    .getCapability(net.neoforged.neoforge.capabilities.Capabilities.Fluid.ITEM);
                if (h == null) return did + "no handler";
                try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                    did += (drain ? "drained " + h.extract(fluid, 1000, tx) : ", filled " + h.insert(fluid, 1000, tx));
                    tx.commit();
                }
                did += ": " + slot.getItem(0);
            }
            return did;
        }

        public void measure(TestContext c) {
            c.check("poured out and scooped up again: the same bucket, nothing left", wrong.isEmpty(), wrong.toString());
        }
    }

    /** One bucket on a floor: how far and how fast; two sources with a gap don't make a third; without them all dries up. */
    static final class Flow extends Room {
        final Liquid l;
        int first = -1, reached, sources, after;
        boolean between;

        Flow(Liquid l) {
            this.l = l;
        }

        public String id() {
            return "poured_" + l.id() + "_flows";
        }

        public int ticks() {
            return l.ticks * (2 * l.reach + 8) + 40;
        }

        int far(TestContext c) {
            int far = 0;
            for (int x = 0; x < 21; x++)
                for (int z = 0; z < 21; z++)
                    if (l.in(c.level().getFluidState(c.at(x, 1, z)))) far = Math.max(far, Math.abs(x - 10) + Math.abs(z - 10));
            return far;
        }

        public void build(TestContext c) {
            c.level().setBlock(c.at(10, 1, 10), l.source(), 3);
            for (int t = 1; t < l.ticks * l.reach + 20; t++) {
                int now = t;
                c.after(t, () -> {
                    if (first < 0 && far(c) == l.reach) first = now;
                });
            }
            c.after(l.ticks * (l.reach + 2) + 10, () -> {
                reached = far(c);
                c.level().setBlock(c.at(12, 1, 10), l.source(), 3);
            });
            c.after(l.ticks * (l.reach + 5) + 10, () -> {
                between = l.in(c.level().getFluidState(c.at(11, 1, 10)));
                sources = count(c, 21, 3, 21, s -> l.in(s.getFluidState()) && s.getFluidState().isSource());
                for (int x : new int[]{10, 12}) c.level().setBlock(c.at(x, 1, 10), Blocks.AIR.defaultBlockState(), 3);
            });
        }

        public void measure(TestContext c) {
            after = count(c, 21, 3, 21, s -> !s.getFluidState().isEmpty());
            c.line(l + " reached " + reached + " blocks in " + first + " ticks");
            c.check("flows " + l.reach + " blocks", reached == l.reach, "" + reached);
            c.check("a block in " + l.ticks + " ticks", first >= l.ticks * l.reach && first <= l.ticks * l.reach + 2, first + " ticks");
            c.check("two sources never make a third", between && sources == 2, sources + " sources, " + (between ? "" : "not ") + "flowing between them");
            c.check("without its source it dries up", after == 0, after + " blocks left");
        }
    }

    /** Poured on a ledge over a pond, beside a fire, lava and a machine: it goes round, and takes nothing's place. */
    static final class Stops extends Room {
        static final Liquid[] ROWS = {Liquid.CRUDE, Liquid.GASOLINE, Liquid.LATEX};
        final StringBuilder wrong = new StringBuilder();

        public String id() {
            return "poured_fuel_stops_at_water_and_fire";
        }

        public int ticks() {
            return 240;
        }

        public void build(TestContext c) {
            for (int i = 0; i < ROWS.length; i++) {
                int z = 1 + 7 * i;
                // a trough: a shelf at y 3 (x 1-3), then a pond 3 deep (x 4-8)
                stone(c, 0, 1, z - 1, 9, 4, z + 1);
                for (int x = 1; x <= 8; x++) {
                    c.level().setBlock(c.at(x, 4, z), Blocks.AIR.defaultBlockState(), 3);
                    if (x >= 4) for (int y = 1; y <= 3; y++) c.level().setBlock(c.at(x, y, z), Blocks.WATER.defaultBlockState(), 3);
                }
                c.level().setBlock(c.at(3, 4, z), ROWS[i].source(), 3);
                // a fire, and lava walled in but for the fuel's side, each two blocks from a source on the floor
                c.level().setBlock(c.at(14, 1, z), ROWS[i].source(), 3);
                c.level().setBlock(c.at(16, 1, z), Blocks.FIRE.defaultBlockState(), 3);
                c.level().setBlock(c.at(12, 1, z), Blocks.LAVA.defaultBlockState(), 3);
                for (BlockPos p : new BlockPos[]{c.at(11, 1, z), c.at(12, 1, z - 1), c.at(12, 1, z + 1)}) c.floor(p);
            }
        }

        public void measure(TestContext c) {
            for (int i = 0; i < ROWS.length; i++) {
                int z = 1 + 7 * i, lost = 0, out = 0;
                for (int x = 4; x <= 8; x++) {
                    for (int y = 1; y <= 3; y++) if (!at(c, c.at(x, y, z)).equals(Blocks.WATER.defaultBlockState())) lost++;
                    if (ROWS[i].in(c.level().getFluidState(c.at(x, 4, z)))) out++;
                }
                c.check(ROWS[i] + " over a pond leaves its water", lost == 0, lost + " blocks lost");
                c.check(ROWS[i] + " lies on it, one block out", out == 1, out + " blocks out");
                c.check(ROWS[i] + " doesn't put out a fire", fire(c, c.at(16, 1, z)) && ROWS[i].in(c.level().getFluidState(c.at(15, 1, z))), at(c, c.at(16, 1, z)) + "");
                c.check(ROWS[i] + " leaves lava", at(c, c.at(12, 1, z)).equals(Blocks.LAVA.defaultBlockState())
                    && ROWS[i].in(c.level().getFluidState(c.at(13, 1, z))), at(c, c.at(12, 1, z)) + "");
            }
        }
    }

    /** Pour.place, a spill's way in: a source stays, a flowing block dries up, and neither takes a block's, a fire's, water's
     *  or a source's place. */
    static final class Placed implements TestCase {
        final StringBuilder got = new StringBuilder();

        public String id() {
            return "poured_fuel_placed";
        }

        public int width() {
            return 9;
        }

        public int ticks() {
            return 80;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 8, 1, 2);
            Block[] in = {Blocks.AIR, Blocks.WATER, Blocks.FIRE, Blocks.STONE};
            for (int i = 0; i < in.length; i++) {
                BlockPos p = c.at(1 + 2 * i, 1, 1);
                c.level().setBlock(p, in[i].defaultBlockState(), 3);
                got.append(Pour.place(c.level(), p, Oil.Cut.GASOLINE.source.get(), 8)).append(at(c, p).is(in[i]) ? " kept; " : "; ");
            }
            BlockPos full = c.at(1, 1, 1), two = c.at(4, 2, 1);
            got.append(Pour.place(c.level(), full, Oil.Cut.GASOLINE.source.get(), 4)).append("; ");
            got.append(Pour.place(c.level(), two, Oil.Cut.GASOLINE.source.get(), 2)).append(" ").append(c.level().getFluidState(two).getAmount()).append("; ");
            got.append(Pour.place(c.level(), two, Oil.Cut.GASOLINE.source.get(), 5)).append(" ").append(c.level().getFluidState(two).getAmount()).append("; ");
            got.append(Pour.place(c.level(), two, Oil.Cut.NATURALGAS.source.get(), 8)).append("; ");
            got.append(Pour.place(c.level(), c.at(6, 2, 1), Oil.Cut.GASOLINE.source.get(), 0)).append("; ");
            BlockPos away = c.at(0, 1, 1).east(100000);
            got.append(Pour.place(c.level(), away, Oil.Cut.GASOLINE.source.get(), 8)).append(c.level().isLoaded(away) ? " and loaded it" : "");
        }

        public void measure(TestContext c) {
            c.check("a source into air, water, fire, stone; flowing over the source; into air at 2, over it at 5; a gas; none; far off",
                got.toString().equals("true; false kept; false kept; false kept; false; true 2; true 5; false; false; false"), got.toString());
            FluidState f = c.level().getFluidState(c.at(1, 1, 1));
            c.check("the source stays", f.isSource() && Liquid.GASOLINE.in(f), "" + f);
            c.check("the flowing block dried up", at(c, c.at(4, 2, 1)).isAir(), at(c, c.at(4, 2, 1)) + "");
        }
    }

    /** A bucket of fuel (and of crude, and of water in an oil lake) emptied into a lake's cell and filled there again: the
     *  lake holds what it held. */
    static final class Lakes extends OilCases.Base {
        final StringBuilder wrong = new StringBuilder();

        public String id() {
            return "poured_fuel_in_a_lake_is_its_own";
        }

        public void build(TestContext c) {
            r = OilCases.lake(c);
            long was = r.amount();
            BlockPos p = c.at(3, 2, 1);
            for (Item b : new Item[]{Liquid.GASOLINE.bucket(), Liquid.LATEX.bucket(), Items.WATER_BUCKET, Liquid.CRUDE.bucket()})
                for (boolean swept : new boolean[]{false, true}) {
                    if (swept && b == Liquid.CRUDE.bucket()) continue;   // (swept, the lake has taken it in: oil_lake_buckets)
                    ((BucketItem) b).emptyContents(null, c.level(), p, null, null);
                    if (swept) OilCases.sweepAll(c, r);
                    BlockState s = at(c, p);
                    ItemStack got = s.getBlock() instanceof net.minecraft.world.level.block.BucketPickup from ? from.pickupBlock(null, c.level(), p, s) : ItemStack.EMPTY;
                    if (!got.is(b) || r.amount() != was)
                        wrong.append(b).append(swept ? " swept" : "").append(": ").append(got).append(", ").append(r.amount() - was).append(" mB; ");
                    OilCases.sweepAll(c, r);
                }
            if (OilCases.level(c, 3, 2, 1) == 0) wrong.append("the cell isn't the lake's again: ").append(at(c, p));
        }

        public void measure(TestContext c) {
            c.check("each bucket back, the lake's record as it was", wrong.isEmpty(), wrong.toString());
            OilCases.cleanup(c, r);
        }
    }

    /** The odds vanilla's fire asks for, with the switch on and off; a lake's oil has none. */
    static final class Odds implements TestCase {
        final StringBuilder wrong = new StringBuilder();

        public String id() {
            return "poured_fuel_fire_odds";
        }

        public int width() {
            return 3;
        }

        void ask(TestContext c, Liquid l, BlockState s, int catches, int burns, String how) {
            BlockPos p = c.at(1, 1, 1);
            int a = s.getFireSpreadSpeed(c.level(), p, Direction.UP), b = s.getFlammability(c.level(), p, Direction.UP);
            boolean stands = s.isFlammable(c.level(), p, Direction.UP), lava = s.ignitedByLava(c.level(), p, Direction.UP);
            if (a != catches || b != burns || stands != burns > 0 || lava != burns > 0)
                wrong.append(l).append(how).append(": ").append(a).append(" / ").append(b).append(stands ? ", fire stands" : "").append(lava ? ", lava lights" : "").append("; ");
        }

        public void build(TestContext c) {
            for (Liquid l : Liquid.values()) {
                ask(c, l, l.source(), l.catches, l.burns, "");
                ask(c, l, l.fluid().getFlowing(3, false).createLegacyBlock(), l.catches, l.burns, " flowing");
                Pour.fires = false;
                try {
                    ask(c, l, l.source(), 0, 0, " switched off");
                    if (((FuelBlock) l.source().getBlock()).light(c.level(), c.at(1, 1, 1), null)) wrong.append(l).append(" lit though switched off; ");
                } finally {
                    Pour.fires = true;
                }
            }
            ask(c, Liquid.CRUDE, Oil.RESERVOIR_BLOCK.get().defaultBlockState(), 0, 0, " of a lake");
        }

        public void measure(TestContext c) {
            c.check("catches and burns away as the fluid does", wrong.isEmpty(), wrong.toString());
        }
    }

    /** A burnt flowing block at the foot of a fall, round a corner: it finds its source, and uses it up at Pour.usesUp. */
    static final class Upstream extends Room {
        final StringBuilder wrong = new StringBuilder();

        public String id() {
            return "poured_fuel_burns_from_its_source";
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 4, 10, 2);
            for (int x = 1; x <= 3; x++) c.level().setBlock(c.at(x, 10, 1), Blocks.AIR.defaultBlockState(), 3);
            for (int y = 1; y <= 10; y++) c.level().setBlock(c.at(4, y, 1), Blocks.AIR.defaultBlockState(), 3);
            c.level().setBlock(c.at(1, 10, 1), Liquid.GASOLINE.source(), 3);
        }

        public void measure(TestContext c) {
            BlockPos foot = c.at(8, 1, 1), source = c.at(1, 10, 1);
            BlockState s = at(c, foot);
            c.check("it reached the foot of the fall", Liquid.GASOLINE.in(s.getFluidState()) && !s.getFluidState().isSource(), "" + s);
            BlockPos found = FuelBlock.source(c.level(), foot);
            c.check("traced to its source", source.equals(found), found + ", not " + source);
            // (burnt n times over: each time 1 in 10 that the source goes)
            int n = 4000, gone = 0;
            for (int i = 0; i < n; i++) {
                s.onCaughtFire(c.level(), foot, Direction.UP, null, ItemStack.EMPTY);
                if (at(c, source).isAir()) {
                    gone++;
                    c.level().setBlock(source, Liquid.GASOLINE.source(), 2);
                }
            }
            c.check("about 1 flowing block burnt in 10 uses up the source", gone > 320 && gone < 480, gone + " of " + n);
            at(c, source).onCaughtFire(c.level(), source, Direction.UP, null, ItemStack.EMPTY);
            c.check("a burnt source is gone", at(c, source).isAir(), "" + at(c, source));
            c.check("with no source, there is none to find", FuelBlock.source(c.level(), foot) == null, "" + FuelBlock.source(c.level(), foot));
        }
    }

    /** A flint and steel and a fire charge used on a pool: the surface is lit; not latex, and not with the switch off. */
    static final class Strike implements TestCase {
        final StringBuilder got = new StringBuilder();

        public String id() {
            return "poured_fuel_lit_by_hand";
        }

        public int width() {
            return 9;
        }

        String use(TestContext c, int x, Item with) {
            var p = c.player();
            BlockPos pool = c.at(x, 1, 1);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(with));
            c.inGameMode(p, GameType.SURVIVAL, () -> c.withPlayerAt(p, Vec3.atBottomCenterOf(pool.above()).add(0, 0, -1), 0, 60,
                () -> c.rightClick(p, pool.below(), Direction.UP, Vec3.atBottomCenterOf(pool))));
            ItemStack left = p.getMainHandItem();
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            return (fire(c, pool.above()) ? "lit" : "dark") + (left.isEmpty() ? ", used up" : ", worn " + left.getDamageValue()) + "; ";
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 8, 1, 2);
            Liquid[] in = {Liquid.GASOLINE, Liquid.RESIDUE, Liquid.LATEX, Liquid.CRUDE};
            for (int i = 0; i < 4; i++) c.level().setBlock(c.at(1 + 2 * i, 1, 1), in[i].source(), 3);
            got.append(use(c, 1, Items.FLINT_AND_STEEL)).append(use(c, 3, Items.FIRE_CHARGE)).append(use(c, 5, Items.FLINT_AND_STEEL));
            Pour.fires = false;
            try {
                got.append(use(c, 7, Items.FLINT_AND_STEEL));
            } finally {
                Pour.fires = true;
            }
        }

        public void measure(TestContext c) {
            c.check("gasoline, residue with a fire charge, latex, crude switched off",
                got.toString().equals("lit, worn 1; lit, used up; dark, worn 0; dark, worn 0; "), got.toString());
        }
    }

    /** A dispenser with a flint and steel, facing a pool: the surface is lit and the fuel stays; not latex, and nothing
     *  with the fuel under a roof. (The game's dispenser "catches fire" the block before it, which here is burning it up.) */
    static final class Dispensed implements TestCase {
        static final Liquid[] IN = {Liquid.GASOLINE, Liquid.HEAVYOIL, Liquid.LATEX, Liquid.GASOLINE};

        public String id() {
            return "poured_fuel_lit_by_a_dispenser";
        }

        public int width() {
            return 16;
        }

        public int ticks() {
            return 6;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 15, 1, 2);
            c.floor(c.at(14, 2, 1));
            for (int i = 0; i < 4; i++) {
                BlockPos p = c.at(1 + 4 * i, 1, 1);
                c.level().setBlock(p.east(), IN[i].source(), 3);
                c.level().setBlock(p, Blocks.DISPENSER.defaultBlockState().setValue(net.minecraft.world.level.block.DispenserBlock.FACING, Direction.EAST), 3);
                ((net.minecraft.world.level.block.entity.DispenserBlockEntity) c.level().getBlockEntity(p)).setItem(0, new ItemStack(Items.FLINT_AND_STEEL));
                c.level().setBlock(p.above(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            }
        }

        public void measure(TestContext c) {
            StringBuilder got = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                BlockPos p = c.at(1 + 4 * i, 1, 1);
                var stack = ((net.minecraft.world.level.block.entity.DispenserBlockEntity) c.level().getBlockEntity(p)).getItem(0);
                got.append(fire(c, p.east().above()) ? "lit" : "dark").append(IN[i].in(c.level().getFluidState(p.east())) ? "" : ", gone");
                // (the game's dispenser wears its tool on anything that doesn't burn, latex too: not looked at)
                if (IN[i].burns > 0) got.append(", worn ").append(stack.getDamageValue());
                got.append("; ");
            }
            c.check("gasoline, heavy oil, latex, gasoline under stone",
                got.toString().equals("lit, worn 1; lit, worn 1; dark; dark, worn 0; "), got.toString());
        }
    }

    /** A pig in a pool two deep, steered at a place on the shore, gets there. (By itself no animal looks for a way out: the
     *  game plans paths from water only.) */
    static final class Swim implements TestCase {
        final Liquid l;
        Pig pig;
        int out = -1;
        double low = 9;

        Swim(Liquid l) {
            this.l = l;
        }

        public String id() {
            return "poured_" + l.id() + "_lets_a_pig_out";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public int floorDepth() {
            return 10;
        }

        public int ticks() {
            return 1200;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 9, 2, 9);
            for (int x = 2; x <= 4; x++)
                for (int z = 2; z <= 4; z++) for (int y = 1; y <= 2; y++) c.level().setBlock(c.at(x, y, z), l.source(), 3);
            pig = EntityTypes.PIG.create(c.level(), EntitySpawnReason.COMMAND);
            pig.setPos(Vec3.atBottomCenterOf(c.at(3, 1, 3)));
            c.level().addFreshEntity(pig);
            int y = c.at(0, 3, 0).getY();
            for (int t = 1; t < ticks(); t++) {
                int now = t;
                c.after(t, () -> {
                    if (out >= 0) return;
                    low = Math.min(low, pig.getY() - y);
                    if (pig.onGround() && pig.getY() >= y - 0.01) out = now;
                    else pig.getMoveControl().setWantedPosition(c.at(7, 3, 7).getX() + 0.5, y, c.at(7, 3, 7).getZ() + 0.5, 1.25);
                });
            }
        }

        public void measure(TestContext c) {
            c.line(l + ": out after " + out + " ticks");
            c.check("out of the pool, alive", out > 0 && pig.isAlive(), out + " ticks, " + String.format("%.2f", low) + " at the lowest, now " + pig.position());
            pig.discard();
        }
    }

    /** Fuel lit at its edge, on a floor or at the foot of a fall its source feeds from above: it ends. Times go to the log. */
    static final class Burn extends Room {
        final Liquid l;
        final boolean fall;
        int gone = -1, most;

        Burn(Liquid l, boolean fall) {
            this.l = l;
            this.fall = fall;
        }

        public String id() {
            return "poured_" + l.id() + (fall ? "_fall" : "_pool") + (l.burns > 0 ? "_burns_out" : "_never_burns");
        }

        public boolean fires() {
            return true;
        }

        public int ticks() {
            return l.burns == 0 ? 1200 : 24000;
        }

        BlockPos source(TestContext c) {
            return fall ? c.at(10, 14, 10) : c.at(10, 1, 10);
        }

        public void build(TestContext c) {
            if (fall) {
                stone(c, 10, 13, 10, 10, 13, 10);
                for (int[] d : new int[][]{{9, 10}, {10, 9}, {10, 11}}) stone(c, d[0], 14, d[1], d[0], 14, d[1]);
            }
            c.level().setBlock(source(c), l.source(), 3);
            int lit = l.ticks * ((fall ? 16 : 0) + l.reach + 2);
            c.after(lit, () -> {
                // a flame on the edge of what lies on the floor
                BlockPos edge = c.at(fall ? 11 : 10, 1, 10).relative(Direction.NORTH, l.reach);
                if (!l.in(c.level().getFluidState(edge))) c.check("it lies on the floor", false, edge + ": " + at(c, edge));
                c.level().setBlock(edge.above(), Blocks.FIRE.defaultBlockState(), 3);
            });
            for (int t = lit + 5; t < ticks(); t += 5) {
                int now = t - lit;
                c.after(t, () -> {
                    if (gone >= 0) return;
                    if (now % 20 == 0) most = Math.max(most, count(c, 21, 20, 21, s -> s.is(Blocks.FIRE)));
                    if (!l.in(c.level().getFluidState(source(c)))) gone = now;
                    // (a flame that died before it caught: another)
                    else if (l.burns > 0 && now % 600 == 0 && count(c, 21, 20, 21, s -> s.is(Blocks.FIRE)) == 0) {
                        c.line("the flame went out by itself");
                        BlockPos edge = c.at(fall ? 11 : 10, 1, 10).relative(Direction.NORTH, l.reach);
                        if (at(c, edge.above()).isAir()) c.level().setBlock(edge.above(), Blocks.FIRE.defaultBlockState(), 3);
                    }
                });
            }
        }

        public void measure(TestContext c) {
            int left = count(c, 21, 20, 21, s -> l.in(s.getFluidState()));
            c.line(String.format("%s %s: source used up after %.1f s, at most %d flames", l, fall ? "fall" : "pool", gone / 20.0, most));
            if (l.burns == 0) c.check("it never burns", gone < 0 && most <= 1, most + " flames");
            else c.check("one bucket burns out, and leaves nothing", gone > 0 && left == 0, gone + " ticks, " + left + " blocks left");
        }
    }

    /** Fuel reaching lava catches at once; latex doesn't; oil in a lake beside a fire doesn't. */
    static final class Lava implements TestCase {
        static final Liquid[] IN = {Liquid.GASOLINE, Liquid.RESIDUE, Liquid.LATEX};
        final int[] lit = {-1, -1, -1};
        boolean lake;

        public String id() {
            return "poured_fuel_catches_from_lava";
        }

        public int width() {
            return 12;
        }

        public boolean fires() {
            return true;
        }

        public int ticks() {
            return 100;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 11, 1, 2);
            for (int i = 0; i < 3; i++) {
                int x = 1 + 3 * i, k = i;
                c.level().setBlock(c.at(x, 1, 1), Blocks.LAVA.defaultBlockState(), 3);
                c.level().setBlock(c.at(x + 1, 1, 1), IN[i].source(), 3);
                for (int t = 1; t < 100; t++) {
                    int now = t;
                    c.after(t, () -> {
                        if (lit[k] < 0 && fire(c, c.at(x + 1, 2, 1))) lit[k] = now;
                    });
                }
            }
            c.level().setBlock(c.at(10, 1, 1), Oil.RESERVOIR_BLOCK.get().defaultBlockState(), 3);
            c.level().setBlock(c.at(10, 2, 0), Blocks.FIRE.defaultBlockState(), 3);
        }

        public void measure(TestContext c) {
            c.check("gasoline and residue at once, latex not", lit[0] == 1 && lit[1] == 1 && lit[2] < 0, java.util.Arrays.toString(lit));
            c.check("a lake's oil isn't lit", !fire(c, c.at(10, 2, 1)) && at(c, c.at(10, 1, 1)).is(Oil.RESERVOIR_BLOCK.get()), at(c, c.at(10, 1, 1)) + "");
        }
    }

    /** Pools of 3 x 3 sources, each lit once over a corner: they burn on until nothing is left. (The flame died with the block
     *  it stood on: a third of the gasoline pools lit in a client went out with 8 of 9 blocks left.) */
    static final class BurnsOn extends Room {
        final Liquid l;
        /** Blocks of fuel over each other, in a basin. */
        final int deep;
        final int[] out = new int[9], left = new int[9], dark = new int[9];

        BurnsOn(Liquid l, int deep) {
            this.deep = deep;
            this.l = l;
            java.util.Arrays.fill(out, -1);
        }

        public String id() {
            return "poured_" + l.id() + "_lit_once_burns_on" + (deep > 1 ? "_two_deep" : "");
        }

        public boolean fires() {
            return true;
        }

        public int ticks() {
            return 12000;
        }

        BlockPos corner(TestContext c, int i) {
            return c.at(2 + 7 * (i % 3), 1, 2 + 7 * (i / 3));
        }

        int count(TestContext c, int i, java.util.function.Predicate<BlockState> what) {
            int n = 0;
            for (BlockPos p : BlockPos.betweenClosed(corner(c, i).offset(-1, 0, -1), corner(c, i).offset(3, deep, 3))) if (what.test(at(c, p))) n++;
            return n;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 20, deep, 20);
            for (int i = 0; i < 9; i++) {
                for (BlockPos p : BlockPos.betweenClosed(corner(c, i), corner(c, i).offset(2, deep - 1, 2))) c.level().setBlock(p, l.source(), 2);
                c.level().setBlock(corner(c, i).above(deep), Blocks.FIRE.defaultBlockState(), 3);
            }
            for (int t = 5; t < ticks(); t += 5) {
                int now = t;
                c.after(t, () -> {
                    for (int i = 0; i < 9; i++)
                        // (dark for a second: the flame goes on a tick after its block has burnt away)
                        if (out[i] < 0 && (dark[i] = count(c, i, s -> s.is(Blocks.FIRE)) == 0 ? dark[i] + 1 : 0) == 4) {
                            out[i] = now;
                            left[i] = count(c, i, s -> l.in(s.getFluidState()) && s.getFluidState().isSource());   // (the last one's flow dries up)
                        }
                });
            }
        }

        public void measure(TestContext c) {
            c.line(l + ": out after " + java.util.Arrays.toString(out) + " ticks, left " + java.util.Arrays.toString(left));
            int fizzled = 0;
            for (int n : left) if (n > 0) fizzled++;
            c.check("no pool went out with fuel left", fizzled == 0, fizzled + " of 9: " + java.util.Arrays.toString(left));
        }
    }

    /** Ways a flame left fuel behind (1 of about 180 two-deep pools of residue): grown old beside the fuel with nothing under
     *  it that burns, dying with the flow it stood on when that dried up, and burning a flow that used up its source, with
     *  more fuel beyond that. */
    static final class OldFlame extends Room {
        static final int PITS = 8;
        int out, early, late, before, beyond;

        public String id() {
            return "poured_fuel_keeps_an_old_flame";
        }

        public boolean fires() {
            return true;
        }

        public int ticks() {
            return 400;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 2 * PITS, 2, 3);
            for (int i = 0; i < PITS; i++) {
                c.level().setBlock(pit(c, i), Liquid.RESIDUE.source(), 2);
                c.level().setBlock(pit(c, i).south(), Blocks.FIRE.defaultBlockState().setValue(net.minecraft.world.level.block.FireBlock.AGE, 15), 3);
            }
            // a flame over a flow that nothing feeds, two blocks from a source
            stone(c, 0, 0, 5, 6, 1, 7);
            BlockPos flow = c.at(1, 1, 6), source = flow.east(2);
            for (int x = 0; x <= 2; x++) c.level().setBlock(flow.east(x), Blocks.AIR.defaultBlockState(), 2);
            c.level().setBlock(source, Liquid.RESIDUE.source(), 3);
            c.level().setBlock(flow, Liquid.RESIDUE.fluid().getFlowing(4, false).createLegacyBlock(), 3);
            c.level().setBlock(flow.above(), Blocks.FIRE.defaultBlockState(), 3);
            // (dried up by hand, before the flame's first tick, which might burn it)
            c.after(5, () -> {
                early = fire(c, source.above()) ? 1 : 0;
                c.level().setBlock(flow, Blocks.AIR.defaultBlockState(), 3);
            });
            c.after(8, () -> late = fire(c, source.above()) ? 1 : 0);
            // a trench: a source, a flow, a source and its flow, which burns until its source is used up
            stone(c, 9, 0, 5, 14, 1, 7);
            BlockPos far = c.at(10, 1, 6), used = far.east(2), lit = far.east(3);
            for (int x = 0; x < 4; x++) c.level().setBlock(far.east(x), x % 2 == 0 ? Liquid.RESIDUE.source()
                : Liquid.RESIDUE.fluid().getFlowing(4, false).createLegacyBlock(), 2);
            c.after(5, () -> {
                before = fire(c, far.above()) ? 1 : 0;
                for (int i = 0; i < 100 && Liquid.RESIDUE.in(at(c, used).getFluidState()); i++)
                    at(c, lit).onCaughtFire(c.level(), lit, Direction.UP, null, net.minecraft.world.item.ItemStack.EMPTY);
            });
            c.after(8, () -> beyond = fire(c, far.above()) ? 1 : 0);
        }

        static BlockPos pit(TestContext c, int i) {
            return c.at(2 * i + 1, 1, 1);
        }

        public void measure(TestContext c) {
            for (int i = 0; i < PITS; i++) if (Liquid.RESIDUE.in(at(c, pit(c, i)).getFluidState()) && !fire(c, pit(c, i).south())) out++;
            c.check("no old flame went out beside residue", out == 0, out + " of " + PITS);
            c.check("the flame of a flow that dried up went on to the source", early == 0 && late == 1, early + ", then " + late);
            c.check("the flame went on to the fuel beyond a source its flow used up", before == 0 && beyond == 1, before + ", then " + beyond);
        }
    }

    /** The burnt block over deeper fuel is filled again by its neighbour before the flame has gone on to what is under it: it
     *  goes on over what flowed there. */
    static final class Refilled implements TestCase {
        int early, late;

        public String id() {
            return "poured_fuel_burns_on_when_refilled";
        }

        public boolean fires() {
            return true;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 4, 4, 2);
            BlockPos top = c.at(1, 3, 1);
            for (BlockPos p : new BlockPos[]{top.below(), top, top.east()}) c.level().setBlock(p, Liquid.GASOLINE.source(), 2);
            c.level().setBlock(top.above(), Blocks.AIR.defaultBlockState(), 2);
            c.after(10, () -> {
                BlockState s = at(c, top);
                s.onCaughtFire(c.level(), top, Direction.UP, null, net.minecraft.world.item.ItemStack.EMPTY);
                c.level().setBlock(top, s.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 2), 3);
                early = count(c, 5, 6, 3, x -> x.is(Blocks.FIRE));
            });
            c.after(13, () -> late = count(c, 5, 6, 3, x -> x.is(Blocks.FIRE)));
        }

        public void measure(TestContext c) {
            c.check("a flame over the refilled block", early == 0 && late == 1, early + ", then " + late);
        }
    }

    /** Off a ledge: gasoline (water's flow) runs for it as water does, and doesn't spread behind it; crude too, within its two
     *  blocks. */
    static final class Ledge extends Room {
        public String id() {
            return "poured_fuel_runs_for_a_ledge";
        }

        public int ticks() {
            return 200;
        }

        BlockPos spot(TestContext c, int i) {
            return c.at(new int[]{3, 10, 17}[i], 3, i == 2 ? 8 : 7);
        }

        public void build(TestContext c) {
            // three floors 7 wide, two blocks up, that end at z = 10
            stone(c, 0, 1, 0, 20, 2, 10);
            for (int x : new int[]{0, 6, 7, 13, 14, 20}) stone(c, x, 3, 0, x, 3, 10);
            c.level().setBlock(spot(c, 0), Blocks.WATER.defaultBlockState(), 3);
            c.level().setBlock(spot(c, 1), Liquid.GASOLINE.source(), 3);
            c.level().setBlock(spot(c, 2), Liquid.CRUDE.source(), 3);
        }

        /** The wet blocks of its floor, from the source. */
        String wet(TestContext c, int i) {
            StringBuilder s = new StringBuilder();
            for (int z = -7; z <= 3; z++)
                for (int x = -2; x <= 2; x++)
                    if (!c.level().getFluidState(spot(c, i).offset(x, 0, z)).isEmpty()) s.append(x).append(',').append(z).append(' ');
            return s.toString();
        }

        public void measure(TestContext c) {
            String water = wet(c, 0), gasoline = wet(c, 1), crude = wet(c, 2);
            c.check("water runs straight for it", water.equals("0,0 0,1 0,2 0,3 "), water);
            c.check("gasoline as water", gasoline.equals(water), gasoline);
            c.check("crude straight for it", crude.equals("0,0 0,1 0,2 0,3 "), crude);
        }
    }

    /** Water and lava falling on each: the liquid under them stays. */
    static final class Under implements TestCase {
        public String id() {
            return "poured_fuel_stays_under_water_and_lava";
        }

        public int width() {
            return 13;
        }

        public int height() {
            return 4;
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 12, 2, 2);
            for (int i = 0; i < 6; i++) {
                c.level().setBlock(c.at(1 + 2 * i, 1, 1), Liquid.values()[i / 2 * 2 + 1].source(), 3);
                c.level().setBlock(c.at(1 + 2 * i, 2, 1), (i % 2 == 0 ? Blocks.WATER : Blocks.LAVA).defaultBlockState(), 3);
            }
        }

        public void measure(TestContext c) {
            StringBuilder gone = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                BlockState s = at(c, c.at(1 + 2 * i, 1, 1));
                if (!s.equals(Liquid.values()[i / 2 * 2 + 1].source())) gone.append(i).append(": ").append(s).append("; ");
            }
            c.check("gasoline, heavy oil, latex, each under water and lava, stay", gone.isEmpty(), gone.toString());
        }
    }

    /** A claims mod refuses the flame a player lights (the place event) and the one lava lights (the fluid place event): no
     *  flame, and the flint and steel isn't worn. */
    static final class Refused implements TestCase {
        final StringBuilder got = new StringBuilder();

        public String id() {
            return "poured_fuel_flame_can_be_refused";
        }

        public boolean fires() {
            return true;
        }

        public int width() {
            return 9;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 8, 1, 2);
            BlockPos pool = c.at(1, 1, 1), hot = c.at(5, 1, 1);
            java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent> no = e -> {
                if (e.getPos().equals(pool.above())) {
                    got.append(e.getEntity() != null ? "asked for the player" : "asked for nobody").append(e.getPlacedBlock().is(Blocks.FIRE) ? " " : " no fire ");
                    e.setCanceled(true);
                }
            };
            java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.FluidPlaceBlockEvent> noLava = e -> {
                if (e.getPos().distManhattan(hot) == 1) {
                    got.append("asked for lava at ").append(e.getLiquidPos().equals(hot.east()) ? "it " : e.getLiquidPos() + " ");
                    e.setNewState(e.getOriginalState());
                }
            };
            var bus = net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
            bus.addListener(net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent.class, no);
            bus.addListener(net.neoforged.neoforge.event.level.BlockEvent.FluidPlaceBlockEvent.class, noLava);
            try {
                c.level().setBlock(pool, Liquid.GASOLINE.source(), 3);
                got.append(new Strike().use(c, 1, Items.FLINT_AND_STEEL));
                c.level().setBlock(hot, Liquid.GASOLINE.source(), 3);
                c.level().setBlock(hot.east(), Blocks.LAVA.defaultBlockState(), 3);
                got.append(fire(c, hot.above()) ? "lit" : "dark");
            } finally {
                bus.unregister(no);
                bus.unregister(noLava);
            }
        }

        public void measure(TestContext c) {
            c.check("refused twice", got.toString().equals("asked for the player dark, worn 0; asked for lava at it dark"), got.toString());
        }
    }

    /** In the rain lava lights no fuel; under a roof it does. */
    static final class Rain implements TestCase {
        String got = "";

        public String id() {
            return "poured_fuel_not_lit_by_lava_in_the_rain";
        }

        public boolean fires() {
            return true;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 6, 1, 2);
            c.floor(c.at(5, 3, 1));
            AmbientCases.DesertAndSnow.fillBiome(c, c.at(-1, 0, -1), c.at(7, 4, 3), net.minecraft.world.level.biome.Biomes.PLAINS);
            c.after(30, () -> {   // (the sky's light is there by then)
                var level = c.level();
                float was = level.getRainLevel(1);
                level.setRainLevel(1);
                // (the test's lid of barriers keeps the rain off)
                level.setBlock(level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, c.at(1, 2, 1)).below(), Blocks.AIR.defaultBlockState(), 3);
                try {
                    for (int x : new int[]{1, 5}) {
                        got += level.isRainingAt(c.at(x, 2, 1)) ? "rain, " : "dry, ";
                        level.setBlock(c.at(x, 1, 1), Liquid.GASOLINE.source(), 3);
                        // (a flame handed on to it: FuelBlock.tick)
                        at(c, c.at(x, 1, 1)).tick(level, c.at(x, 1, 1), level.getRandom());
                        got += (fire(c, c.at(x, 2, 1)) ? "handed on" : "out") + ", ";
                        level.setBlock(c.at(x, 2, 1), Blocks.AIR.defaultBlockState(), 2);
                        level.setBlock(c.at(x + (x == 1 ? 1 : -1), 1, 1), Blocks.LAVA.defaultBlockState(), 3);
                        got += (fire(c, c.at(x, 2, 1)) ? "lit" : "dark") + "; ";
                    }
                } finally {
                    level.setRainLevel(was);
                }
            });
        }

        public void measure(TestContext c) {
            c.check("dark in the rain, lit under a roof", got.equals("rain, out, dark; dry, handed on, lit; "), got);
        }
    }

    /** Gasoline under a torch, beside a lit furnace: nothing lights it. */
    static final class Unlit implements TestCase {
        public String id() {
            return "poured_fuel_not_lit_by_a_torch";
        }

        public boolean fires() {
            return true;
        }

        public int ticks() {
            return 1200;
        }

        public void build(TestContext c) {
            stone(c, 0, 1, 0, 4, 1, 2);
            c.level().setBlock(c.at(2, 1, 1), Liquid.GASOLINE.source(), 3);
            c.level().setBlock(c.at(1, 2, 1), Blocks.TORCH.defaultBlockState(), 3);
            c.level().setBlock(c.at(3, 2, 1), Blocks.FURNACE.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT, true), 3);
        }

        public void measure(TestContext c) {
            int n = count(c, 8, 4, 3, s -> s.is(Blocks.FIRE));
            c.check("no fire, the gasoline there", n == 0 && Liquid.GASOLINE.in(c.level().getFluidState(c.at(2, 1, 1))), n + " fires, " + at(c, c.at(2, 1, 1)));
        }
    }
}
