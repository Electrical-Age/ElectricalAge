package mods.eln.gametest.cases;

import mods.eln.compat.trainmod.PressureTankCar;
import mods.eln.compat.trainmod.PressureTankCars;
import mods.eln.fluid.FluidWorld;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.oil.TankContents;
import mods.eln.oil.TankStationEntity;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.SpeciesRegistry;
import mods.eln.sim.fluid.Water;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.ja4.trainmod.api.RailcarType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static mods.eln.gametest.cases.TankCartCases.masses;
import static mods.eln.gametest.cases.TankCartCases.station;
import static mods.eln.gametest.cases.TankItemCases.differs;
import static mods.eln.gametest.cases.TankItemCases.plus;
import static mods.eln.gametest.cases.TankItemCases.snap;

/**
 * The Iron and Alloy Pressure Tank Cars (Baughn 2026-12-07, Discord 1579545981798719539): trainmod railcars carrying one
 * EA vessel of 32 B, filled and drained at a Tank Loading Station. Registered (and these cases run) only with trainmod,
 * which build.gradle copies into run/mods. A car drains at a station, none lost; its contents go exactly through a save
 * and an unload docked and undocked, with the station broken under it, and its saved state equals its node mid-flow;
 * broken, its item carries the contents and placing it brings them back, an empty one drops plain; over its burst
 * pressure it is destroyed and leaves nothing, and a burst in the middle of a train leaves the rest coupled as trains;
 * its contents weigh on the train; a rolling train never docks, two coupled cars dock at two stations three blocks
 * apart, and a car moved off its station (by the train, or without its own tick) is let go.
 */
