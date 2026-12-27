package mods.eln.node.transparent;

import mods.eln.gl.GL11;

import mods.eln.generic.GenericItemBlockUsingDamageDescriptor;
import mods.eln.ghost.GhostGroup;
import mods.eln.misc.*;
import mods.eln.node.transparent.TransparentNode.FrontType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.i18n.I18N.tr;

public class TransparentNodeDescriptor extends GenericItemBlockUsingDamageDescriptor {
    /**
     * A pressure vessel's shell, torn open when the machine is wrecked by a burst (gl/Tear; Baughn 2026-12-02, todo
     * #698); null: its parts are only pushed apart (GlFrame.wreck).
     */
    public mods.eln.misc.Obj3D.Obj3DPart wreckShell() {
        return null;
    }

    public Class ElementClass, RenderClass;
    protected VoltageLevelColor voltageLevelColor = VoltageLevelColor.None;

    /** The voltage level of the power cables the Toolbag's menu offers at its terminals: its own (the item's colour mark);
     *  None offers them all. */
    public VoltageLevelColor voltageLevel() {
        return voltageLevelColor;
    }

    /** Faces with a floor terminal plate, where floor cables draw a lug (null = none; see CableTerminals). */
    public mods.eln.cable.CableTerminals cableTerminals;

    public TransparentNodeDescriptor(String name, Class ElementClass, Class RenderClass) {
        super(name);
        this.ElementClass = ElementClass;
        this.RenderClass = RenderClass;
    }


    protected GhostGroup ghostGroup = null;

    // 26.x port: handleRenderType() removed (client rendering; redone in P3)

    // 26.x port: shouldUseRenderHelper() removed (client rendering; redone in P3)
// 26.x port: shouldUseRenderHelperEln() removed (client rendering; redone in P3)

    // 26.x port: renderItem() removed (client rendering; redone in P3)

    public void objItemScale(Obj3D obj) {
        if (obj == null) return;
        float factor = obj.yDim * 0.6f;
        //factor = obj.dimMaxInv*1.0f;
        factor = Math.max(factor, (Math.max(obj.zMax, -obj.xMin) + Math.max(obj.xMax, -obj.zMin)) * 0.7f);
        factor = 1f / factor;

        GL11.glScalef(factor, factor, factor);
        //GL11.glTranslatef((Math.max(obj.zMax,-obj.xMin) - Math.max(obj.xMax,-obj.zMin))*0.5f,-((obj.yMax + Math.max(-obj.xMin,obj.zMax)*0.3f) + (obj.yMin + Math.min(obj.zMin,-obj.xMax)*0.3f))*0.4f,0.0f);
        GL11.glTranslatef((Math.min(obj.zMin, obj.xMin) + Math.max(obj.xMax, obj.zMax)) / 2 - (obj.xMax + obj.xMin) / 2, 1.0f - (obj.xMax + obj.xMin) / 2 - (obj.zMax + obj.zMin) / 2 - (obj.yMax + obj.yMin) / 2, 0.0f);
    }

    /** The device's block properties (registry); most devices are metal machines. */
    public net.minecraft.world.level.block.state.BlockBehaviour.Properties blockProperties(net.minecraft.world.level.block.state.BlockBehaviour.Properties p) {
        return p.mapColor(net.minecraft.world.level.material.MapColor.METAL).strength(1.0f, 1.0f)
            .sound(net.minecraft.world.level.block.SoundType.METAL).noOcclusion();
    }

