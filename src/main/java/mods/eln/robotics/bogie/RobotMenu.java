package mods.eln.robotics.bogie;

import mods.eln.bus.Bus;
import mods.eln.bus.Packet;
import mods.eln.network.ElnNet;
import mods.eln.robotics.Robotics;
import mods.eln.robotics.bogie.Protocol.Command;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.module.ModuleType;
import mods.eln.robotics.module.RobotModules;
import mods.eln.robotics.rail.RailGraph;
import mods.eln.robotics.rail.RailGraphData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A robot's controls, opened at the robot or from afar with the pendant bound to it: no slots. What the player presses comes
 * as vanilla's menu buttons (button ids below) and goes the way the bus's commands go (RobotCommands.accept); what the screen
 * shows is sent when it changes (RobotStatusPayload).
 */
public class RobotMenu extends AbstractContainerMenu {
    /** A button below this: the robot's address (0: none). */
    private static final int ORDERS = 0x100;
    /** From here on: go to that station of the list last sent. */
    private static final int STATIONS = 0x1000;
    /** How many rails (blocks, of the mast) a jog goes; the button is ORDERS + the order + 16 times the step's index. */
    public static final int[] STEPS = {1, 5, 25};
    /** How far off a pendant works, and how far off the robot's own screen stays open (blocks). */
    public static final double PENDANT_RANGE = 128;
    /** The ticks between two looks at what is shown; its stations are looked for every fifth (a network may be large). */
    private static final int LOOK = 4;
    /** So long (ticks) a refused order's reason stands before the robot's own is shown again. */
    private static final int REFUSED = 60;

    /** The orders with a button: Protocol.Way's six, then these. */
    public enum Order {
        FORWARD, BACK, LEFT, RIGHT, UP, DOWN, TURN_LEFT, TURN_RIGHT, STOP, MAST_OUT, MAST_IN, SAW;

        /** Mast: how far that is out now. */
        Command of(int rails, int mast) {
            return switch (this) {
                case TURN_LEFT -> new Command.Turn(-1);
                case TURN_RIGHT -> new Command.Turn(1);
                case STOP -> new Command.Stop();
                case SAW -> new Command.Use(ModuleType.SAW);
                case MAST_OUT -> new Command.Mast(Math.min(mast + rails, RobotModules.MAST_REACH));
                case MAST_IN -> new Command.Mast(Math.max(mast - rails, 0));
                default -> new Command.MoveRel(Protocol.Way.values()[ordinal()], rails);
            };
        }
    }

    /** Server: the robot, and whether a pendant opened it. */
    private final @Nullable RobotBogie robot;
    private final boolean pendant;
    private final Player player;
    private Result refused = Result.OK;
    private int ticks;
    private List<String> stations = List.of();
    /** The last sent; on the client, the last to come. */
    public @Nullable RobotStatusPayload status;

    /** The client's. */
    public RobotMenu(int id, Inventory inv) {
        this(id, inv, null, false);
    }

    public RobotMenu(int id, Inventory inv, @Nullable RobotBogie robot, boolean pendant) {
        super(Robotics.ROBOT_MENU.get(), id);
        this.robot = robot;
        this.pendant = pendant;
        this.player = inv.player;
    }

    public static void open(ServerPlayer p, RobotBogie robot, boolean pendant) {
        p.openMenu(new SimpleMenuProvider((id, inv, q) -> new RobotMenu(id, inv, robot, pendant), robot.getDisplayName()));
    }

    // ---- its buttons

    public static int order(Order o, int step) {
        return ORDERS + o.ordinal() + 16 * step;
    }

    public static int station(int index) {
        return STATIONS + index;
    }

    @Override
    public boolean clickMenuButton(Player p, int id) {
        if (robot == null || id < 0) return false;
        if (id < ORDERS) {
            if (id != 0 && !Packet.deviceAddress(id)) return false;
            robot.commands.port.setAddress(id);
        } else if (id < STATIONS) {
            int o = (id - ORDERS) % 16, step = (id - ORDERS) / 16;
            if (o >= Order.values().length || step >= STEPS.length) return false;
            refused = robot.commands.accept(Order.values()[o].of(STEPS[step], robot.driver().motion().mast()), p);
        } else {
            if (status == null || id - STATIONS >= status.stations().size()) return false;
            refused = robot.commands.accept(new Command.Goto(status.stations().get(id - STATIONS)), p);
        }
        ticks = 0;   // (seen at once)
        return true;
    }

    // ---- what it shows

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (robot == null || robot.isRemoved() || !(player instanceof ServerPlayer p) || ticks++ % LOOK != 0) return;
        if (ticks > REFUSED) refused = Result.OK;
        RobotStatusPayload s = look(ticks % (5 * LOOK) == 1);
        if (s.equals(status)) return;
        status = s;
        ElnNet.sendToPlayer(p, s);
    }

    private RobotStatusPayload look(boolean stationsToo) {
        var at = robot.rail();
        RailGraph graph = RailGraphData.get(robot.server()).graph;
        if (stationsToo) {
            RailGraph.Network n = graph.network(at);
            stations = n == null ? List.of() : graph.stationNames(n);
        }
        RailGraph.Cell here = graph.get(at);
        var port = robot.commands.port;
        Bus bus = port.bus();
        int free = 0, others = 0;
        if (bus != null) {
            var taken = bus.addresses();
            while (free == 0 || taken.containsKey(free)) free = free == 0 ? Packet.FIRST_DEVICE : free + 1;
            if (free > Packet.MAX_ADDRESS) free = 0;
            others = port.address() == 0 ? 0 : taken.getOrDefault(port.address(), 1) - 1;
        }
        // (to hundredths: a feeder's voltage never quite rests)
        return new RobotStatusPayload(containerId, port.address(), free, others, bus != null && bus.deviceCount() > 1, robot.commands.state(), robot.commands.fault(), refused,
            robot.modules.mast() == null ? -1 : (int) Math.round(robot.mast()), robot.modules.all().stream().anyMatch(m -> m.type == ModuleType.SAW), at, robot.facing(), Math.round(100 * robot.supply(at)) / 100f, here == null || here.station() == null ? "" : here.station(), stations);
    }

    // ---- who may

    @Override
    public boolean stillValid(Player p) {
        return robot == null || robot.isAlive() && p.level() == robot.level() && p.distanceToSqr(robot) < PENDANT_RANGE * PENDANT_RANGE
            && (!pendant || holds(p, robot));
    }

    private static boolean holds(Player p, RobotBogie r) {
        for (InteractionHand h : InteractionHand.values()) if (r.getUUID().equals(RobotPendantItem.robot(p.getItemInHand(h)))) return true;
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        return ItemStack.EMPTY;
    }
}
