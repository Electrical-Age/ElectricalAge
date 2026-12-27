package mods.eln.client.gui;

import mods.eln.gui.layout.Layout;
import mods.eln.robotics.bogie.StationPayload;
import mods.eln.robotics.rail.RailGraph;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import static mods.eln.i18n.I18N.tr;

/** The name of the station on a rail (layout gui/robot_station.json): Enter or Done sends it, empty makes it none. */
public class StationScreen extends Screen {
    private final StationPayload was;
    private Layout.Result layout;
    private EditBox name;
    private int left, top;

    public StationScreen(StationPayload was) {
        super(Component.literal(tr("Station Name")));
        this.was = was;
    }

    @Override
    protected void init() {
        layout = ElnLayouts.named("robot_station");
        left = (width - layout.width()) / 2;
        top = (height - layout.height()) / 2;
        String typed = name == null ? was.name() : name.getValue();   // (a resized window keeps it)
        Layout.Rect f = layout.get("field", "name");
        name = new EditBox(font, left + f.x(), top + f.y(), f.w(), f.h(), title);
        name.setMaxLength(RailGraph.MAX_STATION);
        name.setValue(typed);
        addRenderableWidget(name);
        setInitialFocus(name);
        Button done = button("done", tr("Done"), this::done);
        name.setResponder(s -> done.active = valid());
        done.active = valid();
        button("cancel", tr("Cancel"), this::onClose);
    }

    private Button button(String id, String label, Runnable press) {
        Layout.Rect r = layout.get("button", id);
        return addRenderableWidget(Button.builder(Component.literal(label), b -> press.run()).bounds(left + r.x(), top + r.y(), r.w(), r.h()).build());
    }

    /** Is it a name every program can write (plain ASCII), or none? */
    private boolean valid() {
        String s = name.getValue().strip();
        return s.isEmpty() || RailGraph.validStation(s);
    }

    private void done() {
        if (!valid()) return;
        String s = name.getValue().strip();
        if (!s.equals(was.name())) ClientPacketDistributor.sendToServer(new StationPayload(was.rail(), s));
        onClose();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER) {
            done();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractBackground(g, mouseX, mouseY, a);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.PANEL, left, top, layout.width(), layout.height());
        line(g, "title", title.getString());
        line(g, "hint", valid() ? tr("Leave blank to clear station") : tr("Letters, digits and punctuation only"));
    }

    private void line(GuiGraphicsExtractor g, String id, String text) {
        Layout.Rect r = layout.get("text", id);
        g.text(font, text, left + r.x(), top + r.y(), ElnScreen.LABEL, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
