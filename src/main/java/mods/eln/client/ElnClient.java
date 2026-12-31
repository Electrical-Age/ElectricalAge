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
    public ElnClient(IEventBus modBus, net.neoforged.fml.ModContainer container) {
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, ElnClientConfig.SPEC);
        modBus.addListener(net.neoforged.fml.event.config.ModConfigEvent.Loading.class, e -> {
            if (e.getConfig().getSpec() == ElnClientConfig.SPEC) ElnClientConfig.refresh();
        });
        modBus.addListener(net.neoforged.fml.event.config.ModConfigEvent.Reloading.class, e -> {
            if (e.getConfig().getSpec() == ElnClientConfig.SPEC) ElnClientConfig.refresh();
        });
        ElnNet.clientHandler = ClientPacketHandler::packetRx;
        mods.eln.sound.SoundCommand.clientPlayer = mods.eln.sound.SoundClient::play;
        UtilsClient.hooks = new ClientHooks();
        ClientRenders.registerAll();
        // oil: crude (still/flowing) and lake oil, opaque (AdventurAgent: tinted water textures let the lake bed show through)
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterFluidModelsEvent.class, e -> {
            var tint = net.neoforged.neoforge.client.fluid.FluidTintSources.constant(0xFFFFFFFF);
            var still = new net.minecraft.client.resources.model.sprite.Material(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "block/oil_still"));
            var flow = new net.minecraft.client.resources.model.sprite.Material(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "block/oil_flow"));
            e.register(new net.minecraft.client.renderer.block.FluidModel.Unbaked(still, flow, null, tint),
                mods.eln.oil.Oil.CRUDE, mods.eln.oil.Oil.CRUDE_FLOWING);
            e.register(new net.minecraft.client.renderer.block.FluidModel.Unbaked(still, flow, null, tint), mods.eln.oil.Oil.RESERVOIR_OIL);
            // a water reservoir's partial surface (Watershed's lakes): water's textures and biome tint
            e.register(new net.minecraft.client.renderer.block.FluidModel.Unbaked(
                new net.minecraft.client.resources.model.sprite.Material(net.minecraft.resources.Identifier.withDefaultNamespace("block/water_still")),
                new net.minecraft.client.resources.model.sprite.Material(net.minecraft.resources.Identifier.withDefaultNamespace("block/water_flow")),
                new net.minecraft.client.resources.model.sprite.Material(net.minecraft.resources.Identifier.withDefaultNamespace("block/water_overlay")),
                net.neoforged.neoforge.client.fluid.FluidTintSources.water()), mods.eln.reservoir.ReservoirWater.FLUID);
            // the column's cuts: water's (greyscale) textures tinted, so each bucket differs from crude and the others
            var wStill = new net.minecraft.client.resources.model.sprite.Material(net.minecraft.resources.Identifier.withDefaultNamespace("block/water_still"));
            var wFlow = new net.minecraft.client.resources.model.sprite.Material(net.minecraft.resources.Identifier.withDefaultNamespace("block/water_flow"));
            // (the thick ones and latex: crude's in greys, opaque, tinted; tools/textures/pour_grey.py)
            var gStill = new net.minecraft.client.resources.model.sprite.Material(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "block/pour_still"));
            var gFlow = new net.minecraft.client.resources.model.sprite.Material(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "block/pour_flow"));
            for (var c : mods.eln.oil.Oil.Cut.values()) {
                var t = net.neoforged.neoforge.client.fluid.FluidTintSources.constant(c.color);
                boolean opaque = c == mods.eln.oil.Oil.Cut.HEAVYOIL || c == mods.eln.oil.Oil.Cut.RESIDUE;
                e.register(new net.minecraft.client.renderer.block.FluidModel.Unbaked(opaque ? gStill : wStill, opaque ? gFlow : wFlow, null, t), c.source, c.flowing);
            }
            e.register(new net.minecraft.client.renderer.block.FluidModel.Unbaked(wStill, wFlow, null,
                net.neoforged.neoforge.client.fluid.FluidTintSources.constant(0xFFE8ECF0)), mods.eln.oil.Oil.STEAM, mods.eln.oil.Oil.STEAM_FLOWING);
            e.register(new net.minecraft.client.renderer.block.FluidModel.Unbaked(gStill, gFlow, null,
                net.neoforged.neoforge.client.fluid.FluidTintSources.constant(mods.eln.oil.Latex.COLOR)), mods.eln.oil.Latex.SOURCE, mods.eln.oil.Latex.FLOWING);
            var butadiene = net.neoforged.neoforge.client.fluid.FluidTintSources.constant(mods.eln.oil.Butadiene.COLOR);
            e.register(new net.minecraft.client.renderer.block.FluidModel.Unbaked(wStill, wFlow, null, butadiene), mods.eln.oil.Butadiene.SOURCE, mods.eln.oil.Butadiene.FLOWING);
            e.register(new net.minecraft.client.renderer.block.FluidModel.Unbaked(wStill, wFlow, null, butadiene), mods.eln.oil.Butadiene.GAS, mods.eln.oil.Butadiene.GAS_FLOWING);
        });
        // under a poured liquid's surface (and a lake's): its colour, near and thick, as deep as one sees in it
        modBus.addListener(net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent.class, e -> {
            e.registerFluidType(new LiquidFog(0xFF1F160F, 1.5f), mods.eln.oil.Oil.CRUDE_TYPE.get());
            e.registerFluidType(new LiquidFog(mods.eln.oil.Latex.COLOR, 1.5f), mods.eln.oil.Latex.TYPE.get());
            for (var c : mods.eln.oil.Oil.Cut.values())
                if (c.bucket) e.registerFluidType(new LiquidFog(c.color, c == mods.eln.oil.Oil.Cut.GASOLINE ? 16 : c == mods.eln.oil.Oil.Cut.DIESEL ? 8 : 1), c.type.get());
        });
        modBus.addListener(EntityRenderersEvent.RegisterRenderers.class, e -> {
            e.registerBlockEntityRenderer(ElnRegistry.SIX_NODE_ENTITY.get(), ctx -> new SixNodeRender<>());
            e.registerBlockEntityRenderer(ElnRegistry.TRANSPARENT_NODE_ENTITY.get(), ctx -> new TransparentNodeRender());
            // voxel nodes: parts baked in the chunk mesh by VoxelModel; six-node elements hosted there drawn as in six-node blocks
            e.registerBlockEntityRenderer(ElnRegistry.VOXEL_NODE_ENTITY.get(), ctx -> new SixNodeRender<>());
            // every entity type needs a renderer: the client crashes on one without (thunderstorm replicators)
            e.registerEntityRenderer(ElnRegistry.REPLICATOR.get(), mods.eln.client.entity.ReplicatorRenderer::new);
            e.registerEntityRenderer(ElnRegistry.ELECTRIC_BIKE_ENTITY.get(), mods.eln.client.entity.BikeRenderer::new);
            e.registerEntityRenderer(ElnRegistry.TERRAIN_BIKE_ENTITY.get(), ctx -> new mods.eln.client.entity.BikeRenderer(ctx, true));
            e.registerEntityRenderer(mods.eln.robotics.Robotics.ROBOT_BOGIE.get(), mods.eln.client.entity.RobotBogieRenderer::new);
            e.registerEntityRenderer(ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get(), mods.eln.client.entity.TrailerRenderer::new);
            e.registerEntityRenderer(ElnRegistry.QUADCOPTER_ENTITY.get(), mods.eln.client.entity.QuadRenderer::new);
            e.registerEntityRenderer(ElnRegistry.QUAD_BIKE_ENTITY.get(), mods.eln.client.entity.QuadBikeRenderer::new);
            // the Tank Minecarts: vanilla's minecart, their tank as its display block (TankCartLoadBlock), as a chest minecart's chest
            e.registerEntityRenderer(ElnRegistry.IRON_TANK_MINECART_ENTITY.get(),
                ctx -> new net.minecraft.client.renderer.entity.MinecartRenderer(ctx, net.minecraft.client.model.geom.ModelLayers.CHEST_MINECART));
            e.registerEntityRenderer(ElnRegistry.ALLOY_TANK_MINECART_ENTITY.get(),
                ctx -> new net.minecraft.client.renderer.entity.MinecartRenderer(ctx, net.minecraft.client.model.geom.ModelLayers.CHEST_MINECART));
        });
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterSpecialModelRendererEvent.class,
            e -> e.register(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "device"),
                mods.eln.client.render.ElnItemRenderer.Unbaked.MAP_CODEC));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterBlockStateModels.class,
            e -> e.registerModel(mods.eln.client.render.VoxelModel.ID, mods.eln.client.render.VoxelModel.Unbaked.CODEC));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterConditionalItemModelPropertyEvent.class,
            e -> e.register(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "lit"), mods.eln.client.render.LitProperty.MAP_CODEC));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.HOTBAR, net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "battery_belt"), BeltHud::render));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.HOTBAR, net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "bike_speedometer"), BikeHud::render));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.HOTBAR, net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "quadcopter_hud"), QuadHud::render));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.HOTBAR, net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "quad_bike_hud"), QuadBikeHud::render));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.OVERLAY_MESSAGE, net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "route_note"), RouteNoteHud::render));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.OVERLAY_MESSAGE, net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "toolbag_hint"), ToolbagHud::render));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.CROSSHAIR, net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "port_label"), PortHud::render));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class,
            e -> e.registerAboveAll(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "tutorial_sign"),
                mods.eln.sixnode.tutorialsign.TutorialSignHud::render));
        modBus.addListener(EntityRenderersEvent.RegisterLayerDefinitions.class,
            e -> {
                e.registerLayerDefinition(mods.eln.client.entity.ReplicatorModel.LAYER, mods.eln.client.entity.ReplicatorModel::createLayer);
                e.registerLayerDefinition(mods.eln.client.entity.BikeModel.LAYER, mods.eln.client.entity.BikeModel::createLayer);
                e.registerLayerDefinition(mods.eln.client.entity.BikeModel.LAYER_TERRAIN, mods.eln.client.entity.BikeModel::createLayerTerrain);
                e.registerLayerDefinition(mods.eln.client.entity.QuadModel.LAYER, mods.eln.client.entity.QuadModel::createLayer);
            });
        // a bike rider's legs follow the pedals (RiderPose, HumanoidModelMixin)
        modBus.addListener(net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent.class,
            e -> e.registerAvatarEntityModifier(new net.neoforged.neoforge.client.renderstate.AvatarRenderStateModifier() {
                @Override
                public <T extends net.minecraft.world.entity.Avatar & net.minecraft.client.entity.ClientAvatarEntity> void accept(T avatar,
                        net.minecraft.client.renderer.entity.state.AvatarRenderState state) {
                    mods.eln.client.entity.RiderPose.extract(avatar, state);
                }
            }));
        // riding a vehicle with a front lamp (a bike), a right-click with an empty hand switches its front lamp (on foot it mounts, as before)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered.class, e -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (e.isUseItem() && e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && mc.player != null
                && mc.player.getVehicle() instanceof mods.eln.vehicle.RiddenVehicle v && v.hasLamp()
                && v.getControllingPassenger() == mc.player && mc.player.getMainHandItem().isEmpty()) {
                net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(mods.eln.bike.BikeLamp.INSTANCE);
                e.setSwingHand(false);
                e.setCanceled(true);
            }
        });
        mods.eln.bike.ElectricBike.clientSound = mods.eln.client.entity.BikeSound::tick;
        mods.eln.vehicle.RiddenVehicle.clientCrash = v -> net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new mods.eln.vehicle.VehicleCrash(v.getId()));
        mods.eln.trailer.Trailer.clientHeading = y -> net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new mods.eln.trailer.TrailerHeading(y));
        mods.eln.quad.Quadcopter.clientSound = mods.eln.client.entity.QuadSound::tick;
        mods.eln.quadbike.QuadBike.clientSound = mods.eln.client.entity.QuadBikeSound::tick;
        // a quadcopter's rider leans with the swing (RiderPose: pushed before the rider is drawn, popped after)
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, false,
            net.neoforged.neoforge.client.event.RenderLivingEvent.Pre.class, mods.eln.client.entity.RiderPose::tiltPre);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderLivingEvent.Post.class, mods.eln.client.entity.RiderPose::tiltPost);
        // in first person the view tilts with a leaning bike
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ViewportEvent.ComputeCameraAngles.class, e -> {
            if (Minecraft.getInstance().options.getCameraType().isFirstPerson() && e.getCamera().entity() != null
                && e.getCamera().entity().getVehicle() instanceof mods.eln.bike.ElectricBike b) {
                float a = (float) e.getPartialTick();
                e.setRoll(e.getRoll() + ElnClientConfig.BIKE_VIEW_TILT.get().floatValue()
                    * mods.eln.bike.BikePhysics.viewRoll(net.minecraft.util.Mth.lerp(a, b.leanO, b.lean), e.getYaw() - b.getYRot(a), e.getPitch()));
            }
        });
        // the quadcopter's rider: W/S forward, A/D sideways, jump up, the sprint key down (shift gets off, as on any mount)
        mods.eln.quad.Quadcopter.clientInput = () -> {
            var mc = Minecraft.getInstance();
            if (mc.player == null) return new double[3];
            return new double[]{mc.player.zza, -mc.player.xxa, (mc.options.keyJump.isDown() ? 1 : 0) - (mc.options.keySprint.isDown() ? 1 : 0)};
        };
        mods.eln.introspect.client.ClientIntrospect.register(); // the client half of device reports (agent tools)
        if (mods.eln.handbook.Handbook.guideAvailable())
            modBus.addListener(net.neoforged.neoforge.client.event.AddClientReloadListenersEvent.class, HandbookGuide::onAddReloadListeners);
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, FrameTime::onFrame);
        // the render benchmark at any time (it also starts by itself with -Deln.renderBench=FILE.json)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent.class, e -> e.getDispatcher().register(
            net.minecraft.commands.Commands.literal("elnbench").executes(c -> {
                RenderBenchClient.start();
                return 1;
            })));
        // (router study G3: the route plan and aim of a server left behind are not kept)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut.class, e -> {
            RouteClient.reset();
            mods.eln.node.voxel.ClientRoutePreview.reset();
            PortHud.clear();
        });
        // (router study G4: the cable and pipe route preview runs on the client)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> RoutePreviewClient.tick());
        // (router study G2: the client's route view round the player against the server's, `/elnc spacecheck [r]`)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent.class, e -> e.getDispatcher().register(
            net.minecraft.commands.Commands.literal("elnc").then(net.minecraft.commands.Commands.literal("routedebug").executes(c -> {
                RoutePreviewClient.debug = !RoutePreviewClient.debug;
                mods.eln.node.voxel.ClientRoutePreview.debug(RoutePreviewClient.debug);
                var p = net.minecraft.client.Minecraft.getInstance().player;
                if (p != null) p.sendSystemMessage(net.minecraft.network.chat.Component.literal("client route preview timing " + (RoutePreviewClient.debug ? "on" : "off")));
                return 1;
            })).then(net.minecraft.commands.Commands.literal("spacecheck")
                .executes(c -> SpaceCheckClient.run(3))
                .then(net.minecraft.commands.Commands.argument("r", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 8))
                    .executes(c -> SpaceCheckClient.run(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "r")))))));
        mods.eln.gl.Bake.host = mods.eln.client.render.bake.ChunkBake.INSTANCE;
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterSpriteSourcesEvent.class,
            e -> e.register(mods.eln.client.render.bake.ModelSprites.ID, mods.eln.client.render.bake.ModelSprites.CODEC));
        modBus.addListener(net.neoforged.neoforge.client.event.TextureAtlasStitchedEvent.class,
            e -> mods.eln.client.render.bake.ModelSprites.stitched(e.getAtlas()));
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.AddSectionGeometryEvent.class,
            mods.eln.client.render.bake.ChunkBake.INSTANCE::onGeometry);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class,
            e -> mods.eln.client.render.bake.ChunkBake.INSTANCE.tick());
        // devices drawing past their block, while their own section is not drawn (an autominer's pipe)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent.class,
            mods.eln.node.transparent.TransparentNodeRender::onExtract);
        // lamp beams (flashlights, the headlamp, the bike lamp), drawn per pixel (LampBeam)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.FrameGraphSetupEvent.class, LampBeam::frame);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, LampBeam::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent.class, mods.eln.client.render.ChiselOutline::onExtract);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent.class, mods.eln.client.render.KitOutline::onExtract);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent.class, mods.eln.client.render.VoxelOutline::onExtract);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent.class, mods.eln.client.render.DevicePreviewRender::onExtract);
        ClientScreens.registerAll();
        mods.eln.client.render.WornCurios.register(modBus);
        mods.eln.gui.ElnNodeMenu.clientLayout = mods.eln.client.gui.ElnLayouts::apply;
        // (Jade's tooltip picks as the outline does: the plugin itself names no client class)
        mods.eln.compat.jade.VoxelProbe.clientSight = () -> net.minecraft.client.Minecraft.getInstance().hitResult;
        mods.eln.compat.jade.VoxelProbe.clientEye = () -> mods.eln.client.render.VoxelOutline.eye(true);
        mods.eln.compat.jade.VoxelProbe.clientAimed = (v, hit) -> mods.eln.client.render.VoxelOutline.aimed(v, hit, true);
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent.class, ClientKeys::register);
        modBus.addListener(net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent.class, DrillSpin::registerExtensions);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, ClientKeys::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered.class, ClientKeys::beforeClick);
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent.class,
            e -> {
                e.register(ElnRegistry.NODE_MENU.get(), mods.eln.client.gui.ElnScreens::create);
                e.register(ElnRegistry.XRAY_MENU.get(), mods.eln.client.gui.XRayScannerScreen::new);
                e.register(ElnRegistry.BELT_MENU.get(), mods.eln.client.gui.BeltScreen::new);
                e.register(ElnRegistry.TOOLBAG_MENU.get(), mods.eln.client.gui.ToolbagScreen::new);
                e.register(ElnRegistry.VEHICLE_TRUNK_MENU.get(), mods.eln.client.gui.VehicleTrunkScreen::new);
                e.register(ElnRegistry.QUAD_BIKE_MENU.get(), mods.eln.client.gui.QuadBikeScreen::new);
                e.register(mods.eln.robotics.Robotics.ROBOT_MENU.get(), mods.eln.client.gui.RobotScreen::new);
            });
        mods.eln.robotics.bogie.StationPayload.ask = p -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(new mods.eln.client.gui.StationScreen(p));
        XRayScan.install();
        ItemTooltips.isShiftDown = () -> net.minecraft.client.Minecraft.getInstance().hasShiftDown();
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent.class, ItemTooltips::onTooltip);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> XRayScan.tick());
        // the hand drill's bit spin and sound
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> DrillSpin.tick());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> DrillSpin.frame(e.getPartialTick().getGameTimeDeltaPartialTick(true)));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent.class,
            e -> mods.eln.client.render.ElnPipelines.ALL.forEach(e::registerPipeline));
        // the optional schematic icon set (Options -> Resource Packs): overrides textures/item/<id>.png
        modBus.addListener(net.neoforged.neoforge.event.AddPackFindersEvent.class,
            e -> e.addPackFinders(net.minecraft.resources.Identifier.fromNamespaceAndPath(Eln.MODID, "resourcepacks/schematic_icons"),
                net.minecraft.server.packs.PackType.CLIENT_RESOURCES,
                net.minecraft.network.chat.Component.literal("Electrical Age: schematic icons"),
                net.minecraft.server.packs.repository.PackSource.BUILT_IN, false,
                net.minecraft.server.packs.repository.Pack.Position.TOP));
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
            return Minecraft.getInstance().gameRenderer.mainCamera().rotation();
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
