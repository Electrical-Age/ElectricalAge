package mods.eln.node.voxel;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * A safety valve, purge valve or breather (SafetyValvePart's modes): right-click a straight stretch of pipe; its outlet
 * points toward the player if it has room there, else across, away last (VoxelNode.addSafetyValveAimed, Facing); the
 * wrench turns it. Or the upper end of a pipe that ends inside its block: it
 * stands on the end. Or a device's flange: on a stub out of it (onFlange).
 */
public class SafetyValveItem extends Item implements PipeTool {
    /** SafetyValvePart.SAFETY, PURGE or BREATHER. */
    final int mode;

    public SafetyValveItem(Properties p) {
        this(p, SafetyValvePart.SAFETY);
    }

    public SafetyValveItem(Properties p, int mode) {
        super(p);
        this.mode = mode;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        var eye = VoxelNode.eyeOf(ctx.getPlayer());
        return ValveItem.useOnPipe(ctx, eye, (n, e, hit) -> n.addSafetyValveAimed(e, hit, mode),
            (level, pos, face, hit, player) -> onFlange(level, pos, face, hit, eye, player, mode),
            err -> switch (mode) {
                case SafetyValvePart.PURGE -> mods.eln.i18n.I18N.tr("Can't fit purge valve: %1$", err);
                case SafetyValvePart.BREATHER -> mods.eln.i18n.I18N.tr("Can't fit breather valve: %1$", err);
                default -> mods.eln.i18n.I18N.tr("Can't fit safety valve: %1$", err);
            });
    }

    /** The stub a valve clicked on a flange stands on: this far out of the port (voxels; half a block of pipe). */
    public static final int STUB = FlangeStub.LENGTH;

    /** GameTests: the valve refuses once the stub is placed (the take-back, which no arrangement of parts reaches:
     *  stub and valve are checked together first). */
    public static boolean failValveForTests;

    /**
     * The valve clicked on a device's flange, the one nearest the click (PipePlacer.portNear), as a pipe sensor is
     * (Baughn 2026-12-20: "one flange rule, nothing existing breaks"; before, only a tank's top took one). A pipe STUB
     * long is laid out of the free port into the block in front of it (FlangeStub.lay), in the device's pipe kind
     * (FlangeStub.tierFor: a tank's own, else the first carried that holds the flange's pressure). On a top flange the
     * valve stands on the stub's end, outlet up (Baughn 2026-11-28, after Lashtear 2026-11-28: a breather fitted only on
     * a pipe, and the stub to hold one over a tank could not be laid without scaffolding); on a side or lower flange it
     * sits on the stub's side 4 voxels out (FlangeStub.sensorPoint), its outlet toward the player if it has room. The
     * pipe is taken from a kit the player carries (in the inventory or a Toolbag there; nothing is free, but in
     * creative), and comes back when the stub is broken, as any pipe. A safety valve on a tank is set no higher than the
     * tank is rated. All or nothing. Null if done, else why not: no flange there, the port already coupled, a tank of a
     * box's lower rows clicked on its top (no top port), what is in the way, the device over the pipe's working pressure
     * now, no such pipe carried.
     */
    static String onFlange(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction face,
                           net.minecraft.world.phys.Vec3 hit, net.minecraft.world.phys.Vec3 eye, net.minecraft.world.entity.player.Player player, int mode) {
        var tank = FlangeStub.tankAt(level, pos);
        var p = PipePlacer.portNear(level, pos, face, hit);
        if (p == null) return tank != null && face == net.minecraft.core.Direction.UP ? mods.eln.i18n.I18N.tr("this tank has no top port (click one in the top row)")
            : mods.eln.i18n.I18N.tr("must fit on a pipe, or on a device's flange");
        int tier = FlangeStub.tierFor(level, pos);
        int[] tiers = tier < 0 ? FlangeStub.ANY_TIER : new int[]{tier};
        double setPa = mode == SafetyValvePart.SAFETY && tank != null ? Math.min(PipeSpec.ofTier(tier).reliefPa(), tank.descriptor().workingPa()) : Double.NaN;
        boolean up = p.face() == 1;
        var words = tank != null && up
            ? new FlangeStub.Words(mods.eln.i18n.I18N.tr("the tank"), mods.eln.i18n.I18N.tr("over the tank"), mods.eln.i18n.I18N.tr("half a block"), VoxelNode::safetyValveTaken)
            : new FlangeStub.Words(tank != null ? mods.eln.i18n.I18N.tr("the tank") : mods.eln.i18n.I18N.tr("the flange"), mods.eln.i18n.I18N.tr("in front of the flange"),
                mods.eln.i18n.I18N.tr("half a block"), VoxelNode::safetyValveTaken);
        if (up) {
            // (on the stub's end, the valve's body over it, checked with the stub before either is placed)
            int[] pts = FlangeStub.points(pos, p);
            int x = pts[3], y = pts[4], z = pts[5];
            return FlangeStub.lay(level, pos, p, tiers, player, words,
                stub -> new SafetyValvePart(x, y, z, 1, stub.bore(), mods.eln.sim.fluid.Water.P_ATM, mode, true),
                (n, stub) -> failValveForTests ? "refused for a test" : n.addSafetyValveOnEnd(stub, x, y, z, mode, setPa));
        }
        // (on the stub's side: its outlet is chosen once the stub stands; the stub is taken back if none has room)
        int[] pt = FlangeStub.sensorPoint(pos, p);
        return FlangeStub.lay(level, pos, p, tiers, player, words, null,
            (n, stub) -> failValveForTests ? "refused for a test" : n.addSafetyValveOnSide(stub, pt[0], pt[1], pt[2], mode, setPa, eye));
    }

    /** PipePlacer.PORT_TAKEN's words as they read after "Can't fit … valve: " (one wording for a port that has its pipe). */
    static String portTaken() {
        String s = mods.eln.i18n.I18N.tr(PipePlacer.PORT_TAKEN);
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    /** Its tooltip lines (client ItemTooltips). */
    public java.util.List<String> tooltip() {
        var list = new java.util.ArrayList<String>();
        if (mode == SafetyValvePart.BREATHER) {
            list.add(mods.eln.i18n.I18N.tr("Vents gas and admits air to hold atmospheric pressure (blocks liquid)."));
            mods.eln.client.ItemTooltips.detail(list, mods.eln.i18n.I18N.tr("Prevents a receiver tank from pressurising or pulling a vacuum."), onFlangeLine());
            return list;
        }
        if (mode == SafetyValvePart.PURGE) {
            list.add(mods.eln.i18n.I18N.tr("Vents gas above its set pressure (blocks liquid)."));
            mods.eln.client.ItemTooltips.detail(list, mods.eln.i18n.I18N.tr("Right-click with empty hand to set pressure."), onFlangeLine());
            return list;
        }
        list.add(mods.eln.i18n.I18N.tr("Relieves pipe pressure above its set point."));
        mods.eln.client.ItemTooltips.detail(list, mods.eln.i18n.I18N.tr("Right-click with empty hand to set pressure."), onFlangeLine());
        return list;
    }

    /** The tooltip's line on where it fits, the same for the three. */
    private static String onFlangeLine() {
        return mods.eln.i18n.I18N.tr("Fits on a pipe, or click a device's flange to fit it on a pipe stub there (half a block of pipe from a kit or Toolbag).");
    }
}
