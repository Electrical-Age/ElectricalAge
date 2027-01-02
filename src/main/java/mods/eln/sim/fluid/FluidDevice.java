package mods.eln.sim.fluid;

import mods.eln.misc.Utils;
import java.util.List;

/**
 * Something with fluid volumes in the world (a boiler, a turbine, later pipes and tanks): its nodes, the ports where
 * they meet a neighbour, and vents to the air. The world (mods.eln.fluid.FluidWorld) joins devices whose ports face
 * each other into networks and steps them; a device is in the world while its EA node is in the simulation (the Tank
 * Loading Station, a block entity and no node: while a cart is docked).
 */
public interface FluidDevice {
    /** Devices couple only within one level (any key that tells levels apart). */
    Object fluidLevel();

    List<FluidPort> fluidPorts();

    /** The machine it is part of, one object for all its blocks: a box of tanks, a stack, a column; by default itself. */
    default Object machine() {
        return this;
    }

    /**
     * Its block (BlockPos.asLong), naming its nodes in the world's topology plan (FluidWorld.Plan) whatever order the
     * devices joined in; Long.MIN_VALUE: the world finds one (a machine's node block, else its lowest port's block).
     */
    default long fluidPos() {
        return Long.MIN_VALUE;
    }

    /** A node's stable id inside the device for the plan's names (a voxel part's id); -1: its place among the device's nodes. */
    default int fluidNodeId(FluidNode n) {
        return -1;
    }

    default List<Vent> fluidVents() {
        return List.of();
    }

    /** Prescribed flows into or out of its nodes inside the fluid step (Flow); the same objects on every call. */
    default List<Flow> fluidFlows() {
        return List.of();
    }

    /**
     * A prescribed flow between one of its nodes and the outside, inside the fluid core's implicit step (Network.Kind.FLOW):
     * a source (in) puts rate kg/s of its gas mix (shares by species id, at kelvin) into node; a sink takes rate kg/s of
     * what node's port at draw gives (phase), smoothly less as it runs dry. Gates: minPa on the outside's or node's port
     * the flow comes from, maxPa on the one it goes to (NaN: none; Network.Edge.rate). The device sets rate (and the rest)
     * before each step and books from delivered after it: a sink takes only what is there, and a step cut short delivers
     * less. The world joins it like a vent, to its network's air; FluidWorld.edgesOf leaves it out (flowsOf has it).
     */
    final class Flow {
        public final FluidNode node;
        public final double draw;
        /** true: a source into node from outside; false: a sink out of node. */
        public final boolean in;
        /** A source's mix: each species' share of a kg by registry id (they sum to 1), and its temperature (K). */
        public double[] shares;
        public double kelvin = Water.T_AMBIENT;
        public mods.eln.fluidcore.Network.Phase phase = mods.eln.fluidcore.Network.Phase.ANY;
        public double minPa = Double.NaN, maxPa = Double.NaN;
        /** What the device asks for (kg/s, >= 0), set before each step. */
        public double rate;
        /**
         * What the last step moved (FluidEdge.flow and its parts: what left node for a sink, what came in for a source):
         * kg/s over the tick, so kg = delivered x dt (a step that caught up owed time delivers more than rate, one cut short
         * less); by species id (kg/s; null until it moved something); and its enthalpy (W).
         */
        public double delivered, deliveredW;
        public double[] deliveredSpecies;
        /** This step's edge (set by the world when it builds the network). */
        public FluidEdge edge;

        public Flow(FluidNode node, double draw, boolean in) {
            this.node = node;
            this.draw = draw;
            this.in = in;
        }

        /** A source of one species at kelvin (a mix: set shares). */
        public static Flow source(FluidNode node, double draw, int species, double kelvin) {
            Flow f = new Flow(node, draw, true);
            f.shares = new double[species + 1];
            f.shares[species] = 1;
            f.kelvin = kelvin;
            return f;
        }

        /** The energy a kg of a source's mix carries (J/kg): each species as a gas at kelvin (Species.hVapour). */
        public double enthalpy() {
            double h = 0;
            if (shares != null) for (int i = 0; i < shares.length; i++) if (shares[i] != 0) h += shares[i] * SpeciesRegistry.get().byId(i).hVapour(kelvin);
            return h;
        }
    }

    /** Edges inside the device between its own nodes (a valve between two pipes); the device sets open before each
     *  step. */
    default List<Link> fluidLinks() {
        return List.of();
    }

