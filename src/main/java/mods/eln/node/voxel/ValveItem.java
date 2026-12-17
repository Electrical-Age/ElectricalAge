package mods.eln.node.voxel;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/** A pipe valve: right-click a straight stretch of pipe to fit it there (at the lattice point nearest the click). Of a
 *  kind (ValvePart.ON_OFF, CONTROL, THROTTLE, PRESSURE); a control or pressure valve with its signal pin (SignalFitting). */
public class ValveItem extends Item implements PipeTool {
    final int mode;

    public ValveItem(Properties p) {
        this(p, ValvePart.ON_OFF);
    }

    public ValveItem(Properties p, int mode) {
        super(p);
        this.mode = mode;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        return useOnPipe(ctx, VoxelNode.eyeOf(ctx.getPlayer()), (n, eye, hit) -> n.addValveAimed(eye, hit, mode), null,
            err -> mods.eln.i18n.I18N.tr("Can't fit valve: %1$", err));
    }

    /** A pipe fitting item's work on the voxel block clicked: the line of sight from eye (null: the point) through hit
     *  (world coordinates); null if fitted, else why not. */
    interface OnPipe {
        String fit(VoxelNode n, net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 hit);
    }

    /** ... on another block (a tank's top for a safety valve, a device's flange for a sensor: FlangeStub); null if done, else why not. */
    interface Elsewhere {
        String fit(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, net.minecraft.core.Direction face,
                   net.minecraft.world.phys.Vec3 hit, net.minecraft.world.entity.player.Player player);
    }

    /**
     * The one click of the items that fit on a pipe (valves, safety, purge and breather valves, pipe sensors): a click
     * that went past a thin pipe takes the pipe the player looks at (lookedAt); on a voxel block onPipe, else elsewhere
     * (null: "must fit on a pipe"); refused, the reason in the item's frame on the action bar; fitted, one from the stack
     * but in creative.
     */
    static InteractionResult useOnPipe(UseOnContext ctx, net.minecraft.world.phys.Vec3 eye, OnPipe onPipe, Elsewhere elsewhere,
                                       java.util.function.UnaryOperator<String> frame) {
        var level = ctx.getLevel();
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        var pos = ctx.getClickedPos();
        var player = ctx.getPlayer();
        var hit = ctx.getClickLocation();
        var look = lookedAt(level, pos, player);
        if (look != null) {
            pos = look.getBlockPos();
            hit = look.getLocation();   // (AdventurAgent: with the other block's click spot, no part was found there)
        }
        String err;
        if (level.getBlockEntity(pos) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode n) err = onPipe.fit(n, eye, hit);
        else err = elsewhere != null ? elsewhere.fit(level, pos, ctx.getClickedFace(), hit, player) : mods.eln.i18n.I18N.tr("must fit on a pipe");
        if (err != null) {
            if (player != null) player.sendOverlayMessage(Component.literal(frame.apply(err)));
            return InteractionResult.FAIL;
        }
        if (player == null || !player.isCreative()) ctx.getItemInHand().shrink(1);
        return InteractionResult.SUCCESS;
    }

    /** Where the player looks, if the click at pos went past a thin pipe onto another block and the look ray meets a
     *  voxel block; null if pos is one, or the ray meets none. Shared with SafetyValveItem. */
    static net.minecraft.world.phys.BlockHitResult lookedAt(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos,
                                                           net.minecraft.world.entity.player.Player player) {
        if (level.getBlockEntity(pos) instanceof VoxelNodeEntity || player == null) return null;
        return player.pick(player.blockInteractionRange(), 1f, false) instanceof net.minecraft.world.phys.BlockHitResult bh
            && level.getBlockEntity(bh.getBlockPos()) instanceof VoxelNodeEntity ? bh : null;
    }

    /** Its tooltip lines (client ItemTooltips). */
    public java.util.List<String> tooltip() {
        var list = new java.util.ArrayList<String>();
        switch (mode) {
            case ValvePart.CONTROL -> {
                list.add(mods.eln.i18n.I18N.tr("Signal-controlled pipe valve (0–5 V)."));
                mods.eln.client.ItemTooltips.detail(list, mods.eln.i18n.I18N.tr("Driven by a signal cable laid to the pin on its actuator."),
                    mods.eln.i18n.I18N.tr("The wrench turns its head round the pipe."));
            }
            case ValvePart.THROTTLE -> list.add(mods.eln.i18n.I18N.tr("Manually adjustable pipe throttle valve."));
            case ValvePart.PRESSURE -> {
                list.add(mods.eln.i18n.I18N.tr("One-way pressure valve (relief or reducing)."));
                mods.eln.client.ItemTooltips.detail(list,
                    mods.eln.i18n.I18N.tr("Relief holds upstream pressure; reducing holds downstream pressure."),
                    mods.eln.i18n.I18N.tr("Optionally set by a signal cable laid to the pin on its dome."),
                    mods.eln.i18n.I18N.tr("The wrench turns its head round the pipe."));
            }
            default -> list.add(mods.eln.i18n.I18N.tr("Manual shut-off valve for pipes."));
        }
        return list;
    }
}
