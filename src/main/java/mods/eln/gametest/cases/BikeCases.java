package mods.eln.gametest.cases;

import mods.eln.bike.BikePhysics;
import mods.eln.bike.ElectricBike;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.item.belt.BatteryBeltItem;
import mods.eln.registry.ElnRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.List;

/**
 * The electric bike (Baughn 2026-10-28): its trunk takes a battery in slot 0 and anything in the rest, keeps it over a
 * save, and spills it when the bike is broken up; it parks on its kickstand when you get off and goes over with you
 * when stopped too long; a half block is a step, a full one isn't; the motor draws on the battery as it rides.
 * (Riding itself is client-side: BikePhysicsTest covers its rules.)
 */
public final class BikeCases {
    private BikeCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Trunk());
        cases.add(new ParkAndFall());
        cases.add(new Steps());
        cases.add(new Motor());
        cases.add(new Recipe());
        cases.add(new Charge());
        cases.add(new DeepWater());
        cases.add(new Insides());
        cases.add(new Dye());
        cases.add(new Lamp());
        cases.add(new Terrain());
    }

    /**
     * Paint (Baughn: dyeable per frame element): a dye on the part looked at paints that group, one dye used; the paint
     * survives a save and being picked up and put down again.
     */
    static final class Dye implements TestCase {
        public String id() {
            return "bike_dye_per_part";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 1;
        }

        ElectricBike bike;

        public void build(TestContext ctx) {
            bike = spawn(ctx, ctx.at(1, 1, 1), 0);
        }

        /** The player's eye at the bike + (dx, dy, dz), looking (yaw, pitch); right-click with dye. */
        static void paint(net.minecraft.world.entity.player.Player p, ElectricBike b, double dx, double dy, double dz, float yaw, float pitch,
                          net.minecraft.world.item.Item dye) {
            p.snapTo(b.getX() + dx, b.getY() + dy - p.getEyeHeight(), b.getZ() + dz, yaw, pitch);
            p.setYHeadRot(yaw);
            if (!p.getMainHandItem().is(dye)) p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(dye, 2));
            b.interact(p, InteractionHand.MAIN_HAND, Vec3.ZERO);
        }

        public void measure(TestContext ctx) {
            var p = rider(ctx, "dye", bike);
            ElectricBike placed = null;
            try {
                int red = net.minecraft.world.item.DyeColor.RED.getTextureDiffuseColor() & 0xFFFFFF;
                paint(p, bike, 0, 0.7, 2.0, 180, 0, Items.DYE.red());   // from in front, at the fork
                ctx.check("red dye on the fork paints the fork, nothing else, and uses one dye",
                    bike.color(mods.eln.bike.BikeColors.FORK) == red && bike.color(mods.eln.bike.BikeColors.FRAME) == mods.eln.bike.BikeColors.DEFAULT
                        && p.getMainHandItem().getCount() == 1, java.util.Arrays.toString(bike.colors()) + ", dye left " + p.getMainHandItem().getCount());
                paint(p, bike, 0, 0.7, 2.0, 180, 0, Items.DYE.red());
                ctx.check("the same colour again uses no dye", p.getMainHandItem().getCount() == 1, "" + p.getMainHandItem().getCount());
                // a dye aimed past the bike paints nothing, uses nothing, and doesn't put the player on it
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DYE.blue(), 2));
                paint(p, bike, 1.5, 0.9, 2.0, 180, 0, Items.DYE.blue());   // (along the bike, a block and a half to its side)
                ctx.check("a dye aimed past it: no paint, no dye used, not mounted", bike.color(mods.eln.bike.BikeColors.TRUNK) == mods.eln.bike.BikeColors.DEFAULT
                    && p.getMainHandItem().getCount() == 2 && p.getVehicle() == null, p.getMainHandItem().getCount() + " " + p.getVehicle());
                paint(p, bike, 0, 0.9, -2.0, 0, 0, Items.DYE.blue());   // from behind, at the trunk
                paint(p, bike, 0, 2.5, -0.2, 0, 90, Items.DYE.white());   // from above, at the saddle
                paint(p, bike, 2.0, 0.6, 0, 90, 0, Items.DYE.lime());   // from the side, at the frame
                int[] want = {net.minecraft.world.item.DyeColor.LIME.getTextureDiffuseColor() & 0xFFFFFF, red,
                    net.minecraft.world.item.DyeColor.BLUE.getTextureDiffuseColor() & 0xFFFFFF, net.minecraft.world.item.DyeColor.WHITE.getTextureDiffuseColor() & 0xFFFFFF};
                ctx.check("each part takes its own dye: frame lime, fork red, trunk blue, saddle white",
                    java.util.Arrays.equals(bike.colors(), want), java.util.Arrays.toString(bike.colors()));
                // over a save
                var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, ctx.level().registryAccess());
                bike.saveWithoutId(out);
                ElectricBike copy = ElnRegistry.ELECTRIC_BIKE_ENTITY.get().create(ctx.level(), EntitySpawnReason.LOAD);
                copy.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, ctx.level().registryAccess(), out.buildResult()));
                ctx.check("the paint survives a save", java.util.Arrays.equals(copy.colors(), want), java.util.Arrays.toString(copy.colors()));
                // picked up (broken up) and put down again
                bike.hurtServer(ctx.level(), ctx.level().damageSources().generic(), 100);
                var drops = ctx.level().getEntitiesOfClass(ItemEntity.class, new AABB(bike.blockPosition()).inflate(3));
                ItemStack item = drops.stream().map(ItemEntity::getItem).filter(s -> s.is(ElnRegistry.ELECTRIC_BIKE.get())).findFirst().orElse(ItemStack.EMPTY);
                drops.forEach(net.minecraft.world.entity.Entity::discard);
                ctx.check("the dropped bike item carries the paint", java.util.Arrays.equals(mods.eln.bike.BikeColors.of(item), want),
                    java.util.Arrays.toString(mods.eln.bike.BikeColors.of(item)));
                p.setItemInHand(InteractionHand.MAIN_HAND, item);
                BlockPos floor = ctx.at(2, 0, 1);
                java.util.Set<Integer> before = new java.util.HashSet<>();
                ctx.level().getEntitiesOfClass(ElectricBike.class, new AABB(floor).inflate(4)).forEach(e -> before.add(e.getId()));
                item.useOn(new net.minecraft.world.item.context.UseOnContext(p, InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), net.minecraft.core.Direction.UP, floor, false)));
                placed = ctx.level().getEntitiesOfClass(ElectricBike.class, new AABB(floor).inflate(4)).stream()
                    .filter(e -> !before.contains(e.getId())).findFirst().orElse(null);
                ctx.check("put down again, it has the same paint", placed != null && java.util.Arrays.equals(placed.colors(), want),
                    placed == null ? "not placed" : java.util.Arrays.toString(placed.colors()));
                // its owner (Baughn via ErisiAgent 1573487725284167681): kept over a save; a claim's cancel of the
                // owner's hit is undone, anyone else's stands
                if (placed != null) {
                    ctx.check("a placed bike remembers who placed it", p.getUUID().equals(placed.owner()), String.valueOf(placed.owner()));
                    var o2 = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, ctx.level().registryAccess());
                    placed.saveWithoutId(o2);
                    ElectricBike c2 = ElnRegistry.ELECTRIC_BIKE_ENTITY.get().create(ctx.level(), EntitySpawnReason.LOAD);
                    c2.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, ctx.level().registryAccess(), o2.buildResult()));
                    ctx.check("the owner survives a save", p.getUUID().equals(c2.owner()), String.valueOf(c2.owner()));
                    var mine = new net.neoforged.neoforge.event.entity.player.AttackEntityEvent(p, placed);
                    mine.setCanceled(true);
                    ElectricBike.ownerMayAttack(mine);
                    placed.setOwner(java.util.UUID.randomUUID());
                    var theirs = new net.neoforged.neoforge.event.entity.player.AttackEntityEvent(p, placed);
                    theirs.setCanceled(true);
                    ElectricBike.ownerMayAttack(theirs);
                    copy.setOwner(null);
                    var old = new net.neoforged.neoforge.event.entity.player.AttackEntityEvent(p, copy);
                    old.setCanceled(true);
                    ElectricBike.ownerMayAttack(old);
                    ctx.check("in a claim the owner may hit their bike; someone else, or anyone at an ownerless bike, may not",
                        !mine.isCanceled() && theirs.isCanceled() && old.isCanceled(), mine.isCanceled() + "," + theirs.isCanceled() + "," + old.isCanceled());
                }
                ctx.check("a plain bike's item carries no paint data", !new ItemStack(ElnRegistry.ELECTRIC_BIKE.get()).has(net.minecraft.core.component.DataComponents.CUSTOM_DATA)
                    && java.util.Arrays.equals(mods.eln.bike.BikeColors.of(new ItemStack(ElnRegistry.ELECTRIC_BIKE.get())), new int[]{-1, -1, -1, -1}), "");
            } finally {
                bike.discard();
                if (placed != null) placed.discard();
            }
        }
    }

    /** What a shulker box in trunk slot k holds (from the item itself). */
    static net.minecraft.core.NonNullList<ItemStack> shulker(ElectricBike b, int k) {
        var out = net.minecraft.core.NonNullList.withSize(27, ItemStack.EMPTY);
        b.trunk.getItem(k).getOrDefault(net.minecraft.core.component.DataComponents.CONTAINER,
            net.minecraft.world.item.component.ItemContainerContents.EMPTY).copyInto(out);
        return out;
    }

    /** Every item of a kind: the player's inventory, the shulker boxes and the bundle in the trunk. */
    static int count(net.minecraft.world.entity.player.Player p, ElectricBike b, net.minecraft.world.item.Item item) {
        int n = p.getInventory().countItem(item);
        for (int k = 1; k < ElectricBike.TRUNK_SLOTS; k++) for (ItemStack s : shulker(b, k)) if (s.is(item)) n += s.getCount();
        var bundle = b.trunk.getItem(2).get(net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) for (var t : bundle.items()) if (t.item().value() == item) n += t.count();
        return n;
    }

    /**
     * Container items in the trunk show their insides (Baughn 2026-10-28): a shulker box's 27 slots read and write the
     * item; taken out, its panel goes inert and gives back what's put in it; a bundle keeps its weight limit; shift-clicks
     * move items without making or losing any; a stale in-place edit from before a swap doesn't land in the new box.
     */
    static final class Insides implements TestCase {
        public String id() {
            return "bike_trunk_container_insides";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 1;
        }

        ElectricBike bike;

        public void build(TestContext ctx) {
            bike = spawn(ctx, ctx.at(1, 1, 1), 0);
        }

        public void measure(TestContext ctx) {
            var p = rider(ctx, "insides", bike);
            try {
                var m = new mods.eln.vehicle.VehicleTrunkMenu(1, p.getInventory(), bike);
                int P = mods.eln.vehicle.VehicleTrunkMenu.PANEL_START;
                bike.trunk.setItem(1, new ItemStack(Items.SHULKER_BOX));
                ctx.check("a shulker box opens; dirt doesn't", mods.eln.vehicle.VehicleTrunkMenu.opens(bike.trunk.getItem(1))
                    && !mods.eln.vehicle.VehicleTrunkMenu.opens(new ItemStack(Items.DIRT)), "");
                bike.trunk.setItem(3, new ItemStack(Items.DIRT));
                ctx.check("the server marks a tab for the box's slot, none for dirt or an empty slot (the client draws tabs from that)",
                    m.hasTab(1) && !m.hasTab(2) && !m.hasTab(3), "");
                bike.trunk.setItem(3, ItemStack.EMPTY);
                m.clickMenuButton(p, 1);
                ctx.check("its tab opens 27 slots", m.openTab() == 1 && m.panelSize() == 27, m.openTab() + " " + m.panelSize());
                m.slots.get(P + 5).set(new ItemStack(Items.DIAMOND, 10));
                ctx.check("written through the panel, it's in the box's own contents", shulker(bike, 1).get(5).is(Items.DIAMOND)
                    && shulker(bike, 1).get(5).getCount() == 10, "" + shulker(bike, 1).get(5));
                ctx.check("and reads back", m.slots.get(P + 5).getItem().getCount() == 10, "" + m.slots.get(P + 5).getItem());
                ctx.check("no shulker box in a shulker box", !m.slots.get(P + 6).mayPlace(new ItemStack(Items.SHULKER_BOX)), "");
                // shift-click out of the box and back: nothing made, nothing lost
                m.quickMoveStack(p, P + 5);
                ctx.check("shift-click out of the box: all 10 in the inventory, none left in it",
                    p.getInventory().countItem(Items.DIAMOND) == 10 && shulker(bike, 1).get(5).isEmpty(), count(p, bike, Items.DIAMOND) + " in all");
                int invSlot = -1;
                for (int i = mods.eln.vehicle.VehicleTrunkMenu.INV_START; i < mods.eln.vehicle.VehicleTrunkMenu.INV_END; i++)
                    if (m.slots.get(i).getItem().is(Items.DIAMOND)) invSlot = i;
                if (invSlot >= 0) m.quickMoveStack(p, invSlot);
                ctx.check("shift-click back in: the box has them, still 10 in all",
                    p.getInventory().countItem(Items.DIAMOND) == 0 && count(p, bike, Items.DIAMOND) == 10, count(p, bike, Items.DIAMOND) + " in all");
                // a stale in-place edit: read, then the box is swapped, then the edit lands nowhere
                ItemStack copy = ItemStack.EMPTY;
                for (int i = 0; i < 27 && copy.isEmpty(); i++) copy = m.slots.get(P + i).getItem();
                ItemStack boxA = bike.trunk.getItem(1);
                bike.trunk.setItem(1, new ItemStack(Items.SHULKER_BOX));
                copy.grow(5);
                for (int i = 0; i < 27; i++) m.slots.get(P + i).setChanged();
                ctx.check("an edit read from one box doesn't land in the box swapped in", count(p, bike, Items.DIAMOND) == 0,
                    count(p, bike, Items.DIAMOND) + " in the new box");
                int inA = 0;
                var a = net.minecraft.core.NonNullList.withSize(27, ItemStack.EMPTY);
                boxA.getOrDefault(net.minecraft.core.component.DataComponents.CONTAINER, net.minecraft.world.item.component.ItemContainerContents.EMPTY).copyInto(a);
                for (ItemStack s : a) if (s.is(Items.DIAMOND)) inA += s.getCount();
                ctx.check("the box taken out keeps its 10 diamonds", inA == 10, inA + "");
                // out of the trunk: the panel is inert, and what's forced into it goes back to the player
                bike.trunk.setItem(1, ItemStack.EMPTY);
                var slot = m.slots.get(P);
                ctx.check("the box taken out: the panel reads empty and takes nothing", !slot.hasItem() && !slot.mayPlace(new ItemStack(Items.DIRT))
                    && !slot.mayPickup(p) && m.panelSize() == 0, "");
                int dirt = p.getInventory().countItem(Items.DIRT);
                slot.set(new ItemStack(Items.DIRT, 3));
                ctx.check("set on an inert slot gives it back", p.getInventory().countItem(Items.DIRT) == dirt + 3, "");
                // a bundle: 64 dirt fill it; ender pearls then don't fit
                bike.trunk.setItem(2, new ItemStack(Items.BUNDLE));
                m.clickMenuButton(p, 2);
                p.getInventory().clearContent();
                p.getInventory().add(new ItemStack(Items.DIRT, 64));
                p.getInventory().add(new ItemStack(Items.ENDER_PEARL, 4));
                for (int i = mods.eln.vehicle.VehicleTrunkMenu.INV_START; i < mods.eln.vehicle.VehicleTrunkMenu.INV_END; i++)
                    if (m.slots.get(i).getItem().is(Items.DIRT)) m.quickMoveStack(p, i);
                for (int i = mods.eln.vehicle.VehicleTrunkMenu.INV_START; i < mods.eln.vehicle.VehicleTrunkMenu.INV_END; i++)
                    if (m.slots.get(i).getItem().is(Items.ENDER_PEARL)) m.quickMoveStack(p, i);
                var bc = bike.trunk.getItem(2).get(net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS);
                int pearlsIn = 0;
                if (bc != null) for (var t : bc.items()) if (t.item().value() == Items.ENDER_PEARL) pearlsIn += t.count();
                ctx.check("a bundle takes 64 dirt, then no pearl (its weight limit), nothing lost",
                    count(p, bike, Items.DIRT) == 64 && p.getInventory().countItem(Items.DIRT) == 0 && pearlsIn == 0
                        && p.getInventory().countItem(Items.ENDER_PEARL) + bike.trunk.countItem(Items.ENDER_PEARL) == 4,
                    "bundle " + (bc == null ? "-" : bc.items()) + ", pearls left " + p.getInventory().countItem(Items.ENDER_PEARL) + " + " + bike.trunk.countItem(Items.ENDER_PEARL) + " loose in the trunk");
                // (its one slot holds the dirt: a pearl there would swap with it; there is no free slot to add one)
                ctx.check("the full bundle shows no free slot to add a pearl", m.panelSize() == 1 && !m.slots.get(P + 1).mayPlace(new ItemStack(Items.ENDER_PEARL)),
                    m.panelSize() + "");
            } finally {
                bike.discard();
            }
        }
    }

    /** Water over the hubs throws the rider off (AdventurAgent rode one along a pool's bottom); shallow water doesn't. */
    static final class DeepWater implements TestCase {
        public String id() {
            return "bike_deep_water_throws_you_off";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 1;
        }

        ElectricBike bike;

        public void build(TestContext ctx) {
            ctx.level().setBlockAndUpdate(ctx.at(1, 1, 1), net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(1, 2, 1), net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
            bike = spawn(ctx, ctx.at(2, 1, 2), 0);
        }

        public void measure(TestContext ctx) {
            var fp = rider(ctx, "w", bike);
            try {
                fp.startRiding(bike);
                for (int t = 0; t < 3; t++) bike.tick();
                ctx.check("on dry ground it stays up", bike.mode() == ElectricBike.Mode.RIDDEN, "" + bike.mode());
                var w = ctx.at(1, 1, 1);
                bike.setPos(w.getX() + 0.5, w.getY(), w.getZ() + 0.5);
                for (int t = 0; t < 3; t++) bike.tick();
                ctx.check("in water over the hubs the rider comes off and it goes down",
                    bike.mode() == ElectricBike.Mode.FALLEN && fp.getVehicle() == null, bike.mode() + " " + fp.getVehicle());
            } finally {
                fp.stopRiding();
                bike.discard();
            }
        }
    }

    /** The speedometer's battery (Baughn: show it needs one): the charge the server syncs, NO_BATTERY without one. */
    static final class Charge implements TestCase {
        public String id() {
            return "bike_synced_charge_for_the_speedometer";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 1;
        }

        ElectricBike bike;

        public void build(TestContext ctx) {
            bike = spawn(ctx, ctx.at(1, 1, 1), 0);
        }

        public void measure(TestContext ctx) {
            try {
                bike.serverTick();
                ctx.check("no battery: NO_BATTERY", bike.syncedCharge() == ElectricBike.NO_BATTERY, "" + bike.syncedCharge());
                bike.trunk.setItem(ElectricBike.BATTERY_SLOT, battery(0));
                bike.serverTick();
                ctx.check("a flat battery: 0", bike.syncedCharge() == 0, "" + bike.syncedCharge());
                bike.trunk.setItem(ElectricBike.BATTERY_SLOT, battery(0.62));
                bike.serverTick();
                ctx.check("a battery at 62%: 0.62", Math.abs(bike.syncedCharge() - 0.62f) < 1e-3, "" + bike.syncedCharge());
                var b = BatteryBeltItem.battery(bike.trunk.getItem(0));
                b.setEnergy(bike.trunk.getItem(0), b.getEnergyMax(bike.trunk.getItem(0)) * 0.618);
                bike.serverTick();
                ctx.check("a change under half a percent isn't sent", Math.abs(bike.syncedCharge() - 0.62f) < 1e-3, "" + bike.syncedCharge());
                bike.trunk.setItem(ElectricBike.BATTERY_SLOT, new ItemStack(Items.DIRT));
                bike.serverTick();
                ctx.check("dirt in the slot: NO_BATTERY", bike.syncedCharge() == ElectricBike.NO_BATTERY, "" + bike.syncedCharge());
            } finally {
                bike.discard();
            }
        }
    }

    /** Baughn's recipe: chest (trunk) and leather (saddle) over an iron frame round an electrical motor, two rubber wheels. */
    static final class Recipe implements TestCase {
        public String id() {
            return "bike_recipe";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            ServerLevel w = ctx.level();
            ItemStack rubber = new ItemStack(mods.eln.Eln.itemsByName.get("Rubber")), motor = new ItemStack(mods.eln.Eln.itemsByName.get("Electrical Motor"));
            ItemStack iron = new ItemStack(Items.IRON_INGOT);
            var grid = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, List.of(
                new ItemStack(Items.CHEST), new ItemStack(Items.LEATHER), ItemStack.EMPTY,
                iron, motor, iron.copy(),
                rubber, ItemStack.EMPTY, rubber.copy()));
            var found = w.recipeAccess().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, grid, w);
            ItemStack out = found.map(h -> h.value().assemble(grid)).orElse(ItemStack.EMPTY);
            ctx.check("chest, leather, iron, an electrical motor and rubber make an electric bike", out.is(ElnRegistry.ELECTRIC_BIKE.get()),
                found.map(h -> h.id().identifier().toString()).orElse("no recipe") + " -> " + out);
        }
    }

    static ElectricBike spawn(TestContext ctx, BlockPos p, float yaw) {
        return spawn(ctx, p, yaw, mods.eln.bike.BikeType.ELECTRIC);
    }

    static ElectricBike spawn(TestContext ctx, BlockPos p, float yaw, mods.eln.bike.BikeType type) {
        ServerLevel w = ctx.level();
        ElectricBike b = type.entityType().create(w, EntitySpawnReason.TRIGGERED);
        b.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, yaw, 0);
        w.addFreshEntity(b);
        return b;
    }

    /**
     * The front lamp (Baughn 2026-10-29: like EA's flashlight): its rider switches it on, only with charge; the rider
     * casts its beam as with a flashlight (one light block where clients draw beams), draws its watts from the trunk battery even standing, and goes out
     * when the battery is flat.
     */
    static final class Lamp implements TestCase {
        static int lights(TestContext ctx, BlockPos a, BlockPos b) {
            int n = 0;
            for (BlockPos q : BlockPos.betweenClosed(a, b))
                if (ctx.level().getBlockState(q).is(ElnRegistry.LIGHT_BLOCK.get())) n++;
            return n;
        }

        public String id() {
            return "bike_front_lamp";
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
            return 1;
        }

        ElectricBike bike;

        public void build(TestContext ctx) {
            bike = spawn(ctx, ctx.at(4, 1, 0), 0);
        }

        public void measure(TestContext ctx) {
            var p = rider(ctx, "lamp", bike);
            try {
                p.startRiding(bike);
                bike.serverTick();
                bike.toggleLamp();
                ctx.check("no battery: the lamp won't come on", !bike.lampOn(), "");
                bike.trunk.setItem(ElectricBike.BATTERY_SLOT, battery(1));
                bike.serverTick();
                bike.toggleLamp();
                ctx.check("with charge, the rider's toggle turns it on", bike.lampOn(), "");
                var bb = BatteryBeltItem.battery(bike.trunk.getItem(0));
                double e0 = bb.getEnergy(bike.trunk.getItem(0));
                p.setYRot(0);
                p.setXRot(0);
                bike.positionRider(p);
                BlockPos at = bike.blockPosition();
                // the rider casts the beam (clients draw it): one light block, at the eyes
                for (int t = 0; t < 80; t++) bike.serverTick();   // 4 s, standing still (at 5 s it may tip over with the rider)
                int near = lights(ctx, at.offset(-3, -1, -3), at.offset(3, 4, 12));
                ctx.check("the rider casts the lamp's beam, as with a flashlight", mods.eln.item.electricalitem.LampItem.beamLight(p) == ElectricBike.LAMP_LIGHT,
                    "" + mods.eln.item.electricalitem.LampItem.beamLight(p));
                ctx.check("one light block, no trail of them (Baughn)", near == 1, near + " light blocks");
                double used = e0 - bb.getEnergy(bike.trunk.getItem(0));
                ctx.check("it draws its " + BikePhysics.LAMP_WATTS + " W standing still (4 s)", Math.abs(used - BikePhysics.LAMP_WATTS * 4) < 5, used + " J");
                bb.setEnergy(bike.trunk.getItem(0), 0);
                bike.serverTick();
                ctx.check("flat, it goes out", !bike.lampOn(), "");
                bike.toggleLamp();
                bike.toggleLamp();
                ctx.check("flat, it stays out", !bike.lampOn(), "");
                bb.setEnergy(bike.trunk.getItem(0), bb.getEnergyMax(bike.trunk.getItem(0)));
                bike.serverTick();
                bike.toggleLamp();
                var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, ctx.level().registryAccess());
                bike.saveWithoutId(out);
                ElectricBike copy = ElnRegistry.ELECTRIC_BIKE_ENTITY.get().create(ctx.level(), EntitySpawnReason.LOAD);
                copy.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, ctx.level().registryAccess(), out.buildResult()));
                ctx.check("on, it stays on over a save", bike.lampOn() && copy.lampOn(), bike.lampOn() + " " + copy.lampOn());
            } finally {
                p.stopRiding();
                bike.discard();
            }
        }
    }

    /**
     * The terrain bike (Baughn 2026-10-29): rides up a whole block (a 2-block wall stops it), jumps 2.5, draws 150 W at
     * full speed, keeps its own type and paint defaults over a save, and its recipe is an electric bike rebuilt.
     */
    static final class Terrain implements TestCase {
        public String id() {
            return "bike_terrain";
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
            return 1;
        }

        public void build(TestContext ctx) {
            ctx.level().setBlockAndUpdate(ctx.at(1, 1, 3), Blocks.STONE.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(4, 1, 3), Blocks.STONE.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(4, 2, 3), Blocks.STONE.defaultBlockState());
            // a whole block from a dirt path (Baughn 2026-11-06: it threw him riding over grass and paths), from mud;
            // a block with a slab on it stops it
            for (int z = 0; z < 3; z++) ctx.level().setBlockAndUpdate(ctx.at(2, 0, z), Blocks.DIRT_PATH.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(2, 1, 3), Blocks.STONE.defaultBlockState());
            for (int z = 0; z < 3; z++) ctx.level().setBlockAndUpdate(ctx.at(3, 0, z), Blocks.MUD.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(3, 1, 3), Blocks.STONE.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(6, 1, 3), Blocks.STONE.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(6, 2, 3), Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
        }

        double ride(TestContext ctx, int x) {
            BlockPos s = ctx.at(x, 1, 1);
            ElectricBike b = spawn(ctx, s, 0, mods.eln.bike.BikeType.TERRAIN);
            try {
                for (int t = 0; t < 30; t++) {
                    b.setOnGround(true);
                    b.move(MoverType.SELF, new Vec3(0, 0, 0.2));
                    b.move(MoverType.SELF, new Vec3(0, -0.1, 0));
                }
                return b.getZ() - s.getZ() - 0.5;
            } finally {
                b.discard();
            }
        }

        public void measure(TestContext ctx) {
            var T = mods.eln.bike.BikeType.TERRAIN;
            double one = ride(ctx, 1), two = ride(ctx, 4);
            ctx.check("the terrain bike rides up a whole block", one > 5.9, "went " + one);
            ctx.check("a two-block wall stops it", two < 1.2, "went " + two);
            double path = ride(ctx, 2), mud = ride(ctx, 3), slab = ride(ctx, 6);
            ctx.check("it rides up a whole block from a dirt path", path > 5.9, "went " + path);
            ctx.check("...and from mud", mud > 5.9, "went " + mud);
            ctx.check("a block and a half stops it", slab < 1.2, "went " + slab);
            double peak = BikePhysics.jumpPeak(BikePhysics.jumpVelocity(1, T.jumpVy()));
            ctx.check("its full jump peaks at about 2.5 blocks", peak > 2.3 && peak < 2.7, "" + peak);
            ctx.check("its motor draws 150 W at full speed, the same top speed", Math.abs(BikePhysics.motorWatts(BikePhysics.VMAX_POWERED, T.motorWatts()) - 150) < 1e-6, "");
            ElectricBike b = spawn(ctx, ctx.at(7, 1, 1), 0, T);
            try {
                ctx.check("it is a terrain bike, with its own default colours, and drops its own item", b.bikeType() == T
                    && mods.eln.bike.BikeColors.tint(T, 0, -1) != mods.eln.bike.BikeColors.tint(mods.eln.bike.BikeType.ELECTRIC, 0, -1)
                    && b.asItem().is(ElnRegistry.TERRAIN_BIKE.get()), b.bikeType() + " " + b.asItem());
                var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, ctx.level().registryAccess());
                b.save(out);
                String id = out.buildResult().getStringOr("id", "");
ctx.check("it saves as eln:terrain_bike (what it loads back as)", id.equals("eln:terrain_bike"), id);
            } finally {
                b.discard();
            }
            // the recipe: alloy plates, the 200 V (advanced) motor, rubber, an electric bike, an advanced machine block
            ServerLevel w = ctx.level();
            ItemStack plate = new ItemStack(mods.eln.Eln.itemsByName.get("Alloy Plate")), motor = new ItemStack(mods.eln.Eln.itemsByName.get("Advanced Electrical Motor")),
                rubber = new ItemStack(mods.eln.Eln.itemsByName.get("Rubber")), block = new ItemStack(mods.eln.Eln.itemsByName.get("Advanced Machine Block"));
            var grid = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, List.of(
                plate, motor, plate.copy(),
                rubber, new ItemStack(ElnRegistry.ELECTRIC_BIKE.get()), rubber.copy(),
                ItemStack.EMPTY, block, ItemStack.EMPTY));
            var found = w.recipeAccess().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, grid, w);
            ItemStack made = found.map(h -> h.value().assemble(grid)).orElse(ItemStack.EMPTY);
            ctx.check("an electric bike rebuilt with a 200 V motor, alloy plates, rubber and an advanced machine block is a terrain bike",
                made.is(ElnRegistry.TERRAIN_BIKE.get()), "" + made);
        }
    }

    /** A rider: a plain mock player, as vanilla's GameTestHelper.makeMockPlayer (NeoForge's fake players can't ride). */
    static net.minecraft.world.entity.player.Player rider(TestContext ctx, String name, ElectricBike near) {
        var p = new net.minecraft.world.entity.player.Player(ctx.level(), new com.mojang.authlib.GameProfile(
            java.util.UUID.nameUUIDFromBytes(("eln-bike-" + name).getBytes()), "bike_" + name)) {
            @Override
            public net.minecraft.world.level.GameType gameMode() {
                return net.minecraft.world.level.GameType.SURVIVAL;
            }

            @Override
            public boolean isClientAuthoritative() {
                return false;
            }
        };
        p.snapTo(near.getX() + 1, near.getY(), near.getZ(), 0, 0);
        return p;
    }

    static ItemStack battery(double fraction) {
        ItemStack s = new ItemStack(mods.eln.Eln.itemsByName.get("Portable Battery"));
        var b = BatteryBeltItem.battery(s);
        b.setEnergy(s, b.getEnergyMax(s) * fraction);
        return s;
    }

    static final class Trunk implements TestCase {
        public String id() {
            return "bike_trunk_save_and_break";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 2;
        }

        ElectricBike bike;

        public void build(TestContext ctx) {
            bike = spawn(ctx, ctx.at(1, 1, 1), 0);
        }

        public void measure(TestContext ctx) {
            ServerLevel w = ctx.level();
            ctx.check("the bike stands parked when placed", bike.mode() == ElectricBike.Mode.PARKED, "" + bike.mode());
            ItemStack bat = battery(0.5);
            var menu = new mods.eln.vehicle.VehicleTrunkMenu(1, ctx.player().getInventory());
            ctx.check("the battery slot takes a portable battery, not dirt; the others take anything",
                ElectricBike.acceptsBattery(bat) && !ElectricBike.acceptsBattery(new ItemStack(Items.DIRT))
                    && !menu.slots.get(0).mayPlace(new ItemStack(Items.DIRT)) && menu.slots.get(1).mayPlace(new ItemStack(Items.DIRT)), "");
            bike.trunk.setItem(ElectricBike.BATTERY_SLOT, bat);
            bike.trunk.setItem(2, new ItemStack(Items.DIRT, 7));
            ctx.check("charge reads the battery's", Math.abs(bike.charge() - 0.5f) < 1e-3, "" + bike.charge());
            // over a save
            var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, w.registryAccess());
            bike.saveWithoutId(out);
            ElectricBike copy = ElnRegistry.ELECTRIC_BIKE_ENTITY.get().create(w, EntitySpawnReason.LOAD);
            copy.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, w.registryAccess(), out.buildResult()));
            ctx.check("the trunk survives a save", copy.trunk.getItem(2).getCount() == 7 && ElectricBike.acceptsBattery(copy.trunk.getItem(0))
                && Math.abs(copy.charge() - 0.5f) < 1e-3, copy.trunk.getItem(2) + " " + copy.trunk.getItem(0));
            // broken up: the bike and what was in it on the ground
            bike.hurtServer(w, w.damageSources().generic(), 100);
            AABB box = new AABB(bike.blockPosition()).inflate(3);
            List<ItemEntity> drops = w.getEntitiesOfClass(ItemEntity.class, box);
            boolean item = drops.stream().anyMatch(e -> e.getItem().is(ElnRegistry.ELECTRIC_BIKE.get()));
            boolean dirt = drops.stream().anyMatch(e -> e.getItem().is(Items.DIRT) && e.getItem().getCount() == 7);
            boolean b = drops.stream().anyMatch(e -> ElectricBike.acceptsBattery(e.getItem()));
            ctx.check("broken up, it drops itself and its trunk", bike.isRemoved() && item && dirt && b,
                "removed " + bike.isRemoved() + ", drops " + drops.stream().map(e -> e.getItem().toString()).toList());
            drops.forEach(net.minecraft.world.entity.Entity::discard);
        }
    }

    static final class ParkAndFall implements TestCase {
        public String id() {
            return "bike_kickstand_and_tip_over";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 1;
        }

        ElectricBike bike;

        public void build(TestContext ctx) {
            bike = spawn(ctx, ctx.at(1, 1, 1), 0);
        }

        public void measure(TestContext ctx) {
            var fp = rider(ctx, "a", bike);
            var fp2 = rider(ctx, "b", bike);
            var fp3 = rider(ctx, "c", bike);
            try {
                boolean rode = fp.startRiding(bike);
                ctx.check("a player gets on; the kickstand comes up", rode && bike.mode() == ElectricBike.Mode.RIDDEN, rode + " " + bike.mode());
                fp.stopRiding();
                ctx.check("off again, it stands on its kickstand", bike.mode() == ElectricBike.Mode.PARKED && !bike.isVehicle(), "" + bike.mode());
                fp = fp2;
                fp.startRiding(bike);
                // standing still with a rider: nothing for 5 s, then 10% a second (Baughn)
                int fell = -1;
                for (int t = 0; t < 2000 && fell < 0; t++) {
                    bike.serverTick();
                    if (bike.mode() == ElectricBike.Mode.FALLEN) fell = t + 1;
                }
                ctx.check("stopped with a rider, it goes over, but not in the first 5 s", fell >= ElectricBike.STILL_TICKS, "after " + fell + " ticks");
                ctx.check("and the rider comes off with it", !bike.isVehicle() && fp.getVehicle() == null, "");
                ctx.check("fallen, nobody can get on", !fp3.startRiding(bike), "");
                bike.interact(fp, InteractionHand.MAIN_HAND, bike.position());
                ctx.check("a right-click stands it up again", bike.mode() == ElectricBike.Mode.PARKED, "" + bike.mode());
            } finally {
                fp.stopRiding();
                fp3.stopRiding();
                bike.discard();
            }
        }
    }

    static final class Steps implements TestCase {
        public String id() {
            return "bike_half_steps_ride_full_blocks_stop";
        }

        // (an existing structure size, floor_10x5x10, with the blocks inside it)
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
            return 1;
        }

        public void build(TestContext ctx) {
            ctx.level().setBlockAndUpdate(ctx.at(1, 1, 3), Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(4, 1, 3), Blocks.STONE.defaultBlockState());
            // a slab from a dirt path (15/16 high), from mud (7/8)
            for (int z = 0; z < 3; z++) ctx.level().setBlockAndUpdate(ctx.at(7, 0, z), Blocks.DIRT_PATH.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(7, 1, 3), Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
            for (int z = 0; z < 3; z++) ctx.level().setBlockAndUpdate(ctx.at(8, 0, z), Blocks.MUD.defaultBlockState());
            ctx.level().setBlockAndUpdate(ctx.at(8, 1, 3), Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
        }

        String last = "";

        /** Push a bike from z = 1 south over the block at z = 3 for 6 blocks; return how far it got. */
        double ride(TestContext ctx, int x) {
            BlockPos s = ctx.at(x, 1, 1);
            ElectricBike b = spawn(ctx, s, 0);
            try {
                for (int t = 0; t < 30; t++) {
                    b.setOnGround(true);
                    b.move(MoverType.SELF, new Vec3(0, 0, 0.2));
                    b.move(MoverType.SELF, new Vec3(0, -0.1, 0));
                }
                last = "went " + (b.getZ() - s.getZ() - 0.5);
                return b.getZ() - s.getZ() - 0.5;
            } finally {
                b.discard();
            }
        }

        public void measure(TestContext ctx) {
            double slab = ride(ctx, 1);
            String a = last;
            double stone = ride(ctx, 4);
            String b = last;
            double path = ride(ctx, 7);
            String c = last;
            double mud = ride(ctx, 8);
            ctx.check("a half slab is a step it rides over", slab > 5.9, a);
            ctx.check("a full block stops it", stone < 1.2, b);
            ctx.check("its step height is under a block", BikePhysics.STEP_HEIGHT < 1, "");
            ctx.check("a half slab from a dirt path is a step too", path > 5.9, c);
            ctx.check("...and from mud", mud > 5.9, last);
        }
    }

    static final class Motor implements TestCase {
        public String id() {
            return "bike_motor_draws_on_its_battery";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 1;
        }

        ElectricBike bike;

        public void build(TestContext ctx) {
            bike = spawn(ctx, ctx.at(1, 1, 1), 0);
        }

        public void measure(TestContext ctx) {
            var fp = rider(ctx, "motor", bike);
            try {
                bike.serverTick();
                ctx.check("no battery, no power", !bike.powered(), "");
                ItemStack bat = battery(1);
                var bb = BatteryBeltItem.battery(bat);
                bike.trunk.setItem(ElectricBike.BATTERY_SLOT, bat);
                bike.serverTick();
                ctx.check("a charged battery powers it", bike.powered(), "");
                fp.startRiding(bike);
                double e0 = bb.getEnergy(bike.trunk.getItem(0));
                // 10 s at full speed (the rider's client would move it; here the test does)
                for (int t = 0; t < 200; t++) {
                    bike.setPos(bike.getX(), bike.getY(), bike.getZ() + BikePhysics.VMAX_POWERED);
                    bike.serverTick();
                }
                double used = e0 - bb.getEnergy(bike.trunk.getItem(0));
                ctx.check("10 s at full speed takes ~1 kJ (100 W)", Math.abs(used - 1000) < 60, used + " J");
                bb.setEnergy(bike.trunk.getItem(0), 0);
                bike.serverTick();
                ctx.check("flat, it's pedalling only", !bike.powered(), "");
            } finally {
                fp.stopRiding();
                bike.discard();
            }
        }
    }
}
