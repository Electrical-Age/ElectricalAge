package mods.eln.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.eln.generic.GenericItemBlockUsingDamageDescriptor;
import mods.eln.generic.IDescriptorItem;
import mods.eln.gl.GL11;
import mods.eln.gl.GlFrame;
import mods.eln.misc.UtilsClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * R5: a device item drawn as its 3D model (1.12 renderItem outside the GUI). 1.21.1: the item's model is
 * "builtin/entity" for every view but the GUI (neoforge:separate_transforms; the GUI shows the flat icon), so this
 * renderer draws it; "entity" mode on the ground, in an item frame and on the head, "hand" mode otherwise. The pose
 * comes from the model's display block (eln:item/device_six / device_transparent / device_obj); the device draws
 * centred on the block centre, through the GL11 shim like the placed blocks.
 */
public class ElnItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static ElnItemRenderer instance;

    public static ElnItemRenderer get() {
        if (instance == null) instance = new ElnItemRenderer();
        return instance;
    }

    private ElnItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    /** The descriptor an item draws in 3D with, or null (an item that is a flat icon everywhere). */
    public static Object drawn(Item item) {
        if (!(item instanceof IDescriptorItem i)) return null;
        Object d = i.getEaDescriptor();
        if (d instanceof GenericItemBlockUsingDamageDescriptor b && b.hasItemDraw()
            || d instanceof mods.eln.generic.GenericItemUsingDamageDescriptor g && g.hasItemDraw()) return d;
        return null;
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poseStack, MultiBufferSource buffers, int light, int overlay) {
        Object descriptor = drawn(stack.getItem());
        if (descriptor == null) return;
        boolean entity = context == ItemDisplayContext.GROUND || context == ItemDisplayContext.FIXED || context == ItemDisplayContext.HEAD;
        GlFrame frame = GlSubmit.open(poseStack);
        try {
            UtilsClient.glDefaultColor();
            if (descriptor instanceof GenericItemBlockUsingDamageDescriptor d) {
                GL11.glTranslatef(.5f, .5f, .5f);
                d.drawItem(entity);
            } else if (descriptor instanceof mods.eln.generic.GenericItemUsingDamageDescriptor d) {
                if (d.itemDrawParent() != null) GL11.glTranslatef(.5f, .5f, .5f); // model items: centred like devices
                d.drawItem(stack, entity);
            }
        } catch (RuntimeException e) {
            ElnRenderErrors.report("item " + stack.getItem(), e);
        } finally {
            GlFrame.close();
        }
        GlSubmit.submit(frame, poseStack, buffers, light);
    }
}