public final class PressureTankCarCases {
    private PressureTankCarCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Recipes());
        cases.add(new Drain());
        for (RoundTrip.Row r : RoundTrip.Row.values()) cases.add(new RoundTrip(r));
        for (boolean filled : new boolean[]{true, false}) cases.add(new Breaks(filled));
        for (Bursts.Row r : Bursts.Row.values()) cases.add(new Bursts(r));
        cases.add(new Killed());
        cases.add(new Mass());
        cases.add(new Rolling());
        cases.add(new TwoStations());
        for (boolean ownTick : new boolean[]{true, false}) cases.add(new MovedOff(ownTick));
        for (DataMerge.Row r : DataMerge.Row.values()) cases.add(new DataMerge(r));
    }

    /** trainmod's rail level above a rail block's floor (its rail point on a vanilla rail). */
    static final double RAIL_Y = 0.25;
    /** Facing east (+x) and south (+z), as trainmod reads a car's yaw. */
    static final float EAST = -90, SOUTH = 0;

    /**
     * A pressure tank car on the rail at p, facing yaw, with this UUID and coupled at its front and rear ends to those
     * (null: none; the coupled car names it back), added to the level as one loaded from a save.
     */
    static Entity car(TestContext ctx, BlockPos p, boolean alloy, float yaw, UUID uuid, UUID front, UUID rear) {
        var level = ctx.level();
        Entity e = PressureTankCars.of(alloy).entityType().get().create(level, EntitySpawnReason.COMMAND);
        e.setUUID(uuid);
        e.setPos(p.getX() + 0.5, p.getY() + RAIL_Y, p.getZ() + 0.5);
        e.setYRot(yaw);
        CompoundTag tag = ctx.saved(e);
        tag.store("Rail", BlockPos.CODEC, p);
        if (front != null) tag.store("Front", UUIDUtil.CODEC, front);
        if (rear != null) tag.store("Rear", UUIDUtil.CODEC, rear);
        ctx.load(e, tag);
        level.addFreshEntity(e);
        return e;
    }

    static Entity car(TestContext ctx, BlockPos p, boolean alloy, float yaw) {
        return car(ctx, p, alloy, yaw, UUID.randomUUID(), null, null);
    }

    /** Its behaviour. */
    static PressureTankCar of(Entity e) {
        return PressureTankCars.car(e);
    }

    /** Its node. */
    static FluidNode node(Entity e) {
        return of(e).vessel().node();
    }

    /** Plain rails along shape at x0..x1 (y 1, z z) or z0..z1 (x x), but where a station is. */
    static void railsX(TestContext ctx, int x0, int x1, int z) {
        for (int x = x0; x <= x1; x++)
            if (!(ctx.level().getBlockEntity(ctx.at(x, 1, z)) instanceof TankStationEntity))
                ctx.level().setBlock(ctx.at(x, 1, z), Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, RailShape.EAST_WEST), 3);
    }

    static void railsZ(TestContext ctx, int x, int z0, int z1) {
        for (int z = z0; z <= z1; z++)
            if (!(ctx.level().getBlockEntity(ctx.at(x, 1, z)) instanceof TankStationEntity))
                ctx.level().setBlock(ctx.at(x, 1, z), Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, RailShape.NORTH_SOUTH), 3);
    }

    /** The contents saved under "tank" in t, as a snapshot (TankItemCases.snap of a node restored from them), or null. */
    static double[] saved(CompoundTag t) {
        TankContents c = t == null ? null : t.read(PressureTankCar.TANK, TankContents.CODEC).orElse(null);
        if (c == null) return null;
        FluidNode i = new FluidNode(c.volume(), 0, 1, false);
        mods.eln.fluid.FluidSaves.restore(i, c.saved());
        return snap(i);
    }

    /** The car's live state tag. */
    static CompoundTag state(Entity e) {
        return PressureTankCars.of(of(e).alloy).state(e).orElse(null);
    }


    /** Water and crude at 320 K, 30 % and 20 % of its volume, and 3 bar (written to its state, as a step would). */
    static void waterAndCrude(Entity e) {
        FluidNode n = node(e);
        PlumbingCases.fill(n, 0.3 * n.volume * Water.RHO_L, 3e5, 320);
        mods.eln.sim.fluid.EaUnits.add(n, SpeciesRegistry.get().id("eln:crude_oil"), 0.2 * n.volume * 850, 320, false);
        n.update();
        of(e).saveContents();
    }

    /** Runs at the start of the next server tick, after the simulator's tick (its fluid step), before entities tick. */
    static void afterSimulator(Runnable r) {
        synchronized (AFTER_SIMULATOR) {
            if (!hooked) {
                hooked = true;
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,
                    net.neoforged.neoforge.event.tick.ServerTickEvent.Pre.class, e -> {
                        Runnable x;
                        while ((x = AFTER_SIMULATOR.poll()) != null)
                            try {
                                x.run();
                            } catch (RuntimeException ex) {
                                mods.eln.Eln.LOG.error("pressure tank car GameTest: a check after the simulator's tick threw", ex);
                            }
                    });
            }
        }
        AFTER_SIMULATOR.add(r);
    }

    private static final java.util.Queue<Runnable> AFTER_SIMULATOR = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static boolean hooked;

    /** Whether a stack is a pressure tank car or an EA tank. */
    static boolean carOrTank(ItemStack s) {
        return s.is(PressureTankCars.IRON.item().get()) || s.is(PressureTankCars.ALLOY.item().get())
            || s.getItem() instanceof mods.eln.node.transparent.TransparentNodeItem;
    }

    /** The cars' recipes: trainmod's Flatcar and four empty tanks of the tier; a filled tank is no ingredient. */
    static final class Recipes extends TankItemCases.Small {
        public String id() {
            return "pressure_tank_car_crafted_from_flatcar_and_empty_tanks";
        }

        String what() {
            return "pressure tank car: crafted from a flatcar and four empty tanks only";
        }

        public void build(TestContext ctx) {
            var rm = ctx.level().getServer().getRecipeManager();
            var flatcar = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("trainmod", "flatcar")));
            for (boolean alloy : new boolean[]{false, true}) {
                String name = alloy ? "alloy_pressure_tank_car" : "iron_pressure_tank_car";
                var r = rm.byKey(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", name))).map(h -> h.value()).orElse(null);
                if (!(r instanceof net.minecraft.world.item.crafting.CraftingRecipe cr)) {
                    bad.append("no recipe ").append(name).append("; ");
                    continue;
                }
                var tier = (mods.eln.oil.TankDescriptor) mods.eln.Eln.transparentNodeItem.getDescriptor(alloy ? mods.eln.oil.TankDescriptor.ALLOY_ID
                    : mods.eln.oil.TankDescriptor.IRON_ID);
                FluidNode n = new FluidNode(1, 0, 1, false);
                PlumbingCases.fill(n, 300, Water.P_ATM, 300);
                ItemStack plain = tier.newItemStack(), filled = tier.dropStack(n), e = ItemStack.EMPTY;
                var in = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, List.of(e, plain, e, plain.copy(), flatcar, plain.copy(), e, plain.copy(), e));
                var inFilled = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, List.of(e, filled, e, plain.copy(), flatcar, plain.copy(), e, plain.copy(), e));
                boolean withPlain = cr.matches(in, ctx.level()), withFilled = cr.matches(inFilled, ctx.level());
                ItemStack out = withPlain ? cr.assemble(in) : ItemStack.EMPTY;
                if (!withPlain || withFilled) bad.append(name).append(": plain ").append(withPlain).append(", filled ").append(withFilled).append("; ");
                if (!out.is(PressureTankCars.of(alloy).item().get())) bad.append(name).append(" makes ").append(out).append("; ");
                line += name + ": plain " + withPlain + ", filled " + withFilled + "; ";
            }
        }
    }

    /**
     * A car 60 % full of water at 5 bar, docked at a station (TankCartCases.Line: a feed tank piped to its west flange),
     * drains into the empty feed tank: none lost (the feed, the pipe and the car hold the water and air they held
     * together), the energy too but for the heat to the ambient. Its Jade lines show its tank.
     */
    static final class Drain implements TestCase {
        TankCartCases.Line l;
        Entity c;
        double[] before;
        double car0;

        public String id() {
            return "pressure_tank_car_drains_at_station";
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            l = new TankCartCases.Line(ctx);
            railsZ(ctx, 3, 0, 2);
            c = car(ctx, ctx.at(3, 1, 1), false, SOUTH);
            FluidNode n = node(c);
            PlumbingCases.fill(n, 0.6 * n.volume * Water.RHO_L, 5e5, 293.15);
            of(c).saveContents();
            car0 = n.mWater;
            before = plus(l.rest(), snap(n));
        }

        public void measure(TestContext ctx) {
            FluidNode n = node(c);
            double[] after = plus(l.rest(), snap(n));
            double dU = after[2] - before[2];
            ctx.line(String.format("pressure tank car drain: docked %s, car %.3f of %.3f kg water left, feed %.3f kg; total %s, was %s; energy %+.3f J",
                l.station.docked() == of(c), n.mWater, car0, l.feed.vessel.mWater, masses(after), masses(before), dU));
            ctx.check("pressure tank car: docked at the station", l.station.docked() == of(c), "");
            ctx.check("pressure tank car: drained through the flange", l.feed.vessel.mLiquid() > 0.3 * car0 && n.mWater < 0.7 * car0,
                String.format("feed %.3f kg, car %.3f kg", l.feed.vessel.mLiquid(), n.mWater));
            ctx.check("pressure tank car: no fluid made or lost draining", differs(new double[]{before[0], before[1]}, new double[]{after[0], after[1]}, 1e-9).isEmpty(),
                masses(after) + " vs " + masses(before));
            // (energy: only what went to or came from the ambient through the loss coefficients, all of it at 20 C: 1 W/K for
            // 10 s over the few K the gas cools or warms by as it expands and is compressed)
            ctx.check("pressure tank car: the energy adds up but for heat to the ambient", Math.abs(dU) < 25,
                String.format("%+.3f J of %.1f J", dU, before[2]));
            Class<? extends Entity> jadeKey = PressureTankCars.carClass();
            ctx.check("pressure tank car: Jade's provider class (trainmod's railcar class, by name) is the car's", jadeKey != null && jadeKey.isInstance(c),
                String.valueOf(jadeKey));
            var w = of(c).waila();
            ctx.check("pressure tank car: Jade shows its tank's lines and the station", w.containsKey("Pressure") && w.containsKey("Contents")
                && w.containsKey("Station"), w.toString());
            c.discard();
        }
    }

    /**
     * A car of water and crude through a save and an unload: docked (its saved state equals its node; unloaded, the
     * station lets go; loaded again it docks again), undocked, docked with the station broken under it (the car keeps
     * everything, and is let go), and saved mid-flow while a feed fills it at a station (its state tag and its entity's
     * saved tag equal its node exactly). Masses and energy exactly.
     */
    static final class RoundTrip implements TestCase {
        enum Row {DOCKED, UNDOCKED, STATION_BROKEN, MID_FLOW}

        final Row row;
        final StringBuilder bad = new StringBuilder();
        String line = "";
        TankStationEntity s;
        Entity copy;

        RoundTrip(Row row) {
            this.row = row;
        }

        public String id() {
            return "pressure_tank_car_round_trip_" + row.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int ticks() {
            return 45;
        }

        public void build(TestContext ctx) {
            BlockPos p = ctx.at(3, 1, 1);
            Entity c;
            if (row == Row.MID_FLOW) {
                var l = new TankCartCases.Line(ctx);
                s = l.station;
                PlumbingCases.fill(l.feed.vessel, 0.7 * l.feed.vessel.volume * Water.RHO_L, 8e5, 293.15);
                railsZ(ctx, 3, 0, 2);
                c = car(ctx, p, true, SOUTH);
            } else {
                if (row != Row.UNDOCKED) s = station(ctx, p, RailShape.NORTH_SOUTH);
                railsZ(ctx, 3, 0, 2);
                c = car(ctx, p, true, SOUTH);
                waterAndCrude(c);
            }
            copy = c;
            if (row == Row.MID_FLOW) {
                // (each tick from its docking while the feed fills it: its state tag and its saved entity equal its node
                // exactly, also on the ticks its contents change)
                double[] prev = {Double.NaN};
                int[] changed = {0}, docked = {0};
                for (int t = 1; t <= 24; t++) {
                    int k = t;
                    ctx.after(t, () -> {
                        if (s.docked() != of(c)) return;
                        docked[0]++;
                        double[] was = snap(node(c));
                        if (!Double.isNaN(prev[0]) && Math.abs(was[0] - prev[0]) > 1e-9) changed[0]++;
                        prev[0] = was[0];
                        String d = differs(was, saved(state(c)), 0);
                        if (!d.isEmpty()) bad.append("tick ").append(k).append(": the state tag differs from the node: ").append(d);
                        d = differs(was, saved(ctx.saved(c).getCompoundOrEmpty("TrainmodRailcar")), 0);
                        if (!d.isEmpty()) bad.append("tick ").append(k).append(": the saved entity differs from the node: ").append(d);
                    });
                }
                ctx.after(25, () -> {
                    if (docked[0] < 10 || changed[0] < 3) bad.append(String.format("docked %d ticks, contents changed on %d of them; ", docked[0], changed[0]));
                    line = String.format("docked %d ticks, filling to %.4f kg water: the contents changed on %d, the tag equal to the node on every one",
                        docked[0], prev[0], changed[0]);
                });
                return;
            }
            ctx.after(30, () -> {
                double[] was = snap(node(c));
                if (row != Row.UNDOCKED && s.docked() != of(c)) bad.append("not docked; ");
                // (its state tag follows its node: what a chunk unload saves, before the car is told it is removed)
                String d = differs(was, saved(state(c)), 0);
                if (!d.isEmpty()) bad.append("the state tag differs from the node: ").append(d);
                d = differs(was, saved(ctx.saved(c).getCompoundOrEmpty("TrainmodRailcar")), 0);
                if (!d.isEmpty()) bad.append("the saved entity differs from the node: ").append(d);
                if (row == Row.STATION_BROKEN) {
                    ctx.level().removeBlock(p, false);
                    if (FluidWorld.devices().contains(s)) bad.append("the broken station is still in the fluid world; ");
                    if (of(c).vessel().dockedAt() != null) bad.append("the car still docked at the broken station; ");
                    d = differs(was, snap(node(c)), 0);
                    if (!d.isEmpty()) bad.append("the car lost contents with the station: ").append(d);
                    line = String.format("station broken under it: %.3f kg water kept, station in the fluid world %s", node(c).mWater,
                        FluidWorld.devices().contains(s));
                    return;
                }
                CompoundTag tag = ctx.saved(c);
                c.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                if (s != null && (s.docked() != null || FluidWorld.devices().contains(s))) bad.append("unloaded, the station kept it; ");
                copy = c.getType().create(ctx.level(), EntitySpawnReason.LOAD);
                ctx.load(copy, tag);
                ctx.level().addFreshEntity(copy);
                d = differs(was, snap(node(copy)), 0);
                if (!d.isEmpty()) bad.append("loaded, it differs: ").append(d);
                if (copy.getType() != c.getType() || !of(copy).alloy) bad.append("loaded as another tier; ");
                line = String.format("%.3f kg water, %.2f bar, %s", node(copy).mWater, node(copy).P() / 1e5,
                    mods.eln.sim.fluid.EaUnits.composition(node(copy)));
            });
        }

        public void measure(TestContext ctx) {
            if (row == Row.DOCKED && (s.docked() != of(copy) || !FluidWorld.devices().contains(s))) bad.append("loaded again, it did not dock again; ");
            ctx.line("pressure tank car round trip " + row + ": " + line);
            ctx.check("pressure tank car: " + row + " through a save and an unload, the same contents", bad.isEmpty(), bad.toString());
            if (copy != null && !copy.isRemoved()) copy.discard();
        }
    }

    /**
     * A car broken by a player drops its item carrying its contents (trainmod puts its state on the item) exactly, and
     * the item placed on a rail is a car with them again; an empty car drops a plain item.
     */
    static final class Breaks extends TankItemCases.Small {
        final boolean filled;

        Breaks(boolean filled) {
            this.filled = filled;
        }

        public String id() {
            return "pressure_tank_car_breaks_into_its_item_" + (filled ? "filled" : "empty");
        }

        String what() {
            return "pressure tank car: broken, its item with its contents, placed again with them";
        }

        public int width() {
            return 8;
        }

        public void build(TestContext ctx) {
            BlockPos p = ctx.at(1, 1, 1), p2 = ctx.at(5, 1, 1);
            railsZ(ctx, 1, 0, 2);
            railsZ(ctx, 5, 0, 2);
            Entity c = car(ctx, p, false, SOUTH);
            FluidNode n = node(c);
            if (filled) {
                PlumbingCases.fill(n, 0.5 * n.volume * Water.RHO_L, 2e5, 330);
                of(c).saveContents();
            }
            double[] was = snap(n);
            var player = ctx.player();
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            c.hurtServer(ctx.level(), ctx.level().damageSources().playerAttack(player), 100);
            if (!c.isRemoved()) bad.append("not broken; ");
            List<ItemStack> got = ctx.drops(p, 3);
            ItemStack item = got.stream().filter(s -> s.is(PressureTankCars.IRON.item().get())).findFirst().orElse(ItemStack.EMPTY);
            if (item.isEmpty() || got.size() != 1) bad.append("dropped ").append(got).append("; ");
            if (item.isEmpty()) return;
            var data = item.get(DataComponents.CUSTOM_DATA);
            double[] onItem = saved(data == null ? null : data.copyTag().getCompoundOrEmpty("TrainmodRailcar"));
            if (!filled) {
                if (onItem != null) bad.append("an empty car's item carries contents: ").append(item.getComponentsPatch()).append("; ");
                // (as the Tank Minecart item's: its size and rating, and where it is filled)
                List<String> tip = TankCartCases.tooltip(ctx, item);
                if (tip.stream().anyMatch(t -> t.startsWith("Contents: ")) || tip.stream().noneMatch(t -> t.startsWith("Capacity: 32 B | Rated 10 bar"))
                    || tip.stream().noneMatch(t -> t.contains("Tank Loading Station")))
                    bad.append("an empty car's tooltip: ").append(tip).append("; ");
                line = "dropped " + got + " (tooltip " + tip + ")";
                return;
            }
            if (onItem == null) {
                bad.append("no contents on the item; ");
                return;
            }
            bad.append(differs(was, onItem, 0));
            // (its tooltip: the contents and pressure, as a filled tank item's)
            List<String> tip = TankCartCases.tooltip(ctx, item);
            if (tip.stream().noneMatch(t -> t.startsWith("Contents: ")) || tip.stream().noneMatch(t -> t.startsWith("Pressure: ")))
                bad.append("its tooltip shows no contents: ").append(tip).append("; ");
            // (placed again on another rail, as a player does)
            var placed = ctx.holding(item.copy(), pl -> ctx.useOn(pl, p2, net.minecraft.core.Direction.UP, Vec3.atCenterOf(p2)));
            List<Entity> cars = ctx.level().getEntities(PressureTankCars.IRON.entityType().get(), new AABB(p2).inflate(2), Entity::isAlive);
            if (cars.size() != 1) {
                bad.append("placing it made ").append(cars.size()).append(" cars (").append(placed).append("); ");
                return;
            }
            String d = differs(was, snap(node(cars.get(0))), 0);
            if (!d.isEmpty()) bad.append("placed again, it differs: ").append(d);
            line = "dropped " + got + " (tooltip " + tip + "); placed again: " + mods.eln.sim.fluid.EaUnits.composition(node(cars.get(0)));
            cars.get(0).discard();
        }
    }

    /**
     * Over its burst pressure (air at 50 bar in an iron car, bursting over 40) a car bursts as a tank does and leaves
     * nothing: no car item, no tank. Its failure itself burns it out (discarded), explosions on or off, without waiting
     * for the car's tick: queued by its station's fluid step (as for a car that doesn't tick) and run at once, the car is
     * gone before it ticks again. A car bursting in the middle of a train of three leaves the other two, uncoupled from
     * it, each a train of its own.
     */
    static final class Bursts implements TestCase {
        enum Row {EXPLOSIONS, EXPLOSIONS_OFF, STATION_QUEUED, MIDDLE_OF_THREE}

        final Row row;
        Entity c, a, b;
        BlockPos p;
        final StringBuilder bad = new StringBuilder();

        Bursts(Row row) {
            this.row = row;
        }

        public String id() {
            return "pressure_tank_car_bursts_" + row.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int width() {
            return 11;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            p = ctx.at(5, 1, 1);
            railsX(ctx, 0, 10, 1);
            if (row == Row.MIDDLE_OF_THREE) {
                UUID ua = UUID.randomUUID(), uc = UUID.randomUUID(), ub = UUID.randomUUID();
                a = car(ctx, ctx.at(2, 1, 1), false, EAST, ua, uc, null);
                c = car(ctx, p, false, EAST, uc, ub, ua);
                b = car(ctx, ctx.at(8, 1, 1), false, EAST, ub, null, uc);
            } else if (row == Row.STATION_QUEUED) {
                TankStationEntity s = station(ctx, p, RailShape.EAST_WEST);
                railsX(ctx, 0, 10, 1);
                c = car(ctx, p, false, EAST);
                ctx.after(10, () -> {
                    if (s.docked() != of(c)) bad.append("not docked; ");
                    PlumbingCases.fill(node(c), 0, 50e5, 293.15);
                    s.afterFluidStep(0.05);   // (the station's step finds it over its burst pressure and queues the burst)
                    var f = of(c).vessel().queuedBurst();
                    if (f == null || c.isRemoved()) {
                        bad.append("the station queued no burst, or the car went before it ran; ");
                        return;
                    }
                    f.destructImpl();   // (what the simulator runs at the end of its tick: the explosion, then the burn-out)
                    if (!c.isRemoved()) bad.append("the failure ran and left the car standing; ");
                    if (s.docked() != null || FluidWorld.devices().contains(s)) bad.append("the station kept the burst car; ");
                });
                return;
            } else c = car(ctx, p, false, EAST);
            PlumbingCases.fill(node(c), 0, 50e5, 293.15);
            of(c).saveContents();
            if (row != Row.EXPLOSIONS_OFF) return;
            // (the failure run at once with explosions off: the flag is global, so not across a tick other tests share)
            mods.eln.Eln.explosionEnable = false;
            try {
                of(c).queueBurst().destructImpl();
            } finally {
                mods.eln.Eln.explosionEnable = true;
            }
        }

        public void measure(TestContext ctx) {
            List<ItemStack> got = ctx.drops(p, 7);
            boolean left = got.stream().anyMatch(PressureTankCarCases::carOrTank);
            ctx.line("pressure tank car burst " + row + ": removed " + c.isRemoved() + ", dropped " + got);
            ctx.check("pressure tank car: bursts over its burst pressure, the car destroyed", c.isRemoved(), "");
            ctx.check("pressure tank car: a burst car leaves no car and no tank", !left, got.toString());
            ctx.check("pressure tank car: its failure burns it out, without its own tick", bad.isEmpty(), bad.toString());
            if (row == Row.MIDDLE_OF_THREE) {
                int ka = RailcarType.consist(a).map(k -> k.members().size()).orElse(0), kb = RailcarType.consist(b).map(k -> k.members().size()).orElse(0);
                ctx.line(String.format("the rest of the train: front %d car(s), rear %d car(s); alive %s %s", ka, kb, a.isAlive(), b.isAlive()));
                ctx.check("pressure tank car: the cars either side of a burst car are still trains", a.isAlive() && b.isAlive() && ka == 1 && kb == 1,
                    ka + " and " + kb + " members");
                a.discard();
                b.discard();
            }
            if (!c.isRemoved()) c.discard();
        }
    }

    /**
     * A filled car killed by a command (/kill: KILLED, as a player's break) is gone and leaves its station. What drops
     * is trainmod's to decide (0.8.4 drops the car item only when a car is broken, not killed): logged, not checked.
     */
    static final class Killed implements TestCase {
        final StringBuilder bad = new StringBuilder();
        String line = "";

        public String id() {
            return "pressure_tank_car_killed_leaves_its_station";
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            BlockPos p = ctx.at(3, 1, 1);
            TankStationEntity s = station(ctx, p, RailShape.NORTH_SOUTH);
            railsZ(ctx, 3, 0, 2);
            Entity c = car(ctx, p, false, SOUTH);
            waterAndCrude(c);
            ctx.after(12, () -> {
                if (s.docked() != of(c)) bad.append("not docked; ");
                c.kill(ctx.level());
                if (!c.isRemoved()) bad.append("not removed; ");
                if (s.docked() != null || FluidWorld.devices().contains(s)) bad.append("the station kept it; ");
                line = "dropped " + ctx.drops(p, 3);
            });
        }

        public void measure(TestContext ctx) {
            ctx.line("pressure tank car killed: " + line);
            ctx.check("pressure tank car: killed, it is gone and its station lets go", bad.isEmpty(), bad.toString());
        }
    }

    /** The contents weigh on the train: full of water a car weighs its contents in trainmod's units more (about one). */
    static final class Mass extends TankItemCases.Small {
        public String id() {
            return "pressure_tank_car_contents_add_mass";
        }

        String what() {
            return "pressure tank car: its contents add to its mass";
        }

        public void build(TestContext ctx) {
            railsZ(ctx, 1, 0, 2);
            Entity c = car(ctx, ctx.at(1, 1, 1), true, SOUTH);
            double m0 = RailcarType.mass(c).orElse(Double.NaN);
            FluidNode n = node(c);
            double kg = 0.98 * n.volume * Water.RHO_L;
            PlumbingCases.fill(n, kg, Water.P_ATM, 293.15);
            of(c).saveContents();
            double m1 = RailcarType.mass(c).orElse(Double.NaN), want = (n.mWater + n.mAir) / PressureTankCar.KG_PER_UNIT;
            double air0 = Water.P_ATM * n.volume / (287.05 * 293.15) / PressureTankCar.KG_PER_UNIT;
            line = String.format("empty %.4f, full of water (%.3f kg) %.4f: +%.4f units (contents %.4f)", m0, n.mWater, m1, m1 - m0, want);
            if (!(Math.abs(m1 - m0 - want + air0) < 0.01 && m1 - m0 > 0.9 && m1 - m0 < 1.05)) bad.append(line);
            c.discard();
        }
    }

    /**
     * A train of two cars pushed along a line of rails rolls over a station: it never docks while it rolls (only after
     * the whole train has stood still DOCK_TICKS, should it come to rest on the station).
     */
    static final class Rolling implements TestCase {
        TankStationEntity s;
        Entity a, b;
        final StringBuilder bad = new StringBuilder();
        boolean crossed;
        int still, lastDockings;

        public String id() {
            return "pressure_tank_car_rolling_train_does_not_dock";
        }

        public int width() {
            return 23;
        }

        public int ticks() {
            return 120;
        }

        public void build(TestContext ctx) {
            s = station(ctx, ctx.at(8, 1, 1), RailShape.EAST_WEST);
            railsX(ctx, 0, 22, 1);
            UUID ua = UUID.randomUUID(), ub = UUID.randomUUID();
            a = car(ctx, ctx.at(2, 1, 1), false, EAST, ua, ub, null);
            b = car(ctx, ctx.at(5, 1, 1), false, EAST, ub, null, ua);
            int stationX = ctx.at(8, 1, 1).getX();
            for (int t = 1; t < 118; t++) {
                int k = t;
                ctx.after(t, () -> {
                    if (k <= 14) {
                        a.push(0.05, 0, 0);
                        b.push(0.05, 0, 0);
                    }
                    boolean stationary = RailcarType.stationaryForTransfer(a);
                    still = stationary ? still + 1 : 0;
                    if (!stationary && (a.blockPosition().getX() == stationX || b.blockPosition().getX() == stationX)) crossed = true;
                    if (s.dockings > lastDockings && still < 4)
                        bad.append(String.format("docked at tick %d after %d still ticks; ", k, still));
                    lastDockings = s.dockings;
                });
            }
        }

        public void measure(TestContext ctx) {
            double x0 = ctx.at(0, 0, 0).getX();
            ctx.line(String.format("pressure tank car rolling: cars at x %.2f and %.2f, crossed the station rolling %s, dockings %d",
                a.getX() - x0, b.getX() - x0, crossed, s.dockings));
            ctx.check("pressure tank car: the train rolled over the station", crossed, "");
            ctx.check("pressure tank car: a rolling train does not dock", bad.isEmpty(), bad.toString());
            a.discard();
            b.discard();
        }
    }

    /** Two coupled cars standing on two stations three blocks apart (the cars are 3.0 long): both dock. */
    static final class TwoStations implements TestCase {
        TankStationEntity s1, s2;
        Entity a, b;

        public String id() {
            return "pressure_tank_car_train_docks_at_two_stations";
        }

        public int width() {
            return 11;
        }

        public int ticks() {
            return 30;
        }

        public void build(TestContext ctx) {
            s1 = station(ctx, ctx.at(3, 1, 1), RailShape.EAST_WEST);
            s2 = station(ctx, ctx.at(6, 1, 1), RailShape.EAST_WEST);
            railsX(ctx, 0, 10, 1);
            UUID ua = UUID.randomUUID(), ub = UUID.randomUUID();
            a = car(ctx, ctx.at(3, 1, 1), false, EAST, ua, ub, null);
            b = car(ctx, ctx.at(6, 1, 1), true, EAST, ub, null, ua);
        }

        public void measure(TestContext ctx) {
            int members = RailcarType.consist(a).map(k -> k.members().size()).orElse(0);
            double x0 = ctx.at(0, 0, 0).getX();
            ctx.line(String.format("pressure tank cars on two stations: a train of %d at x %.2f and %.2f; docked %s, %s", members,
                a.getX() - x0, b.getX() - x0, s1.docked() == of(a), s2.docked() == of(b)));
            ctx.check("pressure tank car: the two cars are one train", members == 2, members + " members");
            ctx.check("pressure tank car: both cars docked, each at its station", s1.docked() == of(a) && s2.docked() == of(b)
                && FluidWorld.devices().contains(s1) && FluidWorld.devices().contains(s2), "");
            a.discard();
            b.discard();
        }
    }

    /**
     * A docked car moved off its station, by its train (the front car pushed: its tick moves the whole train; the car
     * keeps its contents), or without a tick of its own (buildMoved): the station lets go (no ports, out of the fluid
     * world).
     */
    static final class MovedOff implements TestCase {
        final boolean byTrain;
        TankStationEntity s;
        Entity a, b;
        final StringBuilder bad = new StringBuilder();
        String line = "";
        double[] atDock;

        MovedOff(boolean byTrain) {
            this.byTrain = byTrain;
        }

        public String id() {
            return byTrain ? "pressure_tank_car_dragged_off_station_by_its_train" : "pressure_tank_car_moved_off_station_station_lets_go";
        }

        public int width() {
            return 16;
        }

        public int ticks() {
            return 80;
        }

        public void build(TestContext ctx) {
            if (!byTrain) {
                buildMoved(ctx);
                return;
            }
            s = station(ctx, ctx.at(3, 1, 1), RailShape.EAST_WEST);
            railsX(ctx, 0, 15, 1);
            UUID ua = UUID.randomUUID(), ub = UUID.randomUUID();
            b = car(ctx, ctx.at(3, 1, 1), false, EAST, ub, ua, null);
            a = car(ctx, ctx.at(6, 1, 1), false, EAST, ua, null, ub);
            waterAndCrude(b);
            ctx.after(15, () -> {
                if (s.docked() != of(b)) bad.append("not docked first; ");
                atDock = snap(node(b));
            });
            if (byTrain) for (int t = 16; t <= 40; t++) ctx.after(t, () -> a.push(0.05, 0, 0));
        }

        /**
         * The car filling at a station (TankCartCases.Line: a feed at 8 bar piped to its flange) is moved two blocks off
         * it; the next fluid step (still with the car's node in it) is the station's, before the car ticks: the station
         * lets go, and the car's saved state equals its node exactly, that step's flow included.
         */
        void buildMoved(TestContext ctx) {
            var l = new TankCartCases.Line(ctx);
            s = l.station;
            PlumbingCases.fill(l.feed.vessel, 0.7 * l.feed.vessel.volume * Water.RHO_L, 8e5, 293.15);
            railsZ(ctx, 3, 0, 2);
            b = car(ctx, ctx.at(3, 1, 1), false, SOUTH);
            ctx.after(7, () -> {   // (just docked: filling fast)
                if (s.docked() != of(b)) bad.append("not docked first; ");
                atDock = snap(node(b));
                b.setPos(b.getX(), b.getY(), b.getZ() + 2);
                afterSimulator(() -> {
                    double[] now = snap(node(b));
                    line = String.format("moved 2 blocks, then the station's step: docked %s, ports %d, in the fluid world %s; %.6f -> %.6f kg water",
                        s.docked() != null, s.fluidPorts().size(), FluidWorld.devices().contains(s), atDock[0], now[0]);
                    if (s.docked() != null || !s.fluidPorts().isEmpty() || FluidWorld.devices().contains(s) || of(b).vessel().dockedAt() != null)
                        bad.append("the station kept the car moved off it; ");
                    if (now[0] == atDock[0]) bad.append("nothing flowed in that step (the check proves nothing); ");
                    String d = differs(now, saved(state(b)), 0);
                    if (!d.isEmpty()) bad.append("its saved state misses the last step: ").append(d);
                    atDock = null;   // (it took that step's flow: no "unchanged" check)
                });
            });
        }

        public void measure(TestContext ctx) {
            double x0 = ctx.at(0, 0, 0).getX();
            if (!byTrain && line.isEmpty()) bad.append("the check after the station's step never ran; ");
            if (byTrain) {
                line = String.format("the train pushed: the car at x %.2f, docked %s, ports %d, in the fluid world %s", b.getX() - x0,
                    s.docked() != null, s.fluidPorts().size(), FluidWorld.devices().contains(s));
                if (b.blockPosition().getX() == s.getBlockPos().getX()) bad.append("the car is still on the station; ");
                if (s.docked() != null || !s.fluidPorts().isEmpty() || FluidWorld.devices().contains(s)) bad.append("the station kept it; ");
            }
            // (masses exactly; it leaves with what it had, nothing piped to the station here)
            if (atDock != null) {
                double[] now = snap(node(b));
                String d = differs(new double[]{atDock[0], atDock[1]}, new double[]{now[0], now[1]}, 0);
                if (!d.isEmpty()) bad.append("its contents changed: ").append(d);
            }
            ctx.line("pressure tank car moved off: " + line);
            ctx.check("pressure tank car: moved off its station, the station lets go", bad.isEmpty(), bad.toString());
            if (a != null) a.discard();
            b.discard();
        }
    }

    /**
     * A command's data merge onto a live car docked and filling at a station (TankCartCases.Line, a feed at 8 bar): of
     * other contents, or of nothing but its own data (as a name change is; trainmod still makes a new state tag). Run
     * between ticks, the next fluid step must not move anything into the old node: the car follows the new tag first,
     * leaving the station, which held the old node; its node is then the merged contents exactly, a fresh save has them
     * (the old ones don't come back), it docks again on the new node, and the feed, the pipe and the car hold what they
     * did plus what the merge put in for what it took out (masses exactly, the energy but for heat to the ambient).
     * Broken by a player right after the merge, before it ticks, its item carries the merged contents.
     */
    static final class DataMerge implements TestCase {
        enum Row {CONTENTS, NOTHING, BROKEN_AT_ONCE}

        final Row row;
        TankCartCases.Line l;
        Entity c;
        double[] before, merged, shift;
        final StringBuilder bad = new StringBuilder();
        String line = "";

        DataMerge(Row row) {
            this.row = row;
        }

        public String id() {
            return switch (row) {
                case CONTENTS -> "pressure_tank_car_data_merge_replaces_its_contents";
                case NOTHING -> "pressure_tank_car_data_merge_of_nothing_loses_no_flow";
                case BROKEN_AT_ONCE -> "pressure_tank_car_data_merge_then_broken_drops_the_merged";
            };
        }

        public int ticks() {
            return 40;
        }

        public void build(TestContext ctx) {
            l = new TankCartCases.Line(ctx);
            PlumbingCases.fill(l.feed.vessel, 0.7 * l.feed.vessel.volume * Water.RHO_L, 8e5, 293.15);
            railsZ(ctx, 3, 0, 2);
            c = car(ctx, ctx.at(3, 1, 1), true, SOUTH);
            before = plus(l.rest(), snap(node(c)));
            ctx.after(8, () -> {   // (just docked: filling fast)
                if (l.station.docked() != of(c)) bad.append("not docked first; ");
                double[] old = snap(node(c));
                CompoundTag tag = ctx.saved(c);
                CompoundTag state = tag.getCompoundOrEmpty("TrainmodRailcar");
                if (row != Row.NOTHING) {
                    FluidNode m = new FluidNode(node(c).volume, 0, 1, false);
                    PlumbingCases.fill(m, 0.5 * m.volume * Water.RHO_L, 2e5, 293.15);
                    state.store(PressureTankCar.TANK, TankContents.CODEC, TankContents.of(m));
                    tag.put("TrainmodRailcar", state);
                }
                merged = saved(state);
                shift = plus(merged, java.util.Arrays.stream(old).map(x -> -x).toArray());
                ctx.load(c, tag);
                if (row != Row.BROKEN_AT_ONCE) return;
                c.hurtServer(ctx.level(), ctx.level().damageSources().playerAttack(ctx.player()), 100);
                ItemStack item = ctx.drops(ctx.at(3, 1, 1), 3).stream().filter(x -> x.is(PressureTankCars.ALLOY.item().get())).findFirst().orElse(ItemStack.EMPTY);
                var data = item.get(DataComponents.CUSTOM_DATA);
                double[] onItem = saved(data == null ? null : data.copyTag().getCompoundOrEmpty("TrainmodRailcar"));
                line = "broken at once: the item carries " + (onItem == null ? "nothing" : String.format("%.4f kg water", onItem[0]));
                if (!c.isRemoved() || onItem == null) bad.append("not broken, or no contents on its item; ");
                else {
                    String d = differs(merged, onItem, 0);
                    if (!d.isEmpty()) bad.append("its item doesn't carry the merged contents: ").append(d);
                }
            });
            if (row == Row.BROKEN_AT_ONCE) return;
            ctx.after(9, () -> {
                double[] now = snap(node(c));
                line = String.format("merged %.4f kg water: now %.4f kg, docked %s", merged[0], now[0], l.station.docked() != null);
                if (l.station.docked() != null || FluidWorld.devices().contains(l.station)) bad.append("the station kept the old node; ");
                String d = differs(merged, now, 0);
                if (!d.isEmpty()) bad.append("its node isn't the merged contents: ").append(d);
                d = differs(merged, saved(ctx.saved(c).getCompoundOrEmpty("TrainmodRailcar")), 0);
                if (!d.isEmpty()) bad.append("saved again, it differs from the merged contents: ").append(d);
            });
        }

        public void measure(TestContext ctx) {
            if (row == Row.BROKEN_AT_ONCE) {
                ctx.line("pressure tank car data merge " + row + ": " + line);
                ctx.check("pressure tank car: broken right after a data merge, its item carries the merged contents", bad.isEmpty(), bad.toString());
                return;
            }
            if (l.station.docked() != of(c) || l.station.fluidPorts().isEmpty() || l.station.fluidPorts().get(0).node() != node(c))
                bad.append("not docked again on its new node; ");
            double[] after = plus(l.rest(), snap(node(c))), want = plus(before, shift == null ? new double[0] : shift);
            String d = differs(new double[]{want[0], want[1]}, new double[]{after[0], after[1]}, 1e-9);
            if (!d.isEmpty()) bad.append("fluid made or lost across the merge: ").append(masses(after)).append(" vs ").append(masses(want)).append("; ");
            if (!(Math.abs(after[2] - want[2]) < 25)) bad.append(String.format("energy %+.3f J across the merge; ", after[2] - want[2]));
            line += String.format("; total %s, expected %s, energy %+.3f J", masses(after), masses(want), after[2] - want[2]);
            ctx.line("pressure tank car data merge " + row + ": " + line);
            ctx.check("pressure tank car: a data merge (" + row + ") loses no flow, the station lets go of the old node", bad.isEmpty(), bad.toString());
            c.discard();
        }
    }
}
