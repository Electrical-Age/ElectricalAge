package mods.eln.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * A scrolling pick list in an inset (the teleporter's destinations, Baughn 2026-12-06: like Waystones): one line a row,
 * its text on the left and a note right-aligned, the chosen row marked; a click chooses a row, the wheel scrolls.
 * ReferencePane scrolls the same way (a themed handbook page, not a pick list).
 */
public class EaList extends AbstractWidget {
    public static final int ROW = 11;
    static final int CHOSEN = 0xFF4A5A9A, HOVER = 0xFF2E3448, NOTE = 0xFFB0B0B0, BAR = EaGauge.RIM;

    /** A row: its text, and a note drawn at the right (may be empty). */
    public record Row(String text, String note) {
    }

    final Supplier<List<Row>> rows;
    final IntSupplier chosen;
    final IntConsumer choose;
    int scroll;

    public EaList(int x, int y, int w, int h, Supplier<List<Row>> rows, IntSupplier chosen, IntConsumer choose) {
        super(x, y, w, h, Component.empty());
        this.rows = rows;
        this.chosen = chosen;
        this.choose = choose;
    }

    int visible() {
        return Math.max(1, (height - 2) / ROW);
    }

    int clampScroll(int n) {
        return Math.max(0, Math.min(scroll, n - visible()));
    }

    int rowAt(double my) {
        int k = (int) Math.floor((my - getY() - 1) / ROW);
        return k < 0 || k >= visible() ? -1 : k + scroll;
    }

    /** Scrolls so that row k shows (a screen opening on its chosen row). */
    public void reveal(int k) {
        if (k < 0) return;
        if (k < scroll) scroll = k;
        else if (k >= scroll + visible()) scroll = k - visible() + 1;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        var font = Minecraft.getInstance().font;
        List<Row> list = rows.get();
        scroll = clampScroll(list.size());
        g.blitSprite(RenderPipelines.GUI_TEXTURED, ElnScreen.INSET, getX(), getY(), width, height);
        boolean bar = list.size() > visible();
        int right = getX() + width - 1 - (bar ? 4 : 0);
        int hover = isMouseOver(mouseX, mouseY) ? rowAt(mouseY) : -1;
        g.enableScissor(getX() + 1, getY() + 1, getX() + width - 1, getY() + height - 1);
        for (int k = scroll; k < Math.min(list.size(), scroll + visible()); k++) {
            int y = getY() + 1 + (k - scroll) * ROW;
            if (k == chosen.getAsInt()) g.fill(getX() + 1, y, right, y + ROW, CHOSEN);
            else if (k == hover) g.fill(getX() + 1, y, right, y + ROW, HOVER);
            Row r = list.get(k);
            int noteW = r.note().isEmpty() ? 0 : font.width(r.note()) + 6;
            String text = font.plainSubstrByWidth(r.text(), Math.max(0, right - getX() - 4 - noteW));
            g.text(font, text, getX() + 3, y + 2, 0xFFFFFFFF, false);
            if (noteW > 0) g.text(font, r.note(), right - 2 - font.width(r.note()), y + 2, NOTE, false);
        }
        g.disableScissor();
        if (bar) {
            int track = height - 2, n = list.size();
            int thumb = Math.max(6, track * visible() / n);
            int top = getY() + 1 + (track - thumb) * scroll / Math.max(1, n - visible());
            g.fill(right, top, right + 3, top + thumb, BAR);
        }
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        int k = rowAt(event.y());
        if (k >= 0 && k < rows.get().size()) choose.accept(k);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        if (!isMouseOver(x, y)) return false;
        scroll = clampScroll(rows.get().size()) - (int) Math.signum(sy);
        scroll = clampScroll(rows.get().size());
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
