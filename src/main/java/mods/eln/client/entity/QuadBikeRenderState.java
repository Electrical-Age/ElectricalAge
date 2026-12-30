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
    /** The lead to the Vehicle Power Post: from the bike's side to the post's gland, from the bike's place and unturned; null without one. */
    public net.minecraft.world.phys.@org.jspecify.annotations.Nullable Vec3 leadFrom, leadTo;
    /** Which modules another mod's renderer draws (QuadBikeRenderer.register). */
    boolean[] drawnByOthers = new boolean[0];

    /** Does the model show EA's module at this place? */
    boolean shows(mods.eln.quadbike.VehicleModule.Place place) {
        return place.ordinal() < modules.length && !modules[place.ordinal()].isEmpty() && !drawnByOthers[place.ordinal()];
    }
}
