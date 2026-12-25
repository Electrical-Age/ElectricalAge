package mods.eln.transparentnode.capacitorbank;

import mods.eln.Eln;
import mods.eln.misc.Obj3D;
import mods.eln.misc.Utils;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.List;

import static mods.eln.i18n.I18N.tr;

/**
 * The capacitor bank (Baughn 2026-10-28): six capacitor cans in two layers of three, one large capacitor inside, for
 * peak loads like the electrical anvil's welding bursts. Sized so one bank carries one 20 kJ burst from 400 V (HVU) down to
 * the anvil's 360 V: C >= 20 kJ / (0.5 (400^2 - 360^2)) = 1.32 F; it has 1.44 F (4 x 1.12-era 0.36 F at 800 V, the same
 * energy at the same share of its voltage). Rated 500 V: it pops above 1.3 times
 * that, as the Power Capacitor does. It leaks (an RC time constant of half an hour), so it's no bulk store: lead-acid
 * batteries stay the way to keep energy (Baughn). Polar: + on the left of the front, - on the right (the model's
 * coloured plates). Model: mods.eln.cad.models.CapacitorBank.
 */
public class CapacitorBankDescriptor extends TransparentNodeDescriptor implements mods.eln.node.transparent.FrontDrawnRender.Drawn {
    /** Its capacitance (F), rating (V) and leakage time constant R C (s); config [capacitorBank]. */
    public static double farads = 1.44, ratedVolts = 500, leakTauS = 1800;
    final Obj3D obj;

    public CapacitorBankDescriptor(String name, String model) {
        super(name, CapacitorBankElement.class, mods.eln.node.transparent.FrontDrawnRender.class);
        obj = Eln.obj.getObj(model);
        voltageLevelColor = ElectricalCableDescriptor.voltageLevelColorOf(mods.eln.registry.ElnDeviceRegistry.highVoltageCableDescriptor);
        cableTerminals = mods.eln.cable.CableTerminals.FLANKS;
    }

    /** None: banks may be wired in series, as batteries are (Baughn 1586131598766772367): the Toolbag offers every power cable. */
    @Override
    public mods.eln.misc.VoltageLevelColor voltageLevel() {
        return mods.eln.misc.VoltageLevelColor.None;
    }

    /** Energy it holds at this voltage (J). */
    public static double energyAt(double u) {
        return 0.5 * farads * u * u;
    }

    @Override
    public void draw() {
        if (obj == null) return;
        var m = obj.getPart("main");
        if (m != null) m.draw();
    }

    @Override
    public boolean hasItemDraw() {
        return true;
    }

    @Override
    public void drawItem(boolean entity) {
        draw();
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack itemStack, Player entityPlayer, List list, boolean par4) {
        super.addInformation(itemStack, entityPlayer, list, par4);
        list.add(tr("High-power burst storage: %1$ F, rated %2$ V (%3$ at 400 V).",
            String.format("%.2f", farads), String.format("%.0f", ratedVolts), Utils.plotEnergy(energyAt(mods.eln.Eln.HVU)).trim()));
        mods.eln.client.ItemTooltips.detail(list,
            tr("High inrush when empty; leaks most of its charge within an hour."));
    }
}
