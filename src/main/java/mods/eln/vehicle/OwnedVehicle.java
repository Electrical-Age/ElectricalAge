package mods.eln.vehicle;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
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
 * What all of EA's vehicles share, ridden (RiddenVehicle) or towed (the quad bike's trailer): paint per part group, an owner who
 * may pick it up in anyone's claim, and the item it drops with its paint. Saved under the first bike's keys ("colors", "owner").
 */
public abstract class OwnedVehicle extends VehicleEntity {
    /** Paint groups a vehicle may have (each subclass uses the first few). */
    public static final int PAINT_GROUPS = 4;
    /** Not dyed: draw the group's default. */
    public static final int DEFAULT_COLOR = -1;
    /** Where an item keeps its paint (the bike's key, kept for items picked up before vehicles shared it). */
    static final String PAINT_KEY = "eln_bike_colors";

    @SuppressWarnings("unchecked")
    static final EntityDataAccessor<Integer>[] DATA_COLOR = new EntityDataAccessor[]{
        SynchedEntityData.defineId(OwnedVehicle.class, EntityDataSerializers.INT), SynchedEntityData.defineId(OwnedVehicle.class, EntityDataSerializers.INT),
        SynchedEntityData.defineId(OwnedVehicle.class, EntityDataSerializers.INT), SynchedEntityData.defineId(OwnedVehicle.class, EntityDataSerializers.INT)};

    /** Who placed it (null for vehicles placed before owners were kept): they may pick it up inside anyone's claim. */
    java.util.@Nullable UUID owner;

    protected OwnedVehicle(EntityType<? extends OwnedVehicle> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        for (var c : DATA_COLOR) data.define(c, DEFAULT_COLOR);
    }

    /** The paint group a player's look ray meets first, or -1 (none, or no paint). */
    protected abstract int paintGroupAt(Player player);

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
        if (e.isCanceled() && e.getTarget() instanceof OwnedVehicle v && v.owner != null && v.owner.equals(e.getEntity().getUUID()))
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

    /** Its item was used here: is there room for it? */
    protected boolean fitsHere() {
        return level().noCollision(this, getBoundingBox());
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

    /** A click: the game's own (a lead), then a dye (SUCCESS painted; FAIL: a dye in hand, nothing to paint); PASS: for the vehicle itself to say. */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand, net.minecraft.world.phys.Vec3 location) {
        InteractionResult sup = super.interact(player, hand, location);
        return sup != InteractionResult.PASS ? sup : dye(player, hand);
    }

    /** A dye on the part the player looks at: that group takes its colour (one dye, unless creative). */
    private InteractionResult dye(Player player, InteractionHand hand) {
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

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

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

    // ---------------------------------------------------------------- saving

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        out.putIntArray("colors", colors());
        if (owner != null) out.store("owner", net.minecraft.core.UUIDUtil.CODEC, owner);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        in.getIntArray("colors").ifPresent(this::setColors);
        owner = in.read("owner", net.minecraft.core.UUIDUtil.CODEC).orElse(null);
    }
}
