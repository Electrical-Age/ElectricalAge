package mods.eln.compat.trainmod;

import mods.eln.Eln;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.ja4.trainmod.api.RailcarType;

import java.util.List;

/**
 * The Iron and Alloy Pressure Tank Cars (Baughn 2026-12-07, Discord 1579545981798719539; F2 1579185120760434723): jrddunbr's
 * trainmod railcars, each carrying one EA vessel of 32 B rated as the Iron or Alloy Tank (PressureTankCar). Registered
 * through trainmod's public railcar API (RailcarType), only when trainmod is loaded (Eln's constructor): this package
 * is the only one that names trainmod's classes, and nothing outside it loads them.
 */
public final class PressureTankCars {
    private PressureTankCars() {
    }

    /**
     * The car's size (blocks): a flatcar's width, and 3.0 long (Baughn's lab, 12-07: coupled cars' centres are the sum
     * of their half-lengths apart, so a whole number puts a train's cars over Tank Loading Stations spaced as far apart).
     */
    static final float WIDTH = 0.9f, HEIGHT = 1.5f, LENGTH = 3.0f;
    /** The body players target (car-local: x across, y up from the rail, z forward), clear of the couplers at the ends. */
    static final AABB BODY = new AABB(-0.45, 0.25, -1.25, 0.45, 1.35, 1.25);
    /** The handbrake wheel's box: at the rear end, beside the tank's end. */
    static final AABB HANDBRAKE = new AABB(0.12, 0.52, -1.42, 0.46, 0.86, -1.28);

    static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities(Eln.MODID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Eln.MODID);

    public static final RailcarType.Registration IRON = car("iron_pressure_tank_car", false);
    public static final RailcarType.Registration ALLOY = car("alloy_pressure_tank_car", true);

    /** EA's creative tab (ElnRegistry.TABS "eln"), which lists ElnRegistry's items by itself. */
    private static final ResourceKey<CreativeModeTab> TAB = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
        Identifier.fromNamespaceAndPath(Eln.MODID, "eln"));

    private static RailcarType.Registration car(String name, boolean alloy) {
        return RailcarType.register(ENTITIES, ITEMS, name, new RailcarType.Definition(
            Identifier.fromNamespaceAndPath(Eln.MODID, name + "_body"), WIDTH, HEIGHT, LENGTH, List.of(BODY), HANDBRAKE),
            car -> new PressureTankCar(car, alloy));
    }

    /** From Eln's constructor, only when trainmod is loaded. */
    public static void register(IEventBus modBus) {
        ENTITIES.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, e -> {
            if (e.getTabKey().equals(TAB)) {
                e.accept(IRON.item().get());
                e.accept(ALLOY.item().get());
            }
        });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent.class,
            PressureTankCars::tooltip);
    }

    /** trainmod's key for a railcar's state on its item's custom data (TrainVehicle.RAILCAR_STATE; not in its API). */
    static final String ITEM_STATE = "TrainmodRailcar";

    /** The contents a car item carries (a broken car's: trainmod's state on the item, PressureTankCar.TANK), or null. */
    public static mods.eln.oil.TankContents contents(net.minecraft.world.item.ItemStack s) {
        var data = s.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        return data.copyTag().getCompoundOrEmpty(ITEM_STATE).read(PressureTankCar.TANK, mods.eln.oil.TankContents.CODEC).orElse(null);
    }

    /** A car item carrying contents shows them as a filled tank's item does (TankContents.lines: contents, pressure). */
    static void tooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent e) {
        var s = e.getItemStack();
        if (!s.is(IRON.item().get()) && !s.is(ALLOY.item().get())) return;
        var c = contents(s);
        if (c == null) return;
        for (String line : c.lines())
            e.getToolTip().add(net.minecraft.network.chat.Component.literal(line).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    /** The registration of a tier. */
    public static RailcarType.Registration of(boolean alloy) {
        return alloy ? ALLOY : IRON;
    }

    /** e's behaviour if it is a live pressure tank car (either side), else null. */
    public static PressureTankCar car(Entity e) {
        return IRON.behavior(e, PressureTankCar.class).or(() -> ALLOY.behavior(e, PressureTankCar.class)).orElse(null);
    }

    /** A pressure tank car's Jade lines (PressureTankCar.waila), or null if e isn't one (Jade's entity provider). */
    public static java.util.Map<String, String> waila(Entity e) {
        PressureTankCar c = car(e);
        return c == null || e.level().isClientSide() ? null : c.waila();
    }

    /** trainmod's railcar entity class (all railcars share it), for Jade's per-class providers; null if not found. */
    public static Class<? extends Entity> carClass() {
        try {
            return Class.forName("org.ja4.trainmod.TrainVehicle").asSubclass(Entity.class);
        } catch (ClassNotFoundException | ClassCastException e) {
            return null;
        }
    }
}
