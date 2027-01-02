package mods.eln.vehicle;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HasCustomInventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/**
 * What EA's ridden vehicles share (the electric bike first; Baughn's "not a motorcycle" series): one rider who controls
 * it, and a trunk (slot 0 the vehicle's own: a battery or fuel; 1-3 anything, with tabs for container items:
 * VehicleTrunkMenu), beside what every vehicle has (OwnedVehicle). Saved under the bike's keys ("Items", "colors", "owner"), so bikes load unchanged.
 */
public abstract class RiddenVehicle extends OwnedVehicle implements HasCustomInventoryScreen {
    /** The slots of a plain trunk (VehicleTrunkMenu): slot 0 the power slot (accepts()), 1-3 anything. */
    public static final int TRUNK_SLOTS = 4, POWER_SLOT = 0;
    public final SimpleContainer trunk;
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

    // ---------------------------------------------------------------- what each vehicle says

    /** Whether the power slot (0) takes this item: a battery for the bike, fuel for an engine. */
    public abstract boolean accepts(ItemStack s);

    /** The power slot's gauge for the trunk screen, 0..1. */
    public abstract float gauge();

    /** The trunk screen's title. */
    protected abstract Component trunkTitle();

    /** Something in the trunk changed (either side; not while it loads). */
    protected void trunkChanged() {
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

    /** Get on, if nobody is on it. */
    protected InteractionResult mount(Player player) {
        if (isVehicle()) return InteractionResult.PASS;
        if (!level().isClientSide() && !player.startRiding(this)) return InteractionResult.PASS;
        return InteractionResult.SUCCESS;
    }

    /** Its speed over the ground in the last tick, blocks a tick. */
    public double groundSpeed() {
        return Math.hypot(getX() - xo, getZ() - zo);
    }

    /** The rider faces the way the vehicle does. */
    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction moveFunction) {
        super.positionRider(passenger, moveFunction);
        if (passenger instanceof LivingEntity l) l.setYBodyRot(getYRot());
    }

    // ---------------------------------------------------------------- moving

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
        super.addAdditionalSaveData(out);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        net.minecraft.world.ContainerHelper.loadAllItems(in, trunk.getItems());
        super.readAdditionalSaveData(in);
    }
}
