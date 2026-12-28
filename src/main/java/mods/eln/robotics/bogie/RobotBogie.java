package mods.eln.robotics.bogie;

import mods.eln.bus.BusPort;
import mods.eln.compat.jade.ProbeLines;
import mods.eln.i18n.I18N;
import mods.eln.misc.Utils;
import mods.eln.robotics.Robotics;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.motion.Drive;
import mods.eln.robotics.motion.Footprint;
import mods.eln.robotics.motion.MotionFollower;
import mods.eln.robotics.motion.Pose;
import mods.eln.robotics.motion.RobotMotion;
import mods.eln.robotics.rail.RailGraph;
import mods.eln.robotics.rail.RailGraphData;
import mods.eln.robotics.rail.RailNet;
import mods.eln.robotics.rail.RobotRailBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * A robot on its rails: an entity that is saved, always upright, and moved only by its RobotDriver. The server's word is
 * the motion (RobotMotion), a pure function of the robot's own clock; each client runs the last one it was sent at the pace
 * the server's clock has (MotionFollower). Vanilla's position sync is off both ways: no update interval, and the client swallows any position packet.
 * <p>
 * Out of a loaded chunk, or where nothing ticks, it stands still in time: it keeps its places (RailGraphData) and leaves
 * the bus. Only a player can break it.
 */
public class RobotBogie extends VehicleEntity implements RailNet.Member, RobotDriver.Ground {
    /** Its core's size (m), about the middle of its rail's block. */
    public static final float SIZE = 0.9f;
    /** The core's mass, kg. */
    public static final double CORE_KG = 200;
    /** Has time stopped here (Stasis sets it)? A robot won't go in. One it stops around isn't ticked, there or on a client. */
    public static volatile BiPredicate<Level, BlockPos> timeStops = (l, p) -> false;

    /** Its state (Protocol.State's ordinal), for its lamp. */
    private static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(RobotBogie.class, EntityDataSerializers.INT);
    /** How far off it is still drawn (blocks): vanilla would stop at 58 for one its size. */
    private static final double SEEN = 256;

    private RobotDriver driver = RobotDriver.at(BlockPos.ZERO, Direction.NORTH);
    public final RobotCommands commands = new RobotCommands(this);
    private long clock;
    private long lastGameTime = Long.MIN_VALUE;
    /** After so many ticks without one of its own, what came on the bus meanwhile is old (in slowed time a few are normal). */
    private static final int OLD = 20;
    /** Who put it there. */
    private @Nullable UUID owner;
    /** What a hit does at least: three break it, unhurried too (vanilla heals a bare hand's in half a second). */
    private static final float FIST = 2.5f;
    /** Client: its motion as the server tells it. */
    private @Nullable MotionFollower shown;

    public RobotBogie(EntityType<? extends RobotBogie> type, Level level) {
        super(type, level);
        setNoGravity(true);
        blocksBuilding = false;   // (the blocks it takes up are its rail's)
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(STATE, 0);
    }

    /** What its lamp shows. */
    public Protocol.State shownState() {
        return Protocol.State.values()[entityData.get(STATE)];
    }

    /** Stand on this rail. */
    public void standOn(BlockPos rail, Direction facing) {
        driver = RobotDriver.at(rail, facing);
        clock = 0;
        place(driver.motion().pose(0));
        setOldPosAndRot();
    }

    public RobotDriver driver() {
        return driver;
    }

    long clock() {
        return clock;
    }

    ServerLevel server() {
        return (ServerLevel) level();
    }

    public @Nullable UUID owner() {
        return owner;
    }

    public void setOwner(@Nullable UUID u) {
        owner = u;
    }

    private void place(Pose p) {
        setPos(p.x(), p.y() - SIZE / 2, p.z());
        setYRot(p.yaw());
    }

    // ---- what it is on

    @Override
    public BlockPos rail() {
        return driver.rail(clock);
    }

    @Override
    public BusPort port() {
        return commands.port;
    }

