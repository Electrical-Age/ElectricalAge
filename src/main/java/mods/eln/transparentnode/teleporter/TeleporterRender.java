package mods.eln.transparentnode.teleporter;



import mods.eln.registry.ElnDeviceRegistry;
import mods.eln.compat.WorldCompat;
import mods.eln.Eln;
import mods.eln.misc.*;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElementRender;
import mods.eln.node.transparent.TransparentNodeEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import mods.eln.gl.GL11;

import java.io.DataInputStream;
import java.io.IOException;

public class TeleporterRender extends TransparentNodeElementRender {

    TeleporterDescriptor d;
    Coordonate c;

    public TeleporterRender(TransparentNodeEntity tileEntity,
                            TransparentNodeDescriptor descriptor) {
        super(tileEntity, descriptor);
        this.d = (TeleporterDescriptor) descriptor;
        doorInterpolator.setMaxSpeed(0.3f);
        c = new Coordonate(tileEntity);
    }

    public static final float doorAlphaOpen = -90;
    boolean doorState;

    PhysicalInterpolator doorInterpolator = new PhysicalInterpolator(0.2f, 8.0f, 5f, 0.0f);
    RcInterpolator processRatioInterpolator = new RcInterpolator(1);
    RcInterpolator blueInterpolator = new RcInterpolator(0.5f);

    boolean[] ledState = new boolean[10];

    float counter = 0, ledCounter;
    boolean blink = false;
    float gyroAlpha = 0;

    @Override
    public void draw() {
        Coordonate lightCoordonate = new Coordonate(this.d.lightCoordonate);
        lightCoordonate.applyTransformation(front, c);

        boolean lightEnable = WorldCompat.getBlock(tileEntity.getLevel(), lightCoordonate.x, lightCoordonate.y, lightCoordonate.z) == ElnDeviceRegistry.lightBlock;


        front.glRotateXnRef();
        GL11.glTranslatef(-1, 0, 0);

        GL11.glColor3f(1f, 1f, 1f);

        if (!lightEnable) {
            d.door_in.draw(doorInterpolator.get() * doorAlphaOpen, 0, 0, 1);
            d.indoor_open.draw();
        }

        d.main.draw();
        d.ext_control.draw();
        d.ext_power.draw();
        UtilsClient.disableCulling();
        d.door_out.draw(doorInterpolator.get() * doorAlphaOpen, 0, 0, 1);
        UtilsClient.enableCulling();

        //	d.outlampline0.draw();
        GL11.glColor3f(1f, 1f, 1f);
        if (doorState == true) {
            UtilsClient.disableCulling();
            d.gyro.draw(doorInterpolator.get() * doorAlphaOpen, 0, 0, 1, gyroAlpha, -0.11746f, 0.04275f, 0);
            UtilsClient.enableCulling();
        }

        UtilsClient.disableLight();
        GL11.glColor3f(1f, 0.5f, 0f);
        if (doorState == false) {
            UtilsClient.disableCulling();
            d.gyro.draw(doorInterpolator.get() * doorAlphaOpen, 0, 0, 1, gyroAlpha, -0.11746f, 0.04275f, 0);
            UtilsClient.enableCulling();
            GL11.glColor4f(1f, 0.5f, 0f, 0.4f);
            UtilsClient.enableBlend();
            d.gyro_alpha.draw(doorInterpolator.get() * doorAlphaOpen, 0, 0, 1, gyroAlpha, -0.11746f, 0.04275f, 0);
            UtilsClient.disableBlend();
        }

        GL11.glColor3f(1f, 1f, 1f);

        if (lightEnable) {
            d.door_in.draw(doorInterpolator.get() * doorAlphaOpen, 0, 0, 1);
            d.indoor_open.draw();
        }
        if (voltage > 0.6f) {

            GL11.glColor3f(1f, 0f, 0f);
            d.leds[0].draw();
            d.leds[1].draw();

            GL11.glColor3f(0f, 1f, 0f);


            for (int idx = 2; idx < 10; idx++) {
                if (ledCounter == 0 && Math.random() < 0.3) {
                    ledState[idx] = !ledState[idx];
                }
                if (ledState[idx])
                    d.leds[idx].draw();
            }

            GL11.glColor4f(1f, 0.5f, 0.0f, 1f);


            if ((voltage > 0.875f && voltage < 1.2f) || blink)
                d.scr0_electrictity.draw();

            d.scr1_cables.draw();
            d.scr2_transporter.draw();

            if (!tileEntity.getLevel().getEntitiesOfClass(Entity.class, d.getBB(c, front)).isEmpty())
                d.scr3_userin.draw();

            if (doorState)
                d.scr5_dooropen.draw();
            else
                d.src4_doorclosed.draw();
        }

        if (processRatioInterpolator.get() > 0.005) {
            UtilsClient.enableBlend();
            GL11.glColor4f(1f, 1f, 1f, blueInterpolator.get());

            d.indoor_closed.draw();
            d.door_in_charge.draw(doorInterpolator.get() * doorAlphaOpen, 0, 0, 1);
            //GL11.glColor4f(0f, 0.5f, 1f,blueInterpolator.get());
            //d.outlampline0_alpha.draw();
            d.whiteblur.draw(doorInterpolator.get() * doorAlphaOpen, 0, 0, 1);
            GL11.glColor4f(1f, 1f, 1f, 1f);

            UtilsClient.disableBlend();
        }

        UtilsClient.enableLight();


        //	GL11.glColor4f(1f, 1f, 1f,1f);

	
		
		
		/*
        door_in_charge = obj.getPart("door_in_charge");
		door_in = obj.getPart("door_in");
		indoor_closed = obj.getPart("indoor_closed");
		indoor_open = obj.getPart("indoor_open");
		*/

    }


