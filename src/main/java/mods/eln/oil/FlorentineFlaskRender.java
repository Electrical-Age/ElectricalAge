package mods.eln.oil;

import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeEntity;

import java.io.DataInputStream;
import java.io.IOException;

/** The Florentine Flask: its model and glass (SightGlassRender), and what its screen shows, as its element published it. */
public class FlorentineFlaskRender extends SightGlassRender {
    public float inRate, oilRate, waterRate, waterTop, liquidTop, floatOpen;
    public int warning;

    public FlorentineFlaskRender(TransparentNodeEntity entity, TransparentNodeDescriptor d) {
        super(entity, d);
    }

    @Override
    public void networkUnserialize(DataInputStream stream) {
        super.networkUnserialize(stream);
        try {
            inRate = stream.readFloat();
            oilRate = stream.readFloat();
            waterRate = stream.readFloat();
            waterTop = stream.readFloat();
            liquidTop = stream.readFloat();
            floatOpen = stream.readFloat();
            warning = stream.readByte();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
