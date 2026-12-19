package mods.eln.transparentnode.electricalmachine;

import mods.eln.api.Meters;
import mods.eln.cable.CableRenderDescriptor;
import mods.eln.misc.*;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.ThermalLoadInitializer;
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor;
import mods.eln.sound.SoundCommand;
import mods.eln.wiki.Data;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

import static mods.eln.i18n.I18N.tr;

public class ElectricalMachineDescriptor extends TransparentNodeDescriptor {
    public RecipesList recipe = new RecipesList();

    final double nominalU;
    final double nominalP;
    private final ThermalLoadInitializer thermal;
    final ElectricalCableDescriptor cable;
    public final int outStackCount;

    private final double resistorR;

    final double boosterEfficiency = 1.0 / 1.1;
    final double boosterSpeedUp = 1.25 / boosterEfficiency;

    SoundCommand endSound;
    String runningSound;

    private Object defaultHandle = null;

    ElectricalMachineDescriptor(String name, double nominalU, double nominalP, double maximalU,
                                ThermalLoadInitializer thermal, ElectricalCableDescriptor cable,
                                RecipesList recipe) {
        super(name, ElectricalMachineElement.class, null);
        outStackCount = 4;
        this.nominalP = nominalP;
        this.nominalU = nominalU;
        this.cable = cable;
        this.thermal = thermal;
        resistorR = nominalU * nominalU / nominalP;
        this.recipe = recipe;

        voltageLevelColor = ElectricalCableDescriptor.voltageLevelColorOf(cable);
    }

    /** Whether its element publishes a basin's fill after the machine's own data (ElectricalMachineRender.basin). */
    boolean publishesBasin() {
        return false;
    }

    public ElectricalMachineDescriptor setRunningSound(String runningSound) {
        this.runningSound = runningSound;
        return this;
    }

    public ElectricalMachineDescriptor setEndSound(SoundCommand endSound) {
        this.endSound = endSound;
        return this;
    }

    public float volumeForRunningSound(float processState, float powerFactor) {
        if (powerFactor >= 0.3)
            return 0.3f * powerFactor;
        else
            return 0f;
    }

    @Override
    public void setParent(Item item, int damage) {
        super.setParent(item, damage);
        recipe.addMachine(newItemStack(1));
        Data.addMachine(newItemStack(1));
    }

    @Override
    public void addInformation(ItemStack itemStack, Player entityPlayer, List list, boolean par4) {
        super.addInformation(itemStack, entityPlayer, list, par4);
        list.add(tr("Nominal power: %1$", Meters.watts(nominalP)));
    }

    public void applyTo(ThermalLoad load) {
        thermal.applyTo(load);
    }

    Object newDrawHandle() {
        return null;
    }

    void draw(ElectricalMachineRender render, Object handleO, ItemEntity inEntity, ItemEntity outEntity,
              float powerFactor, float processState) {
    }

    void refresh(float deltaT, ElectricalMachineRender render, Object handleO, ItemEntity inEntity,
                 ItemEntity outEntity, float powerFactor, float processState) {
    }
    public boolean powerLrdu(Direction side, Direction front) {
        return true;
    }

    /** Status LEDs (Baughn 2026-11-07, the restyled machines): parts ledpower (lit with voltage on) and ledrun (lit while
     *  it works), drawn full-bright when lit and dimmed when not; a model without them draws none. */
    mods.eln.misc.Obj3D.Obj3DPart ledPower, ledRun;
    /** The on/off lever (MachineSwitch), or null. */
    public mods.eln.misc.Obj3D.Obj3DPart toggle;

    protected void initLeds(mods.eln.misc.Obj3D obj) {
        if (obj == null) return;
        ledPower = obj.getPart("ledpower");
        ledRun = obj.getPart("ledrun");
        toggle = obj.getPart("toggle");
    }

    void drawLeds(float uFactor, float powerFactor, float lever) {
        mods.eln.anim.Led.draw(ledPower, uFactor > 0.5f);
        mods.eln.anim.Led.draw(ledRun, powerFactor > 0.05f);
        mods.eln.node.transparent.MachineSwitch.drawToggle(toggle, lever);
    }

    public boolean drawCable() {
        return false;
    }

    CableRenderDescriptor getPowerCableRender() {
        return null;
    }

    // 26.x port: shouldUseRenderHelper() removed (client rendering; redone in P3)

    // 26.x port: handleRenderType() removed (client rendering; redone in P3)

    @Override
    public boolean hasItemDraw() {
        return true;
    }

    @Override
    public void drawItem(boolean entity) {
        drawLeds(0f, 0f, 1f);   // (the LEDs dark, the lever up; first, as in the render)
        draw(null, getDefaultHandle(), null, null, 0f, 0f);

    }

    private Object getDefaultHandle() {
        if (defaultHandle == null)
            defaultHandle = newDrawHandle();
        return defaultHandle;
    }
    // 26.x port: top() removed (client rendering; redone in P3)
    // 26.x port: bottom() removed (client rendering; redone in P3)
}
