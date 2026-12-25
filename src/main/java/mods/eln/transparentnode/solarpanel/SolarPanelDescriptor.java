package mods.eln.transparentnode.solarpanel;

import mods.eln.api.Meters;
import mods.eln.sim.PvCurve;
import mods.eln.gl.GL11;

import mods.eln.cable.CableRenderDescriptor;
import mods.eln.ghost.GhostGroup;
import mods.eln.misc.*;
import mods.eln.misc.Obj3D.Obj3DPart;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.sim.ElectricalLoad;
import mods.eln.wiki.Data;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.Level;

import java.util.List;

import static mods.eln.i18n.I18N.tr;

public class SolarPanelDescriptor extends TransparentNodeDescriptor {

    final Coordonate groundCoordinate;
    boolean basicModel;
    private Obj3D obj;
    private Obj3DPart main;
    private Obj3DPart panel;

    public SolarPanelDescriptor(
        String name,
        Obj3D obj, CableRenderDescriptor cableRender,
        GhostGroup ghostGroup, int solarOffsetX, int solarOffsetY, int solarOffsetZ,
        Coordonate groundCoordinate, double electricalUmax, double electricalPmax,
        double electricalDropFactor,
        double alphaMin, double alphaMax

    ) {
        super(name, SolarPanelElement.class, null);
        this.groundCoordinate = groundCoordinate;
        this.ghostGroup = ghostGroup;

        electricalRs = electricalUmax * electricalUmax * electricalDropFactor
            / electricalPmax / 2.0;
        this.electricalPmax = electricalPmax;
        this.solarOffsetX = solarOffsetX;
        this.solarOffsetY = solarOffsetY;
        this.solarOffsetZ = solarOffsetZ;
        this.alphaMax = alphaMax;
        this.alphaMin = alphaMin;
        basicModel = true;
        this.electricalUmax = electricalUmax;

        this.obj = obj;
        if (obj != null) {
            main = obj.getPart("main");
            panel = obj.getPart("panel");
        }

        this.cableRender = cableRender;

        canRotate = alphaMax != alphaMin;

        voltageLevelColor = VoltageLevelColor.fromVoltage(electricalUmax);
    }


    /** None: panels are wired in series, so its own voltage doesn't say which cable is wanted (Baughn 2026-12-25). */
    @Override
    public VoltageLevelColor voltageLevel() {
        return VoltageLevelColor.None;
    }

    public void setParent(net.minecraft.world.item.Item item, int damage) {
        super.setParent(item, damage);
        Data.addEnergy(newItemStack());
    }

    CableRenderDescriptor cableRender;
    double electricalUmax;
    double electricalPmax;

    int solarOffsetX, solarOffsetY, solarOffsetZ;
    double alphaMin, alphaMax;
    //double efficiency;
    double electricalRs;

    public boolean canRotate;

    /** Panel efficiency: the share of absorbed sunlight that comes out as electricity at the rating. */
    static final double EFFICIENCY = 0.18;
    /** Panel over air (K) at full sun, delivering its rating (NOCT-like), and the thermal time constant (s). */
    static final double RISE_AT_FULL_SUN = 25, THERMAL_TAU = 60;

    /** The panel's diode curve: its open-circuit voltage at 10 C is Umax, its best power on a hot noon Pmax. */
    public PvCurve newCurve() {
        return new PvCurve(electricalUmax, electricalPmax);
    }

    /** Sunlight the panel absorbs at full light (W). */
    public double absorbedAtFullSun() {
        return electricalPmax / EFFICIENCY;
    }

    /** Still-air thermal resistance to the air (K/W): RISE_AT_FULL_SUN while delivering the rating. */
    public double panelRp() {
        return RISE_AT_FULL_SUN / (absorbedAtFullSun() - electricalPmax);
    }

    public void applyTo(ElectricalLoad load) {
        load.setRs(electricalRs);
    }


    public double alphaTrunk(double alpha) {
        if (alpha > alphaMax) return alphaMax;
        if (alpha < alphaMin) return alphaMin;
        return alpha;
    }

    @Override
    public Direction getFrontFromPlace(Direction side, LivingEntity entityLiving) {
        if (canRotate && groundCoordinate != null) {
            // That is, if this isn't a 1x1 panel.
            return Direction.ZN;
        } else {
            return super.getFrontFromPlace(side, entityLiving);
        }
    }

    void draw(float alpha, Direction front) {
        front.glRotateZnRef();
        GL11.glTranslatef(0, 0, main.getFloat("offZ"));
        if (main != null) main.draw();
        if (panel != null) {
            front.glRotateZnRefInv();
            panel.draw(alpha, 0f, 0f, 1f);
        }
    }

    // 26.x port: shouldUseRenderHelper() removed (client rendering; redone in P3)

    // 26.x port: handleRenderType() removed (client rendering; redone in P3)

    @Override
    public boolean hasItemDraw() {
        return true;
    }

    @Override
    public void drawItem(boolean entity) {
        draw((float) alphaMin, Direction.XN);

    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack itemStack, Player entityPlayer, List list, boolean par4) {
        super.addInformation(itemStack, entityPlayer, list, par4);

        PvCurve c = newCurve();
        double[] best = c.maxPowerPoint();   // (a new curve is at a hot noon, full sun)
        list.add(tr("Generates electricity from sunlight (peak: %1$ at %2$).", Meters.watts(best[1]), Meters.volts(best[0])));
        String voc = tr("Open circuit: %1$ (%2$), %3$ (%4$).",
            Meters.volts(c.at(1, 20).voc()), Meters.celsius(20),
            Meters.volts(c.at(1, -20).voc()), Meters.celsius(-20));
        if (canRotate) {
            mods.eln.client.ItemTooltips.detail(list, voc, tr("Accepts a Solar Tracker upgrade."));
        } else {
            mods.eln.client.ItemTooltips.detail(list, voc);
        }
    }

    /**
     * Not from its model: it draws turned by glRotateZnRef, offset and tilted to the sun, unlike the other machines, so the
     * computed hitbox floated over it (AdventurAgent 1567695106474119288). Its boxes below are its shape.
     */
    @Override
    public mods.eln.node.transparent.ModelHitbox modelHitbox() {
        return null;
    }

    @Override
    public void addCollisionBoxesToList(AABB par5AxisAlignedBB, List list, Level world, int x, int y, int z) {
        if (canRotate) {
            super.addCollisionBoxesToList(par5AxisAlignedBB, list, world, x, y, z);
            return;
        }
        // a fixed panel: as flat as its drawn frame, 3/16 (it was half a block, from 1.7.10's maxY -= 0.5)
        AABB bb = new AABB(x, y, z, x + 1, y + 3 / 16.0, z + 1);
        if (par5AxisAlignedBB.intersects(bb)) list.add(bb);
    }
}
