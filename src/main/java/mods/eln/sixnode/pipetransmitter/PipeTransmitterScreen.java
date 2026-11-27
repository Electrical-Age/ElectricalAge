package mods.eln.sixnode.pipetransmitter;

import mods.eln.client.gui.EaField;
import mods.eln.client.gui.EaSlider;
import mods.eln.client.gui.ElnScreen;
import mods.eln.gui.ElnNodeMenu;
import mods.eln.node.voxel.PipeSensorPart;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import static mods.eln.i18n.I18N.tr;

/**
 * A pipe sensor's screen (layout gui/pipe_sensor.json; Baughn 2026-11-27): what it reads, and its full scale (the reading
 * that gives 5 V out) on a slider.
 */
public class PipeTransmitterScreen extends ElnScreen {
    final PipeTransmitterRender render;
    EaSlider scale;

    public PipeTransmitterScreen(ElnNodeMenu menu, Inventory inventory, Component title, Object render) {
        super(menu, inventory, title);
        this.render = (PipeTransmitterRender) render;
    }

    @Override
    protected void init() {
        super.init();
        int sensing = render.descriptor.sensing;
        text("reading", () -> render.connected
            ? tr("Reading: %1$", PipeTransmitterElement.readingText(sensing, render.reading))
            : tr("Reading: %1$", PipeTransmitterElement.noPipe()));
        double[] r = PipeSensorPart.scaleRange(sensing);
        scale = slider("scale", r[0], r[1], r[2], render.scale,
            v -> Component.literal(tr("Full scale: %1$", PipeTransmitterElement.scaleText(sensing, v))),
            v -> render.clientSetFloat(PipeTransmitterElement.setScaleId, (float) v));
        // typed, for an exact full scale (as the MPPT's charge voltage)
        field("scaleField", () -> num(render.scale), s -> {
            float f = EaField.parse(s);
            if (!Float.isNaN(f)) render.clientSetFloat(PipeTransmitterElement.setScaleId, f);
        }, tr("Full scale (%1$)", PipeSensorPart.unit(sensing)));
    }

    @Override
    protected void update() {
        if (render.scaleNew) {
            scale.setFromDevice(render.scale);
            render.scaleNew = false;
        }
    }
}
