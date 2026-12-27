package mods.eln.oil;

import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElementRender;
import mods.eln.node.transparent.TransparentNodeEntity;

import java.io.DataInputStream;
import java.io.IOException;

/** A chimney's foot, and smoke out of the top of its stack (anim.Plume, as the flare's) while gas goes up it. */
public class ChimneyRender extends TransparentNodeElementRender {
    final ChimneyDescriptor desc;
    String venting = "";
    int height = 1;
    final mods.eln.anim.Emitter puffs = new mods.eln.anim.Emitter();

    public ChimneyRender(TransparentNodeEntity entity, TransparentNodeDescriptor d) {
        super(entity, d);
        desc = (ChimneyDescriptor) d;
    }

    @Override
    public void draw() {
        front.glRotateXnRef();
        desc.draw(height == 1);
    }

    @Override
    public void networkUnserialize(DataInputStream stream) {
        super.networkUnserialize(stream);
        try {
            venting = stream.readUTF();
            height = stream.readByte();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void refresh(float deltaT) {
        super.refresh(deltaT);
        // (nothing burns here: steam goes up as steam, flue gas as smoke, anything else unseen, as on every vent)
        var plume = venting.isEmpty() ? mods.eln.anim.Plume.NONE : mods.eln.anim.Plume.vented(venting);
        var level = tileEntity.getLevel();
        int n = puffs.step(deltaT, plume == mods.eln.anim.Plume.NONE ? 0 : 12);
        if (level == null || n == 0) return;
        var p = tileEntity.getBlockPos();
        for (int i = 0; i < n; i++)
            if (desc.capped && height > 1) {   // (out all round, between the mouth and the rain cap)
                double a = level.getRandom().nextDouble() * 2 * Math.PI, c = Math.cos(a), s = Math.sin(a);
                plume.puff(level, p.getX() + 0.5 + 0.4 * c, p.getY() + height - 0.2, p.getZ() + 0.5 + 0.4 * s, 0.02, 0.015 * c, 0.015 * s);
            } else plume.puff(level, p.getX() + 0.5, p.getY() + height + 0.02, p.getZ() + 0.5, 0.18);
    }
}
