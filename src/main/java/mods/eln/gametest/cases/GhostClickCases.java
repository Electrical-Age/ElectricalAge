package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.oil.TankElement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * A player's whole right-click (TestContext.rightClick) on a multiblock's ghost cell does what it does on the machine's
 * own block (PlumbingCases.TankOnTank): a device in hand is placed against it when the machine doesn't use the click,
 * and what the machine uses comes first. It was swallowed (todo #664).
 * <ul>
 * <li>TOP, SIDE: an Iron Tank on the top and on the east face of a Still Pot's ghost (no screen) stands there, one used up;</li>
 * <li>WRENCH: with the wrench key held nothing is placed;</li>
 * <li>BUCKET: a water bucket empties into the pot;</li>
 * <li>SCREEN, SCREEN_EMPTY_HAND: on a Computer's monitor (its ghost) the screen opens, with a tank in hand (none placed)
 * and with an empty hand.</li>
 * </ul>
 */
public final class GhostClickCases {
    private GhostClickCases() {
    }

    public static void addTo(List<TestCase> cases) {
        for (Row r : Row.values()) cases.add(new Click(r));
    }

    enum Row { TOP, SIDE, WRENCH, BUCKET, SCREEN, SCREEN_EMPTY_HAND }

    static final class Click extends PlumbingCases.Big {
        final Row row;
        final List<String[]> checks = new ArrayList<>();

        Click(Row row) {
            this.row = row;
        }

        public String id() {
            return "ghost_click_" + row.name().toLowerCase(java.util.Locale.ROOT);
        }

        void check(String what, boolean ok, String detail) {
            checks.add(new String[]{ok ? "1" : "0", id() + ": " + what, detail});
        }

        public void build(TestContext c) {
            boolean screen = row == Row.SCREEN || row == Row.SCREEN_EMPTY_HAND;
            BlockPos o = c.at(3, 1, 3), ghost;
            if (screen) {
                c.placeTransparent(Ids.transparent("Computer"), o);
                ghost = o.above();
            } else {
                if (StillPotCases.pot(c, o) == null) throw new IllegalStateException("the Still Pot could not be placed");
                ghost = o.offset(1, 1, 0);
            }
            check("a ghost cell is clicked", c.level().getBlockState(ghost).getBlock() instanceof mods.eln.ghost.GhostBlock, "" + c.level().getBlockState(ghost));
            Direction face = row == Row.SIDE ? Direction.EAST : Direction.UP;
            Vec3 hit = Vec3.atCenterOf(ghost).add(0.5 * face.getStepX(), 0.5 * face.getStepY(), 0.5 * face.getStepZ());
            BlockPos to = ghost.relative(face);
            var p = c.listener();
            ItemStack held = switch (row) {
                case SCREEN_EMPTY_HAND -> ItemStack.EMPTY;
                case BUCKET -> new ItemStack(Items.WATER_BUCKET);
                default -> mods.eln.Eln.transparentNodeItem.getDescriptor(PlumbingCases.IRON_TANK).newItemStack(2);
            };
            p.setItemInHand(InteractionHand.MAIN_HAND, held);
            Object[] opened = {null};
            mods.eln.node.NodeMenus.openedHook = (pl, m) -> opened[0] = m;
            mods.eln.server.PlayerKeys.set(p, mods.eln.server.PlayerKeys.WRENCH, row == Row.WRENCH);
            net.minecraft.world.InteractionResult r;
            try {
                r = c.rightClick(p, ghost, face, hit);
            } finally {
                mods.eln.node.NodeMenus.openedHook = null;
                mods.eln.server.PlayerKeys.set(p, mods.eln.server.PlayerKeys.WRENCH, false);
            }
            String got = r + ", " + c.level().getBlockState(to) + ", " + p.getMainHandItem() + ", " + p.lastActionBar();
            check("the click is taken", r.consumesAction(), got);
            if (row == Row.TOP || row == Row.SIDE)
                check("a tank stands against the ghost, one of the two used", c.nodeAt(to) instanceof TransparentNode n && n.element instanceof TankElement
                    && p.getMainHandItem().getCount() == 1, got);
            else check("nothing is placed", c.level().getBlockState(to).isAir() && (row != Row.SCREEN && row != Row.WRENCH || p.getMainHandItem().getCount() == 2), got);
            if (row == Row.BUCKET) check("the bucket is emptied into it", p.getMainHandItem().is(Items.BUCKET), got);
            check(screen ? "the screen opens" : "no screen opens", screen == (opened[0] != null), "" + opened[0]);
        }

        public void measure(TestContext c) {
            for (String[] k : checks) c.check(k[1], "1".equals(k[0]), k[2]);
        }
    }
}
