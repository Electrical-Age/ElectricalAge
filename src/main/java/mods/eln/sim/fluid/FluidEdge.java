package mods.eln.sim.fluid;

/**
 * A connection between two nodes (a pipe piece, a valve, a device port pair, a turbine, a vent). Flow is volumetric:
 * Q = conductance / viscosity x (pressure difference + gravity head), carried at the upstream node's port: liquid if
 * the port is below that node's liquid level, else its gas (vapour and air in proportion).
 */
public final class FluidEdge {
    /** FLOW: a prescribed flow (FluidDevice.Flow; Network.Kind.FLOW), no conductance. */
    public enum Kind { PIPE, CHECK, TURBINE, PUMP, REGULATOR, FLOW }

    public final FluidNode a, b;
    /** Port heights on a and b (fractions of each node's height). */
    public final double portA, portB;
    /** How tall each end's opening is (a share of its node's height, centred on the port; 0: a point): FluidPort.span. */
    public double spanA, spanB;
    /**
     * An entry edge into an opening (FluidWorld: the second of an opening's two edges, b the opening's node, entrySpan its
     * height): liquid coming in meets the opening as the liquid going out does (its wet mean), gas meets it at its
     * height as a point (it bubbles in over the liquid); so liquid can't circulate out and back in through the pair.
     */
    public double entrySpan;
    /** Geometric conductance (m^3; Q = k / mu x dP). */
    public double k;
    /**
     * a's and b's shares of k's resistance (1/k in series: FluidWorld's couplings, rA + rB; a device link's, its own 1/k
     * between its two runs' halves), or NaN: the liquid's viscosity is taken share by share, a's share at a's temperature,
     * b's at b's, the rest (a link's own) at the upstream end's, all the same liquid (Baughn 2026-11-26, option A': a tank's
     * cold oil out through a heated pipe goes at the pipe's viscosity, the resistance being the pipe's). NaN: all at the
     * upstream end's.
     */
    public double shareA = Double.NaN, shareB = Double.NaN;
    /** 0 closed .. 1 open (a valve). */
    public double open = 1;
    /**
     * A valve's flow area when fully open (m^2), or 0: a metering edge, by the orifice law m = CD x area x open x
     * sqrt(2 rho dP) (both phases), rather than the lossless pipes' linear conductance (FluidNetwork.props).
     */
    public double area;
    /** The orifice law's discharge coefficient, and the drop under which it turns linear (Pa: g stays finite). */
    public static final double CD = 0.6, DP_LINEAR = 1000;
    /** A pump's head (Pa), pushing a -> b: added to the drive (a pump: its shutoff pressure above its sump). */
    public double boost;
    public Kind kind = Kind.PIPE;
    /**
     * PUMP: a centrifugal pump a -> b in the fluid core's solve (its flow speed qMax sqrt(1 - dp / h0) against the
     * back-pressure dp; Network.Kind.PUMP): free flow qMax (kg/s), shut-off head h0 (Pa), speed (0..), efficiency; and the
     * power it put into the fluid last step (W).
     */
    public double qMax, h0, speed = 1, eta = 0.7, work;
    /** PUMP: a gas pump (qMax a volume, m^3/s; Network.Edge.gas). */
    public boolean gas;
    /** PUMP: keeps its shut-off head whatever it draws (Network.Edge.anyPhase). */
    public boolean anyPhase;
    /** REGULATOR: its set point (Pa) and mode (relief: holds a; else reducing: holds b; Network.Edge.setPa). */
    public double setPa;
    public boolean relief;
    /** Gas only (a purge valve; Network.Edge.gasOnly). */
    public boolean gasOnly;
    /**
     * TURBINE (in the fluid core's solve, Network.Kind.TURBINE): its nozzle coefficient and the isentropic drop (J/kg)
     * from its inlet to its exhaust's pressure, set each step; it takes eta x drop a kg of water out as shaft work (work,
     * W over the last step; workJ, J).
     */
    public double nozzle, drop, workJ;
    /** Heat conductance between its two nodes (W/K), in the fluid core's step (Network.Edge.conductance): an exchanger. */
    public double conductance;
    /**
     * Counter-current exchange (Network.Edge.exchange, for water; 0 for none): a over b through a horizontal face: the
     * liquid a's port draws runs down while the gas b's port draws comes up, by gravity, whatever the pressure flow through
     * the edge does (a steam riser's condensate back into its boiler while the steam rises). The ports' windows gate it:
     * a port high on its node (a Boiler's dome flange at 0.97, a Steam Generator's inlet at 0.5) swaps only once liquid
     * reaches it. The step scales it by open and by water's viscosity over the liquid's (CoreStep.exchangeScale).
     */
    public double exchange;
    /** Its own stream band (Pa; NaN: the core's): Network.Edge.band. */
    public double band = Double.NaN;
    /**
     * FLOW (Network.Edge.rate): rate (kg/s), a source's mix (shares by species id; null: a's own draw) at kelvin, what a
     * sink draws (phase), and its gates (Pa; NaN: none). Copied from its FluidDevice.Flow before each step.
     */
    public double rate, kelvin;
    public double[] shares;
    public mods.eln.fluidcore.Network.Phase phase = mods.eln.fluidcore.Network.Phase.ANY;
    public double minPa = Double.NaN, maxPa = Double.NaN;
    /** TURBINE: electric power made this step (W), at EFFICIENCY of the steam's heat above liquid at 100 C. */
    public double power;
    public static final double TURBINE_EFFICIENCY = 0.40;

