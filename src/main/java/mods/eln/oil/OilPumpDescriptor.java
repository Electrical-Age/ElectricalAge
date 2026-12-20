package mods.eln.oil;

import mods.eln.Eln;
import mods.eln.misc.Obj3D;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 26.x oil (notes/oil): the pump. Sits on a column of well casing; if the casing's bottom reaches an oil lake it pumps
 * from the lake's record, if it reaches water it pumps water (Baughn: "yes", for the boiler). It runs at its nominal
 * power while its tank has room; the flow is power / energy per mB: lift (m g h at EA's fuel scale, tiny) plus 5% of
 * crude's heat value (the overhead), or a flat 20 J/mB for water. Placeholder model: the compressor's.
 */
public class OilPumpDescriptor extends TransparentNodeDescriptor implements mods.eln.node.transparent.FrontDrawnRender.Drawn {
    /** Real litres per game mB (EaUnits.LITRES_PER_MB, = Eln.fuelHeatValueFactor). */
    public static final double LITRES_PER_MB = mods.eln.sim.fluid.EaUnits.LITRES_PER_MB;
    public static final double CRUDE_KG_PER_L = 0.85, WATER_KG_PER_L = 1.0;
    /** Crude's heat value per mB (38 MJ/L real), and the pumping overhead: 5% of it. */
    public static final double CRUDE_J_PER_MB = 38e6 * LITRES_PER_MB, OVERHEAD = 0.05;
    public static final double WATER_J_PER_MB = 20;
    public static final int TANK_MB = 8000;
    /** Its discharge on an EA pipe: the flange's height on its right face (px), and the head it pumps against (Pa). */
    public static final int DISCHARGE_Y = 6;
    public static final double DISCHARGE_HEAD_PA = 6e5;

    final double nominalU, nominalP, resistorR;
    final ElectricalCableDescriptor cable;
    final Obj3D obj;

    public OilPumpDescriptor(String name, double nominalU, double nominalP, ElectricalCableDescriptor cable, String model) {
        super(name, OilPumpElement.class, mods.eln.node.transparent.FrontDrawnRender.class);
        this.nominalU = nominalU;
        this.nominalP = nominalP;
        this.resistorR = nominalU * nominalU / nominalP;
        this.cable = cable;
        this.obj = Eln.obj.getObj(model);
        voltageLevelColor = ElectricalCableDescriptor.voltageLevelColorOf(cable);
        cableTerminals = mods.eln.cable.CableTerminals.ALL_SIDES;   // mods.eln.cad.models.OilPump terminal plates
    }

    /** Energy (J) to lift one mB by h blocks and push it out. */
    public static double energyPerMb(boolean water, double h) {
        double mass = (water ? WATER_KG_PER_L : CRUDE_KG_PER_L) * LITRES_PER_MB;
        double lift = mass * 9.81 * Math.max(0, h);
        return lift + (water ? WATER_J_PER_MB : OVERHEAD * CRUDE_J_PER_MB);
    }

    @Override
    public boolean mustHaveFloor() {
        return true;
    }

    @Override
    public void draw() {
        if (obj != null) {
            var main = obj.getPart("main");
            if (main != null) main.draw();
        }
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack stack, net.minecraft.world.entity.player.Player player, List list, boolean adv) {
        super.addInformation(stack, player, list, adv);
        list.add(mods.eln.i18n.I18N.tr("Pumps crude oil or water up well casing (~%1$ B/h at %2$).",
            String.format("%.0f", nominalP / energyPerMb(false, 40) * 3.6), mods.eln.api.Meters.watts(nominalP)));
        list.add(mods.eln.i18n.I18N.tr("Place on well casing reaching an oil lake or water."));
    }
}
