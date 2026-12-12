package mods.eln.client;

import mods.eln.client.gui.RadialMenu;
import mods.eln.network.ElnNet;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CableSpec;
import mods.eln.node.voxel.ToolbagItem;
import mods.eln.node.voxel.ToolbagItem.Kind;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Toolbag's radial (packetToolbagRadial from ToolbagItem.openRadial): the inner ring the kinds it holds by pipe or
 * cable voltage (and kind), the next the cross-sections of the power cable picked, the outer their colours. A pick that
 * leaves no choice on the rings beyond takes the kind (packetToolbagChoice), as does the centre; Esc keeps the old one.
 * With a route on, the inner ring also has Undo (the last waypoint) and Cancel.
 * <p>
 * Colour-coded, in muted tints (Baughn 2026-12-09: "low saturation; we don't want to make it harder to read"): each
 * family of kinds has a hue (power cables, signal, thermal, the field bus, pipes; Undo and Cancel stay grey), its
 * kinds on the inner ring shades of it (tint; the power tiers a progression, 48 V lightest to 11 kV darkest); the sizes and pipe walls are shades of the picked kind's hue, a
 * cable's colours their jacket's dye, muted. The centre text has a newline where it may split (RadialMenu.fitCentre).
 */
final class ToolbagRadial {
    private ToolbagRadial() {
    }

