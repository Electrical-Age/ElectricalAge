package mods.eln.robotics.bogie;

import mods.eln.bus.BusPort;
import mods.eln.compat.jade.ProbeLines;
import mods.eln.i18n.I18N;
import mods.eln.misc.Utils;
import mods.eln.robotics.Robotics;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.module.ModuleType;
import mods.eln.robotics.module.RobotModule;
import mods.eln.robotics.module.RobotModuleItem;
import mods.eln.robotics.module.RobotModules;
import mods.eln.robotics.module.RobotModulesPayload;
import mods.eln.robotics.module.RobotPart;
import mods.eln.robotics.module.SawJob;
import mods.eln.misc.TreeWalk;
import mods.eln.robotics.mixin.ServerLevelParts;
import mods.eln.robotics.motion.Footprint;
import mods.eln.robotics.motion.MotionFollower;
import mods.eln.robotics.motion.Pose;
import mods.eln.robotics.motion.RobotMotion;
import mods.eln.robotics.rail.RailGraph;
import mods.eln.robotics.rail.RailGraphData;
import mods.eln.robotics.rail.RailNet;
import mods.eln.robotics.rail.RobotRailBlock;
import mods.eln.server.PlayerKeys;
import mods.eln.node.BuildRights;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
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
 * <p>
 * Its modules (RobotModules) are parts of it: one RobotPart each, in the level's own table of parts for as long as it is
 * bolted on, so that it can be clicked and nothing is built where it is. Clients are told of them, and of the parts' ids.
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
    /** From how far off a crate of its stays open (blocks). */
    private static final double REACH = 8;
    /** How far off it is still drawn (blocks): vanilla would stop at 58 for one its size. */
    private static final double SEEN = 256;

    private RobotDriver driver = RobotDriver.at(BlockPos.ZERO, Direction.NORTH);
    public final RobotCommands commands = new RobotCommands(this);
    /** What is bolted onto it. Change them only through attach, takeOff and follow. */
    public RobotModules modules = new RobotModules();
    private RobotPart[] parts = {};
    /** Where the parts were last put; null: anew. */
    private @Nullable Pose placed;
    private double placedMast;
    private boolean settled;
    /** The tree it is felling, and how the last one came out, till that is told. */
    private @Nullable SawJob job;
    private @Nullable Result jobEnded;
    /** Client: how far its saws are out, 0 to 1, and a tick ago. */
    private float blade, bladeWas;
    private long clock;
    private long lastGameTime = Long.MIN_VALUE;
    /** After so many ticks without one of its own, what came on the bus meanwhile is old (in slowed time a few are normal). */
    private static final int OLD = 20;
    /** Who put it there. */
    private @Nullable UUID owner;
    /** What a hit does at least, and the ticks one point of it takes to heal: three break it, unhurried too, and never two of a bare hand's. */
    private static final float FIST = 1.9f;
    private static final int HEAL = 4;
    /** Client: its motion as the server tells it. */
    private @Nullable MotionFollower shown;
    /** ... and how far its mast was out a tick ago. */
    private double mastWas;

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
        double mast = mast();
        if (parts.length == 0) return;
        if (p.equals(placed) && mast == placedMast) {
            if (!settled) for (RobotPart q : parts) q.setOldPosAndRot();   // (it stands: nothing between two places)
            settled = true;
            return;
        }
        settled = false;
        placed = p;
        placedMast = mast;
        for (RobotPart q : parts) q.place(p, mast);
    }

    /** How far its mast is out, blocks. */
    public double mast() {
        return shown != null ? shown.mast() : driver.motion().mast(clock);
    }

    /** ... as drawn, this far through a tick. */
    public double mast(float partial) {
        return mastWas + (mast() - mastWas) * partial;
    }

    // ---- its work

    public @Nullable SawJob job() {
        return job;
    }

    /** On its way, or at work: nothing else may begin. */
    public boolean busy() {
        return !driver.idle() || job != null;
    }

    /** How the last thing it did came out, if nobody was told yet (RobotDriver.untold). */
    @Nullable Result untold() {
        return jobEnded != null ? jobEnded : driver.untold();
    }

    /** ... once. */
    @Nullable Result ended() {
        Result r = jobEnded;
        jobEnded = null;
        return r != null ? r : driver.ended();
    }

    /** Fell the tree in front of a saw of its, for this player: OK: it has begun. A trunk goes before leaves. */
    Result saw(UUID who) {
        boolean any = false;
        BlockPos leaves = null;
        Result no = Result.NOTHING_THERE;
        for (RobotModule m : modules.all()) {
            if (m.type != ModuleType.SAW) continue;
            any = true;
            BlockPos at = cell(m).relative(RobotModules.toWorld(m.facing(), facing()));
            if (!ticks(server(), at)) no = Result.UNLOADED_EDGE;
            else if (timeStops.test(level(), at)) no = Result.STASIS;
            else if (level().getBlockState(at).is(net.minecraft.tags.BlockTags.LOGS)) {
                job = SawJob.at(at, who);
                return Result.OK;
            } else if (leaves == null && TreeWalk.isTree(level().getBlockState(at))) leaves = at;
        }
        if (leaves != null) {
            job = SawJob.at(leaves, who);
            return Result.OK;
        }
        return any ? no : Result.INVALID;
    }

    void stopJob() {
        if (job != null) jobEnded = Result.STOPPED;
        job = null;
    }

    /** Client: how far its saws are out, this far through a tick. */
    public float blade(float partial) {
        return bladeWas + (blade - bladeWas) * partial;
    }

    // ---- its modules

    /** The block this one of its is in, at rest. */
    private BlockPos cell(RobotModule m) {
        Vec3i at = m == modules.tip() ? m.at.relative(modules.mast().facing(), driver.motion().mast()) : m.at;
        return rail().offset(Footprint.turned(at, facing()));
    }

    @Override
    public boolean isMultipartEntity() {
        return parts.length > 0;
    }

    /** One for each module. */
    @Override
    public PartEntity<?>[] getParts() {
        return parts;
    }

    /** Its modules are others now: so are its parts, here and in the level (which asks for them itself only as it adds or drops the robot). */
    private void setParts() {
        RobotPart[] was = parts;
        placed = null;
        parts = modules.all().stream().map(m -> Arrays.stream(was).filter(q -> q.module == m).findFirst().orElseGet(() -> {
            RobotPart q = new RobotPart(this, m);
            if (m.crate() != null) m.crate().near = p -> !isRemoved() && p.level() == level() && modules.get(m.at) == m && q.distanceToSqr(p) < REACH * REACH;
            return q;
        })).toArray(RobotPart[]::new);
        if (level().getEntity(getId()) != this) return;   // (not isAddedToLevel: that stays false after its chunk was hidden and shown again)
        if (level() instanceof ServerLevel l) {
            var all = ((ServerLevelParts) l).eln$parts();
            for (RobotPart q : was) all.remove(q.getId());
            for (RobotPart q : parts) all.put(q.getId(), q);
        } else {
            @SuppressWarnings("unchecked") var all = (Collection<PartEntity<?>>) level().dragonParts();
            all.removeAll(List.of(was));
            all.addAll(List.of(parts));
        }
    }

    private RobotModulesPayload modulesPayload() {
        return new RobotModulesPayload(getId(), Arrays.stream(parts).map(q -> new RobotModulesPayload.Entry(q.module.at, q.module.type, q.module.facing(), q.getId())).toList());
    }

    /** Server: they changed: parts, and word to the clients. */
    private void changedModules() {
        setParts();
        place(driver.motion().pose(clock));
        PacketDistributor.sendToPlayersTrackingEntity(this, modulesPayload());
    }

    /** Client: its modules as the server tells them. */
    public void follow(RobotModulesPayload p) {
        modules = RobotModulesPayload.modules(p);
        setParts();
        for (int i = 0; i < parts.length; i++) parts[i].setId(p.modules().get(i).partId());
        if (shown != null) place(shown.pose());
    }

    /** Bolt this onto that side (in the world) of the module at `on` (the core: 0). Null: done; else why not. */
    public @Nullable String attach(@Nullable ServerPlayer by, ItemStack held, ModuleType type, Vec3i on, Direction side) {
        if (busy()) return I18N.tr("Stop the robot first");
        int mast = driver.motion().mast();
        RobotModules.Refusal no = modules.refuses(type, on, RobotModules.toRobot(side, facing()));
        if (no != null) return RobotText.of(no);
        RobotModule m = modules.put(type, on, RobotModules.toRobot(side, facing()));
        var cells = footprint(mast).at(rail(), facing());
        Result r = clear(cells);
        if (r == Result.OK && !claim(cells)) r = Result.BLOCKED;
        boolean may = r == Result.OK && (by == null || BuildRights.ask(by, server(), cell(m), mods.eln.misc.Direction.fromEnumFacing(side).getInverse(), held));
        if (!may) {
            modules.take(m);
            claim(footprint(mast).at(rail(), facing()));
            return RobotText.of(r);   // (none: whoever holds that place has said so)
        }
        changedModules();
        return null;
    }

    /** Take this off; it and what it holds fall there. Null: done; else why not. */
    public @Nullable String takeOff(RobotModule m) {
        if (busy()) return I18N.tr("Stop the robot first");
        RobotModules.Refusal no = modules.keeps(m);
        if (no != null) return RobotText.of(no);
        if (m.type == ModuleType.MAST && driver.motion().mast() > 0) return I18N.tr("Retract the mast first");
        Vec3 at = Arrays.stream(parts).filter(q -> q.module == m).findFirst().map(Entity::position).orElse(position());
        modules.take(m);
        claim(footprint(driver.motion().mast()).at(rail(), facing()));
        drop(m, at, true);
        changedModules();
        return null;
    }

    private void drop(RobotModule m, Vec3 at, boolean itself) {
        if (itself) Containers.dropItemStack(level(), at.x, at.y, at.z, new ItemStack(m.type.item()));
        if (m.crate() != null) for (ItemStack s : m.crate().removeAllItems()) Containers.dropItemStack(level(), at.x, at.y, at.z, s);
    }

    /** Gone for good: what its crates hold falls, as a chest's does. */
    @Override
    public void remove(RemovalReason reason) {
        if (reason.shouldDestroy() && !isRemoved() && level() instanceof ServerLevel) for (RobotPart q : parts) drop(q.module, q.position(), false);
        super.remove(reason);
    }

    /** Broken: its modules fall too. */
    @Override
    protected void destroy(ServerLevel level, DamageSource source) {
        if (level.getGameRules().get(GameRules.ENTITY_DROPS)) for (RobotPart q : parts) drop(q.module, q.position(), true);
        super.destroy(level, source);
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

    /** Does it stand on this rail, with nothing left to do? */
    public boolean restsOn(BlockPos rail) {
        return !isRemoved() && driver.idle() && rail().equals(rail);
    }

    /** What its crates hold. */
    public List<RobotModule.Crate> crates() {
        return modules.all().stream().map(RobotModule::crate).filter(java.util.Objects::nonNull).toList();
    }

    public boolean onRail() {
        return RailGraphData.get(server()).graph.get(rail()) != null;
    }

    @Override
    public Footprint footprint(int mast) {
        return modules.footprint(mast);
    }

    @Override
    public Result mast(BlockPos at, Direction facing, int from, int to) {
        if (modules.mast() == null || to < 0 || to > RobotModules.MAST_REACH) return Result.INVALID;
        return to < from ? Result.OK : clear(footprint(to).at(at, facing));
    }

    @Override
    public double mastForce(boolean out) {
        return modules.mastForce(out);
    }

    @Override
    public double massKg() {
        return CORE_KG + modules.massKg();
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

    /** Is this loaded, and do things tick there? */
    public static boolean ticks(ServerLevel l, BlockPos p) {
        return l.isLoaded(p) && l.isPositionEntityTicking(p);
    }

    /** May it be in these blocks: each where things tick and time runs, with nothing solid but rails in it? */
    private Result clear(Collection<BlockPos> cells) {
        ServerLevel l = server();
        for (BlockPos p : cells) {
            if (!ticks(l, p)) return Result.UNLOADED_EDGE;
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
        if (getDamage() > 0 && tickCount % HEAL == 0) setDamage(getDamage() - 1);
        if (level() instanceof ServerLevel l) serverTick(l);
        else if (shown != null) {
            mastWas = shown.mast();
            shown.tick();
            bladeWas = blade;
            blade = net.minecraft.util.Mth.approach(blade, shownState() == Protocol.State.WORKING ? 1 : 0, 0.25f);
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
        if (job != null) {
            Result r = job.tick(this);
            if (r != null) {
                job = null;
                jobEnded = r;
            }
        }
        clock++;
        place(driver.motion().pose(clock));
        entityData.set(STATE, commands.state().ordinal());
        if (changed || !driver.idle() && clock % MotionFollower.WORD == 0) tellMotion();
    }

    private void tellMotion() {
        PacketDistributor.sendToPlayersTrackingEntity(this, RobotMotionPayload.of(getId(), driver.motion(), clock));
    }

    /** Client: a motion from the server. */
    void follow(RobotMotionPayload p) {
        if (shown != null) {
            shown.hear(p.motion(), p.now());
            return;
        }
        shown = new MotionFollower(p.motion(), p.now());
        mastWas = shown.mast();
        place(shown.pose());
        setOldPosAndRot();
    }

    @Override
    public void sendPairingData(ServerPlayer player, Consumer<CustomPacketPayload> bundle) {
        super.sendPairingData(player, bundle);
        bundle.accept(RobotMotionPayload.of(getId(), driver.motion(), clock));
        if (parts.length > 0) bundle.accept(modulesPayload());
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
        modules.save(out.childrenList("modules"));
        out.storeNullable("job", SawJob.CODEC, job);
        if (jobEnded != null) out.putInt("job_ended", jobEnded.id);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        clock = in.getLongOr("clock", 0);
        in.read("driver", RobotDriver.CODEC).ifPresentOrElse(d -> driver = d, () -> driver = RobotDriver.at(blockPosition(), getDirection()));   // (summoned)
        owner = in.read("owner", UUIDUtil.CODEC).orElse(null);
        commands.load(in.childOrEmpty("commands"));
        modules.load(in.childrenListOrEmpty("modules"));
        job = in.read("job", SawJob.CODEC).orElse(null);
        jobEnded = in.getInt("job_ended").map(Result::byId).orElse(null);
        if (modules.mast() == null && driver.motion().mast() > 0) driver = RobotDriver.at(rail(), facing());   // (a mast this version doesn't know)
        if (level() instanceof ServerLevel l && l.getEntity(getId()) == this) {   // (/data on one that is there)
            changedModules();
            tellMotion();
        }
        else setParts();
        place(driver.motion().pose(clock));
        setOldPosAndRot();
    }

    // ---- looking at it, using it, hitting it

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < SEEN * SEEN;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 at) {
        return use(player, hand, null, RobotPart.side(at.x, at.y - SIZE / 2, at.z));
    }

    /**
     * Used, on its core (null) or a part of it, on that side (in the world): its screen, or what a crate holds; sneak-used
     * with a pendant: that one is its own now. A module in hand goes on there; a wrench turns the one there, sneaking takes it off.
     */
    public InteractionResult use(Player player, InteractionHand hand, @Nullable RobotPart on, Direction side) {
        ItemStack held = player.getItemInHand(hand);
        boolean build = player.mayBuild();
        if (build && held.getItem() instanceof RobotModuleItem item) {
            if (player instanceof ServerPlayer p) {
                String no = attach(p, held, item.type, on == null ? Vec3i.ZERO : on.module.at, side);
                if (no == null) {
                    held.consume(1, p);
                    level().playSound(null, blockPosition(), SoundEvents.METAL_PLACE, SoundSource.NEUTRAL, 1, 1);
                } else if (!no.isEmpty()) p.sendOverlayMessage(Component.literal(no));
            }
            return InteractionResult.SUCCESS;
        }
        if (build && on != null && PlayerKeys.usingWrench(player)) {
            if (player instanceof ServerPlayer p) {
                String no = null;
                if (player.isSecondaryUseActive()) no = takeOff(on.module);
                else if (busy()) no = I18N.tr("Stop the robot first");
                else if (modules.turn(on.module)) changedModules();
                else no = on.module.type == ModuleType.SAW ? RobotText.of(RobotModules.Refusal.SAW_WAY) : I18N.tr("Sneak to remove");
                if (no != null) p.sendOverlayMessage(Component.literal(no));
                else level().playSound(null, blockPosition(), SoundEvents.METAL_PLACE, SoundSource.NEUTRAL, 1, 1);
            }
            return InteractionResult.SUCCESS;
        }
        boolean pendant = held.getItem() instanceof RobotPendantItem;
        if (player.isSecondaryUseActive() && !pendant) return InteractionResult.PASS;
        if (player instanceof ServerPlayer p) {
            if (player.isSecondaryUseActive()) {
                RobotPendantItem.bind(held, this);
                p.sendOverlayMessage(Component.literal(I18N.tr("Bound to %1$", getDisplayName().getString())));
            } else if (on != null && on.module.crate() != null && !pendant)
                p.openMenu(new SimpleMenuProvider((id, inv, q) -> ChestMenu.threeRows(id, inv, on.module.crate()), new ItemStack(on.module.type.item()).getHoverName()));
            else RobotMenu.open(p, this, false);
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
            .detail(I18N.tr("Facing"), facing().getSerializedName()).detail(I18N.tr("Mass"), Math.round(massKg()) + " kg");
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
