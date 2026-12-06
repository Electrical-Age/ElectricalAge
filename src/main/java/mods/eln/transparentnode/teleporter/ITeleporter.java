package mods.eln.transparentnode.teleporter;

import mods.eln.misc.Coordonate;

public interface ITeleporter {
    public Coordonate getTeleportCoordonate();

    public String getName();

    boolean reservate();

    /** Whether it has the voltage to take a trip (a frozen or unfed one reads 0 V). */
    boolean powered();

    void reservateRefresh(boolean doorState, float processRatio);
}
