package mods.eln.transparentnode.solarpanel;


import mods.eln.compat.WorldCompat;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Utils;
import mods.eln.sim.IProcess;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;

public class SolarPannelSlowProcess implements IProcess {
    SolarPanelElement solarPannel;

    public SolarPannelSlowProcess(SolarPanelElement solarPannel) {
        this.solarPannel = solarPannel;
    }

    double timeCounter = 0;
    final double timeCounterRefreshMax = 0.2;
    /** Light at the last refresh (0..1), for the heat balance between refreshes. */
    double light = 0;

    /**
     * Every 0.1-0.2 s: the light, and the panel's curve at that light and the panel's temperature. Every tick: the
     * panel's heat balance (sunlight absorbed, minus what the panel delivers, cooled by the air; wind and rain cool
     * it faster). Baughn's option B+ (board #79).
     */
    @Override
    public void process(double time) {
        timeCounter -= time;
        SolarPanelElement p = solarPannel;
        if (timeCounter < 0) {
            light = getSolarLight();
            p.pv.curve().at(light, p.panelCelsius());
            p.coolPanel(light);
            timeCounter += Math.random() * timeCounterRefreshMax / 2 + timeCounterRefreshMax / 2;
        }
        // what it delivers leaves; what it takes in when driven backwards (through its bypass, by a reversed battery or a
        // string) and its terminals' I^2 R stay as heat
        double i = p.pv.getI();
        double absorbed = light * p.descriptor.absorbedAtFullSun() - p.pv.getP() + i * i * 2 * p.descriptor.electricalRs;
        p.panelHeat.moveEnergyTo(absorbed * time);
    }

    public double getSolarLight() {
        double solarAlpha = getSolarAlpha();
        //	Utils.print("solarAlpha : " + solarAlpha + "  ");
        if (solarAlpha >= Math.PI) return 0.0;

        if (!Utils.isEmpty(solarPannel.getInventory().getItem(SolarPanelElement.trackerSlotId))) {
            solarPannel.panelAlpha = solarPannel.descriptor.alphaTrunk(solarAlpha);
        }


        Coordonate coordonate = solarPannel.node.coordonate;
        Vec3 v = Utils.getVec05(coordonate);
        double x = v.x + solarPannel.descriptor.solarOffsetX, y = v.y + solarPannel.descriptor.solarOffsetY, z = v.z + solarPannel.descriptor.solarOffsetZ;


        double lightAlpha = solarPannel.panelAlpha - solarAlpha;
        double light = Math.cos(lightAlpha);


        if (light < 0.0) light = 0.0;

        if (coordonate.getWorldExist() == false) return light;

        Level world = coordonate.world();
        // (rain halves it, a thunderstorm halves it again; graded, at the panel: Watershed's showers are local)
        double[] weather = Utils.weatherAt(world, coordonate.pos());
        light *= (1 - 0.5 * weather[0]) * (1 - 0.5 * weather[1]);


        double xD = Math.cos(solarAlpha), yD = Math.sin(solarAlpha);

        if (Math.abs(xD) > yD) {
            xD = Math.signum(xD);
            yD /= Math.abs(xD);
        } else {
            yD = 1.0;
            xD /= yD;
        }
        int count = 0;
        ///world.getChunkProvider().chunkExists(var1, var2)
        while (world.hasChunk(((int) x) >> 4, ((int) z) >> 4)) { // 1.7.10 chunkExists = loaded
            double opacity = WorldCompat.getBlockLightOpacity(world, (int) x, (int) y, (int) z);
            light *= (255 - opacity) / 255;
            if (light == 0.0) {
                break;
            }

            x += xD;
            y += yD;
            count++;
            if (y > world.getMaxY()) break; // 26.x: build height is no longer 256
        }
//		Utils.print("count : " + count + "   ");
        return light;
    }

    public static double getSolarAlpha(Level world) {
        return toSolarAlpha(mods.eln.misc.Utils.sunAngleRadians(world)); // 1.12 getCelestialAngleRadians(0)
    }

    private static double toSolarAlpha(double alpha) {
        if (alpha < Math.PI / 2 * 3) {
            alpha += Math.PI / 2;
        } else {
            alpha -= Math.PI / 2 * 3;
        }
        //return ((((world.getWorldTime()%24000)*12.0/13.0 +500 ) / 24000.0) )% 1.0 * Math.PI*2;
        return alpha;
    }

    /** The sun's angle as this panel sees it (a Stasis field's own sun: Utils.daylightSource). */
    public double getSolarAlpha() {
        Coordonate c = solarPannel.node.coordonate;
        return toSolarAlpha(Utils.sunAngleRadians(c.world(), c.pos()));
    }
}
