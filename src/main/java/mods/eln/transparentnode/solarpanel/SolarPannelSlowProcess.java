package mods.eln.transparentnode.solarpanel;


import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import mods.eln.bed.Plots;
import mods.eln.ghost.GhostBlock;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Utils;
import mods.eln.node.NodeBlock;
import mods.eln.sim.IProcess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;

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
        refreshRoof(time);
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
        double lightAlpha = solarPannel.panelAlpha - solarAlpha;
        double light = Math.cos(lightAlpha);


        if (light < 0.0) light = 0.0;

        if (coordonate.getWorldExist() == false) return light;

        Level world = coordonate.world();
        // (rain halves it, a thunderstorm halves it again; graded, at the panel: Watershed's showers are local)
        double[] weather = Utils.weatherAt(world, coordonate.pos());
        light *= (1 - 0.5 * weather[0]) * (1 - 0.5 * weather[1]);


        if (light == 0) return 0;
        // (EA's machines run in unloaded chunks too: nothing to look through there, so what was overhead when last loaded)
        if (!world.hasChunkAt(BlockPos.containing(sky(glass())))) return light * roof;
        return light * clearness(world, Math.cos(solarAlpha), Math.sin(solarAlpha));
    }

    /** What lay straight over the panel when its chunk was last loaded (0 dark .. 1 clear sky; saved with the panel). */
    double roof = 1;
    private double roofCounter = 0;

    /** Every 5 s while the chunk is loaded: look at the roof. */
    private void refreshRoof(double time) {
        roofCounter -= time;
        Coordonate c = solarPannel.node.coordonate;
        if (roofCounter > 0 || !c.getWorldExist() || !c.world().hasChunkAt(BlockPos.containing(sky(glass())))) return;
        roofCounter = 5;
        roof = clearness(c.world(), 0, 1);
    }

    /** Where the light is taken from: over the panel, turned with its front as its ghost blocks (it may be in the next chunk). */
    private Vec3 glass() {
        SolarPanelDescriptor d = solarPannel.descriptor;
        return Vec3.atCenterOf(solarPannel.node.coordonate.pos())
            .add(solarPannel.front.rotateFromXN(new Vec3(d.solarOffsetX, d.solarOffsetY, d.solarOffsetZ)));
    }

    /** Where that is in the world, if the panel is on a trailer (else `glass` itself). */
    private Vec3 sky(Vec3 glass) {
        return PlotGrid.contains(glass.x, glass.z) ? BedCompanion.place(solarPannel.node.coordonate.world(), glass.x, glass.y, glass.z) : glass;
    }

    /** The share of the sunlight that reaches the panel's glass from direction (xD, yD), yD not below 0: a block at a time
     *  along the steeper axis, up to the top of the world or the first unloaded chunk. */
    double clearness(Level world, double xD, double yD) {
        Vec3 glass = glass(), from = sky(glass);
        double x = from.x, y = from.y, z = from.z, step = Math.max(Math.abs(xD), yD), clear = 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        // (on a trailer: what stands over it on the deck, then the sky where the trailer is)
        if (from != glass) for (int up = 1; up <= PlotGrid.HEIGHT; up++) {
            var s = world.getBlockState(at.set(glass.x, glass.y + up, glass.z));
            if (!Plots.isOurs(s)) clear *= clearness(s);
        }
        while (clear > 0 && y <= world.getMaxY() + 1 && world.hasChunkAt(at.set(x, y, z))) { // 1.7.10 chunkExists = loaded
            clear *= clearness(world.getBlockState(at));
            x += xD / step;
            y += yD / step;
        }
        return clear;
    }

    /**
     * The share of the sunlight a block lets through: none for a full block, a slab or a stair (1.7.10's opacity 255),
     * else less by its light dampening (0..15; leaves and water are 1). Not by snow lying on a panel (1.7.10: 0), nor by
     * EA's own devices, cables and pipes: they don't fill their block, and a low sun looks along a whole row of panels.
     */
    static double clearness(BlockState s) {
        if (s.getBlock() instanceof NodeBlock || s.getBlock() instanceof GhostBlock || s.getBlock() instanceof SnowLayerBlock) return 1;
        if (s.useShapeForLightOcclusion())
            for (Direction d : new Direction[]{Direction.DOWN, Direction.UP})
                if (Shapes.faceShapeOccludes(Shapes.empty(), s.getFaceOcclusionShape(d))) return 0;
        return Math.max(0, 15 - s.getLightDampening()) / 15.0;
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
