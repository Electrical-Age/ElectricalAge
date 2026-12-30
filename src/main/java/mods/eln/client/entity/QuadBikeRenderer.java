package mods.eln.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.eln.quadbike.QuadBike;
import mods.eln.quadbike.VehicleModule;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** The quad bike: QuadBikeModel turned to its heading, one draw per dye group, its lit lamps at full brightness, and other mods' modules. */
public class QuadBikeRenderer extends VehicleRenderer<QuadBike, QuadBikeRenderState> {
    static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("eln", "textures/entity/quad_bike.png");
    /** Each group's colour when undyed: the body EA blue, the fenders dark grey, the seats black leather, the cargo box slate. */
    static final int[] DEFAULT_TINT = {0x3466BC, 0x54585E, 0x3A3430, 0x6C7680};
    final QuadBikeModel model;

    /** Draws another mod's module on the bike: in model space (px / 16, y down, the ground at 24 px, the front toward -z). */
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
        model = new QuadBikeModel(ctx.bakeLayer(QuadBikeModel.LAYER));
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
    }

    /** A group's tint: its dye, or its default colour. */
    static int tint(int group, int[] colors) {
        int c = colors[group];
        return 0xFF000000 | (c == mods.eln.vehicle.RiddenVehicle.DEFAULT_COLOR ? DEFAULT_TINT[group] : c);
    }

    @Override
    void draw(QuadBikeRenderState s, PoseStack pose, SubmitNodeCollector out) {
        var type = model.renderType(TEXTURE);
        for (int g = QuadBikeRenderState.LIT; g < DEFAULT_TINT.length; g++)
            out.submitModel(model, s.forGroup(g), pose, type, g == QuadBikeRenderState.LIT ? net.minecraft.util.LightCoordsUtil.FULL_BRIGHT : s.lightCoords,
                OverlayTexture.NO_OVERLAY, g < 0 ? -1 : tint(g, s.colors), null, s.outlineColor);
        for (ItemStack m : s.modules) {
            ModuleRenderer r = m.isEmpty() ? null : MODULES.get(m.getItem());
            if (r == null) continue;
            pose.pushPose();
            r.submit(m, s, pose, out);
            pose.popPose();
        }
    }
}
