package mods.eln.client.entity;

import net.minecraft.world.item.ItemStack;

/** What the quad bike's renderer needs for a frame (QuadBikeRenderer.extractRenderState). */
public class QuadBikeRenderState extends VehicleRenderState {
    /** The wheels' turn (radians) and the steering (degrees, right positive). */
    public float wheel, steer;
    /** The modules by place (VehicleModule.Place), and whether the headlights and the floodlight are lit. */
    public ItemStack[] modules = new ItemStack[0];
    public boolean lamp, flood;
    /** Which modules are working, by place (VehicleModule.tick). */
    public boolean[] working = new boolean[0];
    /** Which modules another mod's renderer draws (QuadBikeRenderer.register). */
    boolean[] drawnByOthers = new boolean[0];
    /** What this copy draws (QuadBikeRenderer): a dye group, UNPAINTED or LIT. */
    static final int UNPAINTED = -1, LIT = -2;
    public int group = UNPAINTED;

    /** A copy for drawing one group. */
    QuadBikeRenderState forGroup(int g) {
        QuadBikeRenderState c = copyTo(new QuadBikeRenderState());
        c.wheel = wheel;
        c.steer = steer;
        c.modules = modules;
        c.working = working;
        c.drawnByOthers = drawnByOthers;
        c.lamp = lamp;
        c.flood = flood;
        c.group = g;
        return c;
    }

    /** Does the model show EA's module at this place? */
    boolean shows(mods.eln.quadbike.VehicleModule.Place place) {
        return place.ordinal() < modules.length && !modules[place.ordinal()].isEmpty() && !drawnByOthers[place.ordinal()];
    }
}
