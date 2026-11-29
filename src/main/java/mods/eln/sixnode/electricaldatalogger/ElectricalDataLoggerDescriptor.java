package mods.eln.sixnode.electricaldatalogger;


import mods.eln.gl.GL11;


import mods.eln.Eln;
import mods.eln.misc.*;
import mods.eln.misc.Obj3D.Obj3DPart;
import mods.eln.node.six.SixNodeDescriptor;
import mods.eln.wiki.Data;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.List;

import static mods.eln.i18n.I18N.tr;

public class ElectricalDataLoggerDescriptor extends SixNodeDescriptor {

    Obj3D obj;
    Obj3DPart main, led, reflection;
    /** The tilted terminal's terminal strip, drawn on whichever edge its inputs are (shift-C turns them). */
    Obj3DPart terminals;
    float sx, sy, sz;
    float tx, ty, tz;
    float rx, ry, rz, ra;
    /** A second turn, applied after the first (0: none): the tilted terminal's leaning screen. */
    float rx2, ry2, rz2, ra2;
    /** The screen's size in the graph's units: hung from a ceiling, the graph turns half round within it. */
    float flipW, flipH;
    float mx, my;

    float cr, cg, cb;

    float reflc;

    public boolean onFloor;
    /** Inputs (board #45): 1, or 3 for the three-channel logger (its inputs on its back edge; three pins in a voxel block). */
    public int channels = 1;
    /** Placed on a ceiling (hanging) or a wall too (the tilted terminal): its screen leans down toward a player below. */
    public boolean ceiling;
    public String textColor;

    public ElectricalDataLoggerDescriptor(String name, boolean onFloor, String objName, float cr, float cg, float cb, String textColor) {
        super(name, ElectricalDataLoggerElement.class, null);
        this.cb = cb;
        this.cr = cr;
        this.cg = cg;
        this.onFloor = onFloor;
        this.textColor = textColor;
        obj = Eln.obj.getObj(objName);
        if (obj != null) {
            main = obj.getPart("main");
            reflection = obj.getPart("reflection");
            if (main != null) {
                sx = main.getFloat("sx");
                sy = main.getFloat("sy");
                sz = main.getFloat("sz");
                tx = main.getFloat("tx");
                ty = main.getFloat("ty");
                tz = main.getFloat("tz");
                rx = main.getFloat("rx");
                ry = main.getFloat("ry");
                rz = main.getFloat("rz");
                ra = main.getFloat("ra");
                ra2 = main.getFloat("ra2");
                flipW = main.getFloat("flipW");
                flipH = main.getFloat("flipH");
                rx2 = main.getFloat("rx2");
                ry2 = main.getFloat("ry2");
                rz2 = main.getFloat("rz2");
                mx = main.getFloat("mx");
                my = main.getFloat("my");
                reflc = main.getFloat("reflc");
                led = obj.getPart("led");
                terminals = obj.getPart("terminals");
            }
        }

        if (onFloor) {
            setPlaceDirection(Direction.YN);
        }

        voltageLevelColor = VoltageLevelColor.SignalVoltage;
    }
    void draw(DataLogs log, Direction side, LRDU front, int objPosMX, int objPosMZ) {
        draw(log, side, front, front.inverse(), objPosMX, objPosMZ, null);
    }

    /**
     * The model, its terminals on the inputs' edge (pinEdge; the strip is modelled on the back, front.inverse()), and the
     * graph: graph, a texture (LogTexture) in the world, else the 1.12 lines (item, prints).
     */
    void draw(DataLogs log, Direction side, LRDU front, LRDU pinEdge, int objPosMX, int objPosMZ, net.minecraft.resources.ResourceLocation graph) {
        boolean turned = onFloor || side.isY();
        if (terminals != null) {
            // drawn as if the logger faced away from its inputs' edge: the strip lands on that edge
            GL11.glPushMatrix();
            if (turned) pinEdge.inverse().glRotateOnX();
            if (!onFloor && side.isNotY()) GL11.glRotatef(90, 1, 0, 0);
            terminals.draw();
            GL11.glPopMatrix();
        }
        if (turned) front.glRotateOnX();
        if (!onFloor && side.isNotY()) GL11.glRotatef(90, 1, 0, 0);
        //GL11.glDisable(GL11.GL_TEXTURE_2D);
        if (main != null) main.draw();
        //GL11.glEnable(GL11.GL_TEXTURE_2D);

        //Glass (reflections)
        if (reflection != null) {
            UtilsClient.enableBlend();
            obj.bindTexture("Reflection.png");
            float rotYaw = UtilsClient.clientPlayerYaw() / 360.f;
            float rotPitch = UtilsClient.clientPlayerPitch() / 180.f;
            float pos = (((float) UtilsClient.clientPlayerX()) - ((float) (objPosMX * 2)) + ((float) UtilsClient.clientPlayerZ()) - ((float) (objPosMZ * 2))) / 24.f;
            GL11.glColor4f(1, 1, 1, reflc);
            reflection.draw(rotYaw + pos, rotPitch * 0.857f);
            UtilsClient.disableBlend();
        }

        //Plot
        if (log != null) {
            UtilsClient.disableLight();
            // GL11.glPushMatrix();
            UtilsClient.ledOnOffColor(true);
            if (led != null) led.draw();

            UtilsClient.glDefaultColor();

            GL11.glTranslatef(tx, ty, tz);
            GL11.glRotatef(ra, rx, ry, rz);
            if (ra2 != 0) GL11.glRotatef(ra2, rx2, ry2, rz2);
            GL11.glScalef(sx, sy, sz);
            if (side == Direction.YP && flipW > 0) {
                GL11.glTranslatef(flipW, flipH, 0);
                GL11.glRotatef(180, 0, 0, 1);
            }
            GL11.glColor4f(cr, cg, cb, 1);
            log.draw(mx, my, textColor, log.channelCount() > 1 ? DataLogs.INK : null, graph);

            UtilsClient.glDefaultColor();

            UtilsClient.enableLight();
        }
    }
    @Override
    public void setParent(Item item, int damage) {
        super.setParent(item, damage);
        Data.addSignal(newItemStack());
    }

    @Override
    public boolean hasVolume() {
        return onFloor;
    }

    // 26.x port: handleRenderType() removed (client rendering; redone in P3)

    // 26.x port: shouldUseRenderHelper() removed (client rendering; redone in P3)

    // 26.x port: shouldUseRenderHelperEln() removed (client rendering; redone in P3)

    @Override
    public boolean hasItemDraw() {
        return true;
    }

    @Override
    public void drawItem(boolean entity) {
        if (main != null) main.draw();

    }

    @Override
    public void addInformation(ItemStack itemStack, Player entityPlayer, List list, boolean par4) {
        super.addInformation(itemStack, entityPlayer, list, par4);
        Collections.addAll(list, tr("Measures the voltage of an\nelectrical signal and plots\nthe data in real time.").split("\n"));
        if (channels > 1) list.add(tr("%1$ inputs on its back: A, B and C.", channels));
        list.add(tr("It can store up to 256 points."));
    }

    @Override
    public LRDU getFrontFromPlace(Direction side, Player player) {
        // on a wall, its front (where the screen looks) down: it leans out and down toward a player below
        if (ceiling && side.isNotY()) return side.getLRDUGoingTo(Direction.YN);
        LRDU front = super.getFrontFromPlace(side, player);
        if (onFloor) {
            return front.inverse();
        } else {
            return front;
        }
    }
}
