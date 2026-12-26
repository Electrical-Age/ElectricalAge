package mods.eln.client.entity;

/** What the quadcopter's renderer needs for a frame (QuadRenderer.extractRenderState). */
public class QuadRenderState extends VehicleRenderState {
    /** Rotor turn (radians), the frame's rise (0 down, 1 up), its tilt (degrees, QuadPhysics' signs). */
    public float rotor, rise, pitch, roll;
    /** The swing's angles (radians: seat back of the bar, seat left of it; QuadSwing). */
    public float swingBack, swingLeft;
    /** Which dye group this copy draws (-1 unpainted; QuadRenderer draws one copy per group). */
    public int group = -1;

    /** A copy for drawing one group. */
    QuadRenderState forGroup(int g) {
        QuadRenderState c = copyTo(new QuadRenderState());
        c.rotor = rotor;
        c.rise = rise;
        c.pitch = pitch;
        c.roll = roll;
        c.swingBack = swingBack;
        c.swingLeft = swingLeft;
        c.group = g;
        return c;
    }
}
