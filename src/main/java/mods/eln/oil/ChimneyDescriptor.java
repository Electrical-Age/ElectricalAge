package mods.eln.oil;

import mods.eln.Eln;
import mods.eln.misc.Obj3D;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.List;
import java.util.function.Supplier;

/**
 * A Chimney, brick or steel (Baughn 2026-11-27, option C; two looks of one device, 2026-12-27): a stack's foot with a flange
 * on its front. Flue gas piped into it goes up the stack and out of the top; liquid never does (a purge valve's float: oil
 * piped in just fills it and stops). Sections of its own kind stacked on it make the stack taller: the hotter and taller
 * the column, the harder it pulls (stack draught, ChimneyElement.draughtPa), so the flue before it runs below the air's
 * pressure.
 */
public class ChimneyDescriptor extends TransparentNodeDescriptor {
    final Obj3D obj;
    /** The block its stack is built of. */
    final Supplier<? extends Block> section;
    /** Its top section has a rain cap: the smoke comes out round it, under the cap. */
    final boolean capped;

    public ChimneyDescriptor(String name, String model, Supplier<? extends Block> section, boolean capped) {
        super(name, ChimneyElement.class, ChimneyRender.class);
        obj = Eln.obj.getObj(model);
        this.section = section;
        this.capped = capped;
    }

    /** It may stand on a device or a pipe end (a furnace's flue under its floor). */
    @Override
    public boolean isFloor(Block below) {
        return super.isFloor(below) || onDeviceOrPipe(below);
    }

    /** Its own short mouth, while no section stands on it. */
    @Override
    protected java.util.Set<String> sometimesDrawn() {
        return java.util.Set.of("mouth");
    }

    /** The foot, its top open (alone) or carrying the stack on. */
    void draw(boolean alone) {
        if (obj == null) return;
        obj.getPart("main").draw();
        obj.getPart(alone ? "mouth" : "shaft").draw();
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack stack, net.minecraft.world.entity.player.Player player, List list, boolean adv) {
        super.addInformation(stack, player, list, adv);
        list.add(mods.eln.i18n.I18N.tr("Vents piped flue gas up its stack; never liquid."));
        list.add(mods.eln.i18n.I18N.tr("Stack its own sections on it: a taller, hotter stack draws harder."));
    }
}
