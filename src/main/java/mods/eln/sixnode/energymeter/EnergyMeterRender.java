package mods.eln.sixnode.energymeter;

import mods.eln.misc.UtilsClient;

import mods.eln.cable.CableRenderDescriptor;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.six.SixNodeDescriptor;
import mods.eln.node.six.SixNodeElementInventory;
import mods.eln.node.six.SixNodeElementRender;
import mods.eln.node.six.SixNodeEntity;
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor;
import mods.eln.sixnode.energymeter.EnergyMeterElement.Mod;
import net.minecraft.world.entity.player.Player;
import mods.eln.gl.GL11;

import java.io.DataInputStream;
import java.io.IOException;

public class EnergyMeterRender extends SixNodeElementRender {

    EnergyMeterDescriptor descriptor;

    double timerCouter, energyStack;
    boolean switchState;
    String password;
    Mod mod;

    int energyUnit, timeUnit;

    CableRenderDescriptor cableRender;

    double power;
    double error;
    /** How far the server's time is ahead of the shown one, worked off over about a second. */
    double timeError;
    double serverPowerIdTimer = EnergyMeterElement.SlowProcess.publishTimeoutReset * 34;

    public EnergyMeterRender(SixNodeEntity tileEntity, Direction side, SixNodeDescriptor descriptor) {
        super(tileEntity, side, descriptor);
        this.descriptor = (EnergyMeterDescriptor) descriptor;

		/*for (int idx = 0; idx < energyRc.length; idx++) {
            energyRc[idx] = new RcInterpolator(0.2f);
		}*/
    }

    //RcInterpolator[] energyRc = new RcInterpolator[7];

    @Override
    public void draw() {
        super.draw();

        GL11.glPushMatrix();

        float[] pinDistances = descriptor.pinDistance;
        if (side.isY()) {
            pinDistances = front.rotate4PinDistances(pinDistances);
            front.left().glRotateOnX();
        }

        descriptor.draw(energyStack / Math.pow(10, energyUnit * 3 - 1), timerCouter / (timeUnit == 0 ? 360 : 8640),
            energyUnit, timeUnit,
            UtilsClient.distanceFromClientPlayer(tileEntity) < 20);

        GL11.glPopMatrix();

        GL11.glColor3f(0.9f, 0f, 0f);
        drawPowerPinWhite(front, pinDistances);
        GL11.glColor3f(0f, 0f, 0.9f);
        drawPowerPinWhite(front.inverse(), pinDistances);
        GL11.glColor3f(1f, 1f, 1f);
    }

    @Override
    public void refresh(float deltaT) {
        double errorComp = error * 1 * deltaT;
        energyStack += power * deltaT + errorComp;
        error -= errorComp;

		/*double stack = energyStack;
		for (int idx = 0; idx < energyRc.length; idx++) {

			energyRc[idx].setTarget((float) ((stack) % 10));
			energyRc[idx].step(deltaT);
			stack /= 10.0;
		}*/

        double timeComp = Math.max(timeError * Math.min(deltaT, 1), -deltaT * 72); // (at most standing still)
        timerCouter += deltaT * 72 + timeComp;
        timeError -= timeComp;
        serverPowerIdTimer += deltaT;
    }

    @Override
    public CableRenderDescriptor getCableRender(LRDU lrdu) {
        return mods.eln.registry.ElnDeviceRegistry.lowVoltageCableDescriptor.render; // built-in cable
    }

    /** The server's time: the client counts on by its own clock, which a slow server falls behind. Far off (a reset, a meter
     *  just come near) it is shown at once. */
    private void serverTime(double time) {
        timeError = time - timerCouter;
        if (Math.abs(timeError) <= 72 * 5) return;
        timerCouter = time;
        timeError = 0;
    }

    @Override
    public void publishUnserialize(DataInputStream stream) {
        super.publishUnserialize(stream);

        try {
            switchState = stream.readBoolean();
            password = stream.readUTF();
            mod = Mod.valueOf(stream.readUTF());
            serverTime(stream.readDouble());
            // energyStack = stream.readDouble();

            energyUnit = stream.readByte();
            timeUnit = stream.readByte();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void serverPacketUnserialize(DataInputStream stream) throws IOException {
        super.serverPacketUnserialize(stream);

        switch (stream.readByte()) {
            case EnergyMeterElement.serverPowerId:
                if (serverPowerIdTimer > EnergyMeterElement.SlowProcess.publishTimeoutReset * 3) {
                    energyStack = stream.readDouble();
                    error = 0;
                } else {
                    error = stream.readDouble() - energyStack;
                }
                power = stream.readDouble();
                serverTime(stream.readDouble());
                serverPowerIdTimer = 0;
                break;
            default:
                break;
        }
    }
}