    static void open(DataInputStream in) throws IOException {
        int mode = in.readByte();
        boolean routing = mode == ToolbagItem.RADIAL_ROUTING, kit = mode == ToolbagItem.RADIAL_KIT;
        int[] sel = {in.readByte(), in.readByte(), in.readByte(), in.readByte()};
        int n = in.readShort();
        Map<Kind, Integer> kinds = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            Kind k = new Kind(in.readByte() == 1, in.readByte(), in.readByte(), in.readByte());
            kinds.put(k, in.readInt());
        }
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.screen() != null) return;
        mc.gui.setScreen(create(routing, kit, new Kind(sel[0] == 1, sel[1], sel[2], sel[3]), kinds));
    }

    /** The families' hues (degrees): power amber, signal green (as EA's signal tint), thermal copper red, the field
     *  bus purple (as its jacket), pipes steel blue. */
    static final float HUE_POWER = 38, HUE_SIGNAL = 140, HUE_THERMAL = 5, HUE_BUS = 275, HUE_PIPE = 210;
    /** The power family's saturation: enough to read as amber (Baughn 2026-12-09, from AdventurAgent's palette A),
     *  still muted beside a full amber; the other families keep RadialMenu.TINT_SATURATION. */
    static final float SATURATION_POWER = 50;
    /** The power tiers' ramp, as shades of the band: 48 V the lightest (1), 11 kV the darkest (POWER_DARKEST), in
     *  even steps of lightness (a progression, Baughn). */
    static final double POWER_DARKEST = 0.1;

    /** A kind's family saturation. */
    static float saturation(Kind k) {
        return !k.pipe() && CableSpec.power(k.tier()) ? SATURATION_POWER : RadialMenu.TINT_SATURATION;
    }

    /** A kind's family hue. */
    static float hue(Kind k) {
        if (k.pipe()) return HUE_PIPE;
        if (CableSpec.power(k.tier())) return HUE_POWER;
        if (k.tier() == CablePart.BUS) return HUE_BUS;
        return k.tier() >= 0 && k.tier() < CablePart.TIERS.length && CablePart.TIERS[k.tier()].thermal() ? HUE_THERMAL : HUE_SIGNAL;
    }

    /** An inner-ring kind's tint: its family's hue; the power tiers from 48 V lightest to 11 kV darkest, iron pipe
     *  darker than alloy. */
    static int tint(Kind k) {
        if (k.pipe()) return RadialMenu.tint(HUE_PIPE, (int) mods.eln.misc.Utils.limit(k.tier(), 0, 1), 2);
        if (CableSpec.power(k.tier()))
            return RadialMenu.tint(HUE_POWER, SATURATION_POWER, 1 - (1 - POWER_DARKEST) * CableSpec.rank(k.tier()) / (CableSpec.POWER_TIERS.length - 1));
        return RadialMenu.tint(hue(k), 0, 1);
    }

    /** A cable colour segment's tint: its jacket's dye, muted (RadialMenu.tintOf). */
    static int jacketTint(int dye) {
        return RadialMenu.tintOf(net.minecraft.world.item.DyeColor.byId(dye).getTextureDiffuseColor());
    }

    /** A first-ring key's place: pipes and non-power cables by tier, power tiers by voltage (between 48 V's index 1 and
     *  11 kV's 4: 1 kV, index 7, sorts as 3.25). */
    static double order(Kind k) {
        if (k.pipe() || !CableSpec.power(k.tier())) return k.tier();
        return 1 + CableSpec.rank(k.tier()) * 0.75;
    }

    /** The menu's parts: its title, rings, centre text and commit (spec, apart from the screen so tests can see it). */
    record Spec(Component title, List<List<RadialMenu.Segment>> rings, java.util.function.Supplier<Component> centre, Runnable commit) {
    }

    static RadialMenu create(boolean routing, boolean kit, Kind sel, Map<Kind, Integer> kinds) {
        RadialMenu[] menu = new RadialMenu[1];
        Spec s = spec(routing, kit, sel, kinds, menu);
        menu[0] = new RadialMenu(s.title(), s.rings(), s.centre(), ClientKeys.WRENCH, s.commit(), true);
        return menu[0];
    }

    /** The menu's parts; its picks that take the choice close menu[0]. */
    static Spec spec(boolean routing, boolean kit, Kind sel, Map<Kind, Integer> kinds, RadialMenu[] menu) {
        // the first ring's keys: pipes, then cables, each by tier
        List<Kind> firsts = new ArrayList<>();
        for (Kind k : kinds.keySet()) {
            Kind f = new Kind(k.pipe(), k.tier(), -1, -1);
            if (!firsts.contains(f)) firsts.add(f);
        }
        // (cables by tier, power tiers in voltage order: the 1 kV tier is index 7)
        firsts.sort((a, b) -> a.pipe() != b.pipe() ? (a.pipe() ? -1 : 1) : Double.compare(order(a), order(b)));
        // (a pipe kind: the bag's stock of a metal, with the size and wall chosen: every size and wall is on offer)
        Kind first0 = kinds.isEmpty() ? null : kinds.keySet().iterator().next();
        Kind[] cur = {sel != null && kinds.containsKey(sel.stock()) ? (sel.pipe() && sel.mm2() < 0 ? pipeKind(sel, null) : sel)
            : first0 == null ? null : first0.pipe() ? pipeKind(first0, null) : first0};
        boolean[] act = {false};   // (Undo or Cancel sent: nothing to commit)
        List<RadialMenu.Segment> ringA = new ArrayList<>(), ringB = new ArrayList<>(), ringC = new ArrayList<>();
        Runnable[] refill = new Runnable[1];
        refill[0] = () -> {
            ringB.clear();
            ringC.clear();
            if (cur[0] != null && cur[0].pipe()) {
                int nSizes = mods.eln.node.voxel.PipeSpec.SIZES.length + 1;
                for (int i = 0; i < nSizes; i++) {
                    int m = i;
                    ringB.add(new RadialMenu.Segment(Component.literal(new Kind(true, cur[0].tier(), m, 0).size()), () -> cur[0] != null && cur[0].mm2() == m, () -> {
                        cur[0] = new Kind(true, cur[0].tier(), m, cur[0].colour());
                        refill[0].run();
                    }, RadialMenu.tint(HUE_PIPE, m, nSizes)));
                }
                for (int c = 0; c <= 1; c++) {
                    int w = c;
                    ringC.add(new RadialMenu.Segment(Component.literal(new Kind(true, cur[0].tier(), 0, w).colourName()), () -> cur[0] != null && cur[0].colour() == w, () -> {
                        cur[0] = new Kind(true, cur[0].tier(), cur[0].mm2(), w);
                        menu[0].commitAndClose();
                    }, RadialMenu.tint(HUE_PIPE, w, 2)));
                }
                return;
            }
            if (cur[0] == null || cur[0].mm2() < 0) return;
            List<Integer> sizes = new ArrayList<>(), colours = new ArrayList<>();
            for (Kind k : kinds.keySet()) {
                if (k.pipe() != cur[0].pipe() || k.tier() != cur[0].tier()) continue;
                if (!sizes.contains(k.mm2())) sizes.add(k.mm2());
                if (k.mm2() == cur[0].mm2() && !colours.contains(k.colour())) colours.add(k.colour());
            }
            sizes.sort(null);
            float hue = hue(cur[0]), sat = saturation(cur[0]);
            for (int m : sizes) {
                Kind label = new Kind(false, cur[0].tier(), m, 0);
                ringB.add(new RadialMenu.Segment(Component.literal(label.size()), () -> cur[0] != null && cur[0].mm2() == m, () -> {
                    cur[0] = pick(kinds, cur[0].tier(), m, cur[0].colour());
                    refill[0].run();
                    if (ringC.size() <= 1) menu[0].commitAndClose();
                }, RadialMenu.tint(hue, sat, sizes.size() <= 1 ? 0.5 : sizes.indexOf(m) / (sizes.size() - 1.0))));
            }
            for (int c : colours) {
                Kind label = new Kind(false, cur[0].tier(), 0, c);
                ringC.add(new RadialMenu.Segment(Component.literal(label.colourName()), () -> cur[0] != null && cur[0].colour() == c, () -> {
                    cur[0] = pick(kinds, cur[0].tier(), cur[0].mm2(), c);
                    menu[0].commitAndClose();
                }, jacketTint(c)));
            }
        };
        for (Kind f : firsts)
            ringA.add(new RadialMenu.Segment(Component.literal(f.first()), () -> cur[0] != null && cur[0].pipe() == f.pipe() && cur[0].tier() == f.tier(), () -> {
                Kind keep = cur[0];
                if (f.pipe()) {   // (a metal: its size and wall as chosen before, else its old pipe's)
                    cur[0] = pipeKind(f, keep != null && keep.pipe() ? keep : sel);
                    refill[0].run();
                    return;
                }
                cur[0] = null;
                for (Kind k : kinds.keySet())
                    if (k.pipe() == f.pipe() && k.tier() == f.tier() && (cur[0] == null || keep != null && k.mm2() == keep.mm2() && k.colour() == keep.colour()))
                        cur[0] = k;
                refill[0].run();
                if (ringB.size() <= 1 && ringC.size() <= 1) menu[0].commitAndClose();
            }, tint(f)));
        if (routing) {
            ringA.add(new RadialMenu.Segment(Component.literal(mods.eln.i18n.I18N.tr("Undo")), () -> false, () -> send(ToolbagItem.UNDO, null, act, menu)));
            ringA.add(new RadialMenu.Segment(Component.literal(mods.eln.i18n.I18N.tr("Cancel")), () -> false, () -> send(ToolbagItem.CANCEL, null, act, menu)));
        }
        refill[0].run();
        return new Spec(Component.translatable(kit ? "gui.eln.pipe_kit.radial" : "gui.eln.toolbag.radial"), List.of(ringA, ringB, ringC),
            () -> cur[0] == null ? Component.literal("-") : cur[0].pipe()
                ? Component.literal(mods.eln.node.voxel.KitItem.blocksNumber(kinds.getOrDefault(cur[0].stock(), 0) / cur[0].pipeSpec().stockPerVoxel()) + " " + mods.eln.i18n.I18N.tr("bl at") + "\n" + cur[0].size())
                : Component.literal((cur[0].mm2() < 0 ? cur[0].first() : cur[0].size()) + "\n"
                + mods.eln.node.voxel.KitItem.blocksShort(kinds.getOrDefault(cur[0], 0))),
            () -> {
                if (act[0] || cur[0] == null) return;
                ElnNet.sendToServer(ToolbagItem.choicePacket(ToolbagItem.CHOOSE, new int[]{cur[0].pipe() ? 1 : 0, cur[0].tier(), cur[0].mm2(), cur[0].colour()}));
            });
    }

    /** A metal's pipe kind with like's size and wall (a pipe kind), else the metal's old pipe's. */
    static Kind pipeKind(Kind metal, Kind like) {
        if (like != null && like.pipe() && like.mm2() >= 0) return new Kind(true, metal.tier(), like.mm2(), like.colour());
        return Kind.pipe(mods.eln.node.voxel.PipeSpec.ofTier(metal.tier()));
    }

    /** The held kind of that cable tier nearest the wish: that size and colour, else that size, else any. */
    static Kind pick(Map<Kind, Integer> kinds, int tier, int mm2, int colour) {
        Kind best = null;
        int score = -1;
        for (Kind k : kinds.keySet()) {
            if (k.pipe() || k.tier() != tier) continue;
            int s = (k.mm2() == mm2 ? 2 : 0) + (k.colour() == colour ? 1 : 0);
            if (s > score) {
                score = s;
                best = k;
            }
        }
        return best;
    }

    static void send(int action, int[] kind, boolean[] act, RadialMenu[] menu) {
        act[0] = true;
        ElnNet.sendToServer(ToolbagItem.choicePacket(action, kind));
        menu[0].commitAndClose();
    }
}
