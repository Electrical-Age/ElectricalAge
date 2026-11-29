package mods.eln.client;

import mods.eln.Eln;
import mods.eln.misc.UtilsClient;
import mods.eln.network.ElnNet;
import mods.eln.node.six.SixNodeRender;
import mods.eln.node.transparent.TransparentNodeRender;
import mods.eln.registry.ElnRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/** EA's client entry point (1.12 ClientProxy): renderers, the client side of the EA protocol, frame refresh (P3). */
@Mod(value = Eln.MODID, dist = Dist.CLIENT)
public final class ElnClient {
    public ElnClient(IEventBus modBus) {
        ElnNet.clientHandler = ClientPacketHandler::packetRx;
        mods.eln.sound.SoundCommand.clientPlayer = mods.eln.sound.SoundClient::play;
        UtilsClient.hooks = new ClientHooks();
        ClientRenders.registerAll();
        // oil: crude (still/flowing) and lake oil, opaque (AdventurAgent: tinted water textures let the lake bed show through).
        // 1.21.1: per fluid type (the water reservoir's partial surface is vanilla water's type, drawn as water)
        modBus.addListener(net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent.class, e -> {
            var oilStill = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("eln", "block/oil_still");
            var oilFlow = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("eln", "block/oil_flow");
            var wStill = net.minecraft.resources.ResourceLocation.withDefaultNamespace("block/water_still");
            var wFlow = net.minecraft.resources.ResourceLocation.withDefaultNamespace("block/water_flow");
            e.registerFluidType(fluidLook(oilStill, oilFlow, 0xFFFFFFFF), mods.eln.oil.Oil.CRUDE_TYPE.get());
            // the column's cuts: water's (greyscale) textures tinted, so each bucket differs from crude and the others
            for (var c : mods.eln.oil.Oil.Cut.values()) e.registerFluidType(fluidLook(wStill, wFlow, c.color), c.type.get());
            e.registerFluidType(fluidLook(wStill, wFlow, 0xFFE8ECF0), mods.eln.oil.Oil.STEAM_TYPE.get());
        });
        modBus.addListener(net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent.class,
            mods.eln.client.render.ElnItemExtensions::register);
        modBus.addListener(EntityRenderersEvent.RegisterRenderers.class, e -> {
            e.registerBlockEntityRenderer(ElnRegistry.SIX_NODE_ENTITY.get(), ctx -> new SixNodeRender<>());
            e.registerBlockEntityRenderer(ElnRegistry.TRANSPARENT_NODE_ENTITY.get(), ctx -> new TransparentNodeRender());
            // voxel nodes: parts baked in the chunk mesh by VoxelModel; six-node elements hosted there drawn as in six-node blocks
            e.registerBlockEntityRenderer(ElnRegistry.VOXEL_NODE_ENTITY.get(), ctx -> new SixNodeRender<>());
            // every entity type needs a renderer: the client crashes on one without (thunderstorm replicators)
            e.registerEntityRenderer(ElnRegistry.REPLICATOR.get(), mods.eln.client.entity.ReplicatorRenderer::new);
            e.registerEntityRenderer(ElnRegistry.ELECTRIC_BIKE_ENTITY.get(), mods.eln.client.entity.BikeRenderer::new);
            e.registerEntityRenderer(ElnRegistry.TERRAIN_BIKE_ENTITY.get(), ctx -> new mods.eln.client.entity.BikeRenderer(ctx, true));
        });
        modBus.addListener(net.neoforged.neoforge.client.event.ModelEvent.RegisterGeometryLoaders.class,
            e -> e.register(mods.eln.client.render.VoxelModel.ID, mods.eln.client.render.VoxelModel.Loader.INSTANCE));
        modBus.addListener(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent.class,
            e -> e.enqueueWork(mods.eln.client.render.LitProperty::register));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.HOTBAR, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("eln", "battery_belt"), BeltHud::render));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.HOTBAR, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("eln", "bike_speedometer"), BikeHud::render));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class,
            e -> e.registerAboveAll(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("eln", "tutorial_sign"),
                mods.eln.sixnode.tutorialsign.TutorialSignHud::render));
        modBus.addListener(EntityRenderersEvent.RegisterLayerDefinitions.class,
            e -> {
                e.registerLayerDefinition(mods.eln.client.entity.ReplicatorModel.LAYER, mods.eln.client.entity.ReplicatorModel::createLayer);
                e.registerLayerDefinition(mods.eln.client.entity.BikeModel.LAYER, mods.eln.client.entity.BikeModel::createLayer);
                e.registerLayerDefinition(mods.eln.client.entity.BikeModel.LAYER_TERRAIN, mods.eln.client.entity.BikeModel::createLayerTerrain);
            });
        // a bike rider's legs follow the pedals (RiderPose, HumanoidModelMixin: 1.21.1 poses from the entity itself)
        // riding a bike, a right-click with an empty hand switches its front lamp (on foot it mounts, as before)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered.class, e -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (e.isUseItem() && e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && mc.player != null
                && mc.player.getVehicle() instanceof mods.eln.bike.ElectricBike && mc.player.getMainHandItem().isEmpty()) {
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(mods.eln.bike.BikeLamp.INSTANCE);
                e.setSwingHand(false);
                e.setCanceled(true);
            }
        });
        mods.eln.bike.ElectricBike.clientSound = mods.eln.client.entity.BikeSound::tick;
        mods.eln.bike.ElectricBike.clientCrash = b -> net.neoforged.neoforge.network.PacketDistributor.sendToServer(new mods.eln.bike.BikeCrash(b.getId()));
        if (mods.eln.handbook.Handbook.guideAvailable())
            modBus.addListener(net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent.class, HandbookGuide::onAddReloadListeners);
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, FrameTime::onFrame);
        // (outlines: the kit preview and the device preview draw beside the block's outline; the chisel's and the voxel
        // block's replace it, so they come last)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block.class, mods.eln.client.render.KitOutline::onHighlight);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block.class, mods.eln.client.render.DevicePreviewRender::onHighlight);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block.class, mods.eln.client.render.ChiselOutline::onHighlight);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block.class, mods.eln.client.render.VoxelOutline::onHighlight);
        ClientScreens.registerAll();
        mods.eln.client.render.WornCurios.register(modBus);
        mods.eln.gui.ElnNodeMenu.clientLayout = mods.eln.client.gui.ElnLayouts::apply;
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent.class, ClientKeys::register);
        DrillSpin.install();
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, ClientKeys::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered.class, ClientKeys::beforeClick);
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent.class,
            e -> {
                e.register(ElnRegistry.NODE_MENU.get(), mods.eln.client.gui.ElnScreens::create);
                e.register(ElnRegistry.XRAY_MENU.get(), mods.eln.client.gui.XRayScannerScreen::new);
                e.register(ElnRegistry.BELT_MENU.get(), mods.eln.client.gui.BeltScreen::new);
                e.register(ElnRegistry.BIKE_TRUNK_MENU.get(), mods.eln.client.gui.BikeTrunkScreen::new);
            });
        XRayScan.install();
        SmokeTest.install();   // (only with -Deln.smoke)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent.class, ItemTooltips::onTooltip);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> XRayScan.tick());
        // the hand drill's bit spin and sound
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> DrillSpin.tick());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> DrillSpin.frame(e.getPartialTick().getGameTimeDeltaPartialTick(true)));
        // the optional schematic icon set (Options -> Resource Packs): overrides textures/item/<id>.png
        modBus.addListener(net.neoforged.neoforge.event.AddPackFindersEvent.class,
            e -> e.addPackFinders(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Eln.MODID, "resourcepacks/schematic_icons"),
                net.minecraft.server.packs.PackType.CLIENT_RESOURCES,
                net.minecraft.network.chat.Component.literal("Electrical Age: schematic icons"),
                net.minecraft.server.packs.repository.PackSource.BUILT_IN, false,
                net.minecraft.server.packs.repository.Pack.Position.TOP));
    }

    /** A fluid type's look: still and flowing textures and a constant tint (1.21.1 client fluid extensions). */
    static net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions fluidLook(
            net.minecraft.resources.ResourceLocation still, net.minecraft.resources.ResourceLocation flow, int tint) {
        return new net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions() {
            @Override
            public net.minecraft.resources.ResourceLocation getStillTexture() {
                return still;
            }

            @Override
            public net.minecraft.resources.ResourceLocation getFlowingTexture() {
                return flow;
            }

            @Override
            public int getTintColor() {
                return tint;
            }
        };
    }

    static final class ClientHooks implements UtilsClient.Hooks {
        @Override
        public float distanceFromClientPlayer(double x, double y, double z) {
            var p = Minecraft.getInstance().player;
            if (p == null) return 0;
            return (float) (Math.abs(x - p.getX()) + Math.abs(y - p.getY()) + Math.abs(z - p.getZ()));
        }

        @Override
        public int getLight(Level w, int x, int y, int z) {
            if (w == null) return 15;
            BlockPos pos = new BlockPos(x, y, z);
            return Math.max(w.getBrightness(LightLayer.BLOCK, pos), w.getBrightness(LightLayer.SKY, pos) - w.getSkyDarken());
        }

        @Override
        public int skyLight(Level w, BlockPos p) {
            if (w == null) return 0;
            return Math.max(0, w.getBrightness(LightLayer.SKY, p) - w.getSkyDarken());
        }

        @Override
        public org.joml.Quaternionf cameraRotation() {
            return Minecraft.getInstance().gameRenderer.getMainCamera().rotation();
        }

        @Override
        public float playerYaw() {
            var p = Minecraft.getInstance().player;
            return p == null ? 0 : p.getYRot();
        }

        @Override
        public float playerPitch() {
            var p = Minecraft.getInstance().player;
            return p == null ? 0 : p.getXRot();
        }

        @Override
        public double playerX() {
            var p = Minecraft.getInstance().player;
            return p == null ? 0 : p.getX();
        }

        @Override
        public double playerZ() {
            var p = Minecraft.getInstance().player;
            return p == null ? 0 : p.getZ();
        }

        @Override
        public net.minecraft.world.item.ItemStack playerHelmet() {
            var p = Minecraft.getInstance().player;
            return p == null ? net.minecraft.world.item.ItemStack.EMPTY : p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
        }

        @Override
        public boolean isGameInPause() {
            return Minecraft.getInstance().isPaused();
        }

        @Override
        public void drawEntityItem(ItemEntity entityItem, double x, double y, double z, float roty, float scale) {
            // R4: items shown on machines (submitItem at the current GL11 matrix)
        }
    }
}
