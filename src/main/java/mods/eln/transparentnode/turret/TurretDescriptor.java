package mods.eln.transparentnode.turret;

import mods.eln.misc.UtilsClient;


import mods.eln.gl.GL11;

import mods.eln.Eln;
import mods.eln.misc.Obj3D;
import mods.eln.misc.Obj3D.Obj3DPart;
import mods.eln.misc.Utils;
import mods.eln.misc.VoltageLevelColor;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.wiki.Data;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.List;

import static mods.eln.i18n.I18N.tr;

public class TurretDescriptor extends TransparentNodeDescriptor {
    class Properties {
        public final float actionAngle;
        public final float detectionDistance;
        public final float aimDistance;
        public final float impulseEnergy;
        public final float gunMinElevation;
        public final float gunMaxElevation;
        public final float turretSeekAnimationSpeed;
        public final float turretAimAnimationSpeed;
        public final float gunArmAnimationSpeed;
        public final float gunDisarmAnimationSpeed;
        public final float gunAimAnimationSpeed;
        public final double minimalVoltage;
        public final double minimalVoltageHysteresisFactor;
        public final double maximalVoltage;
        public final double basePower;
        public final double chargePower;
        public final double entityDetectionInterval;

        public Properties() {
            actionAngle = 70;
            detectionDistance = 12;
            aimDistance = 15;
            impulseEnergy = 1000;
            gunMinElevation = -40;
            gunMaxElevation = 70;
            turretSeekAnimationSpeed = 40;
            turretAimAnimationSpeed = 70;
            gunArmAnimationSpeed = 3;
            gunDisarmAnimationSpeed = 0.5f;
            gunAimAnimationSpeed = 100;
            minimalVoltage = 600;
            minimalVoltageHysteresisFactor = 0.1;
            maximalVoltage = 1300;   // (1.12: 1050; now where the 1 kV cable trips, Baughn 2026-12-14)
            basePower = 25;
            chargePower = 1000;
            entityDetectionInterval = 0.25;
        }
    }

    private final Obj3DPart turret, holder, joint, leftGun, rightGun, sensor, fire;

    private final Properties properties;

    public TurretDescriptor(String name, String modelName) {
        super(name, TurretElement.class, null);

        final Obj3D obj = Eln.obj.getObj(modelName);
        turret = obj.getPart("Turret");
        holder = obj.getPart("Holder");
        joint = obj.getPart("Joint");
        leftGun = obj.getPart("LeftGun");
        rightGun = obj.getPart("RightGun");
        sensor = obj.getPart("Sensor");
        fire = obj.getPart("Fire");

        properties = new Properties();
        voltageLevelColor = VoltageLevelColor.HighVoltage;
    }

    public Properties getProperties() {
        return properties;
    }

    @Override
    public void setParent(Item item, int damage) {
        super.setParent(item, damage);
        Data.addMachine(newItemStack());
    }

    @Override
    public void addInformation(ItemStack itemStack, Player entityPlayer, List list, boolean par4) {
        super.addInformation(itemStack, entityPlayer, list, par4);
        list.add(tr("Automated defence laser with configurable target filters."));
        list.add(tr("Standby: %1$ | Charge: %2$ to %3$", mods.eln.api.Meters.watts(getProperties().basePower), mods.eln.api.Meters.watts(100), mods.eln.api.Meters.watts(5000)));   // (the screen's slider and the element clamp it there)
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
        draw(null);
    }

    public void draw(TurretRender render) {
        float turretAngle = render != null ? render.getTurretAngle() : 0;
        float gunPosition = render != null ? render.getGunPosition() : 0;
        float gunAngle = render != null ? -render.getGunElevation() : 0;
        boolean shooting = render != null && render.isShooting();
        boolean enabled = render == null || render.isEnabled();

        if (holder != null) holder.draw();
        if (joint != null) joint.draw();
        GL11.glPushMatrix();
        GL11.glRotatef(turretAngle, 0f, 1f, 0f);
        if (turret != null) turret.draw();
        if (sensor != null) {
            if (enabled) {
                if (render != null && render.filter != null)
                    if (render.filterIsSpare)
                        render.filter.glInverseColor(0.5f + 0.5f * gunPosition);
                    else
                        render.filter.glColor(0.5f + 0.5f * gunPosition);
                else
                    GL11.glColor3f(0.5f, 0.5f, 0.5f);
                UtilsClient.drawLight(sensor);
                GL11.glColor3f(1f, 1f, 1f);
            } else {
                GL11.glColor3f(0.5f, 0.5f, 0.5f);
                sensor.draw();
            }
        }
        GL11.glRotatef(gunAngle, 0f, 0f, 1f);

        GL11.glColor4f(.6f, .8f, 1f, .4f);
        if (shooting && fire != null) UtilsClient.drawLight(fire);
        GL11.glColor4f(1f, 1f, 1f, 1f);

        GL11.glTranslatef(0f, 0f, gunPosition / 4f);
        if (leftGun != null) leftGun.draw();
        GL11.glTranslatef(0f, 0f, -gunPosition / 2f);
        if (rightGun != null) rightGun.draw();
        GL11.glPopMatrix();
    }
}
