package mods.eln.oil;

import mods.eln.Eln;
import mods.eln.misc.Obj3D;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * The Steam Injection Wellhead (todo #138; Baughn 2026-10-30, after Argon's a3: enhanced recovery): sits on a second
 * column of well casing down to an oil lake and pushes steam from an EA pipe on its top down into it, against the
 * casing's head of crude, with the water and air in its line. What it puts into a lake pays for crude by its heat
 * (OilRecovery), which raises the lake's seepage. Model mods.eln.cad.models.SteamInjection: no electrical terminals (it has no
 * electrical connection), the steam inlet flange at the centre of its top face.
 */
public class SteamInjectionDescriptor extends TransparentNodeDescriptor implements mods.eln.node.transparent.FrontDrawnRender.Drawn {
    final Obj3D obj;

    public SteamInjectionDescriptor(String name, String model) {
        super(name, SteamInjectionElement.class, mods.eln.node.transparent.FrontDrawnRender.class);
        this.obj = Eln.obj.getObj(model);
    }

    @Override
    public boolean mustHaveFloor() {
        return true;
    }

    @Override
    public void draw() {
        var main = obj == null ? null : obj.getPart("main");
        if (main != null) main.draw();
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack stack, net.minecraft.world.entity.player.Player player, List list, boolean adv) {
        super.addInformation(stack, player, list, adv);
        list.add("Injects steam down well casing to boost depleted oil lakes.");
        mods.eln.client.ItemTooltips.detail(list,
            String.format("%.2f kg steam per bucket of crude; requires ~0.08 bar per block of depth. Condensed water passes through too, helping only by its heat.", OilRecovery.steamKgPerBucket));
    }
}
