package mods.eln.vehicle;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HasCustomInventoryScreen;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/**
 * What EA's ridden vehicles share (the electric bike first; Baughn's "not a motorcycle" series): one rider who controls
 * it, a trunk (slot 0 the vehicle's own: a battery or fuel; 1-3 anything, with tabs for container items:
 * VehicleTrunkMenu), paint per part group, an owner who may pick it up in anyone's claim, and the item it drops with its
 * paint. Saved under the bike's keys ("Items", "colors", "owner"), so bikes load unchanged.
 */
public abstract class RiddenVehicle extends VehicleEntity implements HasCustomInventoryScreen {
    /** The slots of a plain trunk (VehicleTrunkMenu): slot 0 the power slot (accepts()), 1-3 anything. */
    public static final int TRUNK_SLOTS = 4, POWER_SLOT = 0;
    /** Paint groups a vehicle may have (each subclass uses the first few). */
    public static final int PAINT_GROUPS = 4;
    /** Not dyed: draw the group's default. */
    public static final int DEFAULT_COLOR = -1;
    /** Where an item keeps its paint (the bike's key, kept for items picked up before vehicles shared it). */
    static final String PAINT_KEY = "eln_bike_colors";

    @SuppressWarnings("unchecked")
    static final EntityDataAccessor<Integer>[] DATA_COLOR = new EntityDataAccessor[]{
        SynchedEntityData.defineId(RiddenVehicle.class, EntityDataSerializers.INT), SynchedEntityData.defineId(RiddenVehicle.class, EntityDataSerializers.INT),
        SynchedEntityData.defineId(RiddenVehicle.class, EntityDataSerializers.INT), SynchedEntityData.defineId(RiddenVehicle.class, EntityDataSerializers.INT)};

    public final SimpleContainer trunk;
    /** Who placed it (null for vehicles placed before owners were kept): they may pick it up inside anyone's claim. */
    java.util.@Nullable UUID owner;

    protected RiddenVehicle(EntityType<? extends RiddenVehicle> type, Level level) {
        this(type, level, TRUNK_SLOTS);
    }

    /** A vehicle with a trunk of its own size, and so a menu of its own (openCustomInventoryScreen). */
    protected RiddenVehicle(EntityType<? extends RiddenVehicle> type, Level level, int trunkSlots) {
        super(type, level);
        trunk = new SimpleContainer(trunkSlots) {
            @Override
            public void setChanged() {
                super.setChanged();
                trunkChanged();
            }
        };
        blocksBuilding = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        for (var c : DATA_COLOR) data.define(c, DEFAULT_COLOR);
    }

    // ---------------------------------------------------------------- what each vehicle says

    /** Whether the power slot (0) takes this item: a battery for the bike, fuel for an engine. */
    public abstract boolean accepts(ItemStack s);

    /** The power slot's gauge for the trunk screen, 0..1. */
    public abstract float gauge();

    /** The paint group a player's look ray meets first, or -1 (none, or no paint). */
    protected abstract int paintGroupAt(Player player);

    /** The trunk screen's title. */
    protected abstract Component trunkTitle();

    /** Something in the trunk changed (either side; not while it loads). */
    protected void trunkChanged() {
    }

    // ---------------------------------------------------------------- owner

    public java.util.@Nullable UUID owner() {
        return owner;
    }

    public void setOwner(java.util.@Nullable UUID u) {
        owner = u;
    }

    /**
     * A vehicle's owner may hit (pick up) it inside anyone's claim; everyone else stays bound by the claim (Baughn, via
     * ErisiAgent 1573487725284167681: a bike that fell into someone's claim was stuck). Open Parties and Claims cancels
     * the attack on the server; this runs after it and lets the owner's through.
     */
    public static void ownerMayAttack(net.neoforged.neoforge.event.entity.player.AttackEntityEvent e) {
        if (e.isCanceled() && e.getTarget() instanceof RiddenVehicle v && v.owner != null && v.owner.equals(e.getEntity().getUUID()))
            e.setCanceled(false);
    }

    // ---------------------------------------------------------------- paint

    public int color(int group) {
        return entityData.get(DATA_COLOR[group]);
    }

    public int[] colors() {
        int[] c = new int[PAINT_GROUPS];
        for (int g = 0; g < c.length; g++) c[g] = color(g);
        return c;
    }

    public void setColors(int[] c) {
        for (int g = 0; g < PAINT_GROUPS && g < c.length; g++) entityData.set(DATA_COLOR[g], c[g]);
    }

