package mods.eln.client.entity;

import mods.eln.bike.ElectricBike;

/** What the bike's renderer needs for a frame (BikeRenderer.extractRenderState). */
public class BikeRenderState extends VehicleRenderState {
    public float wheel, crank, stand;
    /** Into a turn, degrees, right positive. */
    public float lean;
    public ElectricBike.Mode mode = ElectricBike.Mode.PARKED;
    /** Which group this copy draws (BikeRenderer draws one copy per group). */
    public BikeModel.Group group = BikeModel.Group.BASE;
    public mods.eln.bike.BikeType type = mods.eln.bike.BikeType.ELECTRIC;
    public boolean lamp;

    /** A copy for drawing one group. */
    BikeRenderState forGroup(BikeModel.Group g) {
        BikeRenderState c = copyTo(new BikeRenderState());
        c.wheel = wheel;
        c.crank = crank;
        c.stand = stand;
        c.mode = mode;
        c.group = g;
        c.type = type;
        c.lamp = lamp;
        return c;
    }
}
