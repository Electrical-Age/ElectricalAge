package mods.eln.bed;

import net.minecraft.server.level.ServerPlayer;

/** For the mixins. */
public final class PlotWatch {
    private PlotWatch() {
    }

    public static boolean shows(ServerPlayer p, int cx, int cz) {
        return TrailerBed.shows(p, cx, cz);
    }
}