    final class Link {
        public final FluidNode a, b;
        public final double drawA, drawB, k;
        public double open = 1;
        /** CHECK: a check valve, passing flow only from a to b. */
        public FluidEdge.Kind kind = FluidEdge.Kind.PIPE;
        /** A pump's head (Pa) pushing a -> b; the device sets it with open before each step. */
        public double boost;
        /** This step's edge (set by the world). */
        public FluidEdge edge;

        public Link(FluidNode a, double drawA, FluidNode b, double drawB, double k) {
            this.a = a;
            this.drawA = drawA;
            this.b = b;
            this.drawB = drawB;
            this.k = k;
        }

        /**
         * Openings (as FluidPort.span: a share of the node's height, 0 a point) at each end: when exactly one end is an
         * opening, the world gives the link the couplings' counter-flow pair of one-way edges, so liquid can run out
         * under it while gas comes back over it (a sealed part-full pipe arm into a junction drains: LabAgent's review,
         * 2026-11-12). Valves leave both 0 (one edge: their opening and regulating act on it).
         */
        public double spanA, spanB;

        public Link spans(double a, double b) {
            spanA = a;
            spanB = b;
            return this;
        }

        /**
         * An upright link through a horizontal face (a valve in a riser, a junction's vertical arm): 1, a is the upper
         * side; 2, b is; 0, neither. The world gives it the couplings' counter-current exchange as an edge of its own,
         * no stream through it, between the two sides' points (drawA/drawB, or upperDraw/lowerDraw where given: a
         * junction's floor or top) (exchangeEdge), scaled by open, so condensate runs down through it against steam rising.
         */
        public int upper;
        /** The lower side's draw for that exchange, when it isn't drawB/drawA (a junction: its body's top). */
        public double lowerDraw = Double.NaN, upperDraw = Double.NaN;
        /** This step's exchange edge (set by the world), or null. */
        public FluidEdge exchangeEdge;

        public Link upright(int upper, double upperDraw, double lowerDraw) {
            this.upper = upper;
            this.upperDraw = upperDraw;
            this.lowerDraw = lowerDraw;
            return this;
        }

        public Link kind(FluidEdge.Kind kind) {
            this.kind = kind;
            return this;
        }

        /** Heat conductance between the two nodes (W/K; a heat exchanger's plates), set by the device each step. */
        public double conductance;
        /** Its own stream band (Pa; NaN: the core's): narrower mixes its two ends less at rest (Network.Edge.band). */
        public double band = Double.NaN;

        /** TURBINE: its nozzle coefficient (FluidEdge.nozzle); the device sets open and drop before each step. */
        public double nozzle, drop;

        /** This link as a steam turbine (Network.Kind.TURBINE): nozzle coefficient, efficiency. */
        public Link turbine(double nozzle, double eta) {
            this.kind = FluidEdge.Kind.TURBINE;
            this.nozzle = nozzle;
            this.eta = eta;
            return this;
        }

        /** PUMP: its curve (FluidEdge.qMax, h0, eta); the device sets speed before each step. */
        public double qMax, h0, speed = 1, eta = 0.7;

        /** PUMP as a gas pump (Network.Edge.gas): qMax a volume (m^3/s), h0 the pressure it makes whatever it draws. */
        public boolean gas;

        /** PUMP that keeps its head on gas as on liquid (Network.Edge.anyPhase: the inline pump). */
        public boolean anyPhase;

        /** This link as a gas pump (an ejector): free flow qMax (m^3/s at full speed), shut-off pressure rise h0 (Pa). */
        public Link gasPump(double qMax, double h0) {
            pump(qMax, h0);
            gas = true;
            return this;
        }

        /** This link as a centrifugal pump: free flow qMax (kg/s at full speed), shut-off head h0 (Pa). */
        public Link pump(double qMax, double h0) {
            this.kind = FluidEdge.Kind.PUMP;
            this.qMax = qMax;
            this.h0 = h0;
            return this;
        }

        /** A valve's flow area fully open (m^2): it then meters by the orifice law (FluidEdge.area). */
        public double area;
        /** REGULATOR: its set point (Pa) and mode (relief: holds a at it; else reducing: holds b), set before each step. */
        public double setPa;
        public boolean relief;

        public Link area(double area) {
            this.area = area;
            return this;
        }
    }

    /** Nodes joined inside the device (pipes meeting at a junction): each group is one volume (lumped pipes). */
    default List<List<FluidNode>> fluidJoins() {
        return List.of();
    }

