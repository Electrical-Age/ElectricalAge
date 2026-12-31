package mods.eln.bed;

import mods.eln.Eln;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The bed an entity carries. The entity holds nothing of the load: its bed is the one with its UUID (Beds). While the entity is
 * loaded, this keeps the bed's plot ticking and where the entity is, and shows the plot's blocks to those who see the entity.
 */
public final class CarriedBed {
    private static final DeferredRegister<TicketType> TICKETS = DeferredRegister.create(Registries.TICKET_TYPE, Eln.MODID);
    /** Keeps a plot's chunk ticking while its carrier is loaded: a little longer than it is renewed. */
    private static final DeferredHolder<TicketType, TicketType> TICKET = TICKETS.register("plot", () -> new TicketType(60, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION));
    /** (Not a set: entities are equal by their id, and after a reconnect a carrier's new entity has its old one's.) */
    private static final List<Entity> LOADED = new CopyOnWriteArrayList<>();

    private final Entity entity;
    private final BedCarrier carrier;
    /** The entity's synced word for clients: its bed's plot, -1 while it has none. */
    private final EntityDataAccessor<Integer> plot;
    /** Players who see the entity, and those of them who have its plot. */
    private final Set<ServerPlayer> watching = new HashSet<>(), shown = new HashSet<>();
    private @Nullable Bed bed;
    private boolean ticket;
    /** The plot it had as it was saved (-1: none). */
    private int was = -1;

    public <E extends Entity & BedCarrier> CarriedBed(E e, EntityDataAccessor<Integer> plot) {
        entity = e;
        carrier = e;
        this.plot = plot;
    }

    public static void register(IEventBus modBus) {
        TICKETS.register(modBus);
        Plots.register(modBus);
        PlotArrivals.register();
        BedCommands.register();
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class, e -> followAll(e.getLevel()));
        // (a client that leaves a server doesn't take its entities out of the level first)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.level.LevelEvent.Unload.class, e -> {
            LOADED.removeIf(b -> b.level() == e.getLevel());
            if (e.getLevel() instanceof Level l) SolidDecks.forget(l);
            if (e.getLevel().isClientSide()) Beds.CLIENT.clear();
        });
    }

    /** Each tick of a level (and GameTests). */
    public static void followAll(Level l) {
        for (Entity e : LOADED)
            if (e.level() == l && !e.isRemoved()) {
                ((BedCarrier) e).carry();
                ((BedCarrier) e).carried().follow();
            }
        if (l instanceof ServerLevel s) PlotArrivals.putOut(s);
    }

    /** The carriers in this level whose decks could be within reach of a click (client: LocalPlayerPickMixin). */
    public static List<Entity> loaded(Level l) {
        return LOADED.stream().filter(e -> e.level() == l && !e.isRemoved()).toList();
    }

    /** The bed, once it has one. */
    public @Nullable Bed bed() {
        return bed;
    }

    /** Is this bed's carrier loaded? */
    static boolean carried(Level l, Bed b) {
        for (Entity e : LOADED) if (e.level() == l && !e.isRemoved() && e.getUUID().equals(b.getUniqueId())) return true;
        return false;
    }

    /** The plot, for the entity to save (-1: none yet) and to give back as it is loaded: the list of beds is saved later than either. */
    public int plot() {
        return bed == null ? was : bed.plot;
    }

    public void had(int plot) {
        was = plot;
    }

    /** Is there certainly nothing on it (server)? A plot that isn't loaded yet can't tell. */
    public boolean isEmpty() {
        return bed != null && Plots.isEmpty((ServerLevel) entity.level(), bed.plot);
    }

    /** The entity is broken up for good, its bed empty: that goes too. */
    public void giveUp() {
        if (bed == null) return;
        if (isEmpty()) Beds.of((ServerLevel) entity.level()).remove((ServerLevel) entity.level(), bed);
        SolidDecks.put(entity.level(), bed, false);
        for (ServerPlayer p : shown) p.connection.send(new ClientboundForgetLevelChunkPacket(PlotGrid.chunk(bed.plot)));
        shown.clear();
        bed = null;
    }

    private void follow() {
        if (entity.level() instanceof ServerLevel l) serverTick(l);
        else clientTick();
        // (solid once its blocks are there: who is in it is lifted then)
        if (bed != null && SolidDecks.put(entity.level(), bed, carrier.standing() && (entity.level().isClientSide() || loaded())) && !entity.level().isClientSide()) SolidDecks.lift(bed);
    }

    /** Is its plot loaded (server)? */
    private boolean loaded() {
        ChunkPos c = PlotGrid.chunk(bed.plot);
        return ((ServerLevel) entity.level()).getChunkSource().getChunkNow(c.x(), c.z()) != null;
    }

    private void clientTick() {
        int p = entity.getEntityData().get(plot);
        if (p < 0) return;
        if (bed == null) {
            bed = new Bed(p, entity.getUUID(), carrier.deck(p, 1));
            bed.drawn = t -> carrier.deck(p, t);
        }
        Beds.CLIENT.put(p, bed);
        bed.moveTo(carrier.deck(p, 1));
    }

    private void serverTick(ServerLevel l) {
        Beds beds = Beds.of(l);
        if (bed == null) {
            bed = beds.add(l, entity.getUUID(), entity instanceof mods.eln.vehicle.OwnedVehicle v ? v.owner() : null, p -> carrier.deck(p, 1), was);
            if (bed == null) return;
            entity.getEntityData().set(plot, bed.plot);
        }
        if (bed.moveTo(carrier.deck(bed.plot, 1))) beds.setDirty();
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
        Bed b = Beds.at(p.level(), cx, cz);
        return b != null && PlotGrid.chunk(b.plot).equals(new ChunkPos(cx, cz)) && p.level().getEntity(b.getUniqueId()) instanceof BedCarrier t && t.carried().shown.contains(p);
    }

    // ---- to be called by the entity's methods of these names

    public void startSeenBy(ServerPlayer p) {
        watching.add(p);
    }

    public void stopSeenBy(ServerPlayer p) {
        watching.remove(p);
        if (shown.remove(p) && bed != null) p.connection.send(new ClientboundForgetLevelChunkPacket(PlotGrid.chunk(bed.plot)));
    }

    public void addedToLevel() {
        LOADED.add(entity);
    }

    public void removedFromLevel() {
        // (it may have been moved since its last tick)
        if (bed != null && entity.level() instanceof ServerLevel l && bed.moveTo(carrier.deck(bed.plot, 1))) Beds.of(l).setDirty();
        if (bed != null) SolidDecks.put(entity.level(), bed, false);
        LOADED.removeIf(b -> b == entity);
        if (entity.level().isClientSide() && bed != null) Beds.CLIENT.remove(bed.plot, bed);
    }
}