    /** The way it faces (in a turn, the way it did before). */
    public Direction facing() {
        return driver.motion().facing();
    }

    public boolean onRail() {
        return RailGraphData.get(server()).graph.get(rail()) != null;
    }

    @Override
    public Footprint footprint(int mast) {
        return Footprint.CORE;
    }

    @Override
    public Result mast(BlockPos at, Direction facing, int from, int to) {
        return Result.INVALID;
    }

    @Override
    public double mastForce(boolean out) {
        return 0;
    }

    @Override
    public double massKg() {
        return CORE_KG;
    }

    @Override
    public double supply(BlockPos rail) {
        return RailNet.of(server()).supply(rail);
    }

    @Override
    public double take(BlockPos rail, double joules) {
        return RailNet.of(server()).take(rail, joules);
    }

    @Override
    public double grant(BlockPos rail, double joules) {
        return RailNet.of(server()).grant(rail, joules);
    }

    @Override
    public boolean claim(Collection<BlockPos> cells) {
        return RailGraphData.get(server()).claim(server(), getUUID(), cells);
    }

    @Override
    public Result next(BlockPos from, Direction way, Direction facing) {
        ServerLevel l = server();
        RailGraphData data = RailGraphData.get(l);
        BlockPos to = from.relative(way);
        data.look(l, from);
        data.look(l, to);
        if (!data.graph.joined(from, way)) return Result.NO_RAIL;
        return clear(footprint(driver.motion().mast()).at(to, facing));
    }

    @Override
    public Result turn(BlockPos at, Direction facing, boolean clockwise) {
        return clear(footprint(driver.motion().mast()).turning(at, facing, clockwise));
    }

    /** May it be in these blocks: each where things tick and time runs, with nothing solid but rails in it? */
    private Result clear(Collection<BlockPos> cells) {
        ServerLevel l = server();
        for (BlockPos p : cells) {
            if (!l.isLoaded(p) || !l.isPositionEntityTicking(p)) return Result.UNLOADED_EDGE;
            if (timeStops.test(l, p)) return Result.STASIS;
            BlockState s = l.getBlockState(p);
            if (!(s.getBlock() instanceof RobotRailBlock) && !s.getCollisionShape(l, p).isEmpty()) return Result.BLOCKED;
        }
        return RailGraphData.get(l).blocker(l, getUUID(), cells) == null ? Result.OK : Result.BLOCKED;
    }

    // ---- the tick

    @Override
    public void tick() {
        // no physics, no vanilla motion: only its motion moves it
        if (getHurtTime() > 0) setHurtTime(getHurtTime() - 1);
        if (getDamage() > 0) setDamage(getDamage() - 1);
        if (level() instanceof ServerLevel l) serverTick(l);
        else if (shown != null) {
            shown.tick();
            place(shown.pose());   // (drawn between here and where the last tick had it, as any entity)
        }
    }

    private void serverTick(ServerLevel l) {
        // (a field of faster time ticks entities several times in a game tick; its feeder pays by the game tick)
        long now = l.getGameTime();
        if (now == lastGameTime) return;
        if (now > lastGameTime + OLD) commands.flush();
        lastGameTime = now;
        RailNet.of(l).join(this);   // (a chunk hidden and shown again takes its entities off the level, but doesn't say it adds them)
        commands.settle();   // (a tick after its answer, so that whoever asked is waiting for the end by then)
        commands.serve();
        boolean changed = driver.tick(clock, this);
        clock++;
        place(driver.motion().pose(clock));
        entityData.set(STATE, commands.state().ordinal());
        if (changed || !driver.idle() && clock % MotionFollower.WORD == 0) PacketDistributor.sendToPlayersTrackingEntity(this, RobotMotionPayload.of(getId(), driver.motion(), clock));
    }

