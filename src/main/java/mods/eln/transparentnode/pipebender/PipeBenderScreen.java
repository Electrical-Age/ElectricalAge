package mods.eln.transparentnode.pipebender;

import mods.eln.client.gui.EaField;
import mods.eln.client.gui.ElnScreen;
import mods.eln.gui.ElnNodeMenu;
import mods.eln.misc.Utils;
import mods.eln.node.voxel.PipeKitRecipes;
import mods.eln.node.voxel.PipeSpec;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import static mods.eln.i18n.I18N.tr;

/**
 * A pipe bender (layout gui/pipe_bender.json), as the wire drawer's screen: plates in, the kit out; the pipe (size and
 * wall within the machine's limits) and length, what it takes, the plates it has (its slot plus what it already took),
 * its state, and Start (one kit a press) or Stop (keeps the progress).
 */
public class PipeBenderScreen extends ElnScreen {
    final PipeBenderRender render;

    public PipeBenderScreen(ElnNodeMenu menu, Inventory inventory, Component title, Object render) {
        super(menu, inventory, title);
        this.render = (PipeBenderRender) render;
    }

    void set(int sizeIndex, boolean light, int blocks) {
        if (render.running) return;   // (greyed; and a key into the field mustn't scrap the kit either)
        sizeIndex = (int) Utils.limit(sizeIndex, 0, render.desc.maxSizeIndex);
        render.clientSet(sizeIndex, light, (int) Utils.limit(blocks, 1, PipeBenderDescriptor.maxBlocks(spec(sizeIndex, light))));
    }

    PipeSpec spec(int sizeIndex, boolean light) {
        return new PipeSpec(PipeSpec.sizeAt(sizeIndex), render.metal == 1, light);
    }

    <W extends net.minecraft.client.gui.components.AbstractWidget> W locked(W w) {
        return lockedWhile(() -> render.running, w);
    }

    static String metalName(int metal) {
        return metal == 1 ? tr("alloy plates") : tr("iron plates");
    }

    @Override
    protected void init() {
        super.init();
        PipeBenderRender r = render;
        progress("work", () -> r.progress);
        text("sizel", () -> tr("Size"));
        locked(button("sizedn", () -> "<", () -> set(r.sizeIndex - 1, r.light, r.blocks)));
        text("size", () -> PipeSpec.sizeLabel(PipeSpec.sizeAt(r.sizeIndex)));
        locked(button("sizeup", () -> ">", () -> set(r.sizeIndex + 1, r.light, r.blocks),
            tr("Max %1$", PipeSpec.sizeLabel(PipeSpec.sizeAt(r.desc.maxSizeIndex)))));
        text("walll", () -> tr("Wall"));
        locked(button("wall", () -> r.light ? tr("Light") : tr("Standard"), () -> set(r.sizeIndex, !r.light, r.blocks),
            tr("A light wall takes %1$ of the metal, for %1$ of the rating", Utils.plotPercent(PipeSpec.LIGHT_WALL))));
        text("blocksl", () -> tr("Length"));
        locked(field("blocks", () -> String.valueOf(r.blocks), v -> {
            float f = EaField.parse(v);
            if (!Float.isNaN(f)) set(r.sizeIndex, r.light, Math.round(f));
        }, tr("Length of pipe, blocks")));
        text("blocksu", () -> tr("blocks"));
        text("cost", () -> {
            PipeSpec s = spec(r.sizeIndex, r.light);
            return tr("Takes %1$ %2$, %3$", String.format("%.1f", r.blocks * PipeBenderDescriptor.platesPerBlock(s)), metalName(r.metal),
                mods.eln.api.Meters.joules(r.blocks * PipeBenderDescriptor.energyPerBlock(s)));
        });
        text("buffer", () -> {
            var in = menu.getSlot(PipeBenderElement.PLATES).getItem();
            double has = (r.metal == 1 ? r.alloy : r.iron) + (PipeKitRecipes.plateTier(in) == r.metal ? in.getCount() : 0);
            return tr("Has %1$ %2$", String.format("%.1f", Math.floor(has * 10 + 1e-9) / 10), metalName(r.metal));
        });
        text("status", () -> PipeBenderElement.statusText(r.status), () -> switch (r.status) {
            case PipeBenderElement.NO_PLATES, PipeBenderElement.NEEDS_IRON, PipeBenderElement.NEEDS_ALLOY, PipeBenderElement.NO_POWER -> ERROR_TEXT;
            case PipeBenderElement.RUNNING -> OK_TEXT;
            default -> LABEL;
        });
        button("run", () -> r.running ? tr("Stop") : tr("Start"), () -> r.clientRun(!r.running), tr("Changing settings discards progress"));
    }
}
