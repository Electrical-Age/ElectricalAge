package mods.eln.oil;

import mods.eln.client.gui.ElnScreen;
import mods.eln.gui.ElnNodeMenu;
import mods.eln.sim.fluid.EaUnits;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import static mods.eln.i18n.I18N.tr;

/**
 * Florentine Flask (layout gui/florentine_flask.json; Baughn 2026-12-17: a screen with its state): the layers' heights,
 * the float valve, the rates in and out, and its warning.
 */
public class FlorentineFlaskScreen extends ElnScreen {
    final FlorentineFlaskRender render;

    public FlorentineFlaskScreen(ElnNodeMenu menu, Inventory inventory, Component title, Object render) {
        super(menu, inventory, title);
        this.render = (FlorentineFlaskRender) render;
    }

    @Override
    protected void init() {
        super.init();
        text("layers", () -> render.liquidTop > render.waterTop + 0.005
            ? tr("Water to %1$, oil to %2$ of the glass", mods.eln.misc.Utils.plotPercent(render.waterTop), mods.eln.misc.Utils.plotPercent(render.liquidTop))
            : tr("Water to %1$ of the glass", mods.eln.misc.Utils.plotPercent(render.waterTop)));
        text("float", () -> tr("Float valve %1$", FlorentineFlaskElement.floatText(render.floatOpen)));
        text("in", () -> tr("In: %1$/s", EaUnits.grams(render.inRate * 1000)));
        text("out", () -> tr("Oil out: %1$/s   Water out: %2$/s", EaUnits.grams(render.oilRate * 1000), EaUnits.grams(render.waterRate * 1000)));
        text("warning", () -> {
            String w = FlorentineFlaskElement.warningText(render.warning);
            return w == null ? "" : w;
        }, () -> ERROR_TEXT);
    }
}
