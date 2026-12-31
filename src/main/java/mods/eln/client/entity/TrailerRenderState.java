package mods.eln.client.entity;

/** The quad bike's trailer for a frame. */
public class TrailerRenderState extends VehicleRenderState {
    float pitch, wheel;
    final float[] legs = new float[4];
    final DeckRenderer.State deck = new DeckRenderer.State();
}
