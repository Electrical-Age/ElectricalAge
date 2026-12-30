package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.item.belt.BatteryBeltItem;
import mods.eln.oil.TankContents;
import mods.eln.quadbike.QuadBike;
import mods.eln.quadbike.QuadBikeMenu;
import mods.eln.quadbike.QuadBikePhysics;
import mods.eln.quadbike.VehicleModule.Place;
import mods.eln.registry.ElnRegistry;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.SpeciesRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The quad bike (Baughn 2026-12-30): its tank (buckets, tank items, a mix that can't be parted), the engine that runs by
 * need, the charger, its item with fuel and modules, its modules and its screen. (Driving is the rider's client:
 * QuadBikePhysicsTest covers the numbers.)
 */
public final class QuadBikeCases {
    private QuadBikeCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Fuel());
        cases.add(new TankItem());
        cases.add(new Charger());
        cases.add(new Worn());
        cases.add(new Driving());
        cases.add(new PickUp());
        cases.add(new Seats());
        cases.add(new Floodlight());
        cases.add(new Screen());
        cases.add(new Terrain());
        cases.add(new Save());
        cases.add(new PowerPost());
    }

    abstract static class Case implements TestCase {
        QuadBike q;

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
            q = spawn(ctx, ctx.at(4, 1, 3));
        }

        abstract void run(TestContext ctx, Player p);

        public void measure(TestContext ctx) {
            Player p = ctx.mockPlayer("quadbike", "p", q, 2);
            try {
                run(ctx, p);
            } finally {
                p.stopRiding();
                q.discard();
                ctx.drops(ctx.at(4, 1, 3), 8);
            }
        }
    }

    static QuadBike spawn(TestContext ctx, BlockPos p) {
        QuadBike q = ElnRegistry.QUAD_BIKE_ENTITY.get().create(ctx.level(), EntitySpawnReason.TRIGGERED);
        q.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0, 0);
        ctx.level().addFreshEntity(q);
        return q;
    }

    static void use(QuadBike q, Player p, ItemStack held) {
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        q.interact(p, InteractionHand.MAIN_HAND, Vec3.ZERO);
    }

    static void pass(QuadBike q, int n) {
        for (int i = 0; i < n; i++) {
            q.tickCount++;
            q.serverTick();
        }
    }

    static void gasoline(QuadBike q, int buckets) {
        for (int i = 0; i < buckets; i++) q.trunk.setItem(QuadBike.POWER_SLOT, QuadCases.bucket("eln:gasoline"));
        q.trunk.setItem(QuadBike.POWER_SLOT, ItemStack.EMPTY);
    }

    static ItemStack module(Place place) {
        return new ItemStack(switch (place) {
            case LIGHT -> ElnRegistry.QUAD_BIKE_FLOODLIGHT.get();
            case CRAFTING -> ElnRegistry.QUAD_BIKE_TABLE.get();
            default -> (Item) ElnRegistry.QUAD_BIKE_SEAT.get();
        });
    }

    static void install(QuadBike q, Place place) {
        q.trunk.setItem(QuadBike.MODULES + place.ordinal(), module(place));
    }

    static double energy(ItemStack s) {
        return BatteryBeltItem.battery(s).getEnergy(s);
    }

    /** By hand and by the slot, which pours without a tick (a bike stopped in time has none); 8 buckets; out again by the bucket, but not from a mix. */
    static final class Fuel extends Case {
        public String id() {
            return "quadbike_fuel_in_and_out";
        }

        void run(TestContext ctx, Player p) {
            use(q, p, QuadCases.bucket("eln:gasoline"));
            ctx.check("a bucket pours in, the empty one comes back", Math.abs(q.fuelMb() - 1000) < 1e-6 && p.getMainHandItem().is(Items.BUCKET), q.fuelMb() + " " + p.getMainHandItem());
            q.trunk.setItem(QuadBike.POWER_SLOT, QuadCases.bucket("eln:gasoline"));
            ctx.check("the slot pours at once, without a tick", Math.abs(q.fuelMb() - 2000) < 1e-6 && q.trunk.getItem(QuadBike.POWER_SLOT).is(Items.BUCKET), q.fuelMb() + "");
            gasoline(q, 6);
            ctx.check("eight buckets fill it", Math.abs(q.gauge() - 1) < 1e-6, q.gauge() + "");
            use(q, p, QuadCases.bucket("eln:gasoline"));
            ctx.check("a ninth stays in its bucket", Math.abs(q.fuelMb() - 8000) < 1e-6 && !p.getMainHandItem().is(Items.BUCKET), q.fuelMb() + "");
            use(q, p, new ItemStack(Items.BUCKET));
            ctx.check("an empty bucket takes one out", Math.abs(q.fuelMb() - 7000) < 1e-6 && ItemStack.isSameItem(p.getMainHandItem(), QuadCases.bucket("eln:gasoline")),
                q.fuelMb() + " " + p.getMainHandItem());
            use(q, p, QuadCases.bucket("eln:diesel"));
            ctx.check("diesel pours in too", Math.abs(q.fuelMb() - 8000) < 1e-6, q.fuelMb() + "");
            use(q, p, new ItemStack(Items.BUCKET));
            ctx.check("a mix can't be parted by the bucket", Math.abs(q.fuelMb() - 8000) < 1e-6 && p.getMainHandItem().is(Items.BUCKET), q.fuelMb() + " " + p.getMainHandItem());
            q.flush();
            ctx.check("flushed: empty, and it won't run", q.fuelMb() == 0 && String.valueOf(q.cantRun()).contains("no_fuel"), q.fuelMb() + " " + q.cantRun());
            q.trunk.setItem(QuadBike.POWER_SLOT, QuadCases.bucket("eln:heavy_oil"));
            ctx.check("heavy oil chokes it, and it says so", !q.hasUsableFuel() && q.fuelMb() > 0 && String.valueOf(q.cantRun()).contains("choked"), q.fuelMb() + " " + q.cantRun());
        }
    }

    /** A carried tank gives what fits and keeps the rest; one with water in it gives nothing. */
    static final class TankItem extends Case {
        public String id() {
            return "quadbike_pours_a_tank_item";
        }

        static ItemStack tank(double gasolineMb, double waterMb) {
            int id = SpeciesRegistry.get().id("eln:gasoline");
            FluidNode n = new FluidNode(mods.eln.oil.TankDescriptor.tier(false).volume(), 0, 1, false);
            n.addMass(id, gasolineMb * mods.eln.fluid.FluidSpecies.kgPerMb(id, false));
            n.mWater += waterMb * mods.eln.fluid.FluidSpecies.kgPerMb(SpeciesRegistry.WATER, false);
            n.mAir = 1e-3;
            n.energy = n.energyAt(293);
            n.update();
            return mods.eln.oil.TankDescriptor.tier(false).dropStack(n);
        }

        static double gasoline(ItemStack s) {
            TankContents c = s.get(ElnRegistry.TANK_CONTENTS.get());
            return c == null ? 0 : c.species().getOrDefault("eln:gasoline", 0.0) / mods.eln.fluid.FluidSpecies.kgPerMb(SpeciesRegistry.get().id("eln:gasoline"), false);
        }

        void run(TestContext ctx, Player p) {
            use(q, p, tank(3000, 0));
            double left = gasoline(p.getMainHandItem());
            ctx.check("3 buckets in a tank all go in (but for its vapour)", q.fuelMb() > 2950 && Math.abs(q.fuelMb() + left - 3000) < 1, q.fuelMb() + " + " + left);
            use(q, p, tank(9000, 0));
            left = gasoline(p.getMainHandItem());
            ctx.check("of 9 more only what fits, the rest stays in the tank", Math.abs(q.fuelMb() - 8000) < 1e-3 && left > 3900, q.fuelMb() + " + " + left);
            TankContents c = p.getMainHandItem().get(ElnRegistry.TANK_CONTENTS.get());
            ctx.check("which stays at its temperature", c != null && Math.abs(c.kelvin() - 293) < 1, c == null ? "no contents" : c.kelvin() + " K");
            q.flush();
            // a spent tank in the fuel slot makes way for the next one
            var m = new QuadBikeMenu(1, p.getInventory(), q);
            Screen.shift(m, p, tank(1000, 0));
            double first = q.fuelMb();
            Screen.shift(m, p, tank(1000, 0));
            ctx.check("shift-clicked, a second tank takes the spent one's place", first > 900 && q.fuelMb() > 1.9 * first, first + " " + q.fuelMb());
            ItemStack bare = tank(1000, 0);
            mods.eln.oil.TankDescriptor.putContents(bare, null);
            ctx.check("a tank emptied for good is a plain one", ItemStack.isSameItemSameComponents(bare, mods.eln.oil.TankDescriptor.tier(false).newItemStack(1)), "" + bare.getComponentsPatch());
            q.flush();
            use(q, p, tank(2000, 2000));
            ctx.check("with water in it nothing goes in", q.fuelMb() == 0 && gasoline(p.getMainHandItem()) > 1900, q.fuelMb() + "");
        }
    }

    /** Parked, a flat battery starts the engine; the fuel pays for the charge at the Fuel Generator's rate and for the idling; then it stops. */
    static final class Charger extends Case {
        public String id() {
            return "quadbike_charges_and_stops";
        }

        void run(TestContext ctx, Player p) {
            ItemStack b = BikeCases.battery(0);
            int slot = QuadBike.CHARGER;
            q.trunk.setItem(slot, b);
            pass(q, 40);
            ctx.check("no fuel: no charge", energy(q.trunk.getItem(slot)) == 0 && !q.engineRunning(), "");
            gasoline(q, 1);
            pass(q, 400);
            double got = energy(q.trunk.getItem(slot)), burnt = 1000 - q.fuelMb();
            ctx.check("20 s of charging, the engine running", got > 0 && got <= 20 * QuadBikePhysics.CHARGER_WATTS + 1 && q.engineRunning(), got + " J");
            double want = 1000 * (QuadBikePhysics.bucketsFor(got) + 20 * QuadBikePhysics.bucketsPerSecond(0));
            ctx.check("the fuel pays for the charge and the idling", Math.abs(burnt - want) < 0.05 * want, burnt + " mB, want " + want);
            q.trunk.setItem(slot, ItemStack.EMPTY);
            pass(q, QuadBike.KEEP_RUNNING - 5);
            ctx.check("it runs on a little", q.engineRunning(), "");
            pass(q, 10);
            double stopped = q.fuelMb();
            pass(q, 200);
            ctx.check("then stops, and burns nothing", !q.engineRunning() && q.fuelMb() == stopped, q.fuelMb() + "");
            // nearly dry: it never gives more than the fuel is worth
            ItemStack b2 = BikeCases.battery(0);
            q.trunk.setItem(slot, b2);
            q.drain(q.fuelMb() - 1);
            pass(q, 400);
            double last = energy(q.trunk.getItem(slot));
            ctx.check("the last mB gives no more than it is worth", last <= QuadBikePhysics.ELECTRIC_J_PER_BUCKET / 1000 + 1e-6 && !q.engineRunning(), last + " J");
        }
    }

    /** It charges what its riders wear, on both seats, at WORN_WATTS each; not someone standing by. */
    static final class Worn extends Case {
        public String id() {
            return "quadbike_charges_worn_gear";
        }

        static double lamp(Player p) {
            return energy(p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD));
        }

        void run(TestContext ctx, Player p) {
            Player p2 = ctx.mockPlayer("quadbike", "p2", q, -2);
            try {
                for (Player r : List.of(p, p2)) {
                    ItemStack h = new ItemStack(ElnRegistry.HEADLAMP.get());
                    ElnRegistry.HEADLAMP.get().setEnergy(h, 0);
                    r.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, h);
                }
                install(q, Place.SEAT);
                gasoline(q, 1);
                use(q, p, ItemStack.EMPTY);
                pass(q, 200);
                ctx.check("10 s: the rider's headlamp charges, a bystander's doesn't", lamp(p) > 0 && lamp(p) <= 10 * QuadBikePhysics.WORN_WATTS + 1 && lamp(p2) == 0, lamp(p) + " " + lamp(p2));
                use(q, p2, ItemStack.EMPTY);
                pass(q, 200);
                ctx.check("on the second seat it does", lamp(p2) > 0, lamp(p2) + "");
                // full but for a lit lamp's trickle: topped up while the engine runs, which it doesn't keep running
                pass(q, 1600);
                var h = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                boolean stopped = false;
                for (int s = 0; s < 20 && !stopped; s++) {
                    ElnRegistry.HEADLAMP.get().setEnergy(h, energy(h) - 20);
                    pass(q, 20);
                    stopped = !q.engineRunning();
                }
                ctx.check("a lit headlamp doesn't keep the engine running", stopped, energy(h) + " J");
            } finally {
                p2.stopRiding();
            }
        }
    }

    /** Ridden at 8 b/s it burns a bucket in 20 minutes; a teleport costs next to nothing. */
    static final class Driving extends Case {
        public String id() {
            return "quadbike_burn_rate";
        }

        void run(TestContext ctx, Player p) {
            gasoline(q, 2);
            use(q, p, ItemStack.EMPTY);
            ctx.check("a click gets on", p.getVehicle() == q && q.getControllingPassenger() == p, "" + p.getVehicle());
            double x0 = q.getX();
            for (int t = 0; t < 600; t++) {   // (to and fro: the test's ground is small)
                q.setPos(q.getX() + (t / 10 % 2 == 0 ? 1 : -1) * QuadBikePhysics.VMAX, q.getY(), q.getZ());
                if (t == 200) q.drain(q.fuelMb() - 1000);
                pass(q, 1);
            }
            double burnt = 1000 - q.fuelMb(), want = 1000 * 20 / (20 * 60.0);
            ctx.check("20 s flat out: a sixtieth of a bucket", Math.abs(burnt - want) < 0.03 * want, burnt + " mB, want " + want);
            ctx.check("the fuel left reads right", Math.abs(q.secondsLeft() - q.fuelMb() / 1000 * 1200) < 60, q.secondsLeft() + " s");
            q.setPos(x0, q.getY(), q.getZ());
            pass(q, 1);
            pass(q, QuadBike.KEEP_RUNNING - 5);
            ctx.check("stopped, its rider still on it, the engine runs on", q.engineRunning(), "");
            pass(q, 20);
            ctx.check("for five seconds and a half", !q.engineRunning(), "");
            p.stopRiding();
            pass(q, 300);
            ctx.check("left alone, the engine stops", !q.engineRunning(), "");
            double before = q.fuelMb();
            q.setPos(x0 + 100, q.getY(), q.getZ());
            pass(q, 200);
            q.setPos(x0, q.getY(), q.getZ());
            ctx.check("a teleport burns nothing", q.fuelMb() == before, before - q.fuelMb() + " mB");
        }
    }

    /** With cargo a stray hit does nothing; sneaking, it breaks: cargo and batteries lie there, fuel, paint and modules are in its item, once. */
    static final class PickUp extends Case {
        public String id() {
            return "quadbike_picked_up_and_placed";
        }

        void run(TestContext ctx, Player p) {
            gasoline(q, 3);
            q.setFoul(0.25);
            for (Place place : List.of(Place.LIGHT, Place.CRAFTING, Place.SEAT)) install(q, place);
            int[] paint = {0x112233, -1, 0x445566, -1};
            q.setColors(paint);
            q.setSwitch(Place.LIGHT, true);
            q.setSwitch(Place.SEAT, false);
            ItemStack picked = q.getPickResult();
            ctx.check("a middle-click copy leaves its modules on it", q.has(Place.SEAT) && picked.has(ElnRegistry.QUAD_BIKE_LOAD.get()), "");
            q.trunk.setItem(QuadBike.CARGO + 3, new ItemStack(Items.DIAMOND, 7));
            var hit = ctx.level().damageSources().playerAttack(p);
            for (int i = 0; i < 20; i++) q.hurtServer(ctx.level(), hit, 5);
            ctx.check("loaded, it takes no hit", q.isAlive() && q.getDamage() == 0, "" + q.getDamage());
            p.setShiftKeyDown(true);
            for (int i = 0; i < 20 && q.isAlive(); i++) q.hurtServer(ctx.level(), hit, 5);
            p.setShiftKeyDown(false);
            ctx.check("sneaking, it breaks", !q.isAlive(), "");
            var drops = ctx.drops(ctx.at(4, 1, 3), 4);
            ItemStack item = ItemStack.EMPTY;
            int diamonds = 0, modules = 0;
            for (ItemStack s : drops) {
                if (s.is(ElnRegistry.QUAD_BIKE.get())) item = s;
                if (s.is(Items.DIAMOND)) diamonds += s.getCount();
                if (mods.eln.quadbike.VehicleModule.of(s) != null) modules++;
            }
            ctx.check("its cargo lies there, its modules don't", diamonds == 7 && modules == 0 && !item.isEmpty(), drops.toString());
            // placed again
            QuadBike r = spawn(ctx, ctx.at(4, 1, 3));
            r.readItem(item);
            ctx.check("placed, it has its fuel, fouling and paint again", Math.abs(r.fuelMb() - 3000) < 1e-6 && Math.abs(r.fouling() - 0.25) < 1e-6
                && java.util.Arrays.equals(r.colors(), paint), r.fuelMb() + " " + r.fouling());
            ctx.check("and its modules", r.has(Place.LIGHT) && r.has(Place.CRAFTING) && r.has(Place.SEAT) && !r.has(Place.FRAME), "");
            ctx.check("switched as they were", r.switchedOn(Place.LIGHT) && !r.switchedOn(Place.SEAT), "");
            q = r;
            ItemStack plain = spawnPlainItem(ctx);
            ctx.check("a fresh one's item is plain", !plain.has(ElnRegistry.QUAD_BIKE_LOAD.get()) && ItemStack.isSameItemSameComponents(plain, new ItemStack(ElnRegistry.QUAD_BIKE.get())), "");
        }

        static ItemStack spawnPlainItem(TestContext ctx) {
            QuadBike f = spawn(ctx, ctx.at(9, 1, 9));
            ItemStack s = f.asItem();
            f.discard();
            return s;
        }
    }

    /** One seat, two with the module; taking it off puts the passenger down, not the driver. */
    static final class Seats extends Case {
        public String id() {
            return "quadbike_second_seat";
        }

        void run(TestContext ctx, Player p) {
            Player p2 = ctx.mockPlayer("quadbike", "p2", q, -2);
            try {
                var adv = ctx.level().getServer().getAdvancements().get(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "guide/quad_bike"));
                ctx.check("quad bike advancement loads", adv != null, "");
                var rideCond = adv != null && adv.value().criteria().get("ride") != null
                    && adv.value().criteria().get("ride").triggerInstance() instanceof net.minecraft.advancements.triggers.StartRidingTrigger.TriggerInstance ti
                    ? ti.player().map(net.minecraft.core.Holder::value).orElse(null) : null;
                java.util.function.Predicate<Player> matchesRide = pl -> rideCond != null && rideCond.test(
                    new net.minecraft.world.level.storage.loot.LootContext.Builder(
                        new net.minecraft.world.level.storage.loot.LootParams.Builder(ctx.level())
                            .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.THIS_ENTITY, pl)
                            .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, pl.position())
                            .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.ADVANCEMENT_ENTITY))
                        .create(java.util.Optional.empty()));
                ctx.check("not riding: advancement doesn't match", !matchesRide.test(p), "");
                use(q, p, ItemStack.EMPTY);
                ctx.check("riding the quad bike: advancement matches", matchesRide.test(p), "");
                use(q, p2, ItemStack.EMPTY);
                ctx.check("one seat", p.getVehicle() == q && p2.getVehicle() == null, "");
                install(q, Place.SEAT);
                use(q, p2, ItemStack.EMPTY);
                ctx.check("the module's seat takes a second", p2.getVehicle() == q && q.getControllingPassenger() == p, "" + q.getPassengers());
                q.positionRider(p);
                q.positionRider(p2);
                ctx.check("behind the driver", p2.getZ() < p.getZ() - 0.2, p2.getZ() + " " + p.getZ());
                ctx.check("looking over the driver's head", p2.getEyeY() > p.getEyeY() + 0.28, p2.getEyeY() - p.getEyeY() + "");
                BlockPos roof = q.blockPosition().above(2);
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) ctx.level().setBlockAndUpdate(roof.offset(dx, 0, dz), Blocks.STONE.defaultBlockState());
                q.positionRider(p);
                q.positionRider(p2);
                ctx.check("under a two-high ceiling nobody's head is in it", !p.isInWall() && !p2.isInWall(), p.getEyeY() - q.getY() + " " + (p2.getEyeY() - q.getY()));
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) ctx.level().setBlockAndUpdate(roof.offset(dx, 0, dz), Blocks.AIR.defaultBlockState());
                q.trunk.setItem(QuadBike.MODULES + Place.SEAT.ordinal(), ItemStack.EMPTY);
                ctx.check("taken off, its passenger is put down", p2.getVehicle() == null && p.getVehicle() == q, "" + q.getPassengers());
                ctx.check("a slot takes only its own module, and one", !QuadBike.fits(QuadBike.MODULES + Place.LIGHT.ordinal(), module(Place.SEAT))
                    && QuadBike.fits(QuadBike.MODULES + Place.SEAT.ordinal(), module(Place.SEAT)), "");
            } finally {
                p2.stopRiding();
            }
        }
    }

    /** Parked, the floodlight lights the way ahead as far as it is clear; switched off, the engine stops. */
    static final class Floodlight extends Case {
        public String id() {
            return "quadbike_floodlight";
        }

        static int lights(TestContext ctx, QuadBike q) {
            int n = 0;
            for (int d = 1; d <= 11; d++)
                if (ctx.level().getBlockState(BlockPos.containing(q.getX(), q.getY() + 1.4, q.getZ() + d)).is(ElnRegistry.LIGHT_BLOCK.get())) n++;
            return n;
        }

        void run(TestContext ctx, Player p) {
            install(q, Place.LIGHT);
            gasoline(q, 1);
            pass(q, 5);
            ctx.check("a new one waits for its switch", lights(ctx, q) == 0 && !q.engineRunning(), "");
            q.drain(q.fuelMb());
            q.setSwitch(Place.LIGHT, true);
            pass(q, 5);
            ctx.check("no fuel: dark", lights(ctx, q) == 0, "");
            gasoline(q, 1);
            BlockPos wall = BlockPos.containing(q.getX(), q.getY() + 1.4, q.getZ() + 8);
            ctx.level().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            pass(q, 5);
            ctx.check("lit up to the wall, the engine running", lights(ctx, q) == 2 && q.engineRunning() && q.working(Place.LIGHT), lights(ctx, q) + "");
            ctx.level().setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            double x = q.getX();
            for (int t = 0; t < 40; t++) {   // (moves arriving two ticks' worth at a time)
                if (t % 2 == 0) q.setPos(x + (t % 4 == 0 ? 0.8 : 0), q.getY(), q.getZ());
                pass(q, 1);
            }
            ctx.check("moving, it is off", !q.working(Place.LIGHT), "");
            pass(q, 12);
            ctx.check("half a second after it stops, it is on again", q.working(Place.LIGHT), "");
            q.standStill();
            ctx.check("another mod stops its time: the engine and the light are off", !q.working(Place.LIGHT) && !q.engineRunning(), "");
            pass(q, 1);
            ctx.check("time runs again: both are on", q.working(Place.LIGHT) && q.engineRunning(), "");
            q.setSwitch(Place.LIGHT, false);
            pass(q, 200);
            ctx.check("switched off, the engine stops", !q.engineRunning() && !q.working(Place.LIGHT), "");
            q.trunk.setItem(QuadBike.MODULES + Place.LIGHT.ordinal(), ItemStack.EMPTY);
            install(q, Place.LIGHT);
            ctx.check("another one waits for its switch again", !q.switchedOn(Place.LIGHT), "");
        }
    }

    /** Shift-clicks go where the thing belongs; the crafting table crafts and gives back what lies on it; two players see one bag. */
    static final class Screen extends Case {
        public String id() {
            return "quadbike_screen";
        }

        static void shift(QuadBikeMenu m, Player p, ItemStack s) {
            p.getInventory().setItem(9, s);
            m.quickMoveStack(p, QuadBikeMenu.CARGO_END);
        }

        void run(TestContext ctx, Player p) {
            var m = new QuadBikeMenu(1, p.getInventory(), q);
            ctx.check("no tab without the module", !m.craftingOpen() && m.bags().isEmpty(), "");
            shift(m, p, QuadCases.bucket("eln:gasoline"));
            ctx.check("fuel goes to the fuel slot, and in", Math.abs(q.fuelMb() - 1000) < 1e-6, q.fuelMb() + "");
            shift(m, p, QuadCases.bucket("eln:gasoline"));
            ctx.check("the next one too: the empty bucket makes way", Math.abs(q.fuelMb() - 2000) < 1e-6 && p.getInventory().countItem(Items.BUCKET) == 1, q.fuelMb() + "");
            shift(m, p, BikeCases.battery(0));
            shift(m, p, BikeCases.battery(1));
            ctx.check("a flat battery goes to the charger, a full one to the cargo", !q.trunk.getItem(QuadBike.CHARGER).isEmpty()
                && q.trunk.getItem(QuadBike.CHARGER + 1).isEmpty() && !q.trunk.getItem(QuadBike.CARGO).isEmpty(), "");
            shift(m, p, module(Place.CRAFTING));
            ctx.check("a module goes to its place, and its tab opens", q.has(Place.CRAFTING) && m.craftingOpen(), "");
            // craft planks into a table (a server player: only they get back what lies on it)
            m.removed(p);
            var sp = ctx.player();
            sp.getInventory().clearContent();
            m = new QuadBikeMenu(4, sp.getInventory(), q);
            for (int i : new int[]{0, 1, 3, 4}) m.slots.get(QuadBikeMenu.GRID + i).set(new ItemStack(Items.OAK_PLANKS, 2));
            ctx.check("it crafts", m.slots.get(QuadBikeMenu.RESULT).getItem().is(Items.CRAFTING_TABLE), "" + m.slots.get(QuadBikeMenu.RESULT).getItem());
            m.quickMoveStack(sp, QuadBikeMenu.RESULT);
            ctx.check("shift-click takes the result and uses the planks", sp.getInventory().countItem(Items.CRAFTING_TABLE) == 1
                && m.slots.get(QuadBikeMenu.GRID).getItem().getCount() == 1, sp.getInventory().countItem(Items.CRAFTING_TABLE) + "");
            m.removed(sp);
            ctx.check("closed, the planks come back", sp.getInventory().countItem(Items.OAK_PLANKS) == 4 && m.slots.get(QuadBikeMenu.GRID).getItem().isEmpty(),
                sp.getInventory().countItem(Items.OAK_PLANKS) + "");
            sp.getInventory().clearContent();
            // a bag in the cargo, seen by two
            Player p2 = ctx.mockPlayer("quadbike", "p2", q, -2);
            var a = new QuadBikeMenu(2, p.getInventory(), q);
            var b = new QuadBikeMenu(3, p2.getInventory(), q);
            q.trunk.setItem(QuadBike.CARGO + 20, new ItemStack(Items.SHULKER_BOX));
            ctx.check("the box gets a tab", a.bags().equals(List.of(20)), "" + a.bags());
            a.clickMenuButton(p, QuadBikeMenu.BUTTON_BAG + 20);
            b.clickMenuButton(p2, QuadBikeMenu.BUTTON_BAG + 20);
            ctx.check("it opens in the crafting table's place", a.openBag() == 20 && a.bagSize() == 27 && !a.craftingOpen(), a.openBag() + " " + a.bagSize());
            shift(a, p, new ItemStack(Items.EMERALD, 5));
            ctx.check("shift-click puts it in the open box; the other player sees it", b.slots.get(QuadBikeMenu.BAG).getItem().getCount() == 5, "" + b.slots.get(QuadBikeMenu.BAG).getItem());
            b.quickMoveStack(p2, QuadBikeMenu.BAG);
            ctx.check("and takes it: once", p2.getInventory().countItem(Items.EMERALD) == 5 && !a.slots.get(QuadBikeMenu.BAG).hasItem()
                && p.getInventory().countItem(Items.EMERALD) == 0, "");
            q.trunk.setItem(QuadBike.CARGO + 20, ItemStack.EMPTY);
            install(q, Place.CRAFTING);
            q.trunk.setItem(QuadBike.CARGO + 20, new ItemStack(Items.SHULKER_BOX));
            a.clickMenuButton(p, QuadBikeMenu.BUTTON_BAG + 20);
            q.trunk.setItem(QuadBike.CARGO + 20, ItemStack.EMPTY);
            ctx.check("with the crafting table there, its tab comes back", a.craftingOpen(), "");
            ctx.check("the box taken out: its panel is gone", a.openBag() < 0 && a.bags().isEmpty(), a.openBag() + "");
        }
    }

    /** It climbs a full block, not two; fords a block of water; deeper the engine is off. */
    static final class Terrain extends Case {
        public String id() {
            return "quadbike_climbs_and_fords";
        }

        void run(TestContext ctx, Player p) {
            gasoline(q, 1);
            BlockPos at = ctx.at(4, 1, 6);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -5; dz < 0; dz++) ctx.level().setBlockAndUpdate(at.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
            for (int dx = -2; dx <= 2; dx++) for (int dz = 0; dz < 4; dz++) ctx.level().setBlockAndUpdate(at.offset(dx, 0, dz), Blocks.STONE.defaultBlockState());
            q.setOnGround(true);
            for (int t = 0; t < 10; t++) q.move(MoverType.SELF, new Vec3(0, -0.08, 0.4));
            ctx.check("up a full block", Math.abs(q.getY() - at.getY() - 1) < 0.01, q.getY() - at.getY() + "");
            for (int dx = -2; dx <= 2; dx++) for (int y = 1; y < 3; y++) ctx.level().setBlockAndUpdate(at.offset(dx, y, 3), Blocks.STONE.defaultBlockState());
            for (int t = 0; t < 10; t++) q.move(MoverType.SELF, new Vec3(0, -0.08, 0.4));
            ctx.check("not up two", Math.abs(q.getY() - at.getY() - 1) < 0.01 && q.getZ() < at.getZ() + 3, q.getY() - at.getY() + "");
            BlockPos w = ctx.at(11, 1, 3);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) ctx.level().setBlock(w.offset(dx, 0, dz), Blocks.WATER.defaultBlockState(), 2);
            q.snapTo(w.getX() + 0.5, w.getY(), w.getZ() + 0.5, 0, 0);
            q.tick();
            ctx.check("a block of water: it runs", !q.drowned() && q.hasUsableFuel(), "");
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) ctx.level().setBlock(w.offset(dx, 1, dz), Blocks.WATER.defaultBlockState(), 2);
            q.tick();
            ctx.check("two: the engine is off", q.drowned() && String.valueOf(q.cantRun()).contains("drowned"), "" + q.cantRun());
            for (int y = 1; y >= 0; y--) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) ctx.level().setBlock(w.offset(dx, y, dz), Blocks.AIR.defaultBlockState(), 2);
        }
    }

    /** Saved and loaded it has its fuel, cargo, modules and their switches. */
    static final class Save extends Case {
        public String id() {
            return "quadbike_save_and_load";
        }

        void run(TestContext ctx, Player p) {
            gasoline(q, 2);
            q.trunk.setItem(QuadBike.POWER_SLOT, QuadCases.bucket("eln:diesel"));
            q.setFoul(0.1);
            install(q, Place.LIGHT);
            install(q, Place.SEAT);
            q.setSwitch(Place.SEAT, false);
            q.toggleLamp();
            q.trunk.setItem(QuadBike.CARGO + 26, new ItemStack(Items.APPLE, 9));
            QuadBike r = ElnRegistry.QUAD_BIKE_ENTITY.get().create(ctx.level(), EntitySpawnReason.LOAD);
            ctx.load(r, ctx.saved(q));
            ctx.check("fuel and fouling", Math.abs(r.fuelMb() - 3000) < 1e-6 && Math.abs(r.fouling() - 0.1) < 1e-6 && r.hasUsableFuel(), r.fuelMb() + " " + r.fouling());
            ctx.check("cargo", r.trunk.getItem(QuadBike.CARGO + 26).getCount() == 9, "");
            ctx.check("modules, switches, lamp", r.has(Place.LIGHT) && r.has(Place.SEAT) && !r.switchedOn(Place.SEAT) && r.lampOn(), "");
            r.trunk.setItem(QuadBike.CARGO, new ItemStack(Items.DIRT));
            ctx.check("a change in the cargo leaves the modules alone", !r.switchedOn(Place.SEAT), "");
            r.discard();
        }
    }

    /**
     * Parked by a Vehicle Power Post it plugs in and its engine feeds what is connected there, at most 400 W, for the Fuel
     * Generator's fuel; with nothing to feed the engine stops. One bike at a time; driving off unplugs it.
     */
    static final class PowerPost extends Case {
        mods.eln.quadbike.PowerPostElement post;
        mods.eln.sim.mna.component.Resistor load;
        QuadBike other;
        double fuel, joules;

        public String id() {
            return "quadbike_feeds_a_power_post";
        }

        public int ticks() {
            return 375;
        }

        void run(TestContext ctx, Player p) {
        }

        double watts() {
            return post.machine.volts() * post.machine.volts() / load.getR();
        }

        @Override
        public void build(TestContext ctx) {
            super.build(ctx);
            BlockPos at = ctx.at(4, 1, 6);
            ctx.level().setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
            post = (mods.eln.quadbike.PowerPostElement) ctx.placeTransparent(Ids.transparent("48V Vehicle Power Post"), at);
            gasoline(q, 2);
            load = new mods.eln.sim.mna.component.Resistor(post.machine.powerLoad(), null);
            load.setR(48 * 48 / 200.0);
            mods.eln.Eln.simulator.addElectricalComponent(load);
            ctx.after(60, () -> {
                ctx.check("parked, it plugs in and its engine starts", q.pluggedInto().equals(java.util.Optional.of(at)) && q.engineRunning(), q.pluggedInto() + "");
                ctx.check("about 200 W at 48 V", Math.abs(watts() - 200) < 20, post.machine.volts() + " V, " + watts() + " W");
                fuel = q.fuelMb();
                joules = post.machine.joulesGiven();
            });
            ctx.after(120, () -> {
                double burnt = fuel - q.fuelMb(), want = 1000 * (QuadBikePhysics.bucketsFor(post.machine.joulesGiven() - joules) + 3 * QuadBikePhysics.bucketsPerSecond(0));
                ctx.check("the fuel pays for it", Math.abs(burnt - want) < 0.05 * want, burnt + " mB, want " + want);
                load.setR(48 * 48 / 2000.0);
            });
            ctx.after(150, () -> {
                ctx.check("overloaded it gives its 8.3 A, and the voltage sags", post.machine.amps() > 8 && post.machine.amps() < 1.02 * mods.eln.quadbike.PowerPostDescriptor.RATED_WATTS / 48, post.machine.volts() + " V, " + post.machine.amps() + " A");
                mods.eln.Eln.simulator.removeElectricalComponent(load);
                load.breakConnection();   // (or its pin keeps it in the circuit)
                other = spawn(ctx, ctx.at(7, 1, 7));
                gasoline(other, 1);
            });
            ctx.after(150 + QuadBike.KEEP_RUNNING + 15, () -> {
                ctx.check("nothing to feed: the engine stops, the post stays live", !q.engineRunning() && post.machine.volts() > 47,
                    post.machine.volts() + " V, " + post.machine.amps() + " A, engine " + q.engineRunning());
                load = new mods.eln.sim.mna.component.Resistor(post.machine.powerLoad(), null);
                load.setR(1e6);   // (2.5 mW)
                mods.eln.Eln.simulator.addElectricalComponent(load);
                ctx.check("a second bike finds it taken", q.pluggedInto().isPresent() && other.pluggedInto().isEmpty(), "");
            });
            ctx.after(285, () -> ctx.check("a leak doesn't start it", !q.engineRunning(), ""));
            ctx.after(290, () -> q.drain(1e6));
            ctx.after(340, () -> {
                ctx.check("out of fuel, it gives way to the other bike", q.pluggedInto().isEmpty() && other.pluggedInto().isPresent(), "");
                other.setPos(other.getX() + 12, other.getY(), other.getZ());
            });
            ctx.after(370, () -> {
                ctx.check("driven off: unplugged, and the first one is back, empty", other.pluggedInto().isEmpty() && q.pluggedInto().isPresent() && !q.engineRunning(), "");
                mods.eln.Eln.simulator.removeElectricalComponent(load);
                load.breakConnection();
                ctx.check("it stands at its open voltage", Math.abs(post.machine.volts() - 50.4) < 0.1, post.machine.volts() + " V");
                q.discard();
                other.discard();
            });
        }
    }
}
