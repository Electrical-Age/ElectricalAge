package mods.eln.robotics.module;

import mods.eln.robotics.bogie.RobotBogie;
import mods.eln.robotics.motion.Pose;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import org.jspecify.annotations.Nullable;

/** A module as something to click and hit: a box that goes with its robot (RobotBogie puts it there), a mast's with its tubes. */
public final class RobotPart extends PartEntity<RobotBogie> {
    /** Half a module's cube, and half its tubes' width, blocks. */
    private static final double HALF = 0.32, TUBE = 0.24;

    public final RobotModule module;
    /** Its box about its place; null while it is made. */
    private @Nullable AABB box;

    public RobotPart(RobotBogie robot, RobotModule module) {
        super(robot);
        this.module = module;
        blocksBuilding = true;
    }

    /** Where its robot has it, with the mast so far out. */
    public void place(Pose robot, double mast) {
        RobotModules all = getParent().modules;
        Vec3i c = module.at;
        Direction out = module.facing();
        boolean end = module == all.tip();
        Direction way = end ? all.mast().facing() : out;
        double by = end ? mast : 0;
        Pose p = robot.then(new Pose(c.getX() + by * way.getStepX(), c.getY() + by * way.getStepY(), c.getZ() + by * way.getStepZ(), 0));
        AABB b = AABB.ofSize(new Vec3(0, HALF, 0), 2 * HALF, 2 * HALF, 2 * HALF);
        if (module.type == ModuleType.MAST && mast > 0) {
            double to = mast + 0.5;
            Pose e = new Pose(0, 0, 0, robot.turn()).then(new Pose(to * out.getStepX(), to * out.getStepY(), to * out.getStepZ(), 0));
            double x = TUBE * (1 - Math.abs(out.getStepX())), y = TUBE * (1 - Math.abs(out.getStepY())), z = TUBE * (1 - Math.abs(out.getStepZ()));
            b = b.minmax(AABB.ofSize(e.position().add(0, HALF, 0), 2 * Math.max(x, z), 2 * y, 2 * Math.max(x, z)));
        }
        boolean first = box == null;
        box = b;
        setOldPosAndRot();
        setPos(p.x(), p.y() - HALF, p.z());
        if (first) setOldPosAndRot();
    }

    @Override
    protected AABB makeBoundingBox(Vec3 position) {
        return box == null ? super.makeBoundingBox(position) : box.move(position);
    }

    /** The side of it (of a mast: of its case, but its end where the tubes end) that this point of its box is on; the point as a click gives it, from its position. */
    public Direction side(Vec3 at) {
        AABB b = box == null ? AABB.ofSize(new Vec3(0, HALF, 0), 1, 1, 1) : box;
        Vec3 c = b.getCenter();
        return side((at.x - c.x) / b.getXsize(), (at.y - c.y) / b.getYsize(), (at.z - c.z) / b.getZsize());
    }

    /** The side of a cube that a point on it, from its middle, is on. */
    public static Direction side(double x, double y, double z) {
        double ax = Math.abs(x), ay = Math.abs(y), az = Math.abs(z);
        if (ay >= ax && ay >= az) return y > 0 ? Direction.UP : Direction.DOWN;
        return ax >= az ? x > 0 ? Direction.EAST : Direction.WEST : z > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 at) {
        return getParent().use(player, hand, this, side(at));
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        return getParent().hurtServer(level, source, damage);
    }

    /** Only its robot moves it. */
    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE_ENTITY;
    }

    /** (A blast counts once, for the robot itself: one out of its reach, by the end of a long mast, does nothing.) */
    @Override
    public boolean ignoreExplosion(net.minecraft.world.level.Explosion explosion) {
        return true;
    }

    @Override
    public ItemStack getPickResult() {
        return new ItemStack(module.type.item());
    }

    @Override
    public boolean isPickable() {
        return !getParent().isRemoved();
    }

    @Override
    public boolean is(Entity e) {
        return e == this || e == getParent();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
    }
}
