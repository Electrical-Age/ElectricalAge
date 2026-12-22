package mods.eln.node.voxel;

import mods.eln.misc.Coordonate;
import mods.eln.registry.ElnRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A pipe kit (Baughn, notes/pipes/DESIGN.md 6a; stock and settings: Baughn 2026-12-05, the pipe bender): pipe stock of
 * one metal (iron or alloy), counted in voxels of size-1 standard pipe (16 voxels = one block), in the item's custom
 * data (KitItem.LEN_KEY) up to CAPACITY. The pipe it lays is a setting on the kit (custom data SIZE_KEY, LIGHT_KEY: a
 * PipeSpec of its metal), so a player carries one kit per metal (Baughn: "I don't want players to have to carry around
 * twelve different pipe kits"); a voxel laid takes PipeSpec.stockPerVoxel of stock. Right-click to route a pipe as a
 * cable kit routes a cable (RoutePlacer with PipePlacer's spec: a start, waypoints, then a port, a pipe or the last
 * waypoint again to finish). The large alloy pipe kit item is kept for old saves: an alloy kit set to XL light, made
 * into one when a player carries it (convert).
 */
public class PipeKitItem extends KitItemBase {
    /** The item's old tier: 0 iron, 1 alloy, 2 the old large alloy kit (alloy). */
    public final int tier;
    /** Stock one kit holds: 16384 voxels of size-1 pipe (1024 blocks; 256 of size 2, 71 of XL light), PipeSpec.UNITS a voxel. */
    public static final int CAPACITY = 16384 * PipeSpec.UNITS;
    static final String SIZE_KEY = "pipeSize", LIGHT_KEY = "pipeLight", STOCK_KEY = "pipeStock";

    public PipeKitItem(int tier, Properties p) {
        super(p);
        this.tier = tier;
    }

    /** Alloy (else iron). */
    public boolean alloy() {
        return tier >= 1;
    }

    @Override
    public int capacity() {
        return CAPACITY;
    }

    /** Its stock (PipeSpec.UNITS a voxel of size-1 pipe). */
    public static int length(ItemStack s) {
        return s.getItem() instanceof PipeKitItem ? KitItem.length(s) : 0;
    }

    /**
     * A pipe kit's stock from a length saved before stock (no STOCK_KEY): voxels of its own old pipe, so x its
     * stockPerVoxel (iron 80, alloy 180, the old large alloy 1152). Anything else: len.
     */
    static int oldStock(ItemStack s, net.minecraft.nbt.CompoundTag t, int len) {
        if (!(s.getItem() instanceof PipeKitItem k) || t != null && t.getBooleanOr(STOCK_KEY, false)) return len;
        return (int) Math.min(Integer.MAX_VALUE, (long) len * PipeSpec.ofTier(k.tier).stockPerVoxel());
    }

    /** The pipe a kit lays: its setting, else its item's old pipe (iron 1, alloy 1.5, the old large kit XL light). */
    public static PipeSpec specOf(ItemStack s) {
        if (!(s.getItem() instanceof PipeKitItem k)) return null;
        PipeSpec dflt = PipeSpec.ofTier(k.tier);
        var t = mods.eln.generic.ItemNbt.get(s);   // (null on a bare stack: the creative tab, a recipe's ingredient)
        if (t != null && t.contains(SIZE_KEY)) return new PipeSpec(PipeSpec.saneSize(t.getDoubleOr(SIZE_KEY, dflt.size())), k.alloy(), t.getBooleanOr(LIGHT_KEY, false));
        return dflt;
    }

    /** Set what a kit lays (its metal stays). */
    public static void setSpec(ItemStack s, PipeSpec spec) {
        if (!(s.getItem() instanceof PipeKitItem)) return;
        mods.eln.generic.ItemNbt.edit(s, t -> {
            t.putDouble(SIZE_KEY, spec.size());
            t.putBoolean(LIGHT_KEY, spec.light());
        });
    }

    /** A kit of a tier's item holding stock (empty if none); the old large alloy tier gives an alloy kit set to XL light. */
    public static ItemStack kit(int tier, int stock) {
        if (stock <= 0) return ItemStack.EMPTY;
        ItemStack s = new ItemStack(tier == 0 ? ElnRegistry.PIPE_KIT_IRON.get() : ElnRegistry.PIPE_KIT_ALLOY.get());
        KitItem.setLength(s, stock);
        if (tier >= 2) setSpec(s, PipeSpec.LARGE_ALLOY);
        return s;
    }

    /**
     * A kit with the stock of `voxels` of pipe spec, set to lay it (a pipe broken or picked: VoxelNode): exactly what
     * laying it took, whatever the pieces (stock units: PipeSpec.UNITS).
     */
    public static ItemStack forPipe(PipeSpec spec, int voxels) {
        return ofStock(spec, voxels * spec.stockPerVoxel());
    }

    /** A kit of spec's metal holding stock, set to lay spec (empty if none). */
    public static ItemStack ofStock(PipeSpec spec, int stock) {
        ItemStack s = kit(spec.alloy() ? 1 : 0, stock);
        if (!s.isEmpty() && !spec.equals(PipeSpec.ofTier(spec.alloy() ? 1 : 0))) setSpec(s, spec);
        return s;
    }

    /** Does the one kit `into` take all of `kit` (a kit of the same item, so of the same metal; room for its stock)? */
    public static boolean takesAll(ItemStack into, ItemStack kit) {
        return into.getCount() == 1 && kit.getCount() == 1 && Pourable.same(kit, into) && Pourable.room(into) >= Pourable.amount(kit);
    }

    /** Pours all of kit into `into` (KitItem.pour) and sets `into` to lay spec (the pipe bender's output topped up);
     *  false, and nothing changed, if it doesn't take all (takesAll). */
    public static boolean topUp(ItemStack into, ItemStack kit, PipeSpec spec) {
        if (!takesAll(into, kit)) return false;
        KitItem.pour(kit, into);
        setSpec(into, spec);
        return true;
    }

    /** The old large alloy kit made an alloy kit set to XL light, its stock kept (a player's inventory: KitItem.tick). */
    static ItemStack convert(ItemStack s) {
        if (!(s.getItem() instanceof PipeKitItem k) || k.tier < 2) return s;
        PipeSpec spec = specOf(s);
        ItemStack out = kit(1, length(s));
        if (!out.isEmpty()) setSpec(out, spec);
        return out;
    }

    /** Its name with what it lays at its setting: "Alloy Pipe Kit (12 blocks of 1.25 alloy)" (KitItem.nameWithLength's
     *  wording, of the voxels its stock lays). */
    @Override
    public Component getName(ItemStack stack) {
        PipeSpec spec = specOf(stack);
        return KitItem.nameWithLength(getDescriptionId(), KitSupply.PipeStock.voxels(length(stack), spec), mods.eln.i18n.I18N.tr(" of %1$", spec.name()));
    }

    /** A kit of a tier's item holding `voxels` of the tier's old pipe (iron 1, alloy 1.5), set to lay it (tests, and
     *  anything counting in a kit's own pipe as kits did before stock). */
    public static ItemStack kitVoxels(int tier, int voxels) {
        return kit(tier, voxels * PipeSpec.ofTier(tier).stockPerVoxel());
    }

    /** The voxels of its metal's old pipe a kit holds (whole voxels; tests). */
    public static int voxelsOf(ItemStack s) {
        return s.getItem() instanceof PipeKitItem k ? length(s) / PipeSpec.ofTier(k.metalTier()).stockPerVoxel() : 0;
    }

    public static ItemStack convertForTests(ItemStack s) {
        return convert(s);
    }

    @Override
    public ItemStack make(int len) {
        return kit(tier, len);
    }

    @Override
    public ItemStack make(ItemStack like, int len) {
        ItemStack s = kit(tier, len);
        if (!s.isEmpty() && like.getItem() instanceof PipeKitItem) setSpec(s, specOf(like));
        return s;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
                                java.util.function.Consumer<Component> out, net.minecraft.world.item.TooltipFlag flag) {
        PipeSpec spec = specOf(stack);
        out.accept(Component.literal(mods.eln.i18n.I18N.tr("Lays %1$ pipe", spec.name()) + ", " + mods.eln.sim.fluid.EaUnits.ratedLine(spec.workingPa(), spec.burstPa())
            + ", " + mods.eln.i18n.I18N.tr("%1$ flow", String.format("%.3gx", spec.kPerBlock() / PipeSpec.IRON.kPerBlock()))).withStyle(net.minecraft.ChatFormatting.GRAY));
        out.accept(Component.literal(mods.eln.i18n.I18N.tr("Stock: %1$ of size-1 pipe (holds %2$ blocks)", KitItem.blocksText(length(stack) / PipeSpec.UNITS),
            CAPACITY / PipeSpec.UNITS / KitItem.VOXELS_PER_BLOCK)).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    /**
     * Iron plates into an iron kit, like filling a bundle (as cable kits): click a stack onto the kit, or the kit onto
     * them. As many blocks as fit go in, PipeKitRecipes.PER_BLOCK plates each. Alloy plates don't go in: alloy pipe
     * comes only from the 230V Pipe Bender (PipeKitRecipes.handPlateTier).
     */
    @Override
    public boolean overrideOtherStackedOnMe(ItemStack self, ItemStack other, net.minecraft.world.inventory.Slot slot,
                                            net.minecraft.world.inventory.ClickAction action, net.minecraft.world.entity.player.Player player,
                                            net.minecraft.world.entity.SlotAccess carried) {
        return KitRecipes.clicked(self, metalTier(), other, PipeKitRecipes.handPlateTier(other), PipeKitRecipes.PER_BLOCK[metalTier()], PipeKitRecipes.stockPerBlock(metalTier()), other::shrink, slot, action, player);
    }

    @Override
    public boolean overrideStackedOnOther(ItemStack self, net.minecraft.world.inventory.Slot slot, net.minecraft.world.inventory.ClickAction action,
                                          net.minecraft.world.entity.player.Player player) {
        ItemStack plates = slot.getItem();
        return KitRecipes.clicked(self, metalTier(), plates, PipeKitRecipes.handPlateTier(plates), PipeKitRecipes.PER_BLOCK[metalTier()], PipeKitRecipes.stockPerBlock(metalTier()), n -> slot.safeTake(n, n, player), slot, action, player);
    }

    /** Sneak-right-click in the air: the radial that sets the pipe it lays (ToolbagItem.openKitRadial). */
    @Override
    public net.minecraft.world.InteractionResult use(Level level, Player player, net.minecraft.world.InteractionHand hand) {
        if (!player.isSecondaryUseActive() || hand != net.minecraft.world.InteractionHand.MAIN_HAND) return super.use(level, player, hand);
        if (player instanceof net.minecraft.server.level.ServerPlayer sp) ToolbagItem.openKitRadial(sp, player.getMainHandItem());
        return net.minecraft.world.InteractionResult.SUCCESS;
    }

    /** The tier of its metal's plates and kit recipes: 0 iron, 1 alloy (the old large kit too). */
    public int metalTier() {
        return alloy() ? 1 : 0;
    }

    /** A route, laid as a cable kit lays one (RoutePlacer; Baughn 2026-11-11: the one-straight-block click is gone). */
    @Override
    protected boolean place(net.minecraft.server.level.ServerPlayer sp, net.minecraft.server.level.ServerLevel sl, UseOnContext ctx) {
        return PipePlacer.use(sp, sl, ctx.getClickedPos(), ctx.getClickedFace(), ctx.getItemInHand(), ctx.getClickLocation());
    }

    /** Why a Pipes and Cables block at pos has no node: devices kept that this version cannot load, or not ready yet. */
    static String noNode(Level level, BlockPos pos) {
        String kept = mods.eln.node.NodeManager.instance.orphanNote(new Coordonate(pos, level));
        return kept != null ? kept : "the Pipes and Cables block here isn't ready; try again";
    }

    /** Put a part into the block at pos: a new voxel node in air (or anything replaceable), or into one already there. */
    public static String place(Level level, BlockPos pos, VoxelPart part, Player player) {
        if (level.isOutsideBuildHeight(pos)) return "outside the world's height";
        BlockState old = level.getBlockState(pos);
        VoxelNodeBlock block = ElnRegistry.VOXEL_NODE_BLOCK.get();
        if (old.getBlock() instanceof VoxelNodeBlock) {
            if (!(level.getBlockEntity(pos) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode node)) return noNode(level, pos);
            return node.addPart(part);
        }
        boolean mimic = Mimic.allowed(old);   // (a stair, fence, slab...: the voxel block takes its place and imitates it)
        if (!mimic && !(old.isAir() || old.canBeReplaced())) return "the block is solid";
        VoxelNode node = new VoxelNode();
        node.onBlockPlacedBy(new Coordonate(pos, level), mods.eln.misc.Direction.YN, player, ItemStack.EMPTY);
        if (mimic) {
            node.host = old;
            node.elementsChanged();
        }
        String err = node.addPart(part);
        if (err != null) {
            node.host = null;
            node.onBreakBlock();
            return err;
        }
        // (refused by the world, by another mod say. The node must not stay without its block, its pipe's port coupled
        // to the tank or pipe beside it. The part comes out first, without drops: nobody has paid for it yet, and a
        // node breaking drops its parts)
        if (!level.setBlock(pos, mimic ? VoxelNodeBlock.forHost(old) : block.stateFor(level, pos), 3)) {
            node.removePart(node.parts.indexOf(part), false);
            node.host = null;
            node.onBreakBlock();
            return "the block can't be placed here";
        }
        return null;
    }
}