    /** An item's paint (all DEFAULT_COLOR if it has none). */
    public static int[] paintOf(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        int[] c = d == null ? new int[0] : d.copyTag().getIntArray(PAINT_KEY).orElse(new int[0]);
        int[] out = new int[PAINT_GROUPS];
        for (int g = 0; g < PAINT_GROUPS; g++) out[g] = g < c.length ? c[g] : DEFAULT_COLOR;
        return out;
    }

    /** Store paint on an item (nothing if all is default, so plain vehicles stack and compare as plain). */
    public static void putPaint(ItemStack s, int[] c) {
        boolean plain = true;
        for (int v : c) plain &= v == DEFAULT_COLOR;
        if (plain) return;
        CompoundTag t = s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        t.putIntArray(PAINT_KEY, c.clone());
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
    }

    /** Take over what an item of it carries (VehicleItem, placing it): its paint. */
    public void readItem(ItemStack s) {
        setColors(paintOf(s));
    }

    /** The vehicle as an item: its paint goes with it. */
    public ItemStack asItem() {
        ItemStack s = new ItemStack(getDropItem());
        putPaint(s, colors());
        return s;
    }

    @Override
    public ItemStack getPickResult() {
        return asItem();
    }

    /** Broken up into its item: empty what went into the item (asItem), before the trunk spills. */
    protected void packed() {
    }

