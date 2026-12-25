package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.CableKitItem;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.KitItem;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.PipePlacer;
import mods.eln.node.voxel.ToolbagItem;
import mods.eln.node.voxel.ToolbagMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The Toolbag (Baughn 2026-11-18, todos #510/#517): its slots take only kits (and shears in theirs); a click on a cable
 * lays that cable's kind from the bag's kits of it together; a cable kind it lacks is refused; a click on an empty floor
 * waits for the radial's choice, which starts the route there; a new kind mid-route keeps the start; a pipe click takes
 * the pipe kind; Cancel drops the route; a port takes the bag's kit that fits it, whatever was chosen last (PortCase).
 */
public final class ToolbagCases {
    private ToolbagCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new SlotsCase());
        cases.add(new LayCase());
        cases.add(new ReachSneakUndoCase());
        cases.add(new ShearsCase());
        cases.add(new SwitchCase());
        for (String row : new String[]{"sensor_after_pipe", "tank_port", "ghost_port", "power_terminal", "nothing_fits", "pipe_size_kept", "taken_port",
            "transmitter", "series_battery", "series_solar", "series_capacitor", "sneak_any_voltage"}) cases.add(new PortCase(row));
    }

    static final int SIGNAL = CablePart.tierOf("Signal Cable"), LV = CablePart.tierOf("Low Voltage Cable"), MV = CablePart.tierOf("Medium Voltage Cable"),
        HV = CablePart.tierOf("High Voltage Cable");

    static ItemStack bag(ItemStack... kits) {
        ItemStack bag = new ItemStack(mods.eln.registry.ElnRegistry.TOOLBAG.get());
        List<ItemStack> items = new ArrayList<>();
        for (int k = 0; k < ToolbagItem.SLOTS; k++) items.add(k < kits.length ? kits[k] : ItemStack.EMPTY);
        ToolbagItem.setContents(bag, items);
        return bag;
    }

    /** The voxels of tier's (preset) cable kits in the bag, and how many kits. */
    static int[] held(ItemStack bag, int tier) {
        int len = 0, n = 0;
        for (ItemStack s : ToolbagItem.contents(bag))
            if (s.getItem() instanceof CableKitItem k && k.tier == tier) {
                len += KitItem.lengthForTests(s);
                n++;
            }
        return new int[]{len, n};
    }

    /** Tiers of the cable pieces in the block at p. */
    static String tiers(TestContext c, BlockPos p) {
        var v = c.voxelAt(p);
        if (v == null) return "none";
        StringBuilder sb = new StringBuilder();
        for (var part : v.parts) if (part instanceof CablePart cp) sb.append(cp.tier).append(' ');
        return sb.toString().trim();
    }

    /** The top of the floor block under p, at its middle (a click on it). */
    static void floorClick(TestContext c, ServerPlayer pl, ItemStack bag, BlockPos p) {
        ToolbagItem.click(pl, c.level(), bag, p.below(), Direction.UP, Vec3.atLowerCornerOf(p).add(0.5, 0, 0.5), false);
    }

    /** The radial's choice as the client sends it: ToolbagRadial's packet bytes into the server's packet handler. */
    static void radial(ServerPlayer pl, int action, int[] kind) {
        mods.eln.network.ServerPacketHandler.handle(ToolbagItem.choicePacket(action, kind), pl);
    }

    static void clean(ServerPlayer pl) {
        pl.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        CablePlacer.forget(pl.getUUID());
        PipePlacer.forget(pl.getUUID());
        ToolbagItem.forget(pl.getUUID());
    }

    /** Another kind chosen with a route on and its start out of reach by now: a size of pipe, a size of cable, the other of
     *  the two; and one that can't start there. */
    static final class SwitchCase implements TestCase {
        final List<String[]> rows = new ArrayList<>();

        public String id() {
            return "toolbag_switch";
        }

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        public void build(TestContext c) {
            for (int x = 0; x < 24; x++) for (int z = 0; z < 4; z++) c.floor(c.at(x, 0, z));
            var pl = new mods.eln.gametest.ListeningPlayer(c.level(), "toolbag_switch");
            pl.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            var lv = mods.eln.node.voxel.CableSpec.preset(LV);
            int[] iron = {1, 0, 2, 0}, xl = {1, 0, 6, 0}, thin = {0, LV, lv.mm2(), lv.colour()}, thick = {0, LV, lv.mm2() + 1, lv.colour()};
            try {
                row(c, pl, "a pipe's size", iron, xl, "true 1 PipeSpec[size=6.0, alloy=false, light=false], Switched to Iron pipe, XL, standard wall (route kept), null");
                row(c, pl, "a cable's size", thin, thick, "true 1 CableSpec[mm2=5, colour=12], Switched to 48 V, 4 mm\u00b2, brown (waypoints kept), null");
                row(c, pl, "a cable for a pipe", iron, thin, "true 0 CableSpec[mm2=4, colour=12], Restarted as 48 V, 2.5 mm\u00b2, brown, null");
                row(c, pl, "a cable, from a tank's port", null, thin, "false -1 null, Pipe route cancelled, No cable port on that face");
                String far = "false -1 null, Pipe route cancelled (too far), null";
                gone = 70;
                row(c, pl, "a cable for a pipe, more than a kit's length from its start", iron, thin, far);
                gone = 14;
                BlockPos there = c.at(1, 1, 1).offset(100_000, 0, 0);
                notLoaded = there;
                int loaded = c.level().getChunkSource().getLoadedChunksCount();
                row(c, pl, "a pipe for a cable, its start not loaded", thin, iron, far.replace("Pipe", "Cable"));
                notLoaded = null;
                rows.add(new String[]{"... and not loaded for it", c.level().hasChunkAt(there) + " " + (c.level().getChunkSource().getLoadedChunksCount() - loaded), "false 0"});
                burnt(c, pl, thick, thin);
            } finally {
                clean(pl);
                mods.eln.node.voxel.KitPreview.loggedOut(pl.getUUID());
            }
        }

        /** How far off the player is when another kind is chosen (blocks); and a place the start is moved to, or null. */
        int gone = 14;
        BlockPos notLoaded;

        /** A route begun on a cable, which burns; the size it is mended with chosen from afar begins the route there again and mends nothing. */
        void burnt(TestContext c, mods.eln.gametest.ListeningPlayer pl, int[] first, int[] its) {
            clean(pl);
            mods.eln.node.voxel.KitPreview.clearNoteForTests(pl.getUUID());
            var lv = mods.eln.node.voxel.CableSpec.preset(LV);
            BlockPos at = c.at(10, 1, 2);
            var part = new CablePart(LV, CableCases.DOWN, new int[]{0, 0, 8, 16, 0, 8});
            mods.eln.node.voxel.Laying.place(c.level(), at, part, null);
            ItemStack bag = bag(CableKitItem.kit(LV, 16 * 60), CableKitItem.kit(LV, new mods.eln.node.voxel.CableSpec(lv.mm2() + 1, lv.colour()), 16 * 60));
            pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
            pl.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 1.5, 0, 0);
            ToolbagItem.click(pl, c.level(), bag, at, Direction.UP, Vec3.atLowerCornerOf(at).add(0.5, 0.5 / 16, 0.5), false);
            radial(pl, ToolbagItem.CHOOSE, first);
            boolean on = CablePlacer.active(pl.getUUID());
            var bu = c.voxelByEntity(at).burnableOf(part);
            bu.burn(mods.eln.sim.process.destruct.FailureCause.OVERHEAT, mods.eln.sim.process.destruct.Failure.Kind.CABLE);
            boolean burnt = part.burnt != null;
            pl.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 14.5, 0, 0);
            radial(pl, ToolbagItem.CHOOSE, its);
            rows.add(new String[]{"begun on a cable burnt since: not mended from afar", on + " " + burnt + " " + c.voxelByEntity(at).parts.stream().anyMatch(q -> q instanceof CablePart cp && cp.burnt != null) + ", " + pl.lastActionBar(), "true true true, Switched to 48 V, 2.5 mm\u00b2, brown"});
        }

        /** A route begun as kind a with a waypoint, then b chosen from gone blocks off (a null: a pipe's, begun at a tank's port). */
        void row(TestContext c, mods.eln.gametest.ListeningPlayer pl, String what, int[] a, int[] b, String want) {
            clean(pl);
            mods.eln.node.voxel.KitPreview.clearNoteForTests(pl.getUUID());
            var lv = mods.eln.node.voxel.CableSpec.preset(LV);
            ItemStack bag = bag(PipeKitItem.kitVoxels(0, 16 * 60), CableKitItem.kit(LV, 16 * 60), CableKitItem.kit(LV, new mods.eln.node.voxel.CableSpec(lv.mm2() + 1, lv.colour()), 16 * 60));
            pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
            BlockPos s = c.at(1, 1, 1), w = c.at(6, 1, 1);
            pl.snapTo(s.getX() + 0.5, s.getY(), s.getZ() + 1.5, 0, 0);
            if (a == null) {
                PipeAimCases.Aim.tank(c);
                BlockPos tank = c.at(5, 1, 3);
                pl.snapTo(tank.getX() - 1.5, tank.getY(), tank.getZ() + 0.5, 0, 0);
                ToolbagItem.click(pl, c.level(), bag, tank, Direction.WEST, Vec3.atLowerCornerOf(tank).add(0, 0.3, 0.5), false);
            } else floorClick(c, pl, bag, s);
            if (a != null || ToolbagItem.pendingForTests(pl.getUUID())) radial(pl, ToolbagItem.CHOOSE, a != null ? a : new int[]{1, 0, 2, 0});
            pl.snapTo(w.getX() + 0.5, w.getY(), w.getZ() + 1.5, 0, 0);
            floorClick(c, pl, bag, w);
            if (notLoaded != null) ToolbagItem.startedAtForTests(pl.getUUID(), notLoaded);
            pl.snapTo(s.getX() + gone + 0.5, s.getY(), s.getZ() + 0.5, 0, 0);
            radial(pl, ToolbagItem.CHOOSE, b);
            var plan = mods.eln.node.voxel.RouteSync.stateForTests(pl.getUUID());
            rows.add(new String[]{what, plan.active() + " " + mods.eln.node.voxel.RoutePlacer.waypoints(pl.getUUID()) + " " + plan.spec() + ", " + pl.lastActionBar() + ", "
                + mods.eln.node.voxel.KitPreview.lastNoteForTests(pl.getUUID()), want});
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].equals(r[2]), r[1] + " / " + r[2]);
        }
    }

    /** Its kit slots take cable and pipe kits only; its shears slot vanilla shears only. */
    static final class SlotsCase implements TestCase {
        String got = "";
        boolean ok;

        public String id() {
            return "toolbag_takes_only_kits";
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext c) {
            var pl = c.player();
            ItemStack bag = bag();
            var m = ToolbagMenu.forTests(pl.getInventory(), bag, 0);
            var kitSlot = m.slots.get(0);
            var shearsSlot = m.slots.get(ToolbagItem.SHEARS_SLOT);
            boolean cable = kitSlot.mayPlace(CableKitItem.kit(LV, 100)), pipe = kitSlot.mayPlace(PipeKitItem.kitVoxels(0, 100));
            boolean dirt = kitSlot.mayPlace(new ItemStack(Items.DIRT)), shearsInKit = kitSlot.mayPlace(new ItemStack(Items.SHEARS));
            boolean shears = shearsSlot.mayPlace(new ItemStack(Items.SHEARS)), kitInShears = shearsSlot.mayPlace(CableKitItem.kit(LV, 100));
            boolean bagInBag = kitSlot.mayPlace(bag());
            got = String.format("cable %b, pipe %b, dirt %b, shears in a kit slot %b, shears %b, kit in the shears slot %b, a bag %b; %d slots",
                cable, pipe, dirt, shearsInKit, shears, kitInShears, bagInBag, ToolbagItem.SLOTS);
            ok = cable && pipe && !dirt && !shearsInKit && shears && !kitInShears && !bagInBag && ToolbagItem.KITS == 15;
            // a kit put in through the menu is in the bag
            kitSlot.set(CableKitItem.kit(LV, 100));
            ok &= ToolbagItem.kinds(bag).size() == 1;
            got += ", kinds after one in: " + ToolbagItem.kinds(bag).keySet();
        }

        public void measure(TestContext c) {
            c.check("toolbag: its slots take only kits, the shears slot only shears", ok, got);
        }
    }

    /**
     * On a floor: an LV cable in (1,1,1). A bag of two 40-voxel LV kits (and a signal kit) clicked on it, then twice on the
     * floor at (4,1,1): an LV cable laid from it, more than one kit's length, drawn from both kits (the first used up).
     * A signal cable at (1,1,3) clicked with a bag that has none: no route. An empty floor at (1,1,5) clicked: no route
     * yet; the radial's 230 V choice starts it there; then 48 V chosen mid-route keeps the start; ended at (5,1,5): 48 V
     * laid. An iron pipe at (7,1,1) clicked: a pipe route with the pipe kind; Cancel drops it. A pipe route from (1,1,6)
     * with a waypoint at (3,1,6): another pipe kind chosen keeps the waypoint, a cable kind restarts without it.
     */
    static final class LayCase implements TestCase {
        String err = "", laid = "", refused = "", radial = "", pipe = "", kept = "";
        boolean laidOk, refusedOk, radialOk, pipeOk, keptOk;

        public String id() {
            return "toolbag_lays_from_its_kits";
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public void build(TestContext c) {
            for (int x = 0; x < 9; x++) for (int z = 0; z < 7; z++) c.floor(c.at(x, 0, z));
            // (the FakePlayer stands by the rig, as a player laying routes does: a route lapses far from its last point)
            c.withPlayerAt(c.player(), Vec3.atBottomCenterOf(c.at(4, 1, 3)), 0, 0, () -> clicks(c));
        }

        void clicks(TestContext c) {
            var pl = c.player();
            var level = c.level();
            try {
                // 1. the clicked cable's kind, from two kits
                BlockPos a = c.at(1, 1, 1);
                mods.eln.node.voxel.Laying.place(level, a, new CablePart(LV, CableCases.DOWN, new int[]{0, 0, 8, 16, 0, 8}), null);
                ItemStack bag = bag(CableKitItem.kit(LV, 40), CableKitItem.kit(SIGNAL, 200), CableKitItem.kit(LV, 40));
                pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                ToolbagItem.click(pl, level, bag, a, Direction.UP, Vec3.atLowerCornerOf(a).add(0.5, 0.5 / 16, 0.5), false);
                boolean started = CablePlacer.active(pl.getUUID());
                var sel = ToolbagItem.selected(bag);
                BlockPos far = c.at(4, 1, 1);
                floorClick(c, pl, bag, far);
                floorClick(c, pl, bag, far);
                int[] h = held(bag, LV);
                laid = String.format("started %b, kind %s, at (3,1,1) tiers [%s], LV left %d in %d kit(s), signal %d", started, sel == null ? null : sel.label(),
                    tiers(c, c.at(3, 1, 1)), h[0], h[1], held(bag, SIGNAL)[0]);
                laidOk = started && sel != null && !sel.pipe() && sel.tier() == LV && tiers(c, c.at(3, 1, 1)).equals(String.valueOf(LV))
                    && h[0] < 40 && h[1] == 1 && held(bag, SIGNAL)[0] == 200 && !CablePlacer.active(pl.getUUID());

                clean(pl);
                // 2. a kind it lacks
                BlockPos s = c.at(1, 1, 3);
                mods.eln.node.voxel.Laying.place(level, s, new CablePart(SIGNAL, CableCases.DOWN, new int[]{0, 0, 8, 16, 0, 8}), null);
                ItemStack noSignal = bag(CableKitItem.kit(LV, 300));
                pl.setItemInHand(InteractionHand.MAIN_HAND, noSignal);
                ToolbagItem.click(pl, level, noSignal, s, Direction.UP, Vec3.atLowerCornerOf(s).add(0.5, 0.5 / 16, 0.5), false);
                refusedOk = !CablePlacer.active(pl.getUUID()) && ToolbagItem.selected(noSignal) == null;
                refused = "route " + CablePlacer.active(pl.getUUID()) + ", kind " + ToolbagItem.selected(noSignal);

                clean(pl);
                // 3. the radial: an empty floor, then 230 V, then 48 V mid-route
                ItemStack two = bag(CableKitItem.kit(MV, 300), CableKitItem.kit(LV, 300));
                pl.setItemInHand(InteractionHand.MAIN_HAND, two);
                BlockPos e = c.at(1, 1, 5);
                floorClick(c, pl, two, e);
                boolean waited = !CablePlacer.active(pl.getUUID());
                var mvKind = mods.eln.node.voxel.CableSpec.preset(MV);
                radial(pl, ToolbagItem.CHOOSE, new int[]{0, MV, mvKind.mm2(), mvKind.colour()});
                boolean mvStarted = CablePlacer.active(pl.getUUID()) && ToolbagItem.selected(two).tier() == MV;
                var lvKind = mods.eln.node.voxel.CableSpec.preset(LV);
                radial(pl, ToolbagItem.CHOOSE, new int[]{0, LV, lvKind.mm2(), lvKind.colour()});
                boolean lvKept = CablePlacer.active(pl.getUUID()) && ToolbagItem.selected(two).tier() == LV;
                BlockPos end = c.at(5, 1, 5);
                floorClick(c, pl, two, end);
                floorClick(c, pl, two, end);
                String t = tiers(c, c.at(3, 1, 5));
                radial = String.format("waited %b, 230 V started %b, 48 V kept the route %b, laid tiers [%s], MV left %d, LV left %d", waited, mvStarted, lvKept, t,
                    held(two, MV)[0], held(two, LV)[0]);
                radialOk = waited && mvStarted && lvKept && t.equals(String.valueOf(LV)) && held(two, MV)[0] == 300 && held(two, LV)[0] < 300;

                clean(pl);
                // 4. a pipe: its kind, then Cancel
                BlockPos pp = c.at(7, 1, 1);
                mods.eln.node.voxel.Laying.place(level, pp, new PipePart(0, new int[]{8, 4, 0, 8, 4, 16}), null);
                ItemStack pipes = bag(PipeKitItem.kitVoxels(0, 300), CableKitItem.kit(LV, 300));
                pl.setItemInHand(InteractionHand.MAIN_HAND, pipes);
                ToolbagItem.click(pl, level, pipes, pp, Direction.UP, Vec3.atLowerCornerOf(pp).add(0.5, 4.5 / 16, 0.5), false);
                boolean pipeOn = PipePlacer.active(pl.getUUID());
                var pk = ToolbagItem.selected(pipes);
                radial(pl, ToolbagItem.CANCEL, null);
                pipe = String.format("pipe route %b, kind %s, after Cancel %b", pipeOn, pk == null ? null : pk.label(), PipePlacer.active(pl.getUUID()));
                pipeOk = pipeOn && pk != null && pk.pipe() && pk.tier() == 0 && !PipePlacer.active(pl.getUUID());

                clean(pl);
                // 5. a pipe route with a waypoint: another pipe kind keeps the waypoint; a cable kind restarts without it
                BlockPos row = c.at(2, 1, 6);
                pl.snapTo(row.getX() + 0.5, row.getY(), row.getZ() + 0.5, 0, 0);
                ItemStack mixed = bag(PipeKitItem.kitVoxels(0, 300), PipeKitItem.kitVoxels(1, 300), CableKitItem.kit(LV, 300));
                pl.setItemInHand(InteractionHand.MAIN_HAND, mixed);
                floorClick(c, pl, mixed, c.at(1, 1, 6));
                radial(pl, ToolbagItem.CHOOSE, new int[]{1, 0, -1, -1});
                boolean iron = PipePlacer.active(pl.getUUID());
                floorClick(c, pl, mixed, c.at(3, 1, 6));
                int w0 = mods.eln.node.voxel.RoutePlacer.waypoints(pl.getUUID());
                radial(pl, ToolbagItem.CHOOSE, new int[]{1, 1, -1, -1});
                boolean other = PipePlacer.active(pl.getUUID()) && ToolbagItem.selected(mixed).tier() == 1;
                int w1 = mods.eln.node.voxel.RoutePlacer.waypoints(pl.getUUID());
                var lvKind2 = mods.eln.node.voxel.CableSpec.preset(LV);
                radial(pl, ToolbagItem.CHOOSE, new int[]{0, LV, lvKind2.mm2(), lvKind2.colour()});
                boolean cable = CablePlacer.active(pl.getUUID());
                int w2 = mods.eln.node.voxel.RoutePlacer.waypoints(pl.getUUID());
                kept = String.format("pipe route %b, waypoints %d; other pipe kind %b, waypoints %d; cable kind %b, waypoints %d", iron, w0, other, w1, cable, w2);
                keptOk = iron && w0 == 1 && other && w1 == 1 && cable && w2 == 0;
            } catch (Exception ex) {
                err = String.valueOf(ex);
            } finally {
                clean(pl);
            }
        }

        public void measure(TestContext c) {
            c.check("toolbag: no error", err.isEmpty(), err);
            c.check("toolbag: a click on a cable lays its kind, from more than one kit", laidOk, laid);
            c.check("toolbag: a cable kind it lacks is refused", refusedOk, refused);
            c.check("toolbag: the radial's choice starts the route at the click; a new kind keeps the start", radialOk, radial);
            c.check("toolbag: a pipe click takes the pipe kind; Cancel drops the route", pipeOk, pipe);
            c.check("toolbag: a new pipe kind mid-route keeps the waypoints, a cable kind doesn't", keptOk, kept);
        }
    }

    /**
     * AdventurAgent's client look: a click past reach, or with its point in mid-air off the clicked block, starts nothing
     * (bag and plain kit alike); on a pipe route a sneak-click on the pipe opens the radial and lays nothing; the
     * radial's Undo takes back the last waypoint, and the route then ends at the one before.
     */
    static final class ReachSneakUndoCase implements TestCase {
        String err = "", reach = "", sneak = "", undo = "";
        boolean reachOk, sneakOk, undoOk;

        public String id() {
            return "toolbag_reach_sneak_undo";
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public void build(TestContext c) {
            for (int x = 0; x < 9; x++) for (int z = 0; z < 7; z++) c.floor(c.at(x, 0, z));
            c.withPlayerAt(c.player(), Vec3.atBottomCenterOf(c.at(1, 1, 3)), 0, 0, () -> clicks(c));
        }

        void clicks(TestContext c) {
            var pl = c.player();
            var level = c.level();
            try {
                // 1. past reach (8 blocks off), and a point in mid-air off the clicked block
                ItemStack bag = bag(CableKitItem.kit(LV, 600));
                ToolbagItem.select(bag, ToolbagItem.Kind.cable(LV, null));
                pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                BlockPos farFloor = c.at(8, 0, 3);
                ToolbagItem.click(pl, level, bag, farFloor, Direction.UP, Vec3.atLowerCornerOf(farFloor).add(0.5, 1, 0.5), false);
                boolean farBag = CablePlacer.active(pl.getUUID()) || ToolbagItem.pendingForTests(pl.getUUID());
                BlockPos near = c.at(2, 0, 3);
                ToolbagItem.click(pl, level, bag, near, Direction.UP, Vec3.atLowerCornerOf(near).add(0.5, 2.5, 0.5), false);
                boolean airBag = CablePlacer.active(pl.getUUID()) || ToolbagItem.pendingForTests(pl.getUUID());
                ItemStack kit = CableKitItem.kit(LV, 600);
                pl.setItemInHand(InteractionHand.MAIN_HAND, kit);
                CablePlacer.use(pl, level, farFloor, Direction.UP, kit, Vec3.atLowerCornerOf(farFloor).add(0.5, 1, 0.5));
                boolean farKit = CablePlacer.active(pl.getUUID());
                CablePlacer.use(pl, level, near, Direction.UP, kit, Vec3.atLowerCornerOf(near).add(0.5, 2.5, 0.5));
                boolean airKit = CablePlacer.active(pl.getUUID());
                // just past reach (5 blocks east, 5.3 from the eyes: inside the server's block of slack), through the kit
                // item's own use, as the client's click arrives
                pl.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                BlockPos past = c.at(6, 0, 3);
                var ctx = new net.minecraft.world.item.context.UseOnContext(pl, InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(Vec3.atLowerCornerOf(past).add(0.5, 1, 0.5), Direction.UP, past, false));
                kit.getItem().useOn(ctx);
                boolean pastKit = CablePlacer.active(pl.getUUID());
                BlockPos in = c.at(4, 0, 3);
                kit.getItem().useOn(new net.minecraft.world.item.context.UseOnContext(pl, InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(Vec3.atLowerCornerOf(in).add(0.5, 1, 0.5), Direction.UP, in, false)));
                boolean inKit = CablePlacer.active(pl.getUUID());
                reach = String.format("route or pending: bag far %b, bag mid-air %b, kit far %b, kit mid-air %b, kit just past reach %b; within reach %b",
                    farBag, airBag, farKit, airKit, pastKit, inKit);
                reachOk = !farBag && !airBag && !farKit && !airKit && !pastKit && inKit;
                clean(pl);

                // 2. a pipe route, then a sneak-click on the pipe
                BlockPos pp = c.at(2, 1, 1);
                mods.eln.node.voxel.Laying.place(level, pp, new PipePart(0, new int[]{8, 4, 0, 8, 4, 16}), null);
                ItemStack pipes = bag(PipeKitItem.kitVoxels(0, 300));
                pl.setItemInHand(InteractionHand.MAIN_HAND, pipes);
                Vec3 onPipe = Vec3.atLowerCornerOf(pp).add(0.5, 4.5 / 16, 0.5);
                ToolbagItem.click(pl, level, pipes, pp, Direction.UP, onPipe, false);
                boolean on = PipePlacer.active(pl.getUUID());
                int parts = c.voxelAt(pp).parts.size();
                ToolbagItem.click(pl, level, pipes, pp, Direction.UP, onPipe, true);
                sneak = String.format("pipe route %b; after the sneak-click: still on %b, parts %d -> %d", on, PipePlacer.active(pl.getUUID()), parts,
                    c.voxelAt(pp).parts.size());
                sneakOk = on && PipePlacer.active(pl.getUUID()) && c.voxelAt(pp).parts.size() == parts;
                clean(pl);

                // 3. Undo: start at (1,1,5), waypoints (4,1,5) and (4,1,3); Undo; (4,1,5) again ends it there
                ItemStack lv = bag(CableKitItem.kit(LV, 600));
                pl.setItemInHand(InteractionHand.MAIN_HAND, lv);
                floorClick(c, pl, lv, c.at(1, 1, 5));
                var preset = mods.eln.node.voxel.CableSpec.preset(LV);
                radial(pl, ToolbagItem.CHOOSE, new int[]{0, LV, preset.mm2(), preset.colour()});
                floorClick(c, pl, lv, c.at(4, 1, 5));
                floorClick(c, pl, lv, c.at(4, 1, 3));
                int before = CablePlacer.waypoints(pl.getUUID());
                radial(pl, ToolbagItem.UNDO, null);
                int after = CablePlacer.waypoints(pl.getUUID());
                floorClick(c, pl, lv, c.at(4, 1, 5));
                undo = String.format("waypoints %d -> %d after Undo; laid at (3,1,5) [%s], at (4,1,4) [%s], route left %b", before, after,
                    tiers(c, c.at(3, 1, 5)), tiers(c, c.at(4, 1, 4)), CablePlacer.active(pl.getUUID()));
                undoOk = before == 2 && after == 1 && tiers(c, c.at(3, 1, 5)).equals(String.valueOf(LV)) && tiers(c, c.at(4, 1, 4)).equals("none")
                    && !CablePlacer.active(pl.getUUID());
            } catch (Exception ex) {
                err = String.valueOf(ex);
            } finally {
                clean(pl);
            }
        }

        public void measure(TestContext c) {
            c.check("toolbag: no error", err.isEmpty(), err);
            c.check("toolbag and kit: a click past reach or in mid-air starts nothing", reachOk, reach);
            c.check("toolbag: on a pipe route a sneak-click opens the radial, lays nothing", sneakOk, sneak);
            c.check("toolbag: Undo takes back the last waypoint", undoOk, undo);
        }
    }

    /**
     * The shears (#517). Runs of LV cable along x on a floor, each block one straight piece, a Signal Source at x 0
     * (a device) and a branch spliced onto the piece at x 4 (a junction). (a) A cut started at x 2 and aimed at x 3:
     * those two pieces go, 32 voxels back into the bag's LV kit, a point off the shears; aimed at x 4 (the junction) the
     * span doesn't reach it; x 1 and x 4 stay. (b) The bag full of full LV kits: the cut drops its length at the player.
     * (c) No shears: no cut starts. (d) A right-click cancels: the run stays whole. (e) An iron pipe run of two blocks
     * cut whole: its length back as an iron pipe kit. (f) As a real player's clicks, traced from an eye (the fake
     * player has none: (a) to (e) click by the point, as on develop): an LV and an MV cable side by side through three
     * blocks, seen low across the LV one. The cut starts on the MV piece the line of sight is on, its span (the red
     * outline) follows the aim along the MV run, and the cut takes the MV pieces of the span (32 voxels back into the bag)
     * and leaves the LV run whole.
     */
    static final class ShearsCase implements TestCase {
        String err = "", a = "", b = "", cc = "", d = "", e = "", f = "";
        boolean aOk, bOk, cOk, dOk, eOk, fOk;

        public String id() {
            return "toolbag_shears_cut_runs";
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public int ticks() {
            return 20;
        }

        /** An LV run along x at row z from x 1 to 4, a source at x 0, a branch onto x 4's piece. */
        static void run(TestContext c, int z) {
            for (int x = 1; x <= 4; x++)
                mods.eln.node.voxel.Laying.place(c.level(), c.at(x, 1, z), new CablePart(LV, CableCases.DOWN, new int[]{0, 0, 8, 16, 0, 8}), null);
            mods.eln.node.voxel.Laying.place(c.level(), c.at(4, 1, z), new CablePart(LV, CableCases.DOWN, new int[]{8, 0, 8, 8, 0, 16}), null);
            c.placeSix(Wp9aCases.SOURCE, c.at(0, 1, z));
        }

        static Vec3 on(BlockPos p) {
            return Vec3.atLowerCornerOf(p).add(0.3, 0.5 / 16, 0.5);
        }

        static ItemStack withShears(ItemStack bag) {
            var items = new ArrayList<>(ToolbagItem.contents(bag));
            items.set(ToolbagItem.SHEARS_SLOT, new ItemStack(Items.SHEARS));
            ToolbagItem.setContents(bag, items);
            return bag;
        }

        static int pieces(TestContext c, BlockPos p) {
            var v = c.voxelAt(p);
            return v == null ? 0 : v.parts.size();
        }

        public void build(TestContext c) {
            for (int x = 0; x < 9; x++) for (int z = 0; z < 7; z++) c.floor(c.at(x, 0, z));
            run(c, 0);
            run(c, 2);
            run(c, 4);
            for (int x = 6; x <= 7; x++)
                mods.eln.node.voxel.Laying.place(c.level(), c.at(x, 1, 6), new PipePart(0, new int[]{0, 4, 8, 16, 4, 8}), null);
            for (int x = 1; x <= 3; x++)
                CableCases.voxel(c, c.at(x, 1, 6), List.of(new CablePart(LV, CableCases.DOWN, new int[]{0, 0, 6, 16, 0, 6}),
                    new CablePart(MV, CableCases.DOWN, new int[]{0, 0, 10, 16, 0, 10})));
            // (cut once the blocks have connected and recorded their joints)
            c.after(5, () -> c.withPlayerAt(c.player(), Vec3.atBottomCenterOf(c.at(3, 1, 3)), 0, 0, () -> cut(c)));
        }

        void cut(TestContext c) {
            var pl = c.player();
            var level = c.level();
            try {
                // (a)
                ItemStack bag = withShears(bag(CableKitItem.kit(LV, 100)));
                pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                BlockPos b2 = c.at(2, 1, 0), b3 = c.at(3, 1, 0), b4 = c.at(4, 1, 0);
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, bag, b2, on(b2));
                boolean started = mods.eln.node.voxel.ToolbagShears.active(pl.getUUID());
                mods.eln.node.voxel.ToolbagShears.aimForTests(pl, level, b4, on(b4));   // (the junction: not in the run)
                mods.eln.node.voxel.ToolbagShears.aimForTests(pl, level, b3, on(b3));
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, bag, b3, on(b3));
                int wear = ToolbagItem.contents(bag).get(ToolbagItem.SHEARS_SLOT).getDamageValue();
                a = String.format("started %b; pieces x1..4: %d %d %d %d; LV in the bag %d; shears wear %d", started, pieces(c, c.at(1, 1, 0)),
                    pieces(c, b2), pieces(c, b3), pieces(c, b4), held(bag, LV)[0], wear);
                aOk = started && pieces(c, c.at(1, 1, 0)) == 1 && pieces(c, b2) == 0 && pieces(c, b3) == 0 && pieces(c, b4) == 2
                    && held(bag, LV)[0] == 132 && wear == 1 && !mods.eln.node.voxel.ToolbagShears.active(pl.getUUID());
                clean(pl);

                // (b) a full bag
                ItemStack[] full = new ItemStack[ToolbagItem.KITS];
                for (int k = 0; k < full.length; k++) full[k] = CableKitItem.kit(LV, KitItem.MAX);
                ItemStack fb = withShears(bag(full));
                pl.setItemInHand(InteractionHand.MAIN_HAND, fb);
                BlockPos r2 = c.at(2, 1, 2);
                var box = new net.minecraft.world.phys.AABB(pl.blockPosition()).inflate(3);
                int before = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box).size();
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, fb, r2, on(r2));
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, fb, r2, on(r2));
                var drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box);
                int dropLen = 0;
                for (var it : drops) if (it.getItem().getItem() instanceof CableKitItem) dropLen += KitItem.lengthForTests(it.getItem());
                b = String.format("piece at x2 %d; dropped %d item(s), %d voxels of kit; bag %d", pieces(c, r2), drops.size() - before, dropLen, held(fb, LV)[0]);
                bOk = pieces(c, r2) == 0 && dropLen == 16 && held(fb, LV)[0] == ToolbagItem.KITS * KitItem.MAX;
                for (var it : drops) it.discard();
                clean(pl);

                // (c) no shears
                ItemStack ns = bag(CableKitItem.kit(LV, 100));
                pl.setItemInHand(InteractionHand.MAIN_HAND, ns);
                BlockPos s2 = c.at(2, 1, 4);
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, ns, s2, on(s2));
                cc = "cut started " + mods.eln.node.voxel.ToolbagShears.active(pl.getUUID()) + ", piece " + pieces(c, s2);
                cOk = !mods.eln.node.voxel.ToolbagShears.active(pl.getUUID()) && pieces(c, s2) == 1;

                // (d) a right-click cancels
                ItemStack cb = withShears(bag(CableKitItem.kit(LV, 100)));
                pl.setItemInHand(InteractionHand.MAIN_HAND, cb);
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, cb, s2, on(s2));
                boolean on = mods.eln.node.voxel.ToolbagShears.active(pl.getUUID());
                ToolbagItem.click(pl, level, cb, s2, Direction.UP, on(s2), false);
                d = String.format("cut on %b, after the right-click %b; pieces x1..3 %d %d %d; bag %d", on, mods.eln.node.voxel.ToolbagShears.active(pl.getUUID()),
                    pieces(c, c.at(1, 1, 4)), pieces(c, s2), pieces(c, c.at(3, 1, 4)), held(cb, LV)[0]);
                dOk = on && !mods.eln.node.voxel.ToolbagShears.active(pl.getUUID()) && pieces(c, c.at(1, 1, 4)) == 1 && pieces(c, s2) == 1
                    && pieces(c, c.at(3, 1, 4)) == 1 && held(cb, LV)[0] == 100 && !CablePlacer.active(pl.getUUID());
                clean(pl);

                // (e) a pipe run
                ItemStack pb = withShears(bag());
                pl.setItemInHand(InteractionHand.MAIN_HAND, pb);
                BlockPos p6 = c.at(6, 1, 6), p7 = c.at(7, 1, 6);
                Vec3 h6 = Vec3.atLowerCornerOf(p6).add(0.5, 4.5 / 16, 0.5), h7 = Vec3.atLowerCornerOf(p7).add(0.5, 4.5 / 16, 0.5);
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, pb, p6, h6);
                mods.eln.node.voxel.ToolbagShears.aimForTests(pl, level, p7, h7);
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, pb, p7, h7);
                int pipeLen = 0;
                for (ItemStack s : ToolbagItem.contents(pb)) if (s.getItem() instanceof PipeKitItem) pipeLen += PipeKitItem.voxelsOf(s);
                e = String.format("pipes left %d %d; iron pipe in the bag %d voxels", pieces(c, p6), pieces(c, p7), pipeLen);
                eOk = pieces(c, p6) == 0 && pieces(c, p7) == 0 && pipeLen == 32;
                clean(pl);

                // (f) with an eye, low across the LV cable onto the MV one
                ItemStack eb = withShears(bag(CableKitItem.kit(MV, 100)));
                pl.setItemInHand(InteractionHand.MAIN_HAND, eb);
                BlockPos[] at = {c.at(1, 1, 6), c.at(2, 1, 6), c.at(3, 1, 6)};
                Vec3[] eye = new Vec3[3], hit = new Vec3[3];
                boolean onLvOutline = true;
                for (int i = 0; i < 3; i++) {
                    var v = c.voxelAt(at[i]);
                    double[][] line = VoxelPickCases.parallax((CablePart) v.parts.get(0), (CablePart) v.parts.get(1));
                    eye[i] = VoxelPickCases.world(at[i], line[0]);
                    hit[i] = VoxelPickCases.hit(c, at[i], line[0], line[1]);
                    onLvOutline &= mods.eln.node.voxel.ToolbagShears.pieceAtForTests(level, at[i], hit[i], null) == v.parts.get(0);
                }
                var uid = pl.getUUID();
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, eb, at[1], hit[1], eye[1]);
                var first = mods.eln.node.voxel.ToolbagShears.spanForTests(uid);
                boolean armed = first.size() == 1 && first.get(0) == c.voxelAt(at[1]).parts.get(1);
                mods.eln.node.voxel.ToolbagShears.aimForTests(pl, level, at[2], hit[2], eye[2]);
                var second = mods.eln.node.voxel.ToolbagShears.spanForTests(uid);
                boolean followed = second.size() == 2 && second.contains(c.voxelAt(at[2].immutable()).parts.get(1)) && second.contains(first.get(0));
                int lvBefore = 0;
                for (BlockPos q : at) lvBefore += pieces(c, q);
                mods.eln.node.voxel.ToolbagShears.leftClick(pl, level, eb, at[0], hit[0], eye[0]);
                // (the last click, aimed at the first block: the span is from the piece the cut started on to the one aimed
                // at, so blocks 1 and 2 of the MV run; the third block's MV piece, aimed at before, is no longer in it)
                String left = "";
                boolean lvWhole = true;
                for (int i = 0; i < 3; i++) {
                    var v = c.voxelAt(at[i]);
                    left += (v == null ? "none" : tiers(c, at[i])) + "; ";
                    lvWhole &= v != null && v.parts.size() == (i < 2 ? 1 : 2) && ((CablePart) v.parts.get(0)).tier == LV;
                }
                f = String.format("each ray stops on the LV outline %b; first click: span %d piece(s), the MV piece %b; aimed on: %d, along the MV run %b; "
                    + "parts before %d; tiers left per block: %s MV in the bag %d; cut over %b", onLvOutline, first.size(), armed, second.size(), followed, lvBefore, left,
                    held(eb, MV)[0], !mods.eln.node.voxel.ToolbagShears.active(uid));
                fOk = onLvOutline && armed && followed && lvBefore == 6 && lvWhole && held(eb, MV)[0] == 132 && !mods.eln.node.voxel.ToolbagShears.active(uid);
            } catch (Exception ex) {
                err = String.valueOf(ex);
            } finally {
                clean(pl);
                mods.eln.node.voxel.ToolbagShears.forget(pl.getUUID());
            }
        }

        public void measure(TestContext c) {
            c.check("shears: no error", err.isEmpty(), err);
            c.check("shears: a cut takes the span back into the bag, not past a junction, a point of wear", aOk, a);
            c.check("shears: what doesn't fit in a full bag drops", bOk, b);
            c.check("shears: no shears, no cut", cOk, cc);
            c.check("shears: a right-click cancels, the run stays", dOk, d);
            c.check("shears: a pipe run cut whole goes back as a pipe kit", eOk, e);
            c.check("shears: traced from an eye low across one cable onto the next, the cut starts on, follows and takes the next cable's run and leaves the first whole",
                fOk, f);
        }
    }

    /**
     * The bag is stateless for a start (Baughn 2026-12-09: "the toolbag should be stateless, which means every port needs to
     * be available"): a click on a port starts with the kit that fits it, whatever was chosen last; a pipe port or power
     * terminal offers the radial filtered to the kits that fit it (Baughn 2026-12-10), the choice starting there. Rows:
     * sensor_after_pipe (a bag of iron pipe and signal kits, iron pipe chosen on the radial for a floor click and the
     * route cancelled: a click on a pipe pressure sensor's dial starts a signal route to its pin), tank_port (signal chosen
     * last: an iron tank's free side port offers iron and alloy pipe only; the choice starts a pipe route), ghost_port
     * (the same on a Still Pot's vapour port, on a ghost cell with no block entity), power_terminal (a 230V Steam
     * Turbine's terminal, with 48V, 230V and 400V kits: the radial offers 230V only; its signal flank takes signal at
     * once), nothing_fits (a bag without a kit for it: the 48V turbine's terminal and the dial each say which kit is
     * missing, and start nothing; no radial), pipe_size_kept (iron pipe of 1.25, light wall chosen on the radial, then
     * signal picked at a pin: a tank's port preselects the chosen pipe), taken_port (a tank port already piped: the
     * preview and the click both say so; no radial), transmitter (a voxel-hosted pipe sensor device, its port and
     * signal pin both fit: clicked from above near its pin, signal at once; over its port, the pipe radial; by where the
     * line of sight met it), series_battery, series_solar and series_capacitor (wired in series: every power cable held is offered, 11 kV
     * starts), sneak_any_voltage (a sneak-click on the 230V turbine's terminal: all the bag holds, a power cable
     * preselected though signal was chosen last, 11 kV starts; Baughn 2026-12-25).
     */
    static final class PortCase implements TestCase {
        /** The 48V Steam Turbine: power terminals front and back, its control signal on its left flank. */
        static final int TURBINE_50V = 12 + (82 << 6);

        /** An iron pipe kind of another size and wall than its old pipe, as the radial sends it: 1.25, light. */
        static final int[] SIZED_IRON = {1, 0, 3, 1};

        /** The 230V Steam Turbine: its terminals take 230V cable only (MediumVoltage). */
        static final int TURBINE_230V = 16 + (82 << 6);

        /** The radial sent to p last: its preselected kind, then the kinds it offered, by label. */
        static String menu(java.util.UUID p) {
            var r = ToolbagItem.radialForTests(p);
            if (r == null) return "none";
            List<String> out = new ArrayList<>();
            for (var k : r) out.add(k == null ? "-" : k.label());
            return out.toString();
        }

        /** The radial's kinds after the preselected one. */
        static List<ToolbagItem.Kind> offered(java.util.UUID p) {
            var r = ToolbagItem.radialForTests(p);
            return r == null ? List.of() : r.subList(1, r.size());
        }

        /** The radial's preselected kind, chosen as its centre sends it (the click waiting replays as the route's start). */
        static ToolbagItem.Kind choosePreselected(ServerPlayer pl) {
            var r = ToolbagItem.radialForTests(pl.getUUID());
            var k = r == null ? null : r.get(0);
            if (k != null) radial(pl, ToolbagItem.CHOOSE, new int[]{k.pipe() ? 1 : 0, k.tier(), k.mm2(), k.colour()});
            return k;
        }

        /** A click low on a machine's face d (where its connector is). */
        static Vec3 low(BlockPos p, Direction d) {
            return Vec3.atCenterOf(p).add(d.getStepX() * 0.5, -0.45, d.getStepZ() * 0.5);
        }


        final String row;
        String err = "", got = "";
        boolean ok;

        PortCase(String row) {
            this.row = row;
        }

        public String id() {
            return "toolbag_port_" + row;
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public void build(TestContext c) {
            for (int x = 0; x < 9; x++) for (int z = 0; z < 7; z++) c.floor(c.at(x, 0, z));
            c.withPlayerAt(c.player(), Vec3.atBottomCenterOf(c.at(2, 1, 3)), 0, 0,
                () -> c.inGameMode(c.player(), net.minecraft.world.level.GameType.CREATIVE, () -> clicks(c)));
        }

        void clicks(TestContext c) {
            var pl = c.player();
            var level = c.level();
            var uuid = pl.getUUID();
            try {
                clean(pl);
                mods.eln.node.voxel.KitPreview.forget(uuid);
                var lvSpec = mods.eln.node.voxel.CableSpec.preset(LV);
                var mvSpec = mods.eln.node.voxel.CableSpec.preset(MV);
                switch (row) {
                    case "sensor_after_pipe" -> {
                        ItemStack bag = bag(PipeKitItem.kitVoxels(0, 600), CableKitItem.kit(SIGNAL, 300));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        floorClick(c, pl, bag, c.at(1, 1, 5));
                        radial(pl, ToolbagItem.CHOOSE, new int[]{1, 0, -1, -1});
                        boolean pipeOn = PipePlacer.active(uuid);
                        radial(pl, ToolbagItem.CANCEL, null);
                        boolean cancelled = !mods.eln.node.voxel.RoutePlacer.active(uuid);
                        BlockPos p = c.at(4, 1, 3);
                        var f = FittingPinCases.fit(c, p, 0, "new_sensor", true);
                        double[] h = FittingPinCases.headMiddle(f);
                        ToolbagItem.click(pl, level, bag, p, Direction.UP, Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16), false);
                        var sel = ToolbagItem.selected(bag);
                        got = String.format("pipe route %b, cancelled %b; on the dial: cable route %b, pipe route %b, radial waiting %b, kind %s, note %s", pipeOn,
                            cancelled, CablePlacer.active(uuid), PipePlacer.active(uuid), ToolbagItem.pendingForTests(uuid), sel == null ? null : sel.label(),
                            mods.eln.node.voxel.KitPreview.lastNoteForTests(uuid));
                        ok = pipeOn && cancelled && CablePlacer.active(uuid) && sel != null && !sel.pipe() && sel.tier() == SIGNAL;
                    }
                    case "tank_port" -> {
                        BlockPos tp = c.at(4, 1, 1);
                        var tank = PlumbingCases.tank(c, PlumbingCases.IRON_TANK, tp, mods.eln.misc.Direction.XP);   // (its back, with a low side port, to the west)
                        ItemStack bag = bag(CableKitItem.kit(SIGNAL, 300), PipeKitItem.kitVoxels(0, 600), PipeKitItem.kitVoxels(1, 600));
                        ToolbagItem.select(bag, ToolbagItem.Kind.cable(SIGNAL, null));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        ToolbagItem.click(pl, level, bag, tp, Direction.WEST, Vec3.atLowerCornerOf(tp).add(0, 0.3, 0.5), false);
                        boolean waiting = ToolbagItem.pendingForTests(uuid) && !mods.eln.node.voxel.RoutePlacer.active(uuid);
                        String m = menu(uuid);
                        var offered = offered(uuid);
                        choosePreselected(pl);
                        var sel = ToolbagItem.selected(bag);
                        got = String.format("radial waiting %b, radial %s; chosen: pipe route %b, kind %s", waiting, m, PipePlacer.active(uuid), sel == null ? null : sel.label());
                        ok = waiting && offered.equals(List.of(new ToolbagItem.Kind(true, 0, -1, -1), new ToolbagItem.Kind(true, 1, -1, -1)))
                            && PipePlacer.active(uuid) && sel != null && sel.pipe() && sel.tier() == 0;
                    }
                    case "ghost_port" -> {
                        BlockPos o = c.at(2, 1, 1);
                        if (StillPotCases.pot(c, o) == null) throw new IllegalStateException("the Still Pot could not be placed");
                        BlockPos vapour = o.offset(1, 1, 0);   // (a ghost cell: no block entity, its port the pot's)
                        ItemStack bag = bag(CableKitItem.kit(SIGNAL, 300), PipeKitItem.kitVoxels(0, 600));
                        ToolbagItem.select(bag, ToolbagItem.Kind.cable(SIGNAL, null));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        ToolbagItem.click(pl, level, bag, vapour, Direction.UP, Vec3.atCenterOf(vapour).add(0, 0.5, 0), false);
                        boolean waiting = ToolbagItem.pendingForTests(uuid) && !mods.eln.node.voxel.RoutePlacer.active(uuid);
                        String m = menu(uuid);
                        var offered = offered(uuid);
                        choosePreselected(pl);
                        var sel = ToolbagItem.selected(bag);
                        got = String.format("radial waiting %b, radial %s; chosen: pipe route %b, kind %s, note %s", waiting, m, PipePlacer.active(uuid),
                            sel == null ? null : sel.label(), mods.eln.node.voxel.KitPreview.lastNoteForTests(uuid));
                        ok = waiting && offered.equals(List.of(new ToolbagItem.Kind(true, 0, -1, -1))) && PipePlacer.active(uuid) && sel != null && sel.pipe();
                    }
                    case "power_terminal" -> {
                        BlockPos tp = c.at(4, 1, 3);
                        var tb = c.placeTransparent(TURBINE_230V, tp);
                        Direction front = tb.front.toEnumFacing(), left = tb.front.left().toEnumFacing();
                        ItemStack bag = bag(CableKitItem.kit(SIGNAL, 300), CableKitItem.kit(LV, 300), CableKitItem.kit(MV, 300), CableKitItem.kit(HV, 300));
                        ToolbagItem.select(bag, ToolbagItem.Kind.cable(SIGNAL, null));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        ToolbagItem.click(pl, level, bag, tp, front, low(tp, front), false);
                        boolean waiting = ToolbagItem.pendingForTests(uuid) && !mods.eln.node.voxel.RoutePlacer.active(uuid);
                        String m = menu(uuid);
                        var offered = offered(uuid);
                        var pre = choosePreselected(pl);
                        var chosen = ToolbagItem.selected(bag);
                        boolean chosenOn = CablePlacer.active(uuid);
                        clean(pl);
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        ToolbagItem.click(pl, level, bag, tp, left, low(tp, left), false);   // (its left flank: the control signal)
                        var flank = ToolbagItem.selected(bag);
                        boolean flankOn = CablePlacer.active(uuid), flankAsked = ToolbagItem.pendingForTests(uuid);
                        got = String.format("terminal: radial waiting %b, radial %s; chosen: route %b, kind %s; the signal flank: route %b, radial %b, kind %s",
                            waiting, m, chosenOn, chosen == null ? null : chosen.label(), flankOn, flankAsked, flank == null ? null : flank.label());
                        var mv = ToolbagItem.Kind.cable(MV, mvSpec);
                        ok = waiting && offered.equals(List.of(mv)) && mv.equals(pre) && chosenOn && mv.equals(chosen) && flankOn && !flankAsked && flank != null
                            && !flank.pipe() && flank.tier() == SIGNAL;
                    }
                    case "series_battery", "series_solar", "series_capacitor", "sneak_any_voltage" -> {
                        // (a 48 V battery, a panel, a capacitor bank: every power cable held; a 230 V turbine: only when sneaking)
                        boolean sneak = row.startsWith("sneak");
                        BlockPos tp = c.at(4, 1, 3);
                        var d = c.placeTransparent(sneak ? TURBINE_230V : Ids.transparent(switch (row) {
                            case "series_solar" -> "Small Solar Panel";
                            case "series_capacitor" -> "Capacitor Bank";
                            default -> "Cost Oriented Battery";
                        }), tp);
                        int[] tiers0 = mods.eln.node.voxel.CableSpec.POWER_TIERS;
                        int vhv = tiers0[tiers0.length - 1];   // (11 kV: they are in voltage order)
                        ItemStack bag = bag(CableKitItem.kit(SIGNAL, 300), CableKitItem.kit(LV, 300), CableKitItem.kit(HV, 300), CableKitItem.kit(vhv, 300));
                        ToolbagItem.select(bag, ToolbagItem.Kind.cable(SIGNAL, null));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        Direction side = null;   // (a face with a power terminal)
                        for (Direction f : Direction.Plane.HORIZONTAL) {
                            var k = mods.eln.node.voxel.KitPreview.bagStartForTests(pl, bag, tp, f, low(tp, f), true);
                            if (side == null && k != null && k.tier() != SIGNAL) side = f;
                        }
                        if (side == null) throw new IllegalStateException("no power terminal found, sneaking");
                        var plain = mods.eln.node.voxel.KitPreview.bagStartForTests(pl, bag, tp, side, low(tp, side), false);
                        ToolbagItem.click(pl, level, bag, tp, side, low(tp, side), sneak);
                        boolean waiting = ToolbagItem.pendingForTests(uuid);
                        var tiers = new java.util.TreeSet<Integer>();
                        for (var k : offered(uuid)) if (!k.pipe() && k.tier() != SIGNAL) tiers.add(k.tier());
                        var pre = ToolbagItem.radialForTests(uuid) == null ? null : ToolbagItem.radialForTests(uuid).get(0);
                        var pick = ToolbagItem.Kind.cable(vhv, mods.eln.node.voxel.CableSpec.preset(vhv));
                        radial(pl, ToolbagItem.CHOOSE, new int[]{0, pick.tier(), pick.mm2(), pick.colour()});
                        got = String.format("%s side: radial waiting %b, %s; 11 kV chosen (tier %d): route %b, note %s; marked without sneaking: %s", side, waiting, menu(uuid),
                            vhv, CablePlacer.active(uuid), mods.eln.node.voxel.KitPreview.lastNoteForTests(uuid), plain == null ? null : plain.label());
                        ok = waiting && tiers.equals(new java.util.TreeSet<>(List.of(LV, HV, vhv))) && CablePlacer.active(uuid) && (plain == null) == sneak
                            && pre != null && tiers.contains(pre.tier());
                    }
                    case "pipe_size_kept" -> {
                        BlockPos tp = c.at(4, 1, 1);
                        var tank = PlumbingCases.tank(c, PlumbingCases.IRON_TANK, tp, mods.eln.misc.Direction.XP);
                        BlockPos p = c.at(4, 1, 5);
                        var f = FittingPinCases.fit(c, p, 0, "new_sensor", true);
                        double[] h = FittingPinCases.headMiddle(f);
                        ItemStack bag = bag(PipeKitItem.kitVoxels(0, 600), CableKitItem.kit(SIGNAL, 300));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        radial(pl, ToolbagItem.CHOOSE, SIZED_IRON);   // (no click waiting: the bag is set to it)
                        ToolbagItem.click(pl, level, bag, p, Direction.UP, Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16), false);
                        var pin = ToolbagItem.selected(bag);
                        clean(pl);
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        ToolbagItem.click(pl, level, bag, tp, Direction.WEST, Vec3.atLowerCornerOf(tp).add(0, 0.3, 0.5), false);
                        String m = menu(uuid);
                        var pre = choosePreselected(pl);
                        var port = ToolbagItem.selected(bag);
                        var want = new ToolbagItem.Kind(true, SIZED_IRON[1], SIZED_IRON[2], SIZED_IRON[3]);
                        got = String.format("the pin: kind %s; then the tank's port: radial %s; chosen: pipe route %b, kind %s (chosen on the radial before: %s)",
                            pin == null ? null : pin.label(), m, PipePlacer.active(uuid), port == null ? null : port.label(), want.label());
                        ok = pin != null && pin.tier() == SIGNAL && !pin.pipe() && want.equals(pre) && PipePlacer.active(uuid) && want.equals(port);
                    }
                    case "taken_port" -> {
                        BlockPos tp = c.at(4, 1, 1);
                        var tank = PlumbingCases.tank(c, PlumbingCases.IRON_TANK, tp, mods.eln.misc.Direction.XP);
                        Vec3 portHit = Vec3.atLowerCornerOf(tp).add(0, 0.3, 0.5);
                        var ks = mods.eln.node.voxel.KitSupply.of(PipeKitItem.kitVoxels(0, 16 * 16));
                        BlockPos s1 = c.at(1, 0, 0);
                        PipePlacer.use(pl, level, s1, Direction.UP, ks, Vec3.atLowerCornerOf(s1).add(0.5, 1, 0.5), false);
                        PipePlacer.use(pl, level, tp, Direction.WEST, ks, portHit, false);
                        boolean piped = !PipePlacer.active(uuid) && c.voxelByEntity(c.at(3, 1, 1)) != null;
                        ItemStack bag = bag(CableKitItem.kit(SIGNAL, 300), PipeKitItem.kitVoxels(0, 600));
                        ToolbagItem.select(bag, ToolbagItem.Kind.cable(SIGNAL, null));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        String preview = mods.eln.node.voxel.KitPreview.bagPreviewForTests(pl, bag, tp, Direction.WEST, portHit);
                        ToolbagItem.click(pl, level, bag, tp, Direction.WEST, portHit, false);
                        String note = mods.eln.node.voxel.KitPreview.lastNoteForTests(uuid);
                        boolean quiet = !mods.eln.node.voxel.RoutePlacer.active(uuid) && !ToolbagItem.pendingForTests(uuid);
                        got = String.format("piped first %b; preview \"%s\", click \"%s\", nothing started and no radial %b", piped, preview, note, quiet);
                        ok = piped && quiet && note != null && note.startsWith("Port already connected") && note.equals(preview);
                    }
                    case "transmitter" -> {
                        BlockPos a = c.at(4, 1, 3);
                        String perr = mods.eln.node.voxel.PipeSensorItem.placeDeviceForTests(level, a.below(), Direction.UP, new Vec3(a.getX() + 0.5, a.getY(), a.getZ() + 0.5),
                            mods.eln.node.voxel.PipeSensorPart.PRESSURE, pl);
                        if (perr != null) throw new IllegalStateException("the pipe sensor device: " + perr);
                        var t = PipeTransmitterCases.device(c, a);
                        var v = c.voxelByEntity(a);
                        int[] tip = VoxelDeviceCases.tip(v, t, PipeTransmitterCases.out(t)), port = t.port();
                        ItemStack bag = bag(PipeKitItem.kitVoxels(0, 600), CableKitItem.kit(SIGNAL, 300));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        // near its pin: the first point from the tip in toward its middle on the device, off the port's aim box,
                        // clicked from straight above (the line of sight meets the body there)
                        Vec3 near = null;
                        for (double fr = 0.95; fr > 0.3 && near == null; fr -= 0.05) {
                            double x = port[0] + (tip[0] - port[0]) * fr, z = port[2] + (tip[2] - port[2]) * fr;
                            if (Math.abs(x - port[0]) <= 3.5 && Math.abs(z - port[2]) <= 3.5) break;
                            Vec3 hit = Vec3.atLowerCornerOf(a).add(x / 16, 1.5 / 16, z / 16);
                            if (v.aimed(hit.add(0, 1.2, 0), hit).element() == t.slot) near = hit;
                        }
                        if (near == null) throw new IllegalStateException("no point on the device near its pin " + java.util.Arrays.toString(tip) + ", port " + java.util.Arrays.toString(port));
                        ToolbagItem.click(pl, level, bag, a, Direction.UP, near, near.add(0, 1.2, 0), false);
                        var byPin = ToolbagItem.selected(bag);
                        boolean cableOn = CablePlacer.active(uuid);
                        clean(pl);
                        pl.setItemInHand(InteractionHand.MAIN_HAND, bag);
                        Vec3 over = Vec3.atLowerCornerOf(a).add(port[0] / 16.0, 1.5 / 16, port[2] / 16.0);
                        ToolbagItem.click(pl, level, bag, a, Direction.UP, over, over.add(0, 1.2, 0), false);
                        boolean waiting = ToolbagItem.pendingForTests(uuid) && !mods.eln.node.voxel.RoutePlacer.active(uuid);
                        String m = menu(uuid);
                        choosePreselected(pl);
                        var byPort = ToolbagItem.selected(bag);
                        got = String.format("pin tip %s, port %s; near the pin %s: cable route %b, kind %s; over the port: radial waiting %b, radial %s; chosen: pipe route %b, kind %s",
                            java.util.Arrays.toString(tip), java.util.Arrays.toString(port), near, cableOn, byPin == null ? null : byPin.label(), waiting, m,
                            PipePlacer.active(uuid), byPort == null ? null : byPort.label());
                        ok = cableOn && byPin != null && !byPin.pipe() && byPin.tier() == SIGNAL && waiting && PipePlacer.active(uuid) && byPort != null && byPort.pipe();
                    }
                    default -> {   // nothing_fits
                        BlockPos tp = c.at(4, 1, 3);
                        Direction front = c.placeTransparent(TURBINE_50V, tp).front.toEnumFacing();
                        ItemStack pipes = bag(PipeKitItem.kitVoxels(0, 600));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, pipes);
                        ToolbagItem.click(pl, level, pipes, tp, front, low(tp, front), false);
                        String power = mods.eln.node.voxel.KitPreview.lastNoteForTests(uuid);
                        boolean powerQuiet = !mods.eln.node.voxel.RoutePlacer.active(uuid) && !ToolbagItem.pendingForTests(uuid);
                        BlockPos p = c.at(4, 1, 5);
                        var f = FittingPinCases.fit(c, p, 0, "new_sensor", true);
                        double[] h = FittingPinCases.headMiddle(f);
                        ItemStack lv = bag(CableKitItem.kit(LV, 300));
                        pl.setItemInHand(InteractionHand.MAIN_HAND, lv);
                        ToolbagItem.click(pl, level, lv, p, Direction.UP, Vec3.atLowerCornerOf(p).add(h[0] / 16, h[1] / 16, h[2] / 16), false);
                        String signal = mods.eln.node.voxel.KitPreview.lastNoteForTests(uuid);
                        boolean signalQuiet = !mods.eln.node.voxel.RoutePlacer.active(uuid) && !ToolbagItem.pendingForTests(uuid);
                        got = String.format("terminal, pipe kits only: \"%s\", nothing started %b; dial, a 48 V kit only: \"%s\", nothing started %b", power, powerQuiet,
                            signal, signalQuiet);
                        ok = powerQuiet && signalQuiet && "No 48 V cable kit in toolbag".equals(power) && "No Signal cable kit in toolbag".equals(signal);
                    }
                }
            } catch (Exception ex) {
                err = String.valueOf(ex);
            } finally {
                clean(pl);
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": no error", err.isEmpty(), err);
            c.check(id() + ": " + switch (row) {
                case "sensor_after_pipe" -> "after a cancelled pipe route, the sensor's dial starts a signal route";
                case "tank_port" -> "a tank's port offers the radial of both pipe metals only; the choice starts there";
                case "ghost_port" -> "a multiblock's port on a ghost cell offers the pipe radial; the choice starts there";
                case "power_terminal" -> "a 230 V terminal offers only 230 V cable on the radial; its signal flank takes signal at once";
                case "series_battery", "series_solar", "series_capacitor" -> "wired in series, it offers every power cable held, and 11 kV starts there";
                case "sneak_any_voltage" -> "sneaking, a 230 V terminal offers every cable held, with a power cable preselected, and 11 kV starts there";
                case "pipe_size_kept" -> "the radial's pipe size and wall outlive a signal pick: preselected at a tank's port";
                case "taken_port" -> "a port already piped says so, in the preview and on the click, and opens no radial";
                case "transmitter" -> "a pipe sensor device: near its pin signal at once, over its port the pipe radial";
                default -> "with no kit that fits, it names the kit missing and starts nothing";
            }, ok, got);
        }
    }
}
