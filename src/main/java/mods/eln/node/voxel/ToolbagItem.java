package mods.eln.node.voxel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Toolbag (Baughn 2026-11-18, todos #510/#517): a bag of cable and pipe kits (KITS slots) and a pair of shears
 * (SHEARS_SLOT: a left-click cuts cables and pipes back into the bag, ToolbagShears), used in place of a kit. Right-click in the air opens it (ToolbagMenu).
 * Right-click on a cable or pipe takes its kind from the bag and starts or finishes a route as that kit would (an error
 * if the bag holds none); on a port (a machine's connector, a fitting's pin, a fluid port) it starts with the bag's kit
 * that fits it, whatever was chosen last, or for a pipe port or power terminal offers the radial of the kits that fit
 * it (fitAt); right-click anywhere else to start a route, or sneak-right-click,
 * opens a radial menu of the kinds it holds (client ToolbagRadial; kind or voltage, then cross-section, then colour),
 * the start kept. The route is laid from the bag's kits of the chosen kind together (supply). With a route on, the
 * radial also offers Undo and Cancel (the bag's sneak-click opens the radial instead of undoing).
 */
public class ToolbagItem extends Item implements PipeTool {
    public static final int KITS = 15, SHEARS_SLOT = 15, SLOTS = 16;

    public ToolbagItem(Properties p) {
        // (its kits are listed by kind in its tooltip: not again one by one, as the container's own tooltip would)
        super(p.stacksTo(1).component(DataComponents.TOOLTIP_DISPLAY,
            net.minecraft.world.item.component.TooltipDisplay.DEFAULT.withHidden(DataComponents.CONTAINER, true)));
    }

    // ---- what it holds

    /** What may go in slot k: a cable or pipe kit; the shears slot vanilla shears. */
    public static boolean accepts(int k, ItemStack s) {
        if (s.isEmpty()) return false;
        if (k == SHEARS_SLOT) return s.getItem() instanceof net.minecraft.world.item.ShearsItem;
        return s.getItem() instanceof CableKitItem || s.getItem() instanceof PipeKitItem;
    }

    public static NonNullList<ItemStack> contents(ItemStack bag) {
        NonNullList<ItemStack> out = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        bag.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).copyInto(out);
        return out;
    }

    public static void setContents(ItemStack bag, List<ItemStack> items) {
        bag.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
    }

    /**
     * A kind of kit: a cable tier with a power cable's cross-section and colour (-1 for the others), or pipe of a metal
     * (tier 0 iron, 1 alloy) with a size (mm2: PipeSpec.sizeIndex) and wall (colour: 1 light, 0 standard). The bag's
     * pipe kits are its stock of their metal (Kind.of: size and wall -1); what it lays is the chosen kind's size and
     * wall (Baughn 2026-12-05: one kit per metal, the pipe a setting).
     */
    public record Kind(boolean pipe, int tier, int mm2, int colour) {
        static Kind of(ItemStack kit) {
            if (kit.getItem() instanceof PipeKitItem p) return new Kind(true, p.metalTier(), -1, -1);
            if (kit.getItem() instanceof CableKitItem c) return cable(c.tier, CableKitItem.specOf(kit));
            return null;
        }

        public static Kind cable(int tier, CableSpec spec) {
            if (CableSpec.power(tier) && spec == null) spec = CableSpec.preset(tier);   // (a cable laid without one: the preset)
            return spec == null ? new Kind(false, tier, -1, -1) : new Kind(false, tier, spec.mm2(), spec.colour());
        }

        CableSpec spec() {
            return pipe || mm2 < 0 ? null : new CableSpec(mm2, colour);
        }

        /** A pipe kind laying spec. */
        public static Kind pipe(PipeSpec spec) {
            return new Kind(true, spec.alloy() ? 1 : 0, spec.sizeIndex(), spec.light() ? 1 : 0);
        }

        /** What a pipe kind lays (a stock kind, size -1: its metal's old pipe). */
        public PipeSpec pipeSpec() {
            if (!pipe) return null;
            return mm2 < 0 ? PipeSpec.ofTier(tier) : new PipeSpec(PipeSpec.sizeAt(mm2), tier >= 1, colour == 1);
        }

        /** The stock a pipe kind lays from (its metal's kits), else itself. */
        public Kind stock() {
            return pipe ? new Kind(true, tier, -1, -1) : this;
        }

        /** The kind's first-ring name: a pipe's, or a cable's voltage or kind. */
        public String first() {
            if (pipe) return tier >= 1 ? "Alloy pipe" : "Iron pipe";
            return switch (tier) {
                case 0 -> "Signal";
                case 1, 2, 3, 4, CablePart.KV -> CableSpec.voltsLabel(tier);
                case 5 -> "Thermal";
                default -> "Bus";
            };
        }

        /** Its cross-section ("2.5 mm²"), or "". */
        public String size() {
            if (pipe) return mm2 < 0 ? "" : PipeSpec.sizeLabel(PipeSpec.sizeAt(mm2));
            if (mm2 < 0) return "";
            return CableSpec.mm2Number(CableSpec.MM2[mm2]) + " mm²";
        }

        /** Its colour's name, or "". */
        public String colourName() {
            if (pipe) return colour < 0 ? "" : colour == 1 ? "light wall" : "standard wall";
            return colour < 0 ? "" : mods.eln.bus.BusChannel.dyeName(colour);
        }

        /** Its family as the player names it: its first-ring name, power cables of any voltage together ("Signal
         *  cable", "Power cable", "Thermal cable", "Bus cable", "Iron pipe"; the kit a port takes that the bag lacks). */
        public String familyLabel() {
            if (pipe) return first();
            return (CableSpec.power(tier) ? "Power" : first()) + " cable";
        }

        /** Does a port of this kind ask which kit (the radial, filtered to the kits that fit it) rather than take it:
         *  pipes and power cables (Baughn 2026-12-10: the bag may hold many kits that fit, and holding one alone may be
         *  only because the others ran out). A signal, bus or thermal port has one obvious kit. */
        public boolean asks() {
            return pipe || CableSpec.power(tier);
        }

        /** Its family's key in the bag's data (LAST_KEY): a pipe's metal, power, or another cable's tier. */
        String family() {
            return pipe ? "pipe" + tier : CableSpec.power(tier) ? "power" : "cable" + tier;
        }

        public String label() {
            if (pipe) return mm2 < 0 ? first() : first() + ", " + size() + ", " + colourName();
            if (mm2 < 0) return first() + " cable";
            return first() + ", " + size() + ", " + colourName();
        }

        int[] ints() {
            return new int[]{pipe ? 1 : 0, tier, mm2, colour};
        }

        static Kind of(int[] a) {
            if (a == null || a.length != 4) return null;
            // (a bag set to the old large alloy pipe: alloy, XL light)
            if (a[0] == 1 && a[1] >= 2) return pipe(PipeSpec.LARGE_ALLOY);
            return new Kind(a[0] == 1, a[1], a[2], a[3]);
        }
    }

    /** The kinds the bag holds, with the voxels of each (in slot order). */
    public static Map<Kind, Integer> kinds(ItemStack bag) {
        Map<Kind, Integer> out = new LinkedHashMap<>();
        var c = contents(bag);
        for (int k = 0; k < KITS; k++) {
            Kind kind = Kind.of(c.get(k));
            if (kind != null) out.merge(kind, KitItem.length(c.get(k)), Integer::sum);
        }
        return out;
    }

    static final String SEL_KEY = "toolbagKind";

    /** The kind chosen last (null if none). */
    public static Kind selected(ItemStack bag) {
        var data = bag.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        return Kind.of(data.copyTag().getIntArray(SEL_KEY).orElse(null));
    }

    /** The kind chosen last in each family (Kind.family: a pipe's metal with its size and wall, the power cable, ...). */
    static final String LAST_KEY = "toolbagLast";

    /** Choose kind k (the radial's choice, or the kind a click started from): it lays the route, and is the one its
     *  family's ports take first next time (last), whatever is chosen later in another family. */
    public static void select(ItemStack bag, Kind k) {
        CustomData.update(DataComponents.CUSTOM_DATA, bag, t -> {
            t.putIntArray(SEL_KEY, k.ints());
            var last = t.getCompoundOrEmpty(LAST_KEY);
            last.putIntArray(k.family(), k.ints());
            t.put(LAST_KEY, last);
        });
    }

    /** The kind chosen last in k's family, or null. */
    static Kind last(ItemStack bag, Kind k) {
        var data = bag.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        Kind l = Kind.of(data.copyTag().getCompoundOrEmpty(LAST_KEY).getIntArray(k.family()).orElse(null));
        return l != null && l.family().equals(k.family()) ? l : null;
    }

    /** The bag's kits of its chosen kind as one supply; null if none is chosen or it holds none of it. */
    public static KitSupply supply(ItemStack bag) {
        Kind k = selected(bag);
        if (k == null || !kinds(bag).containsKey(k.stock())) return null;
        return supply(bag, k);
    }

    static KitSupply supply(ItemStack bag, Kind kind) {
        return new KitSupply() {
            public boolean pipe() {
                return kind.pipe();
            }

            public int tier() {
                return kind.pipe() ? kind.pipeSpec().legacyTier() : kind.tier();
            }

            public KitSpec spec() {
                return kind.pipe() ? kind.pipeSpec() : kind.spec();
            }

            public int length() {
                int held = kinds(bag).getOrDefault(kind.stock(), 0);
                return kind.pipe() ? PipeStock.voxels(held, kind.pipeSpec()) : held;
            }

            public void take(int len) {
                var c = contents(bag);
                if (kind.pipe()) len = PipeStock.stock(len, kind.pipeSpec());   // (pipe: the stock that much takes)
                for (int k = 0; k < KITS && len > 0; k++) {
                    ItemStack s = c.get(k);
                    if (!kind.stock().equals(Kind.of(s))) continue;
                    int have = KitItem.length(s), t = Math.min(have, len);
                    len -= t;
                    if (have - t <= 0) c.set(k, ItemStack.EMPTY);
                    else KitItem.setLength(s, have - t);
                }
                setContents(bag, c);
            }

            @Override
            public String holder() {
                return "the Toolbag";
            }

            @Override
            public String undoSentence() {
                return "Sneak-click for Undo.";
            }

            @Override
            public String cancelClause() {   // (the radial's Cancel, as cancelSentence)
                return "sneak-click for Cancel";
            }

            @Override
            public String cancelSentence() {   // (the radial's Cancel)
                return "Sneak-click for Cancel.";
            }

        };
    }

    // ---- using it

    /** A click kept to start a route at once its kind is chosen (the radial): where, when, and the eye it was traced
     *  from (VoxelNode.eyeOf: replayed later it must mean the same cable or pin, wherever the player then stands). */
    record Click(net.minecraft.resources.ResourceKey<Level> dim, BlockPos pos, net.minecraft.core.Direction face, Vec3 hit, Vec3 eye, long time) {
    }

    /** Per player: the click waiting for the radial's choice; the click the bag's current route started at. */
    static final Map<UUID, Click> PENDING = new java.util.concurrent.ConcurrentHashMap<>(), STARTED = new java.util.concurrent.ConcurrentHashMap<>();
    /** A pending click is kept this long (ticks). */
    static final long PENDING_TICKS = 20 * 30;

    /** Is a click waiting for the radial's choice (GameTests)? */
    public static boolean pendingForTests(UUID p) {
        return PENDING.containsKey(p);
    }

    /** The player's route as if begun at pos (GameTests). */
    public static void startedAtForTests(UUID p, BlockPos pos) {
        STARTED.computeIfPresent(p, (id, c) -> new Click(c.dim(), pos, c.face(), Vec3.atCenterOf(pos), c.eye(), c.time()));
    }

    public static void forget(UUID p) {
        PENDING.remove(p);
        STARTED.remove(p);
        LAST_RADIAL.remove(p);
    }

    static boolean routing(Player p) {
        return RoutePlacer.active(p.getUUID());
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!level.isClientSide() && player instanceof ServerPlayer sp && ToolbagShears.active(sp.getUUID())) {
            ToolbagShears.cancel(sp, mods.eln.i18n.I18N.tr("Cut cancelled"));
            return InteractionResult.SUCCESS;
        }
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            if (sp.isSecondaryUseActive()) openRadial(sp, player.getMainHandItem(), null);
            else ToolbagMenu.open(sp);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (ctx.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (ctx.getLevel().isClientSide()) return InteractionResult.SUCCESS;   // (consumed: no inventory opens on a block click)
        if (ctx.getPlayer() instanceof ServerPlayer sp && ctx.getLevel() instanceof ServerLevel sl)
            click(sp, sl, ctx.getItemInHand(), ctx.getClickedPos(), ctx.getClickedFace(), ctx.getClickLocation(), VoxelNode.eyeOf(sp), sp.isSecondaryUseActive());
        return InteractionResult.SUCCESS;
    }

    /** A right-click on a block with the bag (sneak: the radial). */
    public static void click(ServerPlayer p, ServerLevel level, ItemStack bag, BlockPos pos, net.minecraft.core.Direction face, Vec3 hit, boolean sneak) {
        click(p, level, bag, pos, face, hit, VoxelNode.eyeOf(p, hit), sneak);
    }

    /** ... traced from eye (VoxelNode.eyeOf; null: the point hit alone). */
    public static void click(ServerPlayer p, ServerLevel level, ItemStack bag, BlockPos pos, net.minecraft.core.Direction face, Vec3 hit, Vec3 eye, boolean sneak) {
        if (ToolbagShears.active(p.getUUID())) {   // (a right-click cancels a cut)
            ToolbagShears.cancel(p, mods.eln.i18n.I18N.tr("Cut cancelled"));
            return;
        }
        Click c = new Click(level.dimension(), pos, face, hit, eye, level.getGameTime());
        boolean routing = routing(p), reach = CablePlacer.reachable(p, pos, hit);
        if (sneak) {   // (always the radial, a route on or not)
            Fit fit = routing || !reach ? Fit.NONE : fitAt(level, bag, pos, face, hit, eye, true);
            // (all it holds; at a port, one that starts there preselected, the kind its preview marks)
            openRadial(p, bag, routing || !reach ? null : c, kinds(bag), fit.kind() != null ? fit.kind() : selected(bag));
            return;
        }
        if (!reach) {
            KitPreview.note(p, mods.eln.i18n.I18N.tr("Out of reach"));
            return;
        }
        if (!routing) {
            Fit fit = fitAt(level, bag, pos, face, hit, eye, false);
            if (fit.kind() == null && fit.refusal() == null) {   // (no port, cable or pipe there: which kind to lay from here?)
                openRadial(p, bag, c);
                return;
            }
            if (fit.kind() == null) {
                KitPreview.note(p, fit.refusal());
                return;
            }
            if (fit.menu() != null) {   // (a pipe port, a power terminal: which of the kits that fit it)
                openRadial(p, bag, c, fit.menu(), fit.kind());
                return;
            }
            select(bag, fit.kind());
            STARTED.put(p.getUUID(), c);
            lay(p, level, supply(bag, fit.kind()), c);
            return;
        }
        KitSupply s = supply(bag);
        if (s == null) {
            KitPreview.note(p, mods.eln.i18n.I18N.tr("Out of this kit in toolbag"));
            return;
        }
        lay(p, level, s, c);
    }

    static void lay(ServerPlayer p, ServerLevel level, KitSupply s, Click c) {
        RoutePlacer.use(p, level, c.pos(), c.face(), s, c.hit(), c.eye(), false);
    }

    /** The kind of the cable or pipe under the click (a knuckle's cable too), or null. */
    static Kind kindAt(Level level, BlockPos pos, Vec3 hit, Vec3 eye) {
        if (hit == null || !(level.getBlockEntity(pos) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode n)) return null;
        int idx = n.aimed(eye, hit).part();   // (by the line of sight: VoxelPick)
        if (idx < 0) return null;
        VoxelPart part = n.parts.get(idx);
        if (part instanceof CablePart cp) return Kind.cable(cp.tier, cp.spec);
        if (part instanceof PipePart pp) return Kind.pipe(pp.spec);
        return null;
    }

    /** What a click with no route on starts from (fitAt): the bag's kind for it, or why nothing starts; both null: no
     *  port, cable or pipe there (the radial asks, of all it holds). With a menu: the port asks (Kind.asks), the radial
     *  offers the bag's kinds that fit it (held voxels), kind preselected. */
    record Fit(Kind kind, String refusal, Map<Kind, Integer> menu) {
        static final Fit NONE = new Fit(null, null, null);

        Fit(Kind kind, String refusal) {
            this(kind, refusal, null);
        }
    }

    /** A kind of each family a port may take (each power tier), to name the one a bag without it lacks (fitAt). */
    static final List<Kind> FAMILIES = families();

    private static List<Kind> families() {
        List<Kind> out = new ArrayList<>();
        out.add(new Kind(false, 0, -1, -1));
        for (int t : CableSpec.POWER_TIERS) out.add(new Kind(false, t, -1, -1));
        out.add(new Kind(false, 5, -1, -1));
        out.add(new Kind(false, CablePart.BUS, -1, -1));
        out.add(new Kind(true, 0, -1, -1));
        out.add(new Kind(true, 1, -1, -1));
        return out;
    }

    /**
     * What a click with no route on starts from, whatever was chosen last (Baughn 2026-12-09: "the toolbag should be
     * stateless, which means every port needs to be available"): a cable or pipe clicked, its own kind (a cable's colour
     * must match); a port, the bag's kinds whose spec starts there (RoutePlacer.Spec.portStart: a machine's or device's
     * connector of the kit's kind, the one nearest the click, a power cable of the device's voltage; a fitting's signal
     * pin; a fluid port). The port is the end nearest where the line of sight met what it picked (VoxelNode.met). A
     * signal, bus or thermal port takes its kit at once; a pipe port or power terminal (Kind.asks) offers the radial,
     * filtered to the bag's kinds that fit it, even one (Baughn 2026-12-10). Preferred, and preselected: the kind
     * chosen last, then the one last chosen in its family (a pipe's size and wall kept per metal), then slot order. A
     * port refused (a pin whose cable runs on, a port already piped) gives its kind's reason; a port nothing in the bag
     * fits names the kit missing; a bare surface (a floor by a machine too) has no port. sneak: for a sneak-click
     * and its preview, as its radial offers all the bag holds: a power cable of any voltage fits.
     */
    static Fit fitAt(Level level, ItemStack bag, BlockPos pos, net.minecraft.core.Direction face, Vec3 hit, Vec3 eye, boolean sneak) {
        Kind on = kindAt(level, pos, hit, eye);
        if (on != null)
            return kinds(bag).containsKey(on.stock()) ? new Fit(on, null) : new Fit(null, mods.eln.i18n.I18N.tr("No %1$ kit in toolbag", on.label()));
        if (hit == null || !portsMayBeAt(level, pos)) return Fit.NONE;
        Vec3 met = metAt(level, pos, hit, eye);
        List<Kind> fits = new ArrayList<>();
        List<CableRouter.End> ends = new ArrayList<>();
        int best = -1;
        double bestD = Double.MAX_VALUE;
        String refused = null;
        for (Kind k : candidates(bag)) {
            RoutePlacer.Click c = portStart(level, bag, k, pos, face, hit, eye, sneak);
            if (c == null) continue;
            if (c.at() == null) {
                if (refused == null) refused = c.refusal();
                continue;
            }
            fits.add(k);
            ends.add(c.at());
            double d = Math.pow(c.at().x() - met.x * 16, 2) + Math.pow(c.at().y() - met.y * 16, 2) + Math.pow(c.at().z() - met.z * 16, 2);
            if (d < bestD - 1e-6) {   // (an end as near: the earlier kind)
                best = fits.size() - 1;
                bestD = d;
            }
        }
        if (best >= 0) {
            Kind k = fits.get(best);
            if (!k.asks()) return new Fit(k, null);
            // (the radial: every kind held that starts at this same port, the preferred one preselected)
            var held = kinds(bag);
            Map<Kind, Integer> menu = new LinkedHashMap<>();
            for (int i = 0; i < fits.size(); i++)
                if (fits.get(i).asks() && RoutePlacer.sameSpot(ends.get(i), ends.get(best))) menu.putIfAbsent(fits.get(i).stock(), held.get(fits.get(i).stock()));
            return new Fit(k, null, menu);
        }
        if (refused != null) return new Fit(null, refused);
        // (nothing held fits: the kits that would; a family all of whose kinds fit by its name, "Power cable")
        Map<String, List<Kind>> missing = new LinkedHashMap<>(), family = new LinkedHashMap<>();
        for (Kind k : FAMILIES) {
            family.computeIfAbsent(k.family(), f -> new ArrayList<>()).add(k);
            RoutePlacer.Click c = portStart(level, bag, k, pos, face, hit, eye, sneak);
            if (c == null) continue;
            if (c.at() == null) refused = refused == null ? c.refusal() : refused;
            else missing.computeIfAbsent(k.family(), f -> new ArrayList<>()).add(k);
        }
        List<String> names = new ArrayList<>();
        for (var e : missing.entrySet()) {
            if (e.getValue().size() > 1 && e.getValue().size() == family.get(e.getKey()).size()) names.add(e.getValue().get(0).familyLabel());
            else for (Kind k : e.getValue()) names.add(k.label());
        }
        if (!names.isEmpty())
            return new Fit(null, mods.eln.i18n.I18N.tr("No %1$ kit in toolbag", String.join(" " + mods.eln.i18n.I18N.tr("or") + " ", names)));
        return refused != null ? new Fit(null, refused) : Fit.NONE;
    }

    /** The kinds a port may take from the bag, in their order of preference (fitAt): the kind chosen last, then for each
     *  kind held in slot order the one last chosen in its family if held (a pipe's metal: its size and wall), then it. */
    static List<Kind> candidates(ItemStack bag) {
        Kind sel = selected(bag);
        var held = kinds(bag).keySet();
        List<Kind> out = new ArrayList<>();
        if (sel != null && held.contains(sel.stock())) out.add(sel);
        for (Kind k : held) {
            Kind l = last(bag, k);
            if (l != null && held.contains(l.stock()) && !out.contains(l)) out.add(l);
            if (!out.contains(k)) out.add(k);
        }
        return out;
    }

    /** Where the line of sight from eye met what it picked at hit (world, blocks: VoxelNode.met); off a voxel block, hit. */
    static Vec3 metAt(Level level, BlockPos pos, Vec3 hit, Vec3 eye) {
        if (!(mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level)) instanceof VoxelNode v)) return hit;
        VoxelPick.Met m = v.met(eye, hit);
        return new Vec3(pos.getX() + m.x(), pos.getY() + m.y(), pos.getZ() + m.z());
    }

    /** May the block at pos have a port: a node (a multiblock's ghost cells too), a block entity, a ghost block? Else
     *  it is a bare surface, asked no further. */
    static boolean portsMayBeAt(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) != null || level.getBlockState(pos).getBlock() instanceof mods.eln.ghost.GhostBlock
            || mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(pos, level)) != null;
    }

    /** Kind k's start at a port there (its spec's portStart: an end, a port refused), or null. */
    static RoutePlacer.Click portStart(Level level, ItemStack bag, Kind k, BlockPos pos, net.minecraft.core.Direction face, Vec3 hit, Vec3 eye, boolean anyVoltage) {
        KitSupply s = supply(bag, k);
        return RoutePlacer.of(s).portStart(level, pos, face, hit, eye, s.tier(), s.spec(), anyVoltage);
    }

    // ---- the radial: the server sends the kinds it holds, the client sends the choice back

    /** Open the radial on p's client (packetToolbagRadial): the kinds in the bag, the one chosen, whether a route is on. */
    static void openRadial(ServerPlayer p, ItemStack bag, Click start) {
        openRadial(p, bag, start, kinds(bag), selected(bag));
    }

    /** ... offering these kinds (a port's: those that fit it), sel preselected. */
    static void openRadial(ServerPlayer p, ItemStack bag, Click start, Map<Kind, Integer> kinds, Kind sel) {
        boolean routing = routing(p);
        if (kinds.isEmpty() && !routing) {
            KitPreview.note(p, mods.eln.i18n.I18N.tr("Toolbag is empty"));
            return;
        }
        RoutePlacer.touch(p.getUUID(), p.level().getGameTime());   // (the radial open isn't idleness)
        if (start != null) PENDING.put(p.getUUID(), start);
        else PENDING.remove(p.getUUID());
        sendRadial(p, routing, sel, kinds);
    }

    /**
     * A pipe kit's own radial (sneak-right-click in the air with the kit: PipeKitItem.use): the Toolbag's, with its
     * one metal and the size and wall rings (Baughn 2026-12-05: the pipe a kit lays is a setting on it). The choice
     * comes back as the bag's does (choice) and sets the kit.
     */
    public static void openKitRadial(ServerPlayer p, ItemStack kit) {
        if (!(kit.getItem() instanceof PipeKitItem)) return;
        Map<Kind, Integer> kinds = new LinkedHashMap<>();
        kinds.put(Kind.of(kit), KitItem.length(kit));
        sendRadial(p, RADIAL_KIT, Kind.pipe(PipeKitItem.specOf(kit)), kinds);
    }

    /** The radial's mode byte: the bag's, the bag's with a route on (Undo, Cancel), a lone pipe kit's. */
    public static final int RADIAL_BAG = 0, RADIAL_ROUTING = 1, RADIAL_KIT = 2;

    static void sendRadial(ServerPlayer p, boolean routing, Kind sel, Map<Kind, Integer> kinds) {
        sendRadial(p, routing ? RADIAL_ROUTING : RADIAL_BAG, sel, kinds);
    }

    /** Per player: the radial sent last, its preselected kind and its kinds (GameTests: radialForTests). */
    static final Map<UUID, Object[]> LAST_RADIAL = new java.util.concurrent.ConcurrentHashMap<>();

    /** The kinds the radial sent to p last offered, its preselected kind first (null if none); null if none was sent. */
    public static List<Kind> radialForTests(UUID p) {
        Object[] r = LAST_RADIAL.get(p);
        if (r == null) return null;
        List<Kind> out = new ArrayList<>();
        out.add((Kind) r[0]);
        @SuppressWarnings("unchecked") var kinds = (Map<Kind, Integer>) r[1];
        out.addAll(kinds.keySet());
        return out;
    }

    static void sendRadial(ServerPlayer p, int mode, Kind sel, Map<Kind, Integer> kinds) {
        LAST_RADIAL.put(p.getUUID(), new Object[]{sel, new LinkedHashMap<>(kinds)});
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(mods.eln.Eln.packetToolbagRadial);
            out.writeByte(mode);
            for (int v : sel == null ? new int[]{-2, -2, -2, -2} : sel.ints()) out.writeByte(v);
            out.writeShort(kinds.size());
            for (var e : kinds.entrySet()) {
                for (int v : e.getKey().ints()) out.writeByte(v);
                out.writeInt(e.getValue());
            }
        } catch (IOException ignored) {
        }
        mods.eln.network.ElnNet.sendToPlayer(p, bos);
    }

    /** The radial's actions (packetToolbagChoice's first byte). */
    public static final int CHOOSE = 0, UNDO = 1, CANCEL = 2;

    /** packetToolbagChoice from p's client: CHOOSE (kind's four bytes), UNDO or CANCEL. */
    public static void choice(ServerPlayer p, DataInputStream in) throws IOException {
        int action = in.readByte();
        int[] k = action == CHOOSE ? new int[]{in.readByte(), in.readByte(), in.readByte(), in.readByte()} : null;
        choice(p, action, Kind.of(k));
    }

    /** Tells the player what the Toolbag now lays. */
    private static void noteChosen(ServerPlayer p, Kind kind) {
        KitPreview.tell(p, mods.eln.i18n.I18N.tr("Toolbag: %1$", kind.label()));
    }

    public static void choice(ServerPlayer p, int action, Kind kind) {
        ItemStack bag = p.getMainHandItem();
        // (a pipe kit's own radial: the pipe it lays, of its metal)
        if (bag.getItem() instanceof PipeKitItem k && action == CHOOSE && kind != null && kind.pipe() && kind.tier() == k.metalTier()) {
            PipeSpec spec = kind.pipeSpec();
            KitSupply was = KitSupply.of(bag);
            PipeKitItem.setSpec(bag, spec);
            // (a route on goes on as the new pipe, as the bag's does)
            boolean route = !spec.equals(was.spec()) && RoutePlacer.relay(p.getUUID(), was, KitSupply.of(bag));
            KitPreview.tell(p, mods.eln.i18n.I18N.tr(route ? "Pipe kit: %1$ (route kept)" : "Pipe kit: %1$", kind.label()));
            return;
        }
        if (!(bag.getItem() instanceof ToolbagItem) || !(p.level() instanceof ServerLevel level)) return;
        Click pending = PENDING.remove(p.getUUID());
        RoutePlacer.touch(p.getUUID(), level.getGameTime());
        if (action == UNDO || action == CANCEL) {
            if (action == CANCEL) {
                boolean had = RoutePlacer.drop(p.getUUID()) != null;
                STARTED.remove(p.getUUID());
                if (had) KitPreview.note(p, mods.eln.i18n.I18N.tr("Route cancelled"));
            } else RoutePlacer.undo(p, level);
            return;
        }
        if (kind == null || !kinds(bag).containsKey(kind.stock())) {
            KitPreview.note(p, mods.eln.i18n.I18N.tr("Kit not in toolbag"));
            return;
        }
        Kind was = selected(bag);
        select(bag, kind);
        KitSupply s = supply(bag, kind);
        if (routing(p)) {
            if (kind.equals(was)) return;
            if (kind.pipe() && was != null && was.pipe() && RoutePlacer.relay(p.getUUID(), supply(bag, was), s)) {   // (as the pipe kit's own radial)
                KitPreview.tell(p, mods.eln.i18n.I18N.tr("Switched to %1$ (route kept)", kind.label()));
                return;
            }
            Click start = STARTED.get(p.getUUID());
            RoutePlacer.Plan old = RoutePlacer.drop(p.getUUID());
            if (start == null || start.dim() != level.dimension()) {
                KitPreview.note(p, mods.eln.i18n.I18N.tr("Route reset (%1$)", kind.label()));
                return;
            }
            boolean same = old.kind == RoutePlacer.of(s);
            String why = mods.eln.i18n.I18N.tr("too far");
            RoutePlacer.Plan plan = null;
            if (level.hasChunksAt(start.pos().offset(-2, -2, -2), start.pos().offset(2, 2, 2))) {   // (what a click looks at; nothing is loaded for it)
                RoutePlacer.use(p, level, start.pos(), start.face(), s, start.hit(), start.eye(), false, true);
                if (same) RoutePlacer.addWaypoints(p.getUUID(), old.waypoints);
                plan = RoutePlacer.plan(p.getUUID());
                why = plan == null ? null : RoutePlacer.lapse(plan, level.getGameTime(), true, true, RoutePlacer.from(plan, p));
            }
            if (plan == null || why != null) {   // (it can't start there: a note says why; or it would lapse on the next tick)
                RoutePlacer.drop(p.getUUID());
                KitPreview.tell(p, why == null ? mods.eln.i18n.I18N.tr("%1$ route cancelled", old.kind.title())
                    : mods.eln.i18n.I18N.tr("%1$ route cancelled (%2$)", old.kind.title(), why));
            } else if (same) {
                KitPreview.tell(p, mods.eln.i18n.I18N.tr(old.waypoints.isEmpty() ? "Switched to %1$" : "Switched to %1$ (waypoints kept)", kind.label()));
            } else KitPreview.tell(p, mods.eln.i18n.I18N.tr("Restarted as %1$", kind.label()));
            return;
        }
        if (pending == null) {
            noteChosen(p, kind);
            return;
        }
        if (pending.dim() != level.dimension() || level.getGameTime() - pending.time() > PENDING_TICKS
            || p.position().distanceToSqr(pending.hit()) > 10 * 10) {
            noteChosen(p, kind);
            return;
        }
        STARTED.put(p.getUUID(), pending);
        lay(p, level, s, pending);
    }

    /** The packetToolbagChoice bytes for an action (the client's radial). */
    public static byte[] choicePacket(int action, int[] kind) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(mods.eln.Eln.packetToolbagChoice);
        bos.write(action);
        if (kind != null) for (int v : kind) bos.write(v);
        return bos.toByteArray();
    }

    // ---- display

    @Override
    public Component getName(ItemStack stack) {
        Kind k = selected(stack);
        var n = Component.translatable(getDescriptionId());
        return k == null ? n : n.append(" (" + k.label() + ")");
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
                                java.util.function.Consumer<Component> out, net.minecraft.world.item.TooltipFlag flag) {
        out.accept(Component.literal(mods.eln.i18n.I18N.tr("Can place or remove cables and pipes")).withStyle(net.minecraft.ChatFormatting.GRAY));
        var kinds = kinds(stack);
        for (var e : kinds.entrySet()) {
            int v = e.getValue();
            if (e.getKey().pipe()) {   // (pipe: its metal's stock)
                out.accept(Component.literal(e.getKey().label() + ": " + mods.eln.i18n.I18N.tr("%1$ of size-1 pipe", KitItem.blocksText(v / PipeSpec.UNITS))).withStyle(net.minecraft.ChatFormatting.GRAY));
                continue;
            }
            out.accept(Component.literal(e.getKey().label() + ": " + KitItem.blocksText(v)).withStyle(net.minecraft.ChatFormatting.GRAY));
        }
    }
}