    /**
     * This step's flow a -> b (kg/s; negative: b -> a), and what it carried: liquid water, water vapour, air (kg/s),
     * enthalpy (W); fSpecies[id]: each species, both phases (kg/s, a -> b; null until it has carried something).
     */
    public double flow, fLiquid, fVapour, fAir, fEnthalpy;
    public double[] fSpecies;
    /** What can catch in the flow out of a leak or vent, averaged over seconds (kg/s), and the game tick it was last
     *  averaged at (SteamJet.feed; not saved). */
    public double burnKgS;
    public long burnTick;
    // the solve's coefficient and upstream properties (per step)
    double g, rho, head, sA, sB, xl;
    /** How each end's port pressure answers a kg more liquid in its node (Pa/kg: the weight over the port; FluidNetwork.headResponse). */
    double hA, hB;
    boolean fromA;
    /**
     * A filling valve's opening (0..1) that passes at most roomM3 of what a's port draws in a step of dt s, at the two
     * ends' present pressures (taken as at least FILL_DRIVE apart); 1 if it would pass less fully open. An edge's
     * conductance is fixed at the start of a step, so a valve opened by the room that is left cannot fill a small
     * vessel past it within the step, whatever the line's pressure and the fluid's viscosity.
     */
    public double openingFor(double roomM3, double dt) {
        if (roomM3 <= 0) return 0;
        FluidNetwork.Packet pa = FluidNetwork.packet(a, portA, spanA);
        double dz = (a.z + portA * a.height) - (b.z + portB * b.height);
        double drive = a.pressureOver(portA, spanA) - b.pressureOver(portB, spanB) + boost + pa.rhoHead * mods.eln.fluidcore.Network.G * dz;
        drive = Math.max(drive, FILL_DRIVE);
        double full = CoreStep.conductance(this, pa, drive, 1) * drive;
        return full <= 0 ? 1 : Math.min(1, roomM3 * pa.rho / (dt * full));
    }

    /** The least drive (Pa) openingFor reckons with: a line may gain this much within a step. */
    public static final double FILL_DRIVE = 1000;

    /** The solve's per-step coefficients, for /elnlab fluidtrace. */
    public String debug() {
        return String.format("g=%.4g head=%.4g sA=%.4g sB=%.4g xl=%.3f fromA=%s", g, head, sA, sB, xl, fromA);
    }

    /** This step's packets each end gives (FluidNetwork.packet; cached: node states hold still until the step ends). */
    FluidNetwork.Packet pkA, pkB;

    public FluidEdge(FluidNode a, double portA, FluidNode b, double portB, double k) {
        this.a = a;
        this.b = b;
        this.portA = portA;
        this.portB = portB;
        this.k = k;
    }

    public FluidEdge kind(Kind kind) {
        this.kind = kind;
        return this;
    }

    /** Check valves and turbines pass flow only from a to b. */
    public boolean oneWay() {
        return kind == Kind.CHECK || kind == Kind.TURBINE || kind == Kind.REGULATOR;
    }

    double zA() {
        return a.z + portA * a.height;
    }

    double zB() {
        return b.z + portB * b.height;
    }
}
