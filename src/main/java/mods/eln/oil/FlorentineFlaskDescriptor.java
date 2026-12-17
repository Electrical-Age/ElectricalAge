package mods.eln.oil;

import mods.eln.Eln;
import mods.eln.misc.Obj3D;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * The Florentine Flask (FlorentineFlaskElement): a glass decanter in a steel-framed glass shell, one block. Its model
 * (mods.eln.cad.models.FlorentineFlask) shows the body's liquid layers live inside its glass (SightGlass, part level).
 */
public class FlorentineFlaskDescriptor extends TransparentNodeDescriptor implements SightGlassRender.Glazed {
    final Obj3D obj;

    public FlorentineFlaskDescriptor(String name, String model) {
        super(name, FlorentineFlaskElement.class, FlorentineFlaskRender.class);
        obj = Eln.obj.getObj(model);
    }

    /**
     * The see-through parts, their alpha and whether both sides draw: the flask's glass (denser, so it reads as a flask;
     * open surfaces, so its far wall must show) and the shell's panes (closed slabs: their back faces would double them).
     */
    static final String[] GLASS = {"flask", "panes"};
    static final float[] GLASS_ALPHA = {0.45f, 0.18f};
    static final boolean[] GLASS_TWO_SIDED = {true, false};

    /** Its steel, then its glass see-through (Baughn 2026-12-17: the flask in a translucent shell, its liquid inside). */
    @Override
    public void draw() {
        if (obj == null) return;
        var p = obj.getPart("main");
        if (p != null) p.draw();
        mods.eln.misc.UtilsClient.enableBlend();
        for (int i = 0; i < GLASS.length; i++) {
            var g = obj.getPart(GLASS[i]);
            if (g == null) continue;
            if (GLASS_TWO_SIDED[i]) mods.eln.misc.UtilsClient.disableCulling();
            mods.eln.gl.GL11.glColor4f(0.85f, 0.95f, 1, GLASS_ALPHA[i]);
            g.draw();
            if (GLASS_TWO_SIDED[i]) mods.eln.misc.UtilsClient.enableCulling();
        }
        mods.eln.gl.GL11.glColor4f(1, 1, 1, 1);
        mods.eln.misc.UtilsClient.disableBlend();
    }

    /** Its layers inside the glass, to the body's real levels. */
    @Override
    public void drawLevel(SightGlass glass) {
        glass.draw(obj);
    }

    /** It may stand on a pipe or another EA device, as the Condenser Coil. */
    @Override
    public boolean isFloor(net.minecraft.world.level.block.Block below) {
        return super.isFloor(below) || onDeviceOrPipe(below);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack stack, net.minecraft.world.entity.player.Player player, List list, boolean adv) {
        super.addInformation(stack, player, list, adv);
        list.add(mods.eln.i18n.I18N.tr("Separates oil from water: oil overflows high, water leaves low."));
        mods.eln.client.ItemTooltips.detail(list,
            mods.eln.i18n.I18N.tr("Condensate in on top; oil out on your right as you place it, water out on your left."),
            mods.eln.i18n.I18N.tr("A float drains the water and keeps the oil above it. For oils lighter than water."));
    }
}
