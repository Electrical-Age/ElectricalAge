package mods.eln.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * What a {@link TestCase} may use: the 26.x form of the 1.12 selftest's TestContext (legacy/src-1.12, selftest/),
 * so the 1.12 cases port with type changes only. Positions are relative to the case's structure (y = 0 is its stone
 * floor, devices go at y = 1); {@link #at} returns absolute positions.
 */
public interface TestContext {
    ServerLevel level();

    /** 1.12 name of level() (the ported selftest cases use it). */
    default ServerLevel world() {
        return level();
    }

    BlockPos at(int dx, int dy, int dz);

    /** A fake player that records its chat and action-bar messages (where a device's message goes). */
    default ListeningPlayer listener() {
        return new ListeningPlayer(level());
    }

    /** The level's shared fake player (the same one each call: clear what you put in its hand). */
    default net.neoforged.neoforge.common.util.FakePlayer player() {
        return net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level());
    }

    /** Runs r with held in the fake player's main hand, then empties the hand (also when r throws). */
    default <T> T holding(net.minecraft.world.item.ItemStack held,
                          java.util.function.Function<net.neoforged.neoforge.common.util.FakePlayer, T> r) {
        var p = player();
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, held);
        try {
            return r.apply(p);
        } finally {
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        }
    }

    /** The node at the absolute position p, as the node manager has it (null when there is none). */
    default mods.eln.node.NodeBase nodeAt(BlockPos p) {
        return mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(p, level()));
    }

    /** The voxel node at p, as the node manager has it; null when there is none or it isn't a voxel node. */
    default mods.eln.node.voxel.VoxelNode voxelAt(BlockPos p) {
        return nodeAt(p) instanceof mods.eln.node.voxel.VoxelNode v ? v : null;
    }

    /**
     * The voxel node at p through its block entity, which caches the node it found (so after a reload it can differ
     * from {@link #voxelAt}); null when there is no voxel block entity or node.
     */
    default mods.eln.node.voxel.VoxelNode voxelByEntity(BlockPos p) {
        return level().getBlockEntity(p) instanceof mods.eln.node.voxel.VoxelNodeEntity e
            && e.getNode() instanceof mods.eln.node.voxel.VoxelNode v ? v : null;
    }

    /** The node at p saved and loaded again as a world load does ({@link Reload#node}); a reflection failure throws. */
    default Reload reload(BlockPos p) {
        try {
            return Reload.node(level(), p);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("reload: " + e);
        }
    }

    /**
     * Runs r with player p standing at at (its feet), looking along yaw and pitch, then puts it back where it was, looking
     * along 0, 0 (also when r throws): the fake player is the level's shared one.
     */
    default <T> T withPlayerAt(net.minecraft.server.level.ServerPlayer p, net.minecraft.world.phys.Vec3 at, float yaw, float pitch,
                               java.util.function.Supplier<T> r) {
        double x = p.getX(), y = p.getY(), z = p.getZ();
        float head = p.getYHeadRot();   // (its line of sight is its head's; a real player's follows its yaw every tick)
        p.snapTo(at.x, at.y, at.z, yaw, pitch);
        p.setYHeadRot(yaw);
        try {
            return r.get();
        } finally {
            p.snapTo(x, y, z, 0, 0);
            p.setYHeadRot(head);
        }
    }

    /** {@link #withPlayerAt} for a body without a result. */
    default void withPlayerAt(net.minecraft.server.level.ServerPlayer p, net.minecraft.world.phys.Vec3 at, float yaw, float pitch, Runnable r) {
        withPlayerAt(p, at, yaw, pitch, () -> {
            r.run();
            return null;
        });
    }

    /** Runs r with player p in game mode mode, then puts back the mode it had (also when r throws): the fake player is the
     *  level's shared one, and a mode left on it made other cases depend on the order they ran in. */
    default <T> T inGameMode(net.minecraft.server.level.ServerPlayer p, net.minecraft.world.level.GameType mode, java.util.function.Supplier<T> r) {
        var had = p.gameMode();
        p.setGameMode(mode);
        try {
            return r.get();
        } finally {
            p.setGameMode(had);
        }
    }

    /** {@link #inGameMode} for a body without a result. */
    default void inGameMode(net.minecraft.server.level.ServerPlayer p, net.minecraft.world.level.GameType mode, Runnable r) {
        inGameMode(p, mode, () -> {
            r.run();
            return null;
        });
    }

    /** No route on for p and nothing kept of its kit previews: the fake player is the level's shared one, so a case does this
     *  before its first click and when it is done. */
    default void forgetRoutes(net.minecraft.world.entity.player.Player p) {
        mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
        mods.eln.node.voxel.KitPreview.forget(p.getUUID());
    }

    /** The kit preview's line for player p aimed at hit, standing over it (as {@link #kitClick} stands it). */
    default String previewAt(net.minecraft.server.level.ServerPlayer p, mods.eln.node.voxel.KitSupply kit, BlockPos on,
                             net.minecraft.core.Direction face, net.minecraft.world.phys.Vec3 hit) {
        return withPlayerAt(p, hit.add(0, 0.5, 0), 0, 90, () -> mods.eln.node.voxel.KitPreview.previewForTests(p, kit, on, face, hit));
    }

    /**
     * A click with a kit (cable or pipe: RoutePlacer picks the kind's spec from the kit) as player p, standing
     * over the point clicked (a click must be within reach: CablePlacer.reachable), then put back where it was. Sneak:
     * the click takes back a waypoint or cancels. Returns whether the click was taken.
     */
    default boolean kitClick(net.minecraft.server.level.ServerPlayer p, mods.eln.node.voxel.KitSupply kit, BlockPos on,
                             net.minecraft.core.Direction face, net.minecraft.world.phys.Vec3 hit, boolean sneak) {
        return withPlayerAt(p, hit.add(0, 0.5, 0), 0, 90, () -> mods.eln.node.voxel.RoutePlacer.use(p, level(), on, face, kit, hit, sneak));
    }

    /**
     * A survival player named prefix_name, 1 block east of near: a plain mock player, as vanilla's
     * GameTestHelper.makeMockPlayer (NeoForge's fake players can't ride vehicles).
     */
    default net.minecraft.world.entity.player.Player mockPlayer(String prefix, String name, net.minecraft.world.entity.Entity near, double east) {
        var p = new net.minecraft.world.entity.player.Player(level(), new com.mojang.authlib.GameProfile(
            java.util.UUID.nameUUIDFromBytes(("eln-" + prefix + "-" + name).getBytes()), prefix + "_" + name)) {
            @Override
            public net.minecraft.world.level.GameType gameMode() {
                return net.minecraft.world.level.GameType.SURVIVAL;
            }

            @Override
            public boolean isClientAuthoritative() {
                return false;
            }
        };
        p.snapTo(near.getX() + east, near.getY(), near.getZ(), 0, 0);
        return p;
    }

    /** A new entity of this type (a vehicle, say) standing in the middle of block p, facing yaw. */
    default <T extends net.minecraft.world.entity.Entity> T spawn(net.minecraft.world.entity.EntityType<T> type, BlockPos p, float yaw) {
        T e = type.create(level(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        e.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, yaw, 0);
        level().addFreshEntity(e);
        return e;
    }

    /** The entity as it saves now (its tag as a chunk save writes it, without the id). */
    default net.minecraft.nbt.CompoundTag saved(net.minecraft.world.entity.Entity e) {
        var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, level().registryAccess());
        e.saveWithoutId(out);
        return out.buildResult();
    }

    /** Loads tag into e (as a chunk load or a command's data merge does: Entity.load). */
    default void load(net.minecraft.world.entity.Entity e, net.minecraft.nbt.CompoundTag tag) {
        e.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, level().registryAccess(), tag));
    }

    /** The item stacks lying within r blocks of p (copies), their entities taken away. */
    default java.util.List<net.minecraft.world.item.ItemStack> drops(BlockPos p, double r) {
        java.util.List<net.minecraft.world.item.ItemStack> out = new java.util.ArrayList<>();
        for (var e : level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(p).inflate(r))) {
            out.add(e.getItem().copy());
            e.discard();
        }
        return out;
    }

    /** {@link #kitClick} with one kit, sneaking as the player is (the kit item's own click). */
    default boolean kitClick(net.minecraft.server.level.ServerPlayer p, net.minecraft.world.item.ItemStack kit, BlockPos on,
                             net.minecraft.core.Direction face, net.minecraft.world.phys.Vec3 hit) {
        return kitClick(p, mods.eln.node.voxel.KitSupply.of(kit), on, face, hit, p.isSecondaryUseActive());
    }

    /** The middle of block p's top face: where a click on the floor lands. */
    static net.minecraft.world.phys.Vec3 top(BlockPos p) {
        return net.minecraft.world.phys.Vec3.atLowerCornerOf(p).add(0.5, 1, 0.5);
    }

    /** {@link #kitClick} on the middle of on's top face. */
    default boolean kitClick(net.minecraft.server.level.ServerPlayer p, mods.eln.node.voxel.KitSupply kit, BlockPos on, boolean sneak) {
        return kitClick(p, kit, on, net.minecraft.core.Direction.UP, top(on), sneak);
    }

    /**
     * The item in p's main hand used on a block, through the item's own click (ItemStack.useOn: what a right-click
     * runs once the block has passed it on): the block at on, its face, the point hit (world coordinates). p is not
     * moved, and a fake player has no eye (the pick is by the point: VoxelNode.eyeOf).
     */
    default net.minecraft.world.InteractionResult useOn(net.minecraft.world.entity.player.Player p, BlockPos on, net.minecraft.core.Direction face,
                                                        net.minecraft.world.phys.Vec3 hit) {
        return p.getMainHandItem().useOn(new net.minecraft.world.item.context.UseOnContext(p, net.minecraft.world.InteractionHand.MAIN_HAND,
            new net.minecraft.world.phys.BlockHitResult(hit, face, on, false)));
    }

    /**
     * A right-click on a block as the server runs it for p (ServerPlayerGameMode.useItemOn): the block's use first, then,
     * if the block passes it on or p sneaks with something in hand, the item's (useOn). The block at on, its face, the
     * point hit (world coordinates); p is not moved.
     */
    default net.minecraft.world.InteractionResult rightClick(net.minecraft.server.level.ServerPlayer p, BlockPos on, net.minecraft.core.Direction face,
                                                             net.minecraft.world.phys.Vec3 hit) {
        return p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND,
            new net.minecraft.world.phys.BlockHitResult(hit, face, on, false));
    }

    /** Put a stone block at the absolute position p (support for a device outside the floor). */
    void floor(BlockPos p);

    /**
     * The middle (y 200) of a forced chunk dx, dz blocks from here, loaded with the two chunks round it each way (a chunk
     * ticks once those are there, and the test server's ticks don't wait for them to be made). It stays forced: the case
     * lets go of it itself if it must (setChunkForced).
     */
    default BlockPos forcedChunkAt(int dx, int dz) {
        BlockPos o = at(dx, 0, dz);
        int cx = o.getX() >> 4, cz = o.getZ() >> 4;
        level().setChunkForced(cx, cz, true);
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) level().getChunk(cx + x, cz + z);
        return new BlockPos((cx << 4) + 8, 200, (cz << 4) + 8);
    }

    /** Stone from (x0, y0, z0) to (x1, y1, z1), both in it, relative to the structure. */
    default void fill(int x0, int y0, int z0, int x1, int y1, int z1) {
        for (BlockPos p : BlockPos.betweenClosed(at(x0, y0, z0), at(x1, y1, z1))) floor(p.immutable());
    }

    /** what, with devices placed into voxel blocks as on a server with voxel cables (ElnConfig [cables] convertOnLoad),
     *  the setting restored after. */
    default <T> T inVoxelBlocks(java.util.function.Supplier<T> what) {
        boolean conv = mods.eln.node.voxel.CableConverter.convertOnLoad;
        mods.eln.node.voxel.CableConverter.convertOnLoad = true;
        try {
            return what.get();
        } finally {
            mods.eln.node.voxel.CableConverter.convertOnLoad = conv;
        }
    }

    /** Lay a cable or pipe piece (any voxel part) in the block at the absolute position p; throws, saying where and why, if it doesn't fit. */
    default void place(BlockPos p, mods.eln.node.voxel.VoxelPart part) {
        String err = mods.eln.node.voxel.Laying.place(level(), p, part, null);
        if (err != null) throw new IllegalStateException(part.getClass().getSimpleName() + " at " + p.toShortString() + ": " + err);
    }

    /** Place a six-node device (1.12 id) at p on its floor face (as a player clicking the block below). */
    default mods.eln.node.six.SixNodeElement placeSix(int damage, BlockPos p) {
        return placeSix(damage, p, mods.eln.misc.Direction.YN);
    }

    /** Place a six-node device at p on face `side`; the block at p + side must be solid. */
    default mods.eln.node.six.SixNodeElement placeSix(int damage, BlockPos p, mods.eln.misc.Direction side) {
        mods.eln.node.six.SixNodeDescriptor d = mods.eln.Eln.sixNodeItem.getDescriptor(damage);
        if (d == null) throw new IllegalStateException("no six node descriptor " + damage);
        net.minecraft.server.level.ServerLevel level = level();
        net.minecraft.world.entity.player.Player player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        boolean ok = ((mods.eln.node.six.SixNodeItem) d.parentItem).placeAt(d.newItemStack(), player, level, p, side);
        if (!ok) throw new IllegalStateException("placing " + d.name + " at " + p + " on " + side + " failed: here "
            + level.getBlockState(p) + ", support " + level.getBlockState(p.relative(side.toEnumFacing())) + ", checkCanPlace "
            + d.checkCanPlace(new mods.eln.misc.Coordonate(p, level), side, mods.eln.misc.LRDU.Up));
        mods.eln.node.NodeBase node = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(p, level));
        if (!(node instanceof mods.eln.node.six.SixNode)) throw new IllegalStateException("no SixNode at " + p);
        return ((mods.eln.node.six.SixNode) node).getElement(side);
    }

    /**
     * A transparent node placed at p as a player looking along yaw places it (degrees: 270 faces it west, XN; a multiblock
     * grows from there), or null if it doesn't fit. The fake player turns back afterwards.
     */
    default mods.eln.node.transparent.TransparentNodeElement placeByPlayer(int damage, BlockPos p, float yaw) {
        mods.eln.node.transparent.TransparentNodeDescriptor d = mods.eln.Eln.transparentNodeItem.getDescriptor(damage);
        if (d == null) throw new IllegalStateException("no transparent node descriptor " + damage);
        net.minecraft.server.level.ServerLevel level = level();
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        float y0 = player.getYRot();
        player.setYRot(yaw);
        try {
            var node = ((mods.eln.node.transparent.TransparentNodeItem) d.parentItem).placeAt(d.newItemStack(), player, level, p, mods.eln.misc.Direction.YN);
            return node == null ? null : node.element;
        } finally {
            player.setYRot(y0);
        }
    }

    /**
     * Place a transparent-node device as a player clicking the top of the block below p (front from the fake player's
     * view, like 1.12; placeByPlayer at its yaw). The node lands at p + the descriptor's spawn delta; use
     * element.node.coordonate. Throws, saying why, if it doesn't fit.
     */
    default mods.eln.node.transparent.TransparentNodeElement placeTransparent(int damage, BlockPos p) {
        var e = placeByPlayer(damage, p, net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level()).getYRot());
        if (e == null) {
            mods.eln.node.transparent.TransparentNodeDescriptor d = mods.eln.Eln.transparentNodeItem.getDescriptor(damage);
            net.minecraft.server.level.ServerLevel level = level();
            mods.eln.misc.Direction front = d.getFrontFromPlace(mods.eln.misc.Direction.YN, net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level));
            throw new IllegalStateException("placing " + d.name + " at " + p + " failed: here " + level.getBlockState(p)
                + ", checkCanPlace " + d.checkCanPlace(new mods.eln.misc.Coordonate(p, level), front));
        }
        return e;
    }

    /** Bytes for an element's networkUnserialize (the GUI packet path). */
    default java.io.DataInputStream stream(Writer writer) {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try {
            writer.write(new java.io.DataOutputStream(bos));
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        return new java.io.DataInputStream(new java.io.ByteArrayInputStream(bos.toByteArray()));
    }

    interface Writer {
        void write(java.io.DataOutputStream out) throws java.io.IOException;
    }

    /** Set an Electrical (or Signal) Source to u volts through its GUI packet. */
    default void setVolts(mods.eln.node.six.SixNodeElement source, double u) {
        source.networkUnserialize(stream(out -> {
            out.writeByte(mods.eln.sixnode.electricalsource.ElectricalSourceElement.setVoltageId);
            out.writeFloat((float) u);
        }));
    }

    /** Place an Electrical (or Signal) Source (six-node id damage) at p on its floor, at u volts. */
    default mods.eln.sixnode.electricalsource.ElectricalSourceElement source(int damage, BlockPos p, double u) {
        var s = (mods.eln.sixnode.electricalsource.ElectricalSourceElement) placeSix(damage, p);
        setVolts(s, u);
        return s;
    }

    /**
     * load held at u volts by a bare source in the simulation (no block). The case takes it out again when it is done
     * (Eln.simulator.removeElectricalComponent).
     */
    static mods.eln.sim.mna.component.VoltageSource hold(mods.eln.sim.ElectricalLoad load, double u) {
        var s = new mods.eln.sim.mna.component.VoltageSource("test", load, null).setU(u);
        mods.eln.Eln.simulator.addElectricalComponent(s);
        return s;
    }

    /** A field read by reflection, searched up the class chain (for state a device keeps private). */
    @SuppressWarnings("unchecked")
    static <T> T field(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return (T) f.get(o);
            } catch (NoSuchFieldException ignored) {
                // superclass
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }
        throw new IllegalStateException("no field " + name + " in " + o.getClass());
    }

    /** Runs r ticks from now, as the test's own measure runs (outside the simulator's tick: a node may be reloaded). */
    default void after(int ticks, Runnable r) {
        throw new UnsupportedOperationException("this context can't schedule (only game tests can)");
    }

    /** p on every slow tick from now until the case is measured (or its build throws): taken out again by the harness. */
    default void watch(mods.eln.sim.IProcess p) {
        throw new UnsupportedOperationException("this context can't watch (only game tests can)");
    }

    void line(String text);

    void check(String what, boolean ok, String detail);

    /** PASS when |measured - expected| <= 1% of |expected|. */
    void checkValue(String what, double measured, double expected);
}