    /** Before each step of its network (heat exchange, valve settings), with the step's length (s). */
    default void beforeFluidStep(double dt) {
    }

    /** After each step (meters, power from what flowed). */
    default void afterFluidStep(double dt) {
    }

    /**
     * A port: node is the device's volume behind it; pos and face say where it is (a block position as a long and the
     * face it opens on, as net.minecraft.core.Direction's 3D data value: 0 down, 1 up, 2 north, 3 south, 4 west,
     * 5 east); draw is where on the node it draws from (0 bottom .. 1 top: a dome draws steam whatever face it opens
     * on); k its conductance (m^3; two coupled ports are in series); at where on the face its centre is, in voxels
     * (0..16 along the face's two other axes in x, y, z order, packed u * 17 + v; the face centre is CENTRE): two ports
     * couple only at the same spot. span: how tall the opening is, as a share of the node's height, centred on draw (0: a
     * point, as a device's flange on its vessel; a pipe's open end on a side face is as tall as its bore: it passes
     * liquid as far as it is wet, Baughn 2026-11-03). label: what it is for, as the player reads it when pointing at it
     * ("Fuel inlet"; node.voxel.PortAt; null: a plain pipe end, or not named).
     */
    record FluidPort(FluidNode node, long pos, int face, double draw, double k, int at, double span, String label) {
        public static final int CENTRE = 8 * 17 + 8;

        public FluidPort(FluidNode node, long pos, int face, double draw, double k, int at, double span) {
            this(node, pos, face, draw, k, at, span, null);
        }

        /** The same port named label (translated: I18N.tr at the call). */
        public FluidPort labelled(String label) {
            return new FluidPort(node, pos, face, draw, k, at, span, label);
        }

        public FluidPort(FluidNode node, long pos, int face, double draw, double k) {
            this(node, pos, face, draw, k, CENTRE);
        }

        public FluidPort(FluidNode node, long pos, int face, double draw, double k, int at) {
            this(node, pos, face, draw, k, at, 0);
        }
    }

    /** A vent to the air from a node at height fraction draw; the device sets open (0..1) before each step. */
    final class Vent {
        public final FluidNode node;
        public final double draw, k;
        public double open;
        /** Gas only, never liquid, and nothing back in (a purge valve: Network.Edge.gasOnly). */
        public boolean gasOnly;
        /** The other way: only air in from outside, nothing out (a vacuum breaker: a check valve from the air). */
        public boolean inward;
        /**
         * A relief vent (a safety valve, Baughn 2026-11-12: it sirened): above 0, a self-acting relief regulator to the air
         * that holds its node at this pressure (Pa) inside the core's solve, its conductance k wide open. Set before each step.
         */
        public double setPa;
        /**
         * A pull on what goes through it, the way it opens (Pa; below 0: held back until the pressure passes that), set
         * before each step: a chimney's draught. A relief vent (setPa) doesn't read it.
         */
        public double boost;
        /** This step's edge (set by the world when it builds the network). */
        public FluidEdge edge;

        /**
         * A breather's deadband either side of the air's pressure (Pa): the gas-out and air-in vents of a breathing vessel
         * (a device's tip, a flare stack, the breather valve) each start to open this far past it, wide open at twice it.
         */
        public static final double BREATHE_PA = 300;

        /** The liquid share of a vessel at which its gas vent's float has shut. */
        public static final double FLOAT_SHUT = 0.97;

        /**
         * A gas vent's float (0..1): open while the liquid stays under FLOAT_SHUT of the vessel, closing over the 2 % under it
         * (a flare's tip, a chimney: liquid never goes out of a gas vent).
         */
        public static double floatOpen(FluidNode v) {
            return mods.eln.misc.Utils.limit((FLOAT_SHUT - v.liquidVolume() / v.volume) / 0.02, 0, 1);
        }

        /** A breather's gas-out opening (0..1) at dp over the air's pressure (Pa). */
        public static double breatheOut(double dp) {
            return Utils.limit((dp - BREATHE_PA) / BREATHE_PA, 0, 1);
        }

        /** A breather's air-in opening (0..1) at dp over the air's pressure (Pa). */
        public static double breatheIn(double dp) {
            return breatheOut(-dp);
        }

        public Vent(FluidNode node, double draw, double k) {
            this.node = node;
            this.draw = draw;
            this.k = k;
        }
    }
}