    /** Client: a motion from the server. */
    void follow(RobotMotionPayload p) {
        if (shown != null) {
            shown.hear(p.motion(), p.now());
            return;
        }
        shown = new MotionFollower(p.motion(), p.now());
        place(shown.pose());
        setOldPosAndRot();
    }

    @Override
    public void sendPairingData(ServerPlayer player, Consumer<CustomPacketPayload> bundle) {
        super.sendPairingData(player, bundle);
        bundle.accept(RobotMotionPayload.of(getId(), driver.motion(), clock));
    }

    /** Position packets do nothing: its motion places it. */
    @Override
    protected InterpolationHandler createInterpolationHandler() {
        return new InterpolationHandler.NoOpInterpolationHandler() {
            @Override
            public boolean interpolateTo(@Nullable PositionPath position, float yRot, float xRot, boolean hasRotation) {
                return true;
            }
        };
    }

    // ---- coming and going

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!(level() instanceof ServerLevel l)) return;
        RailNet.of(l).join(this);
        claim(driver.cells(clock, this::footprint));   // (another robot there, in a restored chunk: it keeps the place, and this one can't move)
    }

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        if (!(level() instanceof ServerLevel l)) return;
        RailNet.of(l).leave(this);
        if (getRemovalReason() != null && getRemovalReason().shouldDestroy()) RailGraphData.get(l).release(getUUID());
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        out.store("driver", RobotDriver.CODEC, driver);
        out.putLong("clock", clock);
        out.storeNullable("owner", UUIDUtil.CODEC, owner);
        commands.save(out.child("commands"));
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        clock = in.getLongOr("clock", 0);
        in.read("driver", RobotDriver.CODEC).ifPresentOrElse(d -> driver = d, () -> driver = RobotDriver.at(blockPosition(), getDirection()));   // (summoned)
        owner = in.read("owner", UUIDUtil.CODEC).orElse(null);
        commands.load(in.childOrEmpty("commands"));
        place(driver.motion().pose(clock));
        setOldPosAndRot();
    }

    // ---- looking at it, using it, hitting it

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < SEEN * SEEN;
    }

    /** Used: its screen; sneak-used with a pendant: that one is its own now. */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 at) {
        ItemStack held = player.getItemInHand(hand);
        boolean pendant = held.getItem() instanceof RobotPendantItem;
        if (player.isSecondaryUseActive() && !pendant) return super.interact(player, hand, at);
        if (player instanceof ServerPlayer p) {
            if (player.isSecondaryUseActive()) {
                RobotPendantItem.bind(held, this);
                p.sendOverlayMessage(Component.literal(I18N.tr("Bound to %1$", getDisplayName().getString())));
            } else RobotMenu.open(p, this, false);
        }
        return InteractionResult.SUCCESS;
    }

    /** What a probe reads (Jade). */
    public Map<String, String> waila() {
        ProbeLines l = ProbeLines.of().headline(I18N.tr("State"), RobotText.of(commands.state()));
        if (commands.fault() != Result.OK) l.headline(I18N.tr("Reason"), RobotText.fault(commands.fault(), supply(rail())));
        l.headline(I18N.tr("Supply"), Utils.plotPercent(supply(rail())));
        int a = commands.port.address();
        return l.headline(I18N.tr("Address"), a == 0 ? I18N.tr("None") : String.valueOf(a)).detail(I18N.tr("Position"), rail().toShortString())
            .detail(I18N.tr("Facing"), facing().getSerializedName());
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        return source.getEntity() instanceof Player && super.hurtServer(level, source, Math.max(damage, FIST));
    }

    @Override
    protected Item getDropItem() {
        return Robotics.ROBOT_BOGIE_ITEM.get();
    }

    @Override
    public ItemStack getPickResult() {
        return new ItemStack(getDropItem());
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canUsePortal(boolean ignorePassenger) {
        return false;
    }

    /** Its rails are in this level. */
    @Override
    public @Nullable Entity teleport(TeleportTransition to) {
        return to.newLevel() == level() ? super.teleport(to) : null;
    }
}
