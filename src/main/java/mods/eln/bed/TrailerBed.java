package mods.eln.bed;

import dev.ryanhcode.sable.companion.math.Pose3d;
import mods.eln.Eln;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * A test of a trailer's bed (board #122), not a feature: a deck standing at any angle, whose blocks are real ones in a plot
 * (PlotGrid). It keeps the plot loaded and shows it to whoever sees the bed. `/summon eln:trailer_bed ~ ~ ~ {Rotation:[33f,0f]}`.
 */
public final class TrailerBed extends Entity {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, Eln.MODID);
    public static final DeferredHolder<EntityType<?>, EntityType<TrailerBed>> TYPE = TYPES.register("trailer_bed",
        () -> EntityType.Builder.<TrailerBed>of(TrailerBed::new, MobCategory.MISC).sized(0.5f, 0.5f).noLootTable().fireImmune()
            .clientTrackingRange(6).updateInterval(2)
            .build(ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(Eln.MODID, "trailer_bed"))));

    private static final DeferredRegister<TicketType> TICKETS = DeferredRegister.create(Registries.TICKET_TYPE, Eln.MODID);
    /** Keeps a plot's chunk ticking while its trailer is loaded: a little longer than it is renewed. */
    private static final DeferredHolder<TicketType, TicketType> TICKET = TICKETS.register("plot", () -> new TicketType(60, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION));
    private static final EntityDataAccessor<Integer> PLOT = SynchedEntityData.defineId(TrailerBed.class, EntityDataSerializers.INT);
    /** Players who see the bed, and those of them who have its plot. */
    private final Set<ServerPlayer> watching = new HashSet<>(), shown = new HashSet<>();
    private @Nullable Bed bed;
    private boolean ticket;
    /** (Not a set: entities are equal by their id, and after a reconnect a bed's new entity has its old one's.) */
    private static final java.util.List<TrailerBed> LOADED = new java.util.concurrent.CopyOnWriteArrayList<>();

    public TrailerBed(EntityType<? extends TrailerBed> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
        TICKETS.register(modBus);
        Plots.register(modBus);
        PlotArrivals.register();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class, e -> {
            followAll(e.getLevel());
        });
        // (a client that leaves a server doesn't take its entities out of the level first)
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.level.LevelEvent.Unload.class, e -> {
            LOADED.removeIf(b -> b.level() == e.getLevel());
            if (e.getLevel().isClientSide()) Beds.CLIENT.clear();
        });
    }

    /** Each tick of a level (and GameTests). */
    public static void followAll(Level l) {
        for (TrailerBed b : LOADED) if (b.level() == l) b.follow();
        if (l instanceof ServerLevel s) PlotArrivals.putOut(s);
    }

    /** Its bed, once it has one. */
    public @Nullable Bed bed() {
        return bed;
    }

    private Pose3d pose(int plot) {
        return Bed.pose(plot, position(), getYRot(), getXRot());
    }

    /** Each tick of its level, not its own: a mod that stops an entity's time must not lose its blocks their place. */
    private void follow() {
        if (level() instanceof ServerLevel l) serverTick(l);
        else clientTick();
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        LOADED.add(this);
    }

    private void clientTick() {
        int plot = entityData.get(PLOT);
        if (plot < 0) return;
        if (bed == null) {
            bed = new Bed(plot, getUUID(), pose(plot));
            bed.drawn = t -> Bed.pose(plot, getPosition(t), getYRot(t), getXRot(t));
        }
        Beds.CLIENT.put(plot, bed);
        bed.moveTo(pose(plot));
    }

    private void serverTick(ServerLevel l) {
        Beds beds = Beds.of(l);
        if (bed == null) {
            bed = beds.add(l, getUUID(), null, this::pose);
            if (bed == null) return;
            entityData.set(PLOT, bed.plot);
        }
        if (bed.moveTo(pose(bed.plot))) beds.setDirty();
        ChunkPos c = PlotGrid.chunk(bed.plot);
        if (l.getGameTime() % 20 == 0 || !ticket) l.getChunkSource().addTicketWithRadius(TICKET.get(), c, 1);
        ticket = true;
        LevelChunk chunk = l.getChunkSource().getChunkNow(c.x(), c.z());
        if (chunk == null) return;
        Plots.build(l, bed.plot);
        for (ServerPlayer p : watching)
            if (shown.add(p)) p.connection.send(new ClientboundLevelChunkWithLightPacket(chunk, l.getLightEngine(), null, null));
    }

    /** Has this player this plot (ChunkMapMixin)? */
    static boolean shows(ServerPlayer p, int cx, int cz) {
        for (Bed b : Beds.all(p.level()))
            if (PlotGrid.chunk(b.plot).equals(new ChunkPos(cx, cz)) && p.level().getEntity(b.getUniqueId()) instanceof TrailerBed t) return t.shown.contains(p);
        return false;
    }

    @Override
    public void startSeenByPlayer(ServerPlayer p) {
        super.startSeenByPlayer(p);
        watching.add(p);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer p) {
        super.stopSeenByPlayer(p);
        watching.remove(p);
        if (shown.remove(p) && bed != null) p.connection.send(new ClientboundForgetLevelChunkPacket(PlotGrid.chunk(bed.plot)));
    }

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        LOADED.removeIf(b -> b == this);
        if (level().isClientSide() && bed != null) Beds.CLIENT.remove(bed.plot, bed);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(PLOT, -1);
    }

    @Override
    public boolean hurtServer(ServerLevel l, DamageSource s, float damage) {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
    }
}