    @Override
    public void refresh(float deltaT) {

        doorInterpolator.step(deltaT);
        processRatioInterpolator.step(deltaT);
        blueInterpolator.setTarget(processRatioInterpolator.get() > 0.1 && (!doorState) ? 1f : 0f);
        blueInterpolator.step(deltaT);

        counter += deltaT;
        if (counter > 0.4) {
            counter = 0;
            blink = !blink;
        }
        ledCounter += deltaT;
        if (ledCounter > 0.1) {
            ledCounter = 0;
        }
        gyroAlpha += 360 * deltaT * (1.0f - doorInterpolator.get());
        if (gyroAlpha >= 360) gyroAlpha -= 360;
    }

    float voltage;
    String name;
    /** The destination, this booth's floor, the load's energy before distance, and the other teleporters, nearest first (sent while the screen is open). */
    Target target = Target.NONE;
    int floorX, floorY, floorZ;
    float loadEnergy;
    java.util.List<Listed> listed = java.util.List.of();
    /** Counts list packets (the screen scrolls to its choice when one comes). */
    int listVersion;
    /** The last trip event (TeleporterElement.event*), 0 for none, and when it came (ms). */
    byte lastEvent;
    long lastEventAt;

    /** A teleporter in the list: its floor and name. */
    record Listed(int x, int y, int z, String name) {
        double distanceFrom(int fx, int fy, int fz) {
            return TeleporterElement.distance(fx, fy, fz, x, y, z);
        }
    }
    float chargePower, chargePowerLast, energyHit, energyTarget;
    boolean chargePowerNew;
    byte state;
    float processRatio;

    @Override
    public void networkUnserialize(DataInputStream stream) {

        super.networkUnserialize(stream);

        try {
            name = stream.readUTF();
            target = Target.of(stream.readByte(), stream.readInt(), stream.readInt(), stream.readInt());
            floorX = stream.readInt();
            floorY = stream.readInt();
            floorZ = stream.readInt();
            loadEnergy = stream.readFloat();
            chargePower = stream.readFloat();
            state = stream.readByte();
            byte b = stream.readByte();

            doorState = (b & 1) != 0;

            processRatio = stream.readFloat();
            voltage = (float) (stream.readFloat() / d.cable.electricalNominalVoltage);
            energyHit = stream.readFloat();
            energyTarget = stream.readFloat();

        } catch (IOException e) {

            e.printStackTrace();
        }

        if (chargePower != chargePowerLast) {
            chargePowerNew = true;
        }
        chargePowerLast = chargePower;

        if (doorState)
            doorInterpolator.setTarget(1f);
        else
            doorInterpolator.setTarget(0f);
		/*
		if(energyTarget == 0){
			chargeRatio = 0;
		}
		else{
			chargeRatio = Math.min(1.0f,energyHit / energyTarget);
		}*/
        processRatioInterpolator.setTarget(processRatio);


    }


    @Override
    public void serverPacketUnserialize(DataInputStream stream) {

        super.serverPacketUnserialize(stream);
        try {
            byte id = stream.readByte();
            if (id == TeleporterElement.LIST_ID) {
                int n = stream.readUnsignedShort();
                var list = new java.util.ArrayList<Listed>(n);
                for (int k = 0; k < n; k++) list.add(new Listed(stream.readInt(), stream.readInt(), stream.readInt(), stream.readUTF()));
                listed = list;
                listVersion++;
            } else {
                lastEvent = id;
                lastEventAt = System.currentTimeMillis();
            }
        } catch (IOException e) {

            e.printStackTrace();
        }
    }

    @Override
    public boolean cameraDrawOptimisation() {

        return false;
    }
}
