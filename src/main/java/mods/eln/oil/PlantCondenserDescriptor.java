package mods.eln.oil;

import mods.eln.Eln;
import mods.eln.misc.Obj3D;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * The Plant Steam Condenser (Baughn 2026-10-29, the shaft redo): a separate block for the shaft turbines, fed by pipe
 * (the 50V/200V turbines keep their add-on condensers). Exhaust steam in on top, its back or its right (an LP turbine's
 * exhaust set straight against it: low-pressure steam is too thin for a long pipe); its vessel sits at
 * the saturation pressure of its water, cooled by its shell's air cooler and thermal cables on its sides. Its
 * condensate pump and air ejector run on a Shaft Motor against its side: no motor, no pump and no vacuum (a cold start:
 * pull the vacuum with the motor, warm the lines, then roll the turbines). Air leaks in while it holds a vacuum, so
 * without the ejector the vacuum is lost and an LP turbine's power sags (no bang). Over FLOOD of water its tubes drown
 * and it cools less; full, water backs up its exhaust pipe into the turbine. Model: mods.eln.cad.models.PlantCondenser.
 */
public class PlantCondenserDescriptor extends TransparentNodeDescriptor {
    public final double volume, nominalHeat;
    /** The condensate pump: sized to the turbine it serves (its rated inlet pressure, the boiler's, and its steam). */
    public final CondensatePump pump;
    /** Air leaking in at full vacuum (kg/s), the ejector's and pump's shaft power (W at full speed; the pump's per its
     *  flow), and the flooded share past which its tubes drown. */
    public static final double AIR_LEAK_KG_PER_S = 2e-6, EJECTOR_W = 150, PUMP_EFFICIENCY = 0.6, FLOOD = 0.5;
    final Obj3D obj;

    public PlantCondenserDescriptor(String name, double volume, double nominalHeat, mods.eln.mechanical.SteamTurbineSpec turbine, String model) {
        super(name, PlantCondenserElement.class, PlantCondenserRender.class);
        this.volume = volume;
        this.nominalHeat = nominalHeat;
        this.pump = CondensatePump.forTurbine(turbine.nominalPa, turbine.nominalKgPerS);
        this.obj = Eln.obj.getObj(model);
    }

    /** The pump's drive, on its motor's side. */
    @Override
    protected java.util.Set<String> sometimesDrawn() {
        return java.util.Set.of("drive_left", "drive_front");
    }

    /** The condenser, and its drive coupling on the side a motor drives it from (1 left, 2 front; mods.eln.cad.models.PlantCondenser). */
    void draw(int motorSide) {
        if (obj == null) return;
        var p = obj.getPart("main");
        if (p != null) p.draw();
        var d = motorSide == 1 ? obj.getPart("drive_left") : motorSide == 2 ? obj.getPart("drive_front") : null;
        if (d != null) d.draw();
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack stack, net.minecraft.world.entity.player.Player player, List list, boolean adv) {
        super.addInformation(stack, player, list, adv);
        list.add(mods.eln.i18n.I18N.tr("Large vacuum condenser for LP turbines (rejects %1$).", mods.eln.api.Meters.watts(nominalHeat)));
        list.add(mods.eln.i18n.I18N.tr("Requires adjacent Shaft Motor. Pump: %1$ rated (%2$ shut-off).",
            mods.eln.sim.fluid.EaUnits.bar(pump.ratedPa), mods.eln.sim.fluid.EaUnits.bar(pump.shutoffPa)));
        mods.eln.client.ItemTooltips.detail(list, mods.eln.i18n.I18N.tr("Thermal cables or cooling water increase heat rejection."));
    }
}
