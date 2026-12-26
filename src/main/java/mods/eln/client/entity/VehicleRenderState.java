package mods.eln.client.entity;

import net.minecraft.client.renderer.entity.state.EntityRenderState;

/** What every ridden vehicle's renderer needs for a frame (VehicleRenderer.extractRenderState). */
public class VehicleRenderState extends EntityRenderState {
    public float yRot, hurtTime, damageTime;
    public int hurtDir;
    /** The paint, per dye group. */
    public int[] colors = new int[mods.eln.vehicle.RiddenVehicle.PAINT_GROUPS];

    /** Copy what every vehicle has into c, a copy that draws one dye group; returns c. */
    <S extends VehicleRenderState> S copyTo(S c) {
        c.yRot = yRot;
        c.hurtTime = hurtTime;
        c.damageTime = damageTime;
        c.hurtDir = hurtDir;
        c.colors = colors;
        c.lightCoords = lightCoords;
        c.outlineColor = outlineColor;
        return c;
    }
}