    /** Broken up: drop the item with its paint (VehicleEntity drops a plain one). */
    @Override
    public void destroy(ServerLevel level, Item dropItem) {
        ItemStack s = asItem();
        packed();
        kill(level);
        if (level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.ENTITY_DROPS)) {
            s.set(DataComponents.CUSTOM_NAME, getCustomName());
            spawnAtLocation(level, s);
        }
    }

    /** A dye on the part the player looks at: that group takes its colour (one dye, unless creative). */
    protected InteractionResult dye(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        net.minecraft.world.item.DyeColor dye = held.get(DataComponents.DYE);
        if (dye == null) return InteractionResult.PASS;
        // with a dye in hand a click only ever paints: no part hit, or that colour already, is nothing (no mounting)
        int g = paintGroupAt(player);
        int c = dye.getTextureDiffuseColor() & 0xFFFFFF;
        if (g < 0 || color(g) == c) return InteractionResult.FAIL;
        if (!level().isClientSide()) {
            entityData.set(DATA_COLOR[g], c);
            if (!player.getAbilities().instabuild) held.shrink(1);
            playSound(SoundEvents.DYE_USE, 1, 1);
        }
        return InteractionResult.SUCCESS;
    }

    // ---------------------------------------------------------------- riding

    /** Client: tell the server the rider ran into something (ElnClient sets it to send VehicleCrash; nothing on a server). */
    public static java.util.function.Consumer<RiddenVehicle> clientCrash = v -> {
    };

    /** The rider's client says they ran into something fast (VehicleCrash): what this vehicle does then (server). */
    protected void crashed() {
    }

    /** VehicleCrash from a client: only the vehicle's rider can throw themself off. */
    public static void onCrash(ServerPlayer player, int entityId) {
        if (player.level().getEntity(entityId) instanceof RiddenVehicle v && v.getControllingPassenger() == player) v.crashed();
    }

    /** How many words of its own a vehicle shows on its trunk screen (VehicleTrunkMenu syncs them). */
    public static final int PANEL_WORDS = 2;

    /**
     * Word i of the vehicle's own controls on its trunk screen (server); 0 in word 0: it has none (the bike; also what
     * the client reads before the menu's data arrives).
     */
    protected int panel(int i) {
        return 0;
    }

    /** A trunk menu button past the tabs (id >= VehicleTrunkMenu.FIRST_ACTION): the vehicle's own (server). */
    protected boolean menuAction(Player player, int id) {
        return false;
    }

    @Override
    public @Nullable LivingEntity getControllingPassenger() {
        return getFirstPassenger() instanceof Player p ? p : null;
    }

    /** The rider faces the way the vehicle does. */
    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction moveFunction) {
        super.positionRider(passenger, moveFunction);
        if (passenger instanceof LivingEntity l) l.setYBodyRot(getYRot());
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    // ---------------------------------------------------------------- moving

    /** The hit's rock dies down (as a boat's); the subclass moves after it. */
    @Override
    public void tick() {
        if (getHurtTime() > 0) setHurtTime(getHurtTime() - 1);
        if (getDamage() > 0) setDamage(getDamage() - 1);
        super.tick();
    }

    /** It stays where it was left: nobody pushes it about (Baughn: on its block until moved). */
    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected InterpolationHandler createInterpolationHandler() {
        return net.minecraft.world.entity.LinearInterpolationHandler.create(this, 3);
    }

    @Override
    protected Entity.MovementEmission getMovementEmission() {
        return Entity.MovementEmission.EVENTS;
    }

    // ---------------------------------------------------------------- the front lamp

    /** Does it have a front lamp for its rider to switch (BikeLamp)? */
    public boolean hasLamp() {
        return false;
    }

    public boolean lampOn() {
        return false;
    }

    /** The rider switches the lamp (server). */
    public void toggleLamp() {
    }

    /** A vehicle's front lamp: its light (the beam's length: client/LampBeam). */
    public static final int LAMP_LIGHT = 14;

    /** BikeLamp from a client: only its rider can switch it. */
    public static void onLampToggle(ServerPlayer player) {
        if (player.getVehicle() instanceof RiddenVehicle v && v.hasLamp() && v.getControllingPassenger() == player) v.toggleLamp();
    }

    /**
     * Server, each tick the lamp is on: the rider casts the beam as a flashlight or headlamp does (LampItem.light: one
     * light block at the eyes; LampItem.beamLight counts the lamp for its rider, and clients draw it). Baughn 2026-11-06:
     * no more trail of light blocks of its own, which lagged. Parked with it on, one light block at the lamp (forward and
     * up from the vehicle, blocks).
     */
    protected void lightTheWay(double forward, double up) {
        if (getControllingPassenger() instanceof Player p) {
            mods.eln.item.electricalitem.LampItem.light(level(), p, LAMP_LIGHT);
            return;
        }
        float yr = getYRot() * net.minecraft.util.Mth.DEG_TO_RAD;
        var at = net.minecraft.core.BlockPos.containing(position().add(-net.minecraft.util.Mth.sin(yr) * forward, up, net.minecraft.util.Mth.cos(yr) * forward));
        if (mods.eln.compat.WorldCompat.isAir(level(), at.getX(), at.getY(), at.getZ()))
            mods.eln.sixnode.lampsocket.LightBlockEntity.addLight(level(), at.getX(), at.getY(), at.getZ(), LAMP_LIGHT, 5);
    }

    // ---------------------------------------------------------------- getting off

    /** Beside it, to the side the rider looks, as off a boat; else on top. */
    protected net.minecraft.world.phys.Vec3 dismountBeside(LivingEntity passenger) {
        for (float side : new float[]{90, -90, 180}) {
            var dir = getCollisionHorizontalEscapeVector(getBbWidth() * net.minecraft.util.Mth.SQRT_OF_TWO, passenger.getBbWidth(), getYRot() + side);
            var at = net.minecraft.core.BlockPos.containing(getX() + dir.x, getBoundingBox().maxY, getZ() + dir.z);
            for (var p : new net.minecraft.core.BlockPos[]{at, at.below()}) {
                double floor = level().getBlockFloorHeight(p);
                if (!net.minecraft.world.entity.vehicle.DismountHelper.isBlockFloorValid(floor)) continue;
                var target = new net.minecraft.world.phys.Vec3(getX() + dir.x, p.getY() + floor, getZ() + dir.z);
                for (var pose : passenger.getDismountPoses())
                    if (net.minecraft.world.entity.vehicle.DismountHelper.canDismountTo(level(), target, passenger, pose)) {
                        passenger.setPose(pose);
                        return target;
                    }
            }
        }
        return super.getDismountLocationForPassenger(passenger);
    }

    // ---------------------------------------------------------------- the trunk

    @Override
    public void openCustomInventoryScreen(Player player) {
        if (player instanceof ServerPlayer sp && isAlive())
            sp.openMenu(new net.minecraft.world.SimpleMenuProvider((id, inv, pl) -> new VehicleTrunkMenu(id, inv, this), trunkTitle()));
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        // broken up (or punched away in creative), it spills its trunk, as a chest boat does
        if (!level().isClientSide() && reason.shouldDestroy()) Containers.dropContents(level(), this, trunk);
        super.remove(reason);
    }

    // ---------------------------------------------------------------- saving

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        net.minecraft.world.ContainerHelper.saveAllItems(out, trunk.getItems());
        out.putIntArray("colors", colors());
        if (owner != null) out.store("owner", net.minecraft.core.UUIDUtil.CODEC, owner);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        net.minecraft.world.ContainerHelper.loadAllItems(in, trunk.getItems());
        in.getIntArray("colors").ifPresent(this::setColors);
        owner = in.read("owner", net.minecraft.core.UUIDUtil.CODEC).orElse(null);
    }
}
