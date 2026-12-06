package mods.eln.transparentnode.pipebender;

import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElementRender;
import mods.eln.node.transparent.TransparentNodeEntity;

import java.io.DataInputStream;
import java.io.IOException;

/** A pipe bender (PipeBenderDescriptor): the model, its rolls turning while it bends, and what the element publishes for
 *  its screen. */
public class PipeBenderRender extends TransparentNodeElementRender {
    final PipeBenderDescriptor desc;
    public int sizeIndex, blocks, metal;
    public boolean light, running;
    public byte status;
    public float progress, iron, alloy, watts;

    public PipeBenderRender(TransparentNodeEntity entity, TransparentNodeDescriptor d) {
        super(entity, d);
        desc = (PipeBenderDescriptor) d;
    }

    /** The lower rolls and the upper one move the pipe at one speed, the upper (its groove 1.1 px against their 1.5)
     *  faster and the other way; they spin up and run down over a third of a second, as the wire drawer's spool. */
    final mods.eln.anim.Spin lower = new mods.eln.anim.Spin(150, 1 / 3.0), upper = new mods.eln.anim.Spin(-150 * 1.5 / 1.1, 1 / 3.0);

    @Override
    public void refresh(float deltaT) {
        super.refresh(deltaT);
        float target = status == PipeBenderElement.RUNNING ? 1f : 0f;
        lower.speed(target).step(deltaT);
        upper.speed(target).step(deltaT);
    }

    @Override
    public void draw() {
        front.glRotateXnRef();
        desc.draw(lower.deg(), upper.deg());
    }

    /** Sends the pipe and length (the element clamps them to its limits). */
    public void clientSet(int sizeIndex, boolean light, int blocks) {
        this.sizeIndex = sizeIndex;
        this.light = light;
        this.blocks = blocks;
        clientSendString(PipeBenderElement.SET, sizeIndex + "," + light + "," + blocks);
    }

    public void clientRun(boolean run) {
        running = run;
        clientSendBoolean(PipeBenderElement.RUN, run);
    }

    @Override
    public void networkUnserialize(DataInputStream stream) {
        super.networkUnserialize(stream);
        try {
            sizeIndex = stream.readByte();
            light = stream.readBoolean();
            blocks = stream.readShort();
            metal = stream.readByte();
            running = stream.readBoolean();
            status = stream.readByte();
            progress = stream.readFloat();
            iron = stream.readFloat();
            alloy = stream.readFloat();
            watts = stream.readFloat();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
