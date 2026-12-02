package mods.eln.sixnode.diode;

import mods.eln.gl.GL11;

import mods.eln.misc.IFunction;
import mods.eln.misc.Obj3D;
import mods.eln.misc.Obj3D.Obj3DPart;
import mods.eln.misc.VoltageLevelColor;
import mods.eln.node.six.SixNodeDescriptor;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.ThermalLoadInitializer;
import mods.eln.sim.mna.component.ResistorSwitch;
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor;
import mods.eln.wiki.Data;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.List;

import static mods.eln.i18n.I18N.tr;

public class DiodeDescriptor extends SixNodeDescriptor {

    private Obj3DPart base;
    private Obj3DPart diodeCables;
    private Obj3DPart diodeCore;

    double stdI, stdU;
    ElectricalCableDescriptor cable;
    String descriptor;
    IFunction IfU;

    ThermalLoadInitializer thermal;

    public DiodeDescriptor(String name,
                           IFunction IfU,
                           double Imax,
                           double stdU, double stdI,
                           ThermalLoadInitializer thermal,
                           ElectricalCableDescriptor cable, Obj3D obj) {
        super(name, DiodeElement.class, null);

        this.IfU = IfU;

        //double Umax = 0;
        //while(IfU.getValue(Umax) < Imax) Umax += 0.01;
        //double Pmax = Umax * IfU.getValue(Umax);
        this.cable = cable;
        this.thermal = thermal;
        thermal.setMaximalPower(stdU * stdI * 1.2);
        this.stdI = stdI;
        this.stdU = stdU;

        base = obj.getPart("Base");
        diodeCables = obj.getPart("DiodeCables");
        diodeCore = obj.getPart("DiodeCore");

        if (cable.signalWire) {
            voltageLevelColor = VoltageLevelColor.SignalVoltage;
        } else {
            voltageLevelColor = VoltageLevelColor.Neutral;
        }
    }

    @Override
    public void setParent(Item item, int damage) {
        super.setParent(item, damage);
        Data.addEnergy(newItemStack());
    }

    // 26.x port: shouldUseRenderHelper() removed (client rendering; redone in P3)

    // 26.x port: handleRenderType() removed (client rendering; redone in P3)

    // 26.x port: shouldUseRenderHelperEln() removed (client rendering; redone in P3)

    @Override
    public boolean hasItemDraw() {
        return true;
    }

    @Override
    public void drawItem(boolean entity) {
        GL11.glTranslatef(0.0f, 0.0f, -0.2f);
        GL11.glScalef(1.25f, 1.25f, 1.25f);
        GL11.glRotatef(-90.f, 0.f, 1.f, 0.f);
        draw();

    }

    /*	public void applyTo(DiodeProcess diode) {
            diode.IfU = IfU;
        }
        */
    public void applyTo(ThermalLoad load) {
        thermal.applyTo(load);
    }

    public void applyTo(ElectricalLoad load) {
        cable.applyTo(load);
    }

    public void applyTo(ResistorSwitch resistorSwitch) {
        resistorSwitch.setR(stdU / stdI);
    }

    @Override
    public void addInformation(ItemStack itemStack, Player entityPlayer, List list, boolean par4) {
        super.addInformation(itemStack, entityPlayer, list, par4);
        list.add(tr("Allows current in one direction only (anode → cathode)."));
    }

    /**
     * Its base's height scale: the model's base steps down to 1 px at its ends, the height of an LV or signal cable
     * under it, and z-fought with the cable there (Baughn 2026-12-02); a hair taller (1 px -> 1.05 px) clears it.
     */
    static final float BASE_LIFT = 1.05f;

    void draw() {
        drawBase(1f);
        if (diodeCables != null) diodeCables.draw();
        if (diodeCore != null) diodeCore.draw();
    }

    /** Small: placed anywhere on a face of a voxel block, in line on a cable, its leads shortened (Baughn, batch 3). */
    @Override
    public boolean placeAnywhere() {
        return true;
    }

    @Override
    public void drawPlaced(mods.eln.misc.Direction side, mods.eln.misc.LRDU front) {
        mods.eln.misc.LRDU turn = modelTurn(side, front);
        if (turn != null) turn.glRotateOnX();
        drawShort();
    }

    @Override
    protected float[] bodyBounds() {
        return inlineBounds(2, new Obj3DPart[]{diodeCore}, base, diodeCore);
    }

    /** Its base, a hair taller (BASE_LIFT), stretched to k along its leads. */
    void drawBase(float k) {
        if (base == null) return;
        mods.eln.gl.GL11.glPushMatrix();
        mods.eln.gl.GL11.glScalef(BASE_LIFT, 1f, k);
        base.draw();
        mods.eln.gl.GL11.glPopMatrix();
    }

    /** Off centre: the core, its base and leads shortened to its pins. */
    void drawShort() {
        drawBase(SHORT_LEADS);
        drawStretched(2, SHORT_LEADS, diodeCables);
        if (diodeCore != null) diodeCore.draw();
    }
}