    /** The device's block (registry): a plain TransparentNodeBlock, or a subclass with its own model and state. */
    public TransparentNodeBlock newBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties p) {
        return new TransparentNodeBlock(p, this);
    }

    public FrontType getFrontType() {
        return FrontType.PlayerViewHorizontal;
    }

    public boolean mustHaveFloor() {
        return true;
    }

    public boolean mustHaveCeiling() {
        return false;
    }

    public boolean mustHaveWall() {
        return false;
    }

    public boolean mustHaveWallFrontInverse() {
        return false;
    }

    /**
     * Does the block next to coord, toward to, hold a device on its face toward it? As for small devices (Support); of
     * a chiselled one any voxel left on that face will do.
     */
    public static boolean holds(Coordonate coord, Direction to) {
        return mods.eln.node.Support.holds(coord.world(), coord.pos(), to, null);
    }

    /**
     * Another EA device or a pipe block (a voxel node) below: the floor rule for a device that may stand on one (its
     * ports underneath feed what is below: the Boiler, the Condenser Coil); call it from isFloor.
     */
    public static boolean onDeviceOrPipe(Block below) {
        return below instanceof TransparentNodeBlock || below instanceof mods.eln.node.voxel.VoxelNodeBlock;
    }

    /** What else this device can stand on (mustHaveFloor), beside a full face: a hopper. */
    public boolean isFloor(Block below) {
        return below instanceof HopperBlock;
    }

    public String checkCanPlace(Coordonate coord, Direction front) {
        if (mustHaveFloor() && !holds(coord, Direction.YN)) {
            Coordonate temp = new Coordonate(coord);
            temp.move(Direction.YN);
            Block block = temp.getBlock();
            if (block == null || !isFloor(block))
                return tr("Can't place on this side");
        }
        if (mustHaveCeiling() && !holds(coord, Direction.YP)) return tr("Can't place on this side");
        if (mustHaveWallFrontInverse() && !holds(coord, front.getInverse())) return tr("Can't place on this side");
        if (mustHaveWall() && !holds(coord, Direction.XN) && !holds(coord, Direction.XP) && !holds(coord, Direction.ZN)
            && !holds(coord, Direction.ZP))
            return tr("Can't place on this side");

        GhostGroup ghostGroup = getGhostGroup(front);
        if (ghostGroup != null && ghostGroup.canBePloted(coord) == false) return tr(mods.eln.node.six.SixNodeDescriptor.NO_SPACE);
        return null;
    }


    /** The front it takes at this place, given the one the player's look gives: a device that faces what is beside it
     *  turns. Only the one being placed: those beside it stay as the player set them (Baughn 2026-10-31, FluidPlacement). */
    public Direction frontAt(Direction front, net.minecraft.world.level.Level level, net.minecraft.core.BlockPos at) {
        return front;
    }

    public Direction getFrontFromPlace(Direction side, LivingEntity entityLiving) {
        Direction front = Direction.XN;
        switch (getFrontType()) {
            case BlockSide:
                front = side;
                break;
            case BlockSideInv:
                front = side.getInverse();
                break;
            case PlayerView:
                front = Utils.entityLivingViewDirection(entityLiving).getInverse();
                break;
            case PlayerViewHorizontal:
                front = Utils.entityLivingHorizontalViewDirection(entityLiving).getInverse();
                break;

        }
        return front;
    }

    public boolean hasGhostGroup() {
        return ghostGroup != null;
    }

    public GhostGroup getGhostGroup(Direction front) {
        if (ghostGroup == null) return null;
        return ghostGroup.newRotate(front);
    }

    public int getGhostGroupUuid() {

        return -1;
    }

    public int getSpawnDeltaX() {

        return 0;
    }

    public int getSpawnDeltaY() {

        return 0;
    }

    public int getSpawnDeltaZ() {

        return 0;
    }

    private ModelHitbox computedHitbox;
    private boolean hitboxTried;

    /**
     * The outline (collision false) or collision of this device at its block entity, if it depends on more than its
     * front (a tank box's shell, cut to each block); null takes modelHitbox()'s.
     */
    public net.minecraft.world.phys.shapes.VoxelShape shapeAt(TransparentNodeEntity e, boolean collision) {
        return null;
    }

    /**
     * Its model's hitbox, turned with its front (ModelHitbox), or null: then addCollisionBoxesToList's boxes. By default
     * computed from its model's geometry (Baughn 2026-10-30: "hitboxes should be computed from geometry"): a cad model's
     * outline from its solids (NAME.outline), else from its triangles (ModelShape), with a model's hand-written
     * NAME.hitbox added where it has one (the CAD library's shaft parts, furnaces, condensers), once.
     */
    public ModelHitbox modelHitbox() {
        if (!hitboxTried) {
            hitboxTried = true;
            // (a multiblock's model spans its ghost blocks, which have shapes of their own: its block keeps the old one)
            if (ghostGroup != null && ghostGroup.size() > 0) return null;   // (the small solar panel has an empty one)
            ModelHitbox hand = null;
            for (var m : heldModels()) if (hand == null) hand = ModelHitbox.of(m);
            // (a cad model's outline from its solids, written at build time for the parts it holds; else from the triangles)
            ModelHitbox computed = ModelHitbox.outlined(hitboxModelParts());
            if (computed == null) {
                List<List<double[]>> parts = hitboxParts();
                computed = parts.isEmpty() ? null : ModelHitbox.computedParts(parts);
            }
            computedHitbox = ModelHitbox.union(hand, computed);
        }
        return computedHitbox;
    }

    /** The models its fields hold. */
    List<mods.eln.misc.Obj3D> heldModels() {
        List<mods.eln.misc.Obj3D> out = new ArrayList<>();
        for (Class<?> c = getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (var f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != mods.eln.misc.Obj3D.class) continue;
                try {
                    f.setAccessible(true);
                    if (f.get(this) instanceof mods.eln.misc.Obj3D m) out.add(m);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    // (not readable: skipped)
                }
            }
        return out;
    }

    /**
     * The triangles its hitbox is computed from, in block units with the block's corner at the origin, front XN: the
     * model parts its fields hold (else the whole models they hold), drawn about the block's centre as the transparent
     * node render draws them, see-through light planes left out (Obj3D.isLightPlane). A descriptor whose render draws
     * some parts only sometimes names them (sometimesDrawn).
     */
    public List<double[]> hitboxTriangles() {
        List<double[]> out = new ArrayList<>();
        for (List<double[]> p : hitboxParts()) out.addAll(p);
        return out;
    }

    /** hitboxTriangles part by part (each tested on its own for an inside: ModelShape). */
    public List<List<double[]>> hitboxParts() {
        List<List<double[]>> out = new ArrayList<>();
        for (var p : hitboxModelParts()) addPartTriangles(p, out);
        return out;
    }

    /**
     * The model parts its hitbox is computed from: the parts its fields hold, else every part of the models they hold
     * (a legacy model also has other variants' parts, a battery all six), see-through light planes and sometimesDrawn
     * parts left out.
     */
    public List<mods.eln.misc.Obj3D.Obj3DPart> hitboxModelParts() {
        java.util.LinkedHashSet<mods.eln.misc.Obj3D.Obj3DPart> parts = new java.util.LinkedHashSet<>(), whole = new java.util.LinkedHashSet<>();
        for (Class<?> c = getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (var f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                Object v;
                try {
                    f.setAccessible(true);
                    v = f.get(this);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    continue;
                }
                if (v instanceof mods.eln.misc.Obj3D.Obj3DPart p) {
                    parts.add(p);
                } else if (v instanceof mods.eln.misc.Obj3D.Obj3DPart[] a) {
                    for (var p : a) if (p != null) parts.add(p);
                } else if (v instanceof mods.eln.misc.Obj3D m) {
                    whole.addAll(m.parts());
                }
            }
        List<mods.eln.misc.Obj3D.Obj3DPart> out = new ArrayList<>();
        java.util.Set<String> sometimes = sometimesDrawn();
        for (var p : parts.isEmpty() ? whole : parts)
            if (!mods.eln.misc.Obj3D.isLightPlane(p.name()) && !sometimes.contains(p.name())) out.add(p);
        return out;
    }

    /**
     * The parts its render draws only in some states (a duct to a neighbour, a port in use): not in its hitbox. A cad
     * model leaves the same ones out of its outline (NodeModel.outlineWithout), or the outline isn't used.
     */
    protected java.util.Set<String> sometimesDrawn() {
        return java.util.Set.of();
    }

    /** Its triangles, shifted from the centred (-0.5..0.5) to the block-corner (0..1) frame. */
    private static void addPartTriangles(mods.eln.misc.Obj3D.Obj3DPart p, List<List<double[]>> out) {
        List<double[]> t = new ArrayList<>();
        p.triangles(t);
        for (double[] tri : t) for (int i = 0; i < 9; i++) tri[i] += 0.5;
        if (!t.isEmpty()) out.add(t);
    }

    public void addCollisionBoxesToList(AABB par5AxisAlignedBB, List list, Level world, int x, int y, int z) {
        AABB bb = new AABB(x, y, z, x + 1, y + 1, z + 1); // 1.7.10: stone.getCollisionBoundingBoxFromPool (absolute)
        if (par5AxisAlignedBB.intersects(bb)) list.add(bb);
    }

    public void setGhostGroup(GhostGroup ghostGroup) {
        this.ghostGroup = ghostGroup;
    }
}
