package mods.eln.client.entity;

import net.minecraft.client.renderer.entity.state.EntityRenderState;

/** What the quadcopter's renderer needs for a frame (QuadRenderer.extractRenderState). */
public class QuadRenderState extends EntityRenderState {
    /** Heading, rotor turn (radians), the frame's rise (0 down, 1 up), its tilt (degrees, QuadPhysics' signs). */
    public float yRot, rotor, rise, pitch, roll, hurtTime, damageTime;
    /** The swing's angles (radians: seat back of the bar, seat left of it; QuadSwing). */
    public float swingBack, swingLeft;
    public int hurtDir;
    /** The paint (per dye group); and which group this copy draws (-1 unpainted; QuadRenderer draws one copy per group). */
    public int[] colors = new int[mods.eln.vehicle.RiddenVehicle.PAINT_GROUPS];
    public int group = -1;

    /** A copy for drawing one group. */
    QuadRenderState forGroup(int g) {
        QuadRenderState c = new QuadRenderState();
        c.yRot = yRot;
        c.rotor = rotor;
        c.rise = rise;
        c.pitch = pitch;
        c.roll = roll;
        c.swingBack = swingBack;
        c.swingLeft = swingLeft;
        c.hurtTime = hurtTime;
        c.damageTime = damageTime;
        c.hurtDir = hurtDir;
        c.colors = colors;
        c.group = g;
        c.lightCoords = lightCoords;
        c.outlineColor = outlineColor;
        return c;
    }
}
