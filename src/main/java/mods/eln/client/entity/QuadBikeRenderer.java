package mods.eln.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.eln.Eln;
import mods.eln.client.render.ElnRenderErrors;
import mods.eln.client.render.GlSubmit;
import mods.eln.gl.GL11;
import mods.eln.gl.GlFrame;
import mods.eln.misc.Obj3D;
import mods.eln.misc.UtilsClient;
import mods.eln.quadbike.QuadBike;
import mods.eln.quadbike.QuadBikeShape;
import mods.eln.quadbike.VehicleModule;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The quad bike (Baughn 2026-12-30): the model quadbike (cadmodels QuadBikeParts) turned to its heading, its parts tinted by
 * dye group. The wheels turn with the distance rolled, the front ones steer with the handlebars, the lit lamps are at full
 * brightness, a module's parts show when it is installed; other mods draw theirs.
 */
public class QuadBikeRenderer extends VehicleRenderer<QuadBike, QuadBikeRenderState> {
    /** Each group's colour when undyed: the body EA blue, the fenders dark grey, the seats black leather, the cargo box slate. */
    static final int[] DEFAULT_TINT = {0x3466BC, 0x54585E, 0x3A3430, 0x6C7680};
    private @Nullable Obj3D obj;

    /** Draws another mod's module on the bike: in model space (px / 16, y down, the ground at 24 px, the front toward -z, +x to the bike's left). */
    public interface ModuleRenderer {
        void submit(ItemStack module, QuadBikeRenderState bike, PoseStack pose, SubmitNodeCollector out);
    }

    private static final java.util.Map<Item, ModuleRenderer> MODULES = new java.util.concurrent.ConcurrentHashMap<>();

    /** Register the renderer of a module's item (client setup). EA's own modules are parts of the bike's model, not shown for an item registered here. */
    public static void register(Item module, ModuleRenderer r) {
        MODULES.put(module, r);
    }

    public QuadBikeRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        shadowRadius = 1.3f;
    }

    @Override
    public QuadBikeRenderState createRenderState() {
        return new QuadBikeRenderState();
    }

    @Override
    public void extractRenderState(QuadBike q, QuadBikeRenderState s, float a) {
        super.extractRenderState(q, s, a);
        s.wheel = Mth.lerp(a, q.wheelO, q.wheel);
        s.steer = Mth.lerp(a, q.steerO, q.steer);
        var places = VehicleModule.Place.values();
        s.modules = new ItemStack[places.length];
        s.working = new boolean[places.length];
        for (int i = 0; i < places.length; i++) {
            s.modules[i] = q.module(places[i]);
            s.working[i] = q.working(places[i]);
        }
        s.drawnByOthers = new boolean[places.length];
        for (int i = 0; i < places.length; i++) s.drawnByOthers[i] = MODULES.containsKey(s.modules[i].getItem());
        s.lamp = q.lampOn();
        s.flood = q.working(VehicleModule.Place.LIGHT);
        s.leadFrom = s.leadTo = null;
        q.pluggedInto().ifPresent(p -> {
            s.leadTo = mods.eln.quadbike.PowerPostElement.gland(p).subtract(q.getPosition(a));
            s.leadFrom = QuadBikeShape.plug(s.leadTo, s.yRot);
        });
    }

    /** With its lead, which reaches a block or more past it. */
    @Override
    protected net.minecraft.world.phys.AABB getBoundingBoxForCulling(QuadBike q, float partial) {
        var b = super.getBoundingBoxForCulling(q, partial);
        return q.pluggedInto().map(p -> b.minmax(new net.minecraft.world.phys.AABB(p))).orElse(b);
    }

    @Override
    public void submit(QuadBikeRenderState s, PoseStack pose, SubmitNodeCollector out, net.minecraft.client.renderer.state.level.CameraRenderState camera) {
        super.submit(s, pose, out, camera);
        if (s.leadFrom != null && s.leadTo != null) LeadGeometry.submit(s.leadFrom, s.leadTo, s.lightCoords, pose, out);
    }

    /** A group's colour: its dye, or its default. */
    static int tint(int group, int[] colors) {
        return colors[group] == mods.eln.vehicle.RiddenVehicle.DEFAULT_COLOR ? DEFAULT_TINT[group] : colors[group];
    }

    private static void color(int rgb) {
        GL11.glColor3f((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f);
    }

    /** From this far off (blocks) the fine parts (details, the tyres' tread) aren't drawn. */
    static final double FINE = 32;

    private static void parts(Obj3D obj, QuadBikeRenderState s) {
        // (the model is centred on a block standing on the ground; x to the right, the front toward -z)
        GL11.glTranslated(0, 0.5, 0);
        boolean fine = s.distanceToCameraSq < FINE * FINE;
        for (Obj3D.Obj3DPart p : obj.parts()) {
            String name = p.name();
            VehicleModule.Place place = QuadBikeShape.module(name);
            if (QuadBikeShape.TURNING.contains(name) || name.equals("details") && !fine || place != null && !s.shows(place)) continue;
            int group = QuadBikeShape.group(name);
            if (group >= 0) color(tint(group, s.colors));
            if ((name.equals("lamps") || name.equals("taillights")) && s.lamp || name.equals("light_glass") && s.flood) UtilsClient.drawLight(p);
            else p.draw();
            if (group >= 0) UtilsClient.glDefaultColor();
        }
        Obj3D.Obj3DPart bars = obj.getPart("bars"), wheel = obj.getPart("wheel"), tread = obj.getPart("tread");
        bars.draw(-s.steer, 0, 1, 0);
        float[] hub = wheel.origin();
        for (int end = -1; end <= 1; end += 2)
            for (int side = -1; side <= 1; side += 2) {
                GL11.glPushMatrix();
                GL11.glTranslatef(side * hub[0], hub[1], -end * hub[2]);
                if (end < 0) GL11.glRotatef(-s.steer, 0, 1, 0);
                GL11.glRotatef(-s.wheel * Mth.RAD_TO_DEG, 1, 0, 0);
                if (side < 0) GL11.glRotatef(180, 0, 1, 0);   // (it is the right one, its hub cap outward)
                GL11.glTranslatef(-hub[0], -hub[1], -hub[2]);
                wheel.draw();
                if (fine) tread.draw();
                GL11.glPopMatrix();
            }
    }

    @Override
    void draw(QuadBikeRenderState s, PoseStack pose, SubmitNodeCollector out) {
        if (obj == null) obj = Eln.obj.getObj("quadbike");
        if (obj != null) {
            pose.pushPose();
            pose.translate(0, 1.5f, 0);   // (from model space back to y up from the ground)
            pose.scale(-1, -1, 1);
            GlFrame frame = GlSubmit.open(pose);
            try {
                UtilsClient.glDefaultColor();
                parts(obj, s);
            } catch (RuntimeException e) {
                ElnRenderErrors.report("quad bike", e);
            } finally {
                GlFrame.close();
            }
            GlSubmit.submit(frame, pose, out, s.lightCoords);
            pose.popPose();
        }
        for (ItemStack m : s.modules) {
            ModuleRenderer r = m.isEmpty() ? null : MODULES.get(m.getItem());
            if (r == null) continue;
            pose.pushPose();
            r.submit(m, s, pose, out);
            pose.popPose();
        }
    }
}
