package mods.eln.oil;

import mods.eln.Eln;
import mods.eln.misc.Obj3D;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * The Chimney (Baughn 2026-11-27, option C): a brick chimney's foot with a flange on its front. Flue gas piped into it
 * goes up the stack and out of the top; liquid never does (a purge valve's float: oil piped in just fills it and
 * stops). Bricks stacked on it make the stack taller: the hotter and taller the column, the harder it pulls (stack
 * draught, ChimneyElement.draughtPa), so the flue before it runs below the air's pressure.
 */
public class ChimneyDescriptor extends TransparentNodeDescriptor {
    final Obj3D obj;

    public ChimneyDescriptor(String name, String model) {
        super(name, ChimneyElement.class, ChimneyRender.class);
        obj = Eln.obj.getObj(model);
    }

    /** It may stand on a device or a pipe end (a furnace's flue under its floor). */
    @Override
    public boolean isFloor(net.minecraft.world.level.block.Block below) {
        return super.isFloor(below) || onDeviceOrPipe(below);
    }

    void draw() {
        if (obj != null) for (var p : obj.parts()) p.draw();
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack stack, net.minecraft.world.entity.player.Player player, List list, boolean adv) {
        super.addInformation(stack, player, list, adv);
        list.add(mods.eln.i18n.I18N.tr("Vents piped flue gas up its stack; never liquid."));
        list.add(mods.eln.i18n.I18N.tr("Stack bricks on it: a taller, hotter stack draws harder."));
    }
}
